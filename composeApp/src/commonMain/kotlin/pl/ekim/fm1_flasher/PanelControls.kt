package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.*

private val PanelItem.group get() = when (control.kind) {
    PanelKind.PAD -> 4
    PanelKind.FADER, PanelKind.WHEEL -> 5
    else -> section
}

@Composable
internal fun PanelControls(
    host: PanelBackend, state: PanelState, t: PanelText, layout: List<PanelItem>, enabled: Set<ControlId>,
    modifier: Modifier, full: Boolean, release: Int, choice: Int, select: (Int) -> Unit, expand: () -> Unit,
) {
    val labels = listOf("nav", "sound", "seq", "play", "pads", "faders")
    val tabs = labels.indices.filter { index -> layout.any { it.group == index && it.control in enabled } }
    if (tabs.isEmpty()) return
    val section = choice.takeIf { it in tabs } ?: tabs.first()
    val pinned = layout.find { it.label in listOf("GLO","GLOBE") && it.control in enabled }
    val items = layout.filter { it.group == section && it != pinned }
    val palette = LocalEkim.current
    val scheme = MaterialTheme.colorScheme
    val sent = state.sent
    val previous = layout.find { it.control == sent?.control }
    val colors = listOf(palette.cyan, palette.pink, palette.green, palette.cyan)
    val buttons = items.filter { it.control.kind in listOf(PanelKind.BUTTON, PanelKind.PAD) }
    val encoders = items.filter { it.control.kind == PanelKind.ENCODER }.sortedBy { it.label == "ALGORITHM" }
    val keys = items.filter { it.control.kind == PanelKind.KEY }
    val continuous = items.filter { it.control.kind in listOf(PanelKind.MASTER, PanelKind.WHEEL, PanelKind.FADER) }
    Column(modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                for (i in tabs) {
                    val active = section == i
                    Column(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                        .clickable { select(i) }.semantics { selected = active }.padding(horizontal = 8.dp),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t(labels[i]), style = MaterialTheme.typography.labelMedium,
                            color = if (active) palette.green else scheme.onSurfaceVariant)
                        if (active) HorizontalDivider(Modifier.width(32.dp), thickness = 3.dp, color = palette.green)
                    }
                }
            }
            if (pinned != null) PanelButton(host, state, pinned, true, t, release, Modifier.width(68.dp))
            if (section in 3..4 || full) EkimIconButton(if (full) EkimIcon.Close else EkimIcon.External,
                t(if (full) "exit" else "full"), onClick = expand)
        }
        key(section) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (encoders.isNotEmpty()) Encoders(host, state, encoders, enabled, t, release)
                val grid = buttons
                for (row in grid.chunked(4)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (item in row) {
                            val pad = item.control.kind == PanelKind.PAD
                            PanelButton(host, state, item, item.control in enabled, t, release,
                                Modifier.weight(1f).heightIn(min = if (pad && full) 68.dp else 48.dp),
                                if (pad) colors[item.control.index / 4] else null)
                        }
                    }
                }
                if (keys.any { it.control in enabled }) Keyboard(host, state, keys, enabled, t, release, full)
                for (item in continuous) {
                    key(item.control, release) {
                        val pitch = item.control == ControlId(PanelKind.WHEEL, 0)
                        val max = if (pitch) 16383 else if (item.control.kind == PanelKind.MASTER) 1023 else 127
                        var value by remember { mutableFloatStateOf(if (pitch) 8192f else 0f) }
                        var moved by remember { mutableStateOf(false) }
                        fun center() {
                            if (pitch && moved) {
                                value = 8192f
                                moved = false
                                host.send(PanelAction(item.control,8192))
                            }
                        }
                        DisposableEffect(host) { onDispose { center() } }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(item.label, style = MaterialTheme.typography.labelMedium)
                                MidiReadback(state, item.control)
                            }
                            if (item.control !in enabled) Text(" · " + t("unmapped"), style = MaterialTheme.typography.labelSmall)
                            Slider(value, {
                                moved = true
                                value = it
                                host.send(PanelAction(item.control, it.roundToInt()))
                            }, Modifier.weight(1f), enabled = item.control in enabled,
                                valueRange = 0f..max.toFloat(), onValueChangeFinished = ::center)
                        }
                    }
                }
                if (items.any { it.control !in enabled }) {
                    Text("–  " + t("unmapped"), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
                if (previous != null && sent != null) {
                    Text("${t("sent")} · ${previous.label}  ${sent.value}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun PanelButton(
    host: PanelBackend, state: PanelState, item: PanelItem, enabled: Boolean, t: PanelText, release: Int,
    modifier: Modifier, tone: Color? = null,
) {
    val id = item.control
    val palette = LocalEkim.current
    val scheme = MaterialTheme.colorScheme
    val piano = id.kind == PanelKind.KEY
    val sharp = piano && '♯' in item.label
    var pressed by remember(id, release) { mutableStateOf(false) }
    val fill = when {
        pressed -> palette.lime
        piano -> if (sharp) Color(0xff171822) else Color(0xfff5f4e9)
        tone != null -> tone.copy(alpha = .14f).compositeOver(scheme.surface)
        else -> scheme.surfaceVariant
    }
    val ink = when {
        pressed -> Color(0xff182509)
        piano -> if (sharp) Color.White else Color(0xff202431)
        else -> tone ?: scheme.onSurface
    }
    val shape = if (piano) MaterialTheme.shapes.extraSmall else MaterialTheme.shapes.small
    val input = if (!enabled) Modifier.alpha(.42f).semantics { disabled(); stateDescription = t("unmapped") }
    else Modifier.semantics(mergeDescendants = true) {
        role = Role.Button
        onClick {
            host.press(-1L, id)
            host.release(-1L)
            true
        }
    }.pointerInput(host, id, release) {
        val active = mutableSetOf<Long>()
        try {
            awaitPointerEventScope {
                while (true) for (change in awaitPointerEvent().changes) {
                    val pointer = change.id.value
                    if (change.changedToDown() && active.add(pointer)) host.press(pointer, id)
                    val departed = change.position.x !in 0f..size.width.toFloat() ||
                        change.position.y !in 0f..size.height.toFloat()
                    if ((!change.pressed || change.isConsumed || departed) && active.remove(pointer)) {
                        host.release(pointer)
                    }
                    pressed = active.isNotEmpty()
                }
            }
        } finally {
            active.forEach(host::release)
            pressed = false
        }
    }
    Box(modifier.heightIn(min = 48.dp).then(input).clip(shape).background(fill)
        .border(1.dp, tone?.copy(alpha = .45f) ?: scheme.outlineVariant, shape).padding(5.dp),
        contentAlignment = if (piano) Alignment.BottomCenter else if (tone == null) Alignment.Center else Alignment.BottomStart) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (tone == null) item.label else (id.index+1).toString().padStart(2,'0'), color = ink,
                style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            MidiReadback(state, id, ink)
        }
        if (tone != null) Box(Modifier.align(Alignment.TopEnd).size(6.dp).background(ink, CircleShape))
        if (id in state.lit || id in state.dim) {
            Box(Modifier.align(Alignment.TopStart).size(9.dp).background(palette.pink.copy(
                alpha = if (id in state.lit) 1f else .4f), CircleShape))
        }
    }
}

@Composable
private fun MidiReadback(state: PanelState, id: ControlId, ink: Color = LocalEkim.current.cyan) {
    state.readback[id]?.let { value ->
        Text("↓ $value", Modifier.semantics { contentDescription = "MIDI IN · $value" },
            color = ink, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun Encoders(host: PanelBackend, state: PanelState, items: List<PanelItem>, enabled: Set<ControlId>, t: PanelText, release: Int) {
    val first = items.firstOrNull { it.control in enabled }
    var selected by remember(items, enabled) { mutableStateOf(first) }
    val palette = LocalEkim.current
    val scheme = MaterialTheme.colorScheme
    for (row in items.chunked(if (items.size == 5) 5 else 4)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (item in row) {
                val id = item.control
                val value = state.sent?.takeIf { it.control == id }?.value
                val active = item == selected
                val stroke = if (active) palette.cyan else scheme.outlineVariant
                val input = if (id !in enabled) Modifier.alpha(.42f).semantics { disabled(); stateDescription = t("unmapped") }
                else Modifier.semantics(mergeDescendants = true) { onClick { selected = item; true } }
                    .pointerInput(host, id, release) {
                        val step = 5.dp.toPx()
                        val offsets = mutableMapOf<Long, Float>()
                        awaitPointerEventScope {
                            while (true) for (change in awaitPointerEvent().changes) {
                                val pointer = change.id.value
                                when {
                                    change.changedToDown() -> { selected = item; offsets[pointer] = change.position.y }
                                    !change.pressed -> offsets.remove(pointer)
                                    else -> offsets[pointer]?.let { previous ->
                                        val count = ((previous - change.position.y) / step).toInt()
                                        if (count != 0) {
                                            offsets[pointer] = previous - count * step
                                            host.send(PanelAction(id, count))
                                        }
                                    }
                                }
                                change.consume()
                            }
                        }
                    }
                Column(Modifier.weight(1f).then(input).clip(MaterialTheme.shapes.small).background(scheme.surface)
                    .border(1.dp, stroke, MaterialTheme.shapes.small).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                            val line = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
                            drawCircle(Brush.verticalGradient(listOf(scheme.surfaceVariant,scheme.surface)))
                            drawArc(scheme.outlineVariant, 130f, 280f, false, style = line)
                            drawArc(palette.cyan, 270f, ((value ?: 0) * 12f).coerceIn(-140f,140f)
                                .let { if (it == 0f) 2f else it }, false, style = line)
                        }
                        Text(if (value == null) "↕" else if (value > 0) "+$value" else "$value", style = MaterialTheme.typography.labelLarge)
                    }
                    Text(if (item.label == "ALGORITHM") "ALG" else item.label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                    MidiReadback(state, id)
                }
            }
        }
    }
    selected?.let { item ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            for (step in listOf(-1, 1)) {
                if (step == 1) Text("${item.label} · ${t("step")} 1", style = MaterialTheme.typography.labelMedium)
                FilledTonalButton({ host.send(PanelAction(item.control,step)) }, Modifier.size(48.dp),
                    contentPadding = PaddingValues(0.dp)) { Text(if (step > 0) "+" else "−") }
            }
        }
    }
}

@Composable
private fun Keyboard(host: PanelBackend, state: PanelState, keys: List<PanelItem>, enabled: Set<ControlId>, t: PanelText, release: Int, full: Boolean) {
    var page by rememberSaveable { mutableIntStateOf(keys.indexOfFirst { it.control in enabled } / 12) }
    val current = keys.drop(page * 12).take(13)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton({ page-- }, enabled = page > 0) { Text("−") }
        Text("${t("octave")} · ${current.first().label} – ${current.last().label}", style = MaterialTheme.typography.labelMedium)
        FilledTonalButton({ page++ }, enabled = (page+1)*12 < keys.lastIndex) { Text("+") }
    }
    val naturals = current.filterNot { '♯' in it.label }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxOf(48.dp, maxWidth / naturals.size)
        val height = if (full) 220.dp else 146.dp
        Box(Modifier.horizontalScroll(rememberScrollState()).width(width * naturals.size).height(height)) {
            var white = 0
            for (item in current) {
                val sharp = '♯' in item.label
                val x = width * white - if (sharp) 24.dp else 0.dp
                if (!sharp) white++
                key(item.control) {
                    PanelButton(host, state, item, item.control in enabled, t, release,
                        Modifier.offset(x).size(if (sharp) 48.dp else width, if (sharp) height * .54f else height)
                            .then(if (sharp) Modifier.zIndex(1f) else Modifier))
                }
            }
        }
    }
}
