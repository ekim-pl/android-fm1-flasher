package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test

class LiveMidiTest {
    @Test fun smkLiveEditsAreQueuedBeforeSavingAndLoading() {
        for (firmware in listOf(FirmwareSounds.JPT8, FirmwareSounds.JR106)) {
            val flow = LiveMidiFlow(LiveView(9, firmware, "SMK"))
            val cutoff = if (firmware == FirmwareSounds.JPT8) 76 else 107
            repeat(80) { flow.offer(cutoff, it) }
            assertTrue(flow.requestSave("Tone", 0))
            assertNull(flow.takeSave())
            assertEquals(mapOf(cutoff to 79), flow.take())
            assertEquals("Tone", flow.takeSave()?.name)
            assertTrue(flow.requestLoad("copy", 0))
            flow.offer(cutoff, 100)
            assertEquals("copy", flow.takeLoad()?.id)
            assertTrue(flow.take().isEmpty())
        }
    }

    @Test fun onlyMapperLinkReceivesCC119AcrossReadsAndRunningStatus() {
        val input = MidiFrames(false, mapper = true)
        val standard = MidiFrames(false)
        val bytes = byteArrayOf(-65, 8, 90, 119, -8, 32, -66, 119, 64, -16, 1, 2, -9)
        for (i in bytes.indices) {
            input.accept(bytes, i, 1)
            standard.accept(bytes, i, 1)
        }
        assertArrayEquals(byteArrayOf(-65, 119, 32), input.poll(1))
        assertArrayEquals(byteArrayOf(-16, 1, 2, -9), input.poll(1))
        assertArrayEquals(byteArrayOf(-16, 1, 2, -9), standard.poll(1))
        assertNull(input.poll(1))
        assertNull(standard.poll(1))
    }

    @Test fun coalescesSlidersWithoutDroppingStepsAndDiscardsPendingWhenStopped() {
        val flow = LiveMidiFlow(LiveView(1, FirmwareSounds.SUPER16, "FM"))
        repeat(128) { flow.offer(8, it) }
        repeat(2) { flow.offer(130, 1) }
        assertEquals(mapOf(8 to 127, 130 to 1), flow.take())
        assertEquals(mapOf(130 to 1), flow.take())
        flow.offer(8, 17)
        flow.stop()
        flow.offer(9, 34)
        assertTrue(flow.take().isEmpty())
    }

    @Test fun drawingResizesSeparateMovesAndFinishBeforeCapture() {
        val raw = byteArrayOf(-1, 12, 75, 2, 0, 0, 1, 0, -128, -1, -1, 3, 0, -128)
        val encoded = java.util.Base64.getEncoder().encodeToString(raw)
        val json = """{"format":"shrub-patch","version":2,"shrub":"2.93","name":"TEST","patch":"$encoded"}"""
        val synth = SoundBank.describe("a", "Test", UserBank.parse(json.encodeToByteArray())).voices.getValue(0).synth
        val group = synth.shrubGroups.single()
        val flow = LiveMidiFlow(LiveView(5, FirmwareSounds.SHRUB, "FM"))
        flow.offer(group.key(4), 4)
        flow.offerDrawing(group.insertAfter(0))
        flow.offer(group.key(4), 5)
        flow.offerDrawing(group)
        assertTrue(flow.requestSave("New", 0))
        assertEquals(mapOf(group.key(4) to 4), flow.take())
        assertEquals(group.insertAfter(0).drawingParameters(), flow.take())
        assertEquals(mapOf(group.key(4) to 5), flow.take())
        assertNull(flow.takeSave())
        assertEquals(group.drawingParameters(), flow.take())
        assertEquals(LiveMidiFlow.Capture("New", 0), flow.takeSave())
    }

    @Test fun shrubCompoundRecordsStaySeparateAndCoalesceOnlyTheSameComponent() {
        val flow = LiveMidiFlow(LiveView(5, FirmwareSounds.SHRUB, "FM"))
        val x = 330 * 128 + 3
        flow.offer(10, 1)
        flow.offer(x, 100)
        flow.offer(x, 200)
        flow.offer(x + 1, 300)
        flow.offer(11, 2)
        assertEquals(mapOf(10 to 1), flow.take())
        assertEquals(mapOf(x to 200), flow.take())
        assertEquals(mapOf(x + 1 to 300), flow.take())
        assertEquals(mapOf(11 to 2), flow.take())
    }

    @Test fun captureWaitsForPriorBatchesAndSeparatesRepeatedSliderValues() {
        val flow = LiveMidiFlow(LiveView(5, FirmwareSounds.SHRUB, "FM"))
        repeat(17) { flow.offer(it, 5) }
        assertTrue(flow.requestSave("New", 0))
        assertFalse(flow.requestSave("Duplicate", 0))
        flow.offer(16, 10)
        assertNull(flow.takeSave())
        assertEquals(16, flow.take().size)
        assertNull(flow.takeSave())
        assertEquals(mapOf(16 to 5), flow.take())
        assertTrue(flow.take().isEmpty())
        assertEquals(LiveMidiFlow.Capture("New", 0), flow.takeSave())
        assertEquals(mapOf(16 to 10), flow.take())
        assertTrue(flow.requestSave("Cancelled", 0))
        flow.stop()
        assertNull(flow.takeSave())
        assertFalse(flow.requestSave("Gone", 0))
        assertFalse(LiveMidiFlow(LiveView(4, FirmwareSounds.SUPER16, "FM")).requestSave("Mixer", 0))
    }

    @Test fun loadWaitsBehindChangesAndBlocksAnotherRequestAndLateGestures() {
        val flow = LiveMidiFlow(LiveView(5, FirmwareSounds.INFEKT, "FM"))
        flow.offer(17, 81)
        assertTrue(flow.requestLoad("copy", 384))
        flow.offer(17, 57)
        assertFalse(flow.requestSave("Old", 0))
        assertFalse(flow.requestLoad("other", 385))
        assertNull(flow.takeLoad())
        assertEquals(mapOf(17 to 81), flow.take())
        assertEquals(LiveMidiFlow.Load("copy", 384), flow.takeLoad())
        assertTrue(flow.take().isEmpty())
        assertTrue(flow.requestLoad("copy", 384))
        flow.stop()
        assertNull(flow.takeLoad())
        assertFalse(LiveMidiFlow(LiveView(5, FirmwareSounds.SUPER16, "FM")).requestLoad("bank", 0))
    }

    @Test fun preservesModeChangeOrderingAndDoesNotTreatSynthFieldsAsSteps() {
        val flow = LiveMidiFlow(LiveView(2, FirmwareSounds.INFEKT, "FM"))
        flow.offer(117, 125)
        flow.offer(112, 3)
        flow.offer(117, 2)
        flow.offer(130, 1)
        flow.offer(130, 2)
        assertEquals(mapOf(117 to 125), flow.take())
        assertEquals(mapOf(112 to 3, 117 to 2, 130 to 2), flow.take())
    }
}
