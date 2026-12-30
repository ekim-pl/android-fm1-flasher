package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupManagerScreen(
    state: AppSnapshot, language: String, backend: AppBackend, back: () -> Unit,
    analyze: (String) -> Unit, tools: (String) -> Unit, banks: () -> Unit, midi: () -> Unit,
) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val scope = rememberCoroutineScope()
    var copies by remember { mutableStateOf(emptyList<BackupItem>()) }
    var external by remember { mutableStateOf<BackupItem?>(null) }
    var preview by remember { mutableStateOf<BackupItem?>(null) }
    var checked by remember { mutableStateOf(0L) }
    var refresh by remember { mutableStateOf(0) }
    var scanning by remember { mutableStateOf(true) }
    var picking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var filters by rememberSaveable { mutableStateOf(false) }
    var defaultApplied by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf("") }
    var health by rememberSaveable { mutableStateOf("") }
    var instrument by rememberSaveable { mutableStateOf("") }
    var recent by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val info = state.diagnostics
    val enabled = !scanning && !picking && !state.busy && !state.flashing

    LaunchedEffect(refresh, state.busy, state.flashing, state.backups, state.sounds, state.banks?.local) {
        scanning = true
        preview = null
        if (state.busy || state.flashing) return@LaunchedEffect
        error = false
        try {
            copies = backend.backupInventory()
            checked = epochMillis()
            if (!defaultApplied) {
                defaultApplied = true
                info?.uid?.takeIf { id -> copies.any { it.uid == id } }?.let { instrument = it }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            copies = emptyList()
            error = true
        } finally { scanning = false }
    }

    fun inspect() {
        picking = true
        scope.launch {
            try {
                val file = backend.analysisFile(null) ?: return@launch
                external = withContext(Dispatchers.Default) { inspectBackup(file) }
                error = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                external = null
                error = true
            } finally { picking = false }
        }
    }

    val duplicates = remember(copies) {
        copies.filter { it.valid && it.hash.isNotEmpty() }.groupingBy { it.kind to it.hash }.eachCount()
    }
    val selected = remember(copies, kind, health, instrument, recent, checked, query, language) {
        copies.filter { row ->
            (kind.isEmpty() || row.kind.name == kind) && (health.isEmpty() || row.health.name == health) &&
                (instrument.isEmpty() || (row.uid ?: "?") == instrument) &&
                (recent.isEmpty() || row.created in (checked - recent.toLong() * 86400000L)..checked) &&
                (query.isBlank() || listOf(row.title, row.source, row.hash,
                    if (row.created > 0) formatCatalogTime(row.created) else "").any { it.contains(query.trim(), true) })
        }
    }

    @Composable fun card(row: BackupItem) {
        var details by remember(row) { mutableStateOf(row.external || !row.valid) }
        val recovery = row.kind in listOf(BackupKind.FULL, BackupKind.DATA)
        val available = when (row.kind) {
            BackupKind.FULL, BackupKind.DATA -> state.backups.any { it.id == row.id }
            BackupKind.DX7 -> state.banks?.local?.any { it.id == row.id && it.sha256 == row.hash } == true
            BackupKind.SOUND -> state.sounds.any { it.id == row.id }
            else -> false
        }
        EkimCard {
            Text(t(row.kind.label), style = MaterialTheme.typography.labelLarge, color = LocalEkim.current.cyan)
            Text(row.title, style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(row.source.takeIf { it.isNotBlank() }, "${row.size} B",
                row.created.takeIf { it > 0 }?.let(::formatCatalogTime)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall)
            if (row.health == BackupHealth.MATCH) Text(t(row.health.label), color = LocalEkim.current.green)
            else StatusNotice(t(row.health.label), NoticeTone.Warning)
            if (!row.external && (duplicates[row.kind to row.hash] ?: 0) > 1) Text(t("bm_duplicate"))
            if (details) {
                if (row.verified) Text(t("bm_record"))
                if (row.flashId > 0) Text("JEDEC ${FlashLayout.hex(row.flashId)}" +
                    (row.uid?.let { " · UID …${it.takeLast(6)}" } ?: ""))
                Text(t(row.evidence(info)), style = MaterialTheme.typography.bodyMedium)
                if (row.hash.isNotEmpty()) SelectionContainer {
                    Text("SHA-256 ${row.hash}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                if (row.external) Text(row.files.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ details = !details }) { Text(t("bm_details")) }
                if (row.valid && !row.external && available) {
                    OutlinedButton({ preview = row }, enabled = enabled) { Text(t("logger_export")) }
                    if (row.kind == BackupKind.FULL) TextButton({ analyze(row.id) }, enabled = enabled) { Text("Flash Analyzer") }
                    if (recovery && state.usbRecovery && state.experimental) {
                        TextButton({ tools(row.id) }, enabled = enabled) { Text(t("tools_inspect")) }
                    }
                    if (!recovery && state.banks != null) TextButton(banks, enabled = enabled) { Text(t("banks_tab")) }
                }
                if (row.kind == BackupKind.OPEN && state.experimental && state.usbRecovery) {
                    TextButton(midi, enabled = enabled) { Text(t("device_midi_tools")) }
                }
            }
        }
    }

    SettingsPage(t("bm_title"), t("back"), back, scroll = null, busy = !enabled,
        status = state.operationStatus(language)) {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                EkimCard {
                    Text(t("bm_help"), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({ refresh++ }, enabled = enabled) { Text(t("bm_scan")) }
                        OutlinedButton(::inspect, enabled = enabled) { Text(t("bm_file")) }
                    }
                    if (error) StatusNotice(t("bm_invalid"), NoticeTone.Error)
                }
            }
            external?.let { file ->
                item { Text(t("bm_external"), style = MaterialTheme.typography.titleMedium) }
                item { card(file) }
            }
            item {
                val activeFilters = listOf(kind, health, instrument, recent, query).count { it.isNotBlank() }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(t("bm_local") + if (copies.isEmpty()) "" else " · ${selected.size} / ${copies.size}",
                        style = MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.CenterVertically))
                    if (copies.isNotEmpty() || filters || activeFilters > 0) {
                        FilterChip(filters, { filters = !filters }, {
                            Text(t("bm_filter") + if (activeFilters > 0) " · $activeFilters" else "")
                        })
                    }
                }
                if (selected.isNotEmpty()) {
                    val total = selected.sumOf { it.size }
                    val valid = selected.count { it.valid }
                    Text("${total / 1024} KiB · ${t("bm_match")} · $valid/${selected.size}",
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (checked > 0) Text("${t("bm_checked")} · ${formatCatalogTime(checked)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (filters) item {
                val all = "" to t("logger_all")
                val kinds = listOf(all) + BackupKind.entries.map { it.name to t(it.label) }
                val states = listOf(all) + BackupHealth.entries.map { it.name to t(it.label) }
                val devices = listOf(all, "?" to t("bm_other")) + copies.mapNotNull { it.uid }.distinct().map {
                    it to "UID …${it.takeLast(6)}"
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice(t("bm_type"), kinds.first { it.first == kind }.second, kinds, { kind = it })
                    Choice(t("bm_health"), states.first { it.first == health }.second, states, { health = it })
                    Choice(t("bm_device"), devices.firstOrNull { it.first == instrument }?.second ?: t("bm_other"),
                        devices, { instrument = it })
                    val dates = listOf(all, "1" to "24 h", "7" to t("bm_week"), "30" to t("bm_month"))
                    Choice(t("bm_date"), dates.first { it.first == recent }.second, dates, { recent = it })
                    OutlinedTextField(query, { query = it.take(128) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(t("bm_search")) })
                    TextButton({ kind = ""; health = ""; query = ""; instrument = ""; recent = "" }) { Text(t("logger_all")) }
                }
            }
            if (enabled && selected.isEmpty()) item { Text(t("bm_empty")) }
            items(selected, key = { "${it.kind}:${it.id}" }) { card(it) }
        }
    }
    preview?.let { row ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text(t("bm_preview")) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(row.title)
                Text(row.files.joinToString("\n"), fontFamily = FontFamily.Monospace)
                Text(t("bm_privacy"), style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton({
                preview = null
                when (row.kind) {
                    BackupKind.FULL, BackupKind.DATA -> backend.perform(AppAction(AppActionKind.RECOVERY_EXPORT, row.id, confirmedHash = row.hash))
                    BackupKind.SOUND -> backend.perform(AppAction(AppActionKind.SAVE_BANKS, row.id))
                    BackupKind.DX7 -> backend.bank(BankAction(BankOp.EXPORT, row.id))
                    else -> Unit
                }
            }, enabled = enabled) { Text(t("logger_export")) } },
            dismissButton = { TextButton({ preview = null }) { Text(t("cancel")) } })
    }
}
