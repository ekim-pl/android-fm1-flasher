package pl.ekim.fm1_flasher

/** Describes the embedded MIDI writer, not the bootloader currently on the instrument. */
enum class MidiWriter(val label: String) {
    MVAVE("smart_mvave"), FELUCCA("smart_felucca"), UNKNOWN("smart_unknown");

    companion object {
        private const val LOADER_HASH = "ef1f2db89b011fa53e71df363f0122de0ea896618c53fb53e8da676322004541"
        private val marker = "FELUCCA-LOADER-1".encodeToByteArray()

        internal fun detect(loader: ByteArray): MidiWriter {
            // The identical vendor binary ships with FM-1 V15, V16, OPEN V14 and SMK.
            if (FirmwarePackage.sha256(loader) == LOADER_HASH) return MVAVE
            // Only inspect the loader identification field, never banners in flash.bin.
            for (start in 0x48..(minOf(loader.size, 0x88) - marker.size)) {
                if (marker.indices.all { loader[start + it] == marker[it] }) return FELUCCA
            }
            return UNKNOWN
        }
    }
}

data class SmartFlash(val writer: MidiWriter, val flashBytes: Int, private val packageHash: String = "") {
    // LOOM v0.31 configures FL_APP_END in app/fm1.toml and tools/card_conf.py.
    // These exceptions apply only to the exact releases in scripts/rom-fixtures.json.
    private val feluccaEnd get() = when (packageHash) {
        "d86e45a67ccd206e5c9543b33b7a47ee59df37070e96b319b9d6e6a377acc0a0" -> 0x97000
        "e44938512925b292ac1a44faddd5a84ade56a7f682a3685a65a452bd23d77cc8" -> 0xAC000
        else -> APP_END
    }

    fun overlapsV15Data(current: FirmwareIdentity) =
        current.sameAs(FirmwareIdentity("FM-1", "015")) && flashBytes > APP_END

    val block: AppText? get() = when {
        flashBytes > FlashLayout.FACTORY -> msg("smart_capacity")
        writer == MidiWriter.FELUCCA && flashBytes > feluccaEnd -> msg("smart_truncated")
        else -> null
    }

    fun requireSafeSize() { block?.let { failed(it) } }

    // Only an idle first pass can suggest a refusal. A failed write is never diagnosed this way.
    internal fun refusal(current: FirmwareIdentity, reads: Int): AppText? {
        if (current.model != "FM-1" || current.isFm1Open || (current.version.toLongOrNull() ?: 0) < 700) return null
        return when {
            reads == 2 && flashBytes != APP_END -> msg("smart_size_refusal")
            reads == 3 -> msg("smart_loader_refusal")
            reads == 4 && writer == MidiWriter.MVAVE -> msg("smart_startup_refusal")
            else -> null
        }
    }

    private companion object { const val APP_END = 0x93000 }
}

// Workbench uses the release build ID for OPEN, the file digest for stock.
// Never infer either from a product name supplied by an imported package.
internal object Fm1Open {
    private const val V16 = "d017fb65e70aca97ee29d944470c3515a74581df5c0576bf70de917c7b2b61d5"
    private const val OPEN14 = "7e7b6d260163cdf9d716f7fab44f19be600edeffcd390de74370b83c917fd0c6"
    private const val BUILD14 = "de48badc331457a9fc978e595e4ac3c79869c280aefcf8d024fb80a1e0a0a283"

    fun targetTag(target: FirmwareIdentity, hash: String): String? = when (target.toString()) {
        "FM-1_015" -> StockFirmware.V15_PACKAGE.takeIf { it.equals(hash, true) }
        "FM-1_016" -> V16.takeIf { it.equals(hash, true) }
        "FM-1_8000014" -> BUILD14.takeIf { OPEN14.equals(hash, true) }
        else -> null
    }

    fun capability(data: ByteArray): ByteArray {
        check(data.size == 47 && data.copyOfRange(0, 4).decodeToString() == "FMC1" &&
            data[4] == 1.toByte() && data[5] == 7.toByte() && data[6] == 0.toByte() &&
            data[7] == 1.toByte() && Protocol.uint(data, 8, 2) == Protocol.MAX_DATA.toLong() &&
            Protocol.uint(data, 10, 4) == FlashLayout.SIZE.toLong() && data[46] == 0.toByte()) {
            failed(msg("smart_open_state"))
        }
        return data.copyOfRange(14, 46)
    }
}
