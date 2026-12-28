package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private class DiscoveryPage(val title: String, val results: DiscoveryResults)

@Composable
internal fun FirmwareDiscoveryScreen(state: AppSnapshot, language: String, backend: AppBackend, back: () -> Unit) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var query by remember { mutableStateOf("") }
    var page by remember { mutableStateOf<DiscoveryPage?>(null) }
    var parent by remember { mutableStateOf<DiscoveryPage?>(null) }
    var problem by remember { mutableStateOf<AppText?>(null) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<String?>(null) }
    val enabled = !loading && !state.busy && !state.flashing
    val online = enabled && !state.offline
    fun runLookup(block: suspend (FirmwareDiscovery) -> Unit) {
        if (loading || !enabled) return
        loading = true
        problem = null
        scope.launch {
            val context = coroutineContext
            val client = FirmwareDiscovery { url, limit ->
                context.ensureActive()
                check(!backend.state.value.offline) { failed(msg("offline_enabled")) }
                backend.discoveryGet(url, limit)
            }
            try {
                block(client)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                problem = (failure as? LocalizedFailure)?.text ?: msg("fd_failed")
                list.scrollToItem(0)
            } finally { loading = false }
        }
    }
    fun search(link: DiscoveryLink? = null) {
        val address = link?.url ?: query.trim()
        runLookup { client ->
            val results = withContext(Dispatchers.Default) { client.search(address, link?.digest) }
            parent = if (link == null) null else page
            page = DiscoveryPage(address, results)
            saving = null
            list.scrollToItem(0)
        }
    }
    fun close() {
        val previous = parent
        if (previous == null || loading) back() else {
            page = previous
            parent = null
            problem = null
            saving = null
            scope.launch { list.scrollToItem(0) }
        }
    }
    SettingsPage("Firmware Discovery", t(if (parent != null) "fd_results" else "back"), ::close,
        scroll = null, busy = loading || state.busy) {
        val current = page
        LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (parent == null) item {
                EkimCard {
                    Text(t("fd_intro"), style = MaterialTheme.typography.bodyMedium)
                    if (state.firmwareImportAvailable) OutlinedButton({
                        runLookup { client ->
                            val input = backend.discoveryFile() ?: return@runLookup
                            val result = withContext(Dispatchers.Default) { client.html(input.data) }
                            page = DiscoveryPage(input.name, result)
                            saving = null
                            list.scrollToItem(0)
                        }
                    }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(t("fd_open")) }
                    if (state.offline) Text(t("offline_enabled")) else {
                        OutlinedTextField(query, { query = it.take(4096) }, Modifier.fillMaxWidth(),
                            label = { Text(t("fd_address")) }, placeholder = { Text("m-vave/fm1_open") },
                            singleLine = true, enabled = enabled)
                        PrimaryAction(t("fd_search"), online && query.isNotBlank()) { search() }
                    }
                }
            }
            problem?.let { error -> item { StatusNotice(resolveCoreText(error, language), NoticeTone.Error) } }
            if (current == null) return@LazyColumn
            val results = current.results
            item {
                SelectionContainer { Text(current.title, style = MaterialTheme.typography.bodySmall) }
                if (results.partial) StatusNotice(t("fd_partial"), NoticeTone.Warning)
                if (results.files.isEmpty() && results.links.isEmpty()) Text(t("fd_empty"))
            }
            if (results.files.isNotEmpty()) item {
                Text(t("fd_packages", results.files.size), style = MaterialTheme.typography.titleLarge)
                Text(t("fd_notice"), style = MaterialTheme.typography.bodyMedium)
            }
            items(results.files, key = { it.hash }) { file ->
                val saved = state.downloads.any { it.entry.sha256 == file.hash }
                var build by remember(file) { mutableStateOf<FirmwareBuild?>(null) }
                var checked by remember(file) { mutableStateOf(false) }
                EkimCard {
                    Text(file.product, style = MaterialTheme.typography.titleLarge)
                    Text(listOfNotNull("${file.size} B", file.writer?.let { t(it.label) }).joinToString(" · "))
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("SHA-256 ${file.hash}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                            file.buildId?.let { Text("${t("fd_build")} · $it", style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    if (file.repository != null) {
                        HorizontalDivider()
                        Text("GitHub · ${file.repository}", style = MaterialTheme.typography.titleMedium)
                        if (!checked) {
                            Text(t("fd_unverified"), style = MaterialTheme.typography.bodySmall)
                            OutlinedButton({
                                runLookup { client ->
                                    build = withContext(Dispatchers.Default) { client.build(file) }
                                    checked = true
                                }
                            }, enabled = online) { Text(t("fd_lookup")) }
                        } else {
                            val record = build
                            if (record == null) Text(t("fd_missing")) else {
                                Text(t("fd_record"), style = MaterialTheme.typography.bodySmall)
                                SelectionContainer {
                                    Text(listOf(record.ref, record.commit, record.workflow).filter(String::isNotBlank).joinToString("\n"),
                                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    if (saved) StatusNotice(t("fd_saved"), NoticeTone.Success)
                    else {
                        if (saving == file.hash) Text(resolveCoreText(state.status, language))
                        PrimaryAction(t("fd_save"), enabled) {
                            val live = backend.state.value
                            if (!live.busy && !live.flashing && live.downloads.none { it.entry.sha256 == file.hash }) {
                                saving = file.hash
                                backend.perform(AppAction(AppActionKind.IMPORT_FIRMWARE, discovered = file, build = build))
                            }
                        }
                    }
                }
            }
            if (results.links.isNotEmpty()) item {
                Text(t("fd_links", results.links.size), style = MaterialTheme.typography.titleLarge)
            }
            items(results.links, key = { it.url }) { link ->
                EkimCard {
                    Text(link.label, style = MaterialTheme.typography.titleMedium)
                    SelectionContainer { Text(link.url, style = MaterialTheme.typography.bodySmall) }
                    FilledTonalButton({ search(link) }, enabled = online) { Text(t("fd_preview")) }
                }
            }
        }
    }
}
