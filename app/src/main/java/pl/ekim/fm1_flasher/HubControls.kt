package pl.ekim.fm1_flasher

/** Input methods never wait for a MIDI write. Only the session worker drains these buffers. */
internal class HubControls(routes: List<HubRoute>, private val wake: () -> Unit = {}) {
    private val config = routes.toMutableList()
    private val pending = ArrayDeque<Pair<Int, ByteArray>>()
    private data class Note(val index: Int, val ch: Int)
    private var requested: Note? = null
    private var held: Note? = null
    private var release = false
    private var expires = 0L
    @Volatile private var gesture = 0L
    private val points = arrayOfNulls<XyPoint>(routes.size)
    private val last = arrayOfNulls<XyPoint>(routes.size)
    private val next = LongArray(routes.size) { Long.MIN_VALUE }

    @Synchronized fun update(route: HubRoute) {
        val i = config.indexOfFirst { it.id == route.id }
        if (i < 0) return
        val old = config[i]
        if (old.channel != route.channel || old.xCc != route.xCc || old.yCc != route.yCc) {
            releaseNote()
            last[i] = null
        }
        config[i] = route
    }

    @Synchronized fun xy(id: String, x: Int, y: Int) {
        val i = config.indexOfFirst { it.id == id }
        if (i < 0) return
        points[i] = XyPoint(x,y)
        wake()
    }

    @Synchronized fun releaseNote() {
        gesture++
        requested = null
        release = true
        points.fill(null)
        wake()
    }

    @Synchronized fun testNote(id: String) {
        val i = config.indexOfFirst { it.id == id }
        if (i < 0) return
        requested = Note(i, config[i].channel)
        release = true
        wake()
    }

    @Synchronized fun sendProgram(id: String): Boolean {
        val i = config.indexOfFirst { it.id == id }
        if (i < 0 || pending.size >= 32) return false
        val r = config[i]
        pending.addLast(i to HubMidi.pc(r.channel,r.program))
        wake()
        return true
    }

    @Synchronized private fun take(now: Long, closing: Boolean): Pair<Int,ByteArray>? {
        held?.let {
            if (closing || release || now >= expires) {
                held = null
                return it.index to HubMidi.note(it.ch,60,0,false)
            }
        }
        if (closing) return null
        requested?.let {
            release = false
            requested = null
            held = it
            expires = now + 250_000_000L
            return it.index to HubMidi.note(it.ch,60,96,true)
        }
        pending.removeFirstOrNull()?.let { return it }
        for (i in config.indices) {
            val p = points[i] ?: continue
            if (now < next[i]) continue
            val r = config[i]
            val previous = last[i]
            points[i] = null
            if (previous == p) continue
            last[i] = p
            next[i] = now + 33_333_334L
            val x = HubMidi.cc(r.channel,r.xCc,p.x)
            val y = HubMidi.cc(r.channel,r.yCc,p.y)
            return i to when {
                previous?.x == p.x -> y
                previous?.y == p.y -> x
                else -> x + y
            }
        }
        return null
    }

    fun pump(now: Long, closing: Boolean = false, write: (Int,ByteArray) -> Unit): Boolean {
        val current = gesture
        val (index,bytes) = take(now,closing) ?: return false
        if (bytes.size == 6) {
            write(index,bytes.copyOfRange(0,3))
            // The first driver write can block while the UI switches channels or stops.
            if (current == gesture) write(index,bytes.copyOfRange(3,6))
            else synchronized(this) { last[index] = null }
        } else write(index,bytes)
        return true
    }
}
