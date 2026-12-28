package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign

internal fun AppSnapshot.installBlock(entry: CatalogEntry): AppText? = when {
    entry.blocked || catalog?.blockedKeys?.contains(entry.key) == true -> msg("fw_blocked")
    catalog?.localPackageWithdrawn(entry) == true -> msg("firmware_removed")
    catalog?.conflicting(entry) == true -> msg("source_conflict")
    else -> null
}

// Screen-local snapshot. Never restore an approval from saved instance state.
internal data class ReviewTarget(
    val entry: CatalogEntry,
    val identity: FirmwareIdentity,
    val chip: FlashChip,
    val device: FleetDevice? = null,
    val port: AppPort? = null,
    val force: Boolean = false
) {
    val label get() = device?.displayAlias ?: requireNotNull(port).label

    fun current(state: AppSnapshot): Boolean {
        if (state.isIos && (force || chip == FlashChip.UNKNOWN || identity.instrumentModel != InstrumentModel.FM1)) return false
        if (state.busy || state.flashing || !identity.supportsFirmwareInstall) return false
        if (state.downloads.none { it.entry.key == entry.key && it.entry.sha256 == entry.sha256 }) return false
        if (state.installBlock(entry) != null) return false
        if (InstallPolicy.block(identity, entry, chip, device?.serial, force) != null) return false
        if (device != null) return state.fleetAvailable && device.endpoint != null && device in state.fleet &&
            state.jobs.none { it.deviceId == device.id && it.outcome in listOf(JobOutcome.RUNNING, JobOutcome.QUEUED) }
        return !state.fleetAvailable && port != null && state.target == port && port in state.ports &&
            state.identity == identity && state.chip == chip && state.ready == entry
    }

    fun action() = if (device != null) AppAction(AppActionKind.QUEUE_ADD, device.id, entry.key,
        forceUnknown = force, confirmedHash = if (force) entry.sha256 else "")
    else AppAction(AppActionKind.FLASH, requireNotNull(port).id, entry.sha256, forceUnknown = force)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun InstallReview(target: ReviewTarget, state: AppSnapshot, backend: AppBackend, language: String,
    back: () -> Unit, submit: () -> Unit) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val type = MaterialTheme.typography
    val palette = LocalEkim.current
    val entry = target.entry
    var details by remember(target) { mutableStateOf(false) }
    var confirm by remember(target) { mutableStateOf(false) }
    BackHandler(onBack = back)
    if (!target.current(state)) {
        LaunchedEffect(target) { back() }
        return
    }
    val fm1 = target.identity.instrumentModel == InstrumentModel.FM1
    var analysis by remember(target) { mutableStateOf<SmartFlash?>(null) }
    var problem by remember(target) { mutableStateOf<AppText?>(null) }
    if (fm1) LaunchedEffect(target) {
        try {
            analysis = backend.inspectMidi(entry)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            problem = failure.appMessage("local_file_invalid")
        }
    }
    val block = problem ?: analysis?.block
    val ready = !fm1 || (analysis != null && block == null)
    if (confirm && ready) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(t("flash_confirm_title")) },
        text = {
            Text(t("flash_confirmation", target.label, target.identity, title(entry, language), entry.version, entry.product),
                Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = { TextButton({ if (confirm) { confirm = false; submit() } }) { Text(t("install_this_device")) } },
        dismissButton = { TextButton({ confirm = false }) { Text(t("cancel")) } }
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically) {
            listOf("ekim_device", "ekim_package", "ekim_summary").forEachIndexed { index, key ->
                if (index > 0) HorizontalDivider(Modifier.weight(.35f).padding(horizontal = 3.dp))
                Row(Modifier.weight(if (index == 2) 1.55f else 1.2f), verticalAlignment = Alignment.CenterVertically) {
                    if (index < 2) EkimGlyph(EkimIcon.Confirm, palette.cyan, 17)
                    else Surface(shape = androidx.compose.foundation.shape.CircleShape, color = palette.lime) {
                        Text("3", Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            color = Color(0xFF19210F), style = type.labelMedium)
                    }
                    Text(t(key), Modifier.padding(start = 4.dp), style = type.labelMedium)
                }
            }
        }
        Text(t("ekim_review"), style = type.headlineMedium)
        DeviceSummaryCard(target.label, t("ekim_connected"), t("ekim_midi"),
            target.identity.instrumentModel == InstrumentModel.FM1, connected = true)
        EkimCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Cover(entry, state.offline, backend, state.catalog?.source(entry), compact = true)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(t("ekim_selected").uppercase(), color = palette.cyan, style = type.labelSmall)
                    Text(title(entry, language), style = type.titleSmall)
                    Text(listOf(entry.version, entry.author, t("ekim_saved")).filter { it.isNotBlank() }.joinToString(" · "),
                        style = type.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(t("ekim_checks"), Modifier.padding(top = 6.dp), style = type.titleMedium)
        ReviewCheck(t("ekim_local"), entry.version, EkimIcon.Info)
        if (target.force) StatusNotice(t("force_unknown_warning"), NoticeTone.Warning)
        else if (!fm1) ReviewCheck(t("ekim_compatible"), t("ekim_match"), EkimIcon.Check)
        if (fm1) EkimCard {
            Text("Smart Flash", style = type.titleMedium)
            val plan = analysis
            if (plan != null) {
                Text(t(plan.writer.label) + " · flash.bin " + FlashLayout.hex(plan.flashBytes.toLong(), 5),
                    style = type.bodyMedium)
                Text(t("smart_checked", entry.product, t(target.chip.labelKey)), style = type.bodySmall)
            }
            when {
                block != null -> StatusNotice(resolveCoreText(block, language), NoticeTone.Error)
                plan == null -> Text(t("checking_local_package"))
                plan.writer == MidiWriter.UNKNOWN -> StatusNotice(t("smart_unverified"), NoticeTone.Warning)
                target.identity.isFm1Open -> Text(t("smart_open_route"), style = type.bodyMedium)
                !target.force -> Text(t("smart_midi"), style = type.bodyMedium)
            }
            if (ready && plan?.overlapsV15Data(target.identity) == true) {
                StatusNotice(t("smart_layout"), NoticeTone.Warning)
            }
        }
        if (ready) StatusNotice(t("ekim_warning"), NoticeTone.Warning)
        TextButton({ details = !details }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(2.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
            EkimGlyph(EkimIcon.Info, sizeDp = 17)
            Text(t("ekim_technical"), Modifier.weight(1f).padding(start = 8.dp), textAlign = TextAlign.Start, style = type.bodyMedium)
            EkimGlyph(EkimIcon.Right)
        }
        if (details) EkimCard {
            SourceBadge(entry, state)
            Text(target.identity.toString() + " · " + t(target.chip.labelKey))
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text("SHA-256 " + entry.sha256, style = type.bodySmall, fontFamily = FontFamily.Monospace)
            }
            if (state.logs.isNotEmpty()) Text(resolveCoreText(AppText.Joined(state.logs, "\n"), language), style = type.bodySmall)
        }
        PrimaryAction(t(if (target.device != null) "fleet_add" else "ekim_continue"), ready) {
            if (target.device != null) submit() else confirm = true
        }
    }
}

@Composable
private fun ReviewCheck(title: String, description: String, icon: EkimIcon) {
    val palette = LocalEkim.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = androidx.compose.foundation.shape.CircleShape, color = palette.mint) {
            Box(Modifier.padding(7.dp)) { EkimGlyph(icon, palette.green, 18) }
        }
        Column {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
