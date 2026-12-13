package pl.ekim.fm1_flasher

import kotlin.test.*

class PanelMidiProfileTest {
    @Test fun feedbackNeedsExplicitOptInAndOriginalChannel() {
        val cc = PanelBinding(MidiType.CC,16,74)
        val value = byteArrayOf(-65,74,96)
        assertNull(cc.read(value))
        assertNull(cc.copy(feedback=true).read(byteArrayOf(-80,74,96)))
        assertEquals(96, cc.copy(feedback=true).read(value))
    }
    private val key = ControlId(PanelKind.KEY,0)
    private val knob = ControlId(PanelKind.ENCODER,0)
    private val pitch = ControlId(PanelKind.WHEEL,0)
    private fun profile(binding:PanelBinding, id:ControlId=key) =
        PanelMidiProfile(InstrumentModel.SMK37_PRO,"OPEN","1","Keys",mapOf(id to binding))
    private fun List<PanelPacket>.bytes() = single().bytes.map { it.toInt() and 255 }

    @Test fun profileChangeEndsNoteOnOriginalChannelExactlyOnce() {
        val input = PanelInput(false,profile(PanelBinding(MidiType.NOTE,16,127)))
        assertEquals(listOf(159,127,127),input.press(1,key).bytes())
        assertEquals(listOf(143,127,0),input.applyProfile(profile(PanelBinding(MidiType.NOTE,1,0))).bytes())
        assertTrue(input.release(1).isEmpty())
        assertEquals(listOf(144,0,127),input.press(2,key).bytes())
    }
    @Test fun learnsOnlyPositiveNotesAndControllers() {
        assertNull(PanelBinding.learn(byteArrayOf(-112,60,0)))
        assertNull(PanelBinding.learn(byteArrayOf(-8)))
        assertEquals(PanelBinding(MidiType.CC,16,74),PanelBinding.learn(byteArrayOf(-65,74,60)))
        assertEquals(PanelBinding(MidiType.NOTE,1,0),PanelBinding.learn(byteArrayOf(-112,0,1)))
    }
    @Test fun bendAndRelativeAndProgram() {
        val input = PanelInput(false,profile(PanelBinding(MidiType.PITCH,1),pitch))
        for ((value,lo,hi) in listOf(Triple(0,0,0),Triple(8192,0,64),Triple(16383,127,127)))
            assertEquals(listOf(224,lo,hi),input.send(PanelAction(pitch,value)).bytes())
        assertEquals(listOf(224,0,64), input.releaseAll().bytes())
        input.applyProfile(profile(PanelBinding(MidiType.RELATIVE,1,74),knob))
        assertEquals(listOf(176,74,127),input.send(PanelAction(knob,-1)).bytes())
        input.applyProfile(profile(PanelBinding(MidiType.PROGRAM,16,127)))
        assertEquals(listOf(207,127),input.press(1,key).bytes())
        assertTrue(input.releaseAll().isEmpty())
        assertFails { PanelBinding(MidiType.CC,0,127) }
        assertFails { PanelBinding(MidiType.CC,1,128) }
        assertFails { PanelBinding(MidiType.CC,1,7,100,30) }
    }
}
