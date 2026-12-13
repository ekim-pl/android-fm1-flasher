package pl.ekim.fm1_flasher

import java.util.concurrent.Executors
import java.util.concurrent.locks.LockSupport
import kotlinx.coroutines.flow.MutableStateFlow

/** An empty chunk is a discontinuity. Never splice bytes across a dropped packet. */
internal class PanelInbox {
    private val chunks = ArrayDeque<ByteArray>()
    private var bytes = 0

    @Synchronized fun accept(data: ByteArray, offset: Int, count: Int) {
        if (count <= 0) return
        if (count > 256 * 1024 - bytes || chunks.size == 256) {
            chunks.clear()
            bytes = 0
            chunks += byteArrayOf()
        } else {
            chunks += data.copyOfRange(offset, offset + count)
            bytes += count
        }
    }

    @Synchronized fun poll(): ByteArray? = chunks.removeFirstOrNull()?.also { bytes -= it.size }
}

/** Main thread reserves a request. All I/O and both sides of the guard run on one worker. */
internal class PanelSession(
    private val post: (() -> Unit) -> Unit,
    private val open: (PanelRoute, () -> Boolean, (ByteArray, Int, Int) -> Unit) -> PanelLink,
) {
    val state = MutableStateFlow(PanelState())
    val frames = MutableStateFlow<PanelFrame?>(null)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "panel-midi") }
    private var sequence = 0L
    private var current: Request? = null
    private var takeover: (() -> Unit)? = null
    private var destroyed = false

    private class Request(val token: Long, val device: FleetDevice, val route: PanelRoute,
                          val mode: PanelMode, val profile: PanelMidiProfile?) {
        @Volatile var running = true
        @Volatile var detached = false
        var interfaceLost = false
        val inbox = PanelInbox()
        val inputs = PanelCommands()
    }

    fun reserve(device: FleetDevice, route: PanelRoute, mode: PanelMode, profile: PanelMidiProfile?): Long? {
        if (current != null || destroyed) return null
        if (device.endpoint != route.endpoint || device.identity?.isLoader == true ||
            mode == PanelMode.REMOTE && device.model != InstrumentModel.FM1 ||
            mode == PanelMode.BASE && device.model == null || !device.matches(profile)) {
            reject("connect_error")
            return null
        }
        current = Request(++sequence, device, route, mode, profile)
        state.value = PanelState(PanelPhase.PERMISSION, mode, profile = profile)
        return sequence
    }

    fun reject(reason: String) {
        if (current == null) state.value = PanelState(error = reason)
    }

    fun permission(token: Long, granted: Boolean) {
        val request = current ?: return
        if (request.token != token || state.value.phase != PanelPhase.PERMISSION) return
        if (!granted) {
            current = null
            reject("usb_permission_denied")
            return
        }
        state.value = state.value.copy(phase = PanelPhase.OPENING)
        worker.execute {
            var failure: String? = null
            try {
                MidiSessionGuard.acquire()
                try {
                    if (request.running) run(request)
                } finally { MidiSessionGuard.release() }
            } catch (error: Exception) {
                failure = when (error.message) {
                    "midi_busy", "midi_open_timeout", "usb_port_gone", "panel_no_image" -> error.message
                    else -> "midi_disconnected"
                }
            } finally {
                post { finish(request, failure) }
            }
        }
    }

    private fun run(request: Request) {
        open(request.route, { request.running }, request.inbox::accept).use { link ->
            if (!request.running) return
            val stream = PanelStream(request.device, request.mode, request.profile,
                { next -> synchronized(this) { if (request.running) state.value = next } },
                { frame -> synchronized(this) { if (request.running) frames.value = frame } },
                link::send)
            try {
                while (request.running) {
                    val command = request.inputs.runNext(stream)
                    if (!request.running) break
                    stream.tick(System.nanoTime() / 1_000_000)
                    val chunk = request.inbox.poll()
                    if (chunk != null) {
                        if (chunk.isEmpty()) stream.gap() else stream.receive(chunk)
                    } else if (!command) LockSupport.parkNanos(2_000_000)
                }
            } finally {
                if (!request.detached) stream.close()
            }
        }
    }

    private fun commands() = current?.takeIf { it.running && state.value.phase == PanelPhase.ACTIVE }?.inputs

    fun input(command: PanelStream.() -> Unit) { commands()?.offer(command) }
    fun releaseAll() { commands()?.releaseAll() }
    fun input(action: PanelAction) { commands()?.offer(action) }

    fun removed(path: String) {
        if (current?.route?.usbPath == path) {
            current?.detached = true
            stop()
        }
    }

    fun removed(id: Int) {
        val route = current?.route ?: return
        if (id == route.to.endpoint.id) removed(route.usbPath)
        else if (id == route.endpoint.id || id == route.from.endpoint.id) {
            current?.interfaceLost = true
            stop()
        }
    }

    fun stop(next: (() -> Unit)? = null) {
        val request = current
        if (request == null) { next?.invoke(); return }
        if (takeover == null) takeover = next
        val permission = state.value.phase == PanelPhase.PERMISSION
        synchronized(this) {
            request.running = false
            frames.value = null
            state.value = PanelState(PanelPhase.CLOSING, request.mode)
        }
        if (permission) finish(request, null)
    }

    private fun finish(request: Request, failure: String?) {
        if (request !== current) return
        val next = takeover
        takeover = null
        current = null
        frames.value = null
        val reason = when {
            request.detached || request.interfaceLost -> "usb_port_gone"
            !request.running && failure == "usb_port_gone" -> null
            else -> failure
        }
        state.value = PanelState(mode = request.mode, error = reason)
        if (!destroyed && reason == null) next?.invoke()
    }

    fun destroy() {
        destroyed = true
        takeover = null
        stop()
        worker.shutdown()
    }
}

internal fun FleetDevice.matches(profile: PanelMidiProfile?) = profile == null ||
    (model == profile.model && identity?.version.orEmpty() == profile.version)

/** Queue operations are short. The worker always releases the queue lock before MIDI writes. */
internal class PanelCommands {
    private data class Command(val action: PanelAction?, val run: PanelStream.() -> Unit)
    private val pending = ArrayDeque<Command>()
    private var overloaded = false

    @Synchronized fun offer(action: PanelAction) {
        val last = pending.lastOrNull()?.action
        val merged = if (last != null && action.control == last.control && action.control.kind == PanelKind.ENCODER &&
            last.value.toLong() * action.value > 0 && last.value.toLong() + action.value in -63L..63L) {
            pending.removeLast()
            action.copy(value = last.value + action.value)
        } else action
        enqueue(Command(merged) { send(merged) })
    }

    @Synchronized fun offer(command: PanelStream.() -> Unit) = enqueue(Command(null, command))

    @Synchronized fun releaseAll() {
        pending.clear()
        overloaded = true
    }

    private fun enqueue(command: Command) {
        if (overloaded) return
        if (pending.size >= 256) {
            pending.clear()
            overloaded = true
        } else pending.add(command)
    }

    fun runNext(stream: PanelStream): Boolean {
        val command = synchronized(this) {
            if (overloaded) {
                overloaded = false
                Command(null) { releaseAll() }
            } else pending.removeFirstOrNull()
        } ?: return false
        command.run.invoke(stream)
        return true
    }
}
