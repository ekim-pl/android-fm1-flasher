package pl.ekim.fm1_flasher

import java.io.Closeable
import java.util.concurrent.locks.LockSupport

internal interface ClockPort : Closeable {
    fun send(bytes: ByteArray, dueNs: Long)
}

internal class ClockDispatch(
    private val routes: List<HubRoute>, private val ports: List<ClockPort>, start: Long, bpm100: Int,
    private val now: () -> Long = System::nanoTime
) {
    val timeline = MidiClockTimeline(start,bpm100)
    private val startClock = byteArrayOf(-6,-8)
    private val clock = byteArrayOf(-8)
    private val stop = byteArrayOf(-4)
    private val started = BooleanArray(routes.size)

    fun tick(nowNs: Long, bpm100: Int, running: () -> Boolean = { true }) {
        check(!timeline.isMissed(nowNs)) { "hub_late" }
        for (i in routes.indices) {
            if (!running()) return
            val mode = routes[i].mode
            if (mode == HubMode.CONTROL_ONLY) continue
            check(!timeline.isMissed(now())) { "hub_late" }
            val start = timeline.pulse == 0L && mode == HubMode.CLOCK_TRANSPORT
            if (start) started[i] = true
            ports[i].send(if (start) startClock else clock,timeline.dueNs)
        }
        timeline.advance(bpm100)
    }

    fun halt() {
        if (!started.any { it }) return
        repeat(3) { attempt ->
            if (attempt > 0) {
                val deadline = System.nanoTime() + 20_000_000L
                while (true) {
                    val remaining = deadline - System.nanoTime()
                    if (remaining <= 0) break
                    LockSupport.parkNanos(remaining)
                }
            }
            for (i in routes.indices) if (started[i])
                runCatching { ports[i].send(stop,System.nanoTime()) }
        }
    }
}

internal data class HubProgress(val opened: Int, val ready: Boolean = false, val playing: Boolean = false,
    val pulse: Long = 0, val lateNs: Long = 0, val spanNs: Long = 0)

/** Single-use worker. A new connection always has fresh controls and a new cancellation token. */
internal class HubSession(private val publish: (HubProgress) -> Unit, private val finished: (String?) -> Unit) {
    @Volatile private var thread: Thread? = null
    @Volatile private var stopped = false
    @Volatile private var playRequested = false
    private var hasClock = false
    @Volatile private var tempo = 12000
    val running get() = !stopped
    lateinit var controls: HubControls
        private set

    private fun wake() = LockSupport.unpark(thread)
    fun setTempo(bpm100: Int) { require(bpm100 in 4000..24000); tempo = bpm100 }
    fun startClock(): Boolean {
        if (!hasClock || stopped || playRequested) return false
        playRequested = true
        wake()
        return true
    }
    fun stop() {
        stopped = true
        if (::controls.isInitialized) controls.releaseNote()
        wake()
    }

    @Synchronized fun open(routes: List<HubRoute>, openPort: (ClockTarget) -> ClockPort, bpm100: Int, play: Boolean,
                           validate: () -> Boolean = { true }): Boolean {
        if (thread != null || stopped || routes.size !in 1..3 ||
            play && routes.all { it.mode == HubMode.CONTROL_ONLY }) return false
        setTempo(bpm100)
        hasClock = routes.any { it.mode != HubMode.CONTROL_ONLY }
        playRequested = play
        controls = HubControls(routes,::wake)
        thread = Thread({
            val ports = mutableListOf<ClockPort>()
            var failure: String? = null
            try {
                MidiSessionGuard.acquire()
                try {
                    for (route in routes) {
                        if (stopped) break
                        ports += openPort(route.target)
                        publish(HubProgress(ports.size))
                    }
                    if (!stopped) {
                        check(validate()) { "midi_disconnected" }
                        drive(routes, ports)
                    }
                } finally {
                    ports.asReversed().forEach { runCatching { it.close() }.onFailure { failure = "midi_disconnected" } }
                    MidiSessionGuard.release()
                }
            } catch (e: Exception) {
                if (!stopped) failure = when {
                    e is OperationFailed -> "midi_busy"
                    e.message in setOf("hub_late", "midi_busy", "midi_open_timeout", "usb_port_gone",
                        "midi_write_busy", "fleet_ports_ambiguous") -> e.message
                    else -> "midi_disconnected"
                }
            } finally {
                stopped = true
                finished(failure)
            }
        }, "midi-hub")
        thread!!.start()
        return true
    }

    private fun drive(routes: List<HubRoute>, ports: List<ClockPort>) {
        var clock: ClockDispatch? = null
        var late = 0L
        var span = 0L
        var lastPublish = System.nanoTime() - 100_000_000L
        val write: (Int,ByteArray) -> Unit = { i, bytes -> ports[i].send(bytes,System.nanoTime()) }
        val alive = { running }
        try {
            if (!playRequested) publish(HubProgress(routes.size,ready=true))
            while (!stopped) {
                val now = System.nanoTime()
                if (playRequested && clock == null) clock = ClockDispatch(routes,ports,now,tempo)
                val due = clock?.timeline?.dueNs
                if (clock != null && due != null && now >= due) {
                    late = maxOf(late,now-due)
                    clock.tick(now,tempo,alive)
                    val end = System.nanoTime()
                    span = maxOf(span,end-now)
                    check(end < clock.timeline.dueNs || stopped) { "hub_late" }
                    if (end - lastPublish >= 100_000_000L) {
                        publish(HubProgress(routes.size,true,true,clock.timeline.pulse,late,span))
                        lastPublish = end
                    }
                    continue
                }
                if ((due == null || due-now > 500_000L) && controls.pump(now,write=write)) continue
                val wait = if (due == null) 4_000_000L else minOf(4_000_000L,due-System.nanoTime())
                if (wait > 0) LockSupport.parkNanos(wait)
            }
        } finally {
            runCatching { controls.pump(System.nanoTime(),closing=true,write=write) }
            clock?.halt()
        }
    }
}
