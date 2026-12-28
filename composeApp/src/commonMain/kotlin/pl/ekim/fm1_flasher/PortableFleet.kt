package pl.ekim.fm1_flasher

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.*
import kotlin.random.Random

/** All mutations run on the portable backend's serial worker. Never restore attachment trust. */
internal class PortableFleet(private val storage: AppStorage, private val state: MutableStateFlow<AppSnapshot>) {
    private val file = "fleet.json"
    private val limit = 4 * 1024 * 1024
    private var loaded = false
    private fun id() = Random.nextLong().toString(16)
    private fun FlashJob.active() = outcome == JobOutcome.RUNNING || outcome == JobOutcome.QUEUED
    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    fun restore() {
        val root = storage.read(file, limit)?.let { Json.parseToJsonElement(it.decodeToString()).jsonObject }
        if (root == null) { loaded = true; return }
        val period = flashHistoryRetentionPeriods.single { it.id == root.text("period") }
        val devices = root.getValue("devices").jsonArray.map { row ->
            val item = row.jsonObject
            FleetDevice(item.text("id"), item.text("alias"), item.text("color").toInt(), remembered = true,
                model = InstrumentModel.entries.find { it.name == item.text("model") })
        }
        val history = root.getValue("jobs").jsonArray.map { row ->
            val item = row.jsonObject
            val previous = JobOutcome.valueOf(item.text("outcome"))
            val result = when (previous) {
                JobOutcome.RUNNING -> JobOutcome.UNCONFIRMED
                JobOutcome.QUEUED -> JobOutcome.CANCELLED
                else -> previous
            }
            FlashJob(item.text("id"), item.text("device"), item.text("alias"), Endpoint(0, "", 0),
                item.text("key"), item.text("hash"), item.text("title"), item.text("version"),
                FirmwareIdentity(item.text("model"), item.text("before")), FlashChip.valueOf(item.text("chip")),
                result, if (previous == JobOutcome.RUNNING) "fleet_interrupted" else item.text("phase"),
                updatedAt = item.text("time").toLong(), color = item.text("color").toInt(),
                events = item.getValue("events").jsonArray.map {
                    JobEvent(it.jsonObject.text("phase"), it.jsonObject.text("time").toLong())
                })
        }
        loaded = true
        save(devices, history, period.millis)
    }

    private fun save(devices: List<FleetDevice> = state.value.fleet, jobs: List<FlashJob> = state.value.jobs,
                     retention: Long? = state.value.historyRetentionMillis) {
        check(loaded) { failed(msg("fleet_storage_error")) }
        val cutoff = retention?.let { epochMillis() - it } ?: Long.MIN_VALUE
        val retained = jobs.filter { it.active() || it.updatedAt >= cutoff }
        val bytes = buildJsonObject {
            put("period", flashHistoryRetentionPeriods.single { it.millis == retention }.id)
            putJsonArray("devices") {
                devices.filter { it.remembered }.forEach { d -> addJsonObject {
                    put("id", d.id); put("alias", d.alias); put("color", d.color); put("model", d.model?.name.orEmpty())
                } }
            }
            putJsonArray("jobs") {
                retained.forEach { j -> addJsonObject {
                    put("id", j.id); put("device", j.deviceId); put("alias", j.alias); put("color", j.color)
                    put("key", j.packageKey); put("hash", j.hash); put("title", j.title); put("version", j.version)
                    put("model", j.expected.model); put("before", j.expected.version); put("chip", j.chip.name)
                    put("outcome", j.outcome.name); put("phase", j.phase); put("time", j.updatedAt)
                    putJsonArray("events") {
                        j.events.forEach { e -> addJsonObject { put("phase", e.phase); put("time", e.time) } }
                    }
                } }
            }
        }.toString().encodeToByteArray()
        check(bytes.size <= limit) { failed(msg("fleet_storage_error")) }
        storage.write(file, bytes)
        state.update { it.copy(fleet = devices, jobs = retained, historyRetentionMillis = retention) }
    }

    fun attach(current: List<Endpoint>) {
        val snapshot = state.value
        val devices = snapshot.fleet.mapNotNull { d ->
            when {
                d.endpoint in current -> d
                d.remembered || snapshot.jobs.any { it.active() && it.deviceId == d.id } ->
                    d.copy(endpoint = null, identity = null, chip = FlashChip.UNKNOWN)
                else -> null
            }
        }.toMutableList()
        for (port in current.distinct()) {
            if (devices.any { it.endpoint == port }) continue
            val n = generateSequence(1) { it + 1 }.first { n -> devices.none { it.alias == "FM-1 $n" } }
            devices += FleetDevice(id(), "FM-1 $n", (n - 1) % DeviceColor.entries.size, port)
        }
        state.update { it.copy(fleet = devices, inspections = it.inspections.retain(current)) }
    }

    fun identify(endpoint: Endpoint, identity: FirmwareIdentity?) {
        state.update { snapshot ->
            val devices = snapshot.fleet.map {
                if (it.endpoint != endpoint) it else it.copy(identity = identity, chip = FlashChip.UNKNOWN,
                    model = identity?.instrumentModel ?: it.model)
            }
            val device = devices.singleOrNull { it.endpoint == endpoint }
            snapshot.copy(fleet = devices, inspections = device?.let { snapshot.inspections.midi(it) }
                ?: snapshot.inspections.forget(endpoint))
        }
    }

    fun edit(action: AppAction) {
        val s = state.value
        val d = s.fleet.single { it.id == action.id }
        val pair = action.kind == AppActionKind.DEVICE_PAIR
        check(s.jobs.none { it.active() && (it.deviceId == d.id || pair && it.deviceId == action.value) }) {
            failed(msg("fleet_device_pinned"))
        }
        val edited = when (action.kind) {
            AppActionKind.DEVICE_PAIR -> {
                val live = s.fleet.single { it.id == action.value }
                check(d.canPairWith(live)) { failed(msg("install_model_mismatch")) }
                live.copy(id = d.id, alias = d.alias, color = d.color, remembered = true, chip = FlashChip.UNKNOWN)
            }
            AppActionKind.DEVICE_ALIAS -> d.copy(alias = action.value.trim().take(48).also { require(it.isNotBlank()) }, remembered = true)
            AppActionKind.DEVICE_COLOR -> d.copy(color = DeviceColor.entries[action.value.toInt()].ordinal, remembered = true)
            AppActionKind.DEVICE_CHIP -> {
                check(d.endpoint != null && (d.identity?.instrumentModel == InstrumentModel.FM1 || RecoveryAssistant.tagged(d.identity)))
                d.copy(chip = FlashChip.valueOf(action.value))
            }
            else -> error("Invalid device action")
        }
        save(devices = s.fleet.filterNot { pair && it.id == action.value }.map { if (it.id == d.id) edited else it })
    }

    fun enqueue(action: AppAction, entry: CatalogEntry) {
        val s = state.value
        val d = s.fleet.single { it.id == action.id }
        FleetPolicy.checkRecoveryQueue(s.jobs, action.recovery)
        action.recovery?.checkTarget(d, entry)
        check(!action.forceUnknown && (d.identity?.instrumentModel == InstrumentModel.FM1 || action.recovery != null) &&
            d.chip != FlashChip.UNKNOWN) {
            failed(msg("flash_missing_requirements"))
        }
        check(s.jobs.none { it.active() && it.deviceId == d.id }) { failed(msg("fleet_device_pinned")) }
        InstallPolicy.block(d.identity, entry, d.chip, null, recovery = action.recovery != null)?.let { failed(it) }
        val job = FlashJob(id(), d.id, d.alias, checkNotNull(d.endpoint), entry.key, entry.sha256,
            entry.name, entry.version, checkNotNull(d.identity), d.chip, updatedAt = epochMillis(), color = d.color, recovery = action.recovery)
        save(jobs = s.jobs + job)
    }

    fun history(action: AppAction) {
        when (action.kind) {
            AppActionKind.HISTORY_CLEAR -> save(jobs = state.value.jobs.filter { it.active() })
            AppActionKind.HISTORY_RETENTION -> save(retention = flashHistoryRetentionPeriods.single { it.id == action.id }.millis)
            AppActionKind.QUEUE_REMOVE -> {
                val job = state.value.jobs.single { it.id == action.id && it.outcome == JobOutcome.QUEUED }
                result(job, JobOutcome.CANCELLED, "fleet_cancelled")
            }
            else -> error("Invalid history action")
        }
    }

    fun progress(phase: String, progress: Int) {
        val s = state.value
        if (!s.queueRunning) return
        val job = s.jobs.singleOrNull { it.outcome == JobOutcome.RUNNING } ?: return
        // The persisted RUNNING marker is enough for crash recovery. Never block MIDI on history I/O.
        state.update { snapshot -> snapshot.copy(jobs = snapshot.jobs.map { j ->
            when {
                j.id != job.id -> j
                phase == j.phase -> j.copy(progress = progress)
                else -> j.copy(phase = phase, progress = progress,
                    events = (j.events + JobEvent(phase, epochMillis())).takeLast(64))
            }
        }) }
    }

    fun result(job: FlashJob, outcome: JobOutcome, phase: String, progress: Int = -1) {
        val time = epochMillis()
        val jobs = state.value.jobs.map { j ->
            if (j.id != job.id) j else j.copy(outcome = outcome, phase = phase, progress = progress, updatedAt = time,
                events = (j.events + JobEvent(phase, time)).takeLast(64))
        }
        try {
            save(jobs = jobs)
        } catch (_: Exception) {
            if (outcome == JobOutcome.UNCONFIRMED) {
                state.update { it.copy(jobs = jobs, queueStopping = true) }
            }
            failed(msg("fleet_storage_error"))
        }
    }

    fun rebind(job: FlashJob, port: Endpoint, identity: FirmwareIdentity) {
        val s = state.value
        val device = s.fleet.single { it.id == job.deviceId }
        val rebound = device.copy(endpoint = port, identity = identity, model = identity.instrumentModel, chip = FlashChip.UNKNOWN)
        save(devices = s.fleet.filterNot { it.endpoint == port || it.id == device.id } + rebound)
    }
}
