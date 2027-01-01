package pl.ekim.fm1_flasher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val modules = listOf("EMPTY", "HYPER/DIM", "DISTORTION", "FLANGER", "PHASER", "CHORUS",
    "DELAY", "COMPRESSOR", "REVERB", "EQ", "FILTER", "PUMP", "AUX INPUT", "MERGE")

@Composable internal fun ShrubGroupEditor(
    groups: List<ShrubGroup>, changes: Map<Int, Int>, enabled: Boolean, roomForPoint: Boolean, t: (String) -> String,
    replace: (original: ShrubGroup, next: ShrubGroup) -> Unit,
    edit: (key: Int, initial: Int, value: Int) -> Unit,
) {
    var selected by rememberSaveable { mutableIntStateOf(groups.first().id) }
    val original = groups.first { it.id == selected }
    val current = original.updated(changes)
    fun title(group: ShrubGroup): String {
        val label = when {
            group.rack -> "FX · 1–7"
            group.drawing -> "LFO ${group.id - 329} · " + t("shrub_shape")
            else -> (if (group.id == 149) "OSC A" else "OSC B") + " · " + t("shrub_harmonics")
        }
        return if (changes.keys.any(group::owns)) "• $label" else label
    }
    val resized = original.replacedBy(changes)
    fun set(index: Int, value: Int) {
        if (value == current.values[index]) return
        if (resized) replace(original, current.updated(mapOf(current.key(index) to value)))
        else edit(original.key(index), original.values[index], value)
    }
    EkimCard {
        if (groups.size > 1) Choice(t("shrub_detected"), title(original),
            groups.map { it.id.toString() to title(it) }, { selected = it.toInt() }, selectedId = selected.toString())
        else Text(title(original), style = MaterialTheme.typography.titleMedium)
        key(selected) {
            var cursor by rememberSaveable { mutableIntStateOf(0) }
            val index = if (current.drawing) cursor.coerceIn(0, current.pointCount - 1) else cursor
            if (current.rack) {
                val slots = current.slots()
                val rows = slots.mapIndexed { i, module -> i.toString() to "${i + 1} · ${modules[module]}" }
                Choice(t("shrub_slot"), rows[index].second, rows, { cursor = it.toInt() }, selectedId = index.toString())
                Choice(t("shrub_effect"), modules[slots[index]], modules.take(12).mapIndexed { i, name -> i.toString() to name },
                    { set(0, current.assign(index, it.toInt())) }, enabled = enabled && slots[index] <= 11,
                    selectedId = slots[index].toString())
                Text(t("shrub_swap"), style = MaterialTheme.typography.bodySmall)
                if (original.key(0) in changes) TextButton({ set(0, original.values.single()) }, enabled = enabled) {
                    Text(t("synth_revert") + " · FX")
                }
            } else {
                val data = current.values
                val count = if (current.drawing) data.size / 3 else 24
                val label = t(if (current.drawing) "shrub_point" else "shrub_harmonic")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    OutlinedButton({ cursor = index - 1 }, enabled = index > 0) { Text("‹") }
                    Text("$label ${index + 1} / $count", style = MaterialTheme.typography.titleSmall)
                    OutlinedButton({ cursor = index + 1 }, enabled = index < count - 1) { Text("›") }
                }
                GroupPreview(current, index)
                if (current.drawing) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton({
                            replace(original, current.insertAfter(index))
                            cursor = index + 1
                        }, enabled = enabled && roomForPoint && count < ShrubGroup.MAX_POINTS && index < count - 1) {
                            Text(t("shrub_add_point"))
                        }
                        OutlinedButton({
                            replace(original, current.removePoint(index))
                            cursor = index - 1
                        }, enabled = enabled && index in 1 until count - 1) {
                            Text(t("shrub_remove_point"))
                        }
                        if (current.values != original.values) TextButton({
                            replace(original, original)
                            cursor = 0
                        }, enabled = enabled) { Text(t("shrub_restore_shape")) }
                    }
                    if (!roomForPoint && count < ShrubGroup.MAX_POINTS)
                        Text(t("shrub_point_full"), style = MaterialTheme.typography.bodySmall)
                }
                @Composable fun field(i: Int, name: String, min: Int = 0, max: Int = 255) {
                    val value = data[i]
                    val initial = if (resized) value else original.values[i]
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f))
                        if (value != initial) TextButton({ set(i, initial) }, enabled = enabled && initial in min..max) {
                            Text(t("synth_revert"))
                        }
                        Text(value.toString(), color = LocalEkim.current.cyan)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton({ set(i, value - 1) }, enabled = enabled && value > min) { Text("−") }
                        Slider(value.toFloat(), { set(i, it.roundToInt()) },
                            modifier = Modifier.weight(1f).semantics {
                                contentDescription = "$label ${index + 1} · $name"
                                stateDescription = value.toString()
                            }, enabled = enabled && min < max, valueRange = min.toFloat()..maxOf(min + 1, max).toFloat())
                        OutlinedButton({ set(i, value + 1) }, enabled = enabled && value < max) { Text("+") }
                    }
                }
                if (current.drawing) {
                    val i = index * 3
                    if (index in 1 until count - 1) field(i, "X", data[i - 3], data[i + 3])
                    field(i + 1, "Y", max = 65535)
                    if (index < count - 1) field(i + 2, t("shrub_curve"))
                } else {
                    field(index, t("shrub_level"))
                    field(index + 24, t("shrub_phase"))
                }
            }
        }
    }
}

@Composable private fun GroupPreview(group: ShrubGroup, selected: Int) {
    val accent = LocalEkim.current.cyan
    val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val data = group.values
    Canvas(Modifier.fillMaxWidth().height(78.dp).padding(5.dp)) {
        if (group.drawing) {
            // Connect the actual control points. The firmware interpolates the bends.
            val points = data.chunked(3).map { Offset(it[0] / 65535f * size.width, (1 - it[1] / 65535f) * size.height) }
            points.zipWithNext { a, b -> drawLine(muted, a, b, 1.5.dp.toPx()) }
            points.forEach { drawCircle(muted, 2.dp.toPx(), it) }
            drawCircle(accent, 4.dp.toPx(), points[selected])
        } else {
            val width = size.width / 24
            repeat(24) { i ->
                val height = maxOf(2.dp.toPx(), data[i] / 255f * size.height)
                drawRect(if (i == selected) accent else muted, Offset(i * width, size.height - height), Size(width * .78f, height))
            }
        }
    }
}
