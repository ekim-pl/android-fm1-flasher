package pl.ekim.fm1_flasher

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.math.*

internal class PanelText(private val language: String) {
    operator fun invoke(key: String) = resolveCoreText(msg("panel_$key"), language)
    fun mode(mode: PanelMode) = when (mode) {
        PanelMode.AUTO -> this("auto")
        PanelMode.REMOTE -> "FM-1 Remote Panel"
        PanelMode.MIDI -> this("midi")
        PanelMode.V1 -> "Big Screen v1"
        PanelMode.V2 -> "Big Screen v2"
        PanelMode.BASE -> "fm1-base / FRASIL"
    }
}

private val PanelPort.label get() = "$name · #$portNumber · ID ${endpoint.id}"
private val PanelPort.key get() = "${endpoint.id}:${endpoint.generation}:$portNumber"

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun TouchPanelScreen(host: PanelBackend, device: FleetDevice, language: String, close: () -> Unit) {
    val t = remember(language) { PanelText(language) }
    val state by host.panelState.collectAsState()
    val endpoint = requireNotNull(device.endpoint)
    var refresh by remember { mutableIntStateOf(0) }
    val routes = remember(host, endpoint, refresh, state.phase) { host.routes(endpoint) }
    var to by rememberSaveable { mutableStateOf(routes.singleOrNull()?.to?.key) }
    var from by rememberSaveable { mutableStateOf(routes.singleOrNull()?.from?.key) }
    val route = routes.singleOrNull { it.to.key == to && it.from.key == from }
    var choice by rememberSaveable { mutableStateOf<String?>(null) }
    val model = device.model ?: InstrumentModel.entries.find { it.name == choice }
    val selected = device.copy(model = model)
    var protocol by rememberSaveable { mutableStateOf(PanelMode.AUTO.name) }
    val mode = PanelMode.valueOf(protocol)
    val off = state.phase == PanelPhase.OFF
    val active = state.phase == PanelPhase.ACTIVE
    var confirm by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var zoom by rememberSaveable { mutableStateOf(false) }
    var full by rememberSaveable { mutableStateOf(false) }
    var xy by rememberSaveable { mutableStateOf(false) }
    var editor by rememberSaveable { mutableStateOf(false) }
    var section by rememberSaveable { mutableIntStateOf(0) }
    var release by remember { mutableIntStateOf(0) }
    fun releaseAll() { release++; host.releaseAll() }
    fun back() {
        when {
            xy -> xy = false
            editor -> editor = false
            zoom -> zoom = false
            full -> full = false
            else -> { host.disconnect(); close() }
        }
    }
    BackHandler { back() }
    LaunchedEffect(off) {
        if (off) { xy = false; editor = false; zoom = false; full = false; details = false }
    }
    if (active && xy && state.mode == PanelMode.MIDI && model == InstrumentModel.FM1) {
        XyPad(host, language, ::back)
        return
    }
    if (active && editor && state.mode == PanelMode.MIDI) {
        PanelMappingScreen(host, selected, language) { editor = false }
        return
    }
    val colors = LocalEkim.current
    val enabled = state.remoteControls + state.mapped
    val status = listOf(t("image") to state.image, t("controls") to state.remoteControls.isNotEmpty(),
        "LED" to state.leds, "MIDI" to state.mapped.isNotEmpty()).joinToString("  ") { (name, yes) ->
        "$name ${if (yes) "✓" else "–"}"
    }
    val modes = PanelMode.entries.filter {
        when (it) {
            PanelMode.REMOTE -> model == InstrumentModel.FM1
            PanelMode.MIDI, PanelMode.BASE -> model != null
            else -> true
        }
    }
    fun connect() {
        if (off && route != null && mode in modes) host.connect(selected, route, mode)
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text(t.mode(mode)) },
        text = { Text(t("warning")) },
        confirmButton = { Button({ confirm = false; connect() }) { Text(t("confirm")) } },
        dismissButton = { TextButton({ confirm = false }) { Text(resolveCoreText(msg("cancel"), language)) } })
    if (details) AlertDialog(onDismissRequest = { details = false }, title = { Text(device.displayAlias) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(endpoint.usbPath)
                Text(t.mode(state.mode))
                Text(status)
                route?.let {
                    Text(t("to") + "\n" + it.to.label)
                    Text(t("from") + "\n" + it.from.label)
                }
            }
        }, confirmButton = { TextButton({ details = false }) { Text(resolveCoreText(msg("back"), language)) } })
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(colors.lime)
                .clickable(onClick = ::back).semantics { contentDescription = resolveCoreText(msg("back"), language) },
                contentAlignment = Alignment.Center) {
                EkimGlyph(if (off || full || zoom) EkimIcon.Back else EkimIcon.Wave, Color(0xff182509), 27)
            }
            Column(Modifier.weight(1f)) {
                Text(if (off) t("title") else model?.productName ?: device.displayAlias,
                    style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (active) status else device.displayAlias, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (active && state.mode == PanelMode.MIDI && model == InstrumentModel.FM1) {
                FilledTonalButton({ releaseAll(); xy = true }) { Text("X/Y") }
            }
            if (active) FilledTonalButton({ details = true }, contentPadding = PaddingValues(10.dp)) {
                Text("USB ${route?.to?.portNumber ?: ""} ↕")
            }
        }
        Spacer(Modifier.height(8.dp))
        if (off) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(endpoint.usbPath, style = MaterialTheme.typography.bodySmall)
                state.error?.let { Text(resolveCoreText(msg(it), language), color = MaterialTheme.colorScheme.error) }
                if (device.model == null) Choice(t("model"), model?.productName ?: t("unknown"),
                    InstrumentModel.entries.map { it.name to it.productName }, { choice = it; protocol = PanelMode.AUTO.name })
                else Text(device.model!!.productName, style = MaterialTheme.typography.titleMedium)
                if (routes.isEmpty()) {
                    Text(t("ports"))
                    OutlinedButton({ refresh++ }) { Text(t("retry")) }
                } else {
                    val outputs = routes.map { it.to }.distinct()
                    val inputs = routes.map { it.from }.distinct()
                    Choice(t("to"), outputs.find { it.key == to }?.label ?: t("choose"),
                        outputs.map { it.key to it.label }, { to = it }, selectedId = to)
                    Choice(t("from"), inputs.find { it.key == from }?.label ?: t("choose"),
                        inputs.map { it.key to it.label }, { from = it }, selectedId = from)
                    Choice(t("protocol"), t.mode(mode), modes.map { it.name to t.mode(it) },
                        { protocol = it }, selectedId = protocol)
                    Button({
                        if (mode == PanelMode.REMOTE || mode == PanelMode.BASE) confirm = true else connect()
                    }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = route != null && mode in modes) {
                        Text(t("connect"))
                    }
                    if (model == InstrumentModel.FM1) OutlinedButton({
                        if (route != null) {
                            xy = true
                            host.connect(selected, route, PanelMode.MIDI)
                        }
                    }, Modifier.fillMaxWidth(), enabled = route != null) { Text("X/Y · MIDI CC") }
                }
            }
            return@Column
        }
        if (!active) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(t(state.phase.name.lowercase()))
            }
        } else {
            val layout = remember(model) { model?.let(::panelLayout).orEmpty() }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wide = maxWidth > maxHeight && maxWidth >= 540.dp
                val showControls = !zoom && enabled.isNotEmpty()
                val showFrame = !full && state.mode != PanelMode.MIDI
                val display: @Composable (Modifier) -> Unit = {
                    PanelDisplay(host, t, it, zoom, state.stale) { releaseAll(); zoom = !zoom }
                }
                val controls: @Composable (Modifier) -> Unit = {
                    PanelControls(host, state, t, layout, enabled, it, full, release, section, { section = it }) { releaseAll(); full = !full }
                }
                when {
                    !showFrame && !showControls -> Button({ editor = true }, Modifier.align(Alignment.Center)) { Text(t("profiles")) }
                    !showControls -> display(Modifier.fillMaxSize())
                    !showFrame -> controls(Modifier.fillMaxSize())
                    wide -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        display(Modifier.fillMaxHeight().width(minOf(this@BoxWithConstraints.maxWidth * .46f, this@BoxWithConstraints.maxHeight)))
                        controls(Modifier.weight(1f).fillMaxHeight())
                    }
                    else -> Column {
                        display(Modifier.fillMaxWidth().height(minOf(this@BoxWithConstraints.maxHeight * .50f, this@BoxWithConstraints.maxWidth)))
                        controls(Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (active && enabled.isNotEmpty()) FilledTonalButton(::releaseAll, contentPadding = PaddingValues(10.dp)) {
                Text(t("release"))
            }
            if (active && state.mode == PanelMode.MIDI && enabled.isNotEmpty()) TextButton({
                releaseAll(); editor = true
            }, Modifier.weight(1f)) { Text(t("profiles")) }
            if (active && state.mode != PanelMode.MIDI && enabled.isEmpty()) Text(t("preview"), Modifier.weight(1f))
            FilledTonalButton(host::disconnect, enabled = state.phase != PanelPhase.CLOSING, contentPadding = PaddingValues(10.dp)) {
                Text(t("disconnect"))
            }
        }
    }
}

internal expect fun panelBitmap(frame: PanelFrame): ImageBitmap

@Composable
private fun PanelDisplay(host: PanelBackend, t: PanelText, modifier: Modifier, zoom: Boolean, stale: Boolean, toggle: () -> Unit) {
    val bitmap by produceState<ImageBitmap?>(null, host) {
        host.frames.collect { frame ->
            value = frame?.let(::panelBitmap)
            if (frame != null) delay(34)
        }
    }
    var scale by remember(zoom) { mutableFloatStateOf(1f) }
    var offset by remember(zoom) { mutableStateOf(Offset.Zero) }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap
        val ratio = if (image == null) 1f else image.width.toFloat() / image.height
        Box(Modifier.aspectRatio(ratio).clipToBounds().background(Color.Black)) {
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = t("image") }
                .pointerInput(zoom) {
                    detectTransformGestures { _, pan, factor, _ ->
                        scale = (scale * factor).coerceIn(1f, 8f)
                        val x = size.width * (scale - 1f) / 2f
                        val y = size.height * (scale - 1f) / 2f
                        offset = Offset((offset.x + pan.x).coerceIn(-x,x), (offset.y + pan.y).coerceIn(-y,y))
                    }
                }) {
                if (image != null) drawImage(image,
                    dstOffset = IntOffset((offset.x - size.width*(scale-1)/2).roundToInt(), (offset.y - size.height*(scale-1)/2).roundToInt()),
                    dstSize = IntSize((size.width*scale).roundToInt(), (size.height*scale).roundToInt()),
                    filterQuality = FilterQuality.None)
            }
            if (stale) Text(t("stale"), Modifier.align(Alignment.BottomCenter).background(Color.Black).padding(6.dp), color = Color.Yellow)
            if (!zoom) IconButton(toggle, Modifier.align(Alignment.TopEnd).semantics { contentDescription = t("enlarge") }) {
                EkimGlyph(EkimIcon.External, Color.White, 22)
            }
        }
        if (zoom) TextButton({ scale = 1f; offset = Offset.Zero; toggle() },
            Modifier.align(Alignment.TopEnd).background(Color.Black.copy(.7f))) { Text(t("fit"), color = Color.White) }
    }
}
