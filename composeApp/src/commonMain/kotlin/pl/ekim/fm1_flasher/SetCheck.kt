package pl.ekim.fm1_flasher

import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*

private data class CheckedFiles(val missing: List<String>)

private suspend fun verifyFiles(backend: AppBackend, item: InstrumentSet): CheckedFiles {
    val missing = mutableListOf<String>()
    suspend fun checkFile(label: String, load: suspend () -> Unit) {
        try { load() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { missing.add(label) }
    }
    checkFile(item.saved.entry.name) {
        val raw = checkNotNull(backend.analysisFile(item.entry)).data
        withContext(Dispatchers.Default) {
            require(raw.size.toLong() == item.saved.bytes)
            FirmwarePackage.parseRom(raw, item.entry.sha256, item.entry.product)
        }
    }
    for (bank in item.banks) checkFile(bank.name + " → " + bank.label()) {
        backend.checkBank(bank)
    }
    return CheckedFiles(missing)
}

@Composable internal fun SetCheck(item: InstrumentSet, state: AppSnapshot, backend: AppBackend, language: String,
                                 review: (String, CatalogEntry) -> Unit, panel: (FleetDevice) -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val blocked = state.installBlock(item.entry)
    if (blocked != null) {
        StatusNotice(t("kit_blocked") + " · " + resolveCoreText(blocked, language), NoticeTone.Warning)
        return
    }
    val idle = !state.busy && !state.queueRunning && !state.flashing
    var round by remember { mutableIntStateOf(0) }
    val files by produceState<CheckedFiles?>(null, round, state.downloads, state.revisions, state.sounds, state.banks?.local) {
        value = null
        value = verifyFiles(backend, item)
    }
    Text(t("kit_offline"), style = MaterialTheme.typography.bodySmall)
    OutlinedButton({ round++ }, enabled = idle && files != null) { Text(t("kit_check")) }
    val checked = files ?: return LinearProgressIndicator()
    if (checked.missing.isNotEmpty()) {
        StatusNotice(t("kit_missing") + " · " + checked.missing.joinToString(), NoticeTone.Warning)
        return
    }
    Text("✓ " + t("kit_ok"))
    val devices = state.fleet.filter { it.endpoint != null }
    var selected by remember(round) { mutableStateOf<String?>(null) }
    val device = devices.singleOrNull { it.bankPortId(state.isIos) == selected }
    if (devices.isNotEmpty()) Choice(t("kit_connect"), device?.displayAlias ?: "—",
        devices.map { checkNotNull(it.bankPortId(state.isIos)) to "${it.displayAlias} · ${it.endpoint?.id}" },
        { selected = it }, enabled = idle)
    if (device == null) {
        if (devices.isEmpty()) Text(t("kit_connect"))
        return
    }
    val endpoint = checkNotNull(device.endpoint)
    var after by remember(round, endpoint, device.id) { mutableStateOf<Long?>(null) }
    Button({
        after = state.inspections.readings.maxOfOrNull { it.midiTime ?: 0L } ?: 0L
        backend.perform(AppAction(AppActionKind.CONNECT, checkNotNull(selected)))
    }, enabled = idle) { Text(t("fleet_identify")) }
    val threshold = after ?: return
    val level = item.readiness(device, state.inspections, threshold, state.jobs)
    val message = t("kit_" + level.name.lowercase())
    if (level == SetReadiness.VERSION) Text(message) else StatusNotice(message, NoticeTone.Warning)
    if (level != SetReadiness.VERSION && level != SetReadiness.CHANGE) return
    fun stillCurrent(): Boolean {
        val live = backend.state.value
        return !live.busy && !live.flashing && !live.queueRunning && device in live.fleet &&
            item in live.instrumentSets && live.installBlock(item.entry) == null &&
            item.readiness(device, live.inspections, threshold, live.jobs) == level
    }
    Text("${device.identity} → ${item.entry.product}")
    if (item.model == InstrumentModel.FM1) {
        val exact = state.recoveryPackages().singleOrNull { RecoveryFile(item.entry).matches(it) }
        OutlinedButton({ if (exact != null && stillCurrent()) review(device.id, exact) },
            enabled = idle && exact != null) { Text(t("kit_plan")) }
    } else if (level == SetReadiness.CHANGE) {
        val active = state.downloads.singleOrNull { RecoveryFile(item.entry).matches(it.entry) }
        val target = active?.let { ReviewTarget(it.entry, checkNotNull(device.identity),
            device.chip, device) }
        if (target != null && target.current(state)) {
            OutlinedButton({ if (stillCurrent()) review(device.id, target.entry) }, enabled = idle) { Text(t("kit_plan")) }
        } else Text(t("kit_manual"))
    }
    if (level == SetReadiness.CHANGE) {
        Text(t("kit_again"))
        return
    }
    if (item.banks.isNotEmpty() && !state.bankWriteAvailable ||
        !state.experimental && (item.profile != null || item.banks.any { it.dx })) Text(t("kit_unsupported"))
    if (item.banks.any { it.dx } && state.experimental && state.bankWriteAvailable) {
        BankTransferPanel(state, language, backend, item.banks.associate { BankSlot.entries[it.slot] to it.id },
            selected, expected = item.banks.associate { BankSlot.entries[it.slot] to it.hash })
    }
    var preview by remember(device, checked, threshold) { mutableStateOf<SetBank?>(null) }
    DisposableEffect(device, threshold) {
        onDispose {
            if (preview != null) backend.perform(AppAction(AppActionKind.DISMISS_BANK))
        }
    }
    item.banks.filterNot { it.dx }.forEach { bank ->
        OutlinedButton({
            if (stillCurrent()) {
                preview = bank
                backend.perform(AppAction(AppActionKind.PREVIEW_SOUND, bank.id, device.id))
            }
        }, enabled = idle && state.bankWriteAvailable) {
            Text(t("banks_only") + " · " + bank.name + " → " + bank.label())
        }
        val live = state.bankPreview
        if (preview == bank && live?.soundId == bank.id && live.device == device && live.file.firmware.name == bank.format) {
            UserBankDialog(live, state, language, idle, { action ->
                preview = null
                if (action.kind == AppActionKind.DISMISS_BANK || stillCurrent()) backend.perform(action)
                else backend.perform(AppAction(AppActionKind.DISMISS_BANK))
            }, bank)
        }
    }
    val profile = item.profile ?: return
    val host = backend.panel?.takeIf { state.experimental } ?: return
    val routes = remember(endpoint, threshold) { host.routes(endpoint) }
    var route by remember(routes, device, threshold) { mutableStateOf<PanelRoute?>(null) }
    fun label(r: PanelRoute) = "${r.to.name} #${r.to.portNumber} / ${r.from.name} #${r.from.portNumber}"
    Choice(t("kit_route"), route?.let(::label) ?: "—", routes.mapIndexed { i, r -> i.toString() to label(r) },
        { route = routes[it.toInt()] }, enabled = idle)
    Button({
        val target = route ?: return@Button
        if (stillCurrent() && target in host.routes(endpoint) && host.panelState.value.phase == PanelPhase.OFF) {
            host.connect(device, target, PanelMode.MIDI, profile)
            panel(device)
        }
    }, enabled = idle && route != null) { Text(t("kit_profile")) }
}
