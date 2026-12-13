package pl.ekim.fm1_flasher

import android.content.Context
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.CRC32
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A single versioned snapshot. An interrupted write never replaces the last valid file. */
internal class PanelProfileStore(
    dir: File,
    private val replace: (File, File) -> Unit = { source, target ->
        Files.move(source.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    },
) : PanelProfiles {
    constructor(context: Context) : this(context.filesDir)

    private val file = File(dir, "panel-profiles-v1")
    private companion object { val lock = Any() }

    override suspend fun load() = withContext(Dispatchers.IO) {
        synchronized(lock) { runCatching { read() }.getOrDefault(emptyList()) }
    }

    override suspend fun save(profile: PanelMidiProfile) = change(profile, true)
    override suspend fun delete(profile: PanelMidiProfile) = change(profile, false)

    private suspend fun change(profile: PanelMidiProfile, save: Boolean) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            runCatching {
                val list = read().filterNot(profile::sameKey).toMutableList()
                if (save) list.add(profile)
                require(list.size <= 256)
                val body = ByteArrayOutputStream()
                DataOutputStream(body).use { out ->
                    out.writeInt(1)
                    out.writeInt(list.size)
                    for (p in list) {
                        listOf(p.model.name,p.firmware,p.version,p.name).forEach(out::writeUTF)
                        out.writeInt(p.bindings.size)
                        for ((id,b) in p.bindings) {
                            out.writeUTF(id.kind.name)
                            out.writeInt(id.index)
                            out.writeUTF(b.type.name)
                            listOf(b.channel,b.number,b.min,b.max).forEach(out::writeInt)
                            out.writeBoolean(b.feedback)
                        }
                    }
                }
                val bytes = body.toByteArray()
                val tmp = File(file.parentFile, file.name + ".tmp")
                try {
                    FileOutputStream(tmp).use { stream ->
                        stream.write(bytes)
                        DataOutputStream(stream).writeLong(CRC32().apply { update(bytes) }.value)
                        stream.fd.sync()
                    }
                    replace(tmp,file)
                } finally { tmp.delete() }
            }.isSuccess
        }
    }

    private fun read(): List<PanelMidiProfile> {
        if (!file.exists()) return emptyList()
        require(file.length() in 16..2_000_000L)
        val bytes = file.readBytes()
        val crc = CRC32().apply { update(bytes,0,bytes.size-8) }.value
        return DataInputStream(bytes.inputStream()).use { input ->
            require(input.readInt() == 1)
            val profiles = List(input.readInt().also { require(it in 0..256) }) {
                val model = InstrumentModel.valueOf(input.readUTF())
                val firmware = input.readUTF()
                val version = input.readUTF()
                val name = input.readUTF()
                val bindings = mutableMapOf<ControlId,PanelBinding>()
                repeat(input.readInt().also { require(it in 0..85) }) {
                    val id = ControlId(PanelKind.valueOf(input.readUTF()), input.readInt())
                    val binding = PanelBinding(MidiType.valueOf(input.readUTF()), input.readInt(),
                        input.readInt(),input.readInt(),input.readInt(),input.readBoolean())
                    require(bindings.put(id,binding) == null)
                }
                PanelMidiProfile(model,firmware,version,name,bindings)
            }
            require(input.readLong() == crc && input.available() == 0)
            profiles
        }
    }
}
