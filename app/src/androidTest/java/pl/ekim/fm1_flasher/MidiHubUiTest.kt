package pl.ekim.fm1_flasher

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.view.MotionEvent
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
import kotlin.math.*

@Suppress("DEPRECATION")
class MidiHubUiTest : InstrumentationTestCase() {
    private val item = HubOutput(HubRoute(ClockTarget("usb", ClockTransport.USB, "cable"),
        channel=16,program=23), "Hub fixture","USB 003",selected=true)
    private val moves = mutableListOf<Pair<String,XyPoint>>()
    private var immersive = false
    private var sent = 0
    private val fake = object : HubBackend {
        override val state = MutableStateFlow(HubState(outputs=listOf(item),phase=HubPhase.PLAYING))
        override fun refresh() {}
        override fun select(id: String) {}
        override fun confirmDistinct(confirmed: Boolean) {}
        override fun cancelScan() {}
        override fun stop() { state.value = state.value.copy(phase=HubPhase.OFF) }
        override fun setTempo(bpm: Int) {}
        override fun update(route: HubRoute) {}
        override fun rename(id: String, alias: String, color: Int) {}
        override fun xy(id: String, point: XyPoint) {
            moves += id to point
            state.value = state.value.withPosition(id,point)
        }
        override fun testNote(id: String) {}
        override fun sendProgram(id: String) { sent++ }
        override fun releaseNote() {}
        override fun connect(play: Boolean) {}
        override fun scanBle() {}
        override fun fullscreen(enabled: Boolean) { immersive = enabled }
    }
    private val app = object : AppBackend {
        override val hub = fake
        override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false, experimental = true,
            status = AppText.Plain("Test fixture"), fleetAvailable = true,  language = "en"))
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
                                    activity.AndroidContent(app)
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
            waitFor("Test fixture")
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
                if (node == null) {
                    roots.filter { it.view.isAttachedToWindow }
                        .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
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


    private fun screenKeptOn() = activity.window.attributes.flags and
        android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0

    private fun tapPad(x: Float, y: Float) {
        waitFor("MIDI X/Y")
        instrumentation.runOnMainSync {
            val pad = checkNotNull(find("MIDI X/Y")).boundsInWindow
            val time = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(time,time,action,pad.left + pad.width*x,pad.top + pad.height*y,0)
                try { activity.dispatchTouchEvent(event) } finally { event.recycle() }
            }
        }
        instrumentation.waitForIdleSync()
    }

    fun testIndependentPadPositions() = withScreen {
        val radio = item.copy(route=item.route.copy(target=ClockTarget("ble",ClockTransport.BLE,"radio")),
            name="Second FM-1",detail="BLE")
        fake.state.value = fake.state.value.copy(outputs=listOf(item,radio))
        click("MIDI Hub")
        click(item.name)
        click("Full-screen X/Y")
        tapPad(.25f,.25f)
        assertEquals("usb" to XyPoint(32,95),moves.last())
        click("← Back")
        click("← Back")
        click(radio.name)
        waitFor("X · CC74  64      Y · CC71  64")
        click("Full-screen X/Y")
        tapPad(.75f,.75f)
        assertEquals("ble" to XyPoint(95,32),moves.last())
        val sentBeforeReturn = moves.size
        click("← Back")
        click("← Back")
        click(item.name)
        waitFor("X · CC74  32      Y · CC71  95")
        click("← Back")
        click(radio.name)
        click("Full-screen X/Y")
        instrumentation.runOnMainSync { wide = true }
        instrumentation.waitForIdleSync()
        waitFor("X · CC74  95      Y · CC71  32")
        assertEquals(sentBeforeReturn,moves.size)
    }

    fun testFullscreenAndChannel16() = withScreen {
        click("MIDI Hub")
        assertTrue("Keep screen awake during playback",screenKeptOn())
        click("Hub fixture")
        waitFor("CH 16 · PC 23 · Warning! When stopped, JIANT may load project 8.")
        assertEquals(0,sent)
        click("Send")
        assertEquals(1,sent)
        click("Full-screen X/Y")
        waitFor("MIDI X/Y")
        assertTrue(immersive)
        instrumentation.runOnMainSync { wide = true }
        instrumentation.waitForIdleSync()
        waitFor("Hub fixture · CH 16")
        waitFor("MIDI X/Y")
        waitFor("Stop")
        assertTrue(immersive)
        click("← Back")
        waitFor("Full-screen X/Y")
        assertFalse(immersive)
        assertTrue("Playback continues outside fullscreen",screenKeptOn())
        assertEquals(1,sent)
        click("Stop")
        waitFor("Connect")
        assertFalse(screenKeptOn())
    }
}
