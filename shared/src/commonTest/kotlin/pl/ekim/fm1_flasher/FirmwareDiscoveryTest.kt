package pl.ekim.fm1_flasher

import kotlin.io.encoding.Base64
import kotlin.test.*

class FirmwareDiscoveryTest {
    private val raw = testPackage()
    private val hash = FirmwarePackage.sha256(raw)
    private val encoded = Base64.encode(raw)
    private val repo = "demo/fm-1"
    private val api = "https://api.github.com/repos/$repo"
    private val page = "https://example.org/dev/install.html"
    private val offline = FirmwareDiscovery { _, _ -> error("unexpected network request") }

    @Test fun htmlKeepsOnlyValidDistinctFirmwareAndNeverExecutesScripts() {
        val damaged = raw.copyOf().apply { this[1100] = (this[1100].toInt() xor 1).toByte() }
        val html = """<script>fetch("https://example.org/other.js"); const FW_B64 = "$encoded";</script>
            <img src="data:image/png;base64,${Base64.encode(ByteArray(2300))}">
            <script>{"data":"$encoded","bad":"${Base64.encode(damaged)}","other":"${Base64.encode(testPackage("FM-1_901"))}"}</script>"""
        val result = offline.html(html.encodeToByteArray())
        assertEquals(listOf("FM-1_900", "FM-1_901"), result.files.map { it.product })
        val file = result.files.first()
        assertEquals(hash, file.hash)
        val copy = file.file()
        assertContentEquals(raw, copy.data)
        copy.data.fill(0)
        assertContentEquals(raw, file.file().data)
        assertNull(file.repository)
        assertFails { offline.html(ByteArray(FirmwareDiscovery.MAX_HTML + 1)) }
    }

    @Test fun pageDoesNotDownloadLinksUntilChosenAndResolvesRelativeUrls() {
        val calls = mutableListOf<String>()
        val discovery = FirmwareDiscovery { url, _ ->
            calls += url
            if (url == page) CatalogResponse(200, """<a href='../file.FWSC?x=3&amp;y=4#name'>A</a>
                <a href="/file.FWSC?x=3&amp;y=4">B</a>
                const src="fw/latest.fwsc"; const link="https:\/\/other.example.org\/a.fwsc";
                <a href="http://example.org/x.fwsc"><a href="https://127.0.0.1/y.fwsc">
                <a href="javascript:bad.fwsc"><a href="https://admin@other.example.org/private.fwsc">
                <a href="test.fwsc.jpg">""".encodeToByteArray()) else CatalogResponse(200, raw)
        }
        val result = discovery.search(page)
        assertEquals(listOf(page), calls)
        assertEquals(listOf("https://example.org/file.FWSC?x=3&y=4", "https://example.org/dev/fw/latest.fwsc",
            "https://other.example.org/a.fwsc"), result.links.map { it.url })
        assertEquals(hash, discovery.search(result.links.first().url).files.single().hash)
        assertEquals(2, calls.size)
        assertEquals(0, offline.html("""<a href="../file.fwsc">""".encodeToByteArray()).links.size)
    }

    @Test fun blockedUrlsNeverReachTransportAndBadDownloadsFailClosed() {
        var requests = 0
        val discovery = FirmwareDiscovery { _, _ -> requests++; CatalogResponse(200, ByteArray(2100)) }
        for (url in listOf("http://a.example.org", "https://localhost/", "https://192.168.1.1/",
            "https://user@a.example.org/", "file:///data/app.fwsc", "https://a.example.org:99", "https://0x7f000001/")) {
            assertFails { discovery.search(url) }
        }
        assertEquals(0, requests)
        assertFails { discovery.search("https://example.org/invalid.fwsc") }
        assertFails { FirmwareDiscovery { _, _ -> CatalogResponse(403) }.search(page) }
        assertFails { FirmwareDiscovery { _, limit -> CatalogResponse(200, ByteArray(limit+1)) }.search(page) }
    }

    @Test fun githubCombinesReleaseAssetsAndTreesAndPinsTreeDownloads() {
        val commit = "b".repeat(40)
        val asset = "https://github.com/$repo/releases/download/v1/Workbench.html"
        val apiClient = FirmwareDiscovery { url, _ ->
            val json = when(url) {
                "$api/releases?per_page=30" -> """[{"tag_name":"v1","assets":[{"name":"Workbench.html","browser_download_url":"$asset"},{"name":"bad.fwsc","browser_download_url":"https://other.org/bad.fwsc"}]}]"""
                "$api/commits?sha=HEAD&per_page=1" -> """[{"sha":"$commit"}]"""
                "$api/git/trees/$commit?recursive=1" -> """{"sha":"${"1".repeat(40)}","tree":[{"type":"blob","path":"out/my build.fwsc"},{"type":"tree","path":"fake.fwsc"}]}"""
                "$api/commits?sha=gh-pages&per_page=1" -> return@FirmwareDiscovery CatalogResponse(404)
                asset -> """{"data":"$encoded"}"""
                else -> error(url)
            }
            CatalogResponse(200, json.encodeToByteArray())
        }
        val result = apiClient.search("https://github.com/$repo.git")
        assertFalse(result.partial)
        assertEquals(setOf(asset, "https://raw.githubusercontent.com/$repo/$commit/out/my%20build.fwsc"),
            result.links.map { it.url }.toSet())
        assertEquals(repo, apiClient.search(asset).files.single().repository)
        assertEquals(repo, FirmwareDiscovery { _, _ -> CatalogResponse(200, raw) }
            .search("https://github.com/$repo/blob/main/test.fwsc").files.single().repository)
        assertFails { FirmwareDiscovery { _, _ -> CatalogResponse(403) }.search("https://github.com/$repo") }
    }

    @Test fun wrappedInstallerDataAndLinksWithSpacesDoNotProducePhantomDownloads() {
        val wrapped = encoded.chunked(76).joinToString("\r\n")
        val markup = """<script type="application/octet-stream">
            $wrapped
            </script><a href="Test Build.fwsc">test</a>"""
        val result = offline.html(markup.encodeToByteArray(), page)
        assertEquals(hash, result.files.single().hash)
        assertEquals(listOf("https://example.org/dev/Test%20Build.fwsc"), result.links.map { it.url })
    }

    @Test fun bareHostIsNotARepositoryAndAssetsMustMatchTheirDigest() {
        val requests = mutableListOf<String>()
        val discovery = FirmwareDiscovery { url, _ -> requests += url; CatalogResponse(200, raw) }
        assertEquals(hash, discovery.search("example.org/test.fwsc").files.single().hash)
        assertEquals(listOf("https://example.org/test.fwsc"), requests)
        assertFailsWith<InvalidInput> { discovery.search("https://example.org/test.fwsc", "0".repeat(64)) }
    }

    @Test fun partialRepoReportsFailureWithoutLosingReleasesOrFetchingAssets() {
        val asset = "https://github.com/$repo/releases/download/2/release.fwsc"
        val release = """[{"assets":[{"name":"release.fwsc","browser_download_url":"$asset","digest":"sha256:$hash"}]}]"""
        val results = FirmwareDiscovery { url, _ ->
            if (url.startsWith("$api/releases")) CatalogResponse(200, release.encodeToByteArray())
            else CatalogResponse(403)
        }.search(repo)
        assertTrue(results.partial)
        assertEquals(hash, results.links.single().digest)
        assertEquals(asset, results.links.single().url)
    }

    @Test fun buildRecordRequiresMatchingSubjectAndRepository() {
        val commit = "a".repeat(40)
        fun record(digest: String, origin: String): String {
            val payload = """{"subject":[{"digest":{"sha256":"$digest"}}],"predicateType":"https://slsa.dev/provenance/v1",
                "predicate":{"buildDefinition":{"resolvedDependencies":[{"uri":"git+https://github.com/$origin@refs/tags/v1","digest":{"gitCommit":"$commit"}}],
                "externalParameters":{"workflow":{"path":".github/workflows/build.yml"}}}}}"""
            return """{"bundle":{"dsseEnvelope":{"payload":"${Base64.encode(payload.encodeToByteArray())}"}}}"""
        }
        val file = FirmwareDiscovery { _, _ -> CatalogResponse(200, raw) }.search("https://raw.githubusercontent.com/$repo/main/f.fwsc").files.single()
        fun lookup(vararg records: String) = FirmwareDiscovery { url, _ ->
            assertEquals("$api/attestations/sha256:$hash", url)
            CatalogResponse(200, """{"attestations":[${records.joinToString()}]}""".encodeToByteArray())
        }.build(file)
        assertNull(lookup(record("0".repeat(64), repo), record(hash, "other/repo")))
        val build = assertNotNull(lookup("{}", record(hash, repo)))
        assertEquals(commit, build.commit)
        assertEquals(".github/workflows/build.yml", build.workflow)
        assertEquals("refs/tags/v1", build.ref)
    }
}
