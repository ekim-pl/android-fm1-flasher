package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.selection.SelectionContainer

internal fun AppSnapshot.downloadAllowed(entry: CatalogEntry) =
    !busy && !offline && entry.sourceId != CatalogSource.LOCAL && catalog?.canDownload(entry) == true &&
        !FleetPolicy.pinned(jobs, entry.key)

@Composable
internal fun PackageDetails(state: AppSnapshot, key: String, preferLocal: Boolean, language: String,
    backend: AppBackend, row: CatalogBrowser.Row?, select: (String) -> Unit,
    close: () -> Unit, analyze: (CatalogEntry) -> Unit, use: (String) -> Unit) {
    fun t(name: String, vararg args: Any) = resolveCoreText(msg(name, *args), language)
    fun send(kind: AppActionKind, id: String = key) = backend.perform(AppAction(kind, id))
    val savedOffers = remember(state.downloads, state.catalog) { CatalogBrowser.savedOffers(state.catalog, state.downloads) }
    val saved = savedOffers[key]
    val latest = saved?.entry?.takeIf { it.key == key }?.let { state.catalog?.renamedOffer(it) }
        ?: state.catalog?.entries?.singleOrNull { it.key == key }
        ?: state.catalog?.knownEntries?.singleOrNull { it.key == key }
    val entry = if (preferLocal) saved?.entry ?: latest else latest ?: saved?.entry
    if (entry == null) {
        if (!state.busy) LaunchedEffect(key) { close() }
        return
    }
    val retired = state.catalog?.localPackageWithdrawn(saved?.entry ?: entry) == true
    val pinned = FleetPolicy.pinned(state.jobs, saved?.entry?.key ?: key)
    var technical by remember(key) { mutableStateOf(false) }
    SettingsPage(t("source_details_show"), t("back"), close, busy = state.busy) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Cover(entry, state.offline, backend, state.catalog?.source(entry))
        }
        Text(title(entry, language), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(listOf(entry.author, entry.version).filter(String::isNotBlank).joinToString(" · "),
            style = MaterialTheme.typography.titleSmall)
        if (row != null && row.offers.size > 1) {
            OfferDropdown(row, row.offers.firstOrNull { it.key == key } ?: entry, state, language, savedOffers.keys, select)
        } else SourceBadge(entry, state)
        val description = if (entry.stock) t("stock_description") else entry.description
        if (description.isNotBlank()) MarkdownText(description) { send(AppActionKind.OPEN_LINK, it) }
        else Text(entry.product)
        val sounds = FirmwareSounds.forFirmware(entry.sha256)
        val hasSounds = saved?.entry?.sha256 == entry.sha256 && saved.soundsAvailable
        val showSounds = when (sounds) {
            null -> false
            FirmwareSounds.INFEKT -> !state.isIos && (hasSounds ||
                state.catalog?.source(entry)?.let { InfektFactory.available(it, entry) } == true)
            else -> true
        }
        if (showSounds) {
            val notice = when {
                state.isIos -> "danzai_firmware_only"
                saved?.entry?.sha256 == entry.sha256 && !saved.soundsAvailable -> "firmware_sounds_invalid"
                sounds == FirmwareSounds.INFEKT || sounds == FirmwareSounds.SUPER16 -> "banks_available"
                else -> "firmware_sounds_available"
            }
            StatusNotice(t(notice), NoticeTone.Info)
        }
        if (entry.blocked || state.catalog?.blockedKeys?.contains(key) == true)
            StatusNotice(t("fw_blocked"), NoticeTone.Error)
        else if (retired) StatusNotice(t("package_retired"), NoticeTone.Error)
        if (pinned) StatusNotice(t("fleet_package_pinned"), NoticeTone.Info)
        if (saved != null) {
            Text(t("local_version", saved.entry.version, (saved.bytes / 1024).toString() + " KiB"))
            OutlinedButton({ analyze(saved.entry) }, enabled = !state.busy) { Text("Flash Analyzer") }
            PrimaryAction(t("use_to_flash"), !state.busy && !retired) {
                send(AppActionKind.USE, saved.entry.key)
                use(saved.entry.key)
            }
        }
        if (latest != null && latest.sourceId != CatalogSource.LOCAL) {
            OutlinedButton({ backend.perform(AppAction(AppActionKind.DOWNLOAD, latest.key, latest.sha256)) },
                enabled = state.downloadAllowed(latest)) {
                Text(t(if (saved != null) "download_again_version" else "download_version", latest.version))
            }
            state.catalog?.downloadBlock(latest)?.let { Text(resolveCoreText(it, language), style = MaterialTheme.typography.bodySmall) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ send(AppActionKind.FAVORITE) }, enabled = !state.busy) {
                Text(t(if (key in state.favorites) "favorite_remove" else "favorite_add"))
            }
            if (latest != null) WatchButton(latest, state, language, backend)
            if (saved?.entry?.sha256 == entry.sha256) SetAction(language, SetSeed(saved = saved))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val installerUrl = entry.installerUrl ?: latest?.installerUrl
            val projectUrl = installerUrl ?: entry.sourceUrl
            if (projectUrl.isNotEmpty()) TextButton({ send(AppActionKind.OPEN_LINK, projectUrl) }) {
                Text(t(if (installerUrl != null) "open_browser_installer" else "author_repository"))
            }
            TextButton({ technical = !technical }) { Text(t("ekim_technical")) }
        }
        if (technical) {
            val versions = listOfNotNull(saved?.entry, latest).distinctBy { it.sha256 }
            versions.forEach { version ->
                val heading = when {
                    versions.size == 1 -> null
                    version == saved?.entry -> t("offer_saved")
                    else -> t("package_catalog_version")
                }
                PackageMetadata(version, heading, language)
            }
            val raw = state.catalog?.source(entry)?.license.orEmpty()
            val license = remember(raw) { CatalogLicense.parse(raw) }
            if (license != null) {
                LicenseDetails(license, language) { send(AppActionKind.OPEN_LINK, it) }
            } else if (entry.sourceId == CatalogSource.HUB || entry.sourceId == CatalogSource.AWESOME_TFH) {
                Text(t("catalog_license"), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (saved != null) TextButton({ send(AppActionKind.REMOVE, saved.entry.key); close() }, enabled = !state.busy && !pinned) {
            Text(t("remove_local"), color = MaterialTheme.colorScheme.error)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun OfferDropdown(row: CatalogBrowser.Row, entry: CatalogEntry, state: AppSnapshot,
    language: String, savedKeys: Set<String>, select: (String) -> Unit) {
    fun t(name: String) = resolveCoreText(msg(name), language)
    var expanded by remember(row.groupKey, entry.key) { mutableStateOf(false) }
    val aliases = row.offers.groupingBy { it.sourceId }.eachCount()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        OutlinedButton({ expanded = !expanded }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t("package_offers"), style = MaterialTheme.typography.labelMedium)
                SourceBadge(entry, state)
                if (aliases.getValue(entry.sourceId) > 1) Text(entry.id, style = MaterialTheme.typography.bodySmall)
            }
            ExposedDropdownMenuDefaults.TrailingIcon(expanded)
        }
        if (expanded) androidx.compose.ui.backhandler.BackHandler { expanded = false }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, modifier = Modifier.width(width)) {
            // CatalogBrowser already orders offers by source priority, independently of selection.
            row.offers.forEach { offer ->
                val chosen = entry.key == offer.key
                val hints = listOfNotNull(
                    if (offer == row.primary) t("preferred_offer") else null,
                    if (aliases.getValue(offer.sourceId) > 1) offer.id else null,
                    if (offer.key in state.favorites) "★" else null,
                    if (offer.key in savedKeys) t("offer_saved") else null
                )
                DropdownMenuItem(
                    modifier = Modifier.semantics { selected = chosen },
                    text = {
                        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(listOf(state.sourceLabel(offer), title(offer, language), offer.version)
                                .filter(String::isNotBlank).joinToString(" · "))
                            if (hints.isNotEmpty()) Text(hints.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { ColorDot((state.sourceColors[offer.sourceId] ?: SourceColor.defaultFor(offer.sourceId)).argb) },
                    trailingIcon = if (chosen) ({ EkimGlyph(EkimIcon.Check, LocalEkim.current.green) }) else null,
                    onClick = { expanded = false; select(offer.key) }
                )
            }
        }
    }
}

@Composable
private fun PackageMetadata(entry: CatalogEntry, heading: String?, language: String) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val chip = when (entry.chip) {
        "new" -> "chip_both"
        "old" -> "chip_older_only"
        else -> "chip_unconfirmed"
    }
    val type = MaterialTheme.typography
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (heading != null) Text(heading, style = type.titleSmall)
            listOf(t("package_version") to entry.version, t("package_identity") to entry.product,
                t("package_flash_chip") to t(chip)).forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, Modifier.weight(0.42f), style = type.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer(Modifier.weight(0.58f)) { Text(value.ifBlank { "—" }, style = type.bodyMedium) }
                }
            }
            HorizontalDivider()
            Text("SHA-256", style = type.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Text(entry.sha256.ifBlank { "—" }, style = type.bodyMedium,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun LicenseDetails(license: CatalogLicense, language: String, open: (String) -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val type = MaterialTheme.typography
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(t("package_license"), style = type.titleMedium, modifier = Modifier.semantics { heading() })
        license.name?.let { SelectionContainer { Text(it, style = type.bodyMedium) } }
        license.url?.let { url ->
            TextButton({ open(url) }, contentPadding = PaddingValues(0.dp)) { Text("$url ↗") }
        }
        listOf("package_attribution" to license.attribution, "package_terms" to license.terms).forEach { (label, value) ->
            if (value != null) {
                Text(t(label), Modifier.padding(top = 4.dp), style = type.titleSmall)
                SelectionContainer { Text(value, style = type.bodyMedium) }
            }
        }
    }
}
