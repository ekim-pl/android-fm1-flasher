package pl.ekim.fm1_flasher

import kotlin.test.*
import pl.ekim.fm1_flasher.PanelVectors.fs
import pl.ekim.fm1_flasher.PanelVectors.bs
import pl.ekim.fm1_flasher.PanelVectors.corner
import pl.ekim.fm1_flasher.PanelVectors.lights

class BigScreenV1Test {
    @Test fun splitRealtimeAndAdjacent() {
        val message = corner + lights
        for (i in 0..message.size) {
            val p = BigScreenV1()
            val events = mutableListOf<PanelEvent>()
            val parser = MidiStreamParser { bytes, note -> if (note.isEmpty()) p.decode(bytes)?.let(events::add) }
            parser.accept(message.copyOfRange(0, i))
            parser.accept(byteArrayOf(0xf8.toByte()) + message.copyOfRange(i, message.size))
            assertEquals(2, events.size)
            assertEquals(0xffff0000.toInt(), p.frame()!!.pixels.last())
            assertEquals(setOf(ControlId(PanelKind.KEY, 0), ControlId(PanelKind.KEY, 26),
                ControlId(PanelKind.BUTTON, 8)), (events.last() as PanelEvent.Leds).lit)
        }
    }

    @Test fun colorsSnapshotsAndNoDuplicateFrames() {
        val p = BigScreenV1()
        val row = fs("01 00 00 00 00 01 00 00 00 01 7f 7f 03 01 00 70 03 01 60 0f 00 01 1f 00 00")
        assertEquals(PanelEvent.Pixels, p.decode(row))
        val old = p.frame()!!
        assertContentEquals(intArrayOf(-16777216, -1, -65536, -16711936, -16776961), old.pixels.copyOf(5))
        p.decode(row)
        assertNull(p.frame())
        p.decode(corner)
        assertTrue(p.frame()!!.revision > old.revision)
        assertEquals(-16777216, old.pixels.last())
        val led = p.decode(fs("05 01 00 00 00 00 00 00 00 00 00 01 00")) as PanelEvent.Leds
        assertEquals(setOf(ControlId(PanelKind.BUTTON, 0)), led.dim)
    }

    @Test fun corruptRunCannotPartiallyWrite() {
        val p = BigScreenV1()
        assertContentEquals(fs("01"), p.hello(true))
        assertContentEquals(fs("00"), p.hello(false))
        for (bad in listOf(fs("01"), fs("00"), bs("01"), fs("01 00 00 00 00 00 00 00 00"),
                fs("01 00 00 00 00 01 00 00"), fs("01 70 01 00 00 01 00 00 00"),
                fs("01 00 00 00 00 01 7f 7f 03 01 00 00 04"),
                fs("01 00 00 6f 01 01 7f 7f 03 01 00 00 00"))) {
            assertNull(p.decode(bad))
            assertNull(p.frame())
        }
        p.hello(true)
        p.decode(corner)
        assertEquals(-16777216, p.frame()!!.pixels[239])
        p.gap()
        assertTrue(p.needsRefresh)
        p.hello(true)
        assertFalse(p.needsRefresh)
    }

    @Test fun interruptedAndTruncatedMessagesFlaggedByParser() {
        val notes = mutableListOf<String>()
        val parser = MidiStreamParser { _, note -> notes.add(note) }
        parser.accept(corner.dropLast(1).toByteArray() + corner)
        parser.accept(byteArrayOf(-16) + ByteArray(65534) + (-9).toByte())
        parser.accept(byteArrayOf(-16) + ByteArray(65535) + (-9).toByte())
        assertEquals(listOf("interrupted", "", "", "truncated"), notes)
    }
}
