package pl.ekim.fm1_flasher

import kotlinx.coroutines.flow.StateFlow

data class PanelPort(val endpoint: Endpoint, val toInstrument: Boolean, val portNumber: Int, val name: String)
data class PanelRoute(val endpoint: Endpoint, val usbEpoch: Long, val to: PanelPort, val from: PanelPort) {
    val usbPath get() = endpoint.usbPath
}
enum class PanelPhase { OFF, PERMISSION, OPENING, DETECTING, ACTIVE, CLOSING }
enum class PanelMode { AUTO, V1, REMOTE, MIDI, V2, BASE }
data class PanelState(
    val phase: PanelPhase = PanelPhase.OFF,
    val mode: PanelMode = PanelMode.AUTO,
    val error: String? = null,
    val image: Boolean = false,
    val stale: Boolean = false,
    val leds: Boolean = false,
    val lit: Set<ControlId> = emptySet(),
    val dim: Set<ControlId> = emptySet(),
    val sent: PanelAction? = null,
    val readback: Map<ControlId,Int> = emptyMap(),
    val learned: PanelBinding? = null,
    val remoteControls: Set<ControlId> = emptySet(),
    val profile: PanelMidiProfile? = null,
)
val PanelState.mapped: Set<ControlId> get() = profile?.bindings?.keys.orEmpty()
interface PanelBackend {
    val panelState: StateFlow<PanelState>
    val frames: StateFlow<PanelFrame?>
    val profiles: PanelProfiles
    fun routes(endpoint: Endpoint): List<PanelRoute>
    fun connect(device: FleetDevice, route: PanelRoute, mode: PanelMode, profile: PanelMidiProfile? = null)
    fun disconnect()
    fun press(pointer: Long, control: ControlId)
    fun release(pointer: Long)
    fun releaseAll()
    var xyMapping: XyMapping
    fun sendXy(mapping: XyMapping, point: XyPoint, previous: XyPoint?)
    fun send(action: PanelAction)
    fun learn(enabled: Boolean, control: ControlId? = null)
    fun applyProfile(profile: PanelMidiProfile?)
}
interface PanelProfiles {
    suspend fun load(): List<PanelMidiProfile>
    suspend fun save(profile: PanelMidiProfile): Boolean
    suspend fun delete(profile: PanelMidiProfile): Boolean
}
