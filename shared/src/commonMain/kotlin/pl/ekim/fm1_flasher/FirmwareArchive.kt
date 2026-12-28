package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

enum class RevisionEdit { PIN, UNPIN, DELETE }

data class FirmwareRevision(val saved: LocalPackage, val pinned: Boolean, val available: Boolean) {
    val entry get() = saved.entry
}

// One atomic metadata file per offer and digest. The payload is shared with downloads.
// Read failures must stop garbage collection, even when the row cannot be displayed.
class FirmwareArchive(private val storage: AppStorage) {
    private val dir = "library/revisions"
    private fun path(key: String, hash: String): String {
        require(hash.matches(Regex("[a-f0-9]{64}")))
        return "$dir/${FirmwarePackage.sha256(key.encodeToByteArray())}-$hash.json"
    }

    private fun read(file: String): FirmwareRevision {
        val json = parseObject(checkNotNull(storage.read(file, 256000)).decodeToString())
        val entry = CatalogCodec.decode(json.getValue("entry").jsonObject, allowUnsupported = true)
        require(path(entry.key, entry.sha256) == file)
        val saved = LocalPackage(entry, json.number("time"), json.number("bytes"), origin = json.optional("origin"))
        require(saved.bytes in 960..FirmwarePackage.MAX_SIZE.toLong())
        return FirmwareRevision(saved, json.flag("pin"),
            storage.size("library/packages/${entry.sha256}.fwsc") == saved.bytes)
    }

    private fun files() = storage.list(dir).filter { it.endsWith(".json") }.map { "$dir/$it" }
    val sets = InstrumentSetStore(storage)
    fun retained() = files().map { read(it).entry.sha256 }.toSet() + sets.list().map { it.entry.sha256 }
    private fun fromSets(key: String, hash: String) = sets.list().lastOrNull {
        it.entry.key == key && it.entry.sha256 == hash
    }?.saved
    fun list() = files().mapNotNull { runCatching { read(it) }.getOrNull() }
        .plus(runCatching { sets.list() }.getOrDefault(emptyList()).map {
            FirmwareRevision(it.saved, false, storage.size("library/packages/${it.entry.sha256}.fwsc") == it.saved.bytes)
        }).distinctBy { RecoveryFile(it.entry) }.sortedByDescending { it.saved.downloadedAt }

    fun resolve(key: String, hash: String?, current: () -> LocalPackage?): LocalPackage {
        val active = current()
        if (hash == null || active?.entry?.sha256 == hash) return active ?: failed(msg("local_file_invalid"))
        val file = path(key, hash)
        if (storage.size(file) == null) return fromSets(key, hash) ?: failed(msg("local_package_changed"))
        return read(file).saved.also { check(it.entry.key == key && it.entry.sha256 == hash) }
    }

    private fun write(saved: LocalPackage, pin: Boolean) {
        val entry = saved.entry
        val bytes = buildJsonObject {
            put("entry", CatalogCodec.encode(entry))
            put("time", saved.downloadedAt)
            put("origin", saved.origin)
            put("bytes", saved.bytes)
            put("pin", pin)
        }.toString().encodeToByteArray()
        require(bytes.size <= 256000)
        storage.write(path(entry.key, entry.sha256), bytes)
    }

    fun beforeReplace(old: LocalPackage?, next: CatalogEntry) {
        if (old == null || old.entry.sha256 == next.sha256) return
        val file = path(old.entry.key, old.entry.sha256)
        if (storage.size(file) == null) write(old, false) else read(file)
    }

    // Run only after committing the active record. A failed cleanup may leave extra
    // references, but must never orphan a pinned file or invalidate the new download.
    fun afterReplace(current: CatalogEntry) {
        val records = files().map(::read).filter { it.entry.key == current.key && !it.pinned }
        val obsolete = records.filter { it.entry.sha256 == current.sha256 } +
            records.filterNot { it.entry.sha256 == current.sha256 }.sortedByDescending { it.saved.downloadedAt }.drop(2)
        obsolete.forEach { storage.remove(path(it.entry.key, it.entry.sha256)) }
    }

    fun edit(entry: CatalogEntry, edit: RevisionEdit, current: LocalPackage?) {
        val file = path(entry.key, entry.sha256)
        val archived = if (storage.size(file) != null) read(file) else null
        val active = current?.takeIf { RecoveryFile(entry).matches(it.entry) }
        val saved = active ?: archived?.saved ?: fromSets(entry.key, entry.sha256) ?: failed(msg("local_package_changed"))
        check(RecoveryFile(entry).matches(saved.entry))
        when (edit) {
            RevisionEdit.PIN -> write(saved, true)
            RevisionEdit.UNPIN -> if (active != null) storage.remove(file) else write(saved, false)
            RevisionEdit.DELETE -> {
                check(active == null && archived?.pinned == false && fromSets(entry.key, entry.sha256) == null)
                storage.remove(file)
            }
        }
    }
}

fun matchingFirmware(file: PickedFile, hash: String): DiscoveredFirmware {
    val image = FirmwarePackage.inspect(file.data)
    check(image.sha256 == hash) { failed(msg("local_package_changed")) }
    return DiscoveredFirmware(file.data.copyOf(), image, null, null)
}
