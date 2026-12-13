package pl.ekim.fm1_flasher

/** RGB565 240x240 variant. Incomplete frames never overwrite the last synchronized image. */
class BigScreenV2 : PanelProtocol {
    private val pending = PanelBuffer()
    private val screen = PanelBuffer()
    private var informed = false
    private var touched = false
    override var needsRefresh = false
        private set

    override fun hello(full: Boolean): ByteArray {
        if (full) needsRefresh = false
        return byteArrayOf(-16, 0x7d, 0x42, 0x53, 0, 2, if (full) 1 else 0, -9)
    }

    override fun decode(message: ByteArray): PanelEvent? {
        if (!message.screenMessage(0x42)) return null
        if (message.size > 256) {
            gap()
            return null
        }
        when (message[4].toInt()) {
            1 -> {
                informed = message.size == 12 && message[5].toInt() == 2 &&
                    message.word7(6) == LCD && message.word7(8) == LCD && message[10].toInt() == 0
                if (!informed) gap()
            }
            2 -> if (informed) {
                if (rectangle(message)) touched = true else gap()
            }
            3 -> if (informed && touched && message.size == 6) {
                pending.copyPixelsTo(screen.scratch)
                screen.commit(0, 0, LCD, LCD)
                touched = false
                return PanelEvent.Pixels
            }
        }
        return null
    }

    private fun rectangle(m: ByteArray): Boolean {
        if (m.size < 15) return false
        val x = m.word7(5)
        val y = m.word7(7)
        val w = m.word7(9)
        val h = m.word7(11)
        if (w == 0 || h == 0 || x + w > LCD || y + h > LCD) return false
        val cache = IntArray(64)
        var i = 13
        var n = 0
        var color = 0
        while (i < m.lastIndex) {
            val b = m[i++].toInt()
            var count = 1
            when {
                b < 0x40 -> color = cache[b]
                b < 0x60 -> count = b - 0x40 + 1
                b < 0x70 -> {
                    if (i >= m.lastIndex) return false
                    count = (b - 0x60) * 128 + m[i++] + 33
                }
                b < 0x74 -> {
                    if (i + 1 >= m.lastIndex) return false
                    color = ((b and 3) shl 14) + (m[i++].toInt() shl 7) + m[i++]
                    val hash = (color ushr 11) * 3 + ((color ushr 5) and 63) * 5 + (color and 31) * 7
                    cache[hash and 63] = color
                }
                else -> return false
            }
            if (n + count > w * h) return false
            pending.scratch.fill(color.toShort(), n, n + count)
            n += count
        }
        if (n != w * h) return false
        pending.commit(x, y, w, h)
        return true
    }

    override fun frame() = screen.snapshot()

    override fun gap() {
        informed = false
        touched = false
        needsRefresh = true
        screen.copyPixelsTo(pending.scratch)
        pending.commit(0, 0, LCD, LCD)
    }
}
