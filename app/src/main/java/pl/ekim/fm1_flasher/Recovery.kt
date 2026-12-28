package pl.ekim.fm1_flasher

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject

interface RecoveryFlash {
    val flashId: Long
    val chipKey: Int
    fun read(address: Int, length: Int): ByteArray
    fun eraseSector(address: Int)
    fun programSector(address: Int, data: ByteArray)
}

data class RecoveryBackup(val id: String, val sha256: String, val flashId: Long, val chipKey: Int, val bootHash: String,
    val diagnostics: DeviceDiagnostics = DeviceDiagnostics(flashId, chipKey, Recovery.FLASH_SIZE),
    val verified: Boolean = true, val dataOnly: Boolean = false, val firmware: FirmwareIdentity? = null,
    val firmwareLabel: String? = null) {
    val exportStem get() = backupExportStem(id, firmwareLabel ?: firmware?.toString(), dataOnly)
    val imageName get() = if (dataOnly) "user-data.bin" else "full-flash-before.bin"
}
data class RecoveryPlan(
    val token: String, val backup: RecoveryBackup, val deviceName: String, val deviceId: Int,
    val packageId: String, val packageHash: String, val changedSectors: Int,
)

/** Deliberately limited to the hash-pinned stock V15 application region. No bootloader writes. */
object Recovery {
    const val FLASH_SIZE = 0x100000
    const val SECTOR_SIZE = 0x1000
    const val START = 0x4000
    const val END = 0x93000
    const val V15_PACKAGE = "db1642b2b6fa5c2cccb11ffd13878068bb28601678d3644049f99dc40e7edb8a"
    const val V15_REGION = "6edf3c37fb5bbbc33607c89375ee024d5477c17914d72221c8c68e58a8255686"
    private val knownBoots = setOf(
        "d9f43191777656de01c7bed4f9e9ba2e34e94832c5d2ed02c3fc7ab7a6d9bd67",
        "8f5228c2d6ea2068838ef4916f946bea877d14b07e6cfca49e41957f4c7b234f",
    )
    fun knownBoot(hash: String) = hash in knownBoots
    fun eligible(entry: CatalogEntry?) = entry?.sha256 == V15_PACKAGE && entry.product == "FM-1_015"
    fun checkSector(address: Int) {
        require(address >= START && address <= END - SECTOR_SIZE && address % SECTOR_SIZE == 0) {
            invalid(msg(R.string.recovery_protected))
        }
    }
    fun checkDevice(flash: RecoveryFlash) {
        check(flash.flashId in setOf(0x856014L, 0xB36014L) && flash.chipKey == 0x980F) {
            failed(msg(R.string.recovery_unknown_device))
        }
    }
    internal val operations = RecoveryOperations(V15_PACKAGE, V15_REGION, FirmwareIdentity("FM-1", "015"), knownBoots)
    fun region(image: FirmwarePackage) = operations.region(image)
    fun readAll(flash: RecoveryFlash, progress: (Int) -> Unit): ByteArray {
        val bytes = ByteArray(FLASH_SIZE)
        for (address in 0 until FLASH_SIZE step SECTOR_SIZE) {
            val block = flash.read(address, SECTOR_SIZE)
            check(block.size == SECTOR_SIZE) { failed(msg(R.string.recovery_short_read)) }
            block.copyInto(bytes, address)
            progress((address + SECTOR_SIZE) * 100 / FLASH_SIZE)
        }
        return bytes
    }
    fun backup(flash: RecoveryFlash, store: RecoveryStore, report: (AppText, Int) -> Unit): RecoveryBackup =
        store.save(readVerified(flash, report), flash.flashId, flash.chipKey, (flash as? UsbBootConnection)?.diagnostics)

    internal fun readVerified(flash: RecoveryFlash, report: (AppText, Int) -> Unit): ByteArray {
        if (flash.flashId != 0xEB6014L || flash.chipKey != 0x980F) checkDevice(flash)
        val first = readAll(flash) { report(msg(R.string.recovery_read_first), it) }
        val second = readAll(flash) { report(msg(R.string.recovery_read_second), it) }
        check(first.contentEquals(second)) { failed(msg(R.string.recovery_reads_differ)) }
        return first
    }
    internal fun changedSectors(before: ByteArray, region: ByteArray): List<Int> {
        require(before.size == FLASH_SIZE && region.size == END - START)
        return (START until END step SECTOR_SIZE).filter { address ->
            (0 until SECTOR_SIZE).any { before[address + it] != region[address - START + it] }
        }
    }
    fun plan(backup: RecoveryBackup, store: RecoveryStore, image: FirmwarePackage,
             deviceName: String, deviceId: Int, packageId: String) =
        operations.plan(backup, store, image, deviceName, deviceId, packageId)

    fun restore(flash: RecoveryFlash, store: RecoveryStore, plan: RecoveryPlan, image: FirmwarePackage,
                report: (AppText, Int) -> Unit) = operations.restore(flash, store, plan, image, report)

    internal fun writeAndVerify(flash: RecoveryFlash, before: ByteArray, firmware: ByteArray,
                                sectors: List<Int>, report: (AppText, Int) -> Unit) {
        require(before.size == FLASH_SIZE && firmware.size == END - START)
        sectors.forEach(::checkSector)
        sectors.forEachIndexed { index, address ->
            val bytes = firmware.copyOfRange(address - START, address - START + SECTOR_SIZE)
            report(msg(R.string.recovery_writing, index + 1, sectors.size), index * 100 / sectors.size)
            flash.eraseSector(address)
            flash.programSector(address, bytes)
            check(flash.read(address, SECTOR_SIZE).contentEquals(bytes)) { failed(msg(R.string.recovery_verify_failed)) }
        }
        val expected = before.copyOf().also { firmware.copyInto(it, START) }
        val final = readAll(flash) { report(msg(R.string.recovery_verifying), it) }
        check(final.contentEquals(expected)) { failed(msg(R.string.recovery_verify_failed)) }
    }
}

/** Internal engine shared by the pinned production policy and deterministic JVM tests. */
internal class RecoveryOperations(
    private val packageHash: String,
    private val regionHash: String,
    private val identity: FirmwareIdentity,
    private val knownBoots: Set<String>,
) {
    fun region(image: FirmwarePackage): ByteArray {
        require(image.sha256 == packageHash && image.identity == identity && image.flashImage.size >= Recovery.END) {
            invalid(msg(R.string.recovery_v15_only))
        }
        val bytes = image.flashImage.copyOfRange(Recovery.START, Recovery.END)
        require(FirmwarePackage.sha256(bytes) == regionHash) { invalid(msg(R.string.recovery_v15_only)) }
        return bytes
    }
    fun plan(backup: RecoveryBackup, store: RecoveryStore, image: FirmwarePackage,
             deviceName: String, deviceId: Int, packageId: String): RecoveryPlan {
        check(knownBoots.contains(backup.bootHash)) { failed(msg(R.string.recovery_unknown_boot)) }
        val before = store.loadForWrite(backup)
        check(backup.flashId != 0xEB6014L && !FlashLayout.hasSmkEvidence(before, backup.chipKey)) { failed(msg(R.string.recovery_unknown_device)) }
        return RecoveryPlan(UUID.randomUUID().toString(), backup, deviceName, deviceId, packageId, image.sha256,
            Recovery.changedSectors(before, region(image)).size)
    }
    fun restore(flash: RecoveryFlash, store: RecoveryStore, plan: RecoveryPlan, image: FirmwarePackage,
                report: (AppText, Int) -> Unit) {
        Recovery.checkDevice(flash)
        check(flash.flashId == plan.backup.flashId && flash.chipKey == plan.backup.chipKey &&
            image.sha256 == plan.packageHash && knownBoots.contains(plan.backup.bootHash)) { failed(msg(R.string.recovery_changed)) }
        val before = store.loadForWrite(plan.backup)
        check(!FlashLayout.hasSmkEvidence(before, flash.chipKey)) { failed(msg(R.string.recovery_unknown_device)) }
        val firmware = region(image)
        val current = Recovery.readAll(flash) { report(msg(R.string.recovery_recheck), it) }
        check(current.contentEquals(before)) { failed(msg(R.string.recovery_changed)) }
        // The plan and complete backup are revalidated before the first destructive command.
        val sectors = Recovery.changedSectors(before, firmware)
        check(sectors.size == plan.changedSectors) { failed(msg(R.string.recovery_changed)) }
        store.loadForWrite(plan.backup)
        store.result(plan.backup, "writing", plan.packageHash)
        try {
            Recovery.writeAndVerify(flash, before, firmware, sectors, report)
            store.result(plan.backup, "verified; boot not checked", plan.packageHash)
        } catch (failure: Exception) {
            runCatching { store.result(plan.backup, "failed; write may be incomplete", plan.packageHash) }
            throw failure
        }
    }

}

/** Backups survive process death; verified bytes and metadata are synced before a plan can be used. */
class RecoveryStore(private val root: File, private val available: (File) -> Long = { it.usableSpace }) {
    private fun directory(id: String): File {
        require(Regex("[0-9a-f-]{36}").matches(id))
        return File(root, id)
    }
    private fun durable(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { it.write(bytes); it.fd.sync() }
    }
    fun save(bytes: ByteArray, flashId: Long, chipKey: Int, diagnostics: DeviceDiagnostics? = null, verified: Boolean = true, dataOnly: Boolean = false,
             firmware: FirmwareIdentity? = null): RecoveryBackup {
        require(if (dataOnly) bytes.size in UserDataBackup.MIN_SIZE..UserDataBackup.MAX_SIZE &&
            diagnostics?.uid != null && verified else bytes.size == Recovery.FLASH_SIZE)
        val label = if (!dataOnly && chipKey >= 0) RomBoard.detect(bytes, chipKey, flashId).firmware else null
        val backup = RecoveryBackup(UUID.randomUUID().toString(), FirmwarePackage.sha256(bytes), flashId, chipKey,
            if (dataOnly) "" else FirmwarePackage.sha256(bytes.copyOfRange(0, Recovery.START)),
            diagnostics ?: DeviceDiagnostics(flashId, chipKey, Recovery.FLASH_SIZE), verified, dataOnly, firmware, label)
        val dir = directory(backup.id)
        check(root.isDirectory || root.mkdirs()) { "Backup • cannot create storage" }
        check(available(root) >= bytes.size + 65536L) { "Backup • insufficient free space" }
        check(dir.mkdir()) { "Backup • cannot create directory" }
        durable(File(dir, backup.imageName), bytes)
        val metadata = JSONObject().put("id", backup.id).put("sha256", backup.sha256)
            .put("flashId", flashId).put("chipKey", chipKey).put("bootHash", backup.bootHash)
            .put("createdAt", System.currentTimeMillis()).put("size", bytes.size).put("schema", if (dataOnly) 3 else 2)
            .put("uid", backup.diagnostics.uid).put("loader", backup.diagnostics.loader)
            .put("transport", backup.diagnostics.transport).put("verified", verified)
            .put("reportedFirmware", firmware?.toString()).put("firmwareLabel", label)
            .put("mbootKind", diagnostics?.mbootKind?.name).put("mbootFlags", diagnostics?.mbootFlags ?: 0)
        durable(File(dir, "backup.json.pending"), metadata.toString(2).toByteArray())
        check(File(dir, "backup.json.pending").renameTo(File(dir, "backup.json")))
        check(list().singleOrNull { it.id == backup.id } == backup) { "Backup • manifest read-back failed" }
        load(backup)
        // Persist directory entries too, before any destructive plan can use the backup.
        for (directory in listOf(dir, root)) {
            val descriptor = android.system.Os.open(directory.absolutePath, android.system.OsConstants.O_RDONLY, 0)
            try { android.system.Os.fsync(descriptor) } finally { android.system.Os.close(descriptor) }
        }
        return backup
    }
    fun list(): List<RecoveryBackup> = root.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.lastModified() }
        ?.mapNotNull { dir -> runCatching {
            val file = File(dir, "backup.json")
            require(file.length() in 1..16384)
            val meta = JSONObject(file.readText())
            val schema = meta.optInt("schema", 1)
            require(schema in 1..3)
            val size = meta.optInt("size", Recovery.FLASH_SIZE)
            require(if (schema == 3) size in UserDataBackup.MIN_SIZE..UserDataBackup.MAX_SIZE else size == Recovery.FLASH_SIZE)
            RecoveryBackup(dir.name, meta.getString("sha256"), meta.getLong("flashId"), meta.getInt("chipKey"), meta.getString("bootHash"),
                DeviceDiagnostics(meta.getLong("flashId"), meta.getInt("chipKey"), Recovery.FLASH_SIZE,
                    meta.optString("uid").takeIf { it.matches(Regex("[0-9a-f]{16}")) && it != "0000000000000000" && it != "ffffffffffffffff" },
                    meta.optString("loader").takeIf { it.isNotBlank() }, meta.optString("transport", "ROM"),
                    meta.optString("mbootKind").takeIf { it.isNotBlank() }?.let(MbootKind::valueOf),
                    meta.optInt("mbootFlags")), meta.optBoolean("verified", true), schema == 3,
                FirmwareIdentity.fromProduct(meta.optString("reportedFirmware")),
                meta.optString("firmwareLabel").takeIf { it.isNotBlank() }).also {
                require(File(dir, it.imageName).length() == size.toLong())
            }
        }.getOrNull() }.orEmpty()
    fun loadForWrite(backup: RecoveryBackup): ByteArray {
        check(backup.verified && list().singleOrNull { it.id == backup.id } == backup) {
            failed(msg(R.string.recovery_backup_corrupt))
        }
        return load(backup)
    }

    fun load(backup: RecoveryBackup): ByteArray {
        val file = File(directory(backup.id), backup.imageName)
        val length = file.length()
        check(if (backup.dataOnly) length in UserDataBackup.MIN_SIZE.toLong()..UserDataBackup.MAX_SIZE.toLong()
            else length == Recovery.FLASH_SIZE.toLong()) { failed(msg(R.string.recovery_backup_corrupt)) }
        val bytes = file.readBytes()
        check(FirmwarePackage.sha256(bytes) == backup.sha256 &&
            (backup.dataOnly || FirmwarePackage.sha256(bytes.copyOfRange(0, Recovery.START)) == backup.bootHash)) { failed(msg(R.string.recovery_backup_corrupt)) }
        return bytes
    }
    fun result(backup: RecoveryBackup, status: String, packageHash: String) {
        val json = JSONObject().put("status", status).put("packageSha256", packageHash).put("updatedAt", System.currentTimeMillis())
        LocalLibrary.atomicWrite(File(directory(backup.id), "result.json"), json.toString(2).toByteArray())
    }
    fun linuxPair(backup: RecoveryBackup): Pair<ByteArray, ByteArray> {
        require(!backup.dataOnly && backup.verified && backup.flashId > 0 && backup.chipKey >= 0) {
            "Linux export • a verified full image with JEDEC and chip key is required"
        }
        val json = JSONObject().put("flash", FlashLayout.hex(backup.flashId))
            .put("chip key", FlashLayout.hex(backup.chipKey.toLong(), 4))
            .put("unit id", backup.diagnostics.uid ?: "–").put("sha256", backup.sha256)
            .put("firmware", backup.firmwareLabel ?: backup.firmware?.toString())
            .put("tool", "Android FM-1 Flasher")
        return load(backup) to json.toString(2).toByteArray()
    }

    fun export(backup: RecoveryBackup, output: OutputStream) {
        check(list().singleOrNull { it.id == backup.id } == backup) { failed(msg("recovery_backup_corrupt")) }
        val payload = load(backup)
        val files = linkedMapOf(backup.imageName to payload)
        for (name in listOf("backup.json", "result.json")) {
            val file = File(directory(backup.id), name)
            if (name == "result.json" && !file.exists()) continue
            files[name] = file.inputStream().use { BackupImport.bounded(it, 16384) }
        }
        check(JSONObject(files.getValue("backup.json").decodeToString()).getString("sha256") == backup.sha256) {
            failed(msg("recovery_backup_corrupt"))
        }
        ZipOutputStream(output).use { zip ->
            for ((name, bytes) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }
}
