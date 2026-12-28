package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test

class CatalogSyncTest {
    private val json = """{"updated":"2026-11-14 18:01 UTC","license":{"license":"CC0"},"firmwares":[]}"""

    @Test fun awesomeMirrorsUseTheirPublisherPathsAndSkipDiscoveryOnlyProjects() {
        val sources = CatalogSource.androidDefaults(8)
        val mirror = sources.single { it.id == CatalogSource.AWESOME_TFH }
        val unstable = sources.single { it.id == CatalogSource.AWESOME_UNSTABLE }
        val entry = """{"id":"demo","name":"Demo","sha256":"${"a".repeat(64)}","product":"FM-1_900","pkg":"fw/demo.fwsc"}"""
        val catalog = """{"firmwares":[$entry]}"""
        val url = CatalogParser.parse(catalog, mirror).first.single().directUrl!!
        assertEquals("https://thefirmwarehub.com/fw/demo.fwsc", url)
        assertTrue(mirror.permitsPackageDownload(url))
        val discovery = """{"firmwares":[{"id":"project","name":"Project"},$entry]}"""
        assertEquals("demo", CatalogParser.parse(discovery, unstable).first.single().id)
        assertThrows(Exception::class.java) { CatalogParser.parse(discovery, mirror) }
    }

    @Test fun successfulSnapshotAndConditionalValidationKeepPublisherDateSeparate() {
        val source = CatalogSource.awesome.copy(snapshot = true, updated = "older", etag = "old", modified = "yesterday")
        assertEquals(mapOf("If-None-Match" to "old", "If-Modified-Since" to "yesterday"), CatalogSync.headers(source))
        val fresh = CatalogSync.decode(source, CatalogResponse(200, json.toByteArray(), "new"))
        assertTrue(fresh.entries!!.isEmpty())
        assertEquals("2026-11-14 18:01 UTC", fresh.updated)
        assertTrue(fresh.license.contains("CC0"))
        assertEquals("new", fresh.etag)
        val validated = CatalogSync.decode(source, CatalogResponse(304))
        assertNull(validated.entries)
        assertEquals("older", validated.updated)
        assertEquals("old", validated.etag)
        assertThrows(IllegalStateException::class.java) { CatalogSync.decode(CatalogSource.awesome, CatalogResponse(304)) }
        assertThrows(IllegalStateException::class.java) { CatalogSync.decode(source.copy(etag = null, modified = null), CatalogResponse(304)) }
        assertTrue(CatalogSync.headers(source.copy(snapshot = false)).isEmpty())
    }

    @Test fun invalidResponsesCannotProduceRemovalSnapshots() {
        for (body in listOf("{", "{\"firmwares\":[]}{\"firmwares\":[]}", "{\"firmwares\":[{}]}")) {
            assertThrows(Exception::class.java) { CatalogSync.decode(CatalogSource.hub, CatalogResponse(200, body.toByteArray())) }
        }
        for (status in listOf(404, 429, 500)) {
            assertThrows(IllegalStateException::class.java) { CatalogSync.decode(CatalogSource.hub, CatalogResponse(status)) }
        }
        assertThrows(IllegalStateException::class.java) {
            CatalogSync.decode(CatalogSource.hub, CatalogResponse(200, ByteArray(4 * 1024 * 1024 + 1)))
        }
    }

    @Test fun retryAfterSupportsSecondsAndHttpDatesWithoutResettingDailyLimit() {
        val now = CatalogDates.millis("2026-11-14T00:00:00Z")
        assertEquals(now + 172800000, CatalogSync.retryAt("172800", now))
        assertEquals(now + 86400000, CatalogSync.retryAt("Sun, 15 Nov 2026 00:00:00 GMT", now))
        assertEquals(0L, CatalogSync.retryAt("bad", now))
        assertEquals(now, CatalogSync.retryAt("-1", now))
    }

    @Test fun datesSortByInstantAcrossHubIsoAndDailyFormats() {
        val instant = CatalogDates.millis("2026-11-14T18:01:00Z")
        assertEquals(instant, CatalogDates.millis("2026-11-14 18:01 UTC"))
        assertEquals(instant, CatalogDates.millis("2026-11-14T20:01:00+02:00"))
        assertEquals(CatalogDates.millis("2026-11-14T00:00:00Z"), CatalogDates.millis("2026-11-14"))
        assertEquals(0L, CatalogDates.millis("unknown"))
        val a = localEntry().copy(id = "a", date = "2026-11-14T01:00:00+02:00")
        val b = a.copy(id = "b", sha256 = "b".repeat(64), date = "2026-11-13T23:30:00Z")
        val entries = CatalogBrowser.entries(Catalog(listOf(a, b), "", 0, false), emptyList(), emptySet(),
            BrowseFilters(sort = FirmwareSort.NEWEST), LibraryTab.CATALOG)
        assertEquals(listOf(b, a), entries)
    }

    @Test fun foreignStockCannotGrantTheHubChipExceptionOrUseAnUnapprovedDownload() {
        val json = """{"firmwares":[],"stock":{"product":"FM-1_015","sha256":"${Recovery.V15_PACKAGE}","pkg":"file.fwsc"}}"""
        val source = CatalogSource.awesome.copy(enabled = true, snapshot = true, checkedAt = 100,
            packageScopes = setOf("https://shrub.audio/editor/firmware/"))
        val entry = CatalogParser.parse(json, source).first.single()
        assertFalse(entry.stock)
        assertFalse(FlashChip.OLD.allows(entry))
        assertFalse(Catalog(listOf(entry), "", 100, true, listOf(source)).canDownload(entry, 101))
        assertFalse(CatalogParser.isReleaseDownload("https://github.com/a/b/releases/download/../../../elsewhere/a.fwsc", "a/b"))
    }

    @Test fun mutantValidatesSnapshotBeforeFilteringPackages() {
        val source = CatalogSource.androidDefaults(8).single { it.id == "mutant-cloud" }
        assertFalse(source.enabled)
        assertEquals("https://mutant.cloud/catalog.json", source.url)
        assertEquals(24, source.intervalHours)
        val pkg = "https://github.com/example/demo/releases/download/v1/test.fwsc"
        fun row(id: String, product: String, size: Int = 1000) = org.json.JSONObject()
            .put("id", id).put("name", id).put("repo", "example/demo").put("pkg", pkg)
            .put("product", product).put("size", size).put("sha256", "a".repeat(64))
        val fm = row("fm", "FM-1_900").put("chip", "any").put("kind", "synth")
        val array = org.json.JSONArray().put(fm).put(row("alias", "FM-1_900"))
            .put(row("pro", "SMK-37 Pro_900").put("kind", org.json.JSONArray().put("groove").put("synth")))
            .put(row("elite", "SMK-37 Elite_900")).put(row("mke", "MKE-P37_900"))
            .put(row("bad", "FM-1_Q03")).put(row("big", "FM-1_900", 6317378))
        val stock = row("stock", "FM-1_015").put("source", pkg)
        val root = org.json.JSONObject().put("updated", "2026-12-12 22:43 UTC").put("count", 7)
            .put("firmwares", array).put("stock", stock)
        fun decode(obj: org.json.JSONObject) = CatalogSync.decode(source, CatalogResponse(200, obj.toString().toByteArray())).entries!!
        val entries = decode(root)
        assertEquals(listOf("mvave-stock", "fm", "alias", "pro", "elite"), entries.filter { it.chip != "unsupported" }.map { it.id })
        assertEquals(5, entries.size)
        assertEquals(entries, CatalogParser.parse(root.toString(), source).first)
        val snapshot = CatalogSync.decode(source, CatalogResponse(200, root.toString().toByteArray()))
        assertEquals(CatalogExclusions(2, 1), snapshot.excluded)
        assertTrue(entries.take(3).all { it.chip == "unknown" && !it.stock })
        assertEquals(setOf("groove", "synth"), entries.single { it.id == "pro" }.kinds)
        fun reject(change: (org.json.JSONObject) -> Unit) {
            assertThrows(Exception::class.java) { decode(org.json.JSONObject(root.toString()).also(change)) }
        }
        reject { it.put("count", 2) }
        reject { it.put("count", 0).put("firmwares", org.json.JSONArray()) }
        reject { it.getJSONObject("stock").put("size", 0) }
        for ((key, value) in listOf("id" to "mvave-stock", "id" to "alias", "pkg" to "http://example.org/a.fwsc", "sha256" to "bad")) {
            reject { it.getJSONArray("firmwares").getJSONObject(0).put(key, value) }
        }
    }

    @Test fun awesomeMutantLoadsTheMirrorWithTheSamePackagePolicy() {
        val source = CatalogSource.androidDefaults(8).single { it.id == CatalogSource.AWESOME_MUTANT }
        assertEquals("Awesome Mutant", source.name)
        assertFalse(source.enabled)
        assertEquals("https://raw.githubusercontent.com/ekim-pl/awesome-fm1/main/mutant/catalog.json", source.url)
        assertEquals("https://mutant.cloud/", source.baseUrl)
        val url = "https://github.com/example/demo/releases/download/v1/demo.fwsc"
        val row = mutantRow().put("repo", "example/demo").put("pkg", url)
        val root = org.json.JSONObject().put("updated", "2026-12-12 22:43 UTC").put("count", 1)
            .put("firmwares", org.json.JSONArray().put(row))
        val entry = CatalogSync.decode(source, CatalogResponse(200, root.toString().toByteArray())).entries!!.single()
        assertEquals(source.id, entry.sourceId)
        assertTrue(source.permitsDirectDownload(entry))
        assertFalse(source.permitsDirectDownload(entry.copy(sourceId = CatalogSource.MUTANT)))
        assertFalse(source.permitsDirectDownload(entry.copy(directUrl = "https://other.example/file.fwsc")))
        root.put("count", 2)
        assertThrows(Exception::class.java) { CatalogParser.parse(root.toString(), source) }
    }

    @Test fun mutantUsesOnlyApprovedPackageRoutes() {
        val source = CatalogSource.androidDefaults(8).single { it.id == "mutant-cloud" }
            .copy(enabled = true, snapshot = true, checkedAt = 1000)
        val url = "https://github.com/example/demo/releases/download/v1/demo.fwsc"
        val entry = localEntry().copy(sourceId = source.id, directUrl = url)
        fun allowed(address: String, origin: CatalogSource = source, time: Long = 1001) =
            Catalog(listOf(entry), "", 1000, true, listOf(origin)).canDownload(entry.copy(directUrl = address), time)
        assertTrue(allowed(url))
        val permitted = CatalogRepository.releaseDestinations(url)
        assertTrue(permitted(url))
        assertTrue(permitted("https://release-assets.githubusercontent.com/download?sig=example"))
        assertTrue(permitted("https://objects.githubusercontent.com/download"))
        assertFalse(permitted("https://release-assets.githubusercontent.com.evil.example/download"))
        assertFalse(permitted(url.replace("demo.fwsc", "other.fwsc")))
        assertFalse(permitted("http://objects.githubusercontent.com/download"))
        assertFalse(allowed(url, time = 1000 + CatalogRepository.DAY))
        for (invalid in listOf(url.replace("example", "other"), url.replace("github.com", "github.com.evil"),
            url.replace("v1/", "../"), url.replace("v1/", "v1%2Ffoo/"), url + ".html", url + "?extra=1",
            "https://release-assets.githubusercontent.com/file.fwsc", "https://other.example/file.fwsc")) {
            assertFalse(invalid, allowed(invalid))
        }
        assertTrue(allowed("https://other.example/file.fwsc", source.copy(packageScopes = setOf("https://other.example/"))))
    }

    private fun mutantRow() = org.json.JSONObject()
        .put("id", "sample-v1").put("entry", "sample").put("name", "Sample").put("size", 1000)
        .put("product", "FM-1_900").put("sha256", "a".repeat(64)).put("pkg", "https://example.org/a.fwsc")

    private fun parseMutant(row: org.json.JSONObject, stock: org.json.JSONObject? = null): List<CatalogEntry> {
        val root = org.json.JSONObject().put("updated", "2026-12-12 22:43 UTC").put("count", 1)
            .put("firmwares", org.json.JSONArray().put(row)).put("stock", stock)
        return CatalogParser.parse(root.toString(), CatalogSource.androidDefaults(8).single { it.id == "mutant-cloud" }).first
    }

    @Test fun unsupportedStockRepoCannotPoisonTheStoredCatalog() {
        val stock = mutantRow().put("source", "https://github.com/acme/demo%20test/blob/${"a".repeat(40)}/file.fwsc")
        assertThrows(Exception::class.java) { parseMutant(mutantRow(), stock) }
    }

    @Test fun mutantRejectsLocalPackageOrigins() {
        for (host in listOf("localhost", "internal.local", "127.0.0.1")) {
            assertThrows(Exception::class.java) { parseMutant(mutantRow().put("pkg", "https://$host/a.fwsc")) }
        }
    }

    @Test fun mutantPreviewUsesImageFieldAndRespectsArtworkGrants() {
        val url = "https://mutant.cloud/shots/sample.png?v=123"
        val source = CatalogSource.androidDefaults(8).single { it.id == CatalogSource.MUTANT }
        assertEquals(url, parseMutant(mutantRow().put("image", url)).single().cardUrl)
        assertTrue(source.permitsArtwork(url))
        assertFalse(source.permitsArtwork("https://mutant.cloud/private/sample.png"))
        assertFalse(source.permitsArtwork("https://other.example/poster.png"))
        assertNull(parseMutant(mutantRow().put("image", "http://example.org/a.png")).single().cardUrl)
    }

    @Test fun mutantOffersWithoutPublisherLinksCanOpenTheirOriginalListing() {
        assertEquals("https://mutant.cloud/sample", parseMutant(mutantRow()).single().sourceUrl)
        assertEquals("", parseMutant(mutantRow().put("entry", "../wrong")).single().sourceUrl)
        assertEquals("https://github.com/demo/song", parseMutant(mutantRow().put("repo", "demo/song")).single().sourceUrl)
    }

    @Test fun mutantPublisherImageUrlIsUsableByAndroidArtworkLoader() {
        val source = CatalogSource.androidDefaults(8).single { it.id == CatalogSource.MUTANT }
        val raw = "https://raw.githubusercontent.com/demo/song/HEAD/fm1/card.png"
        val offer = parseMutant(mutantRow().put("repo", "demo/song")
            .put("image", "https://github.com/demo/song/blob/HEAD/fm1/card.png?raw=true")).single()
        assertEquals(raw, rawArtworkUrl(requireNotNull(offer.cardUrl)))
        assertTrue(source.permitsEntryArtwork(offer, raw))
        assertFalse(source.permitsEntryArtwork(offer, raw.replace("/song/", "/other/")))
    }
}
