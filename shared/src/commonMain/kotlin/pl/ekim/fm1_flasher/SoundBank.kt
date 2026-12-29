package pl.ekim.fm1_flasher

/** InfeKt addresses are file bank code * 128 + program. SUPER16 addresses are slot numbers. */
data class SoundVoice(val origin: String, val slot: Int, val name: String, val size: Int, val synth: SynthPatch, val rename: String? = null)
data class SoundBank(val id: String, val name: String, val firmware: FirmwareSounds, val voices: Map<Int, SoundVoice>,
                     val singlePreset: Boolean = false, val missingTables: Set<String> = emptySet()) {
    val jr106 get() = firmware == FirmwareSounds.JR106
    val jpt8 get() = firmware == FirmwareSounds.JPT8
    val shrub get() = firmware == FirmwareSounds.SHRUB
    val infekt get() = firmware == FirmwareSounds.INFEKT
    val filename get() = name.map { if (it in "/\\:*?\"<>|") '_' else it }.joinToString("").take(60) +
        when {
            infekt -> ".syx"
            jr106 -> ".json"
            jpt8 -> if (singlePreset) ".jpt8" else ".json"
            singlePreset -> ".shrub"
            shrub -> ".shrubbank"
            else -> ".s16bank"
        }
    val nameLimit get() = when { jr106 -> 12; jpt8 -> 14; infekt -> 10; shrub -> 16; else -> 19 }
    val addresses: IntRange get() {
        if (jr106) return if (singlePreset) 0..0 else 0 until Jr106Bank.COUNT
        if (jpt8) return if (singlePreset) 0..0 else 0 until Jpt8Bank.COUNT
        if (shrub) return if (singlePreset) 0..0 else 0..127
        if (!infekt) return 0..199
        val code = voices.keys.first() / 128
        return if (code in 3..8) 384..1151 else code * 128 until (code + 1) * 128
    }

    fun position(index: Int): String {
        if (jr106) return if (singlePreset) "Jr-106" else jr106Position(index)
        if (!infekt) return (index + 1).toString().padStart(3, '0')
        val code = index / 128
        val prefix = if (code in 3..8) ('A' + (code - 3)).toString() else ""
        return prefix + (index % 128 + 1).toString().padStart(3, '0')
    }

    companion object {
        fun jr106Position(index: Int) = "U${index / 8 + 1}${index % 8 + 1}"

        fun describe(id: String, name: String, file: UserBank): SoundBank {
            val voices = mutableMapOf<Int, SoundVoice>()
            file.names.forEach { (bank, slots) ->
                slots.forEach { (slot, label) ->
                    val index = bank * 128 + slot
                    val size = file.shrub?.slots?.get(slot)?.let { it.raw.size - it.tone.patch.size }
                        ?: file.samples?.let { Protocol.uint(it, 32 + slot * 40 + 32, 2).toInt() } ?: 0
                    voices[index] = SoundVoice(id, index, label, size, SynthPatch.read(file, bank, slot))
                }
            }
            return SoundBank(id, name, file.firmware, voices, file.singlePreset, file.shrub?.missingTables().orEmpty())
        }

        fun importBytes(bytes: ByteArray, expected: FirmwareSounds): ByteArray {
            if (expected == FirmwareSounds.JPT8 && bytes.size >= 4 && bytes.decodeToString(0, 4) == "S8P ") {
                return Jpt8S8p.convert(bytes)
            }
            val file = UserBank.parse(bytes)
            require(file.firmware == expected)
            if (file.jr106 != null) return file.jr106.encode()
            return if (expected == FirmwareSounds.INFEKT && bytes.decodeToString(0, 4) == "MThd")
                InfektFile.midiDumps(bytes) else bytes
        }
    }
}

enum class SoundEditKind { COPY, SWAP, CLEAR, RENAME, SYNTH, INIT }
data class SoundEdit(val kind: SoundEditKind, val to: Int, val from: Int = 0, val value: String = "",
                     val parameters: Map<Int, Int> = emptyMap())

/** Resolve edits against the draft, preserving references to the original instruments and BRR blocks. */
class SoundDraft(val base: SoundBank, library: List<SoundBank>, edits: List<SoundEdit>) {
    val voices: Map<Int, SoundVoice>
    val bytes: Int
    val limit get() = when {
        base.jpt8 -> base.addresses.count() * Jpt8Bank.SIZE
        base.shrub -> 18 * 4080
        else -> UserBank.MAX_BYTES
    }
    val valid get() = (voices.isNotEmpty() || (base.shrub || base.firmware.smkEditor) && !base.singlePreset) && bytes <= limit &&
        (!base.shrub || voices.values.all { it.size + it.synth.shrubSize <= 1536 })

    init {
        require(edits.size <= 256)
        val current = base.voices.toMutableMap()
        val sources = library.associateBy { it.id }
        for ((kind, to, from, value, parameters) in edits) {
            require(to in base.addresses)
            if (base.singlePreset) require(kind == SoundEditKind.SYNTH || kind == SoundEditKind.RENAME)
            when (kind) {
                SoundEditKind.INIT -> {
                    require((base.shrub || base.jr106) && to !in current)
                    current[to] = if (base.jr106) SoundVoice(base.id, -1, "INIT", 0, SynthPatch.jr106Patch(Jr106Patch.initial))
                        else SoundVoice(base.id, -1, "INIT", 20, SynthPatch.shrubPatch(ShrubTone(0, byteArrayOf())))
                }
                SoundEditKind.COPY -> {
                    val source = sources.getValue(value)
                    require(source.firmware == base.firmware)
                    current[to] = (if (value == base.id) current else source.voices).getValue(from)
                }
                SoundEditKind.SWAP -> {
                    require(from in base.addresses)
                    val moved = current.getValue(from)
                    val previous = current.put(to, moved)
                    if (previous == null) current.remove(from) else current[from] = previous
                }
                SoundEditKind.CLEAR -> current.remove(to)
                SoundEditKind.SYNTH -> {
                    val voice = current.getValue(to)
                    current[to] = voice.copy(synth = voice.synth.edit(parameters))
                }
                SoundEditKind.RENAME -> {
                    require(value.isNotBlank() && value.length <= base.nameLimit && value.all { it.code in 32..126 })
                    val name = if (base.infekt || base.firmware.smkEditor) value else value.uppercase()
                    current[to] = current.getValue(to).copy(name = name, rename = name)
                }
            }
        }
        voices = current
        bytes = when {
            base.jpt8 -> current.size * Jpt8Bank.SIZE
            base.infekt || base.jr106 -> 0
            base.shrub -> current.values.sumOf { 32 + ((it.size + it.synth.shrubSize + 15) and -16) }
            else -> 8032 + current.values.sumOf { it.size }
        }
    }

    fun encode(name: String, load: (String) -> UserBank): ByteArray {
        require(valid)
        fun source(id: String) = load(id).also { require(it.firmware == base.firmware) }
        if (base.jr106) {
            return Jr106Bank(base.addresses.map { slot ->
                voices[slot]?.let { checkNotNull(it.synth.jr106).copy(name = it.name) }
            }).encode()
        }
        if (base.jpt8) {
            val original = checkNotNull(source(base.id).jpt8)
            val records = base.addresses.map { slot -> voices[slot]?.let { it.synth.jpt8Record(it.rename) } }
            return Jpt8Bank(records, original.version).encode()
        }
        if (base.shrub) return checkNotNull(source(base.id).shrub).edited(name, this) { checkNotNull(source(it).shrub) }
        // Load one source file at a time even for a compilation of many banks.
        val groups = voices.entries.groupBy { it.value.origin }
        if (base.infekt) {
            val blocks = mutableMapOf<Int, ByteArray>()
            for ((id, group) in groups) {
                val file = source(id)
                for ((to, voice) in group) {
                    val patch = file.patches.getValue(voice.slot / 128).getValue(voice.slot % 128)
                    val single = patch.single.copyOf()
                    single[7] = (to / 128).toByte()
                    single[8] = (to % 128).toByte()
                    val extra = voice.synth.writeSingle(single, patch.extension)
                    voice.rename?.padEnd(10)?.encodeToByteArray()?.copyInto(single, 249)
                    single[265] = InfektFile.checksum(single, 5)
                    blocks[to] = if (extra == null) single else single + extra
                }
            }
            val result = ByteArray(blocks.values.sumOf { it.size })
            var cursor = 0
            for (to in blocks.keys.sorted()) {
                val block = blocks.getValue(to)
                block.copyInto(result, cursor)
                cursor += block.size
            }
            UserBank.parse(result)
            return result
        }
        val output = ByteArray(bytes)
        val template = checkNotNull(source(base.id).samples)
        template.copyInto(output, 0, 0, 32)
        Protocol.little(bytes.toLong(), 4).copyInto(output, 8)
        val title = name.filter { it.code in 32..126 }.take(8).uppercase()
        if (title.isNotBlank()) {
            output.fill(0, 16, 24)
            title.encodeToByteArray().copyInto(output, 16)
        }
        var used = 8032
        for (slot in 0..199) {
            val entry = 32 + 40 * slot
            if (slot !in voices && slot !in base.voices) {
                template.copyInto(output, entry, entry, entry + 40)
                continue
            }
            output[entry + 20] = template[entry + 20] // Category belongs to the destination.
            output[entry + 21] = (template[entry + 21].toInt() and 2).toByte()
            output[entry + 22] = 60
            output[entry + 23] = 100
            output[entry + 37] = 16
            val voice = voices[slot] ?: continue
            Protocol.little(used.toLong(), 4).copyInto(output, entry + 28)
            used += voice.size
        }
        for ((id, group) in groups) {
            val data = checkNotNull(source(id).samples)
            for ((to, voice) in group) {
                val entry = 32 + to * 40
                val original = 32 + voice.slot * 40
                val offset = Protocol.uint(data, original + 28, 4).toInt()
                val dest = Protocol.uint(output, entry + 28, 4).toInt()
                require(Protocol.uint(data, original + 32, 2).toInt() == voice.size)
                data.copyInto(output, entry, original, original + 20)
                data.copyInto(output, entry + 21, original + 21, original + 28)
                data.copyInto(output, entry + 32, original + 32, original + 40)
                data.copyInto(output, dest, offset, offset + voice.size)
                voice.synth.writeSample(output, entry)
                voice.rename?.let {
                    output.fill(0, entry, entry + 20)
                    it.encodeToByteArray().copyInto(output, entry)
                }
            }
        }
        Protocol.little(StoredArchive.crc(output.copyOfRange(32, used)).toLong(), 4).copyInto(output, 12)
        Protocol.little(StoredArchive.crc(output.copyOf(28)).toLong(), 4).copyInto(output, 28)
        UserBank.parse(output)
        return output
    }
}
