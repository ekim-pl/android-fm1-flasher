package pl.ekim.fm1_flasher

enum class PanelKind { BUTTON, KEY, ENCODER, MASTER, PAD, FADER, WHEEL }

data class ControlId(val kind: PanelKind, val index: Int)
data class PanelAction(val control: ControlId, val value: Int)
data class PanelTarget(val model: InstrumentModel, val version: String? = null)

enum class PanelEvidence { PIXELS, LED_REPORT, SELECTED_PROFILE, PROTOCOL_DECLARATION }

/** Image and LED evidence is independent of permission to send remote input. */
data class PanelCapabilities(
    val target: PanelTarget,
    val image: Boolean = false,
    val leds: Boolean = false,
    val remoteProfile: InstrumentModel? = null,
    val declared: Boolean = false,
) {
    val imageEvidence get() = PanelEvidence.PIXELS.takeIf { image }
    val ledEvidence get() = PanelEvidence.LED_REPORT.takeIf { leds }
    val remoteControls: Set<ControlId> = when {
        remoteProfile != target.model -> emptySet()
        remoteProfile == InstrumentModel.FM1 -> controls(0..13, 0..26, 0..6, master = true)
        else -> controls(0..15, 5..31, 0..6, master = false)
    }

    fun allows(control: ControlId) = control in remoteControls
    fun evidence(control: ControlId): PanelEvidence? = when {
        !allows(control) -> null
        declared -> PanelEvidence.PROTOCOL_DECLARATION
        else -> PanelEvidence.SELECTED_PROFILE
    }
}

private fun controls(buttons: IntRange, keys: IntRange, encoders: IntRange, master: Boolean) = buildSet {
    buttons.forEach { add(ControlId(PanelKind.BUTTON, it)) }
    keys.forEach { add(ControlId(PanelKind.KEY, it)) }
    encoders.forEach { add(ControlId(PanelKind.ENCODER, it)) }
    if (master) add(ControlId(PanelKind.MASTER, 0))
}
