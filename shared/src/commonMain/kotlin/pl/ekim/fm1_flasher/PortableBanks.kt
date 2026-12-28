@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)
package pl.ekim.fm1_flasher

import kotlin.uuid.Uuid
import kotlinx.serialization.json.*

/** Serialized by PortableAppBackend. Bank files are immutable and a single atomic
 * index publishes all four slots together, even across a process interruption. */
class PortableBanks(
    private val storage: AppStorage, private val builtin: String,
    private val fetch: (String, Int) -> ByteArray,
) {
    private val factory by lazy {
        entries("factory", parseObject(builtin)).also {
            require(it.map { row -> row.key }.toSet() == BankSlot.entries.map { slot -> "factory/$slot" }.toSet())
        }
    }

    private fun https(url: String): String {
        require(url.length <= 2048 && '%' !in url && url.none { it.isWhitespace() || it.isISOControl() })
        require(UrlScope.canonical(url) == url)
        return url
    }

    private fun entries(source: String, catalog: JsonObject): List<BankEntry> {
        require(catalog["schema"] == JsonPrimitive(1))
        val rows = catalog.getValue("banks").jsonArray
        require(rows.size <= 256)
        val scope = source.substringBeforeLast('/') + "/"
        val prefix = if (source == "factory") source else FirmwarePackage.sha256(https(source).encodeToByteArray())
        return rows.mapNotNull {
            val row = it.jsonObject
            fun field(key: String) = row.getValue(key).jsonPrimitive.let { v ->
                require(v.isString && v.content.isNotBlank() && v.content.length <= 2048 && v.content.none(Char::isISOControl))
                v.content
            }
            val id = field("id")
            if (source == "factory" && id == "packed") return@mapNotNull null
            require(id.matches(Regex("[a-zA-Z0-9_-]{1,80}")) && field("format") == "syx")
            require(row["size"] == JsonPrimitive(Dx7Bank.SIZE) && field("sha256").matches(Regex("[a-f0-9]{64}")))
            val url = https(field("url"))
            require(source == "factory" || url.startsWith(scope))
            BankEntry("$prefix/$id", field("name"), field("author"), field("tags"), field("revision"),
                field("sha256"), url, https(field("origin")), https(field("license")))
        }.also { require(it.distinctBy(BankEntry::key).size == it.size) }
    }

    private fun file(hash: String): String {
        require(hash.matches(Regex("[a-f0-9]{64}")))
        return "banks/$hash.syx"
    }

    fun load(ref: BankRef): Dx7Bank {
        val raw = checkNotNull(storage.read(file(ref.sha256), Dx7Bank.SIZE))
        check(FirmwarePackage.sha256(raw) == ref.sha256)
        return Dx7Bank.parseSyx(raw).also { check(it.payloadHash == ref.payloadHash) }
    }

    private inner class Index {
        val path = "banks/index.json"
        val limit = 4 * 1024 * 1024
        val root = storage.read(path, limit)?.let { parseObject(it.decodeToString(throwOnInvalidSequence = true)) }
        init { if (root != null) require(root["schema"] == JsonPrimitive(1)) }
        private fun table(key: String) = root?.getValue(key)?.jsonObject.orEmpty().toMutableMap()
        val rows = table("banks")
        val sets = table("sets")
        val sources = table("sources")
        val pins = table("pins")
        val stars = table("stars")
        var query = root?.string("query").orEmpty()
        var filter = root?.number("filter")?.toInt() ?: 0
        fun catalog() = factory + sources.keys.sorted().flatMap { entries(it, sources.getValue(it).jsonObject) }
        fun ref(id: String) = rows.getValue(id).jsonObject.run {
            BankRef(id, string("name"), string("hash"), string("payload"), string("source"),
                string("revision"), number("created"), string("provenance"))
        }
        fun set(id: String) = sets.getValue(id).jsonObject.run {
            BankSetRef(id, string("name"), BankSlot.entries.associateWith { ref(string(it.name)) }, number("created"))
        }
        fun save() {
            val bytes = buildJsonObject {
                put("schema", 1)
                put("banks", JsonObject(rows)); put("sets", JsonObject(sets))
                put("sources", JsonObject(sources)); put("pins", JsonObject(pins))
                put("stars", JsonObject(stars)); put("query", query); put("filter", filter)
            }.toString().encodeToByteArray()
            require(bytes.size <= limit)
            storage.write(path, bytes)
        }
        fun add(bytes: ByteArray, name: String, entry: BankEntry? = null): String {
            val bank = Dx7Bank.parseSyx(bytes)
            val hash = FirmwarePackage.sha256(bytes)
            if (entry != null) require(hash == entry.sha256)
            val id = Uuid.random().toString()
            rows[id] = buildJsonObject {
                put("name", name.trim().take(128).ifBlank { "DX7" })
                put("hash", hash); put("payload", bank.payloadHash); put("created", epochMillis())
                if (entry != null) {
                    put("source", entry.key); put("revision", entry.revision)
                    put("provenance", listOf(entry.author, entry.origin, entry.license).joinToString("\n"))
                }
            }
            if (storage.size(file(hash)) == null) storage.write(file(hash), bytes)
            load(ref(id))
            return id
        }
        fun saveSet(slots: Map<BankSlot, String>, name: String): String {
            require(slots.size == 4)
            val setId = Uuid.random().toString()
            sets[setId] = buildJsonObject {
                put("name", name.trim().take(128).ifBlank { "DX7" }); put("created", epochMillis())
                for (slot in BankSlot.entries) {
                    val id = slots.getValue(slot)
                    load(ref(id))
                    put(slot.name, id)
                }
            }
            return setId
        }
        fun addSet(banks: List<Dx7Bank>, name: String): String {
            require(banks.size == 4)
            return saveSet(BankSlot.entries.associateWith { add(banks[it.ordinal].syx(), "$name · $it") }, name)
        }
        fun refresh(url: String) {
            val max = 256 * 1024
            val bytes = fetch(https(url), max)
            require(bytes.size <= max)
            val catalog = parseObject(bytes.decodeToString(throwOnInvalidSequence = true))
            for (row in entries(url, catalog)) {
                val key = row.key + "/" + row.revision
                val value = JsonPrimitive(row.sha256)
                require(key !in pins || pins[key] == value)
                pins[key] = value
            }
            sources[url] = catalog
            require(sources.size <= 16)
        }
        fun clearDownloads() {
            val protected = InstrumentSetStore(storage).protectedBanks()
            val pinned = sets.keys.flatMap { set(it).slots.values.map(BankRef::id) }.toSet()
            val remove = rows.keys.map(::ref).filter { it.source.isNotEmpty() && it.id !in pinned && it.id !in protected }
            remove.forEach { rows.remove(it.id) }
            save()
            val keep = rows.keys.map { ref(it).sha256 }.toSet()
            remove.map { it.sha256 }.toSet().minus(keep).forEach { storage.remove(file(it)) }
        }
    }

    fun view(): BankLibraryView {
        val index = Index()
        val local = index.rows.keys.map(index::ref).sortedByDescending { it.created }
        val decoded = local.mapNotNull { ref -> runCatching { ref.id to load(ref) }.getOrNull() }.toMap()
        val catalog = runCatching { index.catalog() }.getOrNull()
        return BankLibraryView(catalog.orEmpty(), local, index.sets.keys.map(index::set).sortedByDescending { it.created },
            index.stars.keys, decoded.mapValues { List(32, it.value::voiceName) }, index.query, index.filter,
            index.sources.keys.sorted(), catalog == null, decoded)
    }

    fun saveCapture(banks: List<Dx7Bank>, name: String) = with(Index()) {
        val id = if (banks.size == 1) add(banks.single().syx(), name) else addSet(banks, name)
        save()
        id
    }

    fun run(action: BankAction, offline: Boolean, input: ByteArray? = null): ByteArray? = with(Index()) {
        fun acquire(entry: BankEntry): String {
            val existing = rows.keys.map(::ref).singleOrNull { it.source == entry.key && it.revision == entry.revision }
            if (existing != null) {
                check(existing.sha256 == entry.sha256)
                load(existing)
                return existing.id
            }
            check(!offline)
            return add(fetch(entry.url, entry.size), entry.name, entry)
        }
        val id = action.id
        val name = action.name
        val op = if (action.op == BankOp.IMPORT_FILE) Dx7Bank.importFormat(requireNotNull(input)) else action.op
        when (op) {
            BankOp.FILTER -> { query = name.take(128); filter = id.toInt().coerceIn(0, 3) }
            BankOp.FAVORITE -> if (id in stars) stars.remove(id) else stars[id] = JsonPrimitive(true)
            BankOp.SYX -> add(requireNotNull(input), name)
            BankOp.PACKED -> addSet(Dx7Bank.splitPacked128(requireNotNull(input)), name)
            BankOp.ZIP -> {
                val (label, banks) = BankZip.decode(requireNotNull(input))
                addSet(banks, label)
            }
            BankOp.SAVE_SET -> saveSet(action.slots, name)
            BankOp.EXPORT -> return load(ref(id)).syx()
            BankOp.EXPORT_SET -> return BankZip.encode(set(id), ::load)
            BankOp.EDIT -> {
                require(action.edits.size in 1..256 && name.isNotBlank())
                val editor = BankEditor(load(ref(id)))
                val loaded = mutableMapOf<String, Dx7Bank>()
                action.edits.forEach { edit ->
                    editor.copyVoice(edit.index, loaded.getOrPut(edit.sourceId) { load(ref(edit.sourceId)) }, edit.from)
                }
                add(editor.current.syx(), name)
            }
            BankOp.REFRESH_SOURCE -> { check(!offline); refresh(id) }
            BankOp.REMOVE_SOURCE -> sources.remove(id)
            BankOp.DOWNLOAD -> acquire(catalog().single { it.key == id && it.sha256 == name })
            BankOp.FACTORY -> {
                fun slot(which: BankSlot) = acquire(factory.single { it.key == "factory/$which" })
                if (id.isEmpty()) saveSet(BankSlot.entries.associateWith(::slot), "FM-1 · KingParamount")
                else slot(BankSlot.valueOf(id))
            }
            BankOp.CLEAR -> { clearDownloads(); return null }
            else -> error("Not a library operation")
        }
        save()
        null
    }
}
