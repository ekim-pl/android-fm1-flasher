package pl.ekim.fm1_flasher

import android.content.Intent
import android.test.InstrumentationTestCase
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow

@Suppress("DEPRECATION")
class BankTransferUiTest : InstrumentationTestCase() {
    private val endpoint = Endpoint(1, "simulated", 1)
    private val original = Dx7Bank.fromPacked(ByteArray(4096))
    private val requested = BankSlot.entries.associateWith { slot ->
        Dx7Bank.fromPacked(ByteArray(4096).apply { this[0] = (slot.ordinal + 1).toByte() })
    }

    private inner class Fixture(val mode: String) {
        val dir = java.nio.file.Files.createTempDirectory(instrumentation.targetContext.cacheDir.toPath(), "dx").toFile()
        var space = true
        val db = BankLibrary(dir) { if (space) Long.MAX_VALUE else 0 }
        val slots = requested.mapValues { (slot, bank) -> db.importSyx((if (mode == "zero") original else bank).syx(5), slot.name).id }
        val sent = mutableListOf<ByteArray>()
        val pending = ArrayDeque<ByteArray>()
        var live = true
        lateinit var flow: BankMidiFlow
        var latest = BankProgress()
        fun run(preview: ((BankProgress) -> Unit)? = null) {
            flow = BankMidiFlow(db, endpoint, {
                object : MidiConnection {
                    override val endpoint = this@BankTransferUiTest.endpoint
                    override fun send(bytes: ByteArray) {
                        if (bytes.contentEquals(Protocol.identityQuery))
                            pending.add(Protocol.frame(0x11, "FM-1_016".toByteArray().copyOf(27)))
                        else {
                            sent += bytes
                            if (mode == "echo") pending.add(bytes)
                            if (sent.size == 2 && mode == "disconnect") live = false
                        }
                    }
                    override fun receive(timeoutMs: Long) = pending.removeFirstOrNull()
                    override fun close() {}
                }
            }, { live }) { p ->
                latest = p
                if (p.stage == BankStage.LISTEN) {
                    val control = p.results.lastOrNull()?.evidence == BankEvidence.DECLARED
                    pending.add(if (control && mode != "mismatch") requested.getValue(p.slot!!).syx(8) else original.syx())
                }
                if (p.token.isNotEmpty()) when (p.stage) {
                    BankStage.ARM -> flow.reply(BankAction(BankOp.ARM, p.token))
                    BankStage.PREVIEW -> {
                        if (mode == "process") flow.cancel()
                        else if (preview != null) preview(p)
                        else repeat(2) { flow.reply(BankAction(BankOp.CONFIRM, p.token)) }
                    }
                    BankStage.DECLARE -> flow.reply(BankAction(BankOp.DECLARE, p.token, if (mode == "wrong") "D" else p.slot!!.name))
                    BankStage.MANUAL -> flow.reply(BankAction(BankOp.MANUAL, p.token, p.slot!!.name))
                    else -> Unit
                }
            }
            if (mode == "space") space = false
            val result = runCatching { flow.run(BankAction(BankOp.PLAN, slots = slots)) }
            if (mode in listOf("all", "zero")) result.getOrThrow() else assertTrue(result.isFailure)
        }
    }

    fun testSimulatedSeriesAndPortableCopy() {
        for ((mode, count) in mapOf("all" to 4, "zero" to 0, "wrong" to 1, "mismatch" to 1, "process" to 0,
            "space" to 0, "echo" to 1, "disconnect" to 2)) {
            val f = Fixture(mode)
            try {
                f.run()
                assertEquals(mode, count, f.sent.size)
                f.sent.forEachIndexed { index, bytes -> assertTrue(requested.getValue(BankSlot.entries[index]).syx().contentEquals(bytes)) }
                if (mode == "all") {
                    assertEquals(4, f.latest.results.count { it.evidence == BankEvidence.MATCH })
                    val zip = ByteArrayOutputStream().also { BankArchive(f.db).exportSet(f.db.sets().single(), it) }.toByteArray()
                    val fresh = BankLibrary(File(f.dir, "new"))
                    assertTrue(runCatching { BankArchive(fresh).importSet(zip.copyOf(zip.size-2).inputStream()) }.isFailure)
                    assertTrue(fresh.list().isEmpty())
                    assertEquals(4, BankArchive(fresh).importSet(zip.inputStream()).slots.size)
                }
                if (mode == "process") assertEquals(1, BankLibrary(f.dir).sets().size)
                if (mode == "mismatch") assertEquals(BankEvidence.MISMATCH, f.latest.results.last().evidence)
                if (mode == "disconnect") assertEquals(BankEvidence.UNVERIFIED, f.latest.results.last().evidence)
            } finally { f.dir.deleteRecursively() }
        }
    }

    fun testComposeApprovalOnSimulatedPort() {
        val f = Fixture("disconnect")
        val ready = CountDownLatch(1)
        val backend = object : AppBackend {
            override val state = MutableStateFlow(AppSnapshot(initialized = true, busy = true, fleetAvailable = true,
                banks = f.db.view(emptyList()), ports = listOf(AppPort("test", "test")), experimental = true))
            override fun bank(action: BankAction) = f.flow.reply(action)
            override fun perform(action: AppAction) = Unit
            override fun saveBrowse(filters: BrowseFilters) = Unit
            override fun document(name: String) = ""
            override suspend fun artwork(entry: CatalogEntry): androidx.compose.ui.graphics.ImageBitmap? = null
        }
        val roots = mutableListOf<ViewRootForTest>()
        val old = ViewRootForTest.onViewCreatedCallback
        instrumentation.runOnMainSync { ViewRootForTest.onViewCreatedCallback = { roots += it } }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, ComposeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComposeActivity
        val worker = kotlin.concurrent.thread {
            f.run { p ->
                backend.state.value = backend.state.value.copy(bankProgress = p)
                ready.countDown()
            }
        }
        fun tap(label: String) {
            repeat(60) {
                Thread.sleep(80)
                var found = false
                instrumentation.runOnMainSync {
                    val nodes = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                    val node = nodes.lastOrNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true }
                    if (node != null) {
                        val click = node.config[SemanticsActions.OnClick].action!!
                        found = click()
                        if (label.contains("Approve")) click()
                    } else nodes.firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
                        ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 450f)
                }
                if (found) return
            }
            fail("Missing $label")
        }
        try {
            assertTrue(ready.await(10, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { activity.setContent { FlasherApp(backend) } }
            tap("DX7 banks")
            tap("Approve this plan once")
            worker.join(5000)
            assertFalse(worker.isAlive)
            assertEquals(2, f.sent.size)
            assertEquals(BankStage.STOPPED, f.latest.stage)
        } finally {
            f.flow.cancel()
            worker.join(2000)
            instrumentation.runOnMainSync { activity.finish(); ViewRootForTest.onViewCreatedCallback = old }
            f.dir.deleteRecursively()
        }
    }
}
