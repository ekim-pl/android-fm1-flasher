package pl.ekim.fm1_flasher

// FM-1 factory FX banks: https://www.boog.ie/guides/fm-1/effects
// Open V14+: https://midi.guide/d/m-vave/fm1-community/
private val effects = listOf(
    "Filter" to listOf("Type", "Cutoff", "Q"),
    "Reverb" to listOf("Type", "Decay", "Mix"),
    "Delay" to listOf("Decay", "Rate", "Mix"),
    "Distortion" to listOf("Gain", "Tone", "Level"),
    "Chorus" to listOf("Freq", "Depth", "Mix"),
    "Phaser" to listOf("Freq", "Depth", "Mix"),
)

private fun fxBank(start: Int) = buildMap {
    effects.forEachIndexed { index, (effect, knobs) ->
        val base = start + 4 * index
        put(base, "$effect On/Off")
        knobs.forEachIndexed { i, knob -> put(base + i + 1, "$effect $knob") }
    }
}

private val track = mapOf(7 to "Track Volume", 10 to "Pan", 11 to "Expression", 91 to "Reverb Send")
private val synth = track + (64 to "Sustain")
private val lfo = mapOf(1 to "LFO Depth")

enum class XyBank(val title: String, val parameters: Map<Int, String>) {
    OPEN_303("Open · 303", mapOf(74 to "Cutoff", 71 to "Resonance", 75 to "Decay", 1 to "Env Mod", 5 to "Slide") + synth),
    V16_FX("V16 · FX", fxBank(70)),
    V15_FX("V15 · FX", fxBank(0)),
    V16_NOTE("V16 · Note", mapOf(1 to "Modulation", 2 to "Breath", 4 to "Foot", 7 to "Master Volume", 11 to "Expression", 64 to "Sustain")),
    V15_NOTE("V15 · Note", mapOf(1 to "Modulation", 64 to "Sustain")),
    OPEN_FM("Open · FM", mapOf(1 to "Vibrato", 2 to "Breath", 4 to "Foot") + synth),
    OPEN_PSG("Open · PSG", mapOf(72 to "Release", 74 to "Noise") + lfo + synth),
    OPEN_PLUCK("Open · Pluck", mapOf(72 to "Release", 74 to "Brightness", 75 to "Decay") + lfo + synth),
    OPEN_DRUMS("Open · 808 / Sampler", lfo + track),
    RAW("MIDI CC · 0–127", emptyMap());

    fun maximum(cc: Int): Int {
        val offset = when (this) {
            V16_FX -> cc - 70
            V15_FX -> cc
            else -> return 127
        }
        return when {
            offset !in 0..23 -> 127
            offset % 4 == 0 -> 1
            offset == 1 || offset == 5 -> 2
            offset == 2 -> 107
            offset == 3 -> 10
            else -> 100
        }
    }

    fun output(cc: Int, position: Int) = (position * maximum(cc) + 63) / 127
}
