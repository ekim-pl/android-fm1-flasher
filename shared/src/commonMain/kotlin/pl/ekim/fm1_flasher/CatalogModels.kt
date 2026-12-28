package pl.ekim.fm1_flasher

enum class FlashChip(val labelKey: String) {
    UNKNOWN("chip_unknown"), NEW("chip_new"), OLD("chip_old");
    fun canForce(entry: CatalogEntry) = fm1Package(entry) && !allows(entry) && entry.chip in listOf("unknown", "old") &&
        (entry.chip == "unknown" || this == UNKNOWN)
    fun allows(entry: CatalogEntry, forceUnknown: Boolean) = allows(entry) || (forceUnknown && canForce(entry))
    private fun fm1Package(entry: CatalogEntry) = FirmwareIdentity.fromProduct(entry.product)?.model == "FM-1"
    fun allows(entry: CatalogEntry) = fm1Package(entry) && (entry.chip == "new" || (this == OLD && (entry.chip == "old" || (entry.stock && StockFirmware.eligible(entry)))))
}

data class CatalogEntry(
    val id: String, val name: String, val author: String, val description: String,
    val version: String, val repo: String, val tag: String?, val assetId: String?,
    val sha256: String, val product: String, val chip: String,
    val beta: Boolean, val stock: Boolean = false, val directUrl: String? = null,
    val kinds: Set<String> = setOf("other"), val date: String = "", val cardUrl: String? = null,
    val sourceId: String = CatalogSource.HUB, val site: String? = null, val originalJson: String = "",
    val installerUrl: String? = null,
    val blocked: Boolean = false,
) {
    val dateMillis get() = CatalogDates.millis(date)
    val key get() = CatalogSource.key(sourceId, id)
    val sourceUrl get() = site ?: if (repo.isNotEmpty()) "https://github.com/$repo" else ""
    val embeddedInstallerUrl get() = DanZaiInstaller.urlFor(this)
    val downloadable get() = !blocked && chip != "unsupported" &&
        (directUrl != null || (repo.isNotEmpty() && tag != null && assetId != null) || embeddedInstallerUrl != null)
    val shortDescription get(): String {
        val clean = description.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= 165) return clean
        val sentence = clean.indexOf(". ")
        if (sentence in 40..164) return clean.take(sentence + 1)
        return clean.take(162).substringBeforeLast(' ', clean.take(162)).trimEnd('.', ',') + "…"
    }
}

data class Catalog(val entries: List<CatalogEntry>, val updated: String, val fetchedAt: Long, val fresh: Boolean,
    val sources: List<CatalogSource> = emptyList(), val knownEntries: List<CatalogEntry> = entries,
    val removedKeys: Set<String> = emptySet(),
    val popularity: PopularityIndex = PopularityIndex.EMPTY,
    val watch: FirmwareWatch = FirmwareWatch(),
) {
    fun source(entry: CatalogEntry) = sources.singleOrNull { it.id == entry.sourceId }
    fun downloadBlock(entry: CatalogEntry, now: Long = epochMillis()): AppText? = when {
        entry.blocked || entry.key in blockedKeys -> msg("fw_blocked")
        removed(entry) -> msg("firmware_removed")
        conflicting(entry) -> msg("source_conflict")
        !entry.downloadable -> msg("release_not_identified")
        sources.isNotEmpty() && source(entry)?.active != true -> msg("source_disabled")
        !(if (sources.isEmpty()) fresh else source(entry)?.fresh(now) == true) -> msg("download_stale")
        entry.embeddedInstallerUrl?.let { source(entry)?.permitsPackageDownload(it) != true } == true ->
            msg("network_url_blocked")
        entry.directUrl != null && sources.isNotEmpty() &&
            !(entry.sourceId == CatalogSource.HUB && StockFirmware.eligible(entry)) &&
            source(entry)?.permitsDirectDownload(entry) != true -> msg("network_url_blocked")
        else -> null
    }
    fun canDownload(entry: CatalogEntry, now: Long = epochMillis()) = downloadBlock(entry, now) == null
    val blockedKeys = knownEntries.filter { it.blocked }.map { it.key }.toSet()
    fun removed(entry: CatalogEntry): Boolean {
        if (entry.blocked || entry.key in removedKeys || entry.key in blockedKeys) return true
        if (entry.sourceId == CatalogSource.LOCAL || knownEntries.any { it.key == entry.key }) return false
        if (sources.isNotEmpty()) return source(entry)?.snapshot == true
        // Pinned SMK releases are known offline even before the first catalog snapshot.
        return entry.sourceId != CatalogSource.MVAVE_OPEN || officialSmkCatalogEntries().none {
            it.key == entry.key && it.product == entry.product && it.sha256 == entry.sha256
        }
    }

    fun renamedOffer(entry: CatalogEntry): CatalogEntry? {
        if (entry.blocked || entry.key in blockedKeys || entry.repo.isBlank() || !removed(entry)) return null
        return knownEntries.singleOrNull { offer ->
            offer.key != entry.key && offer.sourceId == entry.sourceId &&
                offer.repo.equals(entry.repo, ignoreCase = true) && offer.sha256 == entry.sha256 &&
                offer.product == entry.product && offer.chip != "unsupported" && offer.downloadable && !removed(offer)
        }
    }

    fun localPackageWithdrawn(entry: CatalogEntry) = removed(entry) && renamedOffer(entry) == null
    fun conflicting(entry: CatalogEntry) = knownEntries.any { it.sha256 == entry.sha256 &&
        it.key !in removedKeys && (it.product != entry.product || it.chip in listOf("old", "new") && entry.chip in listOf("old", "new") && it.chip != entry.chip) }
}

object StockFirmware {
    const val V15_PACKAGE = "db1642b2b6fa5c2cccb11ffd13878068bb28601678d3644049f99dc40e7edb8a"
    fun eligible(entry: CatalogEntry?) = entry?.sha256 == V15_PACKAGE && entry.product == "FM-1_015"
}
object CatalogDates { fun millis(value: String): Long = catalogDateMillis(value) }
internal expect fun catalogDateMillis(value: String): Long
