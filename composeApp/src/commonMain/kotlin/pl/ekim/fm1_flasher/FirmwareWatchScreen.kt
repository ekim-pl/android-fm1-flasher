package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

private fun WatchScope.label(language: String) = resolveCoreText(msg("fw_" + name.lowercase()), language)

@Composable
internal fun WatchButton(entry: CatalogEntry, state: AppSnapshot, language: String, backend: AppBackend) {
    val catalog = state.catalog ?: return
    val source = catalog.source(entry)?.takeIf { it.active } ?: return
    if (entry.sourceId == CatalogSource.LOCAL) return
    fun t(key: String) = resolveCoreText(msg(key), language)
    var choosing by remember(entry.key) { mutableStateOf(false) }
    val scopes = if (entry.repo.isBlank()) listOf(WatchScope.OFFER) else WatchScope.entries
    val rules = catalog.watch.rules.map { it.rule }
    val following = rules.any { it.matches(entry) }
    OutlinedButton({ choosing = true }, enabled = !state.busy) {
        Text(t(if (following) "fw_title" else "fw_follow"))
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(t("fw_scope")) },
        text = {
            LazyColumn {
                item { Text(source.name + " · " + entry.id, style = MaterialTheme.typography.bodySmall) }
                if (entry.repo.isNotBlank()) item { Text(entry.repo) }
                items(scopes) { scope ->
                    val rule = WatchRule.from(entry, scope)
                    val watching = rule in rules
                    TextButton({
                        choosing = false
                        backend.editWatch(if (watching) WatchEdit.Stop(rule) else WatchEdit.Follow(rule, entry.key))
                    }, enabled = !state.busy) {
                        Text(t(if (watching) "fw_stop" else "fw_follow") + " · " + scope.label(language))
                    }
                }
            }
        },
        confirmButton = { TextButton({ choosing = false }) { Text(t("close")) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FirmwareWatchScreen(
    state: AppSnapshot, language: String, backend: AppBackend, back: () -> Unit, open: (String) -> Unit,
) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val catalog = state.catalog
    val watch = catalog?.watch ?: FirmwareWatch()
    val idle = !state.busy && !state.flashing
    var rules by rememberSaveable { mutableStateOf(watch.events.isEmpty()) }
    val sources = catalog?.sources.orEmpty().associateBy { it.id }
    val entries = catalog?.entries.orEmpty()
    val events = remember(watch.events) {
        watch.events.sortedByDescending { !it.read && it.change == WatchChange.BLOCKED }
    }
    SettingsPage(t("fw_title"), t("back"), back, scroll = null, busy = state.busy,
        status = resolveCoreText(state.status, language)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!rules, { rules = false }, { Text(t("fw_inbox") + " · " + watch.unread) })
            FilterChip(rules, { rules = true }, { Text(t("fw_rules") + " · " + watch.rules.size) })
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                if (state.offline) Text(t("offline_mode"))
                else if (sources.values.any { it.active && (it.provider == CatalogProviderType.PKG_URL ||
                        it.provider == CatalogProviderType.REPO_URL) }) {
                    Text(t("fw_manual"), style = MaterialTheme.typography.bodySmall)
                } else OutlinedButton({ backend.perform(AppAction(AppActionKind.REFRESH)) }, enabled = idle) {
                    Text(t("refresh_button"))
                }
            }
            if (rules) {
                item { Text(t("fw_hint"), style = MaterialTheme.typography.bodySmall) }
                if (!state.isIos) item {
                    Row {
                        Text(t("fw_notify"), Modifier.weight(1f))
                        Switch(watch.notify, { backend.editWatch(WatchEdit.Notify(it)) }, enabled = idle)
                    }
                    Text(t("fw_permission"), style = MaterialTheme.typography.bodySmall)
                }
                items(watch.rules) { watched ->
                    val rule = watched.rule
                    val source = sources[rule.source]
                    val offers = entries.filter(rule::matches)
                    EkimCard {
                        Text(if (rule.scope == WatchScope.OFFER) watched.title else rule.target,
                            style = MaterialTheme.typography.titleMedium)
                        Text((source?.name ?: rule.source) + " · " + rule.scope.label(language))
                        if (rule.scope == WatchScope.OFFER) Text(rule.target, style = MaterialTheme.typography.bodySmall)
                        Text(t("fw_success") + " · " + (source?.checkedAt?.takeIf { it > 0 }?.let(::formatCatalogTime) ?: "—"))
                        when {
                            source?.active != true -> Text(t("source_disabled"))
                            source.error != null -> StatusNotice(t("fw_failed"), NoticeTone.Warning)
                            source.excluded != CatalogExclusions() -> Text(t("fw_partial"))
                            offers.isEmpty() -> Text(t("fw_missing"))
                        }
                        if (offers.any { it.blocked }) StatusNotice(t("fw_blocked"), NoticeTone.Warning)
                        if (offers.size == 1) TextButton({ open(offers.single().key) }, enabled = idle) { Text(t("fw_open")) }
                        TextButton({ backend.editWatch(WatchEdit.Stop(rule)) }, enabled = idle) { Text(t("fw_stop")) }
                    }
                }
            } else {
                if (events.isEmpty()) item { Text(t("fw_empty")) }
                items(events, key = { it.id }) { event ->
                    val key = CatalogSource.key(event.rule.source, event.after.id)
                    EkimCard {
                        val label = t("fw_" + event.change.name.lowercase())
                        if (event.change == WatchChange.BLOCKED || event.change == WatchChange.REPLACED)
                            StatusNotice(label, NoticeTone.Warning)
                        else Text(label, color = MaterialTheme.colorScheme.primary)
                        Text((if (event.read) "" else "● ") + event.title, style = MaterialTheme.typography.titleMedium)
                        Text((sources[event.rule.source]?.name ?: event.rule.source) + " · " + event.rule.scope.label(language))
                        Text(formatCatalogTime(event.time), style = MaterialTheme.typography.bodySmall)
                        Text(listOfNotNull(event.before, event.after).joinToString(" → ") {
                            if (it.product == it.label) it.label else it.product + " · " + it.label
                        })
                        if (event.change == WatchChange.REPLACED) SelectionContainer {
                            Text("SHA-256\n${event.before?.hash}\n→ ${event.after.hash}",
                                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                        FlowRow {
                            if (!event.read) FilledTonalButton({ backend.editWatch(WatchEdit.Read(event.id)) },
                                enabled = idle) { Text(t("fw_read")) }
                            if (entries.any { it.key == key }) TextButton({ open(key) }, enabled = idle) { Text(t("fw_open")) }
                        }
                    }
                }
            }
        }
    }
}
