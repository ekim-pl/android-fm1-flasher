package pl.ekim.fm1_flasher

import kotlinx.coroutines.flow.StateFlow

enum class HubPhase { OFF, PERMISSION, OPENING, READY, PLAYING, CLOSING }
data class HubOutput(val route: HubRoute, val name: String, val detail: String, val color: Int = 0,
    val fleetId: String? = null, val selected: Boolean = false, val position: XyPoint = XyPoint(64,64)) {
    val id get() = route.id
    val transport get() = route.target.transport
}
data class HubState(
    val outputs: List<HubOutput> = emptyList(), val phase: HubPhase = HubPhase.OFF,
    val confirmed: Set<String> = emptySet(), val scanning: Boolean = false,
    val bpm: Int = 120, val opened: Int = 0, val pulse: Long = 0,
    val lateUs: Long = 0, val spanUs: Long = 0, val error: String? = null,
) {
    fun withPosition(id: String, point: XyPoint) = copy(outputs = outputs.map {
        if (it.selected && it.id == id) it.copy(position = point) else it
    })

    val selected get() = outputs.filter { it.selected }
    val decision get() = ClockSelection.validate(selected.map { it.route.target }, confirmed)
    val connected get() = phase == HubPhase.PLAYING || phase == HubPhase.READY
    val locked get() = phase != HubPhase.OFF
    val hasClock get() = selected.any { it.route.mode != HubMode.CONTROL_ONLY }
}
interface HubActions {
    val state: StateFlow<HubState>
    fun refresh()
    fun select(id: String)
    fun confirmDistinct(confirmed: Boolean)
    fun cancelScan()
    fun stop()
    fun setTempo(bpm: Int)
    fun update(route: HubRoute)
    fun rename(id: String, alias: String, color: Int)
    fun xy(id: String, point: XyPoint)
    fun testNote(id: String)
    fun sendProgram(id: String)
    fun releaseNote()
}
interface HubBackend : HubActions {
    fun connect(play: Boolean)
    fun scanBle()
    fun fullscreen(enabled: Boolean)
}
