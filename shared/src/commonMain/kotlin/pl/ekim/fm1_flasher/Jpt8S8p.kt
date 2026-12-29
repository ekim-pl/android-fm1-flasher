package pl.ekim.fm1_flasher

import kotlin.math.abs
import kotlin.math.roundToInt

/** Convert a SYSTEM-8 JUPITER-8 plug-out export into one JPT-8 USER record.
 * Import the synth parameters with unity trim. Effects and velocity have no patch equivalent.
 */
internal object Jpt8S8p {
    fun convert(file: ByteArray): ByteArray {
        require(file.size in (0xC0 + 320 * 4)..65536)
        require(file.decodeToString(0, 4) == "S8P " && file.decodeToString(0x90, 0x99) == "JUPITER-8")
        require(file.decodeToString(0xA0, 0xA4) == "PATs" && Protocol.uint(file, 0xA8, 4) >= 1280)
        val words = IntArray(320) { Protocol.uint(file, 0xC0 + 4 * it, 4).toInt() }
        require((0..60).all { words[it] in -128..511 })
        val name = file.decodeToString(0x50, 0x60).map { if (it.code in 32..126) it else ' ' }
            .joinToString("").trim().trimEnd('-').trimEnd().take(14).ifEmpty { "JPT-8" }
        val record = ByteArray(Jpt8Bank.SIZE)
        record[0] = Jpt8Bank.PATCH.toByte()
        name.encodeToByteArray().copyInto(record, 4)
        record[49] = when (words[50]) { 1 -> 0; 2 -> 1; else -> 2 }
        fun flag(condition: Boolean, bit: Int) = if (condition) 1 shl bit else 0
        record[50] = (flag(words[104] != 0, 0) or flag(words[105] != 0, 1) or flag(words[9] >= 4, 2)).toByte()
        record[51] = (words[43] - 128).coerceIn(-127, 127).toByte()
        record[53] = 1 // 256 in Q8
        val mix = words[20] + words[21]
        val sliders = listOf(
            oscillatorRange(12 * (words[15] - 2) + words[19]), 3 * abs(words[3] - 128),
            3.1 * abs(words[26] - 128), words[8], 1.2 * words[11], words[16],
            if (mix > 0) 255.0 * words[21] / mix else 0.0, 1.17 * words[29], words[31],
            2 * abs(words[33] - 128), 1.19 * words[36], words[41], 1.09 * words[2],
            1.2 * words[1], words[32], 2.6 * abs(words[4] - 128), 2 * (words[38] - 128),
            1.41 * words[60], 1.31 * words[34], 1.62 * words[35], 1.36 * words[37],
            1.30 * words[39], 1.26 * words[40], 1.47 * words[42],
        )
        sliders.forEachIndexed { index, value ->
            record[69 + index] = value.toDouble().roundToInt().coerceIn(0, 255).toByte()
        }
        fun wave(index: Int, vararg codes: Int) = codes[words[index].toUInt().rem(codes.size.toUInt()).toInt()]
        val octave = (words[10] - 2).coerceIn(0, 3)
        val pwm = when (words[9]) { 0 -> 2; 1 -> 3; else -> 1 }
        record[93] = ((octave shl 6) or (pwm shl 4) or 12 or wave(0, 0, 0, 1, 2, 3, 3)).toByte()
        val modulation = (abs(words[5] - 128) / 32).coerceAtMost(3)
        record[94] = ((modulation shl 6) or (wave(12, 1, 2, 0, 0, 2, 3) shl 4) or
            (wave(7, 1, 2, 0, 0, 3, 1) shl 2)).toByte()
        record[95] = (flag(words[33] >= 128, 6) or flag(words[121] == 0, 4) or
            flag(words[122] >= 2, 3) or flag(words[17] == 0, 2) or flag(words[18] == 0, 1)).toByte()
        return record
    }

    private fun oscillatorRange(semitones: Int): Int {
        val pitch = when {
            semitones < 0 -> semitones.mod(12)
            semitones > 36 -> 25 + (semitones - 1).mod(12)
            else -> semitones
        }
        // The range knob has wide detents at octave boundaries.
        return when (pitch) {
            0 -> 0
            12 -> 84
            24 -> 170
            36 -> 255
            else -> 6 * pitch + 4 + 14 * (pitch / 12)
        }
    }
}
