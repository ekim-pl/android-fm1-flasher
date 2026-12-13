package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable internal fun FlasherScreen(state: AppSnapshot, language: String, send: (AppAction) -> Unit, review: (ReviewTarget) -> Unit, logs: () -> Unit) {
    fun text(key: String, vararg args: Any) = resolveCoreText(msg(key, *args), language)
    var forceDialog by remember(state.ready, state.target, state.chip, state.identity) { mutableStateOf(false) }
    var port by rememberSaveable { mutableStateOf("") }
    var reconnect by remember(state.awaitingPort, state.candidates) { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(text("flasher_heading"), style = MaterialTheme.typography.headlineLarge) }
        if (state.awaitingPort) item {
            Text(text("reconnect_heading")); Text(text("ios_reconnect"))
            Choice(text("select_reconnect_port"), state.candidates.firstOrNull { it.id == reconnect }?.label ?: text("select_reconnect_port"), state.candidates.map { it.id to it.label }, { reconnect = it })
            Button({ send(AppAction(AppActionKind.RECONNECT, reconnect)) }, enabled = state.candidates.any { it.id == reconnect }) { Text(text("resume_port")) }
        }
        item {
            Text(text("select_device_heading"), style = MaterialTheme.typography.titleMedium)
            TextButton({ send(AppAction(AppActionKind.PORTS_REFRESH)) }, enabled = !state.busy) { Text(text("refresh_ports")) }
            Choice(text("select_device_accessibility"), state.ports.firstOrNull { it.id == port }?.label ?: text("select_port"), state.ports.map { it.id to it.label }, { port = it }, enabled = !state.busy)
            Button({ send(AppAction(AppActionKind.CONNECT, port)) }, enabled = !state.busy && state.ports.any { it.id == port }) { Text(text("connect_selected")) }
            val current = state.target?.takeIf { target -> state.ports.any { it.id == target.id } }
            if (current == null) Text(text("connect_otg", state.ports.size))
            else DeviceSummaryCard(current.label, text(if (state.identity == null) "ekim_detected" else "ekim_connected"),
                state.identity?.toString() ?: text("identity_waiting"),
                state.identity?.instrumentModel == InstrumentModel.FM1, connected = state.identity != null)
            if (state.identity?.supportsFirmwareInstall == false) {
                Text(text(if (state.identity?.isLoader == true) "ekim_loader_read_only" else "ekim_read_only"))
            }
            Choice(text("flash_chip_label"), text(state.chip.labelKey), FlashChip.entries.map { it.name to text(it.labelKey) }, { send(AppAction(AppActionKind.CHIP, it)) }, enabled = !state.busy && state.identity?.supportsFirmwareInstall == true)
            Text(text(if (state.isIos) "ios_chip_help" else "flash_chip_help"), style = MaterialTheme.typography.bodySmall)
        }
        item {
            Text(text("local_package_heading"), style = MaterialTheme.typography.titleMedium)
            Choice(text("select_downloaded_firmware"), state.ready?.let(state::offerLabel) ?: text("no_package_selected"), state.downloads.map { it.entry.key to state.offerLabel(it.entry) }, { send(AppAction(AppActionKind.USE, it)) }, enabled = !state.busy)
            val ready = state.ready; val target = state.target
            val block = ready?.let { state.installBlock(it) ?: InstallPolicy.block(state.identity, it, state.chip, null) }
            Text(block?.let { resolveCoreText(it, language) } ?: text(if (ready == null) "choose_downloaded_help" else "saved_ready"))
            val request = if (ready != null && target != null && state.identity != null)
                ReviewTarget(ready, state.identity, state.chip, port = target) else null
            PrimaryAction(text("ekim_review"), request?.current(state) == true) { request?.let(review) }
            val forced = request?.copy(force = true)
            if (block != null && forced?.current(state) == true) {
                OutlinedButton({ forceDialog = true }) { Text(text("force_unknown")) }
                if (forceDialog) ForceUnknownDialog(language,
                    "${forced.label} · ${title(forced.entry, language)} · ${forced.entry.version}\nSHA-256 ${forced.entry.sha256}",
                    !state.busy, { forceDialog = false }) {
                    forceDialog = false
                    review(forced)
                }
            }
            Text(text("experimental_warning"), style = MaterialTheme.typography.bodySmall)
            TextButton(logs) { Text(text("connection_log")) }
        }
    }
}
