package pl.ekim.fm1_flasher

enum class MidiType { NOTE, CC, RELATIVE, PITCH, PROGRAM }

fun ControlId.types(): List<MidiType> = when {
    kind == PanelKind.ENCODER -> listOf(MidiType.RELATIVE, MidiType.CC)
    kind == PanelKind.WHEEL && index == 0 -> listOf(MidiType.PITCH)
    kind in listOf(PanelKind.FADER, PanelKind.MASTER, PanelKind.WHEEL) -> listOf(MidiType.CC)
    else -> listOf(MidiType.NOTE, MidiType.CC, MidiType.PROGRAM)
}

data class PanelBinding(
    val type: MidiType,
    val channel: Int,
    val number: Int = 0,
    val min: Int = 0,
    val max: Int = if (type == MidiType.PITCH) 16383 else 127,
    val feedback: Boolean = false,
) {
    init {
        require(channel in 1..16 && number in 0..127)
        require(min in 0 until max && max <= if (type == MidiType.PITCH) 16383 else 127)
        if (type == MidiType.PITCH) require(8192 in min..max)
    }

    fun read(message: ByteArray): Int? {
        if (!feedback || message.size !in 2..3 || message.drop(1).any { it < 0 }) return null
        val status = message[0].toInt() and 255
        if ((status and 15) + 1 != channel) return null
        val first = message[1].toInt()
        val second = message.getOrNull(2)?.toInt()
        return when (status and 240) {
            128 -> if (type == MidiType.NOTE && first == number) 0 else null
            144 -> second.takeIf { type == MidiType.NOTE && first == number }
            176 -> second.takeIf { type == MidiType.CC && first == number }
            192 -> first.takeIf { type == MidiType.PROGRAM && first == number }
            224 -> if (type == MidiType.PITCH && second != null) first + 128 * second else null
            else -> null
        }
    }

    companion object {
        fun learn(message: ByteArray): PanelBinding? {
            if (message.size != 3 || message[1] < 0 || message[2] < 0) return null
            val status = message[0].toInt()
            val type = when (status and 240) {
                144 -> if (message[2].toInt() > 0) MidiType.NOTE else return null
                176 -> MidiType.CC
                else -> return null
            }
            return PanelBinding(type, (status and 15) + 1, message[1].toInt())
        }
    }
}

data class PanelMidiProfile(
    val model: InstrumentModel,
    val firmware: String,
    val version: String,
    val name: String,
    val bindings: Map<ControlId, PanelBinding>,
) {
    init {
        require(name.isNotBlank() && listOf(name, firmware, version).all { it.length <= 96 })
        val controls = panelLayout(model).map { it.control }.toSet()
        require(bindings.all { (id, binding) -> id in controls && binding.type in id.types() })
        // Avoid releasing a note that another control still owns.
        require(bindings.values.filter { it.type == MidiType.NOTE }.let { notes ->
            notes.distinctBy { it.channel to it.number }.size == notes.size
        })
    }

    fun sameKey(other: PanelMidiProfile) = model == other.model && firmware == other.firmware &&
        version == other.version && name == other.name
}

data class PanelPacket(val action: PanelAction, val bytes: ByteArray)

/** Called by the port owner only. A mapping change drains contacts using the old route. */
class PanelInput(
    private val remote: Boolean,
    private var profile: PanelMidiProfile?,
    private val protocol: PanelProtocol = BigScreenV1(),
) {
    private val gestures = PanelGestures()
    private val positions = mutableMapOf<ControlId,Int>()
    private val bends = mutableSetOf<ControlId>()

    fun press(pointer: Long, control: ControlId) = gestures.press(pointer, control).flatMap(::encode)
    fun release(pointer: Long) = gestures.release(pointer).flatMap(::encode)
    fun send(action: PanelAction) = if (action.control.kind in listOf(PanelKind.BUTTON, PanelKind.KEY, PanelKind.PAD))
        emptyList() else encode(action)

    fun releaseAll(): List<PanelPacket> = gestures.releaseAll().flatMap(::encode) +
        bends.toList().flatMap { encode(PanelAction(it,8192)) }

    fun applyProfile(profile: PanelMidiProfile?) = releaseAll().also {
        positions.clear()
        this.profile = profile
    }

    private fun encode(action: PanelAction): List<PanelPacket> {
        if (remote) return protocol.encode(action).map { PanelPacket(action, it) }
        val id = action.control
        val b = profile?.bindings?.get(id) ?: return emptyList()
        val v = action.value
        fun packet(status: Int, vararg data: Int) = PanelPacket(action,
            byteArrayOf((status + b.channel - 1).toByte(), *ByteArray(data.size) { data[it].toByte() }))
        return when (b.type) {
            MidiType.NOTE -> listOf(if (v == 0) packet(128,b.number,0) else packet(144,b.number,b.max))
            MidiType.PROGRAM -> if (v == 0) emptyList() else listOf(packet(192,b.number))
            MidiType.PITCH -> {
                if (v !in 0..16383) return emptyList()
                if (v == 8192) bends.remove(id) else bends.add(id)
                val bend = if (v < 8192) b.min + v * (8192 - b.min) / 8192
                    else 8192 + (v - 8192) * (b.max - 8192) / 8191
                listOf(packet(224,bend and 127,bend shr 7))
            }
            MidiType.RELATIVE -> buildList {
                var left = v.coerceIn(-4096,4096)
                while (left != 0) {
                    val delta = left.coerceIn(-63,63)
                    add(packet(176,b.number,delta and 127))
                    left -= delta
                }
            }
            MidiType.CC -> {
                val value = when (id.kind) {
                    PanelKind.ENCODER -> ((positions[id] ?: b.min).toLong() + v)
                        .coerceIn(b.min.toLong(),b.max.toLong()).toInt().also { positions[id] = it }
                    PanelKind.MASTER, PanelKind.WHEEL, PanelKind.FADER -> {
                        val limit = if (id.kind == PanelKind.MASTER) 1023 else 127
                        if (v !in 0..limit) return emptyList()
                        b.min + (b.max-b.min)*v/limit
                    }
                    else -> if (v == 0) b.min else b.max
                }
                listOf(packet(176,b.number,value))
            }
        }
    }
}
