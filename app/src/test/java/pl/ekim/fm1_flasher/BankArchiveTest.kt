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
    @Test fun damagedDirectoryOrFiveEntryBombCannotPublish() {
        val lib = BankLibrary(temp.newFolder())
        val bank = Dx7Bank.fromPacked(ByteArray(4096))
        val set = lib.importSet(List(4) { bank }, "x")
        val raw = ByteArrayOutputStream().also { BankArchive(lib).exportSet(set, it) }.toByteArray()
        val central = raw.indices.first { it < raw.size - 4 && raw[it] == 80.toByte() && raw[it+1] == 75.toByte()
            && raw[it+2] == 1.toByte() && raw[it+3] == 2.toByte() }
        val manifest = ZipInputStream(raw.inputStream()).use { input ->
            repeat(4) { input.nextEntry }
            input.nextEntry
            input.readBytes()
        }
        fun archive(first: String, extra: Int = 0): ByteArray = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                for (file in listOf(first, "B.syx", "C.syx", "D.syx", "manifest.json")) {
                    zip.putNextEntry(ZipEntry(file))
                    zip.write(if (file == "manifest.json") manifest + ByteArray(extra) { 32 } else bank.syx())
                }
            }
        }.toByteArray()
        for (invalid in listOf(raw.copyOf().apply { this[central+46] = 66 },
            raw.copyOf(central) + raw.takeLast(22).toByteArray(), archive("../A.syx"),
            archive("A.syx", 65536), raw.copyOf().apply { this[central+16] = (this[central+16]+1).toByte() })) {
            val fresh = BankLibrary(temp.newFolder())
            assertThrows(Exception::class.java) { BankArchive(fresh).importSet(invalid.inputStream()) }
            assertTrue(fresh.list().isEmpty())
        }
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
