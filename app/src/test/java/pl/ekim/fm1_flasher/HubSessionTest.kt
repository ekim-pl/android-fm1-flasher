package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class HubSessionTest {
    private val routes = HubMode.entries.mapIndexed { i,m ->
        HubRoute(ClockTarget("$i",ClockTransport.USB,"/$i"),m)
    }
    private class Sink : ClockPort {
        val packets = mutableListOf<List<Int>>()
        var closed = 0
        override fun send(bytes: ByteArray, dueNs: Long) { packets.add(bytes.map { it.toInt() and 255 }) }
        override fun close() { closed++ }
    }

    @Test fun threeModesAndDeadline() {
        val sinks = routes.map { Sink() }
        val dispatch = ClockDispatch(routes,sinks,0,12000) { 0L }
        dispatch.tick(0,12000)
        assertEquals(listOf(250,248), sinks[0].packets.single())
        assertEquals(listOf(248), sinks[1].packets.single())
        assertTrue(sinks[2].packets.isEmpty())
        repeat(9999) { dispatch.tick(dispatch.timeline.dueNs + 5000,12000) }
        assertEquals(10000,sinks[0].packets.size)
        assertThrows(IllegalStateException::class.java) { dispatch.tick(dispatch.timeline.dueNs+21000000,12000) }
        assertEquals(10000,sinks[1].packets.size)
    }

    @Test fun openFailureRollsBackBeforeStart() {
        val opened = mutableListOf<Sink>()
        val done = CountDownLatch(1)
        val session = HubSession({}, { done.countDown() })
        session.open(routes, {
            if (opened.size == 2) error("midi_busy")
            Sink().also { opened.add(it) }
        },12000,true)
        assertTrue(done.await(3,TimeUnit.SECONDS))
        assertEquals(2,opened.size)
        assertTrue(opened.all { it.closed==1 && it.packets.isEmpty() })
        MidiSessionGuard.acquire()
        MidiSessionGuard.release()
    }

    @Test fun noteOffStaysOnOriginalChannelAndCcIsCoalesced() {
        val inputs = HubControls(routes)
        val output = mutableListOf<Pair<Int,List<Int>>>()
        fun pump(t: Long) = inputs.pump(t) { i, b -> output.add(i to b.map { it.toInt() and 255 }) }
        inputs.update(routes[0].copy(channel=16))
        inputs.testNote("0")
        pump(0)
        inputs.update(routes[0].copy(channel=2))
        pump(10)
        assertEquals(listOf(159,60,96),output.first().second)
        assertEquals(0 to listOf(143,60,0),output.last())
        repeat(1000) { inputs.xy("2",it%128,0) }
        pump(100)
        assertEquals(2 to listOf(176,74,103),output[2])
        assertEquals(4,output.size)
        inputs.update(routes[1].copy(channel=16,program=23))
        inputs.sendProgram("1")
        pump(200)
        assertEquals(1 to listOf(207,23),output.last())
    }

    @Test fun clockUnderLoad() {
        val group = routes.map { it.copy(mode = HubMode.CLOCK_TRANSPORT) }
        val outputs = group.map { Sink() }
        val clock = ClockDispatch(group,outputs,0,24000) { 0L }
        val inputs = HubControls(group)
        inputs.testNote("2")
        repeat(10_000) { ms ->
            val t = ms * 1_000_000L
            inputs.xy("1",ms%128,127-ms%128)
            if (t >= clock.timeline.dueNs) clock.tick(t,24000)
            inputs.pump(t) { i,b -> outputs[i].send(b,t) }
        }
        for (port in outputs) assertEquals(960,port.packets.count { it.last()==248 })
        assertEquals(1,outputs[2].packets.count { it == listOf(128,60,0) })
        assertTrue(outputs[1].packets.count { it.first()==176 } in 2..600)
        assertEquals(960,outputs[0].packets.size)
        repeat(32) { assertTrue(inputs.sendProgram("2")) }
        assertFalse(inputs.sendProgram("2"))
    }

    @Test fun partialWriteFailureStopsGroupAndHidesDriverDetails() {
        val first = Sink()
        val done = CountDownLatch(1)
        var problem: String? = null
        val session = HubSession({}, { problem = it; done.countDown() })
        val broken = object : ClockPort {
            override fun send(bytes: ByteArray, dueNs: Long) { throw java.io.IOException("driver address") }
            override fun close() {}
        }
        session.open(routes,{ if (it.id=="1") broken else first },12000,true)
        assertTrue(done.await(3,TimeUnit.SECONDS))
        assertEquals(listOf(listOf(250,248),listOf(252),listOf(252),listOf(252)),first.packets)
        assertEquals("midi_disconnected",problem)
    }

    @Test fun staleGroupNeverStarts() {
        val sinks = routes.map { Sink() }
        val done = CountDownLatch(1)
        HubSession({}, { done.countDown() }).open(routes,{ sinks[it.id.toInt()] },12000,true) { false }
        assertTrue(done.await(3,TimeUnit.SECONDS))
        assertTrue(sinks.all { it.closed==1 && it.packets.isEmpty() })
    }

    @Test fun controlsOnlyCannotStartEvenAfterConnect() {
        val ready = CountDownLatch(1)
        val done = CountDownLatch(1)
        val sink = Sink()
        val session = HubSession({ if (it.ready) ready.countDown() }, { done.countDown() })
        session.open(listOf(routes.last()),{ sink },12000,false)
        try {
            assertTrue(ready.await(3,TimeUnit.SECONDS))
            assertEquals(false,session.startClock())
        } finally {
            session.stop()
            session.stop()
        }
        assertTrue(done.await(3,TimeUnit.SECONDS))
        assertEquals(1,sink.closed)
        assertTrue(sink.packets.isEmpty())
    }

    @Test fun slowFirstPortPreventsStaleStartOnOtherPorts() {
        var now = 0L
        val first = Sink()
        val slow = object : ClockPort by first {
            override fun send(bytes: ByteArray, dueNs: Long) {
                first.send(bytes, dueNs)
                now += 20_833_333L
            }
        }
        val other = Sink()
        val group = routes.take(2).map { it.copy(mode = HubMode.CLOCK_TRANSPORT) }
        val clock = ClockDispatch(group, listOf(slow,other),0,12000) { now }
        assertThrows(IllegalStateException::class.java) { clock.tick(0,12000) }
        clock.halt()
        assertTrue(other.packets.isEmpty())
        assertEquals(listOf(252),first.packets.last())
    }

    @Test fun changingChannelDuringXDiscardsOldY() {
        val inputs = HubControls(routes)
        val output = mutableListOf<Int>()
        inputs.xy("0",127,12)
        inputs.pump(0) { _, bytes ->
            output += bytes[1].toInt()
            inputs.update(routes[0].copy(channel = 2))
        }
        assertEquals(listOf(74),output)
        inputs.xy("0",1,2)
        inputs.pump(50_000_000) { _, bytes ->
            output += bytes[1].toInt()
            inputs.releaseNote()
        }
        assertEquals(listOf(74,74),output)
    }
}
