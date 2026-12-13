package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test

class PanelMidiStreamTest {
    private val knob = ControlId(PanelKind.ENCODER,0)
    private val device = FleetDevice("A","Test",model=InstrumentModel.FM1)
    private val sent = mutableListOf<ByteArray>()
    private var state = PanelState()
    private fun midi(binding: PanelBinding) = PanelStream(device,PanelMode.MIDI,
        PanelMidiProfile(InstrumentModel.FM1,"OPEN","","Test",mapOf(knob to binding)),
        { state = it }, { fail("unexpected image") }, sent::add)

    @Test fun learnIgnoresOwnCcAndIncompatibleNoteAndKeepsFirstOffer() {
        val stream = midi(PanelBinding(MidiType.CC,16,74))
        stream.tick(0)
        stream.send(PanelAction(knob,1))
        stream.learn(true,knob)
        stream.receive(sent.single() + Protocol.hex("90 21 7f f8 b1 12 50 13 40"))
        assertEquals(PanelBinding(MidiType.CC,2,18), state.learned)
        assertEquals(1,sent.size)
    }

    @Test fun optInReadbackIsChannelSpecificAndNeverEchoed() {
        val stream = midi(PanelBinding(MidiType.CC,16,74,feedback=true))
        stream.tick(0)
        stream.receive(Protocol.hex("be 4a 42 bf 4b 26"))
        assertTrue(state.readback.isEmpty())
        stream.receive(Protocol.hex("bf 4a 52"))
        assertEquals(82,state.readback[knob])
        assertTrue(sent.isEmpty())
        stream.applyProfile(null)
        assertTrue(state.readback.isEmpty())
    }
}
