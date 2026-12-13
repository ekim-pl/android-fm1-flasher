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

    @Test fun xyClampsOutsideThePadAndInvertsVerticalMotion() {
        assertEquals(XyPoint(0, 0), XyPoint.fromTouch(-10f, 210f, 400, 200))
        assertEquals(XyPoint(127, 127), XyPoint.fromTouch(410f, -10f, 400, 200))
        assertEquals(XyPoint(64, 64), XyPoint.fromTouch(200f, 100f, 400, 200))
    }

    @Test fun xyWorksWithoutProfileAndSendsOnlyChangedAxesUntilNextTouch() {
        val stream = PanelStream(device, PanelMode.MIDI, null, {}, {}, sent::add)
        val start = XyPoint(0, 79)
        stream.sendXy(XyMapping(), start, null)
        stream.sendXy(XyMapping(), start, start)
        stream.sendXy(XyMapping(), XyPoint(127, 79), start)
        stream.sendXy(XyMapping(16, 1, 11), start, null)
        assertEquals(5, sent.size)
        assertArrayEquals(Protocol.hex("b0 4a 00 b0 47 4f b0 4a 7f bf 01 00 bf 0b 4f"), sent.reduce { a, b -> a + b })
    }

    @Test fun factoryFxScaleAndSuppressRepeatedValues() {
        val stream = PanelStream(device, PanelMode.MIDI, null, {}, {}, sent::add)
        val mapping = XyMapping(2, 72, 73, XyBank.V16_FX)
        stream.sendXy(mapping, XyPoint(127, 127), null)
        stream.sendXy(mapping, XyPoint(127, 126), XyPoint(127, 127))
        assertEquals(2, sent.size)
        assertArrayEquals(Protocol.hex("b1 48 6b b1 49 0a"), sent[0] + sent[1])
        for (i in 0..23) {
            assertEquals(XyBank.V15_FX.parameters[i], XyBank.V16_FX.parameters[i + 70])
            assertEquals(XyBank.V15_FX.maximum(i), XyBank.V16_FX.maximum(i + 70))
        }
        assertEquals(127, XyBank.RAW.maximum(73))
    }

    @Test fun xyRejectsConflictingMappingsAndDoesNotWriteInDisplayMode() {
        assertTrue(runCatching { XyMapping(1, 74, 74) }.isFailure)
        assertTrue(runCatching { XyMapping(1, 120, 71) }.isFailure)
        assertTrue(runCatching { XyMapping(17) }.isFailure)
        PanelStream(device, PanelMode.AUTO, null, {}, {}, sent::add)
            .sendXy(XyMapping(), XyPoint(1, 2), null)
        assertTrue(sent.isEmpty())
    }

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
