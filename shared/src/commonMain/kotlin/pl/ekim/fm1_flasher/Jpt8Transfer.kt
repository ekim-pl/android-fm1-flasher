package pl.ekim.fm1_flasher

/** JPT-8 USB MIDI protocol v1. The SMK product code alone also matches Jr-106. */
internal class Jpt8Transfer(
    private val link: MidiConnection, private val now: () -> Long,
    private val validate: () -> Unit, private val progress: (Int) -> Unit,
) {
    private val prefix = byteArrayOf(-16, 0x7D, 0x4A, 0x50)
    private var sequence = 0

    private fun request(command: Int, args: ByteArray = byteArrayOf()): ByteArray {
        repeat(when (command) { LIVE_EDIT -> 1; COMMIT -> 2; else -> 3 }) {
            sequence = (sequence + 1) and 127
            validate()
            link.send(prefix + byteArrayOf(command.toByte(), sequence.toByte()) + args + (-9).toByte())
            val deadline = now() + if (command == COMMIT) 6000 else 700
            while (true) {
                val remaining = deadline - now()
                if (remaining <= 0) break
                val frame = link.receive(remaining) ?: break
                validate()
                if (frame.size < 8 || !prefix.indices.all { frame[it] == prefix[it] } ||
                    frame.u(4) != (command or 64) || frame.u(5) != sequence) continue
                check(frame.last().toInt() == -9 && (1 until frame.lastIndex).all { frame[it] >= 0 })
                if (command >= LIVE_READ && frame.u(6) == 6) failed(msg("live_changed"))
                check(frame.u(6) == 0) { failed(msg(if (frame.u(6) == 4) "jpt8_store" else "jpt8_refused")) }
                if (command in PUT..ABORT) check(frame.size == 8)
                return frame.copyOfRange(7, frame.lastIndex)
            }
        }
        failed(msg(if (command == INFO) "jpt8_identity" else "flash_timeout"))
    }

    private fun identify(liveOnly: Boolean = false): String {
        val info = request(INFO)
        check(info.size in 7..70 && info.u(0) == 1 && info.u(3) == Jpt8Bank.COUNT &&
            info.u(4) + 128 * info.u(5) == Jpt8Bank.SIZE && (6..info.lastIndex).all { info.u(it) in 32..126 }) {
            failed(msg("jpt8_identity"))
        }
        if (!liveOnly) check(info.u(1) == 1) { failed(msg(if (info.u(1) == 2) "jpt8_store" else "jpt8_refused")) }
        check(info.u(2) == 0) { failed(msg("jpt8_refused")) }
        return info.decodeToString(6)
    }

    private fun get(slot: Int) = decodeRecord(request(GET, byteArrayOf(slot.toByte())))

    private fun decodeRecord(response: ByteArray): ByteArray {
        val length = Jpt8Bank.SIZE + (Jpt8Bank.SIZE + 6) / 7
        check(response.size == length + 5)
        val record = unpackMidiGroups(response.copyOf(length))
        check(response.copyOfRange(length, response.size).contentEquals(crc(record))) {
            failed(msg("firmware_sounds_invalid"))
        }
        return record
    }

    // JPT-8 Live v1.8-L1. The original 1.8 only supports USER storage.
    private var live: ByteArray? = null

    fun startLive(): LivePatch {
        check(identify(liveOnly = true) == "v1.8-L1") { failed(msg("jpt8_live_required")) }
        val record = decodeRecord(request(LIVE_READ))
        require(record.u(0) == Jpt8Bank.PATCH && record.u(1) <= 2 && record.u(3) <= 1)
        live = record
        return describeLive(record, record.liveName(4, 14))
    }

    private fun describeLive(record: ByteArray, name: String): LivePatch {
        val file = UserBank.parse(record)
        val part = if (record.u(3) == 1) "Lower" else "Upper"
        return LivePatch("$part · $name", SynthPatch.read(file, 0, 0))
    }

    fun checkLive(): ByteArray {
        val fresh = decodeRecord(request(LIVE_READ))
        check(fresh.contentEquals(checkNotNull(live))) { failed(msg("live_changed")) }
        return fresh
    }

    private fun applyLive(next: ByteArray) {
        val previous = checkNotNull(live)
        val reply = request(LIVE_EDIT, crc(previous) + packMidiGroups(next) + crc(next))
        val confirmed = decodeRecord(reply)
        check(confirmed.contentEquals(next)) { failed(msg("live_changed")) }
        live = confirmed
    }

    fun editLive(changes: Map<Int, Int>) {
        val file = UserBank.parse(checkNotNull(live))
        applyLive(SynthPatch.read(file, 0, 0).edit(changes).jpt8Record(null))
    }

    fun loadLive(patch: ByteArray): LivePatch {
        if (patch.u(0) != Jpt8Bank.PATCH || patch.u(50) > 7 || patch.u(51) == 128) invalid(msg("live_incompatible"))
        val next = checkNotNull(live).copyOf()
        // Leave the active part, source number, name and other part under panel control.
        patch.copyInto(next, 49, 49, 54)
        patch.copyInto(next, 68, 68, 96)
        applyLive(next)
        return describeLive(checkNotNull(live), patch.liveName(4, 14))
    }

    fun captureLive(name: String): ByteArray {
        val patch = checkLive()
        patch.fill(0, 1, 18)
        name.encodeToByteArray().copyInto(patch, 4)
        return Jpt8Bank(listOf(patch)).encode()
    }


    fun read(): ByteArray = snapshot(99).encode()

    private fun snapshot(percent: Int): Jpt8Bank {
        val version = identify()
        val slots = List(Jpt8Bank.COUNT) { slot ->
            val record = get(slot)
            progress((slot + 1) * percent / Jpt8Bank.COUNT)
            record.takeUnless { bytes -> bytes.all { it == 0.toByte() } }
        }
        return Jpt8Bank(slots, version)
    }

    fun install(selection: UserBankSelection, backup: (ByteArray) -> Unit): SoundTransferResult {
        val bank = checkNotNull(selection.file.jpt8)
        // An interrupted session can leave staged records in RAM for ten seconds.
        // Confirm the protocol before discarding them so this commit only includes our selection.
        identify()
        request(ABORT)
        val before = snapshot(35)
        backup(before.encode())
        check(identify() == before.version) { failed(msg("jpt8_identity")) }
        val changes = if (bank.single) mapOf(selection.destination to checkNotNull(bank.slots.first()))
            else bank.slots.mapIndexed { slot, record -> slot to (record ?: ByteArray(Jpt8Bank.SIZE)) }.toMap()
        try {
            changes.entries.forEachIndexed { index, (slot, record) ->
                request(PUT, byteArrayOf(slot.toByte()) + packMidiGroups(record) + crc(record))
                progress(35 + (index + 1) * 30 / changes.size)
            }
            request(COMMIT)
        } catch (failure: Exception) {
            runCatching { request(ABORT) }
            throw failure
        }
        changes.entries.forEachIndexed { index, (slot, record) ->
            check(get(slot).contentEquals(record)) { failed(msg("jpt8_mismatch")) }
            progress(65 + (index + 1) * 34 / changes.size)
        }
        return SoundTransferResult.INSTALLED
    }

    private fun crc(record: ByteArray): ByteArray {
        val value = StoredArchive.crc(record)
        return ByteArray(5) { ((value ushr (7 * it)) and 127).toByte() }
    }

    private companion object {
        const val INFO = 1
        const val GET = 3
        const val PUT = 4
        const val COMMIT = 5
        const val ABORT = 6
        const val LIVE_READ = 7
        const val LIVE_EDIT = 8
    }
}
