package pl.ekim.fm1_flasher

/** All mutable decoder and gesture state belongs to a single worker, for one open pair. */
internal class PanelStream(
    private val device: FleetDevice,
    private val mode: PanelMode,
    profile: PanelMidiProfile?,
    private val publish: (PanelState) -> Unit,
    private val publishFrame: (PanelFrame) -> Unit,
    private val write: (ByteArray) -> Unit,
) {
    private var protocol: PanelProtocol = when (mode) {
        PanelMode.AUTO, PanelMode.V2 -> BigScreenV2()
        PanelMode.BASE -> Fm1BaseMirror(checkNotNull(device.model))
        else -> BigScreenV1()
    }
    private var state = PanelState(if (mode == PanelMode.MIDI) PanelPhase.ACTIVE else PanelPhase.DETECTING,
        mode, profile = profile)
        set(value) {
            if (value != field) {
                field = value
                publish(value)
            }
        }
    private val remote = mode == PanelMode.REMOTE || mode == PanelMode.BASE
    private val input = PanelInput(remote, profile, protocol)
    private var learning = false
    private var target: ControlId? = null
    private val echoes = ArrayDeque<Pair<Long, ByteArray>>()
    private var now = 0L
    private var started: Long? = null
    private var nextHello = Long.MIN_VALUE
    private var nextFrame = Long.MIN_VALUE

    init { publish(state) }

    private val parser = MidiStreamParser { bytes, note ->
        if (note.isNotEmpty()) {
            if (bytes.firstOrNull() == (-16).toByte()) lost()
        } else if (bytes.firstOrNull() == (-16).toByte() && mode != PanelMode.MIDI) {
            when (val event = protocol.decode(bytes)) {
                PanelEvent.Pixels -> if (!state.image || state.stale && !protocol.needsRefresh) {
                    state = state.copy(phase = PanelPhase.ACTIVE, image = true, stale = protocol.needsRefresh)
                }
                is PanelEvent.Leds -> state = state.copy(leds = true, lit = event.lit, dim = event.dim)
                null -> Unit
            }
            if (protocol.needsRefresh && !state.stale) state = state.copy(stale = true)
            if (remote && state.image && protocol.remoteControls != state.remoteControls)
                state = state.copy(remoteControls = protocol.remoteControls)
        } else if (bytes.size in 2..3 && echoes.none { (time, sent) -> now - time <= 200 && sent.contentEquals(bytes) }) {
            state.profile?.bindings?.forEach { (id, binding) ->
                binding.read(bytes)?.let { state = state.copy(readback = state.readback + (id to it)) }
            }
            if (learning) PanelBinding.learn(bytes)?.takeIf { target?.types()?.contains(it.type) != false }?.let {
                learning = false
                state = state.copy(learned = it)
            }
        }
    }

    fun receive(bytes: ByteArray) = parser.accept(bytes)
    fun gap() { parser.reset(); lost() }
    private fun lost() {
        if (mode == PanelMode.MIDI) return
        protocol.gap()
        state = state.copy(stale = true)
    }

    fun tick(nowMs: Long) {
        now = nowMs
        if (mode == PanelMode.MIDI) return
        if (!state.image && now - (started ?: now) >= 3000) {
            check(mode == PanelMode.AUTO && protocol is BigScreenV2) { "panel_no_image" }
            parser.reset()
            protocol = BigScreenV1()
            state = PanelState(PanelPhase.DETECTING, mode, profile = state.profile)
            started = null
            nextHello = now
        }
        if (now >= nextHello) {
            write(protocol.hello(started == null || protocol.needsRefresh))
            if (started == null) started = now
            nextHello = now + 1000
        }
        if (now >= nextHello - 990) protocol.pollRemote(now)?.let { packet ->
            write(packet)
            state = state.copy(sent = protocol.lastRemoteAction)
        }
        if (state.image && now >= nextFrame) {
            protocol.frame()?.let(publishFrame)
            nextFrame = now + 34
        }
    }

    private fun sendBytes(bytes: ByteArray) {
        write(bytes)
        if (bytes.size in 2..3) {
            if (echoes.size == 128) echoes.removeFirst()
            echoes.add(now to bytes)
        }
    }

    fun sendXy(mapping: XyMapping, point: XyPoint, previous: XyPoint?) {
        if (mode != PanelMode.MIDI || device.model != InstrumentModel.FM1) return
        fun cc(number: Int, value: Int) =
            sendBytes(byteArrayOf((0xb0 + mapping.channel - 1).toByte(), number.toByte(), value.toByte()))
        fun axis(number: Int, position: Int, last: Int?) {
            val value = mapping.bank.output(number, position)
            if (last == null || value != mapping.bank.output(number, last)) cc(number, value)
        }
        axis(mapping.xCc, point.x, previous?.x)
        axis(mapping.yCc, point.y, previous?.y)
    }

    private fun transmit(packets: List<PanelPacket>) {
        for ((action, bytes) in packets) {
            sendBytes(bytes)
            state = state.copy(sent = action)
        }
    }

    private fun enabled(control: ControlId) =
        if (remote) control in state.remoteControls else control in state.mapped

    fun press(pointer: Long, control: ControlId) {
        if (enabled(control)) transmit(input.press(pointer, control))
    }
    fun release(pointer: Long) = transmit(input.release(pointer))
    fun releaseAll() {
        transmit(input.releaseAll())
        protocol.cancelPending()
    }
    fun send(action: PanelAction) {
        if (enabled(action.control)) transmit(input.send(action))
    }
    fun learn(enabled: Boolean, control: ControlId? = null) {
        target = control
        learning = enabled
        state = state.copy(learned = null)
    }
    fun applyProfile(profile: PanelMidiProfile?) {
        if (remote || !device.matches(profile)) return
        transmit(input.applyProfile(profile))
        state = state.copy(profile = profile, learned = null, sent = null, readback = emptyMap())
    }
    fun close() {
        try { releaseAll() } finally { protocol.goodbye()?.let(write) }
    }
}
