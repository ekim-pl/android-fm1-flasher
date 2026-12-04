package pl.ekim.fm1_flasher


data class Endpoint(val id: Int, val usbPath: String, val generation: Long = 0)

/** Once a bystander disconnects, this transition can never regain trust. */
class ReconnectGate(private val previous: Endpoint, before: List<Endpoint>, usbBefore: Set<String>? = null, private val retiredUsbPaths: Set<String> = emptySet()) {
    private val siblings = before.filter { it != previous }.toSet()
    private val old = before.toSet() + previous
    private val usbPeers = usbBefore?.minus(previous.usbPath)?.minus(retiredUsbPaths)
    private var lost = false
    fun observeUsb(paths: Set<String>) { if (usbPeers != null && !paths.containsAll(usbPeers)) lost = true }
    fun removed(endpoint: Endpoint) { if (endpoint in siblings) lost = true }
    fun removedPath(path: String) {
        // Android may deliver the previous stage's detach after the new MIDI port is bound.
        if (path != previous.usbPath && path !in retiredUsbPaths) lost = true
    }
    fun observe(current: List<Endpoint>) { if (!current.containsAll(siblings)) lost = true }
    fun valid(current: List<Endpoint>): Boolean { observe(current); return !lost }
    fun candidates(current: List<Endpoint>, usbPaths: Set<String>? = null): List<Endpoint> {
        if (usbPaths != null) observeUsb(usbPaths)
        if (!valid(current) || previous in current) return emptyList()
        val candidates = current.filter { it !in old && it.usbPath !in siblings.map { other -> other.usbPath } }
        return candidates.takeIf { it.size == 1 && (usbPeers == null || usbPaths == null ||
            (usbPaths - usbPeers).singleOrNull() == it.single().usbPath) }.orEmpty()
    }
    fun automaticCandidate(current: List<Endpoint>, usbPaths: Set<String>): Endpoint? =
        if (siblings.isEmpty()) candidates(current, usbPaths).singleOrNull()?.takeIf { usbPaths.singleOrNull() == it.usbPath } else null
}

interface MidiConnection : AutoCloseable {
    val endpoint: Endpoint
    val unitSerial: String? get() = null
    @Throws(Exception::class) fun send(bytes: ByteArray)
    @Throws(Exception::class) fun receive(timeoutMs: Long): ByteArray?
    @Throws(Exception::class) override fun close()
}

class FlashSession(
    private val reconnect: (Endpoint, Boolean) -> MidiConnection,
    private val report: (AppText, Int) -> Unit,
    private val pause: (Long) -> Unit = { platformPause(it) },
    private val now: () -> Long = { monotonicMillis() },
    private val validate: (Endpoint) -> Unit = {},
) {
    companion object { const val MAX_SESSION_MS = 15 * 60_000L }
    private var sessionDeadline = Long.MAX_VALUE
    private fun checkTime() { check(now() < sessionDeadline) { failed(msg("flash_timeout")) } }

    fun identify(link: MidiConnection): FirmwareIdentity {
        repeat(3) {
            checkTime()
            link.send(Protocol.identityQuery)
            val deadline = minOf(now() + 1200, sessionDeadline)
            while (now() < deadline) {
                val message = link.receive((deadline - now()).coerceAtLeast(1)) ?: break
                Protocol.identity(message)?.let { return it }
            }
        }
        failed(msg("flash_identity_missing"))
    }

    fun flash(image: FirmwarePackage, initial: MidiConnection, expectedCurrent: FirmwareIdentity): FirmwareIdentity {
        var link = initial
        val started = now()
        sessionDeadline = started + MAX_SESSION_MS
        try {
            val current = identify(link)
            check(current.sameAs(expectedCurrent)) { failed(msg("flash_identity_changed")) }
            val serial = link.unitSerial
            InstallPolicy.block(current, image.identity, image.sha256, serial)?.let { failed(it) }
            val smk = SmkRelease.find(image.identity.toString(), image.sha256)
            fun verifyUnit() {
                checkTime()
                validate(link.endpoint)
                if (smk != null) check(!serial.isNullOrBlank() && serial == link.unitSerial) {
                    failed(msg("install_continuity_required"))
                }
            }
            if (smk?.isStock == true) {
                val cap = exchange(link, 49)
                val open = SmkRelease.entries.single { !it.isStock && it.family == smk.family }
                verifyOpen(cap, open)
                verifyUnit()
                val targetTag = smk.buildId.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                val ack = exchange(link, 50, byteArrayOf(1, smk.family.toByte()) +
                    Protocol.little(image.logical.size.toLong(), 4) + targetTag)
                check(ack.contentEquals(byteArrayOf(0))) { failed(msg("flash_stage_unexpected")) }
            }
            var twoPassLoader = current.isLoader && current.version == "900"
            if (!current.isLoader) {
                report(msg("flash_stage_verify"), -1)
                serve(link, image, Protocol.VERIFIED, 15_000, started)
                pause(3000)
                val previous = link.endpoint
                link.close()
                checkTime()
                link = reconnect(previous, true)
                checkTime()
                verifyUnit()
                val loader = identify(link)
                val allowed = if (smk == null) loader.isLoader && loader.baseModel == image.identity.model else
                    loader.toString() in setOf("ota-FM-1_015", "ota-$current", "ota-SMK37${smk.buildId.take(16)}") ||
                        loader.isLoader && loader.reportedModel in setOf(current.instrumentModel, InstrumentModel.SMK37_PRO)
                check(allowed) { failed(msg("flash_stage_unexpected")) }
                twoPassLoader = loader.version == "900"
            }
            // A directly connected loader may validate and request the image twice (MBOOT).
            // Bytes served are not evidence of bytes written in that mode.
            report(msg(if (twoPassLoader) "flash_stage_verify" else "flash_stage_write"), if (twoPassLoader) -1 else 0)
            serve(link, image, Protocol.FINISHED, 180_000, started, twoPassLoader)
            pause(1500)
            val previous = link.endpoint
            link.close()
            checkTime()
            link = reconnect(previous, false)
            checkTime()
            verifyUnit()
            val installed = identify(link)
            check(installed.sameAs(image.identity)) {
                failed(msg("flash_identity_mismatch", installed, image.identity))
            }
            if (smk?.isStock == true) restoreFactory(link, checkNotNull(image.factoryResource), installed)
            else if (smk != null) {
                verifyOpen(exchange(link, 49), smk)
                SmkOpenFiles(link, now, pause, ::verifyUnit).sampleSize()
            }
            verifyUnit()
            report(msg("flash_completed", installed), 100)
            return installed
        } finally {
            link.close()
        }
    }

    private fun exchange(link: MidiConnection, command: Int, body: ByteArray = byteArrayOf(), reply: Int = command): ByteArray {
        checkTime()
        validate(link.endpoint)
        link.send(Protocol.frame(command, body))
        val deadline = minOf(now() + 2000, sessionDeadline)
        while (now() < deadline) {
            val packet = link.receive((deadline - now()).coerceAtLeast(1)) ?: break
            Protocol.payload(packet, reply)?.let { return it }
        }
        failed(msg("flash_timeout"))
    }

    private fun verifyOpen(cap: ByteArray, release: SmkRelease) {
        check(cap.size == 47 && cap.copyOfRange(0, 4).decodeToString() == "FMC1" &&
            cap[4] == 1.toByte() && cap[5] == release.family.toByte() && cap[6] == 0.toByte() &&
            cap[7] == 1.toByte() && Protocol.uint(cap, 8, 2) == 512L && Protocol.uint(cap, 10, 4) == 1048576L &&
            cap.copyOfRange(14, 46).contentEquals(release.buildId.chunked(2).map { it.toInt(16).toByte() }.toByteArray()) &&
            cap[46] == 0.toByte()) { failed(msg("smk_open_verification")) }
    }

    fun identifyOpenBuild(link: MidiConnection, expected: FirmwareIdentity): String {
        val current = identify(link)
        check(current.sameAs(expected)) { failed(msg("flash_identity_changed")) }
        val release = SmkRelease.entries.singleOrNull { !it.isStock && it.product == current.toString() }
            ?: failed(msg("install_transition_unsupported"))
        verifyOpen(exchange(link, 49), release)
        return release.buildId
    }

    private fun restoreFactory(link: MidiConnection, resource: ByteArray, installed: FirmwareIdentity) {
        check(FirmwarePackage.sha256(resource) == SmkRelease.FACTORY_HASH && identify(link).sameAs(installed)) {
            failed(msg("smk_usr_verification"))
        }
        report(msg("smk_restore_usr"), -1)
        val region = ByteArray(0xa000) { -1 }.also { resource.copyInto(it) }
        for (offset in region.indices step Protocol.MAX_DATA) {
            val address = 0xf4000 + offset
            val header = byteArrayOf(0) + Protocol.little(address.toLong(), 4) +
                Protocol.little(Protocol.MAX_DATA.toLong(), 3)
            val block = region.copyOfRange(offset, offset + Protocol.MAX_DATA)
            if (offset % 4096 == 0) {
                check(exchange(link, 33, header.copyOf(5), 0).contentEquals(byteArrayOf(0))) {
                    failed(msg("smk_usr_verification"))
                }
            }
            check(exchange(link, 34, header + block, 0).contentEquals(byteArrayOf(0)) &&
                exchange(link, 35, header).contentEquals(header + block)) { failed(msg("smk_usr_verification")) }
        }
        check(identify(link).sameAs(installed)) { failed(msg("smk_usr_verification")) }
    }

    private fun serve(link: MidiConnection, image: FirmwarePackage, terminal: Long, idleMs: Long, started: Long, indeterminate: Boolean = false) {
        checkTime()
        validate(link.endpoint)
        link.send(Protocol.upgrade)
        pause(2000)
        var lastRequest = now()
        val covered = if (terminal == Protocol.FINISHED && !indeterminate) BooleanArray(image.logical.size) else null
        var coveredBytes = 0
        var requests = 0
        var lastPercent = -1
        while (now() - lastRequest < idleMs && now() - started < MAX_SESSION_MS) {
            val message = link.receive(500) ?: continue
            val request = Protocol.request(message) ?: continue
            if (request.address == Protocol.VERIFIED || request.address == Protocol.FINISHED) {
                check(request.address == terminal && request.length == 8 && request.flashType == 0 && requests > 0) {
                    failed(msg("flash_stage_unexpected"))
                }
                validate(link.endpoint)
                link.send(Protocol.response(request, "success\u0000".encodeToByteArray()))
                return
            }
            check(request.length in 1..Protocol.MAX_DATA && request.address <= image.logical.size &&
                request.address + request.length <= image.logical.size) { failed(msg("flash_out_of_bounds")) }
            val start = request.address.toInt()
            pause(10)
            validate(link.endpoint)
            link.send(Protocol.response(request, image.logical.copyOfRange(start, start + request.length)))
            requests++
            if (covered != null) {
                val end = start + request.length
                for (index in start until end) {
                    if (!covered[index]) { covered[index] = true; coveredBytes++ }
                }
                val percent = (coveredBytes * 100L / image.logical.size).toInt().coerceAtMost(99)
                if (percent != lastPercent) {
                    lastPercent = percent
                    report(msg("flash_progress", percent), percent)
                }
            }
            lastRequest = now()
        }
        failed(msg("flash_timeout"))
    }
}
