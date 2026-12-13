package pl.ekim.fm1_flasher

import java.util.zip.Inflater

internal actual fun inflateBankEntry(raw: ByteArray, size: Int): ByteArray {
    val inflater = Inflater(true)
    try {
        inflater.setInput(raw)
        val buffer = ByteArray(size + 1)
        require(inflater.inflate(buffer) == size && inflater.finished() && inflater.remaining == 0)
        return buffer.copyOf(size)
    } finally { inflater.end() }
}
