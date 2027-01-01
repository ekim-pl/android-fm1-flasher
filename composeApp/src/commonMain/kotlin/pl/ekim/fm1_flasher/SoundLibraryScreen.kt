package pl.ekim.fm1_flasher

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

internal fun LazyListScope.soundCopies(state: AppSnapshot, language: String, copies: List<SoundBank>,
                                      device: FleetDevice?, query: String, search: (String) -> Unit,
                                      edit: (String) -> Unit, backend: AppBackend, family: BankFamily, migrate: () -> Unit) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val idle = !state.busy && !state.queueRunning && !state.flashing
    val canSend = device != null && state.jobs.none {
        it.deviceId == device.id && it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING)
    }
    val matches = copies.filter { bank ->
        bank.name.contains(query, true) || bank.voices.values.any { it.name.contains(query, true) }
    }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("dx_copies") + " · ${matches.size}", style = MaterialTheme.typography.titleLarge)
            if (family == BankFamily.INFEKT) {
                val enough = copies.count(SoundMigration::supports) >= 2
                FilledTonalButton(migrate, enabled = idle && enough) { Text(t("sm_title")) }
                if (!enough) Text(t("sm_need"), style = MaterialTheme.typography.bodySmall)
            } else if (copies.isNotEmpty() && !family.smkEditor) {
                Text(t(if (family == BankFamily.SHRUB) "sm_shrub" else "sm_super"), style = MaterialTheme.typography.bodySmall)
            }
            if (copies.isEmpty()) Text(t(if (family.smkEditor) "jpt8_empty" else "sound_empty")) else {
                OutlinedTextField(query, { search(it.take(96)) }, label = { Text(t("sound_search")) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                if (matches.isEmpty()) Text(t("dx_none"))
            }
        }
    }
    items(matches, key = { it.id }) { bank ->
        var deleting by remember { mutableStateOf(false) }
        var expanded by rememberSaveable { mutableStateOf(false) }
        val sounds = bank.voices.filterValues { it.name.contains(query, true) }.ifEmpty { bank.voices }
        EkimCard {
            Text(bank.name, style = MaterialTheme.typography.titleMedium)
            Text(t("banks_count", bank.voices.size) + " · " + bank.id.take(6), style = MaterialTheme.typography.labelMedium)
            if (bank.missingTables.isNotEmpty()) StatusNotice(t("sm_missing") + " · " +
                bank.missingTables.sorted().joinToString(), NoticeTone.Warning)
            if (bank.jr106) Text(if (bank.singlePreset) ".json · 1" else ".json · U11–U48", style = MaterialTheme.typography.labelMedium)
            if (bank.jpt8) Text(if (bank.singlePreset) ".jpt8" else ".json · 64", style = MaterialTheme.typography.labelMedium)
            if (bank.shrub) Text(if (bank.singlePreset) ".shrub" else ".shrubbank · 128", style = MaterialTheme.typography.labelMedium)
            if (sounds.isNotEmpty()) Text(sounds.entries.take(if (expanded) sounds.size else 4).joinToString("\n") { (index, voice) ->
                bank.position(index) + "  " + voice.name.ifBlank { "—" }
            }, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (sounds.size > 4) TextButton({ expanded = !expanded }) { Text(t(if (expanded) "dx_close" else "dx_info")) }
                if (bank.shrub) Text(t("kit_shrub"), style = MaterialTheme.typography.bodySmall)
                else if (!bank.firmware.smkEditor) SetBank.choices(bank).firstOrNull()?.let { SetAction(language, SetSeed(bank = it)) }
                FilledTonalButton({ edit(bank.id) }, enabled = idle) { Text(t("dx_edit")) }
                OutlinedButton({ backend.perform(AppAction(AppActionKind.SAVE_BANKS, bank.id)) }, enabled = idle) {
                    Text(t("dx_export"))
                }
                OutlinedButton({ backend.perform(AppAction(AppActionKind.PREVIEW_SOUND, bank.id, checkNotNull(device).id)) },
                    enabled = idle && canSend) { Text(t(if (bank.jr106) "jr106_send" else if (bank.jpt8) "jpt8_send" else "sound_send")) }
                TextButton({ deleting = true }, enabled = idle) { Text(t("sound_remove")) }
            }
        }
        if (deleting) AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(bank.name) }, text = {
                val affected = state.instrumentSets.filter { row -> row.banks.any { it.id == bank.id } }
                Column {
                    Text(t("sound_confirm"))
                    if (affected.isNotEmpty()) StatusNotice(t("kit_affected") + "\n" +
                        affected.joinToString("\n") { "${it.name} · r${it.revision}" }, NoticeTone.Warning)
                }
            },
            confirmButton = { TextButton({
                deleting = false
                backend.perform(AppAction(AppActionKind.REMOVE_SOUND, bank.id))
            }, enabled = idle) { Text(t("sound_remove")) } },
            dismissButton = { TextButton({ deleting = false }) { Text(t("cancel")) } },
        )
    }
}

@Composable internal fun SoundEditor(base: SoundBank, state: AppSnapshot, language: String,
                                     backend: AppBackend, settings: () -> Unit, close: () -> Unit) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val sources = state.sounds.filter { it.firmware == base.firmware }
    var edits by rememberSaveable(base.id, stateSaver = listSaver<List<SoundEdit>, Any>(
        save = { list -> list.flatMap { listOf(it.kind.name, it.to, it.from, it.value, packSettings(it.parameters)) } },
        restore = { list -> list.chunked(5).map { SoundEdit(SoundEditKind.valueOf(it[0] as String),
            it[1] as Int, it[2] as Int, it[3] as String, unpackSettings(it[4] as IntArray)) } }
    )) { mutableStateOf(emptyList()) }
    val draft = remember(base, sources, edits) { SoundDraft(base, sources, edits) }
    var sourceId by rememberSaveable { mutableStateOf(base.id) }
    val source = sources.singleOrNull { it.id == sourceId } ?: base
    val own = source == base
    val input = if (own) draft.voices else source.voices
    var picked by rememberSaveable { mutableIntStateOf(base.voices.keys.firstOrNull() ?: 0) }
    val from = picked.takeIf { it in input } ?: input.keys.minOrNull()
    var to by rememberSaveable { mutableIntStateOf(base.voices.keys.firstOrNull() ?: 0) }
    val selected = draft.voices[to]
    var rename by rememberSaveable(to, selected) { mutableStateOf(selected?.name.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(base.name.take(90) + " 2") }
    var leaving by remember { mutableStateOf(false) }
    var savingAfter by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.sounds.firstOrNull()?.id, savingAfter, state.busy) {
        if (savingAfter != null && state.sounds.firstOrNull()?.id != savingAfter) close()
    }
    fun leave() { if (edits.isEmpty() && name == base.name.take(90) + " 2") close() else leaving = true }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text(t("sound_leave")) },
        confirmButton = { TextButton(close) { Text(t("sound_discard")) } },
        dismissButton = { TextButton({ leaving = false }) { Text(t("cancel")) } })
    val enabled = !state.busy && edits.size < 256
    fun label(bank: SoundBank, index: Int, voice: SoundVoice?) =
        bank.position(index) + " · " + voice?.name.orEmpty().ifBlank { "—" }
    var synthesis by rememberSaveable { mutableStateOf(false) }
    if (synthesis && selected != null) {
        SynthEditor(label(base, to, selected), selected.synth, language, enabled, { synthesis = false }, slotOverhead = selected.size) {
            edits = edits + SoundEdit(SoundEditKind.SYNTH, to, parameters = it)
            synthesis = false
        }
        return
    }
    val options = remember(draft) { base.addresses.map { it.toString() to label(base, it, draft.voices[it]) } }
    val sourceOptions = remember(source, input) { input.keys.sorted().map { it.toString() to label(source, it, input[it]) } }
    fun title(item: SoundBank) = if (item == base) t("sound_draft") else item.name + " · " + item.id.take(6)
    BankEditorPage(base.name, state, language, settings, ::leave) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!base.singlePreset) item { Text(t("sound_hint"), style = MaterialTheme.typography.bodySmall) }
            item {
                EkimCard {
                    if (!base.singlePreset) {
                        Choice(t("dx_source"), title(source), sources.map { it.id to title(it) }, {
                            sourceId = it
                            picked = -1
                        })
                        Choice(t("dx_from"), from?.let { label(source, it, input[it]) } ?: "—",
                            sourceOptions, { picked = it.toInt() }, enabled = input.isNotEmpty())
                        Choice(t("dx_to"), label(base, to, selected), options, { to = it.toInt() })
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button({ edits = edits + SoundEdit(SoundEditKind.COPY, to, checkNotNull(from), source.id) },
                                enabled = enabled && from != null && (!own || from != to)) { Text(t("dx_copy")) }
                            OutlinedButton({ edits = edits + SoundEdit(SoundEditKind.SWAP, to, checkNotNull(from)) },
                                enabled = enabled && own && from != null && from != to) { Text(t("sound_swap")) }
                            TextButton({ edits = edits + SoundEdit(SoundEditKind.CLEAR, to) },
                                enabled = enabled && selected != null) { Text(t("sound_clear")) }
                        }
                    }
                    if (selected == null && (base.shrub || base.jr106) && !base.singlePreset) {
                        Button({ edits = edits + SoundEdit(SoundEditKind.INIT, to) }, enabled = enabled) { Text(t("shrub_init")) }
                    }
                    if (selected != null) {
                        FilledTonalButton({ synthesis = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                            Text(t("synth_parameters") + " · " + base.position(to))
                        }
                        OutlinedTextField(rename, { rename = it.filter { ch -> ch.code in 32..126 }.take(base.nameLimit) },
                            label = { Text(t("sound_name", base.nameLimit)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        TextButton({ edits = edits + SoundEdit(SoundEditKind.RENAME, to, value = rename.trim()) },
                            enabled = enabled && rename.isNotBlank() && rename.trim() != selected.name) { Text(t("sound_rename")) }
                    }
                    TextButton({ edits = edits.dropLast(1) }, enabled = !state.busy && edits.isNotEmpty()) { Text(t("dx_undo")) }
                }
            }
            item {
                EkimCard {
                    Text(t("banks_count", draft.voices.size))
                    if (!base.infekt && !base.jr106) Text("${draft.bytes} / ${draft.limit} B")
                    if (!draft.valid) StatusNotice(t(if (base.shrub) "shrub_size" else if (draft.voices.isEmpty()) "sound_empty_bank" else "sound_over"), NoticeTone.Warning)
                    if (edits.size >= 256) Text(t("sound_limit"))
                    if ((base.shrub || base.firmware.smkEditor) && !base.singlePreset && selected != null) {
                        OutlinedButton({
                            backend.perform(AppAction(AppActionKind.EDIT_SOUND, base.id, base.name,
                                soundEdits = edits, presetSlot = to))
                        }, enabled = draft.valid && !state.busy && !state.queueRunning) {
                            Text(t(if (base.jr106) "jr106_extract" else if (base.jpt8) "jpt8_extract" else "shrub_extract") + " · " + base.position(to))
                        }
                    }
                    OutlinedTextField(name, { name = it.take(96) }, label = { Text(t("dx_name")) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    PrimaryAction(t("dx_new"), draft.valid && name.isNotBlank() && !state.busy && !state.queueRunning) {
                        savingAfter = state.sounds.first().id
                        backend.perform(AppAction(AppActionKind.EDIT_SOUND, base.id, name, soundEdits = edits))
                    }
                }
            }
            items(options) { (key, text) ->
                val index = key.toInt()
                val modified = base.voices[index] != draft.voices[index]
                Text((if (modified) "• " else "") + text, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.fillMaxWidth().clickable { to = index }.padding(vertical = 5.dp),
                    color = if (modified || index == to) LocalEkim.current.cyan else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
