package pl.ekim.fm1_flasher

/** One Yamaha VMEM bulk dump. The channel in the envelope is not a storage slot. */
class Dx7Bank private constructor(private val data: ByteArray, val channel: Int) {
    val payloadHash by lazy { FirmwarePackage.sha256(data) }
    fun packed() = data.copyOf()
    fun syx(channel: Int = this.channel): ByteArray {
        require(channel in 0..15)
        return byteArrayOf(0xf0.toByte(), 0x43, channel.toByte(), 9, 32, 0) +
            data + (-data.sum() and 127).toByte() + 0xf7.toByte()
    }
    fun voiceName(index: Int): String {
        require(index in 0..31)
        val start = index * 128 + 118
        return (start until start + 10).map { if (data[it] in 32..126) data[it].toInt().toChar() else ' ' }
            .joinToString("").trim()
    }
    fun differences(other: Dx7Bank) = (0..31).filter { voice ->
        (voice * 128 until (voice + 1) * 128).any { data[it] != other.data[it] }
    }

    companion object {
        const val SIZE = 4104
        // Determine the container before passing the bytes to the strict format parser.
        fun importFormat(bytes: ByteArray): BankOp = when {
            bytes.size >= 4 && bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(80, 75, 3, 4)) -> BankOp.ZIP
            bytes.size == SIZE && bytes.first().toInt() == -16 -> BankOp.SYX
            bytes.size == 16384 -> BankOp.PACKED
            else -> invalid(msg("dx_invalid"))
        }
        fun parseSyx(raw: ByteArray): Dx7Bank {
            require(raw.size == SIZE) { "DX7 • 4104 bytes" }
            require(raw[0] == 0xf0.toByte() && raw[1] == 0x43.toByte() && raw[2] in 0..15 &&
                raw[3] == 9.toByte() && raw[4] == 32.toByte() && raw[5] == 0.toByte() &&
                raw.last() == 0xf7.toByte()) { "DX7 • Yamaha VMEM" }
            val payload = raw.copyOfRange(6, SIZE - 2)
            require(payload.all { it >= 0 }) { "DX7 • 7-bit" }
            require(raw[SIZE - 2].toInt() == (-payload.sum() and 127)) { "DX7 • checksum" }
            return Dx7Bank(payload, raw[2].toInt())
        }
        fun fromPacked(data: ByteArray): Dx7Bank {
            require(data.size == 4096 && data.all { it >= 0 }) { "DX7 • 4096 × 7-bit" }
            return Dx7Bank(data.copyOf(), 0)
        }
        fun splitPacked128(raw: ByteArray): List<Dx7Bank> {
            require(raw.size == 16384) { "DX7 • 16384 bytes" }
            return List(4) { fromPacked(raw.copyOfRange(it * 4096, (it + 1) * 4096)) }
        }
    }
}
