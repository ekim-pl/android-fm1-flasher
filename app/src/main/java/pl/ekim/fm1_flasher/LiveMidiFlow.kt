package pl.ekim.fm1_flasher

import android.os.SystemClock

/** Keep only the most recent slider position, preserving the order of mode changes and encoder steps. */
internal class LiveMidiFlow(val view: LiveView) {
    internal sealed interface Event
    private sealed interface Edit : Event
    private data class Change(val key: Int, val code: Int) : Edit
    private data class Drawing(val parameters: Map<Int, Int>) : Edit
    data class Capture(val name: String, val slot: Int) : Event
    data class Load(val id: String, val address: Int) : Event
    private val canCopy = view.firmware.smkEditor || view.firmware == FirmwareSounds.INFEKT || view.firmware == FirmwareSounds.SHRUB
    private val queue = ArrayDeque<Event>()
    @Volatile var stopped = false
        private set
    private var overflow = false

    @Synchronized fun offer(key: Int, code: Int) {
        if (stopped || overflow || queue.lastOrNull() is Load) return
        val relative = view.firmware == FirmwareSounds.SUPER16 && key in Super16Live.encoders
        if (!relative && (queue.lastOrNull() as? Change)?.key == key) queue.removeLast()
        if (queue.size >= 128) overflow = true else queue.addLast(Change(key, code))
    }

    // A resize is indivisible. A slider move on either side may refer to a different point.
    @Synchronized fun offerDrawing(drawing: ShrubGroup) {
        require(view.firmware == FirmwareSounds.SHRUB && drawing.drawing)
        if (stopped || overflow || queue.lastOrNull() is Load) return
        if (queue.size >= 128) overflow = true else queue.addLast(Drawing(drawing.drawingParameters()))
    }

    // A capture separates two gestures even if both use the same slider.
    @Synchronized fun requestSave(name: String, slot: Int): Boolean {
        if (stopped || overflow || !canCopy ||
            queue.any { it !is Edit }) return false
        queue.addLast(Capture(name, slot))
        return true
    }

    @Synchronized fun requestLoad(id: String, address: Int): Boolean {
        if (stopped || overflow || !canCopy ||
            queue.any { it !is Edit }) return false
        queue.addLast(Load(id, address))
        return true
    }

    @Synchronized fun takeLoad(): Load? {
        check(!overflow)
        val load = queue.firstOrNull() as? Load ?: return null
        queue.removeFirst()
        return load
    }

    @Synchronized fun takeSave(): Capture? {
        check(!overflow)
        val save = queue.firstOrNull() as? Capture ?: return null
        queue.removeFirst()
        return save
    }

    @Synchronized fun stop() {
        stopped = true
        queue.clear()
    }

    @Synchronized fun take(): Map<Int, Int> {
        check(!overflow)
        (queue.firstOrNull() as? Drawing)?.let {
            queue.removeFirst()
            return it.parameters
        }
        val batch = mutableMapOf<Int, Int>()
        while (queue.isNotEmpty() && batch.size < 16) {
            val (key, code) = queue.first() as? Change ?: break
            if (key in batch) break
            // A complete LFO drawing can fill most of a SHRUB SET_PARAMS frame.
            if (view.firmware == FirmwareSounds.SHRUB && ShrubGroup.isGroupKey(key)) {
                if (batch.isEmpty()) {
                    queue.removeFirst()
                    batch[key] = code
                }
                break
            }
            // Mode changes alter the valid range of other InfeKt controls.
            if (view.firmware == FirmwareSounds.INFEKT && key == 112 && batch.isNotEmpty()) break
            queue.removeFirst()
            batch[key] = code
        }
        return batch
    }

    fun run(session: LiveSession, validate: () -> Unit, save: (Capture) -> Unit,
            load: (Load) -> Unit, ready: (LiveView) -> Unit) {
        val buffer = session.start()
        validate()
        ready(view.copy(buffer = buffer))
        var lastCheck = SystemClock.elapsedRealtime()
        while (!stopped) {
            validate()
            val changes = take()
            val now = SystemClock.elapsedRealtime()
            if (now - lastCheck >= 1200 && (changes.isEmpty() || view.firmware == FirmwareSounds.SUPER16)) {
                session.heartbeat()
                lastCheck = now
            }
            if (changes.isNotEmpty()) {
                session.change(changes)
                if (view.firmware != FirmwareSounds.SUPER16) lastCheck = now
            }
            takeSave()?.let {
                validate()
                save(it)
            }
            takeLoad()?.let {
                validate()
                load(it)
            }
            Thread.sleep(16)
        }
    }
}
