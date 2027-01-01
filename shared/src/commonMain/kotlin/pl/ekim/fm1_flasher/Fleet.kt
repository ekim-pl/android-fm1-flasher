package pl.ekim.fm1_flasher

/** Attachment IDs are deliberately session-local; USB paths and firmware are not hardware IDs. */
data class FleetDevice(
    val id: String, val alias: String, val color: Int = 0,
    val endpoint: Endpoint? = null, val identity: FirmwareIdentity? = null,
    val chip: FlashChip = FlashChip.UNKNOWN, val serial: String? = null,
    val remembered: Boolean = false,
    val model: InstrumentModel? = identity?.takeUnless { it.isLoader }?.instrumentModel,
    // Live probe only. Never persisted or reused across USB re-enumeration.
    val oldChipUpdater: Boolean = false,
    val detectedJedec: Long? = null,
    val shrubVersion: String? = null,
) {
    val unsupportedMemory get() = detectedJedec != null && flashChipForJedec(detectedJedec) == FlashChip.UNKNOWN
    val needsRomUpdate get() = unsupportedMemory || oldChipUpdater && chip != FlashChip.OLD && identity?.model == "FM-1"
    val displayAlias get() = defaultAlias.matchEntire(alias)?.let { "#${it.groupValues[1]}" } ?: alias

    fun canPairWith(live: FleetDevice) = endpoint == null && live.endpoint != null &&
        live.identity != null && (model == null || live.model == model)

    private companion object {
        val defaultAlias = Regex("FM-1 ([0-9]+)")
    }
}
enum class JobOutcome { QUEUED, RUNNING, CONFIRMED, UNCONFIRMED, CANCELLED }
data class JobEvent(val phase: String, val time: Long)
data class FlashJob(
    val id: String, val deviceId: String, val alias: String, val endpoint: Endpoint,
    val packageKey: String, val hash: String, val title: String, val version: String,
    val expected: FirmwareIdentity, val chip: FlashChip,
    val outcome: JobOutcome = JobOutcome.QUEUED, val phase: String = "fleet_queued",
    val progress: Int = -1, val updatedAt: Long = 0, val events: List<JobEvent> = emptyList(), val forceUnknown: Boolean = false,
    val color: Int = 0,
    val recovery: RecoveryRequest? = null,
)
object FleetPolicy {
    fun runPlan(jobs: List<FlashJob>, stopped: () -> Boolean, prepare: (FlashJob) -> Unit, run: (FlashJob) -> Unit) {
        val plan = jobs.filter { it.outcome == JobOutcome.QUEUED }.toList()
        plan.forEach(prepare)
        for (job in plan) { if (stopped()) break; run(job) }
    }
    fun checkRecoveryQueue(jobs: List<FlashJob>, request: RecoveryRequest?) {
        check(jobs.none { it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) &&
            (request != null || it.recovery != null) }) { failed(msg("ra_queue")) }
    }
    fun needsSmkConfirmation(jobs: List<FlashJob>) = jobs.any {
        it.outcome == JobOutcome.QUEUED && it.expected.instrumentModel in setOf(InstrumentModel.SMK37_PRO, InstrumentModel.SMK37_ELITE)
    }
    fun token(jobs: List<FlashJob>) = jobs.filter { it.outcome == JobOutcome.QUEUED }.joinToString("|") { it.id }
    fun interrupted(jobs: List<FlashJob>) = jobs.map {
        if (it.outcome == JobOutcome.RUNNING) it.copy(outcome = JobOutcome.UNCONFIRMED, phase = "fleet_interrupted", progress = -1) else it
    }
    fun ready(job: FlashJob, device: FleetDevice?) = device != null && !device.needsRomUpdate && device.id == job.deviceId &&
        device.endpoint == job.endpoint && device.identity?.sameAs(job.expected) == true && device.chip == job.chip &&
        job.recovery?.matchesDevice(device) != false
    fun pinned(jobs: List<FlashJob>, key: String) = jobs.any {
        (it.packageKey == key || it.recovery?.next?.key == key) && it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING)
    }
}
