package pl.ekim.fm1_flasher

import kotlin.test.*

class BankTransferRequestTest {
    private val endpoint = Endpoint(3, "usb/1", 5)
    private val pack = FirmwareSounds.INFEKT
    private val device = FleetDevice("fm1", "Instrument", endpoint = endpoint, identity = FirmwareIdentity("FM-1", "490"))
    private val request = BankTransferRequest(device, pack, setOf(SoundOption.INFEKT_B))
    private val entry = CatalogEntry("infekt", "InfeKt-FM1", "J0KERPACK", "", "1.32.2", "", null, null,
        pack.firmwareHash, pack.product, "unknown", false)
    private val saved = LocalPackage(entry, 1, 628795, true)
    private val job = FlashJob("j", device.id, device.alias, endpoint, entry.key, entry.sha256,
        entry.name, entry.version, checkNotNull(device.identity), FlashChip.UNKNOWN)

    private class Link(override val endpoint: Endpoint, vararg replies: String) : MidiConnection {
        val sent = mutableListOf<ByteArray>()
        val pending = ArrayDeque(replies.toList())
        override fun send(bytes: ByteArray) { sent += bytes }
        override fun receive(timeoutMs: Long) = pending.removeFirstOrNull()?.let { identity(it) }
        override fun close() = Unit
    }

    private fun session() = FlashSession({ _, _ -> error("Unexpected reconnect") }, { _, _ -> }, now = { 0L })

    @Test fun onlyKnownPacksAreOfferedWithAnIdentifiedDeviceAndLocalData() {
        for (bank in listOf(pack, FirmwareSounds.SUPER16)) {
            val full = checkNotNull(FirmwareIdentity.fromProduct(bank.product))
            assertEquals(bank, FirmwareSounds.forDevice(full))
            assertEquals(bank, FirmwareSounds.forDevice(full.copy(version = full.version.take(3))))
        }
        for (value in listOf(null, "FM-1_900", "FM-1_016", "FM-1_5800", "FM-1_49011905", "FM-1_86010001")) {
            assertNull(FirmwareSounds.forDevice(value?.let { FirmwareIdentity.fromProduct(it) }))
        }
        assertNull(FirmwareSounds.forDevice(FirmwareIdentity("ota-FM-1", "490")))
        assertTrue(request.current(listOf(device), emptyList(), listOf(saved)))
        assertFalse(request.current(listOf(device), emptyList(), listOf(saved.copy(soundsAvailable = false))))
        assertFalse(request.current(listOf(device), emptyList(), listOf(saved.copy(entry = entry.copy(sha256 = "stale")))))
        assertFalse(request.current(listOf(device), listOf(job), listOf(saved)))
        assertTrue(request.current(listOf(device), listOf(job.copy(outcome = JobOutcome.CONFIRMED)), listOf(saved)))
        assertFalse(request.current(listOf(device.copy(endpoint = endpoint.copy(generation = 6))), emptyList(), listOf(saved)))
    }

    @Test fun verifiesFullVersionOnTheSamePortUsingIdentityQueriesOnly() {
        for (bank in listOf(pack, FirmwareSounds.SUPER16)) {
            val short = bank.product.substringAfter('_').take(3)
            val target = device.copy(identity = FirmwareIdentity("FM-1", short))
            val fresh = BankTransferRequest(target, bank, bank.options)
            val link = Link(endpoint, "FM-1_$short", bank.product)
            session().verifyBankTarget(link, fresh)
            assertEquals(2, link.sent.size)
            assertContentEquals(Protocol.identityQuery, link.sent.first())
            assertContentEquals(Protocol.frame(0x11, byteArrayOf(1)), link.sent.last())
            val full = Link(endpoint, bank.product)
            session().verifyBankTarget(full, fresh)
            assertContentEquals(Protocol.identityQuery, full.sent.single())
        }
    }

    @Test fun rejectsMismatchesAndTimeoutBeforeAnyBankCommand() {
        for (link in listOf(Link(endpoint, "FM-1_490", "FM-1_49011905"), Link(endpoint, "FM-1_490"),
            Link(endpoint, "FM-1_900"), Link(endpoint, "ota-FM-1_49013202"), Link(endpoint))) {
            assertFailsWith<OperationFailed> { session().verifyBankTarget(link, request) }
            assertTrue(link.sent.all {
                it.contentEquals(Protocol.identityQuery) || it.contentEquals(Protocol.frame(0x11, byteArrayOf(1)))
            })
        }
    }

    @Test fun invalidDataDeviceOrSelectionsFailWithoutAnyMidi() {
        val link = Link(endpoint)
        assertFailsWith<InvalidInput> { session().sendBanks(link, request, ByteArray(pack.size)) }
        for (bad in listOf(request.copy(options = emptySet()), request.copy(options = setOf(SoundOption.SUPER16)),
            request.copy(device = device.copy(serial = "other")),
            request.copy(device = device.copy(endpoint = endpoint.copy(generation = 4))),
            BankTransferRequest(device.copy(identity = FirmwareIdentity("FM-1", "900")), FirmwareSounds.BANG_BANG,
                setOf(SoundOption.VOCALS)))) {
            assertFailsWith<OperationFailed> { session().verifyBankTarget(link, bad) }
        }
        assertTrue(link.sent.isEmpty())
    }
}
