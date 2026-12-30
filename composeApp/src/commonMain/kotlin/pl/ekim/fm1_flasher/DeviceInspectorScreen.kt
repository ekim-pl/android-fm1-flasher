package pl.ekim.fm1_flasher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeviceInspectorScreen(
    state: AppSnapshot, language: String, backend: AppBackend, initial: String,
    back: () -> Unit, tools: () -> Unit,
) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val rows = state.inspections.readings
    val online = state.fleet.filter { it.endpoint != null }
    val choices = online.mapIndexed { i, d -> d.id to "${d.displayAlias} · MIDI #${i + 1}" } +
        rows.distinctBy { it.owner }.filter { row -> online.none { it.id == row.owner } }
            .map { (it.owner ?: "") to (it.alias?.let { name -> "$name · ${formatCatalogTime(it.time)}" } ?: t("di_rom")) }
    var selected by rememberSaveable { mutableStateOf(initial.ifEmpty { choices.firstOrNull()?.first.orEmpty() }) }
    val key = selected.takeIf { id -> choices.any { it.first == id } } ?: choices.firstOrNull()?.first.orEmpty()
    val device = online.singleOrNull { it.id == key }
    val port = device?.endpoint
    val portId = port?.let { if (state.isIos) "${it.id}:${it.generation}" else "${it.id}:${it.usbPath}:${it.generation}" }
    val idle = !state.busy && !state.flashing && !state.queueRunning
    val index = rows.indexOfFirst { it.owner.orEmpty() == key }
    val sample = rows.getOrNull(index)
    val row = sample?.forDisplay(device)
    var page by rememberSaveable(key) { mutableStateOf("di_now") }
    val unknown = t("di_none")
    fun fields(r: DeviceReading) = linkedMapOf(
        t("di_source") to r.source.name,
        "MIDI" to (r.firmware?.toString() ?: unknown),
        t("di_selected") to t(r.declared.labelKey),
        "JEDEC" to (r.jedec?.let { FlashLayout.hex(it) } ?: unknown),
        t("di_detected") to t(r.detected.labelKey),
        t("di_capacity") to (r.capacity?.let { "$it B" } ?: unknown),
        t("di_loader") to (r.loader ?: unknown),
    )
    SettingsPage(t("di_title"), t("back"), back, busy = state.busy, status = state.operationStatus(language)) {
        if (choices.isNotEmpty()) Choice(t("bm_device"), choices.first { it.first == key }.second,
            choices, { selected = it }, selectedId = key)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (id in listOf("di_now", "di_previous", "di_report")) {
                FilterChip(page == id, { page = id }, { Text(t(id)) }, enabled = row != null || id == "di_now")
            }
        }
        if (row == null) Text(t("di_empty"))
        else {
            Text("${row.source} · ${formatCatalogTime(row.time)}", style = MaterialTheme.typography.titleMedium)
            if (!row.current) StatusNotice(t("di_stale"), NoticeTone.Warning)
            if (row.conflict) StatusNotice(t("di_conflict"), NoticeTone.Warning)
        }
        when {
            page == "di_report" && row != null -> {
                Text(t("di_privacy"))
                EkimCard {
                    SelectionContainer {
                        Text(row.report(state.appBuild?.version, state.isIos), fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Button({ backend.exportInspection(row) }, enabled = idle) { Text(t("logger_export") + " JSON") }
            }
            page == "di_previous" && row != null -> {
                val past = rows.drop(index + 1)
                var previous by remember(sample) { mutableStateOf(past.firstOrNull { it.owner != null && it.owner == row.owner }) }
                val old = previous?.takeIf { it in past }
                fun label(r: DeviceReading) = listOfNotNull(r.alias, r.source.name, formatCatalogTime(r.time)).joinToString(" · ")
                Text(t("di_scope"))
                if (past.isEmpty()) Text(t("di_no_previous"))
                else Choice(t("di_compare"), old?.let(::label) ?: "—",
                    past.mapIndexed { i, r -> i.toString() to "#${i + 1} · ${label(r)}" },
                    { previous = past[it.toInt()] })
                if (old != null) EkimCard {
                    Text(label(old), style = MaterialTheme.typography.titleSmall)
                    val before = fields(old)
                    val now = fields(row)
                    if (now == before) Text(t("di_same"))
                    for ((k, v) in before) {
                        if (now[k] == v) Text("$k · $v", style = MaterialTheme.typography.bodySmall)
                        else Text("$k · $v → ${now[k]}", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            else -> {
                if (device != null || row?.alias != null) EkimCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (device != null) DeviceDot(device.color)
                        Text(t("di_local") + " · " + (device?.displayAlias ?: row?.alias.orEmpty()))
                    }
                    Text(t("di_selected") + " · " + t((device?.chip ?: row!!.declared).labelKey))
                }
                if (row != null) EkimCard {
                    if (row.owner != null) {
                        Text("MIDI · " + (row.midiTime?.let { formatCatalogTime(it) } ?: unknown))
                        Text(row.firmware?.toString() ?: unknown, style = MaterialTheme.typography.titleLarge)
                    }
                    if (row.jedec != null) {
                        HorizontalDivider()
                        Text(row.source.name + " · " + formatCatalogTime(row.time))
                        fields(row).entries.drop(3).forEach { (k, v) -> Text("$k · $v") }
                    } else Text("JEDEC · $unknown")
                    if (row.sectors != null) {
                        Text(t("di_layout"), style = MaterialTheme.typography.titleSmall)
                        SectorDiagram()
                        Text(t("di_regions"), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(t("di_scope"), style = MaterialTheme.typography.bodySmall)
                if (portId != null) {
                    Button({ backend.perform(AppAction(AppActionKind.CONNECT, portId)) }, enabled = idle) {
                        Text(t("fleet_identify") + " · MIDI")
                    }
                    if (state.target?.id == portId) OutlinedButton({
                        backend.perform(AppAction(AppActionKind.TOOLS_MIDI_INFO))
                    }, enabled = idle) { Text(t("tools_midi_info")) }
                }
                OutlinedButton({ backend.perform(AppAction(AppActionKind.PORTS_REFRESH)) }, enabled = idle) {
                    Text(t("refresh_ports"))
                }
                if (state.usbRecovery && state.experimental) TextButton(tools, enabled = idle) { Text(t("device_tools")) }
            }
        }
    }
}

@Composable
private fun SectorDiagram() {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().aspectRatio(4f)) {
        val cell = size.width / 32
        repeat(FlashLayout.SIZE / FlashLayout.SECTOR) { i ->
            val color = when {
                i * FlashLayout.SECTOR < FlashLayout.BOOT_END -> colors.primary
                i * FlashLayout.SECTOR >= FlashLayout.FACTORY -> colors.tertiary
                else -> colors.outlineVariant
            }
            drawRect(color, Offset((i % 32) * cell, (i / 32) * cell), Size(cell * .82f, cell * .82f))
        }
    }
}
