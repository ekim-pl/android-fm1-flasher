package pl.ekim.fm1_flasher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import java.io.File
import android.test.InstrumentationTestCase
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Spinner

@Suppress("DEPRECATION")
class FirmwareSelectionTest : InstrumentationTestCase() {
    fun testDocumentResultPreservesSelectedOfflineCopyOnCancelAndReadErrors() {
        val context = instrumentation.targetContext
        val database = CatalogDatabase.get(context)
        val prefs = database.settings()
        database.saveSettings(prefs.copy(offline = true))
        val activity = instrumentation.startActivitySync(Intent(context, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        val document = File.createTempFile("firmware", ".bin", context.cacheDir)
        val raw = testPackage("FM-1_9701")
        val key = CatalogSource.key(CatalogSource.LOCAL, FirmwarePackage.sha256(raw))
        fun idle() {
            repeat(200) {
                instrumentation.waitForIdleSync()
                if (activity.state.value.initialized && !activity.state.value.busy) return
                Thread.sleep(50)
            }
            fail("Firmware import did not finish")
        }
        val callback = ComposeActivity::class.java.getDeclaredMethod("onActivityResult",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java).apply { isAccessible = true }
        fun result(code: Int, file: File?) {
            instrumentation.runOnMainSync {
                callback.invoke(activity, 64, code, file?.let { Intent().setData(Uri.fromFile(it)) })
            }
            instrumentation.waitForIdleSync()
            idle()
        }
        try {
            idle()
            val jobs = activity.state.value.jobs
            document.writeBytes(raw)
            result(Activity.RESULT_OK, document)
            assertEquals(key, activity.state.value.ready?.key)
            val success = activity.state.value.status
            assertTrue(document.delete())
            result(Activity.RESULT_CANCELED, null)
            assertEquals(success, activity.state.value.status)
            result(Activity.RESULT_OK, document)
            assertEquals(msg("fwsc_read_failed"), activity.state.value.status)
            assertEquals(key, activity.state.value.ready?.key)
            document.writeBytes(ByteArray(FirmwarePackage.MAX_SIZE + 1))
            result(Activity.RESULT_OK, document)
            assertEquals(msg("package_invalid_size"), activity.state.value.status)
            assertEquals(key, database.settings().selectedId)
            assertEquals(jobs, activity.state.value.jobs)
            assertFalse(activity.state.value.flashing)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            document.delete()
            LocalLibrary(File(context.filesDir, "library"), database).remove(key)
            database.saveSettings(prefs)
        }
    }

    fun testSameIdInTwoSourcesSelectsTheRequestedLocalOffer() {
        instrumentation.runOnMainSync {
            val context = ContextThemeWrapper(instrumentation.targetContext, R.style.AppTheme_Light)
            val first = localEntry()
            val second = first.copy(sourceId = "awesome-fm1", chip = "unknown")
            val selected = mutableListOf<String>()
            val panel = FlasherPanel(context, {}, {}, {}, {}, {}, { selected += it }, {}, {})
            panel.render(UiState(busy = false, ready = first,
                downloads = listOf(LocalPackage(first, 1, 1000), LocalPackage(second, 1, 1000))))
            fun descendants(view: View): List<View> = listOf(view) + if (view is ViewGroup)
                (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
            val picker = descendants(panel).filterIsInstance<Spinner>().single {
                it.contentDescription == context.getString(R.string.select_downloaded_firmware)
            }
            assertEquals(1, picker.selectedItemPosition)
            picker.onItemSelectedListener!!.onItemSelected(picker, null, 2, 2)
            assertEquals(listOf(second.key), selected)
            assertFalse(FlashChip.OLD.allows(second))
            assertFalse(FlashChip.NEW.allows(second))
        }
    }
}
