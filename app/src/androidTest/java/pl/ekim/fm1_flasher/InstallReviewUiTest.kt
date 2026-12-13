package pl.ekim.fm1_flasher

import android.content.Intent
import android.test.InstrumentationTestCase
import android.test.InstrumentationTestRunner
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.flow.MutableStateFlow

@Suppress("DEPRECATION")
class InstallReviewUiTest : InstrumentationTestCase() {
    private val entry = localEntry().copy(name = "Oryginalny firmware", author = "M-VAVE", version = "V15")
    private val device = FleetDevice("test", "M-VAVE FM-1", endpoint = Endpoint(1, "test", 1),
        identity = FirmwareIdentity("FM-1", "016"), chip = FlashChip.OLD)
    private val port = AppPort("1", "M-VAVE FM-1")
    private val offers = listOf(
        entry.copy(id = "choral", name = "ChoralRoot", author = "Quixotic7", version = "0.46"), entry,
        entry.copy(id = "shrub", name = "SHRUB", author = "Xfer Inc.", version = "2.17"),
        entry.copy(id = "sloop", name = "SLOOP", author = "isod89", version = "2.8.5")
    )
    private val actions = mutableListOf<AppAction>()
    private val snapshot = MutableStateFlow(AppSnapshot(initialized = true, busy = false, language = "pl",
        status = AppText.Plain(""), fleetAvailable = true, fleet = listOf(device),
        ports = listOf(port), target = port, identity = device.identity, chip = device.chip,
        catalog = Catalog(offers, "", 0, true), ready = entry,
        favorites = setOf(offers[0].key, offers[2].key),
        downloads = listOf(LocalPackage(entry, 1, 1000), LocalPackage(offers[2], 1, 1000))))
    private val roots = mutableListOf<ViewRootForTest>()

    // Local, synthetic cover art for the reference screenshots. The stock row tests the fallback.
    private fun previewCover(offer: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? {
        if (offer.id == entry.id) return null
        val bitmap = android.graphics.Bitmap.createBitmap(162, 162, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(0xff080909.toInt())
        if (offer.id == "choral") {
            listOf(0xffdb4216, 0xffffb433, 0xfffdfdfd).forEachIndexed { index, color ->
                ink.color = color.toInt()
                val y = 99f + index * 14f
                canvas.drawRect(0f, y, 162f, y + 9f, ink)
            }
        } else if (offer.id == "shrub") {
            ink.shader = android.graphics.RadialGradient(81f, 81f, 106f, 0xff2a6507.toInt(),
                0xff020803.toInt(), android.graphics.Shader.TileMode.CLAMP)
            canvas.drawPaint(ink)
            ink.shader = null
        }
        ink.textAlign = android.graphics.Paint.Align.CENTER
        ink.textSize = if (offer.id == "choral") 20f else 25f
        ink.color = if (offer.id == "shrub") 0xffceff70.toInt() else android.graphics.Color.WHITE
        canvas.drawText(offer.name, 81f, 87f, ink)
        return bitmap.asImageBitmap()
    }

    private data class Viewport(val width: Int, val scale: Float, val landscape: Boolean = false)
    private val viewport = androidx.compose.runtime.mutableStateOf<Viewport?>(null)
    private val coverCalls = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun scenario(block: () -> Unit) {
        val backend = object : AppBackend {
            override val state = snapshot
            override fun perform(action: AppAction) { actions += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? {
                coverCalls.merge(entry.key, 1, Int::plus)
                return previewCover(entry)
            }
        }
        val previous = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        try {
            val preview = (instrumentation as InstrumentationTestRunner).arguments?.getString("ekimPreview")
            instrumentation.runOnMainSync {
                activity.setContent {
                    val size = viewport.value ?: preview?.let { Viewport(440, 1f) }
                    if (size == null) activity.AndroidContent(backend)
                    else {
                        val density = Density(activity.resources.displayMetrics.widthPixels.toFloat() / size.width, size.scale)
                        CompositionLocalProvider(LocalDensity provides density) {
                            if (!size.landscape) activity.AndroidContent(backend)
                            else androidx.compose.ui.layout.Layout(content = { activity.AndroidContent(backend) }) { children, constraints ->
                                val height = (390 * density.density).toInt()
                                val child = children.single().measure(androidx.compose.ui.unit.Constraints.fixed(constraints.maxWidth, height))
                                layout(constraints.maxWidth, constraints.maxHeight) { child.place(0, 0) }
                            }
                        }
                    }
                }
            }
            block()
        } finally {
            instrumentation.runOnMainSync {
                activity.finish()
                ViewRootForTest.onViewCreatedCallback = previous
            }
        }
    }

    private fun await(label: String, click: Boolean = false, double: Boolean = false) {
        repeat(60) {
            instrumentation.waitForIdleSync()
            var found = false
            instrumentation.runOnMainSync {
                val nodes = roots.filter { it.view.isAttachedToWindow }
                    .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                val matching = nodes.filter { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                }
                found = if (click) matching.any { node ->
                    val tap = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: return@any false
                    tap().also { if (double) tap() }
                }
                    else matching.isNotEmpty()
                if (!found && it > 5) nodes.firstNotNullOfOrNull {
                    it.config.getOrNull(SemanticsActions.ScrollBy)?.action
                }?.invoke(0f, 280f)
            }
            if (found) return
            Thread.sleep(60)
        }
        fail("Missing $label")
    }

    fun testResponsiveLibrary() {
        val widths = listOf(320, 390, 440, 599, 600, 840)
        viewport.value = Viewport(widths.first(), 2f)
        scenario {
            widths.forEachIndexed { index, width ->
                val scale = listOf(2f, 1.5f, 1f)[index % 3]
                val lang = listOf("pl", "en", "zh-Hans")[index % 3]
                instrumentation.runOnMainSync {
                    viewport.value = Viewport(width, scale, width == 840)
                    snapshot.value = snapshot.value.copy(language = lang, appearance = if (index % 2 == 0) "LIGHT" else "DARK")
                }
                await(listOf("Pakiety firmware", "Firmware packages", "固件包")[index % 3])
                val labels = listOf("Urządzenia", "Devices", "设备")
                await(labels[index % 3])
                var validTab = false
                instrumentation.runOnMainSync {
                    val nodes = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                    val tab = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text ->
                        text.text == labels[index % 3]
                    } == true && it.config.contains(SemanticsProperties.Selected) }
                    val minPixels = instrumentation.targetContext.resources.displayMetrics.widthPixels * 48f / width - 1
                    validTab = tab != null && tab.boundsInRoot.width >= minPixels && tab.boundsInRoot.height >= minPixels
                }
                assertTrue("Navigation at $width dp and $scale", validTab)
            }
        }
    }

    fun testLibraryDeviceStates() = scenario {
        await("M-VAVE FM-1")
        snapshot.value = snapshot.value.copy(fleet = emptyList())
        await("Podłącz instrument")
        snapshot.value = snapshot.value.copy(fleet = listOf(device, device.copy(id = "two")))
        await("Podłączone: 2 · wspólna biblioteka")
    }

    fun testLibraryThemes() = scenario {
        for (theme in listOf("LIGHT", "DARK")) {
            snapshot.value = snapshot.value.copy(appearance = theme)
            await("Pakiety firmware")
            await("ChoralRoot")
            preview(theme)
        }
        assertEquals(1, coverCalls[offers.first().key])
    }

    private fun review() {
        await("Urządzenia", true)
        await("Przed instalacją", true)
        await("Kontrola przed zapisem")
    }

    fun testReviewDoesNotWrite() = scenario {
        review()
        for (theme in listOf("LIGHT", "DARK")) {
            snapshot.value = snapshot.value.copy(appearance = theme)
            await("Dodaj do planu")
            preview(theme)
        }
        assertTrue(actions.isEmpty())
        await("Dodaj do planu", true, double = true)
        assertEquals(listOf(AppAction(AppActionKind.QUEUE_ADD, device.id, entry.key)), actions)
    }

    fun testChangedTargetOrHashInvalidatesReview() = scenario {
        review()
        snapshot.value = snapshot.value.copy(fleet = listOf(device.copy(endpoint = Endpoint(1, "test", 2))))
        await("Szczegóły")
        await("Przed instalacją", true)
        await("Kontrola przed zapisem")
        snapshot.value = snapshot.value.copy(downloads = emptyList())
        await("Szczegóły")
        assertTrue(actions.isEmpty())
    }

    fun testMissingIntegrityEvidenceIsNeutral() = scenario {
        review()
        await("Paczka zapisana lokalnie")
        assertTrue(actions.isEmpty())
    }

    fun testUnknownChipRequiresExplicitAcknowledgement() {
        val unknown = entry.copy(chip = "unknown")
        snapshot.value = snapshot.value.copy(ready = unknown, downloads = listOf(LocalPackage(unknown, 1, 1000)))
        scenario {
            await("Urządzenia", true)
            await("Wymuś instalację (nieznana zgodność)", true)
            await("Rozumiem ryzyko i chcę wymusić instalację.")
            assertTrue(actions.isEmpty())
        }
    }

    fun testPortableDisconnectDismissesConfirmation() {
        snapshot.value = snapshot.value.copy(fleetAvailable = false, fleet = emptyList())
        scenario {
            await("Flasher", true)
            await("Przed instalacją", true)
            await("Przejdź do potwierdzenia", true)
            await("Zainstaluj na tym urządzeniu")
            snapshot.value = snapshot.value.copy(target = null, identity = null, ports = emptyList())
            await("Flasher")
            assertTrue(actions.isEmpty())
        }
    }

    fun testChangedPlanClosesSmkApproval() {
        val smk = device.copy(identity = FirmwareIdentity("SMK-37 Elite", "016"))
        val pair = listOf(smk, device.copy(id = "two", endpoint = Endpoint(2, "second", 1)))
        val jobs = pair.map { FlashJob("job-${it.id}", it.id, it.alias, it.endpoint!!, entry.key, entry.sha256,
            entry.name, entry.version, it.identity!!, it.chip) }
        snapshot.value = snapshot.value.copy(fleet = pair, jobs = jobs)
        scenario {
            await("Zadania", true)
            await("Zainstaluj na 2 instrumentach", true)
            await("Potwierdź model i kopię zapasową")
            snapshot.value = snapshot.value.copy(jobs = listOf(jobs[0].copy(hash = "changed"), jobs[1]))
            await("Plan nie odpowiada bieżącym połączeniom lub paczkom. Usuń dotknięte zadania, ponownie odczytaj instrumenty i ułóż plan.")
            var approvalOpen = true
            instrumentation.runOnMainSync {
                approvalOpen = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                    .any { it.config.getOrNull(SemanticsProperties.Text)?.any { text ->
                        text.text == "Sprawdzono modele i zapisano kopie"
                    } == true }
            }
            assertFalse(approvalOpen)
            assertTrue(actions.isEmpty())
            snapshot.value = snapshot.value.copy(jobs = jobs)
            await("Zainstaluj na 2 instrumentach", true)
            await("Sprawdzono modele i zapisano kopie", true, double = true)
            val token = FleetPolicy.token(jobs)
            assertEquals(listOf(AppAction(AppActionKind.QUEUE_START, token, confirmedHash = token)), actions)
        }
    }

    fun testLeavingLoggerCancelsRefreshWithoutStartingAnotherMonitor() {
        snapshot.value = snapshot.value.copy(fleetAvailable = false, experimental = true,
            monitorRunning = true, monitorRows = listOf(LogRow(1, "fixture", 1, "Note", "90 40 7F")))
        scenario {
            await("Więcej", true)
            await("Logger MIDI", true)
            await("90 40 7F")
            snapshot.value = snapshot.value.copy(appearance = "DARK")
            await("Biblioteka", true)
            await("Pakiety firmware")
            val before = actions.toList()
            Thread.sleep(400)
            assertTrue(before.isNotEmpty())
            assertTrue(before.all { it.kind == AppActionKind.LOGGER_REFRESH })
            assertEquals(before, actions)
        }
    }

    private fun preview(theme: String) {
        val run = (instrumentation as InstrumentationTestRunner).arguments?.getString("ekimPreview")
        if (run != null) {
            Thread.sleep(800)
            instrumentation.waitForIdleSync()
            android.util.Log.i("EkimPreview", "Ready $run $theme")
            Thread.sleep(9000)
        }
    }
}
