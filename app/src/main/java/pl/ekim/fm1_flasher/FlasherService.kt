package pl.ekim.fm1_flasher

import android.app.*
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContentResolver
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.*
import java.io.File
import kotlin.concurrent.withLock
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

internal fun Context.flashNotification(text: AppText): Notification {
    val localized = AppLanguage.wrap(this)
    val open = PendingIntent.getActivity(this, 0, Intent(this, ComposeActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    return Notification.Builder(this, "flash").setSmallIcon(R.drawable.ic_app)
        .setContentTitle(localized.s(R.string.notification_title))
        .setContentText(localized.resolve(text)).setContentIntent(open).setOngoing(true).build()
}

data class UiState(
    val liveSynth: LiveView? = null,
    val sounds: List<SoundBank> = emptyList(), val recentSound: String? = null,
    val bankPreview: BankPreview? = null,
    val bankBackup: BankBackup? = null,
    val bankProgress: BankProgress? = null,
    val banks: BankLibraryView? = null,
    val sourceColors: Map<String, SourceColor> = emptyMap(),
    val fleet: List<FleetDevice> = emptyList(), val jobs: List<FlashJob> = emptyList(),
    val undoAvailable: Boolean = false, val queueRunning: Boolean = false, val queueStopping: Boolean = false,
    val browse: Map<String, String>? = null,
    val backgroundSync: Boolean = false,
    val experimental: Boolean = false,
    val recoveryPlan: RecoveryPlan? = null,
    val recoveryBackups: List<RecoveryBackup> = emptyList(),
    val devices: List<UsbMidi> = emptyList(),
    val target: UsbMidi? = null,
    val identity: FirmwareIdentity? = null,
    val inspections: InspectionLog = InspectionLog(),
    val diagnostics: DeviceDiagnostics? = null, val tools: ToolsView? = null,
    val chip: FlashChip = FlashChip.UNKNOWN,
    val catalog: Catalog? = null,
    val downloads: List<LocalPackage> = emptyList(),
    val instrumentSets: List<InstrumentSet> = emptyList(),
    val setsDamaged: Boolean = false,
    val revisions: List<FirmwareRevision> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val offline: Boolean = false,
    val refreshingCatalog: Boolean = false,
    val ready: CatalogEntry? = null,
    val status: AppText = msg(R.string.loading_catalog),
    val busy: Boolean = true,
    val flashing: Boolean = false,
    val progress: Int = -1,
    val awaitingPort: Boolean = false,
    val reconnectCandidates: List<UsbMidi> = emptyList(),
    val automaticReconnect: UsbMidi? = null,
    val logs: List<AppText> = emptyList(),
)

class FlasherService : Service() {
    inner class LocalBinder : Binder() { val service get() = this@FlasherService }
    private val sourceColors by lazy { SourceColors(AndroidStorage(filesDir)) }
    private val analytics get() = AndroidAnalytics.get(this)
    private val binder = LocalBinder()
    private val main = Handler(Looper.getMainLooper())
    private val worker = FlasherWorker()
    private lateinit var operationLogger: AndroidOperationLogger
    fun recordEvent(event: String, message: String = "", level: String = "INFO") {
        if (::operationLogger.isInitialized) operationLogger.record(event, message, level)
    }
    fun recordAction(action: AppAction) {
        if (action.kind !in listOf(AppActionKind.LOG_CLEAR, AppActionKind.LOGGER_REFRESH)) recordEvent("ACTION_${action.kind}")
    }
    fun recordFailure(failure: Throwable) { recordEvent("ERROR", "${failure.javaClass.simpleName}: ${resolve(failure.appMessage(R.string.library_change_error))}", "ERROR") }
    fun clearOperationLog() {
        if (!state.experimental || state.busy) return
        operationLogger.execute { operations ->
            runCatching { operations.clear() }.onSuccess {
                update { it.copy(logs = emptyList(), status = msg("operation_log_cleared")) }
            }.onFailure { status(failureText(it, R.string.library_change_error)) }
        }
    }
    fun exportOperationLog(uri: android.net.Uri) {
        if (!state.experimental || state.busy) return
        operationLogger.execute { operations ->
            runCatching { checkNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(operations.export()) } }
                .onSuccess { status(msg("operation_log_saved")) }
                .onFailure { status(failureText(it, R.string.logger_save_failed)) }
        }
    }
    private val listeners = CopyOnWriteArraySet<(UiState) -> Unit>()
    private val resumePort = LinkedBlockingQueue<Endpoint>(1)
    lateinit var monitor: MidiMonitor
        private set
    private lateinit var midi: AndroidMidi
    private lateinit var database: CatalogDatabase
    private lateinit var repository: CatalogRepository
    private lateinit var credentials: SourceCredentialStore
    private lateinit var oauth: OAuthManager
    private data class ToolPlan(val token: String, val backup: RecoveryBackup, val plan: FlashWritePlan,
        val deviceName: String, val deviceId: Int, val epoch: Long, val source: RomSource)
    @Volatile private var toolPlan: ToolPlan? = null
    private lateinit var recoveryStore: RecoveryStore
    private lateinit var library: LocalLibrary
    private data class RemovedPackage(val entry: CatalogEntry, val raw: ByteArray, val sounds: ByteArray?)
    private var removedPackage: RemovedPackage? = null
    private lateinit var fleet: FleetStore
    @Volatile private var stopQueue = false
    @Volatile private var activeGate: ReconnectGate? = null
    @Volatile private var activeJob: String? = null
    private val continuityLock = Any()
    @Volatile private var romGeneration = 0L
    private var usbGeneration = 0L
    private val usbEpochs = mutableMapOf<String, Long>()
    @Synchronized fun usbEpoch(path: String): Long = usbEpochs.getOrPut(path) { ++usbGeneration }
    internal val panel: PanelSession = PanelSession({ finish ->
        main.post {
            finish()
            panelFailure()
        }
    }) { route, running, receive ->
        val usb = getSystemService(UsbManager::class.java)
        midi.openPanel(checkNotNull(manager), main, route, {
            running() && uiVisible && state.experimental && !state.flashing &&
                usb.deviceList[route.usbPath]?.let { usb.hasPermission(it) } == true &&
                route in panelRoutes(route.endpoint) && running()
        }, receive)
    }

    private fun panelFailure() {
        panel.state.value.error?.let { status(msg(it)) }
    }

    internal fun panelRoutes(endpoint: Endpoint): List<PanelRoute> {
        val snapshot = state
        if (!snapshot.experimental || snapshot.devices.none { it.endpoint == endpoint } ||
            snapshot.fleet.any { it.endpoint?.usbPath == endpoint.usbPath && it.identity?.isLoader == true } ||
            snapshot.target?.endpoint?.usbPath == endpoint.usbPath && snapshot.identity?.isLoader == true)
            return emptyList()
        return midi.routes(endpoint, usbEpoch(endpoint.usbPath))
    }

    internal fun requestPanel(device: FleetDevice, route: PanelRoute, mode: PanelMode,
                              profile: PanelMidiProfile?, permission: (UsbDevice, Long) -> Unit) {
        if (hub.busy || !uiVisible || state.busy || state.flashing || state.queueRunning) {
            panel.reject("midi_busy")
            return
        }
        val live = state.fleet.singleOrNull { it.id == device.id && it.endpoint == route.endpoint }
        val usb = state.devices.singleOrNull { it.endpoint == route.endpoint }?.usb
        if (live == null || usb == null || live.model != null && live.model != device.model ||
            route !in panelRoutes(route.endpoint)) {
            panel.reject("usb_port_gone")
            return
        }
        val token = panel.reserve(live.copy(model = device.model), route, mode, profile) ?: return
        // Preserve the worker across the brief gap between Activity bindings on rotation.
        startService(Intent(this, FlasherService::class.java).setAction("PANEL"))
        monitor.stop()
        permission(usb, token)
    }

    internal fun stopPanelThen(next: () -> Unit) {
        if (hub.busy) { status(msg(R.string.midi_busy)); return }
        panel.stop { if (hub.busy) status(msg(R.string.midi_busy)) else next() }
    }

    internal lateinit var hub: HubCoordinator
        private set

    private val usbEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java) ?: return
            if (ChipDetector.supports(device)) {
                romGeneration++
                toolPlan = null
                update { it.copy(inspections = it.inspections.clearRom(), tools = it.tools?.copy(token = null, romSession = null)) }
            }
            if (intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                synchronized(this@FlasherService) { usbEpochs[device.deviceName] = ++usbGeneration }
                synchronized(continuityLock) { activeGate?.removedPath(device.deviceName) }
                panel.removed(device.deviceName)
                midi.removedPath(device.deviceName)
                hub.refresh()
                toolPlan = null
                update { it.copy(diagnostics = null, inspections = it.inspections.clearMemory(), tools = it.tools?.copy(token = null)) }
            }
            recordEvent(intent.action.orEmpty(), device.deviceName)
            refreshDevices()
        }
    }
    private lateinit var journal: FlashJournal
    private var manager: MidiManager? = null
    @Volatile private var libraryReady = false
    @Volatile private var uiVisible = false
    @Volatile private var refreshWhenIdle = false
    @Volatile var state = UiState()
        private set

    private val callback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(info: MidiDeviceInfo) {
            if (info.type != MidiDeviceInfo.TYPE_USB) return
            bankFlow?.cancel()
            midi.added(info.id)
            refreshDevices()
            hub.refresh()
        }
        override fun onDeviceRemoved(info: MidiDeviceInfo) {
            if (info.type != MidiDeviceInfo.TYPE_USB) { hub.removed(info.id); return }
            bankFlow?.cancel()
            synchronized(continuityLock) { state.devices.filter { it.info.id == info.id }.forEach { activeGate?.removed(it.endpoint) } }
            panel.removed(info.id)
            midi.removed(info.id)
            hub.refresh()
            monitor.removed(info.id)
            refreshDevices()
            if (!state.flashing && state.target?.info?.id == info.id) {
                update { it.copy(target = null, identity = null, chip = FlashChip.UNKNOWN) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        operationLogger = AndroidOperationLogger.get(this)
        recordEvent("SERVICE_STARTED", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        state = state.copy(experimental = getSharedPreferences("features", MODE_PRIVATE).getBoolean("experimental", false))
        manager = getSystemService(MidiManager::class.java)
        midi = AndroidMidi(manager, main)
        monitor = MidiMonitor(manager, getSystemService(UsbManager::class.java), main)
        hub = HubCoordinator(this,main,manager,midi) {
            uiVisible && state.experimental && !state.busy && !state.flashing && !state.queueRunning &&
                !monitor.running && panel.state.value.phase == PanelPhase.OFF && bankFlow == null
        }
        database = CatalogDatabase.get(this)
        credentials = SourceCredentialStore(this)
        oauth = OAuthManager(credentials)
        repository = CatalogRepository(database)
        recoveryStore = RecoveryStore(File(filesDir, "recovery"))
        library = LocalLibrary(File(filesDir, "library"), database)
        registerReceiver(usbEvents, IntentFilter().apply { addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }, RECEIVER_NOT_EXPORTED)
        journal = FlashJournal(File(filesDir, "flash-session.json"))
        manager?.registerDeviceCallback(MidiManager.TRANSPORT_MIDI_BYTE_STREAM, mainExecutor, callback)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("flash", AppLanguage.wrap(this).s(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW))
        startService(Intent(this, FlasherService::class.java).setAction("LIBRARY"))
        execute {
            try {
                fleet = FleetStore(File(filesDir, "fleet.json"))
                refreshDevices()
                database.migrate(filesDir)
                libraryReady = true
                CatalogSyncWorker.schedule(this, database.setting("background") == "true" && !database.settings().offline)
                File(filesDir, "previews").deleteRecursively()
                publishLibrary()
                runCatching { bankController.view() }.onSuccess { view -> update { it.copy(banks = view) } }
                val copies = soundLibrary.list()
                update { it.copy(recoveryBackups = recoveryStore.list(), sounds = copies) }
                val cached = repository.cached()
                if (cached.entries.isNotEmpty()) {
                    update { it.copy(catalog = cached) }
                    status(msg(R.string.library_ready))
                } else status(msg(R.string.catalog_missing))
                restoreSelection()
                if (journal.unresolved(fleet.confirmedJobId) || fleet.jobs.any { it.outcome == JobOutcome.UNCONFIRMED }) status(msg(R.string.flash_interrupted))
                if (fleet.loadFailed) status(msg("fleet_storage_error"))
            } catch (failure: Exception) { status(failureText(failure, R.string.library_read_error)) }
            finally { finishLibraryTask() }
        }
    }

    override fun onBind(intent: Intent) = binder
    fun observe(listener: (UiState) -> Unit) {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("flash", AppLanguage.wrap(this).s(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW))
        if (state.flashing) getSystemService(NotificationManager::class.java).notify(1, flashNotification(state.status))
        listeners += listener; listener(state)
    }
    fun unobserve(listener: (UiState) -> Unit) { listeners -= listener }

    @Synchronized private fun update(transform: (UiState) -> UiState) {
        state = transform(state)
        val snapshot = state
        main.post { listeners.forEach { it(snapshot) } }
    }

    private fun status(text: AppText, progress: Int = -1) {
        if (state.status == text && state.progress == progress) return
        recordEvent((text as? AppText.Resource)?.key ?: "STATUS", "${resolve(text)}; progress=$progress")
        update { it.copy(status = text, progress = progress, logs = (it.logs + text).takeLast(100)) }
        if (state.flashing) getSystemService(NotificationManager::class.java).notify(1, flashNotification(text))
    }

    private fun failureText(failure: Throwable, fallback: Int): AppText {
        recordFailure(failure)
        return failure.appMessage(fallback)
    }
    private fun execute(action: () -> Unit) = worker.execute(action)

    private fun permittedReadings(devices: List<UsbMidi>): (InspectionLog) -> InspectionLog {
        val usb = getSystemService(UsbManager::class.java)
        val ports = devices.filter { usb.hasPermission(it.usb) }.map { it.endpoint }
        val rom = usb.deviceList.values.filter(ChipDetector::supports).singleOrNull()
        val romGranted = rom != null && usb.hasPermission(rom)
        if (!romGranted && toolPlan != null) invalidateToolPlan()
        return { log -> (if (romGranted) log else log.clearRom()).retain(ports) }
    }

    fun refreshDevices() {
        val devices = midi.devices()
        if (state.devices.map { it.endpoint } != devices.map { it.endpoint }) recordEvent("MIDI_PORTS_CHANGED", devices.joinToString { it.endpoint.toString() })
        synchronized(continuityLock) { activeGate?.observe(devices.map { it.endpoint }); activeGate?.observeUsb(getSystemService(UsbManager::class.java).deviceList.keys) }
        // Keep transition candidates out of the registry until explicitly bound by the session.
        val retain = permittedReadings(devices)
        update { it.copy(devices = devices, inspections = retain(it.inspections)) }
        if (!state.flashing) execute {
            if (::fleet.isInitialized && !state.flashing) {
                runCatching { fleet.attach(midi.devices().map { it.endpoint }) }
                    .onFailure { status(failureText(it, R.string.library_read_error)) }
                publishFleet()
            }
        }
    }
    private fun publishFleet() { update { it.copy(fleet = fleet.devices, jobs = fleet.jobs) } }
    fun configureDevice(id: String, alias: String? = null, chip: FlashChip? = null, color: Int? = null) {
        if (state.busy) return
        libraryTask { fleet.configure(id, alias, chip, color); publishFleet() }
    }
    fun pairDevice(oldId: String, liveId: String) {
        if (state.busy) return
        libraryTask { fleet.pair(oldId, liveId); publishFleet() }
    }
    fun analysisBackup(id: String): PickedFile {
        val backup = recoveryStore.list().singleOrNull { it.id == id && !it.dataOnly }
            ?: failed(msg("recovery_backup_corrupt"))
        return PickedFile("$id.bin", recoveryStore.load(backup))
    }

    fun editWatch(edit: WatchEdit) = libraryTask { database.editWatch(edit) }

    fun editSet(item: InstrumentSet, delete: Boolean) = libraryTask {
        library.archive.sets.edit(item, delete)
    }

    fun checkBank(bank: SetBank) {
        if (bank.dx) {
            val ref = bankController.library.list().single { SetBank.dx(it) == bank.copy(slot = 0) }
            bankController.library.load(ref)
            return
        }
        val sound = soundLibrary.inspect(bank.id).first
        check(sound.missingTables.isEmpty() && bank.copy(slot = 0) in SetBank.choices(sound))
    }

    fun editRevision(entry: CatalogEntry, edit: RevisionEdit) = libraryTask {
        check(!FleetPolicy.pinned(fleet.jobs, entry.key)) { failed(msg("fleet_package_pinned")) }
        library.editRevision(entry, edit)
    }

    fun analysisFile(entry: CatalogEntry): PickedFile = CatalogOperations.lock.withLock {
        library.analysisFile(entry, repository.cached())
    }

    fun inspectMidi(entry: CatalogEntry): SmartFlash = CatalogOperations.lock.withLock {
        val image = library.load(entry.key, repository.cached(), entry.sha256).second
        check(image.sha256 == entry.sha256 && image.identity.toString() == entry.product) { failed(msg("local_package_changed")) }
        image.smartFlash ?: failed(msg("ufw_missing_images"))
    }

    fun enqueue(id: String, packageKey: String, forceUnknown: Boolean = false, confirmedHash: String = "",
                recovery: RecoveryRequest? = null) {
        if (state.busy) return
        libraryTask {
            val (saved, image) = library.load(packageKey, repository.cached(), recovery?.first?.hash)
            val device = fleet.devices.single { it.id == id }
            image.requireMidiPlan(device.identity ?: failed(msg("flash_missing_requirements")), device.oldChipUpdater)
            val entry = saved.entry
            check((!forceUnknown && confirmedHash.isEmpty()) || entry.sha256 == confirmedHash) { failed(msg("local_package_changed")) }
            recovery?.checkFiles(saved to image) { library.load(it, repository.cached(), recovery.next?.hash) }
            fleet.enqueue(id, entry, forceUnknown, recovery)
            publishFleet()
        }
    }
    fun cancelJob(id: String) { if (!state.queueRunning) libraryTask { fleet.cancel(id); publishFleet() } }
    val historyRetentionMillis: Long?
        get() = if (::fleet.isInitialized) fleet.historyRetentionMillis else FleetStore.DEFAULT_HISTORY_RETENTION_MILLIS
    fun setHistoryRetention(retentionMillis: Long?) = libraryTask {
        fleet.setHistoryRetention(retentionMillis); publishFleet()
    }
    fun clearHistory() = libraryTask { fleet.clearHistory(); publishFleet() }
    fun stopQueue() { stopQueue = true; update { it.copy(queueStopping = true) } }


    private fun hasNetwork(): Boolean {
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun onAppOpened() {
        recordEvent("APP_FOREGROUND")
        val retain = permittedReadings(state.devices)
        update { it.copy(inspections = retain(it.inspections)) }
        uiVisible = true
        if (hub.busy) return
        if (state.busy) { refreshWhenIdle = true; return }
        refreshWhenIdle = false
        libraryTask {
            if (CatalogRefreshPolicy.shouldRefresh(library.settings().offline, hasNetwork(), database.sources(), System.currentTimeMillis())) trackedCatalog(AnalyticsInitiator.AUTOMATIC)
            publishLibrary()
            restoreSelection()
        }
    }

    fun setExperimental(enabled: Boolean) {
        if (state.busy) return
        getSharedPreferences("features", MODE_PRIVATE).edit().putBoolean("experimental", enabled).apply()
        if (!enabled) bankFlow?.cancel()
        if (!enabled) { hub.stop(); panel.stop(); monitor.stop() }
        toolPlan = null
        update { it.copy(experimental = enabled, recoveryPlan = null, tools = it.tools?.copy(token = null)) }
    }

    fun toggleMonitor() = stopPanelThen { if (uiVisible) toggleMonitorStopped() }

    private fun toggleMonitorStopped() {
        if (!state.experimental) return
        if (monitor.running) {
            monitor.stop()
            if (!state.busy) stopSelf()
        } else if (!state.busy && !state.flashing) {
            startService(Intent(this, FlasherService::class.java).setAction("MONITOR"))
            monitor.start()
            if (!monitor.running) stopSelf()
        }
    }

    fun onAppClosed() {
        liveFlow?.stop()
        hub.stop()
        panel.stop()
        bankFlow?.cancel()
        recordEvent("APP_BACKGROUND")
        uiVisible = false; refreshWhenIdle = false; monitor.stop()
        if (!state.busy && !hub.busy) stopSelf()
    }

    private fun finishLibraryTask(completion: (() -> Unit)? = null) {
        main.post {
            if (!hub.busy && !monitor.running && panel.state.value.phase == PanelPhase.OFF) stopSelf()
            update { it.copy(busy = false, refreshingCatalog = false) }
            completion?.invoke()
            checkDeferredRefresh()
        }
    }

    private fun checkDeferredRefresh() {
        main.post {
            if (uiVisible && refreshWhenIdle) { refreshWhenIdle = false; onAppOpened() }
        }
    }

    fun refreshCatalog() {
        if (!libraryReady) return
        if (state.busy) return
        if (state.offline) { status(msg(R.string.offline_refresh_blocked)); return }
        if (!hasNetwork()) { status(msg(R.string.no_network_preserved)); return }
        startService(Intent(this, FlasherService::class.java).setAction("LIBRARY"))
        update { it.copy(busy = true, refreshingCatalog = true) }
        status(msg(R.string.checking_catalog))
        execute { loadCatalog() }
    }

    private fun trackedCatalog(initiator: AnalyticsInitiator = AnalyticsInitiator.MANUAL, sourceId: String? = null, manualRefresh: Boolean = false): Catalog {
        val measurement = analytics.begin(AnalyticsOperation.CATALOG, initiator)
        try { return repository.load(sourceId = sourceId, manualExperimental = manualRefresh && state.experimental).also { measurement.complete(it.fresh, if (it.fresh) AnalyticsError.NONE else AnalyticsError.OTHER) } }
        catch (failure: Exception) { measurement.complete(false, analyticsError(failure)); throw failure }
    }
    private fun loadCatalog() {
        try {
            val catalog = trackedCatalog(manualRefresh = true)
            update { it.copy(catalog = catalog) }
            restoreSelection()
            val updates = CatalogBrowser.updates(catalog, state.downloads).size
            status(if (catalog.fresh) msg(R.string.catalog_checked, updates)
                else msg(R.string.catalog_stale_local_ready))
        } catch (failure: Exception) { status(failureText(failure, R.string.catalog_read_error)) }
        finally { finishLibraryTask() }
    }

    fun setChip(chip: FlashChip) {
        if (!state.busy && state.target != null && state.identity != null) {
            fleet.devices.singleOrNull { it.endpoint == state.target?.endpoint }?.let { fleet.configure(it.id, chip = chip) }
            update { it.copy(chip = chip) }; publishFleet()
        }
    }

    fun connect(id: Int) {
        val endpoint = state.devices.singleOrNull { it.info.id == id }?.endpoint ?: return
        stopPanelThen { identify(endpoint) }
    }

    private data class Identification(val identity: FirmwareIdentity, val oldChipUpdater: Boolean,
                                      val memory: DeviceDiagnostics?, val shrubVersion: String?)

    private fun identify(endpoint: Endpoint) {
        if (state.busy) return
        val target = midi.devices().singleOrNull { it.endpoint == endpoint } ?: return
        monitor.stop()
        startService(Intent(this, FlasherService::class.java).setAction("LIBRARY"))
        invalidateToolPlan()
        update { it.copy(busy = true, target = target, identity = null, chip = FlashChip.UNKNOWN,
            inspections = it.inspections.forget(endpoint)) }
        execute {
            val measurement = analytics.begin(AnalyticsOperation.CONNECT)
            try {
                val (identity, oldChipUpdater, probe, shrubVersion) = midi.open(target).use { link ->
                    val session = FlashSession({ _, _ -> failed(msg(R.string.not_applicable)) }, { _, _ -> })
                    val id = session.identify(link)
                    Identification(id, SmartFlash.oldChipUpdater(id, link), MbootClient(link).probeFm1(id),
                        session.probeShrub(link, id))
                }
                check(identity.reportedModel != null || identity.model == "ota-SMK37") { failed(msg(R.string.wrong_device_identity, identity)) }
                check(midi.devices().any { it.endpoint == endpoint } &&
                    getSystemService(UsbManager::class.java).hasPermission(target.usb)) { failed(msg("usb_port_gone")) }
                fleet.identify(target.endpoint, identity, midi.unitSerial(target), oldChipUpdater, probe?.flashId, shrubVersion)
                publishFleet()
                val identified = fleet.devices.single { it.endpoint == endpoint }
                update { snapshot ->
                    if (snapshot.devices.none { it.endpoint == endpoint }) snapshot
                    else {
                        val readings = snapshot.inspections.midi(identified)
                        snapshot.copy(identity = identity, chip = identified.chip, diagnostics = probe,
                            inspections = if (probe == null) readings else readings.memory(probe, identified))
                    }
                }
                status(msg(R.string.connected_only, target.usb.deviceName, identity))
                measurement.complete()
            } catch (failure: Exception) {
                measurement.complete(false, analyticsError(failure))
                update { it.copy(target = null, identity = null) }
                status(failureText(failure, R.string.connect_error))
            } finally { finishLibraryTask() }
        }
    }

    fun invalidateToolPlan() {
        toolPlan = null
        update { it.copy(tools = it.tools?.copy(token = null)) }
    }

    private fun publishLibrary() {
        val settings = library.settings()
        analytics.setOffline(settings.offline)
        val catalog = repository.cached()
        val downloads = library.list().map { saved ->
            if (catalog?.renamedOffer(saved.entry) == null) saved
            else saved.copy(entry = runCatching { LocalLibrary.localFlashEntry(saved.entry, catalog) }
                .getOrElse { saved.entry.copy(chip = "unsupported") })
        }
        val sets = runCatching { library.archive.sets.list() }
        val revisions = library.archive.list()
        update { it.copy(sourceColors = sourceColors.load(), downloads = downloads, revisions = revisions, instrumentSets = sets.getOrDefault(emptyList()), setsDamaged = sets.isFailure, favorites = settings.favorites, offline = settings.offline,
            catalog = catalog, backgroundSync = database.setting("background") == "true", browse = database.browseSettings()) }
        if (library.problems.isNotEmpty()) status(AppText.Joined(library.problems.toList()))
        if (library.settingsRepaired) status(msg(R.string.settings_repaired))
    }

    private fun restoreSelection() {
        update { it.copy(ready = null) }
        val selected = library.settings().selectedId
        if (selected != null) {
            try {
                val ready = library.romEntry(selected, state.catalog)
                update { it.copy(ready = ready) }
            }
            catch (failure: Exception) { status(msg(R.string.choose_package_again, failureText(failure, R.string.local_library_error))) }
        }
    }

    private fun libraryTask(message: AppText? = null, completion: (() -> Unit)? = null, action: () -> Unit) {
        if (!libraryReady) return
        if (state.busy) return
        startService(Intent(this, FlasherService::class.java).setAction("LIBRARY"))
        update { it.copy(busy = true) }
        if (message != null) status(message)
        execute {
            try { action() }
            catch (failure: Exception) { status(failureText(failure, R.string.library_change_error)) }
            finally {
                runCatching { publishLibrary() }.onFailure { status(failureText(it, R.string.local_library_error)) }
                finishLibraryTask(completion)
            }
        }
    }

    fun sendBanks(request: BankTransferRequest) = bankOperation(request.device, request.bank, reading = false,
        current = { request.current(state.fleet, state.jobs, state.downloads) }) { session, link ->
        val bytes = if (request.custom == null) library.loadSounds(request.bank.firmwareHash) else null
        val result = session.sendBanks(link, request, bytes) { copy ->
            val label = if (request.bank.smkEditor) request.bank.product else "SHRUB"
            val saved = soundLibrary.save("$label · ${System.currentTimeMillis()}", copy)
            check(soundLibrary.bytes(saved.id).contentEquals(copy))
            update { it.copy(sounds = listOf(saved) + it.sounds) }
        }
        status(msg(result.key), 100)
    }

    fun readBanks(request: BankReadRequest) = bankOperation(request.device, request.bank, reading = true,
        current = { state.bankBackup == null && request.current(state.fleet, state.jobs) }) { session, link ->
        val backup = session.readBanks(link, request)
        try {
            saveSound(backup.filename.substringBeforeLast('.'), backup.bytes(), capture = true)
        } catch (failure: Exception) {
            recordFailure(failure)
            update { it.copy(bankBackup = backup, recentSound = null) }
            status(msg("banks_ready"), 100)
        }
    }

    private val soundLibrary by lazy { SoundLibrary(File(filesDir, "sound-copies")) }

    private fun saveSound(name: String, data: ByteArray, capture: Boolean = false) {
        val copy = soundLibrary.save(name, data)
        update { it.copy(sounds = listOf(copy) + it.sounds, recentSound = if (capture) copy.id else null) }
        status(msg("sound_saved"))
    }

    fun importSound(uri: android.net.Uri, firmware: FirmwareSounds) = libraryTask {
        val data = try {
            require(uri.scheme == ContentResolver.SCHEME_CONTENT)
            val raw = checkNotNull(contentResolver.openInputStream(uri)).use { BackupImport.bounded(it, UserBank.FILE_LIMIT) }
            SoundBank.importBytes(raw, firmware)
        } catch (_: Exception) { failed(msg("banks_invalid_file")) }
        val name = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull().orEmpty().substringBeforeLast('.')
        saveSound(name, data)
    }

    fun copyFactorySounds(hash: String) = libraryTask {
        val firmware = FirmwareSounds.forFirmware(hash)
        require(firmware == FirmwareSounds.INFEKT || firmware == FirmwareSounds.SUPER16)
        val pack = state.downloads.first { it.entry.sha256 == hash && it.soundsAvailable }
        val raw = library.loadSounds(hash)
        require(UserBank.parse(raw).firmware == firmware)
        saveSound("${pack.entry.name} ${pack.entry.version}", raw)
    }

    fun newJr106() = libraryTask { saveSound("Jr-106", UserBank.newJr106Bank()) }

    fun newJpt8() = libraryTask { saveSound("JPT-8", UserBank.newJpt8Bank()) }

    fun newShrub() = libraryTask { saveSound("SHRUB", UserBank.newShrubBank()) }

    fun migrateSounds(plan: SoundMigration, name: String) = libraryTask {
        val copy = try {
            soundLibrary.migrate(plan, name)
        } catch (_: Exception) {
            failed(msg("sm_failed"))
        }
        update { it.copy(sounds = listOf(copy) + it.sounds, recentSound = copy.id) }
        status(msg("sm_verified"))
    }

    fun editSound(action: AppAction) = libraryTask {
        val base = state.sounds.single { it.id == action.id }
        require(action.value.isNotBlank())
        val draft = SoundDraft(base, state.sounds, action.soundEdits)
        val data = draft.encode(action.value, soundLibrary::load)
        val slot = action.presetSlot
        if (slot == null) saveSound(action.value, data)
        else saveSound(draft.voices.getValue(slot).name.ifBlank { base.name }, UserBank.parse(data).extractPreset(slot))
    }

    fun removeSound(id: String) = libraryTask {
        check(state.sounds.any { it.id == id })
        soundLibrary.delete(id)
        update { it.copy(sounds = it.sounds.filterNot { copy -> copy.id == id },
            recentSound = it.recentSound?.takeUnless { recent -> recent == id }) }
        status(msg("library_ready"))
    }

    fun previewSound(id: String, device: FleetDevice) = libraryTask {
        val ref = state.sounds.single { it.id == id }
        val file = soundLibrary.load(id)
        require(file.firmware.candidate(device.identity) && device in state.fleet)
        update { it.copy(bankPreview = BankPreview(device, ref.filename, file, id)) }
    }

    fun dismissSound() = update { it.copy(bankPreview = null) }

    fun discardBankBackup(id: String) {
        update {
            when {
                it.busy || it.bankBackup?.id != id -> it
                it.status == msg("banks_ready") || it.status == msg("banks_save_failed") ->
                    it.copy(bankBackup = null, status = msg("library_ready"), progress = -1)
                else -> it.copy(bankBackup = null)
            }
        }
    }

    fun saveBankBackup(id: String, uri: android.net.Uri) = libraryTask {
        val backup = state.bankBackup?.takeIf { it.id == id }
        try {
            require(uri.scheme == ContentResolver.SCHEME_CONTENT)
            val bytes = backup?.bytes() ?: soundLibrary.bytes(id)
            contentResolver.writeBankFile(uri, bytes)
            update { it.copy(bankBackup = if (backup != null) null else it.bankBackup,
                recentSound = it.recentSound?.takeUnless { recent -> recent == id }) }
            status(msg("banks_saved"))
        } catch (failure: Exception) {
            recordFailure(failure)
            status(msg("banks_save_failed"))
        }
    }

    @Volatile private var liveFlow: LiveMidiFlow? = null

    @Synchronized fun liveChange(token: Long, revision: Long, key: Int, code: Int) {
        val live = state.liveSynth ?: return
        if (live.loading || live.revision != revision) return
        liveFlow?.takeIf { it.view.token == token }?.offer(key, code)
    }

    @Synchronized fun liveDrawing(token: Long, revision: Long, drawing: ShrubGroup) {
        val live = state.liveSynth ?: return
        if (live.loading || live.revision != revision || live.firmware != FirmwareSounds.SHRUB) return
        liveFlow?.takeIf { it.view.token == token }?.offerDrawing(drawing)
    }

    @Synchronized fun loadLive(token: Long, id: String, address: Int) {
        val live = state.liveSynth ?: return
        if (token != live.token || live.buffer?.synth == null || live.saving || live.loading || !uiVisible) return
        val bank = state.sounds.singleOrNull { it.id == id && it.firmware == live.firmware } ?: return
        if (address !in bank.voices) return
        val flow = liveFlow?.takeIf { it.view.token == token } ?: return
        if (flow.requestLoad(id, address)) {
            update { it.copy(liveSynth = live.copy(loading = true, notice = null)) }
        }
    }

    @Synchronized fun saveLive(token: Long, name: String, slot: Int) {
        val live = state.liveSynth ?: return
        if (token != live.token || live.buffer?.synth == null || live.saving || live.loading || !uiVisible) return
        val flow = liveFlow?.takeIf { it.view.token == token } ?: return
        if (flow.requestSave(name.trim(), slot)) {
            update { it.copy(liveSynth = live.copy(saving = true, notice = null)) }
        }
    }

    fun stopLive(token: Long) {
        liveFlow?.takeIf { it.view.token == token }?.stop()
    }

    fun startLive(device: FleetDevice, firmware: FirmwareSounds) = stopPanelThen {
        if (!libraryReady || !uiVisible || state.busy || state.flashing || state.queueRunning) return@stopPanelThen
        val target = state.devices.singleOrNull { it.endpoint == device.endpoint }
        if (target == null || !getSystemService(UsbManager::class.java).hasPermission(target.usb) ||
            device !in state.fleet || !firmware.candidate(device.identity) || firmware.installationOnly ||
            state.jobs.any { it.deviceId == device.id && it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) }) {
            status(msg("fleet_plan_changed"))
            return@stopPanelThen
        }
        monitor.stop()
        val epoch = usbEpoch(target.usb.deviceName)
        val flow = LiveMidiFlow(LiveView(System.nanoTime(), firmware, device.displayAlias))
        liveFlow = flow
        update { it.copy(liveSynth = flow.view) }
        libraryTask(msg("banks_checking")) {
            fun validate() {
                check(!flow.stopped && uiVisible && usbEpoch(target.usb.deviceName) == epoch &&
                    state.devices.any { it.endpoint == target.endpoint }) { failed(msg("usb_port_gone")) }
            }
            try {
                validate()
                val flash = FlashSession({ _, _ -> error("Live cannot reconnect") }, { _, _ -> }, validate = { validate() })
                midi.open(target, bankRead = true, mapper = firmware == FirmwareSounds.SUPER16).use { link ->
                    flash.liveSession(link, device, firmware).use { session ->
                        fun capture(request: LiveMidiFlow.Capture) {
                            val result = try {
                                val data = session.capture(request.name, request.slot)
                                validate()
                                saveSound(request.name, data, capture = true)
                                msg("live_saved", request.name)
                            } catch (failure: Exception) {
                                validate()
                                if (failure is OperationFailed && firmware.smkEditor) throw failure
                                recordFailure(failure)
                                (failure as? LocalizedFailure)?.text ?: msg("live_save_failed")
                            }
                            update { it.copy(liveSynth = it.liveSynth?.copy(saving = false, notice = result)) }
                        }
                        fun load(request: LiveMidiFlow.Load) {
                            val live = checkNotNull(state.liveSynth)
                            val next = try {
                                val file = try { soundLibrary.load(request.id) }
                                    catch (_: Exception) { invalid(msg("banks_invalid_file")) }
                                val buffer = session.load(file, request.address)
                                validate()
                                live.copy(buffer = buffer, loading = false, revision = live.revision + 1,
                                    notice = msg("live_loaded"))
                            } catch (failure: InvalidInput) {
                                live.copy(loading = false, notice = failure.text)
                            } catch (failure: Exception) {
                                // A partially delivered patch makes the old controls unsafe to use.
                                recordFailure(failure)
                                failed(msg("live_load_failed"))
                            }
                            update { it.copy(liveSynth = next) }
                        }
                        flow.run(session, ::validate, ::capture, ::load) { view ->
                            update { it.copy(liveSynth = view) }
                            status(msg("live_title"))
                        }
                    }
                }
                status(msg("live_closed"))
            } catch (failure: Exception) {
                if (flow.stopped) status(msg("live_closed")) else {
                    recordFailure(failure)
                    status((failure as? LocalizedFailure)?.text ?: msg("live_failed"))
                }
            } finally {
                flow.stop()
                liveFlow = null
                update { it.copy(liveSynth = null) }
            }
        }
    }

    private fun bankOperation(device: FleetDevice, bank: FirmwareSounds, reading: Boolean, current: () -> Boolean,
                              transfer: (FlashSession, MidiConnection) -> Unit) = stopPanelThen {
        if (!uiVisible || state.busy || state.flashing || state.queueRunning) return@stopPanelThen
        val target = state.devices.singleOrNull { it.endpoint == device.endpoint }
        val usb = getSystemService(UsbManager::class.java)
        if (target == null || !usb.hasPermission(target.usb) || !current()) {
            status(msg("fleet_plan_changed"))
            return@stopPanelThen
        }
        val epoch = usbEpoch(target.usb.deviceName)
        monitor.stop()
        libraryTask(msg("banks_checking")) {
            val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fm1:banks")
            fun validate(endpoint: Endpoint) {
                // SUPER16 streams the entire bank without waiting between packets.
                // Use the attachment events and the open link during that burst.
                val devices = if (reading) state.devices else midi.devices()
                check(endpoint == target.endpoint && usbEpoch(target.usb.deviceName) == epoch &&
                    devices.any { it.endpoint == endpoint }) { failed(msg("usb_port_gone")) }
            }
            var started = false
            try {
                startForeground(1, flashNotification(msg(if (reading) "banks_reading" else "firmware_sounds_sending")))
                wake.acquire(16 * 60_000L)
                check(current() && midi.devices().any { it.endpoint == target.endpoint }) { failed(msg("fleet_plan_changed")) }
                validate(target.endpoint)
                val session = FlashSession({ _, _ -> error("Bank transfer cannot reconnect") }, { text, percent ->
                    started = true
                    status(text, percent)
                }, validate = ::validate)
                midi.open(target, bankRead = reading || FirmwareSounds.SHRUB.candidate(device.identity)).use { transfer(session, it) }
            } catch (failure: Exception) {
                recordFailure(failure)
                val reason = (failure as? LocalizedFailure)?.text
                status(when {
                    reason is AppText.Resource && (reason.key.startsWith("jr106_") || reason.key.startsWith("jpt8_")) -> reason
                    started && !reading && bank == FirmwareSounds.JR106 -> msg("jr106_mismatch")
                    started && !reading && bank == FirmwareSounds.JPT8 -> msg("jpt8_mismatch")
                    reason == msg("shrub_identity") || reason == msg("shrub_tables") ||
                        reason == msg("banks_empty_selection") || reason == msg("banks_no_super16") -> checkNotNull(reason)
                    started && reading -> msg("banks_read_failed")
                    started -> msg("banks_interrupted")
                    reason == null || reason == msg("flash_timeout") -> msg("banks_unverified")
                    else -> reason
                })
            } finally {
                if (wake.isHeld) wake.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
        }
    }

    private val bankController by lazy { BankController(this) { library.archive.sets.protectedBanks() } }

    @Volatile private var bankFlow: BankMidiFlow? = null

    private fun startBankFlow(action: BankAction) {
        val target = state.devices.singleOrNull()
        if (target == null || !action.targets(target.endpoint) || !state.experimental || state.busy || state.queueRunning || state.flashing ||
            !getSystemService(UsbManager::class.java).hasPermission(target.usb)) {
            status(msg(R.string.dx_device))
            return
        }
        val epoch = usbEpoch(target.usb.deviceName)
        monitor.stop()
        val flow = BankMidiFlow(bankController.library, target.endpoint, { midi.open(target, dx7 = true) }, {
            uiVisible && state.experimental && !state.queueRunning && !state.flashing && !monitor.running &&
                midi.devices().singleOrNull()?.endpoint == target.endpoint && usbEpoch(target.usb.deviceName) == epoch
        }) { value -> update { it.copy(bankProgress = value) } }
        bankFlow = flow
        libraryTask {
            try {
                flow.run(action)
                status(msg(R.string.dx_ok))
            } catch (error: Exception) {
                status(msg(if (error.message == "DX7 • storage") R.string.dx_space else R.string.dx_stopped))
            } finally {
                bankFlow = null
                runCatching { bankController.view() }.onSuccess { view -> update { it.copy(banks = view) } }
            }
        }
    }

    fun bank(action: BankAction, uri: android.net.Uri? = null) {
        when (action.op) {
            BankOp.CANCEL -> { bankFlow?.cancel(); return }
            BankOp.ARM, BankOp.CONFIRM, BankOp.DECLARE, BankOp.MANUAL -> { bankFlow?.reply(action); return }
            BankOp.RECEIVE, BankOp.PLAN -> { stopPanelThen { if (uiVisible) startBankFlow(action) }; return }
            else -> Unit
        }
        if (action.op == BankOp.FILTER) {
            execute {
                runCatching {
                    bankController.library.filters(action.name, action.id.toInt())
                    update { it.copy(banks = it.banks?.copy(query = action.name, filter = action.id.toInt())) }
                }
            }
            return
        }
        libraryTask {
            try {
                bankController.run(action, uri, state.offline)
                val view = bankController.view()
                update { it.copy(banks = view) }
                status(if (action.op in listOf(BankOp.EXPORT, BankOp.EXPORT_SET)) msg("banks_saved") else msg(R.string.dx_ok))
            } catch (error: BankHashMismatch) {
                update { it.copy(status = msg(R.string.dx_hash, error.expected, error.actual)) }
            } catch (error: Exception) {
                status(when {
                    action.op in listOf(BankOp.EXPORT, BankOp.EXPORT_SET) -> msg("banks_save_failed")
                    action.op == BankOp.IMPORT_FILE && error.message != "DX7 • storage" -> msg("banks_invalid_file")
                    else -> msg(if (error.message == "DX7 • storage") R.string.dx_space else R.string.dx_error)
                })
            }
        }
    }

    fun saveBrowse(values: Map<String, String>) = execute {
        try { database.saveBrowse(values) } catch (e: Exception) { status(failureText(e, R.string.library_change_error)) }
    }

    fun setOffline(offline: Boolean) = libraryTask {
        library.saveSettings(library.settings().copy(offline = offline))
        CatalogSyncWorker.schedule(this, database.setting("background") == "true" && !offline)
        refreshWhenIdle = !offline
        status(if (offline) msg(R.string.offline_enabled) else msg(R.string.online_enabled))
    }

    fun setBackgroundSync(enabled: Boolean) = libraryTask {
        database.setting("background", enabled.toString())
        CatalogSyncWorker.schedule(this, enabled && !library.settings().offline)
    }

    fun setSourceColor(id: String, color: SourceColor?) = libraryTask {
        check(!database.source(id).deleted)
        sourceColors.set(id, color)
    }

    fun moveSource(id: String, delta: Int) = libraryTask { database.moveSource(id, delta) }

    fun setSourceEnabled(id: String, enabled: Boolean) = libraryTask {
        database.setEnabled(id, enabled)
        if (enabled && !library.settings().offline && hasNetwork()) trackedCatalog(sourceId = id)
        publishLibrary(); restoreSelection()
        if (enabled) sourceResult(id) else status(msg(R.string.source_disabled))
    }

    fun checkSource(id: String) = libraryTask(msg(R.string.checking_catalog)) {
        check(!library.settings().offline) { failed(msg(R.string.offline_refresh_blocked)) }
        check(hasNetwork()) { failed(msg(R.string.no_network_preserved)) }
        trackedCatalog(sourceId = id, manualRefresh = true)
        publishLibrary(); restoreSelection()
        sourceResult(id)
    }

    private fun sourceResult(id: String) {
        val source = database.source(id)
        status(when {
            library.settings().offline -> msg(R.string.offline_refresh_blocked)
            source.error != null -> msg(R.string.source_error_retained, source.name, source.error.orEmpty())
            !hasNetwork() -> msg(R.string.no_network_preserved)
            else -> msg(R.string.source_waiting, source.name,
                java.text.DateFormat.getDateTimeInstance().format(java.util.Date(source.nextAttemptAt)))
        })
    }

    fun removeSource(id: String) = libraryTask { database.removeSource(id); credentials.remove(id); publishLibrary(); restoreSelection() }
    fun restoreSources() = libraryTask { database.restoreDefaults(); database.sources().filter { it.builtin }.map { it.id }.forEach { credentials.remove(it); sourceColors.set(it, null) }; refreshWhenIdle = true }
    fun configureSource(id: String?, name: String, url: String, hours: Int, packages: Set<String>, artwork: Set<String>,
                        checkNow: Boolean, provider: CatalogProviderType? = null, authentication: HttpCredentials? = null, packageChips: Map<String, String>? = null,
                        finished: (String?, AppText?) -> Unit) {
        if (!libraryReady || state.busy) { finished(null, msg(R.string.library_read_error)); return }
        var savedId: String? = null
        var failure: AppText? = null
        libraryTask(completion = { finished(savedId, failure) }) {
            try {
                val saved = database.transaction {
                    val previous = id?.let(database::source)
                    val next = database.configure(id, name, url, hours, packages, artwork, provider,
                        authentication?.method, authentication?.username, authentication?.header, authentication?.oauth, packageChips)
                    if (authentication != null) {
                        val old = if (next.id == id && previous?.provider == next.provider && previous.url == next.url && previous.authMethod == authentication.method && previous.authUsername == authentication.username && previous.authHeader == authentication.header && authentication.method != HttpAuthMethod.NONE && authentication.secret.isEmpty() && authentication.clientSecret.isEmpty())
                            credentials.read(next.id) else null
                        val retainedOAuth = old?.takeIf { it.oauth == authentication.oauth }
                        val value = HttpCredentials(authentication.method, authentication.username,
                            if (authentication.method == HttpAuthMethod.OAUTH2) retainedOAuth?.secret.orEmpty() else authentication.secret.ifBlank { old?.secret.orEmpty() },
                            authentication.header, authentication.oauth, authentication.clientSecret.ifBlank { retainedOAuth?.clientSecret.orEmpty() },
                            retainedOAuth?.refreshToken.orEmpty(), retainedOAuth?.expiresAt ?: 0)
                        value.validate()
                        if (!value.equivalentTo(old)) credentials.write(next.id, value)
                        if (authentication.secret.isNotEmpty() || authentication.clientSecret.isNotEmpty() || (previous != null && (previous.authMethod != next.authMethod || previous.oauth != next.oauth)))
                            database.authenticationChanged(next.id)
                    }
                    database.source(next.id)
                }
                savedId = saved.id
                if (id != null && id != saved.id) credentials.remove(id)
                if (checkNow) {
                    if (!library.settings().offline && hasNetwork()) trackedCatalog(sourceId = saved.id)
                    else status(msg(R.string.source_check_offline))
                }
                publishLibrary(); restoreSelection()
                recordEvent("SOURCE_CONFIGURED", "${saved.id} · ${saved.provider.id}")
                if (checkNow) sourceResult(saved.id) else status(msg(R.string.source_saved))
            } catch (e: Exception) { failure = failureText(e, R.string.source_invalid_config); throw e }
        }
    }

    fun beginOAuth(id: String, openBrowser: (String) -> Unit) {
        var address: String? = null
        libraryTask(completion = { address?.let(openBrowser) }) {
            val source = database.source(id)
            check(!state.offline && hasNetwork()) { failed(msg(R.string.no_network_preserved)) }
            if (source.oauth.grant == OAuthGrant.CLIENT_CREDENTIALS) {
                oauth.authorizeClient(source); database.authenticationChanged(id); publishLibrary(); status(msg("oauth_authorized"))
            } else { address = oauth.begin(source); status(msg("oauth_waiting")) }
        }
    }
    fun finishOAuth(uri: android.net.Uri, completion: () -> Unit = {}) {
        if (!libraryReady || state.busy) { completion(); return }
        libraryTask(completion = completion) {
            recordEvent("OAUTH_CALLBACK_RECEIVED")
            check(!state.offline && hasNetwork()) { failed(msg(R.string.no_network_preserved)) }
            val id = oauth.finish(uri, database::source)
            database.authenticationChanged(id); publishLibrary(); status(msg("oauth_authorized"))
        }
    }

    fun toggleFavorite(id: String) = libraryTask {
        val settings = library.settings()
        val favorites = if (id in settings.favorites) settings.favorites - id else settings.favorites + id
        library.saveSettings(settings.copy(favorites = favorites))
    }

    fun importDiscovered(firmware: DiscoveredFirmware, build: FirmwareBuild?) = libraryTask(msg(R.string.checking_local_package)) {
        val entry = library.importDiscovered(firmware, repository.cached(), build).entry
        status(msg("package_downloaded", entry.name, entry.version))
    }

    fun importFirmware(uri: android.net.Uri, onRom: ((CatalogEntry) -> Unit)? = null) {
        var selected: CatalogEntry? = null
        libraryTask(msg(R.string.checking_local_package), { selected?.let { onRom?.invoke(it) } }) {
            invalidateToolPlan()
            val raw = try {
                contentResolver.openInputStream(uri)?.use { BackupImport.bounded(it, FirmwarePackage.MAX_SIZE) }
                    ?: failed(msg("fwsc_read_failed"))
            } catch (_: java.io.IOException) {
                failed(msg("fwsc_read_failed"))
            } catch (_: SecurityException) {
                failed(msg("fwsc_read_failed"))
            } catch (_: IllegalArgumentException) {
                invalid(msg("package_invalid_size"))
            }
            val name = runCatching {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()
            val saved = try {
                library.importFirmware(raw, repository.cached(), rom = true, filename = name)
            } catch (failure: Exception) {
                failed(AppText.Joined(listOf(AppText.Plain("FWSC"), failure.appMessage("package_identity_invalid")), " • "))
            }
            library.saveSettings(library.settings().copy(selectedId = saved.entry.key))
            update { it.copy(ready = saved.entry, tools = it.tools?.copy(token = null)) }
            val origin = if (saved.entry.sourceId == CatalogSource.LOCAL) msg("user_file") else entryTitleText(saved.entry)
            status(msg(R.string.package_selected, saved.entry.product, origin))
            selected = saved.entry
        }
    }

    fun useLocal(id: String) = libraryTask(msg(R.string.checking_local_package)) {
        toolPlan = null
        update { it.copy(tools = it.tools?.copy(token = null)) }
        val saved = state.downloads.single { it.entry.key == id }
        library.romInput(saved.entry, state.catalog)
        library.saveSettings(library.settings().copy(selectedId = id))
        update { it.copy(ready = saved.entry) }
        status(msg(R.string.package_selected, entryTitleText(saved.entry), saved.entry.version))
    }

    fun removeLocal(id: String) = libraryTask {
        check(!FleetPolicy.pinned(fleet.jobs, id)) { failed(msg("fleet_package_pinned")) }
        val removed = runCatching { library.removalBackup(id) }.getOrNull()?.let { (entry, raw) ->
            val sounds = if (FirmwareSounds.forFirmware(entry.sha256) != null)
                runCatching { library.loadSounds(entry.sha256) }.getOrNull() else null
            RemovedPackage(entry, raw, sounds)
        }
        invalidateToolPlan()
        library.remove(id)
        removedPackage = removed
        update { it.copy(undoAvailable = removed != null) }
        if (state.ready?.key == id) update { it.copy(ready = null) }
        status(msg(R.string.package_removed))
    }

    fun clearDownloads() = libraryTask {
        check(fleet.jobs.none { it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) }) { failed(msg("fleet_package_pinned")) }
        removedPackage = null
        update { it.copy(ready = null, undoAvailable = false) }
        invalidateToolPlan()
        library.clearDownloads()
        status(msg("downloads_cleared"))
    }

    fun undoRemove() = libraryTask {
        val removed = removedPackage ?: return@libraryTask
        check(!FleetPolicy.pinned(fleet.jobs, removed.entry.key) && library.list().none { it.entry.key == removed.entry.key }) { failed(msg("fleet_package_pinned")) }
        library.restoreRemoved(removed.entry, removed.raw, removed.sounds)
        removedPackage = null; update { it.copy(undoAvailable = false) }
        status(msg("fleet_restored"))
    }

    private fun storeDownload(entry: CatalogEntry) = analytics.measure(AnalyticsOperation.DOWNLOAD) {
        check(!FleetPolicy.pinned(fleet.jobs, entry.key)) { failed(msg("fleet_package_pinned")) }
        check(!state.offline) { failed(msg(R.string.download_offline_blocked)) }
        var sounds: ByteArray? = null
        val raw = repository.download(entry) { sounds = it }
        val verified = repository.cached().entries.single { it.key == entry.key && it.sha256 == entry.sha256 }
        invalidateToolPlan()
        library.save(verified, raw, sounds = sounds)
        if (state.ready?.key == entry.key) {
            library.saveSettings(library.settings().copy(selectedId = null))
            update { it.copy(ready = null) }
        }
    }

    fun download(entry: CatalogEntry) = libraryTask(msg(R.string.downloading_package, entryTitleText(entry), entry.version)) {
        storeDownload(entry)
        status(msg(R.string.package_downloaded, entryTitleText(entry), entry.version))
    }

    fun updateDownloads() = libraryTask(msg(R.string.checking_package_updates)) {
        check(!state.offline) { failed(msg(R.string.update_offline_blocked)) }
        val catalog = trackedCatalog(manualRefresh = true)
        update { it.copy(catalog = catalog) }
        restoreSelection()
        val updates = CatalogBrowser.updates(catalog, library.list())
        val errors = mutableListOf<AppText>()
        val unavailable = library.list().filter { saved ->
            saved.entry.sourceId != CatalogSource.LOCAL && catalog.source(saved.entry)?.let { !it.active || !it.fresh() } != false
        }.map { entryTitleText(it.entry) }
        var completed = 0
        updates.forEachIndexed { index, entry ->
            status(msg(R.string.updating_package, index + 1, updates.size, entryTitleText(entry)))
            try { storeDownload(entry); completed++ }
            catch (failure: Exception) { errors += AppText.Joined(listOf(entryTitleText(entry), failureText(failure, R.string.local_library_error)), ": ") }
        }
        val report = mutableListOf<AppText>()
        report += if (updates.isEmpty() && unavailable.isEmpty()) msg(R.string.packages_current)
            else msg(R.string.packages_updated, completed, updates.size)
        if (errors.isNotEmpty()) report += msg(R.string.old_packages_kept, AppText.Joined(errors, "; "))
        if (unavailable.isNotEmpty()) report += msg(R.string.sources_updates_skipped, AppText.Joined(unavailable, ", "))
        status(AppText.Joined(report))
    }

    fun resumeWith(endpoint: Endpoint) {
        if (state.awaitingPort && state.reconnectCandidates.any { it.endpoint == endpoint }) resumePort.offer(endpoint)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY
        if (action == "QUEUE" || action.startsWith("TOOLS_") || action.startsWith("RECOVERY_"))
            stopPanelThen { startUsbOperation(intent) }
        return START_NOT_STICKY
    }

    private fun startUsbOperation(intent: Intent): Int {
        if (intent.action?.startsWith("TOOLS_") == true) return startTools(intent)
        if (intent.action?.startsWith("RECOVERY_") == true) return startRecovery(intent)
        if (intent.action != "QUEUE") return START_NOT_STICKY
        if (state.busy) return START_NOT_STICKY
        try {
            check(intent.getStringExtra("plan") == FleetPolicy.token(fleet.jobs)) { failed(msg("fleet_plan_changed")) }
            val plan = fleet.jobs.filter { it.outcome == JobOutcome.QUEUED }
            check(plan.isNotEmpty()) { failed(msg("fleet_empty_tasks")) }
            val soundJobs = SoundOption.entries.flatMap { option ->
                intent.getStringArrayExtra("sounds_${option.name}").orEmpty().map { it to option }
            }.groupBy({ it.first }, { it.second })
            if (plan.any { it.recovery != null }) {
                check(plan.size == 1 && soundJobs.isEmpty() &&
                    intent.getStringExtra("recoveryConfirmation") == FleetPolicy.token(plan)) { failed(msg("fleet_plan_changed")) }
            }
            check(soundJobs.all { (id, options) ->
                val job = plan.singleOrNull { it.id == id }
                job != null && FirmwareSounds.forFirmware(job.hash)?.options?.containsAll(options) == true
            }) {
                failed(msg("fleet_plan_changed"))
            }
            check(!FleetPolicy.needsSmkConfirmation(plan) || intent.getStringExtra("smkConfirmation") == FleetPolicy.token(plan)) {
                failed(msg("smk_confirm_backup"))
            }
            check(plan.all { job -> FleetPolicy.ready(job, fleet.devices.singleOrNull { it.id == job.deviceId }) }) { failed(msg("fleet_plan_changed")) }
            monitor.stop()
            startForeground(1, flashNotification(msg(R.string.flash_preparing)))
            stopQueue = false
            update { it.copy(busy = true, flashing = true, queueRunning = true, queueStopping = false) }
            execute {
                try {
                    // Validate every pinned package before the first device receives any command.
                    FleetPolicy.runPlan(plan, { stopQueue }, prepare = { job ->
                        val device = fleet.devices.single { it.id == job.deviceId }
                        library.loadForJob(job, repository.cached(), device.serial)
                        if (job.id in soundJobs) library.loadSounds(job.hash)
                    }, run = { job ->
                        check(FleetPolicy.ready(job, fleet.devices.singleOrNull { it.id == job.deviceId })) { failed(msg("fleet_plan_changed")) }
                        runJob(job, soundJobs[job.id].orEmpty().toSet())
                    })
                } catch (failure: Exception) {
                    status(if (state.status == msg("fleet_storage_error")) state.status
                        else msg(R.string.flash_unconfirmed, failureText(failure, R.string.flash_result_unknown)))
                } finally {
                    activeJob = null
                    synchronized(continuityLock) { activeGate = null }
                    main.post {
                        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
                        update { it.copy(busy = false, flashing = false, queueRunning = false, awaitingPort = false,
                            reconnectCandidates = emptyList(), automaticReconnect = null, queueStopping = false) }
                        refreshDevices(); checkDeferredRefresh()
                    }
                }
            }
        } catch (failure: Exception) {
            status(failureText(failure, R.string.flash_result_unknown)); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun runJob(job: FlashJob, options: Set<SoundOption>) {
        val measurement = analytics.begin(AnalyticsOperation.FLASH)
        var analyticsPhase = AnalyticsStage.PREPARING
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fm1:flash")
        var ownsMidi = false
        val persistence = FlashPersistence(fleet, journal, job) { error ->
            stopQueue()
            recordFailure(error)
            status(msg("fleet_storage_error"))
        }
        try {
            val target = midi.devices().singleOrNull { it.endpoint == job.endpoint } ?: failed(msg("fleet_plan_changed"))
            check(getSystemService(UsbManager::class.java).hasPermission(target.usb)) { failed(msg("reconnect_permission")) }
            MidiSessionGuard.acquire(); ownsMidi = true; wake.acquire(16 * 60_000L)
            val liveSerial = midi.unitSerial(target)
            val originalSerial = fleet.devices.single { it.id == job.deviceId }.serial
            check(originalSerial == null || liveSerial == originalSerial) { failed(msg("fleet_serial_changed")) }
            val firmware = library.loadForJob(job, repository.cached(), liveSerial)
            val sounds = if (options.isNotEmpty()) library.loadSounds(job.hash) else null
            persistence.begin(); activeJob = job.id; publishFleet()
            update { it.copy(target = target, identity = job.expected, chip = job.chip, progress = -1) }
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(FlashSession.MAX_SESSION_MS)
            synchronized(continuityLock) { activeGate = ReconnectGate(target.endpoint, midi.devices().map { it.endpoint }, getSystemService(UsbManager::class.java).deviceList.keys) }
            val sessionPaths = mutableSetOf(target.endpoint.usbPath)
            val session = FlashSession(reconnect = { _, loader ->
                persistence.stage(if (loader) "reconnect_loader" else "reconnect_final"); publishFleet()
                analyticsPhase = AnalyticsStage.RECONNECTING
                val smk = job.expected.instrumentModel in setOf(InstrumentModel.SMK37_PRO, InstrumentModel.SMK37_ELITE)
                val chosen = awaitReconnect(checkNotNull(activeGate), loader, deadline, manualOnly = smk)
                val serial = runCatching { chosen.usb.serialNumber }.getOrNull()
                check(originalSerial.isNullOrBlank() || serial.isNullOrBlank() || originalSerial == serial) { failed(msg("fleet_serial_changed")) }
                synchronized(continuityLock) {
                    activeGate!!.observeUsb(getSystemService(UsbManager::class.java).deviceList.keys)
                    check(activeGate!!.valid(midi.devices().map { it.endpoint })) { failed(msg("fleet_continuity_lost")) }
                    sessionPaths += chosen.endpoint.usbPath
                    activeGate = ReconnectGate(chosen.endpoint, midi.devices().map { it.endpoint }, getSystemService(UsbManager::class.java).deviceList.keys, sessionPaths.toSet())
                }
                persistence.rebind(chosen.endpoint); publishFleet()
                update { it.copy(target = chosen, identity = null) }
                midi.open(chosen)
            }, report = { text, progress ->
                analyticsStage(text)?.let { analyticsPhase = it }
                val phase = (text as? AppText.Resource)?.key ?: "flash_preparing"
                if (progress < 100) {
                    if (phase in listOf("flash_stage_verify", "flash_stage_write", "smk_restore_usr")) persistence.stage(phase, progress)
                    else persistence.progress(phase, progress)
                    publishFleet()
                }
                if (progress < 100) status(text, progress)
            }, validate = { endpoint ->
                synchronized(continuityLock) {
                    val current = midi.devices().map { it.endpoint }
                    activeGate?.observeUsb(getSystemService(UsbManager::class.java).deviceList.keys)
                    check(endpoint in current && activeGate?.valid(current) == true) { failed(msg("fleet_continuity_lost")) }
                }
            })
            update { it.copy(inspections = it.inspections.forget(target.endpoint)) }
            val installed = session.flash(firmware, midi.open(target), job.expected, sounds, options, job.recovery)
            persistence.rebind(checkNotNull(state.target).endpoint, installed)
            val result = session.soundResult
            val durable = persistence.confirmed(result)
            if (result == SoundTransferResult.FAILED) stopQueue()
            publishFleet()
            if (durable) status(result?.let { msg(it.key) } ?: msg("flash_completed", installed), 100)
            else status(msg("fleet_storage_error"))
            update { it.copy(identity = installed) }
            measurement.complete()
        } catch (failure: Exception) {
            measurement.complete(false, analyticsError(failure), analyticsPhase)
            val reason = (failureText(failure, R.string.flash_result_unknown) as? AppText.Resource)?.takeIf { it.arguments.isEmpty() }?.key ?: "fleet_unconfirmed"
            persistence.unconfirmed(reason); publishFleet()
            throw failure
        } finally {
            activeJob = null
            synchronized(continuityLock) { activeGate = null }
            if (ownsMidi) MidiSessionGuard.release()
            if (wake.isHeld) wake.release()
            if (persistence.failure != null) status(msg("fleet_storage_error"))
        }
    }

    fun enterDownloadMode() = stopPanelThen { beginDownloadMode() }

    private fun beginDownloadMode() {
        if (state.busy || !state.experimental) return
        monitor.stop()
        enterDownloadModeStopped()
    }

    private fun enterDownloadModeStopped() = libraryTask {
        val target = state.target ?: failed(msg(R.string.flash_missing_requirements))
        val expected = state.identity ?: failed(msg(R.string.flash_missing_requirements))
        check(!expected.isLoader && expected.instrumentModel != null) { failed(msg(R.string.recovery_midi_required)) }
        midi.open(target).use { link ->
            val current = FlashSession({ _, _ -> failed(msg(R.string.not_applicable)) }, { _, _ -> }).identify(link)
            check(current.sameAs(expected)) { failed(msg(R.string.flash_identity_changed)) }
            if (current.instrumentModel == InstrumentModel.FM1) link.send(Protocol.hex("f0 22 24 35 7d f7"))
        }
        if (expected.instrumentModel != InstrumentModel.FM1) {
            midi.open(target, firstPortForRom = true).use { it.send(Protocol.hex("f0 22 24 35 7d f7")) }
        }
        update { it.copy(target = null, identity = null, chip = FlashChip.UNKNOWN, recoveryPlan = null) }
        status(msg(R.string.recovery_key_sent))
    }

    fun transferOpenBackup(endpoint: Endpoint, uri: android.net.Uri, restore: Boolean) =
        stopPanelThen { transferStopped(endpoint, uri, restore) }

    private fun transferStopped(endpoint: Endpoint, uri: android.net.Uri, restore: Boolean) = libraryTask(
        msg(if (restore) "smk_restore_open" else "tools_reading"),
    ) {
        check(state.target?.endpoint == endpoint && state.identity?.isSmkOpen == true) { failed(msg("flash_identity_changed")) }
        val target = checkNotNull(state.target)
        val expected = checkNotNull(state.identity)
        monitor.stop()
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fm1:open-backup")
        startForeground(1, flashNotification(msg(if (restore) "smk_restore_open" else "tools_reading")))
        try {
            wake.acquire(13 * 60_000L)
            midi.open(target).use { link ->
                val flashSession = FlashSession({ _, _ -> error("OPEN files stay on the application connection") }, { _, _ -> })
                val build = flashSession.identifyOpenBuild(link, expected)
                val session = SmkOpenFiles(link, validate = {
                    check(midi.devices().any { it.endpoint == endpoint }) { failed(msg("usb_port_gone")) }
                })
                if (restore) {
                    val files = checkNotNull(contentResolver.openInputStream(uri)).use { OpenBackupArchive.read(it, expected, build) }
                    session.restoreFiles(files)
                    check(flashSession.identifyOpenBuild(link, expected) == build)
                } else {
                    val files = session.backupFiles()
                    checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { OpenBackupArchive.write(files, expected, build, it) }
                }
            }
        } finally {
            if (wake.isHeld) wake.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        status(msg(if (restore) "smk_open_restored" else "recovery_exported"))
    }

    fun exportRecovery(id: String, hash: String, uri: android.net.Uri) = libraryTask {
        val backup = recoveryStore.list().singleOrNull { it.id == id && it.sha256 == hash }
            ?: failed(msg("recovery_backup_corrupt"))
        val archive = java.io.ByteArrayOutputStream()
        recoveryStore.export(backup, archive)
        checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { archive.writeTo(it) }
        status(msg(R.string.recovery_exported))
    }

    private fun romSource(intent: Intent, op: FlashOperation, report: BoardReport,
                          manual: RomBoard?, snapshot: UiState): RomSource = when (op) {
        FlashOperation.MBOOT -> RomSource(op, "FM-1 2.4", "677ae52a11721b1811b2688b45f6f0cfae51882810e0a4f4b409da08ce5b49e4") {
            assets.open("fm1-uboot-2.4.boot").use { it.readBytes() }
        }
        FlashOperation.MBOOT_3 -> {
            val board = report.resolve(manual)
            val uri = intent.getStringExtra("bootUri")?.let(android.net.Uri::parse)
            if (uri == null) RomSource(op, "m-bootloader 3.1 · ${board.tag}",
                if (board == RomBoard.FM1) RomSource.FM1 else RomSource.SMK) {
                assets.open("${board.tag}-uboot-3.1.boot").use { it.readBytes() }
            } else {
                fun read() = checkNotNull(contentResolver.openInputStream(uri)).use { BackupImport.bounded(it, FlashLayout.BOOT_END) }
                val bytes = read()
                val label = FlashLayout.bootIdentity(bytes)?.let { "${it.first} · ${it.second}" } ?: "BANKCB · ?"
                RomSource(op, label, FirmwarePackage.sha256(bytes), read = ::read)
            }
        }
        FlashOperation.FIRMWARE, FlashOperation.STOCK_BOOT -> {
            val entry = snapshot.downloads.singleOrNull { it.entry.key == intent.getStringExtra("packageKey") }?.entry
            check(entry != null && entry.sha256 == intent.getStringExtra("packageHash")) { "ROM • selected package changed" }
            RomSource.firmware(op, entry, library) { repository.cached() }
        }
        FlashOperation.RESTORE, FlashOperation.RESTORE_BOOT, FlashOperation.RESTORE_DATA -> {
            val saved = recoveryStore.list().singleOrNull { it.id == intent.getStringExtra("sourceBackup") }
            RomSource.restore(op, checkNotNull(saved) { "Restore • backup missing" }, recoveryStore)
        }
    }

    private fun restartAndObserve(flash: UsbBootConnection, device: UsbDevice): AppText = try {
        val usb = getSystemService(UsbManager::class.java)
        val old = midi.devices().map { it.endpoint }.toSet()
        flash.restart()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(18)
        var result = msg("rom_unconfirmed")
        while (System.nanoTime() < deadline) {
            Thread.sleep(250)
            if (usb.deviceList[device.deviceName]?.deviceId == device.deviceId) continue
            val fresh = midi.devices().map { it.endpoint }
            if (fresh.all { it in old }) continue
            Thread.sleep(600)
            val stable = midi.devices()
            val returned = RomTransition.returned(old, fresh, stable.map { it.endpoint })
            if (returned != null && usb.deviceList.values.none(ChipDetector::supports)) {
                result = msg("rom_return", stable.single { it.endpoint == returned }.label)
            }
            break
        }
        result
    } catch (failure: Exception) {
        recordFailure(failure)
        msg("rom_unconfirmed")
    }

    fun switchToRom(target: UsbMidi, ready: (UsbDevice) -> Unit) =
        stopPanelThen { switchToRomStopped(target, ready) }

    private fun switchToRomStopped(target: UsbMidi, ready: (UsbDevice) -> Unit) {
        if (state.busy || !state.experimental) return
        monitor.stop()
        var found: UsbDevice? = null
        libraryTask(msg("rom_switch"), { found?.let(ready) }) {
            val usb = getSystemService(UsbManager::class.java)
            val initial = usb.deviceList.values.filter(ChipDetector::supports)
            check(initial.isEmpty()) { "ROM • unexpected download endpoint" }
            val expected = state.identity.takeIf { state.target?.endpoint == target.endpoint }
            if (expected != null) {
                check(!expected.isLoader) { failed(msg("recovery_midi_required")) }
                midi.open(target).use {
                    val current = FlashSession({ _, _ -> failed(msg("not_applicable")) }, { _, _ -> }).identify(it)
                    check(current.sameAs(expected)) { failed(msg("flash_identity_changed")) }
                }
            }
            midi.open(target, firstPortForRom = true).use { it.send(Protocol.hex("f0 22 24 35 7d f7")) }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(18)
            val transition = RomTransition()
            while (System.nanoTime() < deadline) {
                Thread.sleep(300)
                val attached = usb.deviceList
                val rom = attached.values.filter(ChipDetector::supports)
                val present = attached[target.usb.deviceName]?.deviceId == target.usb.deviceId
                val endpoints = rom.map { Endpoint(it.deviceId, it.deviceName, usbEpoch(it.deviceName)) }
                if (transition.observe(present, endpoints)) { found = rom.single(); break }
            }
            checkNotNull(found) { "ROM • new USB endpoint timeout" }
        }
    }

    fun exportLinux(id: String, tree: android.net.Uri) = libraryTask {
        val backup = recoveryStore.list().single { it.id == id }
        val (image, json) = recoveryStore.linuxPair(backup)
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,
            android.provider.DocumentsContract.getTreeDocumentId(tree))
        val stem = "${backup.exportStem}-${System.currentTimeMillis()}"
        for ((extension, data) in listOf("bin" to image, "json" to json)) {
            val type = if (extension == "bin") "application/octet-stream" else "application/json"
            val uri = checkNotNull(android.provider.DocumentsContract.createDocument(contentResolver, parent, type, "$stem.$extension"))
            checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
            checkNotNull(contentResolver.openInputStream(uri)).use {
                check(BackupImport.bounded(it, data.size).contentEquals(data)) { "Export • $extension read-back failed" }
            }
        }
        status(msg("recovery_exported"))
    }

    fun inspectTools(id: String) = libraryTask {
        val backup = recoveryStore.list().single { it.id == id }
        showTools(backup)
    }
    private fun showTools(backup: RecoveryBackup) {
        val bytes = recoveryStore.load(backup)
        val view = ToolsView(backup.id, backup.sha256, backup.diagnostics,
            if (backup.dataOnly) null else FlashLayout.analyze(bytes, backup.chipKey),
            board = if (backup.dataOnly) null else RomBoard.detect(bytes, backup.chipKey, backup.flashId))
        toolPlan = null
        update { it.copy(tools = view, recoveryBackups = recoveryStore.list()) }
    }
    fun importTools(uris: List<android.net.Uri>) = libraryTask {
        check(uris.size in 1..2)
        val values = uris.map { uri -> checkNotNull(contentResolver.openInputStream(uri)).use { BackupImport.bounded(it, Recovery.FLASH_SIZE + 65536) } }
        if (values.size == 1 && values.single().size <= 16384 && values.single().firstOrNull() != 0x50.toByte()) {
            showTools(BackupImport.repair(values.single(), recoveryStore))
            status(msg("tools_imported"))
            return@libraryTask
        }
        val image = values.single { it.size >= Recovery.FLASH_SIZE || it.take(2) == listOf(0x50.toByte(), 0x4B.toByte()) }
        val sidecar = values.singleOrNull { it !== image }
        showTools(BackupImport.read(image, sidecar, recoveryStore))
        status(msg("tools_imported"))
    }
    private fun startTools(intent: Intent): Int {
        val action = intent.action
        val midiMode = action in listOf("TOOLS_MIDI_INFO", "TOOLS_MIDI_BACKUP")
        if (state.busy || (!midiMode && !state.experimental) || !libraryReady) return START_NOT_STICKY
        if (action !in listOf("TOOLS_READ", "TOOLS_PREPARE", "TOOLS_WRITE", "TOOLS_MIDI_INFO", "TOOLS_MIDI_BACKUP")) return START_NOT_STICKY
        val snapshot = state
        val pending = toolPlan
        val usb = getSystemService(UsbManager::class.java)
        val device = if (midiMode) snapshot.target?.usb else usb.deviceList.values.filter(ChipDetector::supports).singleOrNull()
        if (device == null || device.deviceName != intent.getStringExtra("deviceName") || device.deviceId != intent.getIntExtra("deviceId", -1) || !usb.hasPermission(device)) {
            status(msg("recovery_changed")); return START_NOT_STICKY
        }
        if (action == "TOOLS_WRITE" && (pending == null || pending.token != intent.getStringExtra("token") ||
                pending.deviceName != device.deviceName || pending.deviceId != device.deviceId || pending.epoch != usbEpoch(device.deviceName))) {
            status(msg("tools_write_unavailable")); return START_NOT_STICKY
        }
        try { monitor.stop(); startForeground(1, flashNotification(msg("tools_reading"))) }
        catch (failure: Exception) { status(failureText(failure, R.string.recovery_failed)); return START_NOT_STICKY }
        val epoch = usbEpoch(device.deviceName)
        val generation = romGeneration
        toolPlan = null
        update { it.copy(busy = true, flashing = true, diagnostics = null,
            inspections = it.inspections.clearMemory(), tools = it.tools?.copy(token = null)) }
        execute {
            val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fm1:tools")
            var owns = false
            var stage = "USB"
            var finished = false
            fun checkSession() {
                val current = usb.deviceList.values.filter(ChipDetector::supports).singleOrNull()
                check(current?.deviceName == device.deviceName && current.deviceId == device.deviceId &&
                    romGeneration == generation && usbEpoch(device.deviceName) == epoch && usb.hasPermission(device)) { "ROM • USB session changed" }
            }
            try {
                MidiSessionGuard.acquire(); owns = true; wake.acquire(16 * 60_000L)
                if (midiMode) {
                    val target = checkNotNull(snapshot.target)
                    midi.open(target).use { link ->
                        val client = MbootClient(link)
                        val info = client.identify()
                        check(usbEpoch(device.deviceName) == epoch)
                        update { snapshot ->
                            if (usbEpoch(device.deviceName) != epoch || !usb.hasPermission(device) ||
                                snapshot.devices.none { it.endpoint == target.endpoint }) snapshot
                            else snapshot.copy(diagnostics = info, inspections = snapshot.inspections.memory(info,
                                snapshot.fleet.singleOrNull { it.endpoint == target.endpoint }))
                        }
                        if (action == "TOOLS_MIDI_BACKUP") {
                            val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(12)
                            fun read(): ByteArray {
                                val bytes = ByteArray(info.capacity)
                                for (at in bytes.indices step 512) {
                                    check(System.nanoTime() < deadline && usbEpoch(device.deviceName) == epoch) { "MIDI backup expired" }
                                    client.read(at, 512).copyInto(bytes, at)
                                    status(msg("tools_reading"), (at + 512) * 100 / bytes.size)
                                }
                                return bytes
                            }
                            val first = read(); check(first.contentEquals(read())) { "Backup reads differ" }
                            val crc = java.util.zip.CRC32().also { it.update(first) }.value
                            check(client.crc32(0, first.size) == crc) { "Device checksum differs" }
                            check(usbEpoch(device.deviceName) == epoch)
                            val reported = FlashLayout.stockSmkFirmware(first) ?: snapshot.identity?.takeUnless { it.isLoader }
                            showTools(recoveryStore.save(first, info.flashId, info.chipKey, info, firmware = reported))
                        }
                    }
                } else {
                    UsbBootConnection.open(usb, device, assets, if (action == "TOOLS_WRITE") pending!!.plan else null).use { flash ->
                        val info = checkNotNull(flash.diagnostics)
                        checkSession()
                        update { if (romGeneration == generation && usbEpoch(device.deviceName) == epoch) it.copy(diagnostics = info,
                            inspections = if (action == "TOOLS_WRITE") it.inspections else it.inspections.memory(info, null)) else it }
                        if (action == "TOOLS_WRITE") {
                            val job = checkNotNull(pending)
                            checkSession()
                            stage = "ROM • SHA-256"
                            val saved = recoveryStore.loadForWrite(job.backup)
                            job.source.checkedBytes()
                            var started = false
                            stage = "ROM • baseline"
                            try {
                                DeviceToolsWriter.apply(flash, info, saved, job.plan,
                                    report = { percent ->
                                        status(msg("tools_writing"), percent)
                                        flash.showProgress(percent)
                                    }, validate = ::checkSession,
                                    beforeErase = {
                                        job.source.checkedBytes()
                                        recoveryStore.loadForWrite(job.backup)
                                        checkSession()
                                        val view = snapshot.tools
                                        val board = view?.manual ?: view?.board?.takeIf { it.certain }?.board
                                        board?.let(flash::showWrite)
                                        recoveryStore.result(job.backup, "writing", job.plan.inputHash)
                                        stage = "ROM • write / verify"
                                        started = true
                                    })
                            } catch (failure: Exception) {
                                if (started) runCatching { recoveryStore.result(job.backup, "failed; write may be incomplete", job.plan.inputHash) }
                                throw failure
                            }
                            update { it.copy(tools = it.tools?.copy(memory = msg("rom_verified"), restart = msg("rom_wait"))) }
                            stage = "ROM • restart"
                            runCatching { recoveryStore.result(job.backup, "verified", job.plan.inputHash) }.onFailure(::recordFailure)
                            val result = restartAndObserve(flash, device)
                            update { it.copy(tools = it.tools?.copy(restart = result)) }
                            status(AppText.Joined(listOf(msg("rom_verified"), result), "\n"), 100)
                            finished = true
                        } else {
                            val operation = if (action == "TOOLS_PREPARE")
                                FlashOperation.valueOf(checkNotNull(intent.getStringExtra("operation"))) else null
                            val dataOnly = action == "TOOLS_READ" && intent.getStringExtra("operation") == "USER_DATA"
                            if (dataOnly) check(info.uid != null) { "Device UID is required" }
                            stage = "ROM • read"
                            val before = Recovery.readVerified(flash, ::status)
                            stage = "ROM • backup"
                            val payload = if (dataOnly) UserDataBackup.capture(before, info.chipKey) else before
                            val backup = recoveryStore.save(payload, flash.flashId, flash.chipKey, info, dataOnly = dataOnly,
                                firmware = FlashLayout.stockSmkFirmware(before))
                            check(usbEpoch(device.deviceName) == epoch)
                            checkSession()
                            showTools(backup)
                            if (operation != null) {
                                val report = checkNotNull(state.tools?.board)
                                val manual = intent.getStringExtra("board")?.let(RomBoard::valueOf)
                                check(manual == null || snapshot.tools?.romSession == epoch) { "ROM • select board again" }
                                update { it.copy(tools = it.tools?.copy(board = report, manual = manual, romSession = epoch)) }
                                stage = "ROM • plan"
                                val source = romSource(intent, operation, report, manual, snapshot)
                                intent.getStringExtra("autoFirmwareChip")?.let { expected ->
                                    check(manual == null && source.allowsAutomatic(report, info.flashId, FlashChip.valueOf(expected))) {
                                        failed(msg("smart_rom_incompatible"))
                                    }
                                }
                                val plan = source.plan(before, info, manual)
                                val token = if (plan.changedSectors.isEmpty()) null else java.util.UUID.randomUUID().toString()
                                val target = FlashLayout.analyze(plan.targetImage(), info.chipKey)
                                synchronized(this@FlasherService) {
                                    checkSession()
                                    if (token != null) toolPlan = ToolPlan(token, backup, plan, device.deviceName, device.deviceId, epoch, source)
                                    update { it.copy(tools = checkNotNull(it.tools).copy(operation = operation, changed = plan.changedSectors,
                                        target = target, token = token, source = source.label, inputHash = plan.inputHash,
                                        ranges = plan.allowedRanges, impacts = plan.resources, declarations = source.declarations,
                                        catalogWarning = source.conflicting(info.flashId),
                                        modelChange = plan.modelChange, restoreImpact = plan.restore, layoutChanges = plan.layoutChanges)) }
                                }
                                if (token == null) {
                                    status(msg("tools_no_changes"), 100)
                                    finished = true
                                }
                            }
                        }
                    }
                }
                if (!finished) status(msg("tools_ready"), 100)
            } catch (failure: Exception) {
                val error = AppText.Joined(listOf(AppText.Plain(stage), failureText(failure, R.string.recovery_failed)), " • ")
                if (action == "TOOLS_WRITE") update { it.copy(tools = it.tools?.copy(memory = it.tools.memory ?: error,
                    restart = msg("rom_unconfirmed"))) }
                status(error)
            }
            finally {
                if (owns) MidiSessionGuard.release()
                if (wake.isHeld) wake.release()
                val backups = recoveryStore.list()
                main.post {
                    stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
                    update { it.copy(busy = false, flashing = false, recoveryBackups = backups) }
                    refreshDevices(); checkDeferredRefresh()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startRecovery(intent: Intent): Int {
        toolPlan = null
        update { it.copy(tools = it.tools?.copy(token = null)) }
        if (!state.experimental) {
            if (!state.busy) stopSelf()
            status(msg(R.string.experimental_disabled))
            return START_NOT_STICKY
        }
        if (state.busy) {
            if (!state.flashing) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            return START_NOT_STICKY
        }
        try { monitor.stop() } catch (failure: Exception) {
            status(failureText(failure, R.string.flash_result_unknown))
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            return START_NOT_STICKY
        }
        val snapshot = state
        val action = intent.action
        val plan = snapshot.recoveryPlan
        val usb = getSystemService(UsbManager::class.java)
        val device = usb.deviceList.values.singleOrNull { ChipDetector.supports(it) }
        if (action !in listOf("RECOVERY_BACKUP", "RECOVERY_PREPARE", "RECOVERY_WRITE") || device == null ||
            device.deviceName != intent.getStringExtra("deviceName") || device.deviceId != intent.getIntExtra("deviceId", -1) ||
            !usb.hasPermission(device) ||
            (action == "RECOVERY_PREPARE" && !Recovery.eligible(snapshot.ready)) ||
            (action == "RECOVERY_WRITE" && (plan == null || plan.token != intent.getStringExtra("token") ||
                plan.deviceName != device.deviceName || plan.deviceId != device.deviceId))) {
            status(msg(R.string.recovery_changed)); stopSelf(); return START_NOT_STICKY
        }
        try { startForeground(1, flashNotification(msg(R.string.recovery_starting))) }
        catch (failure: RuntimeException) {
            status(failureText(failure, R.string.flash_result_unknown)); stopSelf(); return START_NOT_STICKY
        }
        update { it.copy(busy = true, flashing = true, recoveryPlan = null) }
        execute {
            val measurement = analytics.begin(AnalyticsOperation.RECOVERY)
            val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fm1:recovery")
            var ownsMidi = false
            try {
                MidiSessionGuard.acquire()
                ownsMidi = true
                wake.acquire(16 * 60_000L)
                status(msg(R.string.recovery_starting))
                val packageId = if (action == "RECOVERY_WRITE") plan!!.packageId else snapshot.ready?.key
                val image = if (action != "RECOVERY_BACKUP") {
                    val loaded = library.load(checkNotNull(packageId), repository.cached()).second
                    val expected = if (action == "RECOVERY_WRITE") plan!!.packageHash else snapshot.ready!!.sha256
                    check(loaded.sha256 == expected) { failed(msg(R.string.local_package_changed)) }
                    Recovery.region(loaded)
                    loaded
                } else null
                UsbBootConnection.open(usb, device, assets).use { flash ->
                    if (action == "RECOVERY_WRITE") {
                        Recovery.restore(flash, recoveryStore, plan!!, image!!, ::status)
                        status(msg(R.string.recovery_complete), 100)
                    } else {
                        val backup = Recovery.backup(flash, recoveryStore, ::status)
                        update { it.copy(recoveryBackups = recoveryStore.list()) }
                        status(msg(R.string.recovery_backup_done, backup.id, msg(ChipDetector.classify(backup.flashId).labelKey),
                            if (Recovery.knownBoot(backup.bootHash)) msg(R.string.recovery_boot_known) else msg(R.string.recovery_boot_unknown)), 100)
                        if (action == "RECOVERY_PREPARE") {
                            val prepared = Recovery.plan(backup, recoveryStore, image!!, device.deviceName, device.deviceId, packageId!!)
                            update { it.copy(recoveryPlan = prepared) }
                            status(msg(R.string.recovery_plan_ready, prepared.changedSectors), 100)
                        }
                    }
                }
                measurement.complete()
            } catch (failure: Exception) {
                measurement.complete(false, analyticsError(failure), AnalyticsStage.PREPARING)
                status(msg(R.string.recovery_failed, failureText(failure, R.string.flash_result_unknown)))
            } finally {
                if (ownsMidi) MidiSessionGuard.release()
                if (wake.isHeld) wake.release()
                val backups = recoveryStore.list()
                main.post {
                    stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
                    update { it.copy(busy = false, flashing = false, recoveryBackups = backups) }
                    refreshDevices(); checkDeferredRefresh()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun awaitReconnect(gate: ReconnectGate, loader: Boolean, sessionDeadline: Long, manualOnly: Boolean): UsbMidi {
        resumePort.clear()
        status(if (loader) msg(R.string.reconnect_loader)
            else msg(R.string.reconnect_final))
        update { it.copy(awaitingPort = true, reconnectCandidates = emptyList(), automaticReconnect = null) }
        val usb = getSystemService(UsbManager::class.java)
        val deadline = minOf(sessionDeadline, System.nanoTime() + TimeUnit.MINUTES.toNanos(3))
        while (System.nanoTime() < deadline) {
            val all = midi.devices()
            val allowed = synchronized(continuityLock) {
                gate.observeUsb(usb.deviceList.keys)
                check(gate.valid(all.map { it.endpoint })) { failed(msg("fleet_continuity_lost")) }
                gate.candidates(all.map { it.endpoint }, usb.deviceList.keys).toSet()
            }
            val candidates = all.filter { it.endpoint in allowed }
            val automatic = if (manualOnly) null else synchronized(continuityLock) {
                gate.automaticCandidate(all.map { it.endpoint }, usb.deviceList.keys)
            }
            val automaticTarget = candidates.singleOrNull { it.endpoint == automatic }
            if (state.reconnectCandidates.map { it.endpoint } != candidates.map { it.endpoint } ||
                state.automaticReconnect?.endpoint != automatic) {
                update { it.copy(reconnectCandidates = candidates, automaticReconnect = automaticTarget) }
            }
            val approved = resumePort.poll(500, TimeUnit.MILLISECONDS)
            val current = midi.devices()
            val chosen = if (approved != null) current.singleOrNull { it.endpoint == approved }
                else if (manualOnly) null
                else synchronized(continuityLock) { gate.automaticCandidate(current.map { it.endpoint }, usb.deviceList.keys) }?.let { endpoint ->
                    current.singleOrNull { it.endpoint == endpoint && usb.hasPermission(it.usb) }
                }
            if (chosen == null) continue
            check(synchronized(continuityLock) { chosen.endpoint in gate.candidates(current.map { it.endpoint }, usb.deviceList.keys) }) { failed(msg(R.string.reconnect_wrong_port)) }
            check(usb.hasPermission(chosen.usb)) { failed(msg(R.string.reconnect_permission)) }
            if (approved == null) status(msg(R.string.reconnect_automatic, chosen.label))
            update { it.copy(awaitingPort = false, reconnectCandidates = emptyList(), automaticReconnect = null) }
            return chosen
        }
        failed(msg(R.string.reconnect_timeout))
    }

    override fun onDestroy() {
        liveFlow?.stop()
        hub.stop()
        panel.destroy()
        monitor.stop()
        unregisterReceiver(usbEvents)
        manager?.unregisterDeviceCallback(callback)
        recordEvent("SERVICE_STOPPED")
        worker.shutdownNow()
        listeners.clear()
        super.onDestroy()
    }
}
