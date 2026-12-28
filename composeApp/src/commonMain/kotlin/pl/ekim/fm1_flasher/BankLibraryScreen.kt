package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.unit.dp

internal fun number(i: Int) = (i + 1).toString().padStart(2, '0')

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun BankLibraryScreen(state: AppSnapshot, language: String, backend: AppBackend, bankPort: String?) {
    val view = state.banks ?: return
    fun t(key: String) = resolveCoreText(msg("dx_$key"), language)
    val enabled = !state.busy
    val initialPort = bankPort ?: state.ports.singleOrNull()?.id
    var picked by key(bankPort) { rememberSaveable { mutableStateOf<String?>(null) } }
    val port = picked ?: initialPort
    val identified = state.fleet.singleOrNull { it.endpoint != null && it.bankPortId(state.isIos) == port }
    var choice by key(bankPort) { rememberSaveable { mutableStateOf<BankFamily?>(null) } }
    val family = if (state.isIos) BankFamily.DX7 else choice ?: BankFamily.identify(identified)
    val copies = state.sounds.filter { it.firmware == family.pack }
    var migrating by rememberSaveable { mutableStateOf(false) }
    if (migrating) {
        SoundMigrationScreen(state, language, backend) { migrating = false }
        return
    }
    var editingSound by rememberSaveable { mutableStateOf<String?>(null) }
    val edited = state.sounds.singleOrNull { it.id == editingSound }
    if (edited != null) {
        SoundEditor(edited, state, language, backend) { editingSound = null }
        return
    }
    var soundQuery by rememberSaveable(family) { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf(view.query) }
    var filter by rememberSaveable { mutableIntStateOf(view.filter) }
    var baselineId by rememberSaveable { mutableStateOf<String?>(null) }
    val baseline = view.sets.singleOrNull { it.id == baselineId }
    val local = view.local.associateBy { it.id }
    var selectedSlots by rememberSaveable(stateSaver = listSaver<Map<BankSlot, String>, String>(
        save = { map -> BankSlot.entries.map { map[it].orEmpty() } },
        restore = { ids -> BankSlot.entries.zip(ids).toMap().filterValues { it.isNotBlank() } }
    )) { mutableStateOf(emptyMap()) }
    val slots = selectedSlots.filterValues { it in local }
    var name by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf("") }
    var factory by remember { mutableStateOf(false) }
    var requested by remember { mutableStateOf<List<BankSlot>>(emptyList()) }
    LaunchedEffect(view.local, requested, state.busy) {
        if (requested.isNotEmpty() && !state.busy) {
            val assigned = requested.mapNotNull { slot ->
                val key = "factory/$slot"
                view.local.find { it.source == key && it.sha256 == view.catalog.singleOrNull { entry -> entry.key == key }?.sha256 }
                    ?.let { slot to it.id }
            }.toMap()
            if (assigned.size == requested.size) {
                selectedSlots = assigned
                name = "FM-1 · KingParamount"
                requested = emptyList()
            }
        }
    }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    local[editing]?.takeIf { view.voices[it.id]?.size == 32 }?.let { target ->
        BackHandler { editing = null }
        VoiceEditor(target, state, language, backend) { editing = null }
        return
    }
    val choices = view.local.map { it.id to "${it.name} · ${it.sha256.take(8)}" }
    fun select(index: Int, search: String) {
        filter = index
        query = search.take(128)
        backend.bank(BankAction(BankOp.FILTER, index.toString(), query))
    }
    fun action(op: BankOp, id: String = "") = backend.bank(BankAction(op, id))
    val entries = view.catalog.associateBy { it.key }
    val rows = view.local.map { ref -> ref to entries[ref.source]?.takeIf { it.sha256 == ref.sha256 && it.revision == ref.revision } } +
        view.catalog.filter { entry -> view.local.none { it.source == entry.key && it.revision == entry.revision && it.sha256 == entry.sha256 } }.map { null to it }
    val filtered = rows.filter { (ref, entry) ->
        val key = entry?.key ?: ref!!.id
        val visible = when (filter) {
            1 -> key in view.favorites
            2 -> ref != null && ref.source.isNotEmpty()
            3 -> ref != null && ref.source.isEmpty()
            else -> true
        }
        visible && (query.isBlank() || listOfNotNull(ref?.name, ref?.provenance, entry?.name, entry?.author, entry?.tags)
            .any { it.contains(query, true) } || (ref != null && view.matches(ref, query).isNotEmpty()))
    }
    val matchingSets = if (filter == 3) view.sets.filter { it.name.contains(query, true) } else emptyList()
    val shownCount = filtered.size + matchingSets.size
    val totalCount = rows.size + if (filter == 3) view.sets.size else 0
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            BankFilePanel(state, language, backend, family, { choice = it }, port, { picked = it; choice = null })
        }
        if (family != BankFamily.DX7) {
            soundCopies(state, language, copies, identified?.takeIf { family.pack?.candidate(it.identity) == true },
                soundQuery, { soundQuery = it }, { editingSound = it }, backend, family) { migrating = true }
            return@LazyColumn
        }
        if (state.experimental) item { BankTransferPanel(state, language, backend, slots, port) }
        item {
            LibraryHeading(t("banks"), shownCount, totalCount, t("banks") + " $shownCount / $totalCount")
            if (filter == 3 && !state.isIos) Text(resolveCoreText(msg("sm_dx"), language), style = MaterialTheme.typography.bodySmall)
            if (view.catalogError) StatusNotice(t("catalog_error"), NoticeTone.Error)
            OutlinedTextField(query, { select(filter, it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("search")) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("catalog", "stars", "local", "copies").forEachIndexed { index, key ->
                    LibraryChip(t(key), filter == index) { select(index, query) }
                }
            }
            OutlinedButton({ factory = !factory }, enabled = enabled) { Text(t("restore")) }
            if (factory) {
                Text(t("factory"), style = MaterialTheme.typography.titleMedium)
                Text(t("recover"))
                FlowRow {
                    (BankSlot.entries.map { listOf(it) } + listOf(BankSlot.entries.toList())).forEach { group ->
                        val ready = group.all { slot -> view.local.any { it.source == "factory/$slot" } }
                        TextButton({
                            selectedSlots = emptyMap()
                            baselineId = null
                            requested = group
                            action(BankOp.FACTORY, group.singleOrNull()?.name.orEmpty())
                            factory = false
                        }, enabled = enabled && (!state.offline || ready)) { Text(group.singleOrNull()?.name ?: "A–D") }
                    }
                }
            }
            if (filter == 2) TextButton({ action(BankOp.CLEAR) }, enabled = enabled) { Text(t("clear")) }
        }
        if (choices.isNotEmpty()) item {
            EkimCard {
                Text(t("choose"), style = MaterialTheme.typography.titleMedium)
                baseline?.let { Text(t("preview") + " · " + it.name, style = MaterialTheme.typography.bodySmall) }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val columns = if (maxWidth >= 326.dp && LocalDensity.current.fontScale <= 1.25f) 2 else 1
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BankSlot.entries.chunked(columns).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { slot ->
                                    Column(Modifier.weight(1f)) {
                                        Choice(slot.name, local[slots[slot]]?.name ?: "—", listOf("" to "—") + choices, {
                                            selectedSlots = if (it.isEmpty()) slots - slot else slots + (slot to it)
                                        }, enabled = enabled)
                                        baseline?.let { original ->
                                            slots[slot]?.let { replacement ->
                                                val diff = view.compare(original, slot, replacement)
                                                Text(when {
                                                    diff == null -> t("invalid")
                                                    diff.isEmpty() -> "—"
                                                    else -> diff.joinToString { number(it) }
                                                }, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(name, { name = it.take(128) }, label = { Text(t("set")) }, singleLine = true)
                FlowRow {
                    Button({ backend.bank(BankAction(BankOp.SAVE_SET, name = name, slots = slots)); select(3, "") },
                        enabled = enabled && slots.size == 4 && slots.values.all { it in local } && name.isNotBlank()) { Text(t("save")) }
                    TextButton({ baselineId = null; selectedSlots = emptyMap() }, enabled = enabled) { Text(t("reset")) }
                }
            }
        }
        matchingSets.forEach { set ->
            item(key = set.id) {
                EkimCard {
                    Text(set.name, style = MaterialTheme.typography.titleMedium)
                    Text(BankSlot.entries.joinToString("\n") { "$it · ${set.slots.getValue(it).name}" })
                    FlowRow {
                        TextButton({ baselineId = set.id; selectedSlots = set.slots.mapValues { it.value.id }; name = set.name }, enabled = enabled) { Text(t("use")) }
                        TextButton({ action(BankOp.EXPORT_SET, set.id) }, enabled = enabled) { Text(t("export") + " ZIP") }
                    }
                }
            }
        }
        if (shownCount == 0) item { Text(t("none")) }
        filtered.forEach { (ref, entry) ->
            val key = entry?.key ?: ref!!.id
            val rowId = ref?.id ?: key
            item(key = rowId) {
                EkimCard {
                    val bankName = ref?.name ?: entry!!.name
                    val liked = key in view.favorites
                    val favoriteLabel = resolveCoreText(msg(if (liked) "remove_favorite_accessibility" else "add_favorite_accessibility", bankName), language)
                    val open = expanded == rowId
                    val muted = MaterialTheme.colorScheme.onSurfaceVariant
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val canEdit = ref != null && view.voices[ref.id]?.size == 32
                        val compact = maxWidth < 304.dp || LocalDensity.current.fontScale > 1.25f
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(bankName, style = MaterialTheme.typography.titleMedium)
                                Text("DX7 · 32 × 128 · " + t(if (ref == null) "catalog" else if (ref.source.isEmpty()) "copies" else "local"),
                                    style = MaterialTheme.typography.bodySmall, color = muted)
                            }
                            FlowRow(maxItemsInEachRow = if (canEdit && compact) 2 else 4) {
                                FavoriteButton(liked, favoriteLabel, enabled) { action(BankOp.FAVORITE, key) }
                                EkimIconButton(if (open) EkimIcon.Close else EkimIcon.Info, t(if (open) "close" else "info")) {
                                    expanded = if (open) "" else rowId
                                }
                                if (ref == null) {
                                    EkimIconButton(EkimIcon.Download, t("get"), enabled && !state.offline) {
                                        backend.bank(BankAction(BankOp.DOWNLOAD, key, entry!!.sha256))
                                    }
                                } else {
                                    if (canEdit) EkimIconButton(EkimIcon.Edit, t("edit"), enabled) { editing = ref.id }
                                    EkimIconButton(EkimIcon.Export, t("export") + " SYX", enabled) { action(BankOp.EXPORT, ref.id) }
                                }
                            }
                        }
                    }
                    if (entry != null) Text("${entry.author} · ${entry.tags} · ${entry.revision.take(12)}",
                        style = MaterialTheme.typography.bodyMedium, color = muted)
                    if (expanded == rowId) {
                        if (ref != null) SetAction(language, SetSeed(bank = SetBank.dx(ref)))
                        Text("SHA-256 " + (ref?.sha256 ?: entry!!.sha256), style = MaterialTheme.typography.bodySmall)
                        if (entry != null) {
                            Text(entry.revision)
                            FlowRow {
                                listOf("source" to entry.origin, "license" to entry.license).forEach { (label, url) ->
                                    TextButton({ backend.perform(AppAction(AppActionKind.OPEN_LINK, url)) }) { Text(t(label) + " ↗") }
                                }
                            }
                        } else if (ref != null) Text(ref.revision + "\n" + ref.provenance)
                    }
                    if (ref != null && (expanded == rowId || query.isNotBlank())) {
                        val voices = view.voices[ref.id].orEmpty()
                        if (voices.isEmpty()) Text(t("invalid"))
                        else Text((if (expanded == rowId) voices.indices.toList() else view.matches(ref, query))
                            .joinToString("\n") { number(it) + "  " + voices[it] })
                    }
                }
            }
        }
    }
}

@Composable
internal fun BankTransferPanel(state: AppSnapshot, language: String, backend: AppBackend, slots: Map<BankSlot, String>, bankPort: String?,
                               expected: Map<BankSlot, String>? = null) {
    fun t(key: String) = resolveCoreText(msg("dx_$key"), language)
    val progress = state.bankProgress
    if (expected != null && progress != null && progress.preview.isNotEmpty() &&
        (progress.preview.associate { it.slot to it.ref.id } != slots ||
            progress.preview.associate { it.slot to it.ref.sha256 } != expected) && state.busy) {
        StatusNotice(resolveCoreText(msg("kit_blocked"), language), NoticeTone.Warning)
        OutlinedButton({ backend.bank(BankAction(BankOp.CANCEL)) }) { Text(t("cancel")) }
        return
    }
    val target = state.ports.singleOrNull()?.takeIf { bankPort == null || bankPort == it.id }
    val enabled = target != null && !state.busy && !state.queueRunning && !state.flashing
    EkimCard {
        Text(t("midi"), style = MaterialTheme.typography.titleMedium)
        Text(t("scope"))
        if (target != null) Text(target.label)
        else Text(t(if (bankPort != null) "port" else "device"))
        if (progress != null) {
            Text(progress.captured.joinToString(" · ") { "$it ✓" })
            if (progress.backup.isNotBlank()) Text(progress.backup)
            val letter = progress.slot?.name.orEmpty()
            if (progress.preview.isNotEmpty()) {
                val count = progress.preview.count { it.positions.isNotEmpty() }
                Text(t("preview"), style = MaterialTheme.typography.titleMedium)
                Text(t("count") + " · $count / " + count * 32)
                progress.preview.forEach { step ->
                    Text("${step.slot} · ${step.ref.name} · " + if (step.positions.isEmpty()) t("skip") else step.positions.joinToString { number(it) })
                    if (progress.stage == BankStage.PREVIEW) Text("SHA-256 " + step.ref.sha256, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                progress.results.forEach { result ->
                    Text("${result.slot} · " + t(result.evidence.name.lowercase()) + " " + result.positions.joinToString { number(it) })
                }
                if (progress.stage == BankStage.ARM || progress.stage == BankStage.LISTEN)
                    Text(t(if (progress.results.lastOrNull()?.evidence == BankEvidence.DECLARED) "after" else "before"))
            }
            when (progress.stage) {
                BankStage.PREVIEW -> {
                    Text(t("saved"))
                    StatusNotice(t("risk"), NoticeTone.Warning)
                    PrimaryAction(t("confirm"), progress.token.isNotEmpty()) {
                        if (backend.state.value.bankProgress == progress)
                            backend.bank(BankAction(BankOp.CONFIRM, progress.token))
                    }
                }
                BankStage.DECLARE -> {
                    Text("$letter · " + t("declare"))
                    FlowRow {
                        BankSlot.entries.forEach { slot ->
                            TextButton({ backend.bank(BankAction(BankOp.DECLARE, progress.token, slot.name)) },
                                enabled = progress.token.isNotEmpty()) { Text(slot.name) }
                        }
                    }
                }
                BankStage.MANUAL -> {
                    StatusNotice(t("manual"), NoticeTone.Warning)
                    Button({ backend.bank(BankAction(BankOp.MANUAL, progress.token, letter)) },
                        enabled = progress.token.isNotEmpty()) { Text(t("attest") + " " + letter) }
                }
                BankStage.FINISHED -> Text(t("finished"))
                BankStage.CONNECT -> Text(t("connect"))
                BankStage.ARM -> Button({ backend.bank(BankAction(BankOp.ARM, progress.token)) },
                    enabled = progress.token.isNotEmpty()) { Text(t("arm") + " " + letter) }
                BankStage.LISTEN -> Text("$letter · " + t("listen"))
                BankStage.SAVED -> Text(t("saved"))
                BankStage.STOPPED -> {
                    StatusNotice(t(if (progress.possibleEcho) "echo" else "stopped"), NoticeTone.Warning)
                    if (progress.backup.isNotBlank()) Text(t("recover_hint"))
                }
            }
            if (state.busy && (state.bankWriteAvailable || progress.stage in listOf(BankStage.ARM, BankStage.LISTEN, BankStage.CONNECT))) OutlinedButton({ backend.bank(BankAction(BankOp.CANCEL)) }) { Text(t("cancel")) }
        }
        if (!state.busy) {
            if (state.bankWriteAvailable && slots.isNotEmpty()) {
                Text(slots.keys.sorted().joinToString(" · ") { "$it → " + state.banks?.local?.find { ref -> ref.id == slots[it] }?.name })
                Button({ backend.bank(BankAction(BankOp.PLAN, slots = slots, portId = target!!.id)) }, enabled = enabled) { Text(t("plan")) }
            }
        }
    }
}

@Composable
private fun VoiceEditor(target: BankRef, state: AppSnapshot, language: String, backend: AppBackend, close: () -> Unit) {
    val view = state.banks ?: return
    fun t(key: String) = resolveCoreText(msg("dx_$key"), language)
    var sourceId by rememberSaveable(target.id) { mutableStateOf(target.id) }
    val source = sourceId.takeIf { view.voices[it]?.size == 32 && view.local.any { bank -> bank.id == it } } ?: target.id
    var index by rememberSaveable(target.id) { mutableIntStateOf(0) }
    var from by rememberSaveable(target.id) { mutableIntStateOf(0) }
    var name by rememberSaveable(target.id) { mutableStateOf(target.name.take(116) + " · DX7") }
    var draft by rememberSaveable(target.id, stateSaver = listSaver<List<VoiceEdit>, Any>(
        save = { changes -> changes.flatMap { listOf(it.index, it.sourceId, it.from) } },
        restore = { values -> values.chunked(3).map { VoiceEdit(it[0] as Int, it[1] as String, it[2] as Int) } }
    )) { mutableStateOf(emptyList()) }
    val edits = draft.filter { view.voices[it.sourceId]?.size == 32 && it.index in 0..31 && it.from in 0..31 }
    val voices = view.voices.getValue(target.id).toMutableList()
    edits.forEach { voices[it.index] = view.voices.getValue(it.sourceId)[it.from] }
    fun choices(names: List<String>) = names.mapIndexed { i, label -> i.toString() to "${number(i)} · $label" }
    val sources = view.local.filter { view.voices[it.id]?.size == 32 }
    val input = choices(view.voices.getValue(source))
    val output = choices(voices)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            TextButton(close) { Text(t("close")) }
            Text(t("edit") + " · " + target.name, style = MaterialTheme.typography.headlineSmall)
            Choice(t("source"), sources.single { it.id == source }.name,
                sources.map { it.id to "${it.name} · ${it.sha256.take(8)}" }, { sourceId = it })
            Choice(t("from"), input[from].second, input, { from = it.toInt() })
            Choice(t("to"), output[index].second, output, { index = it.toInt() })
            FlowRow {
                Button({ draft = edits + VoiceEdit(index, source, from) }, enabled = edits.size < 256) { Text(t("copy")) }
                TextButton({ draft = edits.dropLast(1) }, enabled = edits.isNotEmpty()) { Text(t("undo")) }
            }
            OutlinedTextField(name, { name = it.take(128) }, label = { Text(t("name")) }, singleLine = true)
            PrimaryAction(t("new"), edits.isNotEmpty() && name.isNotBlank() && !state.busy) {
                backend.bank(BankAction(BankOp.EDIT, target.id, name, edits = edits))
            }
        }
        items(32) { i ->
            val modified = edits.any { it.index == i }
            Text((if (modified) "• " else "") + output[i].second, fontFamily = FontFamily.Monospace,
                color = if (modified) LocalEkim.current.cyan else MaterialTheme.colorScheme.onSurface)
        }
    }
}
