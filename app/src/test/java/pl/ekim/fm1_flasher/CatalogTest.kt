package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CatalogTest {
    private val source = """{"updated":"test","firmwares":[{
      "id":"demo","name":"Demo","author":"Example","repo":"example/demo",
      "version":"1.0","what":"Synthetic catalog entry","tag":"v1.0","asset":"1234 2026-11-13",
      "sha256":"${"a".repeat(64)}","product":"FM-1_900","chip":"new"
    }]}"""

    @Test fun developerGuidesContainValidMatchingCatalogExamples() {
        val paths = listOf("../website/developers.md", "../website/pl/developers.md", "../website/zh-CN/developers.md", "../website/ja/developers.md")
        val examples = paths.map { path -> File(path).readText().substringAfter("```json\n").substringBefore("\n```") }
        assertTrue(examples.all { it == examples.first() })
        val source = CatalogSource("example", "Example", "https://firmware.example.com/catalog.json")
        val entry = CatalogParser.parse(examples.first(), source).first.single()
        assertEquals("https://firmware.example.com/releases/example.fwsc", entry.directUrl)
        assertEquals("unknown", entry.chip)
        assertEquals("FM-1_001", entry.product)
    }

    @Test fun parsesPinnedAssetRatherThanGuessingTheNewestRelease() {
        val entry = CatalogParser.parse(source).first.single()
        assertEquals("1234", entry.assetId)
        assertEquals("v1.0", entry.tag)
        assertTrue(entry.downloadable)
    }

    @Test fun parsesCategoriesAuthorPreviewAndReleaseDate() {
        val extended = source.replace("\"id\":\"demo\"", "\"kind\":[\"groove\",\"dev\"],\"card\":\"fw/cards/demo.webp\",\"published\":\"2026-11-13T10:00:00Z\",\"id\":\"demo\"")
        val entry = CatalogParser.parse(extended).first.single()
        assertEquals(setOf("groove", "dev"), entry.kinds)
        assertEquals("https://thefirmwarehub.com/fw/cards/demo.webp", entry.cardUrl)
        assertEquals("2026-11-13T10:00:00Z", entry.date)
        assertTrue(entry.copy(description = "word ".repeat(100)).shortDescription.length <= 165)
    }

    @Test fun refusesOtherProductsAndMissingHashes() {
        assertFalse(CatalogParser.parse(source.replace("FM-1_900", "SMK-37_900")).first.single().downloadable)
        assertThrows(IllegalArgumentException::class.java) { CatalogParser.parse(source.replace("a".repeat(64), "")) }
    }

    @Test fun releaseUrlAllowsGithubAccountCaseButRejectsOtherHostsAndRepositories() {
        assertTrue(CatalogParser.isReleaseDownload("https://github.com/DeadActive/hortator/releases/download/v1/demo.fwsc", "deadactive/hortator"))
        for (url in listOf("http://github.com/example/demo/releases/download/v1/a.fwsc",
            "https://github.com.evil.test/example/demo/releases/download/v1/a.fwsc",
            "https://github.com/other/demo/releases/download/v1/a.fwsc",
            "https://github.com@example.test/example/demo/releases/download/v1/a.fwsc")) {
            assertFalse(CatalogParser.isReleaseDownload(url, "example/demo"))
        }
    }

    @Test fun unknownOrNewChipNeverAllowsAnOldOnlyPackage() {
        val entry = CatalogParser.parse(source).first.single()
        assertTrue(FlashChip.UNKNOWN.allows(entry))
        assertFalse(FlashChip.UNKNOWN.allows(entry.copy(chip = "old")))
        assertFalse(FlashChip.NEW.allows(entry.copy(chip = "old")))
        assertFalse(FlashChip.OLD.allows(entry.copy(chip = "unknown")))
        assertTrue(FlashChip.OLD.allows(entry.copy(chip = "old")))
        assertFalse(FlashChip.UNKNOWN.allows(entry.copy(chip = "unknown", stock = true)))
    }

    @Test fun parsesSyntheticStockAndCommunityCatalog() {
        val stock = """"stock":{"source":"https://github.com/m-vave/fm1_open/blob/${"a".repeat(40)}/sdk/firmware/FM-1_015.fwsc",
            "sha256":"${Recovery.V15_PACKAGE}","product":"FM-1_015"}"""
        val catalog = CatalogParser.parse(source.dropLast(1) + "," + stock + "}").first
        assertEquals(2, catalog.size)
        assertEquals(1, catalog.count { it.stock })
        assertTrue(catalog.all { it.downloadable })
        assertEquals(setOf("demo", "mvave-stock"), catalog.map { it.id }.toSet())
    }
}
