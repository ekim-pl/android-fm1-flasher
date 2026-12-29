package pl.ekim.fm1_flasher

data class BankReadRequest(
    val device: FleetDevice,
    val bank: FirmwareSounds,
    val infektBanks: Set<Int> = emptySet(),
) {
    internal fun validSelection() = when (bank) {
        FirmwareSounds.INFEKT -> infektBanks.isNotEmpty() && infektBanks.all { it in 0..5 }
        FirmwareSounds.SUPER16, FirmwareSounds.SHRUB, FirmwareSounds.JPT8, FirmwareSounds.JR106 -> infektBanks.isEmpty()
        FirmwareSounds.BANG_BANG, FirmwareSounds.BANG_BANG_203 -> false
    }

    fun current(devices: List<FleetDevice>, jobs: List<FlashJob>) =
        validSelection() && device.endpoint != null && devices.singleOrNull { it.id == device.id } == device &&
            bank.candidate(device.identity) &&
            jobs.none { it.deviceId == device.id && it.outcome in listOf(JobOutcome.QUEUED, JobOutcome.RUNNING) }
}

/** Only a complete, importable snapshot can be offered to the document picker. */
class BankBackup internal constructor(request: BankReadRequest, private val data: ByteArray) {
    val deviceName = request.device.displayAlias
    val filename: String
    val count: Int
    val id = FirmwarePackage.sha256(data)
    fun bytes() = data.copyOf()

    init {
        val file = UserBank.parse(data)
        check(file.firmware == request.bank)
        count = file.names.values.sumOf { it.size }
        filename = when (request.bank) {
            FirmwareSounds.INFEKT -> {
                val letters = file.names.keys.sorted().joinToString("") { ('A' + (it - 3)).toString() }
                "InfeKt_Backup_$letters.syx"
            }
            FirmwareSounds.JR106 -> "Jr-106-backup.json"
            FirmwareSounds.JPT8 -> "JPT-8-backup.json"
            FirmwareSounds.SHRUB -> "SHRUB-backup.shrubbank"
            FirmwareSounds.SUPER16 -> "SUPER16-bank.s16bank"
            FirmwareSounds.BANG_BANG, FirmwareSounds.BANG_BANG_203 -> error("Unsupported bank")
        }
    }
}
