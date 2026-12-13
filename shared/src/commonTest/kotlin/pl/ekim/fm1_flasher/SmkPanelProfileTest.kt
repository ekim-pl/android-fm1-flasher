package pl.ekim.fm1_flasher

import kotlin.test.*

class SmkPanelProfileTest {
    @Test fun frasilUsesOnlyRolesPresentOnTheWire() {
        for (model in InstrumentModel.entries - InstrumentModel.FM1) {
            val p = Fm1BaseMirror(model)
            p.decode(Protocol.frame(0x50, byteArrayOf(1,1,-17,-17)))
            assertTrue(p.remoteControls.isEmpty())
            p.decode(Protocol.frame(0x50, byteArrayOf(4,1,-17,-17)))
            var seq = 0
            panelLayout(model).forEach { item ->
                val id = item.control.index
                val expected = when (item.control.kind) {
                    PanelKind.BUTTON -> if (id < 16) 1 to id else null
                    PanelKind.KEY -> if (id in 5..31) 2 to (id - 5) else null
                    PanelKind.ENCODER -> if (id < 7) 3 to listOf(3,4,5,6,2,0,1)[id] else null
                    else -> null
                }
                p.encode(PanelAction(item.control, 1))
                if (expected == null) assertNull(p.pollRemote(0)) else {
                    val op = expected.first.toByte()
                    val packet = Protocol.frame(0x54, byteArrayOf((++seq).toByte(), op, expected.second.toByte(), 1, 0))
                    assertContentEquals(packet, p.pollRemote(0))
                    p.decode(Protocol.frame(0x54, byteArrayOf(seq.toByte(), op, 1)))
                }
            }
        }
    }
}
