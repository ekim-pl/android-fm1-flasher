package pl.ekim.fm1_flasher

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class PanelHandoffTest {
    private val callbacks = LinkedBlockingQueue<() -> Unit>()
    private val wire = LinkedBlockingQueue<Pair<String,List<Int>>>()
    private var closes = 0
    private val session = PanelSession(callbacks::add) { route, _, _ ->
        object : PanelLink {
            override fun send(bytes: ByteArray) {
                wire.add(route.usbPath to bytes.map { it.toInt() and 255 })
            }
            override fun close() { closes++ }
        }
    }

    private fun start(cycle: Int): PanelRoute {
        val path = "/hub/${cycle % 2}"
        val port = Endpoint(cycle % 2, path, cycle.toLong())
        val route = PanelRoute(port,cycle.toLong(),PanelPort(port,true,0,"Music"),
            PanelPort(port.copy(id=port.id+10),false,1,"Music"))
        val device = FleetDevice("FM", "FM",endpoint=port, model=InstrumentModel.FM1)
        val key = ControlId(PanelKind.KEY,0)
        val profile = PanelMidiProfile(InstrumentModel.FM1,"test","","A",mapOf(key to PanelBinding(MidiType.NOTE,1,65)))
        session.permission(session.reserve(device,route,PanelMode.MIDI,profile)!!,true)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (session.state.value.phase != PanelPhase.ACTIVE && System.nanoTime() < deadline) Thread.sleep(1)
        session.input { press(0,key) }
        assertEquals(path to listOf(144,65,127),wire.poll(2,TimeUnit.SECONDS))
        return route
    }

    @Test fun losingOnlyTheReceiveInterfaceReleasesOnTheWorkingSendInterface() {
        val route = start(1)
        session.removed(route.from.endpoint.id)
        checkNotNull(callbacks.poll(2,TimeUnit.SECONDS)).invoke()
        assertEquals(route.usbPath to listOf(128,65,0),wire.poll())
        assertEquals("usb_port_gone",session.state.value.error)
        session.destroy()
    }

    @Test fun alternateTwoTargetsAndTransferToFakeWritersOrDetach() {
        val operations = listOf("logger","diagnostics","DX7","ROM","OTA")
        repeat(20) { i ->
            val route = start(i)
            val operation = operations[i % operations.size]
            val unplug = i % 2 == i / 10
            var taken: String? = null
            if (unplug) session.removed(route.usbPath)
            else session.stop {
                MidiSessionGuard.acquire()
                try {
                    assertEquals(i+1,closes)
                    taken = operation
                } finally { MidiSessionGuard.release() }
            }
            checkNotNull(callbacks.poll(2,TimeUnit.SECONDS)).invoke()
            if (!unplug) {
                assertEquals(operation,taken)
                assertEquals(route.usbPath to listOf(128,65,0),wire.poll())
            }
            assertTrue(wire.isEmpty())
            assertEquals(PanelPhase.OFF, session.state.value.phase)
        }
        assertEquals(20,closes)
        session.destroy()
    }
}
