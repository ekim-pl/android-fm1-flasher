package pl.ekim.fm1_flasher

data class CatalogSource(
    val id: String, val name: String, val url: String,
    val enabled: Boolean = false, val builtin: Boolean = false, val deleted: Boolean = false,
    val intervalHours: Int = 8, val packageScopes: Set<String> = emptySet(), val artworkScopes: Set<String> = emptySet(),
    val revision: Long = 0, val attemptedAt: Long = 0, val checkedAt: Long = 0,
    val nextAttemptAt: Long = 0, val snapshot: Boolean = false, val updated: String = "",
    val etag: String? = null, val modified: String? = null, val error: String? = null,
    val license: String = "", val entryCount: Int = 0,
    val provider: CatalogProviderType = CatalogProviderType.legacy(id),
    val authMethod: HttpAuthMethod = HttpAuthMethod.NONE, val authUsername: String = "", val authHeader: String = "X-API-Key",
    val oauth: OAuthConfiguration = OAuthConfiguration(), val packageChips: Map<String, String> = emptyMap(), val authRevision: Long = 0,
    val serverRetryAt: Long = 0, val excluded: CatalogExclusions = CatalogExclusions(),
) {
    val baseUrl: String get() = catalogBaseUrl(when (id) {
        AWESOME_TFH -> hub.url
        AWESOME_MUTANT -> MUTANT_URL
        else -> url
    })
    val active get() = enabled && !deleted
    val isMutantCloud: Boolean get() = id == MUTANT || id == AWESOME_MUTANT
    // The Firmware Hub permits catalog requests at most once per day.
    val isFirmwareHub: Boolean get() = id == AWESOME_TFH || provider == CatalogProviderType.THE_FIRMWARE_HUB ||
        url.substringBefore('?').trimEnd('/').equals("https://thefirmwarehub.com/catalog.json", true)
    val effectiveIntervalHours: Int get() = if (isFirmwareHub) maxOf(intervalHours, 24) else intervalHours
    fun fresh(now: Long = epochMillis()) = snapshot && checkedAt > 0 && now >= checkedAt &&
        now - checkedAt < effectiveIntervalHours * HOUR
    fun due(now: Long = epochMillis(), manualExperimental: Boolean = false): Boolean {
        if (attemptedAt > now) return false
        val scheduledAt = if (attemptedAt == 0L) 0L else attemptedAt + effectiveIntervalHours * HOUR
        val serverDelay = now < serverRetryAt || nextAttemptAt > scheduledAt && now < nextAttemptAt
        if (serverDelay) return false
        return if (manualExperimental && !isFirmwareHub) true else now >= nextAttemptAt && now >= scheduledAt
    }
    fun permitsPackage(url: String) = (provider == CatalogProviderType.PKG_URL && url == this.url) || packageScopes.any { UrlScope.contains(it, url) }
    fun permitsPackageDownload(url: String) =
        (builtin && provider == CatalogProviderType.AWESOME_FM1 && packageScopes.isEmpty()) || permitsPackage(url)

    // A public catalog cannot grant arbitrary download origins. Only the publisher's
    // release path gets an implicit grant, scoped to this exact offer.
    fun isMutantRelease(entry: CatalogEntry): Boolean {
        val url = entry.directUrl ?: return false
        if (!builtin || !isMutantCloud || entry.sourceId != id || !githubRepo.matches(entry.repo)) return false
        val prefix = "https://github.com/${entry.repo}/releases/download/"
        if (!url.startsWith(prefix, ignoreCase = true)) return false
        val path = url.substring(prefix.length).split('/')
        return path.size == 2 && path.all { it.isNotBlank() && it != "." && it != ".." } &&
            path.last().endsWith(".fwsc", ignoreCase = true) &&
            runCatching { UrlScope.canonical(url) == url }.getOrDefault(false)
    }

    fun permitsDirectDownload(entry: CatalogEntry): Boolean = entry.directUrl?.let {
        permitsPackageDownload(it) || isMutantRelease(entry)
    } == true

    // Apply the built-in grant to persisted subscriptions as well as fresh presets.
    internal fun permitsMutantArtwork(url: String) =
        builtin && (id == AWESOME || id == AWESOME_MUTANT) && UrlScope.contains(MUTANT_ARTWORK, url)

    fun permitsArtwork(url: String) =
        permitsMutantArtwork(url) || artworkScopes.any { UrlScope.contains(it, url) }

    companion object {
        private const val AWESOME = "awesome-fm1"
        const val LOCAL = "user-file"
        const val HUB = "firmwarehub"
        const val MVAVE_OPEN = "mvave-open"
        val mvaveOpen get() = CatalogSource(MVAVE_OPEN, "M-VAVE OPEN", "https://open.m-vave.com/",
            enabled = true, builtin = true, intervalHours = 24, packageScopes = setOf(
                "https://open.m-vave.com/assets/fm1/",
                "https://open.m-vave.com/releases/smk37/"))
        const val HOUR = 3_600_000L
        val hub get() = CatalogSource(HUB, "The Firmware Hub", "https://thefirmwarehub.com/catalog.json",
            enabled = true, builtin = true, intervalHours = 24, artworkScopes = setOf("https://thefirmwarehub.com/"))
        val awesome get() = CatalogSource(AWESOME, "Awesome FM-1",
            "https://raw.githubusercontent.com/ekim-pl/awesome-fm1/main/catalog.json", builtin = true)
        const val MUTANT = "mutant-cloud"
        const val AWESOME_MUTANT = "awesome-mutant"
        private const val MUTANT_URL = "https://mutant.cloud/catalog.json"
        private const val MUTANT_ARTWORK = "https://mutant.cloud/shots/"
        private val githubRepo = Regex("[A-Za-z0-9_-]+/[A-Za-z0-9_.-]+")
        const val AWESOME_TFH = "awesome-tfh"
        const val AWESOME_UNSTABLE = "awesome-unstable"

        // Older builds enabled all four mirrors. Preserve customized active sets.
        fun usesPreviousDefaults(sources: List<CatalogSource>): Boolean {
            val active = sources.filter { it.active }
            return active.all { it.builtin && it.revision == 0L } &&
                active.map { it.id }.toSet() == setOf(awesome.id, "awesome-mvave", AWESOME_TFH, AWESOME_MUTANT)
        }

        fun androidDefaults(refreshHours: Int): List<CatalogSource> {
            val main = awesome.copy(enabled = true, intervalHours = refreshHours)
            fun mirror(id: String, name: String, path: String) =
                main.copy(id = id, name = name, url = main.baseUrl + path, enabled = false)
            return listOf(
                main,
                mirror("awesome-mvave", "Awesome M-VAVE", "official/mvave-open.json").copy(packageScopes = mvaveOpen.packageScopes),
                mirror(AWESOME_TFH, "Awesome The Firmware Hub", "tfh/catalog.json").copy(
                    intervalHours = 24, packageScopes = setOf("https://thefirmwarehub.com/fw/"), artworkScopes = hub.artworkScopes),
                mirror(AWESOME_MUTANT, "Awesome Mutant", "mutant/catalog.json").copy(
                    provider = CatalogProviderType.JSON_URL),
                CatalogSource(MUTANT, "Mutant Cloud", MUTANT_URL,
                    builtin = true, intervalHours = 24, provider = CatalogProviderType.JSON_URL,
                    artworkScopes = setOf(MUTANT_ARTWORK)),
                mirror(AWESOME_UNSTABLE, "Awesome Unstable", "third-party/catalog.json"),
                mvaveOpen.copy(name = "M-VAVE Open", enabled = false),
                hub.copy(enabled = false),
            )
        }

        fun key(source: String, id: String) = "$source/$id"
    }
}

expect object UrlScope {
    fun canonical(address: String): String
    fun contains(scope: String, address: String): Boolean
}
internal expect fun catalogBaseUrl(url: String): String

expect fun formatCatalogTime(epoch: Long): String
