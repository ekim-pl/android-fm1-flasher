package pl.ekim.fm1_flasher

class PickedFile(val name: String, val data: ByteArray)

/** Optional native host capability. The library worker waits for the system picker, never the UI thread. */
interface PortableFiles {
    @Throws(Exception::class)
    fun pick(extensions: List<String>, limit: Int): PickedFile?
    @Throws(Exception::class)
    fun exportFile(name: String, data: ByteArray)
}

/** Merge declarations for exactly one binary, including disabled sources and known withdrawals. */
internal fun resolveDeclarations(entry: CatalogEntry, declarations: List<CatalogEntry>, catalog: Catalog?): CatalogEntry {
    val claims = declarations + entry
    check(claims.none { catalog?.localPackageWithdrawn(it) == true }) { failed(msg("firmware_removed")) }
    check(claims.all { it.sha256 == entry.sha256 && it.product == entry.product }) { failed(msg("source_conflict")) }
    val chips = claims.map { it.chip } + catalog?.sources.orEmpty().mapNotNull { it.packageChips[entry.sha256] }
    check("unsupported" !in chips) { failed(msg("chip_not_supported")) }
    val known = chips.filter { it == "old" || it == "new" }.distinct()
    check(known.size <= 1) { failed(msg("source_conflict")) }
    return known.singleOrNull()?.let { entry.copy(chip = it) } ?: entry
}

fun FirmwareRepository.importFirmware(raw: ByteArray, catalog: Catalog?, filename: String? = null, origin: String? = filename): CatalogEntry {
    require(raw.size in 960..FirmwarePackage.MAX_SIZE) { invalid(msg("package_invalid_size")) }
    val image = FirmwarePackage.inspect(raw)
    val product = image.identity.toString()
    val hash = image.sha256
    val official = if (image.identity.instrumentModel == InstrumentModel.FM1) null else
        officialSmkCatalogEntries().singleOrNull { it.product == product && it.sha256 == hash }
            ?: failed(msg("install_transition_unsupported"))
    val local = CatalogEntry(hash, filename?.take(120)?.takeIf { it.isNotBlank() } ?: product,
        "", "", image.identity.version, "", null, null, hash, product, "unknown", false,
        sourceId = CatalogSource.LOCAL)
    val saved = list().map { it.entry }
    val known = catalog?.knownEntries.orEmpty().filter { it.sha256 == hash }
    val claims = known + saved.filter { prior -> prior.sha256 == hash && known.none { it.key == prior.key } }
    val preferred = official ?: known.ifEmpty { claims }.minWithOrNull(compareByDescending<CatalogEntry> { it.stock }
        .thenByDescending { it.chip == "old" || it.chip == "new" }.thenBy { it.key }) ?: local
    check(preferred.product == product) { failed(msg("source_conflict")) }
    val effective = resolveDeclarations(preferred, claims, catalog)
    // An existing older version might already be pinned to a job. Keep both versions.
    val entry = if (saved.any { it.key == effective.key && it.sha256 != hash })
        local.copy(chip = effective.chip, stock = effective.stock) else effective
    save(entry, raw, origin)
    return entry
}

/** One verified in-memory backup for this app session. Restoring never selects or installs it. */
class PackageUndo(
    private val repository: FirmwareRepository,
    private val storage: AppStorage,
    private val pinned: (String) -> Boolean = { false },
) {
    private var removed: Pair<CatalogEntry, ByteArray>? = null
    val available get() = removed != null

    fun remove(id: String) {
        val key = if ('/' in id) id else CatalogSource.key(CatalogSource.HUB, id)
        check(!pinned(key)) { failed(msg("fleet_package_pinned")) }
        val record = repository.list().singleOrNull { it.entry.key == key }
        val backup = record?.let {
            val entry = it.entry
            runCatching {
                val bytes = checkNotNull(storage.read("library/packages/${entry.sha256}.fwsc", FirmwarePackage.MAX_SIZE))
                FirmwarePackage.parse(bytes, entry.sha256, entry.product)
                entry to bytes
            }.getOrNull()
        }
        repository.remove(key)
        removed = backup
    }

    fun undo() {
        val (entry, bytes) = removed ?: return
        check(!pinned(entry.key) && repository.list().none { it.entry.key == entry.key }) { failed(msg("fleet_package_pinned")) }
        repository.save(entry, bytes)
        clear()
    }

    fun clear() { removed = null }
}
