package pl.ekim.fm1_flasher

import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.nio.file.Files

class FleetStoreTest {
    private fun fixture(block: (FleetStore, File) -> Unit) {
        val dir = Files.createTempDirectory("fleet-test").toFile()
        try { val file = File(dir, "fleet.json"); block(FleetStore(file), file) } finally { dir.deleteRecursively() }
    }
    private fun ready(store: FleetStore): FleetDevice {
        val endpoint = Endpoint(2, "usb/A", 9)
        store.attach(listOf(endpoint)); store.identify(endpoint, FirmwareIdentity("FM-1", "015"), null)
        val id = store.devices.single().id
        store.configure(id, alias = "Bass", chip = FlashChip.OLD)
        return store.devices.single()
    }
    @Test fun shrubVersionIsBoundToOneLiveIdentification() = fixture { store, file ->
        val device = ready(store)
        val port = device.endpoint!!
        val id = FirmwareIdentity("FM-1", "901")
        store.identify(port, id, null, shrubVersion = "2.92")
        assertEquals("2.92", store.devices.single().shrubVersion)
        assertNull(FleetStore(file).devices.single().shrubVersion)
        store.identify(port, id, null)
        assertNull(store.devices.single().shrubVersion)
        store.identify(port, id, null, shrubVersion = "2.92")
        store.rebind(device.id, port.copy(generation = 10), id)
        assertNull(store.devices.single().shrubVersion)
    }

    @Test fun oldChipUpdaterCannotQueueOnNewFlashAndDoesNotSurviveReboot() = fixture { store, file ->
        val device = ready(store)
        val port = device.endpoint!!
        val id = FirmwareIdentity("FM-1", "920")
        store.identify(port, id, null, oldChipUpdater = true)
        store.configure(device.id, chip = FlashChip.NEW)
        val entry = localEntry().copy(chip = "new")
        assertThrows(OperationFailed::class.java) { store.enqueue(device.id, entry) }
        assertFalse(FleetStore(file).devices.single().oldChipUpdater)
        store.rebind(device.id, port.copy(generation = 10), id)
        store.enqueue(device.id, entry)
        assertEquals(JobOutcome.QUEUED, store.jobs.single().outcome)
    }

    @Test fun liveDetectionOverridesManualChoiceAndExpiresOnReconnect() = fixture { store, file ->
        val device = ready(store)
        val port = device.endpoint!!
        val id = FirmwareIdentity("FM-1", "920")
        store.identify(port, id, null, oldChipUpdater = true, jedec = 0xB36014L)
        val detected = store.devices.single()
        assertTrue(detected.needsRomUpdate)
        assertEquals(FlashChip.NEW, detected.chip)
        assertThrows(IllegalStateException::class.java) { store.configure(device.id, chip = FlashChip.OLD) }
        assertNull(FleetStore(file).devices.single().detectedJedec)
        assertEquals(FlashChip.UNKNOWN, FleetStore(file).devices.single().chip)
        store.rebind(device.id, port.copy(generation = 10), id)
        assertNull(store.devices.single().detectedJedec)
        assertEquals(FlashChip.UNKNOWN, store.devices.single().chip)
    }

    @Test fun unknownLiveJedecCannotBeOverriddenOrQueuedAsAnUnprobedDevice() = fixture { store, _ ->
        val device = ready(store)
        store.identify(device.endpoint!!, device.identity!!, null, jedec = 0xEB6014L)
        val current = store.devices.single()
        assertEquals(FlashChip.UNKNOWN, current.chip)
        assertThrows(IllegalStateException::class.java) { store.configure(device.id, chip = FlashChip.OLD) }
        assertThrows(IllegalStateException::class.java) { store.enqueue(device.id, localEntry().copy(chip = "new")) }
    }

    @Test fun automaticRomRejectsMismatchedBoardAndIncompatibleOrUnknownHardware() {
        val fm = BoardReport(RomBoard.FM1, true, emptyList(), null, null)
        val old = RomSource(FlashOperation.FIRMWARE, "old", "hash", chips = setOf("old")) { error("no read") }
        val both = RomSource(FlashOperation.FIRMWARE, "both", "hash", chips = setOf("new")) { error("no read") }
        assertTrue(old.allowsAutomatic(fm, 0x856014L, FlashChip.UNKNOWN))
        assertFalse(old.allowsAutomatic(fm, 0xB36014L, FlashChip.UNKNOWN))
        assertTrue(both.allowsAutomatic(fm, 0xB36014L, FlashChip.UNKNOWN))
        assertFalse(both.allowsAutomatic(fm, 0xB36014L, FlashChip.OLD))
        assertTrue(both.allowsAutomatic(fm, 0xB36014L, FlashChip.NEW))
        assertFalse(both.allowsAutomatic(fm, 0x1234L, FlashChip.UNKNOWN))
        assertFalse(both.allowsAutomatic(fm.copy(certain = false), 0xB36014L, FlashChip.UNKNOWN))
        assertFalse(both.allowsAutomatic(fm.copy(board = RomBoard.SMK37), 0xB36014L, FlashChip.UNKNOWN))
    }

    @Test fun romPreviewUsesOnlyTheConnectedInstrumentAndCurrentDownload() {
        val endpoint = Endpoint(2, "usb/A", 9)
        val device = FleetDevice("d", "FM", endpoint = endpoint, identity = FirmwareIdentity("FM-1", "920"),
            chip = FlashChip.NEW, oldChipUpdater = true)
        val entry = localEntry().copy(chip = "new")
        val port = AppPort("2:usb/A:9", "FM")
        val state = AppSnapshot(busy = false, experimental = true, usbRecovery = true, fleet = listOf(device),
            ports = listOf(port), target = port, identity = device.identity, downloads = listOf(LocalPackage(entry, 1, 2000)))
        val request = state.romFirmwarePreview(device, entry)!!
        assertEquals(AppActionKind.TOOLS_PREPARE, request.kind)
        assertEquals(FlashOperation.FIRMWARE.name, request.value)
        assertEquals(FlashChip.NEW, request.autoFirmwareChip)
        assertEquals(port.id, request.romPort)
        assertEquals(entry.sha256, request.confirmedHash)
        assertEquals(entry.key, request.id)
        assertNull(state.copy(experimental = false).romFirmwarePreview(device, entry))
        assertNull(state.copy(ports = emptyList()).romFirmwarePreview(device, entry))
        assertNull(state.copy(target = port.copy(id = "2:usb/A:10")).romFirmwarePreview(device, entry))
        assertNull(state.romFirmwarePreview(device, entry.copy(sha256 = "f".repeat(64))))
        val old = entry.copy(chip = "old")
        assertNull(state.copy(downloads = listOf(LocalPackage(old, 1, 2000))).romFirmwarePreview(device, old))
    }

    @Test fun rememberedEliteKeepsItsModelWhenLastFirmwareReplyIsAmbiguous() = fixture { store, file ->
        val endpoint = Endpoint(2, "usb/A", 9)
        store.attach(listOf(endpoint))
        store.identify(endpoint, FirmwareIdentity("SMK-37 Elite", "016"), null)
        val id = store.devices.single().id
        store.configure(id, color = 1)
        store.identify(endpoint, FirmwareIdentity("ota-FM-1", "015"), null)
        store.attach(emptyList())

        val remembered = FleetStore(file).devices.single()
        assertEquals(InstrumentModel.SMK37_ELITE, remembered.model)
        assertNull(remembered.endpoint)
        assertNull(remembered.identity?.instrumentModel)
    }

    @Test fun pairingRejectsDifferentModelsAndMigratesLegacyIdentity() = fixture { store, file ->
        val old = ready(store)
        store.attach(emptyList())
        val json = org.json.JSONObject(file.readText())
        json.getJSONArray("devices").getJSONObject(0).remove("model")
        file.writeText(json.toString())
        val restored = FleetStore(file)
        assertEquals(InstrumentModel.FM1, restored.devices.single().model)
        val endpoint = Endpoint(3, "usb/B", 10)
        restored.attach(listOf(endpoint))
        restored.identify(endpoint, FirmwareIdentity("SMK-37 Pro", "016"), null)
        val live = restored.devices.single { it.endpoint == endpoint }
        assertThrows(IllegalStateException::class.java) { restored.pair(old.id, live.id) }
        assertEquals(2, restored.devices.size)
    }

    @Test fun forceApprovalIsPerJobAndSurvivesPersistenceWithoutGrantingCompatibility() = fixture { store, file ->
        val device = ready(store)
        val unknown = localEntry().copy(chip = "unknown")
        assertThrows(IllegalStateException::class.java) { store.enqueue(device.id, unknown) }
        store.enqueue(device.id, unknown, forceUnknown = true)
        val job = store.jobs.single()
        assertTrue(job.forceUnknown)
        assertEquals(unknown.sha256, job.hash)
        assertTrue(FleetStore(file).jobs.single().forceUnknown)
        assertFalse(device.chip.allows(unknown))
        store.cancel(job.id)
        assertThrows(IllegalStateException::class.java) { store.enqueue(device.id, unknown) }
    }
    @Test fun forcingOnlyBypassesUnknownCompatibility() = fixture { _, _ ->
        val entry = localEntry()
        for (chip in FlashChip.entries) {
            assertFalse(chip.allows(entry.copy(chip = "unknown"), false))
            assertTrue(chip.allows(entry.copy(chip = "unknown"), true))
            assertFalse(chip.allows(entry.copy(chip = "unsupported"), true))
        }
        assertTrue(FlashChip.UNKNOWN.allows(entry.copy(chip = "old"), true))
        assertFalse(FlashChip.UNKNOWN.allows(entry.copy(chip = "old"), false))
        assertFalse(FlashChip.NEW.allows(entry.copy(chip = "old"), true))
        assertTrue(FlashChip.UNKNOWN.allows(entry.copy(chip = "new"), false))
    }
    @Test fun processDeathKeepsHistoryButNeverRestoresPhysicalAttachment() = fixture { store, file ->
        val device = ready(store); store.enqueue(device.id, localEntry())
        val job = store.jobs.single(); store.result(job.id, JobOutcome.RUNNING, "flash_stage_write", 47)
        val restored = FleetStore(file)
        assertEquals("Bass", restored.devices.single().alias)
        assertNull(restored.devices.single().endpoint)
        assertEquals(JobOutcome.UNCONFIRMED, restored.jobs.single().outcome)
        assertEquals("fleet_interrupted", restored.jobs.single().phase)
        assertFalse(FleetPolicy.ready(job, restored.devices.single()))
        restored.attach(listOf(job.endpoint))
        assertEquals(2, restored.devices.size)
        assertNotEquals(device.id, restored.devices.single { it.endpoint != null }.id)
    }
    @Test fun queuedTargetAndPackageAreFrozenAndProtected() = fixture { store, _ ->
        val device = ready(store); val entry = localEntry(); store.enqueue(device.id, entry)
        val job = store.jobs.single()
        assertEquals(entry.sha256, job.hash); assertEquals(device.endpoint, job.endpoint)
        assertTrue(FleetPolicy.pinned(store.jobs, entry.key))
        assertThrows(IllegalStateException::class.java) { store.enqueue(device.id, entry) }
        assertThrows(IllegalStateException::class.java) { store.configure(device.id, alias = "Other") }
        assertThrows(IllegalStateException::class.java) { store.configure(device.id, chip = FlashChip.NEW) }
        val token = FleetPolicy.token(store.jobs)
        store.cancel(job.id)
        assertNotEquals(token, FleetPolicy.token(store.jobs))
        assertFalse(FleetPolicy.pinned(store.jobs, entry.key))
    }
    @Test fun reusedAddressAndMidiIdRequireNewRecord() = fixture { store, _ ->
        val device = ready(store)
        store.attach(emptyList()); store.attach(listOf(device.endpoint!!.copy(generation = 10)))
        assertNull(store.devices.single { it.id == device.id }.endpoint)
        assertNull(store.devices.single { it.endpoint != null }.identity)
        assertEquals(FlashChip.UNKNOWN, store.devices.single { it.endpoint != null }.chip)
    }
    @Test fun explicitPairingPreservesNameButDropsOldChipEvidence() = fixture { store, _ ->
        val old = ready(store); store.attach(emptyList())
        val next = Endpoint(3, "usb/B", 10); store.attach(listOf(next)); store.identify(next, FirmwareIdentity("FM-1", "016"), null)
        store.pair(old.id, store.devices.single { it.endpoint == next }.id)
        assertEquals(1, store.devices.size); assertEquals("Bass", store.devices.single().alias)
        assertEquals(FlashChip.UNKNOWN, store.devices.single().chip)
        assertEquals(next, store.devices.single().endpoint)
    }
    @Test fun deniedOrUnidentifiedDeviceCannotBeQueued() = fixture { store, _ ->
        store.attach(listOf(Endpoint(1, "usb")))
        assertThrows(IllegalStateException::class.java) { store.enqueue(store.devices.single().id, localEntry()) }
        assertTrue(store.jobs.isEmpty())
    }
    @Test fun readOnlyPlanDoesNotChangeWithUiPackageSelection() = fixture { store, _ ->
        val device = ready(store); store.enqueue(device.id, localEntry())
        val job = store.jobs.single()
        assertTrue(FleetPolicy.ready(job, device))
        assertFalse(FleetPolicy.ready(job, device.copy(endpoint = device.endpoint!!.copy(generation = 10))))
        assertFalse(FleetPolicy.ready(job, device.copy(identity = FirmwareIdentity("FM-1", "016"))))
        assertFalse(FleetPolicy.ready(job, device.copy(chip = FlashChip.NEW)))
    }
    @Test fun brokenJournalBlocksInsteadOfOverwritingEvidence() = fixture { _, file ->
        file.writeText("broken")
        val restored = FleetStore(file)
        assertTrue(restored.loadFailed)
        restored.attach(listOf(Endpoint(1, "usb")))
        assertTrue(restored.devices.isEmpty())
        assertEquals("broken", file.readText())
    }
    @Test fun failedAtomicWriteRollsBackInMemoryPlan() = fixture { store, file ->
        val device = ready(store)
        // A directory at the atomic temporary-file path simulates a persistent write failure.
        File(file.parentFile, file.name + ".tmp").mkdir()
        assertThrows(Exception::class.java) { store.enqueue(device.id, localEntry()) }
        assertTrue(store.jobs.isEmpty())
    }
    @Test fun everyPackageIsCheckedBeforeFirstWriteAndFailureStopsPlan() = fixture { store, _ ->
        val device = ready(store); store.enqueue(device.id, localEntry())
        val first = store.jobs.single(); val second = first.copy(id = "second", deviceId = "second-device")
        val events = mutableListOf<String>()
        assertThrows(IllegalStateException::class.java) {
            FleetPolicy.runPlan(listOf(first, second), { false }, { events += "check-${it.id}"; if (it.id == second.id) error("Bad hash") }, { events += "write-${it.id}" })
        }
        assertEquals(listOf("check-${first.id}", "check-second"), events)
        events.clear()
        assertThrows(IllegalStateException::class.java) {
            FleetPolicy.runPlan(listOf(first, second), { false }, {}, { events += it.id; error("Lost hub") })
        }
        assertEquals(listOf(first.id), events)
    }
    @Test fun stopFinishesCurrentJobAndKeepsRemainingJobsQueued() = fixture { store, _ ->
        val device = ready(store); store.enqueue(device.id, localEntry())
        val first = store.jobs.single(); val second = first.copy(id = "second", deviceId = "second-device")
        var stop = false; val ran = mutableListOf<String>()
        FleetPolicy.runPlan(listOf(first, second), { stop }, {}, { ran += it.id; stop = true; ran += "finished" })
        assertEquals(listOf(first.id, "finished"), ran)
        assertEquals(JobOutcome.QUEUED, second.outcome)
    }
    @Test fun repeatedUnnamedConnectionsDoNotAccumulateSavedDevices() = fixture { store, _ ->
        repeat(7) { n ->
            val endpoint = Endpoint(n, "usb/$n", n.toLong())
            store.attach(listOf(endpoint))
            store.identify(endpoint, FirmwareIdentity("FM-1", "015"), null)
            assertEquals(1, store.devices.size)
            assertEquals("FM-1 1", store.devices.single().alias)
            store.attach(emptyList())
        }
        assertTrue(store.devices.isEmpty())
    }
    @Test fun unnamedQueuedDeviceIsRetainedAndNeverAutomaticallyPaired() = fixture { store, _ ->
        val endpoint = Endpoint(1, "usb/1", 1)
        store.attach(listOf(endpoint)); store.identify(endpoint, FirmwareIdentity("FM-1", "015"), null)
        val old = store.devices.single()
        store.enqueue(old.id, localEntry())
        store.attach(listOf(Endpoint(2, "usb/2", 2)))
        assertEquals(2, store.devices.size)
        assertNull(store.devices.single { it.id == old.id }.endpoint)
        assertFalse(FleetPolicy.ready(store.jobs.single(), store.devices.single { it.id == old.id }))
    }
    @Test fun duplicateSerialNeverMergesTwoPhysicalAttachments() = fixture { store, _ ->
        val first = Endpoint(1, "usb/1", 1); val second = Endpoint(2, "usb/2", 2)
        store.attach(listOf(first, second))
        listOf(first, second).forEach { store.identify(it, FirmwareIdentity("FM-1", "015"), "DUPLICATE") }
        assertEquals(2, store.devices.map { it.id }.toSet().size)
        store.attach(emptyList()); store.attach(listOf(Endpoint(3, "usb/3", 3)))
        store.identify(Endpoint(3, "usb/3", 3), FirmwareIdentity("FM-1", "015"), "DUPLICATE")
        assertEquals(1, store.devices.size)
    }
    @Test fun twoMidiEndpointsOnSameUsbDeviceCannotBecomeTwoJobs() = fixture { store, _ ->
        val first = Endpoint(1, "usb/shared", 1); val second = Endpoint(2, "usb/shared", 2)
        store.attach(listOf(first, second)); store.identify(first, FirmwareIdentity("FM-1", "015"), null)
        val id = store.devices.single { it.endpoint == first }.id
        store.configure(id, chip = FlashChip.OLD)
        assertThrows(IllegalStateException::class.java) { store.enqueue(id, localEntry()) }
        assertTrue(store.jobs.isEmpty())
    }
    @Test fun colorRemembersDefaultNameAndSurvivesRestartAndPairing() = fixture { store, file ->
        val endpoint = Endpoint(1, "usb/1", 1)
        store.attach(listOf(endpoint))
        val id = store.devices.single().id
        store.configure(id, color = 4)
        store.attach(emptyList())
        val restored = FleetStore(file)
        restored.attach(emptyList())
        assertEquals(4, restored.devices.single().color)
        assertTrue(restored.devices.single().remembered)
        val next = Endpoint(2, "usb/2", 2)
        restored.attach(listOf(next))
        restored.identify(next, FirmwareIdentity("FM-1", "015"), null)
        restored.pair(id, restored.devices.single { it.endpoint != null }.id)
        assertEquals(id, restored.devices.single().id)
        assertEquals(4, restored.devices.single().color)
        restored.attach(emptyList())
        assertEquals(id, restored.devices.single().id)
    }
    @Test fun jobFreezesColorAndBlocksChangesUntilFinished() = fixture { store, file ->
        val device = ready(store)
        store.configure(device.id, color = 3)
        store.enqueue(device.id, localEntry())
        val job = store.jobs.single()
        assertThrows(IllegalStateException::class.java) { store.configure(device.id, color = 1) }
        store.result(job.id, JobOutcome.RUNNING, "flash_stage_write", 30)
        assertThrows(IllegalStateException::class.java) { store.configure(device.id, color = 1) }
        store.result(job.id, JobOutcome.CONFIRMED, "fleet_confirmed")
        store.configure(device.id, color = 1)
        val restored = FleetStore(file)
        assertEquals(1, restored.devices.single().color)
        assertEquals(3, restored.jobs.single().color)
    }
    @Test fun legacyAndInvalidColorsLoadWithoutDiscardingFleet() = fixture { store, file ->
        val device = ready(store)
        store.configure(device.id, color = 5)
        store.enqueue(device.id, localEntry())
        val root = org.json.JSONObject(file.readText())
        root.getJSONArray("jobs").getJSONObject(0).remove("color")
        root.getJSONArray("devices").getJSONObject(0).remove("remembered")
        file.writeText(root.toString())
        assertEquals(5, FleetStore(file).jobs.single().color)
        root.getJSONArray("devices").getJSONObject(0).put("color", -1)
        root.getJSONArray("jobs").getJSONObject(0).put("color", Int.MAX_VALUE)
        file.writeText(root.toString())
        val restored = FleetStore(file)
        assertFalse(restored.loadFailed)
        assertEquals(0, restored.devices.single().color)
        assertEquals(0, restored.jobs.single().color)
    }
    @Test fun invalidOrFailedColorWriteKeepsCommittedState() = fixture { store, file ->
        val device = ready(store)
        assertThrows(IllegalArgumentException::class.java) { store.configure(device.id, color = -1) }
        assertThrows(IllegalArgumentException::class.java) { store.configure(device.id, color = 6) }
        val before = file.readText()
        val failing = FleetStore(file) { _, _ -> throw java.io.IOException("disk full") }
        val original = failing.devices
        assertThrows(java.io.IOException::class.java) { failing.configure(device.id, color = 2) }
        assertEquals(original, failing.devices)
        assertEquals(before, file.readText())
    }

}
