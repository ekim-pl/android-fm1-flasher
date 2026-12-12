package pl.ekim.fm1_flasher

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BankRepositoryTest {
    @get:Rule val temp = TemporaryFolder()
    val manifest = File("src/main/assets/dx7-catalog.json").readText()
    private val url = "https://example.org/dx/index.json"
    private val raw = Dx7Bank.fromPacked(ByteArray(4096)).syx()
    private fun external(path: String = "https://example.org/dx/a.syx", revision: String = "1", payload: ByteArray = raw): String {
        val row = org.json.JSONObject(manifest).getJSONArray("banks").getJSONObject(0)
            .put("revision", revision).put("url", path).put("sha256", FirmwarePackage.sha256(payload))
        return org.json.JSONObject().put("schema", 1).put("banks", org.json.JSONArray().put(row)).toString()
    }

    @Test fun refreshRetireAndOfflineKeepPins() {
        var document = external()
        var bytes = raw
        val lib = BankLibrary(temp.root)
        val repo = BankRepository(lib, manifest) { address, _, permits ->
            assertTrue(permits(address))
            assertFalse(permits("https://example.org/other"))
            assertFalse(permits("https://other.example/dx/a.syx"))
            if (address == url) document.toByteArray() else bytes
        }
        repo.refresh(url)
        val entry = repo.catalog().last()
        val ref = repo.download(entry)
        lib.saveSet(BankSlot.entries.associateWith { ref })
        bytes = Dx7Bank.fromPacked(ByteArray(4096) { 1 }).syx()
        assertThrows(IllegalArgumentException::class.java) { repo.download(entry) }
        document = external(payload = bytes)
        assertThrows(IllegalArgumentException::class.java) { repo.refresh(url) }
        document = "{}"
        assertThrows(Exception::class.java) { repo.refresh(url) }
        assertEquals(entry, BankRepository(BankLibrary(temp.root), manifest) { _, _, _ -> error("offline") }.catalog().last())
        document = external(revision = "2", payload = bytes)
        repo.refresh(url)
        assertThrows(IllegalArgumentException::class.java) { repo.download(entry) }
        repo.download(repo.catalog().last())
        document = """{"schema":1,"banks":[]}"""
        repo.refresh(url)
        assertEquals(4, repo.catalog().size)
        repo.remove(url)
        lib.clearDownloads()
        assertArrayEquals(raw, lib.load(lib.sets().single().slots.getValue(BankSlot.A)).syx())
        document = external(payload = bytes)
        assertThrows(IllegalArgumentException::class.java) { repo.refresh(url) }
    }

    @Test fun corruptRemoteCacheLeavesCopiesAvailable() {
        val lib = BankLibrary(temp.root)
        val set = lib.importSet(List(4) { Dx7Bank.parseSyx(raw) }, "Offline")
        File(temp.root, "sources.json").writeText("broken")
        val view = BankRepository(lib, manifest).view()
        assertTrue(view.catalogError)
        assertEquals(set, view.sets.single())
        assertEquals(32, view.voices.getValue(set.slots.getValue(BankSlot.B).id).size)
    }

    @Test fun noCredentialsOrEscapingScope() {
        var requests = 0
        var doc = external()
        val repo = BankRepository(BankLibrary(temp.root), manifest) { _, _, _ -> requests++; doc.toByteArray() }
        for (invalid in listOf("https://token@example.org/x", "$url?token=x", "http://example.org/x", "$url#fragment"))
            assertThrows(Exception::class.java) { repo.refresh(invalid) }
        assertEquals(0, requests)
        for (path in listOf("https://other.example/x", "https://example.org/dx/../x", "https://example.org/dx/%2e%2e/x",
            "https://example.org/dx/a.syx?key=x", "https://example.org/wrong")) {
            doc = external(path)
            assertThrows(Exception::class.java) { repo.refresh(url) }
        }
        assertEquals(4, repo.catalog().size)
    }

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
