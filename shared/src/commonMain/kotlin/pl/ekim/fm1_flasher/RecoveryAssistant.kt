package pl.ekim.fm1_flasher

/** Only the current step is approved. A possible next package is a suggestion, never a queued write. */
data class RecoveryFile(val key: String, val hash: String, val product: String) {
    constructor(entry: CatalogEntry) : this(entry.key, entry.sha256, entry.product)
    fun matches(entry: CatalogEntry) = entry.key == key && entry.sha256 == hash && entry.product == product
}

class RecoveryRequest internal constructor(
    private val device: FleetDevice,
    val first: RecoveryFile,
    val next: RecoveryFile?,
) {
    internal fun matchesDevice(live: FleetDevice) = device == live && live.endpoint != null

    internal fun confirmedOn(live: FleetDevice) = live.id == device.id && live.endpoint != null &&
        (live.chip == FlashChip.UNKNOWN || live.chip == device.chip) &&
        (device.serial == null || live.serial == device.serial) &&
        FirmwareIdentity.fromProduct(first.product)?.let { live.identity?.sameAs(it) } == true

    fun checkTarget(live: FleetDevice, entry: CatalogEntry) {
        check(matchesDevice(live) && first.matches(entry) && live.chip != FlashChip.UNKNOWN) {
            failed(msg("fleet_plan_changed"))
        }
        InstallPolicy.block(live.identity, entry, live.chip, live.serial, recovery = true)?.let { failed(it) }
    }

    /** Recheck both local packages before the first write. The next step gets a fresh review after reboot. */
    fun checkFiles(firstImage: Pair<LocalPackage, FirmwarePackage>, load: (String) -> Pair<LocalPackage, FirmwarePackage>) {
        fun verify(file: RecoveryFile, current: FirmwareIdentity, loaded: Pair<LocalPackage, FirmwarePackage>) {
            val (saved, image) = loaded
            check(file.matches(saved.entry) && file.hash == image.sha256 && file.product == image.identity.toString()) {
                failed(msg("local_package_changed"))
            }
            InstallPolicy.block(current, saved.entry, device.chip, device.serial, recovery = true)?.let { failed(it) }
            image.requireMidiPlan(current, device.oldChipUpdater)
            check(image.smartFlash?.writer != MidiWriter.UNKNOWN) { failed(msg("ra_writer")) }
        }
        verify(first, checkNotNull(device.identity), firstImage)
        next?.let { verify(it, checkNotNull(FirmwareIdentity.fromProduct(first.product)), load(it.key)) }
    }

    internal fun checkSession(link: MidiConnection, current: FirmwareIdentity, image: FirmwarePackage) {
        val port = link.endpoint
        val expected = device.endpoint
        // Core MIDI uses a logical probe endpoint in the fleet and a native path on the link.
        val samePort = expected == port || (port.usbPath.startsWith("coremidi:") &&
            expected == Endpoint(port.id, "probe:${port.id}", port.generation))
        check(samePort && current == device.identity && first.hash == image.sha256 &&
            first.product == image.identity.toString() && device.chip != FlashChip.UNKNOWN &&
            image.smartFlash?.writer != MidiWriter.UNKNOWN) { failed(msg("fleet_plan_changed")) }
    }
}

class RecoveryAdvice internal constructor(
    val hint: String,
    val first: CatalogEntry? = null,
    val next: CatalogEntry? = null,
    val rom: Boolean = false,
    val selectable: Boolean = true,
    private val source: FleetDevice? = null,
) {
    fun approve(device: FleetDevice): RecoveryRequest {
        check(device == source) { failed(msg("fleet_plan_changed")) }
        return RecoveryRequest(device, RecoveryFile(checkNotNull(first)), next?.let(::RecoveryFile))
    }
}

object RecoveryAssistant {
    val refusals = setOf("smart_no_requests", "smart_startup_refusal", "smart_loader_refusal", "smart_size_refusal")
    fun tagged(current: FirmwareIdentity?) = current?.model == "ota-FM1C"
    internal fun matchesTag(current: FirmwareIdentity, target: FirmwareIdentity?, hash: String) =
        tagged(current) && target != null && Fm1Open.targetTag(target, hash)?.take(16) == current.version

    fun suggested(device: FleetDevice, saved: List<CatalogEntry>, last: FlashJob?): CatalogEntry? {
        val current = device.identity ?: return null
        if (tagged(current)) return saved.firstOrNull {
            matchesTag(current, FirmwareIdentity.fromProduct(it.product), it.sha256)
        }
        followUp(device, last, saved)?.let { return it }
        if (last == null || !last.failedOn(device)) return null
        return saved.singleOrNull { it.key == last.packageKey && it.sha256 == last.hash }
    }

    private fun FlashJob.failedOn(device: FleetDevice) = outcome == JobOutcome.UNCONFIRMED &&
        deviceId == device.id && endpoint == device.endpoint && expected == device.identity &&
        (chip == device.chip || device.chip == FlashChip.UNKNOWN)

    fun followUp(device: FleetDevice, last: FlashJob?, saved: List<CatalogEntry>): CatalogEntry? {
        val step = last?.recovery ?: return null
        val next = step.next ?: return null
        if (last.deviceId != device.id || last.outcome != JobOutcome.CONFIRMED || !step.confirmedOn(device) ||
            last.packageKey != step.first.key || last.hash != step.first.hash) return null
        return saved.singleOrNull(next::matches)
    }

    fun plan(device: FleetDevice, target: CatalogEntry?, saved: List<CatalogEntry>, last: FlashJob? = null,
             midi: SmartFlash? = null): RecoveryAdvice {
        val current = device.identity ?: return RecoveryAdvice("ra_identify")
        if (device.endpoint == null) return RecoveryAdvice("ra_identify")
        if (current.isLoader && !tagged(current) && current != FirmwareIdentity("ota-FM-1", "900"))
            return RecoveryAdvice("ra_ambiguous", rom = true, selectable = false)
        if (!tagged(current) && current.instrumentModel != InstrumentModel.FM1 ||
            device.model != null && device.model != InstrumentModel.FM1) return RecoveryAdvice("ra_model", selectable = false)
        if (target == null || target !in saved) {
            if (device.chip == FlashChip.UNKNOWN) return RecoveryAdvice("ra_chip")
            return RecoveryAdvice(if (tagged(current)) "ra_tag" else "ra_choose")
        }
        val destination = FirmwareIdentity.fromProduct(target.product)
        if (destination?.instrumentModel != InstrumentModel.FM1) return RecoveryAdvice("install_model_mismatch")
        val refusal = last?.takeIf { it.failedOn(device) &&
            it.hash == target.sha256 && it.packageKey == target.key }?.phase
        if (!current.isLoader && !current.isFm1Open &&
            (device.chip.allows(target) || target.chip == "unknown" ||
                device.chip == FlashChip.UNKNOWN && target.chip == "old")) {
            if (midi?.writer == MidiWriter.UNKNOWN && SmartFlash.restrictedUpdater(current, device.oldChipUpdater))
                return RecoveryAdvice("smart_loader_rom", rom = true)
            if (refusal == "smart_loader_refusal" || refusal == "smart_startup_refusal")
                return RecoveryAdvice("ra_rom", rom = true)
        }
        // Only a live ROM read can resolve a missing JEDEC when compatibility depends on it.
        if (!current.isLoader && !current.isFm1Open && device.chip == FlashChip.UNKNOWN &&
            (device.needsRomUpdate || target.chip in setOf("old", "unknown")) &&
            target.chip in setOf("old", "new", "unknown")) {
            return RecoveryAdvice("smart_detect_rom", rom = true)
        }
        if (!current.isLoader && (device.needsRomUpdate || refusal == "smart_no_requests") &&
            (device.chip.allows(target) || target.chip == "unknown")) {
            return RecoveryAdvice(if (device.needsRomUpdate) "smart_old_updater" else "smart_no_requests", rom = true)
        }
        if (device.chip == FlashChip.UNKNOWN) return RecoveryAdvice("ra_chip")
        if (!device.chip.allows(target)) return RecoveryAdvice("chip_not_supported")
        if (current.isLoader) {
            if (tagged(current) && !matchesTag(current, destination, target.sha256)) return RecoveryAdvice("ra_tag")
            return RecoveryAdvice("ra_finish", target, source = device)
        }
        val sizeRefusal = refusal == "smart_size_refusal"
        if (sizeRefusal || current.isFm1Open && Fm1Open.targetTag(destination, target.sha256) == null) {
            val stock = saved.filter { entry ->
                val id = FirmwareIdentity.fromProduct(entry.product)
                id != null && id.version in setOf("015", "016") && Fm1Open.targetTag(id, entry.sha256) != null &&
                    !current.sameAs(id) && device.chip.allows(entry) && target.sha256 != entry.sha256 &&
                    (!sizeRefusal || StockFirmware.eligible(entry))
            }.minByOrNull { it.product }
            if (stock == null) return RecoveryAdvice(if (sizeRefusal) "ra_need_v15" else "ra_need_stock", rom = true)
            return RecoveryAdvice("ra_bridge", stock, target, source = device)
        }
        return RecoveryAdvice(if (followUp(device, last, saved) == target) "ra_second" else "ra_direct", target, source = device)
    }
}
