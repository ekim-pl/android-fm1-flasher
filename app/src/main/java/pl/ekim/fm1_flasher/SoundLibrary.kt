package pl.ekim.fm1_flasher

import java.io.File
import java.util.UUID

/** A single atomic file per copy. The digest covers both the display name and the bank. */
internal class SoundLibrary(private val dir: File) {
    private fun path(id: String): File {
        require(id.matches(Regex("[a-f0-9]{64}")))
        return File(dir, "$id.bank")
    }

    private fun read(id: String): Pair<String, ByteArray> {
        val file = path(id)
        require(file.length() in 1L..(UserBank.FILE_LIMIT + 512L))
        val data = file.readBytes()
        check(FirmwarePackage.sha256(data) == id)
        val end = data.indexOf(0)
        require(end in 37..511)
        return data.decodeToString(36, end) to data.copyOfRange(end + 1, data.size)
    }

    fun bytes(id: String) = read(id).second
    fun load(id: String) = UserBank.parse(bytes(id))

    fun inspect(id: String): Pair<SoundBank, ByteArray> {
        val (name, raw) = read(id)
        return SoundBank.describe(id, name, UserBank.parse(raw)) to raw
    }

    fun list(): List<SoundBank> = dir.listFiles().orEmpty().filter { it.extension == "bank" }
        .sortedByDescending { it.lastModified() }.mapNotNull { item ->
            runCatching {
                inspect(item.nameWithoutExtension).first
            }.getOrNull()
        }

    fun save(label: String, raw: ByteArray): SoundBank {
        val file = UserBank.parse(raw)
        val name = label.filterNot { it.isISOControl() }.trim().take(96).ifBlank { file.firmware.name }
        val data = (UUID.randomUUID().toString() + name + "\u0000").encodeToByteArray() + raw
        val id = FirmwarePackage.sha256(data)
        LocalLibrary.atomicWrite(path(id), data)
        return SoundBank.describe(id, name, file)
    }

    fun delete(id: String) { check(path(id).delete()) }
}
