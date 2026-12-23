package pl.ekim.fm1_flasher

import java.util.zip.ZipInputStream
import kotlin.test.*

class PortableBackupTest {
    private class Link : MidiConnection {
        override val endpoint = Endpoint(1, "MIDI")
        var reads = 0
        var crc = 2805525020L // CRC-32 of 1 MiB of zero bytes
        var change = false
        var disconnected = false
        private var reply: ByteArray? = null
        override fun send(bytes: ByteArray) {
            val read = Protocol.payload(bytes, 0x23)
            val checksum = Protocol.payload(bytes, 0x24)
            reply = when {
                Protocol.payload(bytes, 0x12) != null -> Protocol.frame(0x12, "MBOOT".encodeToByteArray() +
                    byteArrayOf(1, 1, 0) + Protocol.little(0x980F, 2) + Protocol.little(FlashLayout.SIZE.toLong(), 4) +
                    Protocol.little(0xB36014, 4) + ByteArray(8) { (it + 1).toByte() } + byteArrayOf(0, 0) + "2.4-test\u0000".encodeToByteArray())
                read != null -> {
                    assertEquals((reads * 512L) % FlashLayout.SIZE, Protocol.uint(read, 1, 4))
                    assertEquals(512L, Protocol.uint(read, 5, 3))
                    reads++
                    Protocol.frame(0x23, read + ByteArray(512) { if (change && reads > 2048) 1 else 0 })
                }
                checksum != null -> Protocol.frame(0x24, checksum + Protocol.little(crc, 4))
                else -> fail("Only info, read and checksum allowed")
            }
        }
        override fun receive(timeoutMs: Long) = if (disconnected) null else reply.also { reply = null }
        override fun close() {}
    }

    @Test fun twoMatchingReadsAndDeviceCrcProduceAndroidBackup() {
        val link = Link()
        val client = MbootClient(link)
        val info = client.identify()
        var last = -1
        val backup = client.backup(info, FirmwareIdentity("FM-1","015"), { true }, {
            assertTrue(it in last..99)
            last = it
        })
        assertEquals("fm1-backup-FM-1_015-${backup.hash.take(12)}.zip", backup.filename)
        assertEquals(99, last)
        assertEquals(4096, link.reads)
        assertEquals(FirmwarePackage.sha256(ByteArray(FlashLayout.SIZE)), backup.hash)
        ZipInputStream(backup.archive.inputStream()).use { zip ->
            assertEquals("full-flash-before.bin", zip.nextEntry.name)
            assertContentEquals(ByteArray(FlashLayout.SIZE), zip.readBytes())
            assertEquals("backup.json", zip.nextEntry.name)
            val meta = parseObject(zip.readBytes().decodeToString())
            assertEquals(2L, meta.number("schema"))
            assertTrue(meta.flag("verified"))
            assertEquals(backup.hash, meta.string("sha256"))
            assertEquals("FM-1_015", meta.string("reportedFirmware"))
            assertEquals("0102030405060708", meta.string("uid"))
            assertEquals(0xB36014L, meta.number("flashId"))
            assertEquals(0x980FL, meta.number("chipKey"))
            assertEquals(FirmwarePackage.sha256(ByteArray(0x4000)), meta.string("bootHash"))
            assertNull(zip.nextEntry)
        }
    }

    @Test fun stopsOnMismatchTimeoutCancellationOrDisconnect() {
        for (error in listOf("change", "crc", "cancel", "timeout", "disconnect")) {
            val link = Link()
            val client = MbootClient(link)
            val info = client.identify()
            when (error) {
                "change" -> link.change = true
                "crc" -> link.crc = 123
                "disconnect" -> link.disconnected = true
            }
            assertFailsWith<IllegalStateException>(error) {
                client.backup(info, null, { error != "cancel" }, {}, { if (error == "timeout" && link.reads > 0) 720001L else 0L })
            }
            if (error == "timeout") assertEquals(1, link.reads)
            if (error == "cancel") assertEquals(0, link.reads)
        }
    }

    @Test fun storedArchiveRejectsOversizeAndPaths() {
        assertFails { StoredArchive.encode(mapOf("../image" to byteArrayOf(1))) }
        assertFails { StoredArchive.encode(mapOf("image" to ByteArray(2 * FlashLayout.SIZE))) }
    }
}
