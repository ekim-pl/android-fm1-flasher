package pl.ekim.fm1_flasher


enum class FirmwareCategory(val key: String?, val labelKey: String) {
    ALL(null, "category_all"), SYNTH("synth", "category_synth"), GROOVE("groove", "category_groove"),
    DRUMS("drums", "category_drums"), TRACKER("tracker", "category_tracker"), CHORDS("chords", "category_chords"),
    DEV("dev", "category_dev"), STOCK("stock", "category_stock"), OTHER("other", "category_other");
}

enum class FirmwareSort(val labelKey: String) { NAME("sort_name"), NEWEST("sort_newest"), AUTHOR("sort_author"), DOWNLOADED("sort_downloaded") }
enum class LibraryTab(val labelKey: String, val icon: String, val analyticsScreen: AnalyticsScreen) {
    DEVICES("fleet_devices", "▤", AnalyticsScreen.DEVICES),
    TASKS("fleet_tasks", "⇅", AnalyticsScreen.TASKS),
    CATALOG("tab_catalog", "▦", AnalyticsScreen.CATALOG),
    BANKS("dx_banks", "♬", AnalyticsScreen.CATALOG),
    FAVORITES("tab_favorites", "★", AnalyticsScreen.FAVORITES),
    DOWNLOADS("tab_downloads", "↓", AnalyticsScreen.DOWNLOADS),
    LOGGER("tab_logger", "≋", AnalyticsScreen.LOGGER),
    FLASHER("tab_flasher", "↗", AnalyticsScreen.FLASHER),
    ABOUT("tab_about", "ⓘ", AnalyticsScreen.ABOUT),
}
data class BrowseFilters(val query: String = "", val category: FirmwareCategory = FirmwareCategory.ALL,
    val sort: FirmwareSort = FirmwareSort.NAME, val downloadedOnly: Boolean = false, val favoritesOnly: Boolean = false,
    val sourceId: String? = null, val model: InstrumentModel? = null)

object CatalogBrowser {
    data class Results(val entries: List<CatalogEntry>, val totalInTab: Int)

    private val whitespace = Regex("\\s+")

    private fun String.searchText() = lowercase().map { char ->
        val index = "ąćęłńóśźż".indexOf(char)
        if (index >= 0) "acelnoszz"[index] else char
    }.joinToString("")

    fun entries(catalog: Catalog?, local: List<LocalPackage>, favorites: Set<String>, filters: BrowseFilters,
        tab: LibraryTab): List<CatalogEntry> = results(catalog, local, favorites, filters, tab).entries

    fun results(catalog: Catalog?, local: List<LocalPackage>, favorites: Set<String>, filters: BrowseFilters,
        tab: LibraryTab): Results {
        val saved = local.associateBy { it.entry.key }
        val combined = linkedMapOf<String, CatalogEntry>()
        (if (tab == LibraryTab.FAVORITES) catalog?.knownEntries else catalog?.entries)?.forEach { combined[it.key] = it }
        local.forEach { saved ->
            val visibleSource = catalog?.source(saved.entry)?.active != false
            if ((visibleSource || tab == LibraryTab.DOWNLOADS || tab == LibraryTab.FAVORITES) &&
                (saved.entry.key !in combined || tab == LibraryTab.DOWNLOADS)) combined[saved.entry.key] = saved.entry
        }
        // Count distinct firmware in this tab before applying the user's filters.
        when (tab) {
            LibraryTab.FAVORITES -> combined.keys.retainAll(favorites)
            LibraryTab.DOWNLOADS -> combined.keys.retainAll(saved.keys)
            else -> Unit
        }
        val terms = filters.query.trim().searchText().split(whitespace).filter(String::isNotEmpty)
        val sourceNames = catalog?.sources.orEmpty().associate { it.id to it.name }
        val visible = combined.values.filter { entry ->
            (filters.sourceId == null || filters.sourceId == entry.sourceId) &&
            (filters.model == null || FirmwareIdentity.fromProduct(entry.product)?.instrumentModel == filters.model) &&
            (terms.isEmpty() || listOf(entry.name, entry.author, entry.description, entry.version, entry.repo,
                entry.kinds.joinToString(" "), sourceNames[entry.sourceId].orEmpty()).joinToString(" ").searchText()
                .let { searchable -> terms.all { it in searchable } }) &&
                (filters.category.key == null || filters.category.key in entry.kinds) &&
                (!filters.downloadedOnly || entry.key in saved) &&
                (!filters.favoritesOnly || entry.key in favorites)
        }

        val byName = Comparator<CatalogEntry> { a, b -> a.name.lowercase().compareTo(b.name.lowercase()).takeIf { it != 0 } ?: a.key.compareTo(b.key) }
        val sorted = when (filters.sort) {
            FirmwareSort.NAME -> visible.sortedWith(byName)
            FirmwareSort.AUTHOR -> visible.sortedWith(Comparator<CatalogEntry> { a, b -> a.author.lowercase().compareTo(b.author.lowercase()) }.then(byName))
            FirmwareSort.NEWEST -> visible.sortedWith(compareByDescending<CatalogEntry> { it.dateMillis }.then(byName))
            FirmwareSort.DOWNLOADED -> visible.sortedWith(compareByDescending<CatalogEntry> { saved[it.key]?.downloadedAt ?: 0L }.then(byName))
        }
        return Results(sorted, combined.size)
    }

    fun updates(catalog: Catalog?, local: List<LocalPackage>): List<CatalogEntry> {
        val latest = catalog?.entries?.associateBy { it.key }.orEmpty()
        return local.mapNotNull { saved -> latest[saved.entry.key]?.takeIf { it.sha256 != saved.entry.sha256 && it.downloadable } }
    }
}
