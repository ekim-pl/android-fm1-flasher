package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

fun flashChipForJedec(id: Long?) = when (id) {
    0x856014L -> FlashChip.OLD
    0xB36014L -> FlashChip.NEW
    else -> FlashChip.UNKNOWN
}

enum class InspectionSource { MIDI, MBOOT, ROM }

/** Session-local display evidence. This type has no conversion to an install or recovery request. */
@ConsistentCopyVisibility
data class DeviceReading internal constructor(
    val time: Long, val source: InspectionSource,
    val owner: String?, val endpoint: Endpoint?, val alias: String?,
    val firmware: FirmwareIdentity?, val declared: FlashChip,
    val jedec: Long? = null, val capacity: Int? = null, val loader: String? = null,
    val current: Boolean = true, val midiTime: Long? = null,
) {
    val detected get() = flashChipForJedec(jedec)
    val conflict get() = detected != FlashChip.UNKNOWN && declared != FlashChip.UNKNOWN && declared != detected
    val sectors get() = if (capacity == FlashLayout.SIZE) FlashLayout.SIZE / FlashLayout.SECTOR else null

    fun forDisplay(device: FleetDevice?): DeviceReading = when {
        !current || owner == null -> this
        device == null || device.id != owner || device.endpoint != endpoint -> copy(current = false)
        else -> copy(declared = device.chip, alias = device.displayAlias)
    }

    /** Do not serialize the device, transport address, status text or exception messages. */
    fun report(version: String?, ios: Boolean): String {
        val safeVersion = version?.takeIf { it.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+(-nightly[.][0-9]+)?")) }
        val model = firmware?.instrumentModel?.productName
        val product = firmware?.takeIf { model != null && !it.isLoader &&
            it.version.matches(Regex("[0-9]{1,16}|OFFICIAL_OPEN|COMMUNITY_[0-9]{1,16}")) }?.toString()
        val document = buildJsonObject {
            put("schema", 1)
            put("appVersion", safeVersion)
            put("platform", if (ios) "iOS" else "Android")
            put("readAt", time)
            midiTime?.let { put("midiReadAt", it) }
            put("current", current)
            put("source", source.name)
            put("model", model)
            put("firmware", product)
            put("identity", when {
                firmware == null -> "NOT_READ"
                firmware.isLoader -> "LOADER"
                product == null -> "UNRECOGNIZED"
                else -> "REPORTED"
            })
            jedec?.let { put("jedec", FlashLayout.hex(it)) }
            capacity?.takeIf { it > 0 }?.let { put("capacityBytes", it) }
            loader?.takeIf { it.matches(Regex("[0-9]{1,3}([.][0-9]{1,3}){0,2}")) }?.let { put("loader", it) }
            if (source != InspectionSource.ROM) put("selectedChip", declared.name)
            if (jedec != null) put("detectedChip", detected.name)
            putJsonArray("diagnostics") {
                if (!current) add("STALE_SESSION")
                if (conflict) add("CHIP_CONFLICT")
                if (jedec != null && detected == FlashChip.UNKNOWN) add("UNKNOWN_JEDEC")
                if (capacity != null && sectors == null) add("UNSUPPORTED_CAPACITY")
                if (firmware?.isLoader == true && model == null) add("AMBIGUOUS_LOADER")
            }
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), document)
    }
}

data class InspectionLog(val readings: List<DeviceReading> = emptyList()) {
    private fun expire(predicate: (DeviceReading) -> Boolean): InspectionLog {
        if (readings.none { it.current && predicate(it) }) return this
        return InspectionLog(readings.map { if (it.current && predicate(it)) it.copy(current = false) else it })
    }

    fun disconnected() = expire { true }
    fun clearRom() = expire { it.source == InspectionSource.ROM }
    fun clearMemory() = expire { it.source != InspectionSource.MIDI }
    fun forget(port: Endpoint) = expire { it.endpoint == port }
    fun retain(ports: List<Endpoint>) = expire { it.endpoint != null && it.endpoint !in ports }

    private fun record(item: DeviceReading): InspectionLog {
        val past = expire { it.endpoint == item.endpoint || item.owner != null && item.owner == it.owner }
        return InspectionLog(listOf(item) + past.readings.take(15))
    }

    fun midi(device: FleetDevice, time: Long = epochMillis()): InspectionLog {
        val port = device.endpoint ?: return this
        val identity = device.identity ?: return forget(port)
        return record(DeviceReading(time, InspectionSource.MIDI, device.id, port, device.displayAlias,
            identity, device.chip, midiTime = time))
    }

    fun memory(info: DeviceDiagnostics, device: FleetDevice?, time: Long = epochMillis()): InspectionLog {
        val rom = info.transport == "ROM"
        val owner = device?.takeIf { !rom && it.endpoint != null }
        if (!rom && (info.transport != "MIDI" || owner == null)) return clearMemory()
        val previous = readings.firstOrNull {
            it.current && it.owner == owner?.id && it.endpoint == owner?.endpoint && it.firmware == owner?.identity
        }
        return clearMemory().record(DeviceReading(time, if (rom) InspectionSource.ROM else InspectionSource.MBOOT,
            owner?.id, owner?.endpoint, owner?.displayAlias, owner?.identity, owner?.chip ?: FlashChip.UNKNOWN,
            info.flashId, info.capacity, info.loader, midiTime = previous?.midiTime))
    }
}
