package pl.ekim.fm1_flasher

internal enum class SmkRelease(
    val product: String, val hash: String, val bytes: Int, val markers: Int,
    val family: Int, val build: String? = null,
) {
    // M-VAVE workbench release V01-fa2b726-07f2269d67d5.
    PRO_OPEN("SMK-37 Pro_8000001", "09fc934630d9a3565966f533abeda6330abc4b6ed6801d746753383946cbb44b", 492084, 20, 8,
        "4c9e008431b7489f4595879e0885bb5cc0faa25b5e2909f7f3e19a0877370977"),
    ELITE_OPEN("SMK-37 Elite_8000001", "8b8d4b26a171feaaabb98aa345d292b8aa8d626e5ceb6b0b68e790ff61aee4f8", 492084, 20, 9,
        "cec967fc98992848f7abc138514f640056b09f7baeb38fc87ca63fc026cc90b3"),
    PRO_STOCK("SMK-37 Pro_016", "2d98ce72530e71d617384963423820536f094501299e2cfec0a8d3c3fb6bcfb0", 705252, 36, 8),
    ELITE_STOCK("SMK-37 Elite_016", "b2ee38abfef3ae922e4eecdb8a551e14345300ae6f270265feacd33b6ef99cb6", 705236, 20, 9);

    val buildId get() = build ?: hash
    val isStock get() = build == null

    fun catalogEntry(): CatalogEntry {
        val variant = if (family == 8) "pro" else "elite"
        val release = "https://open.m-vave.com/releases/smk37/V01-fa2b726-07f2269d67d5/$variant"
        return CatalogEntry(if (isStock) "$variant-v16" else variant,
            product.substringBefore('_') + if (isStock) " Factory" else " OPEN",
            "M-VAVE", "", if (isStock) "V016" else "V01", "m-vave/smk37_open", null, null,
            hash, product, "unknown", false, directUrl = "$release/assets/smk37/$hash.bin",
            kinds = setOf(if (isStock) "stock" else "synth"), sourceId = CatalogSource.MVAVE_OPEN,
            site = "$release/smk37-workbench.html")
    }

    companion object {
        const val FACTORY_HASH = "a5de2548c68a5bb4b7bc17fc0f13d76e9a00b399181cc683715f9e7e162cf44b"
        fun find(product: String, hash: String) = entries.singleOrNull { it.product == product && it.hash.equals(hash, true) }
    }
}

// Only these pinned FLM and local Live builds use the model-specific Felucca loader reviewed for V016.
// Both Pro synths and unrelated builds share the _900 product code.
internal enum class SmkSynth(val product: String, val hash: String) {
    JPT8_LIVE_PRO("SMK-37 Pro_900", "5afca4a7339f7d6d50a4c9c5731b51da76c488f4710a5e1ff6f17b9bcecaae38"),
    JPT8_LIVE_ELITE("SMK-37 Elite_900", "c05e123355057d6a738eba61306f5800db567703d69c69b02e1054fb9ad6682d"),
    JPT8_PRO("SMK-37 Pro_900", "fca14f0447e36d760eb9473554956111521e66be2f5dcd8591ac38f4c9561ec2"),
    JPT8_ELITE("SMK-37 Elite_900", "b5daac6ef35f11aa0174f1949ec4cae60bf6e8eb54292fe12612884f7f5114e3"),
    JR106_PRO("SMK-37 Pro_900", "0da72158a4d96337978dcfaaa58f0f3de26472a939c04404862833c5bb400026");

    companion object {
        fun find(product: String, hash: String) = entries.singleOrNull { it.product == product && it.hash.equals(hash, true) }
    }
}

object InstallPolicy {
    fun supportedSmkSynth(image: FirmwarePackage) = SmkSynth.find(image.identity.toString(), image.sha256) != null

    fun block(
        current: FirmwareIdentity?, entry: CatalogEntry, chip: FlashChip,
        serial: String?, forceUnknown: Boolean = false, recovery: Boolean = false,
    ): AppText? = block(current, FirmwareIdentity.fromProduct(entry.product), entry.sha256, serial, recovery)
        ?: msg("chip_not_supported").takeIf {
            if (recovery) chip == FlashChip.UNKNOWN || forceUnknown || !chip.allows(entry)
            else current?.instrumentModel == InstrumentModel.FM1 && !chip.allows(entry, forceUnknown)
        }

    internal fun block(current: FirmwareIdentity?, target: FirmwareIdentity?, hash: String, serial: String?, recovery: Boolean = false): AppText? {
        if (recovery && current != null) {
            if (RecoveryAssistant.tagged(current)) return msg("ra_tag").takeUnless {
                RecoveryAssistant.matchesTag(current, target, hash)
            }
            if (current.instrumentModel != InstrumentModel.FM1) return msg("ra_model")
        }
        val model = current?.instrumentModel ?: return msg("install_model_unconfirmed")
        if (target?.instrumentModel != model) return msg("install_model_mismatch")
        if (model == InstrumentModel.FM1) {
            if (current.isFm1Open && Fm1Open.targetTag(target, hash) == null) return msg("smart_open_target")
            return null
        }
        if (serial.isNullOrBlank()) return msg("install_continuity_required")
        if (SmkSynth.find(target.toString(), hash) != null) {
            return msg("install_transition_unsupported").takeUnless { current.version == "016" }
        }
        val release = SmkRelease.find(target.toString(), hash) ?: return msg("install_transition_unsupported")
        val source = if (release.isStock) SmkRelease.entries.single { !it.isStock && it.family == release.family }
            else SmkRelease.entries.single { it.isStock && it.family == release.family }
        return msg("install_transition_unsupported").takeUnless { current.toString() == source.product }
    }
}

fun officialSmkCatalogEntries(): List<CatalogEntry> = SmkRelease.entries.map { it.catalogEntry() }
