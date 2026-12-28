package pl.ekim.fm1_flasher

import kotlin.test.*

class FirmwareRepositoryTest {
    private class Storage : AppStorage {
        val files = mutableMapOf<String, ByteArray>()
        var failingPath: String? = null
        override fun read(path: String, limit: Int): ByteArray? = files[path]?.also { check(it.size <= limit) }?.copyOf()
        override fun write(path: String, bytes: ByteArray) { check(path != failingPath); files[path] = bytes.copyOf() }
        override fun remove(path: String) { files.remove(path) }
        override fun size(path: String) = files[path]?.size?.toLong()
        override fun list(path: String) = files.keys.filter { it.startsWith("$path/") && '/' !in it.removePrefix("$path/") }.map { it.removePrefix("$path/") }
    }
    private val raw = testPackage()
    private val hash = FirmwarePackage.sha256(raw)
    private fun entry(id: String = "demo") = CatalogEntry(id, "Demo", "Author", "Description", "1", "author/demo", "v1", "123", hash, "FM-1_900", "new", false)
    private fun catalog(id: String = "demo") = """{"firmwares":[{"id":"$id","name":"Demo","repo":"author/demo","sha256":"$hash","product":"FM-1_900","tag":"v1","asset":"123 demo.fwsc","chip":"new"}]}"""
    private fun repo(storage: Storage, fetch: (String) -> ByteArray = { error("Network unexpected: $it") }, clock: () -> Long = { FirmwareRepository.DAY * 3 }) = FirmwareRepository(storage, object : HttpClient {
        override fun get(url: String, limit: Int, artworkOnly: Boolean) = fetch(url).also { require(it.size <= limit) }
    }, clock)
    private fun instrumentSet() = InstrumentSet("a".repeat(32), 1, "Stage", "🎹", "Blue",
        LocalPackage(entry(), 1, raw.size.toLong()))

    @Test fun setRevisionsKeepIndependentProfileContentsAndRejectStaleEdits() {
        val storage = Storage()
        val store = InstrumentSetStore(storage)
        val control = panelLayout(InstrumentModel.FM1).first().control
        val mapping = mutableMapOf(control to PanelBinding(control.types().first(), 1))
        val profile = PanelMidiProfile(InstrumentModel.FM1, "Demo", "900", "Pads", mapping)
        val set = instrumentSet().copy(profile = profile)
        store.edit(set, false)
        mapping[control] = mapping.getValue(control).copy(channel = 2)
        val second = set.copy(revision = 2)
        store.edit(second, false)
        val rows = InstrumentSetStore(storage).list()
        assertEquals(1, rows.first().profile!!.bindings.getValue(control).channel)
        assertEquals(second, rows.last())
        assertNotEquals(rows.first().profileHash, rows.last().profileHash)
        assertFails { store.edit(second, false) }
        assertFails { store.edit(rows.first(), true) }
        assertFails { set.copy(profile = profile.copy(version = "901")).validate() }
        storage.failingPath = "library/instrument-sets.json"
        assertFails { store.edit(second, true) }
        assertEquals(rows, store.list())
    }

    @Test fun allSetRevisionsRetainExactFilesWithoutChangingManualPins() {
        val storage = Storage()
        var time = 0L
        val repo = repo(storage, clock = { ++time })
        repo.save(entry(), raw)
        val first = instrumentSet()
        repo.archive.sets.edit(first, false)
        for (number in 901..905) {
            val file = testPackage(product = "FM-1_$number")
            repo.save(entry().copy(product = "FM-1_$number", sha256 = FirmwarePackage.sha256(file)), file)
        }
        val latest = first.copy(revision = 2, saved = repo.list().single())
        repo.archive.sets.edit(latest, false)
        repo.editRevision(latest.entry, RevisionEdit.PIN)
        repo.clearDownloads()
        assertContentEquals(raw, repo.analysisFile(first.entry).data)
        assertFails { repo.editRevision(first.entry, RevisionEdit.DELETE) }
        repo.archive.sets.edit(repo.archive.sets.list().last(), true)
        repo.clearDownloads()
        assertTrue(repo.archive.list().single { it.entry == latest.entry }.pinned)
        assertFalse(hash in repo.archive.retained())
        assertFails { repo.analysisFile(first.entry) }
    }

    @Test fun corruptSetStopsCleanupAndEdits() {
        val storage = Storage()
        val repo = repo(storage)
        repo.save(entry(), raw)
        repo.archive.sets.edit(instrumentSet(), false)
        val path = "library/instrument-sets.json"
        storage.files[path] = storage.files.getValue(path).decodeToString().replace("Stage", "Other").encodeToByteArray()
        assertFails { repo.clearDownloads() }
        assertFails { repo.archive.sets.edit(instrumentSet(), false) }
        assertContentEquals(raw, repo.analysisFile(entry()).data)
    }

    @Test fun setBanksAreBoundToFormatDigestAndUniqueSlots() {
        val store = InstrumentSetStore(Storage())
        val base = instrumentSet()
        val bank = SetBank("file", "Scene", "b".repeat(64), "DX7", 0, 1)
        assertFails { base.copy(banks = listOf(bank)).validate() }
        val set = base.copy(saved = base.saved.copy(entry = entry().copy(product = "FM-1_016")), banks = listOf(bank))
        store.edit(set, false)
        assertEquals(set, store.list().single())
        assertEquals(setOf("file"), store.protectedBanks())
        assertFails { set.copy(banks = listOf(bank, bank.copy(id = "copy"))).validate() }
        assertFails { set.copy(banks = listOf(bank.copy(slot = 4))).validate() }
        val sound = SetBank(hash, "Scene", hash, "INFEKT", 3, 5)
        val pack = FirmwareSounds.INFEKT
        assertFalse(sound.compatible(entry().copy(product = pack.product)))
        assertTrue(sound.compatible(entry().copy(product = pack.product, sha256 = pack.firmwareHash)))
    }

    @Test fun setNeedsFreshReadingFromSameConnectionAndConfirmedRestart() {
        val item = instrumentSet()
        val endpoint = Endpoint(1, "port", 1)
        val device = FleetDevice("id", "alias", endpoint = endpoint, identity = item.identity)
        val log = InspectionLog().midi(device, 10)
        fun checkDevice(d: FleetDevice = device, after: Long = 9, jobs: List<FlashJob> = emptyList()) =
            item.readiness(d, log, after, jobs)
        assertEquals(SetReadiness.VERSION, checkDevice())
        assertEquals(SetReadiness.CONNECT, checkDevice(after = 10))
        assertEquals(SetReadiness.CONNECT, checkDevice(device.copy(endpoint = endpoint.copy(generation = 2))))
        assertEquals(SetReadiness.CONNECT, checkDevice(device.copy(id = "swap")))
        val job = FlashJob("j", "id", "", endpoint, item.entry.key, hash, "", "", item.identity,
            FlashChip.NEW, JobOutcome.CONFIRMED, updatedAt = 8)
        assertEquals(SetReadiness.BLOCKED, checkDevice(jobs = listOf(job.copy(updatedAt = 11))))
        assertEquals(SetReadiness.CHANGE, checkDevice(jobs = listOf(job.copy(hash = "c".repeat(64)))))
        assertEquals(SetReadiness.UNCONFIRMED, checkDevice(jobs = listOf(job.copy(outcome = JobOutcome.UNCONFIRMED))))
    }

    @Test fun previousRevisionRemainsAvailableOfflineByExactHash() {
        val storage = Storage()
        val repo = repo(storage)
        repo.save(entry(), raw)
        val newer = testPackage(product = "FM-1_901")
        val next = entry().copy(product = "FM-1_901", sha256 = FirmwarePackage.sha256(newer))
        repo.save(next, newer)
        val reopened = repo(storage)
        assertEquals(next, reopened.list().single().entry)
        assertEquals(hash, reopened.load(entry().key, null, hash).second.sha256)
        assertContentEquals(raw, reopened.analysisFile(entry()).data)
        assertFails { reopened.load(entry().key, null, "f".repeat(64)) }
        reopened.clearDownloads()
        assertEquals(hash, reopened.load(entry().key, null, hash).second.sha256)
        reopened.editRevision(entry(), RevisionEdit.DELETE)
        assertFails { reopened.load(entry().key, null, hash) }
    }

    @Test fun failedArchiveCommitKeepsCurrentAndPinnedRevisionsSurviveRotation() {
        val storage = Storage()
        var time = 0L
        val repo = repo(storage, clock = { ++time })
        fun save(n: Int): CatalogEntry {
            val data = testPackage(product = "FM-1_$n")
            val file = entry().copy(product = "FM-1_$n", sha256 = FirmwarePackage.sha256(data))
            repo.save(file, data)
            return file
        }
        val first = save(900)
        val keyHash = FirmwarePackage.sha256(first.key.encodeToByteArray())
        storage.failingPath = "library/revisions/$keyHash-${first.sha256}.json"
        assertFails { save(901) }
        assertEquals(first, repo.load(first.key, null).first.entry)
        storage.failingPath = null
        repo.editRevision(first, RevisionEdit.PIN)
        val expired = save(901)
        val older = save(902)
        val recent = save(903)
        save(904)
        assertEquals(setOf(first, older, recent), repo.archive.list().map { it.entry }.toSet())
        assertFails { repo.load(expired.key, null, expired.sha256) }
        val withdrawn = Catalog(emptyList(), "", 0, false, removedKeys = setOf(first.key))
        assertFails { repo.load(first.key, withdrawn, first.sha256) }
        assertFails { matchingFirmware(PickedFile("demo.fwsc", raw), expired.sha256) }
        val path = "library/packages/${first.sha256}.fwsc"
        storage.files[path] = storage.files.getValue(path).copyOf().apply { this[1000]++ }
        assertFails { repo.load(first.key, null, first.sha256) }
    }

    @Test fun analyzerRejectsReplacedOrTamperedLibraryFilesWithoutNetwork() {
        val storage = Storage()
        val repo = repo(storage)
        repo.save(entry(), raw)
        assertContentEquals(raw, repo.analysisFile(entry()).data)
        assertFails { repo.analysisFile(entry().copy(sha256 = "1".repeat(64))) }
        storage.files["library/packages/$hash.fwsc"] = testPackage(product = "FM-1_901")
        assertFails { repo.analysisFile(entry()) }
    }

    @Test fun bulkClearKeepsFavoritesAndRecoveryButDeletesEvenUnreadableRecords() {
        val storage = Storage(); val repo = repo(storage)
        repo.save(entry(), raw); repo.saveSettings(LibrarySettings(setOf("demo"), true, "demo"))
        storage.files["library/records/broken.json"] = "broken".encodeToByteArray()
        storage.files["library/packages/orphan.fwsc"] = "broken".encodeToByteArray()
        storage.files["recovery/backup"] = "keep".encodeToByteArray()
        repo.clearDownloads()
        assertTrue(repo.list().isEmpty())
        assertTrue(storage.list("library/packages").isEmpty())
        assertEquals(LibrarySettings(setOf("demo"), true, null), repo.settings())
        assertEquals("keep", storage.files.getValue("recovery/backup").decodeToString())
    }
    @Test fun dailyBudgetSurvivesFailedFetchAndProcessRestart() {
        val storage = Storage(); var calls = 0; var now = FirmwareRepository.DAY * 3
        val first = repo(storage, { calls++; error("Offline") }, { now })
        assertFails { first.refresh() }; assertEquals(1, calls)
        val second = repo(storage, { calls++; catalog().encodeToByteArray() }, { now })
        assertFails { second.refresh() }; assertEquals(1, calls)
        now += FirmwareRepository.DAY
        assertTrue(second.refresh().fresh); assertEquals(2, calls)
        assertTrue(second.refresh().fresh); assertEquals(2, calls)
    }
    @Test fun corruptCatalogBlocksLocalFlashUntilRepairedWithoutExtraDailyFetch() {
        val storage = Storage(); val repo = repo(storage, { catalog().encodeToByteArray() })
        repo.refresh(); repo.save(entry(), raw)
        storage.files["catalog.json"] = "{".encodeToByteArray()
        assertFails { repo.load("demo") }
        assertFails { repo.refresh() }
        assertTrue(storage.files.keys.any { it.endsWith(".fwsc") })
    }
    @Test fun libraryRetainsMetadataFormatAndChecksBytesOnEveryLoad() {
        val storage = Storage(); val repo = repo(storage)
        repo.save(entry(), raw)
        assertEquals(entry(), repo.list().single().entry)
        assertEquals(hash, repo.load("demo").second.sha256)
        val record = storage.files.keys.single { it.startsWith("library/records/") }
        assertEquals("library/records/${FirmwarePackage.sha256("demo".encodeToByteArray())}.json", record)
        val path = "library/packages/$hash.fwsc"
        storage.files[path]!![1000] = (storage.files[path]!![1000].toInt() xor 1).toByte()
        assertFails { repo.load("demo") }
    }
    @Test fun browserInstallerSurvivesCatalogParsingAndLocalStorage() {
        val url = "https://example.org/install/?lang=en#setup"
        val body = catalog().replace("\"name\":\"Demo\"", "\"name\":\"Demo\",\"install\":\"$url\"")
        val entry = CatalogCodec.parse(body).first.single()
        assertEquals(url, entry.installerUrl)
        val repo = repo(Storage())
        repo.save(entry, raw)
        assertEquals(url, repo.list().single().entry.installerUrl)
    }

    @Test fun failedUpdateKeepsPreviousRecordAndPackage() {
        val storage = Storage(); val repo = repo(storage); val old = entry()
        repo.save(old, raw)
        val metadata = storage.files.keys.single { it.startsWith("library/records/") }
        storage.failingPath = metadata
        assertFails { repo.save(old.copy(version = "2"), raw) }
        assertEquals("1", repo.load("demo").first.entry.version)
    }
    @Test fun corruptSettingsKeepPackagesResetSelectionAndEnableOffline() {
        val storage = Storage(); val repo = repo(storage)
        repo.save(entry(), raw); storage.files["library/settings.json"] = "{broken".encodeToByteArray()
        assertEquals(LibrarySettings(offline = true), repo.settings()); assertTrue(repo.settingsRepaired)
        assertTrue(storage.files.containsKey("library/settings.invalid")); assertEquals(1, repo.list().size)
    }
    @Test fun missingPackageIsNotListedAndReportsProblem() {
        val storage = Storage(); val repo = repo(storage)
        repo.save(entry(), raw); storage.remove("library/packages/$hash.fwsc")
        assertTrue(repo.list().isEmpty()); assertEquals(1, repo.problems.size)
    }
    @Test fun withdrawnPackageBlocksOfflineLoad() {
        val storage = Storage()
        val repo = repo(storage, { catalog("other").replace("author/demo", "another/publisher").encodeToByteArray() })
        repo.save(entry(), raw); repo.refresh()
        assertFails { repo.load("demo") }
    }
    @Test fun sameBinaryWithRenamedOfferReusesTheSavedKeyOffline() {
        val storage = Storage()
        val saved = entry()
        repo(storage).save(saved, raw)
        val updated = entry("renamed").copy(name = "Renamed")
        val catalog = Catalog(listOf(updated), "", 1, true,
            knownEntries = listOf(saved, updated), removedKeys = setOf(saved.key))
        val reopened = repo(storage)
        val (local, image) = reopened.load(saved.key, catalog, hash)
        assertEquals(updated.copy(id = saved.id), local.entry)
        assertEquals(hash, image.sha256)
        assertEquals(saved, reopened.list().single().entry)
        assertContentEquals(raw, reopened.analysisFile(local.entry).data)
    }
    @Test fun parserBoundsAndArtworkOriginApplyBeforeUse() {
        assertFails { CatalogCodec.parse("[".repeat(33) + "]".repeat(33)) }
        assertFalse(allowedUrl("https://thefirmwarehub.com.evil.test/image.png", true))
        assertFalse(allowedUrl("https://user@thefirmwarehub.com/image.png", true))
        assertFalse(allowedUrl("https://thefirmwarehub.com:8443/image.png", true))
        assertFalse(allowedUrl("http://thefirmwarehub.com/image.png", true))
        assertTrue(allowedUrl("https://thefirmwarehub.com/card.png", true))
    }
    @Test fun downloadResolvesUniqueAuthorAssetAndValidatesBeforeSaving() {
        val storage = Storage(); val requested = mutableListOf<String>()
        val repo = repo(storage, { url -> requested += url; when {
            url.endsWith("catalog.json") -> catalog().encodeToByteArray()
            url.contains("api.github.com") -> """{"assets":[{"id":123,"name":"demo.fwsc","browser_download_url":"https://github.com/author/demo/releases/download/v1/demo.fwsc"}]}""".encodeToByteArray()
            else -> raw
        } })
        repo.download(repo.refresh().entries.single())
        assertEquals(hash, repo.load("demo").second.sha256)
        assertEquals(3, requested.size)
        assertTrue(requested.none { it.contains("mirror") })
    }
}
