package pl.ekim.fm1_flasher

/** Evidence order and shared JEDEC handling from boards.rs (see third_party/m-flasher-NOTICE.md). */
enum class RomBoard(val tag: String, val models: Set<String>) {
    FM1("fm1", setOf("FM-1", "MiniFM")),
    SMK37("smk37", setOf("SMK-37 Pro", "SMK-37 Elite"));

    fun factory(image: ByteArray): List<IntRange> = buildList {
        if (this@RomBoard == SMK37 || calibrated(image)) add(0xC1000 until 0xC2000)
        add(FlashLayout.FACTORY until FlashLayout.SIZE)
    }

    companion object {
        private fun ByteArray.marker(at: Int, text: String) =
            text.indices.all { getOrNull(at + it)?.toInt() == text[it].code }

        fun calibrated(image: ByteArray) = image.marker(0xC1224, "trimdat\u0000") || image.marker(0xFF000, "TRIMCOPY")

        fun detect(image: ByteArray, key: Int, jedec: Long? = null): BoardReport {
            val evidence = mutableListOf<String>()
            val strong = mutableSetOf<RomBoard>()
            val weak = mutableListOf<RomBoard>()
            val tag = runCatching { FlashLayout.bootIdentity(FlashLayout.storedBoot(image))?.first }.getOrNull()
            entries.find { it.tag == tag }?.let { strong += it; evidence += "AC79BLID $tag" }
            if (image.marker(0xC1224, "trimdat\u0000")) { strong += SMK37; evidence += "SMK-37 trimdat" }
            if (image.marker(0xFF000, "TRIMCOPY")) { strong += SMK37; evidence += "SMK-37 TRIMCOPY" }
            val table = runCatching { FlashLayout.appTable(image, key) }.getOrDefault(emptyList())
            val regions = table.filter { it.attr == 0x12 || it.attr == 0x92 }.associate { it.name to it.address }
            when {
                regions["USRTRIM"] == 0xC1000 -> { weak += SMK37; evidence += "SMK-37 USRTRIM" }
                (regions["VM"] == 0x93000 || regions["BTIF"] == 0xE9000) && regions["USR"] == 0xEA000 ||
                    regions["VM"] == 0xBA000 && regions["SEQ64"] == 0xDA000 && regions["BTIF"] == 0xEC000 ->
                    { weak += FM1; evidence += "FM-1 VM/BTIF" }
            }
            val chip = when (jedec) { 0x856014L -> FM1; 0xEB6014L -> SMK37; else -> null }
            if (chip != null) weak += chip
            val shared = jedec == 0xB36014L
            if (jedec != null) evidence += "JEDEC ${FlashLayout.hex(jedec)} " +
                if (shared) "FM-1 / SMK-37" else chip?.tag.orEmpty()
            val board = if (strong.isEmpty()) weak.distinct().singleOrNull() else strong.singleOrNull()
            val certain = when {
                board == null -> false
                strong.isNotEmpty() -> chip == null || chip == board
                else -> weak.size >= 2 || shared && board == FM1
            }
            val text = table.find { it.name == "app.bin" && it.attr == 0x82 }?.let {
                runCatching { FlashLayout.appRead(image, it.address, it.length, key).decodeToString() }.getOrNull()
            }.orEmpty()
            val model = Regex("(FM-1|MiniFM|SMK-37 Pro|SMK-37 Elite|SMK-37[+]VA)_([0-9]{3,16})(?![0-9])")
                .findAll(text).maxByOrNull { it.groupValues[2] }
            val label = Regex("SLOOP [0-9]+[.][0-9.]+").find(text)?.value ?: model?.value
            return BoardReport(board, certain, evidence, model?.groupValues?.get(1), label)
        }
    }
}

data class BoardReport(val board: RomBoard?, val certain: Boolean, val evidence: List<String>,
                       val model: String?, val firmware: String?) {
    fun resolve(manual: RomBoard?): RomBoard {
        require(!certain || manual == null || board == manual) { "ROM • board conflicts with hardware" }
        return requireNotNull(manual ?: board?.takeIf { certain }) { "ROM • select board • ${evidence.joinToString()}" }
    }
}
