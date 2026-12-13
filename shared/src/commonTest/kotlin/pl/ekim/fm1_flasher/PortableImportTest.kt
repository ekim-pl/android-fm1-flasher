package pl.ekim.fm1_flasher

import kotlin.test.*

class PortableImportTest {
    private val files = mutableMapOf<String, ByteArray>()
    private val storage = object : AppStorage {
        override fun read(path: String, limit: Int) = files[path]?.also { check(it.size <= limit) }?.copyOf()
        override fun write(path: String, bytes: ByteArray) { files[path] = bytes.copyOf() }
        override fun remove(path: String) { files.remove(path) }
        override fun size(path: String) = files[path]?.size?.toLong()
        override fun list(path: String) = files.keys.filter { it.startsWith("$path/") }.map { it.removePrefix("$path/") }
    }
    private fun repository() = FirmwareRepository(storage, object : HttpClient {
        override fun get(url: String, limit: Int, artworkOnly: Boolean): ByteArray = error("No network")
    }, { 42L })
    private val raw = testPackage()
    private val hash = FirmwarePackage.sha256(raw)
    private val entry = CatalogEntry("demo", "Demo", "Author", "", "1", "author/demo", "v1", "123",
        hash, "FM-1_900", "new", false)
    private fun catalog(vararg entries: CatalogEntry) = Catalog(entries.toList(), "", 42, true)

    @Test fun offlineImportIsHashScopedAndCannotInferChipFromFilename() {
        val repo = repository()
        val imported = repo.importFirmware(raw, null, "new.fwsc")
        assertEquals(CatalogSource.key(CatalogSource.LOCAL, hash), imported.key)
        assertEquals("new.fwsc", imported.name)
        assertEquals("unknown", imported.chip)
        assertFalse(FlashChip.NEW.allows(imported))
        val restarted = repository()
        assertEquals(imported, restarted.load(imported.key, catalog()).first.entry)
        assertEquals("new", restarted.load(imported.key, catalog(entry)).first.entry.chip)
        assertEquals(imported.key, restarted.importFirmware(raw, null, "again.fwsc").key)
        assertEquals(1, restarted.list().size)
    }

    @Test fun exactCatalogMatchKeepsProvenanceButNeverOverwritesDifferentSavedBytes() {
        val repo = repository()
        assertEquals(entry, repo.importFirmware(raw, catalog(entry)))
        val newer = testPackage("FM-1_901")
        val replacement = entry.copy(sha256 = FirmwarePackage.sha256(newer), product = "FM-1_901", chip = "old")
        val imported = repo.importFirmware(newer, catalog(replacement))
        assertEquals(CatalogSource.LOCAL, imported.sourceId)
        assertEquals("old", imported.chip)
        assertEquals(hash, repo.load(entry.key, catalog(replacement)).second.sha256)
        assertEquals(replacement.sha256, repo.load(imported.key, catalog(replacement)).second.sha256)
    }

    @Test fun invalidConflictingAndWithdrawnImportsLeaveNoPartialFiles() {
        val repo = repository()
        assertFails { repo.importFirmware(raw.copyOf(959), null) }
        assertFails { repo.importFirmware(raw.copyOf().apply { this[1100]++ }, null) }
        assertFails { repo.importFirmware(raw, catalog(entry, entry.copy(id = "alt", chip = "old"))) }
        assertFails { repo.importFirmware(raw, catalog(entry.copy(product = "FM-1_901"))) }
        assertFails { repo.importFirmware(raw, catalog(entry.copy(chip = "unsupported"))) }
        assertFails { repo.importFirmware(raw, catalog(entry).copy(removedKeys = setOf(entry.key))) }
        assertTrue(files.isEmpty())
    }

    @Test fun undoRestoresOnlyLastValidRemovalAndNeverReplacesAnotherPackage() {
        val repo = repository()
        val other = entry.copy(id = "other")
        repo.save(entry, raw)
        repo.save(other, raw)
        var pinned = true
        val undo = PackageUndo(repo, storage) { pinned }
        assertFails { undo.remove(entry.key) }
        assertEquals(2, repo.list().size)
        pinned = false
        undo.remove(entry.key)
        undo.remove(other.key)
        assertTrue(repo.list().isEmpty())
        assertTrue(undo.available)
        pinned = true
        assertFails { undo.undo() }
        pinned = false
        repo.save(other, raw)
        assertFails { undo.undo() }
        repo.remove(other.key)
        undo.undo()
        assertEquals(other, repo.list().single().entry)
        assertFalse(undo.available)
        undo.remove(other.key)
        undo.clear()
        assertFalse(undo.available)
        undo.undo()
        assertTrue(repo.list().isEmpty())
    }
}
