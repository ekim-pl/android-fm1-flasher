package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal enum class BankFamily(val label: String, val formats: String, val pack: FirmwareSounds?) {
    DX7("DX7", "SYX · BIN · ZIP", null),
    INFEKT("InfeKt", "SYX · MID", FirmwareSounds.INFEKT),
    SUPER16("SUPER16", "S16BANK", FirmwareSounds.SUPER16),
    JR106("Jr-106", "Jr-106 · JSON", FirmwareSounds.JR106),
    JPT8("JPT-8", "JPT8 · JSON · S8P", FirmwareSounds.JPT8),
    SHRUB("SHRUB", "SHRUB · SHRUBBANK", FirmwareSounds.SHRUB);

    val smkEditor get() = pack?.smkEditor == true

    companion object {
        fun identify(device: FleetDevice?) = when (FirmwareSounds.forDevice(device?.identity)) {
            FirmwareSounds.INFEKT -> INFEKT
            FirmwareSounds.SUPER16 -> SUPER16
            else -> when {
                device?.shrubVersion != null && FirmwareSounds.SHRUB.candidate(device.identity) -> SHRUB
                FirmwareSounds.JPT8.candidate(device?.identity) -> JPT8
                else -> DX7
            }
        }
    }
}

internal fun FleetDevice.bankPortId(ios: Boolean): String? = endpoint?.let {
    if (ios) "${it.id}:${it.generation}" else "${it.id}:${it.usbPath}:${it.generation}"
}

@Composable
internal fun BankFilePanel(state: AppSnapshot, language: String, backend: AppBackend,
                          family: BankFamily, choose: (BankFamily) -> Unit, port: String?, selectPort: (String) -> Unit) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val dx = family == BankFamily.DX7
    val current = state.ports.singleOrNull { it.id == port }
    val device = state.fleet.singleOrNull { it.endpoint != null && it.bankPortId(state.isIos) == port }
    val idle = !state.busy && !state.queueRunning && !state.flashing
    val available = current != null && device != null && device.identity != null &&
        family.pack?.candidate(device.identity) == true &&
        state.jobs.none { it.deviceId == device.id && it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) }
    val canRead = if (dx) state.experimental && state.ports.size == 1 && current != null &&
        (device?.identity == null || device.identity == Dx7Transfer.profile) else available
    val library = state.banks?.takeIf { dx }
    val copies = state.sounds.filter { it.firmware == family.pack }
    val readAllowed = canRead && (dx || state.bankBackup == null)
    val canExport = readAllowed || copies.isNotEmpty() || !library?.local.isNullOrEmpty() || !library?.sets.isNullOrEmpty()
    var exporting by remember(family, port, device, canExport) { mutableStateOf(false) }
    EkimCard {
        if (!state.isIos) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BankFamily.entries.forEach { item ->
                LibraryChip(item.label, family == item) { if (idle) choose(item) }
            }
        }
        if (state.ports.size > 1 || port != null && current == null) {
            Choice(t("select_device_accessibility"), current?.label ?: t("select_port"),
                state.ports.map { it.id to it.label }, selectPort, enabled = idle)
        } else if (current != null) {
            Text(listOfNotNull(device?.displayAlias, current.label).joinToString(" · "))
        }
        if (!state.isIos && current != null && device?.identity == null) {
            TextButton({ backend.perform(AppAction(AppActionKind.CONNECT, current.id)) }, enabled = idle) {
                Text(t("fleet_identify"))
            }
        }
        Text(family.formats, style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({
                if (dx) backend.bank(BankAction(BankOp.IMPORT_FILE))
                else backend.perform(AppAction(AppActionKind.PICK_BANK, checkNotNull(family.pack).name))
            }, enabled = idle) { Text(t("banks_import")) }
            OutlinedButton({ exporting = true }, enabled = idle && canExport) {
                Text(t("banks_export"))
            }
            if (!dx && !state.isIos) Button({
                backend.startLive(checkNotNull(device), checkNotNull(family.pack))
            }, enabled = idle && available) { Text(t("live_title")) }
        }
        if (family == BankFamily.JR106) {
            TextButton({ backend.perform(AppAction(AppActionKind.NEW_JR106)) }, enabled = idle) { Text(t("jr106_new")) }
            Text(t("jr106_profile"), style = MaterialTheme.typography.bodySmall)
        }
        if (family == BankFamily.JPT8) {
            TextButton({ backend.perform(AppAction(AppActionKind.NEW_JPT8)) }, enabled = idle) { Text(t("jpt8_new")) }
            Text(t("jpt8_profile"), style = MaterialTheme.typography.bodySmall)
        }
        if (family == BankFamily.SHRUB) {
            TextButton({ backend.perform(AppAction(AppActionKind.NEW_SHRUB)) }, enabled = idle) { Text(t("shrub_new")) }
            Text(device?.shrubVersion?.let { "SHRUB $it" } ?: t("shrub_profile"), style = MaterialTheme.typography.bodySmall)
        }
        when {
            dx && !state.experimental -> Text(t("banks_dx_experimental"), style = MaterialTheme.typography.bodySmall)
            dx && !canRead -> Text(t("dx_device"), style = MaterialTheme.typography.bodySmall)
            family == BankFamily.JR106 && !available -> Text(t("jr106_connect"), style = MaterialTheme.typography.bodySmall)
            family == BankFamily.JPT8 && !available -> Text(t("jpt8_connect"), style = MaterialTheme.typography.bodySmall)
            !dx && family != BankFamily.SHRUB && !available -> Text(t("banks_connect", checkNotNull(family.pack).product), style = MaterialTheme.typography.bodySmall)
            !dx && device != null -> FactoryBankButton(state, device, language, idle, backend::perform)
        }
        family.pack?.takeIf { pack -> state.downloads.any { it.entry.sha256 == pack.firmwareHash && it.soundsAvailable } }
            ?.let { pack ->
                TextButton({ backend.perform(AppAction(AppActionKind.COPY_FACTORY_SOUNDS, pack.firmwareHash)) }, enabled = idle) {
                    Text(t("sound_factory"))
                }
            }
        val capture = state.bankProgress
        if (dx && capture?.stage == BankStage.SAVED && capture.savedId != null) {
            val set = capture.captured.size > 1
            BankSaveRow(capture.backup, t("banks_save"), idle) {
                backend.bank(BankAction(if (set) BankOp.EXPORT_SET else BankOp.EXPORT, checkNotNull(capture.savedId)))
            }
        }
        copies.singleOrNull { it.id == state.recentSound }?.let { copy ->
            BankSaveRow(copy.filename, t("banks_save"), idle) {
                backend.perform(AppAction(AppActionKind.SAVE_BANKS, copy.id))
            }
        }
        state.bankBackup?.let { backup ->
            BankSaveRow("${backup.deviceName} · ${backup.filename}\n" + t("banks_count", backup.count),
                t("banks_save"), idle) { backend.perform(AppAction(AppActionKind.SAVE_BANKS, backup.id)) }
            TextButton({ backend.perform(AppAction(AppActionKind.DISCARD_BANKS, backup.id)) }, enabled = idle) {
                Text(t("banks_discard"))
            }
        }
    }
    if (exporting && canExport) BankExportDialog(family, language, idle, library, copies, readAllowed,
        dismiss = { exporting = false }, save = { source ->
            exporting = false
            source.action?.let(backend::bank)
            source.soundId?.let { backend.perform(AppAction(AppActionKind.SAVE_BANKS, it)) }
        }) { selection ->
        exporting = false
        if (dx) {
            val slot = selection.singleOrNull()?.let { BankSlot.entries[it].name }.orEmpty()
            backend.bank(BankAction(BankOp.RECEIVE, slot, portId = checkNotNull(port)))
        } else backend.perform(AppAction(AppActionKind.READ_BANKS,
            bankRead = BankReadRequest(checkNotNull(device), checkNotNull(family.pack), selection)))
    }
    state.bankPreview?.let { UserBankDialog(it, state, language, idle, backend::perform) }
}

@Composable private fun BankSaveRow(label: String, button: String, enabled: Boolean, save: () -> Unit) {
    HorizontalDivider()
    Text(label, style = MaterialTheme.typography.bodyMedium)
    Button(save, enabled = enabled) { Text(button) }
}

private data class ExportSource(val label: String, val action: BankAction? = null, val soundId: String? = null) {
    val local get() = action != null || soundId != null
}

@Composable private fun BankExportDialog(family: BankFamily, language: String, enabled: Boolean,
                                         library: BankLibraryView?, copies: List<SoundBank>, canRead: Boolean,
                                         dismiss: () -> Unit, save: (ExportSource) -> Unit, read: (Set<Int>) -> Unit) {
    val sources = remember(family, library, copies, canRead) {
        buildList {
            if (canRead) add(ExportSource(if (family.smkEditor) "${family.label} · USB MIDI" else "FM-1 · USB MIDI"))
            copies.forEach { add(ExportSource("${it.filename} · ${it.id.take(6)}", soundId = it.id)) }
            library?.local?.forEach { add(ExportSource("${it.name} · SYX", BankAction(BankOp.EXPORT, it.id))) }
            library?.sets?.forEach { add(ExportSource("${it.name} · ZIP", BankAction(BankOp.EXPORT_SET, it.id))) }
        }
    }
    var source by remember(sources) { mutableStateOf(sources.first()) }
    fun t(key: String) = resolveCoreText(msg(key), language)
    val all = when (family) {
        BankFamily.DX7 -> (0..3).toSet()
        BankFamily.INFEKT -> (0..5).toSet()
        BankFamily.SUPER16, BankFamily.SHRUB, BankFamily.JPT8, BankFamily.JR106 -> emptySet()
    }
    var selection by remember(family) { mutableStateOf(all) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(t("banks_export") + " · " + family.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (sources.any { it.local }) {
                    Choice(t("dx_source"), source.label,
                        sources.mapIndexed { i, item -> i.toString() to item.label },
                        { source = sources[it.toInt()] }, enabled = enabled, selectedId = sources.indexOf(source).toString())
                }
                if (!source.local) Text(t(when (family) {
                    BankFamily.DX7 -> "banks_dx_read"
                    BankFamily.INFEKT -> "banks_infekt_read"
                    BankFamily.JR106 -> "jr106_read"
                    BankFamily.JPT8 -> "jpt8_read"
                    BankFamily.SHRUB -> "shrub_read"
                    BankFamily.SUPER16 -> "banks_super_read"
                }))
                if (!source.local && all.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LibraryChip("A–" + ('A' + all.last()), selection == all) { selection = all }
                    all.forEach { index ->
                        LibraryChip(('A' + index).toString(), index in selection && selection != all) {
                            selection = when {
                                family == BankFamily.DX7 || selection == all -> setOf(index)
                                index in selection -> selection - index
                                else -> selection + index
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ if (source.local) save(source) else read(selection) },
                enabled = enabled && (source.local || all.isEmpty() || selection.isNotEmpty())) {
                Text(t(when {
                    source.local -> "banks_save"
                    family == BankFamily.JR106 -> "jr106_receive"
                    family == BankFamily.JPT8 -> "jpt8_receive"
                    else -> "banks_read"
                }))
            }
        },
        dismissButton = { TextButton(dismiss) { Text(t("cancel")) } },
    )
}

@Composable private fun FactoryBankButton(state: AppSnapshot, device: FleetDevice, language: String,
                                           enabled: Boolean, send: (AppAction) -> Unit) {
    val bank = FirmwareSounds.forDevice(device.identity) ?: return
    val request = BankTransferRequest(device, bank, bank.options)
    fun t(key: String) = resolveCoreText(msg(key), language)
    var open by remember(request, enabled) { mutableStateOf(false) }
    val factory = request.current(state.fleet, state.jobs, state.downloads)
    if (factory) OutlinedButton({ open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(t("banks_factory"))
    }
    if (!open || !factory) return
    var selected by remember(request) { mutableStateOf(emptySet<SoundOption>()) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(t("banks_only")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${device.displayAlias} · ${bank.product}")
                Text(t("banks_only_help"))
                for (option in bank.options) {
                    val label = when (option) {
                        SoundOption.INFEKT_A -> "banks_replace_a"
                        SoundOption.INFEKT_B -> "banks_replace_b"
                        SoundOption.SUPER16 -> "banks_replace_super16"
                        SoundOption.VOCALS -> continue
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = option in selected, onCheckedChange = { checked ->
                            selected = if (checked) selected + option else selected - option
                        })
                        Text(t(label), modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                open = false
                send(AppAction(AppActionKind.SEND_BANKS, bankTransfer = request.copy(options = selected)))
            }, enabled = enabled && selected.isNotEmpty()) { Text(t("banks_send_selected")) }
        },
        dismissButton = { TextButton({ open = false }) { Text(t("cancel")) } },
    )
}

@Composable internal fun UserBankDialog(preview: BankPreview, state: AppSnapshot, language: String,
                                       enabled: Boolean, send: (AppAction) -> Unit, fixed: SetBank? = null) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val file = preview.file
    val infekt = file.firmware == FirmwareSounds.INFEKT
    val jpt8 = file.firmware == FirmwareSounds.JPT8
    val jr106 = file.firmware == FirmwareSounds.JR106
    fun slotName(slot: Int) = if (jr106) SoundBank.jr106Position(slot) else (slot + 1).toString()
    fun sourceLabel(code: Int) = ('A' + (code - 3)).toString()
    var source by remember(preview) { mutableStateOf(fixed?.source ?: file.names.keys.singleOrNull()) }
    var destination by remember(preview) { mutableStateOf(fixed?.slot ?: if (infekt || file.singlePreset) null else 0) }
    val entries = source?.let { file.names[it] }
    val request = source?.let { from -> destination?.let { to ->
        BankTransferRequest(preview.device, file.firmware, emptySet(), UserBankSelection(file, from, to))
    } }
    fun dismiss() = send(AppAction(AppActionKind.DISMISS_BANK))
    AlertDialog(
        onDismissRequest = ::dismiss,
        title = { Text(t(if (jr106) "jr106_send" else if (jpt8) "jpt8_send" else "banks_only")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${preview.device.displayAlias} · ${file.firmware.product}")
                if (preview.filename.isNotBlank()) Text(preview.filename, style = MaterialTheme.typography.bodyMedium)
                if (!file.firmware.smkEditor) Text(t("banks_only_help"))
                if (fixed != null) Text(t("banks_destination") + " · " + fixed.label())
                else if (infekt) {
                    if (file.names.size > 1) Choice(t("banks_source"),
                        source?.let(::sourceLabel) ?: t("banks_choose"),
                        file.names.keys.sorted().map { it.toString() to sourceLabel(it) },
                        { source = it.toInt(); destination = null })
                    Choice(t("banks_destination"), destination?.let { ('A' + it).toString() } ?: t("banks_choose"),
                        (0..5).map { it.toString() to ('A' + it).toString() },
                        { destination = it.toInt() }, enabled = source != null)
                }
                if (fixed == null && file.singlePreset) {
                    val slots = when { jr106 -> 0..31; jpt8 -> 0..63; else -> 0..127 }
                    Choice(t(if (jr106) "jr106_slot" else if (jpt8) "jpt8_slot" else "banks_destination"), destination?.let(::slotName) ?: "—",
                        slots.map { it.toString() to slotName(it) }, { destination = it.toInt() })
                }
                if (entries != null) {
                    StatusNotice(when {
                        jr106 -> t(if (file.singlePreset) "jr106_one" else "jr106_replace")
                        jpt8 -> t(if (file.singlePreset) "jpt8_one" else "jpt8_replace")
                        file.singlePreset -> t("shrub_one")
                        file.shrubBank -> t("shrub_replace", entries.size, 128 - entries.size)
                        infekt -> t("banks_patch_count", entries.size)
                        else -> t("banks_full_replace", entries.size, 200 - entries.size)
                    }, NoticeTone.Warning)
                    val names = remember(entries) {
                        entries.entries.joinToString("\n") { (slot, name) ->
                            val label = if (jr106 && file.singlePreset) "Jr-106" else slotName(slot).padStart(3, '0')
                            "$label  ${name.ifBlank { "—" }}"
                        }
                    }
                    Text(names, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton({ send(AppAction(AppActionKind.SEND_BANKS, bankTransfer = request)) },
                enabled = enabled && request?.current(state.fleet, state.jobs, state.downloads) == true) {
                Text(t("banks_send_selected"))
            }
        },
        dismissButton = { TextButton(::dismiss) { Text(t("cancel")) } },
    )
}
