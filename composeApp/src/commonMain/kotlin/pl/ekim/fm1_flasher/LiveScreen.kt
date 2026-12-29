package pl.ekim.fm1_flasher

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun LiveScreen(view: LiveView, sounds: List<SoundBank>, language: String, backend: AppBackend) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    fun close() = backend.stopLive(view.token)
    fun send(id: Int, code: Int) = backend.liveChange(view.token, view.revision, id, code)
    DisposableEffect(view.token) { onDispose { close() } }
    val buffer = view.buffer
    val synth = buffer?.synth
    if (synth != null) {
        val label = if (view.firmware.smkEditor) view.firmware.product else if (synth.infekt) "InfeKt" else "SHRUB"
        var naming by remember { mutableStateOf(false) }
        var browsing by remember { mutableStateOf(false) }
        val notice = remember { SnackbarHostState() }
        LaunchedEffect(view.notice, view.revision) {
            view.notice?.let { notice.showSnackbar(resolveCoreText(it, language)) }
        }
        Box(Modifier.fillMaxSize()) {
            val title = listOf("Live", label, buffer.name, view.device).filter { it.isNotBlank() }.joinToString(" · ")
            key(view.revision) {
                SynthEditor(title, synth, language, true, ::close, buffer, ::send, liveActions = {
                    OutlinedButton({ browsing = true }) { Text(t("live_load")) }
                    Button({ naming = true }) { Text(t("live_save")) }
                }) {}
            }
            SnackbarHost(notice, Modifier.align(Alignment.BottomCenter))
        }
        if (view.saving || view.loading) AlertDialog(onDismissRequest = {},
            title = { Text(t(if (view.loading) "live_loading" else "live_saving")) },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(::close) { Text(t("live_close")) } })
        else if (browsing) LiveLoadDialog(sounds, view.firmware, language, dismiss = { browsing = false }) { id, address ->
            browsing = false
            backend.loadLive(view.token, id, address)
        }
        else if (naming) LiveSaveDialog(buffer, language, dismiss = { naming = false }) { name, slot ->
            naming = false
            backend.saveLive(view.token, name, slot)
        }
        return
    }
    BackHandler { close() }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(::close) { Text(t("live_close")) }
            Spacer(Modifier.weight(1f))
            Text(t("live_title"), color = LocalEkim.current.cyan)
        }
        if (buffer == null) {
            Text(t("banks_checking"))
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        Text("SUPER16 · " + view.device, style = MaterialTheme.typography.titleLarge)
        val levels = remember { mutableStateMapOf<Int, Int>() }
        val knobs = if (buffer.jam) Super16Live.mixer + Super16Live.jam else Super16Live.mixer
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Text(t("live_mapper"), style = MaterialTheme.typography.bodySmall)
                Text(if (buffer.jam) "JAM ON" else "JAM OFF", style = MaterialTheme.typography.labelLarge)
            }
            items(knobs.keys.toList(), key = { it }) { id ->
                EkimCard {
                    val value = levels[id]
                    val label = when (id) {
                        4 -> "BPM · 60–200"
                        1 -> "PART · DRUMS / BASS / CHORDS / LEAD"
                        22 -> "LOOP LENGTH · 1 / 2 / 4 / 8 / 16"
                        else -> knobs.getValue(id)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        Text(value?.let { "MIDI $it" } ?: "—", color = LocalEkim.current.cyan)
                    }
                    Slider((value ?: 0).toFloat(), { position ->
                        val code = position.roundToInt()
                        if (levels[id] != code) {
                            levels[id] = code
                            send(id, code)
                        }
                    }, valueRange = 0f..127f)
                }
            }
            item { Text(t("live_knobs"), style = MaterialTheme.typography.bodySmall) }
            items(Super16Live.encoders.keys.toList(), key = { it }) { id ->
                EkimCard {
                    Text(Super16Live.encoders.getValue(id), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (step in listOf(-8, -1, 1, 8)) {
                            OutlinedButton({ send(id, step) }, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                                Text(if (step > 0) "+$step" else step.toString())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun LiveLoadDialog(sounds: List<SoundBank>, firmware: FirmwareSounds, language: String,
                                       dismiss: () -> Unit, load: (String, Int) -> Unit) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val banks = remember(sounds, firmware) { sounds.filter { it.firmware == firmware && it.voices.values.any { voice -> !voice.synth.isJpt8Performance } } }
    var query by remember { mutableStateOf("") }
    var selected by remember(banks) { mutableStateOf<Pair<SoundBank, Int>?>(null) }
    val choice = selected
    if (choice != null) {
        val (bank, address) = choice
        AlertDialog(onDismissRequest = { selected = null },
            title = { Text(bank.position(address) + " · " + bank.voices.getValue(address).name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(bank.name + " · " + bank.id.take(6))
                    Text(t("live_replace"))
                }
            },
            confirmButton = { Button({ load(bank.id, address) }) { Text(t("live_load")) } },
            dismissButton = { TextButton({ selected = null }) { Text(t("back")) } })
        return
    }

    val matches = remember(banks, query) {
        val term = query.trim()
        banks.mapNotNull { bank ->
            val all = bank.name.contains(term, true)
            val addresses = bank.voices.keys.filter {
                val voice = bank.voices.getValue(it)
                !voice.synth.isJpt8Performance &&
                    (all || voice.name.contains(term, true) || bank.position(it).contains(term, true))
            }
            if (addresses.isEmpty()) null else bank to addresses
        }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text(t("live_library")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (banks.isEmpty()) Text(t("live_empty")) else {
                    OutlinedTextField(query, { query = it.take(96) }, label = { Text(t("sound_search")) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (matches.isEmpty()) Text(t("dx_none"))
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        for ((bank, addresses) in matches) {
                            item(key = bank.id) {
                                Text(bank.name + " · " + bank.id.take(6), Modifier.padding(vertical = 8.dp),
                                    style = MaterialTheme.typography.titleSmall, color = LocalEkim.current.cyan)
                            }
                            items(addresses, key = { bank.id + "/" + it }) { address ->
                                val name = bank.voices.getValue(address).name.ifBlank { "—" }
                                Text(bank.position(address) + "   " + name,
                                    Modifier.fillMaxWidth().clickable { selected = bank to address }.padding(vertical = 14.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(dismiss) { Text(t("cancel")) } })
}

@Composable private fun LiveSaveDialog(buffer: LivePatch, language: String, dismiss: () -> Unit,
                                       save: (String, Int) -> Unit) {
    fun t(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    val infekt = checkNotNull(buffer.synth).infekt
    val limit = buffer.nameLimit
    var name by remember { mutableStateOf(buffer.name.substringAfter(" · ").ifBlank { "Live" }.take(limit)) }
    var slot by remember { mutableIntStateOf(0) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(t("live_save")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(t("live_local"))
                OutlinedTextField(name, { input -> name = input.filter { it.code in 32..126 }.take(limit) },
                    label = { Text(t("sound_name", limit)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (infekt) {
                    val slots = remember { (0..127).map { it.toString() to "A" + (it + 1).toString().padStart(3, '0') } }
                    Choice(t("live_slot"), slots[slot].second, slots, { slot = it.toInt() }, selectedId = slot.toString())
                }
            }
        },
        confirmButton = {
            Button({ save(name.trim(), slot) }, enabled = name.isNotBlank()) { Text(t("live_save")) }
        },
        dismissButton = { TextButton(dismiss) { Text(t("cancel")) } })
}
