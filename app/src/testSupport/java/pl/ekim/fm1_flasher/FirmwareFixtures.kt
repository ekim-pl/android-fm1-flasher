package pl.ekim.fm1_flasher

// Synthetic UFW fixture; contains no manufacturer firmware.
internal fun testPackage(product: String = "FM-1_900", flash: ByteArray = ByteArray(0x4000) { (it * 31).toByte() },
                         ota: Boolean = true, resources: List<Pair<Long, ByteArray>> = emptyList()): ByteArray {
    require(flash.size >= 0x4000)
    val logical = ByteArray(0x400 + flash.size + 4 + resources.sumOf { it.second.size })
    fun put(offset: Int, value: Long, length: Int) = Protocol.little(value, length).copyInto(logical, offset)
    put(4, logical.size.toLong(), 4); put(8, 3L + resources.size, 2)
    "AC791N".toByteArray().copyInto(logical, 16)
    flash.copyInto(logical, 0x400)
    val loader = byteArrayOf(1, 2, 3, 4)
    loader.copyInto(logical, (0x400 + flash.size))
    fun entry(index: Int, type: Int, name: String, offset: Int, content: ByteArray, address: Long = 0) {
        val base = 64 + index * 80
        put(base, type.toLong(), 2); put(base + 2, index.toLong(), 2)
        put(base + 4, FirmwarePackage.crc16(content).toLong(), 2)
        put(base + 8, offset.toLong(), 4); put(base + 12, content.size.toLong(), 4); put(base + 16, content.size.toLong(), 4)
        put(base + 0x14, address, 4)
        name.toByteArray().copyInto(logical, base + 64)
        scramble(logical, base, 80)
    }
    entry(0, 0, "flash.bin", 0x400, flash)
    entry(1, 2, "info.log", (0x400 + flash.size), byteArrayOf())
    entry(2, if (ota) 100 else 2, if (ota) "ota.bin" else "other", (0x400 + flash.size), loader)
    var at = 0x400 + flash.size + loader.size
    resources.forEachIndexed { index, (address, bytes) ->
        bytes.copyInto(logical, at)
        entry(index + 3, 101, "res$index.bin", at, bytes, address)
        at += bytes.size
    }
    // Community packages can declare alignment padding without including it after the last file.
    scramble(logical, 224, 80)
    put(224 + 16, 32, 4)
    scramble(logical, 224, 80)
    Protocol.little(FirmwarePackage.crc16(logical, 64, 304 + resources.size * 80).toLong(), 2).copyInto(logical, 2)
    Protocol.little(FirmwarePackage.crc16(logical, 2, 64).toLong(), 2).copyInto(logical, 0)
    scramble(logical, 0, 64)
    val markers = maxOf(20, product.length)
    val raw = ByteArray(logical.size + markers)
    repeat(markers) { i ->
        logical.copyInto(raw, i * 48, i * 47, i * 47 + 47)
        raw[i * 48 + 47] = if (i < product.length) (product[i].code + i + 1).toByte() else 125
    }
    logical.copyInto(raw, markers * 48, markers * 47)
    return raw
}

private fun scramble(bytes: ByteArray, offset: Int, size: Int) {
    var key = 65535
    repeat(size) { i ->
        bytes[offset + i] = (bytes[offset + i].toInt() xor (key and 255)).toByte()
        key = ((key shl 1) xor if (key and 32768 != 0) 4129 else 0) and 65535
    }
}

internal fun localEntry(raw: ByteArray = testPackage()) = CatalogEntry(
    "demo", "Demo", "Author", "A synthetic test synthesizer. No manufacturer firmware.", "1", "example/demo", "v1", "123",
    FirmwarePackage.sha256(raw), "FM-1_900", "new", false, kinds = setOf("synth"), date = "2026-11-01")

internal fun updatedPackage() = testPackage().apply { this[7 * 48 + 47] = ('1'.code + 8).toByte() }
