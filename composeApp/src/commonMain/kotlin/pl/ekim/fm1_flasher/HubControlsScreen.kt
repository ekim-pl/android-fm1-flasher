package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
internal fun ColumnScope.HubControlsScreen(host: HubBackend, s: HubState, item: HubOutput,
    t: HubText, full: Boolean, expand: () -> Unit) {
    val r = item.route
    val (x, y) = item.position
    var preview by remember(item.id,r.channel,s.connected) { mutableStateOf("") }
    val canEdit = !s.locked || s.connected
    fun bytes(data: ByteArray) = data.joinToString(" ") { (it.toInt() and 255).toString(16).padStart(2,'0').uppercase() }
    val move: (XyPoint,XyPoint?) -> Unit = { point, _ -> host.xy(item.id,point) }
    val readout = "X · CC${r.xCc}  $x      Y · CC${r.yCc}  $y"
    if (full) {
        Text(readout,style=MaterialTheme.typography.titleSmall,modifier=Modifier.align(Alignment.CenterHorizontally))
        XySurface(Modifier.fillMaxWidth().weight(1f),x,y,r,true,move)
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if (!s.locked) {
            var name by remember(item.name,item.id) { mutableStateOf(item.name) }
            var color by remember(item.id,item.color) { mutableIntStateOf(item.color) }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                IconButton({ color=(color+1)%DeviceColor.entries.size },
                    Modifier.semantics { contentDescription=t("device_color") }) { DeviceDot(color) }
                OutlinedTextField(name,{ name=it.take(48) },Modifier.weight(1f),singleLine=true,
                    label={ Text(t("hub_alias")) })
                TextButton({ host.rename(item.id,name,color) },enabled=name.isNotBlank()) { Text("OK") }
            }
        }
        Text(item.detail,style=MaterialTheme.typography.bodySmall)
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            HubChoice("CH",r.channel,(1..16).toList(),canEdit) { host.update(r.copy(channel=it)) }
            FilterChip(r.mode!=HubMode.CONTROL_ONLY,{
                host.update(r.copy(mode=if (r.mode==HubMode.CONTROL_ONLY) HubMode.CLOCK_TRANSPORT else HubMode.CONTROL_ONLY))
            },{ Text("Clock") },enabled=!s.locked)
            FilterChip(r.mode==HubMode.CLOCK_TRANSPORT,{
                host.update(r.copy(mode=if (r.mode==HubMode.CLOCK_TRANSPORT) HubMode.CLOCK_ONLY else HubMode.CLOCK_TRANSPORT))
            },{ Text("Start/Stop") },enabled=!s.locked && r.mode!=HubMode.CONTROL_ONLY)
        }
        Text(t("hub_routing"),style=MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            HubChoice("X · CC",r.xCc,HubMidi.controllers-r.yCc,canEdit) { host.update(r.copy(xCc=it)) }
            HubChoice("Y · CC",r.yCc,HubMidi.controllers-r.xCc,canEdit) { host.update(r.copy(yCc=it)) }
        }
        if (s.connected) {
            FilledTonalButton(expand,Modifier.fillMaxWidth()) { Text(t("hub_full")) }
            Text(readout)
            XySurface(Modifier.fillMaxWidth().height(170.dp),x,y,r,true,move)
        } else if (!s.locked) {
            Button({ host.connect(false) },Modifier.fillMaxWidth(),enabled=s.decision==ClockDecision.READY) {
                Text(t("hub_connect"))
            }
        }
        val warning = when(val w=HubMidi.warning(r.channel,r.program)) {
            is HubWarning.Section -> t("hub_section",w.letter.toString())
            is HubWarning.Project -> t("hub_project",w.number)
            HubWarning.Special -> t("hub_special")
            null -> null
        }
        if (warning!=null) Surface(color=LocalEkim.current.amber,shape=MaterialTheme.shapes.medium) {
            Text("CH 16 · PC ${r.program} · $warning", Modifier.padding(12.dp).semantics {
                liveRegion=LiveRegionMode.Polite
            },color=LocalEkim.current.warning)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            HubChoice("PC",r.program,(0..127).toList(),canEdit) { host.update(r.copy(program=it)) }
            Button({
                host.sendProgram(item.id)
                preview=bytes(HubMidi.pc(r.channel,r.program))
            },enabled=s.connected) { Text(t("hub_send")) }
        }
        OutlinedButton({
            host.testNote(item.id)
            preview=bytes(HubMidi.note(r.channel,60,96,true))+" → "+bytes(HubMidi.note(r.channel,60,0,false))
        },enabled=s.connected) { Text(t("hub_note")) }
        Text(t("hub_record"),style=MaterialTheme.typography.bodySmall)
        if (preview.isNotEmpty()) Text("MIDI · $preview",color=MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun HubChoice(prefix: String, current: Int, values: List<Int>, enabled: Boolean, select: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open=true },enabled=enabled,contentPadding=PaddingValues(horizontal=12.dp)) {
            Text("$prefix $current ▾")
        }
        DropdownMenu(open,{open=false}) {
            values.forEach { v ->
                DropdownMenuItem(text={ Text("$prefix $v") },onClick={ open=false; select(v) })
            }
        }
    }
}
