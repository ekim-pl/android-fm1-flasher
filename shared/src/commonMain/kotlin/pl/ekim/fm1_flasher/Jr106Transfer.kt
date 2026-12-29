package pl.ekim.fm1_flasher

/** Felucca editor SysEx on the SMK-37 Pro. UP_PUT and UP_ERASE commit immediately. */
internal class Jr106Transfer(
    private val link: MidiConnection, private val now: () -> Long,
    private val validate: () -> Unit, private val progress: (Int) -> Unit,
) {
    private val prefix = byteArrayOf(-16, 0x7d, 0x46, 0x4c)

    private fun request(command: Int, args: ByteArray = byteArrayOf()): ByteArray {
        val header = prefix + command.toByte()
        validate()
        link.send(header + args + (-9).toByte())
        val deadline = now() + if (command == PUT || command == ERASE) 3000 else 1200
        while (true) {
            val left = deadline - now()
            if (left <= 0) break
            val frame = link.receive(left) ?: break
            validate()
            rejectJpt8(frame)
            if (frame.size < 7 || !header.indices.all { frame[it] == header[it] }) continue
            check(frame.last().toInt() == -9 && (5 until frame.lastIndex).all { frame[it] >= 0 })
            if (args.isNotEmpty() && frame[5] != args.first()) continue
            return frame.copyOfRange(5, frame.lastIndex)
        }
        failed(msg(if (command == INFO) "jr106_identity" else "flash_timeout"))
    }

    private fun rejectJpt8(frame: ByteArray) {
        if (frame.size >= 7 && frame[0].toInt() == -16 && frame.u(1) == 125 &&
            frame.u(2) == 74 && frame.u(3) == 80 && frame.u(4) == 65) failed(msg("jr106_identity"))
    }

    private fun identify() {
        // JPT-8 retains the underlying Felucca JUNO editor even though it plays
        // a different engine. Exclude its dedicated JP endpoint before using FL.
        validate()
        link.send(byteArrayOf(-16, 125, 74, 80, 1, 1, -9))
        val until = now() + 180
        while (true) {
            val left = until - now()
            if (left <= 0) break
            rejectJpt8(link.receive(left) ?: break)
        }
        // Standard Felucca also has engine 13 (SLICE). Check the name and parameter layout.
        val info = request(INFO)
        var pos = 0
        fun string(): String {
            val start = pos
            while (pos < info.size && info.u(pos) in 32..126) pos++
            if (pos >= info.size || info.u(pos) != 0) failed(msg("jr106_identity"))
            return info.decodeToString(start, pos++)
        }
        if (!string().startsWith("FELUCCA ") || pos + 5 > info.size || info.u(pos) != 14 ||
            info.u(pos + 1) != Jr106Patch.COUNT || info.u(pos + 2) != 27 ||
            info.u(pos + 3) != 64 || info.u(pos + 4) != Jr106Patch.E0) failed(msg("jr106_identity"))
        pos += 5
        repeat(Jr106Patch.ENGINE) { string() }
        if (string() != "JUNO") failed(msg("jr106_identity"))
    }

    private var preset = -1
    private var current: Jr106Patch? = null

    private fun track() {
        // TRACK is a query with no arguments. Never change selection or write while armed.
        val status = request(27)
        check(status.size == 26 && status.u(0) == 0 && status.u(1) == 4 &&
            status.u(2) == Jr106Patch.ENGINE && status.u(7) == 0 &&
            (preset < 0 || status.u(3) == preset)) { failed(msg("live_changed")) }
    }

    private fun dump(): Jr106Patch {
        track()
        val data = request(29, byteArrayOf(0))
        check(data.size == 3 + 2 * Jr106Patch.COUNT && data.u(1) == Jr106Patch.ENGINE &&
            (preset < 0 || data.u(2) == preset)) { failed(msg("live_changed")) }
        preset = data.u(2)
        return Jr106Patch("Live", List(Jr106Patch.COUNT) { i -> data.u(3 + 2 * i) + 128 * data.u(4 + 2 * i) - 8192 })
    }

    fun startLive(): LivePatch {
        identify()
        val patch = dump()
        current = patch
        return LivePatch("JUNO", SynthPatch.jr106Patch(patch))
    }

    fun checkLive(): Jr106Patch = dump().also {
        check(it == current) { failed(msg("live_changed")) }
    }

    private fun applyLive(next: Jr106Patch) {
        val old = checkLive()
        for (i in next.params.indices) {
            val value = next.params[i]
            if (value == old.params[i]) continue
            val args = byteArrayOf(0, i.toByte(), ((value + 8192) and 127).toByte(), ((value + 8192) shr 7).toByte())
            check(request(31, args).contentEquals(args)) { failed(msg("live_changed")) }
        }
        check(dump() == next) { failed(msg("live_changed")) }
        current = next
    }

    fun editLive(changes: Map<Int, Int>) = applyLive(checkNotNull(current).edit(changes))

    fun loadLive(patch: Jr106Patch): LivePatch {
        val old = checkNotNull(current)
        // Keep track routing, arpeggiator, sequencer and slicer. Include the panel's level and range.
        val next = old.copy(params = patch.params.mapIndexed { i, value ->
            when (i) {
                in 17..27, in 29..32, 39, 40, in 45..48, 81, 82, 94 -> old.params[i]
                else -> value
            }
        })
        applyLive(next)
        return LivePatch(patch.name, SynthPatch.jr106Patch(next))
    }

    fun captureLive(name: String): ByteArray {
        val patch = checkLive()
        val pattern = buildList {
            repeat(16) { i ->
                val data = request(30, byteArrayOf(0, i.toByte()))
                check(data.size == 17 && data.u(1) == i && data.u(2) <= 4 && data.u(7) <= 2 &&
                    data.u(8) <= 3 && data.u(14) in 1..4)
                val note = if (data.u(7) == 0 && data.u(2) > 0) data.u(3) else 0
                add(note)
                add(when {
                    data.u(7) == 1 -> 4
                    note == 0 -> 0
                    else -> data.u(8) or ((data.u(14) - 1) shl 3)
                })
            }
        }
        checkLive()
        return Jr106Bank(listOf(patch.copy(name = name, pattern = pattern))).encode()
    }


    private fun get(slot: Int): Jr106Patch? {
        val data = request(GET, byteArrayOf(slot.toByte()))
        // slot, used, engine, NUL-terminated name, 111 signed v14s, 16 steps, kind, category.
        val start = data.size - 2 * Jr106Patch.COUNT - 34
        check(start in 4..16 && data.u(start - 1) == 0 && data.u(data.size - 2) == 0)
        val params = List(Jr106Patch.COUNT) {
            val offset = start + it * 2
            data.u(offset) + 128 * data.u(offset + 1) - 8192
        }
        val pattern = List(32) { data.u(data.size - 34 + it) }
        val category = data.last().toInt()
        if (data.u(1) == 0) {
            check(start == 4 && data.u(2) == 0 && category == 0 && params.all { it == 0 } && pattern.all { it == 0 })
            return null
        }
        check(data.u(1) == 1 && data.u(2) == Jr106Patch.ENGINE) { failed(msg("jr106_identity")) }
        return Jr106Patch(data.decodeToString(3, start - 1), params, pattern, category)
    }

    private fun snapshot(percent: Int): Jr106Bank {
        identify()
        return Jr106Bank(List(Jr106Bank.COUNT) { slot ->
            get(slot).also { progress((slot + 1) * percent / Jr106Bank.COUNT) }
        })
    }

    fun read() = snapshot(99).encode()

    private fun put(slot: Int, patch: Jr106Patch?) {
        val address = byteArrayOf(slot.toByte())
        val ack = if (patch == null) request(ERASE, address) else {
            val params = ByteArray(Jr106Patch.COUNT * 2)
            patch.params.forEachIndexed { index, value ->
                params[index * 2] = ((value + 8192) and 127).toByte()
                params[index * 2 + 1] = ((value + 8192) shr 7).toByte()
            }
            // GET omits the high bits of a note pattern. PUT requires all 16 before category.
            request(PUT, address + Jr106Patch.ENGINE.toByte() + patch.name.encodeToByteArray() + 0.toByte() +
                params + patch.pattern.map { it.toByte() }.toByteArray() + ByteArray(17) + patch.category.toByte())
        }
        check(ack.size == 2 && ack.u(1) == 0 && get(slot) == patch) { failed(msg("jr106_mismatch")) }
    }

    fun install(selection: UserBankSelection, backup: (ByteArray) -> Unit): SoundTransferResult {
        val bank = checkNotNull(selection.file.jr106)
        val before = snapshot(40)
        backup(before.encode())
        identify()
        val wanted = if (bank.single) mapOf(selection.destination to checkNotNull(bank.slots.first()))
            else bank.slots.indices.associateWith { bank.slots[it] }
        val changes = wanted.filter { (slot, patch) -> before.slots[slot] != patch }
        // Restore occupied slots first and postpone erases. Never retry a write with an unknown result.
        changes.entries.sortedBy { it.value == null }.forEachIndexed { index, (slot, patch) ->
            check(get(slot) == before.slots[slot]) { failed(msg("jr106_mismatch")) }
            put(slot, patch)
            progress(40 + (index + 1) * 59 / changes.size)
        }
        return SoundTransferResult.INSTALLED
    }

    private companion object {
        const val INFO = 1
        const val GET = 17
        const val PUT = 18
        const val ERASE = 21
    }
}
