package pl.ekim.fm1_flasher

enum class SoundOption(val key: String) {
    SUPER16("danzai_super16_option"), VOCALS("danzai_bangbang_option"),
    INFEKT_A("infekt_bank_a"), INFEKT_B("infekt_bank_b"),
}

/** A sound image is compatible with a specific release, not every package sharing a product ID. */
enum class FirmwareSounds(
    val firmwareHash: String, val product: String, val size: Int, private val soundHash: String,
    val options: Set<SoundOption>,
) {
    // A standalone editor protocol. The shared 901 identity is only a candidate, never proof.
    JR106("", "Jr-106", 0, "", emptySet()),
    JPT8("", "JPT-8", 0, "", emptySet()),
    SHRUB("", "FM-1_901", 0, "", emptySet()),
    SUPER16(
        "4fcf3f1ca0523c148baad7834b16fa2ad3c9db5ba3beb40d8cb48465d3205e07", "FM-1_86010002",
        293710, "c676b0bae56d02b4207bc8c419dc9eaa3bcaf0f503c9a3176d3e1c75d79d7415", setOf(SoundOption.SUPER16),
    ),
    BANG_BANG(
        "3980de26b60a25d5f07c835ea9f1e7c37dd1ecd7b68c62a3b3d53bd1f88b6380", "FM-1_900",
        63628, "24a59dd1c2c427f970c3ec7b16de5ca04c257c4378f6d2931782fc1bbc9d56c8", setOf(SoundOption.VOCALS),
    ),
    BANG_BANG_203(
        "c00de8b82416098954b4c9d705a03a6435011cc45ab5c060fbb059354ae9d82a", "FM-1_900",
        79540, "930236c3b15504e06197d5eb3bea9fe164fb4881b35591fc50d4a9312d196883", setOf(SoundOption.VOCALS),
    ),
    INFEKT(
        "d7ace16418c3e66a7d310bce2e17b91bb8f0265881f5c1b32cc79fac6418da01", "FM-1_49013202",
        68383, "7d073dbaa5b49717fc042d053f1c6996618a9c970c6f5cb5582a273ff554649b",
        setOf(SoundOption.INFEKT_A, SoundOption.INFEKT_B),
    );

    val smkEditor get() = this == JR106 || this == JPT8
    val installationOnly get() = SoundOption.VOCALS in options

    // The 2.0.3 Crew installer pairs its firmware with the 2.0.1 vocal data.
    fun vocalsUrlFor(firmwareUrl: String): String? {
        val files = "https://danzaimusic.com/firmware/bangbang/install/files"
        return when {
            this == BANG_BANG && firmwareUrl == "$files/bangbang-fm1-1.2.1.fwsc" ->
                "$files/bangbang-fm1-1.2.1.bbdata"
            this == BANG_BANG_203 && firmwareUrl == "$files/bangbang-fm1-2.0.3-crew.fwsc" ->
                "$files/bangbang-fm1-2.0.1.bbdata"
            else -> null
        }
    }

    fun candidate(identity: FirmwareIdentity?) = when (this) {
        SHRUB -> identity?.toString() == product
        JR106 -> identity?.toString() == SmkSynth.JR106_PRO.product
        JPT8 -> identity?.toString() in setOf(SmkSynth.JPT8_PRO.product, SmkSynth.JPT8_ELITE.product)
        else -> forDevice(identity) == this
    }

    fun verify(bytes: ByteArray) {
        require(bytes.size == size && FirmwarePackage.sha256(bytes) == soundHash) {
            invalid(msg("firmware_sounds_invalid"))
        }
    }

    companion object {
        fun forFirmware(hash: String) = entries.singleOrNull { it.firmwareHash.isNotEmpty() && it.firmwareHash == hash }

        // Short replies are candidates only. A fresh, full identity is required before writing.
        // FM-1_900 is shared by many unrelated builds and cannot identify BANG BANG.
        fun forDevice(identity: FirmwareIdentity?): FirmwareSounds? {
            if (identity?.model != "FM-1") return null
            return listOf(SUPER16, INFEKT).singleOrNull {
                it.product == identity.toString() ||
                    identity.version.length == 3 && it.product.startsWith(identity.toString())
            }
        }
    }
}

/** Bound to the identified device and its current USB attachment, independently of any flash job. */
data class BankTransferRequest(
    val device: FleetDevice, val bank: FirmwareSounds, val options: Set<SoundOption>,
    val custom: UserBankSelection? = null,
) {
    internal fun validSelection() = if (custom == null) bank != FirmwareSounds.SHRUB && options.isNotEmpty() && bank.options.containsAll(options)
        else options.isEmpty() && custom.valid(bank)

    fun current(devices: List<FleetDevice>, jobs: List<FlashJob>, downloads: List<LocalPackage>): Boolean =
        device.endpoint != null && devices.singleOrNull { it.id == device.id } == device &&
            bank.candidate(device.identity) &&
            validSelection() &&
            jobs.none { it.deviceId == device.id && it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) } &&
            (custom != null || downloads.any {
                it.soundsAvailable && it.entry.sha256 == bank.firmwareHash && it.entry.product == bank.product
            })
}

enum class SoundTransferResult(val key: String) {
    INSTALLED("firmware_sounds_installed"), KEPT_SAMPLE("danzai_sample_kept"), FAILED("firmware_sounds_failed")
}

/** The caller owns the verified USB connection throughout the transfer. */
internal class DanZaiTransfer(
    private val link: MidiConnection,
    private val now: () -> Long,
    private val validate: () -> Unit,
    private val progress: (Int) -> Unit,
) {
    private var percent = -1

    private fun report(sent: Int, total: Int) {
        val next = (100 * sent / total).coerceAtMost(99)
        if (next > percent) {
            percent = next
            progress(next)
        }
    }

    private fun send(bytes: ByteArray) {
        validate()
        link.send(bytes)
    }

    private fun receive(deadline: Long): ByteArray {
        validate()
        val remaining = deadline - now()
        if (remaining <= 0) failed(msg("flash_timeout"))
        return link.receive(remaining) ?: failed(msg("flash_timeout"))
    }

    // GET streams contiguous pieces, each prefixed by its little-endian byte offset.
    fun readSuper16(): ByteArray {
        val image = ByteArray(UserBank.MAX_BYTES)
        var used = 0
        send(Protocol.frame(0x53, byteArrayOf()))
        while (true) {
            val packet = receive(now() + 6000)
            val chunk = Protocol.payload(packet, 0x53)
            if (chunk != null) {
                check(chunk.size > 4 && Protocol.uint(chunk, 0, 4) == used.toLong())
                check(chunk.size - 4 <= image.size - used)
                chunk.copyInto(image, used, 4)
                used += chunk.size - 4
                if (used >= 12) {
                    val size = Protocol.uint(image, 8, 4)
                    check(size in used.toLong()..image.size.toLong())
                    report(used, size.toInt())
                }
                continue
            }
            val end = checkNotNull(Protocol.payload(packet, 0x54))
            check(end.size == 9)
            if (end[8].toInt() == 1 && used == 0) failed(msg("banks_no_super16"))
            check(end[8].toInt() == 0 && used > 0 && Protocol.uint(end, 0, 4) == used.toLong())
            val data = image.copyOf(used)
            check(Protocol.uint(end, 4, 4).toInt() == StoredArchive.crc(data))
            return data
        }
    }

    // SUPER16 asks for offsets in its S16K bank, including a zero-padded last block.
    fun sendSuper16(bank: ByteArray): SoundTransferResult {
        require(bank.size >= 32 && bank.copyOfRange(0, 4).decodeToString() == "S16K" &&
            Protocol.uint(bank, 6, 2) == 200L && Protocol.uint(bank, 8, 4) == bank.size.toLong())
        val crc = StoredArchive.crc(bank).toLong() and 0xffffffffL
        send(Protocol.frame(0x51, Protocol.little(bank.size.toLong(), 4) + Protocol.little(crc, 4)))
        var deadline = now() + 6000
        while (true) {
            val request = Protocol.request(receive(deadline)) ?: continue
            val top = request.address and 0xff000000L
            if (top == 0xc0000000L || top == 0xcf000000L) {
                send(Protocol.response(request.copy(length = 8), "success\u0000".encodeToByteArray()))
                check(request.address == 0xc0000000L)
                return SoundTransferResult.INSTALLED
            }
            require(request.length in 1..Protocol.MAX_DATA && request.address < bank.size)
            val start = request.address.toInt()
            val end = minOf(bank.size, start + request.length)
            val block = ByteArray(request.length)
            bank.copyInto(block, 0, start, end)
            send(Protocol.response(request, block))
            deadline = now() + 15000
            report(end, bank.size)
        }
    }

    // BANG BANG uses a separate vendor SysEx protocol. The first slot is numbered zero.
    private fun ask(command: Int, data: ByteArray = byteArrayOf(), timeout: Long = 4000): ByteArray {
        val prefix = byteArrayOf(0xf0.toByte(), 0x7d, 0x46, 0x4c, command.toByte())
        send(prefix + data + 0xf7.toByte())
        val deadline = now() + timeout
        while (true) {
            val response = receive(deadline)
            if (response.size < 6 || !response.copyOfRange(0, 5).contentEquals(prefix)) continue
            require(response.last() == 0xf7.toByte())
            return response.copyOfRange(5, response.lastIndex)
        }
    }

    private fun slotCommand(command: Int, args: ByteArray, timeout: Long = 4000): Int {
        val reply = ask(command, byteArrayOf(0) + args, timeout)
        check(reply.size >= 2 && reply.first() == 0.toByte())
        return reply.last().toInt()
    }

    fun sendVocals(file: ByteArray): SoundTransferResult {
        require(file.size in 528..0x14000 && file.copyOfRange(0, 4).decodeToString() == "FSMP" &&
            file.copyOfRange(8, 14).decodeToString() == "BBDATA" &&
            file.copyOfRange(512, 516).decodeToString() == "BBDB")
        val size = Protocol.uint(file, 16, 4).toInt()
        require(size == file.size - 512 &&
            Protocol.uint(file, 20, 4) == (StoredArchive.crc(file.copyOfRange(512, file.size)).toLong() and 0xffffffffL))
        val header = packSample(file.copyOfRange(0, 480))
        val info = ask(15)
        check(info.size >= 3)
        if (info[2] != 0.toByte()) {
            val name = info.copyOfRange(3, info.size).decodeToString().substringBefore('\u0000')
            if (name != "BBDATA") return SoundTransferResult.KEPT_SAMPLE
            if (slotCommand(13, header, 10000) == 0) return SoundTransferResult.INSTALLED
        }
        check(slotCommand(11, byteArrayOf(), 10000) == 0)
        for (start in 512 until file.size step 256) {
            val end = minOf(file.size, start + 256)
            val address = ByteArray(3) { ((start ushr (it * 7)) and 127).toByte() }
            check(slotCommand(12, address + packSample(file.copyOfRange(start, end))) == 0)
            report(end - 512, size)
        }
        check(slotCommand(13, header, 10000) == 0)
        return SoundTransferResult.INSTALLED
    }

    // Each group starts with a mask of the high bits of the next seven bytes.
    private fun packSample(bytes: ByteArray): ByteArray {
        val packed = ByteArray(bytes.size + (bytes.size + 6) / 7)
        for (index in bytes.indices) {
            val group = index / 7 * 8
            val bit = index % 7
            if (bytes[index] < 0) packed[group] = (packed[group].toInt() or (1 shl bit)).toByte()
            packed[group + 1 + bit] = (bytes[index].toInt() and 127).toByte()
        }
        return packed
    }
}
