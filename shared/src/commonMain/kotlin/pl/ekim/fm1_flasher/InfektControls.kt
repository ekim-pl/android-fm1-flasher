package pl.ekim.fm1_flasher

internal val delayControls = infektControls(false)
internal val reverbControls = infektControls(true)

// Parameter indices and enum codes follow the InfeKt-FM1 1.32.2 editor tables (ui.c, app.c).
private fun infektControls(reverb: Boolean): List<SynthControl> = buildList {
    var group = "OSC 1"
    fun number(id: Int, label: String, max: Int = 127, shift: Int = 0) {
        add(SynthControl(id, group, label, max, shift = shift))
    }
    fun bipolar(id: Int, label: String) = number(id, label, shift = -64)
    fun select(id: Int, label: String, values: String, route: Boolean = false) {
        val options = values.split('|').withIndex().filter { it.value != "--" }.associate { it.index to it.value }
        add(SynthControl(id, group, label, options = if (!route) options else
            options + mapOf(200 to "Shimmer amount", 201 to "Shimmer modulation")))
    }
    fun toggle(id: Int, label: String) = select(id, label, "Off|On")
    fun clock(id: Int) = select(id, "Clock", "OFF|1/64|1/32|1/16|1/8|1/4|1/2|3/64|3/32|3/16|3/8|1/16 T|1/8 T|1/4 T|1/2 T|2/3 BAR|3/4 BAR|1 BAR|2 BARS|4 BARS")
    val waves = (2..64).joinToString("|") { "Wave $it" }
    val destinations = "OFF|VOLUME|VOLUME 2|PAN|TRANSP|PORTA|O1 SHAPE|O1 PW|O1 WAVE|O1 PITCH|O1 KEYF|O2 SHAPE|O2 PW|O2 WAVE|O2 PITCH|O2 DETUN|FM AMT|FE>PITCH|FE>FM|O2 KEYF|OSC BAL|SUB VOL|OSC VOL|NOISE|CUTOFF 1|CUTOFF 2|RESO 1|RESO 2|FENV 1|FENV 2|FKEYF 1|FKEYF 2|F BAL|FE ATT|FE DEC|FE SUS|FE SLOPE|FE REL|AE ATT|AE DEC|AE SUS|AE SLOPE|AE REL|L1 RATE|L1 SYMM|L1>OSC 1|L1>OSC 2|L1>PW|L1>RESO|L1>GAIN|L2 RATE|L2 SYMM|L2>SHAPE|L2>FM|L2>CUT 1|L2>CUT 2|L2>PAN|L3 RATE|L3 AMT|--|--|--|CHO MIX|CHO RATE|CHO DPTH|CHO DLY|CHO FB|FX SEND|DLY TIME|DLY FB|DLY RATE|DLY DPTH|V>SHP 1|V>SHP 2|V>PW|V>FM|V>FENV 1|V>FENV 2|V>RES 1|V>RES 2|V>AMP|V>PAN|--|--|--|--|--|--|OSC PH|--|RING|N COLOR|FX COL|BOOST|BST TUNE|DIST INT|IN RING|O3 VOL|O3 SEMI|O3 DET|--|--|PH MIX|PH RATE|PH DPT|PH FREQ|PH FB|PH SPRD|DLY RATE|DLY SHP|FX COL|DLY TIME|DLY FB|DRY|--|--|--|MID GAIN|MID FREQ|MID Q|--|--|--|--|--|--|--|--"
    val sources = "OFF|BEND|PRESSURE|CC 1|CC 2|CC 3|CC 4|CC 6|CC 8|CC 9|CC 11|CC 12|CC 13|CC 14|CC 15|CC 16|CC 64|CC 65|CC 66|AMP ENV|FILT ENV|LFO 1|LFO 2|LFO 3|VELOCITY|VELO 2|KEYFLW|CONST"
    for (offset in listOf(0, 5)) {
        group = if (offset == 0) "OSC 1" else "OSC 2"
        number(17 + offset, "Shape")
        select(19 + offset, "Wave", "Sine|Triangle|$waves")
        number(18 + offset, "Pulse width")
        bipolar(20 + offset, "Semitones")
        bipolar(if (offset == 0) 21 else 31, "Key follow")
        if (offset == 0) {
            number(163, "Phase")
            number(164, "Punch")
        } else {
            number(26, "Detune")
            bipolar(29, "Filter env → pitch")
            bipolar(30, "Filter env → FM")
        }
    }
    group = "OSC 3 · FM"
    select(169, "Mode", "OFF|SLAVE|SAW|SQUARE|SINE|TRI" + "|" + waves)
    number(170, "Level")
    bipolar(171, "Semitones")
    number(172, "Detune")
    toggle(28, "Sync")
    select(162, "FM mode", "FM 1|FM 2|FM 3|NOISE|INPUT")
    number(27, "FM amount")

    group = "Mixer"
    number(33, "OSC balance")
    number(34, "Sub level")
    number(35, "Sub shape")
    number(36, "OSC level")
    number(37, "Noise")
    bipolar(39, "Noise colour")
    number(38, "Ring")
    number(91, "Volume")
    bipolar(10, "Pan")
    number(186, "Dry attenuation")
    select(101, "Input mode", "OFF|DYNAMIC|STATIC|TO FX")
    number(102, "Input select")
    number(227, "Input ring")

    group = "Voice"
    select(94, "Key mode", "POLY|MONO 1|MONO 2|MONO 3|MONO 4|HOLD")
    number(5, "Portamento")
    bipolar(93, "Transpose")
    select(153, "Smoothing", "STEP|GLIDE|STEP 2|GLIDE 2")
    bipolar(154, "Bend up")
    bipolar(155, "Bend down")
    number(97, "Unison voices", 15, 1)
    number(98, "Unison detune")
    number(99, "Stereo spread")
    number(100, "LFO phase")

    group = "Filters"
    select(53, "Routing", "SER 4|SER 6|PARALLEL|SPLIT")
    bipolar(48, "Balance")
    select(49, "Saturation", "OFF|LIGHT|SOFT|MIDDLE|HARD|DIGITAL|SHAPER|RECTIFY|BIT RED|RATE RED|RATE+FLW|LOWPASS|LP+FLW|HIGHPASS|HP+FLW")
    toggle(160, "Cutoff link")
    number(161, "Key base")
    for (i in 0..1) {
        group = "Filter ${i + 1}"
        select(51 + i, "Mode", if (i == 0) "LP|HP|BP|BS|ANALOG 1|ANALOG 2|ANALOG 3|ANALOG 4" else "LP|HP|BP|BS")
        number(40 + i, "Cutoff", shift = if (i == 0) 0 else -64)
        number(42 + i, "Resonance")
        number(44 + i, "Envelope amount")
        bipolar(46 + i, "Key follow")
        select(158 + i, "Envelope polarity", "Negative|Positive")
    }
    for (offset in listOf(59, 54)) {
        group = if (offset == 59) "Amp ENV" else "Filter ENV"
        number(offset, "Attack")
        number(offset + 1, "Decay")
        number(offset + 2, "Sustain")
        bipolar(offset + 3, "Slope")
        number(offset + 4, "Release")
    }
    group = "Velocity"
    bipolar(175, "Shape 1")
    bipolar(176, "Shape 2")
    bipolar(177, "Pulse width")
    bipolar(178, "FM")
    bipolar(182, "Envelope 1")
    bipolar(183, "Envelope 2")
    bipolar(184, "Resonance 1")
    bipolar(185, "Resonance 2")
    bipolar(188, "Amp")
    bipolar(189, "Pan")

    for ((i, start) in listOf(67, 79, 135).withIndex()) {
        group = "LFO ${i + 1}"
        number(start, "Rate")
        select(start + 1, "Wave", "SINE|TRI|SAW|SQUARE|S&H|S&G" + "|" + waves.substringBeforeLast('|'))
        select(start + if (i == 2) 2 else 3, "Mode", "Poly|Mono")
        clock(if (i == 2) 149 else 146 + i)
        number(start + if (i == 2) 3 else 5, "Key follow")
        if (i == 2) {
            select(139, "Destination", "OSC 1|OSC 1+2|OSC 2|--|--|--|--", route = true)
            number(140, "Amount")
            number(141, "Fade in")
        } else {
            select(207 + i * 2, "Destination", destinations, route = true)
            bipolar(208 + i * 2, "Amount")
            toggle(start + 2, "Envelope")
            toggle(start + 6, "Trigger")
            bipolar(start + 4, "Symmetry")
            val labels = if (i == 0) listOf("OSC 1", "OSC 2", "PW", "Resonance", "Gain")
                else listOf("Shape", "FM", "Cutoff 1", "Cutoff 2", "Pan")
            labels.forEachIndexed { index, label -> bipolar(start + 7 + index, "→ $label") }
        }
    }
    for ((i, src) in listOf(192, 195, 200, 231, 234, 237).withIndex()) {
        group = "Matrix ${i + 1}"
        select(src, "Source", sources)
        val count = if (i == 1 || i == 2) i + 1 else 1
        repeat(count) { n ->
            val letter = if (count == 1) "" else " " + ('A' + n)
            select(src + n * 2 + 1, "Destination$letter", destinations, route = true)
            bipolar(src + n * 2 + 2, "Amount$letter")
        }
    }

    group = "Delay · Reverb"
    select(112, "Mode", "OFF|DELAY|REVERB|REV+FB 1|REV+FB 2|2:1|4:3|4:1|8:7|SYNC 1+1|SYNC 2+1|SYNC 3+1|SYNC 4+1|SYNC 5+1|SYNC 2+3|SYNC 2+5|SYNC 3+2|SYNC 3+3|SYNC 3+4|SYNC 3+5|SYNC 4+3|SYNC 4+5|SYNC 5+2|SYNC 5+3|SYNC 5+4|SYNC 5+5")
    number(113, "Send")
    clock(148)
    number(114, if (reverb) "Pre-delay" else "Time")
    number(115, "Feedback")
    number(116, if (reverb) "Decay" else "Rate")
    if (reverb) number(117, "Room", 3, 1) else number(117, "Depth")
    number(118, "Mod shape", 7)
    bipolar(119, "Colour")
    group = "Shimmer"
    number(256, "Amount")
    select(257, "Layers", "OCT|OCT+5TH|2 OCT|OCT+SUB|5TH")
    number(258, "Grain")
    number(259, "Tone")
    number(260, "Mod depth")
    number(261, "Width")
    select(262, "Tail", "LIMITED|FREE")
    number(263, "Swell")
    number(276, "Wave glide", 15)

    group = "Chorus"
    number(105, "Mix")
    number(106, "Rate")
    number(107, "Depth")
    number(108, "Delay")
    bipolar(109, "Feedback")
    number(110, "Mod shape", 7)
    group = "Phaser"
    select(212, "Stages", "1|2|3|4|5|6")
    number(213, "Mix")
    number(214, "Rate")
    number(215, "Depth")
    number(216, "Frequency")
    bipolar(217, "Feedback")
    number(218, "Spread")
    group = "Distortion"
    select(228, "Type", "OFF|LIGHT|SOFT|MIDDLE|HARD|DIGITAL|SHAPER|RECTIFY|BIT RED|RATE RED|LOWPASS|HIGHPASS")
    number(229, "Intensity")
    number(225, "Boost")
    number(226, "Tune")
    group = "EQ"
    bipolar(223, "Low gain")
    number(173, "Low frequency")
    bipolar(220, "Mid gain")
    number(221, "Mid frequency")
    number(222, "Mid Q")
    bipolar(224, "High gain")
    number(174, "High frequency")
    group = "Arp"
    select(129, "Mode", "OFF|UP|DOWN|UP/DOWN|PLAYED|RANDOM|CHORD")
    number(130, "Pattern")
    number(131, "Octaves", 3, 1)
    clock(145)
    number(133, "Length")
    number(134, "Swing")
    toggle(132, "Hold")
    number(144, "Tempo", shift = 63)
}
