package pl.ekim.fm1_flasher

import java.io.File
import java.util.UUID

/** A single atomic file per copy. The digest covers both the display name and the bank. */
internal class SoundLibrary(private val dir: File) {
    private fun path(id: String): File {
        require(id.matches(Regex("[a-f0-9]{64}")))
        return File(dir, "$id.bank")
    }

    private fun read(id: String, file: File = path(id)): Pair<String, ByteArray> {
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

    fun migrate(plan: SoundMigration, name: String): SoundBank {
        require(name.isNotBlank())
        val source = load(plan.sourceId)
        val target = load(plan.targetId)
        val raw = plan.encode(source, target)
        return store(name, raw) { saved ->
            plan.verify(source, target, saved)
            // Revalidate both digests before publishing the new copy.
            bytes(plan.sourceId)
            bytes(plan.targetId)
        }
    }

    fun save(label: String, raw: ByteArray): SoundBank = store(label, raw, null)

    private fun store(label: String, raw: ByteArray, verify: ((UserBank) -> Unit)?): SoundBank {
        val file = UserBank.parse(raw)
        val name = label.filterNot { it.isISOControl() }.trim().take(96).ifBlank { file.firmware.name }
        val data = (UUID.randomUUID().toString() + name + "\u0000").encodeToByteArray() + raw
        val id = FirmwarePackage.sha256(data)
        val bank = SoundBank.describe(id, name, file)
        val destination = path(id)
        check(!destination.exists())
        LocalLibrary.atomicWriteVerified(destination, data) { temp ->
            if (verify != null) verify(UserBank.parse(read(id, temp).second))
        }
        return bank
    }

    fun delete(id: String) { check(path(id).delete()) }
}
