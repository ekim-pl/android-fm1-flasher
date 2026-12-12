package pl.ekim.fm1_flasher

object CatalogRefreshPolicy {
    fun shouldRefresh(offline: Boolean, network: Boolean, sources: List<CatalogSource>, now: Long): Boolean =
        !offline && network && sources.any { it.active && it.due(now) }
}
