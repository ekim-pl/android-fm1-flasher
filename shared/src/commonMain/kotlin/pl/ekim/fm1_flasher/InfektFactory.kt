package pl.ekim.fm1_flasher

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.jsonObject

/** Only the two SysEx banks from the publisher's factdata script. No executable page content. */
object InfektFactory {
    const val EDITOR = "https://j0kerpack.github.io/InfeKt-FM1/app.html"
    const val PACKAGE = "https://thefirmwarehub.com/fw/infekt-1.32.2.fwsc"
    const val MAX_HTML_BYTES = 2 * 1024 * 1024
    private const val TAG = """<script id="factdata" type="application/json">"""

    fun available(source: CatalogSource, entry: CatalogEntry): Boolean =
        entry.sourceId == source.id && entry.sha256 == FirmwareSounds.INFEKT.firmwareHash &&
            entry.product == FirmwareSounds.INFEKT.product && entry.directUrl == PACKAGE &&
            source.permitsPackageDownload(PACKAGE) && (source.permitsPackageDownload(EDITOR) ||
                source.builtin && source.id == CatalogSource.AWESOME_TFH)

    fun extract(bytes: ByteArray): ByteArray {
        require(bytes.size <= MAX_HTML_BYTES)
        val html = bytes.decodeToString()
        val tag = html.indexOf(TAG)
        require(tag >= 0 && html.lastIndexOf(TAG) == tag)
        val end = html.indexOf("</script>", tag + TAG.length)
        require(end >= 0)
        val data = html.substring(tag + TAG.length, end).trim()
        require(data.startsWith('{'))
        val banks = parseEmbeddedObject(data, 0).array("banks")
        require(banks.size == 2)
        fun decode(index: Int): ByteArray {
            val text = banks[index].jsonObject.string("syx")
            require(text.length in 1..46000)
            return Base64.decode(text)
        }
        val a = decode(0)
        val b = decode(1)
        require(a.size == InfektTransfer.BANK_A_BYTES)
        return (a + b).also(FirmwareSounds.INFEKT::verify)
    }
}
