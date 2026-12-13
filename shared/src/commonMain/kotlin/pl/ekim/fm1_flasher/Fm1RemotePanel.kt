package pl.ekim.fm1_flasher

internal object Fm1RemotePanel {
    private fun command(op: Int, id: Int, value: Int) =
        byteArrayOf(-16, 0x7d, 0x46, 0x53, op.toByte(), id.toByte(), value.toByte(), -9)

    fun encode(action: PanelAction): List<ByteArray> = buildList {
        val (control, value) = action
        when (control.kind) {
            PanelKind.BUTTON, PanelKind.KEY -> if (value in 0..1) {
                val offset = if (control.kind == PanelKind.KEY) 14 else 0
                add(command(7, control.index + offset, value))
            }
            PanelKind.MASTER -> if (value in 0..1023) add(command(6, value and 127, value ushr 7))
            PanelKind.ENCODER -> if (value in -1024..1024) {
                var left = value
                while (left != 0) {
                    val step = left.coerceIn(-63, 63)
                    add(command(4, control.index, step and 127))
                    left -= step
                }
            }
            else -> Unit
        }
    }
}
