package pl.ekim.fm1_flasher

import android.content.Intent
import android.test.InstrumentationTestCase
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.flow.MutableStateFlow

@Suppress("DEPRECATION")
class FleetUiTest : InstrumentationTestCase() {
    fun testEkimLogoOpensProfile() {
        val actions = mutableListOf<AppAction>()
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false))
            override fun perform(action: AppAction) { actions += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        withFleetScreen(backend) { _, click ->
            click("Ekim")
            assertEquals(listOf(AppAction(AppActionKind.OPEN_LINK, "https://ekim-pl.github.io/")),
                actions.filter { it.kind == AppActionKind.OPEN_LINK })
        }
    }

    fun testTeachieBeachieSearchOpensBrowserInstaller() {
        val actions = mutableListOf<AppAction>()
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false,
                browse = BrowseFilters(query = "Teachie Beachie", model = InstrumentModel.FM1)))
            override fun perform(action: AppAction) { actions += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        withFleetScreen(backend) { _, click ->
            val start = actions.size
            click("Open installer in browser")
            assertEquals(listOf(AppAction(AppActionKind.OPEN_LINK, "https://davydegravy.github.io/teachie-beachie-fm1/")),
                actions.drop(start))
        }
    }

    fun testDeviceColorSelectionOnlineOfflineAndBusy() {
        val device = FleetDevice("color-device", "Color instrument", color = 0,
            endpoint = Endpoint(1, "test/1", 1), identity = FirmwareIdentity("SMK-37 Elite", "016"))
        val actions = mutableListOf<AppAction>()
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false,
                fleetAvailable = true, fleet = listOf(device), language = "en"))
            override fun perform(action: AppAction) {
                actions += action
                if (action.kind == AppActionKind.DEVICE_COLOR) state.value = state.value.copy(
                    fleet = state.value.fleet.map { it.copy(color = action.value.toInt()) })
            }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        withFleetScreen(backend) { roots, click ->
            fun assertModelBadge() {
                repeat(160) {
                    var visible = false
                    instrumentation.runOnMainSync {
                        visible = roots.filter { it.view.isAttachedToWindow }
                            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
                            .any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "SMK-37 Elite" } == true }
                    }
                    if (visible) return
                    Thread.sleep(50)
                }
                fail("Missing SMK-37 Elite model badge")
            }
            click("Devices")
            assertModelBadge()
            click("Details")
            click("Instrument color: Teal")
            click("Pink")
            assertEquals(AppAction(AppActionKind.DEVICE_COLOR, device.id, "3"), actions.last())
            val menuClosed = (1..40).any {
                var closed = false
                instrumentation.runOnMainSync {
                    closed = button(roots, "Instrument color: Pink") != null && button(roots, "Green") == null
                }
                if (!closed) Thread.sleep(50)
                closed
            }
            assertTrue("Color menu should close after selecting Pink", menuClosed)
            click("Details")
            instrumentation.runOnMainSync {
                backend.state.value = backend.state.value.copy(fleet = listOf(device.copy(endpoint = null, color = 3)))
            }
            instrumentation.waitForIdleSync(); Thread.sleep(100)
            click("Details")
            assertModelBadge()
            click("Instrument color: Pink")
            click("Green")
            assertEquals("4", actions.last().value)
            instrumentation.runOnMainSync { backend.state.value = backend.state.value.copy(busy = true) }
            // The indeterminate progress animation keeps posting frames while busy.
            assertTrue((1..50).any {
                var disabled = false
                instrumentation.runOnMainSync {
                    disabled = button(roots, "Instrument color: Green")?.config?.contains(SemanticsProperties.Disabled) == true
                }
                if (!disabled) Thread.sleep(60)
                disabled
            })
        }
    }

    private fun button(roots: List<ViewRootForTest>, label: String) = roots.filter { it.view.isAttachedToWindow }
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
            .lastOrNull { (it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true ||
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true) &&
                it.config.getOrNull(SemanticsActions.OnClick) != null }

    private fun withFleetScreen(backend: AppBackend, test: (List<ViewRootForTest>, (String) -> Unit) -> Unit) {
        val roots = mutableListOf<ViewRootForTest>()
        val previous = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun click(label: String) {
            repeat(60) {
                instrumentation.waitForIdleSync(); Thread.sleep(80)
                var clicked = false
                instrumentation.runOnMainSync {
                    val node = button(roots, label)?.takeUnless { label == "Downloads" && it.config.contains(SemanticsProperties.Selected) }
                    if (node != null) {
                        assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke()); clicked = true
                    } else {
                        roots.filter { it.view.isAttachedToWindow }
                            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                            .firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
                            ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 400f)
                    }
                }
                if (clicked) return
            }
            error("Missing $label")
        }
        try {
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            test(roots, ::click)
        } finally {
            instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = previous }
        }
    }

    fun testSameIdInTwoSourcesSelectsTheRequestedLocalOffer() {
        val first = localEntry()
        val second = first.copy(sourceId = "awesome-fm1", name = "Second offer")
        val device = FleetDevice("test", "Instrument", endpoint = Endpoint(1, "test/1", 1),
            identity = FirmwareIdentity("FM-1", "015"), chip = FlashChip.OLD)
        val actions = mutableListOf<AppAction>()
        val backend = object : AppBackend {
            override suspend fun inspectMidi(entry: CatalogEntry) = checkNotNull(FirmwarePackage.inspect(testPackage()).smartFlash)
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false,
                fleetAvailable = true, fleet = listOf(device), ready = first,
                downloads = listOf(LocalPackage(first, 1, 1000), LocalPackage(second, 1, 1000))))
            override fun perform(action: AppAction) { actions += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        withFleetScreen(backend) { _, click ->
            click("Devices")
            click("Demo · 1")
            click("Second offer · 1")
            click("Before installation")
            click("Add to plan")
            assertEquals(AppAction(AppActionKind.QUEUE_ADD, device.id, second.key), actions.last())
        }
    }

    fun testPortableFavoritesTabReportsItsScreen() {
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false))
            val screens = mutableListOf<AnalyticsScreen>()
            override fun screen(screen: AnalyticsScreen) { screens += screen }
            override fun perform(action: AppAction) = Unit
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        withFleetScreen(backend) { _, click ->
            click("Flasher")
            click("More")
            click("Favorites")
            click("More")
            click("Downloads")
            click("More")
            click("About")
            backend.state.value = backend.state.value.copy(experimental = true)
            click("More")
            click("MIDI Logger")
            val expected = listOf(AnalyticsScreen.FAVORITES, AnalyticsScreen.DOWNLOADS,
                AnalyticsScreen.ABOUT, AnalyticsScreen.LOGGER)
            var seen = emptyList<AnalyticsScreen>()
            for (attempt in 1..50) {
                instrumentation.runOnMainSync { seen = backend.screens.toList() }
                if (seen.containsAll(expected)) break
                Thread.sleep(50)
            }
            assertTrue("Reported screens: $seen", seen.containsAll(expected))
        }
    }

    fun testOfflineImportFromEmptyLibraryThenAssignToInstrument() {
        val dir = java.io.File(instrumentation.targetContext.cacheDir, java.util.UUID.randomUUID().toString())
        dir.mkdirs()
        try {
            val store = FleetStore(java.io.File(dir, "fleet.json"))
            val endpoint = Endpoint(7, "test/fm1", 1)
            store.attach(listOf(endpoint))
            store.identify(endpoint, FirmwareIdentity("FM-1", "015"), null)
            val device = store.devices.single()
            val actions = mutableListOf<AppAction>()
            val raw = testPackage()
            val catalog = Catalog(listOf(localEntry(raw)), "", 0, false)
            val backend = object : AppBackend {
                override suspend fun inspectMidi(entry: CatalogEntry) = checkNotNull(FirmwarePackage.inspect(testPackage()).smartFlash)
                override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false, language = "en",
                    firmwareImportAvailable = true, offline = true, fleetAvailable = true, fleet = store.devices))
                override fun perform(action: AppAction) {
                    actions += action
                    when (action.kind) {
                        AppActionKind.IMPORT_FIRMWARE -> {
                            val saved = LocalLibrary(dir).importFirmware(raw, catalog)
                            state.value = state.value.copy(downloads = listOf(saved), ready = saved.entry)
                        }
                        AppActionKind.QUEUE_ADD -> {
                            val entry = state.value.downloads.single { it.entry.key == action.value }.entry
                            store.enqueue(action.id, entry)
                            state.value = state.value.copy(jobs = store.jobs)
                        }
                        else -> Unit
                    }
                }
                override fun saveBrowse(filters: BrowseFilters) = Unit
                override fun document(name: String) = ""
                override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
            }
            withFleetScreen(backend) { _, click ->
                click("Tools")
                click("Import FWSC file…")
                assertEquals(listOf(AppAction(AppActionKind.IMPORT_FIRMWARE)), actions)
                assertTrue(store.jobs.isEmpty())
                click("Devices")
                click("Before installation")
                click("Add to plan")
                click("Tasks")
                val job = store.jobs.single()
                assertEquals(device.id, job.deviceId)
                assertEquals(FirmwarePackage.sha256(raw), job.hash)
                assertEquals(JobOutcome.QUEUED, job.outcome)
            }
        } finally { dir.deleteRecursively() }
    }

    fun testOnePlanApprovalInAllLanguagesAndChangedAttachmentBlocksStart() {
        val entry = localEntry()
        val devices = (1..2).map { FleetDevice("device-$it", "Instrument $it", endpoint = Endpoint(it, "usb/$it", it.toLong()), identity = FirmwareIdentity("FM-1", "015"), chip = FlashChip.OLD) }
        val jobs = devices.map { FlashJob("job-${it.id}", it.id, it.alias, it.endpoint!!, entry.key, entry.sha256, entry.name, entry.version, it.identity!!, it.chip) }
        val actions = mutableListOf<AppAction>()
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false, fleetAvailable = true,
                fleet = devices, jobs = jobs, downloads = listOf(LocalPackage(entry, 0, 960))))
            override fun perform(action: AppAction) { actions += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        val roots = mutableListOf<ViewRootForTest>()
        val previous = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun nodes() = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        fun find(label: String) = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label } == true && it.config.getOrNull(SemanticsActions.OnClick) != null }
        fun click(label: String) {
            repeat(60) {
                instrumentation.waitForIdleSync(); Thread.sleep(80)
                var clicked = false
                instrumentation.runOnMainSync {
                    val node = find(label)
                    if (node != null && !node.config.contains(SemanticsProperties.Disabled)) { assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke()); clicked = true }
                    else if (it > 4) nodes().firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 500f)
                }
                if (clicked) return
            }
            error("Missing $label")
        }
        try {
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            click("Tasks")
            for (language in listOf("en", "pl", "zh", "ja")) {
                instrumentation.runOnMainSync { backend.state.value = backend.state.value.copy(language = language) }
                val label = mapOf("en" to "Install on 2 instruments", "pl" to "Zainstaluj na 2 instrumentach", "zh" to "在 2 台乐器上安装", "ja" to "2 台の楽器にインストール").getValue(language)
                click(label)
                assertEquals(AppAction(AppActionKind.QUEUE_START, FleetPolicy.token(jobs)), actions.last())
            }
            assertEquals(4, actions.count { it.kind == AppActionKind.QUEUE_START })
            // The iPhone backend requires a separate approval bound to the current plan.
            instrumentation.runOnMainSync { backend.state.value = backend.state.value.copy(isIos = true) }
            val install = "2 台の楽器にインストール"
            click(install)
            assertEquals(4, actions.size)
            var approved = false
            for (attempt in 1..60) {
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    val dialog = roots.filter { it.view.isAttachedToWindow }
                        .map { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                        .firstOrNull { window -> window.any { it.config.contains(SemanticsProperties.IsDialog) } }
                    val button = dialog?.firstOrNull { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == install } == true &&
                            node.config.contains(SemanticsActions.OnClick)
                    }
                    approved = button?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
                }
                if (approved) break
                Thread.sleep(80)
            }
            assertTrue("Missing iPhone queue approval", approved)
            val token = FleetPolicy.token(jobs)
            assertEquals(AppAction(AppActionKind.QUEUE_START, token, confirmedHash = token), actions.last())
            instrumentation.runOnMainSync { backend.state.value = backend.state.value.copy(isIos = false, fleet = listOf(devices[0].copy(endpoint = null), devices[1])) }
            repeat(60) {
                instrumentation.waitForIdleSync()
                var disabled = false
                instrumentation.runOnMainSync {
                    disabled = find("2 台の楽器にインストール")?.config?.contains(SemanticsProperties.Disabled) == true
                }
                if (disabled) return
                Thread.sleep(80)
            }
            fail("Queue start remained enabled after disconnect")
        } finally {
            instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = previous }
        }
    }
    fun testRomFileAndChipDetailsOnInstrumentScreen() {
        val actions = mutableListOf<AppAction>()
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false,
                fleetAvailable = true, experimental = true, usbRecovery = true))
            override fun perform(action: AppAction) { actions += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        val roots = mutableListOf<ViewRootForTest>()
        val previous = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun nodes() = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        fun click(label: String) {
            repeat(60) {
                instrumentation.waitForIdleSync(); Thread.sleep(80)
                var clicked = false
                instrumentation.runOnMainSync {
                    val node = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label } == true && it.config.getOrNull(SemanticsActions.OnClick) != null }
                    if (node != null) { assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke()); clicked = true }
                    else nodes().firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 350f)
                }
                if (clicked) return
            }
            error("Missing $label")
        }
        try {
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            for (language in listOf("en", "pl", "zh", "ja")) {
                instrumentation.runOnMainSync { backend.state.value = backend.state.value.copy(language = language) }
                val config = android.content.res.Configuration(instrumentation.targetContext.resources.configuration).apply {
                    setLocale(java.util.Locale.forLanguageTag(if (language == "zh") "zh-Hans" else language))
                }
                val context = instrumentation.targetContext.createConfigurationContext(config)
                fun t(key: String) = context.getString(context.resources.getIdentifier(key, "string", context.packageName))
                click(t("fleet_devices"))
                click(t("device_tools"))
                click(t("rom_install"))
                click(t("import_fwsc"))
                assertEquals(AppActionKind.ROM_FILE, actions.last().kind)
                assertEquals("FIRMWARE", actions.last().value)
                instrumentation.runOnMainSync {
                    val view = ToolsView("source-$language", "0".repeat(64), DeviceDiagnostics(0xB36014, 0x980F, FlashLayout.SIZE),
                        FlashLayout.analyze(ByteArray(FlashLayout.SIZE) { -1 }, 0x980F))
                    backend.state.value = backend.state.value.copy(tools = view)
                }
                click(t("tools_show_map"))
                assertTrue("Missing flash ID", (1..100).any {
                    var visible = false
                    instrumentation.runOnMainSync {
                        visible = nodes().any { node ->
                            node.config.getOrNull(SemanticsProperties.Text)?.any { text -> "0xB36014" in text.text } == true
                        }
                    }
                    if (!visible) Thread.sleep(50)
                    visible
                })
                instrumentation.runOnMainSync { backend.state.value = backend.state.value.copy(tools = null) }
                click("← ${t("back")}")
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = previous }
        }
    }

    fun testLogAndDownloadCleanupConfirmationsInAllLanguages() {
        val actions = mutableListOf<AppAction>()
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false,
                fleetAvailable = true, experimental = true, usbRecovery = true, downloads = listOf(LocalPackage(localEntry(), 0, 960))))
            override fun perform(action: AppAction) { actions += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        val roots = mutableListOf<ViewRootForTest>()
        val previous = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun click(label: String, dialog: Boolean = false) {
            repeat(60) {
                instrumentation.waitForIdleSync(); Thread.sleep(80)
                var clicked = false
                instrumentation.runOnMainSync {
                    val windows = roots.filter { it.view.isAttachedToWindow }
                        .map { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                    val modal = windows.lastOrNull { window -> window.any { it.config.contains(SemanticsProperties.IsDialog) } }
                    if (dialog != (modal != null)) return@runOnMainSync
                    val active = modal ?: windows.flatten()
                    val node = active.lastOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label } == true && it.config.getOrNull(SemanticsActions.OnClick) != null }
                    if (node != null) { assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke()); clicked = true }
                    else active.firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 350f)
                }
                if (clicked) return
            }
            error("Missing $label")
        }
        try {
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            for (language in listOf("en", "pl", "zh", "ja")) {
                instrumentation.runOnMainSync { backend.state.value = backend.state.value.copy(language = language) }
                val config = android.content.res.Configuration(instrumentation.targetContext.resources.configuration).apply {
                    setLocale(java.util.Locale.forLanguageTag(if (language == "zh") "zh-Hans" else language))
                }
                val context = instrumentation.targetContext.createConfigurationContext(config)
                fun t(key: String) = context.getString(context.resources.getIdentifier(key, "string", context.packageName))
                click(t("settings"))
                click(t("log_retention"))
                click(context.getString(context.resources.getIdentifier("retention_days", "string", context.packageName), 14))
                assertEquals(AppAction(AppActionKind.LOG_RETENTION, "14"), actions.last())
                click(t("log_retention"))
                click(t("retention_one_day"))
                assertEquals(AppAction(AppActionKind.LOG_RETENTION, "1"), actions.last())
                click(t("log_retention"))
                click(t("retention_one_hour"))
                assertEquals(AppAction(AppActionKind.LOG_RETENTION, "1h"), actions.last())
                click(t("operation_log_export"))
                assertEquals(AppActionKind.LOG_EXPORT, actions.last().kind)
                click(t("operation_log_clear"))
                val before = actions.size
                click(t("cancel"), dialog = true)
                assertEquals(before, actions.size)
                click(t("operation_log_clear"))
                click(t("operation_log_clear"), dialog = true)
                assertEquals(AppActionKind.LOG_CLEAR, actions.last().kind)
                click(t("downloads_clear"))
                assertEquals(AppActionKind.LOG_CLEAR, actions.last().kind)
                click(t("downloads_clear"), dialog = true)
                assertEquals(AppActionKind.CLEAR_DOWNLOADS, actions.last().kind)
                click("← ${t("back")}")
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = previous }
        }
    }

}
