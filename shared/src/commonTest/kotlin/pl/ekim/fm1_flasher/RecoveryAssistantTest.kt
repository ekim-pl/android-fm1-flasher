package pl.ekim.fm1_flasher

import kotlin.test.*

class RecoveryAssistantTest {
    private val custom = CatalogEntry("target", "Target", "", "", "1", "", null, null, "a".repeat(64),
        "FM-1_918", "new", false)
    private val v15 = custom.copy(id = "15", product = "FM-1_015", sha256 = StockFirmware.V15_PACKAGE, chip = "old")
    private val v16 = custom.copy(id = "16", product = "FM-1_016",
        sha256 = "d017fb65e70aca97ee29d944470c3515a74581df5c0576bf70de917c7b2b61d5")
    private val open = FleetDevice("d", "FM", endpoint = Endpoint(1, "usb", 3),
        identity = FirmwareIdentity("FM-1", "8000014"), chip = FlashChip.OLD)
    private val saved = listOf(custom, v16, v15)

    @Test fun openUsesPinnedCompatibleStockBeforeCustom() {
        val route = RecoveryAssistant.plan(open, custom, saved)
        assertEquals(v15, route.first)
        assertEquals(custom, route.next)
        assertFails { route.approve(open.copy(chip = FlashChip.NEW)) }
        assertEquals(v16, RecoveryAssistant.plan(open.copy(chip = FlashChip.NEW), custom, saved).first)
        assertNull(RecoveryAssistant.plan(open.copy(chip = FlashChip.NEW), custom, listOf(custom, v15)).first)
        assertNull(RecoveryAssistant.plan(open, custom, listOf(custom, v15.copy(sha256 = custom.sha256))).first)
        assertNull(RecoveryAssistant.plan(open, custom, listOf(v15)).first)
        assertNull(RecoveryAssistant.plan(open.copy(chip = FlashChip.UNKNOWN), custom, saved).first)
        assertNull(RecoveryAssistant.plan(open, v16, saved).next)
    }

    @Test fun onlyExactTaggedPackageCanFinishOpen() {
        val device = open.copy(identity = FirmwareIdentity("ota-FM1C", "d017fb65e70aca97"))
        assertNull(RecoveryAssistant.plan(device, custom, saved).first)
        assertEquals(v16, RecoveryAssistant.plan(device, v16, saved).first)
        val fake = v16.copy(sha256 = v16.sha256.take(16) + "0".repeat(48))
        assertNull(RecoveryAssistant.plan(device, fake, listOf(fake)).first)
        assertNotNull(InstallPolicy.block(device.identity, v16, device.chip, null))
        assertNull(InstallPolicy.block(device.identity, v16, device.chip, null, recovery = true))
        assertNotNull(InstallPolicy.block(device.identity, custom, device.chip, null, recovery = true))
        assertTrue(RecoveryAssistant.plan(open.copy(identity = FirmwareIdentity("ota-FM-1", "015")), v15, saved).rom)
        assertNull(RecoveryAssistant.plan(open.copy(identity = FirmwareIdentity("SMK-37 Pro", "016")), v15, saved).first)
    }

    @Test fun incompatibleRunningUpdaterRoutesToRomBeforeTheFirstAttempt() {
        val j6 = open.copy(identity = FirmwareIdentity("FM-1", "920"), chip = FlashChip.NEW, oldChipUpdater = true)
        val advice = RecoveryAssistant.plan(j6, custom, saved)
        assertTrue(advice.rom)
        assertNull(advice.first)
        assertEquals(custom, RecoveryAssistant.plan(j6.copy(chip = FlashChip.OLD), custom, saved).first)
        assertEquals(custom, RecoveryAssistant.plan(j6.copy(oldChipUpdater = false), custom, saved).first)
    }

    @Test fun automaticRouteNeverGuessesAnUnknownChip() {
        val j6 = open.copy(identity = FirmwareIdentity("FM-1", "920"), chip = FlashChip.UNKNOWN, oldChipUpdater = true)
        val ordinary = j6.copy(oldChipUpdater = false)
        val imported = custom.copy(chip = "unknown")
        for (file in listOf(custom, v15, imported)) {
            val advice = RecoveryAssistant.plan(j6, file, listOf(file))
            assertTrue(advice.rom)
            assertNull(advice.first)
        }
        assertTrue(RecoveryAssistant.plan(ordinary, v15, saved).rom)
        assertFalse(RecoveryAssistant.plan(ordinary, custom, saved).rom)
        assertFalse(RecoveryAssistant.plan(j6.copy(chip = FlashChip.NEW), v15, saved).rom)
        assertFalse(RecoveryAssistant.plan(j6.copy(chip = FlashChip.OLD), custom, saved).rom)
        assertFalse(RecoveryAssistant.plan(j6.copy(identity = FirmwareIdentity("ota-FM-1", "900")), v15, saved).rom)
    }

    @Test fun silentUpgradeSuggestsRomOnlyForTheFailedConnectionAndPackage() {
        val app = open.copy(identity = FirmwareIdentity("FM-1", "920"), chip = FlashChip.UNKNOWN)
        val job = FlashJob("j", "d", "FM", app.endpoint!!, custom.key, custom.sha256, "CF", "8.1",
            app.identity!!, app.chip, JobOutcome.UNCONFIRMED, "smart_no_requests")
        val advice = RecoveryAssistant.plan(app, custom, saved, job)
        assertTrue(advice.rom)
        assertNull(advice.first)
        assertFalse(RecoveryAssistant.plan(app, v16, saved, job).rom)
        assertFalse(RecoveryAssistant.plan(app.copy(endpoint = job.endpoint.copy(generation = 4)), custom, saved, job).rom)
        assertFalse(RecoveryAssistant.plan(app, custom, saved, job.copy(outcome = JobOutcome.CONFIRMED)).rom)
    }

    @Test fun loaderContentsSelectRomForRestrictedUpdatersOnly() {
        val blues = open.copy(identity = FirmwareIdentity("FM-1", "615024"))
        val writer = SmartFlash(MidiWriter.UNKNOWN, 0x93000)
        val file = custom.copy(product = "FM-1_901", name = "renamed.fwsc")
        for (chip in FlashChip.entries) for (claim in listOf("new", "unknown")) {
            val target = file.copy(chip = claim)
            val plan = RecoveryAssistant.plan(blues.copy(chip = chip), target, listOf(target), midi = writer)
            assertTrue(plan.rom)
            assertEquals("smart_loader_rom", plan.hint)
            assertNull(plan.first)
        }
        for (kind in listOf(MidiWriter.FELUCCA, MidiWriter.MVAVE)) {
            assertEquals(file, RecoveryAssistant.plan(blues, file, listOf(file), midi = writer.copy(writer = kind)).first)
        }
        val shared = blues.copy(identity = FirmwareIdentity("FM-1", "920"))
        assertFalse(RecoveryAssistant.plan(shared, file, listOf(file), midi = writer).rom)
        assertTrue(RecoveryAssistant.plan(shared.copy(oldChipUpdater = true), file, listOf(file), midi = writer).rom)
        assertFalse(RecoveryAssistant.plan(blues.copy(chip = FlashChip.NEW), v15, saved, midi = writer).rom)
        assertFalse(RecoveryAssistant.plan(blues.copy(identity = FirmwareIdentity("ota-FM-1", "900")), file, listOf(file), midi = writer).rom)
        assertFalse(RecoveryAssistant.plan(blues, file, saved, midi = writer).rom)
    }

    @Test fun confirmedLoaderRefusalAlsoRoutesWithMissingChipOrImportedPackage() {
        val device = open.copy(identity = FirmwareIdentity("FM-1", "930"), chip = FlashChip.UNKNOWN)
        val job = FlashJob("j", device.id, "FM", device.endpoint!!, custom.key, custom.sha256, "CF", "8",
            device.identity!!, device.chip, JobOutcome.UNCONFIRMED, "smart_loader_refusal")
        assertTrue(RecoveryAssistant.plan(device, custom, saved, job).rom)
        assertFalse(RecoveryAssistant.plan(device, custom, saved, job.copy(hash = v16.sha256)).rom)
        val imported = custom.copy(chip = "unknown")
        assertTrue(RecoveryAssistant.plan(device.copy(chip = FlashChip.NEW), imported, listOf(imported),
            job.copy(chip = FlashChip.NEW)).rom)
    }

    @Test fun mbootAndRecentRefusalsHaveDifferentRoutes() {
        val app = open.copy(identity = FirmwareIdentity("FM-1", "918"))
        val job = FlashJob("j", "d", "FM", app.endpoint!!, v16.key, v16.sha256, "V16", "16",
            app.identity!!, app.chip, JobOutcome.UNCONFIRMED, "smart_size_refusal")
        assertEquals(v15, RecoveryAssistant.plan(app, v16, saved, job).first)
        assertEquals(v16, RecoveryAssistant.plan(app, v16, saved, job.copy(hash = custom.sha256)).first)
        assertEquals(v16, RecoveryAssistant.plan(app, v16, saved, job.copy(outcome = JobOutcome.CONFIRMED)).first)
        val loader = app.copy(identity = FirmwareIdentity("ota-FM-1", "900"))
        assertEquals(v16, RecoveryAssistant.plan(loader, v16, saved, job).first)
        assertNull(RecoveryAssistant.plan(loader, v16, saved, job).next)
        assertTrue(RecoveryAssistant.plan(app, v16, saved, job.copy(phase = "smart_startup_refusal")).rom)
    }

    @Test fun recoveryNeverSharesAQueueOrReusesAnotherUnitsRefusal() {
        val app = open.copy(identity = FirmwareIdentity("FM-1", "918"))
        val job = FlashJob("j", "d", "FM", app.endpoint!!, v16.key, v16.sha256, "V16", "16",
            app.identity!!, app.chip, phase = "smart_loader_refusal")
        val request = RecoveryAssistant.plan(app, v16, saved).approve(app)
        assertFails { FleetPolicy.checkRecoveryQueue(listOf(job), request) }
        assertFails { FleetPolicy.checkRecoveryQueue(listOf(job.copy(recovery = request)), null) }
        FleetPolicy.checkRecoveryQueue(listOf(job.copy(outcome = JobOutcome.CANCELLED)), request)
        val failed = job.copy(outcome = JobOutcome.UNCONFIRMED)
        assertTrue(RecoveryAssistant.plan(app, v16, saved, failed).rom)
        assertFalse(RecoveryAssistant.plan(app.copy(endpoint = Endpoint(1, "usb", 4)), v16, saved, failed).rom)
        assertNull(RecoveryAssistant.suggested(app.copy(endpoint = Endpoint(1, "usb", 4)), saved, failed))
    }

    @Test fun approvalIsBoundToDeviceEndpointChipAndExactFiles() {
        val request = RecoveryAssistant.plan(open, custom, saved).approve(open)
        request.checkTarget(open, v15)
        assertFails { request.checkTarget(open.copy(chip = FlashChip.NEW), v15) }
        assertFails { request.checkTarget(open.copy(endpoint = Endpoint(1,"usb",4)), v15) }
        assertFails { request.checkTarget(open.copy(identity = FirmwareIdentity("FM-1","015")), v15) }
        assertFails { request.checkTarget(open, v15.copy(sha256 = custom.sha256)) }
        val step = FlashJob("j", "d", "FM", open.endpoint!!, v15.key, v15.sha256, "V15", "15",
            open.identity!!, open.chip, recovery = request)
        assertTrue(FleetPolicy.pinned(listOf(step), custom.key))
        assertFalse(FleetPolicy.pinned(listOf(step.copy(outcome = JobOutcome.CANCELLED)), custom.key))
        val returned = open.copy(identity = FirmwareIdentity("FM-1", "015"), endpoint = Endpoint(2, "usb2"))
        assertNull(RecoveryAssistant.followUp(returned, step, saved))
        val done = step.copy(outcome = JobOutcome.CONFIRMED)
        assertEquals(custom, RecoveryAssistant.followUp(returned, done, saved))
        assertNull(RecoveryAssistant.followUp(open, done, saved))
        assertNull(RecoveryAssistant.followUp(returned, done.copy(packageKey = v16.key), saved))
        assertNull(RecoveryAssistant.followUp(returned.copy(chip = FlashChip.NEW), done, saved))
        assertEquals(custom, RecoveryAssistant.followUp(returned.copy(chip = FlashChip.UNKNOWN), done, saved))
        assertNull(RecoveryAssistant.followUp(returned, done, listOf(custom.copy(sha256 = "f".repeat(64)))))
    }
}
