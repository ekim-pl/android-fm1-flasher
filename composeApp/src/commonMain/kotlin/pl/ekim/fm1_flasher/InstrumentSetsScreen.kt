package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.random.Random

internal data class SetSeed(val saved: LocalPackage? = null, val bank: SetBank? = null,
                            val profile: PanelMidiProfile? = null)
internal val LocalSetAction = staticCompositionLocalOf<(SetSeed) -> Unit> { {} }

@Composable internal fun SetAction(language: String, seed: SetSeed, label: String = "kit_add") {
    val open = LocalSetAction.current
    TextButton({ open(seed) }) { Text(resolveCoreText(msg(label), language)) }
}

private fun newId() = FirmwarePackage.sha256(Random.nextBytes(16)).take(32)
private fun LocalPackage.label() = "${entry.name} · ${entry.version} · ${entry.product} · ${entry.sourceId} · ${entry.sha256.take(10)}"
private fun SetBank.description() = "$format · $name" + (if (format == "INFEKT") " · ${'A' + source - 3}" else "") +
    " → ${label()} · ${hash.take(10)}"

@Composable internal fun InstrumentSetsScreen(state: AppSnapshot, language: String, backend: AppBackend,
    seed: SetSeed, back: () -> Unit, review: (String, CatalogEntry) -> Unit, panel: (FleetDevice) -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val sets = state.instrumentSets
    val latest = sets.asReversed().distinctBy { it.id }
    val idle = !state.busy && !state.flashing && !state.queueRunning
    val packages = state.revisionPackages().filter { FirmwareIdentity.fromProduct(it.entry.product)?.instrumentModel != null }
    val start = packages.firstOrNull { pack ->
        val id = FirmwareIdentity.fromProduct(pack.entry.product)
        seed.bank?.compatible(pack.entry) != false && (seed.profile == null ||
            id?.instrumentModel == seed.profile.model && id?.version == seed.profile.version)
    }
    var selected by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf<InstrumentSet?>(null) }
    var pending by remember { mutableStateOf<InstrumentSet?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val item = latest.find { it.id == selected }
    val profiles by produceState(emptyList<PanelMidiProfile>(), backend, selected) {
        value = backend.panel?.profiles?.load().orEmpty()
    }
    LaunchedEffect(sets, pending) {
        val saved = pending ?: return@LaunchedEffect
        if (sets.any { it.id == saved.id && it.revision == saved.revision }) {
            selected = saved.id
            draft = null
            pending = null
        }
    }
    fun create(from: InstrumentSet? = null, input: SetSeed = seed, hint: String = "") {
        val pack = input.saved ?: from?.saved ?: start ?: return
        val base = from ?: InstrumentSet(newId(), 0, "", "", hint, pack)
        draft = base.copy(revision = base.revision + 1, saved = pack,
            banks = base.banks + listOfNotNull(input.bank), profile = input.profile ?: base.profile)
    }
    fun leave() {
        when {
            draft != null -> { draft = null; pending = null }
            selected != null -> selected = null
            else -> back()
        }
    }
    val edit = draft
    key(edit?.id, item?.id, item?.revision) {
        SettingsPage(t("kit_title"), t("back"), ::leave, busy = state.busy,
            status = resolveCoreText(state.status, language)) {
            when {
                state.setsDamaged -> StatusNotice(t("kit_damaged"), NoticeTone.Warning)
                edit != null -> SetEditor(edit, packages, profiles, state, language, { draft = it }) {
                    pending = edit
                    backend.editSet(edit)
                }
                item != null -> {
                    Text("${item.name} · r${item.revision}", style = MaterialTheme.typography.titleLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton({ create(item, SetSeed()) }, enabled = idle) { Text(t("kit_revision")) }
                        TextButton({ draft = item.copy(id = newId(), revision = 1, name = item.name.take(94) + " 2") },
                            enabled = idle) { Text(t("kit_duplicate")) }
                        TextButton({ deleting = true }, enabled = idle) { Text(t("kit_delete")) }
                    }
                    val history = sets.filter { it.id == item.id }
                    var revision by remember { mutableStateOf(item.revision) }
                    val shown = history.single { it.revision == revision }
                    if (history.size > 1) Choice(item.name, "r$revision",
                        history.map { it.revision.toString() to "r${it.revision}" }, { revision = it.toInt() }, enabled = idle)
                    key(shown) {
                        SetSummary(shown, history, profiles, language)
                        SetCheck(shown, state, backend, language, review, panel)
                    }
                    if (deleting) AlertDialog(onDismissRequest = { deleting = false },
                        title = { Text(t("kit_delete")) }, text = { Text(t("kit_confirm")) },
                        confirmButton = { TextButton({
                            deleting = false
                            backend.editSet(item, true)
                        }, enabled = idle) { Text(t("kit_delete")) } },
                        dismissButton = { TextButton({ deleting = false }) { Text(t("cancel")) } })
                }
                else -> {
                    Text(t("kit_intro"))
                    seed.saved?.let { Text(it.label()) }
                    seed.bank?.let { Text(it.description()) }
                    seed.profile?.let { Text(it.name) }
                    if (start != null) Button({ create() }, enabled = idle) { Text(t("kit_new")) }
                    else StatusNotice(t("kit_empty"), NoticeTone.Warning)
                    if (seed == SetSeed()) {
                        val job = state.jobs.lastOrNull { it.outcome == JobOutcome.CONFIRMED }
                        if (job != null) packages.find { it.entry.key == job.packageKey && it.entry.sha256 == job.hash }?.let {
                            OutlinedButton({ create(input = SetSeed(saved = it), hint = job.alias.take(96)) }, enabled = idle) {
                                Text(t("kit_session") + " · " + job.alias)
                            }
                        }
                    }
                    latest.forEach { row ->
                        EkimCard {
                            Text("${row.name} · r${row.revision}", style = MaterialTheme.typography.titleMedium)
                            Text(row.saved.label())
                            if (row.hint.isNotBlank()) Text(row.hint)
                            TextButton({ selected = row.id }) { Text(t("kit_check")) }
                            if (seed != SetSeed()) TextButton({ create(row) }, enabled = idle &&
                                (seed.saved == null || FirmwareIdentity.fromProduct(seed.saved.entry.product)?.instrumentModel == row.model)) {
                                Text(t("kit_add"))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun SetEditor(item: InstrumentSet, packages: List<LocalPackage>, profiles: List<PanelMidiProfile>,
    state: AppSnapshot, language: String, update: (InstrumentSet) -> Unit, save: () -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    @Composable fun field(key: String, text: String, limit: Int, change: (String) -> Unit) {
        OutlinedTextField(text, { change(it.take(limit)) }, Modifier.fillMaxWidth(),
            label = { Text(t(key)) }, singleLine = limit < 100)
    }
    field("kit_name", item.name, 96) { update(item.copy(name = it)) }
    field("kit_hint", item.hint, 96) { update(item.copy(hint = it)) }
    field("kit_note", item.note, 2048) { update(item.copy(note = it)) }
    val files = packages.filter { item.revision == 1 || FirmwareIdentity.fromProduct(it.entry.product)?.instrumentModel == item.model }
    Choice("FWSC · r${item.revision}", item.saved.label(), files.mapIndexed { i, pack -> i.toString() to pack.label() },
        { update(item.copy(saved = files[it.toInt()])) })
    Text(item.entry.sha256, style = MaterialTheme.typography.bodySmall)
    val banks = (state.sounds.flatMap(SetBank::choices) + state.banks?.local.orEmpty().map(SetBank::dx))
        .filter { it.compatible(item.entry) }
    item.banks.forEachIndexed { index, bank ->
        EkimCard {
            Text(bank.description())
            Choice(t("banks_destination"), bank.label(), bank.destinations.map { it.toString() to bank.label(it) },
                { dest -> update(item.copy(banks = item.banks.mapIndexed { i, b -> if (i == index) b.copy(slot = dest.toInt()) else b })) })
            TextButton({ update(item.copy(banks = item.banks.filterIndexed { i, _ -> i != index })) }) { Text(t("kit_remove")) }
        }
    }
    if (banks.isNotEmpty()) Choice(t("kit_bank"), "—", banks.mapIndexed { i, bank -> i.toString() to bank.description() },
        { key ->
            val bank = banks[key.toInt()]
            val slot = bank.destinations.firstOrNull { dest -> item.banks.none { it.slot == dest } } ?: 0
            update(item.copy(banks = item.banks + bank.copy(slot = slot)))
        })
    val options = profiles.filter(item::accepts)
    if (options.isNotEmpty() || item.profile != null) Choice(t("panel_profiles"), item.profile?.name ?: "—",
        listOf("-1" to "—") + options.mapIndexed { i, p -> i.toString() to "${p.name} · ${p.firmware}" },
        { update(item.copy(profile = options.getOrNull(it.toInt()))) })
    item.profile?.let { ProfileChanges(it, options.firstOrNull(it::sameKey), language) }
    val block = state.installBlock(item.entry)
    val valid = runCatching { item.validate() }.isSuccess && files.any { RecoveryFile(item.entry).matches(it.entry) } &&
        item.banks.all { it.copy(slot = 0) in banks }
    if (block != null) StatusNotice(resolveCoreText(block, language), NoticeTone.Warning)
    if (!valid && item.name.isNotBlank()) StatusNotice(t("kit_invalid"), NoticeTone.Warning)
    Button(save, enabled = valid && block == null && !state.busy && !state.queueRunning && !state.flashing) {
        Text(t(if (item.revision == 1) "dx_save" else "kit_revision") + " · r${item.revision}")
    }
}

@Composable private fun ProfileChanges(old: PanelMidiProfile, current: PanelMidiProfile?, language: String) {
    if (current == null || current == old) return
    Text(resolveCoreText(msg("kit_diff"), language))
    for (id in old.bindings.keys + current.bindings.keys) {
        if (old.bindings[id] != current.bindings[id]) Text("$id · ${old.bindings[id] ?: "—"} → ${current.bindings[id] ?: "—"}",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun SetSummary(item: InstrumentSet, history: List<InstrumentSet>, profiles: List<PanelMidiProfile>, language: String) {
    EkimCard {
        Text(item.saved.label())
        Text(item.entry.sha256, style = MaterialTheme.typography.bodySmall)
        if (item.hint.isNotBlank()) Text(item.hint)
        if (item.note.isNotBlank()) Text(item.note)
        item.banks.forEach { Text(it.description() + "\n" + it.hash, style = MaterialTheme.typography.bodySmall) }
        item.profile?.let { p ->
            Text("MIDI · ${p.name} · ${p.firmware} · ${p.version}\n${item.profileHash}", style = MaterialTheme.typography.bodySmall)
            ProfileChanges(p, profiles.find(p::sameKey), language)
        }
    }
    if (history.size < 2) return
    val others = history.filter { it != item }
    var other by remember { mutableStateOf<InstrumentSet?>(null) }
    Choice(resolveCoreText(msg("kit_compare"), language), other?.let { "r${it.revision}" } ?: "—",
        others.map { it.revision.toString() to "r${it.revision}" }, { id -> other = others.single { it.revision.toString() == id } })
    other?.let { old ->
        EkimCard {
            @Composable fun diff(before: String?, after: String?) {
                if (before != after) Text("${before ?: "—"} → ${after ?: "—"}", style = MaterialTheme.typography.bodySmall)
            }
            Text("r${old.revision} → r${item.revision}")
            diff(old.name, item.name)
            diff(old.hint, item.hint)
            diff(old.note, item.note)
            diff(old.saved.label(), item.saved.label())
            diff(old.entry.key, item.entry.key)
            diff(old.entry.sha256, item.entry.sha256)
            for (slot in (old.banks + item.banks).map { it.slot }.distinct()) {
                diff(old.banks.find { it.slot == slot }?.description(), item.banks.find { it.slot == slot }?.description())
            }
            diff(old.profile?.name, item.profile?.name)
            diff(old.profileHash, item.profileHash)
            old.profile?.let { ProfileChanges(it, item.profile, language) }
        }
    }
}
