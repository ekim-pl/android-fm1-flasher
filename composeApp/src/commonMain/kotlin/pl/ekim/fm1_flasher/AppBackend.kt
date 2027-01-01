package pl.ekim.fm1_flasher

import kotlinx.coroutines.flow.StateFlow

val flashHistoryRetentionPeriods = RetentionPeriod.entries - RetentionPeriod.FOURTEEN_DAYS

data class AppPort(val id: String, val label: String)
data class LogRow(val id: Long, val source: String, val channel: Int?, val type: String, val text: String)
data class BackupRow(val id: String, val label: String, val dataOnly: Boolean = false)
data class ToolsView(val backupId: String, val hash: String, val info: DeviceDiagnostics, val analysis: FlashLayout.Analysis?,
    val operation: FlashOperation? = null, val changed: List<Int> = emptyList(), val target: FlashLayout.Analysis? = null,
    val token: String? = null, val layoutChanges: Boolean = false,
    val board: BoardReport? = null, val manual: RomBoard? = null, val source: String? = null,
    val romSession: Long? = null, val catalogWarning: Boolean = false,
    val declarations: List<String> = emptyList(), val inputHash: String? = null,
    val ranges: List<IntRange> = emptyList(), val impacts: List<ResourceImpact> = emptyList(),
    val modelChange: Pair<String, String>? = null, val restoreImpact: RestoreImpact? = null,
    val memory: AppText? = null, val restart: AppText? = null)
data class RecoveryView(val token: String, val confirmation: AppText)
enum class AppUpdateChannel(val labelKey: String, val openKey: String) {
    FDROID("app_update_fdroid", "app_update_open_fdroid"),
    NIGHTLY("app_update_nightly", "app_update_open_nightly"),
}
enum class AppUpdateStatus(val labelKey: String) {
    CHECKING("app_update_checking"), CURRENT("app_update_current"), AVAILABLE("app_update_available"),
    UNAVAILABLE("app_update_unavailable"), INCOMPATIBLE("app_update_incompatible"),
}
data class AppUpdate(
    val channel: AppUpdateChannel,
    val status: AppUpdateStatus? = null,
    val version: String? = null,
)
data class AppBuildInfo(val version: String, val kind: String, val date: String?)
data class BankPreview(val device: FleetDevice, val filename: String, val file: UserBank, val soundId: String? = null)
data class LiveView(val token: Long, val firmware: FirmwareSounds, val device: String, val buffer: LivePatch? = null,
                    val saving: Boolean = false, val loading: Boolean = false, val revision: Long = 0,
                    val notice: AppText? = null)
data class AppSnapshot(
    val liveSynth: LiveView? = null,
    val sounds: List<SoundBank> = emptyList(), val recentSound: String? = null,
    val bankPreview: BankPreview? = null, val bankBackup: BankBackup? = null,
    val isIos: Boolean = false,
    val bankWriteAvailable: Boolean = true,
    val bankProgress: BankProgress? = null,
    val banks: BankLibraryView? = null,
    val defaultSourceRefreshHours: Int = 8,
    val sourceColors: Map<String, SourceColor> = emptyMap(), val sourceManagementAvailable: Boolean = true,
    val analyticsAvailable: Boolean = false, val analyticsPreference: AnalyticsPreference = AnalyticsPreference.DEFAULT,
    val undoAvailable: Boolean = false, val fleetAvailable: Boolean = false, val fleet: List<FleetDevice> = emptyList(),
    val jobs: List<FlashJob> = emptyList(), val queueRunning: Boolean = false, val queueStopping: Boolean = false,
    val historyRetentionMillis: Long? = 30L * 86_400_000,
    val operationLogRetention: RetentionPeriod = OperationLog.DEFAULT_RETENTION,
    val backgroundSync: Boolean = false,
    val backgroundAvailable: Boolean = false,
    val savedSourceId: String? = null,
    val sourceError: AppText? = null,
    val initialized: Boolean = false,
    val catalog: Catalog? = null, val downloads: List<LocalPackage> = emptyList(),
    val instrumentSets: List<InstrumentSet> = emptyList(),
    val setsDamaged: Boolean = false,
    val revisions: List<FirmwareRevision> = emptyList(),
    val favorites: Set<String> = emptySet(), val offline: Boolean = false,
    val busy: Boolean = true, val flashing: Boolean = false, val experimental: Boolean = false,
    val ports: List<AppPort> = emptyList(), val target: AppPort? = null, val identity: FirmwareIdentity? = null,
    val openWatches: Boolean = false,
    val inspections: InspectionLog = InspectionLog(),
    val diagnostics: DeviceDiagnostics? = null, val tools: ToolsView? = null,
    val chip: FlashChip = FlashChip.UNKNOWN, val ready: CatalogEntry? = null,
    val awaitingPort: Boolean = false, val candidates: List<AppPort> = emptyList(),
    val progress: Int = -1, val status: AppText = msg("loading_catalog"), val logs: List<AppText> = emptyList(),
    val monitorPorts: List<AppPort> = emptyList(), val monitorSelected: Set<String> = emptySet(),
    val monitorRunning: Boolean = false, val monitorDraining: Boolean = false,
    val monitorRows: List<LogRow> = emptyList(), val monitorStatus: AppText = msg("logger_stopped"),
    val backups: List<BackupRow> = emptyList(), val recovery: RecoveryView? = null,
    val usbRecovery: Boolean = false,
    val firmwareImportAvailable: Boolean = false,
    val language: String = "en", val appearance: String = "SYSTEM", val browse: BrowseFilters = BrowseFilters(),
    val appBuild: AppBuildInfo? = null, val appUpdate: AppUpdate? = null,
)
enum class AppActionKind {
    HISTORY_RETENTION, HISTORY_CLEAR, ANALYTICS_PREFERENCE, LOG_EXPORT, LOG_CLEAR, LOG_RETENTION, CLEAR_DOWNLOADS,
    UNDO_REMOVE, DEVICE_COLOR, DEVICE_ALIAS, DEVICE_CHIP, DEVICE_PAIR, PICK_BANK, NEW_SHRUB, NEW_JPT8, NEW_JR106, COPY_FACTORY_SOUNDS, EDIT_SOUND, REMOVE_SOUND, PREVIEW_SOUND, DISMISS_BANK, SEND_BANKS, READ_BANKS, SAVE_BANKS, DISCARD_BANKS, QUEUE_ADD, QUEUE_REMOVE, QUEUE_START, QUEUE_STOP,
    AUTH_LOGIN, SOURCE_COLOR, SOURCE_MOVE, SOURCE_ENABLE, SOURCE_CHECK, SOURCE_REMOVE, SOURCE_RESTORE, SOURCE_SAVE, BACKGROUND_SYNC,
    PORTS_REFRESH, REFRESH, OFFLINE, FAVORITE, DOWNLOAD, USE, REMOVE, UPDATE_ALL, CONNECT, CHIP, FLASH, RECONNECT,
    EXPERIMENTAL, LOGGER_PORT, LOGGER_TOGGLE, LOGGER_CLEAR, LOGGER_EXPORT, LOGGER_REFRESH,
    ROM_FILE, EXPORT_LINUX, IMPORT_FIRMWARE, TOOLS_INSPECT, TOOLS_IMPORT, TOOLS_READ, TOOLS_MIDI_INFO, TOOLS_MIDI_BACKUP, TOOLS_OPEN_EXPORT, TOOLS_OPEN_IMPORT, TOOLS_PREPARE, TOOLS_WRITE,
    RECOVERY_ENTER, RECOVERY_BACKUP, RECOVERY_PREPARE, RECOVERY_WRITE, RECOVERY_EXPORT,
    LANGUAGE, APPEARANCE, OPEN_LINK, APP_UPDATE_CHECK, APP_UPDATE_OPEN, APP_UPDATE_ADD_REPO,
}
data class SourceConfiguration(val name: String, val url: String, val hours: Int, val packages: Set<String>, val artwork: Set<String>,
    val provider: CatalogProviderType? = null, val authentication: HttpCredentials? = null, val packageChips: Map<String, String> = emptyMap())
data class AppAction(val kind: AppActionKind, val id: String = "", val value: String = "", val source: SourceConfiguration? = null, val forceUnknown: Boolean = false, val confirmedHash: String = "",
    val romPort: String? = null, val board: RomBoard? = null, val bootUri: String? = null, val soundJobs: Set<Pair<String, SoundOption>> = emptySet(),
    val bankTransfer: BankTransferRequest? = null, val bankRead: BankReadRequest? = null,
    val soundEdits: List<SoundEdit> = emptyList(), val presetSlot: Int? = null,
    val recovery: RecoveryRequest? = null, val discovered: DiscoveredFirmware? = null, val build: FirmwareBuild? = null,
    // Non-null only for an automatic FM-1 ROM preview. UNKNOWN requires a supported live reading.
    val autoFirmwareChip: FlashChip? = null)
interface AppBackend {
    val hub: HubBackend? get() = null
    val panel: PanelBackend? get() = null
    fun startLive(device: FleetDevice, firmware: FirmwareSounds) {}
    fun liveChange(token: Long, revision: Long, key: Int, code: Int) {}
    fun liveDrawing(token: Long, revision: Long, drawing: ShrubGroup) {}
    fun loadLive(token: Long, id: String, address: Int) {}
    fun saveLive(token: Long, name: String, slot: Int) {}
    fun stopLive(token: Long) {}
    fun bank(action: BankAction) {}
    val state: StateFlow<AppSnapshot>
    fun screen(screen: AnalyticsScreen) {}
    fun exportInspection(reading: DeviceReading) {}
    fun perform(action: AppAction)
    fun saveBrowse(filters: BrowseFilters)
    suspend fun discoveryFile(): PickedFile? = failed(msg("not_applicable"))
    /** Blocking, anonymous transport, called only from the discovery worker. */
    fun discoveryGet(url: String, limit: Int): CatalogResponse = failed(msg("not_applicable"))
    suspend fun backupInventory(): List<BackupItem> = emptyList()
    suspend fun analysisBackup(id: String): PickedFile = failed(msg("not_applicable"))
    fun watchesOpened() = Unit
    fun migrateSounds(plan: SoundMigration, name: String) = Unit
    fun editWatch(edit: WatchEdit) = Unit
    fun editSet(item: InstrumentSet, delete: Boolean = false) = Unit
    suspend fun checkBank(bank: SetBank): Unit = failed(msg("not_applicable"))
    fun editRevision(entry: CatalogEntry, edit: RevisionEdit) = Unit
    suspend fun analysisFile(entry: CatalogEntry?): PickedFile? = failed(msg("not_applicable"))
    suspend fun inspectMidi(entry: CatalogEntry): SmartFlash = failed(msg("local_file_invalid"))
    suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap?
    fun document(name: String): String
}
