package pl.ekim.fm1_flasher

import org.junit.Assert.*

internal const val OPEN14_BUILD = "de48badc331457a9fc978e595e4ac3c79869c280aefcf8d024fb80a1e0a0a283"

/** Exercise the real session with a scripted OPEN application, rebooting loader and final application. */
internal fun checkOpenTransfer(pkg: FirmwarePackage, tag: String, loader: String, fault: String? = null) {
    val upgrades = mutableListOf<Int>()
    var armCount = 0
    fun link(stage: Int, name: String) = object : MidiConnection {
        override val endpoint = Endpoint(stage, "port-$stage")
        val pending = ArrayDeque<ByteArray>()
        override fun receive(timeoutMs: Long) = pending.removeFirstOrNull()
        override fun close() = Unit
        override fun send(bytes: ByteArray) {
            when {
                bytes.contentEquals(Protocol.identityQuery) -> pending += identity(name)
                bytes.contentEquals(Protocol.frame(49, byteArrayOf())) -> {
                    val build = when {
                        stage == 3 && fault == "after" -> ByteArray(32) { 1 }
                        stage == 3 || name == "FM-1_8000014" -> OPEN14_BUILD.hexToByteArray()
                        else -> ByteArray(32) { 1 }
                    }
                    val cap = "FMC1".encodeToByteArray() + byteArrayOf(1,7,0,1,0,2,0,0,16,0) + build + byteArrayOf(0)
                    if (fault == "family") cap[5] = 8
                    if (fault == "busy") cap[6] = 1
                    pending += Protocol.frame(49, cap)
                }
                bytes.contentEquals(Protocol.upgrade) -> {
                    assertEquals(1, armCount)
                    upgrades += stage
                    pending += readRequest(0, 4)
                    pending += readRequest(if (stage == 1) Protocol.VERIFIED else Protocol.FINISHED, 8)
                }
                stage == 1 && armCount == 0 -> {
                    val body = byteArrayOf(1,7) + Protocol.little(pkg.logical.size.toLong(), 4) + tag.hexToByteArray()
                    assertArrayEquals(Protocol.frame(50, body), bytes)
                    armCount++
                    pending += Protocol.frame(50, byteArrayOf(if (fault == "ack") 1 else 0))
                }
            }
        }
    }
    var now = 0L
    val current = FirmwareIdentity("FM-1", if (pkg.identity.isFm1Open) "8000013" else "8000014")
    val session = FlashSession({ _, boot -> if (boot) link(2, loader) else link(3, pkg.identity.toString()) },
        { _, _ -> }, { now += it }, { now++ })
    fun run() = session.flash(pkg, link(1, current.toString()), current)
    if (fault == null) assertEquals(pkg.identity, run()) else assertThrows(OperationFailed::class.java) { run() }
    assertEquals(if (fault in listOf("busy", "family")) 0 else 1, armCount)
    assertEquals(when (fault) {
        "busy", "family", "ack" -> emptyList()
        "loader" -> listOf(1)
        else -> listOf(1, 2)
    }, upgrades)
}
