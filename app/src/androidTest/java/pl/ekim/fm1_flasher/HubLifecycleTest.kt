package pl.ekim.fm1_flasher

import android.content.*
import android.os.IBinder
import android.test.InstrumentationTestCase
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Real Activity, service, coordinator and worker. Only grants and physical MIDI I/O are fake. */
@Suppress("DEPRECATION")
class HubLifecycleTest : InstrumentationTestCase() {
    private class Ports : HubConnections {
        lateinit var answer: (Boolean) -> Unit
        val opened = AtomicInteger()
        val started = AtomicInteger()
        val closed = AtomicInteger()
        val opening = CountDownLatch(1)
        val closing = CountDownLatch(1)
        val allowOpen = CountDownLatch(1)
        val allowClose = CountDownLatch(1)
        override fun grant(target: ClockTarget, result: (Boolean) -> Unit) { answer = result }
        override fun valid(target: ClockTarget) = true
        override fun open(target: ClockTarget, valid: () -> Boolean, record: (Int) -> Unit): ClockPort {
            opened.incrementAndGet()
            opening.countDown()
            check(allowOpen.await(10,TimeUnit.SECONDS))
            return object : ClockPort {
                override fun send(bytes: ByteArray, dueNs: Long) {
                    if (bytes.first().toInt() == -6) started.incrementAndGet()
                }
                override fun close() {
                    closing.countDown()
                    check(allowClose.await(10,TimeUnit.SECONDS))
                    closed.incrementAndGet()
                }
            }
        }
    }

    private fun waitFor(condition: () -> Boolean) {
        repeat(200) { if (condition()) return; Thread.sleep(25) }
        assertTrue("Timed out waiting for MIDI Hub",condition())
    }

    fun testReplugCancellationRotationAndClose() {
        val context = instrumentation.targetContext
        var activity = instrumentation.startActivitySync(Intent(context,ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        lateinit var service: FlasherService
        val ready = CountDownLatch(1)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                service = (binder as FlasherService.LocalBinder).service
                ready.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName) {}
        }
        assertTrue(context.bindService(Intent(context,FlasherService::class.java),connection,Context.BIND_AUTO_CREATE))
        val cancelled = Ports()
        val live = Ports()
        var previous: Boolean? = null
        try {
            assertTrue(ready.await(10,TimeUnit.SECONDS))
            waitFor { activity.hub != null && !service.state.busy }
            previous = service.state.experimental
            val hub = service.hub
            fun wire(epoch: Int) {
                val route = HubRoute(ClockTarget("usb:test:$epoch",ClockTransport.USB,"/fake"))
                hub.state.value = HubState(outputs=listOf(HubOutput(route,"FM-1","USB",selected=true)),bpm=40)
            }
            val stale = Ports()
            instrumentation.runOnMainSync {
                service.setExperimental(true)
                wire(1)
                hub.connect(true,stale)
                hub.refresh() // the simulated attachment is absent from Android
                wire(2)
                hub.connect(true,cancelled)
                stale.answer(true)
                cancelled.answer(true)
            }
            assertTrue(cancelled.opening.await(5,TimeUnit.SECONDS))
            assertEquals(0,stale.opened.get())
            instrumentation.runOnMainSync { hub.stop() }
            cancelled.allowOpen.countDown()
            cancelled.allowClose.countDown()
            waitFor { !hub.busy }
            assertEquals(0,cancelled.started.get())
            assertEquals(1,cancelled.closed.get())

            live.allowOpen.countDown()
            instrumentation.runOnMainSync {
                hub.connect(false,live)
                live.answer(true)
            }
            waitFor { hub.state.value.phase == HubPhase.READY }
            val point = XyPoint(19,103)
            instrumentation.runOnMainSync { hub.xy(hub.state.value.selected.single().id,point) }
            val monitor = instrumentation.addMonitor(ComposeActivity::class.java.name,null,false)
            try {
                instrumentation.runOnMainSync { activity.recreate() }
                activity = instrumentation.waitForMonitorWithTimeout(monitor,10000) as ComposeActivity
            } finally { instrumentation.removeMonitor(monitor) }
            waitFor { activity.hub != null }
            assertSame(hub.state,activity.hub!!.state)
            assertEquals(point,activity.hub!!.state.value.selected.single().position)
            assertEquals(HubPhase.READY,hub.state.value.phase)
            instrumentation.runOnMainSync {
                activity.hub!!.connect(true)
                activity.hub!!.connect(true)
            }
            waitFor { live.started.get() > 0 }
            instrumentation.runOnMainSync { activity.finish() }
            assertTrue(live.closing.await(5,TimeUnit.SECONDS))
            assertEquals(HubPhase.CLOSING,hub.state.value.phase)
            var ran = false
            instrumentation.runOnMainSync { service.stopPanelThen { ran = true } }
            live.allowClose.countDown()
            waitFor { !hub.busy }
            assertFalse(ran)
            assertEquals(1,live.opened.get())
            assertEquals(1,live.started.get())
            assertEquals(1,live.closed.get())
        } finally {
            for (p in listOf(cancelled,live)) {
                p.allowOpen.countDown()
                p.allowClose.countDown()
            }
            instrumentation.runOnMainSync {
                previous?.let { service.hub.stop(); service.setExperimental(it) }
                if (!activity.isFinishing) activity.finish()
            }
            context.unbindService(connection)
        }
    }
}
