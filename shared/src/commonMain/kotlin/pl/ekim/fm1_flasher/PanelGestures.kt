package pl.ekim.fm1_flasher

class PanelGestures {
    private val contacts = mutableMapOf<Long, ControlId>()

    fun press(pointer: Long, control: ControlId): List<PanelAction> {
        if (contacts[pointer] == control) return emptyList()
        val previous = release(pointer)
        val first = control !in contacts.values
        contacts[pointer] = control
        return if (first) previous + PanelAction(control, 1) else previous
    }

    fun release(pointer: Long): List<PanelAction> {
        val control = contacts.remove(pointer) ?: return emptyList()
        return if (control in contacts.values) emptyList() else listOf(PanelAction(control, 0))
    }

    fun releaseAll() = contacts.values.distinct().asReversed().map { PanelAction(it, 0) }
        .also { contacts.clear() }
}
