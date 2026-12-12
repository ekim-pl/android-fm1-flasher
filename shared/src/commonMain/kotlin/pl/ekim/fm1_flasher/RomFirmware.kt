package pl.ekim.fm1_flasher

enum class ResourceState { WRITTEN, IDENTICAL, NO_ADDRESS, SIZE, CAPACITY, BOOT, FIRMWARE, ALIGNMENT, REGION, FACTORY, OVERLAP }
data class ResourceImpact(val name: String, val state: ResourceState, val range: IntRange? = null,
                          val replaced: List<IntRange> = emptyList(), val regions: List<String> = emptyList())

internal class RomFirmware(val before: ByteArray, val key: Int, val board: RomBoard, val pkg: FirmwarePackage) {
    val target = before.copyOf()
    val allowed = mutableListOf<IntRange>()
    val impacts = mutableListOf<ResourceImpact>()
    val layoutChanges: Boolean
    private val end = pkg.flashImage.size
    private val factory = board.factory(before)
    private fun IntRange.intersects(other: IntRange) = first <= other.last && other.first <= last

    init {
        require(pkg.identity.model in board.models) { "ROM • ${pkg.identity.model} ≠ ${board.tag}" }
        require(end in (FlashLayout.BOOT_END + 1)..FlashLayout.SIZE && end % FlashLayout.SECTOR == 0) {
            "ROM • invalid flash.bin sector boundary"
        }
        val main = FlashLayout.BOOT_END until end
        require(factory.none { it.intersects(main) }) { "ROM • flash.bin overlaps factory data" }
        FlashLayout.checkApp(pkg.flashImage, key)
        val table = FlashLayout.appTable(pkg.flashImage, key)
        require(table.none { it.name == "PRCT" && it.address.toLong() + it.length > end }) { "ROM • PRCT outside flash.bin" }
        fun regions(entries: List<FlashLayout.Entry>) = entries.filter { it.attr == 0x12 || it.attr == 0x92 }
            .associate { it.name to (it.address until it.address + it.length) }
        val old = regions(runCatching { FlashLayout.appTable(before, key) }.getOrDefault(emptyList()))
        val next = regions(table)
        layoutChanges = old.isNotEmpty() && old != next
        pkg.flashImage.copyInto(target, main.first, main.first)
        allowed += main
        val accepted = mutableListOf<IntRange>()
        for (resource in pkg.resources) {
            val start = resource.address
            val length = resource.data.size
            val stop = start + length
            val reason = when {
                start == 0L -> ResourceState.NO_ADDRESS
                length == 0 || length % FlashLayout.SECTOR != 0 -> ResourceState.SIZE
                stop > FlashLayout.SIZE -> ResourceState.CAPACITY
                start < FlashLayout.BOOT_END -> ResourceState.BOOT
                start < end -> ResourceState.FIRMWARE
                start % FlashLayout.SECTOR != 0L -> ResourceState.ALIGNMENT
                next.values.none { it.first >= end && start >= it.first && stop - 1 <= it.last } -> ResourceState.REGION
                factory.any { start <= it.last && it.first < stop } -> ResourceState.FACTORY
                accepted.any { start <= it.last && it.first < stop } -> ResourceState.OVERLAP
                else -> null
            }
            if (reason != null) {
                impacts += ResourceImpact(resource.name, reason)
                continue
            }
            val range = start.toInt() until stop.toInt()
            accepted += range
            if (range.all { before[it] == resource.data[it - range.first] }) {
                impacts += ResourceImpact(resource.name, ResourceState.IDENTICAL, range)
                continue
            }
            val replaced = mutableListOf<IntRange>()
            for (at in range step FlashLayout.SECTOR) {
                val sector = at until at + FlashLayout.SECTOR
                if (sector.all { before[it] == (-1).toByte() } ||
                    sector.all { before[it] == resource.data[it - range.first] }) continue
                val first = if (replaced.lastOrNull()?.last == at - 1) replaced.removeAt(replaced.lastIndex).first else at
                replaced += first..sector.last
            }
            impacts += ResourceImpact(resource.name, ResourceState.WRITTEN, range, replaced,
                old.filterValues { region -> replaced.any { it.intersects(region) } }.keys.toList())
            resource.data.copyInto(target, range.first)
            allowed += range
        }
    }
}
