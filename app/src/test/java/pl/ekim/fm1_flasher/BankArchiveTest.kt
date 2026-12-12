package pl.ekim.fm1_flasher

import java.io.ByteArrayOutputStream
import java.util.zip.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BankArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun roundTripWithEqualSlotsAndFreshInstallation() {
        val lib = BankLibrary(temp.newFolder())
        val banks = List(4) { i -> Dx7Bank.fromPacked(ByteArray(4096) { (i/2).toByte() }) }
        val set = lib.importSet(banks, "Offline")
        val zip = ByteArrayOutputStream().also { BankArchive(lib).exportSet(set, it) }.toByteArray()
        val second = BankLibrary(temp.newFolder())
        val copy = BankArchive(second).importSet(zip.inputStream())
        assertEquals(4, copy.slots.size)
        copy.slots.forEach { (slot, ref) -> assertArrayEquals(banks[slot.ordinal].syx(), second.load(ref).syx()) }
    }
    @Test fun unsafeOrDamagedCannotPublish() {
        val lib = BankLibrary(temp.newFolder())
        for ((path,size) in listOf("../A.syx" to 10, "A.syx" to 70000, "manifest.json" to 5)) {
            val zip = ByteArrayOutputStream()
            ZipOutputStream(zip).use { it.putNextEntry(ZipEntry(path)); it.write(ByteArray(size)) }
            assertThrows(Exception::class.java) { BankArchive(lib).importSet(zip.toByteArray().inputStream()) }
            assertTrue(lib.list().isEmpty())
        }
    }
}
