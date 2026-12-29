package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal fun packSettings(settings: Map<Int, Int>) =
    settings.entries.flatMap { listOf(it.key, it.value) }.toIntArray()

internal fun unpackSettings(data: IntArray) =
    data.indices.step(2).associate { data[it] to data[it + 1] }

@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun SynthEditor(title: String, original: SynthPatch, language: String, enabled: Boolean,
                                     close: () -> Unit, live: LivePatch? = null,
                                     send: (Int, Int) -> Unit = { _, _ -> }, liveActions: (@Composable () -> Unit)? = null,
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
    val controls = remember(live, patch.controls) { live?.controls(patch) ?: patch.controls }
    var section by rememberSaveable { mutableStateOf(controls.first().section) }
    var leaving by remember { mutableStateOf(false) }
    fun leave() { if (live != null || changes.isEmpty()) close() else leaving = true }
    BackHandler { leave() }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text(t("sound_leave")) },
        confirmButton = { TextButton(close) { Text(t("sound_discard")) } },
        dismissButton = { TextButton({ leaving = false }) { Text(t("cancel")) } })
    val sections = remember(controls) { controls.map { it.section }.distinct() }
    val groups = rememberLazyListState()
    val list = rememberLazyListState()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (liveActions != null) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ leave() }) { Text(t("live_close")) }
            liveActions()
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ leave() }) { Text(t("cancel")) }
            Spacer(Modifier.weight(1f))
            Button({ apply(changes) }, enabled = enabled && changes.isNotEmpty()) {
                Text(t("synth_apply") + " · " + changes.size)
            }
        }
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        LazyRow(state = groups, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(sections) { item ->
                val edited = controls.any { it.section == item && it.id in changes }
                LibraryChip((if (edited) "• " else "") + item, section == item) {
                    if (section != item) {
                        section = item
                        list.requestScrollToItem(0)
                    }
                }
            }
        }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(t(if (live == null) "synth_help" else if (original.jpt8 || original.isJr106) "smk_live_help" else "live_help"), style = MaterialTheme.typography.bodySmall)
                if (live == null && changes.isNotEmpty()) TextButton({ changes = emptyMap() }) { Text(t("synth_reset")) }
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
