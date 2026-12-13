package pl.ekim.fm1_flasher

// Objective-C reserves nil for failure in throwing Swift implementations.
// Box legitimate absence (missing file, timeout or cancellation) separately.
class IosBytes(val value: ByteArray?)
class IosSize(val value: Long?)
class IosSelection(val value: PickedFile?)

interface IosStorage {
    @Throws(Exception::class) fun readFile(path: String, limit: Int): IosBytes
    @Throws(Exception::class) fun fileSize(path: String): IosSize
    @Throws(Exception::class) fun write(path: String, bytes: ByteArray)
    @Throws(Exception::class) fun remove(path: String)
    @Throws(Exception::class) fun list(path: String): List<String>
}

class IosStorageAdapter(private val storage: IosStorage) : AppStorage {
    override fun read(path: String, limit: Int) = storage.readFile(path, limit).value
    override fun size(path: String) = storage.fileSize(path).value
    override fun write(path: String, bytes: ByteArray) = storage.write(path, bytes)
    override fun remove(path: String) = storage.remove(path)
    override fun list(path: String) = storage.list(path)
}

interface IosMidi {
    val endpoint: Endpoint
    @Throws(Exception::class) fun send(bytes: ByteArray)
    @Throws(Exception::class) fun receivePacket(timeoutMs: Long): IosBytes
    fun close()
}

class IosMidiAdapter(private val connection: IosMidi) : MidiConnection {
    override val endpoint get() = connection.endpoint
    override fun send(bytes: ByteArray) = connection.send(bytes)
    override fun receive(timeoutMs: Long) = connection.receivePacket(timeoutMs).value
    override fun close() = connection.close()
}

interface IosFileHost : AppHost {
    @Throws(Exception::class) fun pickFile(extensions: List<String>, limit: Int): IosSelection
    @Throws(Exception::class) fun exportFile(name: String, data: ByteArray)
}

class IosHostAdapter(private val host: IosFileHost) : AppHost by host, PortableFiles {
    override fun pick(extensions: List<String>, limit: Int) = host.pickFile(extensions, limit).value
    override fun exportFile(name: String, data: ByteArray) = host.exportFile(name, data)
}
