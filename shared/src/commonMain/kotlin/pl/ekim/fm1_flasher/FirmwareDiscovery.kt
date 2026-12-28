package pl.ekim.fm1_flasher

import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.*

/** Return 200 or 404 explicitly. A throwing Objective-C method reserves nil for failures. */
interface DiscoveryHttpClient : ExactHttpClient {
    @Throws(Exception::class)
    fun getPublic(url: String, limit: Int): CatalogResponse
}

/** A snapshot of the validated bytes. Saving never fetches a mutable URL a second time. */
class DiscoveredFirmware internal constructor(
    private val raw: ByteArray, image: FirmwarePackage, val repository: String?, val source: String?,
) {
    val product = image.identity.toString()
    val hash = image.sha256
    val size = raw.size
    val writer = image.smartFlash?.writer
    val buildId = if (image.identity.isFm1Open) Fm1Open.targetTag(image.identity, hash) else null
    private val filename get() = source?.substringBefore('?')?.substringBefore('#')?.substringAfterLast('/')
        ?.takeIf { it.endsWith(".fwsc", true) } ?: "$product.fwsc"

    // Keep only the public host or repository, never a query, token or full URL.
    fun origin(build: FirmwareBuild?) = listOfNotNull(
        repository ?: source?.substringBefore('?')?.substringAfter("://")?.substringBefore('/')?.substringAfterLast('@'),
        filename.take(120),
        build?.commit?.takeIf { it.matches(Regex("[0-9a-fA-F]{7,64}")) },
        buildId,
    ).joinToString(" · ")

    fun file(): PickedFile {
        check(FirmwarePackage.sha256(raw) == hash) { failed(msg("local_package_changed")) }
        return PickedFile(filename, raw.copyOf())
    }
}

data class DiscoveryLink(val url: String, val label: String, val digest: String? = null)
data class DiscoveryResults(val files: List<DiscoveredFirmware> = emptyList(),
    val links: List<DiscoveryLink> = emptyList(), val partial: Boolean = false)
data class FirmwareBuild(val ref: String, val commit: String, val workflow: String)

/** One explicit, anonymous lookup at a time. Never evaluate markup or fetch linked files while listing. */
class FirmwareDiscovery(private val get: (String, Int) -> CatalogResponse) {
    companion object {
        const val MAX_HTML = 12 * 1024 * 1024
        private const val MAX_JSON = 3 * 1024 * 1024
        private const val MAX_LINKS = 100
        private val hexCommit = Regex("[0-9a-f]{40}")
        private val hexDigest = Regex("[0-9a-f]{64}")
        private val linkToken = Regex("""["'\x60]([^"'\x60<>\r\n]+)["'\x60]|[^\s"'<>\x60(){}\[\],;=]+""")
        private val numericHost = Regex("(?i)(?:0x[a-f0-9]+|[0-9]+)")

        private fun address(value: String): String {
            val input = value.trim().substringBefore('#')
            require(input.length in 1..4096 && input.none { it.isWhitespace() || it.isISOControl() || it == '\\' }) {
                invalid(msg("source_invalid_url"))
            }
            val path = input.substringBefore('?')
            val url = UrlScope.canonical(path)
            val host = url.removePrefix("https://").substringBefore('/')
            require('.' in host && !numericHost.matches(host.substringAfterLast('.')) &&
                !url.removePrefix("https://").substringAfter('/').startsWith("../")) { invalid(msg("source_invalid_url")) }
            return url + input.drop(path.length)
        }

        private fun repository(url: String): String? {
            val parts = url.removePrefix("https://").substringBefore('?').split('/')
            if (parts.size < 3 || parts[0] !in setOf("github.com", "www.github.com", "raw.githubusercontent.com")) return null
            return "${parts[1]}/${parts[2].removeSuffix(".git")}".takeIf(::validRepo)
        }

        private fun encodePath(path: String) = buildString {
            for (byte in path.encodeToByteArray()) {
                val n = byte.toInt() and 255
                val ch = n.toChar()
                if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch in "-._~/") append(ch)
                else append('%').append(n.toString(16).padStart(2, '0'))
            }
        }
    }

    private fun request(url: String, limit: Int, optional: Boolean = false): ByteArray? {
        val response = get(url, limit)
        if (optional && response.code == 404) return null
        check(response.code == 200) { failed(msg("http_error", response.code)) }
        check(response.bytes.size <= limit) { failed(msg("download_too_large")) }
        return response.bytes
    }

    fun search(input: String, expectedDigest: String? = null): DiscoveryResults {
        val text = input.trim()
        val url = address(when {
            validRepo(text) && '.' !in text.substringBefore('/') -> "https://github.com/$text"
            "://" !in text && ':' !in text.substringBefore('/') -> "https://$text"
            else -> text
        })
        val repo = repository(url)
        val path = url.substringBefore('?')
        val fwsc = path.endsWith(".fwsc", true)
        val github = url.startsWith("https://github.com/") || url.startsWith("https://www.github.com/")
        val download = when {
            github && repo != null && "/blob/" in path ->
                address("https://raw.githubusercontent.com/$repo/" + path.substringAfter("/blob/"))
            github && repo != null && "/releases/download/" !in path -> return github(repo)
            else -> url
        }
        val raw = checkNotNull(request(download, if (fwsc) FirmwarePackage.MAX_SIZE else MAX_HTML))
        if (expectedDigest != null && FirmwarePackage.sha256(raw) != expectedDigest) invalid(msg("package_hash_mismatch"))
        if (!fwsc) return html(raw, download)
        val result = DiscoveredFirmware(raw, FirmwarePackage.inspect(raw), repo, download)
        return DiscoveryResults(listOf(result))
    }

    // Scan once, allowing line wrapping in a data URL or a script block. A short
    // word on a preceding line must not become part of the Base64 payload.
    private fun embedded(text: String): Sequence<ByteArray> = sequence {
        fun alphabet(ch: Char) = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '+' || ch == '/'
        var i = 0
        while (i < text.length) {
            if (!alphabet(text[i])) { i++; continue }
            val start = i
            var count = 0
            do {
                val line = i
                while (i < text.length && alphabet(text[i])) i++
                count += i - line
                if (i - line < 32 || i == text.length || text[i] !in "\r\n") break
                while (i < text.length && text[i] in " \t\r\n") i++
            } while (i < text.length && alphabet(text[i]))
            while (i < text.length && text[i] == '=') { count++; i++ }
            if (count !in 1280..((FirmwarePackage.MAX_SIZE + 2) / 3 * 4)) continue
            val bytes = try {
                if (i - start == count) Base64.decode(text, start, i)
                else Base64.decode(text.substring(start, i).filterNot { it.isWhitespace() })
            } catch (_: IllegalArgumentException) { continue }
            yield(bytes)
        }
    }

    fun html(bytes: ByteArray, origin: String? = null): DiscoveryResults {
        require(bytes.size <= MAX_HTML) { invalid(msg("download_too_large")) }
        val base = origin?.let(::address)
        val text = bytes.decodeToString().replace("\\/", "/")
        val files = linkedMapOf<String, DiscoveredFirmware>()
        var partial = false
        for (raw in embedded(text)) {
            if (files.size == 8) { partial = true; break }
            try {
                val image = FirmwarePackage.inspect(raw)
                files[image.sha256] = DiscoveredFirmware(raw, image, base?.let(::repository), base)
            } catch (_: IllegalArgumentException) {
                // Images, audio and simulator data are also commonly embedded in installers.
            }
        }
        val links = linkedMapOf<String, DiscoveryLink>()
        fun add(value: String) {
            if (value.length > 4096 || !value.substringBefore('#').substringBefore('?').endsWith(".fwsc", true)) return
            val v = value.replace("&amp;", "&").replace(" ", "%20")
            val absolute = when {
                v.startsWith("//") -> "https:$v"
                ':' in v.substringBefore('/') -> v
                base == null -> return
                v.startsWith("/") -> "https://" + base.removePrefix("https://").substringBefore('/') + v
                else -> catalogBaseUrl(base.substringBefore('?')) + v
            }
            val url = runCatching { address(absolute) }.getOrNull() ?: return
            links[url] = DiscoveryLink(url, url.substringBefore('?').substringAfterLast('/'))
        }
        if (text.contains(".fwsc", true)) {
            for (match in linkToken.findAll(text)) {
                if (links.size == MAX_LINKS) { partial = true; break }
                if (match.range.last - match.range.first <= 4098) add(match.groups[1]?.value ?: match.value)
            }
        }
        return DiscoveryResults(files.values.toList(), links.values.toList(), partial)
    }

    private fun github(repo: String): DiscoveryResults {
        val root = "https://api.github.com/repos/$repo"
        val links = linkedMapOf<String, DiscoveryLink>()
        var partial = false
        var succeeded = false
        var problem: Exception? = null
        fun collect(block: () -> Unit) {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { partial = true; problem = e }
        }
        fun api(path: String, optional: Boolean = false) = request(root + path, MAX_JSON, optional)?.decodeToString()
        fun add(url: String, label: String, digest: String? = null) {
            if (links.size >= MAX_LINKS) { partial = true; return }
            val safe = runCatching { address(url) }.getOrNull() ?: return
            links[safe] = DiscoveryLink(safe, label.take(240), digest)
        }
        collect {
            val body = api("/releases?per_page=30")
            val releases = parseObject("""{"data":$body}""").getValue("data").jsonArray
            if (releases.size == 30) partial = true
            for (release in releases.map { it.jsonObject }) {
                if (release.flag("draft")) continue
                for (value in release.array("assets")) {
                    val asset = value.jsonObject
                    val name = asset.string("name")
                    val url = asset.string("browser_download_url")
                    if (!url.startsWith("https://github.com/$repo/releases/download/", true) ||
                        !name.substringAfterLast('.').lowercase().let { it in setOf("fwsc", "html", "htm") }) continue
                    add(url, "${release.string("tag_name")} · $name", asset.string("digest").removePrefix("sha256:").takeIf(hexDigest::matches))
                }
            }
            succeeded = true
        }
        for (branch in listOf("HEAD", "gh-pages")) collect {
            val body = api("/commits?sha=$branch&per_page=1", branch == "gh-pages") ?: return@collect
            val commit = parseObject("""{"data":$body}""").array("data").single().jsonObject.string("sha")
            require(hexCommit.matches(commit))
            val tree = parseObject(checkNotNull(api("/git/trees/$commit?recursive=1")))
            if (tree.flag("truncated")) partial = true
            for (value in tree.getValue("tree").jsonArray) {
                val item = value.jsonObject
                val path = item.string("path")
                if (item.string("type") != "blob" || !path.endsWith(".fwsc", true) ||
                    path.split('/').any { it in listOf("", ".", "..") }) continue
                add("https://raw.githubusercontent.com/$repo/$commit/${encodePath(path)}", "$branch · $path")
            }
            succeeded = true
        }
        if (!succeeded) throw checkNotNull(problem)
        return DiscoveryResults(links = links.values.toList(), partial = partial)
    }

    /** Display GitHub's report only. Never use it to authorize a write or change catalog trust. */
    fun build(file: DiscoveredFirmware): FirmwareBuild? {
        val repo = requireNotNull(file.repository)
        val raw = request("https://api.github.com/repos/$repo/attestations/sha256:${file.hash}", MAX_JSON, true) ?: return null
        val records = parseObject(raw.decodeToString()).getValue("attestations").jsonArray
        for (record in records) {
            val build = runCatching {
                val envelope = record.jsonObject.getValue("bundle").jsonObject.getValue("dsseEnvelope").jsonObject
                val statement = parseObject(Base64.decode(envelope.string("payload")).decodeToString())
                require(statement.string("predicateType") == "https://slsa.dev/provenance/v1")
                require(statement.array("subject").any { it.jsonObject["digest"]?.jsonObject?.string("sha256") == file.hash })
                val definition = statement.getValue("predicate").jsonObject.getValue("buildDefinition").jsonObject
                val source = definition.array("resolvedDependencies").map { it.jsonObject }.first {
                    it.string("uri").removePrefix("git+").substringBefore('@').equals("https://github.com/$repo", true)
                }
                val commit = source.getValue("digest").jsonObject.string("gitCommit")
                val ref = source.string("uri").substringAfter('@', "")
                val workflow = definition["externalParameters"]?.jsonObject?.get("workflow")?.jsonObject?.string("path").orEmpty()
                require(hexCommit.matches(commit) && ref.length <= 256 && workflow.length <= 512)
                FirmwareBuild(ref, commit, workflow)
            }.getOrNull()
            if (build != null) return build
        }
        return null
    }
}
