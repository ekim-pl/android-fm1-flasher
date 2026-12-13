package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

private const val MIDI_TOOLS_ROUTE = "MIDI_TOOLS"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FlasherApp(backend: AppBackend) {
    val state by backend.state.collectAsState()
    if (!state.initialized) {
        MaterialTheme { Surface(Modifier.fillMaxSize()) { Box(Modifier.padding(24.dp)) { CircularProgressIndicator() } } }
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
    var settings by rememberSaveable { mutableStateOf(false) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailGroup by rememberSaveable { mutableStateOf<String?>(null) }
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
    var filtersExpanded by rememberSaveable { mutableStateOf(false) }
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
    val results = remember(state.catalog, state.downloads, state.favorites, filters, tab) {
        if (tab == LibraryTab.CATALOG || tab == LibraryTab.FAVORITES || tab == LibraryTab.DOWNLOADS)
            CatalogBrowser.results(state.catalog, state.downloads, state.favorites, filters, tab)
        else CatalogBrowser.Results(emptyList(), 0)
    }
    val savedByKey = remember(state.downloads) { state.downloads.associateBy { it.entry.key } }
    LaunchedEffect(filters) { backend.saveBrowse(filters) }
    LaunchedEffect(state.experimental) { if (!state.experimental && tab == LibraryTab.LOGGER) tabName = LibraryTab.CATALOG.name }
    val dark = state.appearance == "DARK" || (state.appearance == "SYSTEM" && isSystemInDarkTheme())
    val tabs = if (state.fleetAvailable) listOf(LibraryTab.CATALOG, LibraryTab.DEVICES, LibraryTab.TASKS)
        else LibraryTab.entries.filter { it !in listOf(LibraryTab.DEVICES, LibraryTab.TASKS) && (it != LibraryTab.LOGGER || state.experimental) }
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Color(0xFF64D8CB), secondary = Color(0xFFA3CCC3), secondaryContainer = Color(0xFF284E48), onSecondaryContainer = Color(0xFFC5EDE4), background = Color(0xFF10161D), surface = Color(0xFF151D26), surfaceContainer = Color(0xFF202B36)) else lightColorScheme(primary = Color(0xFF006B61), secondary = Color(0xFF3F665D), secondaryContainer = Color(0xFFD0E8E1), onSecondaryContainer = Color(0xFF12372F), background = Color(0xFFF3F6F8), surface = Color(0xFFFAFCFE), surfaceContainer = Color(0xFFE8EFF2))) {
        Surface(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.safeDrawingPadding()) {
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
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                        if (tab == LibraryTab.CATALOG) {
                            Text(text("app_name"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        }
                        TextButton(onClick = { settings = true }) { Text(text("settings")) }
                    }
                    state.appUpdate?.takeIf {
                        it.status == AppUpdateStatus.AVAILABLE && !state.busy && !state.queueRunning && !state.flashing && !state.offline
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
                        if (wide) NavigationRail {
                            tabs.forEach { item -> NavigationRailItem(selected = tab == item, onClick = { focus.clearFocus(); tabName = item.name },
                                icon = { Text(item.icon) }, label = { Text(text(if (state.fleetAvailable && item == LibraryTab.CATALOG) "fleet_library" else item.labelKey)) }) }
                        }
                        Column(Modifier.weight(1f)) {
                            if (state.busy || state.progress >= 0) {
                                if (state.progress < 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                            }
                            Text(resolveCoreText(state.status, language), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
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
                                    FleetScreen(state, language, backend::perform,
                                        { tabName = LibraryTab.CATALOG.name }, { tabName = LibraryTab.TASKS.name },
                                        { tabName = LibraryTab.FLASHER.name }, { tabName = MIDI_TOOLS_ROUTE })
                                }
                                LibraryTab.TASKS -> TaskScreen(state, language, backend::perform, { tabName = LibraryTab.DEVICES.name })
                                LibraryTab.CATALOG, LibraryTab.FAVORITES, LibraryTab.DOWNLOADS -> {
                                    val rows = results.rows
                                    val countLabel = if (rows.size == results.totalInTab) text("results_count", rows.size)
                                        else text("filtered_results_count", rows.size, results.totalInTab)
                                    if (state.banks != null) FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(!bankMode, { bankMode = false }, { Text(if (bankMode) text("tools_region_firmware") else countLabel) })
                                        FilterChip(bankMode, { bankPort = null; bankMode = true }, { Text(text("dx_banks")) })
                                    } else {
                                        Text(countLabel, Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    if (bankMode && state.banks != null) BankLibraryScreen(state, language, backend, bankPort)
                                    else {
                                    PullToRefreshBox(isRefreshing = state.busy && !state.flashing, onRefresh = { if (!state.busy) send(AppActionKind.REFRESH) }, modifier = Modifier.weight(1f)) {
                                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            item {
                                                val clearSearchLabel = text("clear_search")
                                                ElevatedCard(Modifier.fillMaxWidth()) {
                                                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        Text(text(when(tab) { LibraryTab.FAVORITES -> "favorites_title"; LibraryTab.DOWNLOADS -> "downloads_title"; else -> "discover_title" }), style = MaterialTheme.typography.titleMedium)
                                                        if (state.firmwareImportAvailable) OutlinedButton(
                                                            { send(AppActionKind.IMPORT_FIRMWARE) }, enabled = !state.busy
                                                        ) { Text(text("import_fwsc")) }
                                                        OutlinedTextField(
                                                            value = query,
                                                            onValueChange = { query = it },
                                                            label = { Text(text("search_hint")) },
                                                            modifier = Modifier.fillMaxWidth(),
                                                            singleLine = true,
                                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                                                            trailingIcon = if (query.isNotEmpty()) {
                                                                {
                                                                    IconButton(
                                                                        onClick = { query = "" },
                                                                        modifier = Modifier.semantics { contentDescription = clearSearchLabel },
                                                                    ) { Text("×", style = MaterialTheme.typography.titleLarge) }
                                                                }
                                                            } else null,
                                                        )
                                                        if (filtersExpanded) {
                                                            Choice(text("filter_device_model"), filters.model?.productName ?: text("filter_all_models"),
                                                                listOf("" to text("filter_all_models")) + InstrumentModel.entries.map { it.name to it.productName },
                                                                { modelFilter = it })
                                                            if (state.catalog?.sources?.isNotEmpty() == true) Choice(text("source_filter"), state.catalog?.sources?.firstOrNull { it.id == sourceFilter }?.name ?: text("source_all"), listOf("" to text("source_all")) + state.catalog!!.sources.filter { !it.deleted }.map { it.id to it.name }, { sourceFilter = it })
                                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                                Choice(text("filter_category"), text(filters.category.labelKey), FirmwareCategory.entries.map { it.name to text(it.labelKey) }, { categoryName = it }, Modifier.weight(1f))
                                                                Choice(text("filter_sort"), text(filters.sort.labelKey), FirmwareSort.entries.map { it.name to text(it.labelKey) }, { sortName = it }, Modifier.weight(1f))
                                                            }
                                                        }
                                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            FilterChip(downloadedOnly, { downloadedOnly = !downloadedOnly }, label = { Text(text("downloaded_only")) })
                                                            FilterChip(favoritesOnly, { favoritesOnly = !favoritesOnly }, label = { Text(text("favorites_only")) })
                                                        }
                                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            TextButton({ filtersExpanded = !filtersExpanded }) { Text(text("fleet_filters", (if (categoryName != "ALL") 1 else 0) + (if (sourceFilter.isNotEmpty()) 1 else 0) + (if (filters.model != null) 1 else 0))) }
                                                            TextButton({ send(AppActionKind.REFRESH) }, enabled = !state.busy && !state.offline) { Text(text("refresh_button")) }
                                                            if (tab == LibraryTab.DOWNLOADS || downloadedOnly) TextButton({ send(AppActionKind.UPDATE_ALL) }, enabled = !state.busy && !state.offline) { Text(text("updates_count", CatalogBrowser.updates(state.catalog, state.downloads).size)) }
                                                        }
                                                        Text(state.catalog?.let { (if (state.offline) text("catalog_offline_prefix") else if (!it.fresh) text("catalog_cached_prefix") else text("catalog_prefix")) + it.updated } ?: text("catalog_offline"), style = MaterialTheme.typography.bodySmall)
                                                    }
                                                }
                                            }
                                            if (rows.isEmpty() && !state.busy) item {
                                                val filtered = results.totalInTab > 0
                                                val canManage = tab == LibraryTab.CATALOG && state.sourceManagementAvailable
                                                Column(Modifier.fillMaxWidth().padding(16.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(text(if (filtered) "empty_no_results" else "empty_title"),
                                                        style = MaterialTheme.typography.titleSmall)
                                                    Text(text(when {
                                                        filtered -> "empty_filter_help"
                                                        tab == LibraryTab.DOWNLOADS -> "empty_downloads"
                                                        tab == LibraryTab.FAVORITES -> "empty_favorites"
                                                        canManage -> "empty_catalog_help"
                                                        else -> "refresh_button"
                                                    }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                                    if (filtered) TextButton({
                                                        focus.clearFocus()
                                                        query = ""
                                                        categoryName = FirmwareCategory.ALL.name
                                                        sourceFilter = ""
                                                        modelFilter = ""
                                                        favoritesOnly = false
                                                        downloadedOnly = false
                                                    }) { Text(text("clear_filters")) }
                                                    else if (canManage) TextButton({ sources = true }) { Text(text("catalog_sources")) }
                                                }
                                            }
                                            items(rows, key = { it.groupKey }) { row ->
                                                val entry = row.primary
                                                OutlinedCard(
                                                    onClick = { focus.clearFocus(); detailGroup = row.groupKey; detailId = entry.key },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                                ) {
                                                    Box(Modifier.fillMaxWidth().height(4.dp).background(Color(
                                                        (state.sourceColors[entry.sourceId] ?: SourceColor.defaultFor(entry.sourceId)).argb)))
                                                    Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Text(title(entry, language), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                                            val favorite = entry.key in state.favorites
                                                            // Do not observe the whole app state from semantics on recyclable nodes.
                                                            val favoriteDescription = text(if (favorite) "remove_favorite_accessibility" else "add_favorite_accessibility", title(entry, language))
                                                            IconToggleButton(checked = favorite, onCheckedChange = { send(AppActionKind.FAVORITE, entry.key) },
                                                                enabled = !state.busy, modifier = Modifier.semantics { contentDescription = favoriteDescription }) {
                                                                Text(if (favorite) "★" else "☆", fontSize = 22.sp)
                                                            }
                                                        }
                                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                            Cover(entry, state.offline, backend, state.catalog?.source(entry), compact = true)
                                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                                SourceBadge(entry, state)
                                                                if (row.offers.size > 1) {
                                                                    val others = row.offers.filter { it.key != entry.key }
                                                                    val count = others.map { it.sourceId }.distinct().count { it != entry.sourceId }
                                                                    val labels = listOfNotNull(
                                                                        if (count > 0) text("other_source_count", count) else text("package_offers"),
                                                                        if (others.any { it.key in state.favorites }) "★" else null,
                                                                        if (others.any { it.key in savedByKey }) text("offer_saved") else null)
                                                                    Text(labels.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
                                                                }
                                                                if (entry.author.isNotBlank()) Text(entry.author,
                                                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                                    (listOf(entry.version).filter { it.isNotBlank() } + entry.kinds.map { kind ->
                                                                        text(FirmwareCategory.entries.firstOrNull { it.key == kind }?.labelKey ?: "category_other")
                                                                    }).forEach { label ->
                                                                        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainer) {
                                                                            Text(label, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
                                                                        }
                                                                    }
                                                                }
                                                                val description = if (entry.stock) text("stock_description") else entry.shortDescription
                                                                if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodySmall,
                                                                    maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                                val saved = savedByKey[entry.key]
                                                                if (saved != null) {
                                                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                                    Text(text("saved_version", saved.entry.version) + if (state.catalog?.entries?.any { it.key == entry.key && it.sha256 != saved.entry.sha256 } == true) text("update_badge") else "",
                                                                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            item {
                                                val shownSources = state.catalog?.sources.orEmpty().filter { it.active && (sourceFilter.isEmpty() || it.id == sourceFilter) }
                                                shownSources.forEach { source ->
                                                    TextButton({ send(AppActionKind.OPEN_LINK, when (source.id) {
                                                        "awesome-fm1" -> "https://github.com/ekim-pl/awesome-fm1"
                                                        CatalogSource.AWESOME_MUTANT, CatalogSource.MUTANT -> "https://mutant.cloud/"
                                                        CatalogSource.AWESOME_TFH, CatalogSource.HUB -> "https://thefirmwarehub.com/"
                                                        else -> source.url
                                                    }) }) { Text("${source.name} ↗") }
                                                }
                                            }
                                        }
                                    }
                                    }
                                }
                                LibraryTab.FLASHER -> if (state.fleetAvailable) {
                                    DeviceToolsScreen(state, language, backend::perform,
                                        { recovery = true }, { tabName = MIDI_TOOLS_ROUTE },
                                        { dialog = text("app_log") to AppText.Joined(state.logs, "\n\n") })
                                } else {
                                    FlasherScreen(state, language, backend::perform,
                                        { action, message -> confirmation = action to message },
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
                    if (!wide) NavigationBar {
                        tabs.forEach { item -> NavigationBarItem(selected = tab == item, onClick = { focus.clearFocus(); tabName = item.name },
                            icon = { Text(item.icon) }, label = { Text(text(if (state.fleetAvailable && item == LibraryTab.CATALOG) "fleet_library" else item.labelKey), fontSize = 10.sp, maxLines = 1) }) }
                    }
                }
                }
            }
        }
        val detailRow = detailId?.let { results.rows.firstOrNull { row -> row.groupKey == detailGroup } }
        val entry = detailRow?.offers?.firstOrNull { it.key == detailId }
        // A refresh may replace the bytes under the same source key. Require a fresh selection.
        LaunchedEffect(detailId, entry) { if (entry == null) detailId = null }
        if (entry != null) {
            val saved = savedByKey[entry.key]
            val latest = state.catalog?.entries?.singleOrNull { it.key == entry.key }
            val retired = state.catalog?.removed(entry) == true
            AppDialog(title(entry, language), { detailId = null }, text("close")) {
                if (detailRow.offers.size > 1) {
                    Text(text("package_offers"), style = MaterialTheme.typography.labelLarge)
                    val aliases = detailRow.offers.groupingBy { it.sourceId }.eachCount()
                    detailRow.offers.forEach { offer ->
                        val name = sourceName(offer, state)
                        val labels = listOfNotNull(
                            if (offer == detailRow.primary) text("preferred_offer") else null,
                            if (aliases.getValue(offer.sourceId) > 1) offer.id else null,
                            if (offer.key in state.favorites) "★" else null,
                            if (offer.key in savedByKey) text("offer_saved") else null)
                        FilterChip(selected = entry.key == offer.key, onClick = { detailId = offer.key },
                            label = {
                                Column {
                                    Text(listOf(name, title(offer, language), offer.version).filter { it.isNotBlank() }.joinToString(" · "))
                                    if (labels.isNotEmpty()) Text(labels.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                                }
                            })
                    }
                }
                Cover(entry, state.offline, backend, state.catalog?.source(entry))
                Text("${entry.author} · ${entry.version}")
                SourceBadge(entry, state)
                MarkdownText(if (entry.stock) text("stock_description") else entry.description) { send(AppActionKind.OPEN_LINK, it) }
                if (retired) Text(text("package_retired"), color = MaterialTheme.colorScheme.error)
                if (saved != null) Text(text("local_version", saved.entry.version, "${saved.bytes / 1024} KiB"))
                TextButton({ send(AppActionKind.FAVORITE, entry.key) }, enabled = !state.busy) { Text(text(if (entry.key in state.favorites) "favorite_remove" else "favorite_add")) }
                if (entry.sourceId != CatalogSource.LOCAL) {
                    val block = latest?.let { state.catalog?.downloadBlock(it) }
                    Button({ latest?.let { send(AppActionKind.DOWNLOAD, it.key, it.sha256) } },
                        enabled = !state.busy && !state.offline && latest != null && block == null) {
                        Text(text(if (saved != null) "download_again_version" else "download_version", latest?.version ?: entry.version))
                    }
                    if (block != null) Text(resolveCoreText(block, language), style = MaterialTheme.typography.bodySmall)
                }
                if (saved != null) {
                    Button({ send(AppActionKind.USE, entry.key); detailId = null; tabName = if (state.fleetAvailable) LibraryTab.DEVICES.name else LibraryTab.FLASHER.name }, enabled = !state.busy && !retired) { Text(text("use_to_flash")) }
                    TextButton({ send(AppActionKind.REMOVE, entry.key); detailId = null }, enabled = !state.busy && !FleetPolicy.pinned(state.jobs, entry.key)) { Text(text("remove_local")) }
                }
                if (entry.sourceUrl.isNotEmpty()) TextButton({ send(AppActionKind.OPEN_LINK, entry.sourceUrl) }) { Text(text("author_repository")) }
                Text(text("package_technical", entry.version, entry.product, text(when(entry.chip) { "new" -> "chip_both"; "old" -> "chip_older_only"; else -> "chip_unconfirmed" }), entry.sha256), style = MaterialTheme.typography.bodySmall)
            }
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

private fun title(entry: CatalogEntry, language: String) = if (entry.stock) resolveCoreText(msg("stock_name"), language) else entry.name

@Composable internal fun Choice(label: String, current: String, choices: List<Pair<String, String>>, select: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton({ expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Column { Text(label, style = MaterialTheme.typography.labelSmall); Text(current) } }
        DropdownMenu(expanded, { expanded = false }) { choices.forEach { (id, value) -> DropdownMenuItem(text = { Text(value) }, onClick = { expanded = false; select(id) }) } }
    }
}
@Composable private fun AppDialog(title: String, dismiss: () -> Unit, close: String, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }, confirmButton = { TextButton(dismiss) { Text(close) } })
}
@Composable private fun FlasherScreen(state: AppSnapshot, language: String, send: (AppAction) -> Unit, confirm: (AppAction, AppText) -> Unit, logs: () -> Unit) {
    fun text(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    var forceDialog by remember(state.ready, state.target, state.chip, state.identity) { mutableStateOf(false) }
    var port by rememberSaveable { mutableStateOf("") }
    var reconnect by rememberSaveable { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(text("flasher_heading"), style = MaterialTheme.typography.headlineLarge) }
        if (state.awaitingPort) item {
            Text(text("reconnect_heading")); Text(text("ios_reconnect"))
            Choice(text("select_reconnect_port"), state.candidates.firstOrNull { it.id == reconnect }?.label ?: text("select_reconnect_port"), state.candidates.map { it.id to it.label }, { reconnect = it })
            Button({ send(AppAction(AppActionKind.RECONNECT, reconnect)) }, enabled = state.candidates.any { it.id == reconnect }) { Text(text("resume_port")) }
        }
        item {
            Text(text("select_device_heading"), style = MaterialTheme.typography.titleMedium)
            TextButton({ send(AppAction(AppActionKind.PORTS_REFRESH)) }, enabled = !state.busy) { Text(text("refresh_ports")) }
            Choice(text("select_device_accessibility"), state.ports.firstOrNull { it.id == port }?.label ?: text("select_port"), state.ports.map { it.id to it.label }, { port = it }, enabled = !state.busy)
            Button({ send(AppAction(AppActionKind.CONNECT, port)) }, enabled = !state.busy && state.ports.any { it.id == port }) { Text(text("connect_selected")) }
            Text(state.target?.let { text("connected_identity", it.label, state.identity ?: text("identity_waiting")) } ?: text("connect_otg", state.ports.size))
            if (state.identity?.supportsFirmwareInstall == false) {
                Text(text(if (state.identity?.isLoader == true) "smk_loader_read_only" else "smk_read_only"))
            }
            Choice(text("flash_chip_label"), text(state.chip.labelKey), FlashChip.entries.map { it.name to text(it.labelKey) }, { send(AppAction(AppActionKind.CHIP, it)) }, enabled = !state.busy && state.identity?.supportsFirmwareInstall == true)
            Text(text("flash_chip_help"), style = MaterialTheme.typography.bodySmall)
        }
        item {
            Text(text("local_package_heading"), style = MaterialTheme.typography.titleMedium)
            Choice(text("select_downloaded_firmware"), state.ready?.let { "${title(it, language)} · ${it.version}" } ?: text("no_package_selected"), state.downloads.map { it.entry.key to "${title(it.entry, language)} · ${it.entry.version}" }, { send(AppAction(AppActionKind.USE, it)) }, enabled = !state.busy)
            val ready = state.ready; val target = state.target
            val block = ready?.let { InstallPolicy.block(state.identity, it, state.chip, null) }
            Text(block?.let { resolveCoreText(it, language) } ?: text(if (ready == null) "choose_downloaded_help" else "saved_ready"))
            Button({ if (ready != null && target != null) confirm(AppAction(AppActionKind.FLASH, target.id, ready.sha256), msg("flash_confirmation", target.label, state.identity ?: "", title(ready, language), ready.version, ready.product)) },
                enabled = !state.busy && ready != null && target != null && state.identity?.supportsFirmwareInstall == true && state.ports.any { it.id == target.id } && block == null && state.downloads.any { it.entry.key == ready.key && it.entry.sha256 == ready.sha256 }) { Text(text("install_selected")) }
            if (ready != null && target != null && block != null && InstallPolicy.block(state.identity, ready, state.chip, null, true) == null) {
                OutlinedButton({ forceDialog = true }, enabled = !state.busy && state.identity?.supportsFirmwareInstall == true && state.ports.any { it.id == target.id }) { Text(text("force_unknown")) }
                if (forceDialog) ForceUnknownDialog(language, "${target.label} · ${title(ready, language)} · ${ready.version}\nSHA-256 ${ready.sha256}", !state.busy, { forceDialog = false }) {
                    forceDialog = false
                    confirm(AppAction(AppActionKind.FLASH, target.id, ready.sha256, forceUnknown = true), msg("flash_confirmation", target.label, state.identity ?: "", title(ready, language), ready.version, ready.product))
                }
            }
            Text(text("experimental_warning"), style = MaterialTheme.typography.bodySmall)
            TextButton(logs) { Text(text("connection_log")) }
        }
    }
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

@Composable private fun Cover(entry: CatalogEntry, offline: Boolean, backend: AppBackend, source: CatalogSource?, compact: Boolean = false) {
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, entry.cardUrl, offline, source) {
        value = null
        try { value = backend.artwork(entry) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { value = null }
    }
    val bitmap = image
    if (bitmap != null) Image(
        bitmap, entry.name,
        modifier = if (compact) Modifier.size(68.dp).clip(MaterialTheme.shapes.small) else Modifier.fillMaxWidth().height(160.dp),
        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
    )
    else if (compact) AwesomeFm1Thumbnail()
    else Surface(Modifier.fillMaxWidth().height(100.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(16.dp)) { Text("FM‑1", style = MaterialTheme.typography.headlineMedium); Text(entry.name, style = MaterialTheme.typography.labelLarge) }
    }
}

// Path data from website/icons/awesome-fm1.svg.
private val awesomeFm1Mark by lazy {
    PathParser().parsePathString("M66.1 105 101 24h54l34.9 81h-39.6L128 54l-22.3 51zM39.8 166h39.2l-17 39H23zM177 166h39.2l16.8 39h-39z").toPath()
}
private val awesomeFm1Wave by lazy {
    PathParser().parsePathString("M16 140h43v-22h27v22h27v-22h27v22h27v-22h27v22h46").toPath()
}

@Composable private fun AwesomeFm1Thumbnail() {
    Surface(Modifier.size(68.dp), shape = MaterialTheme.shapes.small, color = Color(0xFF202B36)) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            scale(size.width / 256f, pivot = Offset.Zero) {
                val lime = Color(0xFFD1FF32)
                drawPath(awesomeFm1Mark, lime)
                drawPath(awesomeFm1Wave, lime, style = Stroke(width = 10f, join = StrokeJoin.Round))
            }
        }
    }
}
