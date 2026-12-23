package pl.ekim.fm1_flasher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

data class XyMapping(val channel: Int = 1, val xCc: Int = 74, val yCc: Int = 71, val bank: XyBank = XyBank.OPEN_303) {
    init {
        // Reserve CC 120–127 for channel mode messages.
        require(channel in 1..16 && xCc in 0..119 && yCc in 0..119 && xCc != yCc)
    }
}

data class XyPoint(val x: Int, val y: Int) {
    init { require(x in 0..127 && y in 0..127) }

    companion object {
        fun fromTouch(x: Float, y: Float, width: Int, height: Int): XyPoint {
            fun scale(value: Float, length: Int) =
                (127f * (value / length.coerceAtLeast(1)).coerceIn(0f, 1f)).roundToInt()
            return XyPoint(scale(x, width), scale(height - y, height))
        }
    }
}

@Composable
internal fun XyPad(host: PanelBackend, language: String, back: () -> Unit) {
    var mapping by remember(host) { mutableStateOf(host.xyMapping) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var x by rememberSaveable { mutableIntStateOf(64) }
    var y by rememberSaveable { mutableIntStateOf(64) }
    val accent = LocalEkim.current.lime
    fun label(key: String) = resolveCoreText(msg(key), language)
    if (settings) XySettings(mapping, language, { settings = false }) {
        host.xyMapping = it
        mapping = it
        settings = false
    }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val available = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
            val inline = available >= 560.dp
            val compact = available < 700.dp
            val channel = "${label("logger_channel")} ${mapping.channel}"
            @Composable fun Readouts(modifier: Modifier) {
                Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                    for ((axis, cc, value) in listOf(Triple("X", mapping.xCc, x), Triple("Y", mapping.yCc, y))) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(buildAnnotatedString {
                                if (inline) withStyle(SpanStyle(color = accent)) { append(axis) }
                                else append(axis)
                                append("   CC$cc   ${mapping.bank.output(cc, value)}")
                            }, style = if (inline && compact) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(back) { Text(label("back")) }
                    Text(if (inline && compact) "CH ${mapping.channel}" else "X/Y  ·  $channel",
                        modifier = Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium)
                    if (inline) Readouts(Modifier.weight(1f))
                    FilledTonalButton({ settings = true }) { Text(label("settings")) }
                }
                if (!inline) Readouts(Modifier.fillMaxWidth())
            }
        }
        XySurface(Modifier.weight(1f).fillMaxWidth(), x, y, host to mapping, !settings) { point, previous ->
            x = point.x
            y = point.y
            host.sendXy(mapping, point, previous)
        }
    }
}

@Composable
internal fun XySurface(modifier: Modifier, x: Int, y: Int, inputKey: Any, enabled: Boolean,
                       onMove: (XyPoint, XyPoint?) -> Unit) {
    var touching by remember { mutableStateOf(false) }
    val accent = LocalEkim.current.lime
    Canvas(modifier.clip(MaterialTheme.shapes.large)
        .semantics { contentDescription = "MIDI X/Y"; stateDescription = "X $x, Y $y" }
        .pointerInput(inputKey, enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                var previous: XyPoint? = null
                fun move(position: Offset) {
                    val point = XyPoint.fromTouch(position.x, position.y, size.width, size.height)
                    if (point == previous) return
                    onMove(point, previous)
                    previous = point
                }
                touching = true
                try {
                    down.consume()
                    move(down.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        move(change.position)
                        change.consume()
                        if (!change.pressed) break
                    }
                } finally { touching = false }
            }
        }) {
        drawRect(Color(0xff14191c))
        val w = size.width
        val h = size.height
        for (i in 1..7) {
            val grid = Color.White.copy(alpha = if (i == 4) .3f else .12f)
            drawLine(grid, Offset(w*i/8, 0f), Offset(w*i/8, h))
            drawLine(grid, Offset(0f, h*i/8), Offset(w, h*i/8))
        }
        val p = Offset(w*x/127, h*(127-y)/127)
        val line = accent.copy(alpha = if (touching) .9f else .55f)
        drawLine(line, Offset(p.x, 0f), Offset(p.x, h), 1.dp.toPx())
        drawLine(line, Offset(0f, p.y), Offset(w, p.y), 1.dp.toPx())
        drawCircle(accent.copy(alpha = .14f), 32.dp.toPx(), p)
        drawCircle(accent, 18.dp.toPx(), p, style = Stroke(2.dp.toPx()))
        drawCircle(accent, 5.dp.toPx(), p)
    }
}

@Composable
private fun XySettings(mapping: XyMapping, language: String, dismiss: () -> Unit, save: (XyMapping) -> Unit) {
    var channel by rememberSaveable { mutableStateOf(mapping.channel.toString()) }
    var x by rememberSaveable { mutableStateOf(mapping.xCc.toString()) }
    var y by rememberSaveable { mutableStateOf(mapping.yCc.toString()) }
    val duplicate = x.toIntOrNull() != null && x.toIntOrNull() == y.toIntOrNull()
    fun label(key: String) = resolveCoreText(msg(key), language)
    var bank by rememberSaveable { mutableStateOf(mapping.bank) }
    val valid = channel.toIntOrNull() in 1..16 && x.toIntOrNull() in 0..119 && y.toIntOrNull() in 0..119 && !duplicate
    @Composable fun field(name: String, value: String, range: IntRange, error: Boolean = false, change: (String) -> Unit) {
        OutlinedTextField(value, { if (it.length <= 3 && it.all(Char::isDigit)) change(it) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("$name (${range.first}–${range.last})") }, singleLine = true,
            isError = error || value.toIntOrNull() !in range,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    }
    @Composable fun axis(name: String, value: String, modifier: Modifier, change: (String) -> Unit) {
        val cc = value.toIntOrNull()
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            field("$name · CC", value, 0..119, duplicate, change)
            if (bank.parameters.isNotEmpty()) {
                val current = bank.parameters[cc] ?: "MIDI CC"
                XyMenu(current, bank.parameters.map { (id, title) -> id to "CC$id · $title" }) {
                    change(it.toString())
                }
            }
        }
    }
    Dialog(dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 760.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            BoxWithConstraints(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                val wide = maxWidth / LocalDensity.current.fontScale >= 510.dp
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (wide) "X/Y · MIDI CC" else "X/Y", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge)
                        XyMenu(bank.title, XyBank.entries.map { it to it.title }, Modifier.widthIn(max = 240.dp)) {
                            bank = it
                        }
                    }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (wide) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(.85f)) {
                                    field(label("logger_channel"), channel, 1..16) { channel = it }
                                }
                                axis("X", x, Modifier.weight(1f)) { x = it }
                                axis("Y", y, Modifier.weight(1f)) { y = it }
                            }
                        } else {
                            field(label("logger_channel"), channel, 1..16) { channel = it }
                            axis("X", x, Modifier.fillMaxWidth()) { x = it }
                            axis("Y", y, Modifier.fillMaxWidth()) { y = it }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) {
                            if (duplicate) Text("CC X ≠ CC Y", color = MaterialTheme.colorScheme.error)
                        }
                        TextButton(dismiss) { Text(label("cancel")) }
                        Button({ save(XyMapping(channel.toInt(), x.toInt(), y.toInt(), bank)) },
                            enabled = valid) { Text("OK") }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> XyMenu(current: String, options: List<Pair<T, String>>, modifier: Modifier = Modifier.fillMaxWidth(),
                       select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        FilledTonalButton({ expanded = true }, modifier, contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text(current)
            Spacer(Modifier.width(8.dp))
            Text("▾")
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (id, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = { select(id); expanded = false })
            }
        }
    }
}
