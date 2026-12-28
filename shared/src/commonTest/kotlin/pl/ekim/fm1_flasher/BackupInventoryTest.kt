package pl.ekim.fm1_flasher

import kotlin.test.*

class BackupInventoryTest {
    @Test fun rawBytesProvideOnlyABaselineAndNeverAuthorizeRestore() {
        val raw = ByteArray(FlashLayout.SIZE)
        val bin = inspectBackup(PickedFile("raw.bin", raw))
        assertEquals(BackupHealth.BASELINE, bin.health)
        assertFalse(bin.verified)
        val digest = FirmwarePackage.sha256(raw)
        val meta = """{"schema":2,"size":${raw.size},"verified":false,"sha256":"$digest"}""".encodeToByteArray()
        fun inspect() = inspectBackup(PickedFile("copy.zip", StoredArchive.encode(
            mapOf("backup.json" to meta, "full-flash-before.bin" to raw))))
        val item = inspect()
        assertEquals(BackupHealth.MATCH, item.health)
        assertFalse(item.verified)
        assertEquals(digest, item.hash)
        raw[3000]++
        assertFails { inspect() }
        assertFails { inspectBackup(PickedFile("short.bin", ByteArray(12))) }
    }

    @Test fun rejectAmbiguousPayloadAndBadMetadata() {
        val files = mapOf("full-flash-before.bin" to ByteArray(FlashLayout.SIZE),
            "user-data.bin" to ByteArray(UserDataBackup.MIN_SIZE), "backup.json" to "{}".encodeToByteArray())
        for (contents in listOf(files, files - "user-data.bin")) {
            assertFails { inspectBackup(PickedFile("bad.zip", StoredArchive.encode(contents))) }
        }
    }
}
