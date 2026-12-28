package pl.ekim.fm1_flasher

import java.io.File
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidBackupInventoryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun damagedImagesRemainVisibleWithoutChangingTheRestoreList() {
        val dir = temp.newFolder()
        val root = File(dir, "recovery")
        val store = RecoveryStore(root)
        val backup = store.save(ByteArray(Recovery.FLASH_SIZE), 0, -1, verified = false)
        val image = File(root, "${backup.id}/${backup.imageName}")
        val inventory = AndroidBackupInventory(dir)
        fun row() = inventory.scan().single()
        val initial = row()
        assertEquals(BackupHealth.MATCH, initial.health)
        assertFalse(initial.verified)
        val zip = ByteArrayOutputStream().also { store.export(backup, it) }.toByteArray()
        assertEquals(initial.hash, inspectBackup(PickedFile("a.zip", zip)).hash)
        image.writeBytes(image.readBytes().apply { this[100]++ })
        assertEquals(BackupHealth.CORRUPT, row().health)
        assertThrows(Exception::class.java) { store.export(backup, ByteArrayOutputStream()) }
        image.writeBytes(ByteArray(100))
        assertEquals(BackupHealth.SIZE, row().health)
        assertTrue(store.list().isEmpty())
        File(image.parentFile, "backup.json").writeText("broken")
        assertEquals(BackupHealth.METADATA, row().health)
        assertEquals(100L, image.length())
    }

    @Test fun staleManifestCannotBeExportedAndMissingImagesRemainVisible() {
        val dir = temp.newFolder()
        val store = RecoveryStore(File(dir, "recovery"))
        val backup = store.save(ByteArray(Recovery.FLASH_SIZE), 0x856014L, 42)
        val root = File(dir, "recovery/${backup.id}")
        val metadata = File(root, "backup.json")
        val original = metadata.readText()
        metadata.writeText(original.replace(backup.sha256, "a".repeat(64)))
        val out = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) { store.export(backup, out) }
        assertEquals(0, out.size())
        metadata.writeText(original)
        assertTrue(File(root, backup.imageName).delete())
        assertEquals(BackupHealth.MISSING, AndroidBackupInventory(dir).scan().single().health)
    }

    @Test fun verifiedDataRoundTripRetainsScopeWithoutGrantingDeviceAccess() {
        val dir = temp.newFolder()
        val store = RecoveryStore(File(dir, "recovery"))
        val info = DeviceDiagnostics(0x856014, 42, Recovery.FLASH_SIZE, "0123456789abcdef")
        val backup = store.save(ByteArray(UserDataBackup.MIN_SIZE), info.flashId, info.chipKey, info, dataOnly = true)
        store.result(backup, "verified", "test")
        val inventory = AndroidBackupInventory(dir)
        val entry = inventory.scan().single()
        assertEquals(BackupKind.DATA, entry.kind)
        assertEquals(listOf("user-data.bin", "backup.json", "result.json"), entry.files)
        assertEquals("bm_same", entry.evidence(info))
        assertEquals("bm_connect", entry.evidence(null))
        assertEquals("bm_different", entry.evidence(info.copy(uid = "1234567890abcdef")))
        val zip = ByteArrayOutputStream().also { store.export(backup, it) }.toByteArray()
        val selected = inspectBackup(PickedFile("data.zip", zip))
        assertEquals(BackupKind.DATA, selected.kind)
        assertTrue(selected.external)
        assertEquals(entry.hash, selected.hash)
        val restored = BackupImport.read(zip, null, store)
        assertTrue(restored.dataOnly)
        assertEquals(2, inventory.scan().count { it.hash == entry.hash })
    }

    @Test fun damagedDx7IsNotReportedAsAnIntactCopy() {
        val dir = temp.newFolder()
        val root = File(dir, "banks")
        val bank = BankLibrary(root).importSyx(Dx7Bank.fromPacked(ByteArray(4096)).syx(), "Demo")
        val inventory = AndroidBackupInventory(dir)
        assertEquals(BackupHealth.MATCH, inventory.scan().single().health)
        File(root, "${bank.sha256}.syx").writeBytes(ByteArray(4104))
        assertEquals(BackupHealth.CORRUPT, inventory.scan().single().health)
    }

    @Test fun soundCopiesAreRecheckedEvenWhenTheNormalListDropsThem() {
        val dir = temp.newFolder()
        val root = File(dir, "sound-copies")
        val saved = SoundLibrary(root).save("Demo", UserBank.newShrubBank())
        val inventory = AndroidBackupInventory(dir)
        assertEquals(BackupHealth.MATCH, inventory.scan().single().health)
        val file = File(root, "${saved.id}.bank")
        file.writeBytes(file.readBytes().apply { this[0]++ })
        assertEquals(BackupHealth.CORRUPT, inventory.scan().single().health)
        assertTrue(SoundLibrary(root).list().isEmpty())
    }
}
