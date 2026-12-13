package pl.ekim.fm1_flasher

import kotlin.test.*

class PanelGesturesTest {
    private val home = ControlId(PanelKind.BUTTON, 8)
    private val glo = ControlId(PanelKind.BUTTON, 7)
    @Test fun lastFingerReleasesAndReusedPointerEndsOldContact() {
        val g = PanelGestures()
        assertEquals(listOf(PanelAction(home,1)), g.press(1, home))
        assertTrue(g.press(2, home).isEmpty())
        assertTrue(g.release(1).isEmpty())
        assertEquals(listOf(PanelAction(home,0), PanelAction(glo,1)), g.press(2, glo))
        assertEquals(listOf(PanelAction(glo,0)), g.releaseAll())
        assertTrue(g.releaseAll().isEmpty())
    }

    @Test fun modifierSurroundsEncoderAndRemoteWinsOverMidi() {
        val input = PanelInput(true, PanelMidiProfile(InstrumentModel.FM1,"","", "test",
            mapOf(glo to PanelBinding(MidiType.NOTE,1,60))))
        val messages = input.press(1,glo) + input.send(PanelAction(ControlId(PanelKind.ENCODER,0),-1)) + input.releaseAll()
        assertEquals(listOf(listOf(7,7,1),listOf(4,0,127),listOf(7,7,0)),
            messages.map { it.bytes.drop(4).dropLast(1).map(Byte::toInt) })
    }

    @Test fun separateSmkLayoutsNeverEnableUnmappedInput() {
        for (model in listOf(InstrumentModel.SMK37_PRO, InstrumentModel.SMK37_ELITE)) {
            val items = panelLayout(model)
            assertEquals(85, items.map { it.control }.distinct().size)
            val input = PanelInput(false,null)
            items.forEach { assertTrue(input.press(1,it.control).isEmpty()) }
        }
        assertEquals(49,panelLayout(InstrumentModel.FM1).size)
    }
}
