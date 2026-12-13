package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.selection.SelectionContainer

internal fun AppSnapshot.downloadAllowed(entry: CatalogEntry) =
    !busy && !offline && entry.sourceId != CatalogSource.LOCAL && catalog?.canDownload(entry) == true &&
        !FleetPolicy.pinned(jobs, entry.key)

@Composable
internal fun PackageDetails(state: AppSnapshot, key: String, preferLocal: Boolean, language: String,
    backend: AppBackend, row: CatalogBrowser.Row?, select: (String) -> Unit,
    close: () -> Unit, use: () -> Unit) {
    fun t(name: String, vararg args: Any) = resolveCoreText(msg(name, *args), language)
    fun send(kind: AppActionKind, id: String = key) = backend.perform(AppAction(kind, id))
    val saved = state.downloads.singleOrNull { it.entry.key == key }
    val latest = state.catalog?.entries?.singleOrNull { it.key == key }
        ?: state.catalog?.knownEntries?.singleOrNull { it.key == key }
    val entry = if (preferLocal) saved?.entry ?: latest else latest ?: saved?.entry
    if (entry == null) {
        if (!state.busy) LaunchedEffect(key) { close() }
        return
    }
    val retired = state.catalog?.removed(entry) == true
    val pinned = FleetPolicy.pinned(state.jobs, key)
    var technical by remember(key) { mutableStateOf(false) }
    SettingsPage(t("source_details_show"), t("back"), close, busy = state.busy) {
        key(entry.key, entry.sha256) { Cover(entry, state.offline, backend, state.catalog?.source(entry)) }
        Text(title(entry, language), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(listOf(entry.author, entry.version).filter(String::isNotBlank).joinToString(" · "),
            style = MaterialTheme.typography.titleSmall)
        SourceBadge(entry, state)
        val description = if (entry.stock) t("stock_description") else entry.description
        if (description.isNotBlank()) MarkdownText(description) { send(AppActionKind.OPEN_LINK, it) }
        else Text(entry.product)
        if (row != null && row.offers.size > 1) {
            Text(t("package_offers"), style = MaterialTheme.typography.labelLarge)
            val aliases = row.offers.groupingBy { it.sourceId }.eachCount()
            row.offers.forEach { offer ->
                val name = state.sourceLabel(offer)
                val labels = listOfNotNull(
                    if (offer == row.primary) t("preferred_offer") else null,
                    if (aliases.getValue(offer.sourceId) > 1) offer.id else null,
                    if (offer.key in state.favorites) "★" else null,
                    if (state.downloads.any { it.entry.key == offer.key }) t("offer_saved") else null)
                FilterChip(selected = entry.key == offer.key, onClick = { select(offer.key) },
                    modifier = Modifier.fillMaxWidth(), label = {
                        Column {
                            Text(listOf(name, title(offer, language), offer.version).filter { it.isNotBlank() }.joinToString(" · "))
                            if (labels.isNotEmpty()) Text(labels.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                        }
                    })
            }
        }
        if (retired) StatusNotice(t("package_retired"), NoticeTone.Error)
        if (pinned) StatusNotice(t("fleet_package_pinned"), NoticeTone.Info)
        if (saved != null) {
            Text(t("local_version", saved.entry.version, (saved.bytes / 1024).toString() + " KiB"))
            PrimaryAction(t("use_to_flash"), !state.busy && !retired) {
                send(AppActionKind.USE)
                use()
            }
        }
        if (latest != null && latest.sourceId != CatalogSource.LOCAL) {
            OutlinedButton({ backend.perform(AppAction(AppActionKind.DOWNLOAD, latest.key, latest.sha256)) },
                enabled = state.downloadAllowed(latest)) {
                Text(t(if (saved != null) "download_again_version" else "download_version", latest.version))
            }
            state.catalog?.downloadBlock(latest)?.let { Text(resolveCoreText(it, language), style = MaterialTheme.typography.bodySmall) }
        }
        TextButton({ send(AppActionKind.FAVORITE) }, enabled = !state.busy) {
            Text(t(if (key in state.favorites) "favorite_remove" else "favorite_add"))
        }
        if (entry.sourceUrl.isNotEmpty()) TextButton({ send(AppActionKind.OPEN_LINK, entry.sourceUrl) }) {
            Text(t("author_repository"))
        }
        TextButton({ technical = !technical }) { Text(t("ekim_technical")) }
        if (technical) {
            listOfNotNull(saved?.entry, latest).distinctBy { it.sha256 }.forEach { version ->
                val chip = when (version.chip) {
                    "new" -> "chip_both"
                    "old" -> "chip_older_only"
                    else -> "chip_unconfirmed"
                }
                SelectionContainer {
                    Text(t("package_technical", version.version, version.product, t(chip), version.sha256),
                        style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            }
            Text(state.catalog?.source(entry)?.license?.takeIf { it.isNotBlank() } ?: t("catalog_license"),
                style = MaterialTheme.typography.bodySmall)
        }
        if (saved != null) TextButton({ send(AppActionKind.REMOVE); close() }, enabled = !state.busy && !pinned) {
            Text(t("remove_local"), color = MaterialTheme.colorScheme.error)
        }
    }
}
