package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal enum class Subpage(val screen: AnalyticsScreen) {
    TOOLS(AnalyticsScreen.FLASHER), MIDI(AnalyticsScreen.DEVICES), LOGGER(AnalyticsScreen.LOGGER),
    ABOUT(AnalyticsScreen.ABOUT), INSPECTOR(AnalyticsScreen.DEVICES), BACKUPS(AnalyticsScreen.DEVICES)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FlasherApp(backend: AppBackend) {
    val state by backend.state.collectAsState()
    if (!state.initialized) {
        EkimTheme(state.appearance, state.language) { Surface(Modifier.fillMaxSize()) { Box(Modifier.padding(24.dp)) { CircularProgressIndicator() } } }
        return
    }
    val language = state.language.substringBefore('-').let { if (it == "zh") "zh" else it }
    fun text(key: String, vararg arguments: Any) = resolveCoreText(msg(key, *arguments), language)
    fun send(kind: AppActionKind, id: String = "", value: String = "") = backend.perform(AppAction(kind, id, value))
    fun toolAction(action: AppAction) {
        val latest = backend.state.value
        if (action.kind == AppActionKind.TOOLS_WRITE && (latest.busy || !latest.experimental ||
                !latest.usbRecovery || latest.tools != state.tools || latest.tools?.token != action.id)) return
        if (action.kind == AppActionKind.TOOLS_OPEN_IMPORT && (latest.busy || !latest.experimental ||
                !latest.usbRecovery || latest.target?.id != action.id || latest.identity?.isSmkOpen != true)) return
        backend.perform(action)
    }
    var showHub by rememberSaveable { mutableStateOf(false) }
    val hub = backend.hub?.takeIf { state.experimental }
    var panelKey by rememberSaveable { mutableStateOf<String?>(null) }
    fun keyFor(device: FleetDevice) = "${device.id}|${device.endpoint}"
    val host = backend.panel?.takeIf { state.experimental }
    val target = state.fleet.singleOrNull { it.endpoint != null && it.identity?.isLoader != true && keyFor(it) == panelKey }
    LaunchedEffect(host, target, panelKey, state.busy) {
        if (!state.busy && panelKey != null && (host == null || target == null)) {
            host?.disconnect()
            panelKey = null
        }
    }
    var bankPort by rememberSaveable { mutableStateOf<String?>(null) }
    var editingBank by rememberSaveable { mutableStateOf<String?>(null) }
    var editingSound by rememberSaveable { mutableStateOf<String?>(null) }
    var migrating by rememberSaveable { mutableStateOf(false) }
    var tabName by rememberSaveable { mutableStateOf(LibraryTab.CATALOG.name) }
    val requestedTab = runCatching { LibraryTab.valueOf(tabName) }.getOrDefault(LibraryTab.CATALOG)
    val tab = if (requestedTab == LibraryTab.BANKS && state.banks == null) LibraryTab.CATALOG else requestedTab
    var requestedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var review by remember { mutableStateOf<ReviewTarget?>(null) }
    LaunchedEffect(state.ready?.key, requestedKey, tab) {
        if (state.ready?.key == requestedKey || tab != LibraryTab.DEVICES) requestedKey = null
    }
    val screenState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var pages by rememberSaveable(stateSaver = listSaver<List<Subpage>, String>(
        save = { stack -> stack.map { it.name } }, restore = { names -> names.map(Subpage::valueOf) }
    )) { mutableStateOf(emptyList()) }
    val page = pages.lastOrNull()
    fun keepPages(count: Int) {
        pages.drop(count).forEach { screenState.removeState(it.name) }
        pages = pages.take(count)
    }
    fun popPage() {
        if (page != null && page == pages.lastOrNull()) keepPages(pages.lastIndex)
    }
    fun openPage(destination: Subpage) {
        // MIDI and ROM tools link to each other. Return to the existing page instead of creating a loop.
        val index = pages.indexOf(destination)
        if (index >= 0) keepPages(index + 1) else pages = pages + destination
    }
    var settings by rememberSaveable { mutableStateOf(false) }
    var assistant by remember { mutableStateOf<Pair<String, CatalogEntry?>?>(null) }
    fun assist(id: String, entry: CatalogEntry?) { assistant = id to entry }
    var inspectorDevice by rememberSaveable { mutableStateOf("") }
    var analysisBackup by remember { mutableStateOf<String?>(null) }
    var setDevice by remember { mutableStateOf<FleetDevice?>(null) }
    var setSeed by remember { mutableStateOf<SetSeed?>(null) }
    var watches by rememberSaveable { mutableStateOf(false) }
    var historyDevice by remember { mutableStateOf<String?>(null) }
    var discovery by remember { mutableStateOf(false) }
    var analyzer by remember { mutableStateOf(false) }
    var analysisEntry by remember { mutableStateOf<CatalogEntry?>(null) }
    var comparison by remember { mutableStateOf<CatalogEntry?>(null) }
    fun analyze(entry: CatalogEntry?) {
        analysisEntry = entry
        analyzer = true
    }
    var detailGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var showLog by rememberSaveable { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<Pair<AppAction, AppText>?>(null) }
    var sources by rememberSaveable { mutableStateOf(false) }
    var licenseDocument by rememberSaveable { mutableStateOf<String?>(null) }
    var settingsPrivacy by rememberSaveable { mutableStateOf(false) }
    var recovery by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.openWatches, state.busy, state.flashing) {
        if (state.openWatches && !state.busy && !state.flashing) {
            detailId = null
            watches = true
            backend.watchesOpened()
        }
    }
    val screen = when {
        settingsPrivacy -> AnalyticsScreen.PRIVACY
        sources -> AnalyticsScreen.SOURCES
        recovery -> AnalyticsScreen.RECOVERY
        detailId != null -> AnalyticsScreen.DETAIL
        page != null -> page.screen
        settings -> AnalyticsScreen.SETTINGS
        else -> tab.analyticsScreen
    }
    LaunchedEffect(screen, state.analyticsPreference, state.offline) { backend.screen(screen) }
    val settingsScroll = rememberScrollState()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val libraryScroll = rememberLazyListState()
    var sourceFilter by rememberSaveable { mutableStateOf(state.browse.sourceId.orEmpty()) }
    var modelFilter by rememberSaveable { mutableStateOf(state.browse.model?.name.orEmpty()) }
    var query by rememberSaveable { mutableStateOf(state.browse.query) }
    var categoryName by rememberSaveable { mutableStateOf(state.browse.category.name) }
    var sortName by rememberSaveable { mutableStateOf(state.browse.sort.name) }
    var downloadedOnly by rememberSaveable { mutableStateOf(state.browse.downloadedOnly) }
    var favoritesOnly by rememberSaveable { mutableStateOf(state.browse.favoritesOnly) }
    fun openDocumentOrLink(url: String) {
        val name = url.removePrefix("../")
        fun navigate(tab: LibraryTab) {
            keepPages(0)
            settings = false
            sources = false
            tabName = tab.name
        }
        when {
            url == "app://library" -> navigate(LibraryTab.CATALOG)
            url == "app://devices" -> navigate(if (state.fleetAvailable) LibraryTab.DEVICES else LibraryTab.FLASHER)
            url == "app://tasks" -> navigate(if (state.fleetAvailable) LibraryTab.TASKS else LibraryTab.FLASHER)
            url == "app://settings/sources" -> { settings = true; sources = true }
            name == "PRIVACY_POLICY.md" -> settingsPrivacy = true
            name == "LICENSE.md" || name.startsWith("third_party/") -> licenseDocument = name
            url.startsWith("https://") || url.startsWith("http://") || url.startsWith("mailto:") -> send(AppActionKind.OPEN_LINK, url)
        }
    }
    @Composable fun about(title: String?) {
        AboutScreen(if (state.isIos) text("ios_about") else backend.document(text("about_document")), title, state.appBuild, language,
            if (!state.usbRecovery) text("ios_platform_limits") else null,
            text("privacy_title"), text(if (state.isIos) "ios_privacy_summary" else "about_privacy_summary"), text("about_privacy_action"),
            { settingsPrivacy = true }, ::openDocumentOrLink)
    }
    fun openBanks(port: String?) {
        keepPages(0)
        assistant = null
        historyDevice = null
        setDevice = null
        setSeed = null
        settings = false
        bankPort = port
        tabName = LibraryTab.BANKS.name
    }
    val filters = BrowseFilters(query, FirmwareCategory.valueOf(categoryName), FirmwareSort.valueOf(sortName), downloadedOnly, favoritesOnly, sourceFilter.ifEmpty { null },
        InstrumentModel.entries.firstOrNull { it.name == modelFilter })
    LaunchedEffect(filters) { backend.saveBrowse(filters) }
    LaunchedEffect(state.experimental, page) {
        if (!state.experimental && tab == LibraryTab.LOGGER) tabName = LibraryTab.CATALOG.name
        if (!state.experimental && page == Subpage.LOGGER) popPage()
    }
    val tabs = buildList {
        add(LibraryTab.CATALOG)
        if (state.banks != null) add(LibraryTab.BANKS)
        if (state.fleetAvailable) {
            add(LibraryTab.DEVICES)
            add(LibraryTab.TASKS)
        } else {
            add(LibraryTab.FLASHER)
            add(LibraryTab.FAVORITES)
            add(LibraryTab.DOWNLOADS)
            if (state.experimental) add(LibraryTab.LOGGER)
            add(LibraryTab.ABOUT)
        }
    }
    val results = remember(state.catalog, state.downloads, state.favorites, filters, tab) {
        if (tab == LibraryTab.CATALOG || tab == LibraryTab.FAVORITES || tab == LibraryTab.DOWNLOADS)
            CatalogBrowser.results(state.catalog, state.downloads, state.favorites, filters, tab)
        else CatalogBrowser.Results(emptyList(), 0)
    }
    EkimTheme(state.appearance, state.language) {
        CompositionLocalProvider(LocalSetAction provides { seed ->
            if (panelKey != null) {
                host?.disconnect()
                panelKey = null
            }
            setDevice = null
            setSeed = seed
        }) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BoxWithConstraints(Modifier.ekimBackdrop(LocalEkim.current.dark).safeDrawingPadding()) {
                val wide = maxWidth >= 600.dp
                val live = state.liveSynth
                when {
                    live != null -> key(live.token) { LiveScreen(live, state.sounds, language, backend) }
                    showHub && hub != null -> MidiHubScreen(hub,language) { showHub = false }
                    host != null && target != null -> TouchPanelScreen(host, target, language) { panelKey = null }
                    setSeed != null && setDevice != null && state.fleet.none {
                        it.id == setDevice?.id && it.endpoint == setDevice?.endpoint && it.identity == setDevice?.identity
                    } -> LaunchedEffect(setDevice) {
                        setDevice = null
                        assistant = null
                        review = null
                    }
                    review != null -> {
                        val targetReview = checkNotNull(review)
                        val fromSet = setSeed != null
                        InstallReview(targetReview, state, backend, language, { review = null; setDevice = null }) {
                            if (review == targetReview && targetReview.current(backend.state.value)) {
                                val action = targetReview.action()
                                backend.perform(if (fromSet) action.copy(confirmedHash = targetReview.entry.sha256) else action)
                                review = null
                                setDevice = null
                            }
                        }
                    }
                    discovery -> FirmwareDiscoveryScreen(state, language, backend) { discovery = false }
                    analyzer -> FlashAnalyzerScreen(state, language, backend, analysisEntry, comparison, analysisBackup) {
                        analysisBackup = null
                        comparison = null
                        analyzer = false
                        analysisEntry = null
                    }
                    recovery -> SettingsPage(text("recovery_title"), text("back"), { recovery = false }, busy = state.busy) {
                        Text(text("recovery_help"))
                        if (state.usbRecovery && state.experimental) {
                            Button({ confirmation = AppAction(AppActionKind.RECOVERY_ENTER, state.target?.id.orEmpty()) to msg("recovery_enter_confirm", state.target?.label.orEmpty()) }, enabled = !state.busy && state.identity?.instrumentModel != null && state.identity?.isLoader == false) { Text(text("recovery_enter")) }
                            Button({ send(AppActionKind.RECOVERY_BACKUP) }, enabled = !state.busy) { Text(text("recovery_backup")) }
                            Button({ send(AppActionKind.RECOVERY_PREPARE) }, enabled = !state.busy) { Text(text("recovery_prepare")) }
                            state.recovery?.let { plan -> Button({ confirmation = AppAction(AppActionKind.RECOVERY_WRITE, plan.token) to plan.confirmation }, enabled = !state.busy) { Text(text("recovery_write_plan")) } }
                        }
                    }
                    showLog -> SettingsPage(text("app_log"), text("back"), { showLog = false }) {
                        Text(resolveCoreText(AppText.Joined(state.logs, "\n\n"), language), style = MaterialTheme.typography.bodySmall)
                    }
                    licenseDocument != null -> SettingsPage(text("license_title"), text("back"), { licenseDocument = null }) {
                        Text(backend.document(licenseDocument!!))
                    }
                    sources -> SourceSettings(state, language, backend) { sources = false }
                    settingsPrivacy -> SettingsPage(text("privacy_title"), text("back"), { settingsPrivacy = false }) {
                        Text(text(if (state.isIos) "ios_privacy_body" else "privacy_body"))
                    }
                    page != null -> screenState.SaveableStateProvider(page.name) {
                        when (page) {
                            Subpage.TOOLS -> DeviceToolsScreen(state, language, ::toolAction, ::popPage,
                                { recovery = true }, { openPage(Subpage.MIDI) }, { showLog = true })
                            Subpage.MIDI -> MidiDeviceToolsScreen(state, language, ::toolAction, ::popPage,
                                { showLog = true }, { openPage(Subpage.TOOLS) }, ::openBanks)
                            Subpage.LOGGER -> if (state.experimental) PageLayout(text("tab_logger"), text("back"), ::popPage) {
                                LoggerScreen(state, language, backend, showTitle = false)
                            }
                            Subpage.ABOUT -> PageLayout(text("tab_about"), text("back"), ::popPage) { about(null) }
                            Subpage.INSPECTOR -> DeviceInspectorScreen(state, language, backend, inspectorDevice,
                                back = ::popPage, tools = { openPage(Subpage.TOOLS) })
                            Subpage.BACKUPS -> BackupManagerScreen(state, language, backend,
                                back = ::popPage, analyze = { analysisBackup = it; analyze(null) },
                                tools = { id ->
                                    openPage(Subpage.TOOLS)
                                    send(AppActionKind.TOOLS_INSPECT, id)
                                },
                                banks = { openBanks(null) }, midi = { openPage(Subpage.MIDI) })
                        }
                    }
                    assistant != null -> {
                        val (id, entry) = checkNotNull(assistant)
                        RecoveryAssistantScreen(state, language, backend, id, entry, exact = historyDevice != null || setSeed != null,
                            back = { assistant = null; setDevice = null },
                            library = { assistant = null; historyDevice = null; setSeed = null; tabName = LibraryTab.CATALOG.name },
                            tools = { openPage(Subpage.TOOLS) },
                            tasks = { assistant = null; historyDevice = null; setSeed = null; tabName = LibraryTab.TASKS.name })
                    }
                    setSeed != null -> InstrumentSetsScreen(state, language, backend, checkNotNull(setSeed),
                        back = { setSeed = null }, review = { id, entry ->
                            val d = state.fleet.single { it.id == id }
                            setDevice = d
                            if (d.model == InstrumentModel.FM1) assist(id, entry)
                            else review = ReviewTarget(entry, checkNotNull(d.identity), d.chip, d)
                        }, panel = { panelKey = keyFor(it) })
                    historyDevice != null -> FirmwareHistoryScreen(state, language, backend, checkNotNull(historyDevice),
                        back = { historyDevice = null }, analyze = { target ->
                            val current = state.downloads.singleOrNull {
                                it.entry.key == target.key && it.entry.sha256 != target.sha256
                            }?.entry
                            if (current != null) comparison = target
                            analyze(current ?: target)
                        }, review = ::assist)
                    detailId != null -> {
                        val key = requireNotNull(detailId)
                        val row = results.rows.firstOrNull { it.groupKey == detailGroup && it.offers.any { offer -> offer.key == key } }
                        // A withdrawn local copy remains visible with installation blocked.
                        val retired = state.downloads.any { it.entry.key == key && state.catalog?.removed(it.entry) == true }
                        if (row == null && !retired && !(watches && state.catalog?.entries?.any { it.key == key } == true)) {
                            if (!state.busy) LaunchedEffect(key) { detailId = null }
                        } else PackageDetails(state, key, !watches && tab == LibraryTab.DOWNLOADS, language, backend,
                            row = row, analyze = ::analyze, select = { detailId = it }, close = { detailId = null },
                            use = { savedKey ->
                                detailId = null
                                watches = false
                                requestedKey = savedKey
                                screenState.removeState("fleet")
                                tabName = if (state.fleetAvailable) LibraryTab.DEVICES.name else LibraryTab.FLASHER.name
                            })
                    }
                    watches -> FirmwareWatchScreen(state, language, backend, back = { watches = false },
                        open = { detailGroup = null; detailId = it })
                    settings -> SettingsScreen(state, language, settingsScroll, backend::perform,
                        { settings = false }, { sources = true }, { settingsPrivacy = true },
                        { action, message -> confirmation = action to message },
                        ::openPage)
                    tab == LibraryTab.BANKS && (migrating || editingBank != null || editingSound != null) ->
                        screenState.SaveableStateProvider("bankEditor") {
                            fun closeEditor() {
                                screenState.removeState("bankEditor")
                                editingBank = null
                                editingSound = null
                                migrating = false
                            }
                            val banks = checkNotNull(state.banks)
                            val bank = banks.local.singleOrNull { it.id == editingBank && banks.voices[it.id]?.size == 32 }
                            val sound = state.sounds.singleOrNull { it.id == editingSound }
                            when {
                                migrating -> SoundMigrationScreen(state, language, backend, ::closeEditor)
                                bank != null -> VoiceEditor(bank, state, language, backend, { settings = true }, ::closeEditor)
                                sound != null -> SoundEditor(sound, state, language, backend, { settings = true }, ::closeEditor)
                                else -> LaunchedEffect(Unit) { closeEditor() }
                            }
                        }
                    else -> Column {
                        val selectTab: (LibraryTab) -> Unit = {
                            focus.clearFocus()
                            if (it == LibraryTab.BANKS && tab != it) bankPort = null
                            tabName = it.name
                        }
                        val compact = this@BoxWithConstraints.maxHeight < 580.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
                        val top = if (compact) Modifier.heightIn(max = this@BoxWithConstraints.maxHeight * .42f)
                            .verticalScroll(rememberScrollState()) else Modifier
                        Column(top) {
                            EkimHeader(text(if (tab == LibraryTab.ABOUT) "tab_about" else "app_name"), text("settings"), ::openDocumentOrLink) { settings = true }
                            state.appUpdate?.takeIf {
                                it.status == AppUpdateStatus.AVAILABLE && !state.busy && !state.queueRunning && !state.flashing && !state.offline
                            }?.let { update ->
                                AppUpdateNotice(update, language, enabled = true,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                    send(AppActionKind.APP_UPDATE_OPEN)
                                }
                            }
                            OperationProgress(state.busy, state.progress)
                            OperationStatus(if (tab == LibraryTab.CATALOG) resolveCoreText(state.status, language)
                                else state.operationStatus(language))
                            if (state.undoAvailable) Row(Modifier.padding(horizontal = 16.dp)) {
                                TextButton({ send(AppActionKind.UNDO_REMOVE) }, enabled = !state.busy) { Text(text("fleet_undo_remove")) }
                            }
                        }
                        Row(Modifier.weight(1f)) {
                            if (wide) EkimNavigation(tabs, tab, true, language, selectTab)
                            Column(Modifier.weight(1f)) {
                                when (tab) {
                                    LibraryTab.DEVICES -> screenState.SaveableStateProvider("fleet") {
                                        FleetScreen(state, language, requestedKey, backend::perform, { review = it },
                                            { tabName = LibraryTab.CATALOG.name }, { tabName = LibraryTab.TASKS.name },
                                            { openPage(Subpage.TOOLS) }, { openPage(Subpage.MIDI) },
                                            assist = ::assist, history = { historyDevice = it },
                                            backups = { openPage(Subpage.BACKUPS) },
                                            inspector = { inspectorDevice = it; openPage(Subpage.INSPECTOR) },
                                            openBanks = if (state.banks == null) null else ::openBanks,
                                            openHub = if (hub != null) ({ showHub = true }) else null,
                                            openPanel = if (host == null) null else { device -> panelKey = keyFor(device) })
                                    }
                                    LibraryTab.TASKS -> TaskScreen(state, language, backend, { tabName = LibraryTab.DEVICES.name }, ::assist)
                                    LibraryTab.BANKS -> screenState.SaveableStateProvider("banks") {
                                        BankLibraryScreen(state, language, backend, bankPort,
                                            { editingBank = it }, { editingSound = it }, { migrating = true })
                                    }
                                    LibraryTab.CATALOG, LibraryTab.FAVORITES, LibraryTab.DOWNLOADS -> {
                                        FirmwareLibraryScreen(state, language, backend, tab, results, filters, { next ->
                                            query = next.query
                                            categoryName = next.category.name
                                            sortName = next.sort.name
                                            downloadedOnly = next.downloadedOnly
                                            favoritesOnly = next.favoritesOnly
                                            sourceFilter = next.sourceId.orEmpty()
                                            modelFilter = next.model?.name.orEmpty()
                                        }, selectTab, { row ->
                                            detailGroup = row.groupKey
                                            detailId = row.primary.key
                                        }, { sources = true }, libraryScroll, { analyze(null) }, { discovery = true }, { historyDevice = "" }, { watches = true })
                                    }
                                    LibraryTab.FLASHER -> FlasherScreen(state, language, backend::perform, { review = it },
                                        { showLog = true })
                                    LibraryTab.LOGGER -> LoggerScreen(state, language, backend)
                                    LibraryTab.ABOUT -> about(text("tab_about"))
                                }
                            }
                        }
                        if (!wide) EkimNavigation(tabs, tab, false, language, selectTab)
                    }
                }
            }
        }
        fun currentApproval(action: AppAction, latest: AppSnapshot) = when (action.kind) {
            AppActionKind.RECOVERY_WRITE -> latest.usbRecovery && latest.experimental && latest.recovery?.token == action.id
            AppActionKind.RECOVERY_ENTER -> latest.usbRecovery && latest.experimental && latest.target?.id == action.id &&
                latest.identity?.instrumentModel != null && latest.identity?.isLoader == false
            else -> true
        }
        confirmation?.let { (action, message) ->
            if (!currentApproval(action, state)) LaunchedEffect(action) { confirmation = null }
            else AlertDialog(onDismissRequest = { confirmation = null },
            title = { Text(text(if (action.kind == AppActionKind.FLASH) "flash_confirm_title" else if (action.kind == AppActionKind.REMOVE) "remove_confirm_title" else if (action.kind == AppActionKind.CLEAR_DOWNLOADS) "downloads_clear" else if (action.kind == AppActionKind.HISTORY_CLEAR) "history_clear" else if (action.kind == AppActionKind.LOG_CLEAR) "operation_log_clear" else "recovery_title")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(resolveCoreText(message, language)) } },
            confirmButton = { TextButton({
                val latest = backend.state.value
                if (confirmation?.first == action && !latest.busy && currentApproval(action, latest)) {
                    confirmation = null
                    backend.perform(action)
                }
            }, enabled = !state.busy) { Text(text(when(action.kind) { AppActionKind.FLASH -> "install_this_device"; AppActionKind.REMOVE -> "remove_package"; AppActionKind.CLEAR_DOWNLOADS -> "downloads_clear"; AppActionKind.LOG_CLEAR -> "operation_log_clear"; AppActionKind.HISTORY_CLEAR -> "history_clear"; AppActionKind.RECOVERY_ENTER -> "recovery_enter"; AppActionKind.TOOLS_WRITE -> "tools_write"; else -> "recovery_write" })) } },
            dismissButton = { TextButton({ confirmation = null }) { Text(text("cancel")) } }) }
    }
    }
}

internal fun title(entry: CatalogEntry, language: String) = if (entry.stock) resolveCoreText(msg("stock_name"), language) else entry.name

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable internal fun Choice(label: String, current: String, choices: List<Pair<String, String>>, select: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, selectedId: String? = null) {
    var expanded by remember(enabled) { mutableStateOf(false) }
    Column(modifier) {
        OutlinedButton({ expanded = !expanded }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(current, style = MaterialTheme.typography.bodyMedium)
            }
            ExposedDropdownMenuDefaults.TrailingIcon(expanded)
        }
        if (expanded) {
            androidx.compose.ui.backhandler.BackHandler { expanded = false }
            val option: @Composable (Pair<String, String>) -> Unit = { (id, value) ->
                DropdownMenuItem(
                    text = { Text(value) },
                    modifier = if (selectedId != null) Modifier.semantics { selected = id == selectedId } else Modifier,
                    trailingIcon = if (id == selectedId) ({ EkimGlyph(EkimIcon.Check, LocalEkim.current.green) }) else null,
                    onClick = { expanded = false; select(id) }
                )
            }
            // Short lists scroll with the page. Bound long lists of devices and packages.
            if (choices.size <= 12) choices.forEach { option(it) }
            else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                items(choices) { option(it) }
            }
        }
    }
}
@Composable internal fun Cover(entry: CatalogEntry, offline: Boolean, backend: AppBackend, source: CatalogSource?, compact: Boolean = false) {
    val image by key(entry.key, entry.sha256, entry.cardUrl) {
        produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, offline, source) {
            try { value = backend.artwork(entry) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { value = null }
        }
    }
    val bitmap = image
    if (!compact) FirmwarePoster(entry, bitmap)
    else if (bitmap == null) BrandMark(54)
    else Image(bitmap, entry.name, Modifier.size(54.dp).clip(MaterialTheme.shapes.small),
        contentScale = androidx.compose.ui.layout.ContentScale.Fit)
}
