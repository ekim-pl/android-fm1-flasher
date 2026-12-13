package pl.ekim.fm1_flasher

import java.net.SocketTimeoutException
import org.junit.Assert.*
import org.junit.Test

class AndroidPopularityTest {
    private var disk: ByteArray? = null
    private var online = true
    private val calls = mutableListOf<String>()
    private var status = 200
    private val body = """{"schemaVersion":1,"algorithmVersion":1,"updated":"2026-12-13T04:00:00Z",
        "repositories":{"demo/a":{"stars":12,"downloads":0,"forks":2,"score":60,
        "observedAt":"2026-12-13T04:00:00Z"}},"aliases":{}}""".encodeToByteArray()
    private fun adapter() = AndroidPopularity(PopularityCache({ disk }, { disk = it }), { online }) { url, limit, permits, active ->
        calls += url
        assertEquals(2097152, limit)
        assertTrue(active())
        assertTrue(permits(url))
        assertFalse(permits("$url?redirect"))
        if (status == 0) throw SocketTimeoutException()
        CatalogResponse(status, body)
    }

    @Test fun unavailableOnlineStateSkipsOptionalRequest() {
        val client = AndroidPopularity(PopularityCache({ null }, {}), { error("settings unavailable") }) { _, _, _, _ ->
            throw AssertionError("Unexpected ranking request")
        }
        client.refresh(1, null, CatalogSource.androidDefaults(8))
        assertSame(PopularityIndex.EMPTY, client.cached())
    }

    @Test fun onlyFullOnlineAwesomeSyncFetchesOnce() {
        val sources = CatalogSource.androidDefaults(8)
        val client = adapter()
        assertSame(PopularityIndex.EMPTY, client.cached())
        client.refresh(1, "awesome-fm1", sources)
        online = false
        client.refresh(1, null, sources)
        online = true
        client.refresh(1, null, sources.map { it.copy(builtin = false) })
        client.refresh(1, null, sources.map { it.copy(enabled = it.id == CatalogSource.MUTANT) })
        client.refresh(1, null, sources.map { it.copy(enabled = it.id == "awesome-mvave") })
        assertTrue(calls.isEmpty())
        client.refresh(1, null, sources)
        adapter().refresh(2, null, sources)
        assertEquals(listOf("https://raw.githubusercontent.com/ekim-pl/awesome-fm1/main/popularity.json"), calls)
        for (code in listOf(404, 206, 0)) {
            status = code
            client.refresh(86400001, null, sources)
            assertEquals(60.0, adapter().cached().lookup("demo/a")?.score)
        }
        assertEquals(4, calls.size)
    }
}
