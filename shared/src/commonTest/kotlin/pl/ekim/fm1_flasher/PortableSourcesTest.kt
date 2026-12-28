package pl.ekim.fm1_flasher

import kotlin.io.encoding.Base64
import kotlin.test.*

class PortableSourcesTest {
    private val files = mutableMapOf<String, ByteArray>()
    private val storage = object : AppStorage {
        override fun read(path: String, limit: Int) = files[path]?.also { check(it.size <= limit) }
        override fun write(path: String, bytes: ByteArray) { files[path] = bytes }
        override fun remove(path: String) { files.remove(path) }
        override fun size(path: String) = files[path]?.size?.toLong()
        override fun list(path: String) = files.keys.filter { it.startsWith("$path/") }.map { it.substringAfterLast('/') }
    }
    private val requests = mutableListOf<String>()
    private val network = mutableMapOf<String, ByteArray>()
    private val raw = testPackage()
    private val hash = FirmwarePackage.sha256(raw)
    private var time = FirmwareRepository.DAY * 5
    private val url = "https://example.org/catalog.json"
    private val pkg = "https://example.org/pkg/demo.fwsc"
    private val json = """{"firmwares":[{"id":"demo","name":"Example","sha256":"$hash","product":"FM-1_900","chip":"new","pkg":"pkg/demo.fwsc","card":"/cover.png"}]}""".encodeToByteArray()
    private fun repository() = FirmwareRepository(storage, object : HttpClient {
        override fun get(url: String, limit: Int, artworkOnly: Boolean): ByteArray {
            requests += url
            return network.getValue(url).also { check(it.size <= limit) }
        }
    }, { time }, multiSource = true)

    @Test fun danZaiInstallersUseOnlyTheFirmwareAndPersistVerifiedPackages() {
        val catalog = CatalogSource.awesome
        val data = Base64.encode(raw)
        val placeholder = "data:application/octet-stream;base64,AAAA"
        val meta = """"product":"FM-1_900","version":"1.0","boot":{"pkg":"$placeholder"},"res":"$placeholder""""
        val pages = mapOf(
            "streets" to """const meta = {$meta,"pkg":"data:application/octet-stream;base64,$data"};""",
            "sampla" to """const FW_B64 = "$data"; const meta = {$meta,"sha256":"$hash"};""",
            "steppa" to """<script type="text/plain" id="fw-data">
                $data
                </script><script>const meta = {$meta};</script>""",
        )
        val rows = pages.map { (slug, body) ->
            val file = if (slug == "steppa") "install/" else "${slug.uppercase()}-1.0-Installer.html"
            val url = "https://danzaimusic.com/firmware/$slug/$file"
            network[url] = """<script id="v15-data">AAAA</script>$body""".encodeToByteArray()
            """{"id":"danzai-$slug","name":"$slug","author":"DanZai","version":"1.0","install":"$url",
                "pkg":null,"product":"FM-1_900","sha256":"$hash"}"""
        }
        network[catalog.url] = """{"firmwares":[${rows.joinToString()}]}""".encodeToByteArray()
        val snapshot = repository().refresh()
        assertEquals(3, snapshot.entries.size)
        assertFalse(requests.any { it.startsWith("https://danzaimusic.com/") })
        val repo = repository()
        for (entry in repo.cached()!!.entries) {
            assertTrue(snapshot.canDownload(entry, time))
            repo.download(entry)
            assertEquals(entry.installerUrl, requests.last())
            assertEquals(hash, repo.load(entry.key).second.sha256)
            assertEquals("unknown", repo.load(entry.key).first.entry.chip)
        }
    }

    @Test fun defaultsAndIndependentSnapshotsSurviveOfflineRestart() {
        val repo = repository()
        val defaults = CatalogSource.androidDefaults(8).filter { it.active }
        assertEquals(listOf("awesome-fm1"), defaults.map { it.id })
        assertEquals(defaults.map { it.id }, repo.cached()!!.sources.filter { it.active }.map { it.id })
        network[defaults.first().url] = json
        val catalog = repo.refresh()
        assertEquals(defaults.map { it.url }, requests.filterNot { it == PopularityIndex.URL })
        val entry = catalog.entries.single()
        assertEquals("awesome-fm1/demo", entry.key)
        assertTrue(catalog.canDownload(entry, time))
        time += FirmwareRepository.DAY
        network.clear()
        assertEquals(entry, repo.refresh().entries.single())
        assertFalse(repository().cached()!!.canDownload(entry, time))
        repo.saveSettings(LibrarySettings(offline = true))
        val before = requests.size
        assertFails { repository().refresh() }
        assertEquals(before, requests.size)
    }

    @Test fun watchedOffersSurviveErrorsRestartAndOfflineReadingWithoutDownloading() {
        val repo = repository()
        val id = repo.saveSource("", "Example", url, 8, emptySet(), emptySet(), CatalogProviderType.JSON_URL, emptyMap())
        repo.enableSource(id, true)
        network[url] = json
        val entry = repo.checkSource(id, false).entries.single { it.sourceId == id }
        repo.editWatch(WatchEdit.Follow(WatchRule.from(entry, WatchScope.OFFER), entry.key))
        repo.saveSettings(LibrarySettings(selectedId = entry.key, favorites = setOf(entry.key)))
        time += FirmwareRepository.DAY
        network.remove(url)
        val failed = repo.checkSource(id, false)
        assertTrue(failed.watch.events.isEmpty())
        assertNotNull(failed.source(entry)?.error)
        time += FirmwareRepository.DAY
        network[url] = json.decodeToString().replace(hash, "b".repeat(64)).encodeToByteArray()
        val event = repo.checkSource(id, false).watch.events.single()
        assertEquals(WatchChange.REPLACED, event.change)
        time += FirmwareRepository.DAY
        network[url] = json.decodeToString().replace("{\"id\"", "{\"withdrawn\":true,\"id\"").encodeToByteArray()
        assertEquals(WatchChange.BLOCKED, repo.checkSource(id, false).watch.events.first().change)
        repo.saveSettings(repo.settings().copy(offline = true))
        val reopened = repository()
        val count = requests.size
        assertFails { reopened.refresh() }
        reopened.editWatch(WatchEdit.Read(event.id))
        assertEquals(1, repository().cached()!!.watch.unread)
        assertTrue(reopened.cached()!!.removed(entry))
        assertEquals(entry.key, reopened.settings().selectedId)
        assertEquals(setOf(entry.key), reopened.settings().favorites)
        assertEquals(count, requests.size)
        assertFalse(pkg in requests)
    }

    @Test fun androidSourceEditsProtectThePreviousSelection() {
        val old = CatalogSource.androidDefaults(8).take(4).map { it.copy(enabled = true) }
        assertTrue(CatalogSource.usesPreviousDefaults(old))
        assertFalse(CatalogSource.usesPreviousDefaults(old.dropLast(1) + old.last().copy(revision = 1)))
    }

    @Test fun previousDefaultsMigrateOnceAndManualChoicesSurviveRestart() {
        val path = "library/sources-v1.json"
        val repo = repository()
        val mirrors = listOf("awesome-mvave", CatalogSource.AWESOME_TFH, CatalogSource.AWESOME_MUTANT)
        mirrors.forEach { repo.enableSource(it, true) }
        val saved = files.getValue(path).decodeToString()
        files[path] = saved.replace("\"presetVersion\":2,", "").encodeToByteArray()
        val migrated = repository()
        assertEquals("awesome-fm1", migrated.cached()!!.sources.single { it.active }.id)
        mirrors.forEach { migrated.enableSource(it, true) }
        assertEquals(4, repository().cached()!!.sources.count { it.active })
        migrated.enableSource("awesome-fm1", false)
        files[path] = files.getValue(path).decodeToString().replace("\"presetVersion\":2,", "").encodeToByteArray()
        assertEquals(mirrors, repository().cached()!!.sources.filter { it.active }.map { it.id })
    }

    @Test fun sourcePrioritySurvivesRestartAndRestoresPresetOrder() {
        val repo = repository()
        val initial = repo.cached()!!.sources.map { it.id }
        val id = CatalogSource.AWESOME_MUTANT
        repo.moveSource(id, -1)
        val moved = repository().cached()!!.sources.map { it.id }
        assertEquals(initial.indexOf(id) - 1, moved.indexOf(id))
        repository().restoreSources()
        assertEquals(initial, repository().cached()!!.sources.map { it.id })
    }

    @Test fun mutantPreservesValidSnapshotAndCountsExcludedPackages() {
        val repo = repository()
        val source = repo.cached()!!.sources.single { it.id == CatalogSource.AWESOME_MUTANT }
        assertEquals("Awesome Mutant", source.name)
        repo.enableSource(source.id, true)
        val row = """{"id":"demo","name":"Demo","repo":"demo/audio","product":"FM-1_900","size":1000,"sha256":"$hash","pkg":"https://github.com/demo/audio/releases/download/v1/demo.fwsc","image":"https://mutant.cloud/shots/demo.png?v=5"}"""
        val small = row.replace("1000", "120").replace("\"demo\"", "\"small\"")
        val body = """{"count":2,"updated":"today","firmwares":[$row,$small]}"""
        network[source.url] = body.encodeToByteArray()
        val catalog = repo.refresh()
        val entry = catalog.entries.single()
        assertTrue(catalog.canDownload(entry, time))
        assertEquals(CatalogExclusions(size = 1), repository().cached()!!.source(entry)!!.excluded)
        val direct = catalog.sources.single { it.id == CatalogSource.MUTANT }
        assertEquals("https://mutant.cloud/shots/demo.png", CatalogCodec.parse(body, direct).first.first().cardUrl)
        time += FirmwareRepository.DAY
        network[source.url] = body.replace("\"count\":2", "\"count\":3").encodeToByteArray()
        val retained = repo.refresh()
        assertEquals(entry, retained.entries.single())
        assertNotNull(retained.source(entry)!!.error)
    }

    @Test fun builtinAwesomeCatalogsPermitOnlyTheMutantArtworkPath() {
        val path = "https://mutant.cloud/shots/demo.png"
        val versioned = "$path?v=f42162b6"
        val sources = CatalogSource.androidDefaults(8).filter { it.id in setOf("awesome-fm1", CatalogSource.AWESOME_MUTANT) }
        val row = """{"id":"demo","name":"Demo","product":"FM-1_900","size":1000,"sha256":"$hash","pkg":"https://example.org/demo.fwsc","card":"$versioned"}"""
        val body = """{"count":1,"updated":"today","firmwares":[$row]}"""
        assertEquals(2, sources.size)
        for (source in sources) {
            val saved = source.copy(artworkScopes = setOf("https://example.org/covers/"), revision = 2)
            assertEquals(path, CatalogCodec.parse(body, saved).first.single().cardUrl)
            assertTrue(saved.permitsArtwork(versioned))
            assertTrue(saved.permitsArtwork("https://example.org/covers/demo.png"))
            assertFalse(saved.permitsArtwork("https://mutant.cloud/private/demo.png"))
            assertFalse(saved.permitsArtwork("https://mutant.cloud/shots/../private/demo.png"))
            assertFalse(saved.permitsArtwork("https://mutant.cloud.example/shots/demo.png"))
            assertFalse(saved.copy(builtin = false).permitsArtwork(versioned))
        }
    }

    @Test fun builtinCatalogArtworkCanUseThePublisherRepositoryOrWebsite() {
        val source = CatalogSource.androidDefaults(8).single { it.id == CatalogSource.MUTANT }
        fun entry(url: String, catalog: CatalogSource = source, site: String = "https://author.example/demo/"): CatalogEntry {
            val row = """{"id":"demo","name":"Demo","repo":"author/demo","site":"$site","product":"FM-1_900","size":1000,"sha256":"$hash","pkg":"https://example.org/demo.fwsc","image":"$url"}"""
            val body = """{"count":1,"updated":"today","firmwares":[$row]}"""
            return CatalogCodec.parse(body, catalog).first.single()
        }

        val raw = "https://raw.githubusercontent.com/author/demo/HEAD/fm1/card.png"
        val blob = "https://github.com/author/demo/blob/HEAD/fm1/card.png"
        val website = "https://author.example/assets/card.webp"
        assertEquals(raw, rawArtworkUrl(blob))
        for ((url, request) in listOf(raw to raw, blob to raw, website to website,
            "https://author.github.io/demo/card.png" to "https://author.github.io/demo/card.png")) {
            val offer = entry(url)
            assertEquals(url, offer.cardUrl)
            assertTrue(source.permitsEntryArtwork(offer, request))
            assertFalse(source.permitsEntryArtwork(offer, website + ".other"))
        }
        assertNull(entry(raw.replace("/demo/", "/other/")).cardUrl)
        assertNull(entry(raw.replace("/demo/", "/demo/../other/")).cardUrl)
        assertNull(entry("https://author.github.io/other/card.png").cardUrl)
        assertNull(entry("https://author.example.evil.test/card.png").cardUrl)
        assertNull(entry("https://mutant.cloud/private/card.png", site = "https://mutant.cloud/demo").cardUrl)

        val custom = source.copy(builtin = false)
        assertNull(entry(website, custom).cardUrl)
        assertEquals(website, entry(website, custom.copy(artworkScopes = setOf("https://author.example/assets/"))).cardUrl)
    }

    @Test fun customScopesWithdrawalAndHistory() {
        val repo = repository()
        network[url] = json
        network[pkg] = raw
        val id = repo.saveSource("", "Example", url, 8, emptySet(), emptySet(), CatalogProviderType.JSON_URL, emptyMap())
        assertFalse(repo.cached()!!.sources.single { it.id == id }.active)
        repo.enableSource(id, true)
        val entry = repo.checkSource(id, false).entries.single()
        assertEquals(pkg, entry.directUrl)
        assertFalse(repo.cached()!!.canDownload(entry, time))
        assertFails { repo.download(entry) }
        assertFalse(pkg in requests)
        repo.saveSource(id, "Example", url, 8, setOf("https://example.org/pkg/"), emptySet(), CatalogProviderType.JSON_URL, emptyMap())
        repo.checkSource(id, true)
        repo.download(entry)
        assertEquals(hash, repository().load(entry.key).second.sha256)
        network[url] = """{"firmwares":[]}""".encodeToByteArray()
        repo.checkSource(id, true)
        repo.removeSource(id)
        assertTrue(entry.key in repository().cached()!!.removedKeys)
        assertFails { repository().load(entry.key) }
    }

    @Test fun directPackageRequiresExactHashAndExplicitPolicy() {
        val repo = repository()
        network[pkg] = raw
        val id = repo.saveSource("", "Direct", pkg, 1, emptySet(), emptySet(), CatalogProviderType.PKG_URL, emptyMap())
        repo.enableSource(id, true)
        val entry = repo.checkSource(id, false).entries.single()
        assertEquals("unknown", entry.chip)
        repo.download(entry)
        repo.saveSource(id, "Direct", pkg, 1, emptySet(), emptySet(), CatalogProviderType.PKG_URL, mapOf(hash to "old"))
        assertEquals("old", repository().load(entry.key).first.entry.chip)
        network[pkg] = raw.copyOf().also { it[1]++ }
        assertFails { repo.download(entry) }
        assertEquals(hash, repository().load(entry.key).second.sha256)
    }

    @Test fun githubChecksAssetOriginBeforeReadingAndUsesReleaseIdentity() {
        val repo = repository()
        val id = repo.saveSource("", "Git", "https://github.com/Test/Repo.git", 1, emptySet(), emptySet(), CatalogProviderType.REPO_URL, emptyMap())
        repo.enableSource(id, true)
        val api = "https://api.github.com/repos/test/repo/releases?per_page=100&page=1"
        val release = "https://github.com/test/repo/releases/download/v1/test.fwsc"
        fun body(target: String) = """[{"tag_name":"v1","assets":[{"id":123,"name":"test.fwsc","size":${raw.size},"browser_download_url":"$target"}]}]""".encodeToByteArray()
        network[api] = body(pkg)
        assertTrue(repo.checkSource(id, true).entries.isEmpty())
        assertEquals(listOf(api), requests)
        network[api] = body(release)
        network[release] = raw
        val entry = repo.checkSource(id, true).entries.single()
        repo.download(entry)
        assertEquals(hash, repo.load(entry.key).second.sha256)
    }

    @Test fun malformedHubKeysCannotRemoveAPackageFromAnotherSource() {
        val repo = repository()
        val entry = CatalogEntry("demo", "Example", "", "", "1", "", null, null, hash, "FM-1_900", "old",
            false, sourceId = CatalogSource.awesome.id)
        repo.save(entry, raw)
        repo.saveSettings(LibrarySettings(selectedId = entry.key))
        repo.remove("firmwarehub/${entry.key}")
        assertEquals(entry.key, repo.settings().selectedId)
        assertEquals(entry, repo.load(entry.key).first.entry)
    }

    @Test fun mixedLegacyHubCacheKeepsBudgetAndRecoversOnNextDueRefresh() {
        files["catalog.json"] = json.decodeToString().replace("]}", """,{"id":"incomplete"}]}""").encodeToByteArray()
        files["catalog-fetched.txt"] = (time - FirmwareRepository.DAY).toString().encodeToByteArray()
        files["catalog-attempt.txt"] = time.toString().encodeToByteArray()
        val repo = repository()
        val cached = repo.cached()!!
        val hub = cached.sources.single { it.active }
        assertEquals(CatalogSource.HUB, hub.id)
        assertEquals(time, hub.attemptedAt)
        assertFalse(hub.snapshot)
        assertTrue(cached.knownEntries.isEmpty())
        repo.saveSource("", "Example", url, 8, emptySet(), emptySet(), CatalogProviderType.JSON_URL, emptyMap())
        network[hub.url] = json
        assertTrue(repository().refresh().entries.isEmpty())
        assertTrue(requests.isEmpty())
        time += FirmwareRepository.DAY
        assertEquals("demo", repository().refresh().entries.single().id)
        assertEquals(listOf(hub.url), requests)
        assertTrue(repository().cached()!!.sources.single { it.active }.snapshot)
    }

    @Test fun previousHubBudgetAndCachedLibrarySurviveMigration() {
        files["catalog.json"] = json
        files["catalog-fetched.txt"] = time.toString().encodeToByteArray()
        val repo = repository()
        assertEquals(CatalogSource.HUB, repo.refresh().entries.single().sourceId)
        repo.checkSource(CatalogSource.HUB, true)
        assertTrue(requests.isEmpty())
        repo.restoreSources()
        assertEquals("awesome-fm1", repository().cached()!!.sources.single { it.active }.id)
        assertEquals(CatalogSource.HUB, repository().cached()!!.knownEntries.single().sourceId)
    }

    @Test fun rejectsUnsafeEndpointsAndHubAliases() {
        for (address in listOf("https://user:pass@example.org/f", "http://example.org", "https://localhost/", "https://127.0.0.1/f", "https://thefirmwarehub.com/catalog.json")) {
            assertFails { repository().saveSource("", "Example", address, 8, emptySet(), emptySet(), CatalogProviderType.JSON_URL, emptyMap()) }
        }
        assertTrue(requests.isEmpty())
    }

    @Test fun popularityFollowsFullRefreshOnly() {
        val repo = repository()
        val defaults = repo.cached()!!.sources
        network[PopularityIndex.URL] = PopularityTest.fixture.encodeToByteArray()
        network[CatalogSource.awesome.url] = json
        repo.checkSource("awesome-fm1", false)
        assertEquals(listOf(CatalogSource.awesome.url), requests)
        val catalog = repo.refresh()
        assertEquals(60.0, catalog.popularity.lookup("demo/alpha")?.score)
        repo.refresh()
        assertEquals(1, requests.count { it == PopularityIndex.URL })
        time += FirmwareRepository.DAY
        defaults.forEach { repo.enableSource(it.id, it.id == CatalogSource.MUTANT) }
        requests.clear()
        repo.refresh()
        assertEquals(listOf(defaults.single { it.id == CatalogSource.MUTANT }.url), requests)
        repo.enableSource(CatalogSource.MUTANT, false)
        val id = repo.saveSource("", "Awesome FM-1", url, 8, emptySet(), emptySet(), CatalogProviderType.JSON_URL, emptyMap())
        repo.enableSource(id, true)
        requests.clear()
        repo.refresh()
        assertEquals(listOf(url), requests)
    }

    @Test fun offlineRestartKeepsRanking() {
        val repo = repository()
        repo.cached()!!.sources.filter { it.active }.forEach { network[it.url] = json }
        network[PopularityIndex.URL] = PopularityTest.fixture.encodeToByteArray()
        val first = repo.refresh()
        time += FirmwareRepository.DAY
        network[PopularityIndex.URL] = "{".encodeToByteArray()
        val after = repo.refresh()
        assertEquals(first.fresh, after.fresh)
        assertEquals(first.entries, after.entries)
        assertEquals(2, requests.count { it == PopularityIndex.URL })
        repo.saveSettings(LibrarySettings(offline = true))
        requests.clear()
        val offline = repository()
        assertEquals(37.5, offline.cached()!!.popularity.lookup("demo/beta")?.score)
        assertFails { offline.refresh() }
        assertTrue(requests.isEmpty())
    }

    @Test fun structuredLicenseSurvivesRestart() {
        val rawLicense = """{"license":"CC-BY-4.0","url":"https:\/\/creativecommons.org\/licenses\/by\/4.0\/",
            "attribution":"Firmware list: The Firmware Hub","terms":"Credit the author."}"""
        val source = CatalogSource.awesome
        network[source.url] = json.decodeToString().replaceFirst("{", """{"license":$rawLicense,""").encodeToByteArray()
        repository().checkSource(source.id, false)
        val saved = repository().cached()!!.sources.single { it.id == source.id }
        assertEquals(CatalogLicense("CC-BY-4.0", "https://creativecommons.org/licenses/by/4.0/",
            "Firmware list: The Firmware Hub", "Credit the author."), CatalogLicense.parse(saved.license))
    }

    @Test fun plainAndMalformedLicenses() {
        assertEquals("MIT", CatalogLicense.parse(" MIT ")?.name)
        assertNull(CatalogLicense.parse("{bad"))
        assertNull(CatalogLicense.parse("null"))
        assertNull(CatalogLicense.parse("""{"license":"MIT","url":"javascript:alert(1)"}""")?.url)
    }
}
