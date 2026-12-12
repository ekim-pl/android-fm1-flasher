package pl.ekim.fm1_flasher

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BankRepositoryTest {
    @get:Rule val temp = TemporaryFolder()
    val manifest = File("src/main/assets/dx7-catalog.json").readText()
    @Test fun pinnedAndScoped() {
        val lib = BankLibrary(temp.root)
        val repo = BankRepository(lib, manifest) { url, limit, permits ->
            assertTrue(permits(url))
            assertFalse(permits("https://example.org/a"))
            assertEquals(4104, limit)
            ByteArray(limit)
        }
        assertEquals(4, repo.catalog().size)
        assertThrows(IllegalArgumentException::class.java) { repo.download(repo.catalog().first()) }
        assertTrue(lib.list().isEmpty())
    }
}
