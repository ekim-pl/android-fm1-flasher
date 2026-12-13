package pl.ekim.fm1_flasher

import kotlin.test.*

class BankCaptureTest {
    private val port = ProbePort(1, "FM-1", 1)
    private val syx = Dx7Bank.fromPacked(ByteArray(4096)).syx()
    private var current = port
    private var profile = "FM-1_016"
    private var opened = 0
    private var closed = 0
    private val midi = object : BankInput {
        override fun openBank(port: ProbePort): MidiConnection {
            val capture = ++opened > 1
            return object : MidiConnection {
                override val endpoint = Endpoint(port.id, "midi", port.generation)
                override fun send(bytes: ByteArray) = assertContentEquals(Protocol.identityQuery, bytes)
                var step = 0
                override fun receive(timeoutMs: Long) = when (++step) {
                    1 -> identity(profile)
                    3 -> if (capture) syx else null
                    else -> null
                }
                override fun close() { closed++ }
            }
        }
    }

    private fun capture(arm: () -> Unit) = BankCapture(midi, port, { check(current == port) }).apply {
        probe()
    }.receive(arm) {}

    @Test fun armsFreshInputAndNeverWritesToInstrument() {
        assertContentEquals(syx, capture { assertEquals(1, closed) }.syx())
        assertEquals(2, closed)
    }

    @Test fun generationChangedWhileArmingCannotReopen() {
        assertFails { capture { current = port.copy(generation = 2) } }
        assertEquals(1, opened)
        assertEquals(1, closed)
    }

    @Test fun rejectsWrongFirmwareBeforeArming() {
        profile = "FM-1_015"
        assertFails { capture { fail("unexpected prompt") } }
        assertEquals(1, closed)
    }
}
