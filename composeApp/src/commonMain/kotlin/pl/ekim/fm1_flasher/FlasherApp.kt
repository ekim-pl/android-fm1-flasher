package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

private const val MIDI_TOOLS_ROUTE = "MIDI_TOOLS"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FlasherApp(backend: AppBackend) {
    val state by backend.state.collectAsState()
    if (!state.initialized) {
        EkimTheme(state.appearance) { Surface(Modifier.fillMaxSize()) { Box(Modifier.padding(24.dp)) { CircularProgressIndicator() } } }
        return
    }
    val language = state.language.substringBefore('-').let { if (it == "zh") "zh" else it }
    fun text(key: String, vararg arguments: Any) = resolveCoreText(msg(key, *arguments), language)
    fun send(kind: AppActionKind, id: String = "", value: String = "") = backend.perform(AppAction(kind, id, value))
    var bankPort by remember { mutableStateOf<String?>(null) }
    var bankMode by rememberSaveable { mutableStateOf(false) }
    var tabName by rememberSaveable { mutableStateOf(LibraryTab.CATALOG.name) }
    val midiTools = tabName == MIDI_TOOLS_ROUTE
    val tab = if (midiTools) LibraryTab.DEVICES else runCatching { LibraryTab.valueOf(tabName) }.getOrDefault(LibraryTab.CATALOG)
    var review by remember { mutableStateOf<ReviewTarget?>(null) }
    val screenState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var settings by rememberSaveable { mutableStateOf(false) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<Pair<String, AppText>?>(null) }
    var confirmation by remember { mutableStateOf<Pair<AppAction, AppText>?>(null) }
    var sources by rememberSaveable { mutableStateOf(false) }
    var licenseDocument by rememberSaveable { mutableStateOf<String?>(null) }
    var settingsPrivacy by rememberSaveable { mutableStateOf(false) }
    var recovery by rememberSaveable { mutableStateOf(false) }
    val screen = when {
        settingsPrivacy -> AnalyticsScreen.PRIVACY
        sources -> AnalyticsScreen.SOURCES
        settings -> AnalyticsScreen.SETTINGS
        recovery -> AnalyticsScreen.RECOVERY
        detailId != null -> AnalyticsScreen.DETAIL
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
        when {
            url == "app://library" -> { settings = false; sources = false; tabName = LibraryTab.CATALOG.name }
            url == "app://devices" -> { settings = false; sources = false; tabName = (if (state.fleetAvailable) LibraryTab.DEVICES else LibraryTab.FLASHER).name }
            url == "app://tasks" -> { settings = false; sources = false; tabName = (if (state.fleetAvailable) LibraryTab.TASKS else LibraryTab.FLASHER).name }
            url == "app://settings/sources" -> { settings = true; sources = true }
            name == "PRIVACY_POLICY.md" -> dialog = text("privacy_title") to msg("privacy_body")
            name == "LICENSE.md" || name.startsWith("third_party/") -> licenseDocument = name
            url.startsWith("https://") || url.startsWith("http://") || url.startsWith("mailto:") -> send(AppActionKind.OPEN_LINK, url)
        }
    }
    val filters = BrowseFilters(query, FirmwareCategory.valueOf(categoryName), FirmwareSort.valueOf(sortName), downloadedOnly, favoritesOnly, sourceFilter.ifEmpty { null },
        InstrumentModel.entries.firstOrNull { it.name == modelFilter })
    LaunchedEffect(filters) { backend.saveBrowse(filters) }
    LaunchedEffect(state.experimental) { if (!state.experimental && tab == LibraryTab.LOGGER) tabName = LibraryTab.CATALOG.name }
    val tabs = if (state.fleetAvailable) listOf(LibraryTab.CATALOG, LibraryTab.DEVICES, LibraryTab.TASKS)
        else LibraryTab.entries.filter { it !in listOf(LibraryTab.DEVICES, LibraryTab.TASKS) && (it != LibraryTab.LOGGER || state.experimental) }
    EkimTheme(state.appearance) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BoxWithConstraints(Modifier.ekimBackdrop(LocalEkim.current.dark).safeDrawingPadding()) {
                val wide = maxWidth >= 600.dp
                when {
                    licenseDocument != null -> SettingsPage(text("license_title"), text("back"), { licenseDocument = null }) {
                        Text(backend.document(licenseDocument!!))
                    }
                    sources -> SourceSettings(state, language, backend) { sources = false }
                    settingsPrivacy -> SettingsPage(text("privacy_title"), text("back"), { settingsPrivacy = false }) {
                        Text(text("privacy_body"))
                    }
                    settings -> SettingsScreen(state, language, settingsScroll, backend::perform,
                        { settings = false }, { sources = true }, { settingsPrivacy = true },
                        { action, message -> confirmation = action to message },
                        { destination -> settings = false; tabName = destination.name })
                    else -> Column {
                        val reviewing = review
                        if (reviewing != null) {
                            EkimHeader(text(if (state.fleetAvailable) "fleet_devices" else "tab_flasher"),
                                text("settings"), text("back"), { review = null }) { review = null; settings = true }
                        } else EkimHeader(text(if (tab == LibraryTab.ABOUT) "tab_about" else "app_name"), text("settings")) { settings = true }
                        val selectTab: (LibraryTab) -> Unit = {
                            review = null
                            focus.clearFocus()
                            tabName = it.name
                        }
                        state.appUpdate?.takeIf {
                            reviewing == null && it.status == AppUpdateStatus.AVAILABLE && !state.busy && !state.queueRunning && !state.flashing && !state.offline
                        }?.let { update ->
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(text("app_update_available", update.version.orEmpty()), Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall)
                                    TextButton({ send(AppActionKind.APP_UPDATE_OPEN) }) { Text(text(update.channel.openKey)) }
                                }
                            }
                        }
                        Row(Modifier.weight(1f)) {
                            if (wide) EkimNavigation(tabs, tab, true, language, selectTab)
                            Column(Modifier.weight(1f)) {
                                if (reviewing != null) InstallReview(reviewing, state, language, { review = null }) {
                                    if (review == reviewing && reviewing.current(backend.state.value)) {
                                        review = null
                                        backend.perform(reviewing.action())
                                    }
                                } else {
                                    if (state.busy || state.progress >= 0) {
                                        if (state.progress < 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                                        else LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                                    }
                                    OperationStatus(resolveCoreText(state.status, language))
                                    if (state.undoAvailable) Row(Modifier.padding(horizontal = 16.dp)) {
                                        TextButton({ send(AppActionKind.UNDO_REMOVE) }, enabled = !state.busy) { Text(text("fleet_undo_remove")) }
                                    }
                                    when (tab) {
                                        LibraryTab.DEVICES -> if (midiTools) {
                                            MidiDeviceToolsScreen(state, language, backend::perform, { tabName = LibraryTab.DEVICES.name },
                                                { dialog = text("app_log") to AppText.Joined(state.logs, "\n\n") },
                                                { tabName = LibraryTab.FLASHER.name },
                                                { bankPort = it; bankMode = true; tabName = LibraryTab.CATALOG.name })
                                        } else {
                                            screenState.SaveableStateProvider("fleet") {
                                                FleetScreen(state, language, backend::perform, { review = it },
                                                    { tabName = LibraryTab.CATALOG.name }, { tabName = LibraryTab.TASKS.name },
                                                    { tabName = LibraryTab.FLASHER.name }, { tabName = MIDI_TOOLS_ROUTE })
                                            }
                                        }
                                        LibraryTab.TASKS -> TaskScreen(state, language, backend, { tabName = LibraryTab.DEVICES.name })
                                        LibraryTab.CATALOG, LibraryTab.FAVORITES, LibraryTab.DOWNLOADS -> {
                                            val results = remember(state.catalog, state.downloads, state.favorites, filters, tab) {
                                                CatalogBrowser.results(state.catalog, state.downloads, state.favorites, filters, tab)
                                            }
                                            if (state.banks != null) {
                                                val countLabel = if (results.entries.size == results.totalInTab) text("results_count", results.entries.size)
                                                    else text("filtered_results_count", results.entries.size, results.totalInTab)
                                                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    LibraryChip(if (bankMode) text("tools_region_firmware") else countLabel, !bankMode) { bankMode = false }
                                                    LibraryChip(text("dx_banks"), bankMode) { bankPort = null; bankMode = true }
                                                }
                                            }
                                            if (bankMode && state.banks != null) BankLibraryScreen(state, language, backend, bankPort)
                                            else FirmwareLibraryScreen(state, language, backend, tab, results, filters, { next ->
                                                query = next.query
                                                categoryName = next.category.name
                                                sortName = next.sort.name
                                                downloadedOnly = next.downloadedOnly
                                                favoritesOnly = next.favoritesOnly
                                                sourceFilter = next.sourceId.orEmpty()
                                                modelFilter = next.model?.name.orEmpty()
                                            }, selectTab, { detailId = it }, libraryScroll)
                                        }
                                        LibraryTab.FLASHER -> if (state.fleetAvailable) {
                                            DeviceToolsScreen(state, language, backend::perform,
                                                { recovery = true }, { tabName = MIDI_TOOLS_ROUTE },
                                                { dialog = text("app_log") to AppText.Joined(state.logs, "\n\n") })
                                        } else {
                                            FlasherScreen(state, language, backend::perform, { review = it },
                                                { dialog = text("app_log") to AppText.Joined(state.logs, "\n\n") })
                                        }
                                        LibraryTab.LOGGER -> LoggerScreen(state, language, backend)
                                        LibraryTab.ABOUT -> AboutScreen(
                                            backend.document(text("about_document")), text("tab_about"), state.appBuild, language,
                                            if (!state.usbRecovery) text("ios_platform_limits") else null,
                                            text("privacy_title"), text("about_privacy_summary"), text("about_privacy_action"),
                                            { dialog = text("privacy_title") to msg("privacy_body") }, ::openDocumentOrLink)
                                    }
                                }
                            }
                        }
                        if (!wide) EkimNavigation(tabs, tab, false, language, selectTab)
                    }
                }
            }
        }
        detailId?.let { key ->
            PackageDetails(state, key, tab == LibraryTab.DOWNLOADS, language, backend,
                close = { detailId = null },
                use = {
                    detailId = null
                    screenState.removeState("fleet")
                    tabName = if (state.fleetAvailable) LibraryTab.DEVICES.name else LibraryTab.FLASHER.name
                })
        }
        if (recovery) AppDialog(text("recovery_title"), { recovery = false }, text("close")) {
            Text(text("recovery_help"))
            if (state.usbRecovery && state.experimental) {
                Button({ confirmation = AppAction(AppActionKind.RECOVERY_ENTER, state.target?.id.orEmpty()) to msg("recovery_enter_confirm", state.target?.label.orEmpty()) }, enabled = !state.busy && state.identity?.instrumentModel != null && state.identity?.isLoader == false) { Text(text("recovery_enter")) }
                Button({ send(AppActionKind.RECOVERY_BACKUP) }, enabled = !state.busy) { Text(text("recovery_backup")) }
                Button({ send(AppActionKind.RECOVERY_PREPARE) }, enabled = !state.busy) { Text(text("recovery_prepare")) }
                state.recovery?.let { plan -> Button({ confirmation = AppAction(AppActionKind.RECOVERY_WRITE, plan.token) to plan.confirmation }, enabled = !state.busy) { Text(text("recovery_write_plan")) } }
            }
        }
        dialog?.let { (heading, message) -> AppDialog(heading, { dialog = null }, text("close")) { Text(resolveCoreText(message, language)) } }
        confirmation?.let { (action, message) -> AlertDialog(onDismissRequest = { confirmation = null },
            title = { Text(text(if (action.kind == AppActionKind.FLASH) "flash_confirm_title" else if (action.kind == AppActionKind.REMOVE) "remove_confirm_title" else if (action.kind == AppActionKind.CLEAR_DOWNLOADS) "downloads_clear" else if (action.kind == AppActionKind.HISTORY_CLEAR) "history_clear" else if (action.kind == AppActionKind.LOG_CLEAR) "operation_log_clear" else "recovery_title")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(resolveCoreText(message, language)) } },
            confirmButton = { TextButton({ confirmation = null; backend.perform(action) }, enabled = !state.busy) { Text(text(when(action.kind) { AppActionKind.FLASH -> "install_this_device"; AppActionKind.REMOVE -> "remove_package"; AppActionKind.CLEAR_DOWNLOADS -> "downloads_clear"; AppActionKind.LOG_CLEAR -> "operation_log_clear"; AppActionKind.HISTORY_CLEAR -> "history_clear"; AppActionKind.RECOVERY_ENTER -> "recovery_enter"; AppActionKind.TOOLS_WRITE -> "tools_write"; else -> "recovery_write" })) } },
            dismissButton = { TextButton({ confirmation = null }) { Text(text("cancel")) } }) }
    }
}

internal fun title(entry: CatalogEntry, language: String) = if (entry.stock) resolveCoreText(msg("stock_name"), language) else entry.name

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun Choice(label: String, current: String, choices: List<Pair<String, String>>, select: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var expanded by remember(enabled) { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton({ expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(current, style = MaterialTheme.typography.bodyMedium)
            }
            ExposedDropdownMenuDefaults.TrailingIcon(expanded)
        }
        DropdownMenu(expanded, { expanded = false }) {
            choices.forEach { (id, value) ->
                DropdownMenuItem(text = { Text(value) }, onClick = { expanded = false; select(id) })
            }
        }
    }
}
@Composable internal fun AppDialog(title: String, dismiss: () -> Unit, close: String, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }, confirmButton = { TextButton(dismiss) { Text(close) } })
}
@Composable private fun LoggerScreen(state: AppSnapshot, language: String, backend: AppBackend) {
    fun text(key: String) = resolveCoreText(msg(key), language)
    fun send(kind: AppActionKind, id: String = "") = backend.perform(AppAction(kind, id))
    var paused by remember { mutableStateOf(false) }; var source by remember { mutableStateOf("") }; var channel by remember { mutableStateOf("") }; var type by remember { mutableStateOf("") }; var hideTiming by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val rows = remember(state.monitorRows, source, channel, type, hideTiming) { state.monitorRows.filter { (source.isBlank() || it.source == source) && (channel.isBlank() || it.channel?.toString() == channel) && (type.isBlank() || it.type == type) && (!hideTiming || it.type !in listOf("Clock", "Active Sensing")) } }
    LaunchedEffect(Unit) { while (true) { send(AppActionKind.LOGGER_REFRESH); delay(100) } }
    LaunchedEffect(rows.lastOrNull()?.id, paused) { if (!paused && rows.isNotEmpty()) list.scrollToItem(rows.lastIndex) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text("logger_help"), style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Button({ send(AppActionKind.LOGGER_TOGGLE) }, enabled = !state.busy && !state.monitorDraining) { Text(text(if (state.monitorRunning) "logger_stop" else "logger_start")) }
            TextButton({ send(AppActionKind.LOGGER_EXPORT) }) { Text(text("logger_export")) }
            TextButton({ send(AppActionKind.LOGGER_CLEAR) }) { Text(text("logger_clear")) }
            FilterChip(paused, { paused = !paused }, label = { Text(text("logger_pause")) })
        }
        Choice(text("logger_ports"), "${state.monitorSelected.size}", state.monitorPorts.map { it.id to (if (it.id in state.monitorSelected) "✓ " else "") + it.label }, { send(AppActionKind.LOGGER_PORT, it) }, enabled = !state.busy && !state.monitorRunning)
        Row {
            Choice(text("logger_source"), source.ifEmpty { text("logger_all") }, listOf("" to text("logger_all")) + state.monitorPorts.map { it.label to it.label }, { source = it }, Modifier.weight(1f))
            Choice(text("logger_channel"), channel.ifEmpty { text("logger_all") }, listOf("" to text("logger_all")) + (1..16).map { "$it" to "$it" }, { channel = it }, Modifier.weight(1f))
        }
        Choice(text("logger_type"), type.ifEmpty { text("logger_all") }, listOf("" to text("logger_all")) + state.monitorRows.map { it.type }.distinct().sorted().map { it to it }, { type = it })
        FilterChip(hideTiming, { hideTiming = !hideTiming }, label = { Text(text("logger_hide_timing")) })
        Text(resolveCoreText(state.monitorStatus, language), style = MaterialTheme.typography.bodySmall)
        LazyColumn(state = list, modifier = Modifier.weight(1f)) { items(rows, key = { it.id }) { row -> SelectionContainerText(row.text) } }
    }
}
@Composable private fun SelectionContainerText(text: String) { androidx.compose.foundation.text.selection.SelectionContainer { Text(text, fontSize = 12.sp) } }

@Composable internal fun Cover(entry: CatalogEntry, offline: Boolean, backend: AppBackend, source: CatalogSource?, compact: Boolean = false) {
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, entry.key, entry.sha256, entry.cardUrl, offline, source) {
        value = null
        try { value = backend.artwork(entry) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { value = null }
    }
    val bitmap = image
    if (bitmap != null) Image(
        bitmap, entry.name,
        modifier = if (compact) Modifier.size(54.dp).clip(MaterialTheme.shapes.small) else Modifier.fillMaxWidth().height(160.dp),
        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
    )
    else if (compact) BrandMark(54)
    else Surface(Modifier.fillMaxWidth().height(100.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(16.dp)) { Text("FM‑1", style = MaterialTheme.typography.headlineMedium); Text(entry.name, style = MaterialTheme.typography.labelLarge) }
    }
}
