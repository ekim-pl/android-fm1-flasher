package pl.ekim.fm1_flasher

import kotlin.test.*

class HubMidiTest {
    private fun targets(u: Int, b: Int) = List(u+b) { i ->
        ClockTarget("$i", if (i < u) ClockTransport.USB else ClockTransport.BLE, "$i")
    }
    @Test fun allGroups() {
        for (u in 0..4) for (b in 0..4) {
            val t = targets(u,b)
            val decision = when {
                t.isEmpty() -> ClockDecision.EMPTY
                t.size > 3 -> ClockDecision.LIMIT
                else -> ClockDecision.READY
            }
            assertEquals(decision, ClockSelection.validate(t, t.map { it.id }.toSet()))
            if (u*b > 0 && t.size <= 3) assertEquals(ClockDecision.CONFIRM, ClockSelection.validate(t, emptySet()))
        }
        val a = targets(1,0).first().copy(unitKey="A")
        for (other in listOf(a.copy(id="other"), a.copy(id="ble", transport=ClockTransport.BLE)))
            assertEquals(ClockDecision.DUPLICATE, ClockSelection.validate(listOf(a,other), setOf(a.id,other.id)))
    }
    @Test fun warningDoesNotBlock() {
        for (ch in 1..16) for (pc in 0..127) {
            assertContentEquals(byteArrayOf((191+ch).toByte(), pc.toByte()), HubMidi.pc(ch,pc))
            val risk = HubMidi.warning(ch,pc)
            if (ch != 16) assertNull(risk)
            else when (pc) {
                in 0..3 -> assertEquals(HubWarning.Section("ABCD"[pc]),risk)
                in 16..23 -> assertEquals(HubWarning.Project(pc-15),risk)
                else -> assertEquals(HubWarning.Special,risk)
            }
        }
        assertContentEquals(byteArrayOf(-65,74,127), HubMidi.cc(16,74,127))
        assertContentEquals(byteArrayOf(-112,60,96), HubMidi.note(1,60,96,true))
        assertContentEquals(byteArrayOf(-113,60,0), HubMidi.note(16,60,0,false))
        for (ch in listOf(0,17)) assertFails { HubMidi.pc(ch,0) }
        for (v in listOf(-1,128)) assertFails { HubMidi.cc(1,7,v) }
        assertFails { HubRoute(targets(1,0).first(), xCc=71) }
    }
}
