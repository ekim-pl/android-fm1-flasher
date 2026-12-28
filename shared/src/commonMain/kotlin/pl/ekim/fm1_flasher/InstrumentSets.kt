package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

data class SetBank(val id: String, val name: String, val hash: String, val format: String,
                   val source: Int, val slot: Int, val preset: Boolean = false) {
    val dx get() = format == "DX7"
    val destinations get() = when {
        dx -> 0..3
        format == "INFEKT" -> 0..5
        preset -> 0..127
        else -> 0..0
    }
    fun label(index: Int = slot) = when {
        preset -> (index + 1).toString()
        dx || format == "INFEKT" -> ('A' + index).toString()
        else -> format
    }
    fun compatible(entry: CatalogEntry) = when {
        dx -> FirmwareIdentity.fromProduct(entry.product) == Dx7Transfer.profile
        else -> FirmwareSounds.forFirmware(entry.sha256)?.let {
            it in setOf(FirmwareSounds.INFEKT, FirmwareSounds.SUPER16) && it.name == format && it.product == entry.product
        } == true
    }
    companion object {
        fun choices(sound: SoundBank) = (if (sound.infekt) sound.voices.keys.map { it / 128 }.distinct().sorted()
            else listOf(0)).map { SetBank(sound.id, sound.name, sound.id, sound.firmware.name, it, 0, sound.singlePreset) }
        fun dx(ref: BankRef) = SetBank(ref.id, ref.name, ref.sha256, "DX7", 0, 0)
    }
}

data class InstrumentSet(
    val id: String, val revision: Int, val name: String, val note: String, val hint: String,
    val saved: LocalPackage, val banks: List<SetBank> = emptyList(), val profile: PanelMidiProfile? = null,
) {
    val entry get() = saved.entry
    val identity get() = requireNotNull(FirmwareIdentity.fromProduct(entry.product))
    val model get() = requireNotNull(identity.instrumentModel)
    val profileHash get() = profile?.let { digest(it.json()) }
    fun accepts(p: PanelMidiProfile) = p.model == model && p.version == identity.version
    fun validate() {
        require(id.matches(Regex("[a-f0-9]{32}")) && revision > 0)
        require(name.isNotBlank() && name.length <= 96 && note.length <= 2048 && hint.length <= 96)
        require(saved.bytes in 960..FirmwarePackage.MAX_SIZE.toLong() && entry.sha256.matches(Regex("[a-f0-9]{64}")))
        require(identity.instrumentModel != null && (profile == null || accepts(profile)))
        require(banks.distinctBy { it.slot }.size == banks.size)
        banks.forEach {
            require(it.hash.matches(Regex("[a-f0-9]{64}")) && it.slot in it.destinations && it.id.isNotBlank())
            require(it.compatible(entry) && (it.dx || it.id == it.hash))
            require(!it.preset && if (it.format == "INFEKT") it.source in 3..8 else it.source == 0)
        }
    }
}

private fun digest(json: JsonObject) = FirmwarePackage.sha256(json.toString().encodeToByteArray())

private fun PanelMidiProfile.json() = buildJsonObject {
    put("schema", 1)
    put("model", model.name)
    put("firmware", firmware)
    put("version", version)
    put("name", name)
    putJsonArray("bindings") {
        for ((control, b) in bindings.entries.sortedWith(compareBy({ it.key.kind.name }, { it.key.index }))) {
            addJsonObject {
                put("kind", control.kind.name)
                put("index", control.index)
                put("type", b.type.name)
                put("channel", b.channel)
                put("number", b.number)
                put("min", b.min)
                put("max", b.max)
                put("feedback", b.feedback)
            }
        }
    }
}

private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
private fun JsonObject.profile(): PanelMidiProfile {
    require(int("schema") == 1)
    return PanelMidiProfile(InstrumentModel.valueOf(string("model")), string("firmware"), string("version"),
        string("name"), array("bindings").associate { item ->
            with(item.jsonObject) {
                ControlId(PanelKind.valueOf(string("kind")), int("index")) to
                    PanelBinding(MidiType.valueOf(string("type")), int("channel"), int("number"),
                        int("min"), int("max"), flag("feedback"))
            }
        })
}

private fun InstrumentSet.json() = buildJsonObject {
    put("id", id)
    put("revision", revision)
    put("name", name)
    put("note", note)
    put("hint", hint)
    put("entry", CatalogCodec.encode(entry))
    put("time", saved.downloadedAt)
    put("bytes", saved.bytes)
    put("origin", saved.origin)
    putJsonArray("banks") {
        for (b in banks) addJsonObject {
            put("id", b.id)
            put("name", b.name)
            put("hash", b.hash)
            put("format", b.format)
            put("source", b.source)
            put("slot", b.slot)
            put("preset", b.preset)
        }
    }
    profile?.let { put("profile", it.json()) }
    put("profileHash", profileHash)
}

private fun JsonObject.instrumentSet(): InstrumentSet {
    val entry = CatalogCodec.decode(getValue("entry").jsonObject, allowUnsupported = true)
    return InstrumentSet(string("id"), int("revision"), string("name"), string("note"), string("hint"),
        LocalPackage(entry, number("time"), number("bytes"), origin = optional("origin")),
        array("banks").map { item ->
            with(item.jsonObject) {
                SetBank(string("id"), string("name"), string("hash"), string("format"), int("source"),
                    int("slot"), flag("preset"))
            }
        }, get("profile")?.jsonObject?.profile()).also {
        it.validate()
        require(it.profileHash == optional("profileHash"))
    }
}

// Serialized by the library owner. A damaged index must stop collection and edits.
class InstrumentSetStore(private val storage: AppStorage) {
    private val path = "library/instrument-sets.json"
    private val limit = 4_000_000
    fun list(): List<InstrumentSet> {
        if (storage.size(path) == null) return emptyList()
        val root = parseObject(checkNotNull(storage.read(path, limit)).decodeToString())
        require(root.int("schema") == 1)
        val data = root.getValue("data").jsonObject
        require(digest(data) == root.string("digest"))
        return data.getValue("sets").jsonArray.map { it.jsonObject.instrumentSet() }
    }

    fun protectedBanks() = list().flatMap { it.banks }.filter { it.dx }.map { it.id }.toSet()

    fun edit(item: InstrumentSet, delete: Boolean) {
        val old = list()
        val latest = old.lastOrNull { it.id == item.id }
        val next = if (delete) {
            require(item == latest)
            old.filterNot { it.id == item.id }
        } else {
            item.validate()
            require(item.revision == (latest?.revision ?: 0) + 1)
            require(latest == null || item.model == latest.model)
            old + item
        }
        val data = buildJsonObject { put("sets", JsonArray(next.map { it.json() })) }
        val bytes = buildJsonObject {
            put("schema", 1)
            put("data", data)
            put("digest", digest(data))
        }.toString().encodeToByteArray()
        require(bytes.size <= limit)
        // The archive codec also enforces package metadata limits on read.
        // Never replace a usable index with an entry that cannot be reopened.
        val encoded = parseObject(bytes.decodeToString()).getValue("data").jsonObject
        encoded.getValue("sets").jsonArray.lastOrNull()?.jsonObject?.instrumentSet()
        storage.write(path, bytes)
    }
}

enum class SetReadiness { CONNECT, BLOCKED, UNCONFIRMED, CHANGE, VERSION }

// The caller supplies the last reading before the explicit identification request.
// A version match is evidence for protocol selection only.
fun InstrumentSet.readiness(device: FleetDevice, log: InspectionLog, after: Long,
                            jobs: List<FlashJob>): SetReadiness {
    val endpoint = device.endpoint ?: return SetReadiness.CONNECT
    val reading = log.readings.singleOrNull { it.current && it.endpoint == endpoint &&
        it.owner == device.id && it.firmware == device.identity && (it.midiTime ?: 0) > after }
        ?: return SetReadiness.CONNECT
    if (reading.conflict || device.identity?.instrumentModel != model || device.model != model)
        return SetReadiness.BLOCKED
    val last = jobs.lastOrNull { it.deviceId == device.id && it.outcome != JobOutcome.CANCELLED }
    if (last != null) {
        if (last.outcome == JobOutcome.UNCONFIRMED) return SetReadiness.UNCONFIRMED
        if (last.outcome != JobOutcome.CONFIRMED || last.updatedAt >= checkNotNull(reading.midiTime))
            return SetReadiness.BLOCKED
        if (last.expected == identity && last.hash != entry.sha256) return SetReadiness.CHANGE
    }
    return if (device.identity == identity) SetReadiness.VERSION else SetReadiness.CHANGE
}
