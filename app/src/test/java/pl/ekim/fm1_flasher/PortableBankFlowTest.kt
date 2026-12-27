package pl.ekim.fm1_flasher

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class PortableBankFlowTest {
    private val raw = Dx7Bank.fromPacked(ByteArray(4096)).syx()
    private val storage = object : AppStorage {
        val files = ConcurrentHashMap<String, ByteArray>()
        override fun read(path: String, limit: Int) = files[path]?.also { check(it.size <= limit) }?.copyOf()
        override fun write(path: String, bytes: ByteArray) { files[path] = bytes.copyOf() }
        override fun remove(path: String) { files.remove(path) }
        override fun size(path: String) = files[path]?.size?.toLong()
        override fun list(path: String) = emptyList<String>()
    }
    private val host = object : AppHost, PortableFiles {
        override val systemLanguage = "en"
        var exported: ByteArray? = null
        override fun setAppearance(theme: String) = Unit
        override fun setFlashing(active: Boolean) = Unit
        override fun document(name: String) = File("src/main/assets", name).takeIf { it.isFile }?.readText().orEmpty()
        override fun openLink(url: String) = Unit
        override fun exportText(name: String, text: String) = Unit
        override fun pick(extensions: List<String>, limit: Int) = PickedFile("Demo.syx", raw)
        override fun exportFile(name: String, data: ByteArray) { exported = data }
    }
    private val midi = object : ProbeBackend, PassiveMidiBackend, BankInput {
        var opens = 0
        override val midiLog = MidiLog()
        override val monitorRunning = false
        override fun devices() = listOf(ProbePort(2, "FM-1", 1))
        override fun open(port: ProbePort): MidiConnection = error("Use the bank input profile")
        override fun openBank(port: ProbePort): MidiConnection {
            opens++
            return object : MidiConnection {
                override val endpoint = Endpoint(port.id, "midi", port.generation)
                override fun send(bytes: ByteArray) = assertArrayEquals(Protocol.identityQuery, bytes)
                private var replies = 0
                override fun receive(timeoutMs: Long) = when (++replies) {
                    1 -> identity("FM-1_016")
                    3 -> raw
                    else -> null
                }
                override fun close() = Unit
            }
        }
        override fun monitorPorts() = devices()
        override fun startMonitor(ids: List<Int>) = Unit
        override fun stopMonitor() = Unit
    }
    private val http = object : HttpClient {
        override fun get(url: String, limit: Int, artworkOnly: Boolean): ByteArray = error("Offline")
    }
    private val backend by lazy {
        FirmwareRepository(storage, http, ::epochMillis).saveSettings(LibrarySettings(offline = true))
        PortableAppBackend(midi, midi, storage, http, host)
    }
    private suspend fun idle() = withTimeout(5000) { backend.state.first { it.initialized && !it.busy } }

    @Test fun factoryAssetsAndOfflinePickerRoundTrip() = runBlocking {
        val state = idle()
        assertFalse(state.bankWriteAvailable)
        assertEquals(4, state.banks!!.catalog.size)
        backend.bank(BankAction(BankOp.IMPORT_FILE))
        val ref = idle().banks!!.local.single()
        backend.bank(BankAction(BankOp.EXPORT, ref.id))
        idle()
        assertArrayEquals(raw, host.exported)
    }

    @Test fun staleArmTokenDoesNotStartLaterCapture() = runBlocking {
        idle()
        backend.perform(AppAction(AppActionKind.EXPERIMENTAL, "true"))
        val port = idle().ports.single()
        suspend fun start(): String {
            backend.bank(BankAction(BankOp.RECEIVE, "A", portId = port.id))
            return withTimeout(5000) { backend.state.first { it.bankProgress?.stage == BankStage.ARM } }.bankProgress!!.token
        }
        val first = start()
        backend.bank(BankAction(BankOp.CANCEL))
        idle()
        val second = start()
        backend.bank(BankAction(BankOp.ARM, first))
        kotlinx.coroutines.delay(300)
        assertEquals(2, midi.opens)
        assertTrue(backend.state.value.busy)
        backend.bank(BankAction(BankOp.ARM, second))
        val final = idle()
        assertEquals(BankStage.SAVED, final.bankProgress!!.stage)
        val saved = requireNotNull(final.bankProgress!!.savedId)
        assertEquals(final.banks!!.local.single().id, saved)
        backend.bank(BankAction(BankOp.EXPORT, saved))
        idle()
        assertArrayEquals(raw, host.exported)
        assertEquals(3, midi.opens)
    }

    @Test fun backgroundDuringArmRevokesTokenAndDoesNotSave() = runBlocking {
        idle()
        backend.perform(AppAction(AppActionKind.EXPERIMENTAL, "true"))
        val port = idle().ports.single()
        backend.bank(BankAction(BankOp.RECEIVE, "A", portId = port.id))
        val pending = withTimeout(5000) { backend.state.first { it.bankProgress?.stage == BankStage.ARM } }
        backend.foreground(false)
        backend.bank(BankAction(BankOp.ARM, pending.bankProgress!!.token))
        val final = idle()
        assertEquals(BankStage.STOPPED, final.bankProgress!!.stage)
        assertTrue(final.banks!!.local.isEmpty())
        assertEquals(1, midi.opens)
    }
}
