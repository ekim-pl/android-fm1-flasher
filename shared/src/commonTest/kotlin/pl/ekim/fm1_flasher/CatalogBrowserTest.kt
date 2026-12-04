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
}
