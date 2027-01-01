package pl.ekim.fm1_flasher

import kotlin.math.pow
import kotlin.math.roundToInt

/** Values are the firmware's native codes. A label can describe a signed or enumerated code. */
data class SynthControl(
    val id: Int, val section: String, val label: String, val max: Int = 127,
    val min: Int = 0, val shift: Int = 0, val options: Map<Int, String> = emptyMap(),
) {
    fun accepts(value: Int) = if (options.isEmpty()) value in min..max else value in options
    fun display(value: Int): String {
        options[value]?.let { return it }
        return when {
            label == "Wavetable" && value == -1 -> "User"
            max >= 65535 && min == 0 -> "${(value * 1000.0 / max).roundToInt() / 10.0}% · $value"
            label == "Root note" || label == "Key base" ->
                listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")[value % 12] +
                    (value / 12 - 1) + " · " + value
            label == "GAIN" -> if (value < 128) "Direct · $value" else
                listOf("Linear ↓", "Exponential ↓", "Linear ↑", "Bent ↑")[value / 32 - 4] + " · " + value % 32
            label == "Shape" -> when (value) {
                0 -> "Wave · 0"
                64 -> "Saw · 64"
                127 -> "Square · 127"
                else -> value.toString()
            }
            else -> (value + shift).toString()
        }
    }
}

private fun choices(vararg names: String) = names.indices.associateWith { names[it] }
private val superControls = listOf(
    SynthControl(23, "Sample", "Level"),
    SynthControl(21, "Sample", "Drum", options = choices("Off", "On")),
    SynthControl(22, "Sample", "Root note", 108, min = 12),
    SynthControl(36, "Sample", "Pitch", 16383, min = 1),
    SynthControl(24, "Envelope", "Mode", options = choices("GAIN", "ADSR")),
    SynthControl(25, "Envelope", "Attack", 15),
    SynthControl(26, "Envelope", "Decay", 7),
    SynthControl(27, "Envelope", "Sustain level", 7),
    SynthControl(28, "Envelope", "Sustain rate", 31),
    SynthControl(29, "Envelope", "GAIN", 255),
)

// InfeKt 1.32.2. Extensions store shimmer routing separately from the classic destination.
private val routes = listOf(193, 196, 198, 201, 203, 205, 232, 235, 238, 207, 209, 139)
private val defaults = byteArrayOf(0, 0, 100, 64, 0, 0, 0, 57, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5)

/** A private copy of a single patch or sample descriptor. Never includes sample audio. */
class SynthPatch private constructor(val infekt: Boolean, private val data: ByteArray,
                                     internal val shrub: ShrubTone? = null, val jpt8: Boolean = false,
                                     internal val jr106: Jr106Patch? = null,
                                     private val observed: Map<Int, ShrubEdit> = emptyMap(),
                                     private val knownLayout: Boolean = true) {
    val isJpt8Performance get() = jpt8 && byte(0) == Jpt8Bank.PERFORMANCE
    val isJr106 get() = jr106 != null
    val super16 get() = !infekt && shrub == null && !jpt8 && jr106 == null
    val shrubSize get() = shrub?.patch?.size ?: 0
    fun lockedByDrawing(id: Int) = shrub?.hasDrawing(id) == true
    val shrubGroups: List<ShrubGroup> get() = if (knownLayout) shrub?.groups.orEmpty() else emptyList()
    val detectedShrubFields: List<DetectedShrubField> get() = shrub?.let { tone ->
        tone.extra.map { it.describe(tone.patch, if (tone.hasDrawing(it.id)) null else observed[it.id]) }
            .sortedWith(compareBy({ it.choices.isEmpty() }, { it.id }))
    }.orEmpty()
    companion object {
        // The remote buffer stores routing codes inline and wave glide at 264.
        internal fun infektLive(raw: ByteArray): SynthPatch {
            require(raw.size in listOf(256, 264, 265))
            val bytes = raw.copyOf(256) + defaults
            raw.copyInto(bytes, 256, 256, minOf(raw.size, 264))
            if (raw.size == 265) bytes[276] = raw[264]
            routes.forEachIndexed { index, id ->
                val code = raw.u(id)
                if (code in 200..201) {
                    bytes[264 + index] = (code - 199).toByte()
                    bytes[id] = if (id == 139) 3 else 0
                }
            }
            return SynthPatch(true, bytes)
        }

        internal fun jr106Patch(patch: Jr106Patch) = SynthPatch(false, byteArrayOf(), jr106 = patch)

        internal fun shrubPatch(tone: ShrubTone, observed: Map<Int, ShrubEdit> = emptyMap(), knownLayout: Boolean = true) =
            SynthPatch(false, byteArrayOf(tone.category.toByte()) + tone.patch, tone, observed = observed, knownLayout = knownLayout)

        internal fun read(file: UserBank, bank: Int, slot: Int): SynthPatch {
            file.jr106?.let { return jr106Patch(checkNotNull(it.slots[slot])) }
            file.jpt8?.let { return SynthPatch(false, checkNotNull(it.slots[slot]), jpt8 = true) }
            file.shrub?.let { return shrubPatch(checkNotNull(it.slots[slot]).tone, it.observed, it.knownLayout) }
            val image = file.samples
            if (image != null) {
                val start = 32 + slot * 40
                return SynthPatch(false, image.copyOfRange(start, start + 40))
            }
            val patch = file.patches.getValue(bank).getValue(slot)
            val bytes = patch.single.copyOfRange(9, 265) + defaults
            patch.extension?.let { it.copyInto(bytes, 256, 8, it.size - 2) }
            return SynthPatch(true, bytes)
        }

        fun tune(pitch: Int, cents: Int): Int = (pitch * 2.0.pow(cents / 1200.0)).roundToInt()
    }

    override fun equals(other: Any?) = other is SynthPatch && jr106 == other.jr106 && (shrub == null) == (other.shrub == null) && data.contentEquals(other.data)
    override fun hashCode() = jr106?.hashCode() ?: data.contentHashCode()

    private fun byte(index: Int) = data[index].toInt() and 255
    val controls: List<SynthControl> get() = when {
        jr106 != null -> Jr106Patch.controls
        jpt8 -> Jpt8Bank.controls(byte(0) == Jpt8Bank.PERFORMANCE)
        shrub != null -> shrubControls
        !infekt -> superControls
        byte(112) in 2..4 -> reverbControls
        else -> delayControls
    }

    operator fun get(id: Int): Int {
        if (jr106 != null) return jr106.params[id]
        if (jpt8) return if (id < Jpt8Bank.SIZE) byte(id) else Jpt8Bank.switchValue(data, id)
        shrub?.let { return it[id] }
        if (infekt) {
            val index = routes.indexOf(id)
            if (index >= 0 && byte(264 + index) in 1..2) return 199 + byte(264 + index)
            return byte(id)
        }
        return when (id) {
            21 -> (byte(21) shr 1) and 1
            22, 23 -> byte(id)
            24 -> byte(24) shr 7
            25 -> byte(24) and 15
            26 -> (byte(24) shr 4) and 7
            27 -> byte(25) shr 5
            28 -> byte(25) and 31
            29 -> byte(26)
            36 -> byte(36) + byte(37) * 256
            else -> error("Unknown sample parameter")
        }
    }

    /** UI changes are relative to the patch at editor entry. Root changes keep key tuning. */
    fun adjust(changes: Map<Int, Int>, key: Int, code: Int): Map<Int, Int> {
        val next = changes.toMutableMap()
        fun put(id: Int, value: Int) {
            if (value == get(id)) next.remove(id) else next[id] = value
        }
        if (super16 && key == 22) {
            val root = changes[22] ?: get(22)
            val pitch = changes[36] ?: get(36)
            val reference = tune(get(36), (root - get(22)) * 100)
            val adjusted = if (pitch == reference) tune(get(36), (code - get(22)) * 100)
                else tune(pitch, (code - root) * 100)
            if (adjusted !in 1..16383) return changes
            put(36, adjusted)
        }
        if (infekt && key == 112 && (code in 2..4) != ((changes[112] ?: get(112)) in 2..4)) {
            // Depth and room share a byte, with different domains.
            next.remove(117)
        }
        put(key, code)
        return next
    }

    fun edit(changes: Map<Int, Int>): SynthPatch {
        jr106?.let { return jr106Patch(it.edit(changes)) }
        shrub?.let { tone ->
            val groups = changes.filterKeys(ShrubGroup::isGroupKey)
            require(groups.isEmpty() || knownLayout)
            val edited = if (groups.isEmpty()) tone else tone.editGroups(groups)
            val simple = changes - groups.keys
            require(simple.keys.none(edited::hasDrawing))
            return shrubPatch(if (simple.isEmpty()) edited else edited.edit(simple, observed), observed, knownLayout)
        }
        val out = data.copyOf()
        if (jpt8) {
            val specs = controls.associateBy { it.id }
            for ((id, value) in changes) {
                require(specs[id]?.accepts(value) == true)
                if (id < Jpt8Bank.SIZE) out[id] = value.toByte() else Jpt8Bank.switchValue(out, id, value)
            }
            return SynthPatch(false, out, jpt8 = true)
        }
        val specs = if (infekt && (changes[112] ?: byte(112)) in 2..4) reverbControls
            else if (infekt) delayControls else superControls
        fun bits(index: Int, mask: Int, value: Int) {
            out[index] = ((out[index].toInt() and mask.inv()) or (value and mask)).toByte()
        }
        for ((key, value) in changes) {
            require(specs.singleOrNull { it.id == key }?.accepts(value) == true)
            if (infekt) {
                val index = routes.indexOf(key)
                if (index >= 0) out[264 + index] = (if (value >= 200) value - 199 else 0).toByte()
                out[key] = (if (value < 200) value else if (key == 139) 3 else 0).toByte()
            } else when (key) {
                21 -> bits(21, 2, value shl 1)
                22, 23 -> out[key] = value.toByte()
                24 -> bits(24, 128, value shl 7)
                25 -> bits(24, 15, value)
                26 -> bits(24, 112, value shl 4)
                27 -> bits(25, 224, value shl 5)
                28 -> bits(25, 31, value)
                29 -> out[26] = value.toByte()
                36 -> { out[36] = value.toByte(); out[37] = (value shr 8).toByte() }
            }
        }
        return SynthPatch(infekt, out)
    }

    internal fun jpt8Record(rename: String?): ByteArray {
        require(jpt8)
        return data.copyOf().also {
            if (rename != null) {
                it.fill(0, 4, 18)
                rename.encodeToByteArray().copyInto(it, 4)
            }
        }
    }

    internal fun writeSample(out: ByteArray, offset: Int) {
        check(!infekt)
        data.copyInto(out, offset + 21, 21, 27)
        data.copyInto(out, offset + 36, 36, 38)
    }

    internal fun writeSingle(single: ByteArray, previous: ByteArray?): ByteArray? {
        check(infekt)
        data.copyInto(single, 9, 0, 256)
        val ext = data.copyOfRange(256, 277)
        if (previous == null && ext.contentEquals(defaults)) return null
        val size = if (previous?.size == 30 && ext.last() == defaults.last()) 20 else 21
        val frame = byteArrayOf(-16, 125, 73, 88, 1, single[7], single[8], size.toByte()).copyOf(size + 10)
        ext.copyInto(frame, 8, 0, size)
        frame[frame.lastIndex] = -9
        frame[size + 8] = InfektFile.checksum(frame, 4)
        return frame
    }
}
