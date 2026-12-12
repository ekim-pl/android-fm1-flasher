package pl.ekim.fm1_flasher

import org.json.JSONObject
import java.net.URI

class BankHashMismatch(val expected: String, val actual: String) : IllegalArgumentException("DX7 • SHA-256")

class BankRepository(
    private val library: BankLibrary, private val builtin: String,
    private val fetch: (String, Int, (String) -> Boolean) -> ByteArray = { url, limit, permits ->
        SourceNetwork.request(url, limit, permits).also { check(it.code == 200) }.bytes
    },
) {
    private fun https(url: String): String {
        val u = URI(url)
        require(u.scheme == "https" && u.host != null && u.userInfo == null && u.fragment == null && u.port in listOf(-1, 443))
        require(u.rawQuery == null && url.length <= 2048 && u.path.startsWith("/") && u.rawPath == u.path)
        require(u.normalize() == u && u.rawPath.split('/').none { it == ".." || it == "." })
        return url
    }
    private fun parse(source: String, text: String): List<BankEntry> {
        val json = JSONObject(text)
        require(json.get("schema") == 1)
        val rows = json.getJSONArray("banks")
        require(rows.length() <= 256 && (source != "factory" || rows.length() == 5))
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.getJSONObject(i)
            fun field(key: String) = (row.get(key) as String).also {
                require(it.isNotBlank() && it.length <= 2048 && it.none(Char::isISOControl))
            }
            val id = field("id")
            if (source == "factory" && id == "packed") return@mapNotNull null
            require(id.matches(Regex("[a-zA-Z0-9_-]{1,80}")) && field("format") == "syx" && row.get("size") == Dx7Bank.SIZE)
            val hash = field("sha256")
            require(hash.matches(Regex("[a-f0-9]{64}")))
            BankEntry("$source/$id", field("name"), field("author"), field("tags"), field("revision"),
                hash, https(field("url")), https(field("origin")), https(field("license")))
        }.also { require(it.distinctBy(BankEntry::key).size == it.size) }
    }
    private fun external(url: String, text: String): List<BankEntry> {
        val source = FirmwarePackage.sha256(https(url).toByteArray())
        val scope = url.substringBeforeLast('/') + "/"
        return parse(source, text).also { entries -> require(entries.all { it.url.startsWith(scope) }) }
    }

    fun view(): BankLibraryView {
        val remote = runCatching { catalog() to sources() }.getOrNull()
        return library.view(remote?.first ?: parse("factory", builtin)).copy(
            sources = remote?.second.orEmpty(), catalogError = remote == null)
    }

    fun sources() = library.sources().getJSONObject("active").keys().asSequence().sorted().toList()

    fun catalog(): List<BankEntry> {
        val active = library.sources().getJSONObject("active")
        return parse("factory", builtin) + active.keys().asSequence().sorted().flatMap { url ->
            external(url, active.getString(url))
        }.toList()
    }

    fun refresh(url: String) {
        val raw = fetch(https(url), 256 * 1024) { it == url }
        require(raw.size <= 256 * 1024)
        val text = raw.decodeToString(throwOnInvalidSequence = true)
        val rows = external(url, text)
        val json = library.sources()
        val pins = json.getJSONObject("pins")
        for (row in rows) {
            val key = row.key + "/" + row.revision
            if (pins.has(key) && pins.getString(key) != row.sha256) throw BankHashMismatch(pins.getString(key), row.sha256)
            pins.put(key, row.sha256)
        }
        val active = json.getJSONObject("active").put(url, text)
        require(active.length() <= 16)
        library.saveSources(json)
    }

    fun remove(url: String) {
        val json = library.sources()
        json.getJSONObject("active").remove(url)
        library.saveSources(json)
    }

    fun download(entry: BankEntry): BankRef {
        require(entry in catalog())
        val raw = fetch(entry.url, entry.size) { it == entry.url }
        val actual = FirmwarePackage.sha256(raw)
        if (actual != entry.sha256) throw BankHashMismatch(entry.sha256, actual)
        require(raw.size == entry.size)
        return library.save(raw, entry.name, entry.key, entry.revision, listOf(entry.author, entry.origin, entry.license).joinToString("\n"))
    }
}
