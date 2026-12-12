package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BankMidiFlowTest {
    @get:Rule val temp = TemporaryFolder()
    private val endpoint = Endpoint(2, "fake", 3)
    private var profile = "FM-1_016"
    private val pending = ArrayDeque<ByteArray>()
    private val wire = mutableListOf<ByteArray>()
    private val original = Dx7Bank.fromPacked(ByteArray(4096)).syx()
    private val library by lazy { BankLibrary(temp.root) }
    private var live = true
    private lateinit var flow: BankMidiFlow

    private fun open() = object : MidiConnection {
        override val endpoint = this@BankMidiFlowTest.endpoint
        override fun send(bytes: ByteArray) {
            if (bytes.contentEquals(Protocol.identityQuery)) pending.add(identity(profile))
            else wire += bytes
        }
        override fun receive(timeoutMs: Long) = pending.removeFirstOrNull()
        override fun close() {}
    }

    private fun run(action: BankAction, db: BankLibrary = library, inspect: (BankProgress) -> Unit = {}) {
        flow = BankMidiFlow(db, endpoint, ::open, { live }) { p ->
            inspect(p)
            if (p.stage == BankStage.ARM && p.token.isNotEmpty()) flow.reply(BankAction(BankOp.ARM, p.token))
            if (p.stage == BankStage.LISTEN) pending.add(original)
        }
        flow.run(action)
    }

    @Test fun receiveSingleThenFour() {
        run(BankAction(BankOp.RECEIVE, "B"))
        assertEquals(1, library.list().size)
        run(BankAction(BankOp.RECEIVE))
        assertEquals(4, BankLibrary(temp.root).sets().single().slots.size)
        assertTrue(wire.isEmpty())
    }

    @Test fun abortAndUnsupportedDoNotPublish() {
        for (invalid in listOf("FM-1_015", "MiniFM_016", "SMK37_016", "SHRUB_217")) {
            profile = invalid
            assertThrows(Exception::class.java) { run(BankAction(BankOp.RECEIVE)) }
        }
        profile = "FM-1_016"
        assertThrows(Exception::class.java) {
            run(BankAction(BankOp.RECEIVE)) { if (it.slot == BankSlot.B) flow.cancel() }
        }
        assertTrue(library.list().isEmpty())
        assertTrue(wire.isEmpty())
    }
}
