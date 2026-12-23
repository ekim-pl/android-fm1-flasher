package pl.ekim.fm1_flasher

/** M-Flasher 0.13 firmware.rs. Screen strings can label a backup but never establish a board. */
internal object InstalledFirmware {
    private val code = Regex("""(?:FM-1|MiniFM|SMK-37|MKE-P37)(?:[ +][a-zA-Z0-9 ._+-]*)?_[0-9]+""")
    private val packed = Regex("""(?:FM-1|MiniFM|SMK-37 Pro|SMK-37 Elite)_[0-9]{3,}""")
    private val otaRelease = Regex("""_[0-9]+""")
    private val title = Regex("""[a-zA-Z0-9][a-zA-Z0-9 ._+-]{1,31}""")
    private const val VERSION = """[vV]?[0-9]{1,5}(?:[.][0-9]{1,5}){1,3}"""
    private val banner = Regex("""(.+) (DEV|$VERSION(?: [a-zA-Z0-9_]{1,16})?)""")
    private val forkVersion = Regex("""($VERSION) [(](.+)[)]""")
    private val units = setOf("MS", "S", "HZ", "KHZ", "DB")
    private val generic = setOf("USB", "MIDI", "BLE", "LUA", "REV", "CYM", "CYMBAL", "RIDE", "SPLASH", "CRASH")
    private val stock = mapOf("FM-1_009" to 0x94000, "FM-1_014" to 0x94000, "FM-1_015" to 0x93000,
        "FM-1_016" to 0xba000, "MiniFM_016" to 0xba000, "SMK-37 Pro_016" to 0x9d000, "SMK-37 Elite_016" to 0x9d000)

    private fun valid(name: String) = title.matches(name) && !name.endsWith(' ')
    private fun plausible(name: String) = valid(name) && name.any { it.isLetter() } && name.uppercase() !in generic
    private fun product(word: String) = word.takeIf { code.matches(it) && valid(it.substringBeforeLast('_')) }
    private val rank = compareBy<String>({ !it.endsWith("_000") }, { it.substringAfterLast('_').length },
        { it.substringAfterLast('_') }, { it.substringBeforeLast('_') })

    fun identify(text: String, vm: Int?): Pair<String?, List<String>> {
        val words = mutableSetOf<String>()
        val known = mutableSetOf<String>()
        var start = 0
        fun scan(end: Int) {
            if (end - start < 8) return
            val run = text.substring(start, end)
            // Exclude OTA targets, including titles containing spaces.
            for ((index, part) in run.splitToSequence("ota-").withIndex()) {
                val offset = if (index == 0) 0 else otaRelease.find(part)?.range?.last?.plus(1) ?: continue
                packed.findAll(part, offset).filter { it.value.length <= 96 }.forEach { known += it.value }
            }
        }
        for (i in text.indices) if (text[i] !in ' '..'~') {
            if (text[i] == '\u0000' && i - start in 2..96) words += text.substring(start, i)
            scan(i)
            start = i + 1
        }
        scan(text.length)
        val standalone = words.mapNotNull(::product)
        val ids = standalone.ifEmpty {
            words.filterNot { "ota-" in it }.mapNotNull { product(it.substringAfter(' ', "")) }
        }
        val primary = ids.maxWithOrNull(rank)
        val best = primary?.takeUnless { it.endsWith("_000") } ?: known.maxWithOrNull(rank) ?: primary
        val factory = standalone.size == 1 && known.size == 1 && vm != null && stock[primary] == vm
        if (known.any { !it.endsWith("_000") }) known.removeAll { it.endsWith("_000") }
        val models = known.map { it.substringBeforeLast('_') }.distinct().sorted()
        val banners = words.mapNotNull { word ->
            val match = banner.matchEntire(word) ?: return@mapNotNull null
            val (name, version) = match.destructured
            if (version.substringAfterLast(' ').uppercase() in units) null else name to version
        }
        val titles = banners.flatMap { (name, _) -> listOf(name, name.substringAfter(' ')) }.toSet()
        fun candidates(suffix: String, test: (String) -> Boolean) = words.filter { it.endsWith(suffix) }
            .map { it.removeSuffix(suffix) }.filter { valid(it) && test(it) }.toSet()
        val strong = candidates(" SAFE MODE") { "STARTING $it..." in words }.ifEmpty {
            candidates(" USB RESCUE") { it in titles || "$it CRASH" in words }
        }
        val names = strong.ifEmpty {
            candidates(" CRASH") { it in words && plausible(it) && it.substringAfterLast(' ').toIntOrNull() == null }
        }.ifEmpty {
            val suffix = best?.substringBeforeLast('_')?.substringAfter(' ', "")
            banners.map { it.first }.filter { plausible(it) && (it in words || it == suffix) }.toSet()
        }
        val name = names.singleOrNull()
        val display = when {
            name != null && (strong.isNotEmpty() || !factory) -> label(name, words, banners)
            factory && names.isEmpty() && "ota-" !in text -> primary!!.replace('_', ' ') + " (stock)"
            else -> best
        }
        return display to models
    }

    private fun label(name: String, words: Set<String>, banners: List<Pair<String, String>>): String {
        val rescue = "$name USB RESCUE" in words
        val versions = banners.filter { (n, _) -> n == name || rescue && n.substringAfter(' ') == name }
            .map { it.second }.toMutableSet()
        if (rescue && "$name CRASH" in words) {
            val parents = words.map { it.substringAfter(' ', "") }.toSet()
            for (word in words) {
                val (v, base) = forkVersion.matchEntire(word)?.destructured ?: continue
                if (base in parents && banner.matches(base)) versions += v
            }
        }
        if (versions.size > 1) {
            versions.remove("DEV")
            versions.filter { ' ' in it }.forEach { versions.remove(it.substringBefore(' ')) }
        }
        return versions.singleOrNull()?.let { "$name $it" } ?: name
    }
}
