package pl.ekim.fm1_flasher

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable internal fun MflasherTools(state: AppSnapshot, language: String, send: (AppAction) -> Unit) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val idle = !state.busy
    val view = state.tools
    var section by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable(state.ports.map { it.id }) { mutableStateOf("") }
    var keepBoot by rememberSaveable { mutableStateOf(false) }
    var board by remember(view?.backupId, view?.romSession) { mutableStateOf<RomBoard?>(null) }
    val port = if (selected.isEmpty()) state.target else state.ports.find { it.id == selected }
    fun run(action: AppAction) {
        section = ""
        send(action.copy(romPort = selected.takeIf { it.isNotEmpty() } ?: port?.id, board = board))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.ports.isNotEmpty() && view?.token == null) {
            Choice(t("select_port"), port?.label ?: t("select_port"), state.ports.map { it.id to it.label },
                { selected = it }, enabled = idle)
        }
        state.identity?.takeIf { state.target == port }?.let { Text(it.toString(), style = MaterialTheme.typography.titleMedium) }
        if (view?.board?.certain == false && view.romSession != null && view.manual == null) {
            StatusNotice(t("rom_uncertain"), NoticeTone.Warning)
            Text(view.board.evidence.joinToString(" · "))
            Choice(t("rom_board"), board?.tag ?: t("rom_choose"), RomBoard.entries.map { it.name to it.models.joinToString(" / ") },
                { board = RomBoard.valueOf(it) }, enabled = idle)
        }
        listOf("rom_install", "rom_backup", "rom_restore", "rom_boot").forEach { key ->
            val toggle = { section = if (section == key) "" else key }
            if (key == "rom_install") Button(toggle, Modifier.fillMaxWidth(), enabled = idle) { Text(t(key)) }
            else OutlinedButton(toggle, Modifier.fillMaxWidth(), enabled = idle) { Text(t(key)) }
            if (section == key) {
                when (key) {
                    "rom_install", "rom_boot" -> {
                        val op = if (key == "rom_install") FlashOperation.FIRMWARE else FlashOperation.STOCK_BOOT
                        if (key == "rom_boot") {
                            FilledTonalButton({ run(AppAction(AppActionKind.TOOLS_PREPARE, value = FlashOperation.MBOOT_3.name)) },
                                enabled = idle) { Text("m-bootloader 3.1") }
                            TextButton({ run(AppAction(AppActionKind.ROM_FILE, value = FlashOperation.MBOOT_3.name)) },
                                enabled = idle) { Text(t("rom_custom")) }
                        }
                        FilledTonalButton({ run(AppAction(AppActionKind.ROM_FILE, value = op.name)) }, enabled = idle) {
                            Text(t(if (key == "rom_install") "import_fwsc" else "tools_op_stock_boot"))
                        }
                        if (state.downloads.isNotEmpty()) {
                            Text(t("select_downloaded_firmware"), style = MaterialTheme.typography.labelLarge)
                            state.downloads.forEach { saved ->
                                val entry = saved.entry
                                TextButton({ run(AppAction(AppActionKind.TOOLS_PREPARE, entry.key, op.name,
                                    confirmedHash = entry.sha256)) }, enabled = idle) {
                                    Text("${entry.name} · ${entry.version} · ${entry.sha256.take(10)}")
                                }
                            }
                        }
                    }
                    "rom_backup" -> {
                        FilledTonalButton({ run(AppAction(AppActionKind.TOOLS_READ)) }, enabled = idle) { Text(t("tools_read")) }
                        TextButton({ run(AppAction(AppActionKind.TOOLS_READ, value = "USER_DATA")) }, enabled = idle) {
                            Text(t("tools_backup_data"))
                        }
                        if (state.target != null) TextButton({ run(AppAction(AppActionKind.TOOLS_MIDI_BACKUP)) }, enabled = idle) {
                            Text(t("tools_midi_backup"))
                        }
                        if (state.identity?.isSmkOpen == true && state.target != null)
                            TextButton({ run(AppAction(AppActionKind.TOOLS_OPEN_EXPORT, state.target.id)) }, enabled = idle) {
                                Text(t("smk_export_open"))
                            }
                    }
                    "rom_restore" -> {
                        TextButton({ send(AppAction(AppActionKind.TOOLS_IMPORT)) }, enabled = idle) { Text(t("tools_import")) }
                        Text(t("tools_import_help"), style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(keepBoot, { keepBoot = it }, enabled = idle)
                            Text(t("rom_keep"))
                        }
                        state.backups.forEach { backup ->
                            val op = when {
                                backup.dataOnly -> FlashOperation.RESTORE_DATA
                                keepBoot -> FlashOperation.RESTORE
                                else -> FlashOperation.RESTORE_BOOT
                            }
                            TextButton({ run(AppAction(AppActionKind.TOOLS_PREPARE, backup.id, op.name)) }, enabled = idle) {
                                Text(t(if (backup.dataOnly) "tools_user_data" else "tools_full_backup") +
                                    " · " + backup.label.replace(backup.id, backup.id.take(8)))
                            }
                        }
                        if (state.identity?.isSmkOpen == true && state.target != null) OpenRestore(state.target.id, language, send, idle)
                    }
                }
            }
        }
        if (view != null) {
            HorizontalDivider()
            Text(t("tools_snapshot", view.backupId.take(8)), style = MaterialTheme.typography.titleMedium)
            if (view.info.transport == "ROM" && view.board?.board == RomBoard.FM1 && view.board.certain) {
                val chip = flashChipForJedec(view.info.flashId)
                if (chip != FlashChip.UNKNOWN) Text(t("chip_result_title") + " · " + t(chip.labelKey))
            }
            view.analysis?.let { BackupHealth(it, language) }
            view.operation?.let { op ->
                val summary = buildList {
                    add(t("tools_preview", t("tools_op_${op.name.lowercase()}"), view.changed.size))
                    add(listOfNotNull(view.manual?.tag ?: view.board?.board?.tag, view.board?.firmware, view.source).joinToString(" → "))
                    add("JEDEC " + FlashLayout.hex(view.info.flashId) + " · UID " + (view.info.uid ?: "—"))
                    if (view.ranges.isNotEmpty()) add(addresses(view.ranges))
                    if (op in listOf(FlashOperation.FIRMWARE, FlashOperation.RESTORE, FlashOperation.RESTORE_DATA)) {
                        add(t("rom_keep") + " · " + (view.analysis?.bootloader ?: if (view.analysis?.bootValid == true) "stock" else "?"))
                        if (view.analysis?.bootValid == false) add(t("rom_boot_bad"))
                    }
                    if (view.declarations.isNotEmpty()) add(t("rom_catalog") + " · " + view.declarations.joinToString(" / "))
                    if (view.catalogWarning) add(t("rom_catalog_warning"))
                    view.modelChange?.let { add(t("rom_model", it.first, it.second)) }
                    if (view.layoutChanges) add(t("tools_layout_warning"))
                    for (impact in view.impacts) {
                        add(impact.name + " · " + t("rom_res_${impact.state.name.lowercase()}") +
                            (impact.range?.let { " · " + addresses(listOf(it)) } ?: ""))
                        if (impact.replaced.isNotEmpty()) add(t("rom_replaced") + " " + addresses(impact.replaced) + " " + impact.regions.joinToString())
                    }
                    view.restoreImpact?.let {
                        if (!it.knownUid) add(t("rom_missing_uid"))
                        add(t(if (it.sameUnit) "rom_own" else "rom_foreign"))
                        if (it.factoryChanges.isNotEmpty()) add(t("rom_factory") + " " + addresses(it.factoryChanges))
                    }
                    add(t("rom_location", view.backupId))
                    view.inputHash?.let { add("SHA-256 $it") }
                }
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                summary.filter { it.isNotBlank() }.forEach { line ->
                                    Text(line, style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = if (line.contains("0x") || line.startsWith("SHA-256")) FontFamily.Monospace else null)
                                }
                            }
                        }
                        if (view.changed.isEmpty()) Text(t("tools_no_changes"))
                        else if (view.memory == null) {
                            if (view.token == null && idle) Text(t("tools_write_unavailable"))
                            StatusNotice(t(if (op == FlashOperation.RESTORE_DATA) "tools_confirm_data" else "tools_confirm"), NoticeTone.Warning)
                            PrimaryAction(t("tools_write"), idle && view.token != null && section.isEmpty()) {
                                view.token?.let { send(AppAction(AppActionKind.TOOLS_WRITE, it)) }
                            }
                        }
                        view.memory?.let { Text(resolveCoreText(it, language)) }
                        view.restart?.let { Text(resolveCoreText(it, language)) }
                    }
                }
            }
            FlowRow {
                TextButton({ send(AppAction(AppActionKind.RECOVERY_EXPORT, view.backupId)) }, enabled = idle) { Text("ZIP") }
                if (view.analysis != null) TextButton({ send(AppAction(AppActionKind.EXPORT_LINUX, view.backupId)) },
                    enabled = idle) { Text("Linux BIN + JSON") }
            }
            BackupDetails(view, language)
        }
    }
}

private fun addresses(ranges: List<IntRange>) = ranges.joinToString { range ->
    "${FlashLayout.hex(range.first.toLong(), 5)}–${FlashLayout.hex(range.last.toLong(), 5)}"
}

@Composable private fun OpenRestore(id: String, language: String, send: (AppAction) -> Unit, idle: Boolean) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    var restore by remember(id, idle) { mutableStateOf(false) }
    OutlinedButton({ restore = true }, enabled = idle) { Text(t("smk_import_open")) }
    if (restore) AlertDialog(
        onDismissRequest = { restore = false },
        title = { Text(t("smk_import_open")) },
        text = { Text(t("smk_import_open_confirm"), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton({
            if (restore && idle) {
                restore = false
                send(AppAction(AppActionKind.TOOLS_OPEN_IMPORT, id))
            }
        }) { Text(t("smk_import_open")) } },
        dismissButton = { TextButton({ restore = false }) { Text(t("cancel")) } },
    )
}

@Composable internal fun MidiBackupTools(state: AppSnapshot, language: String, send: (AppAction) -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val typography = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val idle = !state.busy
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(t("tools_midi_heading"), style = typography.titleLarge)
        Text(t("tools_midi_help"), style = typography.bodySmall, color = colors.onSurfaceVariant)
        state.diagnostics?.takeIf { it.transport == "MIDI" }?.let { info ->
            Text(t("tools_live"), style = typography.titleSmall)
            SelectionContainer { Text(diagnosticsText(info, language), style = typography.bodySmall) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ send(AppAction(AppActionKind.TOOLS_MIDI_INFO)) }, enabled = idle && state.target != null) { Text(t("tools_midi_info")) }
            OutlinedButton({ send(AppAction(AppActionKind.TOOLS_MIDI_BACKUP)) }, enabled = idle && state.target != null) { Text(t("tools_midi_backup")) }
        }
        if (state.usbRecovery && state.identity?.isSmkOpen == true && state.target != null) {
            OutlinedButton({ send(AppAction(AppActionKind.TOOLS_OPEN_EXPORT, state.target.id)) }, enabled = idle) {
                Text(t("smk_export_open"))
            }
            OpenRestore(state.target.id, language, send, idle)
            Text(t("smk_export_open_scope"), style = typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (state.usbRecovery) {
            HorizontalDivider()
            TextButton({ send(AppAction(AppActionKind.TOOLS_IMPORT)) }, enabled = idle) { Text(t("tools_import")) }
            Text(t("tools_import_help"), style = typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (state.usbRecovery && state.backups.isNotEmpty()) {
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("tools_saved_backups"), Modifier.semantics { heading() }, style = typography.titleMedium)
                state.backups.forEach { backup ->
                    val selected = state.tools?.backupId == backup.id
                    Surface(shape = MaterialTheme.shapes.medium, color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
                        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface) {
                        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp)) {
                            Text(t(if (backup.dataOnly) "tools_user_data" else "tools_full_backup"), style = typography.titleSmall)
                            Text(backup.label.replace(backup.id, backup.id.take(8)), style = typography.bodySmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton({ send(AppAction(AppActionKind.TOOLS_INSPECT, backup.id)) }, enabled = idle) {
                                    Text(t("tools_inspect"))
                                }
                                TextButton({ send(AppAction(AppActionKind.RECOVERY_EXPORT, backup.id)) }, enabled = idle) {
                                    Text(t("logger_export"))
                                }
                            }
                        }
                    }
                }
            }
        }
        state.tools?.let { view ->
            if (state.usbRecovery) Text(resolveCoreText(msg("tools_snapshot", view.backupId.take(8)), language), style = typography.titleMedium)
            else SelectionContainer { Text("SHA-256: ${view.hash}", style = typography.bodySmall) }
            val analysis = view.analysis
            if (analysis != null) BackupHealth(analysis, language)
            else Text(t("tools_restore_data_help"), style = typography.bodyMedium)
            BackupDetails(view, language)
        }
    }
}

@Composable private fun BackupHealth(analysis: FlashLayout.Analysis, language: String) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val typography = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    Text(t("tools_health", t(if (analysis.appValid) "tools_valid" else "tools_unknown_bad"),
        t(if (analysis.bootValid) "tools_valid" else "tools_unknown_bad")), style = typography.bodyMedium)
    analysis.bootloader?.let { Text(it, style = typography.bodySmall, color = colors.onSurfaceVariant) }
    if (!analysis.layoutValid) Text(t("tools_layout_unknown"), style = typography.bodySmall)
}

@Composable private fun BackupDetails(view: ToolsView, language: String) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val typography = MaterialTheme.typography
    val analysis = view.analysis
    var details by rememberSaveable(view.backupId) { mutableStateOf(false) }
    TextButton({ details = !details }) {
        Text(t(if (details) "tools_hide_details" else if (analysis != null) "tools_show_map" else "technical_info"))
    }
    if (details) {
        SelectionContainer { Text(diagnosticsText(view.info, language) + "\nSHA-256: ${view.hash}", fontFamily = FontFamily.Monospace, style = typography.bodySmall) }
        view.board?.let { Text(it.evidence.joinToString(" · ")) }
        if (analysis != null) FlashMap(view, analysis, language)
        if (view.operation != null) {
            SelectionContainer { Text(view.changed.joinToString { FlashLayout.hex(it.toLong()) }.ifEmpty { t("tools_no_changes") },
                fontFamily = FontFamily.Monospace, style = typography.bodySmall) }
        }
    }
}

@Composable private fun FlashMap(view: ToolsView, analysis: FlashLayout.Analysis, language: String) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val layout = view.target ?: analysis
    val typography = MaterialTheme.typography
    SectorMap(view.backupId, layout, view.changed, language)
    if (view.target != null && view.layoutChanges) {
        Text(t("tools_current_layout"), style = typography.titleSmall)
        analysis.regions.forEach { r ->
            Text("${t(r.name)} · ${FlashLayout.hex(r.start.toLong())}–${FlashLayout.hex((r.end - 1).toLong())}", style = typography.bodySmall)
        }
    }
}

@Composable internal fun SectorMap(mapId: String, layout: FlashLayout.Analysis, sectors: List<Int>,
    language: String, image: FlashImage? = null, diff: FlashImage.Difference? = null) {
    val offline = image != null
    fun t(key: String) = resolveCoreText(msg(key), language)
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val regionNames = layout.regions.map { it.name }.distinct()
    val palette = listOf(colors.primary, colors.tertiary, colors.secondary, colors.inversePrimary, colors.outline)
    fun regionColor(name: String) = if (name == "tools_region_unknown") colors.surfaceContainerHighest
        else palette[regionNames.indexOf(name) % palette.size]
    val changed = remember(sectors) { sectors.toSet() }
    fun label(address: Int, region: String): String = buildString {
        append("${FlashLayout.hex(address.toLong())} · ${t(region)}")
        if (image != null) append(" · ${image.sectorBytes(address)} B")
        if (address in changed) {
            if (offline) append(" · ${t("analyzer_changed")} ${diff?.perSector?.get(address)} B")
            else append(" · ${t("tools_changed")}")
        }
    }
    var selectedSector by rememberSaveable(mapId) { mutableStateOf<Int?>(null) }
    Text(t("tools_map_help"), style = typography.bodySmall, color = colors.onSurfaceVariant)
    Column(Modifier.widthIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(16) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(16) { col ->
                    val address = (row * 16 + col) * FlashLayout.SECTOR
                    val region = layout.regions.first { address in it.start until it.end }
                    val color = when {
                        address in changed -> colors.error
                        image?.sectorBytes(address) == 0 -> regionColor(region.name).copy(alpha = .28f)
                        else -> regionColor(region.name)
                    }
                    Box(Modifier.weight(1f).aspectRatio(1f).background(color, MaterialTheme.shapes.extraSmall)
                        .semantics { contentDescription = label(address, region.name) }
                        .clickable { selectedSector = address })
                }
            }
        }
    }
    Slider(value = ((selectedSector ?: 0) / FlashLayout.SECTOR).toFloat(),
        onValueChange = { selectedSector = it.toInt() * FlashLayout.SECTOR },
        valueRange = 0f..255f, steps = 254, modifier = Modifier.semantics { contentDescription = t("tools_map_help") })
    selectedSector?.let { address ->
        Text(label(address, layout.regions.first { address in it.start until it.end }.name),
            fontFamily = FontFamily.Monospace, style = typography.titleSmall)
    }
    if (image != null && image.available < FlashLayout.SIZE) Text(t("analyzer_dim"), style = typography.labelMedium)
    if (changed.isNotEmpty()) Text(t(if (offline) "analyzer_legend" else "tools_changed_legend"), style = typography.labelMedium, color = colors.error)
    layout.regions.forEach { region ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).background(regionColor(region.name), MaterialTheme.shapes.extraSmall))
            Text("${t(region.name)} · ${FlashLayout.hex(region.start.toLong())}–${FlashLayout.hex((region.end - 1).toLong())}",
                style = typography.bodySmall)
        }
    }
}

private fun diagnosticsText(info: DeviceDiagnostics, language: String): String {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val key = if (info.chipKey < 0) t("tools_unknown_bad") else FlashLayout.hex(info.chipKey.toLong(), 4)
    return "${t("tools_transport")}: ${info.transport}\n${t("tools_flash_id")}: ${FlashLayout.hex(info.flashId)}\n" +
        "${t("tools_chip_key")}: $key\n${t("tools_capacity")}: ${info.capacity} B\nUID: ${info.uid ?: "—"}\n${t("tools_loader")}: ${info.loader ?: "—"}"
}
