package pl.ekim.fm1_flasher

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Explicit Gradle task only; missing or changed official packages fail instead of skipping. */
internal class FirmwareIntegrationTest : RecoveryTest() {
    private fun packageFor(version: String): FirmwarePackage {
        val directory = File(checkNotNull(System.getProperty("fm1.fixtureDir")) { "Run :app:firmwareIntegrationTest" })
        val manifest = JSONObject(File(checkNotNull(System.getProperty("fm1.fixtureManifest"))).readText())
        val item = manifest.getJSONObject(version)
        val raw = File(directory, "$version.fwsc").readBytes()
        return FirmwarePackage.parse(raw, item.getString("sha256"), item.getString("product"))
    }

    @Test fun rollbackPreflightResolvesBothStepsUnderOneCatalogKey() {
        val fixtures = File(checkNotNull(System.getProperty("fm1.fixtureDir")))
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val library = LocalLibrary(dir)
            val stock = CatalogEntry("same", "V15", "", "", "15", "", null, null,
                packageFor("v15").sha256, "FM-1_015", "old", false)
            val target = stock.copy(name = "V16", version = "16", product = "FM-1_016",
                sha256 = packageFor("v16").sha256, chip = "new")
            library.save(target, File(fixtures, "v16.fwsc").readBytes())
            library.save(stock, File(fixtures, "v15.fwsc").readBytes())
            val device = FleetDevice("one", "FM", endpoint = Endpoint(1, "usb"),
                identity = FirmwareIdentity("FM-1", "918"), chip = FlashChip.OLD)
            val failure = FlashJob("j", device.id, device.alias, device.endpoint!!, target.key, target.sha256, "V16", "16",
                device.identity!!, device.chip, JobOutcome.UNCONFIRMED, "smart_size_refusal")
            val files = listOf(stock, target)
            val request = RecoveryAssistant.plan(device, target, files, failure).approve(device)
            assertEquals(target.sha256, request.next?.hash)
            val job = failure.copy(hash = stock.sha256, recovery = request, outcome = JobOutcome.QUEUED)
            val reopened = LocalLibrary(dir)
            assertEquals(stock.sha256, reopened.loadForJob(job, null, null).sha256)
            val direct = RecoveryAssistant.plan(device, target, files).approve(device)
            assertEquals(target.sha256, reopened.loadForJob(job.copy(hash = target.sha256, recovery = direct), null, null).sha256)
            File(dir, "packages/${target.sha256}.fwsc").writeBytes(File(fixtures, "v15.fwsc").readBytes())
            assertThrows(IllegalStateException::class.java) { reopened.loadForJob(job, null, null) }
        } finally { dir.deleteRecursively() }
    }

    @Test fun bothRecoveryPackagesAreVerifiedBeforeTheIntermediateWrite() {
        val v15 = packageFor("v15")
        val v16 = packageFor("v16")
        val stock = CatalogEntry("v15", "V15", "", "", "15", "", null, null,
            v15.sha256, "FM-1_015", "old", false)
        val target = stock.copy(id = "v16", product = "FM-1_016", sha256 = v16.sha256, chip = "new")
        val device = FleetDevice("one", "FM", endpoint = Endpoint(1, "usb"),
            identity = FirmwareIdentity("FM-1", "918"), chip = FlashChip.OLD)
        val failure = FlashJob("j", device.id, device.alias, device.endpoint!!, target.key, target.sha256, "V16", "16",
            device.identity!!, device.chip, JobOutcome.UNCONFIRMED, "smart_size_refusal")
        val request = RecoveryAssistant.plan(device, target, listOf(stock, target), failure).approve(device)
        val first = LocalPackage(stock, 1, v15.rawSize.toLong()) to v15
        val second = LocalPackage(target, 1, v16.rawSize.toLong()) to v16
        assertEquals(target.key, request.next?.key)
        request.checkFiles(first) { key -> assertEquals(target.key, key); second }
        assertThrows(OperationFailed::class.java) { request.checkFiles(first) { first } }
        assertThrows(OperationFailed::class.java) { request.checkFiles(first) { second.first to v15 } }
        assertThrows(OperationFailed::class.java) { request.checkFiles(second) { second } }
    }

    @Test fun interruptedOpenRequiresAnApprovedExactFileAndChecksFinalIdentity() {
        val image = packageFor("v16")
        val entry = CatalogEntry("v16", "V16", "", "", "16", "", null, null,
            image.sha256, "FM-1_016", "new", false)
        val current = FirmwareIdentity("ota-FM1C", "d017fb65e70aca97")
        val device = FleetDevice("one", "FM", endpoint = Endpoint(1,"usb"), identity = current, chip = FlashChip.NEW)
        val request = RecoveryAssistant.plan(device, entry, listOf(entry)).approve(device)
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = FleetStore(File(dir, "fleet.json"))
            store.attach(listOf(device.endpoint!!))
            store.identify(device.endpoint!!, current, null)
            val id = store.devices.single().id
            store.configure(id, chip = FlashChip.NEW)
            assertThrows(OperationFailed::class.java) { store.enqueue(id, entry) }
            val live = store.devices.single()
            val approved = RecoveryAssistant.plan(live, entry, listOf(entry)).approve(live)
            store.enqueue(id, entry, recovery = approved)
            assertSame(approved, store.jobs.single().recovery)
            assertEquals(JobOutcome.CANCELLED, FleetStore(File(dir, "fleet.json")).jobs.single().outcome)
        } finally { dir.deleteRecursively() }

        var writes = 0
        fun link(id: FirmwareIdentity, port: Endpoint) = object : MidiConnection {
            override val endpoint = port
            val pending = ArrayDeque<ByteArray>()
            override fun receive(timeoutMs: Long) = pending.removeFirstOrNull()
            override fun close() {}
            override fun send(bytes: ByteArray) {
                if (bytes.contentEquals(Protocol.identityQuery)) pending += identity(id.toString())
                if (bytes.contentEquals(Protocol.upgrade)) {
                    writes++
                    pending += readRequest(0, 4)
                    pending += readRequest(Protocol.FINISHED, 8)
                }
            }
        }
        fun run(pkg: FirmwarePackage = image, approval: RecoveryRequest? = request,
                final: FirmwareIdentity = image.identity, port: Endpoint = device.endpoint!!) {
            val session = FlashSession({ _, loader ->
                assertFalse(loader)
                link(final, Endpoint(2, "return"))
            }, { _, _ -> }, pause = {})
            assertEquals(pkg.identity, session.flash(pkg, link(current, port), current, recovery = approval))
        }
        assertThrows(OperationFailed::class.java) { run(approval = null) }
        assertThrows(OperationFailed::class.java) { run(pkg = packageFor("v15")) }
        assertThrows(OperationFailed::class.java) { run(port = Endpoint(1, "other")) }
        assertEquals(0, writes)
        run()
        assertEquals(1, writes)
        assertThrows(OperationFailed::class.java) { run(final = FirmwareIdentity("FM-1", "015")) }
    }

    @Test fun openReturnsOnlyThroughAcknowledgedStockTransfer() {
        val stock = packageFor("v16")
        val loader = "ota-FM1C_d017fb65e70aca97"
        for (fault in listOf(null, "busy", "family", "ack")) checkOpenTransfer(stock, stock.sha256, loader, fault)
        checkOpenTransfer(stock, stock.sha256, "ota-FM1C_aaaaaaaaaaaaaaaa", "loader")
        checkOpenTransfer(stock, stock.sha256, "ota-FM-1_015")
        val v15 = packageFor("v15")
        checkOpenTransfer(v15, v15.sha256, "ota-FM-1_015")
        // Observed during the FM-1 OPEN V14 to V15 USB MIDI test.
        checkOpenTransfer(v15, v15.sha256, "ota-FM1C_db1642b2b6fa5c2c")
    }

    @Test fun officialSmkPackagesHaveDistinctProductsAndLayouts() {
        for ((key, model, markers) in listOf(
            Triple("smk37-pro-v16", "SMK-37 Pro", 36), Triple("smk37-elite-v16", "SMK-37 Elite", 20),
            Triple("smk37-pro-open-v01", "SMK-37 Pro", 20), Triple("smk37-elite-open-v01", "SMK-37 Elite", 20)
        )) {
            val pkg = packageFor(key)
            assertEquals(FirmwareIdentity(model, if (key.endsWith("v16")) "016" else "8000001"), pkg.identity)
            assertEquals(markers, pkg.rawSize - pkg.logical.size)
            assertTrue(pkg.flashImage.size in 16384..1044480 && pkg.flashImage.size % 4096 == 0)
        }
    }

    @Test fun sharedLoaderRequiresContinuityBeforeSendingEliteFirmware() {
        val image = packageFor("smk37-elite-open-v01")
        for (serial in listOf(null, "another-unit", "test-unit")) {
            val (blocks, success) = simulateSmkInstall(image, "SMK-37 Elite_016", serial)
            assertEquals(if (serial == "test-unit") 2 else 0, blocks)
            assertEquals(serial == "test-unit", success)
        }
    }

    @Test fun sameUnitCanReturnWithProAliasOrPinnedOpenLoaderTag() {
        val image = packageFor("smk37-elite-open-v01")
        for (alias in listOf("ota-SMK-37 Pro_015", "ota-SMK37cec967fc98992848")) {
            assertEquals(2 to true, simulateSmkInstall(image, "SMK-37 Elite_016", loaderName = alias))
            assertEquals(0 to false, simulateSmkInstall(image, "SMK-37 Elite_016", "other-unit", loaderName = alias))
        }
    }

    @Test fun fourSmkTransitionsRequireVerifiedApplicationAndResources() {
        for (variant in listOf("pro", "elite")) {
            val open = packageFor("smk37-$variant-open-v01")
            val stock = packageFor("smk37-$variant-v16")
            assertTrue(simulateSmkInstall(open, stock.identity.toString()).second)
            assertTrue(simulateSmkInstall(stock, open.identity.toString()).second)
            assertFalse(simulateSmkInstall(open, stock.identity.toString(), fault = "wrong-build").second)
            assertFalse(simulateSmkInstall(stock, open.identity.toString(), fault = "usr-readback").second)
            assertFalse(simulateSmkInstall(open, stock.identity.toString(), fault = "empty-bank").second)
            assertFalse(simulateSmkInstall(open, stock.identity.toString(), fault = "timeout").second)
            assertFalse(simulateSmkInstall(open, stock.identity.toString(), fault = "usb-lost").second)
            assertEquals(0 to false, simulateSmkInstall(open, "ota-FM-1_015", directLoader = true))
        }
    }

    @Test fun preventsAllSixCrossModelInstallsEvenWithAForcedChip() {
        val packages = listOf(packageFor("v16"), packageFor("smk37-pro-v16"), packageFor("smk37-elite-v16"))
        for (source in packages) for (target in packages - source) {
            val entry = CatalogEntry("test", "Elite", "", "", "", "", null, null,
                target.sha256, target.identity.toString(), "unknown", false)
            assertNotNull(InstallPolicy.block(source.identity, entry, FlashChip.UNKNOWN, "test-unit", true))
            val initial = SimulatedLink(Endpoint(2, "usb/2", 1), source.identity.toString(), Protocol.VERIFIED, "test-unit")
            var clock = 0L
            val session = FlashSession({ _, _ -> error("Invalid transition") }, { _, _ -> }, { clock += it }, { ++clock })
            assertThrows(IllegalStateException::class.java) { session.flash(target, initial, source.identity) }
            assertEquals(0, initial.blocks)
        }
        val manifest = File(checkNotNull(System.getProperty("fm1.fixtureDir")))
        val raw = File(manifest, "smk37-pro-v16.fwsc").readBytes()
        assertThrows(IllegalArgumentException::class.java) {
            FirmwarePackage.parse(raw, FirmwarePackage.sha256(raw), "SMK-37 Elite_016")
        }
    }

    @Test fun importingOfflineUsesTheInternalProductAndRechecksBytes() {
        val root = java.nio.file.Files.createTempDirectory("smk-library").toFile()
        try {
            val library = LocalLibrary(root)
            val fixtures = File(checkNotNull(System.getProperty("fm1.fixtureDir")))
            val empty = Catalog(emptyList(), "", 0, false)
            for (file in fixtures.listFiles().orEmpty().filter { it.name.startsWith("smk37-") && it.extension == "fwsc" }) {
                val imported = library.importFirmware(file.readBytes(), empty)
                assertEquals(imported.entry.product, library.load(imported.entry.id, empty).second.identity.toString())
            }
            assertEquals(officialSmkCatalogEntries().toSet(), library.list().map { it.entry }.toSet())
            val misleading = File(root, "Elite.fwsc").apply { writeBytes(File(fixtures, "smk37-pro-open-v01.fwsc").readBytes()) }
            val saved = library.importFirmware(misleading.readBytes(), null)
            assertEquals("SMK-37 Pro_8000001", saved.entry.product)
            val loaded = library.load(saved.entry.id, null).second
            assertEquals(saved.entry.product, loaded.identity.toString())
            assertNotNull(InstallPolicy.block(FirmwareIdentity("SMK-37 Elite", "016"), saved.entry, FlashChip.UNKNOWN, "unit"))
            val persisted = File(root, "packages/${saved.entry.sha256}.fwsc")
            persisted.writeBytes(persisted.readBytes().apply { this[1000] = (this[1000].toInt() xor 1).toByte() })
            assertThrows(IllegalArgumentException::class.java) { library.load(saved.entry.id, null) }
        } finally { root.deleteRecursively() }
    }

    @Test fun openDataBackupKeepsWorkspaceVoicesAndAudioInSeparateFiles() {
        val image = packageFor("smk37-elite-open-v01")
        val link = SimulatedLink(Endpoint(2, "usb/2", 1), image.identity.toString(), null, "test-unit")
        val files = SmkOpenFiles(link).backupFiles()
        assertEquals(setOf("workspace.fm1", "DX7-A.syx", "DX7-B.syx", "DX7-C.syx", "DX7-D.syx", "samples.fm1s"), files.keys)
        assertEquals(4080, files.getValue("workspace.fm1").size)
        assertEquals(4104, files.getValue("DX7-D.syx").size)
        assertEquals(512, files.getValue("samples.fm1s").size)
        val archive = java.io.ByteArrayOutputStream().also {
            OpenBackupArchive.write(files, image.identity, "pinned-test-build", it)
        }.toByteArray()
        val inspected = inspectBackup(PickedFile("OPEN.zip", archive))
        assertEquals(BackupKind.OPEN, inspected.kind)
        assertEquals(7, inspected.files.size)
        assertTrue(inspected.external)
        val imported = OpenBackupArchive.read(archive.inputStream(), image.identity, "pinned-test-build")
        assertThrows(IllegalArgumentException::class.java) {
            OpenBackupArchive.read(archive.inputStream(), FirmwareIdentity("SMK-37 Pro", "8000001"), "pinned-test-build")
        }
        val empty = SimulatedLink(link.endpoint, image.identity.toString(), null, "test-unit", "empty-bank")
        assertThrows(IllegalStateException::class.java) {
            val changed = Dx7Bank.parseSyx(imported.getValue("DX7-A.syx")).syx(1)
            SmkOpenFiles(empty).restoreFiles(imported + ("DX7-A.syx" to changed))
        }
        SmkOpenFiles(empty).restoreFiles(imported)
        val readback = SmkOpenFiles(empty).backupFiles()
        for ((name, bytes) in files) assertArrayEquals(bytes, readback.getValue(name))
        val corrupt = SimulatedLink(link.endpoint, image.identity.toString(), null, "test-unit", "bad-samples")
        assertThrows(IllegalStateException::class.java) { SmkOpenFiles(corrupt).backupFiles() }
    }

    @Test fun portableCatalogDownloadsAndReopensPinnedSmkPackagesWithoutTheHub() {
        val root = java.nio.file.Files.createTempDirectory("smk-portable").toFile()
        try {
            val fixtures = File(checkNotNull(System.getProperty("fm1.fixtureDir")))
            val offers = officialSmkCatalogEntries()
            val http = object : HttpClient {
                override fun get(url: String, limit: Int, artworkOnly: Boolean): ByteArray {
                    val entry = offers.single { it.directUrl == url }
                    val variant = if ("Elite" in entry.product) "elite" else "pro"
                    val release = if (entry.product.endsWith("_016")) "v16" else "open-v01"
                    return File(fixtures, "smk37-$variant-$release.fwsc").readBytes()
                }
            }
            val storage = AndroidStorage(root)
            val repository = FirmwareRepository(storage, http, ::epochMillis, offers)
            val catalog = checkNotNull(repository.cached())
            assertEquals(4, catalog.entries.size)
            for (entry in offers) {
                assertTrue(catalog.canDownload(entry))
                repository.download(entry)
            }
            val restored = FirmwareRepository(storage, http, ::epochMillis, offers)
            assertEquals(offers.map { it.key }.toSet(), restored.list().map { it.entry.key }.toSet())
            for (entry in offers) assertEquals(entry.product, restored.load(entry.key).second.identity.toString())
        } finally { root.deleteRecursively() }
    }

    @Test fun queuedSmkJobsRequireFreshAttachmentAfterProcessRestart() {
        val file = java.nio.file.Files.createTempDirectory("smk-fleet").resolve("fleet.json").toFile()
        try {
            val store = FleetStore(file)
            val fm1 = packageFor("v16")
            val pro = packageFor("smk37-pro-open-v01")
            val elite = packageFor("smk37-elite-open-v01")
            val packages = listOf(fm1, pro, elite)
            val ports = packages.indices.map { Endpoint(it, "usb/$it", 1) }
            store.attach(ports)
            for ((index, target) in packages.withIndex()) {
                val port = ports[index]
                val source = target.identity.copy(version = if (index == 0) "015" else "016")
                store.identify(port, source, "unit-$index")
                val device = store.devices.single { it.endpoint == port }
                store.enqueue(device.id, CatalogEntry("pkg-$index", target.identity.toString(), "", "", "", "",
                    null, null, target.sha256, target.identity.toString(), if (index == 0) "new" else "unknown", false))
            }
            val run = mutableListOf<String>()
            FleetPolicy.runPlan(store.jobs, { false }, {}, { job ->
                assertTrue(FleetPolicy.ready(job, store.devices.single { it.id == job.deviceId }))
                run += job.title
            })
            assertEquals(packages.map { it.identity.toString() }, run)
            store.result(store.jobs.last().id, JobOutcome.RUNNING, "reconnect_loader")
            val restored = FleetStore(file)
            restored.attach(ports)
            assertEquals(JobOutcome.UNCONFIRMED, restored.jobs.last().outcome)
            assertTrue(restored.jobs.none { job -> FleetPolicy.ready(job, restored.devices.singleOrNull { it.id == job.deviceId }) })
        } finally { file.parentFile?.deleteRecursively() }
    }

    private fun simulateSmkInstall(
        image: FirmwarePackage, source: String, loaderSerial: String? = "test-unit",
        fault: String? = null, directLoader: Boolean = false, loaderName: String = "ota-FM-1_015",
    ): Pair<Int, Boolean> {
        val initial = SimulatedLink(Endpoint(2, "usb/2", 1), source, Protocol.VERIFIED, "test-unit")
        val loader = SimulatedLink(Endpoint(2, "usb/2", 2), loaderName,
            Protocol.FINISHED.takeUnless { fault == "timeout" }, loaderSerial)
        val installed = SimulatedLink(Endpoint(4, "usb/4", 3), image.identity.toString(), null, "test-unit", fault)
        val bystander = Endpoint(7, "usb/7", 1) // FM-1 remains attached throughout the Elite transition.
        var clock = 0L
        var success = false
        val session = FlashSession({ previous, loading ->
            if (fault == "usb-lost") error("Disconnection")
            val next = if (loading) loader else installed
            val gate = ReconnectGate(previous, listOf(previous, bystander))
            check(gate.candidates(listOf(bystander, next.endpoint)).singleOrNull() == next.endpoint)
            next
        }, { _, progress -> if (progress == 100) success = true }, { clock += it }, { ++clock })
        val result = runCatching {
            session.flash(image, if (directLoader) loader else initial,
                FirmwareIdentity.fromProduct(source) ?: FirmwareIdentity("ota-FM-1", "015"))
        }
        if (fault == null && loaderSerial == "test-unit" && !directLoader) result.getOrThrow()
        return loader.blocks to success
    }

    private class SimulatedLink(
        override val endpoint: Endpoint,
        private val name: String,
        private val terminal: Long?,
        override val unitSerial: String?,
        private val fault: String? = null,
    ) : MidiConnection {
        private val pending = ArrayDeque<ByteArray>()
        private val usr = ByteArray(0xa000)
        private var download = ByteArray(0)
        private var samplesReady = fault != "empty-bank"
        private var uploading = ByteArray(0)
        private var sampleUpload = ByteArray(0)
        private var uploadKey = 0 to 0
        private val music = mutableMapOf<Pair<Int, Int>, ByteArray>()
        private var samples = ByteArray(512).apply {
            Protocol.little(0x53314d46, 4).copyInto(this, 0)
            Protocol.little(1, 4).copyInto(this, 4)
            Protocol.little(512, 4).copyInto(this, 8)
            Protocol.little(32000, 4).copyInto(this, 20)
            repeat(16) { Protocol.little(512, 4).copyInto(this, 32 + it * 28) }
            val crc = java.util.zip.CRC32().also { it.update(this) }.value
            if (fault != "bad-samples") Protocol.little(crc, 4).copyInto(this, 12)
        }
        var blocks = 0
        override fun send(bytes: ByteArray) {
            if (bytes.contentEquals(Protocol.identityQuery)) {
                pending += Protocol.frame(17, name.encodeToByteArray().copyOf(27))
                return
            }
            if (bytes.contentEquals(Protocol.upgrade)) {
                if (terminal != null) {
                    repeat(2) { request(0, 4) }
                    request(terminal, 8)
                }
                return
            }
            if (bytes.getOrNull(1) == 125.toByte()) {
                val command = bytes[5].toInt()
                val body = requireNotNull(Protocol.unpack7(bytes.copyOfRange(8, bytes.size - 2)))
                val header = bytes.copyOfRange(1, 8).apply { this[4] = (command or 64).toByte() }
                val reply = when (command) {
                    0 -> ByteArray(14).apply { this[0] = 4; this[1] = 16; Protocol.little(4064, 2).copyInto(this, 3) }
                    1 -> {
                        download = music[body[0].toInt() to body[1].toInt()]
                            ?: if (body[0] == 4.toByte()) ByteArray(4096) { body[1] }
                            else ByteArray(4064).apply { this[3852] = 4 }
                        Protocol.little(download.size.toLong(), 2)
                    }
                    2 -> {
                        val offset = Protocol.uint(body, 0, 2).toInt()
                        download.copyOfRange(offset, offset + body[2].toInt())
                    }
                    3 -> {
                        uploadKey = body[0].toInt() to body[1].toInt()
                        uploading = ByteArray(Protocol.uint(body, 2, 2).toInt())
                        byteArrayOf()
                    }
                    4 -> {
                        body.copyInto(uploading, Protocol.uint(body, 0, 2).toInt(), 2)
                        byteArrayOf()
                    }
                    5 -> {
                        val crc = java.util.zip.CRC32().also { it.update(uploading) }.value
                        check(Protocol.uint(body, 0, 4) == crc)
                        music[uploadKey] = uploading
                        byteArrayOf()
                    }
                    6 -> byteArrayOf()
                    11 -> byteArrayOf(if (samplesReady) 2 else 0) +
                        Protocol.little(if (samplesReady) samples.size.toLong() else 0L, 4) + Protocol.little(466944, 4)
                    12 -> {
                        sampleUpload = ByteArray(Protocol.uint(body, 0, 4).toInt())
                        byteArrayOf()
                    }
                    13 -> {
                        body.copyInto(sampleUpload, Protocol.uint(body, 0, 4).toInt(), 4)
                        byteArrayOf()
                    }
                    14 -> {
                        samples = sampleUpload
                        samplesReady = true
                        byteArrayOf()
                    }
                    15 -> {
                        val offset = Protocol.uint(body, 0, 4).toInt()
                        samples.copyOfRange(offset, offset + body[4].toInt())
                    }
                    16 -> byteArrayOf()
                    21 -> byteArrayOf(0) + Protocol.little(4264, 2) + Protocol.little(462848, 4)
                    22 -> byteArrayOf(1, 128.toByte(), 4, 1) + Protocol.little(446464, 4) + 0.toByte()
                    else -> error("Unexpected file command $command")
                }
                val data = header + Protocol.pack7(byteArrayOf(0) + reply)
                pending += byteArrayOf(0xf0.toByte()) + data + (-data.sum()).and(127).toByte() + 0xf7.toByte()
                return
            }
            val decoded = requireNotNull(Protocol.unpack7(bytes.copyOfRange(1, bytes.lastIndex)))
            val body = decoded.copyOfRange(6, decoded.lastIndex)
            when (decoded[2].toInt()) {
                33, 34, 35 -> {
                    val offset = Protocol.uint(body, 1, 4).toInt() - 0xf4000
                    when (decoded[2].toInt()) {
                        33 -> { usr.fill(-1, offset, offset + 4096); pending += Protocol.frame(0, byteArrayOf(0)) }
                        34 -> { body.copyInto(usr, offset, 8); pending += Protocol.frame(0, byteArrayOf(0)) }
                        35 -> {
                            val data = usr.copyOfRange(offset, offset + 512)
                            if (fault == "usr-readback") data[0] = (data[0].toInt() xor 1).toByte()
                            pending += Protocol.frame(35, body + data)
                        }
                    }
                }
                48 -> if (Protocol.uint(body, 1, 4) < Protocol.VERIFIED) blocks++
                49 -> {
                    val elite = "Elite" in name
                    val build = when {
                        fault == "wrong-build" -> "00".repeat(32)
                        elite -> "cec967fc98992848f7abc138514f640056b09f7baeb38fc87ca63fc026cc90b3"
                        else -> "4c9e008431b7489f4595879e0885bb5cc0faa25b5e2909f7f3e19a0877370977"
                    }
                    pending += Protocol.frame(49, "FMC1".encodeToByteArray() + byteArrayOf(1, if (elite) 9 else 8, 0, 1) +
                        Protocol.little(512, 2) + Protocol.little(1048576, 4) +
                        build.chunked(2).map { it.toInt(16).toByte() }.toByteArray() + 0.toByte())
                }
                50 -> pending += Protocol.frame(50, byteArrayOf(0))
            }
        }
        private fun request(address: Long, length: Int) {
            pending += Protocol.frame(48, byteArrayOf(0) + Protocol.little(address, 4) + Protocol.little(length.toLong(), 3))
        }
        override fun receive(timeoutMs: Long) = pending.removeFirstOrNull()
        override fun close() = Unit
    }

    @Test fun stockSmkRecoveryRestoresOnlyDataSectorsOnTheSameUnit() {
        val info = DeviceDiagnostics(0xEB6014, 0x980F, FlashLayout.SIZE, "0102030405060708")
        for (variant in listOf("pro", "elite")) {
            val pkg = packageFor("smk37-$variant-v16")
            val other = packageFor("smk37-${if (variant == "pro") "elite" else "pro"}-v16")
            val before = ByteArray(FlashLayout.SIZE).also { pkg.flashImage.copyInto(it) }
            val saved = before.copyOf().apply {
                for (address in listOf(0, 0x9d000, 0xc0000, 0xc2000, 0xf4000)) this[address] = 77
            }
            val hash = FirmwarePackage.sha256(saved)
            val plan = FlashWritePlan.create(FlashOperation.RESTORE, before, info, saved, hash, info)
            assertEquals(listOf(0x9d000, 0xc2000), plan.changedSectors)
            assertThrows(IllegalArgumentException::class.java) { plan.checkSector(0xf4000) }
            assertThrows(IllegalArgumentException::class.java) {
                FlashWritePlan.create(FlashOperation.RESTORE, before, info, saved, hash, info.copy(uid = "0807060504030201"))
            }
            assertThrows(IllegalArgumentException::class.java) {
                FlashWritePlan.create(FlashOperation.RESTORE, before, info, saved, "00".repeat(32), info)
            }
            val wrongVariant = saved.copyOf().also { other.flashImage.copyInto(it, 0x4000, 0x4000) }
            assertThrows(IllegalArgumentException::class.java) {
                FlashWritePlan.create(FlashOperation.RESTORE, before, info, wrongVariant, FirmwarePackage.sha256(wrongVariant), info)
            }
            var writes = 0
            val flashed = before.copyOf()
            val mock = object : RecoveryFlash {
                override val flashId = info.flashId
                override val chipKey = info.chipKey
                override fun read(address: Int, length: Int) = flashed.copyOfRange(address, address + length)
                override fun eraseSector(address: Int) { writes++; flashed.fill(-1, address, address + FlashLayout.SECTOR) }
                override fun programSector(address: Int, data: ByteArray) { writes++; data.copyInto(flashed, address) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                DeviceToolsWriter.apply(mock, info.copy(uid = "0807060504030201"), before, plan)
            }
            assertEquals(0, writes)
            DeviceToolsWriter.apply(mock, info, before, plan)
            assertEquals(4, writes)
            assertArrayEquals(plan.targetImage(), flashed)
        }
    }

    override fun v15() = packageFor("v15")
    override fun operations(image: FirmwarePackage) = Recovery.operations

    @Test fun officialPackagesHavePinnedIdentitiesAndV16CannotBeRecovered() {
        val v15 = packageFor("v15")
        val v16 = packageFor("v16")
        assertEquals(FirmwareIdentity("FM-1", "015"), v15.identity)
        assertEquals(FirmwareIdentity("FM-1", "016"), v16.identity)
        assertEquals(Recovery.V15_PACKAGE, v15.sha256)
        assertEquals(Recovery.V15_REGION, FirmwarePackage.sha256(Recovery.region(v15)))
        assertTrue(v16.flashImage.size >= Recovery.END)
        assertThrows(IllegalArgumentException::class.java) { Recovery.region(v16) }
        for (image in listOf(v15, v16)) {
            val raw = File(System.getProperty("fm1.fixtureDir"), if (image === v15) "v15.fwsc" else "v16.fwsc").readBytes()
            raw[0x500] = (raw[0x500].toInt() xor 1).toByte()
            assertThrows(IllegalArgumentException::class.java) { FirmwarePackage.parse(raw, image.sha256, image.identity.toString()) }
        }
    }
    @Test fun deviceToolsParseOfficialLayoutsAndBuildBothBootTargets() {
        val boot = File("src/main/assets/fm1-uboot-2.4.boot").readBytes()
        for (version in listOf("v15", "v16")) {
            val pkg = packageFor(version)
            val full = ByteArray(FlashLayout.SIZE) { -1 }.also { pkg.flashImage.copyInto(it) }
            val analysis = FlashLayout.analyze(full, 0x980F)
            assertTrue("$version layout", analysis.layoutValid)
            assertTrue("$version FM1", analysis.fm1Evidence)
            assertTrue("$version app", analysis.appValid)
            assertTrue("$version boot", analysis.bootValid)
            val info = DeviceDiagnostics(0x856014, 0x980F, full.size)
            val plan = FlashWritePlan.create(FlashOperation.MBOOT, full, info, boot, FirmwarePackage.sha256(boot))
            FlashLayout.checkBoot(plan.targetImage())
            assertEquals("2.4-395e6cc", FlashLayout.bootIdentity(FlashLayout.storedBoot(plan.targetImage()))!!.second)
            val experimental = File("src/main/assets/fm1-uboot-3.0.boot").readBytes()
            val upgraded = FlashWritePlan.create(FlashOperation.MBOOT_3, plan.targetImage(), info,
                experimental, FirmwarePackage.sha256(experimental))
            assertEquals("fm1" to "3.0-cd3eecf", FlashLayout.bootIdentity(FlashLayout.storedBoot(upgraded.targetImage())))
            assertTrue(upgraded.changedSectors.all { it < FlashLayout.BOOT_END })
            assertThrows(IllegalArgumentException::class.java) {
                FlashWritePlan.create(FlashOperation.MBOOT, full, info, experimental, FirmwarePackage.sha256(experimental))
            }
            assertThrows(IllegalArgumentException::class.java) {
                FlashWritePlan.create(FlashOperation.MBOOT_3, full, info, boot, FirmwarePackage.sha256(boot))
            }
            val raw = File(System.getProperty("fm1.fixtureDir"), "v15.fwsc").readBytes()
            val stock = FlashWritePlan.create(FlashOperation.STOCK_BOOT, plan.targetImage(), info, raw, FirmwarePackage.sha256(raw))
            FlashLayout.checkBoot(stock.targetImage())
            assertArrayEquals(packageFor("v15").flashImage.copyOfRange(0, 0x4000), stock.targetImage().copyOfRange(0, 0x4000))
        }
    }
    @Test fun smkBootloaderWritesOnlyBootForBothPinnedStockModels() {
        val smk = File("src/main/assets/smk37-uboot-3.0.boot").readBytes()
        val fm = File("src/main/assets/fm1-uboot-3.0.boot").readBytes()
        for (variant in listOf("pro", "elite")) {
            val pkg = packageFor("smk37-$variant-v16")
            val before = ByteArray(FlashLayout.SIZE) { -1 }.also { pkg.flashImage.copyInto(it) }
            val info = DeviceDiagnostics(0xEB6014, 0x980f, before.size, "0102030405060708")
            val plan = FlashWritePlan.create(FlashOperation.MBOOT_3, before, info, smk, FirmwarePackage.sha256(smk))
            assertTrue(plan.changedSectors.isNotEmpty())
            assertTrue(plan.changedSectors.all { it < FlashLayout.BOOT_END })
            val after = plan.targetImage()
            assertEquals("smk37" to "3.0-cd3eecf", FlashLayout.bootIdentity(FlashLayout.storedBoot(after)))
            assertArrayEquals(before.copyOfRange(FlashLayout.BOOT_END, before.size),
                after.copyOfRange(FlashLayout.BOOT_END, after.size))
            val oldKey = FlashLayout.bootTable(before).single { it.name == "isd_config.ini" }.address
            val newKey = FlashLayout.bootTable(after).single { it.name == "isd_config.ini" }.address
            assertArrayEquals(before.copyOfRange(oldKey, oldKey + 34), after.copyOfRange(newKey, newKey + 34))
            val restore = FlashWritePlan.create(FlashOperation.RESTORE_BOOT, after, info, before,
                FirmwarePackage.sha256(before), info)
            assertArrayEquals(before, restore.targetImage())
            assertTrue(restore.changedSectors.all { it < FlashLayout.BOOT_END })
            val simulated = before.copyOf()
            val erased = mutableListOf<Int>()
            val flash = object : RecoveryFlash {
                override val flashId = info.flashId
                override val chipKey = info.chipKey
                override fun read(address: Int, length: Int) = simulated.copyOfRange(address, address + length)
                override fun eraseSector(address: Int) {
                    erased += address
                    simulated.fill(-1, address, address + FlashLayout.SECTOR)
                }
                override fun programSector(address: Int, data: ByteArray) { data.copyInto(simulated, address) }
            }
            DeviceToolsWriter.apply(flash, info, before, plan)
            assertArrayEquals(after, simulated)
            assertEquals(plan.changedSectors, erased)
            erased.clear()
            DeviceToolsWriter.apply(flash, info, after, restore)
            assertArrayEquals(before, simulated)
            assertEquals(restore.changedSectors, erased)

            assertThrows(IllegalArgumentException::class.java) {
                FlashWritePlan.create(FlashOperation.RESTORE_BOOT, after, info, before,
                    FirmwarePackage.sha256(before), info.copy(uid = "0807060504030201"))
            }
            assertThrows(IllegalArgumentException::class.java) {
                FlashWritePlan.create(FlashOperation.MBOOT_3, before, info, fm, FirmwarePackage.sha256(fm))
            }
        }
        val fmBefore = ByteArray(FlashLayout.SIZE) { -1 }.also { packageFor("v15").flashImage.copyInto(it) }
        val fmInfo = DeviceDiagnostics(0x856014, 0x980f, fmBefore.size)
        assertThrows(IllegalArgumentException::class.java) {
            FlashWritePlan.create(FlashOperation.MBOOT_3, fmBefore, fmInfo, smk, FirmwarePackage.sha256(smk))
        }
    }

    @Test fun stockSmkDataOnlyBackupPreservesProtectedPartitions() {
        for (variant in listOf("pro", "elite")) {
            val pkg = packageFor("smk37-$variant-v16")
            val before = ByteArray(FlashLayout.SIZE) { -1 }.also { pkg.flashImage.copyInto(it) }
            val saved = before.copyOf().apply {
                this[0x9d000] = 8
                this[0xc2000] = 9
                this[0xc0000] = 10
                this[0xf4000] = 11
            }
            val info = DeviceDiagnostics(0xEB6014, 0x980f, before.size, "0102030405060708")
            val payload = UserDataBackup.capture(saved, info.chipKey)
            val plan = FlashWritePlan.create(FlashOperation.RESTORE_DATA, before, info, payload, FirmwarePackage.sha256(payload), info)
            assertEquals(listOf(0x9d000, 0xc2000), plan.changedSectors)
            assertArrayEquals(before.copyOf().apply { this[0x9d000] = 8; this[0xc2000] = 9 }, plan.targetImage())
            assertThrows(IllegalArgumentException::class.java) {
                FlashWritePlan.create(FlashOperation.RESTORE_DATA, before, info, payload, FirmwarePackage.sha256(payload), info.copy(uid = "0807060504030201"))
            }
        }
        assertEquals(AppText.Plain("JEDEC 0xEB6014"), ChipDetector.display(0xEB6014))
    }

    @Test fun allDeviceToolsOperationsWriteAndVerifyOnBothSupportedChips() {
        val boot = File("src/main/assets/fm1-uboot-2.4.boot").readBytes()
        val stock = File(System.getProperty("fm1.fixtureDir"), "v15.fwsc").readBytes()
        val firmware = File(System.getProperty("fm1.fixtureDir"), "v16.fwsc").readBytes()
        for (chip in listOf(0x856014L, 0xB36014L)) {
            val info = DeviceDiagnostics(chip, 0x980F, FlashLayout.SIZE, "0102030405060708", "2.3")
            val original = ByteArray(FlashLayout.SIZE) { -1 }.also {
                packageFor("v15").flashImage.copyInto(it)
                it.fill(0x5A, FlashLayout.FACTORY, it.size)
                it[0x95000] = 7
            }
            var current = original.copyOf()
            fun apply(operation: FlashOperation, input: ByteArray, saved: DeviceDiagnostics? = null): ByteArray {
                val before = current.copyOf()
                val plan = FlashWritePlan.create(operation, before, info, input, FirmwarePackage.sha256(input), saved)
                assertTrue("$operation must exercise writes", plan.changedSectors.isNotEmpty())
                val erased = mutableListOf<Int>()
                val flash = object : RecoveryFlash {
                    override val flashId = chip
                    override val chipKey = info.chipKey
                    override fun read(address: Int, length: Int) = current.copyOfRange(address, address + length)
                    override fun eraseSector(address: Int) {
                        erased += address
                        current.fill(-1, address, address + FlashLayout.SECTOR)
                    }
                    override fun programSector(address: Int, data: ByteArray) { data.copyInto(current, address) }
                }
                DeviceToolsWriter.apply(flash, info, before, plan)
                assertEquals(plan.changedSectors, erased)
                assertArrayEquals(plan.targetImage(), current)
                assertArrayEquals(original.copyOfRange(FlashLayout.FACTORY, original.size), current.copyOfRange(FlashLayout.FACTORY, current.size))
                return current.copyOf()
            }
            val mboot = apply(FlashOperation.MBOOT, boot)
            assertArrayEquals(original.copyOfRange(FlashLayout.BOOT_END, original.size), mboot.copyOfRange(FlashLayout.BOOT_END, mboot.size))
            assertEquals("2.4-395e6cc", FlashLayout.bootIdentity(FlashLayout.storedBoot(mboot))!!.second)
            val installed = apply(FlashOperation.FIRMWARE, firmware)
            val app = packageFor("v16").flashImage
            assertArrayEquals(mboot.copyOfRange(0, FlashLayout.BOOT_END), installed.copyOfRange(0, FlashLayout.BOOT_END))
            assertArrayEquals(app.copyOfRange(FlashLayout.BOOT_END, app.size), installed.copyOfRange(FlashLayout.BOOT_END, app.size))
            assertArrayEquals(mboot.copyOfRange(app.size, mboot.size), installed.copyOfRange(app.size, installed.size))
            val restored = apply(FlashOperation.RESTORE, original, info)
            assertArrayEquals(mboot.copyOfRange(0, FlashLayout.BOOT_END), restored.copyOfRange(0, FlashLayout.BOOT_END))
            assertArrayEquals(original.copyOfRange(FlashLayout.BOOT_END, original.size), restored.copyOfRange(FlashLayout.BOOT_END, restored.size))
            assertArrayEquals(original, apply(FlashOperation.STOCK_BOOT, stock))
            apply(FlashOperation.MBOOT, boot)
            apply(FlashOperation.FIRMWARE, firmware)
            assertArrayEquals(original, apply(FlashOperation.RESTORE_BOOT, original, info))
        }
    }

}
