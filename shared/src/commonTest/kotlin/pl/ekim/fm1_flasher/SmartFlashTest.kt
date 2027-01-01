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

    @Test fun restrictedUpdaterChecksTheEmbeddedLoaderBeforeSendingUpgrade() {
        val shrub = FirmwarePackage.inspect(testPackage("FM-1_901", flashSize = 0x93000))
        val compatible = FirmwarePackage.inspect(testPackage("FM-1_901", flashSize = 0x93000, loader = felucca))
        for (version in listOf("615024", "386020000")) {
            assertEquals(msg("smart_loader_rom") to false, stopAfter(shrub, version, 3))
            assertTrue(stopAfter(compatible, version, 3).second)
        }
        // Neither the target product number nor a shared community ID proves the updater type.
        for (version in listOf("015", "016", "920", "930")) assertTrue(stopAfter(shrub, version, 3).second)
    }

    @Test fun oversizedFeluccaStopsBeforeUpgradeButExactBoundaryRemainsUsable() {
        val bad = FirmwarePackage.inspect(testPackage(flashSize = 0x94000, loader = felucca))
        assertFalse(stopAfter(bad, "015", 0).second)
        val good = FirmwarePackage.inspect(testPackage(flashSize = 0x93000, loader = felucca))
        assertTrue(stopAfter(good, "015", 0).second)
        assertEquals(msg("flash_timeout"), stopAfter(good, "918", 2).first)
    }

    @Test fun shared920IdentityAloneDoesNotImplyTheJ6Updater() {
        val captured = Protocol.hex("F0 7D 46 4C 01 43 68 6F 72 61 6C 52 6F 6F 74 20 30 2E 32 33 2D 6A 36 00 00 00 00 00 00 00 00 42 01 03 43 01 02 F7")
        fun probe(version: String, reply: ByteArray?): Boolean {
            val link = object : MidiConnection {
                override val endpoint = Endpoint(1, "test")
                var response: ByteArray? = null
                override fun send(bytes: ByteArray) {
                    assertContentEquals(Protocol.hex("F0 7D 46 4C 01 F7"), bytes)
                    response = reply
                }
                override fun receive(timeoutMs: Long) = response.also { response = null }
                override fun close() = Unit
            }
            return SmartFlash.oldChipUpdater(FirmwareIdentity("FM-1", version), link)
        }
        assertTrue(probe("920", captured))
        assertTrue(probe("386020000", null))
        assertFalse(probe("920", null))
        assertFalse(probe("920", captured.copyOf().apply { this[19] = '4'.code.toByte() }))
        assertFalse(probe("920", captured.copyOf(24)))
        assertFalse(probe("930", captured))
    }

    @Test fun runningCommunityFirmwareCanAnswerIdentityButIgnoreUpgrade() {
        val image = FirmwarePackage.inspect(testPackage("FM-1_615024", loader = felucca))
        for (version in listOf("920", "386020000")) {
            assertEquals(msg("smart_no_requests") to true, stopAfter(image, version, 0))
            assertEquals(msg("flash_timeout"), stopAfter(image, version, 1).first)
        }
        assertEquals(msg("flash_timeout"), stopAfter(image, "016", 0).first)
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
