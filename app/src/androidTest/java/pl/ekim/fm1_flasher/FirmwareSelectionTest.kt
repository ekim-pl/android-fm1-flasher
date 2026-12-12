package pl.ekim.fm1_flasher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import java.io.File
import android.test.InstrumentationTestCase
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
        val context = instrumentation.targetContext
        val database = CatalogDatabase.get(context)
        val library = LocalLibrary(File(context.filesDir, "library"), database)
        val prefs = database.settings()
        val first = localEntry().copy(id = "selection-test", sourceId = "first-test")
        val second = first.copy(sourceId = "second-test", chip = "unknown")
        library.save(first, testPackage())
        library.save(second, testPackage())
        database.saveSettings(prefs.copy(offline = true, selectedId = first.key))
        val activity = instrumentation.startActivitySync(Intent(context, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        fun idle() {
            repeat(200) {
                instrumentation.waitForIdleSync()
                if (activity.state.value.initialized && !activity.state.value.busy) return
                Thread.sleep(50)
            }
            fail("Library selection did not finish")
        }
        try {
            idle()
            assertEquals(first.key, activity.state.value.ready?.key)
            instrumentation.runOnMainSync { activity.perform(AppAction(AppActionKind.USE, second.key)) }
            idle()
            assertEquals(second.key, activity.state.value.ready?.key)
            assertEquals(second.key, database.settings().selectedId)
            assertFalse(FlashChip.OLD.allows(second))
            assertFalse(FlashChip.NEW.allows(second))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            library.remove(first.key)
            library.remove(second.key)
            database.saveSettings(prefs)
        }
    }
}
