package pl.ekim.fm1_flasher

internal fun ByteArray.liveName(offset: Int, length: Int) =
    decodeToString(offset, offset + length).substringBefore('\u0000').filter { it in ' '..'~' }.trim()

data class LivePatch(val name: String, val synth: SynthPatch? = null, val jam: Boolean = false,
                     internal val length: Int = 0, internal val shimmer: Boolean = false,
                     val shrubVersion: String? = null) {
    val nameLimit get() = when {
        synth?.jr106 != null -> 12
        synth?.jpt8 == true -> 14
        synth?.infekt == true -> 10
        else -> 16
    }

    fun controls(patch: SynthPatch): List<SynthControl> {
        if (!patch.infekt) return patch.controls.filter { it.id != 511 }
        return patch.controls.filter { remoteId(it.id) < length && (shimmer || it.id < 256) }.map {
            if (shimmer || 200 !in it.options) it else it.copy(options = it.options - 200 - 201)
        }
    }
}

private fun remoteId(id: Int) = if (id == 276) 264 else id

object Super16Live {
    val mixer = mapOf(8 to "DRUMS", 9 to "BASS", 10 to "CHORDS", 11 to "LEAD", 4 to "BPM")
    val jam = mapOf(1 to "PART", 12 to "PART VOLUME", 22 to "LOOP LENGTH", 23 to "LOOP A–D")
    // Internal keys above the CC range stand for relative encoder movements on channel 15.
    val encoders = listOf("SELECT", "ALGO", "PRESET", "K1", "K2", "K3", "K4")
        .mapIndexed { i, label -> 128 + i to label }.toMap()
}

/** One foreground MIDI link. No slot writes, bank upload or automatic reconnection. */
class LiveSession internal constructor(
    private val firmware: FirmwareSounds, private val link: MidiConnection,
    private val now: () -> Long, private val validate: () -> Unit,
) : AutoCloseable {
    private val jpt8 = Jpt8Transfer(link, now, validate) {}
    private val jr106 = Jr106Transfer(link, now, validate) {}
    private val shrub = ShrubTransfer(link, now, validate) {}
    private val header = byteArrayOf(-16, 125, 82, 69)
    private var part = -1
    private var preset = -1
    private var sequence = 0
    private var active = false
    private var current: LivePatch? = null

    fun start(): LivePatch {
        check(!active)
        validate()
        active = true
        return when (firmware) {
            FirmwareSounds.JPT8 -> jpt8.startLive()
            FirmwareSounds.JR106 -> jr106.startLive()
            FirmwareSounds.SHRUB -> shrub.startLive()
            FirmwareSounds.INFEKT -> readInfekt()
            FirmwareSounds.SUPER16 -> LivePatch("SUPER16", jam = mapperHello())
            else -> error("Unsupported live firmware")
        }.also { current = it }
    }

    private fun send(bytes: ByteArray) {
        validate()
        link.send(bytes)
    }

    private fun receive(until: Long): ByteArray {
        validate()
        val remaining = until - now()
        check(remaining > 0)
        return checkNotNull(link.receive(remaining))
    }

    private fun checkPart(data: ByteArray, offset: Int) {
        require(data.size >= offset + 8)
        val index = data.u(offset)
        val patch = (data.u(offset + 2) shl 7) + data.u(offset + 3)
        check(part == -1 || part == index && (preset == -1 || preset == patch)) { failed(msg("live_changed")) }
        part = index
        preset = patch
    }

    private fun infekt(command: Int, body: ByteArray = byteArrayOf()): ByteArray {
        send(header + command.toByte() + body + (-9).toByte())
        val until = now() + if (command == 2) 2500 else 1200
        repeat(512) {
            val packet = receive(until)
            if (packet.size < 6 || !header.indices.all { packet[it] == header[it] }) return@repeat
            check(packet.last().toInt() == -9 && (1 until packet.lastIndex).all { packet[it] >= 0 })
            val cmd = packet.u(4)
            if (cmd == 0x48 && preset >= 0) checkPart(packet, 5)
            if (cmd != 0x40 + command) return@repeat
            val data = packet.copyOfRange(5, packet.lastIndex)
            if (command == 3 && data.u(0) != sequence) return@repeat
            return data
        }
        error("No InfeKt reply")
    }

    private fun infektHello(): Boolean {
        val hello = infekt(1)
        checkPart(hello, 4)
        return hello.u(1) and 2 != 0
    }

    private fun readInfekt(): LivePatch {
        val shimmer = infektHello()
        val dump = infekt(2)
        checkPart(dump, 0)
        val length = (dump.u(8) shl 7) + dump.u(9)
        require(dump.size == 10 + length + (length + 6) / 7)
        val bytes = ByteArray(length) { i ->
            val high = (dump.u(10 + length + i / 7) shr (i % 7)) and 1
            (dump.u(10 + i) or (high shl 7)).toByte()
        }
        val synth = SynthPatch.infektLive(bytes)
        val label = when (part) { 0 -> "A"; 1 -> "B"; else -> "P${part + 1}" }
        return LivePatch("$label · " + bytes.liveName(240, 10), synth, length = length, shimmer = shimmer)
    }

    private fun setInfekt(view: LivePatch, changes: Map<Int, Int>) {
        val updated = checkNotNull(view.synth).edit(changes)
        val controls = view.controls(updated)
        sequence = sequence % 127 + 1
        val body = byteArrayOf(sequence.toByte(), part.toByte()).copyOf(2 + 4 * changes.size)
        fun put(at: Int, value: Int) {
            body[at] = (value shr 7).toByte()
            body[at + 1] = (value and 127).toByte()
        }
        changes.entries.forEachIndexed { index, (id, value) ->
            require(controls.single { it.id == id }.accepts(value))
            put(2 + 4 * index, remoteId(id))
            put(4 + 4 * index, value)
        }
        check(infektHello() == view.shimmer)
        check(infekt(3, body).u(1) == 0) { failed(msg("live_changed")) }
        current = view.copy(synth = updated)
    }

    private fun mapperHello(): Boolean {
        send(byteArrayOf(-65, 119, 127))
        val until = now() + 1200
        repeat(128) {
            val reply = receive(until)
            if (reply.size == 3 && reply[0].toInt() == -65 && reply.u(1) == 119 &&
                reply.u(2) in 32..95) return reply.u(2) and 64 != 0
        }
        error("No SUPER16 mapper reply")
    }

    /** Load a single library address into volatile memory and rebase editing on the readback. */
    fun load(file: UserBank, address: Int): LivePatch {
        val view = checkNotNull(current)
        require(firmware == file.firmware && view.synth != null && address >= 0)
        val bank = address / 128
        val slot = address % 128
        require(file.names[bank]?.containsKey(slot) == true)
        val expected = SynthPatch.read(file, bank, slot)
        validate()
        val fresh = when (firmware) {
            FirmwareSounds.INFEKT -> {
                val patch = file.patches.getValue(bank).getValue(slot)
                require(patch.extension == null || view.shimmer && view.length >= 264 &&
                    (view.length == 265 || expected[276] == 5)) { invalid(msg("live_incompatible")) }
                heartbeat()
                InfektTransfer(link, now, validate) {}.preview(patch)
                // A preview can change the patch number but must keep the active part.
                preset = -1
                readInfekt().also { check(it.length == view.length && it.shimmer == view.shimmer) }
            }
            FirmwareSounds.JPT8 -> jpt8.loadLive(checkNotNull(file.jpt8?.slots?.get(slot)))
            FirmwareSounds.JR106 -> jr106.loadLive(checkNotNull(file.jr106?.slots?.get(slot)))
            FirmwareSounds.SHRUB -> shrub.loadLive(checkNotNull(file.shrub), slot)
            else -> error("No live sound buffer")
        }
        val actual = checkNotNull(fresh.synth)
        check(fresh.controls(expected).all { expected[it.id] == actual[it.id] }) {
            failed(msg("live_load_failed"))
        }
        validate()
        current = fresh
        return fresh
    }

    /** Read the acknowledged working buffer, never a stored program or the initial UI snapshot. */
    fun capture(name: String, slot: Int = 0): ByteArray {
        val view = checkNotNull(current)
        requireNotNull(view.synth)
        require(name.isNotBlank() && name.all { it.code in 32..126 } &&
            name.length <= view.nameLimit)
        validate()
        val bytes = when (firmware) {
            FirmwareSounds.INFEKT -> {
                require(slot in 0..127)
                val fresh = readInfekt()
                check(fresh.length == view.length && fresh.shimmer == view.shimmer) { failed(msg("live_changed")) }
                InfektFile.livePreset(checkNotNull(fresh.synth), name, slot)
            }
            FirmwareSounds.JPT8, FirmwareSounds.JR106 -> {
                require(slot == 0)
                if (firmware == FirmwareSounds.JPT8) jpt8.captureLive(name) else jr106.captureLive(name)
            }
            FirmwareSounds.SHRUB -> {
                require(slot == 0)
                shrub.livePreset(name)
            }
            else -> error("No live sound buffer")
        }
        validate()
        return bytes
    }

    fun heartbeat() {
        val view = checkNotNull(current)
        when (firmware) {
            FirmwareSounds.JPT8 -> jpt8.checkLive()
            FirmwareSounds.JR106 -> jr106.checkLive()
            FirmwareSounds.SHRUB -> shrub.checkLive()
            FirmwareSounds.INFEKT -> check(infektHello() == view.shimmer)
            FirmwareSounds.SUPER16 -> check(mapperHello() == view.jam) { failed(msg("live_changed")) }
            else -> error("Unsupported live firmware")
        }
    }

    fun change(changes: Map<Int, Int>) {
        val view = checkNotNull(current)
        require(changes.size in 1..16 || firmware == FirmwareSounds.SHRUB && ShrubGroup.isDrawingReplacement(changes))
        when (firmware) {
            FirmwareSounds.JPT8 -> jpt8.editLive(changes)
            FirmwareSounds.JR106 -> jr106.editLive(changes)
            FirmwareSounds.SHRUB -> shrub.editLive(changes)
            FirmwareSounds.INFEKT -> setInfekt(view, changes)
            FirmwareSounds.SUPER16 -> {
                val packets = changes.map { (id, value) ->
                    if (id in Super16Live.encoders) {
                        require(value in -63..63)
                        byteArrayOf(-66, (id - 128).toByte(), (64 + value).toByte())
                    } else {
                        require(value in 0..127 && (id in Super16Live.mixer || view.jam && id in Super16Live.jam))
                        byteArrayOf(-65, id.toByte(), value.toByte())
                    }
                }
                packets.forEach(::send)
            }
            else -> error("Unsupported live firmware")
        }
    }

    override fun close() {
        if (!active) return
        current = null
        active = false
        when (firmware) {
            FirmwareSounds.INFEKT -> link.send(header + byteArrayOf(4, -9))
            FirmwareSounds.SUPER16 -> link.send(byteArrayOf(-65, 119, 0))
            else -> Unit
        }
    }
}
