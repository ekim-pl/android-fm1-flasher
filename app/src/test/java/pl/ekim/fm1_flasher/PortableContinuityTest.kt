package pl.ekim.fm1_flasher

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

class PortableContinuityTest {
    @Test fun diagnosticsRequireCurrentPortAndExpireOnDetach() = runBlocking {
        val f = Fixture(); f.connect()
        f.action(AppActionKind.TOOLS_MIDI_INFO)
        assertEquals("MIDI", f.idle().diagnostics?.transport)
        val snapshot = f.idle()
        val reading = snapshot.inspections.readings.first()
        assertTrue(reading.current)
        assertEquals(InspectionSource.MBOOT, reading.source)
        assertEquals(FlashChip.OLD, reading.declared)
        assertEquals(snapshot.inspections.readings.last().time, reading.midiTime)
        assertEquals(snapshot.diagnostics?.flashId, reading.jedec)
        val sent = f.midi.sent.size
        assertNull(f.exported)
        f.backend.exportInspection(reading)
        f.idle()
        assertEquals(reading.report(snapshot.appBuild?.version, true), f.exported)
        assertEquals(sent, f.midi.sent.size)
        f.midi.generation.incrementAndGet()
        f.action(AppActionKind.PORTS_REFRESH)
        assertNull(f.idle().diagnostics)
        assertFalse(f.idle().inspections.readings.any { it.current })
        assertTrue(f.idle().inspections.readings.first().report(null, true).contains("STALE_SESSION"))
        f.assertNoUpgrade()
    }

    @Test fun changedPackageAfterSelectionSendsNoBlocks() = runBlocking {
        val f = Fixture(); f.connect()
        val updated = updatedPackage()
        f.repository.save(f.entry.copy(product = "FM-1_901", sha256 = FirmwarePackage.sha256(updated)), updated)
        val count = f.midi.sent.size
        f.action(AppActionKind.FLASH, "7:1", f.entry.sha256)
        assertEquals(msg("local_package_changed"), f.backend.state.value.status)
        assertEquals(count, f.midi.sent.size)
        assertNull(f.storage.read("flash-session.json", 128000))
    }

    @Test fun finalPortReplacedOnCloseCannotConfirm() = runBlocking {
        val f = Fixture(); f.connect()
        f.backend.perform(AppAction(AppActionKind.FLASH, "7:1", f.entry.sha256))
        f.candidate(2)
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:2"))
        f.candidate(3)
        f.midi.afterClose = { f.midi.generation.incrementAndGet() }
        f.action(AppActionKind.RECONNECT, "7:3")
        f.assertInterrupted()
        f.assertUntrusted()
    }

    @Test fun expiredBackgroundTaskCannotConfirmEvenAfterReturningToForeground() = runBlocking {
        val f = Fixture(); f.connect()
        f.backend.perform(AppAction(AppActionKind.FLASH, "7:1", f.entry.sha256))
        f.candidate(2)
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:2"))
        f.candidate(3)
        f.midi.afterIdentity = {
            f.backend.foreground(false)
            f.backend.backgroundTimeExpired()
            f.backend.foreground(true)
        }
        f.action(AppActionKind.RECONNECT, "7:3")
        f.assertInterrupted()
        assertEquals(2, f.midi.sent.count { it.second.contentEquals(Protocol.upgrade) })
    }

    @Test fun noReconnectAfterThreeMinutesLeavesUnconfirmedJournal() = runBlocking {
        val clock = AtomicLong()
        val f = Fixture(clock); f.connect()
        f.action(AppActionKind.FLASH, "7:1", f.entry.sha256)
        f.assertInterrupted()
        assertTrue(clock.get() in 180000..186000)
        assertEquals(1, f.midi.sent.count { it.second.contentEquals(Protocol.upgrade) })
        f.backend.foreground(true); f.idle()
        assertEquals(2, f.midi.opened.size)
    }

    @Test fun finalIdentityMissingAfterBackgroundNeverConfirmsOrRetries() = runBlocking {
        val f = Fixture(); f.connect()
        f.backend.perform(AppAction(AppActionKind.FLASH, "7:1", f.entry.sha256))
        f.candidate(2)
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:2"))
        f.candidate(3)
        f.midi.silent = true
        f.backend.foreground(false)
        f.backend.foreground(true)
        f.action(AppActionKind.RECONNECT, "7:3")
        f.assertInterrupted()
        assertEquals(2, f.midi.sent.count { it.second.contentEquals(Protocol.upgrade) })
        assertEquals(4, f.midi.opened.size)
    }

    private class Storage : AppStorage {
        @Volatile var failHistory = false
        private val files = mutableMapOf<String, ByteArray>()
        @Synchronized override fun read(path: String, limit: Int) = files[path]?.also { check(it.size <= limit) }?.copyOf()
        @Synchronized override fun write(path: String, bytes: ByteArray) { check(!failHistory || path != "fleet.json"); files[path] = bytes.copyOf() }
        @Synchronized override fun remove(path: String) { files.remove(path) }
        @Synchronized override fun size(path: String) = files[path]?.size?.toLong()
        @Synchronized override fun list(path: String) = files.keys.filter { it.startsWith("$path/") && '/' !in it.removePrefix("$path/") }.map { it.removePrefix("$path/") }
    }

    /** Events change continuity without changing the endpoint number, name or firmware version. */
    private class Midi : ProbeBackend, PassiveMidiBackend {
        val generation = AtomicLong(1)
        private val stages = mutableMapOf<Int, Int>()
        @Volatile var silent = false
        @Volatile var beforeOpen: (() -> Unit)? = null
        @Volatile var afterClose: (() -> Unit)? = null
        @Volatile var afterIdentity: (() -> Unit)? = null
        val opened = CopyOnWriteArrayList<ProbePort>()
        val sent = CopyOnWriteArrayList<Pair<Long, ByteArray>>()
        val rejectedLinks = AtomicLong()
        override val midiLog = MidiLog()
        override val monitorRunning = false
        var peerChanged = false
        var peers = emptyList<ProbePort>()
        override fun devices() = listOf(ProbePort(7, "Same physical endpoint label", generation.get())) + peers
        override fun open(port: ProbePort): MidiConnection {
            beforeOpen?.also { beforeOpen = null }?.invoke()
            check(port in devices()) { "Stale port selection" }
            opened += port
            return object : MidiConnection {
                private val stage = stages[port.id] ?: 0
                override val endpoint = Endpoint(port.id, "coremidi:${port.id}:${port.id}", port.generation)
                private val queue = ArrayDeque<ByteArray>()
                private var closed = false
                private var upgraded = false
                private fun checkAlive() {
                    if (port !in devices()) { rejectedLinks.incrementAndGet(); error("Stale open link") }
                    check(!closed)
                }
                override fun send(bytes: ByteArray) {
                    checkAlive()
                    sent += port.generation to bytes.copyOf()
                    if (bytes.contentEquals(Protocol.frame(0x12, byteArrayOf()))) {
                        val info = "MBOOT".encodeToByteArray() + byteArrayOf(1,1,0,0,0) +
                            Protocol.little(FlashLayout.SIZE.toLong(), 4) + ByteArray(14) + "1.0".encodeToByteArray() + byteArrayOf(0)
                        queue += Protocol.frame(0x12, info)
                    }
                    if (!silent && bytes.contentEquals(Protocol.identityQuery)) queue += identity(if (port.id == 8 && peerChanged) "FM-1_016" else when (stage) {
                        0 -> "FM-1_015"; 1 -> "ota-FM-1_015"; else -> "FM-1_900"
                    })
                    if (bytes.contentEquals(Protocol.upgrade)) {
                        upgraded = true
                        queue += readRequest(0, 4)
                        queue += readRequest(if (stage == 0) Protocol.VERIFIED else Protocol.FINISHED, 8)
                    }
                }
                override fun receive(timeoutMs: Long): ByteArray? {
                    checkAlive()
                    return queue.pollFirst()?.also { bytes ->
                        if (Protocol.identity(bytes) != null) afterIdentity?.also { afterIdentity = null }?.invoke()
                    }
                }
                override fun close() {
                    if (closed) return
                    closed = true
                    if (upgraded) {
                        stages[port.id] = stage + 1
                        if (port.id == 7) generation.incrementAndGet()
                        else peers = peers.map { if (it == port) it.copy(generation = it.generation + 1) else it }
                    }
                    afterClose?.also { afterClose = null }?.invoke()
                }
            }
        }
        override fun monitorPorts() = devices()
        override fun startMonitor(ids: List<Int>) = Unit
        override fun stopMonitor() = Unit
    }

    private class Fixture(clock: AtomicLong? = null) {
        var exported: String? = null
        @Volatile var flashActive = false
        val midi = Midi()
        val storage = Storage()
        val http = object : HttpClient {
            override fun get(url: String, limit: Int, artworkOnly: Boolean): ByteArray = error("No network in continuity tests")
        }
        val entry = localEntry().copy(chip = "old")
        val repository = FirmwareRepository(storage, http, ::epochMillis).apply {
            save(entry, testPackage()); saveSettings(LibrarySettings(offline = true))
        }
        val backend = PortableAppBackend(midi, midi, storage, http, object : AppHost {
            override val systemLanguage = "en"
            override fun openLink(url: String) = Unit
            override fun exportText(name: String, text: String) { exported = text }
            override fun document(name: String) = ""
            override fun setAppearance(theme: String) = Unit
            override fun setFlashing(active: Boolean) { flashActive = active }
        }, NoAnalytics, now = { clock?.get() ?: monotonicTimeMillis() },
            pause = { ms -> if (clock == null) Thread.sleep(if (ms == 200L) 5 else 1) else clock.addAndGet(ms) })
        fun assertInterrupted() {
            val state = backend.state.value
            assertFalse(state.busy || state.flashing || state.awaitingPort || flashActive)
            assertUntrusted()
            assertTrue(state.candidates.isEmpty())
            assertNotEquals(100, state.progress)
            assertFalse(storage.read("flash-session.json", 128000)!!.decodeToString().contains("confirmed"))
        }
        suspend fun idle() = withTimeout(5000) { backend.state.first { it.initialized && !it.busy } }
        suspend fun action(kind: AppActionKind, id: String = "", value: String = "") {
            backend.perform(AppAction(kind, id, value)); idle()
        }
        suspend fun connect() {
            idle()
            action(AppActionKind.USE, entry.id)
            action(AppActionKind.CONNECT, "7:1")
            action(AppActionKind.CHIP, "OLD")
            assertEquals(FlashChip.OLD, backend.state.value.chip)
        }
        fun assertUntrusted() {
            assertNull(backend.state.value.target)
            assertNull(backend.state.value.identity)
            assertEquals(FlashChip.UNKNOWN, backend.state.value.chip)
        }
        fun assertNoUpgrade() = assertFalse(midi.sent.any { it.second.contentEquals(Protocol.upgrade) })
        suspend fun candidate(generation: Long) = withTimeout(15000) {
            backend.state.first { it.awaitingPort && it.candidates.singleOrNull()?.id == "7:$generation" }
        }
    }

    private suspend fun queueTwo(f: Fixture): List<FlashJob> {
        f.idle()
        f.midi.peers = listOf(ProbePort(8, "Same physical endpoint label", 1))
        f.action(AppActionKind.PORTS_REFRESH)
        val devices = f.idle().fleet
        assertEquals(2, devices.size)
        devices.forEach { device ->
            f.action(AppActionKind.CONNECT, "${device.endpoint!!.id}:1")
            f.action(AppActionKind.DEVICE_CHIP, device.id, "OLD")
            f.action(AppActionKind.QUEUE_ADD, device.id, f.entry.key)
        }
        val jobs = f.idle().jobs
        assertEquals(2, jobs.size)
        return jobs
    }

    @Test fun twoIdenticallyNamedInstrumentsRequireFourDistinctReconnections() = runBlocking {
        val f = Fixture()
        val jobs = queueTwo(f)
        val token = FleetPolicy.token(jobs)
        f.backend.perform(AppAction(AppActionKind.QUEUE_START, token, confirmedHash = token))
        for (port in listOf("7:2", "7:3", "8:2", "8:3")) {
            withTimeout(5000) { f.backend.state.first { it.awaitingPort && it.candidates.singleOrNull()?.id == port } }
            f.backend.perform(AppAction(AppActionKind.RECONNECT, port))
        }
        val end = f.idle()
        assertEquals(listOf(JobOutcome.CONFIRMED, JobOutcome.CONFIRMED), end.jobs.map { it.outcome })
        assertEquals(jobs.map { it.deviceId }.toSet(), end.fleet.map { it.id }.toSet())
        assertTrue(end.fleet.all { it.endpoint?.generation == 3L && it.identity?.version == "900" })
    }

    @Test fun backgroundStopsQueueBeforeTheSecondDevice() = runBlocking {
        val f = Fixture()
        val token = FleetPolicy.token(queueTwo(f))
        f.backend.perform(AppAction(AppActionKind.QUEUE_START, token, confirmedHash = token))
        f.candidate(2)
        f.backend.foreground(false)
        f.backend.foreground(true)
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:2"))
        f.candidate(3)
        f.action(AppActionKind.RECONNECT, "7:3")
        assertEquals(listOf(JobOutcome.CONFIRMED, JobOutcome.QUEUED), f.idle().jobs.map { it.outcome })
        assertEquals(2, f.midi.sent.count { it.second.contentEquals(Protocol.upgrade) })
    }

    @Test fun samePortWithChangedPeerFirmwareAbortsBeforeFirstWrite() = runBlocking {
        val f = Fixture(AtomicLong())
        val jobs = queueTwo(f)
        f.action(AppActionKind.REMOVE, f.entry.key)
        assertEquals(1, f.idle().downloads.size)
        val token = FleetPolicy.token(jobs)
        f.action(AppActionKind.QUEUE_START, token)
        f.assertNoUpgrade()
        f.midi.peerChanged = true
        f.backend.perform(AppAction(AppActionKind.QUEUE_START, token, confirmedHash = token))
        assertFalse(f.idle().queueRunning)
        f.assertNoUpgrade()
    }

    @Test fun fleetPinsPackagesRequiresConfirmationAndRejectsChangedPeerBeforeFirstWrite() = runBlocking {
        val f = Fixture()
        val jobs = queueTwo(f)
        f.action(AppActionKind.REMOVE, f.entry.key)
        assertEquals(1, f.idle().downloads.size)
        val token = FleetPolicy.token(jobs)
        f.action(AppActionKind.QUEUE_START, token)
        f.assertNoUpgrade()
        f.midi.peers = listOf(f.midi.peers.single().copy(generation = 2))
        f.backend.perform(AppAction(AppActionKind.QUEUE_START, token, confirmedHash = token))
        assertFalse(f.idle().queueRunning)
        f.assertNoUpgrade()
        assertTrue(f.idle().jobs.all { it.outcome == JobOutcome.QUEUED })
    }

    @Test fun fullHistoryStorageDoesNotAbortMidiOrLeaveRunningJob() = runBlocking {
        val f = Fixture(); f.connect()
        val device = f.idle().fleet.single()
        f.action(AppActionKind.QUEUE_ADD, device.id, f.entry.key)
        val token = FleetPolicy.token(f.idle().jobs)
        f.backend.perform(AppAction(AppActionKind.QUEUE_START, token, confirmedHash = token))
        f.candidate(2)
        f.storage.failHistory = true
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:2"))
        f.candidate(3)
        f.action(AppActionKind.RECONNECT, "7:3")
        val end = f.idle()
        assertEquals(2, f.midi.sent.count { it.second.contentEquals(Protocol.upgrade) })
        assertEquals(JobOutcome.UNCONFIRMED, end.jobs.single().outcome)
        assertEquals(msg("fleet_storage_error"), end.status)
        assertFalse(end.queueRunning)
    }

    @Test fun queuedJobRequiresBothManualReconnectsAndStoresHistory() = runBlocking {
        val f = Fixture(); f.connect()
        val device = f.idle().fleet.single()
        f.action(AppActionKind.DEVICE_ALIAS, device.id, "Stage")
        f.action(AppActionKind.DEVICE_CHIP, device.id, "OLD")
        f.action(AppActionKind.QUEUE_ADD, device.id, f.entry.key)
        val token = FleetPolicy.token(f.idle().jobs)
        assertTrue(token.isNotBlank())
        f.backend.perform(AppAction(AppActionKind.QUEUE_START, token, confirmedHash = token))
        f.candidate(2)
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:2"))
        f.candidate(3)
        f.action(AppActionKind.RECONNECT, "7:3")
        val end = f.idle()
        assertEquals(JobOutcome.CONFIRMED, end.jobs.single().outcome)
        assertEquals("Stage", end.fleet.single().alias)
        assertEquals(3L, end.fleet.single().endpoint!!.generation)
        assertFalse(end.queueRunning)
        f.action(AppActionKind.HISTORY_CLEAR)
        assertTrue(f.idle().jobs.isEmpty())
    }

    @Test fun refreshKeepsContinuousPortButRevokesRecycledIdAndName() = runBlocking {
        val f = Fixture(); f.connect()
        f.action(AppActionKind.PORTS_REFRESH)
        assertEquals(FlashChip.OLD, f.backend.state.value.chip)
        assertEquals(FirmwareIdentity("FM-1", "015"), f.backend.state.value.identity)
        f.midi.generation.incrementAndGet()
        f.action(AppActionKind.PORTS_REFRESH); f.assertUntrusted()
        assertEquals("7:2", f.backend.state.value.ports.single().id)
        val opened = f.midi.opened.size
        f.action(AppActionKind.CONNECT, "7:1")
        f.assertUntrusted(); assertEquals(opened, f.midi.opened.size)
        f.action(AppActionKind.CONNECT, "7:2")
        assertEquals("7:2", f.backend.state.value.target?.id)
        assertEquals(FirmwareIdentity("FM-1", "015"), f.backend.state.value.identity)
        assertEquals(FlashChip.UNKNOWN, f.backend.state.value.chip)
    }

    @Test fun chipSelectionRefreshesContinuityBeforeTrustingDeclaration() = runBlocking {
        val f = Fixture(); f.connect()
        f.midi.generation.incrementAndGet()
        f.action(AppActionKind.CHIP, "NEW")
        f.assertUntrusted()
    }

    @Test fun flashCannotUseSnapshotFromBeforeGenerationChange() = runBlocking {
        val f = Fixture(); f.connect()
        f.midi.generation.incrementAndGet()
        val opened = f.midi.opened.size
        f.action(AppActionKind.FLASH, "7:1", f.entry.sha256)
        f.assertUntrusted(); f.assertNoUpgrade()
        assertEquals(opened, f.midi.opened.size)
        assertNull(f.storage.read("flash-session.json", 128000))
    }

    @Test fun generationChangeBetweenRefreshAndOpenRejectsOldSelection() = runBlocking {
        val f = Fixture(); f.connect()
        f.midi.beforeOpen = { f.midi.generation.incrementAndGet() }
        val opened = f.midi.opened.size
        f.action(AppActionKind.FLASH, "7:1", f.entry.sha256)
        f.assertUntrusted(); f.assertNoUpgrade()
        assertEquals(opened, f.midi.opened.size)
        assertFalse(f.storage.read("flash-session.json", 128000)!!.decodeToString().contains("confirmed"))
    }

    @Test fun identityReadCannotPublishTrustAfterContinuityIsLostOnClose() = runBlocking {
        val f = Fixture(); f.idle()
        f.midi.afterClose = { f.midi.generation.incrementAndGet() }
        f.action(AppActionKind.CONNECT, "7:1")
        f.assertUntrusted(); f.assertNoUpgrade()
    }

    @Test fun alreadyOpenLinkCannotUpgradeReplacementWithIdenticalFirmwareIdentity() = runBlocking {
        val f = Fixture(); f.connect()
        f.midi.afterIdentity = { f.midi.generation.incrementAndGet() }
        f.action(AppActionKind.FLASH, "7:1", f.entry.sha256)
        f.assertUntrusted(); f.assertNoUpgrade()
        assertEquals(1, f.midi.rejectedLinks.get())
        assertEquals(1, f.midi.opened.last().generation)
    }

    @Test fun continuousFreshReconnectSelectionsFinishConfirmed() = runBlocking {
        val f = Fixture(); f.connect()
        f.backend.perform(AppAction(AppActionKind.FLASH, "7:1", f.entry.sha256))
        f.candidate(2)
        f.assertUntrusted()
        assertFalse(f.midi.opened.any { it.generation == 2L })
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:2"))
        f.candidate(3)
        assertFalse(f.midi.opened.any { it.generation == 3L })
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:3")); f.idle()
        assertEquals(listOf(1L, 1L, 2L, 3L), f.midi.opened.map { it.generation })
        assertEquals(FirmwareIdentity("FM-1", "900"), f.backend.state.value.identity)
        assertEquals(100, f.backend.state.value.progress)
        assertTrue(f.storage.read("flash-session.json", 128000)!!.decodeToString().contains("confirmed"))
    }

    @Test fun sameIdReconnectsRequireFreshExplicitSelectionsAndFinishConfirmed() = runBlocking {
        val f = Fixture(); f.connect()
        f.backend.perform(AppAction(AppActionKind.FLASH, "7:1", f.entry.sha256))
        f.candidate(2)
        f.assertUntrusted()
        assertFalse(f.midi.opened.any { it.generation == 2L })
        // The displayed candidate is replaced before its selection reaches the flash worker.
        f.midi.generation.incrementAndGet()
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:2"))
        val outcome = withTimeout(15000) {
            f.backend.state.first { !it.busy || (it.awaitingPort && it.candidates.singleOrNull()?.id == "7:3") }
        }
        if (!outcome.busy) {
            // Selection may win the old snapshot race; final continuity validation then aborts safely.
            assertFalse(f.midi.opened.any { it.generation >= 2L })
            assertFalse(f.storage.read("flash-session.json", 128000)!!.decodeToString().contains("confirmed"))
            return@runBlocking
        }
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:2"))
        assertFalse(f.midi.opened.any { it.generation >= 2L })
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:3"))
        f.candidate(4)
        assertFalse(f.midi.opened.any { it.generation == 4L })
        f.backend.perform(AppAction(AppActionKind.RECONNECT, "7:4")); f.idle()
        assertEquals(listOf(1L, 1L, 3L, 4L), f.midi.opened.map { it.generation })
        assertEquals(FirmwareIdentity("FM-1", "900"), f.backend.state.value.identity)
        assertEquals(FlashChip.UNKNOWN, f.backend.state.value.chip)
        assertEquals("7:4", f.backend.state.value.target?.id)
        assertEquals(100, f.backend.state.value.progress)
        assertTrue(f.storage.read("flash-session.json", 128000)!!.decodeToString().contains("confirmed"))
    }
}
