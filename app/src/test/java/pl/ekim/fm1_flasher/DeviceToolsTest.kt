package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.ZipInputStream

internal class DeviceToolsTest {
    @Test fun romPreviewPreservesLongProductVersions() {
        for (product in listOf("FM-1_9539", "FM-1_49012600", "FM-1_946391", "FM-1_016")) {
            val current = image()
            val block = product.encodeToByteArray().copyOf(32)
            FlashLayout.cipher(block, info.chipKey xor 128).copyInto(current, 0x4200)
            assertEquals(product, RomBoard.detect(current, info.chipKey, info.flashId).firmware)
        }
    }

    @Test fun firmwareLabelsPersistAndStayWithinOneExportFilename() {
        val root = java.nio.file.Files.createTempDirectory("labels").toFile()
        try {
            val current = image()
            val block = "FM-1_901\u0000SHRUB\u0000SHRUB V2.55".encodeToByteArray().copyOf(32)
            FlashLayout.cipher(block, info.chipKey xor 128).copyInto(current, 0x4200)
            val backup = RecoveryStore(root).save(current, info.flashId, info.chipKey, info)
            assertEquals(backup, RecoveryStore(root).list().single())
            assertEquals("fm1-backup-SHRUB-V2.55-${backup.id}", backup.exportStem)
            assertEquals("fm1-backup-test-${backup.id}", backup.copy(firmwareLabel = "../test:/").exportStem)
        } finally { root.deleteRecursively() }
    }

    @Test fun requireNewStableUsbEndpointAndSeparateMidiReturn() {
        val port = Endpoint(1, "/usb", 3)
        val other = port.copy(generation = 4)
        val transition = RomTransition()
        assertFalse(transition.observe(true, listOf(port)))
        assertFalse(transition.observe(false, listOf(port)))
        assertTrue(transition.observe(false, listOf(port)))
        for (next in listOf(emptyList(), listOf(other), listOf(port, other))) {
            assertThrows(IllegalStateException::class.java) { transition.observe(false, next) }
        }
        val old = setOf(port)
        val fresh = listOf(port, other)
        assertNull(RomTransition.returned(old, fresh, emptyList()))
        assertNull(RomTransition.returned(old, fresh, fresh + other.copy(id = 3)))
        assertNull(RomTransition.returned(old, listOf(port), listOf(port)))
        assertEquals(other, RomTransition.returned(old, fresh, fresh))
    }

    @Test fun sameProductDifferentBytesAreSeparatePlans() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val base = image()
            fun prepare(value: Byte): RomSource {
                val flash = base.copyOf(0x5000).also { it[0x4abc] = value }
                val entry = LocalLibrary(dir).importFirmware(testPackage(flash = flash), null, rom = true).entry
                return RomSource.firmware(FlashOperation.FIRMWARE, entry, LocalLibrary(dir)) { null }
            }
            val one = prepare(1)
            val two = prepare(2)
            assertEquals(one.label, two.label)
            assertNotEquals(one.hash, two.hash)
            val installed = one.plan(base, info).targetImage()
            assertTrue(one.plan(installed, info).changedSectors.isEmpty())
            assertEquals(listOf(0x4000), two.plan(installed, info).changedSectors)
        } finally { dir.deleteRecursively() }
    }

    @Test fun noOtaDamagedAppConflictingCatalogAndChangedSource() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val raw = testPackage(flash = image().copyOf(0x5000), ota = false)
            val claims = listOf(localEntry(raw).copy(chip = "new"), localEntry(raw).copy(id = "other", chip = "old"))
            val catalog = Catalog(claims, "", 0, false)
            val saved = LocalLibrary(dir).importFirmware(raw, catalog, rom = true).entry
            val library = LocalLibrary(dir)
            val source = RomSource.firmware(FlashOperation.FIRMWARE, saved, library) { catalog }
            assertTrue(source.declarations.size >= 2)
            assertTrue(source.conflicting(info.flashId))
            assertThrows(InvalidInput::class.java) { library.load(saved.key, null) }
            val damaged = plan().targetImage().apply { fill(-1, 0x4000, 0x5000) }
            val device = info.copy(flashId = 0xB36014)
            val planned = source.plan(damaged, device)
            assertEquals(listOf(0x4000), planned.changedSectors)
            assertArrayEquals(damaged.copyOf(0x4000), planned.targetImage().copyOf(0x4000))
            assertThrows(IllegalArgumentException::class.java) { source.plan(damaged, device.copy(chipKey = 1)) }
            File(dir, "packages/${saved.sha256}.fwsc").writeBytes(raw.also { it[1200]++ })
            assertThrows(InvalidInput::class.java) { source.checkedBytes() }
        } finally { dir.deleteRecursively() }
    }

    @Test fun resourceBoundsCrcAndOverlap() {
        val sector = ByteArray(4096) { 5 }
        fun candidate(at: Long, bytes: ByteArray = sector) = testPackage(flash = image().copyOf(0x5000),
            resources = listOf(at to bytes, 0xEA000L to sector))
        fun plan(raw: ByteArray) = FlashWritePlan.create(FlashOperation.FIRMWARE, image(), info, raw, FirmwarePackage.sha256(raw))
        for ((at, reason) in listOf(0L to ResourceState.NO_ADDRESS, 0xFFFFFFFFL to ResourceState.CAPACITY,
                1L to ResourceState.BOOT, 0x4000L to ResourceState.FIRMWARE, 0xEA001L to ResourceState.ALIGNMENT,
                0x5000L to ResourceState.REGION)) {
            val plan = plan(candidate(at))
            assertEquals(reason, plan.resources.first().state)
            assertEquals(listOf(0xEA000), plan.changedSectors)
        }
        assertEquals(ResourceState.SIZE, plan(candidate(0xEA000, ByteArray(12))).resources.first().state)
        assertEquals(ResourceState.REGION, plan(candidate(0xE9000, ByteArray(8192))).resources.first().state)
        assertEquals(ResourceState.OVERLAP, plan(candidate(0xEA000)).resources.last().state)
        assertThrows(InvalidInput::class.java) { plan(candidate(0).apply { this[lastIndex]++ }) }
        for (extra in listOf(record("PRCT", 0, 0x5001, 0x12), record("file", 0x1000, 1, 0x82))) {
            val flash = image().copyOf(0x5000)
            FlashLayout.cipher(extra, info.chipKey xor 40).copyInto(flash, 0x40A0)
            assertThrows(IllegalArgumentException::class.java) { plan(testPackage(flash = flash)) }
        }
        assertThrows(IllegalArgumentException::class.java) { plan(testPackage(flash = image())) }
    }

    @Test fun calibrationOutweighsLayoutAndSurvivesWrongManualBoard() {
        val current = image()
        val shared = info.copy(flashId = 0xB36014)
        val blank = ByteArray(current.size) { -1 }
        assertFalse(RomBoard.detect(blank, info.chipKey, shared.flashId).certain)
        assertEquals(RomBoard.FM1, RomBoard.detect(current, info.chipKey, shared.flashId).resolve(null))
        "trimdat\u0000".toByteArray().copyInto(current, 0xC1224)
        assertEquals(RomBoard.SMK37, RomBoard.detect(current, info.chipKey, shared.flashId).resolve(null))
        "TRIMCOPY".toByteArray().copyInto(blank, 0xFF000)
        assertEquals(RomBoard.SMK37, RomBoard.detect(blank, info.chipKey, shared.flashId).resolve(null))
        val conflict = FlashLayout.installBoot(current, boot(true)) + current.copyOfRange(0x4000, current.size)
        assertFalse(RomBoard.detect(conflict, info.chipKey, shared.flashId).certain)
        val raw = testPackage(flash = image().copyOf(0x5000), resources = listOf(0xC1000L to ByteArray(4096)))
        val planned = FlashWritePlan.create(FlashOperation.FIRMWARE, conflict, shared, raw, FirmwarePackage.sha256(raw), manual = RomBoard.FM1)
        assertEquals(ResourceState.FACTORY, planned.resources.single().state)
        assertTrue(planned.changedSectors.isEmpty())
        val long = testPackage(flash = image().copyOf(0xC2000))
        assertThrows(IllegalArgumentException::class.java) {
            FlashWritePlan.create(FlashOperation.FIRMWARE, conflict, shared, long, FirmwarePackage.sha256(long), manual = RomBoard.FM1)
        }
    }

    @Test fun repairedMetadataAndLinuxExportRoundTrip() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = RecoveryStore(dir)
            val original = store.save(image(), 0, info.chipKey, info.copy(flashId = 0))
            fun json(hash: String = original.sha256, uid: String = info.uid!!) =
                """{"flash":"0x856014","chip key":"0x980F","unit id":"$uid","sha256":"$hash"}""".toByteArray()
            assertThrows(IllegalArgumentException::class.java) { BackupImport.repair(json("0".repeat(64)), store) }
            assertThrows(IllegalArgumentException::class.java) { BackupImport.read(image(), json(uid = "invalid"), store) }
            val fixed = BackupImport.repair(json(), store)
            assertEquals(info.flashId, fixed.flashId)
            val pair = store.linuxPair(fixed)
            val imported = BackupImport.read(pair.first, pair.second, store)
            assertEquals(fixed.diagnostics, imported.diagnostics)
            val source = RomSource.restore(FlashOperation.RESTORE_BOOT, imported, store)
            assertArrayEquals(image(), source.plan(image(), info).targetImage())
            assertEquals(0L, store.list().single { it.id == original.id }.flashId)
        } finally { dir.deleteRecursively() }
    }

    @Test fun unknownUidUsesFactoryComparisonAndFullRestoreDefaultsToBoot() {
        val current = image()
        val saved = plan().targetImage().apply { this[0xFF100] = 4 }
        fun restore(uid: String?) = FlashWritePlan.fullRestore(current, info, saved, FirmwarePackage.sha256(saved), info.copy(uid = uid))
        assertArrayEquals(saved, restore(null).targetImage())
        current[0xFF100] = 1
        assertEquals(1, restore(null).targetImage()[0xFF100].toInt())
        assertArrayEquals(saved, restore(info.uid).targetImage())
        assertEquals(1, restore("0102030405060709").targetImage()[0xFF100].toInt())
    }

    @Test fun insufficientSpaceDoesNotPublishABackup() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = RecoveryStore(dir) { 0 }
            assertThrows(IllegalStateException::class.java) { store.save(image(), info.flashId, info.chipKey, info) }
            assertTrue(store.list().isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun boundedRetryAndInterruptedBeforeErase() {
        val before = image()
        val plan = plan(before)
        val retry = Flash(before.clone(), "once")
        DeviceToolsWriter.apply(retry, info, before, plan)
        assertEquals(2, retry.erased.count { it == plan.changedSectors.first() })
        assertArrayEquals(plan.targetImage(), retry.bytes)
        val stopped = Flash(before.clone())
        assertThrows(IllegalStateException::class.java) {
            DeviceToolsWriter.apply(stopped, info, before, plan, beforeErase = { error("source replaced") })
        }
        assertTrue(stopped.erased.isEmpty())
    }

    @Test fun loaderAndBootAssetsMatchReleaseAndProtocol() {
        val assets = File("src/main/assets")
        for ((board, hash) in listOf("fm1" to RomSource.FM1, "smk37" to RomSource.SMK)) {
            val bytes = File(assets, "$board-uboot-3.1.boot").readBytes()
            assertEquals(hash, FirmwarePackage.sha256(bytes))
            assertEquals(board to "3.1-f71b87f", FlashLayout.bootIdentity(bytes))
        }
        for ((slot, address, hash) in listOf(
                Triple("a", 0x01C20000, "38736890c513fd7dc53cc99b274b700af07a571c996174c1188c1e670e9c87ef"),
                Triple("b", 0x01C28000, "6f2c31d1376c606a686b9eb1a75b912be342376690ca7a5c5e9cdc0867ea1ae8"))) {
            assertEquals(hash, FirmwarePackage.sha256(File(assets, "mflr-loader-$slot.bin").readBytes()))
            val reply = Protocol.hex("fc 40") + "MFLR1.5".toByteArray() + byteArrayOf(0) + UsbBootConnection.be(address, 4) + byteArrayOf(3, 0)
            UsbBootConnection.checkLoader(reply, address)
            assertThrows(IllegalStateException::class.java) { UsbBootConnection.checkLoader(reply, address + 1) }
            assertThrows(IllegalStateException::class.java) { UsbBootConnection.checkLoader(reply.apply { this[8] = 51 }, address) }
        }
        val custom = boot()
        val installed = FlashWritePlan.bootloader(image(), info, custom, FirmwarePackage.sha256(custom))
        FlashLayout.checkBoot(installed.targetImage())
        assertEquals(128, FlashLayout.bootTable(installed.targetImage())[1].length)
    }

    @Test fun offlineUnknownPackageReopensForNewRom() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val raw = testPackage("FM-1_901", image().copyOf(0x5000))
            val saved = LocalLibrary(dir).importFirmware(raw, null, rom = true).entry
            assertEquals("unknown", saved.chip)
            val device = info.copy(flashId = 0xB36014)
            val source = RomSource.firmware(FlashOperation.FIRMWARE, saved, LocalLibrary(dir)) { null }
            val before = image().also { it[0x4200]++ }
            val plan = source.plan(before, device)
            assertEquals(listOf(0x4000), plan.changedSectors)
            assertArrayEquals(image(), plan.targetImage())
        } finally { dir.deleteRecursively() }
    }

    @Test fun linuxSidecarSurvivesReopenAndPlansRestore() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val bytes = image()
            val json = """{"flash":"0x856014","chip key":"0x980F","unit id":"0102030405060708","sha256":"${FirmwarePackage.sha256(bytes)}"}""".toByteArray()
            BackupImport.read(bytes, json, RecoveryStore(dir))
            val store = RecoveryStore(dir)
            val saved = store.list().single()
            assertEquals(info.flashId, saved.flashId)
            val plan = RomSource.restore(FlashOperation.RESTORE_BOOT, saved, store).plan(image().also { it[0x5000]++ }, info)
            assertArrayEquals(bytes, plan.targetImage())
        } finally { dir.deleteRecursively() }
    }
    private val info = DeviceDiagnostics(0x856014, 0x980F, FlashLayout.SIZE, "0102030405060708", "2.3")
    private fun put(bytes: ByteArray, at: Int, value: Long, size: Int) = Protocol.little(value, size).copyInto(bytes, at)
    private fun record(name: String, address: Int, length: Int, attr: Int = 0, crc: Int = 0) = ByteArray(32).also {
        put(it, 2, crc.toLong(), 2); put(it, 4, address.toLong(), 4); put(it, 8, length.toLong(), 4)
        it[12] = attr.toByte(); name.toByteArray().copyInto(it, 16); put(it, 0, FirmwarePackage.crc16(it, 2).toLong(), 2)
    }
    private fun boot(open: Boolean = false): ByteArray {
        val payload = ByteArray(128) { 3 }
        if (open) {
            "AC79BLID".toByteArray().copyInto(payload, 64)
            ByteArray(8).also { "fm1".toByteArray().copyInto(it) }.copyInto(payload, 72)
            ByteArray(32).also { "2.4-395e6cc".toByteArray().copyInto(it) }.copyInto(payload, 80)
        }
        return ByteArray(16).also {
            put(it, 0, 1, 2); put(it, 2, payload.size.toLong(), 2); put(it, 8, 16, 4)
            put(it, 12, FirmwarePackage.crc16(payload).toLong(), 2); put(it, 14, FirmwarePackage.crc16(it, 0, 14).toLong(), 2)
        } + payload
    }
    private fun image(): ByteArray {
        val image = ByteArray(FlashLayout.SIZE) { -1 }
        val header = ByteArray(32) { 7 }.also { put(it, 0, FirmwarePackage.crc16(it, 2).toLong(), 2) }
        FlashLayout.cipher(header, 65535).copyInto(image)
        val boot = boot()
        val config = ByteArray(128) { 2 }.also { put(it, 32, FirmwarePackage.crc16(it, 0, 32).toLong(), 2) }
        val records = listOf(record("uboot.boot", 0xA0, boot.size, crc = FirmwarePackage.crc16(boot)),
            record("isd_config.ini", 0x3900, config.size, crc = FirmwarePackage.crc16(config)), record("app_dir_head", 0x4000, 0), record("key_mac", 0xFF000, 4096))
        records.forEachIndexed { i, r -> FlashLayout.cipher(r, 65535).copyInto(image, 32 + 32 * i) }
        FlashLayout.cipher(boot.copyOfRange(0, 16), 65535).copyInto(image, 0xA0)
        FlashLayout.cipher(boot.copyOfRange(16, boot.size), 65535).copyInto(image, 0xB0)
        config.copyInto(image, 0x3900)
        val app = ByteArray(32) { 11 }
        val entries = listOf(record("app_area_head", 0x02000200, 544, 0x83), record("app.bin", 512, 32, 0x82, FirmwarePackage.crc16(app)), record("VM", 0x93000, 0x56000, 0x12),
            record("BTIF", 0xE9000, 0x1000, 0x12), record("USR", 0xEA000, 0x12000, 0x12))
        entries.forEachIndexed { i, r -> FlashLayout.cipher(r, info.chipKey xor (i * 8)).copyInto(image, 0x4000 + 32 * i) }
        FlashLayout.cipher(app, info.chipKey xor 128).copyInto(image, 0x4200)
        return image
    }
    private fun plan(before: ByteArray = image()) = boot(true).let { FlashWritePlan.create(FlashOperation.MBOOT, before, info, it, FirmwarePackage.sha256(it)) }
    private class Flash(val bytes: ByteArray, val fail: String? = null) : RecoveryFlash {
        override val flashId = 0x856014L; override val chipKey = 0x980F
        val erased = mutableListOf<Int>(); var programmed = false; var mismatches = 0
        override fun read(address: Int, length: Int) = bytes.copyOfRange(address, address + length).also {
            if (programmed && (fail == "verify" || fail == "once" && mismatches++ == 0)) it[0] = (it[0].toInt() xor 1).toByte()
        }
        override fun eraseSector(address: Int) { erased += address; if (fail == "erase") error("erase failed"); bytes.fill(-1, address, address + 4096) }
        override fun programSector(address: Int, data: ByteArray) { if (fail == "program") error("write failed"); data.copyInto(bytes, address); programmed = true }
    }
    @Test fun identifiesRealLayoutAndProtectsUnknownGaps() {
        val report = FlashLayout.analyze(image(), info.chipKey)
        assertTrue(report.appValid && report.bootValid && report.fm1Evidence && report.layoutValid)
        assertEquals("tools_region_factory", report.regions.last().name)
        assertTrue(report.regions.any { it.name == "tools_region_unknown" })
        val bad = image().also { it[0x4200] = 0 }
        assertFalse(FlashLayout.analyze(bad, info.chipKey).appValid)
        assertFalse(FlashLayout.analyze(image(), 0).layoutValid)
    }
    @Test fun malformedOrOverlappingTablesNeverProduceTrustedLayout() {
        for (r in listOf(record("VM", 0x4100, 0x1000, 0x12), record("VM", 0xFF000, 0x1000, 0x12))) {
            val bad = image().also { FlashLayout.cipher(r, info.chipKey xor 16).copyInto(it, 0x4040) }
            assertFalse(FlashLayout.analyze(bad, info.chipKey).layoutValid)
        }
        val overflow = record("VM", 0, 1, 0x12).also { put(it, 4, 0xFFFFFFFF, 4); put(it, 0, FirmwarePackage.crc16(it, 2).toLong(), 2) }
        val bad = image().also { FlashLayout.cipher(overflow, info.chipKey xor 16).copyInto(it, 0x4040) }
        assertFalse(FlashLayout.analyze(bad, info.chipKey).layoutValid)
    }
    @Test fun bootPreviewChangesOnlyBootAndKeepsKeyRecord() {
        val before = image(); val plan = plan(before); val target = plan.targetImage()
        FlashLayout.checkBoot(target)
        assertEquals("2.4-395e6cc", FlashLayout.bootIdentity(FlashLayout.storedBoot(target))!!.second)
        assertArrayEquals(before.copyOfRange(0x3900, 0x3922), target.copyOfRange(0x3FA0, 0x3FC2))
        assertArrayEquals(before.copyOfRange(0x4000, before.size), target.copyOfRange(0x4000, target.size))
        for (address in listOf(-4096, 1, 0x4000, 0xFF000)) assertThrows(IllegalArgumentException::class.java) { plan.checkSector(address) }
        target[0] = 0
        assertEquals(plan.targetHash, FirmwarePackage.sha256(plan.targetImage()))
        val repeat = boot(true).let { FlashWritePlan.create(FlashOperation.MBOOT, plan.targetImage(), info, it, FirmwarePackage.sha256(it)) }
        assertTrue(repeat.changedSectors.isEmpty())
    }
    @Test fun staleOrWrongDeviceNeverErasesAndEveryFailureStops() {
        val before = image(); val plan = plan(before)
        val stale = Flash(before.copyOf().also { it[0x95000] = 1 })
        assertThrows(IllegalStateException::class.java) { DeviceToolsWriter.apply(stale, info, before, plan) }
        assertTrue(stale.erased.isEmpty())
        val wrong = Flash(before.copyOf())
        assertThrows(IllegalArgumentException::class.java) { DeviceToolsWriter.apply(wrong, info.copy(uid = null), before, plan) }
        assertTrue(wrong.erased.isEmpty())
        for (failure in listOf("erase", "program", "verify")) {
            val flash = Flash(before.copyOf(), failure)
            assertThrows(IllegalStateException::class.java) { DeviceToolsWriter.apply(flash, info, before, plan) }
            assertEquals(if (failure == "verify") 2 else 1, flash.erased.size)
        }
        val good = Flash(before.copyOf()); DeviceToolsWriter.apply(good, info, before, plan)
        assertArrayEquals(plan.targetImage(), good.bytes)
    }
    @Test fun restoreRequiresSameDeviceAndPreservesFactory() {
        val before = image(); val saved = before.copyOf().also { it[0x95000] = 7 }
        fun restore(identity: DeviceDiagnostics?) = FlashWritePlan.create(FlashOperation.RESTORE, before, info, saved, FirmwarePackage.sha256(saved), identity)
        assertThrows(IllegalArgumentException::class.java) { restore(null) }
        assertThrows(IllegalArgumentException::class.java) { restore(info.copy(uid = "1111111111111111")) }
        val plan = restore(info)
        assertEquals(listOf(0x95000), plan.changedSectors)
        assertThrows(IllegalArgumentException::class.java) { plan.checkSector(0) }
        saved[0xFF000] = 9
        assertThrows(IllegalArgumentException::class.java) { restore(info) }
    }
    @Test fun userDataArchiveRestoresOnlyUserPartitions() {
        val before = image()
        FlashLayout.cipher(record("SEQ64", 0xFC000, 0x1000, 0x12), info.chipKey xor 40).copyInto(before, 0x40A0)
        FlashLayout.cipher(record("USRFLASH", 0xFD000, 0x1000, 0x92), info.chipKey xor 48).copyInto(before, 0x40C0)
        val saved = before.copyOf().also {
            it[0x95000] = 3 // VM
            it[0xEA000] = 4 // USR
            it[0xE9000] = 5 // BTIF
            it[0xFC000] = 6 // SEQ64
            it[0xFD000] = 7 // USRFLASH
            it[0xFE000] = 8 // unclassified
        }
        val payload = UserDataBackup.capture(saved, info.chipKey)
        assertEquals(0x6A000 + UserDataBackup.HASH_SIZE, payload.size)
        val root = java.nio.file.Files.createTempDirectory("user-data-backup").toFile()
        try {
            val store = RecoveryStore(root)
            val backup = store.save(payload, info.flashId, info.chipKey, info, dataOnly = true)
            val archive = ByteArrayOutputStream().also { store.export(backup, it) }.toByteArray()
            ZipInputStream(archive.inputStream()).use { zip ->
                assertEquals(listOf("user-data.bin", "backup.json"), generateSequence { zip.nextEntry?.name }.toList())
            }
            val imported = BackupImport.read(archive, null, store)
            assertTrue(imported.dataOnly)
            assertEquals(imported, store.list().single { it.id == imported.id })
            assertArrayEquals(payload, store.load(imported))

            fun restore(current: ByteArray = before, identity: DeviceDiagnostics = imported.diagnostics,
                        input: ByteArray = store.load(imported)) =
                FlashWritePlan.create(FlashOperation.RESTORE_DATA, current, info, input, FirmwarePackage.sha256(input), identity)
            val plan = restore()
            assertEquals(listOf(0x95000, 0xEA000, 0xFC000, 0xFD000), plan.changedSectors)
            val flash = Flash(before.copyOf())
            DeviceToolsWriter.apply(flash, info, before, plan)
            assertArrayEquals(saved.copyOf().also { it[0xE9000] = before[0xE9000]; it[0xFE000] = before[0xFE000] }, flash.bytes)
            assertThrows(IllegalArgumentException::class.java) { restore(identity = info.copy(uid = "1111111111111111")) }
            assertThrows(IllegalArgumentException::class.java) { restore(input = payload.copyOf(payload.size - 1)) }
            assertThrows(IllegalArgumentException::class.java) { restore(current = before.copyOf().also { it[0x4F00] = 0 }) }
            assertThrows(IllegalArgumentException::class.java) { restore(current = before.copyOf().also { it[0xFF000] = 0 }) }
        } finally { root.deleteRecursively() }
    }

    @Test fun unsupportedHardwareAndChangedInputCannotPrepareWrites() {
        val before = image(); val input = boot(true)
        for (device in listOf(info.copy(flashId = 0x123456), info.copy(chipKey = 0), info.copy(capacity = FlashLayout.SIZE * 2))) {
            assertThrows(IllegalArgumentException::class.java) {
                FlashWritePlan.create(FlashOperation.MBOOT, before, device, input, FirmwarePackage.sha256(input))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            FlashWritePlan.create(FlashOperation.MBOOT, before, info, input, "0".repeat(64))
        }
    }
    @Test fun revokedSessionNeverErasesAndNoOpNeverPrograms() {
        val before = image(); val plan = plan(before); val flash = Flash(before.copyOf())
        var validations = 0
        assertThrows(IllegalStateException::class.java) {
            DeviceToolsWriter.apply(flash, info, before, plan, validate = {
                if (++validations == 2) error("USB permission revoked after recheck")
            })
        }
        assertTrue(flash.erased.isEmpty())
        assertFalse(flash.programmed)
        val installed = plan.targetImage()
        val noOp = plan(installed); val unchanged = Flash(installed.copyOf())
        DeviceToolsWriter.apply(unchanged, info, installed, noOp)
        assertTrue(unchanged.erased.isEmpty())
        assertFalse(unchanged.programmed)
        assertArrayEquals(installed, unchanged.bytes)
    }
    @Test fun fullBackupRoundTripPreservesReportedFirmwareAndTransport() {
        val root = java.nio.file.Files.createTempDirectory("tools-smk-backup").toFile()
        try {
            val store = RecoveryStore(root)
            val instrument = FirmwareIdentity("SMK-37 Elite", "016")
            val midi = info.copy(transport = "MIDI")
            val original = store.save(image(), midi.flashId, midi.chipKey, midi, firmware = instrument)
            val archive = ByteArrayOutputStream().also { store.export(original, it) }.toByteArray()
            val imported = BackupImport.read(archive, null, store)
            assertEquals(instrument, imported.firmware)
            assertEquals("MIDI", imported.diagnostics.transport)
            assertEquals(midi.uid, imported.diagnostics.uid)
            assertEquals(instrument, store.list().single { it.id == imported.id }.firmware)
        } finally { root.deleteRecursively() }
    }

    @Test fun backupRoundTripAndHostileImports() {
        val root = java.nio.file.Files.createTempDirectory("tools-backup").toFile()
        try {
            val store = RecoveryStore(root)
            val original = store.save(image(), info.flashId, info.chipKey, info)
            val archive = ByteArrayOutputStream().also { store.export(original, it) }.toByteArray()
            val imported = BackupImport.read(archive, null, store)
            assertEquals(original.sha256, imported.sha256); assertEquals(info.uid, imported.diagnostics.uid)
            assertTrue(imported.verified)
            val sidecar = """{"sha256":"${original.sha256}","flash chip":"0x856014 (old)","chip key":"0x980F","unit id":"0102030405060708"}""".toByteArray()
            val desktop = BackupImport.read(image(), sidecar, store)
            assertTrue(desktop.verified); assertEquals(info.uid, desktop.diagnostics.uid)
            assertThrows(IllegalArgumentException::class.java) { BackupImport.read(image(), "{\"chipKey\":4295006223}".toByteArray(), store) }
            val raw = BackupImport.read(image(), null, store)
            assertFalse(raw.verified); assertEquals(-1, raw.chipKey)
            val malicious = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { it.putNextEntry(ZipEntry("../backup.bin")); it.write(1) } }.toByteArray()
            assertThrows(IllegalArgumentException::class.java) { BackupImport.read(malicious, null, store) }
            assertThrows(IllegalArgumentException::class.java) { BackupImport.read(image(), "{\"sha256\":\"bad\"}".toByteArray(), store) }
            val metadata = File(root, "${original.id}/backup.json")
            metadata.writeText(metadata.readText().replace("\"schema\": 2", "\"schema\": 99"))
            assertFalse(store.list().any { it.id == original.id })
            // Existing records without diagnostics remain readable.
            val legacy = store.save(image(), info.flashId, info.chipKey)
            val legacyFile = File(root, "${legacy.id}/backup.json")
            val oldMeta = org.json.JSONObject(legacyFile.readText())
            for (field in listOf("schema", "uid", "loader", "transport", "verified")) oldMeta.remove(field)
            legacyFile.writeText(oldMeta.toString())
            assertEquals(legacy, store.list().single { it.id == legacy.id })
        } finally { root.deleteRecursively() }
    }
    @Test fun chipKeyReplyMatchesPublishedVector() {
        val reply = Protocol.hex("FC 09 00 00 00 00 3C 20 00 00 00 00 00 00 00 00")
        assertEquals(0x980F, Protocol.uint(ChipDetector.scramble(byteArrayOf(reply[7], reply[6])), 0, 2).toInt())
    }
}
