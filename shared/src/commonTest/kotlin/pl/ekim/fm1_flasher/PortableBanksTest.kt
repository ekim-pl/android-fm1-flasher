package pl.ekim.fm1_flasher

import kotlin.test.*

class PortableBanksTest {
    private val files = mutableMapOf<String, ByteArray>()
    private val storage = object : AppStorage {
        override fun read(path: String, limit: Int) = files[path]?.also { check(it.size <= limit) }?.copyOf()
        override fun write(path: String, bytes: ByteArray) { files[path] = bytes.copyOf() }
        override fun remove(path: String) { files.remove(path) }
        override fun size(path: String) = files[path]?.size?.toLong()
        override fun list(path: String) = emptyList<String>()
    }
    private val bytes = Dx7Bank.fromPacked(ByteArray(4096)).syx(2)
    private val hash = FirmwarePackage.sha256(bytes)
    private val source = "https://example.org/dx/index.json"
    private fun row(id: String) = """{"id":"$id","revision":"rev","name":"$id","format":"syx","size":4104,"sha256":"$hash","author":"Test","tags":"Test","origin":"https://example.org/","license":"https://example.org/lic","url":"https://example.org/dx/$id.syx"}"""
    private val factory = """{"schema":1,"banks":[${listOf("D","C","A","B","packed").joinToString(",") { row(it) }}]}"""
    private var remote = """{"schema":1,"banks":[${row("demo")}]}"""
    @Test fun backupInventoryValidatesLocalBanksWithoutNetwork() {
        val banks = library()
        banks.run(BankAction(BankOp.SYX, name = "Test"), true, bytes)
        assertEquals(BackupHealth.MATCH, banks.inventory().single().health)
        files.getValue("banks/$hash.syx")[10]++
        assertEquals(BackupHealth.CORRUPT, banks.inventory().single().health)
        assertEquals(0, requests)
    }

    private var requests = 0
    private fun library() = PortableBanks(storage, factory) { url, _ ->
        requests++
        if (url == source) remote.encodeToByteArray() else bytes
    }

    @Test fun editCopiesVoicesWithoutChangingOriginalAndPersistsFilters() {
        val lib = library()
        lib.run(BankAction(BankOp.SYX, name = "first"), true, bytes)
        val id = lib.view().local.single().id
        val second = Dx7Bank.fromPacked(ByteArray(4096).also { "Piano".encodeToByteArray().copyInto(it, 118) })
        lib.run(BankAction(BankOp.SYX, name = "second"), true, second.syx())
        val sourceId = lib.view().local.single { it.name == "second" }.id
        lib.run(BankAction(BankOp.EDIT, id, "copy", edits = listOf(VoiceEdit(5, sourceId, 0))), true)
        lib.run(BankAction(BankOp.FAVORITE, id), true)
        lib.run(BankAction(BankOp.FILTER, "3", "Piano"), true)
        val view = library().view()
        assertEquals(3, view.local.size)
        assertEquals(listOf(5), view.matches(view.local.single { it.name == "copy" }, view.query))
        assertEquals(3, view.filter)
        assertTrue(id in view.favorites)
        assertContentEquals(bytes, lib.run(BankAction(BankOp.EXPORT, id), true))
        files.entries.single { it.key.endsWith("$hash.syx") }.value[1] = 0
        assertFails { lib.run(BankAction(BankOp.EXPORT, id), true) }
        assertEquals(0, requests)
    }

    @Test fun unifiedPickerRoundTripsCapturesAndRejectsDamagedFiles() {
        val lib = library()
        val pick = BankAction(BankOp.IMPORT_FILE, name = "Imported")
        lib.run(pick, true, bytes)
        val one = lib.view().local.single()
        assertContentEquals(bytes, lib.run(BankAction(BankOp.EXPORT, one.id), true))
        val id = lib.saveCapture(List(4) { Dx7Bank.fromPacked(ByteArray(4096)) }, "FM-1")
        val zip = lib.run(BankAction(BankOp.EXPORT_SET, id), true)!!
        lib.run(pick, true, zip)
        lib.run(pick, true, ByteArray(16384))
        assertFails { lib.run(pick, true, bytes.copyOf().also { it[17]++ }) }
        assertFails { lib.run(pick, true, zip.copyOf(100)) }
        assertFails { lib.run(pick, true, ByteArray(16384).also { it[0] = -1 }) }
        assertEquals(3, lib.view().sets.size)
        assertEquals(13, lib.view().local.size)
    }

    @Test fun archiveAndPackedSetsRoundTripAtomically() {
        val lib = library()
        val packed = ByteArray(16384) { (it / 4096).toByte() }
        lib.run(BankAction(BankOp.PACKED, name = "Four"), true, packed)
        val set = lib.view().sets.single()
        val zip = lib.run(BankAction(BankOp.EXPORT_SET, set.id), true)!!
        for (invalid in listOf(zip + 0, zip.copyOf().also { it[52] = 4 }, zip.copyOf().also { it[30] = 0 })) {
            assertFails { lib.run(BankAction(BankOp.ZIP), true, invalid) }
        }
        assertEquals(1, library().view().sets.size)
        lib.run(BankAction(BankOp.ZIP), true, zip)
        val view = library().view()
        val copy = view.sets.single { it.id != set.id }
        for (slot in BankSlot.entries) assertEquals(emptyList(), view.compare(set, slot, copy.slots.getValue(slot).id))
        assertEquals("Four", copy.name)
    }

    @Test fun sourceScopeRevisionPinsOfflineAndFactorySlots() {
        val lib = library()
        val sync = BankAction(BankOp.REFRESH_SOURCE, source)
        assertFails { lib.run(sync, true) }
        assertEquals(0, requests)
        lib.run(sync, false)
        val remoteEntry = lib.view().catalog.single { it.name == "demo" }
        val download = BankAction(BankOp.DOWNLOAD, remoteEntry.key, hash)
        assertFails { lib.run(download, true) }
        assertEquals(1, requests)
        lib.run(download, false)
        lib.run(BankAction(BankOp.REMOVE_SOURCE, source), false)
        remote = remote.replace(hash, "0".repeat(64))
        assertFails { lib.run(sync, false) }
        remote = remote.replace("rev\"", "rev2\"").replace("/dx/demo.syx", "/other/demo.syx")
        assertFails { lib.run(sync, false) }
        assertTrue(library().view().sources.isEmpty())
        lib.run(BankAction(BankOp.FACTORY), false)
        lib.run(BankAction(BankOp.CLEAR), true)
        val view = library().view()
        assertEquals(4, view.local.size)
        view.sets.single().slots.forEach { (slot, ref) -> assertEquals("factory/$slot", ref.source) }
    }
}
