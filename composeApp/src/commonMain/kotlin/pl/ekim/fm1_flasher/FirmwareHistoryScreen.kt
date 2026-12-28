package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.*

@Composable
internal fun FirmwareHistoryScreen(
    state: AppSnapshot, language: String, backend: AppBackend, initialId: String,
    back: () -> Unit, analyze: (CatalogEntry) -> Unit, review: (String, CatalogEntry) -> Unit,
) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val scope = rememberCoroutineScope()
    var deviceId by remember { mutableStateOf(initialId) }
    var removing by remember { mutableStateOf<CatalogEntry?>(null) }
    var picking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<AppText?>(null) }
    val enabled = !state.busy && !picking && !state.flashing
    val jobs = state.jobs.asReversed().filter { it.outcome != JobOutcome.QUEUED && it.outcome != JobOutcome.RUNNING }
    val devices = (state.fleet.map { it.id to it.displayAlias } + jobs.map { it.deviceId to it.alias }).distinctBy { it.first }
    val active = state.downloads.associateBy { RecoveryFile(it.entry) }
    val archive = state.revisions.associateBy { RecoveryFile(it.entry) }
    val rows = active.map { (id, saved) -> FirmwareRevision(saved, archive[id]?.pinned == true, true) } +
        state.revisions.filter { RecoveryFile(it.entry) !in active }
    val size = state.revisions.filter { it.available }.distinctBy { it.entry.sha256 }.sumOf { it.saved.bytes }

    fun findFile(hash: String) {
        picking = true
        error = null
        scope.launch {
            try {
                val file = backend.analysisFile(null) ?: return@launch
                val match = withContext(Dispatchers.Default) { matchingFirmware(file, hash) }
                backend.perform(AppAction(AppActionKind.IMPORT_FIRMWARE, discovered = match))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.appMessage("local_file_invalid")
            } finally { picking = false }
        }
    }

    @Composable fun actions(entry: CatalogEntry, id: String?) {
        val device = state.fleet.singleOrNull { it.id == id && it.endpoint != null && it.identity != null }
        val blocked = state.installBlock(entry)
        if (blocked != null) StatusNotice(resolveCoreText(blocked, language), NoticeTone.Warning)
        if (id != null && device == null) Text(t("ra_identify"), style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton({ analyze(entry) }, enabled = enabled) { Text(t("fh_compare")) }
            if (id != null && FirmwareIdentity.fromProduct(entry.product)?.instrumentModel == InstrumentModel.FM1) {
                FilledTonalButton({ review(id, entry) }, enabled = enabled && device != null && blocked == null) {
                    Text(t("fh_review"))
                }
            }
        }
    }

    SettingsPage(t("fh_title"), t("back"), back, scroll = null, busy = state.busy || picking,
        status = resolveCoreText(state.status, language)) {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { StatusNotice(t("fh_warning"), NoticeTone.Warning) }
            error?.let { item { StatusNotice(resolveCoreText(it, language), NoticeTone.Error) } }
            if (devices.isNotEmpty()) item { Choice(t("fleet_history"),
                devices.firstOrNull { it.first == deviceId }?.second ?: t("fh_all"),
                listOf("" to t("fh_all")) + devices, { deviceId = it }, enabled = enabled) }
            items(jobs.filter { deviceId.isEmpty() || it.deviceId == deviceId }, key = { "job-${it.id}" }) { job ->
                val saved = rows.firstOrNull { it.available && it.entry.key == job.packageKey && it.entry.sha256 == job.hash }
                    ?: rows.singleOrNull { it.available && it.entry.sha256 == job.hash && it.entry.sourceId == CatalogSource.LOCAL }
                val original = saved?.entry?.takeIf { it.key == job.packageKey }
                val withdrawn = state.catalog?.let { catalog ->
                    if (original != null) catalog.localPackageWithdrawn(original) else job.packageKey in catalog.removedKeys
                } == true
                EkimCard {
                    Text("${job.alias} · ${job.title} ${job.version}", style = MaterialTheme.typography.titleMedium)
                    Text("${formatCatalogTime(job.updatedAt)} · " + t(when (job.outcome) {
                        JobOutcome.CONFIRMED -> "fleet_confirmed"
                        JobOutcome.UNCONFIRMED -> "fleet_unconfirmed"
                        else -> "fleet_cancelled"
                    }))
                    Text("${job.expected} → ${saved?.entry?.product ?: job.version}", style = MaterialTheme.typography.bodySmall)
                    SelectionContainer { Text(job.hash, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                    if (state.catalog?.blockedKeys?.contains(job.packageKey) == true) StatusNotice(t("fw_blocked"), NoticeTone.Warning)
                    else if (withdrawn) Text(t("firmware_removed"))
                    else if (saved != null) actions(saved.entry, job.deviceId)
                    else TextButton({ findFile(job.hash) }, enabled = enabled) { Text(t("fh_missing")) }
                }
            }
            item { Text("${t("fh_archive")} · ${size / 1024} KiB", style = MaterialTheme.typography.titleLarge) }
            item { Text(t("fh_help"), style = MaterialTheme.typography.bodySmall) }
            if (size > 128L * 1024 * 1024) item { StatusNotice(t("fh_space"), NoticeTone.Warning) }
            if (rows.isEmpty()) item { Text(t("fh_empty")) }
            items(rows.sortedByDescending { it.saved.downloadedAt }, key = { "${it.entry.key}:${it.entry.sha256}" }) { revision ->
                val entry = revision.entry
                val current = RecoveryFile(entry) in active
                val editable = enabled && !FleetPolicy.pinned(state.jobs, entry.key)
                EkimCard {
                    Text("${if (revision.pinned) "★ " else ""}${title(entry, language)} · ${entry.version}",
                        style = MaterialTheme.typography.titleMedium)
                    Text("${t(if (current) "fh_current" else "fh_archive")} · ${formatCatalogTime(revision.saved.downloadedAt)}")
                    Text("${entry.product} · ${revision.saved.bytes} B · ${entry.sourceId}", style = MaterialTheme.typography.bodySmall)
                    revision.saved.origin?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (entry.repo.isNotBlank()) Text(listOfNotNull(entry.repo, entry.tag).joinToString(" · "))
                    SelectionContainer { Text(entry.sha256, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                    if (revision.available) actions(entry, deviceId.takeIf { it.isNotEmpty() })
                    else TextButton({ findFile(entry.sha256) }, enabled = enabled) { Text(t("fh_missing")) }
                    Row {
                        TextButton({ backend.editRevision(entry, if (revision.pinned) RevisionEdit.UNPIN else RevisionEdit.PIN) },
                            enabled = editable && (revision.available || revision.pinned)) {
                            Text(t(if (revision.pinned) "fh_unpin" else "fh_pin"))
                        }
                        if (!current && !revision.pinned && state.instrumentSets.none { RecoveryFile(entry).matches(it.entry) }) TextButton({ removing = entry }, enabled = editable) {
                            Text(t("remove_package"))
                        }
                    }
                }
            }
        }
    }
    removing?.let { entry ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text(t("fh_delete")) },
            text = { Text("${entry.name} ${entry.version}\n${entry.sha256}") },
            confirmButton = { TextButton({
                removing = null
                backend.editRevision(entry, RevisionEdit.DELETE)
            }, enabled = enabled && !FleetPolicy.pinned(state.jobs, entry.key)) { Text(t("remove_package")) } },
            dismissButton = { TextButton({ removing = null }) { Text(t("cancel")) } })
    }
}
