package pl.ekim.fm1_flasher


enum class FirmwareCategory(val key: String?, val labelKey: String) {
    ALL(null, "category_all"), SYNTH("synth", "category_synth"), GROOVE("groove", "category_groove"),
    DRUMS("drums", "category_drums"), TRACKER("tracker", "category_tracker"), CHORDS("chords", "category_chords"),
    DEV("dev", "category_dev"), STOCK("stock", "category_stock"), OTHER("other", "category_other");
}

enum class FirmwareSort(val labelKey: String) { NAME("sort_name"), NEWEST("sort_newest"), AUTHOR("sort_author"), DOWNLOADED("sort_downloaded"), POPULARITY("sort_popularity") }
enum class LibraryTab(val labelKey: String, val icon: String, val analyticsScreen: AnalyticsScreen) {
    DEVICES("fleet_devices", "▤", AnalyticsScreen.DEVICES),
    TASKS("fleet_tasks", "⇅", AnalyticsScreen.TASKS),
    CATALOG("tab_catalog", "▦", AnalyticsScreen.CATALOG),
    BANKS("banks_tab", "♬", AnalyticsScreen.CATALOG),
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
    data class Row(val groupKey: String, val primary: CatalogEntry, val offers: List<CatalogEntry>,
        val downloadedAt: Long)
    data class Results(val rows: List<Row>, val totalInTab: Int) {
        val entries get() = rows.map { it.primary }
    }

    private val digest = Regex("[0-9a-f]{64}")
    private fun groupKey(entry: CatalogEntry): String =
        if (digest.matches(entry.sha256) && FirmwareIdentity.fromProduct(entry.product) != null)
            "pkg/${entry.product}/${entry.sha256}"
        else "key/${entry.key}"

    private val whitespace = Regex("\\s+")

    private fun String.searchText() = lowercase().map { char ->
        val index = "ąćęłńóśźż".indexOf(char)
        if (index >= 0) "acelnoszz"[index] else char
    }.joinToString("")

    fun entries(catalog: Catalog?, local: List<LocalPackage>, favorites: Set<String>, filters: BrowseFilters,
        tab: LibraryTab): List<CatalogEntry> = results(catalog, local, favorites, filters, tab).entries

    fun savedOffers(catalog: Catalog?, local: List<LocalPackage>): Map<String, LocalPackage> =
        local.associateByTo(linkedMapOf()) { it.entry.key }.apply {
            for (saved in local) {
                val offer = catalog?.renamedOffer(saved.entry) ?: continue
                if (offer.key !in this) put(offer.key, saved)
            }
        }

    fun results(catalog: Catalog?, local: List<LocalPackage>, favorites: Set<String>, filters: BrowseFilters,
        tab: LibraryTab): Results {
        val saved = savedOffers(catalog, local)
        val combined = linkedMapOf<String, CatalogEntry>()
        (if (tab == LibraryTab.FAVORITES) catalog?.knownEntries else catalog?.entries)?.forEach { combined[it.key] = it }
        local.forEach { saved ->
            val visibleSource = catalog?.source(saved.entry)?.active != false
            val replacement = catalog?.renamedOffer(saved.entry)
            if (tab == LibraryTab.CATALOG && replacement != null && replacement.key in combined && saved.entry.key !in favorites) return@forEach
            if ((visibleSource || tab == LibraryTab.DOWNLOADS || tab == LibraryTab.FAVORITES) &&
                (saved.entry.key !in combined || tab == LibraryTab.DOWNLOADS)) combined[saved.entry.key] = saved.entry
        }
        // Count distinct firmware in this tab before applying the user's filters.
        when (tab) {
            LibraryTab.FAVORITES -> combined.keys.retainAll(favorites)
            LibraryTab.DOWNLOADS -> combined.keys.retainAll(local.map { it.entry.key }.toSet())
            else -> Unit
        }
        val terms = filters.query.trim().searchText().split(whitespace).filter(String::isNotEmpty)
        val sourceNames = catalog?.sources.orEmpty().associate { it.id to it.name }
        fun matches(entry: CatalogEntry) =
            (filters.sourceId == null || filters.sourceId == entry.sourceId) &&
            (filters.model == null || FirmwareIdentity.fromProduct(entry.product)?.instrumentModel == filters.model) &&
            (terms.isEmpty() || listOf(entry.name, entry.author, entry.description, entry.version, entry.repo,
                entry.kinds.joinToString(" "), sourceNames[entry.sourceId].orEmpty()).joinToString(" ").searchText()
                .let { searchable -> terms.all { it in searchable } }) &&
                (filters.category.key == null || filters.category.key in entry.kinds) &&
                (!filters.downloadedOnly || entry.key in saved) &&
                (!filters.favoritesOnly || entry.key in favorites)

        // Rank whole offers. A match never borrows metadata or permissions from another source.
        val ranks = catalog?.sources.orEmpty().mapIndexed { index, source -> source.id to index }.toMap()
        val priority = compareBy<CatalogEntry> { ranks[it.sourceId] ?: Int.MAX_VALUE }
            .thenBy { it.sourceId }.thenBy { it.id }
        val groups = combined.values.groupBy(::groupKey)
        val rows = groups.mapNotNull { (key, candidates) ->
            val offers = candidates.sortedWith(priority)
            val matching = offers.filter(::matches)
            val primary = matching.firstOrNull() ?: return@mapNotNull null
            Row(key, primary, offers, matching.maxOf { saved[it.key]?.downloadedAt ?: 0L })
        }
        return Results(rows.sortedWith(rowOrder(filters.sort, catalog)), groups.size)
    }

    fun rowOrder(sort: FirmwareSort, catalog: Catalog?): Comparator<Row> {
        val byName = compareBy<Row> { it.primary.name.lowercase() }.thenBy { it.groupKey }
        return when (sort) {
            FirmwareSort.NAME -> byName
            FirmwareSort.AUTHOR -> compareBy<Row> { it.primary.author.lowercase() }.then(byName)
            FirmwareSort.NEWEST -> compareByDescending<Row> { it.primary.dateMillis }.then(byName)
            FirmwareSort.DOWNLOADED -> compareByDescending<Row> { it.downloadedAt }.then(byName)
            FirmwareSort.POPULARITY -> compareByDescending<Row> {
                catalog?.popularity?.lookup(it.primary.repo)?.score ?: -1.0
            }.then(byName)
        }
    }

    fun updates(catalog: Catalog?, local: List<LocalPackage>): List<CatalogEntry> {
        val latest = catalog?.entries?.associateBy { it.key }.orEmpty()
        return local.mapNotNull { saved -> latest[saved.entry.key]?.takeIf { it.sha256 != saved.entry.sha256 && it.downloadable } }
    }
}
