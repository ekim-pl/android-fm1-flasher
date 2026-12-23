package pl.ekim.fm1_flasher

import java.io.InputStream
import java.util.zip.ZipInputStream
import org.json.JSONObject

internal object BackupImport {
    private const val META_LIMIT = 16384
    fun bounded(stream: InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            require(out.size().toLong() + count <= limit) { "Import exceeds size limit" }
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }
    // A repaired import is a new record. The original archive is never overwritten.
    fun repair(sidecar: ByteArray, store: RecoveryStore): RecoveryBackup {
        require(sidecar.size <= META_LIMIT)
        val meta = JSONObject(sidecar.toString(Charsets.UTF_8))
        val hash = meta.getString("sha256")
        val previous = store.list().firstOrNull { !it.dataOnly && it.flashId == 0L && it.sha256.equals(hash, true) }
        require(previous != null && meta.has("flash")) { "Linux JSON • no matching BIN with missing JEDEC" }
        require(previous.chipKey == -1 || meta.optString("chip key").removePrefix("0x").toIntOrNull(16) == previous.chipKey) {
            "Linux JSON • chip key differs"
        }
        require(previous.diagnostics.uid == null || previous.diagnostics.uid.equals(meta.optString("unit id"), true)) {
            "Linux JSON • UID differs"
        }
        return read(store.load(previous), sidecar, store)
    }

    fun read(raw: ByteArray, sidecar: ByteArray?, store: RecoveryStore): RecoveryBackup {
        var image = raw; var metadata = sidecar
        var dataOnly = false
        require(raw.size <= Recovery.FLASH_SIZE + 65536)
        if (raw.take(2) == listOf(0x50.toByte(), 0x4B.toByte())) {
            require(sidecar == null)
            val entries = mutableMapOf<String, ByteArray>()
            ZipInputStream(raw.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory && entry.name in setOf("full-flash-before.bin", "user-data.bin", "backup.json", "result.json") && entry.name !in entries) { "Unexpected or duplicate archive entry" }
                    entries[entry.name] = bounded(zip, if (entry.name.endsWith(".bin")) Recovery.FLASH_SIZE else META_LIMIT)
                    zip.closeEntry()
                }
            }
            dataOnly = "user-data.bin" in entries
            require(!dataOnly || "full-flash-before.bin" !in entries) { "Ambiguous backup payload" }
            image = checkNotNull(entries[if (dataOnly) "user-data.bin" else "full-flash-before.bin"]) { "Backup image missing" }
            metadata = checkNotNull(entries["backup.json"]) { "Backup metadata missing" }
        }
        require(if (dataOnly) image.size in UserDataBackup.MIN_SIZE..UserDataBackup.MAX_SIZE else image.size == Recovery.FLASH_SIZE) { "Invalid backup size" }
        val meta = metadata?.also { require(it.size <= META_LIMIT) }?.let { JSONObject(it.toString(Charsets.UTF_8)) }
        // A digest authenticates neither completion nor the state of interrupted sectors.
        if (meta?.optString("firmware")?.trim().equals("partial", ignoreCase = true) ||
            meta?.optString("app")?.trim()?.startsWith("UNVERIFIED", ignoreCase = true) == true) {
            invalid(msg("backup_partial"))
        }
        val expected = meta?.optString("sha256").orEmpty()
        if (expected.isNotEmpty()) require(expected.matches(Regex("[0-9a-fA-F]{64}")) && FirmwarePackage.sha256(image).equals(expected, true)) { "Backup checksum mismatch" }
        fun numeric(unknown: Long, vararg names: String): Long {
            if (meta == null) return unknown
            val values = names.filter(meta::has).map { field ->
                val value = meta.get(field).toString()
                val parsed = when {
                    value.matches(Regex("0[xX][0-9a-fA-F]+( [(](?:old|new)[)])?")) ->
                        value.substringBefore(' ').drop(2).toLongOrNull(16)
                    else -> value.toLongOrNull()
                }
                requireNotNull(parsed) { "JSON • invalid $field" }
            }.distinct()
            require(values.size <= 1) { "JSON • conflicting ${names.first()}" }
            return values.firstOrNull() ?: unknown
        }
        if (dataOnly) require(meta?.optInt("schema") == 3 && expected.isNotEmpty())
        else if (meta?.has("schema") == true) require(meta.getInt("schema") in 1..2)
        if (meta?.has("size") == true) require(meta.getInt("size") == image.size)
        val id = numeric(0, "flashId", "flash chip", "flash")
        val keyValue = numeric(-1, "chipKey", "chip key")
        require(id in 0..0xFFFFFF && keyValue in -1..65535)
        val key = keyValue.toInt()
        if (!dataOnly && meta?.has("bootHash") == true) require(meta.getString("bootHash") == FirmwarePackage.sha256(image.copyOfRange(0, Recovery.START))) { "Boot backup checksum mismatch" }
        val uid = listOf("uid", "unit id").mapNotNull { name ->
            val value = meta?.optString(name)?.lowercase() ?: return@mapNotNull null
            if (value in listOf("", "–", "—", "0000000000000000", "ffffffffffffffff")) return@mapNotNull null
            require(value.matches(Regex("[0-9a-f]{16}"))) { "JSON • invalid $name" }
            value
        }.distinct().also { require(it.size <= 1) { "JSON • conflicting UID" } }.firstOrNull()
        if (meta?.has("flash") == true) {
            require(id > 0 && key >= 0 && expected.isNotEmpty()) { "Linux JSON • flash, chip key and SHA-256 required" }
        }
        val transport = meta?.optString("transport")?.takeIf { it in setOf("MIDI", "ROM") } ?: "IMPORT"
        val loader = meta?.optString("loader")?.takeIf(String::isNotBlank)
        val firmware = FirmwareIdentity.fromProduct(meta?.optString("reportedFirmware").orEmpty())
        return store.save(image, id, key, DeviceDiagnostics(id, key, Recovery.FLASH_SIZE, uid, loader, transport),
            expected.isNotEmpty() && (meta?.optBoolean("verified", true) == true), dataOnly, firmware)
    }
}
