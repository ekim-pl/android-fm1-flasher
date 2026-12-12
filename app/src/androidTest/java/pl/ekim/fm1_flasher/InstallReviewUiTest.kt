package pl.ekim.fm1_flasher

import android.content.Intent
import android.test.InstrumentationTestCase
import android.test.InstrumentationTestRunner
import androidx.activity.compose.setContent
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

    private fun scenario(block: () -> Unit) {
        val backend = object : AppBackend {
            override val state = snapshot
            override fun perform(action: AppAction) { actions += action }
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry) = null
        }
        val previous = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        try {
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            block()
        } finally {
            instrumentation.runOnMainSync {
                activity.finish()
                ViewRootForTest.onViewCreatedCallback = previous
            }
        }
    }

    private fun await(label: String, click: Boolean = false) {
        repeat(60) {
            instrumentation.waitForIdleSync()
            var found = false
            instrumentation.runOnMainSync {
                val nodes = roots.filter { it.view.isAttachedToWindow }
                    .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                val matching = nodes.filter { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                }
                found = if (click) matching.any { it.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true }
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
    }

    private fun preview(theme: String) {
        if ((instrumentation as InstrumentationTestRunner).arguments?.getString("ekimPreview") == theme) {
            instrumentation.waitForIdleSync()
            android.util.Log.i("EkimPreview", "Ready $theme")
            Thread.sleep(20000)
        }
    }
}
