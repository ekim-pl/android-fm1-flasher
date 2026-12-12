package pl.ekim.fm1_flasher

import org.json.JSONObject
import java.net.URI

class BankRepository(
    private val library: BankLibrary, private val builtin: String,
    private val fetch: (String, Int, (String) -> Boolean) -> ByteArray = { url, limit, permits ->
        SourceNetwork.request(url, limit, permits).also { check(it.code == 200) }.bytes
    },
) {
    private fun https(url: String): String {
        val u = URI(url)
        require(u.scheme == "https" && u.host != null && u.userInfo == null && u.fragment == null && u.port in listOf(-1, 443))
        return url
    }
    private fun parse(source: String, text: String): List<BankEntry> {
        val json = JSONObject(text)
        require(json.getInt("schema") == 1)
        val rows = json.getJSONArray("banks")
        require(rows.length() in 1..256)
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.getJSONObject(i)
            fun field(key: String) = row.getString(key).also { require(it.isNotBlank() && it.length <= 2048) }
            val id = field("id")
            if (source == "factory" && id == "packed") return@mapNotNull null
            require(id.matches(Regex("[a-zA-Z0-9_-]{1,80}")) && field("format") == "syx" && row.getInt("size") == Dx7Bank.SIZE)
            val hash = field("sha256")
            require(hash.matches(Regex("[a-f0-9]{64}")))
            BankEntry("$source/$id", field("name"), field("author"), field("tags"), field("revision"),
                hash, https(field("url")), https(field("origin")), https(field("license")))
        }.also { require(it.distinctBy(BankEntry::key).size == it.size) }
    }
    fun catalog() = parse("factory", builtin)
    fun download(entry: BankEntry): BankRef {
        require(entry in catalog())
        val raw = fetch(entry.url, entry.size) { it == entry.url }
        require(raw.size == entry.size && FirmwarePackage.sha256(raw) == entry.sha256) { "DX7 • SHA-256" }
        return library.save(raw, entry.name, entry.key, entry.revision, listOf(entry.author, entry.origin, entry.license).joinToString("\n"))
    }
}
