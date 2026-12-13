package pl.ekim.fm1_flasher

import kotlin.test.*
import pl.ekim.fm1_flasher.PanelVectors.fs

class Fm1RemotePanelTest {
    private val p = BigScreenV1()
    private fun send(kind: PanelKind, id: Int, value: Int) = p.encode(PanelAction(ControlId(kind, id), value))

    @Test fun buttonsKeysEncodersAndMaster() {
        for (id in 0..40) for (value in 0..1) {
            val bytes = if (id < 14) send(PanelKind.BUTTON, id, value) else send(PanelKind.KEY, id - 14, value)
            assertContentEquals(fs("07 ${id.toString(16)} $value"), bytes.single())
        }
        for (id in 0..6) for (sign in listOf(-1, 1)) {
            val messages = send(PanelKind.ENCODER, id, sign * 64)
            assertContentEquals(fs("04 $id " + if (sign > 0) "3f" else "41"), messages.first())
            assertContentEquals(fs("04 $id " + if (sign > 0) "01" else "7f"), messages.last())
        }
        assertContentEquals(fs("06 7f 07"), send(PanelKind.MASTER, 0, 1023).single())
        assertTrue(send(PanelKind.MASTER, 0, 1024).isEmpty())
        assertTrue(send(PanelKind.ENCODER, 7, 1).isEmpty())
        assertTrue(send(PanelKind.ENCODER, 0, Int.MIN_VALUE).isEmpty())
        assertTrue(send(PanelKind.BUTTON, 14, 1).isEmpty())
        assertTrue(send(PanelKind.KEY, 27, 1).isEmpty())
        assertTrue(send(PanelKind.KEY, 1, 2).isEmpty())
    }
}
