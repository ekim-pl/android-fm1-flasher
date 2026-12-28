package pl.ekim.fm1_flasher

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SoundLibraryTest {
    @get:Rule val temp = TemporaryFolder()
    private val bytes = byteArrayOf(-16, 0, 32, 51, 1, 0, 16, 3, 4).copyOf(267).apply {
        this[249] = 65
        this[265] = 88
        this[266] = -9
    }

    @Test fun sameNamedSoundCannotReplaceASetBank() {
        val library = SoundLibrary(temp.root)
        val first = library.save("Stage", bytes)
        val second = library.save("Stage", bytes)
        val ref = SetBank.choices(first).single()
        assertEquals(3, ref.source)
        assertFalse(ref in SetBank.choices(second))
        File(temp.root, "${second.id}.bank").copyTo(File(temp.root, "${first.id}.bank"), overwrite = true)
        assertThrows(IllegalStateException::class.java) { library.inspect(ref.id) }
    }

    @Test fun migrationReopensBothInputsAndOnlyPublishesVerifiedOutput() {
        val library = SoundLibrary(temp.root)
        val source = library.save("Source", bytes)
        val target = library.save("Target", bytes.copyOf().apply { this[8] = 5; this[265] = 89 })
        val plan = SoundMigration.plan(source, target, 3, 4, setOf(388))
        val paths = listOf(source, target).map { File(temp.root, "${it.id}.bank") }
        val originals = paths.map { it.readBytes() }
        val result = library.migrate(plan, "Migrated")
        assertEquals(setOf(389, 516), library.inspect(result.id).first.voices.keys)
        paths.forEachIndexed { index, file ->
            assertArrayEquals(originals[index], file.readBytes())
            file.appendBytes(byteArrayOf(1))
            assertThrows(IllegalStateException::class.java) { library.migrate(plan, "Stale") }
            file.writeBytes(originals[index])
        }
        val output = File(temp.root, "interrupted.bank")
        assertThrows(IllegalStateException::class.java) {
            LocalLibrary.atomicWriteVerified(output, bytes) { error("interrupted during verification") }
        }
        assertFalse(output.exists())
        assertEquals(3, temp.root.listFiles()!!.size)
        paths.forEachIndexed { index, file -> assertArrayEquals(originals[index], file.readBytes()) }
    }

    @Test fun localCopiesAreIndependentAndVerifiedOnReopen() {
        val library = SoundLibrary(temp.root)
        val first = library.save("../Piano", bytes)
        assertFalse(first.filename.contains("/"))
        val second = library.save("Piano", bytes)
        assertNotEquals(first.id, second.id)
        val reopened = SoundLibrary(temp.root)
        assertEquals(setOf(first, second), reopened.list().toSet())
        reopened.delete(first.id)
        assertEquals(second, library.list().single())
        assertArrayEquals(bytes, reopened.bytes(second.id))
        File(temp.root, "${second.id}.bank").appendBytes(byteArrayOf(0))
        assertThrows(IllegalStateException::class.java) { library.load(second.id) }
        assertTrue(reopened.list().isEmpty())
        assertThrows(IllegalArgumentException::class.java) { library.delete("../bad") }
        assertThrows(IllegalArgumentException::class.java) { library.save("Broken", bytes.copyOf(20)) }
    }
}
