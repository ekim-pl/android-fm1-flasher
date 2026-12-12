package pl.ekim.fm1_flasher

import kotlin.test.*

class Dx7TransferTest {
    @Test fun onlyCompleteValidatedExports() {
        var next: ByteArray? = null
        val link = object : MidiConnection {
            override val endpoint = Endpoint(1, "test", 2)
            override fun send(bytes: ByteArray) = error("No request allowed")
            override fun receive(timeoutMs: Long) = next.also { next = null }
            override fun close() {}
        }
        assertFails { Dx7Transfer.receive(link, 2) }
        next = ByteArray(4104)
        assertFails { Dx7Transfer.receive(link, 2) }
        next = Dx7Bank.fromPacked(ByteArray(4096)).syx(7)
        assertEquals(7, Dx7Transfer.receive(link, 20).channel)
        assertFails { Dx7Transfer.receive(link, 2) }
    }
}
