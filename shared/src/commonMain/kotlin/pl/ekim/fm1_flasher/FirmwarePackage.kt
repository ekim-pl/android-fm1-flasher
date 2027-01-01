package pl.ekim.fm1_flasher

class FirmwarePackage private constructor(
    val identity: FirmwareIdentity,
    val logical: ByteArray,
    val sha256: String,
    val rawSize: Int,
    val flashImage: ByteArray,
    val smartFlash: SmartFlash?,
    internal val factoryResource: ByteArray?,
    internal val resources: List<Resource>,
) {
    fun requireMidiPlan() {
        if (identity.model == "FM-1") (smartFlash ?: failed(msg("ufw_missing_images"))).requireSafeSize()
    }

    fun requireMidiPlan(current: FirmwareIdentity, oldChipUpdater: Boolean = false) {
        requireMidiPlan()
        smartFlash?.blockFor(current, oldChipUpdater)?.let { failed(it) }
    }

    internal data class Resource(val name: String, val address: Long, val data: ByteArray)

    companion object {
        fun romIdentity(product: String): FirmwareIdentity? = FirmwareIdentity.fromProduct(product)
            ?: product.takeIf { it.matches(Regex("MiniFM_[0-9]{1,16}")) }
                ?.let { FirmwareIdentity("MiniFM", it.substringAfter('_')) }

        fun parseRom(raw: ByteArray, hash: String = sha256(raw), product: String = productPrefix(raw)) =
            decode(raw, hash, product, rom = true)

        const val MAX_SIZE = 4 * 1024 * 1024

        fun parse(raw: ByteArray, expectedHash: String, expectedProduct: String): FirmwarePackage =
            decode(raw, expectedHash, expectedProduct, rom = false)

        internal fun inspectLayout(raw: ByteArray) =
            decode(raw, sha256(raw), productPrefix(raw), rom = true, checkLoader = true)

        private fun decode(raw: ByteArray, expectedHash: String, expectedProduct: String, rom: Boolean,
                           checkLoader: Boolean = !rom): FirmwarePackage {
            require(raw.size in 960..MAX_SIZE) { invalid(msg("package_invalid_size")) }
            require(expectedHash.matches(Regex("[0-9a-fA-F]{64}")) && sha256(raw).equals(expectedHash, true)) {
                invalid(msg("package_hash_mismatch"))
            }
            val product = productPrefix(raw)
            val identity = if (rom) romIdentity(product) else FirmwareIdentity.fromProduct(product)
            require(product == expectedProduct && identity != null) {
                invalid(msg("package_identity_invalid"))
            }
            val markers = markerCount(raw, raw.size)
            val logical = ByteArray(raw.size - markers)
            repeat(markers) { raw.copyInto(logical, it * 47, it * 48, it * 48 + 47) }
            raw.copyInto(logical, markers * 47, markers * 48)
            val header = decrypt(logical.copyOfRange(0, 64))
            require(crc16(header, 2, 64) == Protocol.uint(header, 0, 2).toInt()) { invalid(msg("ufw_header_crc")) }
            require(header.copyOfRange(16, 64).decodeToString().trimEnd('\u0000') == "AC791N") {
                invalid(msg("unsupported_processor"))
            }
            val imageSize = Protocol.uint(header, 4, 4)
            val count = Protocol.uint(header, 8, 2).toInt()
            require(imageSize == logical.size.toLong() && count in 1..10) { invalid(msg("ufw_invalid_list")) }
            val listEnd = 64 + count * 80
            require(listEnd <= 940 && listEnd <= logical.size &&
                crc16(logical, 64, listEnd) == Protocol.uint(header, 2, 2).toInt()) { invalid(msg("ufw_list_crc")) }
            var flashImage: ByteArray? = null
            val resources = mutableListOf<Resource>()
            val smk = if (rom) null else SmkRelease.find(product, expectedHash)
            require(smk == null || (smk.bytes == raw.size && smk.markers == markers)) { invalid(msg("ufw_invalid_list")) }
            val synth = if (rom) null else SmkSynth.find(product, expectedHash)
            var writer: MidiWriter? = null
            var factoryResource: ByteArray? = null
            val ranges = mutableListOf<LongRange>()
            repeat(count) { i ->
                val entry = decrypt(logical.copyOfRange(64 + i * 80, 144 + i * 80))
                val offset = Protocol.uint(entry, 8, 4)
                val size = Protocol.uint(entry, 12, 4)
                val padded = Protocol.uint(entry, 16, 4)
                val name = entry.copyOfRange(64, 80).decodeToString().trimEnd('\u0000')
                // A final entry may omit alignment padding on disk; only its real bytes must exist.
                require(offset >= 940 && padded >= size && padded <= MAX_SIZE && offset + size <= imageSize &&
                    (size == 0L || ranges.none { offset <= it.last && offset + size - 1 >= it.first })) { invalid(msg("ufw_overlap")) }
                if (size > 0) ranges += offset until offset + size
                val type = Protocol.uint(entry, 0, 2).toInt()
                // Auxiliary vendor entries may be encrypted and carry a plaintext CRC.
                // The flash image and OTA loader have CRCs over their stored bytes; SHA-256 covers the whole package.
                if (type == 0 || (checkLoader && type == 100) || (rom && type == 101)) {
                    require(crc16(logical, offset.toInt(), (offset + size).toInt()) == Protocol.uint(entry, 4, 2).toInt()) {
                        invalid(msg("ufw_file_crc", name))
                    }
                }
                if (rom && type == 101) {
                    val label = name.substringBefore('\u0000').map { if (it.code in 33..126) it else '?' }
                        .joinToString("").ifEmpty { "resource" }
                    resources += Resource(label, Protocol.uint(entry, 0x14, 4),
                        logical.copyOfRange(offset.toInt(), (offset + size).toInt()))
                }
                if (name == "flash.bin" && type == 0 && size >= 0x4000) {
                    require(flashImage == null) { invalid(msg("ufw_overlap")) }
                    flashImage = logical.copyOfRange(offset.toInt(), (offset + size).toInt())
                }
                if (!rom && type == 100) {
                    require(writer == null && name == "ota.bin" && size > 0) { invalid(msg("ufw_invalid_list")) }
                    writer = MidiWriter.detect(logical.copyOfRange(offset.toInt(), (offset + size).toInt()))
                    if (smk != null) require(writer == MidiWriter.MVAVE) {
                        invalid(msg("ufw_file_crc", name))
                    }
                }
                if (smk?.isStock == true && type == 50 && name == "USR") {
                    require(factoryResource == null && size == 37382L && padded == 37408L &&
                        Protocol.uint(entry, 24, 4) == padded && offset + padded <= imageSize) { invalid(msg("ufw_invalid_list")) }
                    val decoded = ByteArray(padded.toInt())
                    for (at in decoded.indices step 32) {
                        val start = offset.toInt() + at
                        decrypt(logical.copyOfRange(start, start + 32), 0x980f xor (start ushr 2)).copyInto(decoded, at)
                    }
                    factoryResource = decoded.copyOf(size.toInt())
                    require(crc16(factoryResource) == Protocol.uint(entry, 4, 2).toInt() &&
                        sha256(factoryResource) == SmkRelease.FACTORY_HASH) { invalid(msg("ufw_file_crc", name)) }
                }
            }
            require(flashImage != null && (rom || writer != null) && (smk?.isStock != true || factoryResource != null)) { invalid(msg("ufw_missing_images")) }
            val flash = checkNotNull(flashImage)
            if (synth != null) require(writer == MidiWriter.FELUCCA && markers == 20 && flash.size == 0x9D000) {
                invalid(msg("ufw_invalid_list"))
            }
            val smart = if (!rom && identity.model == "FM-1") SmartFlash(checkNotNull(writer), flash.size, expectedHash.lowercase()) else null
            return FirmwarePackage(identity, logical, expectedHash.lowercase(), raw.size, flash, smart, factoryResource, resources)
        }

        // A payload byte can look exactly like a padding marker. Only the UFW
        // image length (which excludes markers) determines where interleaving ends.
        private fun markerCount(raw: ByteArray, fileSize: Int): Int {
            require(raw.size in 960..fileSize && fileSize <= MAX_SIZE) { invalid(msg("package_invalid_size")) }
            val header = decrypt(raw.copyOfRange(0, 47) + raw.copyOfRange(48, 65))
            require(crc16(header, 2, 64) == Protocol.uint(header, 0, 2).toInt()) { invalid(msg("ufw_header_crc")) }
            val count = fileSize - Protocol.uint(header, 4, 4)
            require(count in 20L..(fileSize / 48).toLong()) { invalid(msg("ufw_invalid_list")) }
            return count.toInt()
        }

        // All supported product names including their numeric suffix fit in 29 markers.
        const val PREFIX_BYTES = 29 * 48

        /** Metadata only. A ranged response must supply the complete asset size. */
        fun productPrefix(raw: ByteArray, fileSize: Int = raw.size): String {
            val count = markerCount(raw, fileSize)
            require(raw.size >= minOf(count * 48, PREFIX_BYTES)) { invalid(msg("package_invalid_size")) }
            return buildString {
                for (i in 0 until minOf(count, raw.size / 48)) {
                    val marker = raw[i * 48 + 47].toInt() and 255
                    if (marker != 0x7D) append(((marker - i - 1) and 255).toChar())
                }
            }
        }
        fun inspect(raw: ByteArray) = parse(raw, sha256(raw), productPrefix(raw))

        fun sha256(bytes: ByteArray): String = platformSha256(bytes)

        fun crc16(bytes: ByteArray, start: Int = 0, end: Int = bytes.size): Int {
            var crc = 0
            for (i in start until end) {
                crc = crc xor ((bytes[i].toInt() and 255) shl 8)
                repeat(8) { crc = ((crc shl 1) xor if (crc and 0x8000 != 0) 0x1021 else 0) and 0xFFFF }
            }
            return crc
        }

        private fun decrypt(bytes: ByteArray, seed: Int = 0xFFFF): ByteArray {
            var key = seed
            return ByteArray(bytes.size) { i ->
                val value = (bytes[i].toInt() xor key).toByte()
                key = ((key shl 1) xor if (key and 0x8000 != 0) 0x1021 else 0) and 0xFFFF
                value
            }
        }
    }
}
