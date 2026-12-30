package pl.ekim.fm1_flasher

import android.content.Intent
import android.test.InstrumentationTestCase
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.flow.MutableStateFlow

@Suppress("DEPRECATION")
class SettingsUiTest : InstrumentationTestCase() {
    // Report failed UI assertions on the test thread instead of crashing the app process.
    private fun onMain(action: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync { try { action() } catch (error: Throwable) { failure = error } }
        failure?.let { throw it }
    }

    fun testJapaneseAppLocaleAcrossLaunches() {
        val context = instrumentation.targetContext
        val locales = context.getSystemService(android.app.LocaleManager::class.java)
        val original = locales.applicationLocales
        fun launch() = instrumentation.startActivitySync(Intent(context, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun checkLaunch(expected: String, chooseJapanese: Boolean = false) {
            val activity = launch()
            try {
                assertEquals(expected, activity.state.value.language)
                if (expected == "ja") {
                    assertEquals("設定", activity.getString(R.string.settings))
                    assertEquals("about/app.ja.md", activity.getString(R.string.about_document))
                    val extras = context.flashNotification(msg("flash_progress", 42)).extras
                    assertEquals("FM‑1 · 選択した機器を更新中", extras.getCharSequence(android.app.Notification.EXTRA_TITLE))
                    assertEquals("ステップ 2/2 · パッケージの 42% を送信済み。ケーブルを抜かないでください。",
                        extras.getCharSequence(android.app.Notification.EXTRA_TEXT))
                }
            } finally {
                onMain {
                    if (chooseJapanese) activity.perform(AppAction(AppActionKind.LANGUAGE, "ja"))
                    activity.finish()
                }
                instrumentation.waitForIdleSync()
            }
        }
        try {
            locales.applicationLocales = android.os.LocaleList.forLanguageTags("en")
            checkLaunch("en", chooseJapanese = true)
            assertEquals("ja", locales.applicationLocales[0].language)
            checkLaunch("ja")
            locales.applicationLocales = android.os.LocaleList.forLanguageTags("pl")
            checkLaunch("pl")
            locales.applicationLocales = android.os.LocaleList.forLanguageTags("ja-JP")
            checkLaunch("ja")
        } finally {
            locales.applicationLocales = original
        }
    }

    fun testAppearanceSurvivesRecreationAndSystemChange() {
        val context = instrumentation.targetContext
        var activity = instrumentation.startActivitySync(Intent(context, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        val original = activity.state.value.appearance
        try {
            for (mode in listOf("DARK", "LIGHT", "SYSTEM")) {
                onMain { activity.perform(AppAction(AppActionKind.APPEARANCE, mode)) }
                instrumentation.waitForIdleSync()
                val monitor = instrumentation.addMonitor(ComposeActivity::class.java.name, null, false)
                onMain { activity.recreate() }
                activity = instrumentation.waitForMonitorWithTimeout(monitor, 10000) as ComposeActivity
                instrumentation.removeMonitor(monitor)
                instrumentation.waitForIdleSync()
                assertEquals(mode, activity.state.value.appearance)
                val systemDark = activity.resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
                val lightBars = activity.window.insetsController!!.systemBarsAppearance and
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS != 0
                assertEquals(mode == "LIGHT" || (mode == "SYSTEM" && !systemDark), lightBars)
            }
        } finally {
            onMain {
                activity.perform(AppAction(AppActionKind.APPEARANCE, original))
                activity.finish()
            }
        }
    }

    fun testFullScreenSettingsSourceEditorAndBackInAllLanguages() {
        val actions = mutableListOf<AppAction>()
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = false, fleetAvailable = true,
                appBuild = AppBuildInfo("0.99.0-nightly.9", "nightly", "2026-11-18"),
                catalog = Catalog(emptyList(), "", 0, false, sources = listOf(CatalogSource.hub))))
            override fun perform(action: AppAction) { actions += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = if (name.startsWith("about/")) "# App\nIntro\n\n## Licenses\n[MIT](../LICENSE.md)" else "MIT license body"
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        val roots = mutableListOf<ViewRootForTest>()
        val previous = ViewRootForTest.onViewCreatedCallback
        onMain { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun nodes() = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        fun click(label: String) {
            repeat(15) {
                instrumentation.waitForIdleSync(); Thread.sleep(60)
                var clicked = false
                onMain {
                    val n = nodes().lastOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true && it.config.getOrNull(SemanticsActions.OnClick) != null }
                    if (n != null) { clicked = n.config[SemanticsActions.OnClick].action!!.invoke() }
                    else nodes().firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 450f)
                }
                if (clicked) return
            }
            error("Missing $label")
        }
        fun awaitText(label: String) {
            repeat(80) {
                var ready = false
                onMain { ready = nodes().any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                } }
                if (ready) return
                Thread.sleep(50)
            }
            var page = emptyList<String>()
            onMain { page = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }.take(12) }
            fail("Missing $label on $page")
        }
        fun assertPage() {
            instrumentation.waitForIdleSync(); Thread.sleep(120)
            onMain { assertFalse(nodes().any { it.config.contains(SemanticsProperties.IsDialog) }) }
        }
        fun back() { onMain { activity.onBackPressedDispatcher.onBackPressed() }; instrumentation.waitForIdleSync(); Thread.sleep(100) }
        try {
            onMain { activity.setContent { FlasherApp(backend) } }
            assertPage()
            onMain {
                val logo = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Ekim") == true }
                assertTrue(logo.config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(AppAction(AppActionKind.OPEN_LINK, "https://ekim-pl.github.io/"), actions.last())
                val tabs = nodes().filter { it.config.contains(SemanticsProperties.Selected) }
                val first = tabs.first { it.config.getOrNull(SemanticsProperties.Text)?.any { text ->
                    text.text in setOf("Library", "Devices", "Tasks")
                } == true }
                assertEquals(true, first.config.getOrNull(SemanticsProperties.Selected))
                assertTrue(first.config[SemanticsProperties.Text].any { it.text == "Library" })
            }
            for (language in listOf("en", "pl", "zh", "ja")) {
                onMain { backend.state.value = backend.state.value.copy(language = language) }
                val config = android.content.res.Configuration(instrumentation.targetContext.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag(if (language == "zh") "zh-Hans" else language)) }
                val context = instrumentation.targetContext.createConfigurationContext(config)
                fun t(key: String) = context.getString(context.resources.getIdentifier(key, "string", context.packageName))
                click(t("settings")); assertPage()
                if (language == "ja") {
                    click(t("privacy_title"))
                    assertPage()
                    onMain { assertTrue(nodes().any { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == t("privacy_body") } == true
                    }) }
                    back()
                }
                click(t("history_retention"))
                click(t("history_unlimited")); assertEquals(AppAction(AppActionKind.HISTORY_RETENTION, "unlimited"), actions.last())
                click(t("history_retention"))
                click(t("retention_one_day")); assertEquals(AppAction(AppActionKind.HISTORY_RETENTION, "1"), actions.last())
                click(t("history_retention"))
                click(t("retention_one_hour")); assertEquals(AppAction(AppActionKind.HISTORY_RETENTION, "1h"), actions.last())
                val beforeClear = actions.size
                click(t("history_clear"))
                assertEquals(beforeClear, actions.size)
                click(t("cancel")); assertEquals(beforeClear, actions.size)
                click(t("history_clear"))
                onMain { backend.state.value = backend.state.value.copy(busy = true) }
                var clearDisabled = false
                for (attempt in 0 until 50) {
                    Thread.sleep(60)
                    onMain {
                        val clear = nodes().lastOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == t("history_clear") } == true && it.config.getOrNull(SemanticsActions.OnClick) != null }
                        clearDisabled = clear?.config?.contains(SemanticsProperties.Disabled) == true
                    }
                    if (clearDisabled) break
                }
                assertTrue("History confirmation must become disabled while busy", clearDisabled)
                onMain { backend.state.value = backend.state.value.copy(busy = false) }
                click(t("history_clear")); assertEquals(AppAction(AppActionKind.HISTORY_CLEAR), actions.last())
                // Return to the top of the settings scroll before testing earlier controls.
                onMain { nodes().firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, -10000f) }
                onMain {
                    assertFalse(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { text ->
                        text.text == t("theme_dark")
                    } == true })
                }
                click(t("language_title"))
                if (language == "en") {
                    click("日本語")
                    assertEquals(AppAction(AppActionKind.LANGUAGE, "ja"), actions.last())
                    click(t("language_title"))
                }
                click("Polski")
                assertEquals(AppAction(AppActionKind.LANGUAGE, "pl"), actions.last())
                click(t("appearance_title"))
                click(t("theme_dark")); assertEquals(AppAction(AppActionKind.APPEARANCE, "DARK"), actions.last()); assertPage()
                click(t("catalog_sources")); assertPage()
                click(t("source_add")); awaitText(t("source_review")); assertPage()
                onMain {
                    val field = nodes().first { it.config.getOrNull(SemanticsActions.SetText) != null }
                    assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("Draft source")))
                }
                click(t("source_save"))
                assertEquals("Draft source", actions.last().source?.name)
                onMain {
                    backend.state.value = backend.state.value.copy(appearance = "DARK",
                        sourceError = AppText.Plain("Invalid test URL"))
                }
                assertPage()
                onMain {
                    assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "Draft source" })
                    assertTrue(nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "Invalid test URL" } == true })
                    backend.state.value = backend.state.value.copy(appearance = "LIGHT", sourceError = null)
                }
                click(t("provider_package_policies")); awaitText(t("provider_package_policies_help")); assertPage()
                back(); awaitText(t("source_review")); assertPage()
                back(); awaitText(t("source_priority_help")); assertPage()
                back(); awaitText(t("settings_interface")); assertPage()
                back(); awaitText(t("fleet_devices"))
                click(t("settings")); click(t("tab_about"))
                awaitText(context.getString(R.string.about_version, "0.99.0-nightly.9"))
                assertPage()
                onMain {
                    val visibleText = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                    assertTrue(context.getString(R.string.about_version, "0.99.0-nightly.9") in visibleText)
                    assertTrue(context.getString(R.string.about_build_kind, t("about_build_nightly")) in visibleText)
                    assertTrue(context.getString(R.string.about_build_date, "2026-11-18") in visibleText)
                    assertFalse(t("app_name") in visibleText)
                }
                var openedLicense = false
                for (attempt in 0 until 50) {
                    Thread.sleep(60)
                    onMain {
                        val all = roots.filter { it.view.isAttachedToWindow }
                            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
                        openedLicense = all.any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "MIT license body" } == true }
                        if (!openedLicense) {
                            val link = all.firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "MIT" } == true }
                            fun activate(node: androidx.compose.ui.semantics.SemanticsNode): Boolean =
                                node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true || node.children.any(::activate)
                            if (link == null || !activate(link)) {
                                nodes().firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
                                    ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 450f)
                            }
                        }
                    }
                    if (openedLicense) break
                }
                assertTrue("About license link must open the license document", openedLicense)
                assertPage()
                onMain {
                    val texts = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                    assertTrue(texts.contains(t("license_title")))
                    assertTrue(texts.contains("MIT license body"))
                    assertFalse(texts.contains("LICENSE.md"))
                }
                back(); awaitText(t("tab_about")); assertPage()
                click("← ${t("back")}"); awaitText(t("settings_interface"))
                back()
                click(t("fleet_devices"))
            }
        } finally {
            onMain { activity.finish(); ViewRootForTest.onViewCreatedCallback = previous }
        }
    }
    fun testSourceDraftAndFullScreenRouteSurviveActivityRecreation() {
        val context = instrumentation.targetContext
        val database = CatalogDatabase.get(context)
        val offline = database.setting("offline")
        database.setting("offline", "true")
        val roots = mutableListOf<ViewRootForTest>()
        val previous = ViewRootForTest.onViewCreatedCallback
        onMain { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        var activity = instrumentation.startActivitySync(Intent(context, ComposeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun nodes() = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        fun text(key: String) = activity.getString(activity.resources.getIdentifier(key, "string", context.packageName))
        fun click(label: String) {
            repeat(60) {
                instrumentation.waitForIdleSync(); Thread.sleep(60)
                var clicked = false
                onMain {
                    val n = nodes().lastOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label } == true && it.config.getOrNull(SemanticsActions.OnClick) != null && !it.config.contains(SemanticsProperties.Disabled) }
                    if (n != null) { clicked = n.config[SemanticsActions.OnClick].action!!.invoke() }
                    else nodes().firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 400f)
                }
                if (clicked) return
            }
            error("Missing $label")
        }
        try {
            click(text("fleet_library")); click(text("settings")); click(text("catalog_sources")); click(text("source_add"))
            instrumentation.waitForIdleSync(); Thread.sleep(150)
            var wrote = false
            onMain { nodes().firstOrNull { it.config.getOrNull(SemanticsActions.SetText) != null }?.let { wrote = it.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("Restored draft")) } }
            assertTrue(wrote)
            val monitor = instrumentation.addMonitor(ComposeActivity::class.java.name, null, false)
            onMain { activity.recreate() }
            activity = instrumentation.waitForMonitorWithTimeout(monitor, 10_000) as ComposeActivity
            instrumentation.removeMonitor(monitor)
            var restored = false
            for (attempt in 0 until 30) {
                instrumentation.waitForIdleSync(); Thread.sleep(80)
                onMain { restored = nodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "Restored draft" } }
                if (restored) break
            }
            assertTrue("Source draft was lost during recreation", restored)
            var dialog = false
            onMain { dialog = nodes().any { it.config.contains(SemanticsProperties.IsDialog) } }
            assertFalse(dialog)
            repeat(3) { onMain { activity.onBackPressedDispatcher.onBackPressed() }; instrumentation.waitForIdleSync(); Thread.sleep(120) }
            var librarySelected = false
            onMain { librarySelected = nodes().any { it.config.getOrNull(SemanticsProperties.Selected) == true && it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == text("fleet_library") } == true } }
            assertTrue("Back must return to the original Library tab", librarySelected)
        } finally {
            onMain { activity.finish(); ViewRootForTest.onViewCreatedCallback = previous }
            database.setting("offline", offline)
        }
    }

}
