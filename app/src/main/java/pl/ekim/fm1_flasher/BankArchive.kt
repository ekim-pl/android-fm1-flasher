package pl.ekim.fm1_flasher

import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONObject

class BankArchive(private val library: BankLibrary) {
    fun exportSet(set: BankSetRef, output: OutputStream) {
        val slots = JSONObject()
        ZipOutputStream(output).use { zip ->
            fun write(path: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
            BankSlot.entries.forEach { slot ->
                val ref = set.slots.getValue(slot)
                write("$slot.syx", library.load(ref).syx())
                slots.put(slot.name, JSONObject().put("file", "$slot.syx").put("sha256", ref.sha256))
            }
            write("manifest.json", JSONObject().put("schema", 1).put("name", set.name)
                .put("slots", slots).toString().toByteArray())
        }
    }

    fun importSet(input: InputStream): BankSetRef {
        val raw = input.readNBytes(98305)
        require(raw.size in 22..98304)
        // Our exchange format has no ZIP comment or multipart archives.
        val end = raw.takeLast(22)
        require(end.take(4) == listOf<Byte>(80, 75, 5, 6) && end.slice(4..11) == listOf<Byte>(0,0,0,0,5,0,5,0)
            && end.takeLast(2) == listOf<Byte>(0,0))
        val allowed = BankSlot.entries.map { "$it.syx" } + "manifest.json"
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(raw.inputStream()).use { zip ->
            var remaining = 65536
            while (true) {
                val path = zip.nextEntry?.name ?: break
                require(path in allowed && path !in files)
                val bytes = zip.readNBytes(remaining + 1)
                remaining -= bytes.size
                require(remaining >= 0)
                files[path] = bytes
            }
        }
        require(files.size == 5)
        val manifest = JSONObject(files.getValue("manifest.json").decodeToString(throwOnInvalidSequence = true))
        val slots = manifest.getJSONObject("slots")
        require(manifest.getInt("schema") == 1 && slots.length() == 4)
        val banks = BankSlot.entries.map { slot ->
            val row = slots.getJSONObject(slot.name)
            val bytes = files.getValue("$slot.syx")
            require(row.getString("file") == "$slot.syx" && FirmwarePackage.sha256(bytes) == row.getString("sha256"))
            Dx7Bank.parseSyx(bytes)
        }
        return library.importSet(banks, manifest.getString("name"))
    }
}
