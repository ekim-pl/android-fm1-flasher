package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

/** Native transport for user-approved public URLs. No redirects, cookies or credentials. */
interface ExactHttpClient : HttpClient {
    @Throws(Exception::class)
    fun fetchExact(url: String, limit: Int): ByteArray
}

fun HttpClient.getExact(url: String, limit: Int): ByteArray {
    val address = UrlScope.canonical(url)
    require(limit > 0 && address.length <= 4096 && address.none { it.isWhitespace() || it.isISOControl() })
    return (if (this is ExactHttpClient) fetchExact(address, limit) else get(address, limit, false))
        .also { require(it.size <= limit) }
}

internal fun HttpClient.getPackage(url: String): ByteArray {
    val address = UrlScope.canonical(url)
    // Only GitHub release downloads can follow a redirect to GitHub's signed CDN URLs.
    return if (address.startsWith("https://github.com/") && "/releases/download/" in address)
        get(address, FirmwarePackage.MAX_SIZE, false) else getExact(address, FirmwarePackage.MAX_SIZE)
}

internal fun validRepo(repo: String) = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(repo) &&
    repo.split('/').none { it == "." || it == ".." }

internal fun CatalogSource.resolve(value: String): String? = runCatching {
    val absolute = when {
        value.startsWith("//") -> "https:$value"
        value.startsWith("/") -> "https://" + baseUrl.removePrefix("https://").substringBefore('/') + value
        "://" in value -> value
        else -> baseUrl + value
    }
    UrlScope.canonical(absolute)
}.getOrNull()

fun CatalogSource.resolveInstallerUrl(address: String): String? {
    val path = address.substringBefore('#').substringBefore('?')
    if (path.isBlank() || address.any { it.isWhitespace() || it.isISOControl() }) return null
    if (':' in path.substringBefore('/') && !path.startsWith("https://", ignoreCase = true)) return null
    return resolve(path)?.plus(address.drop(path.length))
}

private val manualProviders = setOf(CatalogProviderType.PKG_URL, CatalogProviderType.REPO_URL)
internal fun CatalogEntry.withPolicy(source: CatalogSource?) = if (source != null && source.provider in manualProviders)
    copy(chip = source.packageChips[sha256] ?: "unknown") else this

/** Owned by the serial library worker. Commit configuration and snapshots atomically,
 * including withdrawals from disabled or removed subscriptions. */
internal class PortableSources(
    private val storage: AppStorage, private val http: HttpClient,
    private val now: () -> Long, private val builtinOpen: () -> String,
    private val online: () -> Boolean,
) {
    private val defaults = CatalogSource.androidDefaults(8)
    private data class Snapshot(val source: CatalogSource, val entries: List<CatalogEntry> = emptyList(),
                                val removed: Set<String> = emptySet())
    private val path = "library/sources-v1.json"
    private val popularity = PopularityCache(
        { storage.read(PopularityCache.PATH, PopularityCache.LIMIT) },
        { storage.write(PopularityCache.PATH, it) },
    )
    private val limit = 24 * 1024 * 1024
    private var watch = FirmwareWatch()
    private var memory: List<Snapshot>? = null

    private fun read(): List<Snapshot> {
        memory?.let { return it }
        val stored = storage.read(path, limit)
        val snapshots = if (stored != null) {
            val document = parseObject(stored.decodeToString(), limit)
            watch = document["watch"]?.let { FirmwareWatch.decode(it.jsonObject) } ?: FirmwareWatch()
            val records = document.getValue("sources").jsonArray.map { decode(it.jsonObject) }
            val saved = if ("presetVersion" !in document && CatalogSource.usesPreviousDefaults(records.map { it.source })) {
                records.map { row ->
                    if (row.source.active && row.source.id != CatalogSource.awesome.id)
                        row.copy(source = row.source.copy(enabled = false)) else row
                }
            } else records
            // Keep the user's ordering, subscriptions and request budgets across preset additions.
            saved + defaults.filter { preset -> saved.none { it.source.id == preset.id || it.source.url == preset.url } }
                .map { Snapshot(it.copy(enabled = false)) }
        } else {
            val hub = storage.read("catalog.json", FirmwarePackage.MAX_SIZE)
            val checked = storage.read("catalog-fetched.txt", 64)?.decodeToString()?.toLongOrNull() ?: 0L
            val attempted = maxOf(checked, storage.read("catalog-attempt.txt", 64)?.decodeToString()?.toLongOrNull() ?: 0L)
            defaults.map { source ->
                when {
                    hub == null && attempted == 0L -> Snapshot(source)
                    source.id != CatalogSource.HUB -> Snapshot(source.copy(enabled = false))
                    else -> {
                        // Older versions cached raw responses even when they skipped invalid rows.
                        // Discard the whole invalid snapshot, but keep the Hub's request budget.
                        val catalog = try {
                            hub?.let { CatalogCodec.parse(it.decodeToString()) }
                        } catch (_: Exception) {
                            null
                        }
                        Snapshot(source.copy(enabled = true, attemptedAt = attempted, checkedAt = if (catalog == null) 0L else checked,
                            nextAttemptAt = attempted + FirmwareRepository.DAY, snapshot = catalog != null,
                            updated = catalog?.second.orEmpty()), catalog?.first.orEmpty())
                    }
                }
            }
        }
        memory = snapshots
        return snapshots
    }

    fun editWatch(edit: WatchEdit) {
        val catalog = cached()
        save(read(), watch.edit(edit, catalog))
    }

    private fun save(all: List<Snapshot>, nextWatch: FirmwareWatch = watch) {
        val bytes = buildJsonObject {
            put("presetVersion", 2)
            put("watch", nextWatch.encode())
            put("sources", JsonArray(all.map(::encode)))
        }.toString().encodeToByteArray()
        require(bytes.size <= limit) { invalid(msg("catalog_too_large")) }
        storage.write(path, bytes)
        memory = all
        watch = nextWatch
    }

    private fun encode(snapshot: Snapshot) = with(snapshot.source) {
        buildJsonObject {
            put("id", id); put("name", name); put("url", url); put("provider", provider.name)
            put("enabled", enabled); put("deleted", deleted); put("hours", intervalHours)
            put("packages", JsonArray(packageScopes.map(::JsonPrimitive)))
            put("artwork", JsonArray(artworkScopes.map(::JsonPrimitive)))
            put("chips", JsonObject(packageChips.mapValues { JsonPrimitive(it.value) }))
            put("attempt", attemptedAt); put("checked", checkedAt); put("snapshot", this@with.snapshot)
            put("updated", updated); put("error", error); put("license", license)
            put("entries", JsonArray(snapshot.entries.map(CatalogCodec::encode)))
            put("removed", JsonArray(snapshot.removed.map(::JsonPrimitive)))
        }
    }

    private fun decode(obj: JsonObject): Snapshot = with(obj) {
        fun strings(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }.toSet()
        val id = string("id")
        val preset = defaults.singleOrNull { it.id == id && it.url == string("url") }
        val source = CatalogSource(id, preset?.name ?: string("name"), string("url"), flag("enabled"),
            builtin = preset != null, deleted = flag("deleted"),
            intervalHours = number("hours").toInt(), packageScopes = strings("packages"), artworkScopes = strings("artwork"),
            provider = CatalogProviderType.valueOf(string("provider")), attemptedAt = number("attempt"),
            checkedAt = number("checked"), snapshot = flag("snapshot"), updated = string("updated"),
            license = string("license"), error = optional("error"), packageChips = getValue("chips").jsonObject.mapValues { it.value.jsonPrimitive.content })
        val entries = getValue("entries").jsonArray.map { CatalogCodec.decode(it.jsonObject, true).also { e -> require(e.sourceId == id) } }
        Snapshot(source, entries, strings("removed"))
    }

    fun cached(): Catalog {
        val snapshots = read()
        val removed = snapshots.flatMap { it.removed }.toSet()
        val sources = snapshots.map { (source, entries) ->
            val current = entries.filterNot { it.key in removed }
            val excluded = if (source.isMutantCloud) current.filter { it.chip == "unsupported" } else emptyList()
            val products = excluded.count { FirmwareIdentity.fromProduct(it.product) == null }
            source.copy(entryCount = current.size - excluded.size, excluded = CatalogExclusions(products, excluded.size - products),
                nextAttemptAt = if (source.attemptedAt == 0L) 0 else source.attemptedAt + source.effectiveIntervalHours * CatalogSource.HOUR)
        }
        val active = sources.filter { it.active }
        val enabled = active.map { it.id }.toSet()
        val known = snapshots.flatMap { (source, entries) -> entries.map { it.withPolicy(source) } }
        val live = known.filter { it.sourceId in enabled && it.key !in removed && it.chip != "unsupported" }
        return Catalog(live, active.maxOfOrNull { it.updated }.orEmpty(), active.minOfOrNull { it.checkedAt } ?: 0,
            active.isNotEmpty() && active.all { it.fresh(now()) }, sources, known, removed, popularity = popularity.cached(), watch = watch)
    }

    fun configure(id: String, name: String, url: String, hours: Int, packages: Set<String>, artwork: Set<String>,
                  provider: CatalogProviderType?, chips: Map<String, String>): String {
        val all = read()
        val previous = if (id.isEmpty()) null else all.single { it.source.id == id }.source
        val kind = provider ?: previous?.provider ?: CatalogProviderType.JSON_URL
        val address = UrlScope.canonical(url).let {
            if (kind != CatalogProviderType.REPO_URL) it else {
                val repo = it.removePrefix("https://github.com/").trimEnd('/').removeSuffix(".git")
                require(validRepo(repo)) { invalid(msg("provider_repo_invalid")) }
                "https://github.com/${repo.lowercase()}"
            }
        }
        val host = address.removePrefix("https://").substringBefore('/')
        require(if (previous?.builtin == true) previous.url == address && previous.name == name && kind == previous.provider
            else kind in manualProviders || kind == CatalogProviderType.JSON_URL) { invalid(msg("source_builtin_locked")) }
        require(previous?.builtin == true || host != "thefirmwarehub.com" && !host.endsWith(".thefirmwarehub.com")) {
            invalid(msg("source_builtin_locked"))
        }
        require(name.isNotBlank() && name.length <= 100 && hours in 1..168 && address.length <= 4096 &&
            (kind in manualProviders || chips.isEmpty()) && chips.size <= 5000 && chips.all { (key, value) ->
                key.matches(Regex("[a-f0-9]{64}")) && value in setOf("old", "new", "unknown")
            }) { invalid(msg("source_invalid_config")) }
        val same = all.singleOrNull { it.source.url == address }
        require(same == null || same.source.deleted || same.source.id == id) { invalid(msg("source_duplicate")) }
        val base = same ?: Snapshot(CatalogSource("custom-" + platformSha256(address.encodeToByteArray()), name, address))
        val scopes = if (kind == CatalogProviderType.REPO_URL) setOf("$address/releases/download/")
            else packages.map(UrlScope::canonical).toSet()
        val images = artwork.map(UrlScope::canonical).toSet()
        val changed = scopes != base.source.packageScopes || images != base.source.artworkScopes || kind != base.source.provider
        val next = base.source.copy(name = name.trim(), provider = kind, intervalHours = hours,
            packageScopes = scopes, artworkScopes = images, packageChips = chips, deleted = false,
            enabled = base.source.active, checkedAt = if (changed) 0 else base.source.checkedAt)
        save((all + listOfNotNull(base.takeIf { same == null })).map {
            when (it.source.id) {
                next.id -> base.copy(source = next)
                id -> it.copy(source = it.source.copy(enabled = false, deleted = true))
                else -> it
            }
        })
        return next.id
    }

    private fun edit(id: String, action: (CatalogSource) -> CatalogSource) {
        val current = read().single { it.source.id == id && !it.source.deleted }
        save(read().map { if (it === current) it.copy(source = action(it.source)) else it })
    }
    fun move(id: String, delta: Int) {
        require(delta == -1 || delta == 1)
        val all = read().toMutableList()
        val visible = all.indices.filterNot { all[it].source.deleted }
        val index = visible.indexOfFirst { all[it].source.id == id }
        if (index < 0 || index + delta !in visible.indices) return
        val from = visible[index]
        val to = visible[index + delta]
        val selected = all[from]
        all[from] = all[to]
        all[to] = selected
        save(all)
    }

    fun enable(id: String, enabled: Boolean) = edit(id) { it.copy(enabled = enabled) }
    fun remove(id: String) = edit(id) {
        require(!it.builtin) { invalid(msg("source_builtin_locked")) }
        it.copy(enabled = false, deleted = true)
    }
    fun restore() = save(read().sortedBy { row ->
        defaults.indexOfFirst { it.id == row.source.id }.takeIf { it >= 0 } ?: Int.MAX_VALUE
    }.map { snapshot ->
        val preset = defaults.singleOrNull { it.id == snapshot.source.id }
        if (preset == null) snapshot else snapshot.copy(source = snapshot.source.copy(enabled = preset.enabled,
            intervalHours = preset.intervalHours, packageScopes = preset.packageScopes, artworkScopes = preset.artworkScopes))
    })

    fun refresh(id: String? = null, experimental: Boolean = false): Catalog {
        val time = now()
        for (old in read()) {
            val source = old.source
            if (source.deleted || (if (id == null) !source.active else id != source.id) || !source.due(time, experimental)) continue
            edit(source.id) { it.copy(attemptedAt = time) }
            try {
                val (entries, updated, license) = fetch(source)
                require(entries.map { it.id }.toSet().size == entries.size) { invalid(msg("catalog_invalid")) }
                val live = entries.map { it.id }.toSet()
                val withdrawn = old.entries.filter { it.id !in live }
                val next = Snapshot(source.copy(attemptedAt = time, checkedAt = time, snapshot = true, updated = updated, license = license, error = null),
                    entries + withdrawn, withdrawn.map { it.key }.toSet())
                save(read().map { if (it.source.id == source.id) next else it }, watch.sync(source, entries, time))
            } catch (failure: Exception) {
                val reason = ((failure as? LocalizedFailure)?.text as? AppText.Resource)?.key ?: "catalog_read_error"
                edit(source.id) { it.copy(error = reason) }
            }
        }
        popularity.refreshForSync(time, id, read().map { it.source }, online) {
            http.getExact(PopularityIndex.URL, PopularityIndex.LIMIT)
        }
        return cached()
    }

    private fun fetch(source: CatalogSource): CatalogCodec.Document = when {
        source.id == CatalogSource.MVAVE_OPEN -> CatalogCodec.parseDocument(builtinOpen(), source)
        source.provider == CatalogProviderType.REPO_URL -> releases(source)
        source.provider == CatalogProviderType.PKG_URL -> {
            val image = FirmwarePackage.inspect(http.getPackage(source.url))
            CatalogCodec.Document(listOf(CatalogEntry("package", source.name, "", "", image.identity.version, "", null, null,
                image.sha256, image.identity.toString(), "unknown", false, directUrl = source.url,
                sourceId = source.id, site = source.url)), image.identity.version)
        }
        else -> CatalogCodec.parseDocument(http.getExact(source.url, FirmwarePackage.MAX_SIZE).decodeToString(), source)
    }

    private fun releases(source: CatalogSource): CatalogCodec.Document {
        val repo = source.url.removePrefix("https://github.com/")
        require(validRepo(repo))
        val entries = mutableListOf<CatalogEntry>()
        val deadline = monotonicMillis() + 120_000L
        var budget = 64 * 1024 * 1024
        var updated = ""
        for (page in 1..20) {
            check(monotonicMillis() < deadline) { failed(msg("network_deadline")) }
            val api = "https://api.github.com/repos/$repo/releases?per_page=100&page=$page"
            val body = http.get(api, FirmwarePackage.MAX_SIZE, false).decodeToString()
            val releases = parseObject("""{"releases":$body}""").getValue("releases").jsonArray
            for (record in releases) {
                val release = record.jsonObject
                if (release.flag("draft")) continue
                updated = maxOf(updated, release.string("published_at"))
                for (value in release.getValue("assets").jsonArray) {
                    val asset = value.jsonObject
                    val name = asset.string("name")
                    if (!name.endsWith(".fwsc", true)) continue
                    val id = asset.number("id").also { require(it > 0) }.toString()
                    val size = asset.number("size")
                    require(size in 960..FirmwarePackage.MAX_SIZE.toLong()) { invalid(msg("package_invalid_size")) }
                    budget -= size.toInt()
                    check(entries.size < 5000 && budget >= 0) { failed(msg("catalog_too_large")) }
                    check(monotonicMillis() < deadline) { failed(msg("network_deadline")) }
                    val assetUrl = UrlScope.canonical(asset.string("browser_download_url"))
                    val prefix = "https://github.com/$repo/releases/download/"
                    require(assetUrl.startsWith(prefix, true)) { invalid(msg("release_url_invalid")) }
                    val url = prefix + assetUrl.drop(prefix.length)
                    val bytes = http.getPackage(url)
                    require(bytes.size.toLong() == size)
                    val image = FirmwarePackage.inspect(bytes)
                    asset.optional("digest")?.let { require(it == "sha256:${image.sha256}") { invalid(msg("package_hash_mismatch")) } }
                    entries += CatalogEntry(id, name.dropLast(5), repo.substringBefore('/'), release.string("body").take(16384),
                        release.string("tag_name"), repo, release.string("tag_name"), id, image.sha256, image.identity.toString(),
                        "unknown", release.flag("prerelease"), directUrl = url, sourceId = source.id,
                        site = source.url + "/releases", date = release.string("published_at"))
                }
            }
            if (releases.size < 100) return CatalogCodec.Document(entries, updated)
        }
        failed(msg("catalog_too_large"))
    }
}
