package pl.ekim.fm1_flasher

import kotlin.test.*

class Dx7BankTest {
    private val wire = Protocol.hex("f0 43 0f 09 20 00") + ByteArray(4096) + Protocol.hex("00 f7")
    @Test fun decodeSyx() {
        val bank = Dx7Bank.parseSyx(wire)
        assertEquals(15, bank.channel)
        assertContentEquals(wire, bank.syx(15))
        wire[7] = 9
        bank.packed()[0] = 8
        assertContentEquals(ByteArray(4096), bank.packed())
        assertFails { bank.syx(16) }
    }
    @Test fun rejectTrailingCommand() {
        for (bad in listOf(wire + wire, wire + 0, wire.copyOf(4103), wire.copyOf(163)) +
            listOf(0,1,2,3,4,5,6,4102,4103).map { wire.copyOf().apply { this[it] = 0x80.toByte() } })
            assertFails { Dx7Bank.parseSyx(bad) }
        assertFails { Dx7Bank.parseSyx(wire.apply { this[4102] = 1 }) }
    }
    @Test fun splitPacked128() {
        val raw = ByteArray(16384) { (it / 4096).toByte() }
        val banks = Dx7Bank.splitPacked128(raw)
        assertEquals(listOf(0,1,2,3), banks.map { it.packed()[0].toInt() })
        assertFails { Dx7Bank.splitPacked128(raw.copyOf(16383)) }
        assertFails { Dx7Bank.splitPacked128(raw.apply { this[999] = -1 }) }
    }
    @Test fun preserveRawNames() {
        val data = ByteArray(4096)
        "BELL".encodeToByteArray().copyInto(data, 31 * 128 + 118)
        data[4095] = 1
        val bank = Dx7Bank.fromPacked(data)
        assertEquals("BELL", bank.voiceName(31))
        assertContentEquals(data, Dx7Bank.parseSyx(bank.syx(0)).packed())
    }
}
