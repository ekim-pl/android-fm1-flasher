package pl.ekim.fm1_flasher

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Immutable package files are committed before their metadata; legacy JSON is read only for migration. */
class LocalLibrary(private val directory: File, private val database: CatalogDatabase? = null) {
    val archive = FirmwareArchive(AndroidStorage(directory, libraryOnly = true))
    private fun current(key: String): LocalPackage? {
        if (database != null) return database.downloaded().singleOrNull { it.entry.key == key }
        val file = recordFile(key.substringAfter('/'))
        return if (file.exists()) readRecord(file) else null
    }

    fun editRevision(entry: CatalogEntry, edit: RevisionEdit) {
        archive.edit(entry, edit, current(entry.key))
        pruneUnusedBytes()
    }

    private val packages = File(directory, "packages").apply { mkdirs() }
    private val records = File(directory, "records").apply { mkdirs() }
    private val settingsFile = File(directory, "settings.json")
    var settingsRepaired = false
        private set
    val problems = mutableListOf<AppText>()

    private fun soundFile(bank: FirmwareSounds) = File(packages, bank.firmwareHash + ".sounds")

    private fun withSounds(saved: LocalPackage): LocalPackage {
        val bank = FirmwareSounds.forFirmware(saved.entry.sha256) ?: return saved
        return saved.copy(soundsAvailable = soundFile(bank).length() == bank.size.toLong())
    }

    fun loadSounds(hash: String): ByteArray {
        val bank = FirmwareSounds.forFirmware(hash) ?: failed(msg("firmware_sounds_invalid"))
        val file = soundFile(bank)
        check(file.length() == bank.size.toLong()) { failed(msg("firmware_sounds_invalid")) }
        return file.readBytes().also(bank::verify)
    }

    fun list(): List<LocalPackage> {
        problems.clear()
        if (database != null) {
            settingsRepaired = database.setting("settingsRepaired") == "true"
            database.setting("migrationProblems")?.let { problems += msg(R.string.source_migration_warning, it) }
            return database.downloaded().filter { saved ->
                val valid = packageFile(saved.entry).length() == saved.bytes && saved.bytes in 960..FirmwarePackage.MAX_SIZE.toLong()
                if (!valid) problems += msg(R.string.local_package_unreadable, saved.entry.name)
                valid
            }.map(::withSounds).sortedBy { it.entry.name.lowercase() }
        }
        return records.listFiles().orEmpty().filter { it.extension == "json" }.mapNotNull { file ->
            try {
                val saved = readRecord(file)
                check(file.name == recordFile(saved.entry.id).name)
                check(packageFile(saved.entry).length() == saved.bytes && saved.bytes in 960..FirmwarePackage.MAX_SIZE.toLong())
                withSounds(saved)
            } catch (_: Exception) { problems += msg(R.string.local_package_unreadable, file.name.take(12)); null }
        }.sortedBy { it.entry.name.lowercase() }
    }

    fun save(entry: CatalogEntry, raw: ByteArray, now: Long = System.currentTimeMillis(), sounds: ByteArray? = null): LocalPackage {
        FirmwarePackage.parse(raw, entry.sha256, entry.product)
        return persist(entry, raw, now, sounds)
    }

    private fun persist(entry: CatalogEntry, raw: ByteArray, now: Long, sounds: ByteArray? = null, origin: String? = null): LocalPackage {
        require(entry.id.length in 1..256) { invalid(msg(R.string.local_invalid_id)) }
        val saved = LocalPackage(entry, now, raw.size.toLong(), origin = origin)
        val json = JSONObject().put("entry", entryToJson(entry)).put("downloadedAt", now).put("bytes", raw.size).put("origin", origin)
        val metadata = json.toString().toByteArray(Charsets.UTF_8)
        require(metadata.size <= 128_000) { invalid(msg(R.string.local_metadata_large)) }
        if (sounds != null) {
            val bank = FirmwareSounds.forFirmware(entry.sha256) ?: invalid(msg("firmware_sounds_invalid"))
            bank.verify(sounds)
            atomicWrite(soundFile(bank), sounds)
        }
        atomicWrite(packageFile(entry), raw)
        archive.beforeReplace(current(entry.key), entry)
        if (database != null) database.savePackage(saved) else atomicWrite(recordFile(entry.id), metadata)
        runCatching { archive.afterReplace(entry) }
        pruneUnusedBytes()
        return withSounds(saved)
    }

    fun importDiscovered(firmware: DiscoveredFirmware, catalog: Catalog?, build: FirmwareBuild? = null): LocalPackage {
        val file = firmware.file()
        return importFirmware(file.data, catalog, filename = file.name, origin = firmware.origin(build))
    }

    fun importFirmware(raw: ByteArray, catalog: Catalog?, rom: Boolean = false, filename: String? = null, origin: String? = filename): LocalPackage {
        val image = if (rom) FirmwarePackage.parseRom(raw) else FirmwarePackage.inspect(raw)
        val product = image.identity.toString()
        val local = CatalogEntry(id = image.sha256, name = filename?.take(120)?.takeIf { it.isNotBlank() } ?: product, author = "", description = "",
            version = image.identity.version, repo = "", tag = null, assetId = null, sha256 = image.sha256,
            product = product, chip = "unknown", beta = false, sourceId = CatalogSource.LOCAL)
        val official = if (image.identity.instrumentModel == InstrumentModel.FM1) null else
            officialSmkCatalogEntries().singleOrNull { it.product == product && it.sha256 == image.sha256 }
                ?: if (rom) null else failed(msg("install_transition_unsupported"))
        val saved = (database?.downloaded() ?: list()).map { it.entry }
        val known = catalog?.knownEntries.orEmpty().filter { it.sha256 == image.sha256 }
        val declarations = known + saved.filter { prior ->
            prior.sha256 == image.sha256 && known.none { it.key == prior.key }
        }
        val chips = declarations.map { it.chip } + catalog?.sources.orEmpty().mapNotNull { it.packageChips[image.sha256] }
        val conflict = declarations.any { it.product != product || it.chip == "unsupported" } ||
            chips.filter { it in setOf("old", "new") }.distinct().size > 1
        if (rom && conflict) {
            check(declarations.none { catalog?.removed(it) == true }) { failed(msg(R.string.firmware_removed)) }
            return persist(local, raw, System.currentTimeMillis())
        }
        check(declarations.all { it.product == product }) { failed(msg(R.string.source_conflict)) }
        val candidates = known.ifEmpty { declarations }
        val preferred = official ?: candidates.minWithOrNull(compareByDescending<CatalogEntry> { it.stock }
            .thenByDescending { it.chip in setOf("old", "new") }.thenBy { it.key }) ?: local
        val effective = resolveDeclarations(preferred, declarations, catalog)
        // A catalog key may already point at a different binary saved for an instrument.
        val occupied = saved.any { it.key == effective.key && it.sha256 != image.sha256 }
        val entry = if (occupied) effective.copy(sourceId = CatalogSource.LOCAL, id = image.sha256,
            directUrl = null, repo = "", tag = null, assetId = null) else effective
        return persist(entry, raw, System.currentTimeMillis(), origin = origin)
    }

    private fun record(id: String): LocalPackage {
        val saved = if (database != null) {
            database.downloaded().singleOrNull { it.entry.key == id } ?: failed(msg(R.string.local_file_invalid))
        } else {
            // Legacy JSON records use the bare entry ID. Queue jobs use the source-qualified key.
            readRecord(recordFile(id).takeIf { it.isFile } ?: recordFile(id.substringAfter('/')))
        }
        check(saved.entry.key == id || (database == null && saved.entry.id == id)) { failed(msg(R.string.local_record_mismatch)) }
        return saved
    }

    fun load(id: String, catalog: Catalog?, hash: String? = null): Pair<LocalPackage, FirmwarePackage> {
        val saved = if (hash == null) record(id) else archive.resolve(id, hash) { current(id) }
        val effective = localFlashEntry(saved.entry, catalog)
        val file = packageFile(saved.entry)
        check(file.isFile && file.length() == saved.bytes && file.length() <= FirmwarePackage.MAX_SIZE) { failed(msg(R.string.local_file_invalid)) }
        val firmware = FirmwarePackage.parse(file.readBytes(), effective.sha256, effective.product)
        return saved.copy(entry = effective) to firmware
    }

    fun loadForJob(job: FlashJob, catalog: Catalog?, serial: String?): FirmwarePackage {
        val (saved, image) = load(job.packageKey, catalog, job.recovery?.first?.hash)
        check(saved.entry.sha256 == job.hash) { failed(msg("local_package_changed")) }
        job.recovery?.checkFiles(saved to image) { load(it, catalog, job.recovery?.next?.hash) }
        InstallPolicy.block(job.expected, saved.entry, job.chip, serial, job.forceUnknown, job.recovery != null)?.let { failed(it) }
        image.requireMidiPlan()
        return image
    }

    fun restoreRemoved(entry: CatalogEntry, raw: ByteArray, sounds: ByteArray? = null) {
        FirmwarePackage.parseRom(raw, entry.sha256, entry.product)
        persist(entry, raw, System.currentTimeMillis(), sounds)
    }

    fun romEntry(id: String, catalog: Catalog?): CatalogEntry {
        val (entry, _) = readRom(id)
        checkWithdrawal(entry, catalog)
        return entry
    }

    fun romInput(selected: CatalogEntry, catalog: Catalog?): ByteArray {
        val (entry, raw) = readRom(selected.key)
        check(entry.sha256 == selected.sha256 && entry.product == selected.product) { "ROM • selected package changed" }
        checkWithdrawal(entry, catalog)
        return raw
    }

    private fun checkWithdrawal(entry: CatalogEntry, catalog: Catalog?) {
        check(catalog?.removed(entry) != true && catalog?.knownEntries.orEmpty().none {
            it.sha256 == entry.sha256 && catalog?.removed(it) == true
        }) { failed(msg(R.string.firmware_removed)) }
    }

    fun analysisFile(entry: CatalogEntry, catalog: Catalog?): PickedFile {
        val saved = archive.resolve(entry.key, entry.sha256) { current(entry.key) }
        check(RecoveryFile(entry).matches(saved.entry))
        checkWithdrawal(saved.entry, catalog)
        val raw = readRom(saved).second
        return PickedFile("${entry.product}.fwsc", raw)
    }

    fun removalBackup(id: String) = readRom(id)

    private fun readRom(id: String) = readRom(record(id))

    private fun readRom(saved: LocalPackage): Pair<CatalogEntry, ByteArray> {
        val entry = saved.entry
        val file = packageFile(entry)
        check(file.length() == saved.bytes && saved.bytes in 960..FirmwarePackage.MAX_SIZE.toLong()) { failed(msg(R.string.local_file_invalid)) }
        val raw = file.readBytes()
        FirmwarePackage.parseRom(raw, entry.sha256, entry.product)
        return entry to raw
    }

    fun remove(id: String) {
        val record = recordFile(id)
        if (database != null) database.removePackage(id)
        else check(!record.exists() || record.delete()) { failed(msg(R.string.local_remove_error)) }
        val prefs = settings()
        if (prefs.selectedId == id) saveSettings(prefs.copy(selectedId = null))
        pruneUnusedBytes()
    }

    fun clearDownloads() {
        val keep = archive.retained()
        database?.clearPackages()
        for (directory in listOf(records, packages)) directory.listFiles().orEmpty().forEach {
            if (directory == packages && it.nameWithoutExtension in keep) return@forEach
            check(it.isFile && it.delete()) { failed(msg(R.string.local_remove_error)) }
        }
        saveSettings(settings().copy(selectedId = null))
    }

    fun settings(): LibrarySettings {
        database?.let { return it.settings() }
        if (!settingsFile.exists()) return LibrarySettings()
        return try {
            check(settingsFile.length() in 1..128_000)
            val json = JSONObject(settingsFile.readText())
            val favorites = json.optJSONArray("favorites") ?: JSONArray()
            LibrarySettings((0 until favorites.length()).map { favorites.getString(it) }.toSet(),
                json.optBoolean("offline"), json.optString("selectedId").takeIf { !json.isNull("selectedId") && it.isNotBlank() })
        } catch (_: Exception) {
            val defaults = LibrarySettings(offline = true)
            java.nio.file.Files.copy(settingsFile.toPath(), File(directory, "settings.invalid").toPath(), StandardCopyOption.REPLACE_EXISTING)
            saveSettings(defaults)
            settingsRepaired = true
            defaults
        }
    }

    fun saveSettings(settings: LibrarySettings) {
        database?.let { it.saveSettings(settings); return }
        val json = JSONObject().put("favorites", JSONArray(settings.favorites.sorted()))
            .put("offline", settings.offline).put("selectedId", settings.selectedId ?: JSONObject.NULL)
        atomicWrite(settingsFile, json.toString().toByteArray(Charsets.UTF_8))
    }

    private fun readRecord(file: File): LocalPackage {
        check(file.length() in 1..128_000) { failed(msg(R.string.local_metadata_invalid)) }
        val json = JSONObject(file.readText())
        return LocalPackage(entryFromJson(json.getJSONObject("entry")), json.getLong("downloadedAt"), json.getLong("bytes"), origin = json.optString("origin").ifBlank { null })
    }

    private fun recordFile(id: String) = File(records, FirmwarePackage.sha256(id.toByteArray(Charsets.UTF_8)) + ".json")
    private fun packageFile(entry: CatalogEntry): File {
        require(Regex("[0-9a-f]{64}").matches(entry.sha256)) { invalid(msg(R.string.file_hash_invalid)) }
        return File(packages, entry.sha256 + ".fwsc")
    }

    private fun pruneUnusedBytes() {
        // A damaged metadata record might still own bytes; keep them until the record is repaired or removed.
        if (database?.setting("migrationProblems") != null) return
        val valid = if (database != null) database.downloaded().map { it.entry.sha256 }.toSet() else runCatching { records.listFiles().orEmpty().filter { it.extension == "json" }.map { readRecord(it).entry.sha256 }.toSet() }.getOrNull() ?: return
        val kept = runCatching { valid + archive.retained() }.getOrNull() ?: return
        packages.listFiles().orEmpty().filter { it.extension in setOf("fwsc", "sounds") && it.nameWithoutExtension !in kept }.forEach { it.delete() }
    }

    companion object {
        fun localFlashEntry(local: CatalogEntry, catalog: Catalog?): CatalogEntry {
            if (catalog == null) return local
            check(!catalog.removed(local)) { failed(msg(R.string.firmware_removed)) }
            val latest = catalog.knownEntries.singleOrNull { it.key == local.key }
            val effective = if (latest?.sha256 == local.sha256) latest else local
            return resolveDeclarations(effective, catalog.knownEntries.filter { it.sha256 == local.sha256 }, catalog)
        }

        private fun resolveDeclarations(entry: CatalogEntry, declarations: List<CatalogEntry>, catalog: Catalog?): CatalogEntry {
            val claims = declarations + entry
            check(claims.none { claim ->
                catalog?.removed(claim) == true && (
                    claim.key == entry.key || claim.repo.isBlank() || catalog.knownEntries.none { replacement ->
                        // The original catalog still offers the same publisher's binary under another ID.
                        replacement.key != claim.key && replacement.sourceId == claim.sourceId &&
                            replacement.repo.equals(claim.repo, ignoreCase = true) &&
                            replacement.sha256 == claim.sha256 && replacement.product == claim.product &&
                            replacement.downloadable && !catalog.removed(replacement)
                    }
                )
            }) { failed(msg(R.string.firmware_removed)) }
            check(claims.none { it.chip == "unsupported" }) { failed(msg("chip_not_supported")) }
            val chips = (claims.map { it.chip } + catalog?.sources.orEmpty().mapNotNull { it.packageChips[entry.sha256] })
                .filter { it == "old" || it == "new" }.distinct()
            check(chips.size <= 1 && claims.all { it.product == entry.product }) { failed(msg(R.string.source_conflict)) }
            // A named offer keeps its own compatibility. Other claims can block it, never upgrade it.
            if (entry.sourceId != CatalogSource.LOCAL) return entry
            return chips.singleOrNull()?.let { entry.copy(chip = it) } ?: entry
        }

        internal fun atomicWrite(file: File, data: ByteArray) = atomicWriteVerified(file, data) {}

        internal fun atomicWriteVerified(file: File, data: ByteArray, verify: (File) -> Unit) {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            try {
                FileOutputStream(temp).use { it.write(data); it.fd.sync() }
                verify(temp)
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally { temp.delete() }
        }

        internal fun entryToJson(entry: CatalogEntry) = JSONObject().apply {
            put("id", entry.id); put("name", entry.name); put("author", entry.author); put("description", entry.description)
            put("version", entry.version); put("repo", entry.repo); put("tag", entry.tag ?: JSONObject.NULL)
            put("assetId", entry.assetId ?: JSONObject.NULL); put("sha256", entry.sha256); put("product", entry.product)
            put("chip", entry.chip); put("beta", entry.beta); put("stock", entry.stock)
            put("directUrl", entry.directUrl ?: JSONObject.NULL); put("kinds", JSONArray(entry.kinds.toList()))
            put("date", entry.date); put("cardUrl", entry.cardUrl ?: JSONObject.NULL)
            put("sourceId", entry.sourceId); put("site", entry.site); put("originalJson", entry.originalJson)
            put("installerUrl", entry.installerUrl); put("blocked", entry.blocked)
        }

        internal fun entryFromJson(json: JSONObject, allowUnsupported: Boolean = false): CatalogEntry {
            fun optional(key: String) = if (json.isNull(key)) null else json.optString(key).takeIf { it.isNotBlank() }
            val kinds = json.optJSONArray("kinds") ?: JSONArray().put("other")
            val entry = CatalogEntry(json.getString("id"), json.getString("name"), json.getString("author"), json.getString("description"),
                json.getString("version"), json.getString("repo"), optional("tag"), optional("assetId"), json.getString("sha256"),
                json.getString("product"), json.getString("chip"), json.getBoolean("beta"), json.optBoolean("stock"), optional("directUrl"),
                (0 until kinds.length()).map { kinds.getString(it) }.toSet(), json.optString("date"), optional("cardUrl"),
                json.optString("sourceId", CatalogSource.HUB), optional("site"), json.optString("originalJson"),
                installerUrl = optional("installerUrl"), blocked = json.optBoolean("blocked"))
            require(entry.id.length in 1..256 && (entry.repo.isEmpty() || CatalogParser.validRepo(entry.repo)) &&
                Regex("[0-9a-f]{64}").matches(entry.sha256) && (allowUnsupported || FirmwarePackage.romIdentity(entry.product) != null)) { invalid(msg(R.string.package_metadata_invalid)) }
            return entry
        }
    }
}
