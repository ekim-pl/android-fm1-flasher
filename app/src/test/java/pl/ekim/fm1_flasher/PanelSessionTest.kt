package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class PanelSessionTest {
    private val endpoint = Endpoint(1, "/one", 3)
    private val route = PanelRoute(endpoint, 1, PanelPort(endpoint, true, 0, ""), PanelPort(endpoint, false, 1, ""))
    private val device = FleetDevice("1", "FM", endpoint = endpoint, model = InstrumentModel.FM1)
    private val main = LinkedBlockingQueue<() -> Unit>()
    private val sent = LinkedBlockingQueue<ByteArray>()
    private var closes = 0
    private var closeFailure = false
    private var writeFailure = false
    private var opening = {}
    private val session = PanelSession(main::add) { _, _, _ ->
        opening()
        object : PanelLink {
            override fun send(bytes: ByteArray) { check(!writeFailure); sent.add(bytes) }
            override fun close() { closes++; check(!closeFailure) }
        }
    }

    private fun finish() = checkNotNull(main.poll(2, TimeUnit.SECONDS)).invoke()

    @Test fun onlyLatestPermissionCanStartAnOpen() {
        val token = session.reserve(device, route, PanelMode.V1, null)!!
        assertNull(session.reserve(device, route, PanelMode.V1, null))
        session.stop()
        val second = session.reserve(device, route, PanelMode.V1, null)!!
        assertTrue(second > token)
        session.permission(token, true)
        assertEquals(PanelPhase.PERMISSION, session.state.value.phase)
        session.permission(second, false)
        assertEquals(PanelPhase.OFF, session.state.value.phase)
        assertEquals("usb_permission_denied", session.state.value.error)
        assertTrue(sent.isEmpty())
        session.destroy()
    }

    @Test fun removalWhileOpeningNeverSends() {
        val gate = java.util.concurrent.CountDownLatch(1)
        opening = { gate.await(2, TimeUnit.SECONDS); Unit }
        session.permission(session.reserve(device, route, PanelMode.V1, null)!!, true)
        session.removed(route.usbPath)
        gate.countDown()
        finish()
        assertTrue(sent.isEmpty())
        assertEquals(PanelPhase.OFF, session.state.value.phase)
        session.destroy()
    }

    @Test fun takeoverRunsOnMainAfterGuardAndClose() {
        session.permission(session.reserve(device, route, PanelMode.V1, null)!!, true)
        assertArrayEquals(Protocol.hex("f0 7d 46 53 01 f7"), sent.poll(2, TimeUnit.SECONDS))
        var taken = false
        session.stop {
            MidiSessionGuard.acquire()
            try { taken = true; assertEquals(1, closes) } finally { MidiSessionGuard.release() }
        }
        assertFalse(taken)
        assertNull(session.reserve(device, route, PanelMode.V1, null))
        finish()
        assertTrue(taken)
        assertTrue(sent.isEmpty())
        session.destroy()
    }

    @Test fun closeFailureAbortsTakeover() {
        closeFailure = true
        session.permission(session.reserve(device, route, PanelMode.V1, null)!!, true)
        assertNotNull(sent.poll(2, TimeUnit.SECONDS))
        session.stop { fail("should not proceed") }
        finish()
        assertNotNull(session.state.value.error)
        session.destroy()
    }

    @Test fun noEchoDetectionAndThreeSecondTimeout() {
        val stream = PanelStream(device, PanelMode.V1, null, {}, {}, sent::add)
        stream.tick(0)
        val full = Protocol.hex("f0 7d 46 53 01 f7")
        val small = Protocol.hex("f0 7d 46 53 00 f7")
        assertArrayEquals(full, sent.remove())
        stream.receive(full)
        stream.tick(999)
        assertTrue(sent.isEmpty())
        stream.tick(1000)
        stream.tick(2000)
        assertArrayEquals(small, sent.remove())
        assertArrayEquals(small, sent.remove())
        assertEquals("panel_no_image", runCatching { stream.tick(3000) }.exceptionOrNull()?.message)
        assertTrue(sent.isEmpty())
    }

    @Test fun staticImageSurvivesSilenceAndGapsRequestOneRefreshPerSecond() {
        val stream = PanelStream(device, PanelMode.V1, null, {}, {}, sent::add)
        stream.tick(0)
        sent.remove()
        stream.receive(Protocol.hex("f0 7d 46 53 01 00 00 00 00 01 01 00 00 f7"))
        stream.tick(4000)
        assertArrayEquals(Protocol.hex("f0 7d 46 53 00 f7"), sent.remove())
        stream.gap()
        stream.tick(4010)
        stream.gap()
        stream.tick(5000)
        assertArrayEquals(Protocol.hex("f0 7d 46 53 01 f7"), sent.remove())
        assertTrue(sent.isEmpty())
    }

    @Test fun boundedCallbacksSignalLossAndCopyOnlySlice() {
        val queue = PanelInbox()
        val data = byteArrayOf(1,2,3)
        queue.accept(data, 1, 1)
        data[1] = 4
        assertArrayEquals(byteArrayOf(2), queue.poll())
        repeat(257) { queue.accept(data, 1, 1) }
        assertTrue(queue.poll()!!.isEmpty())
        queue.accept(ByteArray(262145), 0, 262145)
        assertTrue(queue.poll()!!.isEmpty())
    }

    private val encoder = ControlId(PanelKind.ENCODER, 0)
    private val home = ControlId(PanelKind.BUTTON, 8)
    private fun activeStream(): PanelStream {
        val stream = PanelStream(device, PanelMode.REMOTE, null, {}, {}, sent::add)
        stream.tick(0)
        sent.remove()
        stream.receive(Protocol.hex("f0 7d 46 53 01 00 00 00 00 01 01 00 00 f7"))
        return stream
    }

    @Test fun mergesAdjacentStepsWithoutCrossingButtonEdges() {
        val queue = PanelCommands()
        val stream = activeStream()
        queue.offer(PanelAction(encoder, 2))
        queue.offer(PanelAction(encoder, 3))
        queue.offer { press(1, home) }
        queue.offer(PanelAction(encoder, -1))
        queue.offer { release(1) }
        while (queue.runNext(stream)) Unit
        assertEquals(4, sent.size)
        assertArrayEquals(Protocol.hex("f0 7d 46 53 04 00 05 f7"), sent.remove())
        assertArrayEquals(Protocol.hex("f0 7d 46 53 07 08 01 f7"), sent.remove())
        assertArrayEquals(Protocol.hex("f0 7d 46 53 04 00 7f f7"), sent.remove())
        assertArrayEquals(Protocol.hex("f0 7d 46 53 07 08 00 f7"), sent.remove())
    }

    @Test fun overloadDropsPendingPressesAndReleasesExactlyOnce() {
        val queue = PanelCommands()
        val stream = activeStream()
        stream.press(1, home)
        repeat(257) { queue.offer { press(2, ControlId(PanelKind.BUTTON, 0)) } }
        queue.offer { press(3, ControlId(PanelKind.BUTTON, 1)) }
        while (queue.runNext(stream)) Unit
        stream.close()
        assertEquals(2, sent.size)
        sent.remove()
        assertArrayEquals(Protocol.hex("f0 7d 46 53 07 08 00 f7"), sent.remove())
    }

    @Test fun writeFailureClosesLinkAndReturnsToOff() {
        writeFailure = true
        session.permission(session.reserve(device, route, PanelMode.V1, null)!!, true)
        finish()
        assertEquals(1, closes)
        assertEquals(PanelPhase.OFF, session.state.value.phase)
        assertEquals("midi_disconnected", session.state.value.error)
        assertTrue(sent.isEmpty())
        session.destroy()
    }

    @Test fun autoRetriesV1WithAFreshParserAndNeverEnablesRemote() {
        var state = PanelState()
        val stream = PanelStream(device, PanelMode.AUTO, null, { state = it }, {}, sent::add)
        stream.tick(0)
        assertArrayEquals(Protocol.hex("f0 7d 42 53 00 02 01 f7"), sent.remove())
        stream.receive(Protocol.hex("f0 7d 46 53 01 00 00 00 00 01 01 00 00"))
        stream.tick(3000)
        assertArrayEquals(Protocol.hex("f0 7d 46 53 01 f7"), sent.remove())
        stream.receive(Protocol.hex("f7"))
        assertFalse(state.image)
        stream.receive(Protocol.hex("f0 7d 46 53 01 00 00 00 00 01 01 00 00 f7"))
        assertTrue(state.image)
        stream.press(1, home)
        assertTrue(sent.isEmpty())
        assertTrue(state.remoteControls.isEmpty())
    }

    @Test fun baseRequiresVersionAndUsesMirrorOffForFinalRelease() {
        var state = PanelState()
        val stream = PanelStream(device, PanelMode.BASE, null, { state = it }, {}, sent::add)
        stream.tick(0)
        sent.remove()
        stream.receive(Protocol.frame(0x52, byteArrayOf(0,0,1,1,0,0,0)))
        assertTrue(state.image)
        assertTrue(state.remoteControls.isEmpty())
        stream.receive(Protocol.frame(0x50, byteArrayOf(2,1,-17,-17)))
        assertTrue(home in state.remoteControls)
        stream.press(1, home)
        stream.tick(20)
        assertArrayEquals(Protocol.frame(0x54, byteArrayOf(1,1,6,1,0)), sent.remove())
        stream.close()
        assertArrayEquals(Protocol.frame(0x50, byteArrayOf(0)), sent.remove())
        assertTrue(sent.isEmpty())
    }

    @Test fun releaseCancelsUnsentMirrorPressWhileWaitingForAck() {
        val stream = PanelStream(device, PanelMode.BASE, null, {}, {}, sent::add)
        stream.tick(0)
        sent.remove()
        stream.receive(Protocol.frame(0x50, byteArrayOf(4,1,-17,-17)))
        stream.receive(Protocol.frame(0x52, byteArrayOf(0,0,1,1,0,0,0)))
        stream.press(1, home)
        stream.tick(20)
        sent.remove()
        stream.press(2, ControlId(PanelKind.BUTTON,12))
        stream.releaseAll()
        stream.receive(Protocol.frame(0x54, byteArrayOf(1,1,1)))
        stream.tick(30)
        assertArrayEquals(Protocol.frame(0x54, byteArrayOf(2,1,6,0,0)),sent.remove())
        stream.receive(Protocol.frame(0x54, byteArrayOf(2,1,1)))
        stream.tick(40)
        assertTrue(sent.isEmpty())
    }
}
