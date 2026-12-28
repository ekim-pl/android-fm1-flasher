package pl.ekim.fm1_flasher

import java.io.File
import java.util.UUID
import org.json.JSONObject

/** All calls are serialized by FlasherWorker. A single atomic index publishes complete sets. */
class BankLibrary(private val dir: File, private val available: (File) -> Long = File::getUsableSpace) {
    private val catalog = File(dir, "sources.json")
    internal fun sources() = if (catalog.exists()) JSONObject(catalog.readText())
        else JSONObject().put("active", JSONObject()).put("pins", JSONObject())

    internal fun saveSources(value: JSONObject) {
        val bytes = value.toString().toByteArray()
        require(bytes.size <= 4 * 1024 * 1024)
        space(bytes.size)
        LocalLibrary.atomicWrite(catalog, bytes)
    }

    private val index = File(dir, "index.json")
    private fun read() = if (index.exists()) JSONObject(index.readText()).also { check(it.getInt("schema") == 1) }
        else JSONObject().put("schema", 1).put("banks", JSONObject()).put("sets", JSONObject()).put("stars", JSONObject())

    private fun commit(json: JSONObject) {
        val bytes = json.toString().toByteArray()
        space(bytes.size)
        LocalLibrary.atomicWrite(index, bytes)
        check(index.readBytes().contentEquals(bytes))
    }

    private fun space(bytes: Int) {
        check((dir.isDirectory || dir.mkdirs()) && available(dir) >= bytes + 65536L) { "DX7 • storage" }
    }
    private fun file(hash: String): File {
        require(hash.matches(Regex("[a-f0-9]{64}")))
        return File(dir, "$hash.syx")
    }
    private fun ref(rows: JSONObject, id: String) = rows.getJSONObject(id).run {
        BankRef(id, getString("name"), getString("hash"), getString("payload"), getString("source"),
            getString("revision"), getLong("created"), optString("provenance"))
    }
    private fun refs(json: JSONObject) = json.getJSONObject("banks").let { rows ->
        rows.keys().asSequence().map { ref(rows, it) }.sortedByDescending { it.created }.toList()
    }
    private fun sets(json: JSONObject) = json.getJSONObject("sets").let { sets ->
        sets.keys().asSequence().map { id ->
            val row = sets.getJSONObject(id)
            BankSetRef(id, row.getString("name"), BankSlot.entries.associateWith {
                ref(json.getJSONObject("banks"), row.getString(it.name))
            }, row.getLong("created"))
        }.sortedByDescending { it.created }.toList()
    }
    fun list() = refs(read())
    fun sets() = sets(read())
    fun load(ref: BankRef): Dx7Bank {
        val f = file(ref.sha256)
        check(f.length() == Dx7Bank.SIZE.toLong())
        val raw = f.readBytes()
        check(FirmwarePackage.sha256(raw) == ref.sha256) { "DX7 • SHA-256" }
        return Dx7Bank.parseSyx(raw).also { check(it.payloadHash == ref.payloadHash) }
    }
    private fun add(json: JSONObject, raw: ByteArray, name: String, source: String, revision: String, provenance: String): BankRef {
        val bank = Dx7Bank.parseSyx(raw)
        val hash = FirmwarePackage.sha256(raw)
        if (source.isNotEmpty()) refs(json).find { it.source == source && it.revision == revision }?.let {
            require(it.sha256 == hash) { "DX7 • revision SHA-256" }
            load(it)
            return it
        }
        val id = UUID.randomUUID().toString()
        val row = JSONObject().put("name", name.trim().take(128).ifBlank { "DX7" })
            .put("hash", hash).put("payload", bank.payloadHash).put("source", source)
            .put("revision", revision).put("created", System.currentTimeMillis()).put("provenance", provenance)
        val rows = json.getJSONObject("banks").put(id, row)
        space(raw.size)
        if (!file(hash).exists()) LocalLibrary.atomicWrite(file(hash), raw)
        return ref(rows, id).also { load(it) }
    }
    fun importSyx(raw: ByteArray, name: String) = save(raw, name, "", "")
    fun save(raw: ByteArray, name: String, source: String, revision: String, provenance: String = ""): BankRef {
        val json = read()
        val ref = add(json, raw, name, source, revision, provenance)
        commit(json)
        return ref
    }
    fun importSet(banks: List<Dx7Bank>, name: String): BankSetRef {
        require(banks.size == 4)
        val json = read()
        val slots = BankSlot.entries.associateWith { add(json, banks[it.ordinal].syx(), "$name · $it", "", "", "") }
        return publish(json, slots, name)
    }
    fun saveSet(slots: Map<BankSlot, BankRef>, name: String = "DX7") = publish(read(), slots, name)
    private fun publish(json: JSONObject, slots: Map<BankSlot, BankRef>, name: String): BankSetRef {
        require(slots.keys == BankSlot.entries.toSet())
        val id = UUID.randomUUID().toString()
        val row = JSONObject().put("name", name.trim().take(128).ifBlank { "DX7" }).put("created", System.currentTimeMillis())
        for ((key, bank) in slots) {
            require(ref(json.getJSONObject("banks"), bank.id) == bank)
            load(bank)
            row.put(key.name, bank.id)
        }
        json.getJSONObject("sets").put(id, row)
        commit(json)
        return sets().single { it.id == id }.also { it.slots.values.forEach(::load) }
    }
    fun clearDownloads(protected: Set<String> = emptySet()) {
        val json = read()
        val pinned = sets(json).flatMap { it.slots.values }.toSet()
        val all = refs(json)
        val removed = all.filter { it.source.isNotEmpty() && it !in pinned && it.id !in protected }
        removed.forEach { json.getJSONObject("banks").remove(it.id) }
        commit(json)
        val keep = refs(json).map { it.sha256 }.toSet()
        removed.filterNot { it.sha256 in keep }.forEach { file(it.sha256).delete() }
    }
    fun favorite(key: String) {
        val json = read()
        val stars = json.getJSONObject("stars")
        if (stars.has(key)) stars.remove(key) else stars.put(key, true)
        commit(json)
    }
    fun filters(query: String, filter: Int) = commit(read().put("query", query.take(128)).put("filter", filter.coerceIn(0, 3)))
    fun view(catalog: List<BankEntry>): BankLibraryView {
        val json = read()
        val local = refs(json)
        val decoded = local.mapNotNull { ref -> runCatching { ref.id to load(ref) }.getOrNull() }.toMap()
        val voices = decoded.mapValues { (_, bank) -> List(32, bank::voiceName) }
        return BankLibraryView(catalog, local, sets(json), json.getJSONObject("stars").keys().asSequence().toSet(),
            voices, json.optString("query"), json.optInt("filter"), decoded = decoded)
    }
}
