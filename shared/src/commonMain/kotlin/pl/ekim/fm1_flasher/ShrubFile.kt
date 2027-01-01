package pl.ekim.fm1_flasher

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.*

internal data class ShrubFirmware(val version: String, val parameterCount: Int, val layout: Int, val unitId: Int?) {
    companion object {
        // HELLO layout hash observed on the FM-1 running V2.91. Counts alone cannot identify parameter IDs.
        private const val LAYOUT_291 = 0x156B444B
        private val release = Regex("""2\.([0-9]{2}|[1-9][0-9]{2})(?:\.[0-9]{1,3})?""")

        fun recent(version: String) = (release.matchEntire(version)?.groupValues?.get(1)?.toInt() ?: 0) >= 91

        fun detect(version: String, count: Int, layout: Int, unitId: Int?): ShrubFirmware? {
            val compatible = when (version) {
                "2.75" -> count == 511
                "2.91" -> count == 517
                else -> recent(version) && count == 517 && layout == LAYOUT_291
            }
            return if (compatible) ShrubFirmware(version, count, layout, unitId) else null
        }
    }
}

internal fun ByteArray.u(i: Int) = this[i].toInt() and 255
private fun ByteArray.le(i: Int, size: Int) = Protocol.uint(this, i, size).toInt()
private fun ByteArray.ascii(i: Int, size: Int) = decodeToString(i, i + size).substringBefore('\u0000')
private fun JsonElement.binary(): ByteArray {
    require(jsonPrimitive.isString)
    return Base64.decode(jsonPrimitive.content)
}
private fun ByteArray?.encoded() = if (this == null) JsonNull else JsonPrimitive(Base64.encode(this))
private fun JsonObject.optionalBytes(key: String) = get(key)?.takeUnless { it is JsonNull }?.binary()
private fun ByteArray.put16(i: Int, value: Int) = Protocol.little(value.toLong(), 2).copyInto(this, i)

internal fun shrubRecord(key: Int, value: Int): ByteArray {
    val field = shrubFields.getValue(key)
    require(key < 511 && field.spec.accepts(value))
    return encodeShrubRecord(key, value, field.width)
}

internal fun encodeShrubRecord(key: Int, value: Int, width: Int) =
    encodeShrubRecord(key, Protocol.little(value.toLong(), width))

internal fun encodeShrubRecord(key: Int, data: ByteArray): ByteArray {
    val width = data.size
    require(key in 0..510 && width in 1..(if (key < 255) 255 else 254))
    val header = if (key < 255) byteArrayOf(key.toByte(), width.toByte())
        else byteArrayOf(-1, (width + 1).toByte(), (key - 255).toByte())
    return header + data
}

/** Sparse, length-delimited records. Keep unedited parameters (including future compound fields) byte exact. */
internal class ShrubTone(val category: Int, val patch: ByteArray) {
    val tableNames = mutableSetOf<String>()
    val extra = mutableListOf<ShrubValue>()
    val groups by lazy { ShrubGroup.read(this) }
    private val values = mutableMapOf<Int, Int>()
    private val spans = mutableMapOf<Int, IntRange>()
    init {
        require(category in 0..6 && patch.size <= 4096)
        var at = 0
        while (at < patch.size) {
            val start = at
            require(at + 2 <= patch.size)
            var key = patch.u(at++)
            val length = patch.u(at++)
            val end = at + length
            require(length > 0 && end <= patch.size)
            if (key == 255) key += patch.u(at++)
            require(key < 511 && at < end)
            if (key == 316 || key == 317) {
                val name = patch.ascii(at, end - at)
                if (name.isNotBlank()) {
                    tableNames += name
                    spans[key] = start until end
                }
            }
            val field = shrubFields[key]
            if (field != null) {
                require(end - at == field.width && key !in spans)
                val code = patch.le(at, field.width)
                values[key] = if (field.spec.min < 0 && field.width < 4 && code >= 1 shl (field.width * 8 - 1))
                    code - (1 shl (field.width * 8)) else code
                spans[key] = start until end
            } else if (key != 316 && key != 317) {
                extra += ShrubValue(key, at, end - at)
            }
            at = end
        }
    }

    /** SET_PARAMS frames cannot split a record. An empty INIT patch still needs a reset. */
    fun liveFrames(): List<ByteArray> = buildList {
        var start = 0
        var i = 0
        while (i < patch.size) {
            val end = i + 2 + patch.u(i + 1)
            require(end - i <= 256) { invalid(msg("live_incompatible")) }
            if (end - start > 256) {
                add(patch.copyOfRange(start, i))
                start = i
            }
            i = end
        }
        add(patch.copyOfRange(start, i))
    }

    private fun tableKey(id: Int) = when (id) { 0 -> 316; 13 -> 317; else -> -1 }

    operator fun get(id: Int) = when {
        id == 511 -> category
        tableKey(id) in spans -> -1
        else -> values[id] ?: shrubFields.getValue(id).initial
    }

    fun edit(changes: Map<Int, Int>, observed: Map<Int, ShrubEdit> = emptyMap()): ShrubTone {
        val extras = changes.filterKeys { it !in shrubFields }
        if (extras.isNotEmpty()) {
            // Replace only an existing value in place. Never infer defaults or generate a record.
            val edited = patch.copyOf()
            for ((id, code) in extras) {
                require(!hasDrawing(id) && observed[id]?.accepts(code) == true)
                val field = extra.single { it.id == id }
                Protocol.little(code.toLong(), field.width).copyInto(edited, field.offset)
            }
            val updated = ShrubTone(category, edited)
            return if (extras.size == changes.size) updated else updated.edit(changes - extras.keys)
        }
        val buffer = ByteArray(patch.size + changes.size * 7)
        var pos = 0
        var prev = 0
        val removed = changes.keys + changes.keys.map(::tableKey)
        for ((key, range) in spans) if (key in removed) {
            patch.copyInto(buffer, pos, prev, range.first)
            pos += range.first - prev
            prev = range.last + 1
        }
        patch.copyInto(buffer, pos, prev)
        pos += patch.size - prev
        for ((key, value) in changes) {
            val field = shrubFields.getValue(key)
            require(field.spec.accepts(value))
            if (key == 511 || value == field.initial) continue
            val record = shrubRecord(key, value)
            record.copyInto(buffer, pos)
            pos += record.size
        }
        return ShrubTone(changes[511] ?: category, buffer.copyOf(pos))
    }
}

internal class ShrubRecord(val raw: ByteArray) {
    val name: String
    val tone: ShrubTone
    private val start: Int
    init {
        require(raw.size in 18..1536)
        val version = raw.u(0)
        require(version in 1..5)
        name = raw.ascii(2, 16)
        start = if (version == 1) 18 else 20
        val end = if (version == 1) raw.size else start + raw.le(18, 2)
        require(end <= raw.size)
        if (version >= 4) {
            val tail = end + 2 + raw.le(end, 2)
            require(tail <= raw.size)
            if (version == 5) checkDrums(raw.copyOfRange(tail, raw.size))
        }
        val category = if (version < 3) listOf(0, 6, 3, 5)[raw.u(1)] else raw.u(1)
        tone = ShrubTone(category, raw.copyOfRange(start, end))
    }

    fun edited(voice: SoundVoice): ByteArray {
        val next = checkNotNull(voice.synth.shrub)
        val end = start + tone.patch.size
        val result = raw.copyOfRange(0, start) + next.patch + raw.copyOfRange(end, raw.size)
        require(result.size <= 1536)
        if (start == 20) result.put16(18, next.patch.size)
        if (tone.category != next.category) {
            require(raw.u(0) >= 3)
            result[1] = next.category.toByte()
        }
        voice.rename?.let { result.fill(0, 2, 18); it.encodeToByteArray().copyInto(result, 2) }
        return result
    }

    companion object {
        fun create(name: String, tone: ShrubTone, lanes: ByteArray?, drums: ByteArray?): ShrubRecord {
            val header = ByteArray(20)
            header[0] = if (drums == null) 3 else 5
            header[1] = tone.category.toByte()
            name.take(16).map { if (it.code in 32..126) it else ' ' }.joinToString("").encodeToByteArray().copyInto(header, 2)
            header.put16(18, tone.patch.size)
            val tail = lanes ?: byteArrayOf()
            return ShrubRecord(header + tone.patch + if (drums == null) tail else
                Protocol.little(tail.size.toLong(), 2) + tail + drums)
        }
    }
}

private fun checkDrums(bytes: ByteArray) {
    require(bytes.size in 23..1536 && bytes.u(0) == 1)
    var at = 6
    repeat(8) {
        val steps = bytes.u(at)
        val events = bytes.u(at + 1)
        require(steps in 1..64 && events <= steps)
        at += 2 + events * 3
    }
    require(bytes.u(at) <= 72 && at + 1 + bytes.u(at) * 4 == bytes.size)
}

private fun checkWave(raw: ByteArray) {
    require(raw.size in 512..81920 && raw.ascii(0, 4) == "SHWT" && raw.le(4, 2) == 1)
    require(raw.u(6) <= 16 && raw.le(16, 4) == raw.size - 512)
    require(StoredArchive.crc(raw.copyOfRange(512, raw.size)) == raw.le(20, 4))
    var used = 0
    repeat(raw.u(6)) {
        val pos = 32 + it * 12
        val frames = raw.le(pos + 6, 2)
        require(frames in 1..64 && raw.le(pos + 8, 4) == used)
        used += frames * 544
    }
    require(used == raw.size - 512)
}

internal class ShrubFile(val json: JsonObject) {
    val single = json["format"]?.jsonPrimitive?.content == "shrub-patch"
    val slots: List<ShrubRecord?>
    val waves: List<ByteArray?>
    val midi: List<Int>?
    val drums: ByteArray?
    val names: Map<Int, String>
    val sidecars = listOf("comments", "fullLanes", "fullDrums")
    val knownLayout = json["shrub"]?.jsonPrimitive?.content?.let { it == "2.75" || ShrubFirmware.recent(it) } ?: true
    val observed by lazy { observedShrubValues(slots, knownLayout = knownLayout) }
    init {
        val version = json.getValue("version").jsonPrimitive.int
        if (single) {
            require(version == 2)
            json["shrub"]?.jsonPrimitive?.content?.takeUnless { ShrubFirmware.recent(it) }?.let {
                val parts = it.split('.').map(String::toInt)
                require(parts.size == 2 && parts[0] in 1..2 && parts[1] >= 0 && (parts[0] == 1 || parts[1] <= 75))
            }
            val tone = ShrubTone(json["category"]?.jsonPrimitive?.int ?: 0, json.getValue("patch").binary())
            val lanes = json.optionalBytes("seqs") ?: json.optionalBytes("lanes")
            val patterns = json.optionalBytes("drums")?.takeIf { it.isNotEmpty() }
            val name = json["name"]?.jsonPrimitive?.content ?: "INIT"
            slots = listOf(ShrubRecord.create(name, tone, lanes, patterns))
            waves = List(3) { null }
            midi = null
            drums = null
            tables()
        } else {
            require(json["format"]?.jsonPrimitive?.content == "shrub-bank" && version == 1)
            val raw = json.getValue("slots").jsonArray
            require(raw.size == 128)
            slots = raw.map { if (it == JsonNull) null else ShrubRecord(it.binary()) }
            waves = json.getValue("banks").jsonArray.also { require(it.size == 3) }.map {
                if (it == JsonNull) null else it.binary().also(::checkWave)
            }
            midi = json["midiMap"]?.jsonArray?.let { list ->
                val result = MutableList(128) { 16383 }
                for (entry in list) {
                    val cc = entry.jsonObject.getValue("cc").jsonPrimitive.int
                    val value = entry.jsonObject.getValue("nrpn").jsonPrimitive.int
                    require(cc in 0..127 && result[cc] == 16383 && value in 0..16382)
                    result[cc] = value
                }
                result
            }
            drums = json.optionalBytes("drums")?.also(::checkDrums)
            for (key in sidecars) json[key]?.let { require(it.jsonArray.size == 128) }
        }
        names = slots.mapIndexedNotNull { i, record -> record?.let { i to it.name } }.toMap()
    }

    fun bytes() = json.toString().encodeToByteArray().also { require(it.size <= LIMIT) }

    fun missingTables(): Set<String> = slots.filterNotNull().flatMap { it.tone.tableNames }.toSet() - tables().keys

    private fun tables(): Map<String, ByteArray> = buildMap {
        for (image in waves.filterNotNull()) repeat(image.u(6)) { i ->
            val at = 32 + 12 * i
            val start = 512 + image.le(at + 8, 4)
            put(image.ascii(at, 6), image.copyOfRange(start, start + image.le(at + 6, 2) * 544))
        }
        if (single) for (value in json["tables"]?.jsonArray.orEmpty()) {
            val table = value.jsonObject
            val name = table.getValue("name").jsonPrimitive.content
            val frames = table.getValue("frames").jsonPrimitive.int
            val bytes = table.getValue("data").binary()
            require(name.length in 1..5 && name.all { it.code in 32..126 } && frames in 1..64 && bytes.size == frames * 544)
            put(name, bytes)
        }
    }

    fun checkLiveTables(names: Set<String>, device: List<ByteArray?>) {
        val expected = tables()
        val installed = capture(List(128) { null }, device, List(128) { 16383 }, null).tables()
        require(names.all { name -> expected[name]?.contentEquals(installed[name]) == true }) {
            invalid(msg("live_tables"))
        }
    }

    private fun mergeTables(output: MutableList<ByteArray?>, available: MutableMap<String, ByteArray>,
                            source: ShrubFile, used: Set<String>) {
        val tables = source.tables()
        for (name in used) {
            val data = tables[name] ?: failed(msg("shrub_tables"))
            val previous = available[name]
            if (previous != null) {
                check(previous.contentEquals(data)) { failed(msg("shrub_tables")) }
                continue
            }
            val index = output.indexOfFirst { it == null || it.u(6) < 16 && it.size + data.size <= 81920 }
            check(index >= 0) { failed(msg("shrub_tables")) }
            val base = output[index] ?: ByteArray(512).also {
                "SHWT".encodeToByteArray().copyInto(it)
                it[4] = 1
                "USER ${index + 1}".encodeToByteArray().copyInto(it, 8)
            }
            val image = base + data
            val at = 32 + image.u(6) * 12
            image[6]++
            image.fill(0, at, at + 12)
            name.encodeToByteArray().copyInto(image, at)
            image.put16(at + 6, data.size / 544)
            Protocol.little(base.size - 512L, 4).copyInto(image, at + 8)
            Protocol.little(image.size - 512L, 4).copyInto(image, 16)
            Protocol.little(StoredArchive.crc(image.copyOfRange(512, image.size)).toLong(), 4).copyInto(image, 20)
            output[index] = image
            available[name] = data
        }
    }

    fun extract(slot: Int): ByteArray {
        require(!single)
        val record = checkNotNull(slots[slot])
        val raw = record.raw
        val version = raw.u(0)
        val end = if (version == 1) raw.size else 20 + record.tone.patch.size
        val start = if (version >= 4) end + 2 else end
        val tail = if (version >= 4) start + raw.le(end, 2) else raw.size
        fun full(key: String) = json[key]?.jsonArray?.get(slot)?.takeUnless { it is JsonNull }?.binary()
        val lanes = (if (version < 5) full("fullLanes") else null) ?: raw.copyOfRange(start, tail)
        val patterns = if (version == 5) raw.copyOfRange(tail, raw.size) else full("fullDrums")
        // A legacy v4 single-pattern payload cannot be interpreted as a full drum bank.
        check(version != 4 || tail == raw.size || patterns != null) { failed(msg("shrub_legacy")) }
        val tables = tables()
        return ShrubFile(buildJsonObject {
            put("format", "shrub-patch")
            put("version", 2)
            put("shrub", json["shrub"] ?: JsonPrimitive("2.75"))
            put("name", record.name)
            put("category", record.tone.category)
            put("patch", record.tone.patch.encoded())
            if (lanes.isNotEmpty()) put(if (lanes.u(0) == 2) "seqs" else "lanes", lanes.encoded())
            if (patterns != null) put("drums", patterns.encoded())
            if (record.tone.tableNames.isNotEmpty()) put("tables", buildJsonArray {
                for (name in record.tone.tableNames) {
                    val bytes = tables[name] ?: failed(msg("shrub_tables"))
                    add(buildJsonObject {
                        put("name", name)
                        put("frames", bytes.size / 544)
                        put("data", bytes.encoded())
                    })
                }
            })
        }).bytes()
    }

    fun withPreset(source: ShrubFile, slot: Int): ShrubFile {
        require(!single && source.single && slot in 0..127)
        val record = checkNotNull(source.slots.first())
        val images = waves.toMutableList()
        mergeTables(images, tables().toMutableMap(), source, record.tone.tableNames)
        val rows = slots.map { it?.raw }.toMutableList()
        rows[slot] = record.raw
        return capture(rows, images, checkNotNull(midi), drums)
    }

    fun edited(name: String, draft: SoundDraft, load: (String) -> ShrubFile): ByteArray {
        val next = json.toMutableMap()
        if (single) {
            val voice = draft.voices.getValue(0)
            val tone = checkNotNull(voice.synth.shrub)
            next["patch"] = tone.patch.encoded()
            next["category"] = JsonPrimitive(tone.category)
            voice.rename?.let { next["name"] = JsonPrimitive(it) }
        } else {
            val images = waves.toMutableList()
            val available = tables().toMutableMap()
            val records = MutableList<JsonElement>(128) { JsonNull }
            val extras = sidecars.associateWith { key -> MutableList<JsonElement>(128) {
                if (key == "comments") JsonPrimitive("") else JsonNull
            } }
            for ((id, group) in draft.voices.entries.groupBy { it.value.origin }) {
                val source = if (id == draft.base.id) this else load(id)
                if (source !== this) mergeTables(images, available, source,
                    group.flatMap { checkNotNull(it.value.synth.shrub).tableNames }.toSet())
                for ((to, voice) in group) {
                    val original = if (voice.slot < 0) ShrubRecord.create("INIT", ShrubTone(0, byteArrayOf()), null, null)
                        else checkNotNull(source.slots[voice.slot])
                    records[to] = original.edited(voice).encoded()
                    if (voice.slot >= 0) for (key in sidecars) source.json[key]?.jsonArray?.let {
                        extras.getValue(key)[to] = it[voice.slot]
                    }
                }
            }
            next["name"] = JsonPrimitive(name)
            next["slots"] = JsonArray(records)
            next["banks"] = JsonArray(images.map { it.encoded() })
            for ((key, values) in extras) if (key in next || values.any { it != JsonNull && it != JsonPrimitive("") })
                next[key] = JsonArray(values)
        }
        return ShrubFile(JsonObject(next)).bytes()
    }

    companion object {
        const val LIMIT = 2 * 1024 * 1024
        fun parse(bytes: ByteArray): ShrubFile {
            require(bytes.size in 1..LIMIT)
            return ShrubFile(Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject)
        }

        fun capture(slots: List<ByteArray?>, waves: List<ByteArray?>, midi: List<Int>, drums: ByteArray?,
                    firmware: ShrubFirmware? = null) =
            ShrubFile(buildJsonObject {
                put("format", "shrub-bank")
                put("version", 1)
                if (firmware != null) put("shrub", firmware.version)
                put("slots", JsonArray(slots.map { it.encoded() }))
                put("banks", JsonArray(waves.map { it.encoded() }))
                put("midiMap", buildJsonArray {
                    midi.forEachIndexed { cc, value -> if (value != 16383) add(buildJsonObject {
                        put("cc", cc)
                        put("nrpn", value)
                    }) }
                })
                if (drums != null) put("drums", drums.encoded())
            })
    }
}
