package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test

class CatalogRefreshPolicyTest {
    @Test fun autoRefreshUsesEachEnabledSourcesAttemptBudget() {
        val now = CatalogRepository.DAY * 10
        val hub = CatalogSource.hub.copy(attemptedAt = now, nextAttemptAt = now + CatalogRepository.DAY)
        val sources = listOf(hub, CatalogSource.awesome)
        assertFalse(CatalogRefreshPolicy.shouldRefresh(true, true, sources, now))
        assertFalse(CatalogRefreshPolicy.shouldRefresh(false, false, sources, now))
        assertFalse(CatalogRefreshPolicy.shouldRefresh(false, true, sources, now + 1))
        assertFalse(CatalogRefreshPolicy.shouldRefresh(false, true, sources, now - 1))
        assertTrue(CatalogRefreshPolicy.shouldRefresh(false, true, sources, now + CatalogRepository.DAY))
        assertTrue(CatalogRefreshPolicy.shouldRefresh(false, true, listOf(hub, CatalogSource.awesome.copy(enabled = true)), now))
    }
}
