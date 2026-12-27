package pl.ekim.fm1_flasher

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.JsonObject

/** Read only the published firmware field. Never run installer code or fetch URLs from it. */
object DanZaiInstaller {
    const val MAX_HTML_BYTES = 20 * 1024 * 1024
    private const val DATA_PREFIX = "data:application/octet-stream;base64,"
    private val project = Regex("danzai-([a-z0-9]+(?:-[a-z0-9]+)*)")
    private val version = Regex("[0-9]+(?:\\.[0-9]+)+")
    private val metadata = Regex("""\bconst\s+meta\s*=\s*(?=\{)""")
    private fun dataTag(id: String) = Regex("""<script\b[^<>]*\sid\s*=\s*["']$id["'][^<>]*>""", RegexOption.IGNORE_CASE)
    private val firmwareTag = dataTag("fw-data")
    private val bankTag = dataTag("bank-data")
    private val firmwareConstant = Regex("""\bconst\s+FW_B64\s*=\s*["']""")

    fun urlFor(entry: CatalogEntry): String? {
        val url = entry.installerUrl ?: return null
        if (entry.directUrl != null || entry.repo.isNotEmpty() || entry.sourceId == CatalogSource.HUB ||
            entry.sourceId == CatalogSource.LOCAL || !entry.author.equals("DanZai", ignoreCase = true) ||
            !entry.product.startsWith("FM-1_") || !version.matches(entry.version)) return null
        val slug = project.matchEntire(entry.id)?.groupValues?.get(1) ?: return null
        val directory = "https://danzaimusic.com/firmware/$slug/"
        val file = "$slug-${entry.version}-Installer.html"
        return url.takeIf { it == directory + "install/" ||
            it.startsWith(directory) && it.removePrefix(directory).equals(file, ignoreCase = true) }
    }

    fun extract(entry: CatalogEntry, bytes: ByteArray): ByteArray {
        require(urlFor(entry) != null) { invalid(msg("network_url_blocked")) }
        require(bytes.size <= MAX_HTML_BYTES) { invalid(msg("download_too_large")) }
        val raw = try {
            val html = bytes.decodeToString()
            val start = metadata.findAll(html).single().range.last + 1
            val meta = parseEmbeddedObject(html, start)
            require(meta.string("product") == entry.product && meta.string("version") == entry.version) {
                invalid(msg("package_identity_invalid"))
            }
            if ("sha256" in meta && !entry.sha256.equals(meta.string("sha256"), ignoreCase = true)) {
                invalid(msg("package_hash_mismatch"))
            }
            decodeFirmware(html, meta)
        } catch (failure: InvalidInput) {
            throw failure
        } catch (_: IllegalArgumentException) {
            invalid(msg("danzai_installer_invalid"))
        } catch (_: NoSuchElementException) {
            invalid(msg("danzai_installer_invalid"))
        }
        FirmwarePackage.parse(raw, entry.sha256, entry.product)
        return raw
    }

    private fun scriptData(html: String, tag: MatchResult): String {
        val start = tag.range.last + 1
        val end = html.indexOf('<', start)
        require(end >= start && html.startsWith("</script>", end, ignoreCase = true))
        return html.substring(start, end)
    }

    fun super16Bank(bytes: ByteArray): ByteArray {
        require(bytes.size <= MAX_HTML_BYTES)
        val html = bytes.decodeToString()
        val tag = bankTag.findAll(html).singleOrNull() ?: invalid(msg("firmware_sounds_invalid"))
        val encoded = scriptData(html, tag).filterNot { it.isWhitespace() }
        require(encoded.length == (FirmwareSounds.SUPER16.size + 2) / 3 * 4)
        return Base64.decode(encoded).also(FirmwareSounds.SUPER16::verify)
    }

    private fun decodeFirmware(html: String, meta: JsonObject): ByteArray {
        val candidates = mutableListOf<String>()
        val pkg = meta.string("pkg")
        if (pkg.startsWith(DATA_PREFIX)) candidates.add(pkg.removePrefix(DATA_PREFIX))
        for (tag in firmwareTag.findAll(html)) {
            candidates.add(scriptData(html, tag))
            require(candidates.size == 1)
        }
        for (declaration in firmwareConstant.findAll(html)) {
            val quote = declaration.range.last
            val end = html.indexOf(html[quote], quote + 1)
            require(end > quote)
            candidates.add(html.substring(quote + 1, end))
            require(candidates.size == 1)
        }
        val encoded = candidates.single().filterNot { it.isWhitespace() }
        require(encoded.length <= (FirmwarePackage.MAX_SIZE + 2) / 3 * 4) {
            invalid(msg("package_invalid_size"))
        }
        return Base64.decode(encoded)
    }
}
