package pl.ekim.fm1_flasher

import android.test.InstrumentationTestCase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

@Suppress("DEPRECATION")
class CatalogDatabaseTest : InstrumentationTestCase() {
    private lateinit var database: CatalogDatabase
    private lateinit var directory: File
    private lateinit var databaseName: String
    private val now = CatalogRepository.DAY * 10
    private val ranking = AndroidPopularity(PopularityCache({ null }, {}), { true }) { _, _, _, _ -> CatalogResponse(404) }

    override fun setUp() {
        super.setUp()
        databaseName = "catalog-test-${UUID.randomUUID()}.db"
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        directory = File(instrumentation.targetContext.cacheDir, databaseName).apply { mkdirs() }
    }
    override fun tearDown() {
        database.close(); instrumentation.targetContext.deleteDatabase(databaseName); directory.deleteRecursively()
        super.tearDown()
    }
    private fun json(id: String = "demo", chip: String = "new") = JSONObject().put("updated", "2026-11-14 18:01 UTC")
        .put("firmwares", JSONArray().put(JSONObject().put("id", id).put("name", "Demo").put("repo", "example/demo")
            .put("tag", "v1").put("asset", "123 2026-11-14").put("product", "FM-1_900").put("chip", chip)
            .put("sha256", FirmwarePackage.sha256(testPackage())))).toString()
    private fun response(text: String = json(), etag: String? = "v1") = CatalogResponse(200, text.toByteArray(), etag)
    private fun expectFailure(action: () -> Unit) {
        var failed = false
        try { action() } catch (_: Exception) { failed = true }
        assertTrue("Expected a rejected operation", failed)
    }

    fun testWatchesCommitWithSnapshotAndDeduplicateConcurrentRefreshes() {
        useHubOnly()
        val source = database.source(CatalogSource.HUB)
        val entry = localEntry()
        val update = entry.copy(sha256 = "b".repeat(64))
        fun commit(row: CatalogEntry) = database.commitSnapshot(source, listOf(row), "", "", now, null, null)
        commit(entry)
        database.editWatch(WatchEdit.Follow(WatchRule.from(entry, WatchScope.OFFER), entry.key))
        database.editWatch(WatchEdit.Notify(true))
        expectFailure { database.transaction { commit(update); error("simulate rollback") } }
        assertEquals(entry.sha256, database.catalog().entries.single().sha256)
        assertTrue(database.catalog().watch.events.isEmpty())
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val tasks = List(2) { executor.submit<Boolean> { commit(update) != null } }
            assertEquals(1, tasks.count { it.get(10, java.util.concurrent.TimeUnit.SECONDS) })
        } finally { executor.shutdownNow() }
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        val changed = database.catalog()
        assertEquals(update.sha256, changed.entries.single().sha256)
        assertEquals(WatchChange.REPLACED, changed.watch.events.single().change)
        val withdrawn = CatalogParser.parse(json().replace("\"name\":", "\"blocked\":true,\"name\":"), source).first.single()
        commit(withdrawn)
        assertTrue(database.catalog().removed(entry))
        assertEquals(WatchChange.BLOCKED, database.catalog().watch.events.first().change)
    }

    fun testImportsSurviveDocumentDeletionAndDatabaseReopen() {
        val library = LocalLibrary(directory, database)
        val file = File(directory, "download.fwsc")
        file.writeBytes(testPackage())
        val first = library.importFirmware(file.readBytes(), database.catalog()).entry
        val renamed = File(directory, "renamed.bin")
        assertTrue(file.renameTo(renamed))
        assertEquals(first.key, library.importFirmware(renamed.readBytes(), database.catalog()).entry.key)
        file.writeBytes(testPackage(flash = ByteArray(0x4000)))
        val second = library.importFirmware(file.readBytes(), database.catalog()).entry
        library.saveSettings(LibrarySettings(offline = true, selectedId = second.key))
        assertTrue(file.delete())
        assertTrue(renamed.delete())
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        val reopened = LocalLibrary(directory, database)
        assertEquals(second.key, reopened.settings().selectedId)
        assertEquals(2, reopened.list().size)
        for (entry in listOf(first, second)) assertEquals(entry.sha256, reopened.load(entry.key, database.catalog()).second.sha256)
    }

    fun testCompatibilityDeclarationsAreBoundToBytesAndDoNotAffectAnotherVersion() {
        val source = database.configure(null, "Package", "https://publisher.example/file.fwsc", 24, emptySet(), emptySet(), CatalogProviderType.PKG_URL)
        val raw = testPackage(); val oldHash = FirmwarePackage.sha256(raw)
        val entry = localEntry(raw).copy(id = "package", sourceId = source.id, directUrl = source.url, chip = "unknown")
        val library = LocalLibrary(directory, database); library.save(entry, raw)
        database.commitSnapshot(source, listOf(entry), "v1", "", now, null, null)
        val known = database.configure(source.id, source.name, source.url, 24, emptySet(), emptySet(), packageChips = mapOf(oldHash to "new"))
        assertEquals("new", database.downloaded().single().entry.chip)
        assertEquals(now, known.checkedAt)
        val next = updatedPackage(); val newHash = FirmwarePackage.sha256(next)
        database.commitSnapshot(known, listOf(entry.copy(sha256 = newHash, product = "FM-1_901", chip = "unknown")), "v2", "", now, null, null)
        assertEquals("unknown", database.catalog(now).knownEntries.single { it.sourceId == source.id }.chip)
        database.configure(source.id, source.name, source.url, 24, emptySet(), emptySet(), packageChips = mapOf(oldHash to "new", newHash to "old"))
        assertEquals("old", database.catalog(now).knownEntries.single { it.sourceId == source.id }.chip)
        assertEquals("new", database.downloaded().single().entry.chip)
        assertEquals(oldHash, database.downloaded().single().entry.sha256)
    }
    fun testProviderConfigurationPersistsAndRepositoryImportsReleasePackages() {
        val configured = database.configure(null, "Repository", "https://github.com/owner/repo.git", 24, emptySet(), emptySet(),
            CatalogProviderType.REPO_URL, HttpAuthMethod.BEARER, packageChips = mapOf(FirmwarePackage.sha256(testPackage()) to "old"))
        assertEquals("https://github.com/owner/repo", configured.url)
        database.setEnabled(configured.id, true)
        val raw = testPackage()
        val payload = """[{"tag_name":"v1","published_at":"2026-11-15","assets":[{"id":1,"name":"demo.fwsc","size":${raw.size},"digest":"sha256:${FirmwarePackage.sha256(raw)}","updated_at":"today"}]}]""".toByteArray()
        val repository = CatalogRepository(database, popularity = ranking, request = { source, url, headers, active ->
            assertTrue(active()); assertEquals(configured.id, source.id)
            if (url.contains("/assets/")) { assertEquals("bytes=0-1391", headers["Range"]); CatalogResponse(206, raw.copyOfRange(0, 1392)) }
            else CatalogResponse(200, payload)
        })
        val result = repository.load(now, configured.id)
        val entry = result.knownEntries.single { it.sourceId == configured.id }
        assertEquals(FirmwarePackage.sha256(raw), entry.sha256); assertEquals("old", entry.chip)
        val restored = database.source(configured.id)
        assertEquals(CatalogProviderType.REPO_URL, restored.provider)
        assertEquals(HttpAuthMethod.BEARER, restored.authMethod)
        assertTrue(restored.snapshot)
    }
    fun testClearAllDownloadsPreservesFavoritesSourcesAndRecoveryFiles() {
        val library = LocalLibrary(directory, database)
        val raw = testPackage(); val entry = localEntry(raw)
        library.save(entry, raw)
        database.saveSettings(LibrarySettings(setOf(entry.key), true, entry.key))
        val sourceCount = database.sources().size
        val backup = File(directory, "recovery/keep.bin").apply { parentFile.mkdirs(); writeText("keep") }
        library.clearDownloads()
        assertTrue(database.downloaded().isEmpty())
        assertTrue(library.list().isEmpty())
        assertEquals(setOf(entry.key), database.settings().favorites)
        assertTrue(database.settings().offline)
        assertNull(database.settings().selectedId)
        assertEquals(sourceCount, database.sources().size)
        assertEquals("keep", backup.readText())
    }
    fun testComposeBooleanBrowsePreferencesMigrateWithoutClassCast() {
        val prefs = instrumentation.targetContext.getSharedPreferences("browse", android.content.Context.MODE_PRIVATE)
        val old = prefs.all.filterKeys { it in setOf("downloaded", "favorites") }
        try {
            prefs.edit().putBoolean("downloaded", true).putBoolean("favorites", false).commit()
            database.migrate(directory)
            assertEquals("true", database.browseSettings()["downloaded"])
            assertEquals("false", database.browseSettings()["favorites"])
        } finally {
            prefs.edit().apply {
                for (key in listOf("downloaded", "favorites")) when (val value = old[key]) {
                    is Boolean -> putBoolean(key, value)
                    is String -> putString(key, value)
                    else -> remove(key)
                }
            }.commit()
        }
    }

    fun testDefaultsAndBundledSourceOptIn() {
        database.migrate(directory)
        val ids = listOf("awesome-fm1", "awesome-mvave", CatalogSource.AWESOME_TFH, CatalogSource.AWESOME_MUTANT, CatalogSource.MUTANT, "awesome-unstable", CatalogSource.MVAVE_OPEN, CatalogSource.HUB)
        assertEquals(ids, database.sources().map { it.id })
        assertEquals(listOf("awesome-fm1"), database.sources().filter { it.active }.map { it.id })
        val calls = mutableListOf<String>()
        val repository = CatalogRepository(database, popularity = ranking) { source, _ -> calls += source.id; response() }
        repository.load(now)
        assertEquals(listOf("awesome-fm1"), calls)
        database.setEnabled(CatalogSource.MVAVE_OPEN, true)
        val offers = repository.load(now + 1).entries.filter { it.sourceId == CatalogSource.MVAVE_OPEN }
        assertEquals(setOf("FM-1_8000014", "SMK-37 Pro_8000001", "SMK-37 Elite_8000001", "SMK-37 Pro_016", "SMK-37 Elite_016"), offers.map { it.product }.toSet())
        assertTrue(offers.all { repository.cached(now + 1).canDownload(it, now + 1) && it.directUrl!!.endsWith(it.sha256 + ".bin") })
        assertEquals(listOf("awesome-fm1"), calls)
    }

    private fun useHubOnly() {
        database.sources().forEach { database.setEnabled(it.id, it.id == CatalogSource.HUB) }
    }

    fun testVersionThreeAddsOpenAlongsideAnExistingPublisherSubscription() {
        val db = database.writableDatabase
        db.delete("sources", "id=?", arrayOf(CatalogSource.MVAVE_OPEN))
        val prior = database.configure(null, "My workbench", CatalogSource.mvaveOpen.url, 48, emptySet(), emptySet())
        db.version = 3
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertEquals(prior, database.source(prior.id))
        assertFalse(database.source(CatalogSource.MVAVE_OPEN).active)
        database.setEnabled(CatalogSource.MVAVE_OPEN, false)
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertFalse(database.source(CatalogSource.MVAVE_OPEN).enabled)
        database.restoreDefaults()
        assertFalse(database.source(CatalogSource.MVAVE_OPEN).enabled)
        assertEquals(prior, database.source(prior.id))
    }

    fun testMigrationKeepsLibraryOfflineFavoritesSelectionAndRequestBudget() {
        val legacy = LocalLibrary(File(directory, "library"))
        val entry = localEntry()
        legacy.save(entry, testPackage(), 42)
        legacy.saveSettings(LibrarySettings(setOf(entry.id), true, entry.id))
        File(directory, "catalog.json").writeText(json())
        File(directory, "catalog-fetched.txt").writeText(now.toString())
        File(directory, "catalog-attempt.txt").writeText((now + 1).toString())
        database.migrate(directory)
        assertEquals(LibrarySettings(setOf(entry.key), true, entry.key), database.settings())
        assertEquals(now + 1, database.source(CatalogSource.HUB).attemptedAt)
        val library = LocalLibrary(File(directory, "library"), database)
        assertEquals(entry.sha256, library.load(entry.key, database.catalog(now)).second.sha256)
        database.close(); database = CatalogDatabase(instrumentation.targetContext, databaseName)
        database.migrate(directory)
        assertEquals(1, database.downloaded().size)
        assertTrue(database.settings().offline)
        assertTrue(File(directory, "library/records").listFiles()!!.isNotEmpty())
    }

    fun testCorruptCatalogMigrationCannotBypassDailyBudget() {
        useHubOnly()
        File(directory, "catalog.json").writeText("{")
        File(directory, "catalog-fetched.txt").writeText(now.toString())
        database.migrate(directory)
        var calls = 0
        val repository = CatalogRepository(database, popularity = ranking) { _, _ -> calls++; response() }
        assertTrue(repository.load(now + 1).entries.isEmpty())
        assertEquals(0, calls)
        assertTrue(repository.load(now + CatalogRepository.DAY).fresh)
        assertEquals(1, calls)
    }

    fun testMigrationTransactionRollsBackAndCanRetry() {
        expectFailure { database.transaction { database.setting("migration", "1"); error("interrupted") } }
        assertNull(database.setting("migration"))
        database.migrate(directory)
        assertEquals("1", database.setting("migration"))
    }

    fun testInvalidSnapshotKeepsExistingEntriesAndEmptySnapshotWithdraws() {
        useHubOnly()
        var text = json()
        val repository = CatalogRepository(database, popularity = ranking) { _, _ -> response(text) }
        val catalog = repository.load(now)
        val entry = catalog.entries.single()
        val library = LocalLibrary(File(directory, "library"), database)
        library.save(entry, testPackage())
        text = "{"
        assertEquals(entry, repository.load(now + CatalogRepository.DAY).entries.single())
        assertNotNull(database.source(CatalogSource.HUB).error)
        text = "{\"updated\":\"empty\",\"firmwares\":[]}"
        val empty = repository.load(now + 2 * CatalogRepository.DAY)
        assertTrue(empty.entries.isEmpty())
        expectFailure { library.load(entry.key, empty) }
        database.setEnabled(CatalogSource.HUB, false)
        expectFailure { library.load(entry.key, database.catalog(now)) }
        assertEquals(1, library.list().size)
    }

    fun testConditionalResponseRefreshesSnapshotAndNeverInventsMissingOne() {
        useHubOnly()
        var count = 0
        val repository = CatalogRepository(database, popularity = ranking) { _, headers ->
            count++
            if (count == 1) response() else {
                assertEquals("v1", headers["If-None-Match"])
                CatalogResponse(304)
            }
        }
        repository.load(now)
        assertTrue(repository.load(now + CatalogRepository.DAY).fresh)
        database.setEnabled("awesome-fm1", true)
        CatalogRepository(database, popularity = ranking) { _, _ -> CatalogResponse(304) }.load(now + CatalogRepository.DAY, "awesome-fm1")
        assertFalse(database.source("awesome-fm1").snapshot)
        assertNotNull(database.source("awesome-fm1").error)
    }

    fun testSeparateSourcesKeepSameIdsAndPartialFailureIndependent() {
        useHubOnly()
        database.setEnabled("awesome-fm1", true)
        val repository = CatalogRepository(database, popularity = ranking) { source, _ ->
            if (source.id == CatalogSource.HUB) throw java.io.IOException("unavailable") else response()
        }
        val partial = repository.load(now)
        assertEquals("awesome-fm1", partial.entries.single().sourceId)
        assertFalse(partial.fresh)
        assertTrue(partial.canDownload(partial.entries.single(), now))
        val all = CatalogRepository(database, popularity = ranking) { _, _ -> response() }.load(now + CatalogRepository.DAY)
        assertEquals(2, all.entries.size)
        assertEquals(2, all.entries.map { it.key }.toSet().size)
    }

    fun testDisableDuringFetchDiscardsLateSnapshot() {
        useHubOnly()
        CatalogRepository(database, popularity = ranking) { source, _ ->
            database.setEnabled(source.id, false); response()
        }.load(now)
        assertFalse(database.source(CatalogSource.HUB).snapshot)
        assertFalse(database.source(CatalogSource.HUB).enabled)
    }

    fun testDeleteAndReAddRestoresIdentityLimitsAndWithdrawals() {
        val source = database.configure(null, "Custom", "https://example.org/catalog.json", 24, emptySet(), emptySet())
        database.setEnabled(source.id, true)
        CatalogRepository(database, popularity = ranking) { _, _ -> response() }.load(now, source.id)
        val entry = database.catalog(now).entries.single()
        val library = LocalLibrary(File(directory, "library"), database)
        library.save(entry, testPackage())
        CatalogRepository(database, popularity = ranking) { _, _ -> response("{\"firmwares\":[]}") }.load(now + CatalogRepository.DAY, source.id)
        database.removeSource(source.id)
        val restored = database.configure(null, "Again", source.url, 24, emptySet(), emptySet())
        assertEquals(source.id, restored.id)
        assertFalse(restored.enabled)
        assertEquals(now + CatalogRepository.DAY, restored.attemptedAt)
        expectFailure { library.load(entry.key, database.catalog(now)) }
        assertEquals(1, library.list().size)
    }

    fun testDisablingSourceHidesOffersButRetainsUsableLocalPackageAndFavorites() {
        useHubOnly()
        val entry = CatalogRepository(database, popularity = ranking) { _, _ -> response() }.load(now).entries.single()
        val library = LocalLibrary(File(directory, "library"), database)
        library.save(entry, testPackage())
        database.saveSettings(LibrarySettings(setOf(entry.key), true, entry.key))
        database.setEnabled(CatalogSource.HUB, false)
        val catalog = database.catalog(now)
        assertTrue(catalog.entries.isEmpty())
        assertEquals(entry.sha256, library.load(entry.key, catalog).second.sha256)
        assertEquals(setOf(entry.key), database.settings().favorites)
    }

    fun testPresetsAreNotResetOnReopenAndDuplicateUrlsAreRejected() {
        database.setEnabled(CatalogSource.HUB, true)
        database.setEnabled("awesome-fm1", false)
        database.close(); database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertTrue(database.source(CatalogSource.HUB).enabled)
        assertFalse(database.source("awesome-fm1").enabled)
        val s = database.configure(null, "A", "https://example.org/catalog.json", 24, emptySet(), emptySet())
        expectFailure { database.configure(null, "B", "https://EXAMPLE.ORG:443/catalog.json", 24, emptySet(), emptySet()) }
        expectFailure { database.configure(null, "Hub alias", "https://thefirmwarehub.com/catalog.json", 24, emptySet(), emptySet()) }
        database.restoreDefaults()
        assertFalse(database.source(CatalogSource.HUB).enabled)
        assertTrue(database.source("awesome-fm1").enabled)
        assertFalse(database.source(s.id).deleted)
    }
    fun testRealSQLiteFailureRollsBackTheEntireSnapshot() {
        useHubOnly()
        val repository = CatalogRepository(database, popularity = ranking) { _, _ -> response() }
        val before = repository.load(now)
        database.writableDatabase.execSQL("CREATE TRIGGER reject_catalog BEFORE INSERT ON catalog_entries BEGIN SELECT RAISE(ABORT, 'test interruption'); END")
        val after = CatalogRepository(database, popularity = ranking) { _, _ -> response(json("replacement")) }.load(now + CatalogRepository.DAY)
        assertEquals(before.entries, after.entries)
        assertTrue(after.removedKeys.isEmpty())
        assertEquals(now, database.source(CatalogSource.HUB).checkedAt)
        assertNotNull(database.source(CatalogSource.HUB).error)
    }

    fun testFailedDatabaseMigrationCanRetryWithoutLosingPackageMetadata() {
        val legacy = LocalLibrary(File(directory, "library"))
        legacy.save(localEntry(), testPackage())
        database.writableDatabase.execSQL("CREATE TRIGGER reject_local BEFORE INSERT ON downloaded_packages BEGIN SELECT RAISE(ABORT, 'test interruption'); END")
        expectFailure { database.migrate(directory) }
        assertNull(database.setting("migration"))
        assertTrue(database.downloaded().isEmpty())
        database.writableDatabase.execSQL("DROP TRIGGER reject_local")
        database.migrate(directory)
        assertEquals(1, database.downloaded().size)
        assertEquals("1", database.setting("migration"))
    }

    fun testCorruptLegacyRecordDoesNotDeleteOtherPackagesOrItsOriginalBytes() {
        val legacy = LocalLibrary(File(directory, "library"))
        legacy.save(localEntry(), testPackage())
        val bad = File(directory, "library/records/damaged.json").apply { writeText("{") }
        val orphan = File(directory, "library/packages/orphan.fwsc").apply { writeBytes(byteArrayOf(1, 2)) }
        database.migrate(directory)
        assertEquals(1, database.downloaded().size)
        assertNotNull(database.setting("migrationProblems"))
        LocalLibrary(File(directory, "library"), database).save(localEntry(), testPackage())
        assertTrue(bad.exists()); assertTrue(orphan.exists())
    }

    fun testEndpointEditsKeepOldPackageOriginAndPolicyEditsNeedRevalidation() {
        val old = database.configure(null, "Custom", "https://example.org/catalog.json", 24, emptySet(), emptySet())
        database.setEnabled(old.id, true)
        val entry = CatalogRepository(database, popularity = ranking) { _, _ -> response() }.load(now, old.id).entries.single()
        val library = LocalLibrary(File(directory, "library"), database)
        library.save(entry, testPackage())
        val changedPolicy = database.configure(old.id, "Custom", old.url, 24, setOf("https://example.org/files/"), emptySet())
        assertFalse(changedPolicy.fresh(now)); assertNull(changedPolicy.etag)
        assertFalse(changedPolicy.due(now + 1))
        val moved = database.configure(old.id, "Custom", "https://example.net/catalog.json", 24, emptySet(), emptySet())
        assertNotSame(old.id, moved.id); assertTrue(database.source(old.id).deleted)
        assertEquals(old.id, library.list().single().entry.sourceId)
        assertEquals(entry.sha256, library.load(entry.key, database.catalog(now)).second.sha256)
    }

    fun testSharedBytesAreRetainedUntilTheLastLocalReferenceIsRemoved() {
        val library = LocalLibrary(File(directory, "library"), database)
        val one = localEntry(); val two = one.copy(sourceId = "awesome-fm1")
        library.save(one, testPackage()); library.save(two, testPackage())
        library.remove(one.key)
        assertEquals(two.sha256, library.load(two.key, null).second.sha256)
        library.remove(two.key)
        assertFalse(File(directory, "library/packages/${one.sha256}.fwsc").exists())
    }

    fun testRetryAfterAndReenableCannotResetSourceRequestBudget() {
        useHubOnly()
        var calls = 0
        val repository = CatalogRepository(database, popularity = ranking) { _, _ -> calls++; CatalogResponse(429, retryAfter = "172800") }
        repository.load(now)
        database.setEnabled(CatalogSource.HUB, false); database.setEnabled(CatalogSource.HUB, true)
        repository.load(now + CatalogRepository.DAY)
        assertEquals(1, calls)
        repository.load(now + 2 * CatalogRepository.DAY)
        assertEquals(2, calls)
    }

    fun testVersionOneUpgradeRenamesOnlyTheBuiltInSourceAndPreservesItsState() {
        val id = CatalogSource.awesome.id
        val original = CatalogSource.awesome.copy(name = "awesome-fm1", enabled = true, revision = 9,
            intervalHours = 48, attemptedAt = now, nextAttemptAt = now + 48 * CatalogSource.HOUR,
            snapshot = true, checkedAt = now, etag = "preserved", error = "previous error")
        database.putSource(original)
        val custom = database.configure(null, "awesome-fm1", "https://example.org/catalog.json", 24, emptySet(), emptySet())
        val entry = localEntry().copy(sourceId = id)
        val library = LocalLibrary(File(directory, "library"), database)
        library.save(entry, testPackage())
        database.saveSettings(LibrarySettings(setOf(entry.key), true, entry.key))
        database.writableDatabase.version = 1
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertEquals(original.copy(name = "Awesome FM-1"), database.source(id))
        assertEquals(custom, database.source(custom.id))
        assertEquals(LibrarySettings(setOf(entry.key), true, entry.key), database.settings())
        assertEquals(entry.sha256, LocalLibrary(File(directory, "library"), database).load(entry.key, null).second.sha256)
        assertEquals(10, database.readableDatabase.version)
    }


    fun testSourceOrderSurvivesReopen() {
        database.setEnabled("awesome-mvave", true)
        val initial = database.sources()
        val first = initial[0]
        val second = initial[1]
        for (source in listOf(first, second)) database.commitSnapshot(source,
            listOf(localEntry().copy(sourceId = source.id)), "today", "", now, null, null)
        database.setting("offline", "true")
        fun winner() = CatalogBrowser.results(database.catalog(now), emptyList(), emptySet(), BrowseFilters(), LibraryTab.CATALOG)
            .rows.single().primary.sourceId
        assertEquals(first.id, winner())
        database.moveSource(second.id, -1)
        database.moveSource(second.id, -1)
        assertEquals(second.id, winner())
        val custom = database.configure(null, "Added", "https://example.org/new.json", 24, emptySet(), emptySet())
        database.moveSource(custom.id, -1)
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertEquals(second.id, winner())
        assertEquals(second.revision, database.source(second.id).revision)
        assertEquals(custom.id, database.sources().filterNot { it.deleted }.dropLast(1).last().id)
        database.removeSource(custom.id)
        assertFalse(database.setting("source_order").orEmpty().contains(custom.id))
        database.setting("source_order", JSONArray(listOf(second.id, "missing", second.id)).toString())
        assertEquals(initial.size, database.sources().filterNot { it.deleted }.distinctBy { it.id }.size)
        assertEquals(second.id, winner())
        database.restoreDefaults()
        assertEquals(first.id, winner())
        database.setting("source_order", "invalid")
        assertEquals(first.id, winner())
    }

    fun testV6UpgradePreservesCustomMutant() {
        val db = database.writableDatabase
        db.delete("sources", "id=?", arrayOf("mutant-cloud"))
        val custom = database.configure(null, "Private settings", "https://mutant.cloud/catalog.json", 48,
            emptySet(), emptySet(), authMethod = HttpAuthMethod.BEARER)
        val entry = localEntry().copy(sourceId = custom.id)
        database.commitSnapshot(custom, listOf(entry), "today", "", now, null, null)
        LocalLibrary(directory, database).save(entry, testPackage())
        val settings = LibrarySettings(setOf(entry.key), true, entry.key)
        database.saveSettings(settings)
        val saved = database.source(custom.id)
        database.setting("source_order", JSONArray(listOf(custom.id)).toString())
        db.version = 6
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertEquals(saved, database.sources().first())
        assertEquals(settings, database.settings())
        assertEquals(entry.sha256, LocalLibrary(directory, database).load(entry.key, null).second.sha256)
        assertEquals(1, database.catalog().knownEntries.size)
        assertFalse(database.source("mutant-cloud").enabled)
        assertEquals(10, database.readableDatabase.version)
    }

    fun testV7UpgradeAddsOptionalAwesomeMutantAndKeepsDirectSourceChoice() {
        val db = database.writableDatabase
        db.delete("sources", "id=?", arrayOf(CatalogSource.AWESOME_MUTANT))
        database.setEnabled(CatalogSource.MUTANT, true)
        val direct = database.source(CatalogSource.MUTANT)
        db.version = 7
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertFalse(database.source(CatalogSource.AWESOME_MUTANT).enabled)
        assertEquals(direct, database.source(CatalogSource.MUTANT))
    }

    fun testV9UpgradeConsolidatesOnlyUntouchedDefaults() {
        for (id in listOf("awesome-mvave", CatalogSource.AWESOME_TFH, CatalogSource.AWESOME_MUTANT)) {
            database.putSource(database.source(id).copy(enabled = true, checkedAt = now))
        }
        database.writableDatabase.version = 9
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertEquals("awesome-fm1", database.sources().single { it.active }.id)
        assertEquals(now, database.source(CatalogSource.AWESOME_TFH).checkedAt)
    }

    fun testV8UpgradeRenamesOnlyAwesomeMutantAndKeepsSourceSettings() {
        val mirror = database.source(CatalogSource.AWESOME_MUTANT).copy(
            name = "Awesome FM-1 Mutant Cloud", enabled = false, revision = 3, intervalHours = 48)
        val direct = database.source(CatalogSource.MUTANT).copy(revision = 2, artworkScopes = emptySet())
        database.putSource(mirror)
        database.putSource(direct)
        val custom = database.configure(null, mirror.name, "https://example.org/catalog.json", 24, emptySet(), emptySet())
        database.writableDatabase.version = 8
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertEquals(mirror.copy(name = "Awesome Mutant"), database.source(mirror.id))
        assertEquals(custom, database.source(custom.id))
        assertEquals(direct, database.source(direct.id))
    }

    fun testV8UpgradeAddsPreviewScopeForUntouchedDirectSource() {
        val direct = database.source(CatalogSource.MUTANT)
        database.putSource(direct.copy(artworkScopes = emptySet()))
        database.writableDatabase.version = 8
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertEquals(direct, database.source(direct.id))
    }

    fun testMutantBadRefreshKeepsPreviousSnapshot() {
        val id = CatalogSource.MUTANT
        database.setEnabled(id, true)
        val valid = JSONObject(json()).put("count", 1)
        valid.getJSONArray("firmwares").getJSONObject(0).put("size", 1000)
            .put("pkg", "https://github.com/example/demo/releases/download/v1/demo.fwsc")
        val repository = CatalogRepository(database, popularity = ranking) { _, _ -> response(valid.toString()) }
        val original = repository.load(now, id).entries.single()
        valid.put("count", 2)
        assertEquals(original, repository.load(now + CatalogRepository.DAY, id).entries.single())
        assertNotNull(database.source(id).error)
        val malformed = JSONObject(valid.getJSONArray("firmwares").getJSONObject(0).toString())
            .put("source", "https://github.com/acme/demo%20test/blob/${"a".repeat(40)}/demo.fwsc")
        valid.put("count", 1).put("stock", malformed)
        assertEquals(original, repository.load(now + 2 * CatalogRepository.DAY, id).entries.single())
        assertNotNull(database.source(id).error)
        assertEquals(now, database.source(id).checkedAt)
    }

    fun testMutantOptInAndPriorityOffline() {
        val calls = mutableListOf<String>()
        val id = CatalogSource.MUTANT
        val mutant = JSONObject(json("alias")).put("count", 2)
        mutant.getJSONArray("firmwares").getJSONObject(0).put("size", 1000)
            .put("pkg", "https://github.com/example/demo/releases/download/v1/demo.fwsc")
        val unsupported = JSONObject(mutant.getJSONArray("firmwares").getJSONObject(0).toString())
            .put("id", "unrelated").put("product", "MKE-P37_900")
        mutant.getJSONArray("firmwares").put(unsupported)
        val repository = CatalogRepository(database, popularity = ranking) { source, _ ->
            calls += source.id
            if (source.isMutantCloud) response(mutant.toString()) else response()
        }
        fun results(source: String? = null) = CatalogBrowser.results(database.catalog(now), emptyList(),
            emptySet(), BrowseFilters(sourceId = source), LibraryTab.CATALOG)
        repository.load(now)
        assertEquals(listOf(CatalogSource.awesome.id), calls)
        database.setEnabled(id, true)
        repository.load(now + 1)
        val expectedSources = listOf(CatalogSource.awesome.id, id)
        assertEquals(expectedSources, calls)
        assertEquals(1, results().totalInTab)
        assertEquals(expectedSources, results().rows.single().offers.map { it.sourceId })
        assertEquals(id, results(id).rows.single().primary.sourceId)
        database.setting("offline", "true")
        repeat(database.sources().indexOfFirst { it.id == id }) { database.moveSource(id, -1) }
        database.close()
        database = CatalogDatabase(instrumentation.targetContext, databaseName)
        assertTrue(database.settings().offline)
        assertEquals(1, database.source(id).entryCount)
        assertEquals(CatalogExclusions(1, 0), database.source(id).excluded)
        assertFalse(database.catalog().knownEntries.any { it.product == "MKE-P37_900" })
        assertEquals(id, results().rows.single().primary.sourceId)
        database.setEnabled(id, false)
        assertEquals(1, results().totalInTab)
        assertTrue(results(id).rows.isEmpty())
        assertEquals(CatalogSource.awesome.id, results().rows.single().primary.sourceId)
        assertEquals(expectedSources, calls)
    }
}
