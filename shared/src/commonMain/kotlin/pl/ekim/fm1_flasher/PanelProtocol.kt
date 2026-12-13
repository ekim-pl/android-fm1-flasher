package pl.ekim.fm1_flasher

sealed interface PanelEvent {
    data object Pixels : PanelEvent
    data class Leds(val lit: Set<ControlId>, val dim: Set<ControlId>) : PanelEvent
}

/** Session-owned. Feed complete unannotated SysEx messages from one MidiStreamParser. */
interface PanelProtocol {
    val needsRefresh: Boolean
    val remoteControls: Set<ControlId> get() = emptySet()
    val lastRemoteAction: PanelAction? get() = null
    val remoteAvailable: Boolean get() = false
    fun hello(full: Boolean): ByteArray
    fun goodbye(): ByteArray? = null
    fun decode(message: ByteArray): PanelEvent?
    fun frame(): PanelFrame?
    fun gap()
    fun encode(action: PanelAction): List<ByteArray> = emptyList()
    /** Protocols needing acknowledgements queue in encode() and send through this pump. */
    fun pollRemote(nowMs: Long): ByteArray? = null
    fun cancelPending() {}
}

internal fun ByteArray.screenMessage(tag: Int): Boolean {
    if (size < 6 || first() != (-16).toByte() || last() != (-9).toByte() ||
        this[1].toInt() != 0x7d || this[2].toInt() != tag || this[3].toInt() != 0x53) return false
    for (i in 4 until lastIndex) if (this[i] < 0) return false
    return true
}

internal fun ByteArray.word7(at: Int) = this[at].toInt() + (this[at + 1].toInt() shl 7)
