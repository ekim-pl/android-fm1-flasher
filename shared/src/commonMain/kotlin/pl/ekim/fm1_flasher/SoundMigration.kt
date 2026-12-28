package pl.ekim.fm1_flasher

/** Absolute file addresses. A null destination is an explicit skip, never a clear. */
data class SoundMapping(val from: Int, val to: Int?, val occupied: Boolean, val duplicate: Int?)

/** The Android copy IDs are SHA-256 digests of the complete stored files, including their labels. */
data class SoundMigration(
    val sourceId: String, val targetId: String, val sourceBank: Int, val targetBank: Int,
    val rows: List<SoundMapping>, val codec: String = CODEC,
) {
    val conflicts get() = rows.count { it.occupied }
    val moved get() = rows.count { it.to != null && !it.occupied }
    val ready get() = conflicts == 0 && moved > 0

    fun available(target: SoundBank): List<Int> {
        require(target.id == targetId)
        val used = rows.mapNotNull { it.to }.toSet()
        return slots(targetBank).filter { it !in target.voices && it !in used }
    }

    /** Reserve free slots in order. Leave excess conflicts unresolved until the user decides. */
    fun resolveOccupied(target: SoundBank, skip: Boolean): Map<Int, Int?> {
        val free = available(target).iterator()
        return buildMap {
            for (row in rows) if (row.occupied) {
                if (skip) put(row.from, null)
                else if (free.hasNext()) put(row.from, free.next())
            }
        }
    }

    /** Rebuild from the two validated snapshots, never from mutable UI voice references. */
    fun encode(source: UserBank, target: UserBank): ByteArray {
        require(codec == CODEC && ready)
        val from = SoundBank.describe(sourceId, "", source)
        val base = SoundBank.describe(targetId, "", target)
        require(this == plan(from, base, sourceBank, targetBank, rows.map { it.from }.toSet(),
            rows.associate { it.from to it.to }))
        val edits = rows.mapNotNull { row ->
            row.to?.let { SoundEdit(SoundEditKind.COPY, it, row.from, sourceId) }
        }
        return SoundDraft(base, listOf(from, base), edits).encode("") { if (it == sourceId) source else target }
    }

    /** Compare every parameter and extension byte after parsing has checked frame addresses and checksums. */
    fun verify(source: UserBank, target: UserBank, result: UserBank) {
        require(codec == CODEC && ready && listOf(source, target, result).all { it.firmware == FirmwareSounds.INFEKT })
        fun programs(file: UserBank) = buildMap {
            for ((bank, slots) in file.patches) for ((slot, patch) in slots) put(bank * 128 + slot, patch)
        }
        val original = programs(source)
        val expected = programs(target).toMutableMap()
        for (row in rows) {
            val to = row.to ?: continue
            check(to !in expected)
            expected[to] = original.getValue(row.from)
        }
        val saved = programs(result)
        check(saved.keys == expected.keys)
        for ((at, patch) in expected) {
            val actual = saved.getValue(at)
            // Device, bank, slot and checksums are transport fields. The extension length is significant.
            check(patch.single.copyOfRange(9, 265).contentEquals(actual.single.copyOfRange(9, 265)))
            fun extension(p: InfektPatch) = p.extension?.let { it.copyOfRange(7, it.size - 2) }
            check(extension(patch).contentEquals(extension(actual)))
        }
    }

    companion object {
        const val CODEC = "InfeKt 1.32.2 · SYX v1"
        fun slots(bank: Int): IntRange {
            require(bank in 3..8)
            return bank * 128 until (bank + 1) * 128
        }

        fun supports(bank: SoundBank) = bank.infekt && bank.voices.isNotEmpty() &&
            bank.voices.keys.all { it in 384..1151 }

        fun plan(source: SoundBank, target: SoundBank, fromBank: Int, toBank: Int,
                 selected: Set<Int>, overrides: Map<Int, Int?> = emptyMap()): SoundMigration {
            require(source.id != target.id && supports(source) && supports(target))
            val from = slots(fromBank)
            val to = slots(toBank)
            require(selected.all { it in from && it in source.voices } && selected.containsAll(overrides.keys))
            val reserved = mutableSetOf<Int>()
            val seen = mutableMapOf<SynthPatch, Int>()
            for (at in to) target.voices[at]?.let { seen.getOrPut(it.synth) { at } }
            val rows = selected.sorted().map { at ->
                val dest = if (at in overrides) overrides[at] else to.first + at % 128
                require(dest == null || dest in to && reserved.add(dest))
                val synth = source.voices.getValue(at).synth
                val duplicate = seen[synth]
                val occupied = dest != null && dest in target.voices
                if (dest != null && !occupied && duplicate == null) seen[synth] = dest
                SoundMapping(at, dest, occupied, duplicate)
            }
            return SoundMigration(source.id, target.id, fromBank, toBank, rows)
        }
    }
}
