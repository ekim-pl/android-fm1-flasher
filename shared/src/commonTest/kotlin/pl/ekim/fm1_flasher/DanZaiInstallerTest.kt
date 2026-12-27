package pl.ekim.fm1_flasher

import kotlin.io.encoding.Base64
import kotlin.test.*

class DanZaiInstallerTest {
    private val raw = testPackage()
    private val hash = FirmwarePackage.sha256(raw)
    private val url = "https://danzaimusic.com/firmware/intrepid/INTREPID-1.0-Installer.html"
    private val entry = CatalogEntry("danzai-intrepid", "INTREPID", "DanZai", "", "1.0", "", null, null,
        hash, "FM-1_900", "unknown", false, sourceId = CatalogSource.awesome.id, installerUrl = url)

    private fun page(content: ByteArray = raw) =
        """const meta = {"version":"1.0","product":"FM-1_900","pkg":"data:application/octet-stream;base64,${Base64.encode(content)}"};"""

    @Test fun onlyOfficialInstallerPathsAreEligibleAndSourceGrantsStillApply() {
        val source = CatalogSource.awesome.copy(enabled = true, snapshot = true, checkedAt = 123,
            packageScopes = setOf("https://example.org/"))
        assertTrue(entry.downloadable)
        assertFalse(Catalog(listOf(entry), "", 123, true, listOf(source)).canDownload(entry, 123))
        for (bad in listOf(url.replace("com/", "com.evil/"), url.replace("https:", "http:"),
            url.replace("intrepid/", "other/"), url.replace("1.0", "2.0"), "$url?file=a", "$url#foo")) {
            assertFalse(entry.copy(installerUrl = bad).downloadable, bad)
        }
        assertFalse(entry.copy(author = "Other").downloadable)
        assertFalse(entry.copy(chip = "unsupported").downloadable)
        assertFalse(entry.copy(sourceId = CatalogSource.HUB).downloadable)
        assertNull(entry.copy(directUrl = "https://danzaimusic.com/firmware/test.fwsc").embeddedInstallerUrl)
    }

    @Test fun rejectsMissingAmbiguousAndMalformedFirmware() {
        val html = page()
        val noPackage = """const meta = {"version":"1.0","product":"FM-1_900","boot":{"pkg":"data:application/octet-stream;base64,${Base64.encode(raw)}"}};"""
        for (bad in listOf("", html.dropLast(4), html + html, noPackage, noPackage + """const FW_B64 = "!";""",
            html + """<script id="fw-data">AAAA</script>""", html.replace("1.0", "2.0"),
            html.replace("FM-1_900", "FM-1_901"), html.replace("{", """{"sha256":"${"0".repeat(64)}","""))) {
            assertFailsWith<InvalidInput> { DanZaiInstaller.extract(entry, bad.encodeToByteArray()) }
        }
    }

    @Test fun verifiesHashProductAndCrcEvenWhenInstallerOmitsTheDigest() {
        assertFailsWith<InvalidInput> { DanZaiInstaller.extract(entry.copy(sha256 = "0".repeat(64)), page().encodeToByteArray()) }
        val other = testPackage("FM-1_901")
        assertFailsWith<InvalidInput> {
            DanZaiInstaller.extract(entry.copy(sha256 = FirmwarePackage.sha256(other)), page(other).encodeToByteArray())
        }
        val damaged = raw.copyOf()
        damaged[1100] = (damaged[1100].toInt() xor 1).toByte()
        val failure = assertFailsWith<InvalidInput> {
            DanZaiInstaller.extract(entry.copy(sha256 = FirmwarePackage.sha256(damaged)), page(damaged).encodeToByteArray())
        }
        assertEquals("ufw_file_crc", (failure.text as AppText.Resource).key)
    }

    @Test fun permitsLongBase64StringsOnlyInInstallerMetadata() {
        val large = """{"res":"${"A".repeat(100000)}"}"""
        assertFails { parseObject(large) }
        val html = page().replace("{", """{"extra":$large,""")
        assertContentEquals(raw, DanZaiInstaller.extract(entry, html.encodeToByteArray()))
    }
}
