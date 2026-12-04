package pl.ekim.fm1_flasher

import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

internal object OpenBackupArchive {
    private val files = mapOf(
        "workspace.fm1" to 4280, "DX7-A.syx" to 4104, "DX7-B.syx" to 4104,
        "DX7-C.syx" to 4104, "DX7-D.syx" to 4104, "samples.fm1s" to 466944,
    )

    fun write(data: Map<String, ByteArray>, firmware: FirmwareIdentity, build: String, output: OutputStream) {
        require(data.keys == files.keys)
        val metadata = JSONObject().put("schema", 1).put("firmware", firmware.toString())
            .put("build", build).put("transport", "USB MIDI").put("projectIncludesAudio", false)
            .put("scope", "Current workspace, DX7 A–D, sample bank")
            .put("sampleRestoreMaxBytesForV01", 446464)
            .put("files", JSONArray(data.map { (name, bytes) ->
                val format = when {
                    name.endsWith(".fm1") -> "FM1P v${bytes[4]}"
                    name.endsWith(".fm1s") -> "FM1S v1"
                    else -> "DX7 32-voice bulk dump"
                }
                JSONObject().put("name", name).put("format", format).put("sha256", FirmwarePackage.sha256(bytes))
            }))
        ZipOutputStream(output).use { zip ->
            for ((name, bytes) in data + ("backup.json" to metadata.toString(2).encodeToByteArray())) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    fun read(input: InputStream, firmware: FirmwareIdentity, build: String): Map<String, ByteArray> {
        val raw = BackupImport.bounded(input, 540_000)
        val data = mutableMapOf<String, ByteArray>()
        ZipInputStream(raw.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val limit = if (entry.name == "backup.json") 16384 else files[entry.name]
                require(limit != null && !entry.isDirectory && entry.name !in data) { invalid(msg("smk_file_unavailable")) }
                data[entry.name] = BackupImport.bounded(zip, limit)
                zip.closeEntry()
            }
        }
        val manifest = JSONObject(requireNotNull(data.remove("backup.json")).decodeToString())
        require(data.keys == files.keys && manifest.getInt("schema") == 1 &&
            manifest.getString("firmware") == firmware.toString() && manifest.getString("build") == build) {
            invalid(msg("smk_file_unavailable"))
        }
        val entries = manifest.getJSONArray("files")
        require(entries.length() == files.size)
        val hashes = (0 until entries.length()).associate { i ->
            entries.getJSONObject(i).let { it.getString("name") to it.getString("sha256") }
        }
        require(hashes.keys == files.keys && data.all { (name, bytes) -> FirmwarePackage.sha256(bytes) == hashes[name] }) {
            invalid(msg("package_hash_mismatch"))
        }
        return data
    }
}
