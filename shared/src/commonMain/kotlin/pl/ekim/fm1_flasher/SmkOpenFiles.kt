package pl.ekim.fm1_flasher

/** The OPEN workbench file protocol on an already identified application connection. */
class SmkOpenFiles(
    private val link: MidiConnection,
    private val now: () -> Long = ::monotonicMillis,
    private val pause: (Long) -> Unit = ::platformPause,
    private val validate: () -> Unit = {},
) {
    private var token = (now() and 0x3fff).toInt()
    private val end = now() + 12 * 60_000L

    private fun query(command: Int, body: ByteArray = byteArrayOf()): ByteArray {
        token = (token + 1) and 0x3fff
        val header = byteArrayOf(125, 70, 77, 2, command.toByte(), (token and 127).toByte(), (token shr 7).toByte())
        val data = header + Protocol.pack7(body)
        val frame = byteArrayOf(0xf0.toByte()) + data + (-data.sum()).and(127).toByte() + 0xf7.toByte()
        val responseHeader = header.copyOf().apply { this[4] = (command or 64).toByte() }
        repeat(3) {
            check(now() < end) { failed(msg("flash_timeout")) }
            validate()
            link.send(frame)
            val deadline = minOf(now() + 1000, end)
            while (now() < deadline) {
                val packet = link.receive((deadline - now()).coerceAtLeast(1)) ?: break
                if (packet.size !in 10..96 || packet.first() != 0xf0.toByte() || packet.last() != 0xf7.toByte() ||
                    !packet.copyOfRange(1, 8).contentEquals(responseHeader) ||
                    packet.copyOfRange(1, packet.lastIndex).any { it < 0 } ||
                    packet.copyOfRange(1, packet.lastIndex).sum() % 128 != 0) continue
                val reply = Protocol.unpack7(packet.copyOfRange(8, packet.size - 2)) ?: continue
                check(reply.firstOrNull() == 0.toByte()) { failed(msg("smk_file_unavailable")) }
                return reply.copyOfRange(1, reply.size)
            }
        }
        failed(msg("flash_timeout"))
    }

    fun sampleSize(): Int {
        repeat(10) { attempt ->
            val info = query(11)
            check(info.size == 9 && Protocol.uint(info, 5, 4) == 466944L) { failed(msg("smk_samples_unverified")) }
            val size = Protocol.uint(info, 1, 4)
            if (info[0] == 2.toByte() && size in 512L..466944L) return size.toInt()
            check(info[0] == 1.toByte() && size == 0L) { failed(msg("smk_samples_unverified")) }
            if (attempt < 9) pause(500)
        }
        failed(msg("smk_samples_unverified"))
    }

    private fun download(kind: Int, index: Int, sizes: Set<Int>): ByteArray {
        try {
            val reply = query(1, byteArrayOf(kind.toByte(), index.toByte()))
            check(reply.size == 2) { failed(msg("smk_file_unavailable")) }
            val size = Protocol.uint(reply, 0, 2).toInt()
            check(size in sizes) { failed(msg("smk_file_unavailable")) }
            return readChunks(size) { offset, count ->
                query(2, Protocol.little(offset.toLong(), 2) + count.toByte())
            }
        } finally {
            runCatching { query(6) }
        }
    }

    private fun readChunks(size: Int, read: (Int, Int) -> ByteArray): ByteArray {
        val bytes = ByteArray(size)
        for (offset in bytes.indices step 64) {
            val count = minOf(64, size - offset)
            val chunk = read(offset, count)
            check(chunk.size == count) { failed(msg("smk_file_unavailable")) }
            chunk.copyInto(bytes, offset)
        }
        return bytes
    }

    fun backupFiles(): Map<String, ByteArray> {
        val projectInfo = query(0)
        check(projectInfo.size == 14 && projectInfo[1] == 16.toByte()) { failed(msg("smk_file_unavailable")) }
        val projectSize = Protocol.uint(projectInfo, 3, 2).toInt()
        check(projectSize == 4064 && projectInfo[0] == 4.toByte() || projectSize == 4048 && projectInfo[0] == 3.toByte()) {
            failed(msg("smk_file_unavailable"))
        }
        val tuning = query(21)
        check(tuning.size == 7 && (tuning[0].toInt() and 254) == 0 && Protocol.uint(tuning, 1, 2) == 4264L) {
            failed(msg("smk_file_unavailable"))
        }
        val voiceInfo = query(22)
        check(voiceInfo.size == 9 && voiceInfo[0] == 1.toByte() && (voiceInfo[1].toInt() and 255) == 128 &&
            voiceInfo[2] == 4.toByte() && voiceInfo[3] == 1.toByte()) { failed(msg("smk_file_unavailable")) }
        val project = if (tuning[0] == 1.toByte()) download(3, 0, setOf(4264)) else download(0, 0, setOf(projectSize))
        check(project[3852] == projectInfo[0]) { failed(msg("smk_file_unavailable")) }
        if (project.size == 4264) {
            check(Protocol.uint(project, 4064, 4) == 0x54314d46L &&
                crc32(project.copyOfRange(4064, 4260)) == Protocol.uint(project, 4260, 4)) { failed(msg("smk_file_unavailable")) }
        }
        val files = linkedMapOf("workspace.fm1" to ("FM1P".encodeToByteArray() + byteArrayOf(project[3852], 0, 0, 0) +
            Protocol.little(project.size.toLong(), 4) + Protocol.little(crc32(project), 4) + project))
        for (bank in 0..3) {
            val patch = download(4, bank, setOf(4096))
            check(patch.all { it >= 0 }) { failed(msg("smk_file_unavailable")) }
            files["DX7-${'A' + bank}.syx"] = Protocol.hex("f0 43 00 09 20 00") + patch +
                (-patch.sum()).and(127).toByte() + 0xf7.toByte()
        }
        files["samples.fm1s"] = readSamples()
        validate()
        return files
    }

    private fun readSamples(): ByteArray {
        val samples = readChunks(sampleSize()) { offset, count ->
            query(15, Protocol.little(offset.toLong(), 4) + count.toByte())
        }
        check(validSamples(samples)) { failed(msg("smk_samples_unverified")) }
        return samples
    }

    private fun validSamples(bank: ByteArray): Boolean {
        if (bank.size !in 512..466944 || Protocol.uint(bank, 0, 4) != 0x53314d46L ||
            Protocol.uint(bank, 4, 4) != 1L || Protocol.uint(bank, 8, 4) != bank.size.toLong() ||
            Protocol.uint(bank, 20, 4) != 32000L || bank.sliceArray(480 until 512).any { it != 0.toByte() } ||
            (16 until 20).any { bank[it] != 0.toByte() } || (24 until 32).any { bank[it] != 0.toByte() } ||
            crc32(bank.copyOf().apply { fill(0, 12, 20) }) != Protocol.uint(bank, 12, 4)) return false
        var position = 512L
        repeat(16) {
            val at = 32 + it * 28
            val frames = Protocol.uint(bank, at + 4, 4)
            val bytes = Protocol.uint(bank, at + 8, 4)
            if (Protocol.uint(bank, at, 4) != position || bytes != ((frames + 319) / 320) * 228 ||
                position + bytes > bank.size || bank[at + 27] != 0.toByte() ||
                (at + 12 until at + 28).any { i -> bank[i].toInt() !in 32..126 && bank[i] != 0.toByte() }) return false
            if (it >= 8 && (frames != 0L || (at + 12 until at + 28).any { i -> bank[i] != 0.toByte() })) return false
            for (chunk in position.toInt() until (position + bytes).toInt() step 228) {
                if (Protocol.uint(bank, chunk, 4) != 0x5a144501L) return false
            }
            position += bytes
        }
        return position == bank.size.toLong()
    }

    /** Replaces only the workspace, DX7 banks and samples represented by an OPEN backup. */
    fun restoreFiles(files: Map<String, ByteArray>) {
        val projectFile = files.getValue("workspace.fm1")
        val version = projectFile.getOrNull(4)?.toInt()
        check(projectFile.size in setOf(4064, 4080, 4280) && projectFile.copyOfRange(0, 4).decodeToString() == "FM1P" &&
            projectFile.copyOfRange(5, 8).all { it == 0.toByte() } &&
            Protocol.uint(projectFile, 8, 4) == projectFile.size.toLong() - 16 &&
            crc32(projectFile.copyOfRange(16, projectFile.size)) == Protocol.uint(projectFile, 12, 4)) {
            failed(msg("smk_file_unavailable"))
        }
        val project = projectFile.copyOfRange(16, projectFile.size)
        check(version == (if (project.size == 4048) 3 else 4) && project[3852].toInt() == version) {
            failed(msg("smk_file_unavailable"))
        }
        if (project.size == 4264) {
            check(Protocol.uint(project, 4064, 4) == 0x54314d46L &&
                crc32(project.copyOfRange(4064, 4260)) == Protocol.uint(project, 4260, 4) &&
                (4068 until 4260).none { project[it] == 128.toByte() }) { failed(msg("smk_file_unavailable")) }
        }
        val banks = ('A'..'D').map { bank ->
            val file = files.getValue("DX7-$bank.syx")
            check(file.size == 4104 && file.copyOfRange(0, 6).contentEquals(Protocol.hex("f0 43 00 09 20 00")) &&
                file.last() == 0xf7.toByte() && file.copyOfRange(6, 4103).all { it >= 0 } &&
                file.copyOfRange(6, 4103).sum() % 128 == 0) { failed(msg("smk_file_unavailable")) }
            file.copyOfRange(6, 4102)
        }
        val samples = files.getValue("samples.fm1s")
        val voices = query(22)
        check(voices.size == 9 && voices[0] == 1.toByte() && (voices[1].toInt() and 255) == 128 &&
            voices[2] == 4.toByte() && voices[3] == 1.toByte() && (voices[8].toInt() and 252) == 0 &&
            Protocol.uint(voices, 4, 4) == 446464L && validSamples(samples)) { failed(msg("smk_file_unavailable")) }
        check(samples.size <= 446464) { failed(msg("smk_samples_restore_capacity")) }
        val info = query(11)
        check(info.size == 9 && Protocol.uint(info, 5, 4) == 466944L) { failed(msg("smk_samples_unverified")) }
        val size = Protocol.uint(info, 1, 4)
        check(when (info[0].toInt()) {
            2 -> size in 512L..466944L
            0, 4 -> size == 0L
            else -> false
        }) { failed(msg("smk_samples_unverified")) }
        try {
            query(12, Protocol.little(samples.size.toLong(), 4))
            for (offset in samples.indices step 128) {
                query(13, Protocol.little(offset.toLong(), 4) + samples.copyOfRange(offset, minOf(offset + 128, samples.size)))
            }
            query(14)
        } finally { runCatching { query(16) } }
        check(readSamples().contentEquals(samples)) { failed(msg("smk_samples_unverified")) }
        for ((index, bank) in banks.withIndex()) uploadAndVerify(4, index, bank)
        uploadAndVerify(if (project.size == 4264) 3 else 0, 0, project)
    }

    private fun uploadAndVerify(kind: Int, index: Int, bytes: ByteArray) {
        try {
            query(3, byteArrayOf(kind.toByte(), index.toByte()) + Protocol.little(bytes.size.toLong(), 2))
            for (offset in bytes.indices step 64) {
                query(4, Protocol.little(offset.toLong(), 2) + bytes.copyOfRange(offset, minOf(offset + 64, bytes.size)))
            }
            query(5, Protocol.little(crc32(bytes), 4))
        } finally { runCatching { query(6) } }
        check(download(kind, index, setOf(bytes.size)).contentEquals(bytes)) { failed(msg("smk_file_unavailable")) }
    }

    private fun crc32(bytes: ByteArray): Long {
        var crc = -1
        for (byte in bytes) {
            crc = crc xor (byte.toInt() and 255)
            repeat(8) { crc = (crc ushr 1) xor (if (crc and 1 != 0) 0xedb88320.toInt() else 0) }
        }
        return crc.inv().toLong() and 0xffffffffL
    }
}
