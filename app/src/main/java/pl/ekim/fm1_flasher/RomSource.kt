package pl.ekim.fm1_flasher

/** The same reader is used at preview and immediately before the first erase. */
internal class RomSource(val operation: FlashOperation, val label: String, val hash: String,
                         val backup: DeviceDiagnostics? = null, val declarations: List<String> = emptyList(),
                         private val chips: Set<String> = emptySet(), private val productConflict: Boolean = false,
                         private val read: () -> ByteArray) {
    fun conflicting(flashId: Long) = productConflict || "unsupported" in chips ||
        ("old" in chips && ("new" in chips || flashId == 0xB36014L))

    fun allowsAutomatic(report: BoardReport, flashId: Long, expected: FlashChip): Boolean {
        val detected = flashChipForJedec(flashId)
        return operation == FlashOperation.FIRMWARE && report.certain && report.board == RomBoard.FM1 &&
            detected != FlashChip.UNKNOWN && (expected == FlashChip.UNKNOWN || expected == detected) &&
            !conflicting(flashId)
    }

    fun checkedBytes() = read().also {
        check(FirmwarePackage.sha256(it) == hash) { "ROM • source SHA-256 changed" }
    }

    fun plan(before: ByteArray, info: DeviceDiagnostics, manual: RomBoard? = null): FlashWritePlan {
        val bytes = checkedBytes()
        return when (operation) {
            FlashOperation.RESTORE, FlashOperation.RESTORE_BOOT ->
                FlashWritePlan.fullRestore(before, info, bytes, hash, checkNotNull(backup), operation == FlashOperation.RESTORE, manual)
            FlashOperation.MBOOT_3 -> FlashWritePlan.bootloader(before, info, bytes, hash, manual)
            else -> FlashWritePlan.create(operation, before, info, bytes, hash, backup, manual)
        }
    }

    companion object {
        const val FM1 = "9e6dd8b83c0f258e1533bea9a39bf1226a6ff4315bb4b4c730df89f6e3a33393"
        const val SMK = "01ff8ec6694b6bff565d228bc69b6e4c215e4838e49c757d8f9ed04f17637bb7"

        fun firmware(op: FlashOperation, entry: CatalogEntry, library: LocalLibrary, catalog: () -> Catalog?): RomSource {
            val current = catalog()
            val claims = current?.knownEntries.orEmpty().filter { it.sha256 == entry.sha256 } + entry
            val extra = current?.sources.orEmpty().mapNotNull { it.packageChips[entry.sha256] }
            val declarations = claims.map { "${it.product} · ${it.chip}" } + extra
            return RomSource(op, "${entry.name} · ${entry.version} · ${entry.product}", entry.sha256,
                declarations = declarations.distinct(), chips = claims.map { it.chip }.toSet() + extra,
                productConflict = claims.any { it.product != entry.product }) { library.romInput(entry, catalog()) }
        }

        fun restore(op: FlashOperation, saved: RecoveryBackup, store: RecoveryStore): RomSource {
            check(saved.verified) { "Restore • verified SHA-256 required" }
            check(saved.dataOnly == (op == FlashOperation.RESTORE_DATA)) { "Restore • wrong backup type" }
            return RomSource(op, saved.id, saved.sha256, saved.diagnostics) {
                store.loadForWrite(saved).also { bytes ->
                    val detected = FlashLayout.stockSmkFirmware(bytes)
                    check(saved.firmware == null || detected == null || saved.firmware == detected) {
                        "Restore • backup model differs from image"
                    }
                }
            }
        }
    }
}
