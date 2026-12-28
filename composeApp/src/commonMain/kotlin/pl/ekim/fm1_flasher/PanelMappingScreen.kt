package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
private fun MappingField(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 96) change(it) }, label = { Text(label) },
        singleLine = true, modifier = Modifier.fillMaxWidth())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PanelMappingScreen(backend: PanelBackend, device: FleetDevice, language: String, close: () -> Unit) {
    fun t(en: String, pl: String, zh: String) = when {
        language.startsWith("pl") -> pl
        language.startsWith("zh") -> zh
        else -> en
    }
    val state by backend.panelState.collectAsState()
    val model = device.model ?: return
    val version = device.identity?.version.orEmpty()
    val layout = panelLayout(model)
    val storage = backend.profiles
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(emptyList<PanelMidiProfile>()) }
    var selected by remember { mutableStateOf(state.profile) }
    var firmware by remember { mutableStateOf(selected?.firmware.orEmpty()) }
    var name by remember { mutableStateOf(selected?.name.orEmpty()) }
    var index by remember { mutableIntStateOf(0) }
    val control = layout[index].control
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val bindings = selected?.bindings.orEmpty()
    val types = control.types()
    val current = bindings[control] ?: PanelBinding(types.first(),1)
    var type by remember(current,control) { mutableStateOf(current.type) }
    var channel by remember(current,control) { mutableStateOf(current.channel.toString()) }
    var number by remember(current,control) { mutableStateOf(current.number.toString()) }
    var low by remember(current,control) { mutableStateOf(current.min.toString()) }
    var high by remember(current,control) { mutableStateOf(current.max.toString()) }

    var feedback by remember(current,control) { mutableStateOf(current.feedback) }
    fun listen(enable: Boolean) { listening = enable; backend.learn(enable,control) }
    fun select(profile: PanelMidiProfile?) {
        listen(false)
        selected = profile
        name = profile?.name.orEmpty()
        firmware = profile?.firmware.orEmpty()
        index = 0
        error = false
    }
    LaunchedEffect(storage,model,version) {
        saved = storage.load().filter { it.model == model && it.version == version }
    }
    DisposableEffect(backend) {
        backend.releaseAll()
        onDispose { backend.learn(false) }
    }
    fun persist(profile: PanelMidiProfile, delete: Boolean = false) {
        busy = true
        scope.launch {
            error = !(if (delete) storage.delete(profile) else storage.save(profile))
            if (!error) {
                val next = if (delete) null else profile
                backend.applyProfile(next)
                close()
            }
            busy = false
        }
    }

    val deleteText = t("Delete profile","Usuń profil","删除配置")
    if (deleting) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text(deleteText + " · " + selected?.name) },
        confirmButton = { TextButton({ deleting = false; selected?.let { persist(it,true) } }) { Text(deleteText) } },
        dismissButton = { TextButton({ deleting = false }) { Text(resolveCoreText(msg("cancel"),language)) } })

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(close) { Text("‹ " + resolveCoreText(msg("back"),language)) }
        Text("MIDI Learn",style = MaterialTheme.typography.headlineMedium)
        Text(model.productName + " · " + version.ifBlank { "?" })
        selected?.takeIf { it in saved }?.let { SetAction(language, SetSeed(profile = it)) }
        val new = t("New profile","Nowy profil","新建配置")
        Choice(PanelText(language)("profiles"), selected?.let { "${it.name} · ${it.firmware}" } ?: new,
            listOf("-1" to new) + saved.mapIndexed { i,p -> i.toString() to "${p.name} · ${p.firmware}" },
            { select(saved.getOrNull(it.toInt())) })
        if (selected != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ backend.applyProfile(selected); close() }, enabled = !busy) {
                    Text(t("Use saved profile","Użyj zapisanego profilu","使用已保存的配置"))
                }
                TextButton({ deleting = true }, enabled = !busy) { Text(deleteText) }
            }
        }
        MappingField(t("Profile name","Nazwa profilu","配置名称"),name) { name = it }
        MappingField(t("Firmware variant","Wariant firmware","固件版本标识"),firmware) { firmware = it }
        EkimCard {
            Choice(t("Control","Kontrolka","控件"),layout[index].label,layout.mapIndexed { i,item ->
                i.toString() to (item.label + if (item.control in bindings) " ✓" else "")
            }, { listen(false); index = it.toInt() })
            if (type != MidiType.RELATIVE) {
                val caption = t("Read back from MIDI","Odczyt zwrotny MIDI","读取 MIDI 反馈")
                FilterChip(feedback, { feedback = !feedback }, { Text(caption) })
            }
            if (MidiType.CC in types) {
                OutlinedButton({ listen(!listening) }) {
                    Text(if (listening) t("Stop listening","Zatrzymaj nasłuch","停止监听") else "MIDI Learn")
                }
                if (listening) state.learned?.let { proposal ->
                    val allowed = proposal.type in types
                    FilledTonalButton({
                        type = proposal.type
                        channel = proposal.channel.toString()
                        number = proposal.number.toString()
                        listen(false)
                    },enabled = allowed) {
                        Text(t("Apply","Zastosuj","应用") + " · ${proposal.type} ${proposal.number} · CH ${proposal.channel}")
                    }
                    if (!allowed) Text(t("Choose a compatible control","Wybierz zgodną kontrolkę","请选择兼容的控件"))
                }
            }
            fun label(kind: MidiType) = when(kind) {
                MidiType.NOTE -> t("Note","Nuta","音符")
                MidiType.RELATIVE -> t("Relative CC","CC względny","相对 CC")
                MidiType.PROGRAM -> "Program Change"
                MidiType.CC -> "CC"
                MidiType.PITCH -> "Pitch bend"
            }
            Choice(t("Message","Komunikat","消息"),label(type),types.map { it.name to label(it) },{ type = MidiType.valueOf(it) })
            MappingField(t("Channel","Kanał","通道") + " · 1–16",channel) { channel = it }
            if (type != MidiType.PITCH) MappingField(t("Number","Numer","编号") + " · 0–127",number) { number = it }
            if (type in listOf(MidiType.CC,MidiType.PITCH)) MappingField("Min",low) { low = it }
            if (type in listOf(MidiType.CC,MidiType.PITCH,MidiType.NOTE))
                MappingField(if (type == MidiType.NOTE) "Velocity" else "Max", high) { high = it }
        }
        if (error) Text(t("Check fields, duplicate notes and storage","Sprawdź pola, powtórzone nuty i pamięć","检查字段、重复音符和存储空间"),
            color = MaterialTheme.colorScheme.error)
        Button({
            val profile = runCatching {
                val binding = PanelBinding(type,channel.toInt(),number.toInt(),
                    if (type == MidiType.CC || type == MidiType.PITCH) low.toInt() else 0,
                    if (type == MidiType.RELATIVE || type == MidiType.PROGRAM) 127 else high.toInt(),
                    feedback && type != MidiType.RELATIVE)
                require(firmware.isNotBlank())
                PanelMidiProfile(model,firmware.trim(),version,name.trim(),bindings + (control to binding))
            }.getOrNull()
            if (profile == null) error = true else persist(profile)
        }, enabled = !busy,modifier = Modifier.fillMaxWidth()) {
            Text(t("Save and use","Zapisz i użyj","保存并使用"))
        }
        if (control in bindings) TextButton({ selected?.let { persist(it.copy(bindings = bindings - control)) } },
            enabled = !busy) { Text(t("Remove mapping","Usuń przypisanie","删除映射")) }
    }
}
