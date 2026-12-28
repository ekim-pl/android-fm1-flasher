package pl.ekim.fm1_flasher

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*

interface AppHost {
    fun openLink(url: String)
    @Throws(Exception::class) fun exportText(name: String, text: String)
    fun document(name: String): String
    fun setAppearance(theme: String)
    fun setFlashing(active: Boolean)
    val systemLanguage: String
}

/** Native hosts provide I/O; catalog, library policy and application orchestration remain common. */
class PortableAppBackend(private val midi: ProbeBackend, private val monitor: PassiveMidiBackend,
    private val storage: AppStorage, private val http: HttpClient, private val host: AppHost, analyticsSink: AnalyticsSink,
    private val now: () -> Long, private val pause: (Long) -> Unit) : AppBackend {
    constructor(midi: ProbeBackend, monitor: PassiveMidiBackend, storage: AppStorage, http: HttpClient,
        host: AppHost, analyticsSink: AnalyticsSink = NoAnalytics) :
        this(midi, monitor, storage, http, host, analyticsSink, ::monotonicTimeMillis, ::blockingPause)

    override val state = MutableStateFlow(AppSnapshot(isIos = true, fleetAvailable = true, bankWriteAvailable = false, firmwareImportAvailable = host is PortableFiles, language = host.systemLanguage.substringBefore('-').let { if (it in listOf("pl", "zh", "ja")) it else "en" }))
    private val sourceColors = SourceColors(storage)
    private val analytics = AnalyticsController(analyticsSink, storage)
    override fun screen(screen: AnalyticsScreen) = analytics.screen(screen)
    private val operationLog = OperationLog(storage, ::epochMillis)
    private val logScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private fun logEvent(event: String, message: String = "", level: String = "INFO") {
        logScope.launch { runCatching { operationLog.append(level, event, message) } }
    }
    private val covers = ArtworkCache(storage, http, { state.value.catalog }) { state.value.offline }
    override suspend fun artwork(entry: CatalogEntry) = covers.load(entry)
    private val repository = FirmwareRepository(storage, http, ::epochMillis, multiSource = true,
        builtinOpen = { host.document("mvave-open.json") })
    private val banks by lazy { PortableBanks(storage, host.document("dx7-catalog.json"), http::getExact) }
    private val bankReceiver by lazy { PortableBankReceiver(midi, banks, state) { visible.value } }
    private val fleet = PortableFleet(storage, state)
    private val removals = PackageUndo(repository, storage) { FleetPolicy.pinned(state.value.jobs, it) }
    private val operations = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + operations)
    override suspend fun discoveryFile() = withContext(operations) {
        (host as? PortableFiles ?: failed(msg("not_applicable")))
            .pick(listOf("htm", "html"), FirmwareDiscovery.MAX_HTML)
    }
    override fun discoveryGet(url: String, limit: Int): CatalogResponse {
        check(!state.value.offline) { failed(msg("offline_enabled")) }
        val client = http as? DiscoveryHttpClient ?: failed(msg("not_applicable"))
        return client.getPublic(url, limit)?.let { CatalogResponse(200, it) } ?: CatalogResponse(404)
    }
    override fun editWatch(edit: WatchEdit) = task {
        repository.editWatch(edit)
        state.update { it.copy(catalog = repository.cached()) }
    }

    override fun editSet(item: InstrumentSet, delete: Boolean) = task {
        repository.archive.sets.edit(item, delete)
    }

    override suspend fun checkBank(bank: SetBank): Unit = withContext(operations) {
        val ref = banks.view().local.single { SetBank.dx(it) == bank.copy(slot = 0) }
        banks.load(ref)
        Unit
    }

    override fun editRevision(entry: CatalogEntry, edit: RevisionEdit) = task {
        check(!FleetPolicy.pinned(state.value.jobs, entry.key)) { failed(msg("fleet_package_pinned")) }
        repository.editRevision(entry, edit)
    }

    override suspend fun backupInventory() = withContext(operations) {
        if (host is PortableFiles) banks.inventory() else emptyList()
    }

    override suspend fun analysisFile(entry: CatalogEntry?): PickedFile? = withContext(operations) {
        if (entry != null) repository.analysisFile(entry)
        else (host as? PortableFiles ?: failed(msg("not_applicable")))
            .pick(listOf("bin", "zip", "fwsc"), FirmwarePackage.MAX_SIZE)
    }
    override suspend fun inspectMidi(entry: CatalogEntry): SmartFlash = withContext(operations) {
        val image = repository.load(entry.key, hash = entry.sha256).second
        check(image.sha256 == entry.sha256 && image.identity.toString() == entry.product) { failed(msg("local_package_changed")) }
        image.smartFlash ?: failed(msg("ufw_missing_images"))
    }
    private val visible = MutableStateFlow(true)
    private val foregroundSession = MutableStateFlow(0L)
    private val expired = MutableStateFlow(false)
    private val requestedPort = MutableStateFlow<String?>(null)
    private var revision = -1L
    private var settingsRepairReported = false
    init { scope.launch {
        try {
            readConfiguration()
            if (host is PortableFiles) runCatching { publishBanks() }.onFailure { report(msg("dx_error")) }
            val fleetLoaded = runCatching { fleet.restore() }.isSuccess
            state.update { it.copy(operationLogRetention = operationLog.retention()) }
            analytics.setOffline(repository.settings().offline)
            state.update { it.copy(analyticsAvailable = analytics.available, analyticsPreference = analytics.preference) }
            host.setAppearance(state.value.appearance)
            state.update { it.copy(initialized = true) }
            state.update { it.copy(catalog = repository.cached()) }
            publishLibrary()
            restoreSelection()
            val journal = storage.read("flash-session.json", 128000)
            val unresolved = journal != null && runCatching { Json.parseToJsonElement(journal.decodeToString()).jsonObject["outcome"]?.jsonPrimitive?.content != "confirmed" }.getOrDefault(true)
            if (!fleetLoaded) report(msg("fleet_storage_error"))
            else if (unresolved) report(msg("flash_interrupted"))
            else report(msg("library_ready"))
            refreshPortsForBrowsing()
            if (!state.value.offline) { refreshCatalog(); publishLibrary() }
        } catch (failure: Exception) { report(failure.appMessage("library_read_error")) }
        finally { state.update { it.copy(busy = false, initialized = true) } }
    } }
    private fun report(text: AppText, progress: Int = -1) {
        logEvent((text as? AppText.Resource)?.key ?: "STATUS", "${resolveCoreText(text, state.value.language)}; progress=$progress")
        state.update { it.copy(status = text, progress = progress, logs = (it.logs + text).takeLast(100)) } }
    private fun task(action: () -> Unit) {
        while (true) {
            val current = state.value
            if (current.busy) return
            if (state.compareAndSet(current, current.copy(busy = true))) break
        }
        scope.launch {
            try { action() } catch (failure: Exception) { logEvent("ERROR", failure.toString(), "ERROR"); report(failure.appMessage("library_change_error")) }
            finally { runCatching { publishLibrary() }.onFailure { report(it.appMessage("local_library_error")) }; state.update { it.copy(busy = false) } }
        }
    }
    private fun publishBanks() {
        val view = banks.view()
        state.update { it.copy(banks = view) }
    }

    override fun bank(action: BankAction) {
        if (host !is PortableFiles || state.value.banks == null) return
        when (action.op) {
            BankOp.ARM, BankOp.CANCEL -> bankReceiver.reply(action)
            BankOp.FILTER -> scope.launch {
                runCatching {
                    banks.run(action, state.value.offline)
                    state.update { it.copy(banks = it.banks?.copy(query = action.name.take(128), filter = action.id.toInt())) }
                }.onFailure { report(msg("dx_error")) }
            }
            BankOp.RECEIVE -> task {
                stopMonitor()
                check(visible.value && state.value.experimental && midi is BankInput)
                bankReceiver.receive(action)
                publishBanks()
                report(msg("dx_ok"))
            }
            else -> task {
                val format = when (action.op) {
                    BankOp.SYX -> "syx" to Dx7Bank.SIZE
                    BankOp.PACKED -> "bin" to 16384
                    BankOp.ZIP -> "zip" to 98304
                    else -> null
                }
                val file = if (action.op == BankOp.IMPORT_FILE)
                    host.pick(listOf("syx", "bin", "zip"), 98304) ?: return@task
                else format?.let { host.pick(listOf(it.first), it.second) ?: return@task }
                val command = if (file != null) action.copy(name = file.name) else action
                try {
                    banks.run(command, state.value.offline, file?.data)?.let {
                        host.exportFile(if (action.op == BankOp.EXPORT_SET) "FM1-DX7.zip" else "FM1-DX7.syx", it)
                    }
                    report(msg("dx_ok"))
                } catch (failure: Exception) {
                    report(failure.appMessage("dx_error"))
                } finally { publishBanks() }
            }
        }
    }

    fun backgroundTimeExpired() {
        if (state.value.bankProgress != null) bankReceiver.cancel()
        foregroundSession.update { it + 1 }
        expired.value = true
        requestedPort.value = null
    }
    private fun stopMonitor() {
        monitor.stopMonitor()
        state.update { it.copy(monitorRunning = false, monitorStatus = msg("logger_stopped")) }
    }
    fun foreground(visible: Boolean) {
        this.visible.value = visible
        if (!visible) {
            foregroundSession.update { it + 1 }
            if (state.value.bankProgress != null) bankReceiver.cancel()
            requestedPort.value = null
            state.update { if (it.queueRunning) it.copy(queueStopping = true) else it }
            stopMonitor()
            return
        }
        host.setAppearance(state.value.appearance)
        if (!state.value.busy) task {
            refreshPortsForBrowsing()
            state.update { it.copy(catalog = repository.cached()) }
            if (!state.value.offline && state.value.catalog?.fresh != true) refreshCatalog()
        }
    }
    private fun refreshCatalog(initiator: AnalyticsInitiator = AnalyticsInitiator.AUTOMATIC) {
        val catalog = trackedRefresh(initiator)
        state.update { it.copy(catalog = catalog) }
        restoreSelection()
    }
    private fun trackedRefresh(initiator: AnalyticsInitiator = AnalyticsInitiator.AUTOMATIC): Catalog {
        val measurement = analytics.begin(AnalyticsOperation.CATALOG, initiator)
        try { return repository.refresh().also { measurement.complete(it.fresh, if (it.fresh) AnalyticsError.NONE else AnalyticsError.OTHER) } }
        catch (failure: Exception) { measurement.complete(false, analyticsError(failure)); throw failure }
    }
    private fun ProbePort.appPort() = AppPort("$id:$generation", label)
    private fun ProbePort.continuityEndpoint() = Endpoint(id, "probe:$id", generation)
    // A CoreMIDI startup failure must not block restoring or updating the library.
    private fun refreshPortsForBrowsing() {
        runCatching { refreshPorts() }.onFailure { report(it.appMessage("connect_error")) }
    }
    private fun refreshPorts(): List<ProbePort> {
        val current = try { midi.devices() } catch (failure: Exception) {
            fleet.attach(emptyList())
            state.update { it.copy(ports = emptyList(), target = null, identity = null, chip = FlashChip.UNKNOWN, diagnostics = null, tools = null) }
            throw failure
        }
        fleet.attach(current.map { it.continuityEndpoint() })
        val ports = current.map { it.appPort() }
        state.update { if (it.target != null && it.target !in ports) it.copy(ports = ports, target = null, identity = null, chip = FlashChip.UNKNOWN, diagnostics = null, tools = null) else it.copy(ports = ports) }
        return current
    }
    private fun publishLibrary() {
        val prefs = repository.settings()
        analytics.setOffline(prefs.offline)
        val downloads = repository.downloads(state.value.catalog)
        val sets = runCatching { repository.archive.sets.list() }
        val revisions = repository.archive.list()
        val colors = sourceColors.load()
        state.update { it.copy(sourceColors = colors, downloads = downloads, revisions = revisions, instrumentSets = sets.getOrDefault(emptyList()), setsDamaged = sets.isFailure, undoAvailable = removals.available, favorites = prefs.favorites.map { id -> if ('/' in id) id else CatalogSource.key(CatalogSource.HUB, id) }.toSet(), offline = prefs.offline) }
        if (repository.problems.isNotEmpty()) report(AppText.Joined(repository.problems.toList(), "\n"))
        if (repository.settingsRepaired && !settingsRepairReported) { settingsRepairReported = true; report(msg("settings_repaired")) }
    }
    private fun restoreSelection() {
        state.update { it.copy(ready = null) }
        repository.settings().selectedId?.let { id -> runCatching { repository.load(id).first.entry }.onSuccess { entry -> state.update { it.copy(ready = entry) } }.onFailure { report(it.appMessage("local_library_error")) } }
    }
    private fun readConfiguration() {
        val config = storage.read("interface.json", 128000)?.decodeToString()?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() } ?: return
        fun value(name: String, default: String = "") = (config[name] as? JsonPrimitive)?.contentOrNull ?: default
        state.update { it.copy(language = value("language", it.language).takeIf { l -> l in listOf("pl", "en", "zh", "ja") } ?: it.language,
            appearance = value("appearance", "SYSTEM").takeIf { a -> a in listOf("SYSTEM", "LIGHT", "DARK") } ?: "SYSTEM",
            experimental = value("experimental") == "true", browse = BrowseFilters(value("query"),
                runCatching { FirmwareCategory.valueOf(value("category", "ALL")) }.getOrDefault(FirmwareCategory.ALL),
                runCatching { FirmwareSort.valueOf(value("sort", "NAME")) }.getOrDefault(FirmwareSort.NAME), value("downloaded") == "true", value("favorites") == "true",
                sourceId = value("sourceId").ifEmpty { null }, model = InstrumentModel.entries.find { it.name == value("deviceModel") })) }
    }
    private fun saveConfiguration() {
        val next = state.value
        storage.write("interface.json", buildJsonObject {
            put("language", next.language); put("appearance", next.appearance); put("experimental", next.experimental)
            put("query", next.browse.query); put("category", next.browse.category.name); put("sort", next.browse.sort.name)
            put("sourceId", next.browse.sourceId.orEmpty())
            put("deviceModel", next.browse.model?.name)
            put("downloaded", next.browse.downloadedOnly); put("favorites", next.browse.favoritesOnly)
        }.toString().encodeToByteArray())
    }
    override fun saveBrowse(filters: BrowseFilters) {
        state.update { it.copy(browse = filters) }
        scope.launch { runCatching { saveConfiguration() }.onFailure { report(it.appMessage("library_change_error")) } }
    }
    override fun document(name: String) = host.document(name)
    override fun exportInspection(reading: DeviceReading) = task {
        host.exportText("fm1-inspection-${reading.time}.json", reading.report(state.value.appBuild?.version, true))
    }

    override fun perform(action: AppAction) {
        if (action.kind !in listOf(AppActionKind.LOGGER_REFRESH, AppActionKind.LOG_CLEAR)) logEvent("ACTION_${action.kind}")
        when (action.kind) {
            AppActionKind.ANALYTICS_PREFERENCE -> {
                runCatching { analytics.setPreference(AnalyticsPreference.valueOf(action.id)) }
                    .onFailure { report(msg("analytics_save_failed")) }
                state.update { it.copy(analyticsPreference = analytics.preference) }
            }
            AppActionKind.LOG_RETENTION -> if (state.value.experimental && !state.value.busy) logScope.launch {
                runCatching { operationLog.setRetention(action.id) }
                    .onFailure { report(it.appMessage("library_change_error")) }
                state.update { it.copy(operationLogRetention = operationLog.retention()) }
            }
            AppActionKind.LOG_EXPORT -> if (state.value.experimental && !state.value.busy) logScope.launch {
                runCatching { host.exportText("fm1-operations-${epochMillis()}.jsonl", operationLog.export()) }
                    .onFailure { report(it.appMessage("logger_save_failed")) }
            }
            AppActionKind.LOG_CLEAR -> if (state.value.experimental && !state.value.busy) logScope.launch {
                runCatching { operationLog.clear() }.onSuccess {
                    state.update { it.copy(logs = emptyList(), status = msg("operation_log_cleared")) }
                }.onFailure { report(it.appMessage("library_change_error")) }
            }
            AppActionKind.QUEUE_STOP -> state.update { if (it.queueRunning) it.copy(queueStopping = true) else it }
            AppActionKind.RECONNECT -> { if (visible.value && !expired.value && state.value.awaitingPort && state.value.candidates.any { it.id == action.id }) requestedPort.value = action.id }
            AppActionKind.OPEN_LINK -> if (action.id.startsWith("https://") || action.id.startsWith("mailto:")) host.openLink(action.id)
            AppActionKind.APP_UPDATE_CHECK, AppActionKind.APP_UPDATE_OPEN, AppActionKind.APP_UPDATE_ADD_REPO -> Unit
            AppActionKind.LOGGER_REFRESH -> runCatching { refreshLogger() }.onFailure { report(it.appMessage("connect_error")) }
            AppActionKind.LANGUAGE, AppActionKind.APPEARANCE -> {
                if (action.kind == AppActionKind.LANGUAGE && action.id in listOf("pl", "en", "zh", "ja")) state.update { it.copy(language = action.id) }
                if (action.kind == AppActionKind.APPEARANCE && action.id in listOf("SYSTEM", "LIGHT", "DARK")) { state.update { it.copy(appearance = action.id) }; host.setAppearance(action.id) }
                scope.launch { runCatching { saveConfiguration() }.onFailure { report(it.appMessage("library_change_error")) } }
            }
            else -> task { performBlocking(action) }
        }
    }
    private fun performBlocking(action: AppAction) {
        when(action.kind) {
            AppActionKind.AUTH_LOGIN, AppActionKind.BACKGROUND_SYNC -> failed(msg("not_applicable"))
            AppActionKind.SOURCE_SAVE, AppActionKind.SOURCE_MOVE, AppActionKind.SOURCE_ENABLE, AppActionKind.SOURCE_CHECK,
            AppActionKind.SOURCE_REMOVE, AppActionKind.SOURCE_RESTORE -> changeSource(action)
            AppActionKind.SOURCE_COLOR -> {
                check(action.id == CatalogSource.HUB || state.value.catalog?.sources?.any { it.id == action.id && !it.deleted } == true)
                sourceColors.set(action.id, action.value.takeIf(String::isNotEmpty)?.let(SourceColor::valueOf))
            }
            AppActionKind.HISTORY_RETENTION, AppActionKind.HISTORY_CLEAR, AppActionKind.QUEUE_REMOVE -> fleet.history(action)
            AppActionKind.DEVICE_COLOR, AppActionKind.DEVICE_ALIAS, AppActionKind.DEVICE_CHIP, AppActionKind.DEVICE_PAIR -> {
                refreshPorts()
                fleet.edit(action)
            }
            AppActionKind.QUEUE_ADD -> {
                refreshPorts()
                val (saved, image) = repository.load(action.value, hash = action.recovery?.first?.hash)
                image.requireMidiPlan()
                val entry = saved.entry
                check(state.value.revisionPackages().any { it.entry.key == entry.key && it.entry.sha256 == entry.sha256 }) {
                    failed(msg("local_package_changed"))
                }
                action.recovery?.let { request ->
                    request.checkFiles(saved to image) { repository.load(it, hash = request.next?.hash) }
                }
                fleet.enqueue(action, entry)
                report(msg("fleet_plan_count", state.value.jobs.count { it.outcome == JobOutcome.QUEUED }))
            }
            AppActionKind.QUEUE_START -> runQueue(action)
            AppActionKind.IMPORT_FIRMWARE -> {
                val file = action.discovered?.file() ?: (host as? PortableFiles ?: failed(msg("not_applicable")))
                    .pick(listOf("fwsc"), FirmwarePackage.MAX_SIZE) ?: return
                val entry = repository.importFirmware(file.data, state.value.catalog, file.name,
                    action.discovered?.origin(action.build) ?: file.name)
                if (action.discovered != null) report(msg("package_downloaded", entry.name, entry.version))
                else {
                    repository.saveSettings(repository.settings().copy(selectedId = entry.key))
                    report(msg("package_selected", entry.name, entry.version))
                    restoreSelection()
                }
            }
            AppActionKind.UNDO_REMOVE -> { removals.undo(); report(msg("library_ready")) }
            AppActionKind.CLEAR_DOWNLOADS -> {
                check(state.value.jobs.none { it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) }) {
                    failed(msg("fleet_package_pinned"))
                }
                removals.clear()
                repository.clearDownloads(); state.update { it.copy(ready = null) }; report(msg("downloads_cleared")) }
            AppActionKind.PORTS_REFRESH -> refreshPorts()
            AppActionKind.REFRESH -> {
                check(!state.value.offline) { failed(msg("offline_refresh_blocked")) }
                report(msg("checking_catalog")); refreshCatalog(AnalyticsInitiator.MANUAL); report(msg("library_ready"))
            }
            AppActionKind.OFFLINE -> { repository.saveSettings(repository.settings().copy(offline = action.id.toBooleanStrict())); publishLibrary(); report(msg(if (state.value.offline) "offline_enabled" else "online_enabled")) }
            AppActionKind.FAVORITE -> { val prefs = repository.settings(); val favorites = prefs.favorites.map { if (it.contains('/')) it else CatalogSource.key(CatalogSource.HUB, it) }.toSet(); repository.saveSettings(prefs.copy(favorites = if (action.id in favorites) favorites - action.id else favorites + action.id)) }
            AppActionKind.USE -> {
                val entry = repository.load(action.id).first.entry; repository.saveSettings(repository.settings().copy(selectedId = entry.key))
                state.update { it.copy(ready = entry) }; report(msg("package_selected", entry.name, entry.version))
            }
            AppActionKind.REMOVE -> { removals.remove(action.id); restoreSelection(); report(msg("package_removed")) }
            AppActionKind.DOWNLOAD -> analytics.measure(AnalyticsOperation.DOWNLOAD) {
                check(!state.value.offline) { failed(msg("download_offline_blocked")) }
                val entry = state.value.catalog?.entries?.singleOrNull { (it.id == action.id || it.key == action.id) && (action.value.isEmpty() || it.sha256 == action.value) } ?: failed(msg("download_stale"))
                report(msg("downloading_package", entry.name, entry.version)); downloadUnpinned(entry); restoreSelection(); report(msg("package_downloaded", entry.name, entry.version))
            }
            AppActionKind.UPDATE_ALL -> {
                check(!state.value.offline) { failed(msg("update_offline_blocked")) }
                val catalog = trackedRefresh(AnalyticsInitiator.MANUAL); check(catalog.fresh) { failed(msg("catalog_update_unavailable")) }; state.update { it.copy(catalog = catalog) }
                val updates = CatalogBrowser.updates(catalog, repository.list()); val errors = mutableListOf<AppText>(); var count = 0
                updates.forEachIndexed { i, entry -> report(msg("updating_package", i + 1, updates.size, entry.name)); try { analytics.measure(AnalyticsOperation.DOWNLOAD) { downloadUnpinned(entry) }; count++ } catch (failure: Exception) { errors += failure.appMessage("local_library_error") } }
                restoreSelection(); report(AppText.Joined(listOf(msg("packages_updated", count, updates.size)) + errors, "\n"))
            }
            AppActionKind.CONNECT -> analytics.measure(AnalyticsOperation.CONNECT) {
                stopMonitor(); val port = refreshPorts().singleOrNull { it.appPort().id == action.id } ?: failed(msg("usb_port_gone"))
                fleet.identify(port.continuityEndpoint(), null)
                state.update { it.copy(target = null, identity = null, chip = FlashChip.UNKNOWN, diagnostics = null, tools = null) }
                val identity = midi.open(port).use { FlashSession({ _, _ -> error("Identity never reconnects") }, { _, _ -> }).identify(it) }
                check(identity.reportedModel != null || identity.model == "ota-SMK37") { failed(msg("wrong_device_identity", identity)) }
                check(port in refreshPorts()) { failed(msg("usb_port_gone")) }
                fleet.identify(port.continuityEndpoint(), identity)
                state.update { it.copy(target = port.appPort(), identity = identity) }; report(msg("connected_only", port.label, identity))
            }
            AppActionKind.CHIP -> {
                refreshPorts()
                val port = state.value.target ?: return
                val device = state.value.fleet.singleOrNull { d -> d.endpoint?.let { "${it.id}:${it.generation}" } == port.id } ?: return
                fleet.edit(AppAction(AppActionKind.DEVICE_CHIP, device.id, action.id))
                state.update { it.copy(chip = FlashChip.valueOf(action.id)) }
            }
            AppActionKind.FLASH -> flash(action)
            AppActionKind.EXPERIMENTAL -> { val enabled = action.id.toBooleanStrict(); if (!enabled) stopMonitor(); state.update { it.copy(experimental = enabled) }; saveConfiguration(); refreshLogger() }
            AppActionKind.LOGGER_PORT -> {
                check(state.value.experimental && !monitor.monitorRunning)
                check(monitor.monitorPorts().any { it.id.toString() == action.id })
                state.update { it.copy(monitorSelected = if (action.id in it.monitorSelected) it.monitorSelected - action.id else it.monitorSelected + action.id) }
            }
            AppActionKind.LOGGER_TOGGLE -> {
                check(state.value.experimental)
                if (monitor.monitorRunning) stopMonitor()
                else if (visible.value) {
                    monitor.startMonitor(state.value.monitorSelected.map(String::toInt))
                    if (!visible.value) stopMonitor()
                }
                refreshLogger()
            }
            AppActionKind.LOGGER_CLEAR -> { monitor.midiLog.clear(); refreshLogger() }
            AppActionKind.LOGGER_EXPORT -> { check(state.value.experimental); host.exportText("midi-log-${epochMillis()}.txt", monitor.midiLog.snapshot().export()) }
            AppActionKind.TOOLS_MIDI_INFO -> midiTools(false)
            AppActionKind.TOOLS_MIDI_BACKUP -> midiTools(true)
            AppActionKind.TOOLS_INSPECT, AppActionKind.TOOLS_IMPORT, AppActionKind.TOOLS_READ, AppActionKind.TOOLS_PREPARE,
            AppActionKind.TOOLS_WRITE, AppActionKind.TOOLS_OPEN_EXPORT, AppActionKind.TOOLS_OPEN_IMPORT,
            AppActionKind.ROM_FILE, AppActionKind.EXPORT_LINUX, AppActionKind.RECOVERY_ENTER, AppActionKind.RECOVERY_BACKUP, AppActionKind.RECOVERY_PREPARE, AppActionKind.RECOVERY_WRITE, AppActionKind.RECOVERY_EXPORT -> failed(msg("not_applicable"))
            else -> Unit // Handled synchronously so reconnect selection can reach a blocked flash worker.
        }
    }
    private fun refreshLogger() {
        val snapshot = monitor.midiLog.snapshotIfChanged(revision)
        if (snapshot != null) revision = snapshot.revision
        state.update { it.copy(monitorPorts = monitor.monitorPorts().map { p -> AppPort(p.id.toString(), p.label) }, monitorRunning = monitor.monitorRunning,
            monitorRows = snapshot?.entries?.map { row -> LogRow(row.sequence, row.source, row.channel, row.type, row.line(true)) } ?: it.monitorRows,
            monitorStatus = snapshot?.let { log -> AppText.Joined(listOf(msg("logger_status", log.total, log.evicted, log.lostBytes), msg(if (monitor.monitorRunning) "logger_running" else "logger_stopped")), "\n") } ?: it.monitorStatus) }
    }
    private fun journal(hash: String, port: String, outcome: String) {
        storage.write("flash-session.json", buildJsonObject { put("sha256", hash); put("port", port); put("outcome", outcome) }.toString().encodeToByteArray())
    }
    private fun changeSource(action: AppAction) {
        state.update { it.copy(savedSourceId = null, sourceError = null) }
        try {
            when (action.kind) {
                AppActionKind.SOURCE_SAVE -> {
                    val config = checkNotNull(action.source)
                    check((config.authentication?.method ?: HttpAuthMethod.NONE) == HttpAuthMethod.NONE) { failed(msg("not_applicable")) }
                    val id = repository.saveSource(action.id, config.name, config.url, config.hours, config.packages,
                        config.artwork, config.provider, config.packageChips)
                    state.update { it.copy(savedSourceId = id) }
                }
                AppActionKind.SOURCE_MOVE -> repository.moveSource(action.id, action.value.toInt())
                AppActionKind.SOURCE_ENABLE -> repository.enableSource(action.id, action.value.toBooleanStrict())
                AppActionKind.SOURCE_CHECK -> repository.checkSource(action.id, state.value.experimental)
                AppActionKind.SOURCE_REMOVE -> repository.removeSource(action.id)
                AppActionKind.SOURCE_RESTORE -> repository.restoreSources()
                else -> error("Invalid source action")
            }
            val catalog = repository.cached()
            state.update { it.copy(catalog = catalog) }
            report(msg(if (action.kind == AppActionKind.SOURCE_SAVE) "source_saved" else "library_ready"))
            restoreSelection()
        } catch (failure: Exception) {
            state.update { it.copy(sourceError = failure.appMessage("library_change_error")) }
            throw failure
        }
    }

    private fun downloadUnpinned(entry: CatalogEntry) {
        check(!FleetPolicy.pinned(state.value.jobs, entry.key)) { failed(msg("fleet_package_pinned")) }
        repository.download(entry)
    }

    private fun midiTools(backup: Boolean) {
        stopMonitor()
        val files = host as? PortableFiles
        check(!backup || files != null)
        val port = refreshPorts().singleOrNull { it.appPort() == state.value.target } ?: failed(msg("usb_port_gone"))
        state.update { it.copy(diagnostics = null, tools = null, inspections = it.inspections.clearMemory()) }
        val session = foregroundSession.value
        fun active() = visible.value && foregroundSession.value == session
        check(active()) { failed(msg("flash_interrupted")) }
        val (info, result) = midi.open(port).use { link ->
            val client = MbootClient(link)
            val info = client.identify()
            info to if (backup) client.backup(info, state.value.identity, ::active,
                { report(msg("tools_reading"), it) }) else null
        }
        check(port in refreshPorts() && active()) { failed(msg("flash_interrupted")) }
        state.update { it.copy(diagnostics = info,
            inspections = it.inspections.memory(info, it.fleet.singleOrNull { d -> d.endpoint == port.continuityEndpoint() }),
            tools = result?.let { b -> ToolsView(b.hash, b.hash, info, b.analysis) }) }
        result?.let { checkNotNull(files).exportFile(it.filename, it.archive) }
        report(msg("tools_ready"))
    }

    private fun runQueue(action: AppAction) {
        val token = FleetPolicy.token(state.value.jobs)
        check(token.isNotEmpty() && token == action.id && token == action.confirmedHash && visible.value) {
            failed(msg("fleet_plan_changed"))
        }
        state.update { it.copy(queueRunning = true, queueStopping = false, progress = -1) }
        fun prepare(job: FlashJob): CatalogEntry {
            refreshPorts()
            check(FleetPolicy.ready(job, state.value.fleet.singleOrNull { it.id == job.deviceId })) {
                failed(msg("fleet_plan_changed"))
            }
            val (saved, image) = repository.load(job.packageKey, hash = job.recovery?.first?.hash)
            image.requireMidiPlan()
            val entry = saved.entry
            check(entry.sha256 == job.hash && entry.key == job.packageKey && !job.forceUnknown) {
                failed(msg("local_package_changed"))
            }
            job.recovery?.let { request ->
                request.checkFiles(saved to image) { repository.load(it, hash = request.next?.hash) }
            }
            InstallPolicy.block(job.expected, entry, job.chip, null, recovery = job.recovery != null)?.let { failed(it) }
            return entry
        }
        try {
            FleetPolicy.runPlan(state.value.jobs, { state.value.queueStopping || !visible.value },
                { job ->
                    prepare(job)
                    check(visible.value && !state.value.queueStopping) { failed(msg("flash_interrupted")) }
                    stopMonitor()
                    val port = refreshPorts().single { it.continuityEndpoint() == job.endpoint }
                    val actual = midi.open(port).use { FlashSession({ _, _ -> error("No reconnect") }, { _, _ -> }).identify(it) }
                    if (port !in refreshPorts() || !actual.sameAs(job.expected)) {
                        fleet.identify(job.endpoint, null)
                        state.update { it.copy(target = null, identity = null, chip = FlashChip.UNKNOWN, diagnostics = null, tools = null) }
                        failed(msg("flash_identity_changed"))
                    }
                }) { job ->
                val entry = prepare(job)
                if (state.value.queueStopping || !visible.value) return@runPlan
                val port = state.value.ports.single { it.id == "${job.endpoint.id}:${job.endpoint.generation}" }
                fleet.result(job, JobOutcome.RUNNING, "fleet_working")
                state.update { it.copy(target = port, diagnostics = null, tools = null, identity = job.expected, chip = job.chip, ready = entry, progress = -1) }
                var failurePhase: String? = "fleet_unconfirmed"
                try {
                    failurePhase = flash(AppAction(AppActionKind.FLASH, port.id, job.hash), job)
                } finally {
                    failurePhase?.let { phase ->
                        fleet.identify(job.endpoint, null)
                        state.update { it.copy(queueStopping = true) }
                        fleet.result(job, JobOutcome.UNCONFIRMED, phase)
                    }
                }
            }
        } finally {
            state.update { it.copy(queueRunning = false, queueStopping = false) }
            restoreSelection()
        }
    }

    // A null failure phase means that the post-reboot identity was verified.
    private fun flash(action: AppAction, job: FlashJob? = null): String? {
        stopMonitor(); val ports = refreshPorts()
        val snapshot = state.value; val target = snapshot.target ?: failed(msg("flash_missing_requirements"))
        val selected = snapshot.ready ?: failed(msg("flash_missing_requirements")); val identity = snapshot.identity ?: failed(msg("flash_missing_requirements"))
        check(target.id == action.id && selected.sha256 == action.value) { failed(msg("local_package_changed")) }
        val initialPort = ports.singleOrNull { it.appPort().id == target.id } ?: failed(msg("usb_port_gone"))
        val (saved, image) = repository.load(selected.key, hash = job?.recovery?.first?.hash)
        image.requireMidiPlan()
        check(saved.entry.sha256 == action.value) { failed(msg("local_package_changed")) }
        check((identity.instrumentModel == InstrumentModel.FM1 || job?.recovery != null) && !action.forceUnknown && snapshot.chip != FlashChip.UNKNOWN) { failed(msg("chip_not_supported")) }
        InstallPolicy.block(identity, saved.entry, snapshot.chip, null, recovery = job?.recovery != null)?.let { failed(it) }
        expired.value = false
        check(visible.value) { failed(msg("flash_interrupted")) }
        fun checkActive() = check(!expired.value) { failed(msg("flash_interrupted")) }
        state.update { it.copy(flashing = true, progress = -1, inspections = it.inspections.forget(initialPort.continuityEndpoint())) }
        val measurement = analytics.begin(AnalyticsOperation.FLASH)
        var analyticsPhase = AnalyticsStage.PREPARING
        val deadline = now() + FlashSession.MAX_SESSION_MS
        var before = ports
        try {
            check(job == null || !state.value.queueStopping) { failed(msg("flash_interrupted")) }
            host.setFlashing(true)
            checkActive()
            journal(image.sha256, target.id, "preparing")
            val session = FlashSession({ previous, _ ->
                checkActive()
                val gate = ReconnectGate(Endpoint(previous.id, "probe:${previous.id}", previous.generation), before.map { it.continuityEndpoint() })
                requestedPort.value = null
                state.update { it.copy(target = null, awaitingPort = true, candidates = emptyList(), identity = null, chip = FlashChip.UNKNOWN, diagnostics = null, tools = null) }
                analyticsPhase = AnalyticsStage.RECONNECTING
                report(msg("ios_reconnect"))
                val reconnectDeadline = minOf(deadline, now() + 180000)
                var chosen: ProbePort? = null
                while (now() < reconnectDeadline && chosen == null) {
                    checkActive()
                    val current = midi.devices()
                    check(gate.valid(current.map { it.continuityEndpoint() })) { failed(msg("fleet_continuity_lost")) }
                    val eligible = gate.candidates(current.map { it.continuityEndpoint() })
                    val candidates = current.filter { it.continuityEndpoint() in eligible }
                    state.update { it.copy(candidates = candidates.map { it.appPort() }) }
                    val requested = requestedPort.value.takeIf { visible.value }
                    chosen = candidates.singleOrNull { it.appPort().id == requested }
                    if (requested != null && chosen == null) requestedPort.compareAndSet(requested, null)
                    if (chosen == null) pause(200)
                }
                val port = chosen ?: failed(msg("reconnect_timeout"))
                before = midi.devices()
                check(port in before && port.continuityEndpoint() in gate.candidates(before.map { it.continuityEndpoint() })) { failed(msg("usb_port_gone")) }
                checkActive()
                check(visible.value && now() < reconnectDeadline) { failed(msg("reconnect_timeout")) }
                state.update { it.copy(target = port.appPort(), awaitingPort = false, candidates = emptyList()) }
                midi.open(port)
            }, { text, progress ->
                analyticsStage(text)?.let { analyticsPhase = it }
                if (text == msg("flash_stage_verify") || text == msg("flash_stage_write")) journal(image.sha256, target.id, if (text == msg("flash_stage_write")) "writing" else "verification")
                if (progress < 100) {
                    if (job != null && text is AppText.Resource) fleet.progress(text.key, progress)
                    report(text, progress)
                }
            }, pause = { delay -> pause(delay); checkActive() }, now = now, validate = { checkActive() })
            checkActive()
            val installed = session.flash(image, midi.open(initialPort), identity, recovery = job?.recovery)
            // Closing the final link can race a topology change that recycles its ID.
            val finalPort = state.value.target
            val final = refreshPorts().singleOrNull { it.appPort() == finalPort } ?: failed(msg("usb_port_gone"))
            check(ports.filterNot { it == initialPort }.all { peer -> peer in before && peer.appPort() in state.value.ports }) {
                failed(msg("fleet_continuity_lost"))
            }
            if (job != null) fleet.rebind(job, final.continuityEndpoint(), installed)
            checkActive()
            journal(image.sha256, target.id, "confirmed"); state.update { it.copy(identity = installed) }
            if (job != null) fleet.result(job, JobOutcome.CONFIRMED, "flash_completed", 100)
            report(msg("flash_completed", installed), 100)
            measurement.complete()
            return null
        } catch (failure: Exception) {
            state.update { it.copy(target = null, identity = null, chip = FlashChip.UNKNOWN, diagnostics = null, tools = null) }
            measurement.complete(false, analyticsError(failure), analyticsPhase)
            val reason = failure.appMessage("flash_result_unknown")
            report(msg("flash_unconfirmed", reason))
            return (reason as? AppText.Resource)?.key?.takeIf { it in RecoveryAssistant.refusals } ?: "fleet_unconfirmed"
        }
        finally {
            requestedPort.value = null
            state.update { it.copy(flashing = false, awaitingPort = false, candidates = emptyList()) }
            host.setFlashing(false)
            runCatching { refreshPorts() }.onFailure { logEvent("PORTS", it.toString(), "ERROR") }
        }
    }
}
