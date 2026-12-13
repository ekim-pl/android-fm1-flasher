package pl.ekim.fm1_flasher

/** Detached ARGB snapshot. The decoder never writes to published pixels. */
class PanelFrame(val width: Int, val height: Int, val pixels: IntArray, val revision: Long)

internal const val LCD = 240

/** Decode into scratch first. Only fully validated rectangles reach the RGB565 framebuffer. */
internal class PanelBuffer {
    val scratch = ShortArray(LCD * LCD)
    private val pixels = ShortArray(LCD * LCD)
    private var revision = 0L
    private var changed = false
    private var initial = true

    fun commit(x: Int, y: Int, width: Int, height: Int) {
        changed = changed || initial
        var src = 0
        repeat(height) { row ->
            var dst = (y + row) * LCD + x
            repeat(width) {
                if (pixels[dst] != scratch[src]) {
                    pixels[dst] = scratch[src]
                    changed = true
                }
                dst++
                src++
            }
        }
    }

    fun copyPixelsTo(destination: ShortArray) { pixels.copyInto(destination) }

    fun gap() {
        initial = true
        changed = false
    }

    fun snapshot(): PanelFrame? {
        if (!changed) return null
        initial = false
        changed = false
        val argb = IntArray(pixels.size) { i ->
            val c = pixels[i].toInt() and 0xffff
            val r = c ushr 11
            val g = (c ushr 5) and 63
            val b = c and 31
            -0x1000000 or (((r shl 3) or (r ushr 2)) shl 16) or
                (((g shl 2) or (g ushr 4)) shl 8) or ((b shl 3) or (b ushr 2))
        }
        return PanelFrame(LCD, LCD, argb, ++revision)
    }
}
