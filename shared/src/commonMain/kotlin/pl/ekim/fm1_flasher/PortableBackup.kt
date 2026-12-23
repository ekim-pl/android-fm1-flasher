package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

fun backupExportStem(id: String, firmware: String?, dataOnly: Boolean = false): String {
    val kind = if (dataOnly) "user-data" else "backup"
    val label = firmware.orEmpty().replace(Regex("[^A-Za-z0-9._+]+"), "-").take(96).trim('.', '-')
    return listOfNotNull("fm1", kind, label.ifEmpty { null }, id).joinToString("-")
}

class PortableBackup(val hash: String, val archive: ByteArray, val analysis: FlashLayout.Analysis, val filename: String)

/** Read-only MBOOT backup. The caller must revalidate the selected port before sharing. */
fun MbootClient.backup(
    info: DeviceDiagnostics,
    firmware: FirmwareIdentity?,
    active: () -> Boolean,
    progress: (Int) -> Unit,
    clock: () -> Long = ::monotonicMillis,
): PortableBackup {
    require(info.capacity == FlashLayout.SIZE && info.flashId in 0..0xFFFFFFL && info.transport == "MIDI")
    val deadline = clock() + 12 * 60_000
    fun checkSession() {
        check(active() && clock() < deadline) { failed(msg("flash_interrupted")) }
    }
    val image = ByteArray(FlashLayout.SIZE)
    var last = -1
    repeat(2) { pass ->
        for (at in image.indices step 512) {
            checkSession()
            val block = read(at, 512)
            if (pass == 0) block.copyInto(image, at)
            else check(block.indices.all { block[it] == image[at + it] }) { failed(msg("recovery_backup_corrupt")) }
            val percent = (pass * image.size + at + block.size) * 99 / (2 * image.size)
            if (percent != last) { last = percent; progress(percent) }
        }
    }
    checkSession()
    check(crc32(0, image.size) == (StoredArchive.crc(image).toLong() and 0xffffffffL)) { failed(msg("recovery_backup_corrupt")) }
    checkSession()
    check(identify() == info) { failed(msg("flash_identity_changed")) }
    val hash = FirmwarePackage.sha256(image)
    val reported = FlashLayout.stockSmkFirmware(image) ?: firmware?.takeUnless { it.isLoader }
    val label = RomBoard.detect(image, info.chipKey, info.flashId).firmware ?: reported?.toString()
    val manifest = buildJsonObject {
        put("schema", 2)
        put("sha256", hash)
        put("bootHash", FirmwarePackage.sha256(image.copyOfRange(0, FlashLayout.BOOT_END)))
        put("size", image.size)
        put("createdAt", epochMillis())
        put("verified", true)
        put("flashId", info.flashId)
        put("chipKey", info.chipKey)
        put("transport", info.transport)
        info.uid?.let { put("uid", it) }
        info.loader?.let { put("loader", it) }
        info.mbootKind?.let { put("mbootKind", it.name) }
        put("mbootFlags", info.mbootFlags)
        label?.let { put("firmwareLabel", it) }
        reported?.let { put("reportedFirmware", it.toString()) }
    }
    val zip = StoredArchive.encode(mapOf("full-flash-before.bin" to image, "backup.json" to manifest.toString().encodeToByteArray()))
    val analysis = FlashLayout.analyze(image, info.chipKey)
    checkSession()
    return PortableBackup(hash, zip, analysis, backupExportStem(hash.take(12), label) + ".zip")
}
