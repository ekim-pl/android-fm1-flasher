package pl.ekim.fm1_flasher

import kotlin.test.*


class FirmwarePackageTest {
    @Test fun smkStockPackagesPreserveProductAndLogicalImage() {
        for ((model, blocks) in listOf("SMK-37 Pro" to 36, "SMK-37 Elite" to 20)) {
            val product = "${model}_016"
            val image = FirmwarePackage.inspect(testPackage(product, blocks))
            assertEquals(product, image.identity.toString())
            assertContentEquals(FirmwarePackage.inspect(testPackage()).logical, image.logical)
            val packet = Protocol.frame(0x11, product.encodeToByteArray().copyOf(27))
            assertEquals(image.identity, Protocol.identity(packet))
        }
    }

    @Test fun rejectsCrossVariantIdentityAndCorruptExtendedInterleave() {
        val raw = testPackage("SMK-37 Pro_016", 36)
        assertFailsWith<IllegalArgumentException> {
            FirmwarePackage.parse(raw, FirmwarePackage.sha256(raw), "SMK-37 Elite_016")
        }
        raw[35 * 48 + 47] = 0
        assertFailsWith<IllegalArgumentException> { FirmwarePackage.inspect(raw) }
    }

    @Test fun extendedIdentitySurvivesCatalogAndRomParsing() {
        val product = "SMK-37 Elite_49010004"
        for (blocks in listOf(21, 36)) {
            val raw = testPackage(product, blocks)
            assertEquals(product, FirmwarePackage.productPrefix(raw.copyOf(FirmwarePackage.PREFIX_BYTES), raw.size))
            assertEquals(product, FirmwarePackage.parseRom(raw).identity.toString())
            assertContentEquals(FirmwarePackage.inspect(testPackage()).logical, FirmwarePackage.inspect(raw).logical)
            assertFails { FirmwarePackage.productPrefix(raw.copyOf(960), raw.size) }
            raw[0x900]++
            assertFails { FirmwarePackage.parseRom(raw) }
        }
    }

    @Test fun standardCrcVector() = assertEquals(0x31C3, FirmwarePackage.crc16("123456789".encodeToByteArray()))

    @Test fun parsesValidPackageAndStripsOnlyTwentyMarkers() {
        val raw = testPackage()
        val parsed = FirmwarePackage.parse(raw, FirmwarePackage.sha256(raw), "FM-1_900")
        assertEquals(FirmwareIdentity("FM-1", "900"), parsed.identity)
        assertEquals(raw.size - 20, parsed.logical.size)
        assertContentEquals(raw.copyOfRange(960, raw.size), parsed.logical.copyOfRange(940, parsed.logical.size))
    }

    @Test fun rejectsHashMismatchAndWrongProduct() {
        val raw = testPackage()
        assertFailsWith<IllegalArgumentException> { FirmwarePackage.parse(raw, "0".repeat(64), "FM-1_900") }
        assertFailsWith<IllegalArgumentException> { FirmwarePackage.parse(raw, FirmwarePackage.sha256(raw), "FM-1_901") }
    }

    @Test fun rejectsPayloadCorruptionEvenWhenExpectedHashWasUpdated() {
        val raw = testPackage().apply { this[0x500] = (this[0x500].toInt() xor 1).toByte() }
        assertFailsWith<IllegalArgumentException> { FirmwarePackage.parse(raw, FirmwarePackage.sha256(raw), "FM-1_900") }
    }

}

// Synthetic UFW fixture; contains no manufacturer firmware.
internal fun testPackage(product: String = "FM-1_900", blocks: Int = 20, flashSize: Int = 0x4000,
                         loader: ByteArray = byteArrayOf(1, 2, 3, 4)): ByteArray {
    val ota = 0x400 + flashSize
    val logical = ByteArray(ota + loader.size)
    fun put(offset: Int, value: Long, length: Int) = Protocol.little(value, length).copyInto(logical, offset)
    put(4, logical.size.toLong(), 4); put(8, 3, 2)
    "AC791N".encodeToByteArray().copyInto(logical, 16)
    val flash = ByteArray(flashSize) { (it * 31).toByte() }
    flash.copyInto(logical, 0x400)
    loader.copyInto(logical, ota)
    fun entry(index: Int, type: Int, name: String, offset: Int, content: ByteArray) {
        val base = 64 + index * 80
        put(base, type.toLong(), 2); put(base + 2, index.toLong(), 2)
        put(base + 4, FirmwarePackage.crc16(content).toLong(), 2)
        put(base + 8, offset.toLong(), 4); put(base + 12, content.size.toLong(), 4); put(base + 16, content.size.toLong(), 4)
        name.encodeToByteArray().copyInto(logical, base + 64)
        scramble(logical, base, 80)
    }
    entry(0, 0, "flash.bin", 0x400, flash)
    entry(1, 2, "info.log", ota, byteArrayOf())
    entry(2, 100, "ota.bin", ota, loader)
    // Community packages can declare alignment padding without including it after the last file.
    scramble(logical, 224, 80)
    put(224 + 16, ((loader.size + 31) / 32 * 32).toLong(), 4)
    scramble(logical, 224, 80)
    Protocol.little(FirmwarePackage.crc16(logical, 64, 304).toLong(), 2).copyInto(logical, 2)
    Protocol.little(FirmwarePackage.crc16(logical, 2, 64).toLong(), 2).copyInto(logical, 0)
    scramble(logical, 0, 64)
    val raw = ByteArray(logical.size + blocks)
    repeat(blocks) { i ->
        logical.copyInto(raw, i * 48, i * 47, i * 47 + 47)
        raw[i * 48 + 47] = if (i < product.length) (product[i].code + i + 1).toByte() else 125
    }
    logical.copyInto(raw, blocks * 48, blocks * 47)
    return raw
}

private fun scramble(bytes: ByteArray, offset: Int, size: Int) {
    var key = 65535
    repeat(size) { i ->
        bytes[offset + i] = (bytes[offset + i].toInt() xor (key and 255)).toByte()
        key = ((key shl 1) xor if (key and 32768 != 0) 4129 else 0) and 65535
    }
}
