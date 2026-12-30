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
        entry.copy(id = "choral", sha256 = "3".repeat(64), name = "ChoralRoot", author = "Quixotic7", version = "0.46"), entry,
        entry.copy(id = "shrub", sha256 = "4".repeat(64), name = "SHRUB", author = "Xfer Inc.", version = "2.17"),
        entry.copy(id = "sloop", sha256 = "5".repeat(64), name = "SLOOP", author = "isod89", version = "2.8.5")
    )
    private val actions = mutableListOf<AppAction>()
    private val snapshot = MutableStateFlow(AppSnapshot(initialized = true, busy = false, language = "pl",
        status = AppText.Plain(""), banks = BankLibraryView(), fleetAvailable = true, fleet = listOf(device),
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

    private var inspection = SmartFlash(MidiWriter.MVAVE, 0x93000)

    private val discoveryRequests = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val migrations = mutableListOf<SoundMigration>()
    private val analysisFiles = mutableListOf<PickedFile>()

    private fun scenario(block: () -> Unit) {
        val backend = object : AppBackend {
            override val state = snapshot
            override suspend fun analysisBackup(id: String): PickedFile {
                check(id == "full")
                return PickedFile("full.bin", ByteArray(FlashLayout.SIZE))
            }
            override fun discoveryGet(url: String, limit: Int): CatalogResponse {
                discoveryRequests.add(url)
                return when (url) {
                    "https://example.org/install" -> CatalogResponse(200,
                        """<a href="https://raw.githubusercontent.com/demo/test/main/file.fwsc">download</a>""".encodeToByteArray())
                    "https://raw.githubusercontent.com/demo/test/main/file.fwsc" -> CatalogResponse(200, testPackage())
                    else -> CatalogResponse(404)
                }
            }
            override suspend fun discoveryFile() = analysisFiles.removeFirstOrNull()
            override suspend fun analysisFile(entry: CatalogEntry?) = analysisFiles.removeFirstOrNull()
            override suspend fun inspectMidi(entry: CatalogEntry) = inspection
            override fun migrateSounds(plan: SoundMigration, name: String) {
                migrations += plan
                val output = state.value.sounds.last().copy(id = "result", name = name)
                state.value = state.value.copy(sounds = listOf(output) + state.value.sounds, recentSound = output.id)
            }
            override fun editSet(item: InstrumentSet, delete: Boolean) {
                val rows = snapshot.value.instrumentSets
                snapshot.value = snapshot.value.copy(instrumentSets = if (delete) rows.filterNot { it.id == item.id } else rows + item)
            }
            override fun editWatch(edit: WatchEdit) {
                val catalog = checkNotNull(snapshot.value.catalog)
                snapshot.value = snapshot.value.copy(catalog = catalog.copy(watch = catalog.watch.edit(edit, catalog)))
            }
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
                // The instrumentation suite can retain test instances until the run ends.
                roots.clear()
            }
        }
    }

    private fun await(label: String, click: Boolean = false, double: Boolean = false, menu: Boolean = false, itemKey: String? = null) {
        repeat(120) {
            instrumentation.waitForIdleSync()
            var found = false
            instrumentation.runOnMainSync {
                val windows = roots.filter { it.view.isAttachedToWindow }
                    .map { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                val nodes = windows.lastOrNull { window -> window.any { it.config.contains(SemanticsProperties.IsDialog) } }
                    ?: windows.flatten()
                val matching = nodes.filter { node ->
                    (!menu || !node.config.contains(SemanticsProperties.Selected)) &&
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                }
                // A disabled dialog action can have the same label as the button behind it.
                // Wait for that action instead of falling through to the underlying screen.
                val button = matching.lastOrNull { it.config.getOrNull(SemanticsActions.OnClick)?.action != null }
                found = if (!click) matching.isNotEmpty()
                else if (button == null || button.config.contains(SemanticsProperties.Disabled)) false
                else {
                    val tap = button.config[SemanticsActions.OnClick].action
                    tap?.invoke()?.also { if (double) tap() } == true
                }
                if (!found && matching.isEmpty() && it > 8) {
                    // A tall header can leave the entire lazy device card uncomposed.
                    val scrolled = itemKey != null && nodes.any { node ->
                        val index = node.config.getOrNull(SemanticsProperties.IndexForKey)?.invoke(itemKey) ?: -1
                        index >= 0 && node.config.getOrNull(SemanticsActions.ScrollToIndex)?.action?.invoke(index) == true
                    }
                    if (!scrolled) nodes.firstNotNullOfOrNull { node ->
                        node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                            ?.takeIf { axis -> axis.value() < axis.maxValue() }
                            ?.let { node.config.getOrNull(SemanticsActions.ScrollBy)?.action }
                    }?.invoke(0f, 280f)
                }
            }
            if (found) return
            Thread.sleep(60)
        }
        var visible = emptyList<String>()
        instrumentation.runOnMainSync {
            visible = roots.filter { it.view.isAttachedToWindow }
                .flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }
        }
        fail("Missing $label in $visible")
    }

    fun testLibraryToolsAreOutsideTheListAndUpdatesFollowDownloads() {
        scenario {
            await("Pakiety firmware")
            fun labels() = roots.filter { it.view.isAttachedToWindow }
                .flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
            instrumentation.runOnMainSync {
                val visible = labels()
                assertTrue("Narzędzia" in visible)
                assertFalse(visible.any { it in listOf("Firmware Discovery", "Archiwum firmware",
                    "Zestawy", "Obserwowane", "Flash Analyzer") })
            }
            await("Narzędzia", true)
            await("Archiwum firmware")
            instrumentation.runOnMainSync {
                assertFalse(labels().any { it.startsWith("Aktualizuj paczki") })
            }
            await("Archiwum firmware", true)
            await("Historia i powrót")
            await("← Wróć", true)
            await("Pobrane", true)
            await("Narzędzia", true)
            await("Aktualizuj paczki (0)", true)
            assertEquals(listOf(AppAction(AppActionKind.UPDATE_ALL)), actions)
        }
    }

    fun testDiscoveryFetchesOnlyChosenLinkAndChecksBuildOnRequest() {
        snapshot.value = snapshot.value.copy(downloads = emptyList(), ready = null, firmwareImportAvailable = true)
        scenario {
            await(entry.name)
            await("Narzędzia", true)
            await("Firmware Discovery", true)
            await("Szukaj firmware")
            instrumentation.runOnMainSync {
                val field = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                    .single { it.config.getOrNull(SemanticsActions.SetText) != null }
                field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("https://example.org/install"))
            }
            await("Szukaj firmware", true)
            await("file.fwsc")
            assertEquals(1, discoveryRequests.size)
            await("Pobierz i sprawdź", true)
            await("FM-1_900")
            assertEquals(2, discoveryRequests.size)
            await("Sprawdź kompilację na GitHubie", true)
            await("GitHub nie zwrócił zgodnego rekordu kompilacji.")
            assertEquals(3, discoveryRequests.size)
            assertTrue(discoveryRequests.last().endsWith("/attestations/sha256:${entry.sha256}"))
            assertTrue(actions.isEmpty())
        }
    }

    fun testDiscoveryPreviewsOfflineBeforeExplicitImport() {
        val raw = testPackage()
        val data = kotlin.io.encoding.Base64.encode(raw)
        analysisFiles += PickedFile("offline.html", """<script>const fw="$data"</script>""".encodeToByteArray())
        snapshot.value = snapshot.value.copy(downloads = emptyList(), ready = null, offline = true, firmwareImportAvailable = true)
        scenario {
            await(entry.name)
            await("Narzędzia", true)
            await("Firmware Discovery", true)
            await("Otwórz plik HTML", true)
            await("FM-1_900")
            await("SHA-256 ${FirmwarePackage.sha256(raw)}")
            assertTrue(actions.isEmpty())
            await("Zapisz w bibliotece", true)
            assertEquals(AppActionKind.IMPORT_FIRMWARE, actions.single().kind)
            assertTrue(raw.contentEquals(actions.single().discovered!!.file().data))
        }
    }

    fun testRecoverySelectsOnlyTheTaggedFileAndRejectsSharedLoader() {
        val stock = entry.copy(product = "FM-1_015", chip = "old", sha256 = StockFirmware.V15_PACKAGE)
        val loader = device.copy(identity = FirmwareIdentity("ota-FM1C", stock.sha256.take(16)), model = null)
        snapshot.value = snapshot.value.copy(fleet = listOf(loader), ready = offers[2], identity = loader.identity,
            catalog = Catalog(listOf(stock, offers[2]), "", 0, true),
            downloads = listOf(LocalPackage(offers[2], 1, 1000), LocalPackage(stock, 1, 1000)))
        scenario {
            await("Urządzenia", true)
            await("Recovery Assistant", true)
            await("SHA-256 ${stock.sha256}")
            snapshot.value = snapshot.value.copy(fleet = listOf(loader.copy(identity = FirmwareIdentity("ota-FM-1", "015"))))
            await("Ten loader może też należeć do klawiatury SMK. Zapis MIDI jest zablokowany. Przed użyciem USB ROM sprawdź model na obudowie.")
            assertTrue(actions.isEmpty())
            snapshot.value = snapshot.value.copy(fleet = listOf(loader))
            await("Dodaj bieżący etap do zadań", true)
            assertEquals(AppActionKind.QUEUE_ADD, actions.single().kind)
            assertEquals(stock.sha256, actions.single().recovery?.first?.hash)
            assertNull(actions.single().recovery?.next)
        }
    }

    fun testRecoveryRequiresConfirmationForEachStep() {
        val open = device.copy(identity = FirmwareIdentity("FM-1", "8000014"))
        val stock = entry.copy(product = "FM-1_015", chip = "old", sha256 = StockFirmware.V15_PACKAGE)
        val target = offers[2]
        snapshot.value = snapshot.value.copy(fleet = listOf(open), ready = target, identity = open.identity,
            catalog = Catalog(listOf(stock, target), "", 0, true),
            downloads = listOf(LocalPackage(stock, 1, 1000), LocalPackage(target, 1, 1000)))
        scenario {
            await("Urządzenia", true)
            await("Recovery Assistant", true)
            await("Dodaj bieżący etap do zadań", true)
            val action = actions.single()
            assertEquals(AppActionKind.QUEUE_ADD, action.kind)
            assertEquals(stock.key, action.value)
            assertEquals(target.sha256, action.recovery?.next?.hash)
            val job = FlashJob("step1", device.id, device.alias, device.endpoint!!, stock.key, stock.sha256,
                stock.name, stock.version, open.identity!!, device.chip, recovery = action.recovery)
            snapshot.value = snapshot.value.copy(jobs = listOf(job))
            await("Zainstaluj na 1 instrumencie", true)
            await("Potwierdzam zapis tego etapu")
            assertEquals(1, actions.size)
            snapshot.value = snapshot.value.copy(fleet = listOf(open.copy(chip = FlashChip.UNKNOWN)))
            await("Plan nie odpowiada bieżącym połączeniom lub paczkom. Usuń dotknięte zadania, ponownie odczytaj instrumenty i ułóż plan.")
            snapshot.value = snapshot.value.copy(fleet = listOf(open))
            await("Zainstaluj na 1 instrumencie", true)
            await("Potwierdzam zapis tego etapu", true, double = true)
            assertEquals(2, actions.size)
            assertEquals(AppActionKind.QUEUE_START, actions.last().kind)
            assertEquals(job.id, actions.last().confirmedHash)
            val returned = device.copy(identity = FirmwareIdentity("FM-1", "015"), endpoint = Endpoint(2, "return", 2))
            snapshot.value = snapshot.value.copy(fleet = listOf(returned), jobs = listOf(job.copy(outcome = JobOutcome.CONFIRMED)))
            await("Przejdź do drugiego etapu", true)
            await("Dodaj bieżący etap do zadań", true)
            assertEquals(3, actions.size)
            assertEquals(AppActionKind.QUEUE_ADD, actions.last().kind)
            assertEquals(target.sha256, actions.last().recovery?.first?.hash)
            assertNull(actions.last().recovery?.next)
        }
    }

    fun testAnalyzerWorksOfflineAndDoesNotDispatchInstallation() {
        snapshot.value = snapshot.value.copy(offline = true, fleet = emptyList(), ports = emptyList(),
            target = null, identity = null, ready = null, firmwareImportAvailable = true)
        val raw = ByteArray(FlashLayout.SIZE)
        analysisFiles += PickedFile("one.bin", raw)
        analysisFiles += PickedFile("two.bin", raw.copyOf().apply { this[0xff000] = 1 })
        scenario {
            await(entry.name)
            await("Narzędzia", true)
            await("Flash Analyzer", true)
            await("Otwórz plik A", true)
            await("one.bin")
            await("Otwórz plik B", true)
            await("two.bin")
            await("Różne bajty · 1 / 1048576")
            await("Różne sektory · 1")
            await("Odłącz B", true)
            await("Otwórz plik B")
            await("← Wróć", true)
            await(entry.name)
            assertTrue(actions.isEmpty())
        }
    }

    fun testAnalyzerCanUseAnInternalBackupAndKeepItAfterFailedSelection() {
        snapshot.value = snapshot.value.copy(downloads = emptyList(),
            backups = listOf(BackupRow("full", "Full export"), BackupRow("partial", "User data", true)))
        analysisFiles += PickedFile("partial.bin", ByteArray(128))
        scenario {
            await(entry.name)
            await("Narzędzia", true)
            await("Flash Analyzer", true)
            await("Zapisane kopie", true)
            await("Full export", true)
            await("full.bin")
            await("Otwórz plik B", true)
            await("Nie można odczytać pliku. Sprawdź jego format, rozmiar i integralność.")
            await("full.bin")
            assertTrue(actions.isEmpty())
        }
    }

    fun testMidiPageAtLargeFontHasOneBackButtonAndNoCatalogStatus() {
        viewport.value = Viewport(320, 2f)
        snapshot.value = snapshot.value.copy(usbRecovery = true, status = msg("catalog_checked", 2))
        scenario {
            await("Urządzenia", true)
            await("MIDI i kopie zapasowe", true)
            await("Połączenie MIDI")
            instrumentation.runOnMainSync {
                val nodes = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                fun bounds(text: String) = nodes.single { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
                }.boundsInRoot
                val back = bounds("← Wróć")
                val title = bounds("MIDI i kopie zapasowe")
                val banks = bounds("Banki")
                assertTrue(back.width > 0 && title.width > 0 && banks.width > 0)
                assertTrue(back.right <= title.left && title.bottom <= banks.top)
                assertFalse(nodes.any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith("Katalog sprawdzony") } == true
                })
            }
            await("← Wróć", true)
            await("Menedżer kopii", true)
            await("Brak pasujących kopii")
            await("← Wróć", true)
            await("MIDI i kopie zapasowe")
            assertTrue(actions.isEmpty())
        }
    }

    fun testResponsiveLibrary() {
        val cases = listOf(
            "pl" to Viewport(320, 2f), "en" to Viewport(390, 1.5f), "zh-Hans" to Viewport(440, 1f),
            "pl" to Viewport(599, 2f), "en" to Viewport(600, 1.5f), "zh-Hans" to Viewport(840, 1f, true),
            "ja" to Viewport(320, 2f), "ja" to Viewport(390, 1.5f)
        )
        viewport.value = cases.first().second
        scenario {
            cases.forEachIndexed { index, (lang, size) ->
                val config = android.content.res.Configuration(instrumentation.targetContext.resources.configuration)
                config.setLocale(java.util.Locale.forLanguageTag(lang))
                val context = instrumentation.targetContext.createConfigurationContext(config)
                val label = context.getString(R.string.fleet_devices)
                instrumentation.runOnMainSync {
                    viewport.value = size
                    snapshot.value = snapshot.value.copy(language = lang, appearance = if (index % 2 == 0) "LIGHT" else "DARK")
                }
                await(context.getString(R.string.ekim_packages))
                await(label)
                var validTab = false
                instrumentation.runOnMainSync {
                    val nodes = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                    val tab = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text ->
                        text.text == label
                    } == true && it.config.contains(SemanticsProperties.Selected) }
                    val minPixels = instrumentation.targetContext.resources.displayMetrics.widthPixels * 48f / size.width - 1
                    validTab = tab != null && tab.boundsInRoot.width >= minPixels && tab.boundsInRoot.height >= minPixels
                }
                assertTrue("Navigation for $lang at $size", validTab)
            }
        }
    }

    fun testDetectedLoaderAndIncompatibleDevice() {
        snapshot.value = snapshot.value.copy(fleet = listOf(device.copy(identity = null, model = null)), offline = true)
        scenario {
            await("Urządzenia", true)
            await("Odczytaj instrument")
            snapshot.value = snapshot.value.copy(fleet = listOf(device.copy(
                identity = FirmwareIdentity("ota-SMK-37 Pro", "900"), model = null)))
            await("Wykryto bootloader. To połączenie pozwala tylko na odczyt.")
            snapshot.value = snapshot.value.copy(fleet = listOf(device.copy(
                identity = FirmwareIdentity("SMK-37 Elite", "016"), model = InstrumentModel.SMK37_ELITE)))
            await("Paczka jest przeznaczona dla innego modelu instrumentu.")
            assertTrue(actions.isEmpty())
        }
    }

    fun testInstrumentSetOfflineCheckDuplicateAndWithdrawal() {
        val raw = testPackage()
        val item = InstrumentSet("a".repeat(32), 1, "Scena", "", "", LocalPackage(entry, 1, raw.size.toLong()))
        snapshot.value = snapshot.value.copy(instrumentSets = listOf(item), offline = true, fleet = emptyList())
        analysisFiles.add(PickedFile("demo.fwsc", raw))
        analysisFiles.add(PickedFile("demo.fwsc", raw))
        scenario {
            await("Narzędzia", true)
            await("Zestawy", true)
            await("Sprawdź pliki lokalne", true)
            await("✓ Pliki dostępne")
            await("Wymaga połączenia")
            await("Duplikuj", true)
            await("Zapisz nowy zestaw · r1", true)
            await("Scena 2 · r1")
            await("✓ Pliki dostępne")
            assertEquals(2, snapshot.value.instrumentSets.size)
            snapshot.value = snapshot.value.copy(catalog = Catalog(emptyList(), "", 0, true, removedKeys = setOf(entry.key)))
            await("Zablokowano · Ten firmware został usunięty z ostatniego znanego katalogu. Zapis zablokowany.")
            assertTrue(actions.isEmpty())
        }
    }

    fun testWatchingDoesNotSelectOrInstallFirmware() {
        val source = CatalogSource.hub.copy(enabled = true, snapshot = true, checkedAt = 1)
        snapshot.value = snapshot.value.copy(catalog = Catalog(listOf(entry), "", 1, true, sources = listOf(source)))
        scenario {
            await(entry.name, true)
            await("Obserwuj", true)
            await("Obserwuj · Tylko ta oferta", true)
            await("Obserwowane")
            val catalog = checkNotNull(snapshot.value.catalog)
            val watch = catalog.watch.sync(source, listOf(entry.copy(sha256 = "c".repeat(64))), 2)
            snapshot.value = snapshot.value.copy(catalog = catalog.copy(watch = watch))
            await("← Wróć", true)
            await("Narzędzia", true)
            await("Obserwowane · 1", true)
            await("Oznacz jako przeczytane", true)
            await("Zmiany · 0")
            assertEquals(entry, snapshot.value.ready)
            assertTrue(actions.isEmpty())
        }
    }

    fun testUpdateThenWithdrawalInOpenDetails() {
        val latest = entry.copy(version = "V16", sha256 = "2".repeat(64))
        snapshot.value = snapshot.value.copy(catalog = Catalog(listOf(latest), "", 0, true))
        scenario {
            await(entry.name, true)
            await("Pobierz ponownie · V16")
            snapshot.value = snapshot.value.copy(catalog = Catalog(emptyList(), "", 0, true,
                removedKeys = setOf(entry.key)))
            await("Usunięty z ostatniego katalogu — zapis zablokowany.")
            assertTrue(actions.isEmpty())
        }
    }

    fun testAsynchronousUseKeepsRequestedOffer() {
        val old = entry.copy(sourceId = "other", name = "Other", sha256 = "6".repeat(64))
        snapshot.value = snapshot.value.copy(ready = old, downloads = listOf(LocalPackage(old, 0, 1000),
            LocalPackage(entry, 1, 1000)))
        scenario {
            await(entry.name, true)
            await("Użyj do flashowania", true)
            assertEquals(AppAction(AppActionKind.USE, entry.key), actions.single())
            await("Szczegóły")
            snapshot.value = snapshot.value.copy(ready = entry)
            await("Przed instalacją", true)
            await("Dodaj do planu", true)
            assertEquals(AppAction(AppActionKind.QUEUE_ADD, device.id, entry.key), actions.last())
        }
    }

    fun testPortableSameBytesWithUpdatedDescription() {
        snapshot.value = snapshot.value.copy(fleetAvailable = false, fleet = emptyList(),
            ready = entry.copy(description = "New description"))
        scenario {
            await("Flasher", true)
            await("Przed instalacją", true)
            await("Przejdź do potwierdzenia", true)
            await("Zainstaluj na tym urządzeniu", true, double = true)
            assertEquals(listOf(AppAction(AppActionKind.FLASH, port.id, entry.sha256)), actions)
        }
    }

    fun testFavoriteFromInactiveSourceStillHasDetails() {
        snapshot.value = snapshot.value.copy(fleetAvailable = false, fleet = emptyList(),
            catalog = Catalog(emptyList(), "", 0, false, knownEntries = offers))
        scenario {
            await("Więcej", true)
            await("Ulubione", true, menu = true)
            await("ChoralRoot", true)
            await("★ W ulubionych · usuń")
            assertTrue(actions.isEmpty())
        }
    }

    fun testOfflineSoundMigrationKeepsOccupiedSlotAndDoesNotSendMidi() {
        fun frame(bank: Int, slot: Int, name: String) =
            byteArrayOf(-16, 0, 32, 51, 1, 0, 16, bank.toByte(), slot.toByte()).copyOf(267).apply {
                name.encodeToByteArray().copyInto(this, 249)
                this[265] = ((5..264).sumOf { this[it].toInt() } and 127).toByte()
                this[266] = -9
            }
        val source = frame(3, 0, "Dust") + frame(3, 1, "Glass") + frame(3, 2, "Reed") + frame(3, 3, "Bend")
        val banks = listOf(SoundBank.describe("a", "Alpha", UserBank.parse(source)),
            SoundBank.describe("b", "Beta", UserBank.parse(frame(4, 2, "Pulse"))))
        snapshot.value = snapshot.value.copy(sounds = banks, ports = emptyList(), fleet = emptyList(),
            target = null, identity = null, offline = true)
        scenario {
            await("Banki", true)
            await("InfeKt", true)
            await("Przenieś brzmienia", true)
            await("Zaznacz wszystkie", true)
            await("Sprawdź przypisania · 4", true)
            await("Przenieś do B005", true)
            await("Brzmienia do skopiowania · 4 / 4")
            await("Zapisz nową kopię", true)
            await("Beta 2")
            assertEquals(516, migrations.single().rows.single { it.from == 386 }.to)
            assertTrue(actions.isEmpty())
        }
    }

    fun testBankEditSurvivesSettings() {
        val bank = BankRef("id", "Test bank", "123", "abc", "", "", 1)
        snapshot.value = snapshot.value.copy(banks = BankLibraryView(local = listOf(bank),
            voices = mapOf(bank.id to List(32) { "Voice $it" })))
        scenario {
            await("Banki", true)
            await("Edytuj kopię", true)
            await("Kopiuj brzmienie", true)
            await("• 01 · Voice 0")
            await("Ustawienia", true)
            await("← Wróć", true)
            await("• 01 · Voice 0")
        }
    }

    fun testUpdateNoticeOpensOnlyAvailableChannel() {
        val nightly = AppUpdate(AppUpdateChannel.NIGHTLY, AppUpdateStatus.AVAILABLE, "0.14.0")
        viewport.value = Viewport(440, 1f)
        snapshot.value = snapshot.value.copy(appUpdate = nightly)
        fun openChannel(label: String) {
            val width = requireNotNull(viewport.value).width
            val minSize = 48f * instrumentation.targetContext.resources.displayMetrics.widthPixels / width - 1
            var bounds = androidx.compose.ui.geometry.Rect.Zero
            repeat(80) {
                var clicked = false
                instrumentation.runOnMainSync {
                    val button = roots.filter { it.view.isAttachedToWindow }
                        .flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                        .singleOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true }
                        ?: return@runOnMainSync
                    bounds = button.boundsInRoot
                    if (bounds.width >= minSize && bounds.height >= minSize) {
                        clicked = button.config[SemanticsActions.OnClick].action!!.invoke()
                    }
                }
                if (clicked) return
                Thread.sleep(60)
            }
            fail("$label at $width dp has bounds $bounds, expected at least $minSize px")
        }
        scenario {
            for (theme in listOf("LIGHT", "DARK")) {
                snapshot.value = snapshot.value.copy(appearance = theme)
                await("Nowa wersja aplikacji")
                await("0.14.0 · GitHub nightly")
                preview(theme)
            }
            assertTrue(actions.isEmpty())
            openChannel("Otwórz nightly na GitHubie")
            assertEquals(listOf(AppAction(AppActionKind.APP_UPDATE_OPEN)), actions)
            viewport.value = Viewport(320, 2f)
            snapshot.value = snapshot.value.copy(appUpdate = nightly.copy(channel = AppUpdateChannel.FDROID))
            await("0.14.0 · F-Droid")
            openChannel("Otwórz w F-Droid")
            assertEquals(List(2) { AppAction(AppActionKind.APP_UPDATE_OPEN) }, actions)
            snapshot.value = snapshot.value.copy(offline = true)
            repeat(80) {
                var hidden = false
                instrumentation.runOnMainSync {
                    hidden = roots.filter { it.view.isAttachedToWindow }
                        .flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                        .none { it.config.getOrNull(SemanticsProperties.Text)?.any { text ->
                            text.text == "Nowa wersja aplikacji"
                        } == true }
                }
                if (hidden) return@scenario
                Thread.sleep(60)
            }
            fail("Update banner still visible offline")
        }
    }

    fun testLandscapeWithNoticesKeepsListReachable() {
        viewport.value = Viewport(840, 2f, true)
        snapshot.value = snapshot.value.copy(status = AppText.Plain("Zażółć gęślą jaźń 固件库 FM‑1 ".repeat(6)),
            undoAvailable = true, appUpdate = AppUpdate(AppUpdateChannel.NIGHTLY, AppUpdateStatus.AVAILABLE, "2.0"))
        scenario {
            await("Pakiety firmware")
            await("Filtry", true)
            await("Wyczyść filtry")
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

    fun testOversizedWriterBlocksAddingToQueue() {
        inspection = SmartFlash(MidiWriter.FELUCCA, 0x94000)
        scenario {
            review()
            val config = android.content.res.Configuration(instrumentation.targetContext.resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag("pl"))
            await(instrumentation.targetContext.createConfigurationContext(config).getString(R.string.smart_truncated))
            instrumentation.runOnMainSync {
                val button = roots.filter { it.view.isAttachedToWindow }
                    .flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                    .single { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "Dodaj do planu" } == true }
                assertTrue(button.config.contains(SemanticsProperties.Disabled))
            }
            assertTrue(actions.isEmpty())
        }
    }

    fun testReviewDoesNotWrite() = scenario {
        review()
        await("Smart Flash")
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

    fun testUnknownChipRequiresExplicitAcknowledgement() = checkUnknownChip("pl")

    fun testJapaneseUnknownChipAtLargeFont() {
        viewport.value = Viewport(320, 1.5f)
        checkUnknownChip("ja")
    }

    private fun checkUnknownChip(language: String) {
        val config = android.content.res.Configuration(instrumentation.targetContext.resources.configuration)
        config.setLocale(java.util.Locale.forLanguageTag(language))
        val context = instrumentation.targetContext.createConfigurationContext(config)
        val unknown = entry.copy(chip = "unknown")
        snapshot.value = snapshot.value.copy(language = language, ready = unknown, downloads = listOf(LocalPackage(unknown, 1, 1000)))
        scenario {
            await(context.getString(R.string.fleet_devices), true)
            await(context.getString(R.string.force_unknown), true, itemKey = device.id)
            await(context.getString(R.string.force_unknown_ack))
            var disabled = false
            instrumentation.runOnMainSync {
                val nodes = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                disabled = nodes.any { it.config.contains(SemanticsProperties.Disabled) &&
                    it.config.getOrNull(SemanticsProperties.Text)?.any { text ->
                        text.text == context.getString(R.string.force_unknown)
                    } == true }
                nodes.single { it.config.contains(SemanticsProperties.ToggleableState) &&
                    it.config.contains(SemanticsProperties.ContentDescription) }
                    .config[SemanticsActions.OnClick].action!!.invoke()
            }
            assertTrue(disabled)
            assertTrue(actions.isEmpty())
            await(context.getString(R.string.force_unknown), true)
            await(context.getString(R.string.fleet_add), true, double = true)
            assertEquals(listOf(AppAction(AppActionKind.QUEUE_ADD, device.id, unknown.key,
                forceUnknown = true, confirmedHash = unknown.sha256)), actions)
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
            await("Wybierz port USB MIDI…")
            var dialogOpen = true
            instrumentation.runOnMainSync {
                dialogOpen = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(true) }
                    .any { it.config.contains(SemanticsProperties.IsDialog) }
            }
            assertFalse(dialogOpen)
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
