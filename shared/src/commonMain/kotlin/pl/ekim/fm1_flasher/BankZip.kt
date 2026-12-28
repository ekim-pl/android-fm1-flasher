package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

internal expect fun inflateBankEntry(raw: ByteArray, size: Int): ByteArray

private const val LOCAL = 0x04034b50
private const val CENTRAL = 0x02014b50
private const val END = 0x06054b50

/** Flat, uncompressed Android-compatible exchange files for banks and verified MIDI backups. */
internal object StoredArchive {
    fun crc(bytes: ByteArray): Int {
        var value = -1
        for (byte in bytes) {
            value = value xor (byte.toInt() and 255)
            repeat(8) { value = (value ushr 1) xor (if (value and 1 == 1) 0xedb88320.toInt() else 0) }
        }
        return value.inv()
    }

    fun encode(files: Map<String, ByteArray>): ByteArray {
        require(files.size in 1..16 && files.keys.all { it.matches(Regex("[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,127}")) })
        val length = 22L + files.entries.sumOf { (name, data) -> 76L + name.length * 2 + data.size }
        require(length <= 2 * 1024 * 1024)
        val out = ByteArray(length.toInt())
        var at = 0
        fun short(value: Int) { out[at++] = value.toByte(); out[at++] = (value ushr 8).toByte() }
        fun int(value: Int) { short(value); short(value ushr 16) }
        fun append(bytes: ByteArray) { bytes.copyInto(out, at); at += bytes.size }
        fun header(path: String, data: ByteArray) {
            short(20); short(0); short(0); short(0); short(33)
            int(crc(data)); int(data.size); int(data.size); short(path.length); short(0)
        }
        val offsets = mutableMapOf<String, Int>()
        files.forEach { (path, data) ->
            offsets[path] = at
            int(LOCAL); header(path, data); append(path.encodeToByteArray()); append(data)
        }
        val start = at
        files.forEach { (path, data) ->
            int(CENTRAL); short(20); header(path, data)
            short(0); short(0); short(0); int(0); int(offsets.getValue(path)); append(path.encodeToByteArray())
        }
        val size = at - start
        int(END); short(0); short(0); short(files.size); short(files.size); int(size); int(start); short(0)
        check(at == out.size)
        return out
    }

    /** Strict flat ZIP reader. Bound each file and the combined output before inflation. */
    fun decode(raw: ByteArray, limits: Map<String, IntRange>, required: Set<String>, total: Int): Map<String, ByteArray> {
        require(raw.size >= 22)
        fun short(i: Int) = (raw[i].toInt() and 255) or ((raw[i+1].toInt() and 255) shl 8)
        fun int(i: Int) = short(i) or (short(i+2) shl 16)
        fun name(start: Int, length: Int) = raw.decodeToString(start, start + length, throwOnInvalidSequence = true)
        val end = raw.size - 22
        require(int(end) == END && int(end + 4) == 0 && short(end + 20) == 0)
        val count = short(end + 8)
        require(count in required.size..limits.size && short(end + 10) == count)
        val start = int(end + 16)
        require(start in 1 until end && int(end + 12) == end - start)
        val files = mutableMapOf<String, ByteArray>()
        var directory = start
        var local = 0
        var remaining = total
        repeat(count) {
            val d = directory
            require(d + 46 <= end && int(d) == CENTRAL && short(d + 34) == 0)
            val length = short(d + 28)
            directory += 46 + length + short(d + 30) + short(d + 32)
            require(directory <= end)
            val path = name(d + 46, length)
            require(path in limits && path !in files)
            val flags = short(d + 8)
            val method = short(d + 10)
            val packed = int(d + 20)
            val size = int(d + 24)
            require(method in listOf(0, 8) && flags and 0x808.inv() == 0)
            require(packed in 1..start && size in 1..remaining && size in limits.getValue(path))
            remaining -= size
            require(int(d + 42) == local && local + 30 + length <= start && int(local) == LOCAL)
            require(short(local + 6) == flags && short(local + 8) == method && short(local + 26) == length)
            require(name(local + 30, length) == path)
            val offset = local + 30 + length + short(local + 28)
            require(offset + packed <= start)
            var next = offset + packed
            val descriptor = if (flags and 8 != 0) {
                require(next + 16 <= start && int(next) == 0x08074b50)
                next += 16
                next - 12
            } else local + 14
            require(int(descriptor) == int(d + 16) && int(descriptor + 4) == packed && int(descriptor + 8) == size)
            local = next
            val data = raw.copyOfRange(offset, offset + packed)
            val bytes = if (method == 8) inflateBankEntry(data, size) else data
            require(bytes.size == size && StoredArchive.crc(bytes) == int(d + 16))
            files[path] = bytes
        }
        require(directory == end && local == start)
        require(files.keys.containsAll(required))
        return files
    }
}

/** Bounded Android A–D exchange format. No paths are ever extracted to disk. */
internal object BankZip {
    private val paths = BankSlot.entries.map { "$it.syx" } + "manifest.json"
    // Stored entries are understood by ZipInputStream and require no compression dependency.
    fun encode(set: BankSetRef, load: (BankRef) -> Dx7Bank): ByteArray {
        val files = mutableMapOf<String, ByteArray>()
        val manifest = buildJsonObject {
            put("schema", 1); put("name", set.name)
            putJsonObject("slots") {
                for (slot in BankSlot.entries) {
                    val ref = set.slots.getValue(slot)
                    files["$slot.syx"] = load(ref).syx()
                    putJsonObject(slot.name) { put("file", "$slot.syx"); put("sha256", ref.sha256) }
                }
            }
        }
        files["manifest.json"] = manifest.toString().encodeToByteArray()
        return StoredArchive.encode(files).also { require(it.size <= 65536) }
    }

    fun decode(raw: ByteArray): Pair<String, List<Dx7Bank>> {
        require(raw.size in 22..98304)
        val limits = paths.associateWith { if (it == "manifest.json") 1..65536 else Dx7Bank.SIZE..Dx7Bank.SIZE }
        val files = StoredArchive.decode(raw, limits, limits.keys, 65536)
        val manifest = parseObject(files.getValue("manifest.json").decodeToString(throwOnInvalidSequence = true))
        val slots = manifest.getValue("slots").jsonObject
        require(manifest["schema"] == JsonPrimitive(1) && slots.size == 4)
        return manifest.getValue("name").jsonPrimitive.content to BankSlot.entries.map { slot ->
            val row = slots.getValue(slot.name).jsonObject
            val bytes = files.getValue("$slot.syx")
            require(row.string("file") == "$slot.syx" && FirmwarePackage.sha256(bytes) == row.string("sha256"))
            Dx7Bank.parseSyx(bytes)
        }
    }
}
