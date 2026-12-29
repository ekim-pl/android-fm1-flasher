package pl.ekim.fm1_flasher

// SHRUB and JPT-8 use one high-bit mask per seven payload bytes.
internal fun packMidiGroups(data: ByteArray): ByteArray {
    val result = ByteArray(data.size + (data.size + 6) / 7)
    data.forEachIndexed { index, b ->
        val start = index / 7 * 8
        if (b < 0) result[start] = (result[start].toInt() or (1 shl (index % 7))).toByte()
        result[start + 1 + index % 7] = (b.toInt() and 127).toByte()
    }
    return result
}

internal fun unpackMidiGroups(frame: ByteArray, offset: Int = 0): ByteArray {
    val size = frame.size - offset
    require(size >= 0 && size % 8 != 1)
    return ByteArray(size - (size + 7) / 8) { i ->
        val top = offset + i / 7 * 8
        val bit = (frame.u(top) shr (i % 7)) and 1
        (frame.u(top + 1 + i % 7) or (bit shl 7)).toByte()
    }
}
