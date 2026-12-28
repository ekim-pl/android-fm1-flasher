package pl.ekim.fm1_flasher

import java.io.File
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

internal class RomParityTest {
    @Test fun reviewedLoomReleasesUseTheirOwnAppBoundary() {
        for (name in listOf("loom-0.31", "loom-card-0.31")) {
            val raw = raw(name)
            val image = FirmwarePackage.inspect(raw)
            assertEquals(MidiWriter.FELUCCA, image.smartFlash?.writer)
            image.requireMidiPlan()
            // Change only a version marker. No other build inherits the reviewed layout.
            raw[7 * 48 + 47]++
            assertThrows(OperationFailed::class.java) { FirmwarePackage.inspect(raw).requireMidiPlan() }
        }
    }

    @Test fun openUpdateUsesBuildIdInsteadOfFileHashAndChecksItAfterReboot() {
        val open = FirmwarePackage.inspect(raw("open14"))
        checkOpenTransfer(open, OPEN14_BUILD, "ota-FM-1_015")
        checkOpenTransfer(open, OPEN14_BUILD, "ota-FM-1_015", "after")
    }

    @Test fun customToCustomToStockAndFirstBackup() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = RecoveryStore(dir)
            val info = DeviceDiagnostics(0xB36014, 0x980F, FlashLayout.SIZE, "0102030405060708")
            val start = base("v16").apply { this[0xff100] = 77 }
            val flash = RecoveryTest.Flash(start.clone()).apply { flashId = info.flashId }
            fun write(plan: FlashWritePlan) {
                val before = Recovery.readVerified(flash) { _, _ -> }
                val backup = store.save(before, info.flashId, info.chipKey, info)
                DeviceToolsWriter.apply(flash, info, store.load(backup), plan)
                assertArrayEquals(plan.targetImage(), flash.bytes)
            }
            fun install(name: String) {
                val entry = LocalLibrary(dir).importFirmware(raw(name), null, rom = true).entry
                val source = RomSource.firmware(FlashOperation.FIRMWARE, entry, LocalLibrary(dir)) { null }
                val before = flash.bytes.clone()
                write(source.plan(before, info, RomBoard.FM1))
                assertArrayEquals(before.copyOf(0x4000), flash.bytes.copyOf(0x4000))
                assertArrayEquals(before.copyOfRange(0xff000, before.size), flash.bytes.copyOfRange(0xff000, before.size))
            }
            for (version in listOf("2.4", "3.0", "3.1")) {
                val boot = File("src/main/assets/fm1-uboot-$version.boot").readBytes()
                write(FlashWritePlan.bootloader(flash.bytes, info, boot, FirmwarePackage.sha256(boot)))
                assertArrayEquals(boot, FlashLayout.storedBoot(flash.bytes))
            }
            val stock = raw("v16")
            write(FlashWritePlan.create(FlashOperation.STOCK_BOOT, flash.bytes, info, stock, FirmwarePackage.sha256(stock)))
            assertArrayEquals(start, flash.bytes)
            install("sloop")
            val first = store.save(flash.bytes, info.flashId, info.chipKey, info)
            install("fm1Shrub271")
            install("v16")
            write(RomSource.restore(FlashOperation.RESTORE_BOOT, first, store).plan(flash.bytes, info))
            assertArrayEquals(store.load(first), flash.bytes)
        } finally { dir.deleteRecursively() }
    }

    @Test fun damagedApplicationStillAllowsOnlyV15InLimitedRecovery() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = RecoveryStore(dir)
            val damaged = base("v15").apply { fill(-1, 0x4000, 0x5000) }
            val backup = store.save(damaged, 0x856014, 0x980F)
            val image = FirmwarePackage.inspect(raw("v15"))
            val plan = Recovery.plan(backup, store, image, "usb", 1, "v15")
            assertThrows(InvalidInput::class.java) {
                Recovery.plan(backup, store, FirmwarePackage.inspect(raw("v16")), "usb", 1, "v16")
            }
            val flash = RecoveryTest.Flash(damaged)
            Recovery.restore(flash, store, plan, image) { _, _ -> }
            assertEquals(listOf(0x4000), flash.erased)
            assertArrayEquals(base("v15"), flash.bytes)
        } finally { dir.deleteRecursively() }
    }

    private fun raw(name: String) = listOf("firmware-fixtures", "rom-fixtures")
        .map { File("../build/$it/$name.fwsc") }.single { it.isFile }.readBytes()
    private fun base(name: String) = ByteArray(FlashLayout.SIZE) { -1 }.also { FirmwarePackage.parseRom(raw(name)).flashImage.copyInto(it) }
    private fun ranges(text: String) = text.split(", ").filter { it.isNotBlank() }.map {
        it.substringBefore('-').drop(2).toInt(16)..it.substringAfter('-').drop(2).toInt(16)
    }

    @Test fun analyzerComparesOnlyAvailableFirmwareBytesAndReportsNewCoverage() {
        val v15 = FlashImage.firmware(raw("v15"))
        val v16 = FlashImage.firmware(raw("v16"))
        val backup = base("v15").apply { this[0x93000] = 77 }
        val copy = FlashImage.backup(backup)
        assertTrue(v15.layout.appValid && v15.layout.layoutValid)
        assertEquals(0x93000, v15.available)
        assertEquals(0x93000, copy.compare(v15).compared)
        assertEquals(0, copy.compare(v15).different)
        assertTrue(copy.compare(v15).changed.isEmpty())
        val diff = v15.compare(v16)
        assertEquals(0x93000, diff.compared)
        assertTrue(diff.layoutChanged == true)
        assertTrue(diff.onlyRight > 0)
        assertEquals(diff.onlyRight, v16.compare(v15).onlyLeft)
        assertTrue(diff.affected.any { it.name == "tools_region_settings" })
        assertEquals(copy.compare(v16).affected, v16.compare(copy).affected)
        assertTrue(v16.compare(copy).affected.any { it.name == "tools_region_settings" })
        assertEquals(77, backup[0x93000].toInt())
    }

    @Test fun analyzerCountsDistinctSectorsAndNeverUsesPaddingForAppVerification() {
        val bytes = base("v15")
        val original = FlashImage.backup(bytes)
        for (i in listOf(0, 0x3fff, 0x4000, 0x4001, 0xfffff)) bytes[i] = bytes[i].inc()
        val damaged = FlashImage.backup(bytes)
        assertFalse(damaged.layout.appValid)
        val diff = original.compare(damaged)
        assertEquals(0x100000, diff.compared)
        assertEquals(5, diff.different)
        assertEquals(2, diff.perSector[0x4000])
        assertEquals(1, diff.perSector[0xff000])
        assertEquals(listOf(0, 0x3000, 0x4000, 0xff000), diff.changed)
        assertEquals(null, diff.layoutChanged)
        assertThrows(IllegalArgumentException::class.java) { FlashImage.backup(bytes.copyOf(0xfffff)) }
        assertThrows(IllegalArgumentException::class.java) { FlashImage.backup(bytes.copyOf(0x100001)) }
    }

    @Test fun analyzerIncludesAddressedResourcesWithoutFillingGaps() {
        val image = FlashImage.firmware(raw("fm1Shrub271"))
        val comparison = FlashImage.backup(base("v15")).compare(image)
        assertEquals(0x93000 + 0x12000, comparison.compared)
        assertTrue(comparison.changed.contains(0xea000))
        assertEquals(0, image.sectorBytes(0x93000))
        assertEquals(4096, image.sectorBytes(0xea000))
        assertEquals(0, image.sectorBytes(0xfc000))
        assertTrue(comparison.changed.none { it in 0x93000 until 0xea000 })
        assertEquals(0, image.compare(image).different)
    }

    @Test fun analyzerReadsFullExportAndRejectsBadMetadataOrIncompleteImages() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = RecoveryStore(dir)
            val backup = store.save(base("v16"), 0xB36014, 0x980F)
            val zip = java.io.ByteArrayOutputStream().also { store.export(backup, it) }.toByteArray()
            val image = FlashImage.open(PickedFile("backup.zip", zip))
            assertEquals(backup.sha256, image.sha256)
            assertEquals(0, image.compare(FlashImage.backup(base("v16"))).different)
            val invalid = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(invalid).use { out ->
                out.putNextEntry(java.util.zip.ZipEntry("full-flash-before.bin"))
                out.write(base("v15"))
                out.putNextEntry(java.util.zip.ZipEntry("backup.json"))
                out.write("""{"sha256":"${backup.sha256}"}""".toByteArray())
            }
            assertThrows(IllegalArgumentException::class.java) {
                FlashImage.open(PickedFile("bad.zip", invalid.toByteArray()))
            }
            assertThrows(IllegalArgumentException::class.java) {
                FlashImage.open(PickedFile("backup.zip", zip.copyOf(zip.size - 1)))
            }
            assertThrows(IllegalArgumentException::class.java) {
                FlashImage.open(PickedFile("file.bin", raw("v15")))
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun exportPublicImageForLinux() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = RecoveryStore(dir)
            val image = base("v16")
            val device = DeviceDiagnostics(0xB36014, 0x980F, image.size, "0102030405060708")
            val saved = store.save(image, device.flashId, device.chipKey, device)
            val (bin, json) = store.linuxPair(saved)
            File("../build/rom-fixtures/roundtrip.bin").writeBytes(bin)
            File("../build/rom-fixtures/roundtrip.json").writeBytes(json)
        } finally { dir.deleteRecursively() }
    }

    @Test fun comparesPublicInputsToRust() {
        val vectors = JSONArray(File("../scripts/rom-vectors.json").readText())
        assertEquals(104, vectors.length())
        val failures = mutableListOf<String>()
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            for (i in 0 until vectors.length()) {
                val row = vectors.getJSONObject(i)
                val base = row.getString("base")
                val before = base(base)
                val name = row.getString("name")
                val op = row.getString("op")
                val info = DeviceDiagnostics(row.getString("chip").toLong(16), 0x980F, before.size, "0102030405060708")
                val label = "$base → $op $name"
                try {
                    assertEquals(row.getString("before"), FirmwarePackage.sha256(before))
                    val input = if (op in listOf("keep", "restore")) before.clone().apply {
                        for (at in listOf(0x1000, 0xA0000, 0xC1000, 0xFF010)) this[at] = (this[at].toInt() xor 1).toByte()
                    } else raw(name)
                    val hash = row.getString("input")
                    assertEquals(hash, FirmwarePackage.sha256(input))
                    val plan = when (op) {
                        "firmware" -> {
                            val selected = LocalLibrary(dir).importFirmware(input, null, rom = true).entry
                            val bytes = LocalLibrary(dir).romInput(selected, null)
                            fun create() = FlashWritePlan.create(FlashOperation.FIRMWARE, before, info, bytes, selected.sha256)
                            if (row.has("refusal")) {
                                val failure = assertThrows(IllegalArgumentException::class.java) { create() }
                                assertTrue(failure.message.orEmpty().contains("≠"))
                                continue
                            }
                            create()
                        }
                        "restore", "keep" -> FlashWritePlan.fullRestore(before, info, input, hash,
                            info.copy(uid = name.takeUnless { it == "–" }), op == "keep")
                        "stockBoot" -> FlashWritePlan.create(FlashOperation.STOCK_BOOT, before, info, input, hash)
                        "boot" -> {
                            val tag = if (base.startsWith("smk")) "smk37" else "fm1"
                            val boot = File("src/main/assets/$tag-uboot-3.1.boot").readBytes()
                            FlashWritePlan.bootloader(before, info, boot, FirmwarePackage.sha256(boot))
                        }
                        else -> error(op)
                    }
                    assertEquals(row.getString("target"), plan.targetHash)
                    assertEquals(ranges(row.getString("allowed")), plan.allowedRanges)
                    assertEquals(ranges(row.getString("sectors")).flatMap { (it step 4096).toList() }, plan.changedSectors)
                    val warnings = row.getJSONArray("warnings").toString()
                    assertEquals(warnings.contains("other places"), plan.layoutChanges)
                    assertEquals(warnings.contains("M-UPGRADE"), plan.modelChange != null)
                    assertEquals(warnings.contains("doesn't say"), plan.resources.any { it.state == ResourceState.NO_ADDRESS })
                    if (op == "firmware") {
                        val repeated = FlashWritePlan.create(FlashOperation.FIRMWARE, plan.targetImage(), info, input, hash,
                            manual = if (base.startsWith("smk")) RomBoard.SMK37 else RomBoard.FM1)
                        assertTrue(repeated.changedSectors.isEmpty())
                    }
                } catch (e: Throwable) {
                    failures += "$label • $e • ${e.stackTrace.firstOrNull { it.className.startsWith("pl.ekim") }}"
                }
            }
            assertTrue(failures.joinToString("\n"), failures.isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun partialShrubAndOccupiedResources() {
        val before = base("v16")
        val info = DeviceDiagnostics(0xB36014, 0x980F, before.size)
        val raw = raw("fm1Shrub271")
        fun plan() = FlashWritePlan.create(FlashOperation.FIRMWARE, before, info, raw, FirmwarePackage.sha256(raw))
        val full = plan()
        assertEquals(161, full.changedSectors.size)
        full.targetImage().copyInto(before, 0x4000, 0x4000, 0x93000)
        assertEquals("fea76dd67c884b16b952660dfd14c23b72738a3a6fe78525a7f4c0f767af3b75", FirmwarePackage.sha256(before))
        val resumed = plan()
        assertEquals((0xEA000 until 0xFC000 step 4096).toList(), resumed.changedSectors)
        assertEquals(full.targetHash, resumed.targetHash)
        before[0xEA001] = 1
        before[0xEC001] = 2
        assertEquals(listOf(0xEA000..0xEAFFF, 0xEC000..0xECFFF), plan().resources.single().replaced)
        assertThrows(RuntimeException::class.java) {
            FlashWritePlan.create(FlashOperation.STOCK_BOOT, before, info, raw, FirmwarePackage.sha256(raw))
        }
    }
}
