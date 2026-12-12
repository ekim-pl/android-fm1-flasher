package pl.ekim.fm1_flasher

/** Called only with a session-bound, validated plan by FlasherService. */
internal object DeviceToolsWriter {
    fun apply(flash: RecoveryFlash, info: DeviceDiagnostics, before: ByteArray, plan: FlashWritePlan,
              report: (Int) -> Unit = {}, validate: () -> Unit = {}, beforeErase: () -> Unit = {}) {
        require(info == plan.diagnostics && flash.flashId == info.flashId && flash.chipKey == info.chipKey) { "ROM • device identity changed" }
        require(FirmwarePackage.sha256(before) == plan.beforeHash) { "ROM • baseline SHA-256 changed" }
        val target = plan.targetImage()
        require(FirmwarePackage.sha256(target) == plan.targetHash) { "ROM • target SHA-256 changed" }
        val changes = plan.changedSectors
        changes.forEach(plan::checkSector)
        validate()
        check(Recovery.readAll(flash) {}.contentEquals(before)) { "Flash changed after preview" }
        if (changes.isEmpty()) return
        beforeErase()
        for ((index, address) in changes.withIndex()) {
            val bytes = target.copyOfRange(address, address + Recovery.SECTOR_SIZE)
            for (attempt in 1..2) {
                validate()
                flash.eraseSector(address)
                flash.programSector(address, bytes)
                val read = flash.read(address, bytes.size)
                check(read.size == bytes.size) { "Verify • short sector read" }
                if (read.contentEquals(bytes)) break
                check(attempt == 1) { "Verify • mismatch after retry at ${FlashLayout.hex(address.toLong())}" }
            }
            report((index + 1) * 100 / changes.size)
        }
        validate()
        check(Recovery.readAll(flash) {}.contentEquals(target)) { "Full flash verification failed" }
    }
}
