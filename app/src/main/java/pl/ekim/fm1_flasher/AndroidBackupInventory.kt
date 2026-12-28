package pl.ekim.fm1_flasher

import java.io.File
import org.json.JSONObject

/** Rebuild from private files on every scan, including entries rejected by the restore lists. */
internal class AndroidBackupInventory(files: File) {
    private val recovery = File(files, "recovery")
    private val store = RecoveryStore(recovery)
    private val sounds = File(files, "sound-copies")
    private val library = SoundLibrary(sounds)
    private val banks = BankLibrary(File(files, "banks"))

    fun scan(): List<BackupItem> = buildList {
        val records = store.list().associateBy { it.id }
        recovery.listFiles().orEmpty().filter { it.isDirectory }.forEach { dir ->
            add(image(dir, records[dir.name]))
        }
        sounds.listFiles().orEmpty().filter { it.extension == "bank" }.forEach { file ->
            val id = file.nameWithoutExtension
            add(try {
                val (sound, bytes) = library.inspect(id)
                BackupItem(id, BackupKind.SOUND, sound.name, bytes.size.toLong(), BackupHealth.MATCH,
                    FirmwarePackage.sha256(bytes), file.lastModified(), "${sound.firmware.name} · ${sound.voices.size}",
                    files = listOf(sound.filename))
            } catch (_: Exception) {
                BackupItem(id, BackupKind.SOUND, file.name, file.length(), BackupHealth.CORRUPT, created = file.lastModified())
            })
        }
        try {
            banks.list().forEach { ref -> add(ref.inventory(runCatching { banks.load(ref) }.isSuccess)) }
        } catch (_: Exception) {
            add(BackupItem("index", BackupKind.DX7, "DX7 · index.json", 0, BackupHealth.METADATA))
        }
    }.sortedByDescending { it.created }

    private fun image(dir: File, backup: RecoveryBackup?): BackupItem {
        val manifest = File(dir, "backup.json")
        val meta = runCatching {
            require(manifest.length() in 1..16384)
            JSONObject(manifest.readText())
        }.getOrNull()
        val schema = meta?.optInt("schema", 1)
        val data = schema == 3
        val file = File(dir, if (data) "user-data.bin" else "full-flash-before.bin")
        val expected = meta?.optLong("size", Recovery.FLASH_SIZE.toLong())
        val health = when {
            schema == null || schema !in 1..3 -> BackupHealth.METADATA
            !file.isFile -> BackupHealth.MISSING
            expected != file.length() -> BackupHealth.SIZE
            backup == null || !backup.sha256.matches(Regex("[0-9a-f]{64}")) -> BackupHealth.METADATA
            else -> try {
                store.load(backup)
                BackupHealth.MATCH
            } catch (_: Exception) { BackupHealth.CORRUPT }
        }
        val files = listOf(file.name, "backup.json", "result.json").filter { File(dir, it).isFile }
        return BackupItem(dir.name, when (schema) {
            1, 2 -> BackupKind.FULL
            3 -> BackupKind.DATA
            else -> BackupKind.UNKNOWN
        }, backup?.firmwareLabel ?: backup?.firmware?.toString() ?: dir.name.take(12), file.length(), health,
            backup?.sha256.orEmpty(), meta?.optLong("createdAt", dir.lastModified()) ?: dir.lastModified(),
            backup?.diagnostics?.transport.orEmpty(), backup?.verified == true, files,
            backup?.diagnostics?.uid, backup?.flashId ?: 0)
    }
}
