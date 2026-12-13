package pl.ekim.fm1_flasher

import kotlin.test.*
import kotlin.coroutines.cancellation.CancellationException

class PopularityTest {
    companion object {
        const val fixture = """{
  "schemaVersion": 1,
  "algorithmVersion": 1,
  "updated": "2026-12-13T04:00:00Z",
  "repositories": {
    "demo/alpha": {
      "stars": 12, "downloads": 0, "forks": 2,
      "score": 60.0, "observedAt": "2026-12-13T04:00:00Z"
    },
    "demo/beta": {
      "stars": 6, "downloads": null, "forks": 0,
      "score": 37.5, "observedAt": "2026-12-13T04:00:00Z"
    }
  },
  "aliases": {"old/alpha": "demo/alpha"}
}"""
    }

    @Test fun parsesProducerFixture() {
        val index = PopularityIndex.parse(fixture.encodeToByteArray())
        assertEquals(60.0, index.lookup("OLD/Alpha")?.score)
        assertEquals(0L, index.lookup("demo/alpha")?.downloads)
        assertNull(assertNotNull(index.lookup("demo/beta")).downloads)
        assertNull(index.lookup(""))
    }

    @Test fun rejectsInvalidDocuments() {
        for ((from, to) in listOf(
            "Version\": 1" to "Version\": 2", "old/alpha" to "demo/beta", "old/alpha" to "x/..",
            "old/alpha" to "A/b", "old/alpha" to "x/y/z", "2026-12-13" to "2026-02-30",
            "04:00" to "03:00", "60.0" to "\"60\"", "60.0" to "NaN", "60.0" to "101",
            "60.0" to "01", "stars\": 12" to "stars\": 9223372036854775808",
            "stars\": 12" to "stars\": -1", "\"downloads\": null," to "",
            "\"demo/alpha\"}" to "\"old/alpha\"}", "algorithmVersion\": 1" to "algorithmVersion\": 2",
        )) assertFails { PopularityIndex.parse(fixture.replaceFirst(from, to).encodeToByteArray()) }
        assertFails { PopularityIndex.parse((fixture + " ".repeat(2097152)).encodeToByteArray()) }
    }

    @Test fun onlyActiveBuiltinAwesomeSourcesQualifyIndividually() {
        for (source in CatalogSource.androidDefaults(8)) {
            var calls = 0
            val cache = PopularityCache({ null }, {})
            val active = source.copy(enabled = true)
            for (candidate in listOf(active.copy(deleted = true), active.copy(builtin = false), source.copy(enabled = false), active)) {
                cache.refreshForSync(1, null, listOf(candidate), { true }) { calls++; fixture.encodeToByteArray() }
                if (candidate != active) assertEquals(0, calls)
            }
            val expected = source.id in setOf("awesome-fm1", "awesome-tfh", "awesome-mutant", "awesome-unstable")
            assertEquals(if (expected) 1 else 0, calls, source.id)
        }
    }

    @Test fun retainsLastGood() {
        var disk: ByteArray? = null
        var fail = false
        fun restart() = PopularityCache({ disk }, { check(!fail); disk = it })
        val cache = restart()
        var calls = 0
        val day = 86400000L
        fun refresh(time: Long, body: String = fixture) =
            cache.refresh(time) { calls++; body.encodeToByteArray() }.lookup("demo/alpha")?.score
        assertEquals(60.0, refresh(day))
        refresh(2 * day - 1)
        assertEquals(1, calls)
        refresh(2 * day)
        refresh(3 * day - 1)
        assertEquals(2, calls)
        val fixed = fixture.replace("60.0", "80.0")
        assertEquals(60.0, refresh(3 * day, fixed.replace("12-13", "12-12")))
        assertEquals(60.0, refresh(3 * day, "{"))
        fail = true
        assertEquals(60.0, refresh(3 * day, fixed))
        assertEquals(60.0, restart().cached().lookup("demo/alpha")?.score)
        fail = false
        assertEquals(80.0, refresh(3 * day, fixed.replace("12-13", "12-14")))
        assertEquals(6, calls)
        assertFailsWith<CancellationException> { restart().refresh(day) { throw CancellationException() } }
    }
}
