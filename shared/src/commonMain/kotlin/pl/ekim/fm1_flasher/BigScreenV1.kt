package pl.ekim.fm1_flasher

class BigScreenV1 : PanelProtocol {
    private val screen = PanelBuffer()
    override val remoteControls = PanelCapabilities(PanelTarget(InstrumentModel.FM1),
        remoteProfile = InstrumentModel.FM1).remoteControls
    override var needsRefresh = false
        private set

    override fun hello(full: Boolean): ByteArray {
        if (full) needsRefresh = false
        return byteArrayOf(-16, 0x7d, 0x46, 0x53, if (full) 1 else 0, -9)
    }

    override fun decode(message: ByteArray): PanelEvent? {
        if (message.size > 10 + LCD * 4 || !message.screenMessage(0x46)) return null
        return when (message[4].toInt()) {
            1 -> if (message.size == 6) null else row(message).also { if (it == null) needsRefresh = true }
            5 -> lights(message)
            else -> null
        }
    }

    private fun row(m: ByteArray): PanelEvent? {
        if (m.size < 14 || (m.size - 10) % 4 != 0) return null
        val y = m.word7(5)
        val x = m.word7(7)
        if (y >= LCD || x >= LCD) return null
        var n = 0
        for (i in 9 until m.lastIndex step 4) {
            val count = m[i].toInt()
            val hi = m[i + 3].toInt()
            if (count == 0 || x + n + count > LCD || hi > 3) return null
            screen.scratch.fill((m.word7(i + 1) or (hi shl 14)).toShort(), n, n + count)
            n += count
        }
        screen.commit(x, y, n, 1)
        return PanelEvent.Pixels
    }

    private fun lights(m: ByteArray): PanelEvent? {
        if (m.size != 12 && m.size != 18) return null
        fun mask(offset: Int) = buildSet {
            for (id in remoteControls) {
                val at = when (id.kind) {
                    PanelKind.KEY -> offset
                    PanelKind.BUTTON -> offset + 4
                    else -> continue
                }
                if (m[at + id.index / 7].toInt() and (1 shl (id.index % 7)) != 0) add(id)
            }
        }
        return PanelEvent.Leds(mask(5), if (m.size == 18) mask(11) else emptySet())
    }

    override fun frame() = screen.snapshot()
    override fun gap() {
        screen.gap()
        needsRefresh = true
    }

    override fun encode(action: PanelAction) =
        if (action.control in remoteControls) Fm1RemotePanel.encode(action) else emptyList()
}
