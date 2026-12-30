package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable internal fun LoggerScreen(state: AppSnapshot, language: String, backend: AppBackend, showTitle: Boolean = true) {
    fun text(key: String) = resolveCoreText(msg(key), language)
    fun send(kind: AppActionKind, id: String = "") = backend.perform(AppAction(kind, id))
    var paused by rememberSaveable { mutableStateOf(false) }
    var source by rememberSaveable { mutableStateOf("") }
    var channel by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("") }
    var hideTiming by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val rows = remember(state.monitorRows, source, channel, type, hideTiming) {
        state.monitorRows.filter {
            (source.isBlank() || it.source == source) &&
                (channel.isBlank() || it.channel?.toString() == channel) &&
                (type.isBlank() || it.type == type) &&
                (!hideTiming || (it.type != "Clock" && it.type != "Active Sensing"))
        }
    }
    val types = remember(state.monitorRows) { state.monitorRows.map { it.type }.distinct().sorted() }
    LaunchedEffect(backend) { while (true) { send(AppActionKind.LOGGER_REFRESH); delay(100) } }
    LaunchedEffect(rows.lastOrNull()?.id, paused) { if (!paused && rows.isNotEmpty()) list.scrollToItem(rows.lastIndex) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp)) {
        val controlsHeight = maxHeight * .56f
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.heightIn(max = controlsHeight).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showTitle) Text(text("tab_logger"), style = MaterialTheme.typography.headlineSmall)
                Text(text("logger_help"), style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Button({ send(AppActionKind.LOGGER_TOGGLE) }, enabled = !state.busy && !state.monitorDraining) { Text(text(if (state.monitorRunning) "logger_stop" else "logger_start")) }
                    TextButton({ send(AppActionKind.LOGGER_EXPORT) }) { Text(text("logger_export")) }
                    TextButton({ send(AppActionKind.LOGGER_CLEAR) }) { Text(text("logger_clear")) }
                    FilterChip(paused, { paused = !paused }, label = { Text(text("logger_pause")) })
                }
                Choice(text("logger_ports"), "${state.monitorSelected.size}", state.monitorPorts.map { it.id to (if (it.id in state.monitorSelected) "✓ " else "") + it.label }, { send(AppActionKind.LOGGER_PORT, it) }, enabled = !state.busy && !state.monitorRunning)
                Row {
                    Choice(text("logger_source"), source.ifEmpty { text("logger_all") }, listOf("" to text("logger_all")) + state.monitorPorts.map { it.label to it.label }, { source = it }, Modifier.weight(1f))
                    Choice(text("logger_channel"), channel.ifEmpty { text("logger_all") }, listOf("" to text("logger_all")) + (1..16).map { "$it" to "$it" }, { channel = it }, Modifier.weight(1f))
                }
                Choice(text("logger_type"), type.ifEmpty { text("logger_all") }, listOf("" to text("logger_all")) + types.map { it to it }, { type = it })
                FilterChip(hideTiming, { hideTiming = !hideTiming }, label = { Text(text("logger_hide_timing")) })
                Text(resolveCoreText(state.monitorStatus, language), style = MaterialTheme.typography.bodySmall)
            }
            Surface(Modifier.weight(1f).fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                LazyColumn(state = list, contentPadding = PaddingValues(12.dp)) {
                    items(rows, key = { it.id }) { row ->
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(row.text, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
