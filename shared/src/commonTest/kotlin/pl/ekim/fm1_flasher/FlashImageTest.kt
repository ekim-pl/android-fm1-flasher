package pl.ekim.fm1_flasher

import kotlin.test.*

class FlashImageTest {
    @Test fun missingPayloadIsNotComparedWithErasedBytes() {
        val image = FlashImage.open(PickedFile("demo.FWSC", testPackage(flashSize = 0x4001)))
        val blank = FlashImage.backup(ByteArray(0x100000) { -1 })
        val result = blank.compare(image)
        assertEquals(0x4001, result.compared)
        assertEquals(1, image.sectorBytes(0x4000))
        assertEquals(0, image.sectorBytes(0x5000))
        assertEquals(0xfbfff, result.onlyLeft)
        assertEquals(null, result.layoutChanged)
        assertTrue(result.changed.all { it <= 0x4000 })
        assertFalse(image.layout.appValid)
        assertEquals("FM-1_900", image.product)
    }

    @Test fun zipMustContainFullImageAndMatchBothDigests() {
        val raw = ByteArray(0x100000)
        val hash = FirmwarePackage.sha256(raw)
        fun archive(boot: String, extra: Map<String, ByteArray> = emptyMap()) = PickedFile("full.zip",
            StoredArchive.encode(mapOf("full-flash-before.bin" to raw,
                "backup.json" to """{"sha256":"$hash","bootHash":"$boot","size":1048576}""".encodeToByteArray()) + extra))
        val boot = FirmwarePackage.sha256(ByteArray(0x4000))
        assertEquals(hash, FlashImage.open(archive(boot)).sha256)
        assertFails { FlashImage.open(archive(hash)) }
        assertFails { FlashImage.open(archive(boot, mapOf("user-data.bin" to byteArrayOf(1)))) }
        assertFails { FlashImage.open(archive(boot, mapOf("result.json" to ByteArray(16385)))) }
    }

    @Test fun invalidContainerOrFileTypeCannotBeTreatedAsBackup() {
        assertFails { FlashImage.open(PickedFile("bank.syx", ByteArray(0x100000))) }
        assertFails { FlashImage.open(PickedFile("bad.fwsc", ByteArray(0x100000))) }
        assertFails { FlashImage.open(PickedFile("bad.zip", ByteArray(0x100000))) }
        val raw = testPackage()
        raw[raw.lastIndex] = raw.last().inc()
        assertFails { FlashImage.firmware(raw) }
    }
}
