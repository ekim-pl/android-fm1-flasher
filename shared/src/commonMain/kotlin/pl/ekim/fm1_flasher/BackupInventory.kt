package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

enum class BackupKind(val label: String) {
    FULL("bm_full"), DATA("bm_data"), OPEN("bm_open"), SOUND("bm_sound"), DX7("bm_dx7"), UNKNOWN("bm_unknown")
}

enum class BackupHealth(val label: String) {
    MATCH("bm_match"), BASELINE("bm_baseline"), CORRUPT("bm_corrupt"),
    METADATA("bm_metadata"), SIZE("bm_size"), MISSING("bm_missing")
}

/** Read-only evidence. Never pass an inventory row as authority for a device write. */
data class BackupItem(
    val id: String, val kind: BackupKind, val title: String, val size: Long, val health: BackupHealth,
    val hash: String = "", val created: Long = 0, val source: String = "",
    val verified: Boolean = false, val files: List<String> = emptyList(),
    val uid: String? = null, val flashId: Long = 0, val external: Boolean = false,
) {
    val valid get() = health == BackupHealth.MATCH || health == BackupHealth.BASELINE
    fun evidence(info: DeviceDiagnostics?): String = when {
        !valid -> "bm_blocked"
        external || kind !in listOf(BackupKind.FULL, BackupKind.DATA) -> "bm_separate"
        !verified || flashId <= 0 -> "bm_unconfirmed"
        info == null -> "bm_connect"
        info.flashId != flashId || uid != null && info.uid != null && uid != info.uid -> "bm_different"
        uid == null || info.uid == null -> "bm_unconfirmed"
        else -> "bm_same"
    }
}

fun BankRef.inventory(ok: Boolean) = BackupItem(id, BackupKind.DX7, name, Dx7Bank.SIZE.toLong(),
    if (ok) BackupHealth.MATCH else BackupHealth.CORRUPT, sha256, created, "DX7 · 32", files = listOf("SYX"))

fun PortableBanks.inventory(): List<BackupItem> {
    val snapshot = view()
    return snapshot.local.map { it.inventory(it.id in snapshot.voices) }
}

private const val FULL = "full-flash-before.bin"
private const val DATA = "user-data.bin"
private const val META = "backup.json"
private val openLimits = mapOf("workspace.fm1" to 1..4280, "samples.fm1s" to 1..466944) +
    BankSlot.entries.associate { "DX7-$it.syx" to Dx7Bank.SIZE..Dx7Bank.SIZE }

/** Files selected outside the app stay external. A digest alone never establishes provenance. */
fun inspectBackup(file: PickedFile): BackupItem {
    val raw = file.data
    val name = file.name.substringAfterLast('/').takeLast(160)
    if (name.endsWith(".bin", true)) {
        require(raw.size == FlashLayout.SIZE)
        return BackupItem("external", BackupKind.FULL, name, raw.size.toLong(), BackupHealth.BASELINE,
            FirmwarePackage.sha256(raw), source = "BIN", files = listOf(name), external = true)
    }
    require(name.endsWith(".zip", true) && raw.size <= FlashLayout.SIZE + 65536)
    val limits = mapOf(FULL to FlashLayout.SIZE..FlashLayout.SIZE, DATA to UserDataBackup.MIN_SIZE..UserDataBackup.MAX_SIZE,
        META to 1..16384, "result.json" to 1..16384) + openLimits
    val files = StoredArchive.decode(raw, limits, setOf(META), FlashLayout.SIZE + 32768)
    val meta = parseObject(files.getValue(META).decodeToString(throwOnInvalidSequence = true), 16384)
    val contents = files.keys - META
    if (contents == openLimits.keys) {
        require(meta.number("schema") == 1L && FirmwareIdentity.fromProduct(meta.string("firmware"))?.isSmkOpen == true)
        val hashes = meta.array("files").map { it.jsonObject }
        require(hashes.size == contents.size && hashes.map { it.string("name") }.toSet() == contents)
        hashes.forEach { require(FirmwarePackage.sha256(files.getValue(it.string("name"))) == it.string("sha256")) }
        return BackupItem("external", BackupKind.OPEN, name, raw.size.toLong(), BackupHealth.MATCH,
            FirmwarePackage.sha256(raw), source = listOf(meta.string("firmware"), meta.string("build").take(100)).joinToString(" · "),
            files = files.keys.toList(), external = true)
    }
    val payload = (contents - "result.json").single()
    require(payload == DATA || payload == FULL)
    val bytes = files.getValue(payload)
    val hash = FirmwarePackage.sha256(bytes)
    require(hash.equals(meta.string("sha256"), true))
    if ("size" in meta) require(meta.number("size") == bytes.size.toLong())
    if ("schema" in meta) require(if (payload == DATA) meta.number("schema") == 3L else meta.number("schema") in 1L..2L)
    if (payload == FULL && "bootHash" in meta) require(meta.string("bootHash").equals(
        FirmwarePackage.sha256(bytes.copyOf(FlashLayout.BOOT_END)), true))
    return BackupItem("external", if (payload == FULL) BackupKind.FULL else BackupKind.DATA,
        name, bytes.size.toLong(), BackupHealth.MATCH, hash,
        source = listOfNotNull("ZIP", meta.optional("transport")?.take(24), meta.optional("firmwareLabel")?.take(100)).joinToString(" · "),
        files = files.keys.toList(), external = true)
}
