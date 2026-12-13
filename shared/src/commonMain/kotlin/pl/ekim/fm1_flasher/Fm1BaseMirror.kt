package pl.ekim.fm1_flasher

/** fm1-base mirror and FRASIL. The 00 59 packing is shared with Protocol, only mirror commands are used. */
class Fm1BaseMirror(private val model: InstrumentModel = InstrumentModel.FM1) : PanelProtocol {
    private val screen = PanelBuffer()
    private val capabilities = PanelCapabilities(PanelTarget(model), remoteProfile = model, declared = true)
    private var expected: Int? = null
    override var remoteAvailable = false
        private set
    override val remoteControls get() = if (remoteAvailable) capabilities.remoteControls else emptySet()
    override var needsRefresh = false
        private set

    override fun hello(full: Boolean): ByteArray {
        if (full) {
            needsRefresh = false
            expected = null
        }
        return Protocol.frame(0x50, byteArrayOf(if (full) 2 else 1))
    }

    override fun frame() = screen.snapshot()

    override fun goodbye(): ByteArray {
        disableRemote()
        return Protocol.frame(0x50, byteArrayOf(0))
    }

    private fun disableRemote() {
        remoteAvailable = false
        busy = null
        queue.clear()
        held.clear()
    }

    override fun gap() {
        screen.gap()
        needsRefresh = true
        expected = null
    }

    override fun decode(message: ByteArray): PanelEvent? {
        // MR_CAP + MR_ROWMAX + rectangle header + envelope, packed to 7-bit groups.
        if (message.size !in 10..1132 || message[1].toInt() != 0 || message[2].toInt() != 0x32) return null
        val command = (message[3].toInt() ushr 2) or ((message[4].toInt() and 7) shl 5)
        if (command !in 0x50..0x54) return null
        val body = Protocol.payload(message, command) ?: run {
            if (command == 0x51 || command == 0x52) gap()
            return null
        }
        when (command) {
            0x50 -> if (body.size == 4) {
                remoteAvailable = body[0].toInt() in 2..5 && body[1].toInt() == 1 &&
                    body.u8(2) == LCD - 1 && body.u8(3) == LCD - 1
                if (!remoteAvailable) disableRemote()
            }
            0x51, 0x52 -> {
                if (!rectangle(body, command == 0x52)) {
                    gap()
                    return null
                }
                val seq = body.u8(4)
                if (expected != null && expected != seq) needsRefresh = true
                expected = (seq + 1) and 255
                return PanelEvent.Pixels
            }
            0x53 -> if (body.size == 21 || body.size == 27) {
                return PanelEvent.Leds(lights(body, 15), if (body.size == 27) lights(body, 21) else emptySet())
            }
            0x54 -> if (body.size == 3 && body.u8(0) == sequence && body.u8(1) == busy?.op) {
                if (body.u8(2) != 1) refused = true
                busy = null
            }
        }
        return null
    }

    private fun lights(body: ByteArray, offset: Int) = buildSet {
        for (i in 0..13) if (body.bit(offset, i)) {
            add(ControlId(PanelKind.BUTTON, if (model == InstrumentModel.FM1) (i + 2) % 14 else i))
        }
        for (i in 0..26) if (body.bit(offset + 2, i)) {
            add(ControlId(PanelKind.KEY, if (model == InstrumentModel.FM1) i else i + 5))
        }
    }

    private fun ByteArray.bit(offset: Int, index: Int) = u8(offset + index / 8) and (1 shl (index % 8)) != 0
    private fun ByteArray.u8(at: Int) = this[at].toInt() and 255

    private fun rectangle(b: ByteArray, fill: Boolean): Boolean {
        if (b.size < 6) return false
        val x = b.u8(0)
        val y = b.u8(1)
        val w = b.u8(2)
        val h = b.u8(3)
        if (w == 0 || h == 0 || x + w > LCD || y + h > LCD) return false
        if (fill) {
            if (b.size != 7) return false
            screen.scratch.fill((b.u8(5) * 256 + b.u8(6)).toShort(), 0, w * h)
        } else if (!expand(b, w * h)) return false
        screen.commit(x, y, w, h)
        return true
    }

    private fun expand(b: ByteArray, total: Int): Boolean {
        val cache = IntArray(64)
        var color = 0
        var i = 5
        var n = 0
        while (i < b.size) {
            val op = b.u8(i++)
            val count = when {
                op < 128 -> op + 1
                op < 192 -> {
                    color = cache[op and 63]
                    1
                }
                else -> {
                    if (i + 1 >= b.size) return false
                    color = b.u8(i++) * 256 + b.u8(i++)
                    cache[((color * 40503) ushr 10) and 63] = color
                    (op and 63) + 1
                }
            }
            if (n + count > total) return false
            screen.scratch.fill(color.toShort(), n, n + count)
            n += count
        }
        return n == total
    }

    private data class Request(val action: PanelAction, val op: Int, val a: Int, val b: Int)
    private val queue = ArrayDeque<Request>()
    private val held = mutableSetOf<ControlId>()

    // Keep an ACK in flight, drop unsent contacts, then release only transmitted downs.
    override fun cancelPending() {
        queue.clear()
        held.toList().asReversed().forEach { encode(PanelAction(it, 0)) }
    }

    private var busy: Request? = null
    private var sequence = 0
    private var attempts = 0
    private var nextTry = 0L
    private var refused = false
    override val lastRemoteAction get() = busy?.action

    override fun encode(action: PanelAction): List<ByteArray> {
        val (control, value) = action
        if (control !in remoteControls) return emptyList()
        val fm = model == InstrumentModel.FM1
        val id = control.index
        when (control.kind) {
            PanelKind.BUTTON -> if (value in 0..1)
                enqueue(Request(action, 1, if (fm) (id + 12) % 14 else id, value))
            PanelKind.KEY -> if (value in 0..1)
                enqueue(Request(action, 2, if (fm) id else id - 5, value))
            PanelKind.ENCODER -> if (value in -1024..1024) {
                val role = if (fm) FM_ENCODERS[id] else SMK_ENCODERS[id]
                var left = value
                while (left != 0) {
                    val delta = left.coerceIn(-127, 127)
                    enqueue(Request(action.copy(value = delta), 3, role, delta))
                    left -= delta
                }
            }
            PanelKind.MASTER -> if (value in 0..1023) {
                val level = (value * 4096 + 511) / 1023
                enqueue(Request(action, 4, level and 255, level ushr 8))
            }
            else -> Unit
        }
        return emptyList()
    }

    private fun enqueue(request: Request) {
        if (request.op == 4 && queue.lastOrNull()?.op == 4) queue.removeLast()
        if (queue.size >= 64) {
            queue.removeAll { it.op == 3 || it.op == 4 }
            if (request.op >= 3) return
        }
        // On unacknowledged contact overload terminate the session (mirror off releases all).
        check(queue.size < 128) { "panel_remote_overflow" }
        queue.addLast(request)
    }

    override fun pollRemote(nowMs: Long): ByteArray? {
        check(!refused) { "panel_remote_refused" }
        if (busy == null) {
            busy = queue.removeFirstOrNull() ?: return null
            sequence = (sequence + 1) and 255
            attempts = 0
        } else if (nowMs < nextTry) return null
        check(attempts++ < 5) { "panel_remote_timeout" }
        nextTry = nowMs + 300
        val r = checkNotNull(busy)
        if (r.op == 1 || r.op == 2) {
            if (r.b == 1) held.add(r.action.control) else held.remove(r.action.control)
        }
        return Protocol.frame(0x54, byteArrayOf(sequence.toByte(), r.op.toByte(), r.a.toByte(), r.b.toByte(), 0))
    }

    private companion object {
        val FM_ENCODERS = intArrayOf(0, 1, 3, 4, 5, 6, 2)
        val SMK_ENCODERS = intArrayOf(3, 4, 5, 6, 2, 0, 1)
    }
}
