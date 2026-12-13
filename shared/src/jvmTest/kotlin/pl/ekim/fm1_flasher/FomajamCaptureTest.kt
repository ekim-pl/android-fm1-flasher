package pl.ekim.fm1_flasher

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class FomajamCaptureTest {
    @Test fun physicalFm1MatchesReferenceViewer() {
        val capture = checkNotNull(javaClass.getResourceAsStream("/fomajam-0.1.12.syx")).use { it.readBytes() }
        for (size in listOf(1, 64, 1024)) {
            val viewer = BigScreenV2()
            var synced = 0
            val stream = MidiStreamParser { message, annotation ->
                assertEquals("", annotation)
                if (viewer.decode(message) == PanelEvent.Pixels) synced++
            }
            capture.asList().chunked(size).forEach { stream.accept(it.toByteArray()) }
            assertEquals(1, synced)
            val pixels = assertNotNull(viewer.frame()).pixels
            val rgb565 = ByteArray(pixels.size * 2)
            pixels.forEachIndexed { index, c ->
                rgb565[index * 2] = (((c ushr 16) and 248) or ((c ushr 13) and 7)).toByte()
                rgb565[index * 2 + 1] = (((c ushr 5) and 224) or ((c ushr 3) and 31)).toByte()
            }
            // FOMAJAM v0.1.12 platform/bigscreen.h, bs_view_sysex, big-endian RGB565.
            assertEquals("478a40287761ff9b272b28dcc6f593c0202d3b6923b80b8bc8c4d037a8ec8ff9",
                FirmwarePackage.sha256(rgb565))
        }
    }
}
