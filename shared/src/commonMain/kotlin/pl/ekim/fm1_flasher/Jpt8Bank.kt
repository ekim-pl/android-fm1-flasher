package pl.ekim.fm1_flasher

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.*

/** JPT-8 v1.8 USER memory. A performance includes two independent parts. */
internal class Jpt8Bank(val slots: List<ByteArray?>, val version: String = "1.8") {
    val single get() = slots.size == 1
    val names: Map<Int, String>

    init {
        require(slots.size == COUNT || single && slots.first() != null)
        require(version.length <= 64 && version.all { it.code in 32..126 })
        names = buildMap {
            slots.forEachIndexed { index, record ->
                if (record != null) put(index, validateRecord(record))
            }
        }
    }

    fun encode(): ByteArray {
        if (single) return checkNotNull(slots.first()).copyOf()
        return buildJsonObject {
            put("format", FORMAT)
            put("version", 1)
            put("firmware", version)
            putJsonArray("names") { slots.indices.forEach { add(names[it].orEmpty()) } }
            putJsonArray("places") {
                slots.forEach { record -> add(if (record == null) JsonNull else JsonPrimitive(Base64.encode(record))) }
            }
        }.toString().encodeToByteArray()
    }

    companion object {
        const val FORMAT = "jpt8-user-bank"
        const val COUNT = 64
        const val SIZE = 160
        const val PATCH = 0xA5
        const val PERFORMANCE = 0x5A

        fun parse(json: JsonObject): Jpt8Bank {
            require(json.string("format") == FORMAT && json["version"] == JsonPrimitive(1))
            val places = json.array("places")
            require(places.size == COUNT)
            return Jpt8Bank(places.map {
                if (it == JsonNull) null else {
                    val text = it.jsonPrimitive
                    require(text.isString && text.content.length == 216)
                    Base64.decode(text.content)
                }
            }, json.string("firmware", "1.8"))
        }

        private fun validateRecord(record: ByteArray): String {
            require(record.size == SIZE)
            fun name(offset: Int): String {
                val text = record.decodeToString(offset, offset + 14).substringBefore('\u0000')
                require(text.all { it.code in 32..126 })
                return text
            }
            val performance = record.u(0) == PERFORMANCE
            require(performance || record.u(0) == PATCH)
            if (performance) {
                require(record.u(1) <= 2 && record.u(2) <= 127 && record.u(3) <= 1)
                require(record.u(18) <= 1 && record.u(19) in 1..4 && record.u(20) <= 3)
                require(record.u(21) <= 1 && record.u(22) <= 1 && record.u(23) <= 6)
            }
            repeat(if (performance) 2 else 1) { part ->
                val start = 48 + 48 * part
                require(record.u(start) <= 127 && record.u(start + 1) <= 3)
                require(Protocol.uint(record, start + 4, 2) in 1L..12000L)
                name(start + 6)
            }
            return name(4).also { require(it.isNotEmpty()) }
        }

        // Each switch shares a byte with other settings. IDs above the record size
        // distinguish these controls from the original one-byte sliders.
        private data class Switch(val label: String, val offset: Int, val shift: Int, val options: List<String>)
        private val switches = listOf(
            Switch("LFO wave", 45, 0, listOf("Sine", "Saw", "Square", "Random")),
            Switch("VCO 1 range", 45, 6, listOf("16′", "8′", "4′", "2′")),
            Switch("VCO 1 wave", 46, 2, listOf("Triangle", "Saw", "Pulse", "Square")),
            Switch("VCO 2 wave", 46, 4, listOf("Sine", "Saw", "Pulse", "Noise")),
            Switch("VCO sync", 47, 1, listOf("On", "Off")),
            Switch("VCO 2 low", 47, 2, listOf("On", "Off")),
            Switch("Modulation", 45, 2, listOf("Off", "VCO 2", "VCO 1", "Both")),
            Switch("VCF slope", 47, 3, listOf("24 dB", "12 dB")),
            Switch("VCF source", 47, 4, listOf("ENV 2", "ENV 1")),
            Switch("ENV 1 polarity", 47, 6, listOf("Inverted", "Normal")),
            Switch("ENV 1 key follow", 2, 0, listOf("Off", "On")),
            Switch("ENV 2 key follow", 2, 1, listOf("Off", "On")),
            Switch("VCA LFO", 46, 6, listOf("Off", "Low", "Mid", "High")),
            Switch("PWM source", 45, 4, listOf("ENV 1", "ENV 2", "Manual", "LFO")),
        )

        fun switchValue(data: ByteArray, id: Int, set: Int? = null): Int {
            val part = 48 + (id - SIZE) / switches.size * 48
            val spec = switches[(id - SIZE) % switches.size]
            val at = part + spec.offset
            val mask = spec.options.size - 1
            val pwm = spec === switches.last()
            if (set != null) {
                val bits = if (pwm && set < 2) 1 else set
                data[at] = ((data.u(at) and (mask shl spec.shift).inv()) or (bits shl spec.shift)).toByte()
                if (pwm) data[part + 2] = ((data.u(part + 2) and 4.inv()) or if (set == 1) 4 else 0).toByte()
            }
            val raw = (data.u(at) shr spec.shift) and mask
            return if (pwm && raw < 2) (data.u(part + 2) shr 2) and 1 else raw
        }

        fun controls(performance: Boolean): List<SynthControl> = buildList {
            val labels = listOf("VCO 2 range", "LFO → VCO", "Envelope → VCO", "PWM", "Cross mod", "Fine tune",
                "Mix", "Cutoff", "Resonance", "Envelope → VCF", "Sustain 1", "Sustain 2", "LFO rate", "LFO delay",
                "High pass", "LFO → VCF", "Key follow", "Level", "Attack 1", "Decay 1", "Release 1",
                "Attack 2", "Decay 2", "Release 2")
            repeat(if (performance) 2 else 1) { part ->
                val start = 48 + part * 48
                val section = if (performance) "JPT-8 · " + ('A' + part) else "JPT-8"
                add(SynthControl(start + 1, "$section · VCO / LFO", "Assign", options = mapOf(0 to "Solo", 1 to "Unison", 2 to "Poly 1", 3 to "Poly 2")))
                labels.forEachIndexed { i, label ->
                    val group = when (i) {
                        in 7..9, in 14..17 -> "VCF / VCA"
                        10, 11, in 18..23 -> "ADSR"
                        else -> "VCO / LFO"
                    }
                    add(SynthControl(start + 21 + i, "$section · $group", label, 255))
                }
                switches.forEachIndexed { i, spec ->
                    add(SynthControl(SIZE + part * switches.size + i, "$section · Switches", spec.label,
                        options = spec.options.indices.associateWith { spec.options[it] }))
                }
            }
        }
    }
}
