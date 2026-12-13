package pl.ekim.fm1_flasher

import kotlin.test.Test
import kotlin.test.assertEquals

class CatalogBrowserTest {
    @Test fun modelFilterUsesTheProductInCatalogFavoritesAndOfflineDownloads() {
        val template = CatalogEntry("fm", "SMK-37 Elite demo", "", "", "", "", null, null, "",
            "FM-1_015", "", false)
        val pro = template.copy(id = "pro", product = "SMK-37 Pro_016")
        val elite = template.copy(id = "elite", product = "SMK-37 Elite_8000001")
        val entries = listOf(template, pro, elite)
        val saved = entries.map { LocalPackage(it, 0, 1000) }
        val catalog = Catalog(entries, "", 0, true)
        val favorites = entries.map { it.key }.toSet()

        for ((model, entry) in InstrumentModel.entries.zip(entries)) {
            val filters = BrowseFilters(model = model)
            assertEquals(listOf(entry), CatalogBrowser.entries(catalog, saved, favorites, filters, LibraryTab.CATALOG))
            assertEquals(listOf(entry), CatalogBrowser.entries(catalog, saved, favorites, filters, LibraryTab.FAVORITES))
            assertEquals(listOf(entry), CatalogBrowser.entries(null, saved, favorites, filters, LibraryTab.DOWNLOADS))
        }
    }

    @Test fun searchMatchesAllTermsAcrossFieldsInAnyOrder() {
        val entry = CatalogEntry(
            id = "lead", name = "Żółty Lead", author = "Alicja", description = "Virtual analog",
            version = "2.1", repo = "", tag = null, assetId = null, sha256 = "",
            product = "", chip = "", beta = false, kinds = setOf("synth"),
        )
        val catalog = Catalog(
            listOf(entry, entry.copy(id = "drums", name = "Drums", kinds = setOf("drums"))),
            updated = "", fetchedAt = 0, fresh = true,
        )
        val results = CatalogBrowser.entries(catalog, emptyList(), emptySet(),
            BrowseFilters(query = "  2.1  ALICJA zolty synth "), LibraryTab.CATALOG)

        assertEquals(listOf(entry), results)
    }

    @Test fun matchingOfferWinsOnce() {
        val sources = listOf("review", "hub", "mutant").map { CatalogSource(it, it, "https://example.org/$it", enabled = true) }
        val a = CatalogEntry("sloop", "Sloop", "Mary", "", "2", "", null, null, "a".repeat(64),
            "FM-1_900", "new", false, kinds = setOf("synth"), sourceId = "review")
        val b = a.copy(sourceId = "hub", kinds = setOf("groove"), author = "Jo")
        val c = b.copy(sourceId = "mutant")
        val alias = c.copy(id = "sloop3", name = "Alias")
        val d = a.copy(id = "other", name = "Other", sha256 = "b".repeat(64))
        val catalog = Catalog(listOf(alias, b, d, c, a), "", 0, true, sources)
        val local = listOf(LocalPackage(b, 28, 1024), LocalPackage(c, 45, 1024), LocalPackage(d, 40, 1024))
        fun browse(filters: BrowseFilters = BrowseFilters(), data: Catalog = catalog, tab: LibraryTab = LibraryTab.CATALOG) =
            CatalogBrowser.results(data, local, setOf(b.key, c.key), filters, tab)
        val groove = BrowseFilters(category = FirmwareCategory.GROOVE)
        assertEquals(2, browse().totalInTab)
        assertEquals(listOf(d, a), browse().entries)
        assertEquals(listOf(b), browse(groove).entries)
        assertEquals(listOf(a, b, c, alias), browse(groove).rows.single().offers)
        assertEquals(listOf(c), browse(groove.copy(sourceId = "mutant")).entries)
        assertEquals(emptyList(), browse(groove.copy(sourceId = "review")).entries)
        assertEquals(2, browse(groove.copy(sourceId = "review")).totalInTab)
        assertEquals(emptyList(), browse(BrowseFilters(query = "alias mary")).entries)
        assertEquals(listOf(alias), browse(BrowseFilters(query = "alias")).entries)
        assertEquals(listOf(b), browse(BrowseFilters(favoritesOnly = true, downloadedOnly = true)).entries)
        assertEquals(listOf(b), browse(tab = LibraryTab.FAVORITES).entries)
        assertEquals(listOf(d, b), browse(tab = LibraryTab.DOWNLOADS).entries)
        assertEquals(listOf(a, d), browse(BrowseFilters(sort = FirmwareSort.DOWNLOADED)).entries)
        assertEquals(listOf(d, c), browse(data = catalog.copy(sources = sources.reversed())).entries)
        for (sort in FirmwareSort.entries) {
            val f = BrowseFilters(sort = sort)
            assertEquals(browse(f), browse(f, catalog.copy(entries = catalog.entries.reversed())))
        }
    }

    @Test fun distinctBuildsSurvive() {
        val fm = CatalogEntry("normal", "Fomajam", "", "", "", "", null, null, "a".repeat(64), "FM-1_961", "new", false)
        val all = listOf(fm, fm.copy(id = "bt", sha256 = "b".repeat(64)),
            fm.copy(id = "pro", product = "SMK-37 Pro_961"), fm.copy(id = "elite", product = "SMK-37 Elite_961"),
            fm.copy(id = "unknown", sha256 = ""), fm.copy(id = "other", sha256 = ""))
        val catalog = Catalog(all, "", 0, true)
        assertEquals(6, CatalogBrowser.results(catalog, emptyList(), emptySet(), BrowseFilters(), LibraryTab.CATALOG).totalInTab)
        assertEquals(true, catalog.conflicting(fm))
    }

    @Test fun popularityOrdersVisiblePrimary() {
        val zero = """"demo/zero":{"stars":0,"downloads":0,"forks":0,"score":0,"observedAt":"2026-12-13T04:00:00Z"},"""
        val index = PopularityIndex.parse(PopularityTest.fixture.replace("\"repositories\": {", "\"repositories\": {$zero").encodeToByteArray())
        val sources = listOf("first", "second").map { CatalogSource(it, it, "https://example.org/$it", enabled = true) }
        val high = CatalogEntry("high", "Z", "", "", "", "old/alpha", null, null, "a".repeat(64),
            "FM-1_900", "new", false, sourceId = "first", directUrl = "https://example.org/package")
        val low = high.copy(sourceId = "second", repo = "demo/zero")
        val mid = low.copy(id = "mid", name = "Y", repo = "demo/beta", sha256 = "b".repeat(64))
        val measured = low.copy(id = "zero", name = "B", sha256 = "c".repeat(64))
        val missing = low.copy(id = "missing", name = "A", repo = "", sha256 = "d".repeat(64))
        val tie = mid.copy(id = "tie", sha256 = "e".repeat(64))
        val catalog = Catalog(listOf(missing, tie, measured, low, mid, high), "", 0, true, sources, popularity = index)
        val filters = BrowseFilters(sort = FirmwareSort.POPULARITY)
        fun browse(data: Catalog = catalog, f: BrowseFilters = filters, tab: LibraryTab = LibraryTab.CATALOG) =
            CatalogBrowser.entries(data, listOf(LocalPackage(low, 1, 1), LocalPackage(mid, 2, 1)),
                setOf(low.key, mid.key), f, tab)
        assertEquals(listOf(high, mid, tie, measured, missing), browse())
        val reversed = listOf(mid, tie, measured, low, missing)
        assertEquals(reversed, browse(catalog.copy(sources = sources.reversed())))
        assertEquals(reversed, browse(f = filters.copy(sourceId = "second")))
        assertEquals(listOf(mid, low), browse(tab = LibraryTab.FAVORITES))
        assertEquals(listOf(mid, low), browse(tab = LibraryTab.DOWNLOADS))
        assertEquals(emptyList(), browse(f = filters.copy(query = "absent")))
        val empty = catalog.copy(popularity = PopularityIndex.EMPTY)
        assertEquals(browse(f = BrowseFilters()), browse(empty))
        for (sort in listOf(FirmwareSort.NAME, FirmwareSort.NEWEST, FirmwareSort.AUTHOR, FirmwareSort.DOWNLOADED)) {
            val f = filters.copy(sort = sort)
            assertEquals(browse(empty, f), browse(f = f))
            fun offers(rows: List<CatalogEntry>) = rows.associate { it.key to
                Triple(it.sha256, it.directUrl, catalog.downloadBlock(it, 1)) }
            assertEquals(offers(browse(f = f)), offers(browse()))
        }
    }
}
