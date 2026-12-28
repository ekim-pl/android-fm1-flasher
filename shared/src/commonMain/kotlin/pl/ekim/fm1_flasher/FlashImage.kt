package pl.ekim.fm1_flasher

import kotlinx.serialization.json.JsonPrimitive

/** Immutable offline snapshot. Sparse FWSC contents describe file coverage, never an erase plan. */
class FlashImage private constructor(
    private val bytes: ByteArray,
    val ranges: List<IntRange>,
    val sha256: String,
    val product: String?,
    val layout: FlashLayout.Analysis,
    val omittedResources: Int = 0,
) {
    val available = ranges.sumOf { it.last - it.first + 1 }

    fun sectorBytes(start: Int): Int {
        require(start in bytes.indices && start % FlashLayout.SECTOR == 0)
        return ranges.sumOf {
            (minOf(it.last + 1, start + FlashLayout.SECTOR) - maxOf(it.first, start)).coerceAtLeast(0)
        }
    }

    data class Difference(
        val compared: Int,
        val different: Int,
        val onlyLeft: Int,
        val onlyRight: Int,
        val perSector: Map<Int, Int>,
        val layoutChanged: Boolean?,
        val affected: List<FlashLayout.Region>,
    ) {
        val changed get() = perSector.keys.toList()
    }

    private fun coveredData(firmware: FlashImage): List<FlashLayout.Region> {
        if (firmware.product == null) return emptyList()
        return layout.regions.filter { region ->
            region.name !in setOf("tools_region_unknown", "tools_region_boot", "tools_region_firmware") &&
                firmware.ranges.any { it.first < region.end && it.last >= region.start }
        }
    }

    fun compare(other: FlashImage): Difference {
        var compared = 0
        var different = 0
        val counts = IntArray(FlashLayout.SIZE / FlashLayout.SECTOR)
        for (left in ranges) for (right in other.ranges) {
            val start = maxOf(left.first, right.first)
            val end = minOf(left.last, right.last)
            if (start > end) continue
            compared += end - start + 1
            for (at in start..end) if (bytes[at] != other.bytes[at]) {
                different++
                counts[at / FlashLayout.SECTOR]++
            }
        }
        val layoutChanged = if (layout.layoutValid && other.layout.layoutValid)
            layout.regions != other.layout.regions else null
        // With two packages B is the proposed replacement. A backup always supplies the old layout.
        val affected = if (other.product == null) other.coveredData(this) else coveredData(other)
        val changed = counts.indices.filter { counts[it] > 0 }.associate { it * FlashLayout.SECTOR to counts[it] }
        return Difference(compared, different, available - compared, other.available - compared,
            changed, layoutChanged, affected)
    }

    companion object {
        private const val KEY = 0x980F
        private const val FULL = "full-flash-before.bin"
        private const val META = "backup.json"

        fun open(file: PickedFile): FlashImage = when (file.name.substringAfterLast('.').lowercase()) {
            "fwsc" -> firmware(file.data)
            "bin" -> backup(file.data)
            "zip" -> archive(file.data)
            else -> invalid(msg("analyzer_invalid"))
        }

        fun backup(raw: ByteArray): FlashImage {
            require(raw.size == FlashLayout.SIZE)
            val bytes = raw.copyOf()
            return FlashImage(bytes, listOf(bytes.indices), FirmwarePackage.sha256(bytes), null,
                FlashLayout.analyze(bytes, KEY))
        }

        private fun archive(raw: ByteArray): FlashImage {
            require(raw.size <= FlashLayout.SIZE + 65536)
            val files = StoredArchive.decode(raw, mapOf(FULL to FlashLayout.SIZE..FlashLayout.SIZE,
                META to 1..16384, "result.json" to 1..16384), setOf(FULL, META), FlashLayout.SIZE + 32768)
            val meta = parseObject(files.getValue(META).decodeToString(throwOnInvalidSequence = true), 16384)
            val bytes = files.getValue(FULL)
            val image = backup(bytes)
            require(meta.string("sha256").equals(image.sha256, true) &&
                ("size" !in meta || meta["size"] == JsonPrimitive(bytes.size)) &&
                ("bootHash" !in meta || meta.string("bootHash").equals(
                    FirmwarePackage.sha256(bytes.copyOf(FlashLayout.BOOT_END)), true)))
            return image
        }

        fun firmware(raw: ByteArray): FlashImage {
            require(raw.size in 960..FirmwarePackage.MAX_SIZE)
            val pkg = FirmwarePackage.inspectLayout(raw)
            val image = pkg.flashImage
            require(image.size <= FlashLayout.SIZE)
            val bytes = image.copyOf(FlashLayout.SIZE)
            val ranges = mutableListOf(image.indices)
            // Exclude ambiguous resources in both directions, regardless of record order.
            val addressed = pkg.resources.filter { it.address > 0 && it.data.isNotEmpty() }
            for (item in addressed) {
                val end = item.address + item.data.size
                if (item.address < image.size || end > bytes.size || addressed.any {
                        it !== item && it.address < end && item.address < it.address + it.data.size
                    }) continue
                item.data.copyInto(bytes, item.address.toInt())
                ranges += item.address.toInt() until end.toInt()
            }
            return FlashImage(bytes, ranges.sortedBy { it.first }, pkg.sha256, pkg.identity.toString(),
                FlashLayout.analyzeImage(image, KEY), pkg.resources.size + 1 - ranges.size)
        }
    }
}
