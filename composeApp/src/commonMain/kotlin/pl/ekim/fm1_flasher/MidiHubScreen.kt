package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal class HubText(private val language: String) {
    operator fun invoke(key: String, vararg args: Any) = resolveCoreText(msg(key,*args),language)
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MidiHubScreen(host: HubBackend, language: String, close: () -> Unit) {
    val state by host.state.collectAsState()
    val t = remember(language) { HubText(language) }
    var outputs by rememberSaveable { mutableStateOf(false) }
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    var full by rememberSaveable { mutableStateOf(false) }
    val target = state.selected.singleOrNull { it.id == focus }
    val fullscreen = full && state.connected && target != null
    LaunchedEffect(host) { host.refresh() }
    LaunchedEffect(target?.id, state.connected) {
        if (target == null) focus = null
        if (!state.connected || target == null) full = false
    }
    DisposableEffect(fullscreen,host) {
        if (fullscreen) host.fullscreen(true)
        onDispose { if (fullscreen) host.fullscreen(false) }
    }
    fun back() {
        when {
            fullscreen -> full = false
            focus != null -> { host.releaseNote(); focus = null }
            outputs -> { host.cancelScan(); outputs = false }
            else -> { host.stop(); close() }
        }
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().padding(if (fullscreen) 6.dp else 12.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            TextButton(::back) { Text(t("back")) }
            Text(when {
                target != null -> target.name + " · CH " + target.route.channel
                outputs -> t("hub_outputs")
                else -> "MIDI Hub"
            },Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
            if (state.locked) {
                Button({ host.stop() },enabled=state.phase!=HubPhase.CLOSING,
                    colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error,
                        contentColor=MaterialTheme.colorScheme.onError)) {
                    Text(when (state.phase) {
                        HubPhase.PLAYING -> "Stop"
                        HubPhase.READY -> t("hub_disconnect")
                        else -> t("cancel")
                    })
                }
            } else if (!outputs && target == null) TextButton({ outputs=true }) { Text(t("hub_outputs")) }
        }
        if (!fullscreen) {
            state.error?.let { Text(t(it),color=MaterialTheme.colorScheme.error) }
            if (state.phase == HubPhase.OPENING) Text(t("hub_open",state.opened,state.selected.size))
            if (state.phase == HubPhase.PERMISSION) Text(t("hub_permission"))
        }
        if (target != null) {
            HubControlsScreen(host,state,target,t,fullscreen) { full=true }
        } else if (outputs) {
            HubOutputsScreen(host,state,t) { outputs=false; host.cancelScan() }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                HubTempo(state,host,t)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(t("hub_devices") + " · ${state.selected.size}/3",style=MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    if (state.connected) Text(if (state.phase==HubPhase.READY) t("hub_ready") else t("hub_sending"))
                }
                if (state.selected.isEmpty()) Button({ outputs=true },Modifier.fillMaxWidth()) { Text(t("hub_choose")) }
                for (item in state.selected) {
                    OutlinedCard(onClick={ focus=item.id },modifier=Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            DeviceDot(item.color)
                            Column(Modifier.weight(1f)) {
                                Text(item.name,style=MaterialTheme.typography.titleMedium)
                                Text(item.detail,style=MaterialTheme.typography.bodySmall)
                                Text(when(item.route.mode) {
                                    HubMode.CLOCK_TRANSPORT -> "Clock + Start/Stop"
                                    HubMode.CLOCK_ONLY -> "Clock"
                                    HubMode.CONTROL_ONLY -> t("hub_control_only")
                                },style=MaterialTheme.typography.labelMedium)
                            }
                            Text("CH ${item.route.channel}  ›",color=MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
                if (state.decision == ClockDecision.CONFIRM) Text(t("hub_confirm_hint"))
                if (state.selected.isNotEmpty() && !state.hasClock) Text(t("hub_no_clock"))
                if (state.pulse > 0) Text(t("hub_stats",state.lateUs,state.spanUs),style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable private fun HubTempo(s: HubState, host: HubBackend, t: HubText) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            val pulse = (s.pulse-1).coerceAtLeast(0)
            Text(t("hub_bar",pulse/96+1)+" · 4/4",style=MaterialTheme.typography.labelLarge)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceBetween) {
                FilledTonalButton({ host.setTempo(s.bpm-1) },enabled=s.bpm>40) { Text("−") }
                Text("${s.bpm}",style=MaterialTheme.typography.displayMedium)
                Text("BPM")
                FilledTonalButton({ host.setTempo(s.bpm+1) },enabled=s.bpm<240) { Text("+") }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                repeat(4) { i ->
                    Surface(Modifier.weight(1f).height(8.dp),shape=MaterialTheme.shapes.small,
                        color=if (s.phase==HubPhase.PLAYING && (pulse/24)%4 == i.toLong())
                            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant) {}
                }
            }
            val valid = !s.scanning && s.decision==ClockDecision.READY
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if (!s.locked) OutlinedButton({ host.connect(false) },Modifier.weight(1f),enabled=valid) { Text(t("hub_connect")) }
                if (!s.locked || s.phase==HubPhase.READY)
                    Button({ host.connect(true) },Modifier.weight(1f),enabled=valid && s.hasClock) { Text("Start") }
            }
        }
    }
}

@Composable private fun HubOutputsScreen(host: HubBackend,s: HubState,t: HubText,done: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(t("hub_setup"))
        Text("${s.selected.size}/3 · "+t("hub_devices"),style=MaterialTheme.typography.titleMedium)
        if (s.selected.size == 3) Text(t("hub_swap"),style=MaterialTheme.typography.bodySmall)
        for (type in ClockTransport.entries) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(if (type==ClockTransport.USB) "USB OTG" else "Bluetooth MIDI",Modifier.weight(1f))
                if (type==ClockTransport.BLE)
                    FilledTonalButton({ if (s.scanning) host.cancelScan() else host.scanBle() }) {
                        Text(t(if (s.scanning) "cancel" else "hub_scan"))
                    }
                else TextButton(host::refresh) { Text(t("refresh_ports")) }
            }
            if (type == ClockTransport.BLE && s.scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            for (item in s.outputs.filter { it.transport==type }) {
                OutlinedCard({ host.select(item.id) },Modifier.fillMaxWidth(),
                    enabled=item.selected || s.selected.size<3) {
                    Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        DeviceDot(item.color)
                        Column(Modifier.weight(1f)) {
                            Text(item.name)
                            Text(item.detail,style=MaterialTheme.typography.bodySmall)
                        }
                        Checkbox(item.selected,null)
                    }
                }
            }
        }
        if (s.selected.map { it.transport }.distinct().size>1) Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(s.decision==ClockDecision.READY,host::confirmDistinct)
            Text(t("hub_confirm"))
        }
        Button(done,Modifier.fillMaxWidth()) { Text("MIDI Hub") }
    }
}
