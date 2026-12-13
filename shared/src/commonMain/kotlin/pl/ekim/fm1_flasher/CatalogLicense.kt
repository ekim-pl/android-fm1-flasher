package pl.ekim.fm1_flasher

/** Catalog snapshots can contain either a plain license notice or publisher metadata. */
data class CatalogLicense(val name: String?, val url: String? = null,
                          val attribution: String? = null, val terms: String? = null) {
    companion object {
        fun parse(raw: String): CatalogLicense? {
            val text = raw.trim()
            if (text.isEmpty() || text == "null" || text.startsWith("[")) return null
            if (!text.startsWith("{")) return CatalogLicense(text)
            val fields = try { parseObject(text, 32768) } catch (_: Exception) { return null }
            val url = fields.optional("url")?.let { runCatching { UrlScope.canonical(it) }.getOrNull() }
            val license = CatalogLicense(fields.optional("license"), url,
                fields.optional("attribution"), fields.optional("terms"))
            return license.takeIf { it.name != null || it.url != null || it.attribution != null || it.terms != null }
        }
    }
}
