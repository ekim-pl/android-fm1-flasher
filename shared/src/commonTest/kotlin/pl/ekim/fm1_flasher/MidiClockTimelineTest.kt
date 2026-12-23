package pl.ekim.fm1_flasher

import kotlin.test.*

class MidiClockTimelineTest {
    @Test fun exactBarAndMissedDeadline() {
        val t = MidiClockTimeline(7, 12000)
        repeat(96) { t.advance(12000) }
        assertEquals(2_000_000_007L, t.dueNs)
        assertFalse(t.isMissed(t.dueNs + 20_833_332))
        assertTrue(t.isMissed(t.dueNs + 20_833_333))
        t.advance(12500)
        assertEquals(97L, t.pulse)
        assertEquals(2_020_000_007L, t.dueNs)
    }
    @Test fun fractionalTempo() {
        val t = MidiClockTimeline(0, 12345)
        repeat(100000) { t.advance(12345) }
        assertEquals(100000L * 250000000000 / 12345, t.dueNs)
        for (invalid in listOf(3999, 24001)) assertFails { t.advance(invalid) }
    }
}
