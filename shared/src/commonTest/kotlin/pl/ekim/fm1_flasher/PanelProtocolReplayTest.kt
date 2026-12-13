package pl.ekim.fm1_flasher

import kotlin.test.*
import pl.ekim.fm1_flasher.PanelVectors.bs

class PanelProtocolReplayTest {
    private val info = bs("01 02 70 01 70 01 00")
    private val rect = bs("02 20 01 60 01 50 00 10 00 69 5e 73 70 00")
    private val sync = bs("03")
    private val baseHello = Protocol.frame(0x50, byteArrayOf(4, 1, -17, -17))
    private val baseRect = Protocol.frame(0x51, byteArrayOf(-17, -17, 1, 1, -1, -64, -8, 0))

    @Test fun replayCorner() {
        for (size in listOf(1, 3, 5, 16, 512)) {
            replay(BigScreenV1(), PanelVectors.corner, size)
            replay(BigScreenV2(), info + rect + sync, size)
            replay(Fm1BaseMirror(), baseHello + baseRect, size)
        }
    }

    private fun replay(p: PanelProtocol, data: ByteArray, size: Int) {
        val parser = MidiStreamParser { m, annotation -> if (annotation.isEmpty()) p.decode(m) }
        data.toList().chunked(size).forEach { parser.accept(it.toByteArray()) }
        val pixels = p.frame()!!.pixels
        val bytes = ByteArray(pixels.size * 2)
        pixels.forEachIndexed { i, c ->
            val rgb = ((c ushr 8) and 0xf800) or ((c ushr 5) and 0x7e0) or ((c ushr 3) and 31)
            bytes[i * 2] = (rgb ushr 8).toByte()
            bytes[i * 2 + 1] = rgb.toByte()
        }
        assertEquals("253d658dbe18f3949a603906a849f6d02242854b435df0cd3f653529d7b1e014",
            FirmwarePackage.sha256(bytes))
    }

    @Test fun v2RequiresInfoAndSyncAndDiscardsBrokenFrames() {
        val p = BigScreenV2()
        assertContentEquals(bs("00 02 01"), p.hello(true))
        p.decode(rect)
        assertNull(p.decode(sync))
        p.decode(info)
        p.decode(rect)
        assertNull(p.frame())
        p.gap()
        assertNull(p.decode(sync))
        assertNull(p.frame())
        p.hello(true)
        p.decode(info)
        p.decode(bs("02 00 00 00 00 01 00 01 00 41"))
        assertTrue(p.needsRefresh)
        p.hello(true)
        p.decode(info)
        p.decode(bs("02 00 00 00 00 04 00 01 00 73 70 00 40 00 1d"))
        assertEquals(PanelEvent.Pixels, p.decode(sync))
        val frame = p.frame()!!
        assertContentEquals(intArrayOf(-65536, -65536, -16777216, -65536), frame.pixels.copyOf(4))
        assertEquals(-16777216, frame.pixels.last())
        assertNull(p.decode(PanelVectors.corner))
    }

    @Test fun baseRequestSequenceAndCache() {
        val p = Fm1BaseMirror()
        assertContentEquals(Protocol.hex("f0 00 32 41 0a 00 00 00 01 7d 01 f7"), p.hello(true))
        assertNull(p.decode(p.hello(false)))
        assertFalse(p.remoteAvailable)
        p.decode(baseHello)
        assertTrue(p.remoteAvailable)
        p.decode(baseRect)
        val index = ((0xf800 * 40503 ushr 10) and 63) or 128
        p.decode(Protocol.frame(0x51, byteArrayOf(0,0,4,1,0,-64,-8,0,0,-128,index.toByte())))
        assertFalse(p.needsRefresh)
        assertContentEquals(intArrayOf(-65536, -65536, -16777216, -65536), p.frame()!!.pixels.copyOf(4))
        val fill = Protocol.frame(0x52, byteArrayOf(0,0,4,1,2,-1,-1))
        p.decode(fill)
        assertTrue(p.needsRefresh)
        p.hello(true)
        assertNull(p.decode(fill.copyOf().also { it[9] = 37 }))
        assertEquals(PanelEvent.Pixels, p.decode(fill))
        assertEquals(-1, p.frame()!!.pixels[3])
        assertContentEquals(Protocol.hex("f0 00 32 41 0a 00 00 00 00 7f 01 f7"), p.goodbye())
    }

    @Test fun queuedInputWaitsForAckAndRetriesSameSequence() {
        val p = Fm1BaseMirror()
        p.decode(baseHello)
        val home = ControlId(PanelKind.BUTTON, 8)
        p.encode(PanelAction(home, 1))
        p.encode(PanelAction(home, 0))
        val first = p.pollRemote(0)
        assertContentEquals(Protocol.hex("f0 00 32 51 2a 00 00 40 00 01 0c 04 00 60 1e f7"), first)
        assertNull(p.pollRemote(299))
        assertContentEquals(first, p.pollRemote(300))
        p.decode(Protocol.frame(0x54, byteArrayOf(1, 1, 1)))
        assertContentEquals(Protocol.frame(0x54, byteArrayOf(2,1,6,0,0)), p.pollRemote(301))
        p.decode(Protocol.frame(0x54, byteArrayOf(2, 1, 0)))
        assertFailsWith<IllegalStateException> { p.pollRemote(302) }
    }

    @Test fun baseDropsQueuedActionsWhenMirrorIsDisabled() {
        val p = Fm1BaseMirror()
        val home = PanelAction(ControlId(PanelKind.BUTTON, 8), 1)
        p.decode(baseHello)
        p.encode(home)
        p.decode(Protocol.frame(0x50, byteArrayOf(4, 0, -17, -17)))
        assertNull(p.pollRemote(100))
        p.decode(baseHello)
        p.encode(home)
        p.goodbye()
        assertTrue(p.remoteControls.isEmpty())
        assertNull(p.pollRemote(200))
    }

    @Test fun baseRetriesAreBoundedAndLedStateIsIndependent() {
        val p = Fm1BaseMirror()
        val leds = ByteArray(27).also { it[15] = 64; it[26] = 4 }
        val report = p.decode(Protocol.frame(0x53, leds)) as PanelEvent.Leds
        assertEquals(setOf(ControlId(PanelKind.BUTTON, 8)), report.lit)
        assertEquals(setOf(ControlId(PanelKind.KEY, 26)), report.dim)
        assertTrue(p.remoteControls.isEmpty())
        p.decode(baseHello)
        p.encode(PanelAction(ControlId(PanelKind.MASTER, 0), 1023))
        repeat(5) {
            assertContentEquals(Protocol.frame(0x54, byteArrayOf(1,4,0,16,0)), p.pollRemote(it * 300L))
        }
        assertFailsWith<IllegalStateException> { p.pollRemote(1500) }
    }

    @Test fun oversizedRectCannotPublishPartialV2Frame() {
        val p = BigScreenV2()
        p.decode(info)
        p.decode(rect)
        p.decode(rect.dropLast(1).toByteArray() + ByteArray(256) + (-9).toByte())
        assertTrue(p.needsRefresh)
        assertNull(p.decode(sync))
        assertNull(p.frame())
    }
}
