package pl.ekim.fm1_flasher

/** InfeKt-FM1 bank protocol v4 (app.c and patchx.c in the publisher's firmware). */
internal class InfektTransfer(
    private val link: MidiConnection,
    private val now: () -> Long,
    private val validate: () -> Unit,
    private val progress: (Int) -> Unit,
) {
    companion object {
        private const val SINGLE = 267
        private const val EXTENSION = 31
        private const val SLOTS = 128
        const val BANK_A_BYTES = SLOTS * SINGLE + EXTENSION
        private val header = byteArrayOf(0xf0.toByte(), 0x7d, 0x42, 0x55)
    }

    private class Bank(val index: Int, val patches: Map<Int, InfektPatch>)

    private fun send(frame: ByteArray) {
        validate()
        link.send(frame)
    }

    private fun command(op: Byte, vararg args: Byte) = send(header + op + args + 0xf7.toByte())

    private fun reply(op: Int, timeout: Long = 5000): ByteArray {
        val deadline = now() + timeout
        while (true) {
            validate()
            val remaining = deadline - now()
            if (remaining <= 0) failed(msg("flash_timeout"))
            val data = link.receive(remaining) ?: failed(msg("flash_timeout"))
            if (data.size < 6 || !data.copyOfRange(0, 4).contentEquals(header)) continue
            check(data[4].toInt() == op && data.last() == 0xf7.toByte())
            return data.copyOfRange(5, data.lastIndex)
        }
    }

    /** Unarmed preview. Destination 0 in both acknowledgements means the edit buffer. */
    fun preview(patch: InfektPatch) {
        command(1)
        check(reply(0x41).contentEquals(byteArrayOf(4)))
        val single = patch.single.copyOf()
        single[7] = 0
        single[265] = InfektFile.checksum(single, 5)
        val accepted = byteArrayOf(single[8], 0, 0)
        send(single)
        check(reply(0x50).contentEquals(accepted))
        patch.extension?.let {
            check(it[5].toInt() == 0 && it[6] == single[8])
            send(it)
            check(reply(0x51).contentEquals(accepted))
        }
    }

    fun read(indices: Set<Int>): ByteArray {
        require(indices.isNotEmpty() && indices.all { it in 0..5 })
        command(1)
        check(reply(0x41).contentEquals(byteArrayOf(4)))
        val out = ByteArray(indices.size * SLOTS * (SINGLE + EXTENSION))
        var used = 0
        var scanned = 0
        var percent = 0
        for (bank in indices.sorted()) {
            repeat(SLOTS) { slot ->
                command(5, bank.toByte(), slot.toByte())
                val deadline = now() + 5000
                var single = false
                var extra = false
                while (true) {
                    validate()
                    val left = deadline - now()
                    check(left > 0)
                    val packet = checkNotNull(link.receive(left))
                    if (packet.size == 10 && packet.copyOfRange(0, 4).contentEquals(header)) {
                        check(packet[4].toInt() == 0x53 && packet.last().toInt() == -9 &&
                            packet[5].toInt() == bank && packet[6].toInt() == slot)
                        // A missing frame is never an empty slot unless the device says so.
                        check(packet[7].toInt() == (if (single) 0 else 1))
                        check(packet[8].toInt() == (if (extra) 1 else 0))
                        break
                    }
                    check(!extra)
                    val dump = InfektFile.backupFrame(packet, bank, slot, extensionFrame = single)
                    dump.copyInto(out, used)
                    used += dump.size
                    if (single) extra = true else single = true
                }
                val next = ++scanned * 99 / (indices.size * SLOTS)
                if (next > percent) progress(next)
                percent = next
            }
        }
        if (used == 0) failed(msg("banks_empty_selection"))
        return out.copyOf(used)
    }

    private fun verifyNames(bank: Bank) {
        command(7, bank.index.toByte())
        repeat(4) { part ->
            val names = reply(0x54)
            check(names.size == 3 + 32 * 11 && names[0].toInt() == bank.index &&
                names[1].toInt() == part && names[2].toInt() == 0)
            repeat(32) slotLoop@{ slot ->
                val offset = 3 + slot * 11
                val patch = bank.patches[part * 32 + slot]?.single ?: return@slotLoop
                check(names[offset].toInt() == 1 && (0 until 10).all { i ->
                    names[offset + 1 + i] == patch[9 + 240 + i]
                })
            }
        }
    }

    fun install(bytes: ByteArray, options: Set<SoundOption>): SoundTransferResult {
        require(bytes.size == FirmwareSounds.INFEKT.size)
        require(options.isNotEmpty() && FirmwareSounds.INFEKT.options.containsAll(options))
        val parsed = InfektFile.parse(bytes)
        require(parsed.keys == setOf(3, 4) && parsed.values.all { it.size == SLOTS })
        return write(buildList {
            if (SoundOption.INFEKT_A in options) add(Bank(0, parsed.getValue(3)))
            if (SoundOption.INFEKT_B in options) add(Bank(1, parsed.getValue(4)))
        })
    }

    fun install(selection: UserBankSelection): SoundTransferResult {
        require(selection.valid(FirmwareSounds.INFEKT))
        return write(listOf(Bank(selection.destination, selection.file.patches.getValue(selection.source))))
    }

    private fun write(banks: List<Bank>): SoundTransferResult {
        val total = banks.sumOf { it.patches.size }
        var written = 0
        command(1)
        check(reply(0x41).contentEquals(byteArrayOf(4)))
        var lastPercent = 0
        for (bank in banks) {
            val target = bank.index.toByte()
            val where = (bank.index + 1).toByte()
            val high = (bank.patches.size shr 7).toByte()
            val low = (bank.patches.size and 127).toByte()
            command(2, target, high, low)
            check(reply(0x42).contentEquals(byteArrayOf(target, 0)))
            try {
                for ((slot, patch) in bank.patches) {
                    send(patch.single)
                    check(reply(0x50).contentEquals(byteArrayOf(slot.toByte(), 0, where)))
                    val percent = ++written * 99 / total
                    if (percent > lastPercent) {
                        progress(percent)
                        lastPercent = percent
                    }
                }
                for (patch in bank.patches.values) patch.extension?.let {
                    send(it)
                    check(reply(0x51).contentEquals(byteArrayOf(it[6], 0, where)))
                }
            } catch (failure: Exception) {
                // CANCEL ends the session. Previously staged slots may already be on flash.
                runCatching { command(4) }
                throw failure
            }
            command(3)
            check(reply(0x43, 15000).contentEquals(byteArrayOf(target, high, low, 0)))
            verifyNames(bank)
        }
        return SoundTransferResult.INSTALLED
    }
}
