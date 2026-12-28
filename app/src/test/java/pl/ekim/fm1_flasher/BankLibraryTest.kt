package pl.ekim.fm1_flasher

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BankLibraryTest {
    @get:Rule val temp = TemporaryFolder()
    private val raw = Dx7Bank.fromPacked(ByteArray(4096)).syx()
    @Test fun instrumentSetProtectsOnlyTheReferencedDownload() {
        val lib = BankLibrary(temp.root)
        val keep = lib.save(raw, "web", "source/x", "v1")
        lib.save(raw, "web", "source/y", "v1")
        lib.clearDownloads(setOf(keep.id))
        assertEquals(listOf(keep), lib.list())
        assertArrayEquals(raw, lib.load(keep).syx())
        lib.clearDownloads()
        assertTrue(lib.list().isEmpty())
    }

    @Test fun reopenAndClearKeepsIndependentSlotsAndOriginals() {
        val lib = BankLibrary(temp.root)
        val a = lib.importSyx(raw, "../A")
        val b = lib.importSyx(Dx7Bank.parseSyx(raw).syx(9), "A")
        assertNotEquals(a.sha256, b.sha256)
        assertEquals(a.payloadHash, b.payloadHash)
        val c = lib.save(raw, "web", "source/x", "v1")
        lib.save(raw, "web", "source/y", "v1")
        val set = lib.saveSet(BankSlot.entries.associateWith { if (it == BankSlot.D) c else a })
        lib.clearDownloads()
        val reopened = BankLibrary(temp.root)
        assertEquals(3, reopened.list().size)
        assertEquals(set, reopened.sets().single())
        assertArrayEquals(raw, reopened.load(c).syx())
        assertEquals(9, reopened.load(b).channel)
        assertEquals(4, set.slots.size)
        assertThrows(IllegalArgumentException::class.java) { lib.save(raw.apply { this[2] = 4 }, "web", "source/x", "v1") }
    }
    @Test fun compareEditedSlotsOfflineWithoutChangingSavedSet() {
        val lib = BankLibrary(temp.root)
        val a = lib.importSyx(raw, "A")
        val b = lib.importSyx(Dx7Bank.fromPacked(ByteArray(4096).apply { this[255] = 4 }).syx(), "B")
        val old = lib.saveSet(BankSlot.entries.associateWith { a })
        val view = BankLibrary(temp.root).view(emptyList())
        assertEquals(listOf(1), view.compare(old, BankSlot.B, b.id))
        assertTrue(view.compare(old, BankSlot.A, a.id)!!.isEmpty())
        assertNull(view.compare(old, BankSlot.C, "missing"))
        assertEquals(old, lib.sets().single())
    }

    @Test fun repeatedNamesAreIndexedByPosition() {
        val lib = BankLibrary(temp.root)
        val data = ByteArray(4096)
        for (i in listOf(0, 3, 31)) "Bass".toByteArray().copyInto(data, i * 128 + 118)
        val ref = lib.importSyx(Dx7Bank.fromPacked(data).syx(), "x")
        assertEquals(listOf(0, 3, 31), lib.view(emptyList()).matches(ref, "BASS"))
    }
    @Test fun interruptedAndCorrupted() {
        val lib = BankLibrary(temp.root)
        assertThrows(IllegalStateException::class.java) { BankLibrary(temp.root) { 0L }.importSyx(raw, "x") }
        val a = lib.importSyx(raw, "x")
        File(temp.root, "index.json.tmp").writeText("broken")
        assertEquals(a, BankLibrary(temp.root).list().single())
        File(temp.root, a.sha256 + ".syx").writeBytes(raw.apply { this[2] = 3 })
        assertThrows(IllegalStateException::class.java) { lib.load(a) }
    }
}
