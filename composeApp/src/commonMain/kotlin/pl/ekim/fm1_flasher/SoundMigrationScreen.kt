package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private val mappingsSaver = listSaver<Map<Int, Int?>, Int>(
    save = { map -> map.flatMap { listOf(it.key, it.value ?: -1) } },
    restore = { values -> values.chunked(2).associate { it.first() to it.last().takeIf { to -> to >= 0 } } },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SoundMigrationScreen(state: AppSnapshot, language: String, backend: AppBackend, close: () -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    fun label(copy: SoundBank) = copy.name + " · " + copy.id.take(8)
    fun letter(bank: Int) = ('A' + (bank - 3)).toString()
    val copies = remember(state.sounds) { state.sounds.filter(SoundMigration::supports) }
    var sourceId by rememberSaveable { mutableStateOf(copies.firstOrNull()?.id) }
    val source = copies.singleOrNull { it.id == sourceId }
    val targets = copies.filterNot { it.id == sourceId }
    var targetId by rememberSaveable(sourceId) { mutableStateOf(targets.firstOrNull()?.id) }
    val target = targets.singleOrNull { it.id == targetId }
    var review by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf<String?>(null) }
    val idle = !state.busy && !state.queueRunning && !state.flashing
    LaunchedEffect(state.recentSound, state.busy, saving) {
        // The service posts its busy state asynchronously, possibly after the click recomposes.
        if (saving != null && !state.busy && state.recentSound != null && state.recentSound != saving) close()
    }
    fun back() { if (review) review = false else close() }
    SettingsPage(t("sm_title"), t("back"), ::back, scroll = null, busy = state.busy,
        status = resolveCoreText(state.status, language)) {
        if (source == null || target == null) {
            Text(t("sm_need"))
            return@SettingsPage
        }
        val sourceBanks = source.voices.keys.map { it / 128 }.distinct().sorted()
        var from by rememberSaveable(sourceId) { mutableIntStateOf(sourceBanks.first()) }
        var to by rememberSaveable(targetId) { mutableIntStateOf(target.voices.keys.min() / 128) }
        val voices = SoundMigration.slots(from).filter { it in source.voices }
        var selected by rememberSaveable(sourceId, from) { mutableStateOf(emptyList<Int>()) }
        var overrides by rememberSaveable(sourceId, targetId, from, to, selected, stateSaver = mappingsSaver) {
            mutableStateOf(emptyMap<Int, Int?>())
        }
        var name by rememberSaveable(targetId) { mutableStateOf(target.name.take(90) + " 2") }
        val plan = remember(source, target, from, to, selected, overrides) {
            SoundMigration.plan(source, target, from, to, selected.toSet(), overrides)
        }
        val free = plan.available(target)
        val empty = SoundMigration.slots(to).count { it !in target.voices }
        val enabled = idle
        key(review) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!review) {
                    item {
                        Text(SoundMigration.CODEC, style = MaterialTheme.typography.titleMedium)
                        Text(t("sm_help"), style = MaterialTheme.typography.bodySmall)
                    }
                    item {
                        Choice(t("sm_source"), label(source), copies.map { it.id to label(it) },
                            { sourceId = it }, enabled = enabled, selectedId = source.id)
                        Choice(t("sm_from"), letter(from), sourceBanks.map { it.toString() to letter(it) },
                            { from = it.toInt() }, enabled = enabled)
                    }
                    item {
                        Choice(t("sm_target"), label(target), targets.map { it.id to label(it) },
                            { targetId = it }, enabled = enabled, selectedId = target.id)
                        Choice(t("sm_to"), letter(to), (3..8).map { it.toString() to letter(it) },
                            { to = it.toInt() }, enabled = enabled)
                        Text(t("sm_free") + " · $empty / 128")
                        if (empty == 0) StatusNotice(t("sm_full"), NoticeTone.Warning)
                    }
                    item {
                        TextButton({ selected = if (selected.size == voices.size) emptyList() else voices },
                            enabled = enabled) { Text(t(if (selected.size == voices.size) "sm_none" else "sm_all")) }
                    }
                    items(voices, key = { it }) { at ->
                        val checked = at in selected
                        Row(Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox) {
                            selected = if (it) selected + at else selected - at
                        }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, null)
                            Text(source.position(at) + " · " + source.voices.getValue(at).name)
                        }
                    }
                } else {
                    item {
                        Text(label(source) + " · " + letter(from) + " → " + label(target) + " · " + letter(to))
                        Text(t("sm_details"), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(name, { name = it.take(96) }, label = { Text(t("sm_name")) },
                            singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
                        Text(t("sm_occupied") + " · " + plan.conflicts + "   " + t("sm_free") + " · " + free.size)
                        if (plan.conflicts > 1) FlowRow {
                            if (free.isNotEmpty()) TextButton({
                                overrides = overrides + plan.resolveOccupied(target, skip = false)
                            }, enabled = enabled) { Text(t("sm_fill")) }
                            TextButton({
                                overrides = overrides + plan.resolveOccupied(target, skip = true)
                            }, enabled = enabled) { Text(t("sm_skip_all")) }
                        }
                        if (overrides.isNotEmpty()) TextButton({ overrides = emptyMap() }, enabled = enabled) {
                            Text(t("sm_reset"))
                        }
                    }
                    items(plan.rows.sortedByDescending { it.occupied }, key = { it.from }) { row ->
                        val at = row.from
                        val dest = row.to
                        EkimCard {
                            Text(source.position(at) + " · " + source.voices.getValue(at).name +
                                " → " + (dest?.let(target::position) ?: t("sm_skip")), style = MaterialTheme.typography.titleMedium)
                            if (row.occupied && dest != null) StatusNotice(t("sm_occupied") + " · " +
                                target.voices.getValue(dest).name, NoticeTone.Warning)
                            row.duplicate?.let { Text(t("sm_duplicate") + " · " + target.position(it)) }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (dest != null) TextButton({ overrides = overrides + (at to null) }, enabled = enabled) {
                                    Text(t("sm_skip"))
                                }
                                if (row.occupied && free.isNotEmpty()) {
                                    val next = free.firstOrNull { it > (dest ?: 0) } ?: free.first()
                                    FilledTonalButton({ overrides = overrides + (at to next) }, enabled = enabled) {
                                        Text(t("sm_move") + " " + target.position(next))
                                    }
                                }
                            }
                            if (free.isNotEmpty()) Choice(t("sm_move"), dest?.let(target::position) ?: "—",
                                free.map { it.toString() to target.position(it) },
                                { overrides = overrides + (at to it.toInt()) }, enabled = enabled)
                            else if (row.occupied) Text(t("sm_full"))
                        }
                    }
                }
            }
        }
        if (review) {
            Text(t("sm_result") + " · ${plan.moved} / ${selected.size}")
            Button({
                saving = state.recentSound.orEmpty()
                backend.migrateSounds(plan, name.trim())
            }, enabled = enabled && plan.ready && name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text(t("sm_save"))
            }
        } else Button({ review = true }, enabled = enabled && selected.isNotEmpty() && empty > 0,
            modifier = Modifier.fillMaxWidth()) { Text(t("sm_review") + " · " + selected.size) }
    }
}
