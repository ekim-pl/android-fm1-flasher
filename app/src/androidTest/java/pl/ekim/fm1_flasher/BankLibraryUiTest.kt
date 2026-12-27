package pl.ekim.fm1_flasher

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.test.InstrumentationTestCase
import java.io.File
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*

@Suppress("DEPRECATION")
class BankLibraryUiTest : InstrumentationTestCase() {
    fun testDocumentSurvivesReopening() {
        val context = instrumentation.targetContext
        val db = CatalogDatabase.get(context)
        val old = db.settings()
        db.saveSettings(old.copy(offline = true))
        fun launch() = instrumentation.startActivitySync(Intent(context, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        val roots = mutableListOf<ViewRootForTest>()
        val oldCallback = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        var activity = launch()
        fun click(key: String) {
            val label = AppLanguage.wrap(activity).getString(if (key == "dx_banks") R.string.banks_tab else R.string.dx_copies)
            repeat(60) {
                var clicked = false
                instrumentation.runOnMainSync {
                    val nodes = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                    clicked = nodes.lastOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true }
                        ?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
                }
                if (clicked) return
                Thread.sleep(80)
            }
            fail("Missing $key")
        }
        fun idle() {
            repeat(200) {
                instrumentation.waitForIdleSync()
                if (activity.state.value.initialized && !activity.state.value.busy) return
                Thread.sleep(50)
            }
            fail("DX7 operation timed out")
        }
        val callback = ComposeActivity::class.java.getDeclaredMethod("onActivityResult",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java).apply { isAccessible = true }
        val file = File.createTempFile("dx7", ".syx", context.cacheDir)
        val bank = Dx7Bank.fromPacked(ByteArray(4096)).syx(5)
        fun result(code: Int = 71, uri: Uri = Uri.fromFile(file)) {
            instrumentation.runOnMainSync { callback.invoke(activity, code, Activity.RESULT_OK, Intent().setData(uri)) }
            idle()
        }
        try {
            idle()
            click("dx_banks")
            click("dx_copies")
            val n = activity.state.value.banks!!.local.size
            file.writeBytes(bank)
            result()
            assertEquals(n+1, activity.state.value.banks!!.local.size)
            val ref = activity.state.value.banks!!.local.first()
            file.delete()
            result()
            assertEquals(n+1, activity.state.value.banks!!.local.size)
            instrumentation.runOnMainSync { activity.finish() }
            activity = launch()
            idle()
            assertTrue(ref in activity.state.value.banks!!.local)
            assertTrue(bank.contentEquals(BankLibrary(File(context.filesDir, "banks")).load(ref).syx()))
            ComposeActivity::class.java.getDeclaredField("bankId").apply { isAccessible = true }.set(activity, ref.id)
            instrumentation.runOnMainSync { callback.invoke(activity, 74, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file))) }
            idle()
            assertTrue(file.readBytes().contentEquals(bank))
            result(uri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3Adenied.syx"))
            assertEquals(n+1, activity.state.value.banks!!.local.size)
            val count = activity.state.value.banks!!.sets.size
            file.writeBytes(ByteArray(16384))
            result(72)
            val set = activity.state.value.banks!!.sets.first()
            assertEquals(count + 1, activity.state.value.banks!!.sets.size)
            assertEquals(4, set.slots.values.distinctBy { it.id }.size)
            ComposeActivity::class.java.getDeclaredField("bankId").apply { isAccessible = true }.set(activity, set.id)
            result(75)
            val exported = file.readBytes()
            assertTrue(exported.take(2) == listOf<Byte>(80, 75))
            file.writeBytes(exported.dropLast(2).toByteArray())
            result(73)
            assertEquals(count + 1, activity.state.value.banks!!.sets.size)
            file.writeBytes(exported)
            result(73)
            assertEquals(count + 2, activity.state.value.banks!!.sets.size)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = oldCallback }
            db.saveSettings(old)
            file.delete()
        }
    }
}
