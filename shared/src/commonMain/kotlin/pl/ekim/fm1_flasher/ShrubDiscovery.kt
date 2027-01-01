package pl.ekim.fm1_flasher

/** Extra preset records have a byte width but no type, default or allowed range on the wire. */
data class DetectedShrubField(
    val id: Int, val label: String, val raw: String, val value: Int?, val choices: Map<Int, String>,
    val range: ShrubRange? = null,
)

/** The patch and MIDI queue keep unsigned raw codes, even for signed matrix curves. */
class ShrubRange internal constructor(
    val min: Int, val max: Int, internal val initial: Int = 0, val options: Map<Int, String> = emptyMap(),
) {
    internal val width get() = if (max > 255) 2 else 1
    fun position(code: Int) = if (min < 0) code.toByte().toInt() else code
    fun code(position: Int): Int {
        require(position in min..max && (options.isEmpty() || position in options))
        return if (min < 0) position and 255 else position
    }
    internal fun accepts(code: Int) = code in 0..(if (width == 1) 255 else 65535) &&
        position(code) in min..max && (options.isEmpty() || code in options)
}

// Wire ranges and sparse defaults checked against the 2.75 and 2.93 editors.
// AUX uses the same source IDs as the main matrix, including the gaps at 22 and 23.
private fun shrubRange(id: Int): ShrubRange? = when (id) {
    in 252..271 -> ShrubRange(0, 65535, if ((id - 252) % 5 == 1) 65535 else 0)
    308, 310 -> ShrubRange(0, 65535, 16462)
    in 234..241, in 296..303, 309, 311, 501, 502 -> ShrubRange(0, 1)
    in 346..409 -> when ((id - 346) % 4) {
        0 -> ShrubRange(0, 27, options = shrubFields.getValue(65).spec.options)
        1 -> ShrubRange(0, 1)
        else -> ShrubRange(-127, 127)
    }
    else -> null
}

internal class ShrubEdit(val width: Int, val choices: Map<Int, String>, val range: ShrubRange?) {
    fun accepts(code: Int) = range?.accepts(code) ?: (code in choices)
}

// Editing a four-point shape can erase the corresponding custom drawing on the instrument.
internal fun ShrubTone.hasDrawing(id: Int): Boolean {
    val shape = when (id) {
        58 -> 330
        63 -> 331
        245 -> 332
        250 -> 333
        in 252..271 -> 330 + (id - 252) / 5
        else -> return false
    }
    return extra.any { it.id == shape }
}

internal data class ShrubValue(val id: Int, val offset: Int, val width: Int) {
    val candidate get() = width in 1..2 && !ShrubGroup.isRecord(id)

    fun code(data: ByteArray) = if (width in 1..2) Protocol.uint(data, offset, width).toInt() else null

    fun describe(data: ByteArray, edit: ShrubEdit?): DetectedShrubField {
        val raw = (offset until offset + minOf(12, width)).joinToString(" ") {
            data.u(it).toString(16).uppercase().padStart(2, '0')
        } + if (width > 12) " …" else ""
        return DetectedShrubField(id, fieldLabel(id), "$raw · $width B", code(data), edit?.choices.orEmpty(), edit?.range)
    }
}

// Labels for known record IDs only. Other IDs stay visible without guessing their meaning.
private fun fieldLabel(id: Int): String {
    val name = when (id) {
        149 -> "OSC A Harmonics"
        157 -> "OSC B Harmonics"
        in 186..190 -> "FX Slot ${id - 185}"
        in 417..418 -> "FX Slot ${id - 411}"
        in 234..241 -> "M${id - 233} Bipolar"
        in 296..303 -> "M${id - 287} Bipolar"
        in 252..271 -> {
            val part = listOf("Start", "Peak", "End", "Point X", "Point Y")[(id - 252) % 5]
            "LFO ${1 + (id - 252) / 5} $part"
        }
        in 308..311 -> "Chaos ${1 + (id - 308) / 2} " + if (id % 2 == 0) "Rate" else "Sync"
        in 330..333 -> "LFO ${id - 329} Drawn"
        in 346..409 -> {
            val part = listOf("Aux", "Aux Mode", "Curve", "Aux Curve")[(id - 346) % 4]
            "M${1 + (id - 346) / 4} $part"
        }
        501 -> "OSC A Snap"
        502 -> "OSC B Snap"
        else -> return "ID $id"
    }
    return "$name · ID $id"
}

/** Only offer observed alternatives for unknown IDs. Ambiguous records stay read-only. */
internal fun observedShrubValues(slots: List<ShrubRecord?>, live: ShrubTone? = null, knownLayout: Boolean = true): Map<Int, ShrubEdit> {
    val widths = mutableMapOf<Int, Int>()
    val choices = mutableMapOf<Int, MutableMap<Int, String>>()
    val blocked = mutableSetOf<Int>()
    fun observe(tone: ShrubTone, source: String) {
        val seen = mutableSetOf<Int>()
        for (field in tone.extra) {
            val id = field.id
            if (id in blocked) continue
            val code = field.code(tone.patch)
            if (!field.candidate || code == null || !seen.add(id) || widths.getOrPut(id) { field.width } != field.width) {
                blocked += id
                choices.remove(id)
                continue
            }
            choices.getOrPut(id) { mutableMapOf() }.getOrPut(code) {
                val hex = code.toString(16).uppercase().padStart(field.width * 2, '0')
                "0x$hex · $source"
            }
        }
    }
    for ((slot, record) in slots.withIndex()) if (record != null) {
        observe(record.tone, "${(slot + 1).toString().padStart(3, '0')} ${record.name}")
    }
    // Include the actual starting code for Revert, even for an unsaved sound.
    if (live != null) observe(live, "Live")
    return buildMap {
        for ((id, values) in choices) {
            val width = widths.getValue(id)
            val range = if (knownLayout) shrubRange(id) else null
            if (range == null && values.size < 2) continue
            if (range != null && (width != range.width || !values.keys.all(range::accepts))) continue
            put(id, ShrubEdit(width, values, range))
        }
    }
}
