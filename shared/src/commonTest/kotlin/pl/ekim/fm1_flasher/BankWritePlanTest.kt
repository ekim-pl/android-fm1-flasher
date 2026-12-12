package pl.ekim.fm1_flasher

import kotlin.test.*

class BankWritePlanTest {
    private val endpoint = Endpoint(1, "fake", 3)
    private var current = endpoint
    private val data = mutableMapOf<String, Dx7Bank>()
    private fun ref(name: String, value: Int, channel: Int = 0): BankRef {
        val bank = Dx7Bank.parseSyx(Dx7Bank.fromPacked(ByteArray(4096).apply { this[0] = value.toByte() }).syx(channel))
        data[name] = bank
        return BankRef(name, name, FirmwarePackage.sha256(bank.syx()), bank.payloadHash, "", "", 1)
    }
    private val before = BankSetRef("copy", "test", BankSlot.entries.associateWith { ref(it.name, 0) }, 1)
    private val selected = BankSlot.entries.associateWith { ref("new$it", it.ordinal+1, 5) }
    private var backup: BankSetRef? = before
    private fun plan(slots: Map<BankSlot, BankRef> = selected, token: String = "fresh") =
        BankWritePlan.create(BankSession(endpoint, Dx7Transfer.profile, token, { current }, { backup }, { data.getValue(it.id) }), before, slots)

    @Test fun shortcutCannotFollowReplacementOrNewGeneration() {
        val request = BankAction(BankOp.PLAN, portId = "1:fake:3")
        assertTrue(request.targets(endpoint))
        assertFalse(request.targets(endpoint.copy(generation = 4)))
        assertFalse(request.targets(endpoint.copy(usbPath = "changed")))
        assertFalse(BankAction(BankOp.PLAN).targets(endpoint))
    }

    @Test fun noOpIncludesChannelDifferences() {
        assertTrue(plan(mapOf(BankSlot.B to ref("same", 0, 3))).changes.isEmpty())
        backup = null
        assertFails { plan() }
    }

    @Test fun confirmOnceAndStopAfterB() {
        val p = plan()
        assertEquals(BankSlot.entries, p.changes.map { it.slot })
        assertTrue(p.changes.all { it.positions == listOf(0) })
        p.confirm("fresh")
        assertFails { p.confirm("fresh") }
        val sends = mutableListOf<ByteArray>()
        val link = object : MidiConnection {
            override val endpoint = this@BankWritePlanTest.endpoint
            override fun send(bytes: ByteArray) { sends += bytes }
            override fun receive(timeoutMs: Long): ByteArray? = null
            override fun close() {}
        }
        for (slot in listOf(BankSlot.A, BankSlot.B)) {
            p.send(link, data.getValue(slot.name))
            p.declare(slot)
            p.verify(data.getValue("new$slot"), true)
        }
        current = endpoint.copy(generation = 4)
        assertFails { p.send(link, data.getValue("C")) }
        assertEquals(2, sends.size)
        assertTrue(sends.all { Dx7Bank.parseSyx(it).channel == 0 })
    }

    @Test fun staleSourceMissingCopyAndLostApproval() {
        val p = plan()
        assertFails { plan(token = "new").confirm("fresh") }
        data["newA"] = data.getValue("B")
        assertFails { p.confirm("fresh") }
        backup = null
        assertFails { plan() }
    }

    @Test fun wrongLetterOrEchoStopsSeries() {
        val link = object : MidiConnection {
            override val endpoint = this@BankWritePlanTest.endpoint
            override fun send(bytes: ByteArray) {}
            override fun receive(timeoutMs: Long): ByteArray? = null
            override fun close() {}
        }
        for (test in 0..4) {
            val p = plan()
            p.confirm("fresh")
            if (test == 3) assertFails { p.send(link, data.getValue("newC")) }
            else {
                p.send(link, data.getValue("A"))
                if (test == 0) assertFails { p.declare(BankSlot.D) }
                else {
                    p.declare(BankSlot.A)
                    val received = if (test == 4) Dx7Bank.parseSyx(data.getValue("newA").syx(0))
                        else data.getValue(if (test == 1) "newA" else "newC")
                    assertFails { p.verify(received, test != 1) }
                }
            }
            assertFails { p.send(link, data.getValue("B")) }
        }
    }
}
