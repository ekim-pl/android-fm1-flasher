package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AnalyzedFile(val name: String, val image: FlashImage)

@Composable
internal fun FlashAnalyzerScreen(state: AppSnapshot, language: String, backend: AppBackend,
    initial: CatalogEntry?, comparison: CatalogEntry?, backup: String?, back: () -> Unit) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf<AnalyzedFile?>(null) }
    var second by remember { mutableStateOf<AnalyzedFile?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<AppText?>(null) }
    var showB by remember { mutableStateOf(false) }
    val a = first
    val b = second
    val difference by key(a, b) {
        produceState<FlashImage.Difference?>(null) {
            if (a != null && b != null) value = withContext(Dispatchers.Default) { a.image.compare(b.image) }
        }
    }

    fun load(right: Boolean, entry: CatalogEntry?, backupId: String? = null) {
        if (loading) return
        loading = true
        error = null
        scope.launch {
            try {
                val file = if (backupId != null) backend.analysisBackup(backupId)
                    else backend.analysisFile(entry) ?: return@launch
                val image = withContext(Dispatchers.Default) { FlashImage.open(file) }
                if (entry != null && (image.sha256 != entry.sha256 || image.product != entry.product))
                    failed(msg("local_package_changed"))
                val loaded = AnalyzedFile(entry?.let { title(it, language) } ?: file.name.takeLast(160), image)
                if (right) second = loaded else first = loaded
                showB = right
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = (failure as? LocalizedFailure)?.text ?: msg("analyzer_invalid")
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(initial, backup) { if (initial != null || backup != null) load(false, initial, backup) }
    var compared by remember { mutableStateOf(false) }
    LaunchedEffect(a, loading) {
        if (!compared && comparison != null && a != null && !loading) {
            compared = true
            load(true, comparison)
        }
    }
    val enabled = !loading && !state.busy
    val type = MaterialTheme.typography
    val saved = remember(state.downloads, state.revisions, language) {
        state.revisionPackages().map { it.entry }.sortedBy { title(it, language).lowercase() }
    }
    val backups = remember(state.backups) { state.backups.filterNot { it.dataOnly }.map { it.id to it.label } }
    SettingsPage("Flash Analyzer", t("back"), back, busy = loading) {
        Text(t("analyzer_help"), style = type.bodyMedium)
        error?.let { StatusNotice(resolveCoreText(it, language), NoticeTone.Error) }
        for (right in listOf(false, true)) {
            if (right && a == null) break
            val slot = if (right) "B" else "A"
            val current = if (right) b else a
            EkimCard {
                if (current != null) {
                    Text(current.name, style = type.titleMedium)
                    Text("$slot · " + (current.image.product ?: t("analyzer_backup")) +
                        " · ${current.image.available} B", style = type.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ load(right, null) }, enabled = enabled, modifier = Modifier.weight(1f)) {
                        Text(t("analyzer_open", slot))
                    }
                    if (current != null) TextButton({
                        if (right) second = null else { first = b; second = null }
                        showB = false
                        error = null
                    }, enabled = !loading, modifier = Modifier.weight(1f)) { Text(t("analyzer_clear", slot)) }
                }
                if (saved.isNotEmpty()) Choice(t("tab_downloads"), t("analyzer_saved", slot),
                    saved.mapIndexed { index, it -> index.toString() to "${title(it, language)} · ${it.version} · ${it.sha256.take(8)}" },
                    { id -> load(right, saved[id.toInt()]) }, enabled = enabled)
                if (backups.isNotEmpty()) Choice(t("tools_saved_backups"), t("analyzer_backup") + " · $slot",
                    backups, { id -> load(right, null, id) }, enabled = enabled)
            }
        }
        if (a == null) return@SettingsPage
        if (b != null) {
            val diff = difference
            if (diff == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else EkimCard {
                Text(t("analyzer_bytes", diff.different, diff.compared), style = type.titleMedium)
                Text(t("analyzer_sectors", diff.changed.size))
                if (diff.onlyLeft + diff.onlyRight > 0) Text(t("analyzer_exclusive", diff.onlyLeft, diff.onlyRight))
                Text(t(when (diff.layoutChanged) {
                    true -> "analyzer_layout_diff"
                    false -> "analyzer_layout_same"
                    null -> "analyzer_layout_unknown"
                }))
                if (diff.affected.isNotEmpty()) StatusNotice(t("analyzer_affected",
                    if (b.image.product == null) "A" else "B", if (b.image.product == null) "B" else "A",
                    diff.affected.map { t(it.name) }.distinct().joinToString()), NoticeTone.Warning)
                Text(t("analyzer_scope"), style = type.bodySmall)
                TextButton({ first = b; second = a; showB = !showB }, enabled = !loading) { Text(t("analyzer_swap")) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (right in listOf(false, true)) FilterChip(showB == right, { showB = right },
                    { Text(t("analyzer_map", if (right) "B" else "A")) })
            }
        }
        val selected = if (showB && b != null) b else a
        val image = selected.image
        val layout = image.layout
        EkimCard {
            Text(selected.name, style = type.titleMedium)
            fun health(ok: Boolean) = t(if (ok) "tools_valid" else "tools_unknown_bad")
            Text(t("tools_health", health(layout.appValid), health(layout.bootValid)), style = type.bodyMedium)
            layout.bootloader?.let { Text(it, style = type.bodySmall) }
            if (!layout.layoutValid) StatusNotice(t("tools_layout_unknown"), NoticeTone.Warning)
            if (image.omittedResources > 0) StatusNotice(t("analyzer_skipped", image.omittedResources), NoticeTone.Warning)
            Text(t("analyzer_ranges"), style = type.labelLarge)
            SelectionContainer {
                Text(image.ranges.joinToString("\n") { "${FlashLayout.hex(it.first.toLong())}–${FlashLayout.hex(it.last.toLong())}" },
                    style = type.bodySmall, fontFamily = FontFamily.Monospace)
            }
            SectorMap(image.sha256, layout, difference?.changed.orEmpty(), language, image, difference)
            SelectionContainer { Text("SHA-256 · " + image.sha256, style = type.bodySmall, fontFamily = FontFamily.Monospace) }
        }
    }
}
