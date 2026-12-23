package pl.ekim.fm1_flasher

enum class FlashOperation { MBOOT, MBOOT_3, STOCK_BOOT, FIRMWARE, RESTORE, RESTORE_BOOT, RESTORE_DATA }

data class RestoreImpact(val knownUid: Boolean, val sameUnit: Boolean, val factoryChanges: List<IntRange>)

/** Owns its bytes: a preview cannot be changed after validation. */
class FlashWritePlan private constructor(
    val operation: FlashOperation, before: ByteArray, target: ByteArray, val diagnostics: DeviceDiagnostics,
    val inputHash: String, val layoutChanges: Boolean, ranges: List<IntRange>,
    val resources: List<ResourceImpact> = emptyList(), val restore: RestoreImpact? = null,
    val modelChange: Pair<String, String>? = null,
) {
    private val permitted = ranges.toList()
    val allowedRanges get() = permitted.toList()
    private val bytes = target.copyOf()
    val beforeHash = FirmwarePackage.sha256(before)
    val targetHash = FirmwarePackage.sha256(bytes)
    val changedSectors get() = changes.toList()
    private val changes: List<Int> = (0 until FlashLayout.SIZE step FlashLayout.SECTOR).filter { a ->
        (a until a + FlashLayout.SECTOR).any { before[it] != bytes[it] }
    }
    fun targetImage() = bytes.copyOf()
    fun checkSector(address: Int) {
        require(address % FlashLayout.SECTOR == 0 && address in changes)
        require(permitted.any { address in it && address + FlashLayout.SECTOR - 1 in it }) { "Protected flash sector" }
    }
    init { changes.forEach(::checkSector) }

    companion object {
        const val STOCK_V15 = "db1642b2b6fa5c2cccb11ffd13878068bb28601678d3644049f99dc40e7edb8a"
        const val SMK_MBOOT_HASH = "29e4df85df53bb8dc9b9e85e245cd1cda7a83e87604ec7de3d3c4ae4d8ed44d8"
        private const val SMK_STOCK_BOOT_HASH = "730e54f0a439f58d147be4364ad21e19566945ada9d3a7bbc8371dce5068d3ef"
        private fun restoreSmkStock(
            operation: FlashOperation, before: ByteArray, info: DeviceDiagnostics, input: ByteArray, inputHash: String, backupInfo: DeviceDiagnostics?,
        ): FlashWritePlan {
            require(info.flashId in setOf(0xEB6014L, 0x856014L, 0xB36014L)) { "Unsupported hardware" }
            require(input.size == FlashLayout.SIZE && info.uid != null && backupInfo?.uid == info.uid &&
                backupInfo.flashId == info.flashId && backupInfo.chipKey == info.chipKey && backupInfo.capacity == info.capacity) {
                "Backup device identity is missing or different"
            }
            val savedFirmware = requireNotNull(FlashLayout.stockSmkFirmware(input)) { "A pinned SMK-37 V016 image is required" }
            for (range in listOf(0xc1000 until 0xc2000, FlashLayout.FACTORY until FlashLayout.SIZE)) {
                require(range.all { input[it] == before[it] }) { "Factory data differs" }
            }
            FlashLayout.checkBoot(before)
            val liveFirmware = FlashLayout.stockSmkFirmware(before)
            val compatibleDamagedApp = liveFirmware == null &&
                runCatching { FlashLayout.checkApp(before, info.chipKey) }.isFailure &&
                (FlashLayout.BOOT_END until 0x4120).all { before[it] == input[it] } &&
                FirmwarePackage.sha256(before.copyOfRange(0xf4000, 0xf4000 + 37382)) == SmkRelease.FACTORY_HASH &&
                (0xf4000 + 37382 until 0xfe000).all { before[it] == (-1).toByte() }
            require(liveFirmware == savedFirmware || compatibleDamagedApp) { "SMK-37 variant or V016 layout differs" }
            // PRCT and VM, then USRFLASH. The boot, BTIF, calibration, factory USR and key/MAC stay untouched.
            val ranges = mutableListOf(FlashLayout.BOOT_END until 0xc0000, 0xc2000 until 0xeb000)
            if (operation == FlashOperation.RESTORE_BOOT) {
                FlashLayout.checkBoot(input)
                require(FirmwarePackage.sha256(FlashLayout.storedBoot(input)) in setOf(SMK_STOCK_BOOT_HASH, SMK_MBOOT_HASH)) {
                    "Unsupported SMK-37 backup bootloader"
                }
                fun keyRecord(image: ByteArray): ByteArray {
                    val config = FlashLayout.bootTable(image).single { it.name == "isd_config.ini" }
                    return image.copyOfRange(config.address, config.address + 34)
                }
                require(keyRecord(before).contentEquals(keyRecord(input))) { "Boot chip-key record differs" }
                ranges += 0 until FlashLayout.BOOT_END
            }
            val target = before.copyOf()
            for (range in ranges) input.copyInto(target, range.first, range.first, range.last + 1)
            return FlashWritePlan(operation, before, target, info, inputHash, false, ranges)
                .also { it.changedSectors.forEach(it::checkSector) }
        }

        private fun validate(before: ByteArray, info: DeviceDiagnostics, input: ByteArray, hash: String) {
            require(before.size == FlashLayout.SIZE && info.capacity == FlashLayout.SIZE) { "ROM • expected 1 MiB" }
            require(info.chipKey == 0x980F) { "ROM • unsupported chip key" }
            require(info.flashId in setOf(0x856014L, 0xB36014L, 0xEB6014L)) { "ROM • unsupported JEDEC" }
            require(FirmwarePackage.sha256(input) == hash) { "ROM • input SHA-256 changed" }
        }

        /** Full M-Flasher restore. The older restricted stock recovery remains a separate contract. */
        fun fullRestore(before: ByteArray, info: DeviceDiagnostics, input: ByteArray, hash: String,
                        source: DeviceDiagnostics, keepBoot: Boolean = false, manual: RomBoard? = null): FlashWritePlan {
            validate(before, info, input, hash)
            require(input.size == FlashLayout.SIZE && source.capacity == info.capacity &&
                source.chipKey == info.chipKey && source.flashId in setOf(0x856014L, 0xB36014L, 0xEB6014L)) {
                "Restore • check image size, JEDEC and chip key in JSON"
            }
            val board = RomBoard.detect(before, info.chipKey, info.flashId).resolve(manual)
            val saved = RomBoard.detect(input, info.chipKey).board
            require(saved == null || saved == board) { "Restore • incompatible backup board" }
            val factory = board.factory(before)
            val known = source.uid != null && info.uid != null
            val same = if (known) source.uid == info.uid else factory.all { range ->
                range.all { before[it] == input[it] } || range.all { before[it] == (-1).toByte() }
            }
            val ranges = mutableListOf<IntRange>()
            var start = if (keepBoot) FlashLayout.BOOT_END else 0
            if (!same) for (range in factory) {
                if (start < range.first) ranges += start until range.first
                start = range.last + 1
            }
            if (start < before.size) ranges += start until before.size
            val target = before.copyOf()
            for (range in ranges) input.copyInto(target, range.first, range.first, range.last + 1)
            val op = if (keepBoot) FlashOperation.RESTORE else FlashOperation.RESTORE_BOOT
            return FlashWritePlan(op, before, target, info, hash, false, ranges,
                restore = RestoreImpact(known, same, factory.filter { r -> r.any { before[it] != target[it] } }))
        }

        fun bootloader(before: ByteArray, info: DeviceDiagnostics, input: ByteArray, hash: String,
                       manual: RomBoard? = null): FlashWritePlan {
            validate(before, info, input, hash)
            val board = RomBoard.detect(before, info.chipKey, info.flashId).resolve(manual)
            val identity = FlashLayout.bootIdentity(input)
            require(identity == null || identity.first == board.tag) { "Bootloader • incompatible board" }
            val area = FlashLayout.buildBoot(before, input)
            val target = before.copyOf().also { area.copyInto(it) }
            return FlashWritePlan(FlashOperation.MBOOT_3, before, target, info, hash, false, listOf(0 until FlashLayout.BOOT_END))
        }

        fun create(operation: FlashOperation, before: ByteArray, info: DeviceDiagnostics,
                   input: ByteArray, inputHash: String, backupInfo: DeviceDiagnostics? = null,
                   manual: RomBoard? = null): FlashWritePlan {
            validate(before, info, input, inputHash)
            if (operation == FlashOperation.FIRMWARE || operation == FlashOperation.STOCK_BOOT) {
                val report = RomBoard.detect(before, info.chipKey, info.flashId)
                val board = report.resolve(manual)
                val pkg = FirmwarePackage.parseRom(input, inputHash)
                if (operation == FlashOperation.STOCK_BOOT) {
                    require(pkg.identity.model in board.models) { "Bootloader • incompatible package" }
                    FlashLayout.checkApp(pkg.flashImage, info.chipKey)
                    FlashLayout.checkBoot(pkg.flashImage)
                    val tag = FlashLayout.bootIdentity(FlashLayout.storedBoot(pkg.flashImage))?.first
                    require(tag == null || tag == board.tag) { "Bootloader • incompatible board" }
                    val target = before.copyOf()
                    pkg.flashImage.copyInto(target, 0, 0, FlashLayout.BOOT_END)
                    return FlashWritePlan(operation, before, target, info, inputHash, false, listOf(0 until FlashLayout.BOOT_END))
                }
                val rom = RomFirmware(before, info.chipKey, board, pkg)
                val change = report.models.takeIf { models -> models.any { it != pkg.identity.model } }
                    ?.let { it.joinToString(", ") to pkg.identity.model }
                return FlashWritePlan(operation, before, rom.target, info, inputHash, rom.layoutChanges, rom.allowed,
                    rom.impacts, modelChange = change)
            }
            if (operation == FlashOperation.RESTORE_DATA && FlashLayout.stockSmkFirmware(before) != null) {
                require(info.flashId in setOf(0xEB6014L, 0x856014L, 0xB36014L) && info.uid != null &&
                    backupInfo?.uid == info.uid && backupInfo.flashId == info.flashId &&
                    backupInfo.chipKey == info.chipKey && backupInfo.capacity == info.capacity) {
                    "Backup device identity is missing or different"
                }
                val target = before.copyOf()
                val ranges = UserDataBackup.restore(before, info.chipKey, input, target)
                return FlashWritePlan(operation, before, target, info, inputHash, false, ranges)
                    .also { it.changedSectors.forEach(it::checkSector) }
            }
            if (operation == FlashOperation.MBOOT_3 && FlashLayout.stockSmkFirmware(before) != null) {
                require(info.flashId in setOf(0xEB6014L, 0x856014L, 0xB36014L) && info.uid != null) { "Unsupported hardware or missing device UID" }
                require(inputHash == SMK_MBOOT_HASH) { "A pinned SMK-37 bootloader is required" }
                FlashLayout.checkBoot(before)
                val target = before.copyOf()
                FlashLayout.installBoot(before, input, "smk37" to "3.0-cd3eecf").copyInto(target)
                return FlashWritePlan(operation, before, target, info, inputHash, false, listOf(0 until FlashLayout.BOOT_END))
                    .also { it.changedSectors.forEach(it::checkSector) }
            }
            if (operation in setOf(FlashOperation.RESTORE, FlashOperation.RESTORE_BOOT) &&
                FlashLayout.hasSmkEvidence(before, info.chipKey)) {
                return restoreSmkStock(operation, before, info, input, inputHash, backupInfo)
            }
            require(info.flashId in setOf(0x856014L, 0xB36014L)) { "Unsupported hardware" }
            val analysis = FlashLayout.analyze(before, info.chipKey)
            require(analysis.fm1Evidence && analysis.layoutValid) { "Insufficient FM-1 evidence" }
            val target = before.copyOf()
            var dataRanges = listOf(0 until FlashLayout.BOOT_END)
            when (operation) {
                FlashOperation.MBOOT -> FlashLayout.installBoot(before, input).copyInto(target)
                FlashOperation.MBOOT_3 -> FlashLayout.installBoot(before, input, "fm1" to "3.0-cd3eecf").copyInto(target)
                FlashOperation.STOCK_BOOT, FlashOperation.FIRMWARE -> error("Handled above")
                FlashOperation.RESTORE_DATA -> {
                    require(info.uid != null && backupInfo?.uid == info.uid &&
                        backupInfo.flashId == info.flashId && backupInfo.chipKey == info.chipKey &&
                        backupInfo.capacity == info.capacity) { "Backup device identity is missing or different" }
                    dataRanges = UserDataBackup.restore(before, info.chipKey, input, target)
                }
                FlashOperation.RESTORE, FlashOperation.RESTORE_BOOT -> {
                    require(input.size == FlashLayout.SIZE && info.uid != null && backupInfo?.uid == info.uid &&
                        backupInfo.flashId == info.flashId && backupInfo.chipKey == info.chipKey && backupInfo.capacity == info.capacity) { "Backup device identity is missing or different" }
                    require(input.copyOfRange(FlashLayout.FACTORY, FlashLayout.SIZE).contentEquals(before.copyOfRange(FlashLayout.FACTORY, FlashLayout.SIZE))) { "Factory data differs" }
                    val saved = FlashLayout.analyze(input, info.chipKey)
                    require(saved.fm1Evidence && saved.layoutValid && saved.appValid) { "Backup firmware is invalid" }
                    if (operation == FlashOperation.RESTORE_BOOT) FlashLayout.checkBoot(input)
                    else require(analysis.bootValid) { "Retained bootloader is damaged" }
                    val start = if (operation == FlashOperation.RESTORE_BOOT) 0 else FlashLayout.BOOT_END
                    dataRanges = listOf(start until FlashLayout.FACTORY)
                    input.copyInto(target, start, start, FlashLayout.FACTORY)
                }
            }
            val next = FlashLayout.analyze(target, info.chipKey)
            val result = FlashWritePlan(operation, before, target, info, inputHash, analysis.regions != next.regions, dataRanges)
            result.changedSectors.forEach(result::checkSector)
            require(before.copyOfRange(FlashLayout.FACTORY, FlashLayout.SIZE).contentEquals(target.copyOfRange(FlashLayout.FACTORY, FlashLayout.SIZE)))
            return result
        }
    }
}
