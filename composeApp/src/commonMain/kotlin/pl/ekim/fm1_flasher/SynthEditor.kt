package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private const val DETECTED = "shrub_detected"

internal fun packSettings(settings: Map<Int, Int>) =
    settings.entries.flatMap { listOf(it.key, it.value) }.toIntArray()

internal fun unpackSettings(data: IntArray) =
    data.indices.step(2).associate { data[it] to data[it + 1] }

@Composable internal fun SynthEditor(title: String, original: SynthPatch, language: String, enabled: Boolean,
                                     close: () -> Unit, live: LivePatch? = null,
                                     send: (Int, Int) -> Unit = { _, _ -> }, liveActions: (@Composable () -> Unit)? = null,
                                     sendDrawing: (ShrubGroup) -> Unit = {}, slotOverhead: Int = 20,
                                     apply: (Map<Int, Int>) -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    var changes by rememberSaveable(stateSaver = Saver<Map<Int, Int>, IntArray>(
        save = { packSettings(it) }, restore = ::unpackSettings
    )) { mutableStateOf(emptyMap()) }
    val patch = remember(original, changes) {
        when {
            live == null -> original.edit(changes)
            original.infekt && 112 in changes -> original.edit(mapOf(112 to changes.getValue(112)))
            else -> original
        }
    }
    val controls = remember(live, patch.controls, original) {
        (live?.controls(patch) ?: patch.controls).filterNot { original.lockedByDrawing(it.id) }
    }
    var section by rememberSaveable { mutableStateOf(controls.first().section) }
    var leaving by remember { mutableStateOf(false) }
    fun leave() { if (live != null || changes.isEmpty()) close() else leaving = true }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text(t("sound_leave")) },
        confirmButton = { TextButton(close) { Text(t("sound_discard")) } },
        dismissButton = { TextButton({ leaving = false }) { Text(t("cancel")) } })
    val detected = remember(original) { original.detectedShrubFields }
    val compound = original.shrubGroups
    val individual = remember(original) { detected.filterNot { field -> compound.any { field.id in it.recordIds } } }
    val roomForPoint = if (compound.none { it.drawing }) false else {
        val size = if (live == null) patch.shrubSize else original.shrubSize + compound.sumOf {
            if (it.drawing) 5 * (it.updated(changes).pointCount - it.pointCount) else 0
        }
        size + slotOverhead + 5 <= 1536
    }
    val sections = remember(controls, detected) {
        controls.map { it.section }.distinct().toMutableList().apply {
            if (detected.isNotEmpty()) add(1, DETECTED)
        }
    }
    val groups = rememberLazyListState()
    val list = rememberLazyListState()
    PageLayout(title, t("back"), ::leave, Modifier.padding(horizontal = 16.dp), actions = {
        if (liveActions == null) {
            Button({ apply(changes) }, enabled = enabled && changes.isNotEmpty()) {
                val drawings = compound.filter { it.replacedBy(changes) }
                val edits = drawings.size + changes.keys.count { key -> drawings.none { it.owns(key) } }
                Text(t("synth_apply") + " · " + edits)
            }
        }
    }) {
        if (liveActions != null) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            liveActions()
        }
        LazyRow(state = groups, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(sections) { item ->
                val edited = if (item == DETECTED) detected.any { it.id in changes } || changes.keys.any(ShrubGroup::isGroupKey)
                    else controls.any { it.section == item && it.id in changes }
                val label = if (item == DETECTED) t(DETECTED) + " · " + detected.size else item
                LibraryChip((if (edited) "• " else "") + label, section == item) {
                    if (section != item) {
                        section = item
                        list.requestScrollToItem(0)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                val help = when {
                    section == DETECTED && compound.isEmpty() && detected.none { it.choices.isNotEmpty() } -> "shrub_detected_read"
                    section == DETECTED && live != null -> "shrub_detected_live"
                    section == DETECTED -> "shrub_detected_copy"
                    live == null -> "synth_help"
                    original.jpt8 || original.isJr106 -> "smk_live_help"
                    else -> "live_help"
                }
                Text(t(help), style = MaterialTheme.typography.bodySmall)
                if (live == null && changes.isNotEmpty()) TextButton({ changes = emptyMap() }) { Text(t("synth_reset")) }
            }
            if (section == DETECTED && compound.isNotEmpty()) item(key = "shrub_groups") {
                ShrubGroupEditor(compound, changes, enabled, roomForPoint, ::t, replace = { originalGroup, next ->
                    val rest = changes.filterKeys { !originalGroup.owns(it) }
                    changes = if (next.values == originalGroup.values) rest else rest + next.drawingParameters()
                    if (live != null) sendDrawing(next)
                }) { key, initial, code ->
                    if ((changes[key] ?: initial) != code) {
                        changes = if (code == initial) changes - key else changes + (key to code)
                        if (live != null) send(key, code)
                    }
                }
            }
            if (section == DETECTED) items(individual) { field ->
                EkimCard {
                    val id = field.id
                    if (field.choices.isEmpty()) {
                        Text(field.label, style = MaterialTheme.typography.titleMedium)
                        Text(field.raw, style = MaterialTheme.typography.bodyMedium, color = LocalEkim.current.cyan)
                    } else {
                        val initial = checkNotNull(field.value)
                        fun set(code: Int) {
                            if (code == (changes[id] ?: initial)) return
                            changes = if (code == initial) changes - id else changes + (id to code)
                            if (live != null) send(id, code)
                        }
                        DetectedSlider(field, changes[id] ?: initial, enabled, ::set)
                        if (id in changes) TextButton({ set(initial) }, enabled = enabled) { Text(t("synth_revert")) }
                    }
                }
            }
            items(controls.filter { it.section == section }, key = { it.id }) { control ->
                val id = control.id
                val raw = changes[id] ?: patch[id]
                // InfeKt shares byte 117 between delay depth and the four reverb rooms.
                val value = if (live != null && original.infekt && id == 117) raw.coerceAtMost(control.max) else raw
                val active = if (patch.super16) when (id) {
                    25, 26, 27, 28 -> patch[24] == 1
                    29 -> patch[24] == 0
                    else -> true
                } else true
                if (active) EkimCard {
                    val label = (if (id in changes) "• " else "") + control.label
                    fun set(code: Int) {
                        if (!control.accepts(code) || code == (changes[id] ?: original[id])) return
                        if (live == null) changes = original.adjust(changes, id, code)
                        else {
                            changes = if (code == original[id]) changes - id else changes + (id to code)
                            send(id, code)
                        }
                    }
                    if (control.options.isNotEmpty()) {
                        Choice(label, control.display(value),
                            control.options.map { (key, option) -> key.toString() to option },
                            { set(it.toInt()) }, selectedId = value.toString())
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(control.display(value), color = LocalEkim.current.cyan)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton({ set(value - 1) }, enabled = value > control.min,
                                contentPadding = PaddingValues(6.dp)) { Text("−") }
                            Slider(value.toFloat().coerceIn(control.min.toFloat(), control.max.toFloat()),
                                { set(it.roundToInt()) }, modifier = Modifier.weight(1f),
                                valueRange = control.min.toFloat()..control.max.toFloat())
                            OutlinedButton({ set(value + 1) }, enabled = value < control.max,
                                contentPadding = PaddingValues(6.dp)) { Text("+") }
                        }
                    }
                    if (patch.super16 && id == 22) Text(t("synth_root"), style = MaterialTheme.typography.bodySmall)
                    if (patch.super16 && id == 36) {
                        Text(t("synth_cents"), style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (cents in listOf(-100, -10, -1, 1, 10, 100)) {
                                val pitch = SynthPatch.tune(value, cents)
                                TextButton({ set(pitch) }, enabled = control.accepts(pitch) && pitch != value,
                                    contentPadding = PaddingValues(4.dp)) {
                                    Text((if (cents > 0) "+" else "") + cents)
                                }
                            }
                        }
                    }
                    if (id in changes && (live == null || control.accepts(original[id]))) TextButton({
                        if (live != null) set(original[id])
                        else changes = if (patch.super16 && id == 22) changes - 22 - 36
                            else original.adjust(changes, id, original[id])
                    }) { Text(t("synth_revert") + " · " + control.display(original[id])) }
                }
            }
        }
    }
}

@Composable private fun DetectedSlider(field: DetectedShrubField, value: Int, enabled: Boolean, set: (Int) -> Unit) {
    val range = field.range
    // Continuous parameters use their native scale. Index only sparse menus and unknown codes.
    val indexed = remember(field) {
        when {
            range == null -> field.choices.keys.sorted()
            range.options.isNotEmpty() -> range.options.keys.sorted()
            else -> null
        }
    }
    val options = remember(field) {
        val sources = range?.options?.takeIf { it.isNotEmpty() } ?: field.choices
        sources.keys.sortedBy { range?.position(it) ?: it }.map { it.toString() to sources.getValue(it) }
    }
    val position = indexed?.indexOf(value) ?: checkNotNull(range).position(value)
    val min = if (indexed != null) 0 else checkNotNull(range).min
    val max = indexed?.lastIndex ?: checkNotNull(range).max
    fun move(next: Int) = set(indexed?.get(next) ?: checkNotNull(range).code(next))
    val label = (if (value != field.value) "• " else "") + field.label
    val current = range?.options?.get(value) ?: field.choices[value] ?: position.toString()
    if (options.size > 1) {
        Choice(label, current, options, { set(it.toInt()) }, enabled = enabled, selectedId = value.toString())
    } else Text(label, style = MaterialTheme.typography.titleMedium)
    if (indexed == null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(min.toString(), style = MaterialTheme.typography.bodySmall)
            Text(position.toString(), color = LocalEkim.current.cyan, style = MaterialTheme.typography.titleMedium)
            Text(max.toString(), style = MaterialTheme.typography.bodySmall)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton({ move(position - 1) }, enabled = enabled && position > min,
            contentPadding = PaddingValues(6.dp)) { Text("−") }
        Slider(position.toFloat(), { move(it.roundToInt()) },
            modifier = Modifier.weight(1f).semantics {
                contentDescription = field.label
                stateDescription = if (indexed == null) position.toString() else current
            }, enabled = enabled, valueRange = min.toFloat()..max.toFloat(), steps = indexed?.let { it.size - 2 } ?: 0)
        OutlinedButton({ move(position + 1) }, enabled = enabled && position < max,
            contentPadding = PaddingValues(6.dp)) { Text("+") }
    }
}
