package pl.ekim.fm1_flasher

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import java.io.File

internal fun ContentResolver.writeBankFile(uri: Uri, bytes: ByteArray) {
    checkNotNull(openOutputStream(uri, "wt")).use { it.write(bytes) }
    val saved = checkNotNull(openInputStream(uri)).use { BackupImport.bounded(it, bytes.size) }
    check(saved.contentEquals(bytes))
}

internal class BankController(context: Context, private val protected: () -> Set<String> = { emptySet() }) {
    val library = BankLibrary(File(context.filesDir, "banks"))
    private val repository = BankRepository(library, context.assets.open("dx7-catalog.json").bufferedReader().use { it.readText() })
    private val resolver = context.contentResolver
    fun view() = repository.view()

    fun run(action: BankAction, uri: Uri?, offline: Boolean) {
        val local = library.list().associateBy { it.id }
        fun input() = checkNotNull(resolver.openInputStream(requireNotNull(uri)))
        fun acquire(entry: BankEntry) = local.values.find {
            it.source == entry.key && it.revision == entry.revision && it.sha256 == entry.sha256
        }?.also { library.load(it) } ?: run {
            check(!offline)
            repository.download(entry)
        }
        with(action) {
            when (op) {
                BankOp.RECEIVE, BankOp.ARM, BankOp.CANCEL, BankOp.PLAN, BankOp.CONFIRM, BankOp.DECLARE, BankOp.MANUAL -> error("MIDI")
                BankOp.REFRESH_SOURCE -> {
                    check(!offline)
                    repository.refresh(id)
                }
                BankOp.REMOVE_SOURCE -> repository.remove(id)
                BankOp.EDIT -> {
                    require(edits.size in 1..256 && name.isNotBlank())
                    val copy = BankEditor(library.load(local.getValue(id)))
                    val sources = mutableMapOf<String, Dx7Bank>()
                    edits.forEach { edit ->
                        val src = sources.getOrPut(edit.sourceId) { library.load(local.getValue(edit.sourceId)) }
                        copy.copyVoice(edit.index, src, edit.from)
                    }
                    library.importSyx(copy.current.syx(), name)
                }
                BankOp.IMPORT_FILE -> {
                    val bytes = input().use { BackupImport.bounded(it, 98304) }
                    when (Dx7Bank.importFormat(bytes)) {
                        BankOp.SYX -> library.importSyx(bytes, name)
                        BankOp.PACKED -> library.importSet(Dx7Bank.splitPacked128(bytes), name)
                        BankOp.ZIP -> BankArchive(library).importSet(bytes.inputStream())
                        else -> error("Invalid DX7 file")
                    }
                }
                BankOp.SYX -> library.importSyx(input().use { it.readNBytes(4105) }, name)
                BankOp.PACKED -> library.importSet(Dx7Bank.splitPacked128(input().use { it.readNBytes(16385) }), name)
                BankOp.ZIP -> input().use { BankArchive(library).importSet(it) }
                BankOp.EXPORT -> {
                    val bytes = library.load(local.getValue(id)).syx()
                    resolver.writeBankFile(requireNotNull(uri), bytes)
                }
                BankOp.EXPORT_SET -> {
                    val set = library.sets().single { it.id == id }
                    val bytes = java.io.ByteArrayOutputStream()
                    BankArchive(library).exportSet(set, bytes)
                    resolver.writeBankFile(requireNotNull(uri), bytes.toByteArray())
                }
                BankOp.DOWNLOAD -> acquire(repository.catalog().single { it.key == id && it.sha256 == name })
                BankOp.FACTORY -> {
                    val entries = repository.catalog().filter { it.key.startsWith("factory/") }
                    if (id.isEmpty()) library.saveSet(BankSlot.entries.associateWith { acquire(entries[it.ordinal]) }, "FM-1 · KingParamount")
                    else acquire(entries.single { it.key == "factory/$id" })
                }
                BankOp.FAVORITE -> library.favorite(id)
                BankOp.SAVE_SET -> library.saveSet(slots.mapValues { local.getValue(it.value) }, name)
                BankOp.CLEAR -> library.clearDownloads(protected())
                BankOp.FILTER -> library.filters(name, id.toInt())
            }
        }
    }
}
