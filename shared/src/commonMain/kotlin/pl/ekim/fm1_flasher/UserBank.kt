package pl.ekim.fm1_flasher

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** A validated, in-memory snapshot of a user file. Never reopen the URI after approval. */
class UserBank private constructor(
    val firmware: FirmwareSounds,
    internal val patches: Map<Int, Map<Int, InfektPatch>>,
    internal val samples: ByteArray?,
    val names: Map<Int, Map<Int, String>>,
    internal val shrub: ShrubFile? = null,
    internal val jr106: Jr106Bank? = null,
    internal val jpt8: Jpt8Bank? = null,
) {
    val singlePreset get() = shrub?.single == true || jpt8?.single == true || jr106?.single == true
    val shrubBank get() = shrub != null && !singlePreset
    fun extractPreset(slot: Int) = when {
        jr106 != null -> Jr106Bank(listOf(checkNotNull(jr106.slots[slot]))).encode()
        jpt8 != null -> checkNotNull(jpt8.slots[slot]).copyOf()
        else -> checkNotNull(shrub).extract(slot)
    }

    companion object {
        const val MAX_BYTES = 300288
        const val FILE_LIMIT = ShrubFile.LIMIT

        fun newJr106Bank() = Jr106Bank(List(Jr106Bank.COUNT) { null }).encode()
        fun newJpt8Bank() = Jpt8Bank(List(Jpt8Bank.COUNT) { null }).encode()

        fun newShrubBank(): ByteArray = ShrubFile.capture(List(128) { null }, List(3) { null },
            List(128) { 16383 }, null).let {
                kotlinx.serialization.json.JsonObject(it.json - "midiMap").toString().encodeToByteArray()
            }

        private fun fromJpt8(bank: Jpt8Bank) =
            UserBank(FirmwareSounds.JPT8, emptyMap(), null, mapOf(0 to bank.names), jpt8 = bank)

        fun parse(bytes: ByteArray): UserBank {
            require(bytes.size in 4..FILE_LIMIT)
            if (bytes.size == Jpt8Bank.SIZE && bytes.u(0) in setOf(Jpt8Bank.PATCH, Jpt8Bank.PERFORMANCE)) {
                return fromJpt8(Jpt8Bank(listOf(bytes.copyOf())))
            }
            if (bytes.firstOrNull { it.toInt() !in 9..10 && it.toInt() != 13 && it.toInt() != 32 } == '{'.code.toByte()) {
                val json = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
                val format = json.string("format")
                if (format == Jr106Bank.FORMAT || format == "felucca-patch") {
                    val bank = if (format == Jr106Bank.FORMAT) Jr106Bank.parse(json) else Jr106Bank.fromTrack(json)
                    return UserBank(FirmwareSounds.JR106, emptyMap(), null, mapOf(0 to bank.names), jr106 = bank)
                }
                if (json.string("format") == Jpt8Bank.FORMAT) return fromJpt8(Jpt8Bank.parse(json))
                val shrub = ShrubFile(json)
                return UserBank(FirmwareSounds.SHRUB, emptyMap(), null, mapOf(0 to shrub.names), shrub)
            }
            require(bytes.size <= MAX_BYTES)
            if (bytes.copyOfRange(0, 4).decodeToString() == "S16K") {
                val image = bytes.copyOf()
                return UserBank(FirmwareSounds.SUPER16, emptyMap(), image, mapOf(0 to super16Names(image)))
            }
            val patches = InfektFile.parse(bytes)
            val names = patches.mapValues { (_, programs) ->
                programs.mapValues { (_, patch) -> name(patch.single, 249, 10) }
            }
            return UserBank(FirmwareSounds.INFEKT, patches, null, names)
        }

        private fun name(bytes: ByteArray, offset: Int, length: Int) = buildString {
            for (i in offset until offset + length) {
                val c = bytes[i].toInt()
                append(if (c in 32..126) c.toChar() else ' ')
            }
        }.trim()

        // SUPER16 Companion v1 writes a 32-byte header, 200 entries and contiguous BRR blocks.
        private fun super16Names(image: ByteArray): Map<Int, String> {
            fun number(offset: Int, size: Int) = Protocol.uint(image, offset, size).toInt()
            val tableEnd = 32 + 200 * 40
            require(image.size >= tableEnd && number(4, 2) == 1 && number(6, 2) == 200)
            require(number(8, 4) == image.size && number(28, 4) == StoredArchive.crc(image.copyOfRange(0, 28)))
            require(number(12, 4) == StoredArchive.crc(image.copyOfRange(32, image.size)))
            val names = mutableMapOf<Int, String>()
            var next = tableEnd
            repeat(200) { slot ->
                val base = 32 + slot * 40
                val flags = number(base + 21, 1)
                val offset = number(base + 28, 4)
                val size = number(base + 32, 2)
                val loop = number(base + 34, 2)
                require(flags in 0..7 && number(base + 20, 1) in 0..12)
                require(image[base + 19].toInt() == 0 && image[base + 22] >= 0 && image[base + 23] >= 0)
                if (flags and 4 == 0) {
                    require(offset == 0 && size == 0 && flags and 1 == 0)
                } else {
                    require(offset == next && size > 0 && size % 9 == 0 && size <= image.size - next)
                    require(loop < size && loop % 9 == 0)
                    next += size
                    require(image[next - 9].toInt() and 1 == 1)
                    names[slot] = name(image, base, 19)
                }
            }
            require(next == image.size && names.isNotEmpty())
            return names
        }
    }
}

data class UserBankSelection(val file: UserBank, val source: Int, val destination: Int) {
    internal fun valid(bank: FirmwareSounds): Boolean = file.firmware == bank && when (bank) {
        FirmwareSounds.INFEKT -> source in file.patches && destination in 0..5
        FirmwareSounds.SUPER16 -> source == 0 && destination == 0 && file.samples != null
        FirmwareSounds.JR106 -> source == 0 && file.jr106 != null &&
            (if (file.singlePreset) destination in 0 until Jr106Bank.COUNT else destination == 0)
        FirmwareSounds.JPT8 -> source == 0 && file.jpt8 != null &&
            (if (file.singlePreset) destination in 0 until Jpt8Bank.COUNT else destination == 0)
        FirmwareSounds.SHRUB -> source == 0 && file.shrub != null &&
            (if (file.singlePreset) destination in 0..127 else destination == 0)
        FirmwareSounds.BANG_BANG, FirmwareSounds.BANG_BANG_203 -> false
    }
}

internal class InfektPatch(val single: ByteArray, val extension: ByteArray?)

/** Only recognized single dumps and matching parameter extensions can become outgoing messages. */
internal object InfektFile {
    private val single = byteArrayOf(-16, 0, 32, 51, 1)
    private val extension = byteArrayOf(-16, 125, 73, 88, 1)

    // A one-program SYX uses bank A in the file. The transfer dialog chooses the hardware bank.
    fun livePreset(synth: SynthPatch, name: String, slot: Int): ByteArray {
        require(slot in 0..127)
        val frame = (single + byteArrayOf(0, 0x10, 3, slot.toByte())).copyOf(267)
        frame[266] = -9
        val extra = synth.writeSingle(frame, null)
        name.padEnd(10).encodeToByteArray().copyInto(frame, 249)
        frame[265] = checksum(frame, 5)
        return if (extra == null) frame else frame + extra
    }

    // Protocol v4 reports A–F as 1–6 on the wire. The editor uses 3–8 in backup files.
    fun backupFrame(packet: ByteArray, bank: Int, slot: Int, extensionFrame: Boolean): ByteArray {
        val start = if (extensionFrame) 4 else 5
        val address = if (extensionFrame) 5 else 7
        if (extensionFrame) {
            check(packet.size in 30..31 && packet.copyOfRange(0, 5).contentEquals(extension))
            check(packet[7].toInt() == packet.size - 10)
        } else {
            check(packet.size == 267 && packet.copyOfRange(0, 5).contentEquals(single))
            check(packet[5].toInt() == 0 && packet[6].toInt() == 0x10)
        }
        check(packet.last().toInt() == -9 && (1 until packet.lastIndex).all { packet[it] >= 0 })
        check(packet[address].toInt() == bank + 1 && packet[address + 1].toInt() == slot)
        check(packet[packet.size - 2] == checksum(packet, start))
        return packet.copyOf().also {
            it[address] = (bank + 3).toByte()
            it[it.size - 2] = checksum(it, start)
        }
    }

    fun parse(bytes: ByteArray): Map<Int, Map<Int, InfektPatch>> {
        require(bytes.size in 4..UserBank.MAX_BYTES)
        val data = if (bytes.copyOfRange(0, 4).decodeToString() == "MThd") midiDumps(bytes) else bytes
        val banks = mutableMapOf<Int, MutableMap<Int, InfektPatch>>()
        var offset = 0
        fun frame(header: ByteArray, size: Int, start: Int): ByteArray {
            require(offset + size <= data.size)
            val f = data.copyOfRange(offset, offset + size)
            offset += size
            require(f.copyOfRange(0, 5).contentEquals(header) && f.last().toInt() == -9)
            require((1 until f.lastIndex).all { f[it] >= 0 })
            val sum = checksum(f, start)
            require(f[size - 2] == sum || start == 5 && f[size - 2].toInt() == (sum + 0x54) % 128)
            return f
        }
        while (offset < data.size) {
            val f = frame(single, 267, 5)
            require(f[6].toInt() == 0x10)
            val source = f[7].toInt()
            val slot = f[8].toInt()
            val programs = banks.getOrPut(source) { mutableMapOf() }
            require(banks.size <= 6 && slot !in programs)
            val extra = if (offset + 8 <= data.size && data[offset + 1].toInt() == 125) {
                val length = data[offset + 7].toInt()
                require(length in 20..21)
                frame(extension, length + 10, 4).also {
                    require(it[5] == f[7] && it[6] == f[8])
                    it[5] = 0
                    it[it.size - 2] = checksum(it, 4)
                }
            } else null
            // ARM controls the destination. Normalize the device and bank bytes like the editor.
            f[5] = 0
            f[7] = 1
            if (f[249].toInt() == 0) f[249] = 32 // firmware reserves a leading NUL for empty slots
            f[265] = checksum(f, 5)
            programs[slot] = InfektPatch(f, extra)
        }
        require(banks.isNotEmpty() && (banks.size == 1 || banks.keys.all { it in 3..8 }))
        return banks.mapValues { (_, patches) -> patches.entries.sortedBy { it.key }.associate { it.toPair() } }
    }

    fun checksum(f: ByteArray, start: Int) =
        ((start until f.size - 2).sumOf { f[it].toInt() } and 127).toByte()

    // Standard MIDI type 0 as exported by the patch manager. Never play MIDI events.
    fun midiDumps(file: ByteArray): ByteArray {
        var pos = 4
        fun byte(): Int {
            require(pos < file.size)
            return file[pos++].toInt() and 255
        }
        fun int32() = (byte() shl 24) or (byte() shl 16) or (byte() shl 8) or byte()
        fun variable(): Int {
            var n = 0
            repeat(4) {
                val b = byte()
                n = (n shl 7) or (b and 127)
                if (b < 128) return n
            }
            error("Invalid MIDI event length")
        }
        require(int32() == 6 && int32() == 1) // format 0, one track
        require(byte() + byte() != 0 && int32() == 0x4d54726b)
        require(int32() == file.size - pos)
        val output = ByteArray(file.size)
        var used = 0
        var partial = false
        while (pos < file.size) {
            variable()
            val status = byte()
            val type = if (status == 255) byte() else null
            val length = variable()
            require(length <= file.size - pos)
            if (type != null) {
                if (type == 47) {
                    require(!partial && length == 0 && pos == file.size)
                    return output.copyOf(used)
                }
            } else {
                require(length > 0 && status == (if (partial) 247 else 240))
                if (!partial) output[used++] = -16
                file.copyInto(output, used, pos, pos + length)
                used += length
                partial = output[used - 1].toInt() != -9
            }
            pos += length
        }
        error("Missing MIDI track end")
    }
}
