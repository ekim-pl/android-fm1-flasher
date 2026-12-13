package pl.ekim.fm1_flasher

import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class BankZipExchangeTest {
    @Test fun androidDeflatedAndIosStoredArchivesInteroperate() {
        val bank = Dx7Bank.fromPacked(ByteArray(4096))
        val ref = BankRef("1", "Bank", FirmwarePackage.sha256(bank.syx()), bank.payloadHash, "", "", 1)
        val set = BankSetRef("2", "Zestaw 测试", BankSlot.entries.associateWith { ref }, 2)
        val stored = BankZip.encode(set) { bank }
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { output ->
            ZipInputStream(stored.inputStream()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    output.putNextEntry(ZipEntry(entry.name))
                    input.copyTo(output)
                    output.closeEntry()
                }
            }
        }
        val (name, banks) = BankZip.decode(buffer.toByteArray())
        assertEquals(set.name, name)
        assertEquals(4, banks.size)
        banks.forEach { assertContentEquals(bank.syx(), it.syx()) }
    }
}
