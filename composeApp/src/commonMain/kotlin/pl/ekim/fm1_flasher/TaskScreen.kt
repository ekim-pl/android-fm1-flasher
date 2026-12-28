package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@Composable internal fun TaskScreen(state: AppSnapshot, language: String, backend: AppBackend, devices: () -> Unit,
    assist: (String, CatalogEntry?) -> Unit) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val queued = state.jobs.filter { it.outcome == JobOutcome.QUEUED }
    val installLabel = if (queued.size == 1) t("fleet_install_one") else t("fleet_install_count", queued.size)
    val token = FleetPolicy.token(queued)
    val smkConfirmation = FleetPolicy.needsSmkConfirmation(queued)
    val recovery = queued.singleOrNull()?.recovery
    val requiresConfirmation = state.isIos || smkConfirmation || recovery != null
    fun valid(snapshot: AppSnapshot) = queued.isNotEmpty() &&
        queued == snapshot.jobs.filter { it.outcome == JobOutcome.QUEUED } &&
        queued.all { job ->
            FleetPolicy.ready(job, snapshot.fleet.singleOrNull { it.id == job.deviceId }) &&
                snapshot.revisionPackages().any { it.entry.key == job.packageKey && it.entry.sha256 == job.hash } &&
                (job.recovery == null || recovery != null && listOfNotNull(recovery.first, recovery.next).all { file ->
                    snapshot.recoveryPackages().any(file::matches)
                })
        }
    val soundOptions = if (state.isIos || recovery != null) emptyList() else queued.mapNotNull { job ->
        val bank = FirmwareSounds.forFirmware(job.hash) ?: return@mapNotNull null
        val saved = state.revisionPackages().singleOrNull { it.entry.key == job.packageKey && it.entry.sha256 == job.hash }
        if (saved?.soundsAvailable == true) job to bank else null
    }
    var soundJobs by remember(soundOptions) { mutableStateOf(emptySet<Pair<String, SoundOption>>()) }
    val ready = valid(state)
    val enabled = ready && !state.busy && !state.flashing && !state.queueRunning
    // The transport token contains IDs only. Bind the dialog to the full pending jobs as well.
    var confirmation by remember(queued, enabled) { mutableStateOf(false) }
    fun start() {
        val latest = backend.state.value
        if (!enabled || latest.busy || latest.flashing || latest.queueRunning || !valid(latest)) return
        if (requiresConfirmation && !confirmation) return
        confirmation = false
        backend.perform(AppAction(AppActionKind.QUEUE_START, token, confirmedHash = if (requiresConfirmation) token else "",
            soundJobs = soundJobs))
    }
    if (confirmation && recovery != null && enabled) AlertDialog(
        onDismissRequest = { confirmation = false },
        title = { Text("Recovery Assistant") },
        text = {
            val job = queued.single()
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val portId = "${job.endpoint.id}:${job.endpoint.generation}"
                val port = if (state.isIos) state.ports.singleOrNull { it.id == portId }?.label ?: portId else job.endpoint.usbPath
                Text("${job.alias} · $port")
                Text("${job.expected} · ${t(job.chip.labelKey)}")
                Text("${t("ra_now")} · ${job.title} · ${recovery.first.product}")
                Text("SHA-256 ${job.hash}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                recovery.next?.let { Text("${t("ra_later")} · ${it.product}") }
                Text(t("ra_warning"))
            }
        },
        confirmButton = { TextButton(::start) { Text(t("ra_confirm")) } },
        dismissButton = { TextButton({ confirmation = false }) { Text(t("cancel")) } },
    ) else if (confirmation && state.isIos && enabled) AlertDialog(
        onDismissRequest = { confirmation = false },
        title = { Text(t("flash_confirm_title")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                queued.forEach { job ->
                    val portId = "${job.endpoint.id}:${job.endpoint.generation}"
                    val label = state.ports.singleOrNull { it.id == portId }?.label ?: portId
                    val entry = state.revisionPackages().first { it.entry.key == job.packageKey && it.entry.sha256 == job.hash }.entry
                    Text(t("ios_flash_confirmation", "${job.alias} · $label", job.expected, job.title, job.version,
                        entry.product, t(job.chip.labelKey), job.hash))
                }
            }
        },
        confirmButton = { TextButton(::start) { Text(installLabel) } },
        dismissButton = { TextButton({ confirmation = false }) { Text(t("cancel")) } },
    ) else if (confirmation && smkConfirmation && enabled) AlertDialog(
        onDismissRequest = { confirmation = false },
        title = { Text(t("smk_confirm_backup")) },
        text = { Text(t("smk_confirm_devices"), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(::start) { Text(t("smk_confirm_install")) } },
        dismissButton = { TextButton({ confirmation = false }) { Text(t("cancel")) } },
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text(t("fleet_tasks"), style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(6.dp))
            Text(t("fleet_sequential"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.awaitingPort) item {
            OutlinedCard(Modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(t("fleet_pair_return"), style = MaterialTheme.typography.titleMedium)
                    Text(t("fleet_return_help"))
                    state.candidates.singleOrNull()?.let { candidate ->
                        Text(candidate.label, style = MaterialTheme.typography.bodySmall)
                        Button({ backend.perform(AppAction(AppActionKind.RECONNECT, candidate.id)) }) { Text(t("fleet_confirm_return")) }
                    } ?: Text(t(if (state.candidates.size > 1) "ekim_ambiguous" else "fleet_waiting"))
                }
            }
        }
        if (state.jobs.isEmpty()) item {
            Text(t("fleet_empty_tasks"))
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(devices) { Text(t("fleet_devices")) }
        }
        items(state.jobs.filter { it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) }, key = { it.id }) { job -> JobCard(job, state, backend, language, !state.queueRunning) { backend.perform(AppAction(AppActionKind.QUEUE_REMOVE, job.id)) } }
        if (queued.isNotEmpty() || state.queueRunning) item {
            EkimCard {
                Text(t("fleet_review"), style = MaterialTheme.typography.titleLarge)
                Text(t(if (recovery?.next != null) "ra_bridge" else "fleet_review_help"), style = MaterialTheme.typography.bodyMedium)
                if (!state.queueRunning) for ((job, bank) in soundOptions) {
                    if (bank == FirmwareSounds.INFEKT) {
                        StatusNotice(t("infekt_backup"), NoticeTone.Warning)
                    }
                    for (option in bank.options) {
                        val choice = job.id to option
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = choice in soundJobs, enabled = enabled, onCheckedChange = { checked ->
                                soundJobs = if (checked) soundJobs + choice else soundJobs - choice
                            })
                            Text("${job.alias} · ${t(option.key)}", modifier = Modifier.weight(1f))
                        }
                    }
                }
                if (smkConfirmation) {
                    StatusNotice(t("smk_migration_backup"), NoticeTone.Warning)
                }
                if (!ready && !state.queueRunning) Text(t("fleet_plan_changed"), color = MaterialTheme.colorScheme.error)
                if (state.queueRunning) {
                    OutlinedButton({ backend.perform(AppAction(AppActionKind.QUEUE_STOP)) }, enabled = !state.queueStopping) { Text(t(if (state.queueStopping) "fleet_stopping" else "fleet_stop")) }
                    Text(t("fleet_stop_help"), style = MaterialTheme.typography.bodySmall)
                } else PrimaryAction(installLabel, enabled) {
                    if (requiresConfirmation) confirmation = true else start()
                }
            }
        }
        val history = state.jobs.filter { it.outcome !in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) }.asReversed()
        if (history.isNotEmpty()) item { Text(t("fleet_history"), style = MaterialTheme.typography.titleLarge) }
        items(history, key = { it.id }) { job ->
            JobCard(job, state, backend, language, false) {}
            if (job.expected.reportedModel == InstrumentModel.FM1 && state.jobs.lastOrNull { it.deviceId == job.deviceId } == job) {
                val device = state.fleet.singleOrNull { it.id == job.deviceId && it.endpoint != null }
                val next = device?.let { RecoveryAssistant.followUp(it, job, state.recoveryPackages()) }
                if (next != null || job.outcome == JobOutcome.UNCONFIRMED) {
                    FilledTonalButton({
                        if (device?.identity == null) devices() else assist(job.deviceId, next)
                    }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (next != null) t("ra_continue") else "Recovery Assistant")
                    }
                }
            }
        }
    }
}

@Composable private fun JobCard(job: FlashJob, state: AppSnapshot, backend: AppBackend, language: String, editable: Boolean, remove: () -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    var details by rememberSaveable(job.id) { mutableStateOf(false) }
    val entry = state.revisionPackages().firstOrNull { it.entry.key == job.packageKey && it.entry.sha256 == job.hash }?.entry
        ?: state.catalog?.entries?.firstOrNull { it.key == job.packageKey && it.sha256 == job.hash }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    EkimCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (entry == null) BrandMark(54)
            else Cover(entry, state.offline, backend, state.catalog?.source(entry), compact = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${job.title} · ${job.version}", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DeviceDot(job.color)
                    Text(job.alias, style = MaterialTheme.typography.bodyMedium)
                }
                if (job.updatedAt > 0) Text(formatCatalogTime(job.updatedAt), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        if (job.forceUnknown) StatusNotice(t("force_unknown"), NoticeTone.Warning)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        val label = when (job.outcome) {
            JobOutcome.QUEUED -> "fleet_queued"
            JobOutcome.CONFIRMED -> "fleet_confirmed"
            JobOutcome.UNCONFIRMED -> "fleet_unconfirmed"
            JobOutcome.CANCELLED -> "fleet_cancelled"
            JobOutcome.RUNNING -> when(job.phase) { "flash_stage_verify" -> "fleet_verifying"; "flash_stage_write", "flash_progress" -> "fleet_writing"; else -> "fleet_working" }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when (job.outcome) {
                    JobOutcome.UNCONFIRMED -> StatusNotice(t(label), NoticeTone.Warning)
                    JobOutcome.CONFIRMED -> StatusNotice(t(label), NoticeTone.Success)
                    else -> Text(t(label), color = LocalEkim.current.cyan)
                }
                if (!details) Text("SHA-256 ${job.hash.take(16)}…", fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall, color = muted)
            }
            EkimIconButton(if (details) EkimIcon.Close else EkimIcon.Info, t(if (details) "close" else "fleet_details")) {
                details = !details
            }
            if (editable && job.outcome == JobOutcome.QUEUED) EkimIconButton(EkimIcon.Delete, t("fleet_remove_job"), onClick = remove)
        }
        if (job.outcome == JobOutcome.RUNNING && job.phase == "firmware_sounds_sending") Text(t(job.phase))
        if (job.outcome == JobOutcome.CONFIRMED && SoundTransferResult.entries.any { it.key == job.phase }) {
            StatusNotice(t(job.phase), if (job.phase == SoundTransferResult.FAILED.key) NoticeTone.Warning else NoticeTone.Info)
        }
        if (job.outcome == JobOutcome.UNCONFIRMED && job.phase !in listOf("fleet_unconfirmed", "flash_completed", "flash_progress")) Text(t(job.phase), style = MaterialTheme.typography.bodySmall)
        if (details) {
            Text("SHA-256 ${job.hash}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            Text(t(job.chip.labelKey), style = MaterialTheme.typography.bodySmall)
            job.events.forEach { event ->
                val phase = when (event.phase) { "flash_progress", "flash_stage_write" -> "fleet_writing"; "flash_completed" -> if (job.outcome == JobOutcome.CONFIRMED) "fleet_confirmed" else "ekim_transferred"; else -> event.phase }
                Text("${formatCatalogTime(event.time)} · ${t(phase)}", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (job.outcome == JobOutcome.RUNNING) {
            if (job.progress < 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                LinearProgressIndicator(progress = { job.progress.coerceIn(0, 100) / 100f }, modifier = Modifier.fillMaxWidth())
                Text(if (job.progress >= 100) t("ekim_transferred") else "${job.progress}%",
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
