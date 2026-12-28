package pl.ekim.fm1_flasher

import kotlin.test.*

class FirmwareWatchTest {
    private val source = CatalogSource.hub.copy(enabled = true, snapshot = true, checkedAt = 1)
    private val a = CatalogEntry("a", "Same", "", "", "1", "author/project", null, null,
        "a".repeat(64), "FM-1_015", "new", false, sourceId = source.id)
    private val b = a.copy(sha256 = "b".repeat(64))
    private val catalog = Catalog(listOf(a), "", 1, true, sources = listOf(source))
    private fun start(scope: WatchScope = WatchScope.OFFER) =
        FirmwareWatch().edit(WatchEdit.Follow(WatchRule.from(a, scope), a.key), catalog)

    @Test fun baselineMetadataAndMissingOffersAreQuiet() {
        val log = start().sync(source, listOf(a.copy(name = "New name", description = "Changed")), 2)
            .sync(source, emptyList(), 3)
            .sync(source, listOf(b.copy(sourceId = "other"), b.copy(id = "other")), 4)
            .sync(source.copy(enabled = false), listOf(b), 5)
        assertTrue(log.events.isEmpty())
        assertEquals("New name", log.rules.single().title)
        assertEquals(a.sha256, log.rules.single().marks.single().hash)
    }

    @Test fun repeatedSyncAndRoundTripPreserveRealReversions() {
        val log = start().sync(source, listOf(b), 2).sync(source, listOf(b), 2)
        val change = log.events.single()
        assertEquals(WatchChange.REPLACED, change.change)
        assertEquals(a.sha256, change.before?.hash)
        assertEquals(b.sha256, change.after.hash)
        val read = log.edit(WatchEdit.Read(change.id), catalog)
        assertEquals(0, read.unread)
        val restored = FirmwareWatch.decode(read.encode().toString())
        assertEquals(read, restored)
        val next = restored.sync(source, listOf(a), 4).sync(source, listOf(b), 5)
        assertEquals(3, next.events.map { it.revision }.distinct().size)
        assertEquals(2, next.unread)
        val stop = next.edit(WatchEdit.Stop(next.rules.single().rule), catalog)
        assertEquals(stop, stop.sync(source, listOf(a), 6))
    }

    @Test fun repositoryUsesSourceAndChannelAndIgnoresDuplicateAssets() {
        val release = b.copy(id = "new", version = "rc")
        val log = start(WatchScope.STABLE).sync(source, listOf(a.copy(id = "mirror"),
            release.copy(beta = true), release.copy(repo = "other/project")), 2)
        assertTrue(log.events.isEmpty())
        val changed = log.sync(source, listOf(release, release.copy(id = "mirror2")), 3)
        val event = changed.events.single()
        assertEquals(WatchChange.RELEASE, event.change)
        assertEquals("1", event.before?.label)
        assertEquals("rc", event.after.label)
        assertEquals(changed.events, changed.sync(source, listOf(release.copy(id = "mirror2"), release), 4).events)
    }

    @Test fun explicitBlockSurvivesMissingEntriesUntilRestored() {
        val blocked = a.copy(blocked = true)
        val log = start().sync(source, listOf(blocked), 2).sync(source, emptyList(), 3)
            .sync(source, listOf(blocked), 4)
        assertEquals(WatchChange.BLOCKED, log.events.single().change)
        assertTrue(catalog.copy(knownEntries = listOf(blocked)).removed(a))
        assertEquals(WatchChange.RESTORED, log.sync(source, listOf(a), 5).events.first().change)
    }
}
