package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class CatalogSourcesTest {
    @Test fun directCatalogResolvesRelativeUrlsWithoutInventingGithubRepo() {
        val source = CatalogSource("custom", "Custom", "https://example.org/catalogs/catalog.json")
        val json = """{"firmwares":[{"id":"demo","name":"Demo","repo":null,"site":"../", "pkg":"files/test.fwsc","install":"install/",
          "card":"images/demo.webp","product":"FM-1_901","sha256":"${"a".repeat(64)}","chip":"unknown","future":{"x":1}}]}"""
        val entry = CatalogParser.parse(json, source).first.single()
        assertEquals("https://example.org/catalogs/files/test.fwsc", entry.directUrl)
        assertEquals("https://example.org/catalogs/images/demo.webp", entry.cardUrl)
        assertEquals("https://example.org/", entry.sourceUrl)
        assertEquals("https://example.org/catalogs/install/", entry.installerUrl)
        assertEquals(entry, LocalLibrary.entryFromJson(LocalLibrary.entryToJson(entry)))
        assertEquals("custom/demo", entry.key)
        assertTrue(entry.originalJson.contains("future"))
        assertFalse(FlashChip.OLD.allows(entry)); assertFalse(FlashChip.NEW.allows(entry))
        assertFalse(source.permitsPackage(entry.directUrl!!))
    }

    @Test fun awesomeFm1OnlyFiltersDownloadsWhenPackageScopesAreConfigured() {
        val source = CatalogSource.awesome.copy(enabled = true, snapshot = true, checkedAt = 1000)
        val url = "https://raw.githubusercontent.com/theprinterlightstudio-lab/MPE-Firmware/main/site/firmware/ARBI-MPE-1-V1.0.fwsc"
        val entry = localEntry().copy(sourceId = source.id, directUrl = url, chip = "unknown")
        fun canDownload(source: CatalogSource) = Catalog(listOf(entry), "", 1000, true, listOf(source)).canDownload(entry, 1000)

        assertTrue(source.packageScopes.isEmpty())
        assertTrue(canDownload(source))
        assertTrue(canDownload(source.copy(packageScopes = setOf(url))))
        assertFalse(canDownload(source.copy(packageScopes = setOf("https://shrub.audio/editor/firmware/"))))
        assertFalse(CatalogProviders.permits(source, url))
    }

    @Test fun cachedDanZaiOfferCanDownloadThroughTheOfficialInstaller() {
        val source = CatalogSource.awesome.copy(enabled = true, snapshot = true, checkedAt = 1000)
        val url = "https://danzaimusic.com/firmware/fm-ai/install/"
        val json = """{"firmwares":[{"id":"danzai-fm-ai","name":"FM-AI","author":"DanZai","version":"1.0",
            "install":"$url","pkg":null,"product":"FM-1_93010000","sha256":"${"a".repeat(64)}"}]}"""
        val parsed = CatalogParser.parse(json, source).first.single()
        val entry = LocalLibrary.entryFromJson(LocalLibrary.entryToJson(parsed))
        assertEquals(url, entry.embeddedInstallerUrl)
        assertTrue(Catalog(listOf(entry), "", 1000, true, listOf(source)).canDownload(entry, 1000))
        assertEquals("unknown", entry.chip)
    }

    @Test fun hubNeverUsesPkgAsMirror() {
        val json = """{"firmwares":[{"id":"demo","name":"Demo","pkg":"fw/demo.fwsc","product":"FM-1_901","sha256":"${"a".repeat(64)}"}]}"""
        assertFalse(CatalogParser.parse(json).first.single().downloadable)
    }

    @Test fun scopesRejectOriginConfusionAndPathEscapes() {
        val scope = "https://example.org/firmware/"
        assertTrue(UrlScope.contains(scope, "https://example.org/firmware/a.fwsc"))
        for (url in listOf("http://example.org/firmware/a", "https://example.org.evil/firmware/a",
            "https://evil@example.org/firmware/a", "https://example.org:444/firmware/a",
            "https://example.org/firmware/../private/a", "https://example.org/firmware/%2e%2e/private/a",
            "https://example.org/firmware/%252e%252e/private/a", "https://example.org/firmware2/a")) {
            assertFalse(url, UrlScope.contains(scope, url))
        }
        assertEquals("https://example.org/catalog.json", UrlScope.canonical("https://EXAMPLE.ORG:443/catalog.json"))
    }

    @Test fun dnsRejectsLocalPrivateAndSpecialNetworks() {
        for (ip in listOf("127.0.0.1", "10.0.0.1", "192.168.1.1", "172.16.0.1", "169.254.169.254", "100.64.0.1", "::1", "fc00::1", "fe80::1", "::ffff:127.0.0.1", "2001:db8::1")) {
            assertFalse(ip, SourceNetwork.publicAddress(InetAddress.getByName(ip)))
        }
        assertTrue(SourceNetwork.publicAddress(InetAddress.getByName("8.8.8.8")))
        assertTrue(SourceNetwork.publicAddress(InetAddress.getByName("2606:4700:4700::1111")))
    }

    @Test fun rollbackOfClockCannotBypassDailyBudget() {
        val source = CatalogSource.hub.copy(attemptedAt = 1000, nextAttemptAt = 1000 + CatalogRepository.DAY)
        assertFalse(source.due(1)); assertFalse(source.due(1001)); assertTrue(source.due(1000 + CatalogRepository.DAY))
    }

    @Test fun conflictsAndWithdrawalsDoNotDisappearWhenSourceIsDisabled() {
        val local = localEntry()
        val other = local.copy(sourceId = "another", chip = "old")
        val catalog = Catalog(emptyList(), "", 0, false, listOf(CatalogSource.hub.copy(enabled = false, snapshot = true)), listOf(local, other))
        assertThrows(IllegalStateException::class.java) { LocalLibrary.localFlashEntry(local, catalog) }
        val removed = catalog.copy(knownEntries = listOf(local), removedKeys = setOf(local.key))
        assertThrows(IllegalStateException::class.java) { LocalLibrary.localFlashEntry(local, removed) }
        assertFalse(catalog.canDownload(local))
    }

    @Test fun favoritesKeepDisabledOffersWhileCatalogHidesThem() {
        val entry = localEntry()
        val catalog = Catalog(emptyList(), "", 0, false, listOf(CatalogSource.hub.copy(enabled = false)), listOf(entry))
        val local = listOf(LocalPackage(entry, 1, 1000))
        assertTrue(CatalogBrowser.entries(catalog, local, setOf(entry.key), BrowseFilters(), LibraryTab.CATALOG).isEmpty())
        assertEquals(listOf(entry), CatalogBrowser.entries(catalog, local, setOf(entry.key), BrowseFilters(), LibraryTab.FAVORITES))
    }

    @Test fun alternateOfferCannotPromoteUnknownCompatibility() {
        val chosen = localEntry().copy(chip = "unknown")
        val alternate = chosen.copy(sourceId = CatalogSource.MUTANT, chip = "new")
        val catalog = Catalog(listOf(chosen), "", 1, true, CatalogSource.androidDefaults(8), listOf(chosen, alternate))
        assertEquals("unknown", LocalLibrary.localFlashEntry(chosen, catalog).chip)
        assertEquals("new", LocalLibrary.localFlashEntry(alternate, catalog).chip)
    }

    @Test fun renamedOfferAutomaticallyReusesTheSavedCopy() {
        val original = localEntry().copy(
            id = "mutant-sol-1", sourceId = CatalogSource.awesome.id, chip = "unknown",
            repo = "ekim-pl/solfeggio-fm1", tag = "v0.3.6", assetId = "943379487",
        )
        val replacement = original.copy(id = "sol-1")
        val compatible = replacement.copy(sourceId = CatalogSource.AWESOME_MUTANT, chip = "new")
        val catalog = Catalog(listOf(replacement, compatible), "", 1, true,
            CatalogSource.androidDefaults(8), listOf(original, replacement, compatible), setOf(original.key))

        assertEquals(compatible, LocalLibrary.localFlashEntry(compatible, catalog))
        assertEquals("unknown", LocalLibrary.localFlashEntry(replacement, catalog).chip)
        assertEquals(original, LocalLibrary.localFlashEntry(original, catalog))
        assertTrue(catalog.removed(original))
        assertFalse(catalog.localPackageWithdrawn(original))
        val saved = LocalPackage(original, 1, 1000)
        assertEquals(saved, CatalogBrowser.savedOffers(catalog, listOf(saved))[replacement.key])
        val filters = BrowseFilters(downloadedOnly = true)
        assertEquals(listOf(replacement), CatalogBrowser.entries(catalog, listOf(saved), emptySet(), filters, LibraryTab.CATALOG))
        assertEquals(listOf(original), CatalogBrowser.entries(catalog, listOf(saved), emptySet(), filters, LibraryTab.DOWNLOADS))

        val unconfirmedReplacements = listOf(
            replacement.copy(sha256 = "b".repeat(64)),
            replacement.copy(product = "FM-1_901"),
            replacement.copy(repo = "another/publisher"),
            replacement.copy(chip = "unsupported"),
            replacement.copy(blocked = true),
        )
        for (unconfirmed in unconfirmedReplacements) {
            val withdrawn = catalog.copy(knownEntries = listOf(original, unconfirmed, compatible))
            assertThrows(IllegalStateException::class.java) { LocalLibrary.localFlashEntry(compatible, withdrawn) }
            assertThrows(IllegalStateException::class.java) { LocalLibrary.localFlashEntry(original, withdrawn) }
        }
        assertThrows(IllegalStateException::class.java) {
            LocalLibrary.localFlashEntry(original, catalog.copy(knownEntries = listOf(original.copy(blocked = true), replacement)))
        }
    }
}
