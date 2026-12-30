package pl.ekim.fm1_flasher

import android.content.Intent
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.test.InstrumentationTestCase
import android.view.PixelCopy
import androidx.activity.compose.setContent
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.*

@Suppress("DEPRECATION")
class TouchPanelUiTest : InstrumentationTestCase() {
    private val usb = Endpoint(7, "usb/7", 12)
    private val device = FleetDevice("chosen", "FM-1", endpoint = usb, model = InstrumentModel.FM1)
    private val route = PanelRoute(usb, 1, PanelPort(usb,true,1,"Music"), PanelPort(usb,false,2,"Display"))
    private val events = mutableListOf<String>()
    private val fake = object : PanelBackend, PanelProfiles {
        override val panelState = MutableStateFlow(PanelState())
        override val frames = MutableStateFlow<PanelFrame?>(null)
        override val profiles get() = this
        private val saved = mutableListOf<PanelMidiProfile>()
        override suspend fun load() = saved.toList()
        override suspend fun save(profile: PanelMidiProfile): Boolean {
            saved.removeAll { it.sameKey(profile) }
            return saved.add(profile)
        }
        override suspend fun delete(profile: PanelMidiProfile) = saved.remove(profile)
        override fun routes(endpoint: Endpoint) = if (endpoint == usb) listOf(route) else emptyList()
        override fun connect(device: FleetDevice, route: PanelRoute, mode: PanelMode, profile: PanelMidiProfile?) {
            assertEquals(usb, device.endpoint)
            assertEquals(this@TouchPanelUiTest.route, route)
            events += mode.name
            frames.value = if (mode == PanelMode.MIDI) null else sampleFrame()
            panelState.value = PanelState(phase = PanelPhase.ACTIVE, mode = mode, image = frames.value != null,
                remoteControls = when (mode) {
                    PanelMode.REMOTE, PanelMode.BASE -> PanelCapabilities(
                        PanelTarget(requireNotNull(device.model)), remoteProfile = device.model).remoteControls
                    else -> emptySet()
                })
        }
        override fun disconnect() { events += "stop"; frames.value = null; panelState.value = PanelState() }
        override fun press(pointer: Long, control: ControlId) { events += "press" }
        override fun release(pointer: Long) { events += "up" }
        override fun releaseAll() { events += "release" }
        override fun learn(enabled: Boolean, control: ControlId?) {
            panelState.value = panelState.value.copy(learned = if (enabled) PanelBinding(MidiType.NOTE, 16, 64) else null)
        }
        override fun applyProfile(profile: PanelMidiProfile?) { panelState.value = panelState.value.copy(profile = profile) }
        override var xyMapping = XyMapping()
        override fun sendXy(mapping: XyMapping, point: XyPoint, previous: XyPoint?) { events += "xy" }
        override fun send(action: PanelAction) { events += "send" }
    }
    private val app = object : AppBackend {
        override var panel: PanelBackend? = fake
        override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false, experimental = true,
            status = AppText.Plain("Panel fixture"), fleetAvailable = true, fleet = listOf(device), language = "en"))
        override fun perform(action: AppAction) { assertFalse(action.kind == AppActionKind.CONNECT) }
        override fun saveBrowse(filters: BrowseFilters) {}
        override fun document(name: String) = ""
        override suspend fun artwork(entry: CatalogEntry) = null
    }
    private val roots = mutableListOf<ViewRootForTest>()
    private var wide by mutableStateOf(false)
    private var scale by mutableStateOf(1f)
    private lateinit var activity: ComposeActivity
    private lateinit var bounds: Rect
    private fun withScreen(test: () -> Unit) {
        val previous = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    val width = if (wide) 820.dp else 390.dp
                    val height = if (wide) 390.dp else 820.dp
                    SubcomposeLayout { constraints ->
                        val ratio = min(constraints.maxWidth / width.value, constraints.maxHeight / height.value)
                        val w = (width.value * ratio).roundToInt()
                        val h = (height.value * ratio).roundToInt()
                        val child = subcompose("app") {
                            CompositionLocalProvider(LocalDensity provides Density(ratio, scale)) {
                                // The landscape fixture is centered outside the portrait system bars.
                                Box(if (wide) Modifier.consumeWindowInsets(WindowInsets.safeDrawing) else Modifier) {
                                    FlasherApp(app)
                                }
                            }
                        }.single().measure(Constraints.fixed(w, h))
                        val x = (constraints.maxWidth - w) / 2
                        val y = (constraints.maxHeight - h) / 2
                        bounds = Rect(x,y,x+w,y+h)
                        layout(constraints.maxWidth, constraints.maxHeight) { child.place(x,y) }
                    }
                }
            }
            waitFor("Panel fixture")
            click("Devices")
            test()
        } finally {
            instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = previous }
        }
    }
    private fun find(label: String, clickable: Boolean = false) = roots.filter { it.view.isAttachedToWindow }
        .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        .filter { !clickable || it.config.getOrNull(SemanticsActions.OnClick)?.action != null }
        .lastOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true ||
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true }

    private fun waitFor(label: String, click: Boolean = false) {
        repeat(80) {
            var found = false
            instrumentation.runOnMainSync {
                // Wait for the fake app's first layout before interacting with the activity.
                if (!::bounds.isInitialized) return@runOnMainSync
                val node = find(label, click)
                if (node == null && (label == "Touch panel" || label == "触控面板")) {
                    roots.filter { it.view.isAttachedToWindow }
                        .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                        .filter { it.config.contains(SemanticsActions.ScrollToIndex) }
                        .firstNotNullOfOrNull { it.config.getOrNull(SemanticsActions.ScrollBy)?.action }?.invoke(0f,300f)
                }
                found = node != null && (!click || node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true)
            }
            if (found) return
            Thread.sleep(70)
        }
        var labels = ""
        instrumentation.runOnMainSync {
            labels = roots.filter { it.view.isAttachedToWindow }
                .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                .mapNotNull { it.config.getOrNull(SemanticsProperties.Text) }.joinToString()
        }
        fail("Missing $label in $labels")
    }
    private fun click(label: String) {
        waitFor(label, true)
        instrumentation.waitForIdleSync()
        Thread.sleep(100)
    }

    fun testGatesAndDisconnect() = withScreen {
        waitFor("Touch panel")
        app.state.value = app.state.value.copy(experimental = false)
        Thread.sleep(300)
        instrumentation.runOnMainSync { assertNull(find("Touch panel")); app.panel = null }
        app.state.value = app.state.value.copy(experimental = true)
        Thread.sleep(300)
        instrumentation.runOnMainSync { assertNull(find("Touch panel")) }
    }
    private fun fill(label: String, value: String) {
        waitFor(label)
        instrumentation.runOnMainSync {
            val node = checkNotNull(find(label))
            assertTrue(node.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString(value)))
        }
    }

    fun testXyLandscapeHeader() {
        wide = true
        withScreen {
            click("Touch panel")
            click("X/Y · MIDI CC")
            waitFor("MIDI X/Y")
            instrumentation.runOnMainSync {
                val settings = checkNotNull(find("Settings", true)).boundsInRoot
                for (label in listOf("X   CC74   64", "Y   CC71   64")) {
                    val readout = checkNotNull(find(label)).boundsInRoot
                    assertTrue(readout.center.y in settings.top..settings.bottom)
                    assertTrue(readout.right <= settings.left)
                }
            }
        }
    }

    fun testXyParameterSelection() {
        wide = true
        withScreen {
            click("Touch panel")
            click("X/Y · MIDI CC")
            click("Settings")
            click("Open · 303")
            click("V16 · FX")
            click("Reverb On/Off")
            click("CC72 · Filter Cutoff")
            click("Filter Type")
            click("CC73 · Filter Q")
            click("OK")
            waitFor("X   CC72   54")
            assertEquals(XyMapping(1, 72, 73, XyBank.V16_FX), fake.xyMapping)
        }
    }

    fun testXyShortcutAndSettings() = withScreen {
        click("Touch panel")
        click("X/Y · MIDI CC")
        waitFor("MIDI X/Y")
        assertEquals("MIDI", events.last())
        click("Settings")
        fill("X · CC (0–119)", "11")
        click("OK")
        waitFor("X   CC11   64")
        assertEquals(XyMapping(1, 11, 71), fake.xyMapping)
        click("← Back")
        click("Disconnect")
    }

    fun testMidiLearnAndProfile() = withScreen {
        click("Touch panel")
        click("Protocol")
        click("MIDI only")
        click("Connect")
        click("MIDI profiles")
        fill("Profile name", "Test")
        fill("Firmware variant", "Custom")
        click("MIDI Learn")
        click("Apply · NOTE 64 · CH 16")
        click("Save and use")
        waitFor("OCT−")
        val profile = checkNotNull(fake.panelState.value.profile)
        assertEquals(PanelBinding(MidiType.NOTE,16,64),profile.bindings.values.single())
        click("MIDI profiles")
        fill("Channel · 1–16", "3")
        click("Save and use")
        waitFor("OCT−")
        assertEquals(3,fake.panelState.value.profile!!.bindings.values.single().channel)
        click("Disconnect")
        click("Connect")
        click("MIDI profiles")
        waitFor("New profile")
        click("MIDI profiles")
        click("Test · Custom")
        click("Delete profile")
        waitFor("Delete profile · Test")
        click("Delete profile")
        waitFor("Disconnect")
        assertNull(fake.panelState.value.profile)
    }

    fun testSmkProAndEliteProfiles() {
        for (model in listOf(InstrumentModel.SMK37_PRO, InstrumentModel.SMK37_ELITE)) {
            app.state.value = app.state.value.copy(fleet = listOf(device.copy(alias=model.productName,model=model)))
            withScreen {
                click("Touch panel")
                click("Protocol")
                instrumentation.runOnMainSync { assertNull(find("FM-1 Remote Panel")) }
                click("fm1-base / FRASIL")
                click("Connect")
                click("Enable remote controls")
                click("Sound")
                waitFor("K8")
                instrumentation.runOnMainSync { assertNull(find("K8", true)) }
                click("K1")
                click("Sequencer")
                click("SEQ-PLAY")
                click("Disconnect")
                click("Protocol")
                click("MIDI only")
                click("Connect")
                waitFor("MIDI profiles")
                val pads = (0..15).associate { ControlId(PanelKind.PAD,it) to PanelBinding(MidiType.NOTE,10,36+it) }
                fake.applyProfile(PanelMidiProfile(model,"custom","","Pads",pads))
                waitFor("Pads")
                click("16")
                click("Full screen")
                waitFor("Exit full screen")
                if (model == InstrumentModel.SMK37_ELITE) capture("panel-smk-pads")
                click("Disconnect")
                waitFor("Protocol")
            }
        }
    }

    fun testPreviewAndRemote() = withScreen {
        click("Touch panel")
        waitFor("To instrument")
        waitFor("From instrument")
        click("Connect")
        click("Enlarge")
        click("Fit")
        click("Disconnect")
        assertTrue("stop" in events)
        click("Protocol")
        click("FM-1 Remote Panel")
        click("Connect")
        click("Enable remote controls")
        click("Sound")
        for (layout in listOf("portrait","landscape")) {
            wide = layout == "landscape"
            for (theme in listOf("dark","light")) {
                app.state.value = app.state.value.copy(appearance = theme.uppercase())
                waitFor("KNOB 1")
                capture("panel-$theme-$layout")
            }
        }
        click("+")
        click("Navigation")
        click("HOME")
        click("Release")
        assertTrue(events.containsAll(listOf("press","up","send","release")))
        scale = 1.5f
        app.state.value = app.state.value.copy(language = "pl")
        waitFor("Zwolnij")
        app.state.value = app.state.value.copy(language = "zh-CN")
        waitFor("释放")
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
        wide = false
        scale = 1f
        waitFor("触控面板")
        assertEquals(2, events.count { it == "stop" })
    }

    private fun capture(name: String) {
        Thread.sleep(500)
        val ready = CountDownLatch(1)
        lateinit var bitmap: Bitmap
        var result = -1
        instrumentation.runOnMainSync {
            bitmap = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888)
            PixelCopy.request(activity.window, bounds, bitmap, { result = it; ready.countDown() }, Handler(Looper.getMainLooper()))
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        assertEquals(PixelCopy.SUCCESS, result)
        instrumentation.targetContext.filesDir.resolve("$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun sampleFrame(): PanelFrame {
        val bitmap = Bitmap.createBitmap(240,240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(9,20,29))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; isFakeBoldText = true }
        fun label(text: String, y: Float, size: Float, ink: String) {
            paint.textSize = size; paint.color = Color.parseColor(ink)
            canvas.drawText(text, 13f, y, paint)
        }
        label("VOICE   /  A 12",20f,10f,"#4ae4ed")
        label("Glass Keys",48f,22f,"#edf6fc")
        label("FM 6 OP    ALG 05",66f,10f,"#b3bfd0")
        paint.color = 0x18ffffff
        for (i in 12..228 step 12) canvas.drawLine(i.toFloat(),77f,i.toFloat(),156f,paint)
        for (i in 77..156 step 13) canvas.drawLine(12f,i.toFloat(),228f,i.toFloat(),paint)
        paint.color = Color.parseColor("#4ae4ed"); paint.strokeWidth = 2f
        fun wave(i: Int) = (116 - sin(i * PI / 43) * 24 - sin(i * PI / 13) * 7).toFloat()
        for (i in 12..227) canvas.drawLine(i.toFloat(),wave(i),i+1f,wave(i+1),paint)
        label("KNOB 1    /    ATTACK",182f,11f,"#b3bfd0")
        label("46",211f,23f,"#cbef77")
        canvas.drawRect(13f,219f,93f,224f,paint)
        val pixels = IntArray(240*240)
        bitmap.getPixels(pixels,0,240,0,0,240,240)
        return PanelFrame(240,240,pixels,1)
    }
}
