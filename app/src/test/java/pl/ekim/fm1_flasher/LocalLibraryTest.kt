package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LocalLibraryTest {
    private fun withLibrary(test: (File, LocalLibrary) -> Unit) {
        val directory = kotlin.io.path.createTempDirectory().toFile()
        try { test(directory, LocalLibrary(directory)) } finally { directory.deleteRecursively() }
    }

    @Test fun instrumentSetResolvesAnImportedPackageAfterCleanupAndRejectsTampering() = withLibrary { dir, library ->
        val raw = testPackage()
        val saved = library.importFirmware(raw, null)
        val item = InstrumentSet("1".repeat(32), 1, "Stage", "", "", saved)
        library.archive.sets.edit(item, false)
        library.clearDownloads()
        val reopened = LocalLibrary(dir)
        assertArrayEquals(raw, reopened.analysisFile(saved.entry, null).data)
        val file = File(dir, "packages/${saved.entry.sha256}.fwsc")
        file.writeBytes(ByteArray(raw.size))
        assertTrue(runCatching { reopened.analysisFile(saved.entry, null) }.isFailure)
    }

    @Test fun analyzerAndInstallReuseSavedFirmwareAfterOfferRename() = withLibrary { dir, library ->
        val raw = testPackage()
        val old = localEntry(raw).copy(id = "mutant-sol-1", repo = "ekim-pl/solfeggio-fm1",
            directUrl = "https://example.org/sol-1.fwsc")
        library.save(old, raw)
        library.saveSettings(library.settings().copy(selectedId = old.key))
        val current = old.copy(id = "sol-1", name = "SOL-1")
        val catalog = Catalog(listOf(current), "", 1, true,
            knownEntries = listOf(old, current), removedKeys = setOf(old.key))
        val reopened = LocalLibrary(dir)

        assertArrayEquals(raw, reopened.analysisFile(old, catalog).data)
        assertEquals(current.copy(id = old.id), reopened.romEntry(old.key, catalog))
        assertEquals(old.key, reopened.load(old.key, catalog).first.entry.key)
        assertEquals(old.key, reopened.settings().selectedId)

        val blocked = catalog.copy(knownEntries = listOf(old.copy(blocked = true), current))
        assertThrows(OperationFailed::class.java) { reopened.analysisFile(old, blocked) }
        assertThrows(OperationFailed::class.java) { reopened.load(old.key, blocked) }
    }

    @Test fun discoveredFirmwareUsesNormalCatalogChecksAndDoesNotSelectADevice() = withLibrary { _, library ->
        val raw = testPackage()
        val file = FirmwareDiscovery { _, _ -> CatalogResponse(200, raw) }.search("https://example.org/a.fwsc").files.single()
        val known = localEntry(raw)
        val catalog = Catalog(listOf(known), "", 1, true)
        val saved = library.importDiscovered(file, catalog)
        assertEquals(known.key, saved.entry.key)
        assertEquals(known.sha256, library.load(known.key, catalog).second.sha256)
        assertNull(library.settings().selectedId)
        val conflict = Catalog(listOf(known, known.copy(id = "other", chip = "old")), "", 1, true)
        assertThrows(OperationFailed::class.java) { library.importDiscovered(file, conflict) }
        assertEquals(1, library.list().size)
    }

    @Test fun queuedMidiOverrideCannotBypassTheRunningLoaderCheck() = withLibrary { _, library ->
        val entry = library.importFirmware(testPackage(), null).entry
        val job = FlashJob("1", "device", "unit", Endpoint(1, "usb"), entry.key, entry.sha256, entry.name,
            entry.version, FirmwareIdentity("FM-1", "615024"), FlashChip.NEW, forceUnknown = true)
        val failure = assertThrows(OperationFailed::class.java) { library.loadForJob(job, null, null) }
        assertEquals(msg("smart_loader_rom"), failure.text)
    }

    @Test fun queuePreflightRejectsFactoryOverlapEvenWhenChipOverrideIsApproved() = withLibrary { _, library ->
        val entry = library.importFirmware(testPackage(flash = ByteArray(0x100000)), null).entry
        val job = FlashJob("1", "device", "unit", Endpoint(1, "usb"), entry.key, entry.sha256, entry.name,
            entry.version, FirmwareIdentity("FM-1", "015"), FlashChip.UNKNOWN, forceUnknown = true)
        val failure = assertThrows(OperationFailed::class.java) { library.loadForJob(job, null, null) }
        assertEquals(msg("smart_capacity"), failure.text)
    }

    @Test fun importsUseContentIdentityAndSurviveRestartOffline() = withLibrary { dir, library ->
        val raw = testPackage()
        val entry = library.importFirmware(raw, null).entry
        assertEquals(FirmwarePackage.sha256(raw), entry.id)
        assertEquals(entry.id, entry.sha256)
        assertEquals("FM-1_900", entry.product)
        assertEquals("unknown", entry.chip)
        assertNull(entry.directUrl)
        val empty = Catalog(emptyList(), "", 0, false)
        assertEquals(entry.key, library.importFirmware(raw.copyOf(), empty).entry.key)
        val second = library.importFirmware(testPackage(flash = ByteArray(0x4000)), empty).entry
        assertNotEquals(entry.key, second.key)
        val restarted = LocalLibrary(dir)
        assertEquals(2, restarted.list().size)
        for (saved in listOf(entry, second)) assertEquals(saved.sha256, restarted.load(saved.id, empty).second.sha256)
    }

    @Test fun resolvesAllKnownClaimsBeforeSavingOrLoading() = withLibrary { _, library ->
        val raw = testPackage()
        val local = library.importFirmware(raw, null).entry
        val old = localEntry(raw).copy(id = "b", chip = "old")
        val other = old.copy(id = "a")
        fun catalog(vararg entries: CatalogEntry) = Catalog(entries.toList(), "", 0, false)
        val unsupported = old.copy(chip = "unsupported")
        val withdrawn = catalog(old).copy(removedKeys = setOf(old.key))
        for (blocked in listOf(catalog(old, other.copy(chip = "new")), catalog(unsupported), catalog(old.copy(product = "FM-1_901")), withdrawn)) {
            assertThrows(IllegalStateException::class.java) { library.importFirmware(raw, blocked) }
            assertThrows(IllegalStateException::class.java) { library.load(local.id, blocked) }
        }
        assertEquals("old", library.load(local.id, catalog(old)).first.entry.chip)
        assertEquals(other, library.importFirmware(raw, catalog(old, other)).entry)
        assertEquals(other, library.importFirmware(raw, catalog(other, old)).entry)
    }

    @Test fun independentSourcesCanDeclareChipsForHistoricalBytes() = withLibrary { _, library ->
        val raw = testPackage()
        val hash = FirmwarePackage.sha256(raw)
        val unrelated = localEntry(updatedPackage()).copy(product = "FM-1_901")
        val unrelatedCatalog = Catalog(listOf(unrelated), "", 0, false)
        val entry = library.importFirmware(raw, unrelatedCatalog).entry
        assertEquals(CatalogSource.LOCAL, entry.sourceId)
        assertEquals("unknown", library.load(entry.key, unrelatedCatalog).first.entry.chip)
        val source = CatalogSource("first", "First", "https://example.org",
            packageChips = mapOf(hash to "old"))
        val historical = unrelatedCatalog.copy(sources = listOf(source))
        assertEquals("old", library.importFirmware(raw, historical).entry.chip)
        val conflicting = historical.copy(sources = listOf(source, source.copy(id = "second", packageChips = mapOf(hash to "new"))))
        assertThrows(IllegalStateException::class.java) { library.load(entry.key, conflicting) }
        assertThrows(IllegalStateException::class.java) { library.importFirmware(raw, conflicting) }
    }

    @Test fun historicalImportKeepsNewerSavedCatalogVersion() = withLibrary { _, library ->
        val old = localEntry().copy(chip = "old")
        val next = localEntry(updatedPackage()).copy(product = "FM-1_901")
        library.save(next, updatedPackage())
        val imported = library.importFirmware(testPackage(), Catalog(listOf(old), "", 0, false)).entry
        assertNotEquals(next.key, imported.key)
        assertEquals("old", imported.chip)
        assertEquals(next.sha256, library.load(next.id, null).second.sha256)
    }

    @Test fun invalidPackagesLeaveSelectionAndBytesAlone() = withLibrary { _, library ->
        val raw = testPackage()
        val good = library.importFirmware(raw, null).entry
        val prefs = LibrarySettings(selectedId = good.id)
        library.saveSettings(prefs)
        for (bad in listOf(raw.clone().apply { this[1100]++ }, testPackage("OTHER_001"), testPackage("SMK-37 Pro_016"))) {
            assertThrows(RuntimeException::class.java) { library.importFirmware(bad, null) }
            assertEquals(good, library.list().single().entry)
            assertEquals(prefs, library.settings())
        }
    }

    @Test fun bulkClearRemovesDamagedAndOrphanFilesButKeepsPreferencesAndBackups() = withLibrary { dir, library ->
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw)
        library.saveSettings(LibrarySettings(setOf(entry.id), true, entry.id))
        File(dir, "packages/orphan.fwsc").writeText("broken")
        File(dir, "records/broken.json").writeText("broken")
        val backup = File(dir, "recovery/backup.bin").apply { parentFile.mkdirs(); writeText("keep") }
        library.clearDownloads()
        assertTrue(library.list().isEmpty())
        assertTrue(File(dir, "packages").listFiles()!!.isEmpty())
        assertTrue(File(dir, "records").listFiles()!!.isEmpty())
        assertEquals(LibrarySettings(setOf(entry.id), true, null), library.settings())
        assertEquals("keep", backup.readText())
    }
    @Test fun savedBytesMetadataFavoritesAndOfflineSelectionSurviveRestart() = withLibrary { directory, library ->
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw, 42)
        library.saveSettings(LibrarySettings(setOf(entry.id), true, entry.id))
        val restarted = LocalLibrary(directory)
        assertEquals(listOf(LocalPackage(entry, 42, raw.size.toLong())), restarted.list())
        assertEquals(LibrarySettings(setOf(entry.id), true, entry.id), restarted.settings())
        assertEquals(entry.sha256, restarted.load(entry.id, null).second.sha256)
    }

    @Test fun expiredCatalogDoesNotPreventVerifiedOfflineFlash() = withLibrary { _, library ->
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw)
        val expired = Catalog(listOf(entry), "old", 1, false)
        assertEquals(entry, library.load(entry.id, expired).first.entry)
    }

    @Test fun failedUpdateLeavesPreviousPackageAndSelectionIntact() = withLibrary { _, library ->
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw)
        library.saveSettings(LibrarySettings(selectedId = entry.id))
        val next = updatedPackage(); val nextEntry = localEntry(next).copy(version = "2", product = "FM-1_901")
        val corrupt = next.clone().apply { this[1000] = (this[1000].toInt() xor 1).toByte() }
        assertThrows(IllegalArgumentException::class.java) { library.save(nextEntry, corrupt) }
        assertEquals(entry, library.load(entry.id, null).first.entry)
        assertEquals(entry.id, library.settings().selectedId)
    }

    @Test fun successfulUpdateRetainsPreviousRevisionOffline() = withLibrary { directory, library ->
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw, 1)
        val next = updatedPackage(); val nextEntry = localEntry(next).copy(version = "2", product = "FM-1_901")
        library.save(nextEntry, next, 2)
        val restarted = LocalLibrary(directory)
        assertEquals(nextEntry, restarted.load(entry.id, null).first.entry)
        assertEquals(entry, restarted.load(entry.key, null, entry.sha256).first.entry)
        restarted.editRevision(entry, RevisionEdit.PIN)
        restarted.clearDownloads()
        assertEquals(entry, restarted.load(entry.key, null, entry.sha256).first.entry)
        assertThrows(IllegalStateException::class.java) { restarted.editRevision(entry, RevisionEdit.DELETE) }
        restarted.editRevision(entry, RevisionEdit.UNPIN)
        restarted.editRevision(entry, RevisionEdit.DELETE)
        assertFalse(File(directory, "packages/${entry.sha256}.fwsc").exists())
    }

    @Test fun damagedArchiveMetadataSuspendsCleanupAndDoesNotAuthorizeRollback() = withLibrary { dir, library ->
        val old = localEntry()
        library.save(old, testPackage())
        val newer = updatedPackage()
        val next = localEntry(newer).copy(version = "2", product = "FM-1_901")
        library.save(next, newer)
        File(dir, "revisions").listFiles()!!.single().writeText("broken")
        library.remove(next.id)
        assertTrue(File(dir, "packages/${old.sha256}.fwsc").isFile)
        assertThrows(Exception::class.java) { library.load(old.key, null, old.sha256) }
    }

    @Test fun archivedDiscoveryKeepsBuildAndFilenameWithoutQueryParameters() = withLibrary { dir, library ->
        val raw = testPackage()
        val file = FirmwareDiscovery { _, _ -> CatalogResponse(200, raw) }
            .search("https://example.org/demo.fwsc?token=redacted").files.single()
        val entry = localEntry(raw)
        library.importDiscovered(file, Catalog(listOf(entry), "", 1, true), FirmwareBuild("main", "0123456789abcdef", "test"))
        library.editRevision(entry, RevisionEdit.PIN)
        val origin = LocalLibrary(dir).archive.list().single().saved.origin!!
        assertTrue(origin.contains("demo.fwsc"))
        assertTrue(origin.contains("0123456789abcdef"))
        assertFalse(origin.contains("redacted"))
    }

    @Test fun corruptionOnDiskIsDetectedBeforeFlash() = withLibrary { directory, library ->
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw)
        File(directory, "packages/${entry.sha256}.fwsc").writeBytes(raw.clone().apply { this[1000] = 42 })
        assertThrows(IllegalArgumentException::class.java) { library.load(entry.id, null) }
    }

    @Test fun newerVersionChipSupportIsNeverGrantedToOlderLocalPackage() = withLibrary { _, library ->
        val raw = testPackage(); val old = localEntry(raw).copy(chip = "old")
        library.save(old, raw)
        val latest = old.copy(sha256 = "a".repeat(64), chip = "new", version = "2")
        val saved = library.load(old.id, Catalog(listOf(latest), "new", 10, true)).first.entry
        assertEquals("old", saved.chip)
        assertFalse(FlashChip.NEW.allows(saved))
    }

    @Test fun correctedCompatibilityForSameBytesTakesEffectEvenOffline() = withLibrary { _, library ->
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw)
        val corrected = entry.copy(chip = "old")
        assertEquals("old", library.load(entry.id, Catalog(listOf(corrected), "known", 10, false)).first.entry.chip)
    }

    @Test fun knownRemovedFirmwareIsBlockedWithoutDeletingSavedCopy() = withLibrary { _, library ->
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw)
        assertThrows(IllegalStateException::class.java) { library.load(entry.id, Catalog(emptyList(), "new", 10, false)) }
        assertEquals(1, library.list().size)
    }

    @Test fun deletingOneOfTwoEntriesWithSharedBytesKeepsOtherAndFavorites() = withLibrary { _, library ->
        val raw = testPackage(); val first = localEntry(raw); val second = first.copy(id = "second", name = "Second")
        library.save(first, raw); library.save(second, raw)
        library.saveSettings(LibrarySettings(setOf(first.id), selectedId = first.id))
        library.remove(first.id)
        assertEquals(listOf(second), library.list().map { it.entry })
        assertEquals(second.sha256, library.load(second.id, null).second.sha256)
        assertEquals(setOf(first.id), library.settings().favorites)
        assertNull(library.settings().selectedId)
    }

    @Test fun incompleteTemporaryDownloadIsIgnoredAndValidPackageSurvives() = withLibrary { directory, library ->
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw)
        File(directory, "records/interrupted.json.tmp").writeText("{partial")
        File(directory, "packages/interrupted.fwsc.tmp").writeBytes(byteArrayOf(1))
        assertEquals(listOf(entry), LocalLibrary(directory).list().map { it.entry })
        assertEquals(entry.sha256, library.load(entry.id, null).second.sha256)
    }
}
