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
