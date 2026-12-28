package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

/** Paths are relative to private application storage. Writes replace the destination atomically. */
interface AppStorage {
    @Throws(Exception::class) fun read(path: String, limit: Int): ByteArray?
    @Throws(Exception::class) fun write(path: String, bytes: ByteArray)
    @Throws(Exception::class) fun remove(path: String)
    @Throws(Exception::class) fun size(path: String): Long?
    @Throws(Exception::class) fun list(path: String): List<String>
}
interface HttpClient {
    /** Enforce HTTPS host allowlists at every redirect, a total deadline and the byte limit. */
    @Throws(Exception::class) fun get(url: String, limit: Int, artworkOnly: Boolean): ByteArray
}

internal fun JsonObject.string(key: String, default: String = "") = (get(key) as? JsonPrimitive)?.contentOrNull ?: default
internal fun JsonObject.optional(key: String) = string(key).takeIf { it.isNotBlank() }
internal fun JsonObject.flag(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull ?: false
internal fun JsonObject.number(key: String) = (get(key) as? JsonPrimitive)?.longOrNull ?: error("Invalid $key")
internal fun JsonObject.array(key: String) = get(key) as? JsonArray ?: JsonArray(emptyList())
internal fun parseObject(text: String, limit: Int = 4 * 1024 * 1024): JsonObject {
    require(text.length <= limit)
    return parseJsonObject(text, 0, 32768, embedded = false)
}

// An installer embeds a JSON object in JavaScript. Only its strings may contain large Base64 payloads.
internal fun parseEmbeddedObject(text: String, start: Int): JsonObject =
    parseJsonObject(text, start, DanZaiInstaller.MAX_HTML_BYTES, embedded = true)

private fun parseJsonObject(text: String, start: Int, stringLimit: Int, embedded: Boolean): JsonObject {
    var quoted = false; var escaped = false; var depth = 0; var token = 0
    for (index in start until text.length) {
        val c = text[index]
        if (quoted) {
            require(++token <= stringLimit)
            if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') { quoted = false; token = 0 }
        } else when (c) {
            '"' -> { quoted = true; token = 0 }
            '[', '{' -> { require(++depth <= 32); token = 0 }
            ']', '}' -> {
                require(--depth >= 0)
                if (embedded && depth == 0) return Json.parseToJsonElement(text.substring(start, index + 1)).jsonObject
                token = 0
            }
            ',', ':', ' ', '\r', '\n', '\t' -> token = 0
            else -> require(++token <= 256)
        }
    }
    require(!embedded && !quoted && depth == 0)
    return Json.parseToJsonElement(text).jsonObject
}

object CatalogCodec {
    fun parse(text: String, source: CatalogSource = CatalogSource.hub): Pair<List<CatalogEntry>, String> {
        val document = parseDocument(text, source)
        return document.entries to document.updated
    }

    internal data class Document(val entries: List<CatalogEntry>, val updated: String, val license: String = "")

    internal fun parseDocument(text: String, source: CatalogSource): Document {
        val root = parseObject(text)
        require(root["firmwares"] is JsonArray) { invalid(msg("catalog_invalid")) }
        val records = root.array("firmwares")
        require(records.size <= 5000) { invalid(msg("catalog_too_large")) }
        val mutant = source.isMutantCloud
        if (mutant) require(records.isNotEmpty() && root["count"] == JsonPrimitive(records.size) &&
            root.optional("updated") != null && (root["stock"] == null || root["stock"] == JsonNull || root["stock"] is JsonObject)) {
            invalid(msg("catalog_invalid"))
        }
        fun validSize(item: JsonObject): Boolean {
            val size = item["size"] as? JsonPrimitive
            require(size != null && !size.isString && size.longOrNull != null &&
                item.string("pkg").startsWith("https://") && source.resolve(item.string("pkg")) != null) {
                invalid(msg("catalog_invalid"))
            }
            return item.number("size") in 960L..FirmwarePackage.MAX_SIZE.toLong()
        }
        val entries = records.mapNotNull { value ->
            val item = value.jsonObject
            val repo = item.string("repo"); val hash = item.string("sha256"); val product = item.string("product")
            if (source.id == CatalogSource.AWESOME_UNSTABLE && item.optional("sha256") == null &&
                item.optional("product") == null && item.string("name").isNotBlank()) return@mapNotNull null
            require(valid(item.string("id"), repo, hash, product, allowUnsupported = true) &&
                item.string("name").isNotBlank()) { invalid(msg("catalog_invalid")) }
            val sizeAllowed = !mutant || validSize(item)
            val supported = FirmwareIdentity.fromProduct(product) != null && sizeAllowed
            val chip = if (mutant) item.string("chip").takeIf { it == "old" || it == "new" } ?: "unknown"
                else item.string("chip", "unknown")
            val kind = item["kind"]
            val artwork = item.optional("card") ?: item.optional("image")
            val card = artwork?.let {
                val path = if (mutant || source.permitsMutantArtwork(it)) it.substringBefore('?') else it
                source.resolve(path)
            }
            val direct = if (source.id == CatalogSource.HUB || !supported) null else
                item.optional("pkg")?.let { source.resolve(it) }?.takeUnless {
                    source.id == CatalogSource.AWESOME_TFH && it.startsWith("https://github.com/$repo/releases/download/", true)
                }
            CatalogEntry(item.string("id"), item.string("name"), item.string("author"), item.string("what"),
                item.string("version"), repo, item.optional("tag"), item.optional("asset")?.substringBefore(' ')?.takeIf { it.matches(Regex("[0-9]+")) },
                hash, product, if (supported) chip else "unsupported", item.flag("beta"),
                directUrl = direct, sourceId = source.id, site = item.optional("site")?.let { source.resolve(it) }, kinds = when(kind) {
                    is JsonArray -> kind.map { it.jsonPrimitive.content }.toSet()
                    is JsonPrimitive -> setOf(kind.content)
                    else -> setOf("other")
                }, date = item.optional("published") ?: item.string("date"), cardUrl = card,
                installerUrl = item.optional("install")?.let(source::resolveInstallerUrl),
                blocked = item.flag("blocked") || item.flag("withdrawn")).let { entry ->
                if (card == null || source.permitsEntryArtwork(entry, rawArtworkUrl(card))) entry
                else entry.copy(cardUrl = null)
            }
        }.toMutableList()
        if (mutant) require(entries.any { it.chip != "unsupported" } && entries.none { it.id == "mvave-stock" }) {
            invalid(msg("catalog_invalid"))
        }
        (root["stock"] as? JsonObject)?.let { stock ->
            val match = Regex("https://github.com/([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)/blob/([a-f0-9]{40})/(.+)").matchEntire(stock.string("source"))
            val hash = stock.string("sha256")
            val product = stock.string("product")
            if (mutant) require(validSize(stock) && FirmwareIdentity.fromProduct(product) != null &&
                stock.string("source").startsWith("https://") && source.resolve(stock.string("source")) != null) {
                invalid(msg("catalog_invalid"))
            }
            val repo = match?.groupValues?.get(1).orEmpty()
            require(valid("mvave-stock", repo, hash, product, allowUnsupported = true)) { invalid(msg("catalog_invalid")) }
            val direct = if (source.id == CatalogSource.HUB) match?.let {
                "https://raw.githubusercontent.com/$repo/${it.groupValues[2]}/${it.groupValues[3]}"
            } else stock.optional("pkg")?.let(source::resolve)
            entries.add(0, CatalogEntry("mvave-stock", "M‑VAVE · stock firmware", "M‑VAVE", "", product,
                repo, null, null, hash, product, if (FirmwareIdentity.fromProduct(product) != null) "unknown" else "unsupported",
                false, source.id == CatalogSource.HUB && hash == StockFirmware.V15_PACKAGE && product == "FM-1_015",
                direct, setOf("stock"), sourceId = source.id, site = stock.optional("source")?.let(source::resolve)))
        }
        require((source.id != CatalogSource.HUB || entries.isNotEmpty()) &&
            entries.map { it.id }.distinct().size == entries.size) { invalid(msg("catalog_invalid")) }
        val license = when (val value = root["license"]) {
            is JsonObject -> value.toString()
            else -> root.string("license")
        }
        return Document(entries, root.string("updated"), license.takeIf { it.length <= 16000 }.orEmpty())
    }
    internal fun valid(id: String, repo: String, hash: String, product: String, allowUnsupported: Boolean = false) =
        id.length in 1..256 && (repo.isEmpty() || validRepo(repo)) && hash.matches(Regex("[a-f0-9]{64}")) &&
        product.isNotBlank() && (allowUnsupported || FirmwareIdentity.fromProduct(product) != null)

    internal fun encode(entry: CatalogEntry) = buildJsonObject {
        put("id", entry.id); put("name", entry.name); put("author", entry.author); put("description", entry.description)
        put("version", entry.version); put("repo", entry.repo); put("tag", entry.tag); put("assetId", entry.assetId)
        put("sha256", entry.sha256); put("product", entry.product); put("chip", entry.chip); put("beta", entry.beta)
        put("stock", entry.stock); put("directUrl", entry.directUrl); put("date", entry.date); put("cardUrl", entry.cardUrl)
        put("sourceId", entry.sourceId); put("site", entry.site); put("installerUrl", entry.installerUrl); put("blocked", entry.blocked)
        put("kinds", JsonArray(entry.kinds.map(::JsonPrimitive)))
    }
    internal fun decode(item: JsonObject, allowUnsupported: Boolean = false): CatalogEntry {
        require(valid(item.string("id"), item.string("repo"), item.string("sha256"), item.string("product"), allowUnsupported))
        return CatalogEntry(item.string("id"), item.string("name"), item.string("author"), item.string("description"), item.string("version"),
            item.string("repo"), item.optional("tag"), item.optional("assetId"), item.string("sha256"), item.string("product"), item.string("chip"),
            item.flag("beta"), item.flag("stock"), item.optional("directUrl"), item.array("kinds").map { it.jsonPrimitive.content }.toSet(), item.string("date"), item.optional("cardUrl"),
            sourceId = item.string("sourceId", CatalogSource.HUB), site = item.optional("site"),
            installerUrl = item.optional("installerUrl"), blocked = item.flag("blocked"))
    }
}

fun allowedUrl(url: String, artworkOnly: Boolean = false): Boolean {
    val match = Regex("https://([A-Za-z0-9.-]+)(?::443)?(/[^#]*)?").matchEntire(url) ?: return false
    val hosts = if (artworkOnly) setOf("thefirmwarehub.com") else setOf("thefirmwarehub.com", "api.github.com", "github.com", "raw.githubusercontent.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    return match.groupValues[1].lowercase() in hosts ||
        (!artworkOnly && UrlScope.contains("https://open.m-vave.com/releases/smk37/", url))
}

/** Common repository retains the Android metadata format and immutable SHA-256 package blobs. */
class FirmwareRepository(private val storage: AppStorage, private val http: HttpClient, private val clock: () -> Long,
                         private val bundled: List<CatalogEntry> = emptyList(), multiSource: Boolean = false,
                         builtinOpen: () -> String = { "" }) {
    private val sources = if (multiSource) PortableSources(storage, http, clock, builtinOpen) { !settings().offline } else null
    fun saveSource(id: String, name: String, url: String, hours: Int, packages: Set<String>, artwork: Set<String>,
                   provider: CatalogProviderType?, packageChips: Map<String, String>) =
        checkNotNull(sources).configure(id, name, url, hours, packages, artwork, provider, packageChips)
    fun editWatch(edit: WatchEdit) = checkNotNull(sources).editWatch(edit)
    fun moveSource(id: String, delta: Int) = checkNotNull(sources).move(id, delta)
    fun enableSource(id: String, enabled: Boolean) = checkNotNull(sources).enable(id, enabled)
    fun removeSource(id: String) = checkNotNull(sources).remove(id)
    fun restoreSources() = checkNotNull(sources).restore()
    fun checkSource(id: String, experimental: Boolean): Catalog {
        check(!settings().offline) { failed(msg("offline_refresh_blocked")) }
        return checkNotNull(sources).refresh(id, experimental)
    }

    companion object { const val DAY = 86_400_000L }
    var settingsRepaired = false
        private set
    val problems = mutableListOf<AppText>()
    private fun text(path: String, limit: Int = 128000) = storage.read(path, limit)?.decodeToString()
    private fun writeText(path: String, value: String) = storage.write(path, value.encodeToByteArray())
    fun cached(): Catalog? = sources?.cached() ?: withBundled(cachedHub())
    private fun withBundled(hub: Catalog?): Catalog? {
        if (bundled.isEmpty()) return hub
        val now = clock()
        val entries = hub?.entries.orEmpty() + bundled
        val open = CatalogSource.mvaveOpen.copy(snapshot = true, checkedAt = now, entryCount = bundled.size)
        val hubSource = CatalogSource.hub.copy(snapshot = hub != null, checkedAt = hub?.fetchedAt ?: 0L)
        return Catalog(entries, hub?.updated.orEmpty(), hub?.fetchedAt ?: now, hub?.fresh == true, listOf(hubSource, open))
    }

    private fun cachedHub(): Catalog? {
        val json = text("catalog.json", 4 * 1024 * 1024) ?: return null
        val stamp = text("catalog-fetched.txt")?.toLongOrNull() ?: 0L
        val (entries, updated) = CatalogCodec.parse(json)
        return Catalog(entries, updated, stamp, clock() >= stamp && clock() - stamp < DAY)
    }
    fun refresh(): Catalog {
        if (sources != null) {
            check(!settings().offline) { failed(msg("offline_refresh_blocked")) }
            return sources.refresh()
        }
        val existing = runCatching { cachedHub() }.getOrNull()
        if (existing?.fresh == true) return checkNotNull(withBundled(existing))
        val stamp = maxOf(text("catalog-fetched.txt")?.toLongOrNull() ?: 0, text("catalog-attempt.txt")?.toLongOrNull() ?: 0)
        val now = clock()
        if (now >= stamp && now - stamp < DAY) return withBundled(existing) ?: failed(msg("catalog_retry_later"))
        writeText("catalog-attempt.txt", now.toString())
        return try {
            val json = http.get("https://thefirmwarehub.com/catalog.json", 4 * 1024 * 1024, false).decodeToString()
            CatalogCodec.parse(json)
            writeText("catalog.json", json); writeText("catalog-fetched.txt", now.toString())
            checkNotNull(cached())
        } catch (failure: Exception) { withBundled(existing?.copy(fresh = false)) ?: throw failure }
    }
    fun settings(): LibrarySettings {
        val raw = storage.read("library/settings.json", 128000) ?: return LibrarySettings()
        return try {
            val json = parseObject(raw.decodeToString())
            LibrarySettings(json.array("favorites").map { it.jsonPrimitive.content }.toSet(), json.flag("offline"), json.optional("selectedId"))
        } catch (_: Exception) {
            storage.write("library/settings.invalid", raw)
            settingsRepaired = true
            LibrarySettings(offline = true).also(::saveSettings)
        }
    }
    fun saveSettings(settings: LibrarySettings) = writeText("library/settings.json", buildJsonObject {
        put("favorites", JsonArray(settings.favorites.sorted().map(::JsonPrimitive))); put("offline", settings.offline); put("selectedId", settings.selectedId)
    }.toString())
    // Keep old unscoped Hub file names without aliasing another source's scoped key.
    private fun localId(id: String): String {
        val bare = id.removePrefix("${CatalogSource.HUB}/")
        return if ('/' in bare) id else bare
    }
    private fun recordPath(id: String) = "library/records/${platformSha256(localId(id).encodeToByteArray())}.json"
    private fun packagePath(hash: String): String {
        require(hash.matches(Regex("[a-f0-9]{64}")))
        return "library/packages/$hash.fwsc"
    }
    private fun record(path: String): LocalPackage {
        val json = parseObject(text(path) ?: error("Missing package"))
        val saved = LocalPackage(CatalogCodec.decode(json.getValue("entry").jsonObject), json.number("downloadedAt"), json.number("bytes"), origin = json.optional("origin"))
        require(saved.bytes in 960..FirmwarePackage.MAX_SIZE.toLong())
        return saved
    }
    fun list(): List<LocalPackage> {
        problems.clear()
        return storage.list("library/records").filter { it.endsWith(".json") }.mapNotNull { name ->
            try {
                record("library/records/$name").also {
                    check(recordPath(it.entry.key) == "library/records/$name")
                    check(storage.size(packagePath(it.entry.sha256)) == it.bytes)
                }
            } catch (_: Exception) { problems += msg("local_package_unreadable", name.take(12)); null }
        }.sortedBy { it.entry.name.lowercase() }
    }
    fun downloads(catalog: Catalog?): List<LocalPackage> = list().map { saved ->
        // Keep invalid records visible for removal while blocking them from installation.
        saved.copy(entry = try { effectiveEntry(saved, catalog) }
            catch (_: Exception) { saved.entry.copy(chip = "unsupported") })
    }

    private fun effectiveEntry(saved: LocalPackage, catalog: Catalog?): CatalogEntry {
        val latest = catalog?.renamedOffer(saved.entry) ?: catalog?.knownEntries?.singleOrNull { it.key == saved.entry.key }
        val current = if (latest?.sha256 == saved.entry.sha256) latest else saved.entry
        return resolveDeclarations(current.withPolicy(catalog?.source(current)),
            catalog?.knownEntries.orEmpty().filter { it.sha256 == saved.entry.sha256 }, catalog).copy(id = saved.entry.id)
    }

    val archive = FirmwareArchive(storage)
    private fun current(id: String) = recordPath(id).takeIf { storage.size(it) != null }?.let(::record)

    fun editRevision(entry: CatalogEntry, edit: RevisionEdit) {
        archive.edit(entry, edit, current(entry.key))
        prune()
    }

    fun analysisFile(entry: CatalogEntry): PickedFile {
        val saved = archive.resolve(entry.key, entry.sha256) { current(entry.key) }
        check(saved.entry.key == entry.key && saved.entry.sha256 == entry.sha256 &&
            saved.entry.product == entry.product) { failed(msg("local_package_changed")) }
        val raw = storage.read(packagePath(entry.sha256), FirmwarePackage.MAX_SIZE) ?: failed(msg("local_file_invalid"))
        check(raw.size.toLong() == saved.bytes && FirmwarePackage.sha256(raw) == entry.sha256) {
            failed(msg("local_file_invalid"))
        }
        return PickedFile("${entry.product}.fwsc", raw)
    }

    fun load(id: String, catalog: Catalog? = cached(), hash: String? = null): Pair<LocalPackage, FirmwarePackage> {
        val saved = archive.resolve(id, hash) { current(id) }
        check(saved.entry.id == id || saved.entry.key == id)
        val effective = effectiveEntry(saved, catalog)
        val bytes = storage.read(packagePath(saved.entry.sha256), FirmwarePackage.MAX_SIZE) ?: failed(msg("local_file_invalid"))
        check(bytes.size.toLong() == saved.bytes) { failed(msg("local_file_invalid")) }
        return saved.copy(entry = effective) to FirmwarePackage.parse(bytes, effective.sha256, effective.product)
    }
    fun save(entry: CatalogEntry, bytes: ByteArray, origin: String? = null) {
        FirmwarePackage.parse(bytes, entry.sha256, entry.product)
        require(CatalogCodec.valid(entry.id, entry.repo, entry.sha256, entry.product))
        val record = buildJsonObject { put("entry", CatalogCodec.encode(entry)); put("downloadedAt", clock()); put("bytes", bytes.size); put("origin", origin) }.toString()
        require(record.encodeToByteArray().size <= 128000)
        storage.write(packagePath(entry.sha256), bytes)
        archive.beforeReplace(current(entry.key), entry)
        writeText(recordPath(entry.key), record)
        runCatching { archive.afterReplace(entry) }
        prune()
    }
    fun remove(id: String) {
        storage.remove(recordPath(id)); clearSelection(id)
        prune()
    }
    private fun clearSelection(id: String) {
        val prefs = settings()
        if (prefs.selectedId?.let(::localId) == localId(id)) saveSettings(prefs.copy(selectedId = null))
    }
    fun clearDownloads() {
        val keep = archive.retained()
        storage.list("library/records").forEach { storage.remove("library/records/$it") }
        storage.list("library/packages").filterNot { it.removeSuffix(".fwsc") in keep }
            .forEach { storage.remove("library/packages/$it") }
        saveSettings(settings().copy(selectedId = null))
    }
    private fun prune() {
        val records = storage.list("library/records").filter { it.endsWith(".json") }
        val used = runCatching { records.map { record("library/records/$it").entry.sha256 }.toSet() + archive.retained() }.getOrNull() ?: return
        storage.list("library/packages").filter { it.endsWith(".fwsc") && it.removeSuffix(".fwsc") !in used }.forEach { storage.remove("library/packages/$it") }
    }
    fun downloadBytes(entry: CatalogEntry): ByteArray {
        if (entry in bundled && sources == null) return fetch(entry)
        val catalog = refresh()
        val current = catalog.entries.singleOrNull { it.key == entry.key && it.sha256 == entry.sha256 }
            ?: failed(msg("download_stale"))
        catalog.downloadBlock(current, clock())?.let { failed(it) }
        return fetch(current)
    }

    private fun fetch(entry: CatalogEntry): ByteArray {
        entry.embeddedInstallerUrl?.let { url ->
            check(sources != null) { failed(msg("network_url_blocked")) }
            return DanZaiInstaller.extract(entry, http.getExact(url, DanZaiInstaller.MAX_HTML_BYTES))
        }
        val url = entry.directUrl ?: run {
            check(entry.tag != null && entry.assetId != null) { failed(msg("release_not_identified")) }
            val tag = entry.tag.encodeToByteArray().joinToString("") { byte ->
                val c = (byte.toInt() and 255).toChar()
                if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") c.toString() else "%" + (byte.toInt() and 255).toString(16).padStart(2, '0')
            }
            val release = parseObject(http.get("https://api.github.com/repos/${entry.repo}/releases/tags/$tag", 2 * 1024 * 1024, false).decodeToString())
            val asset = release.array("assets").map { it.jsonObject }.singleOrNull { it.string("id") == entry.assetId && it.string("name").endsWith(".fwsc", true) }
                ?: failed(msg("release_asset_missing"))
            asset.string("browser_download_url").also { check(it.startsWith("https://github.com/${entry.repo}/releases/download/", true) && allowedUrl(it) && '?' !in it && '#' !in it) { failed(msg("release_url_invalid")) } }
        }
        val raw = if (sources != null) http.getPackage(url) else {
            check(allowedUrl(url)) { failed(msg("network_url_blocked")) }
            http.get(url, FirmwarePackage.MAX_SIZE, false)
        }
        return raw.also { FirmwarePackage.parse(it, entry.sha256, entry.product) }
    }
    fun download(entry: CatalogEntry) {
        save(entry, downloadBytes(entry))
        clearSelection(entry.key)
    }
}
