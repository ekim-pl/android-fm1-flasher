package pl.ekim.fm1_flasher

import kotlin.test.*

class SmartFlashTest {
    private val felucca = ByteArray(136).apply { "FELUCCA-LOADER-1".encodeToByteArray().copyInto(this, 76) }

    @Test fun openLoaderNeedsExactIdAndCannotStartAnIndependentWrite() {
        val loader = Protocol.identity(identity("ota-FM1C_d017fb65e70aca97"))
        assertEquals(FirmwareIdentity("ota-FM1C", "d017fb65e70aca97"), loader)
        assertFalse(loader!!.supportsFirmwareInstall)
        assertNull(Protocol.identity(identity("ota-FM1C_123")))
        assertNull(Protocol.identity(identity("ota-FM1C_d017fb65e70aca9g")))
    }

    @Test fun symbolicOpenAndDirectLoaderAreSeparatedFromOrdinaryProducts() {
        for (name in listOf("FM1_OFFICIAL_OPEN", "FM1_COMMUNITY_14", "FM-1_8000014")) {
            val id = assertNotNull(Protocol.identity(identity(name)))
            assertTrue(id.isFm1Open)
            assertEquals(name, id.toString())
        }
        assertFalse(FirmwareIdentity("FM-1", "8000100").isFm1Open)
        assertFalse(FirmwareIdentity("FM-1", "8000014").sameAs(FirmwareIdentity("FM-1", "08000014")))
        assertEquals(InstrumentModel.FM1, Protocol.identity(identity("ota-FM1C_d017fb65e70aca97"))?.reportedModel)
    }

    @Test fun writerMarkerMustBeInTheLoaderIdAndRomNeverAuthorizesMidi() {
        val raw = testPackage(loader = felucca)
        assertEquals(MidiWriter.FELUCCA, FirmwarePackage.inspect(raw).smartFlash?.writer)
        assertFailsWith<OperationFailed> { FirmwarePackage.parseRom(raw).requireMidiPlan() }
        val unrelated = "FELUCCA-LOADER-1".encodeToByteArray().copyOf(136)
        assertEquals(MidiWriter.UNKNOWN, FirmwarePackage.inspect(testPackage(loader = unrelated)).smartFlash?.writer)
    }

    @Test fun startupHintRequiresVendorWriterAndCommunityApplication() {
        val plan = SmartFlash(MidiWriter.MVAVE, 0x93000)
        assertEquals(msg("smart_startup_refusal"), plan.refusal(FirmwareIdentity("FM-1", "918"), 4))
        assertNull(plan.refusal(FirmwareIdentity("FM-1", "8000014"), 4))
        assertNull(plan.refusal(FirmwareIdentity("ota-FM-1", "900"), 4))
    }

    private fun stopAfter(image: FirmwarePackage, version: String, requests: Int): Pair<AppText, Boolean> {
        val queue = ArrayDeque<ByteArray>()
        var started = false
        val link = object : MidiConnection {
            override val endpoint = Endpoint(1, "test")
            override fun send(bytes: ByteArray) {
                if (bytes.contentEquals(Protocol.identityQuery)) queue += identity("FM-1_$version")
                if (bytes.contentEquals(Protocol.upgrade)) {
                    started = true
                    repeat(requests) { queue += readRequest(it * 512L, 512) }
                }
            }
            override fun receive(timeoutMs: Long) = queue.removeFirstOrNull()
            override fun close() = Unit
        }
        var time = 0L
        val session = FlashSession({ _, _ -> error("Unexpected reconnect") }, { _, _ -> }, { time += it }, { time++ })
        val error = assertFailsWith<OperationFailed> { session.flash(image, link, FirmwareIdentity("FM-1", version)) }
        return error.text to started
    }

    @Test fun oversizedFeluccaStopsBeforeUpgradeButExactBoundaryRemainsUsable() {
        val bad = FirmwarePackage.inspect(testPackage(flashSize = 0x94000, loader = felucca))
        assertFalse(stopAfter(bad, "015", 0).second)
        val good = FirmwarePackage.inspect(testPackage(flashSize = 0x93000, loader = felucca))
        assertTrue(stopAfter(good, "015", 0).second)
        assertEquals(msg("flash_timeout"), stopAfter(good, "918", 2).first)
    }

    @Test fun diagnoseOnlyLikelyVerificationRefusals() {
        val image = FirmwarePackage.inspect(testPackage(loader = felucca))
        assertEquals(msg("smart_size_refusal"), stopAfter(image, "918", 2).first)
        assertEquals(msg("smart_loader_refusal"), stopAfter(image, "918", 3).first)
        assertEquals(msg("flash_timeout"), stopAfter(image, "918", 4).first)
        assertEquals(msg("flash_timeout"), stopAfter(image, "015", 3).first)
    }

    @Test fun openDoesNotArmUnverifiedStockOrCustomPackages() {
        for (target in listOf("FM-1_015", "FM-1_900", "FM-1_8000014")) {
            assertFalse(stopAfter(FirmwarePackage.inspect(testPackage(target)), "8000014", 0).second)
        }
    }
}
