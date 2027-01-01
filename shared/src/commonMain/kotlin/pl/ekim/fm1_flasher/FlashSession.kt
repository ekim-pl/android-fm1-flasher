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
    override fun close()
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

    /** A shared 901 product ID is insufficient to select the SHRUB editor. */
    fun probeShrub(link: MidiConnection, identity: FirmwareIdentity): String? {
        if (!FirmwareSounds.SHRUB.candidate(identity)) return null
        return ShrubTransfer(link, now, { validate(link.endpoint) }) {}.probe()?.version
    }

    var soundResult: SoundTransferResult? = null
        private set

    private fun installedIdentity(link: MidiConnection, expected: FirmwareIdentity): FirmwareIdentity {
        val short = identify(link)
        // Felucca firmware may report just three version digits to the standard query.
        if (short.model != "FM-1" || short.version.length != 3 || expected.version.length <= 3 ||
            !expected.toString().startsWith(short.toString())) return short
        val full = exchange(link, 0x11, byteArrayOf(1))
        return Protocol.identity(Protocol.frame(0x11, full)) ?: failed(msg("flash_identity_missing"))
    }

    // This path never requests an upgrade, opens a loader, or reconnects to another port.
    // The caller owns the link and closes it even when the preflight fails.
    fun sendBanks(link: MidiConnection, request: BankTransferRequest, sounds: ByteArray?,
                  backup: ((ByteArray) -> Unit)? = null): SoundTransferResult {
        sessionDeadline = now() + MAX_SESSION_MS
        val custom = request.custom
        if (custom == null) request.bank.verify(requireNotNull(sounds)) else require(sounds == null)
        verifyBankTarget(link, request)
        fun validatePort() {
            checkTime()
            validate(link.endpoint)
        }
        if (custom == null) return transferSounds(link, request.bank, checkNotNull(sounds), request.options, ::validatePort)
        val progress = { percent: Int -> report(msg("firmware_sounds_sending"), percent) }
        progress(0)
        return when (request.bank) {
            FirmwareSounds.JR106 -> Jr106Transfer(link, now, ::validatePort, progress).install(custom, requireNotNull(backup))
            FirmwareSounds.JPT8 -> Jpt8Transfer(link, now, ::validatePort, progress).install(custom, requireNotNull(backup))
            FirmwareSounds.SHRUB -> ShrubTransfer(link, now, ::validatePort, progress).install(custom, requireNotNull(backup))
            FirmwareSounds.INFEKT -> InfektTransfer(link, now, ::validatePort, progress).install(custom)
            FirmwareSounds.SUPER16 -> DanZaiTransfer(link, now, ::validatePort, progress)
                .sendSuper16(checkNotNull(custom.file.samples))
            FirmwareSounds.BANG_BANG, FirmwareSounds.BANG_BANG_203 -> error("Unsupported bank")
        }
    }

    fun readBanks(link: MidiConnection, request: BankReadRequest): BankBackup {
        sessionDeadline = now() + MAX_SESSION_MS
        check(request.validSelection()) { failed(msg("fleet_plan_changed")) }
        verifyBankDevice(link, request.device, request.bank)
        fun validatePort() {
            checkTime()
            validate(link.endpoint)
        }
        val progress = { percent: Int -> report(msg("banks_reading"), percent) }
        progress(0)
        val data = when (request.bank) {
            FirmwareSounds.INFEKT -> InfektTransfer(link, now, ::validatePort, progress).read(request.infektBanks)
            FirmwareSounds.JR106 -> Jr106Transfer(link, now, ::validatePort, progress).read()
            FirmwareSounds.JPT8 -> Jpt8Transfer(link, now, ::validatePort, progress).read()
            FirmwareSounds.SHRUB -> ShrubTransfer(link, now, ::validatePort, progress).read()
            FirmwareSounds.SUPER16 -> DanZaiTransfer(link, now, ::validatePort, progress).readSuper16()
            FirmwareSounds.BANG_BANG, FirmwareSounds.BANG_BANG_203 -> error("Unsupported bank")
        }
        validatePort()
        return BankBackup(request, data)
    }

    internal fun verifyBankTarget(link: MidiConnection, request: BankTransferRequest) {
        check(request.validSelection()) { failed(msg("fleet_plan_changed")) }
        verifyBankDevice(link, request.device, request.bank)
    }

    fun liveSession(link: MidiConnection, device: FleetDevice, bank: FirmwareSounds): LiveSession {
        require(!bank.installationOnly)
        verifyBankDevice(link, device, bank)
        return LiveSession(bank, link, now) { validate(link.endpoint) }
    }

    private fun verifyBankDevice(link: MidiConnection, device: FleetDevice, bank: FirmwareSounds) {
        check(link.endpoint == device.endpoint && bank.candidate(device.identity)) {
            failed(msg("fleet_plan_changed"))
        }
        validate(link.endpoint)
        check(device.serial == null || device.serial == link.unitSerial) { failed(msg("fleet_serial_changed")) }
        val expected = if (bank.smkEditor) checkNotNull(device.identity)
            else checkNotNull(FirmwareIdentity.fromProduct(bank.product))
        val actual = installedIdentity(link, expected)
        check(actual == expected) { failed(msg("banks_version_mismatch", actual, expected)) }
    }

    private fun transferSounds(link: MidiConnection, bank: FirmwareSounds, sounds: ByteArray,
                               options: Set<SoundOption>, verify: () -> Unit): SoundTransferResult {
        val progress = { percent: Int -> report(msg("firmware_sounds_sending"), percent) }
        progress(0)
        return when (bank) {
            FirmwareSounds.SHRUB, FirmwareSounds.JPT8, FirmwareSounds.JR106 -> error("No installation sound pack")
            FirmwareSounds.SUPER16 -> DanZaiTransfer(link, now, verify, progress).sendSuper16(sounds)
            FirmwareSounds.BANG_BANG, FirmwareSounds.BANG_BANG_203 -> DanZaiTransfer(link, now, verify, progress).sendVocals(sounds)
            FirmwareSounds.INFEKT -> InfektTransfer(link, now, verify, progress).install(sounds, options)
        }
    }

    fun flash(image: FirmwarePackage, initial: MidiConnection, expectedCurrent: FirmwareIdentity,
              sounds: ByteArray? = null, options: Set<SoundOption> = emptySet(),
              recovery: RecoveryRequest? = null): FirmwareIdentity {
        soundResult = null
        var link = initial
        val started = now()
        sessionDeadline = started + MAX_SESSION_MS
        try {
            check((sounds == null) == options.isEmpty()) { failed(msg("firmware_sounds_invalid")) }
            val bank = sounds?.let {
                val match = FirmwareSounds.forFirmware(image.sha256)
                check(match != null && match.product == image.identity.toString() &&
                    match.options.containsAll(options)) { failed(msg("firmware_sounds_invalid")) }
                match.verify(it)
                match
            }
            val current = identify(link)
            check(current.sameAs(expectedCurrent)) { failed(msg("flash_identity_changed")) }
            val serial = link.unitSerial
            recovery?.checkSession(link, current, image)
            InstallPolicy.block(current, image.identity, image.sha256, serial, recovery != null)?.let { failed(it) }
            image.requireMidiPlan(current)
            val openTag = Fm1Open.targetTag(image.identity, image.sha256)
            val smk = SmkRelease.find(image.identity.toString(), image.sha256)
            val synth = SmkSynth.find(image.identity.toString(), image.sha256)
            fun verifyUnit() {
                checkTime()
                validate(link.endpoint)
                if (smk != null || synth != null) check(!serial.isNullOrBlank() && serial == link.unitSerial) {
                    failed(msg("install_continuity_required"))
                }
            }
            if (current.isFm1Open) {
                val build = Fm1Open.capability(exchange(link, 49))
                val tag = checkNotNull(openTag).hexToByteArray()
                check(!build.contentEquals(tag)) { failed(msg("smart_open_same")) }
                val ack = exchange(link, 50, byteArrayOf(1, 7) + Protocol.little(image.logical.size.toLong(), 4) + tag)
                check(ack.contentEquals(byteArrayOf(0))) { failed(msg("smart_open_refused")) }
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
                serve(link, image, Protocol.VERIFIED, 15_000, started, verifying = current)
                pause(3000)
                val previous = link.endpoint
                link.close()
                checkTime()
                link = reconnect(previous, true)
                checkTime()
                verifyUnit()
                val loader = identify(link)
                val allowed = when {
                    synth != null -> loader.toString() == "ota-${synth.product}"
                    smk != null -> loader.toString() in setOf("ota-FM-1_015", "ota-$current", "ota-SMK37${smk.buildId.take(16)}") ||
                        loader.isLoader && loader.reportedModel in setOf(current.instrumentModel, InstrumentModel.SMK37_PRO)
                    current.isFm1Open -> loader.toString() == "ota-FM-1_015" ||
                        loader == FirmwareIdentity("ota-FM1C", checkNotNull(openTag).take(16))
                    else -> loader.isLoader && loader.baseModel == image.identity.model
                }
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
            val installed = installedIdentity(link, image.identity)
            check(installed.sameAs(image.identity)) {
                failed(msg("flash_identity_mismatch", installed, image.identity))
            }
            if (image.identity.isFm1Open && openTag != null) {
                val build = Fm1Open.capability(exchange(link, 49))
                check(build.contentEquals(openTag.hexToByteArray())) { failed(msg("smart_open_build")) }
            }
            if (smk?.isStock == true) restoreFactory(link, checkNotNull(image.factoryResource), installed)
            else if (smk != null) {
                verifyOpen(exchange(link, 49), smk)
                SmkOpenFiles(link, now, pause, ::verifyUnit).sampleSize()
            }
            verifyUnit()
            if (bank != null) {
                soundResult = try {
                    transferSounds(link, bank, sounds, options, ::verifyUnit)
                } catch (_: Exception) {
                    // The device already confirmed the firmware before this separate write.
                    SoundTransferResult.FAILED
                }
            }
            report(soundResult?.let { msg(it.key) } ?: msg("flash_completed", installed), 100)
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

    private fun serve(link: MidiConnection, image: FirmwarePackage, terminal: Long, idleMs: Long, started: Long,
                      indeterminate: Boolean = false, verifying: FirmwareIdentity? = null) {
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
        if (verifying != null && now() - lastRequest >= idleMs) {
            checkTime()
            validate(link.endpoint)
            image.smartFlash?.refusal(verifying, requests)?.let { failed(it) }
        }
        failed(msg("flash_timeout"))
    }
}
