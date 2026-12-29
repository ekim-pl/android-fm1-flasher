package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

/** Jr-106 v0.7. Parameter ids and bounds follow core.h, params.c and eng_juno.c. */
internal data class Jr106Patch(
    val name: String, val params: List<Int>, val pattern: List<Int> = List(32) { 0 }, val category: Int = 8,
) {
    init {
        require(name.length in 1..12 && name.all { it.code in 32..126 })
        require(params.size == COUNT && params.indices.all { params[it] in bounds(it) })
        require(category in 1..8 && pattern.size == 32)
        for (i in pattern.indices step 2) {
            val note = pattern[i]
            val flags = pattern[i + 1]
            require(if (note == 0) flags == 0 || flags == 4 else note in 1..127 && (flags and 27) == flags)
        }
    }

    fun edit(changes: Map<Int, Int>): Jr106Patch {
        val edited = params.toMutableList()
        for ((key, value) in changes) {
            require(controls.single { it.id == key }.accepts(value))
            edited[key] = value
        }
        return copy(params = edited)
    }

    companion object {
        const val ENGINE = 13
        const val E0 = 103
        const val COUNT = E0 + 8
        private fun bounds(id: Int) = when (id) {
            in 5..8, in 13..15, 39, 51, 54, 57, 60 -> -64..63
            10, 27, 82 -> 0..4
            17 -> 0..14
            18, 30, 81 -> 0..9
            19 -> 1..4
            20, 32 -> 1..127
            21, 31 -> 0..100
            23, 24, 40, 41, 43, 92, 93, 94, 102 -> 0..1
            25 -> 0..11
            26 -> 0..15
            28 -> -24..24
            29 -> 1..64
            37, 103, 109 -> 0..3
            42, 45, 101 -> 0..2
            46 -> 1..16
            47 -> 0..5
            49, 52, 55, 58, 91 -> 0..10
            50, 53, 56, 59 -> 0..22
            96 -> 0..8
            else -> 0..127
        }

        val initial = Jr106Patch("INIT", MutableList(COUNT) { 0 }.apply {
            this[0] = 104
            this[2] = 70
            this[3] = 100
            this[4] = 30
            this[9] = 60
            this[10] = 1
            this[18] = 2
            this[19] = 1
            this[20] = 64
            this[22] = 127
            this[29] = 16
            this[30] = 2
            this[32] = 64
            this[46] = 1
            this[47] = 1
            this[48] = 127
            this[94] = 1
            this[97] = 64
            this[98] = 96
            this[99] = 96
            this[100] = 127
            this[107] = 80
            this[109] = 1
            this[110] = 64
        })

        val controls = buildList {
            fun control(id: Int, section: String, label: String, vararg names: String) {
                val range = bounds(id)
                add(SynthControl(id, section, label, range.last, range.first,
                    options = names.indices.associateWith { names[it] }))
            }
            control(8, "DCO", "Model", "Juno-106", "Juno-60")
            control(103, "DCO", "Wave", "Saw", "Pulse", "Saw + Pulse", "Off")
            control(28, "DCO", "Transpose")
            control(104, "DCO", "PWM")
            control(105, "DCO", "Sub")
            control(106, "DCO", "Noise")
            control(38, "DCO", "Portamento")
            control(107, "VCF", "Cutoff")
            control(108, "VCF", "Resonance")
            control(109, "VCF", "HPF")
            control(110, "VCF", "Keyboard")
            control(5, "VCF", "Envelope")
            control(101, "VCA", "Mode", "ENV", "Gate")
            control(0, "VCA", "Level")
            listOf("Attack", "Decay", "Sustain", "Release").forEachIndexed { i, label -> control(i + 1, "ADSR", label) }
            control(9, "LFO", "Rate")
            control(12, "LFO", "Delay")
            control(13, "LFO", "DCO")
            control(14, "LFO", "VCF")
            control(15, "LFO", "PWM")
            control(92, "LFO", "Trigger", "Note", "Free")
            control(34, "FX", "Chorus", "Off", "I", "II", "I+II")
            control(33, "FX", "Drive")
            control(35, "FX", "Delay")
            control(36, "FX", "Reverb")
            control(96, "FX", "Insert", "Off", "Soft", "Hard", "Fold", "Fuzz", "Crush", "Phaser", "Flanger", "Chorus")
            control(100, "FX", "Mix")
        }
    }
}

/** Felucca editor library v1, limited to JUNO patches and the 32 U slots. */
internal class Jr106Bank(val slots: List<Jr106Patch?>) {
    val single get() = slots.size == 1
    val names = slots.mapIndexedNotNull { slot, patch -> patch?.let { slot to it.name } }.toMap()

    init { require(slots.size == COUNT || single && slots.first() != null) }

    fun encode() = buildJsonObject {
        put("format", FORMAT)
        put("version", 1)
        put("kind", if (single) "patch" else "bank")
        put("firmware", "Jr-106 v0.7")
        put("pCount", Jr106Patch.COUNT)
        put("pE0", Jr106Patch.E0)
        putJsonArray("paramLabels") { keys.forEach { add(it) } }
        putJsonArray("engines") {
            "ANALOG - PHASE LOFI SAMPLE VOICE TRIO WHEEL GRAIN PHYS DRUM NOISE FM6 JUNO".split(' ').forEach { add(it) }
        }
        putJsonArray("patches") {
            slots.forEachIndexed { slot, patch ->
                if (patch != null) addJsonObject {
                    if (!single) put("slot", slot)
                    put("name", patch.name)
                    put("engine", Jr106Patch.ENGINE)
                    put("engineName", "JUNO")
                    put("category", patch.category)
                    putJsonArray("params") { patch.params.forEach { add(it) } }
                    putJsonArray("pattern") {
                        patch.pattern.chunked(2).forEach { (note, flags) -> addJsonArray { add(note); add(flags) } }
                    }
                }
            }
        }
    }.toString().encodeToByteArray()

    companion object {
        const val FORMAT = "felucca-library"
        const val COUNT = 32
        private val keys = buildList {
            addAll("LVL ATK DEC SUS REL FLT PIT SHP FX RATE WAVE PHS FADE PIT FLT SHP AMP MODE RATE OCT GATE SWG PROB HOLD ORD".split(' '))
            addAll("ROOT SCL QNT TRN LEN DIV SWG GATE DST CHO DLY REV VCE GLD PAN MUTE GLMOD PRIO ALLOC DTUNE SLCR PAT RATE DEPTH".split(' '))
            repeat(4) { addAll(listOf("SRC${it + 1}", "DST${it + 1}", "AMT${it + 1}")) }
            repeat(4) { addAll(listOf("ATK", "DEC", "SUS", "REL", "LVL")) }
            addAll("CHRD VOIC KICK SNARE CLAP HATCL HATOP TOM RIM BELL SYNC TRIG POL QNTZ SPRD INSRT".split(' '))
            addAll(listOf("INS A", "INS B", "INS C", "MIX", "TYPE", "ESYNC"))
            repeat(8) { add("E$it") }
        }.let { labels ->
            val seen = mutableMapOf<String, Int>()
            labels.map { label ->
                val n = seen.getOrElse(label) { 0 } + 1
                seen[label] = n
                if (n == 1) label else "$label#$n"
            }
        }

        private fun JsonElement.number() = jsonPrimitive.also { require(!it.isString) }.int

        // "Save to file" exports the current track. A U slot stores only the first
        // note of each of the first 16 steps, and no global parameters.
        fun fromTrack(json: JsonObject): Jr106Bank {
            require(json.string("format") == "felucca-patch" && json["version"] == JsonPrimitive(1))
            require(json["engine"] == JsonPrimitive(Jr106Patch.ENGINE) && json.string("engineName") == "JUNO")
            val params = json.getValue("p").jsonArray.map { it.number() }
            val steps = json.getValue("steps").jsonArray
            require(steps.size == 64 || steps.size == 16)
            val pattern = steps.take(16).flatMap {
                val step = it.jsonObject
                val count = step.getValue("n").number()
                require(count in 0..4)
                when (step.getValue("time").number()) {
                    0 -> {
                        val note = if (count == 0) 0 else step.getValue("notes").jsonArray.first().number()
                        val flags = step.getValue("flags").number()
                        val ratchet = step["ratchet"]?.number() ?: 1
                        require(ratchet in 1..4)
                        listOf(note, if (note == 0) 0 else (flags and 3) or ((ratchet - 1) shl 3))
                    }
                    1 -> listOf(0, 4)
                    2 -> listOf(0, 0)
                    else -> invalid(msg("banks_invalid_file"))
                }
            }
            val name = json.string("presetName").take(12).ifBlank { "JUNO" }
            return Jr106Bank(listOf(Jr106Patch(name, params, pattern)))
        }

        fun parse(json: JsonObject): Jr106Bank {
            require(json.string("format") == FORMAT && json["version"] == JsonPrimitive(1))
            require(json["pCount"] == JsonPrimitive(Jr106Patch.COUNT) && json["pE0"] == JsonPrimitive(Jr106Patch.E0))
            require(json.getValue("paramLabels").jsonArray == JsonArray(keys.map { JsonPrimitive(it) }))
            require(json.getValue("engines").jsonArray[Jr106Patch.ENGINE] == JsonPrimitive("JUNO"))
            val single = when (json.string("kind")) {
                "patch" -> true
                "bank" -> false
                else -> invalid(msg("banks_invalid_file"))
            }
            val patches = json.getValue("patches").jsonArray
            require(if (single) patches.size == 1 else patches.size <= COUNT)
            val slots = MutableList<Jr106Patch?>(if (single) 1 else COUNT) { null }
            for (entry in patches) {
                val obj = entry.jsonObject
                val slot = if (single) 0 else obj.getValue("slot").number()
                require(slot in slots.indices && slots[slot] == null)
                require(obj["engine"] == JsonPrimitive(Jr106Patch.ENGINE) && obj.string("engineName") == "JUNO")
                require(obj["grid"] == null || obj["grid"] == JsonNull)
                val pattern = when (val steps = obj["pattern"]) {
                    null, JsonNull -> List(32) { 0 }
                    else -> steps.jsonArray.also { require(it.size == 16) }.flatMap { pair ->
                        pair.jsonArray.also { require(it.size == 2) }.map { it.number() }
                    }
                }
                val name = obj.getValue("name").jsonPrimitive.also { require(it.isString) }.content
                slots[slot] = Jr106Patch(name, obj.getValue("params").jsonArray.map { it.number() },
                    pattern, obj["category"]?.number() ?: 8)
            }
            return Jr106Bank(slots)
        }
    }
}
