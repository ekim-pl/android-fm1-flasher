package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow

private val teachieBeachie = CatalogEntry(
    id = "teachie-beachie", name = "Teachie Beachie", author = "davydegravy",
    repo = "davydegravy/teachie-beachie-fm1", sourceId = CatalogSource.awesome.id,
    installerUrl = "https://davydegravy.github.io/teachie-beachie-fm1/",
    description = "", version = "", tag = null, assetId = null, sha256 = "", product = "",
    chip = "unknown", beta = true,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun FirmwareLibraryScreen(
    state: AppSnapshot, language: String, backend: AppBackend, tab: LibraryTab,
    results: CatalogBrowser.Results, filters: BrowseFilters, update: (BrowseFilters) -> Unit, selectTab: (LibraryTab) -> Unit,
    open: (CatalogBrowser.Row) -> Unit, manageSources: () -> Unit, listState: LazyListState, analyze: () -> Unit, discover: () -> Unit, history: () -> Unit, watches: () -> Unit = {}
) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    fun send(kind: AppActionKind, id: String = "") = backend.perform(AppAction(kind, id))
    val duplicates = remember(results, language) { results.entries.groupingBy { title(it, language) }.eachCount() }
    val saved = remember(state.downloads, state.catalog) { CatalogBrowser.savedOffers(state.catalog, state.downloads) }
    val latestByKey = remember(state.catalog) { state.catalog?.entries.orEmpty().associateBy { it.key } }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val online = state.fleet.filter { it.endpoint != null }
    val device = online.singleOrNull()
    val target = state.target?.takeIf { target -> !state.fleetAvailable && state.ports.any { it.id == target.id } }
    val identity = if (state.fleetAvailable) device?.identity else target?.let { state.identity }
    val devices = { selectTab(if (state.fleetAvailable) LibraryTab.DEVICES else LibraryTab.FLASHER) }
    val activeCount = listOf(filters.category != FirmwareCategory.ALL, filters.sourceId != null, filters.model != null).count { it }
    val downloaded = filters.downloadedOnly || tab == LibraryTab.DOWNLOADS
    val favorite = filters.favoritesOnly || tab == LibraryTab.FAVORITES
    val queryTerms = filters.query.trim().split(Regex("\\s+"))
    val showInstaller = tab == LibraryTab.CATALOG && !downloaded && !favorite &&
        (filters.sourceId == null || filters.sourceId == CatalogSource.awesome.id) &&
        (filters.model == null || filters.model == InstrumentModel.FM1) &&
        filters.category in listOf(FirmwareCategory.ALL, FirmwareCategory.GROOVE) &&
        queryTerms.all { "${teachieBeachie.name} ${teachieBeachie.author}".contains(it, ignoreCase = true) }
    // A browser installer belongs in the sorted list, but has no downloadable package to count.
    val rows = remember(results, showInstaller, filters.sort, state.catalog?.popularity) {
        if (!showInstaller) results.rows else {
            val link = CatalogBrowser.Row("installer/teachie-beachie", teachieBeachie, emptyList(), 0)
            val index = results.rows.binarySearch(link, CatalogBrowser.rowOrder(filters.sort, state.catalog))
            results.rows.toMutableList().apply { add(index.inv(), link) }
        }
    }
    fun choose(next: BrowseFilters) {
        if (tab != LibraryTab.CATALOG) selectTab(LibraryTab.CATALOG)
        update(next)
    }
    PullToRefreshBox(isRefreshing = state.busy && !state.flashing,
        onRefresh = { if (!state.busy && !state.offline) send(AppActionKind.REFRESH) }) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)) {
            item {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    LibraryHeading(t(when (tab) {
                        LibraryTab.DOWNLOADS -> "tab_downloads"
                        LibraryTab.FAVORITES -> "tab_favorites"
                        else -> "fleet_library"
                    }), results.rows.size, results.totalInTab,
                        if (results.rows.size == results.totalInTab) t("results_count", results.rows.size)
                        else t("filtered_results_count", results.rows.size, results.totalInTab))
                    LibraryTools(state, language, downloaded, discover, history, watches, analyze,
                        importFile = { send(AppActionKind.IMPORT_FIRMWARE) },
                        updateAll = { send(AppActionKind.UPDATE_ALL) })
                }
                Spacer(Modifier.height(16.dp))
                when {
                    online.size > 1 -> DeviceSummaryCard(t("fleet_devices"), t("ekim_connected"),
                        t("fleet_connected_count", online.size), false, devices, true)
                    device != null || target != null -> DeviceSummaryCard(device?.displayAlias ?: target!!.label,
                        t(if (identity == null) "ekim_detected" else "ekim_connected"),
                        if (identity == null) t("fleet_identify") else t("ekim_midi"),
                        identity?.instrumentModel == InstrumentModel.FM1, devices, identity != null)
                    else -> TextButton(devices) {
                        EkimGlyph(EkimIcon.Device)
                        Spacer(Modifier.width(8.dp))
                        Text(t("ekim_connect"))
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(filters.query, { update(filters.copy(query = it)) },
                        Modifier.weight(1f).then(if (androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1f)
                            Modifier.height(48.dp) else Modifier), singleLine = true, textStyle = type.bodyMedium,
                        placeholder = { Text(t("search_hint"), style = type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.outlineVariant,
                            unfocusedContainerColor = colors.surface, focusedContainerColor = colors.surface),
                        leadingIcon = { EkimGlyph(EkimIcon.Search) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                        trailingIcon = if (filters.query.isBlank()) null else {
                            { EkimIconButton(EkimIcon.Close, t("clear_search")) { update(filters.copy(query = "")) } }
                        })
                    OutlinedButton({ expanded = !expanded }, Modifier.heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.onSurface),
                        border = BorderStroke(1.dp, colors.outlineVariant)) {
                        EkimGlyph(EkimIcon.Filter, sizeDp = 17)
                        Spacer(Modifier.width(6.dp))
                        Text(t("ekim_filters") + if (activeCount == 0) "" else " ($activeCount)", style = type.bodyMedium)
                    }
                }
                Spacer(Modifier.height(4.dp))
                if (expanded) {
                    Choice(t("filter_device_model"), filters.model?.productName ?: t("filter_all_models"),
                        listOf("" to t("filter_all_models")) + InstrumentModel.entries.map { it.name to it.productName },
                        { name -> update(filters.copy(model = InstrumentModel.entries.find { it.name == name })) })
                    val sources = state.catalog?.sources.orEmpty().filter { !it.deleted }
                    if (sources.isNotEmpty()) Choice(t("source_filter"), sources.find { it.id == filters.sourceId }?.name ?: t("source_all"),
                        listOf("" to t("source_all")) + sources.map { it.id to it.name },
                        { update(filters.copy(sourceId = it.ifBlank { null })) })
                    Choice(t("filter_category"), t(filters.category.labelKey), FirmwareCategory.entries.map { it.name to t(it.labelKey) },
                        { update(filters.copy(category = FirmwareCategory.valueOf(it))) })
                    Choice(t("filter_sort"), t(filters.sort.labelKey), FirmwareSort.entries.map { it.name to t(it.labelKey) },
                        { update(filters.copy(sort = FirmwareSort.valueOf(it))) })
                    TextButton({ choose(BrowseFilters()) }) { Text(t("ekim_clear")) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibraryChip(t("ekim_all"), !downloaded && !favorite) {
                        choose(filters.copy(downloadedOnly = false, favoritesOnly = false))
                    }
                    LibraryChip(t("tab_downloads"), downloaded) {
                        choose(filters.copy(downloadedOnly = !downloaded, favoritesOnly = favorite))
                    }
                    LibraryChip(t("tab_favorites"), favorite) {
                        choose(filters.copy(favoritesOnly = !favorite, downloadedOnly = downloaded))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("ekim_packages"), Modifier.weight(1f), style = type.titleMedium)
                    TextButton({ expanded = !expanded }) {
                        EkimGlyph(EkimIcon.Sort, colors.onSurfaceVariant, 16)
                        Text(t(filters.sort.labelKey), style = type.labelMedium, color = colors.onSurfaceVariant)
                    }
                    EkimIconButton(EkimIcon.Refresh, t("refresh_button"), !state.busy && !state.offline) { send(AppActionKind.REFRESH) }
                }
            }
            if (rows.isEmpty() && !state.busy) item {
                val filtered = results.totalInTab > 0
                val canManage = tab == LibraryTab.CATALOG && state.sourceManagementAvailable
                Text(t(if (filtered) "empty_no_results" else "empty_title"), style = type.titleMedium)
                Text(t(when {
                    filtered -> "empty_filter_help"
                    tab == LibraryTab.DOWNLOADS -> "empty_downloads"
                    tab == LibraryTab.FAVORITES -> "empty_favorites"
                    canManage -> "empty_catalog_help"
                    else -> "refresh_button"
                }))
                if (filtered) TextButton({ focus.clearFocus(); choose(BrowseFilters()) }) { Text(t("ekim_clear")) }
                else if (canManage) TextButton(manageSources) { Text(t("catalog_sources")) }
            }
            items(rows, key = { it.groupKey }) { row ->
                val entry = row.primary
                if (entry === teachieBeachie) {
                    val launch = {
                        focus.clearFocus()
                        send(AppActionKind.OPEN_LINK, requireNotNull(entry.installerUrl))
                    }
                    Surface(launch, Modifier.fillMaxWidth().padding(bottom = 9.dp),
                        shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp, border = BorderStroke(1.dp, colors.outlineVariant)) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            BrandMark(54)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(entry.name, style = type.titleSmall)
                                Text(entry.author, style = type.bodySmall, color = colors.onSurfaceVariant)
                                TextButton(launch, contentPadding = PaddingValues(0.dp)) { Text(t("open_browser_installer")) }
                            }
                            EkimGlyph(EkimIcon.Right, colors.onSurfaceVariant, 16)
                        }
                    }
                    return@items
                }
                val local = saved[entry.key]
                val name = title(entry, language)
                val liked = entry.key in state.favorites
                val label = t(if (liked) "remove_favorite_accessibility" else "add_favorite_accessibility", name)
                val palette = LocalEkim.current
                val latest = latestByKey[entry.key]
                Surface({ focus.clearFocus(); open(row) }, Modifier.fillMaxWidth().padding(bottom = 9.dp),
                    shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp, border = BorderStroke(1.dp, colors.outlineVariant)) {
                    BoxWithConstraints(Modifier.heightIn(min = 79.dp).padding(horizontal = 12.dp, vertical = 9.dp)) {
                        val compact = maxWidth < 306.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f
                        val controls = @Composable {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FavoriteButton(liked, label, !state.busy) { send(AppActionKind.FAVORITE, entry.key) }
                                if (local != null) {
                                    Row(Modifier.widthIn(max = 86.dp), verticalAlignment = Alignment.CenterVertically) {
                                        EkimGlyph(EkimIcon.Confirm, palette.green, 15)
                                        Text(t("ekim_saved"), Modifier.padding(start = 3.dp), color = palette.green,
                                            style = type.labelMedium, fontSize = 11.sp)
                                    }
                                } else if (latest != null && entry.sourceId != CatalogSource.LOCAL) {
                                    EkimIconButton(EkimIcon.Download, t("download_version", latest.version),
                                        state.downloadAllowed(latest)) {
                                        backend.perform(AppAction(AppActionKind.DOWNLOAD, latest.key, latest.sha256))
                                    }
                                }
                                EkimGlyph(EkimIcon.Right, colors.onSurfaceVariant, 16)
                            }
                        }
                        Row(Modifier.fillMaxWidth().align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                            Cover(entry, state.offline, backend, state.catalog?.source(entry), compact = true)
                            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(name, style = type.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(listOf(entry.version, entry.author).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = type.bodySmall, color = colors.onSurfaceVariant)
                                if ((duplicates[name] ?: 0) > 1 || row.offers.size > 1) SourceBadge(entry, state)
                                if (row.offers.size > 1) {
                                    val others = row.offers.filter { it.key != entry.key }
                                    val count = others.map { it.sourceId }.distinct().count { it != entry.sourceId }
                                    val labels = listOfNotNull(
                                        if (count > 0) t("other_source_count", count) else t("package_offers"),
                                        if (others.any { it.key in state.favorites }) "★" else null,
                                        if (others.any { it.key in saved }) t("offer_saved") else null)
                                    Text(labels.joinToString(" · "), style = type.labelMedium, color = palette.cyan)
                                }
                                if (local != null && latest != null && local.entry.sha256 != latest.sha256)
                                    Text(t("update_badge") + " · " + local.entry.version, style = type.labelMedium, color = palette.cyan)
                                if (compact) controls()
                            }
                            if (!compact) controls()
                        }
                    }
                }
            }
            item {
                Text(state.catalog?.let { t(when {
                    state.offline -> "catalog_offline_prefix"
                    !it.fresh -> "catalog_cached_prefix"
                    else -> "catalog_prefix"
                }) + it.updated } ?: t("catalog_offline"), style = type.bodySmall)
                state.catalog?.sources.orEmpty().filter { it.active && (filters.sourceId == null || it.id == filters.sourceId) }.forEach { source ->
                    TextButton({ send(AppActionKind.OPEN_LINK, when (source.id) {
                        "awesome-fm1" -> "https://github.com/ekim-pl/awesome-fm1"
                        CatalogSource.AWESOME_MUTANT, CatalogSource.MUTANT -> "https://mutant.cloud/"
                        CatalogSource.AWESOME_TFH, CatalogSource.HUB -> "https://thefirmwarehub.com/"
                        else -> source.url
                    }) }) {
                        Text(source.name + " ↗")
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryChip(label: String, active: Boolean, click: () -> Unit) {
    val palette = LocalEkim.current
    Surface(selected = active, onClick = click, shape = CircleShape,
        color = if (active) palette.lime else Color.Transparent,
        contentColor = if (active) Color(0xFF19210F) else MaterialTheme.colorScheme.onSurfaceVariant,
        border = if (active) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Text(label, Modifier.padding(horizontal = 14.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun LibraryTools(
    state: AppSnapshot, language: String, downloaded: Boolean,
    discover: () -> Unit, history: () -> Unit, watches: () -> Unit, analyze: () -> Unit,
    importFile: () -> Unit, updateAll: () -> Unit,
) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val openSets = LocalSetAction.current
    val focus = LocalFocusManager.current
    val unread = state.catalog?.watch?.unread ?: 0
    var expanded by remember { mutableStateOf(false) }

    @Composable fun tool(label: String, icon: EkimIcon, enabled: Boolean = true, action: () -> Unit) {
        DropdownMenuItem(
            text = { Text(label) },
            leadingIcon = { EkimGlyph(icon, sizeDp = 20) },
            enabled = enabled,
            onClick = { expanded = false; action() },
        )
    }

    Box {
        BadgedBox(badge = {
            if (unread > 0) Badge(containerColor = LocalEkim.current.green, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Text(unread.toString())
            }
        }) {
            TextButton({ focus.clearFocus(); expanded = true }) {
                Text(t("ekim_library_tools"))
                Spacer(Modifier.width(6.dp))
                Box(Modifier.rotate(if (expanded) -90f else 90f)) { EkimGlyph(EkimIcon.Right, sizeDp = 16) }
            }
        }
        DropdownMenu(expanded, { expanded = false }, shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            if (state.firmwareImportAvailable) tool(t("import_fwsc"), EkimIcon.Download, !state.busy, importFile)
            tool("Firmware Discovery", EkimIcon.Search, !state.busy, discover)
            if (downloaded) {
                val count = remember(state.catalog, state.downloads) { CatalogBrowser.updates(state.catalog, state.downloads).size }
                tool(t("updates_count", count), EkimIcon.Update, !state.busy && !state.offline, updateAll)
            }
            HorizontalDivider()
            tool(t("fw_title") + if (unread == 0) "" else " · $unread", EkimIcon.Bell, action = watches)
            tool(t("fh_archive"), EkimIcon.Library, !state.busy, history)
            tool(t("kit_title"), EkimIcon.Keyboard) { openSets(SetSeed()) }
            HorizontalDivider()
            tool("Flash Analyzer", EkimIcon.Wave, !state.busy, analyze)
        }
    }
}
