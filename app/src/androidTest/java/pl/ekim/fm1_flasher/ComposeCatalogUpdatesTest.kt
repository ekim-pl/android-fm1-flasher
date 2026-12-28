package pl.ekim.fm1_flasher

import android.content.Intent
import android.test.InstrumentationTestCase
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.activity.compose.setContent
import kotlinx.coroutines.flow.MutableStateFlow

@Suppress("DEPRECATION")
class ComposeCatalogUpdatesTest : InstrumentationTestCase() {
    fun testFirmwareCountFollowsSearchAndFavorites() {
        val lead = localEntry().copy(name = "Amber")
        val bass = lead.copy(id = "bass", sha256 = "b".repeat(64), name = "Cobalt")
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false, language = "pl",
                banks = BankLibraryView(), fleetAvailable = true, favorites = setOf(lead.key),
                catalog = Catalog(listOf(lead, bass), "", 0, true)))
            override fun perform(action: AppAction) = Unit
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        val roots = mutableListOf<ViewRootForTest>()
        val previous = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun nodes() = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        fun find(label: String) = nodes().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
        }
        fun awaitCount(label: String, itemIndex: Int = 0) {
            repeat(80) {
                var found = false
                instrumentation.runOnMainSync {
                    found = find(label) != null || nodes().any { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true }
                    // The header and empty state are separate lazy items on compact displays.
                    if (!found && it % 10 == 5) nodes().firstNotNullOfOrNull { node ->
                        node.config.getOrNull(SemanticsActions.ScrollToIndex)?.action
                    }?.invoke(itemIndex)
                }
                if (found) return
                Thread.sleep(50)
            }
            fail("Missing $label")
        }
        fun search(query: String) = instrumentation.runOnMainSync {
            val field = nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
            assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(query)))
        }
        try {
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            awaitCount("Firmware (2)")
            search("Cobalt")
            awaitCount("Firmware (1 z 2)")
            instrumentation.runOnMainSync {
                assertTrue(find("Ulubione")!!.config[SemanticsActions.OnClick].action!!.invoke())
            }
            awaitCount("Firmware (0 z 2)")
            awaitCount("Brak wyników", itemIndex = 1)
            instrumentation.runOnMainSync {
                assertTrue(find("Wyczyść filtry")!!.config[SemanticsActions.OnClick].action!!.invoke())
            }
            awaitCount("Firmware (2)")
            instrumentation.runOnMainSync {
                assertTrue(find("Ulubione")!!.config[SemanticsActions.OnClick].action!!.invoke())
            }
            awaitCount("Firmware (1 z 2)")
            backend.state.value = backend.state.value.copy(favorites = setOf(lead.key, bass.key))
            awaitCount("Firmware (2)")
        } finally {
            instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = previous }
        }
    }

    fun testCatalogChangesBehindSourceDialogKeepAccessibilityAttached() {
        val hub = CatalogSource.hub.copy(snapshot = true, checkedAt = System.currentTimeMillis(), entryCount = 1)
        val extra = CatalogSource.awesome.copy(snapshot = true, checkedAt = System.currentTimeMillis(), entryCount = 1)
        val first = localEntry().copy(name = "Hub firmware")
        val second = first.copy(sourceId = extra.id, name = "Additional firmware")
        var moved: AppAction? = null
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false,
                catalog = Catalog(listOf(first), "", hub.checkedAt, true, listOf(hub, extra), listOf(first, second))))
            override fun perform(action: AppAction) { if (action.kind == AppActionKind.SOURCE_MOVE) moved = action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        val roots = mutableListOf<ViewRootForTest>()
        val previousCallback = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun nodes() = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        fun click(text: String) {
            instrumentation.waitForIdleSync()
            Thread.sleep(50)
            instrumentation.runOnMainSync {
                val node = nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true && node.config.getOrNull(SemanticsActions.OnClick) != null }
                    ?: error("Missing $text")
                assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
            }
            instrumentation.waitForIdleSync()
        }
        try {
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            click("Settings"); click("Firmware sources")
            click("↓ Move down")
            assertEquals(AppAction(AppActionKind.SOURCE_MOVE, hub.id, "1"), moved)
            repeat(8) { index ->
                instrumentation.runOnMainSync {
                    val enabled = index % 2 == 0
                    backend.state.value = backend.state.value.copy(busy = true)
                    backend.state.value = backend.state.value.copy(busy = false,
                        catalog = Catalog(if (enabled) listOf(first, second) else listOf(first), "", hub.checkedAt, true,
                            listOf(hub, extra.copy(enabled = enabled, revision = index.toLong())), listOf(first, second)))
                }
                // IdleSync does not wait for a pending Compose frame/dialog attachment.
                var visible = false
                val deadline = android.os.SystemClock.uptimeMillis() + 2_000
                while (!visible && android.os.SystemClock.uptimeMillis() < deadline) {
                    instrumentation.waitForIdleSync(); Thread.sleep(50)
                    instrumentation.runOnMainSync {
                        visible = nodes().any { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Firmware sources" } == true }
                    }
                }
                assertTrue("Sources dialog must remain attached after catalog update", visible)
            }
        } finally { instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = previousCallback } }
    }
    fun testRefreshSurvivesBusyFramesAndRecycledCatalogSemantics() {
        val entries = (0 until 40).map { localEntry().copy(id = "entry-$it", sha256 = it.toString(16).padStart(64, '0'), name = "Firmware $it") }
        var requests = 0
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false,
                catalog = Catalog(entries, "cached", System.currentTimeMillis(), true)))
            override fun perform(action: AppAction) {
                if (action.kind != AppActionKind.REFRESH || state.value.busy) return
                requests++
                state.value = state.value.copy(busy = true, status = msg("checking_catalog"))
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    state.value = state.value.copy(busy = false, status = msg("catalog_checked", 0),
                        catalog = state.value.catalog!!.copy(entries = entries.toList()))
                }, 200)
            }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        val roots = mutableListOf<ViewRootForTest>()
        val previousCallback = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync {
            ViewRootForTest.onViewCreatedCallback = { root -> roots += root }
        }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun nodes() = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        try {
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            instrumentation.waitForIdleSync(); Thread.sleep(100)
            repeat(6) { iteration ->
                instrumentation.runOnMainSync {
                    if (iteration == 0) {
                        val button = nodes().first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "↻ Refresh" } == true && node.config.getOrNull(SemanticsActions.OnClick) != null }
                        assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
                    } else {
                        nodes().firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
                            ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, if (iteration % 2 == 0) -900f else 900f)
                        backend.perform(AppAction(AppActionKind.REFRESH))
                    }
                }
                Thread.sleep(70)
                instrumentation.runOnMainSync {
                    assertTrue(backend.state.value.busy)
                    assertTrue(nodes().isNotEmpty())
                }
                Thread.sleep(220); instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    assertFalse(backend.state.value.busy)
                    assertTrue(nodes().isNotEmpty())
                }
            }
            assertEquals(6, requests)
        } finally { instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = previousCallback } }
    }


    fun testAlternateActionsKeepTheirKey() {
        val primary = localEntry().copy(name = "Amber")
        val alternate = primary.copy(sourceId = "extra", name = "Cobalt")
        val license = """{"license":"CC-BY-4.0","attribution":"Firmware list by The Firmware Hub","terms":"Credit the author."}"""
        val sources = listOf(CatalogSource.hub.copy(license = license), CatalogSource("extra", "Extra", "https://example.org/", true,
            snapshot = true, checkedAt = System.currentTimeMillis()))
        val catalog = Catalog(listOf(primary, alternate), "", 0, true, sources)
        val sent = mutableListOf<AppAction>()
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false, language = "en",
                favorites = setOf(alternate.key), downloads = listOf(LocalPackage(alternate, 12, 1024)), catalog = catalog))
            override fun perform(action: AppAction) { sent += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        val roots = mutableListOf<ViewRootForTest>()
        val previous = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun await(label: String, click: Boolean = false, absent: Boolean = false) {
            repeat(200) { attempt ->
                var ready = false
                instrumentation.runOnMainSync {
                    val nodes = roots.filter { it.view.isAttachedToWindow }
                        .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                    val node = nodes.firstOrNull { n ->
                        (n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true ||
                            n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true) &&
                            (!click || n.config.contains(SemanticsActions.OnClick))
                    }
                    ready = when {
                        absent -> node == null
                        node == null || node.size.height == 0 -> false
                        click -> node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
                        else -> true
                    }
                    // A small viewport can leave the first lazy row below the search controls.
                    if (!ready && click && (label == "Amber" || label == "Cobalt") && attempt % 10 == 5) {
                        nodes.firstOrNull { it.config.contains(SemanticsActions.ScrollBy) }
                            ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 340f)
                    }
                }
                if (ready) return
                Thread.sleep(50)
            }
            fail("Unexpected UI for $label")
        }
        fun checkMenu(first: String, second: String, selected: String) {
            await("Package offers", click = true)
            await(second)
            instrumentation.runOnMainSync {
                val items = roots.filter { it.view.isAttachedToWindow }
                    .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                    .filter { it.config.contains(SemanticsProperties.Selected) }
                    .sortedBy { it.positionInRoot.y }
                    .map { it.config[SemanticsProperties.Text].first().text to it.config[SemanticsProperties.Selected] }
                assertEquals(listOf(first to (first == selected), second to (second == selected)), items)
            }
        }
        val amber = "The Firmware Hub · Amber · 1"
        val cobalt = "Extra · Cobalt · 1"
        try {
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            await("Firmware (1)")
            await("Amber", click = true)
            await("Package offers")
            await("Extra · Cobalt · 1", absent = true)
            await("Technical details", click = true)
            await(primary.product)
            await(primary.sha256)
            await("CC-BY-4.0")
            await("Firmware list by The Firmware Hub")
            await("Credit the author.")
            await(license, absent = true)
            await("Technical details", click = true)
            await(primary.sha256, absent = true)
            checkMenu(amber, cobalt, amber)
            instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
            await("Extra · Cobalt · 1", absent = true)
            val positions = mutableMapOf<String, Float>()
            var isDialog = false
            // The semantics tree can appear a frame before measurement and placement.
            // Wait for the page to lay out before comparing unclipped coordinates.
            for (attempt in 0 until 100) {
                instrumentation.runOnMainSync {
                    positions.clear()
                    val nodes = roots.filter { it.view.isAttachedToWindow }
                        .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                    isDialog = nodes.any { it.config.contains(SemanticsProperties.IsDialog) }
                    nodes.filter { it.size.height > 0 }.forEach { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.forEach { label ->
                            positions[label.text] = node.positionInRoot.y
                        }
                    }
                }
                if (positions.values.distinct().size > 1 &&
                    positions.keys.containsAll(listOf("FM-1", "Amber", primary.description))) break
                Thread.sleep(50)
            }
            assertFalse("Firmware details must be a full screen", isDialog)
            assertTrue("Poster must precede title: $positions", positions.getValue("FM-1") < positions.getValue("Amber"))
            assertTrue("Title must precede description: $positions", positions.getValue("Amber") < positions.getValue(primary.description))
            instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
            await("Firmware (1)")
            await("Amber", click = true)
            await("Package offers", click = true)
            await("Extra · Cobalt · 1", click = true)
            await("Extra · Cobalt · 1", absent = true)
            await("★ Favorited · remove")
            backend.state.value = backend.state.value.copy(catalog = catalog.copy(sources = sources.reversed()))
            checkMenu(cobalt, amber, cobalt)
            await(cobalt, click = true)
            await(cobalt, absent = true)
            await("★ Favorited · remove", click = true)
            await("Download again · 1", click = true)
            await("Remove local package", click = true)
            assertEquals(listOf(AppActionKind.FAVORITE, AppActionKind.DOWNLOAD, AppActionKind.REMOVE), sent.map { it.kind })
            assertTrue(sent.all { it.id == alternate.key })
            await("Remove local package", absent = true)
            await("Cobalt", click = true)
            await("Use for flashing")
            val replacement = alternate.copy(sha256 = "e".repeat(64))
            backend.state.value = backend.state.value.copy(catalog = catalog.copy(entries = listOf(primary, replacement)))
            await("Firmware (2)")
            await("Use for flashing", absent = true)
            backend.state.value = backend.state.value.copy(catalog = catalog)
            await("Firmware (1)")
            await("Amber", click = true)
            await("Package offers", click = true)
            await("Extra · Cobalt · 1", click = true)
            await("Extra · Cobalt · 1", absent = true)
            await("Use for flashing", click = true)
            assertEquals(AppActionKind.USE, sent.last().kind)
            assertEquals(alternate.key, sent.last().id)
        } finally {
            instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = previous }
        }
    }
}
