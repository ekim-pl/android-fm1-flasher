package pl.ekim.fm1_flasher

data class PanelItem(val control: ControlId, val label: String, val section: Int)

private fun layout(fm: Boolean) = buildList {
    fun group(kind: PanelKind, labels: List<String>, section: (Int) -> Int) {
        labels.forEachIndexed { index, label -> add(PanelItem(ControlId(kind, index), label, section(index))) }
    }
    if (fm) {
        group(PanelKind.BUTTON, "OCT− OCT+ FX SEL ENV LFO EDIT GLO HOME SAVE ARP SEQ PLAY REC".split(' ')) {
            when (it) {
                0, 1 -> 3
                2, 4, 5 -> 1
                in 10..13 -> 2
                else -> 0
            }
        }
        group(PanelKind.ENCODER, listOf("SELECT","ALGORITHM","KNOB 1","KNOB 2","KNOB 3","KNOB 4","PRESETS")) {
            if (it == 0 || it == 6) 0 else 1
        }
        group(PanelKind.MASTER, listOf("MASTER")) { 3 }
    } else {
        group(PanelKind.BUTTON, "FX SCALE CHORD REPEAT PARA GLOBE PATCH BT ARP SEQ SEQ-PLAY SEQ-REC OCT− OCT+ KBANK FBANK < >".split(' ')) {
            when (it) {
                in 8..11 -> 2
                12, 13 -> 3
                else -> 0
            }
        }
        group(PanelKind.ENCODER, List(8) { "K${it+1}" }) { 1 }
        group(PanelKind.PAD, List(16) { "Pad ${it+1}" }) { 3 }
        group(PanelKind.FADER, List(4) { "F${it+1}" }) { 3 }
        group(PanelKind.WHEEL, listOf("Pitch","Mod")) { 3 }
    }
    val names = "C C♯ D D♯ E F F♯ G G♯ A A♯ B".split(' ')
    group(PanelKind.KEY, List(if (fm) 27 else 37) {
        val n = it + if (fm) 5 else 0
        names[n % 12] + (3 + n / 12)
    }) { 3 }
}

// Physical layout has no transmission authority. Each model gets its own binding namespace.
private val layouts = InstrumentModel.entries.associateWith { layout(it == InstrumentModel.FM1) }
fun panelLayout(model: InstrumentModel) = layouts.getValue(model)
