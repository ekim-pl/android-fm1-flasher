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

    // ZipInputStream only checks local records. Cross-check the directory before publication.
    private fun validateDirectory(raw: ByteArray, entries: Map<String, ZipEntry>) {
        fun short(i: Int) = (raw[i].toInt() and 255) or ((raw[i+1].toInt() and 255) shl 8)
        fun uint(i: Int) = short(i).toLong() + (short(i+2).toLong() shl 16)
        val end = raw.size - 22
        val start = uint(end + 16)
        require(start + uint(end + 12) == end.toLong())
        var cursor = start.toInt()
        val seen = mutableSetOf<String>()
        val offsets = mutableSetOf<Long>()
        repeat(5) {
            require(cursor + 46 <= end && uint(cursor) == 0x02014b50L)
            val length = short(cursor + 28)
            val next = cursor + 46 + length + short(cursor + 30) + short(cursor + 32)
            require(next <= end && short(cursor + 34) == 0)
            val path = raw.decodeToString(cursor + 46, cursor + 46 + length, throwOnInvalidSequence = true)
            val entry = entries.getValue(path)
            require(seen.add(path) && short(cursor+10) == entry.method && uint(cursor+16) == entry.crc &&
                uint(cursor+20) == entry.compressedSize && uint(cursor+24) == entry.size)
            val offset = uint(cursor + 42)
            require(offsets.add(offset) && offset + 30 + length <= start)
            val local = offset.toInt()
            require(uint(local) == 0x04034b50L && short(local+26) == length &&
                short(local+6) == short(cursor+8) && short(local+8) == entry.method &&
                raw.decodeToString(local+30, local+30+length) == path)
            cursor = next
        }
        require(cursor == end && seen == entries.keys)
    }

    fun importSet(input: InputStream): BankSetRef {
        val raw = input.readNBytes(98305)
        require(raw.size in 22..98304)
        // Our exchange format has no ZIP comment or multipart archives.
        val end = raw.takeLast(22)
        require(end.take(4) == listOf<Byte>(80, 75, 5, 6) && end.slice(4..11) == listOf<Byte>(0,0,0,0,5,0,5,0)
            && end.takeLast(2) == listOf<Byte>(0,0))
        val allowed = BankSlot.entries.map { "$it.syx" } + "manifest.json"
        val entries = mutableMapOf<String, ZipEntry>()
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(raw.inputStream()).use { zip ->
            var remaining = 65536
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name
                require(path in allowed && path !in files)
                val bytes = zip.readNBytes(remaining + 1)
                remaining -= bytes.size
                require(remaining >= 0)
                entries[path] = entry
                files[path] = bytes
            }
        }
        require(files.size == 5)
        validateDirectory(raw, entries)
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
