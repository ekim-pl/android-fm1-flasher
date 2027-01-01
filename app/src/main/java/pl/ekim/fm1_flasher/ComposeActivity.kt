package pl.ekim.fm1_flasher

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import android.view.WindowInsetsController
import kotlin.concurrent.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.io.File

/** Compose is the application UI; Android owns USB grants, document pickers and service lifetime. */
class ComposeActivity : ComponentActivity(), AppBackend {
    override val state = MutableStateFlow(AppSnapshot(fleetAvailable = true, usbRecovery = true, firmwareImportAvailable = true))
    private var analysisSelection: kotlinx.coroutines.CompletableDeferred<Uri?>? = null
    private val pickAnalysis = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        analysisSelection?.complete(uri)
        analysisSelection = null
    }

    override fun watchesOpened() {
        state.value = state.value.copy(openWatches = false)
    }

    override fun migrateSounds(plan: SoundMigration, name: String) {
        service?.migrateSounds(plan, name)
    }

    override fun editWatch(edit: WatchEdit) {
        service?.editWatch(edit)
        if (edit is WatchEdit.Notify && edit.enabled &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 5)
        }
    }

    override fun editSet(item: InstrumentSet, delete: Boolean) {
        service?.editSet(item, delete)
    }

    override suspend fun checkBank(bank: SetBank) = runInterruptible(Dispatchers.IO) {
        checkNotNull(service).checkBank(bank)
    }

    override fun editRevision(entry: CatalogEntry, edit: RevisionEdit) {
        service?.editRevision(entry, edit)
    }

    override suspend fun backupInventory() = runInterruptible(Dispatchers.IO) {
        AndroidBackupInventory(filesDir).scan()
    }

    override suspend fun analysisBackup(id: String): PickedFile {
        val active = service ?: failed(msg("local_file_invalid"))
        return runInterruptible(Dispatchers.IO) { active.analysisBackup(id) }
    }

    override suspend fun analysisFile(entry: CatalogEntry?): PickedFile? {
        if (entry != null) {
            val active = service ?: failed(msg("local_file_invalid"))
            return runInterruptible(Dispatchers.IO) { active.analysisFile(entry) }
        }
        return pickDocument(FirmwarePackage.MAX_SIZE)
    }

    override suspend fun discoveryFile() = pickDocument(FirmwareDiscovery.MAX_HTML)

    override fun discoveryGet(url: String, limit: Int) =
        SourceNetwork.discovery(url, limit) { !state.value.offline }

    private suspend fun pickDocument(limit: Int): PickedFile? {
        check(analysisSelection == null)
        val selection = kotlinx.coroutines.CompletableDeferred<Uri?>()
        analysisSelection = selection
        try {
            pickAnalysis.launch(arrayOf("*/*"))
        } catch (failure: Exception) {
            analysisSelection = null
            throw failure
        }
        val uri = selection.await() ?: return null
        return runInterruptible(Dispatchers.IO) {
            val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?: uri.lastPathSegment.orEmpty()
            val raw = checkNotNull(contentResolver.openInputStream(uri)).use {
                try { BackupImport.bounded(it, limit) }
                catch (_: IllegalArgumentException) { failed(msg("download_too_large")) }
            }
            PickedFile(name, raw)
        }
    }

    override suspend fun inspectMidi(entry: CatalogEntry): SmartFlash {
        val active = service ?: failed(msg("flash_missing_requirements"))
        return runInterruptible(Dispatchers.IO) { active.inspectMidi(entry) }
    }

    override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try { coverLock.withLock {
            val catalog = state.value.catalog ?: return@withLock null
            val source = catalog.source(entry) ?: return@withLock null
            val url = entry.cardUrl?.let(::rawArtworkUrl) ?: return@withLock null
            if (!source.permitsEntryArtwork(entry, url)) return@withLock null
            val directory = File(filesDir, "previews-v2").apply { mkdirs() }
            val file = File(directory, FirmwarePackage.sha256("${source.id}:${source.authRevision}:${source.provider}:${source.authMethod}:${source.authUsername}:${source.authHeader}:${source.oauth}:$url".toByteArray()) + ".img")
            val legacy = File(directory, FirmwarePackage.sha256(url.toByteArray()) + ".img")
            var bytes = file.takeIf { it.length() in 1..2 * 1024 * 1024 }?.readBytes()
                ?: legacy.takeIf { source.authMethod == HttpAuthMethod.NONE && source.authRevision == 0L && it.length() in 1..2 * 1024 * 1024 }?.readBytes()
            var image = bytes?.let { decodeAndroidArtwork(it) }
            if (image == null && source.active && !state.value.offline) {
                val authScope = CatalogProviders.authenticationScope(source)
                val credentials = if (source.permitsArtwork(url) && UrlScope.contains(authScope, url))
                    OAuthManager(SourceCredentialStore(this@ComposeActivity)).credentials(source) else null
                val response = SourceNetwork.request(url, 2 * 1024 * 1024, { source.permitsEntryArtwork(entry, it) }, active = {
                    !state.value.offline && state.value.catalog?.sources?.any { it.id == source.id && it.active && it.revision == source.revision } == true
                }, authentication = { address -> if (UrlScope.contains(authScope, address)) credentials?.headers().orEmpty() else emptyMap() })
                if (response.code != 200) service?.recordEvent("ARTWORK_ERROR", "${source.id} · HTTP ${response.code}", "ERROR")
                check(response.code == 200)
                bytes = response.bytes; image = decodeAndroidArtwork(bytes)
                if (image != null) { LocalLibrary.atomicWrite(file, bytes); trimPreviewCache(directory) }
            }
            image
        } } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { service?.recordFailure(failure); null }
    }
    private val coverLock = java.util.concurrent.locks.ReentrantLock()
    private var service: FlasherService? = null
    override var hub: HubBackend? by androidx.compose.runtime.mutableStateOf<HubBackend?>(null)
        private set
    private var scanOwner: AndroidHub? = null
    private val bluetoothGrant = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val owner = scanOwner
        scanOwner = null
        if (owner != null && visible && hub === owner) owner.coordinator.scan(bleAllowed())
    }
    private inner class AndroidHub(val coordinator: HubCoordinator) : HubBackend, HubActions by coordinator {
        override fun scanBle() {
            if (!visible || hub !== this) return
            if (bleAllowed()) coordinator.scan(true)
            else if (scanOwner == null) {
                scanOwner = this
                bluetoothGrant.launch(bleGrants)
            }
        }
        override fun cancelScan() {
            scanOwner = null
            coordinator.cancelScan()
        }
        override fun connect(play: Boolean) {
            if (visible && hub === this) coordinator.connect(play) { device, answer ->
                try {
                    withPermission(device, { answer(false) }) { answer(visible && hub === this) }
                } catch (_: Exception) { answer(false) }
            }
        }
        override fun fullscreen(enabled: Boolean) {
            val bars = android.view.WindowInsets.Type.systemBars()
            window.insetsController?.apply {
                if (enabled) {
                    systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(bars)
                } else {
                    show(bars)
                    systemBarsBehavior = WindowInsetsController.BEHAVIOR_DEFAULT
                }
            }
        }
    }

    override var panel: PanelBackend? = null
        private set

    private inner class AndroidPanel(private val active: FlasherService) : PanelBackend {
        private val session = active.panel
        override val panelState = session.state
        override val frames = session.frames
        override val profiles by lazy { PanelProfileStore(applicationContext) }
        override fun routes(endpoint: Endpoint) = active.panelRoutes(endpoint)
        override fun connect(device: FleetDevice, route: PanelRoute, mode: PanelMode, profile: PanelMidiProfile?) {
            if (!visible || active !== service) return
            active.requestPanel(device, route, mode, profile) { usb, token ->
                val denied = { session.permission(token, false) }
                try {
                    withPermission(usb, denied) {
                        session.permission(token, visible && service === active && route in active.panelRoutes(route.endpoint))
                    }
                } catch (failure: Exception) {
                    active.recordFailure(failure)
                    denied()
                }
                refreshLogger()
            }
        }
        override fun disconnect() = session.stop()
        override fun press(pointer: Long, control: ControlId) = session.input { press(pointer, control) }
        override fun release(pointer: Long) = session.input { release(pointer) }
        override fun releaseAll() = session.releaseAll()
        private val xyPrefs by lazy { getSharedPreferences("xy_midi", MODE_PRIVATE) }
        override var xyMapping: XyMapping
            get() = XyMapping(xyPrefs.getInt("channel", 1), xyPrefs.getInt("x", 74), xyPrefs.getInt("y", 71),
                XyBank.entries.find { it.name == xyPrefs.getString("bank", null) } ?: XyBank.OPEN_303)
            set(value) {
                xyPrefs.edit().putInt("channel", value.channel).putInt("x", value.xCc)
                    .putInt("y", value.yCc).putString("bank", value.bank.name).apply()
            }
        override fun sendXy(mapping: XyMapping, point: XyPoint, previous: XyPoint?) =
            session.input { sendXy(mapping, point, previous) }
        override fun send(action: PanelAction) = session.input(action)
        override fun learn(enabled: Boolean, control: ControlId?) = session.input { learn(enabled, control) }
        override fun applyProfile(profile: PanelMidiProfile?) = session.input { applyProfile(profile) }
    }

    private var bound = false
    private var visible = false
    private data class UsbRequest(val device: UsbDevice, val epoch: Long, val token: String, val action: () -> Unit, val denied: (() -> Unit)?)
    private var pendingUsb: UsbRequest? = null
    private val usbRequests = java.util.ArrayDeque<UsbRequest>()
    private var automaticPermission: Endpoint? = null
    private val pendingOAuthCallback by lazy { PendingOAuthCallback(SourceCredentialStore(this)) }
    private var exportOperationLogUri: Uri? = null
    private var exportBackupHash: String? = null
    private var exportBackupId: String? = null
    private var exportBackupUri: Uri? = null
    private var restoreOpenBackup = false
    private var openBackupTarget: String? = null
    private var openBackupUri: Uri? = null
    private var romFile: AppAction? = null
    private var romFileUri: Uri? = null
    private var linuxExportUri: Uri? = null
    private var linuxExport: String? = null
    private var importFirmwareUri: Uri? = null
    private var importBackupUris: List<Uri> = emptyList()
    private var logRevision = -1L
    private val prefs get() = getSharedPreferences("browse", MODE_PRIVATE)
    private val updateChannel = when (BuildConfig.UPDATE_CHANNEL) {
        "fdroid" -> AppUpdateChannel.FDROID
        "nightly" -> AppUpdateChannel.NIGHTLY
        else -> null
    }
    private val updatePrefs by lazy { getSharedPreferences("app-updates-${updateChannel?.name}", MODE_PRIVATE) }
    private val updateHandler = Handler(Looper.getMainLooper())
    private val scheduledUpdateCheck = Runnable { checkAppUpdate() }
    private val installedPackage by lazy { packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES) }
    private val installedSigners by lazy {
        installedPackage.signingInfo?.apkContentsSigners.orEmpty().map { FirmwarePackage.sha256(it.toByteArray()) }.toSet()
    }
    private var appRelease: AppUpdateFeed.Release? = null
    private val permissionAction get() = "$packageName.COMPOSE_USB_PERMISSION"
    private fun port(device: UsbMidi) = AppPort("${device.info.id}:${device.usb.deviceName}:${device.generation}", device.label)
    override fun attachBaseContext(base: Context) { super.attachBaseContext(AppLanguage.wrap(base)) }
    private var bankSaveId: String? = null
    private var bankSaveUri: Uri? = null
    private val saveBanks = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        bankSaveUri = uri
        if (uri == null) bankSaveId = null else dispatchBankSave()
    }

    private fun dispatchBankSave() {
        val active = service ?: return
        val uri = bankSaveUri ?: return
        if (active.state.busy) return
        val id = bankSaveId
        bankSaveId = null
        bankSaveUri = null
        if (id == null || active.state.bankBackup?.id != id && active.state.sounds.none { it.id == id }) showFailure(msg("banks_save_failed"))
        else active.saveBankBackup(id, uri)
    }

    private var pickingBankFor: String? = null
    private var soundUri: Uri? = null
    private val pickBank = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        soundUri = uri
        if (uri == null) pickingBankFor = null else dispatchSoundImport()
    }

    private fun dispatchSoundImport() {
        val active = service ?: return
        val uri = soundUri ?: return
        if (!state.value.initialized || active.state.busy) return
        val firmware = FirmwareSounds.entries.singleOrNull { it.name == pickingBankFor }
        soundUri = null
        pickingBankFor = null
        if (firmware != null && !firmware.installationOnly) active.importSound(uri, firmware)
        else showFailure(msg("banks_invalid_file"))
    }

    private val observer: (UiState) -> Unit = { next ->
        state.value = state.value.copy(bankPreview = next.bankPreview?.takeIf { it.device in next.fleet },
            liveSynth = next.liveSynth, sounds = next.sounds, recentSound = next.recentSound,
            bankBackup = next.bankBackup, bankProgress = next.bankProgress, banks = next.banks, sourceColors = next.sourceColors, analyticsAvailable = AndroidAnalytics.get(this).available, analyticsPreference = AndroidAnalytics.get(this).preference, undoAvailable = next.undoAvailable, fleet = next.fleet, jobs = next.jobs,
            historyRetentionMillis = service?.historyRetentionMillis, queueRunning = next.queueRunning, queueStopping = next.queueStopping, catalog = next.catalog, downloads = next.downloads, revisions = next.revisions, instrumentSets = next.instrumentSets, setsDamaged = next.setsDamaged, favorites = next.favorites,
            defaultSourceRefreshHours = BuildConfig.DEFAULT_SOURCE_REFRESH_HOURS, offline = next.offline, backgroundSync = next.backgroundSync, backgroundAvailable = true, busy = next.busy, flashing = next.flashing, experimental = next.experimental,
            ports = next.devices.map(::port), target = next.target?.let(::port), identity = next.identity, chip = next.chip, inspections = next.inspections, diagnostics = next.diagnostics, tools = next.tools,
            ready = next.ready, awaitingPort = next.awaitingPort, candidates = next.reconnectCandidates.map(::port),
            progress = next.progress, status = next.status, logs = next.logs,
            backups = next.recoveryBackups.map { BackupRow(it.id, listOfNotNull(it.id, it.firmwareLabel ?: it.firmware?.toString(),
                resolve(ChipDetector.display(it.flashId)), it.diagnostics.transport).joinToString(" · "), it.dataOnly) },
            recovery = next.recoveryPlan?.let { RecoveryView(it.token, msg(R.string.recovery_confirmation, it.deviceName,
                msg(ChipDetector.classify(it.backup.flashId).labelKey), it.changedSectors, it.backup.id, it.backup.sha256)) })
        refreshLogger()
        if (!next.awaitingPort) automaticPermission = null
        next.automaticReconnect?.let { target ->
            if (visible && pendingUsb == null && automaticPermission != target.endpoint && getSystemService(UsbManager::class.java).deviceList.keys.singleOrNull() == target.usb.deviceName) {
                automaticPermission = target.endpoint; withPermission(target.usb) {}
            }
        }
        dispatchBankSave()
        dispatchSoundImport()
        dispatchBankDocument()
        dispatchRomDocuments()
        dispatchBackupExport()
        dispatchBackupImport()
        dispatchFirmwareImport()
        dispatchOpenBackup()
        dispatchOperationLogExport()
        dispatchOAuthCallback()
        if (visible) checkAppUpdate()
    }
    private val binding = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service?.unobserve(observer)
            service = (binder as FlasherService.LocalBinder).service
            hub = AndroidHub(checkNotNull(service).hub)
            panel = AndroidPanel(checkNotNull(service))
            service?.observe(observer)
            if (visible) service?.onAppOpened()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            hub = null
            panel?.disconnect()
            panel = null
            service?.unobserve(observer)
            service = null
            state.value = state.value.copy(liveSynth = null, busy = true, status = msg(R.string.service_stopped))
        }
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != permissionAction) return
            val pending = pendingUsb ?: return
            if (intent.getStringExtra("request") != pending.token) return
            pendingUsb = null
            val usb = getSystemService(UsbManager::class.java)
            val device = usb.deviceList[pending.device.deviceName]
            if (device != null && device == pending.device && service?.usbEpoch(device.deviceName) == pending.epoch && usb.hasPermission(device)) {
                service?.recordEvent("USB_PERMISSION_GRANTED", device.deviceName)
                runCatching(pending.action).onFailure { service?.recordFailure(it); showFailure(it.appMessage(R.string.usb_permission_denied)) }
            } else {
                service?.recordEvent("USB_PERMISSION_DENIED_OR_STALE", pending.device.deviceName, "WARN")
                pending.denied?.invoke() ?: showFailure(msg(R.string.usb_permission_denied))
            }
            dispatchUsbRequest()
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingReport = savedInstanceState?.getString("inspectionReport")
        bankId = savedInstanceState?.getString("dxId").orEmpty()
        bankCode = savedInstanceState?.getInt("dxCode") ?: 0
        pickingBankFor = savedInstanceState?.getString("soundFirmware")
        soundUri = savedInstanceState?.getString("soundUri")?.let(Uri::parse)
        bankSaveId = savedInstanceState?.getString("bankSaveId")
        bankSaveUri = savedInstanceState?.getString("bankSaveUri")?.let(Uri::parse)
        bankUri = savedInstanceState?.getString("dxUri")?.let(Uri::parse)
        captureOAuthCallback(intent)
        AndroidOperationLogger.get(this).execute { log ->
            val retention = log.retention()
            runOnUiThread { state.value = state.value.copy(operationLogRetention = retention) }
        }
        exportOperationLogUri = savedInstanceState?.getString("exportOperationLogUri")?.let(Uri::parse)
        restoreOpenBackup = savedInstanceState?.getBoolean("restoreOpenBackup") ?: false
        openBackupTarget = savedInstanceState?.getString("openBackupTarget")
        openBackupUri = savedInstanceState?.getString("openBackupUri")?.let(Uri::parse)
        romFileUri = savedInstanceState?.getString("romFileUri")?.let(Uri::parse)
        linuxExportUri = savedInstanceState?.getString("linuxExportUri")?.let(Uri::parse)
        linuxExport = savedInstanceState?.getString("linuxExport")
        romFile = savedInstanceState?.getString("romOp")?.let { op ->
            AppAction(AppActionKind.ROM_FILE, value = op, romPort = savedInstanceState.getString("romPort"),
                board = savedInstanceState.getString("romBoard")?.let(RomBoard::valueOf))
        }
        importFirmwareUri = savedInstanceState?.getString("importFirmwareUri")?.let(Uri::parse)
        importBackupUris = savedInstanceState?.getStringArrayList("importBackupUris")?.map(Uri::parse).orEmpty()
        exportBackupHash = savedInstanceState?.getString("exportBackupHash")
        exportBackupId = savedInstanceState?.getString("exportBackupId")
        exportBackupUri = savedInstanceState?.getString("exportBackupUri")?.let(Uri::parse)
        val appUpdate = updateChannel?.let { channel ->
            appRelease = updatePrefs.getString("release", null)?.let { raw ->
                runCatching { AppUpdateFeed.parse(raw, channel, packageName) }.getOrNull()
            }
            if (updatePrefs.getBoolean("failed", false)) AppUpdate(channel, AppUpdateStatus.UNAVAILABLE)
            else appRelease?.view(channel, installedPackage.longVersionCode, installedSigners) ?: AppUpdate(channel)
        }
        state.value = state.value.copy(initialized = true, language = resources.configuration.locales[0].language.let { if (it in listOf("pl", "zh", "ja")) it else "en" },
            appBuild = AppBuildInfo(installedPackage.versionName ?: BuildConfig.VERSION_NAME, BuildConfig.APP_BUILD_KIND, BuildConfig.APP_BUILD_DATE),
            appUpdate = appUpdate, openWatches = savedInstanceState == null && intent.action == OPEN_WATCHES,
            appearance = prefs.getString("appearance", "SYSTEM") ?: "SYSTEM", browse = BrowseFilters(
                prefs.getString("query", "").orEmpty(), runCatching { FirmwareCategory.valueOf(prefs.getString("category", "ALL")!!) }.getOrDefault(FirmwareCategory.ALL),
                runCatching { FirmwareSort.valueOf(prefs.getString("sort", "NAME")!!) }.getOrDefault(FirmwareSort.NAME), prefs.all["downloaded"].toString().toBoolean(), prefs.all["favorites"].toString().toBoolean(), prefs.getString("source", null)?.takeIf { it.isNotBlank() },
                InstrumentModel.entries.firstOrNull { it.name == prefs.getString("deviceModel", null) }))
        window.setDecorFitsSystemWindows(false)
        registerReceiver(receiver, IntentFilter(permissionAction).apply { addDataScheme("fm1-permission") }, RECEIVER_NOT_EXPORTED)
        setContent { AndroidContent(this) }
        bound = bindService(Intent(this, FlasherService::class.java), binding, BIND_AUTO_CREATE)
    }

    @androidx.compose.runtime.Composable
    internal fun AndroidContent(backend: AppBackend) {
        val snapshot by backend.state.collectAsState()
        val dark = snapshot.appearance == "DARK" ||
            (snapshot.appearance == "SYSTEM" && (androidx.compose.ui.platform.LocalConfiguration.current.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES))
        SideEffect {
            val flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (dark) 0 else flags, flags)
        }
        backend.hub?.let { KeepHubAwake(it) }
        FlasherApp(backend)
    }

    @androidx.compose.runtime.Composable
    private fun KeepHubAwake(hub: HubBackend) {
        val session by hub.state.collectAsState()
        if (session.connected) DisposableEffect(window) {
            val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            window.addFlags(flag)
            onDispose { window.clearFlags(flag) }
        }
    }

    private fun captureOAuthCallback(incoming: Intent?) {
        runCatching { pendingOAuthCallback.capture(incoming) }
            .onFailure { showFailure(msg("auth_storage_error")) }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == OPEN_WATCHES) state.value = state.value.copy(openWatches = true)
        captureOAuthCallback(intent)
        dispatchOAuthCallback()
    }
    private fun dispatchOAuthCallback() {
        val active = service ?: return
        runCatching { pendingOAuthCallback.dispatch(active.state.busy) { uri ->
            active.finishOAuth(uri) {
                runCatching { if (pendingOAuthCallback.complete(uri)) showFailure(AppText.Joined(listOf(active.state.status, msg("auth_login_required")), "\n")) }
                    .onFailure { showFailure(msg("auth_storage_error")) }
            }
        } }
            .onFailure { showFailure(msg("auth_storage_error")) }
    }
    override fun onStart() { super.onStart(); visible = true; service?.onAppOpened(); checkAppUpdate() }
    override fun onStop() {
        visible = false
        updateHandler.removeCallbacks(scheduledUpdateCheck)
        scanOwner = null
        hub?.cancelScan()
        hub?.releaseNote()
        if (isChangingConfigurations && hub?.state?.value?.phase == HubPhase.PERMISSION) hub?.stop()
        if (!isChangingConfigurations) service?.onAppClosed()
        else if (panel?.panelState?.value?.phase == PanelPhase.PERMISSION) panel?.disconnect()
        else panel?.releaseAll()
        super.onStop()
    }
    override fun onDestroy() {
        service?.unobserve(observer)
        if (bound) unbindService(binding)
        unregisterReceiver(receiver)
        super.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("exportOperationLogUri", exportOperationLogUri?.toString())
        outState.putBoolean("restoreOpenBackup", restoreOpenBackup)
        outState.putString("openBackupTarget", openBackupTarget)
        outState.putString("openBackupUri", openBackupUri?.toString())
        outState.putString("romFileUri", romFileUri?.toString())
        outState.putString("linuxExportUri", linuxExportUri?.toString())
        outState.putString("linuxExport", linuxExport)
        outState.putString("romOp", romFile?.value)
        outState.putString("romPort", romFile?.romPort)
        outState.putString("romBoard", romFile?.board?.name)
        outState.putString("importFirmwareUri", importFirmwareUri?.toString())
        outState.putStringArrayList("importBackupUris", ArrayList(importBackupUris.map(Uri::toString)))
        outState.putString("exportBackupHash", exportBackupHash)
        outState.putString("exportBackupId", exportBackupId); outState.putString("exportBackupUri", exportBackupUri?.toString())
        outState.putString("dxId", bankId)
        outState.putInt("dxCode", bankCode)
        outState.putString("soundFirmware", pickingBankFor)
        outState.putString("soundUri", soundUri?.toString())
        outState.putString("bankSaveId", bankSaveId)
        outState.putString("bankSaveUri", bankSaveUri?.toString())
        outState.putString("dxUri", bankUri?.toString())
        outState.putString("inspectionReport", pendingReport)
        super.onSaveInstanceState(outState)
    }
    override fun saveBrowse(filters: BrowseFilters) {
        service?.saveBrowse(mapOf("query" to filters.query, "category" to filters.category.name, "sort" to filters.sort.name, "downloaded" to filters.downloadedOnly.toString(), "favorites" to filters.favoritesOnly.toString(), "source" to filters.sourceId.orEmpty(), "deviceModel" to filters.model?.name.orEmpty()))
        prefs.edit().putString("deviceModel", filters.model?.name).putString("source", filters.sourceId.orEmpty()).putString("query", filters.query).putString("category", filters.category.name).putString("sort", filters.sort.name)
            .putBoolean("downloaded", filters.downloadedOnly).putBoolean("favorites", filters.favoritesOnly).apply()
    }
    override fun document(name: String): String = runCatching { assets.open("docs/$name").bufferedReader().use { it.readText() } }.getOrElse { getString(R.string.about_document_unavailable) }
    private fun showFailure(text: AppText) {
        service?.recordEvent("UI_STATUS", resolve(text))
        state.value = state.value.copy(status = text)
    }
    override fun screen(screen: AnalyticsScreen) { AndroidAnalytics.get(this).screen(screen) }
    private var pendingReport: String? = null
    private val saveReport = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val report = pendingReport
        pendingReport = null
        if (uri != null && report != null) lifecycleScope.launch {
            try {
                runInterruptible(Dispatchers.IO) {
                    checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { it.write(report.encodeToByteArray()) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showFailure(msg(R.string.logger_save_failed))
            }
        }
    }

    override fun exportInspection(reading: DeviceReading) {
        if (pendingReport != null) return
        pendingReport = reading.report(state.value.appBuild?.version, false)
        try {
            saveReport.launch("fm1-inspection-${reading.time}.json")
        } catch (_: Exception) {
            pendingReport = null
            showFailure(msg(R.string.logger_save_failed))
        }
    }

    override fun perform(action: AppAction) {
        when (action.kind) {
            AppActionKind.APP_UPDATE_CHECK -> { checkAppUpdate(manual = true); return }
            AppActionKind.APP_UPDATE_OPEN, AppActionKind.APP_UPDATE_ADD_REPO -> {
                openAppUpdate(addRepo = action.kind == AppActionKind.APP_UPDATE_ADD_REPO)
                return
            }
            else -> Unit
        }
        if (action.kind == AppActionKind.ANALYTICS_PREFERENCE) {
            runCatching { AndroidAnalytics.get(this).setPreference(AnalyticsPreference.valueOf(action.id)) }
                .onFailure { showFailure(msg("analytics_save_failed")) }
            state.value = state.value.copy(analyticsPreference = AndroidAnalytics.get(this).preference)
            return
        }
        try { dispatch(action) } catch (failure: Exception) { service?.recordFailure(failure); showFailure(failure.appMessage(R.string.library_change_error)) }
    }

    private fun checkAppUpdate(manual: Boolean = false) {
        val previous = state.value.appUpdate ?: return
        if (!visible || previous.status == AppUpdateStatus.CHECKING || !canOpenAppUpdate()) return
        val interval = BuildConfig.APP_UPDATE_INTERVAL_MINUTES * 60_000L
        val sinceLastCheck = System.currentTimeMillis() - updatePrefs.getLong("last_check", 0)
        updateHandler.removeCallbacks(scheduledUpdateCheck)
        if (!manual && sinceLastCheck in 0 until interval) {
            if (previous.channel == AppUpdateChannel.NIGHTLY) {
                updateHandler.postDelayed(scheduledUpdateCheck, interval - sinceLastCheck)
            }
            return
        }
        state.value = state.value.copy(appUpdate = previous.copy(status = AppUpdateStatus.CHECKING))
        lifecycleScope.launch {
            val fetched = try {
                runInterruptible(Dispatchers.IO) {
                    AppUpdateFeed.fetch(previous.channel, packageName) { !state.value.offline }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (state.value.offline) {
                state.value = state.value.copy(appUpdate = previous)
                return@launch
            }
            val saved = updatePrefs.edit().putLong("last_check", System.currentTimeMillis()).putBoolean("failed", fetched == null)
            val result = fetched?.let { (raw, release) ->
                appRelease = release
                saved.putString("release", raw)
                release.view(previous.channel, installedPackage.longVersionCode, installedSigners)
            } ?: AppUpdate(previous.channel, AppUpdateStatus.UNAVAILABLE)
            saved.apply()
            state.value = state.value.copy(appUpdate = result)
            if (previous.channel == AppUpdateChannel.NIGHTLY) checkAppUpdate()
        }
    }

    private fun canOpenAppUpdate(): Boolean {
        val active = service?.state ?: return false
        return !active.offline && !active.busy && !active.flashing && !active.queueRunning
    }

    private fun openAppUpdate(addRepo: Boolean) {
        val update = state.value.appUpdate ?: return
        if (!canOpenAppUpdate() || (!addRepo && update.status != AppUpdateStatus.AVAILABLE)) return
        fun launch(uri: String, target: String? = null): Boolean = try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(target))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
        when (update.channel) {
            AppUpdateChannel.NIGHTLY -> if (!addRepo) appRelease?.let { launch(it.nightlyPage) }
            AppUpdateChannel.FDROID -> {
                if (!addRepo && launch("market://details?id=$packageName", "org.fdroid.fdroid")) return
                val repoUri = appRelease?.repoFingerprint?.let {
                    Uri.parse(AppUpdateFeed.FDROID_REPO).buildUpon().scheme("fdroidrepos")
                        .appendQueryParameter("fingerprint", it).build().toString()
                }
                if (repoUri == null || !launch(repoUri)) launch(AppUpdateFeed.FDROID_HELP)
            }
        }
    }
    private fun dispatch(action: AppAction) {
        val active = service ?: return
        val next = active.state
        active.recordAction(action)
        when (action.kind) {
            AppActionKind.APP_UPDATE_CHECK, AppActionKind.APP_UPDATE_OPEN, AppActionKind.APP_UPDATE_ADD_REPO -> Unit
            AppActionKind.LOG_RETENTION -> if (next.experimental && !next.busy) AndroidOperationLogger.get(this).execute { log ->
                val result = runCatching { log.setRetention(action.id) }
                val retention = log.retention()
                runOnUiThread {
                    state.value = state.value.copy(operationLogRetention = retention)
                    if (result.isFailure) showFailure(msg("library_change_error"))
                }
            }
            AppActionKind.HISTORY_RETENTION -> if (!next.busy) {
                val period = requireNotNull(flashHistoryRetentionPeriods.find { it.id == action.id })
                active.setHistoryRetention(period.millis)
            }
            AppActionKind.HISTORY_CLEAR -> if (!next.busy) active.clearHistory()
            AppActionKind.LOG_CLEAR -> active.clearOperationLog()
            AppActionKind.LOG_EXPORT -> if (next.experimental && !next.busy) startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE, "fm1-operations-${System.currentTimeMillis()}.jsonl"), 62)
            AppActionKind.ANALYTICS_PREFERENCE -> Unit
            AppActionKind.CLEAR_DOWNLOADS -> active.clearDownloads()
            AppActionKind.UNDO_REMOVE -> active.undoRemove()
            AppActionKind.DEVICE_COLOR -> active.configureDevice(action.id, color = action.value.toInt())
            AppActionKind.DEVICE_ALIAS -> active.configureDevice(action.id, alias = action.value)
            AppActionKind.DEVICE_CHIP -> active.configureDevice(action.id, chip = FlashChip.valueOf(action.value))
            AppActionKind.DEVICE_PAIR -> active.pairDevice(action.id, action.value)
            AppActionKind.READ_BANKS -> active.readBanks(requireNotNull(action.bankRead))
            AppActionKind.DISCARD_BANKS -> active.discardBankBackup(action.id)
            AppActionKind.SAVE_BANKS -> {
                val filename = next.bankBackup?.takeIf { it.id == action.id }?.filename
                    ?: next.sounds.singleOrNull { it.id == action.id }?.filename ?: return
                if (next.busy || bankSaveId != null) return
                bankSaveId = action.id
                try { saveBanks.launch(filename) }
                catch (_: ActivityNotFoundException) {
                    bankSaveId = null
                    showFailure(msg("banks_save_failed"))
                }
            }
            AppActionKind.PICK_BANK -> {
                if (next.busy || pickingBankFor != null) return
                pickingBankFor = action.id
                try { pickBank.launch(arrayOf("*/*")) }
                catch (_: ActivityNotFoundException) {
                    pickingBankFor = null
                    showFailure(msg("banks_invalid_file"))
                }
            }
            AppActionKind.COPY_FACTORY_SOUNDS -> active.copyFactorySounds(action.id)
            AppActionKind.NEW_SHRUB -> active.newShrub()
            AppActionKind.NEW_JR106 -> active.newJr106()
            AppActionKind.NEW_JPT8 -> active.newJpt8()
            AppActionKind.EDIT_SOUND -> active.editSound(action)
            AppActionKind.REMOVE_SOUND -> active.removeSound(action.id)
            AppActionKind.PREVIEW_SOUND -> {
                val device = next.fleet.singleOrNull { it.id == action.value && it.endpoint != null } ?: return
                active.previewSound(action.id, device)
            }
            AppActionKind.DISMISS_BANK -> active.dismissSound()
            AppActionKind.SEND_BANKS -> {
                val request = requireNotNull(action.bankTransfer)
                request.custom?.let { selection ->
                    val preview = state.value.bankPreview
                    if (preview?.device != request.device || preview.file !== selection.file) return
                    active.dismissSound()
                }
                active.sendBanks(request)
            }
            AppActionKind.QUEUE_ADD -> active.enqueue(action.id, action.value, action.forceUnknown, action.confirmedHash, action.recovery)
            AppActionKind.QUEUE_REMOVE -> active.cancelJob(action.id)
            AppActionKind.QUEUE_STOP -> active.stopQueue()
            AppActionKind.QUEUE_START -> {
                if (next.busy || action.id != FleetPolicy.token(next.jobs)) return
                foreground(Intent(this, FlasherService::class.java).setAction("QUEUE")
                    .putExtra("plan", action.id).putExtra("smkConfirmation", action.confirmedHash)
                    .putExtra("recoveryConfirmation", action.confirmedHash)
                    .apply {
                        for ((option, jobs) in action.soundJobs.groupBy({ it.second }, { it.first })) {
                            putExtra("sounds_${option.name}", jobs.toTypedArray())
                        }
                    })
            }
            AppActionKind.BACKGROUND_SYNC -> active.setBackgroundSync(action.id.toBooleanStrict())
            AppActionKind.SOURCE_COLOR -> active.setSourceColor(action.id, action.value.takeIf(String::isNotEmpty)?.let(SourceColor::valueOf))
            AppActionKind.SOURCE_MOVE -> active.moveSource(action.id, action.value.toInt())
            AppActionKind.SOURCE_ENABLE -> active.setSourceEnabled(action.id, action.value.toBooleanStrict())
            AppActionKind.SOURCE_CHECK -> active.checkSource(action.id)
            AppActionKind.SOURCE_REMOVE -> active.removeSource(action.id)
            AppActionKind.SOURCE_RESTORE -> active.restoreSources()
            AppActionKind.AUTH_LOGIN -> active.beginOAuth(action.id) { address -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) }
            AppActionKind.SOURCE_SAVE -> {
                val config = action.source ?: return
                state.value = state.value.copy(sourceError = null, savedSourceId = null)
                active.configureSource(action.id.ifEmpty { null }, config.name, config.url, config.hours, config.packages, config.artwork, false, config.provider, config.authentication, config.packageChips) { savedId, failure ->
                    state.value = state.value.copy(sourceError = failure, savedSourceId = savedId)
                    failure?.let(::showFailure)
                }
            }
            AppActionKind.PORTS_REFRESH -> active.refreshDevices()
            AppActionKind.REFRESH -> active.refreshCatalog()
            AppActionKind.OFFLINE -> active.setOffline(action.id.toBooleanStrict())
            AppActionKind.FAVORITE -> active.toggleFavorite(action.id)
            AppActionKind.DOWNLOAD -> next.catalog?.entries?.singleOrNull { it.key == action.id && (action.value.isEmpty() || it.sha256 == action.value) }?.let(active::download)
            AppActionKind.USE -> active.useLocal(action.id)
            AppActionKind.REMOVE -> active.removeLocal(action.id)
            AppActionKind.UPDATE_ALL -> active.updateDownloads()
            AppActionKind.CONNECT -> next.devices.singleOrNull { port(it).id == action.id }?.let { target -> withPermission(target.usb) { if (active.state.devices.any { it.endpoint == target.endpoint }) active.connect(target.info.id) } }
            AppActionKind.CHIP -> active.setChip(FlashChip.valueOf(action.id))
            AppActionKind.RECONNECT -> next.reconnectCandidates.singleOrNull { port(it).id == action.id }?.let { target -> withPermission(target.usb) { active.resumeWith(target.endpoint) } }
            AppActionKind.FLASH -> showFailure(msg("not_applicable"))
            AppActionKind.EXPERIMENTAL -> active.setExperimental(action.id.toBooleanStrict())
            AppActionKind.LOGGER_REFRESH -> refreshLogger()
            AppActionKind.LOGGER_TOGGLE -> { active.toggleMonitor(); refreshLogger() }
            AppActionKind.LOGGER_CLEAR -> { active.monitor.log.clear(); refreshLogger() }
            AppActionKind.LOGGER_PORT -> {
                if (!next.experimental || next.busy || active.monitor.running) return
                val target = active.monitor.ports().singleOrNull { it.key == action.id } ?: return
                if (target.key in active.monitor.selected) { active.monitor.selected.remove(target.key); refreshLogger() }
                else withPermission(target.usb) { if (!active.state.busy && active.state.experimental && !active.monitor.running) { active.monitor.selected.add(target.key); refreshLogger() } }
            }
            AppActionKind.LOGGER_EXPORT -> if (next.experimental) startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE, "midi-log-${System.currentTimeMillis()}.txt"), 41)
            AppActionKind.EXPORT_LINUX -> if (!next.busy) {
                linuxExport = action.id
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 67)
            }
            AppActionKind.ROM_FILE -> if (!next.busy && next.experimental) {
                service?.invalidateToolPlan()
                romFile = action
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 66)
            }
            AppActionKind.IMPORT_FIRMWARE -> if (!next.busy) {
                val discovered = action.discovered
                if (discovered != null) active.importDiscovered(discovered, action.build)
                else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 64)
            }
            AppActionKind.TOOLS_OPEN_EXPORT, AppActionKind.TOOLS_OPEN_IMPORT -> if (!next.busy && next.identity?.isSmkOpen == true &&
                next.target?.let { port(it).id } == action.id) {
                openBackupTarget = action.id
                restoreOpenBackup = action.kind == AppActionKind.TOOLS_OPEN_IMPORT
                val picker = Intent(if (restoreOpenBackup) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(if (restoreOpenBackup) "*/*" else "application/zip")
                if (!restoreOpenBackup) picker.putExtra(Intent.EXTRA_TITLE, "SMK37-OPEN-backup.zip")
                startActivityForResult(picker, 65)
            }
            AppActionKind.TOOLS_INSPECT -> active.inspectTools(action.id)
            AppActionKind.TOOLS_IMPORT -> if (!next.busy) startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 63)
            AppActionKind.TOOLS_READ, AppActionKind.TOOLS_PREPARE, AppActionKind.TOOLS_WRITE,
            AppActionKind.TOOLS_MIDI_INFO, AppActionKind.TOOLS_MIDI_BACKUP -> startTools(action)
            AppActionKind.RECOVERY_ENTER -> next.target?.takeIf { port(it).id == action.id && !next.busy && next.experimental }?.let { target -> withPermission(target.usb) { if (active.state.target?.endpoint == target.endpoint) active.enterDownloadMode() } }
            AppActionKind.RECOVERY_BACKUP, AppActionKind.RECOVERY_PREPARE, AppActionKind.RECOVERY_WRITE -> startRecovery(action)
            AppActionKind.RECOVERY_EXPORT -> if (!next.busy && next.recoveryBackups.any { it.id == action.id }) {
                val backup = next.recoveryBackups.single { it.id == action.id }
                if (action.confirmedHash.isNotEmpty() && action.confirmedHash != backup.sha256) {
                    showFailure(msg("recovery_backup_corrupt"))
                    return
                }
                exportBackupHash = backup.sha256
                exportBackupId = action.id
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, "${backup.exportStem}.zip"), 61)
            }
            AppActionKind.LANGUAGE -> {
                require(action.id in listOf("en", "pl", "zh", "ja")); state.value = state.value.copy(language = action.id)
                AppLanguage.choose(this, if (action.id == "zh") "zh-Hans" else action.id)
            }
            AppActionKind.APPEARANCE -> {
                require(action.id in listOf("SYSTEM", "LIGHT", "DARK")); prefs.edit().putString("appearance", action.id).apply()
                state.value = state.value.copy(appearance = action.id)
            }
            AppActionKind.OPEN_LINK -> {
                val uri = Uri.parse(action.id); require(uri.scheme in listOf("https", "http", "mailto"))
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        }
    }
    private fun refreshLogger() {
        val monitor = service?.monitor ?: return
        val snapshot = monitor.log.snapshotIfChanged(logRevision)
        if (snapshot != null) logRevision = snapshot.revision
        state.value = state.value.copy(monitorPorts = monitor.ports().map { AppPort(it.key, it.label) }, monitorSelected = monitor.selected.toSet(),
            monitorRunning = monitor.running, monitorDraining = monitor.draining,
            monitorRows = snapshot?.entries?.map { LogRow(it.sequence, it.source, it.channel, it.type, it.line(true)) } ?: state.value.monitorRows,
            monitorStatus = snapshot?.let { AppText.Joined(listOf(msg(R.string.logger_status, it.total, it.evicted, it.lostBytes), msg(if (monitor.running) R.string.logger_running else R.string.logger_stopped)), "\n") }
                ?: msg(if (monitor.running) R.string.logger_running else R.string.logger_stopped))
    }
    private fun withPermission(device: UsbDevice, denied: (() -> Unit)? = null, action: () -> Unit) {
        val active = service ?: return
        val usb = getSystemService(UsbManager::class.java)
        val request = UsbRequest(device, active.usbEpoch(device.deviceName), java.util.UUID.randomUUID().toString(), action, denied)
        if (usb.deviceList[device.deviceName] != device) { denied?.invoke() ?: showFailure(msg(R.string.usb_port_gone)); return }
        if (usb.hasPermission(device)) { action(); return }
        // A bank/diagnostic request can take over the same Android grant. Keep the token
        // bound to this attachment, but invalidate the waiting panel's session first.
        val pending = pendingUsb
        if (pending != null && pending.device == device && pending.epoch == request.epoch) {
            if (pending.denied != null && denied == null) {
                active.panel.stop()
                pendingUsb = request.copy(token = pending.token)
            } else denied?.invoke()
            return
        }
        val queued = usbRequests.firstOrNull { it.device == device && it.epoch == request.epoch }
        if (queued != null) {
            if (queued.denied == null || denied != null) { denied?.invoke(); return }
            active.panel.stop()
            usbRequests.remove(queued)
        }
        usbRequests.add(request)
        dispatchUsbRequest()
    }
    private fun dispatchUsbRequest() {
        if (pendingUsb != null) return
        val usb = getSystemService(UsbManager::class.java)
        while (usbRequests.isNotEmpty()) {
            val request = usbRequests.removeFirst()
            if (usb.deviceList[request.device.deviceName] != request.device || service?.usbEpoch(request.device.deviceName) != request.epoch) { request.denied?.invoke(); continue }
            if (usb.hasPermission(request.device)) { request.action(); continue }
            pendingUsb = request
            service?.recordEvent("USB_PERMISSION_REQUESTED", request.device.deviceName)
            usb.requestPermission(request.device, PendingIntent.getBroadcast(this, request.token.hashCode(),
                Intent(permissionAction).setPackage(packageName).setData(Uri.parse("fm1-permission:${request.token}"))
                    .putExtra("request", request.token), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT))
            return
        }
    }
    private fun foreground(intent: Intent) {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !prefs.getBoolean("notificationAsked", false)) {
            prefs.edit().putBoolean("notificationAsked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 5)
        }
        // Start Android's foreground deadline only after the panel has released the ports.
        val owner = service ?: return
        owner.stopPanelThen { if (service === owner && visible) startForegroundService(intent) }
    }
    private fun startTools(action: AppAction) {
        val active = service ?: return
        val midiMode = action.kind in listOf(AppActionKind.TOOLS_MIDI_INFO, AppActionKind.TOOLS_MIDI_BACKUP)
        if (active.state.busy || (!midiMode && !active.state.experimental)) return
        val rom = getSystemService(UsbManager::class.java).deviceList.values.filter(ChipDetector::supports)
        fun begin(device: UsbDevice) {
            withPermission(device) {
                if (!active.state.busy && (midiMode || active.state.experimental)) {
                    foreground(Intent(this, FlasherService::class.java).setAction(action.kind.name)
                        .putExtra("deviceName", device.deviceName).putExtra("deviceId", device.deviceId)
                        .putExtra("operation", action.value).putExtra("token", action.id).putExtra("sourceBackup", action.id)
                        .putExtra("packageKey", action.id).putExtra("packageHash", action.confirmedHash)
                        .putExtra("autoFirmwareChip", action.autoFirmwareChip?.name)
                        .putExtra("board", action.board?.name).putExtra("bootUri", action.bootUri))
                }
            }
        }
        when {
            midiMode -> active.state.target?.usb?.let(::begin) ?: showFailure(msg("tools_connect"))
            rom.size == 1 && action.romPort == null -> begin(rom.single())
            rom.isNotEmpty() || action.kind == AppActionKind.TOOLS_WRITE -> showFailure(msg("tools_connect"))
            else -> {
                val target = active.state.devices.singleOrNull { port(it).id == action.romPort }
                if (target == null) { showFailure(msg("tools_connect")); return }
                withPermission(target.usb) {
                    active.switchToRom(target) { if (!isDestroyed && service === active) begin(it) }
                }
            }
        }
    }

    private fun dispatchOpenBackup() {
        val active = service ?: return
        val uri = openBackupUri ?: return
        val targetId = openBackupTarget
        val restore = restoreOpenBackup
        if (active.state.busy) return
        openBackupTarget = null
        openBackupUri = null
        val target = active.state.target?.takeIf { port(it).id == targetId }
        if (target == null) showFailure(msg("usb_port_gone"))
        else withPermission(target.usb) { active.transferOpenBackup(target.endpoint, uri, restore) }
    }

    private fun dispatchRomDocuments() {
        val active = service ?: return
        if (active.state.busy) return
        val tree = linuxExportUri
        val id = linuxExport
        if (tree != null && id != null) {
            linuxExport = null
            linuxExportUri = null
            active.exportLinux(id, tree)
            return
        }
        val uri = romFileUri ?: return
        val action = romFile ?: return
        romFile = null
        romFileUri = null
        val prepare = action.copy(kind = AppActionKind.TOOLS_PREPARE)
        if (action.value == FlashOperation.MBOOT_3.name) startTools(prepare.copy(bootUri = uri.toString()))
        else active.importFirmware(uri) { entry ->
            if (!isDestroyed && service === active) startTools(prepare.copy(id = entry.key, confirmedHash = entry.sha256))
        }
    }

    private fun dispatchFirmwareImport() {
        val active = service ?: return
        val uri = importFirmwareUri ?: return
        if (active.state.busy) return
        importFirmwareUri = null
        active.importFirmware(uri)
    }

    private fun dispatchBackupImport() {
        val active = service ?: return
        if (active.state.busy || importBackupUris.isEmpty()) return
        val uris = importBackupUris; importBackupUris = emptyList()
        active.importTools(uris)
    }
    private fun startRecovery(action: AppAction) {
        val active = service ?: return
        if (active.state.busy || !active.state.experimental) return
        if (action.kind == AppActionKind.RECOVERY_PREPARE && !Recovery.eligible(active.state.ready)) { showFailure(msg(R.string.recovery_v15_only)); return }
        val plan = active.state.recoveryPlan
        if (action.kind == AppActionKind.RECOVERY_WRITE && plan?.token != action.id) { showFailure(msg(R.string.recovery_no_plan)); return }
        val device = getSystemService(UsbManager::class.java).deviceList.values.filter(ChipDetector::supports).singleOrNull()
        if (device == null) { showFailure(msg(R.string.recovery_help)); return }
        withPermission(device) {
            if (!active.state.busy && active.state.experimental) foreground(Intent(this, FlasherService::class.java).setAction(action.kind.name)
                .putExtra("deviceName", device.deviceName).putExtra("deviceId", device.deviceId).putExtra("token", plan?.token))
        }
    }
    private fun dispatchOperationLogExport() {
        val active = service ?: return
        val uri = exportOperationLogUri ?: return
        // Returning from DocumentsUI starts a library refresh before the result arrives.
        if (active.state.busy) return
        exportOperationLogUri = null
        if (active.state.experimental) active.exportOperationLog(uri)
        else showFailure(msg(R.string.experimental_disabled))
    }
    private fun dispatchBackupExport() {
        val active = service ?: return; val id = exportBackupId ?: return; val uri = exportBackupUri ?: return
        if (active.state.busy) return
        val hash = exportBackupHash ?: return
        exportBackupHash = null
        exportBackupId = null
        exportBackupUri = null
        active.exportRecovery(id, hash, uri)
    }
    @Deprecated("Platform document picker API")
    private var bankId = ""
    private var bankCode = 0
    private var bankUri: Uri? = null
    private val documents = listOf(BankOp.SYX, BankOp.PACKED, BankOp.ZIP, BankOp.EXPORT, BankOp.EXPORT_SET, BankOp.IMPORT_FILE)

    override fun startLive(device: FleetDevice, firmware: FirmwareSounds) { service?.startLive(device, firmware) }
    override fun liveChange(token: Long, revision: Long, key: Int, code: Int) {
        service?.liveChange(token, revision, key, code)
    }
    override fun liveDrawing(token: Long, revision: Long, drawing: ShrubGroup) {
        service?.liveDrawing(token, revision, drawing)
    }
    override fun loadLive(token: Long, id: String, address: Int) { service?.loadLive(token, id, address) }
    override fun saveLive(token: Long, name: String, slot: Int) { service?.saveLive(token, name, slot) }
    override fun stopLive(token: Long) { service?.stopLive(token) }

    override fun bank(action: BankAction) {
        if (action.op == BankOp.RECEIVE || action.op == BankOp.PLAN) {
            val owner = service ?: return
            val target = owner.state.devices.singleOrNull() ?: return
            if (!action.targets(target.endpoint)) {
                showFailure(msg(R.string.dx_port))
                return
            }
            withPermission(target.usb) {
                if (owner.state.devices.singleOrNull()?.endpoint == target.endpoint) owner.bank(action)
            }
            return
        }
        if (action.op !in documents) {
            service?.bank(action)
            return
        }
        bankId = action.id
        bankCode = documents.indexOf(action.op) + 71
        val export = bankCode in 74..75
        val intent = Intent(if (export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
        intent.type = if (!export) "*/*" else if (bankCode == 74) "application/octet-stream" else "application/zip"
        if (export) intent.putExtra(Intent.EXTRA_TITLE, if (bankCode == 74) "DX7.syx" else "DX7-ABCD.zip")
        try { startActivityForResult(intent, bankCode) }
        catch (_: ActivityNotFoundException) { showFailure(msg(R.string.dx_error)) }
    }

    private fun dispatchBankDocument() {
        val uri = bankUri ?: return
        val owner = service ?: return
        if (!state.value.initialized || owner.state.busy) return
        val op = documents.getOrNull(bankCode - 71) ?: return
        bankUri = null
        owner.bank(BankAction(op, bankId, uri.lastPathSegment.orEmpty().substringAfterLast('/')), uri)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode in 71..76) {
            bankCode = requestCode
            bankUri = if (resultCode == RESULT_OK) data?.data else null
            dispatchBankDocument()
            return
        }
        if (requestCode == 67) {
            linuxExportUri = if (resultCode == RESULT_OK) data?.data else null
            if (linuxExportUri == null) linuxExport = null
            dispatchRomDocuments()
        }
        if (requestCode == 66) {
            romFileUri = if (resultCode == RESULT_OK) data?.data else null
            if (romFileUri == null) romFile = null
            dispatchRomDocuments()
        }
        if (requestCode == 65) {
            openBackupUri = if (resultCode == RESULT_OK) data?.data else null
            if (openBackupUri == null) openBackupTarget = null
            dispatchOpenBackup()
        }
        if (requestCode == 64 && resultCode == RESULT_OK) {
            importFirmwareUri = data?.data
            dispatchFirmwareImport()
        }
        if (requestCode == 63 && resultCode == RESULT_OK) {
            importBackupUris = data?.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } }
                ?: listOfNotNull(data?.data)
            if (importBackupUris.size !in 1..2) { importBackupUris = emptyList(); showFailure(msg("tools_import_help")) }
            dispatchBackupImport()
        }
        if (requestCode == 62) {
            exportOperationLogUri = if (resultCode == RESULT_OK) data?.data else null
            dispatchOperationLogExport()
        }
        if (requestCode == 61) { exportBackupUri = if (resultCode == RESULT_OK) data?.data else null; if (exportBackupUri == null) { exportBackupId = null; exportBackupHash = null }; dispatchBackupExport() }
        if (requestCode == 41 && resultCode == RESULT_OK && service?.state?.experimental == true) {
            val snapshot = service!!.monitor.log.snapshot(); val uri = data?.data ?: return
            Thread {
                val result = runCatching { checkNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use(snapshot::writeTo) }
                runOnUiThread { showFailure(msg(if (result.isSuccess) R.string.logger_saved else R.string.logger_save_failed)) }
            }.start()
        }
    }
}
