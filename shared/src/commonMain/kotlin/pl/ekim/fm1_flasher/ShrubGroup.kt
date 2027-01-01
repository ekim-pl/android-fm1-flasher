package pl.ekim.fm1_flasher

private val rackIds = listOf(186, 187, 188, 189, 190, 417, 418)
private val defaultRack = listOf(2, 5, 6, 7, 8, 0, 0)
private fun packRack(slots: List<Int>) = slots.foldIndexed(0) { i, result, value -> result or (value shl (4 * i)) }
private fun unpackRack(code: Int) = List(7) { (code ushr (4 * it)) and 15 }
private fun validRack(slots: List<Int>): Boolean {
    val used = slots.filter { it != 0 }
    return used.all { it in 1..13 } && used.distinct().size == used.size
}

/** Editor keys for parts of one record never go on the wire. All seven FX slots share one
 * 28-bit value so a swap remains atomic even when the Live queue coalesces changes. */
class ShrubGroup private constructor(val id: Int, val values: List<Int>) {
    val rack get() = id == 186
    val drawing get() = id in 330..333
    val recordIds get() = if (rack) rackIds else listOf(id)
    fun key(index: Int) = id * 128 + index
    fun owns(key: Int) = key in key(0)..key(if (drawing) COUNT else values.lastIndex)
    fun slots() = unpackRack(values.single())

    val pointCount get() = if (drawing) values.size / 3 else 0

    fun insertAfter(index: Int): ShrubGroup {
        require(drawing && pointCount < MAX_POINTS && index in 0 until pointCount - 1)
        val i = index * 3
        val x = (values[i] + values[i + 3]) / 2
        val y = (values[i + 1] + values[i + 4]) / 2
        // Keep the original bend and give the new outgoing segment a straight curve.
        return ShrubGroup(id, values.toMutableList().apply { addAll(i + 3, listOf(x, y, 128)) })
    }

    fun removePoint(index: Int): ShrubGroup {
        require(drawing && index in 1 until pointCount - 1)
        return ShrubGroup(id, values.toMutableList().apply { subList(index * 3, index * 3 + 3).clear() })
    }

    /** A resize replaces every component together, since indices change after the edit. */
    fun replacedBy(changes: Map<Int, Int>) = drawing && key(COUNT) in changes

    fun drawingParameters(): Map<Int, Int> = buildMap {
        require(drawing)
        put(key(COUNT), pointCount)
        this@ShrubGroup.values.forEachIndexed { index, value -> put(key(index), value) }
    }

    // AUX INPUT and MERGE depend on bus settings outside the seven slots. Keep them in place.
    fun assign(index: Int, module: Int): Int {
        val slots = slots().toMutableList()
        require(module in 0..11 && slots[index] in 0..11)
        val other = slots.indexOf(module)
        if (module != 0 && other >= 0) slots[other] = slots[index]
        slots[index] = module
        return packRack(slots)
    }

    fun updated(changes: Map<Int, Int>): ShrubGroup {
        val count = if (drawing) changes[key(COUNT)] else null
        if (count != null) require(count in 2..MAX_POINTS)
        val size = if (count == null) values.size else count * 3
        if (drawing) require(changes.keys.none { it in key(size) until key(COUNT) })
        val next = List(size) { i ->
            if (count != null) changes.getValue(key(i)) else changes[key(i)] ?: values[i]
        }
        when {
            rack -> {
                val slots = unpackRack(next.single())
                require(packRack(slots) == next.single() && validRack(slots))
                slots().forEachIndexed { i, old -> require(old == slots[i] || old <= 11 && slots[i] <= 11) }
            }
            drawing -> require(validShape(next))
            else -> require(next.all { it in 0..255 })
        }
        return ShrubGroup(id, next)
    }

    internal fun payloads(): Map<Int, ByteArray> {
        if (rack) return rackIds.zip(slots()).associate { (key, code) -> key to byteArrayOf(code.toByte()) }
        if (!drawing) return mapOf(id to ByteArray(48) { values[it].toByte() })
        val data = ByteArray(1 + values.size / 3 * 5)
        data[0] = (values.size / 3).toByte()
        for (i in values.indices step 3) {
            val at = 1 + i / 3 * 5
            Protocol.little(values[i].toLong(), 2).copyInto(data, at)
            Protocol.little(values[i + 1].toLong(), 2).copyInto(data, at + 2)
            data[at + 4] = values[i + 2].toByte()
        }
        return mapOf(id to data)
    }

    internal fun matches(tone: ShrubTone): Boolean {
        val actual = tone.groups.singleOrNull { it.id == id }
        if (actual != null) return actual.values == values
        if (tone.extra.any { it.id in recordIds }) return false
        // Sparse defaults may disappear from the working patch.
        return when {
            rack -> slots() == defaultRack
            drawing -> false
            else -> values.first() == 255 && values.drop(1).all { it == 0 }
        }
    }

    companion object {
        const val MAX_POINTS = 33
        private const val COUNT = 127
        internal fun isDrawingReplacement(changes: Map<Int, Int>): Boolean =
            (330..333).any { id -> changes[id * 128 + COUNT]?.let { it in 2..MAX_POINTS && changes.size == 1 + it * 3 } == true }

        fun isGroupKey(key: Int) = key >= 128 * 149
        internal fun isRecord(id: Int) = id in rackIds || id == 149 || id == 157 || id in 330..333

        private fun validShape(points: List<Int>): Boolean {
            if (points.size / 3 !in 2..MAX_POINTS || points.first() != 0 || points[points.size - 3] != 65535) return false
            return (points.indices step 3).all { i ->
                points[i] in 0..65535 && (i == 0 || points[i] >= points[i - 3]) &&
                    points[i + 1] in 0..65535 && points[i + 2] in 0..255
            }
        }

        internal fun read(tone: ShrubTone): List<ShrubGroup> = buildList {
            val fields = tone.extra.filter { isRecord(it.id) }.groupBy { it.id }
            val patch = tone.patch
            val rack = fields.filterKeys { it in rackIds }
            if (rack.isNotEmpty() && rack.values.all { it.singleOrNull()?.width == 1 }) {
                val slots = rackIds.mapIndexed { i, key -> rack[key]?.single()?.code(patch) ?: defaultRack[i] }
                if (validRack(slots)) add(ShrubGroup(186, listOf(packRack(slots))))
            }
            for ((id, entries) in fields) {
                val field = entries.singleOrNull() ?: continue
                val at = field.offset
                if ((id == 149 || id == 157) && field.width == 48) {
                    add(ShrubGroup(id, List(48) { patch.u(at + it) }))
                } else if (id in 330..333) {
                    val count = patch.u(at)
                    if (count !in 2..MAX_POINTS || field.width != 1 + count * 5) continue
                    val points = buildList {
                        repeat(count) { i ->
                            val p = at + 1 + 5 * i
                            add(Protocol.uint(patch, p, 2).toInt())
                            add(Protocol.uint(patch, p + 2, 2).toInt())
                            add(patch.u(p + 4))
                        }
                    }
                    if (validShape(points)) add(ShrubGroup(id, points))
                }
            }
        }
    }
}

/** Replace drawings from the end of the patch so every original offset stays valid. */
internal fun ShrubTone.editGroups(changes: Map<Int, Int>): ShrubTone {
    require(changes.keys.all { key -> groups.any { it.owns(key) } })
    val replacements = mutableMapOf<Int, ByteArray>()
    for (group in groups) {
        if (changes.keys.none(group::owns)) continue
        val before = group.payloads()
        for ((key, bytes) in group.updated(changes).payloads()) {
            if (bytes.contentEquals(before.getValue(key))) continue
            replacements[key] = bytes
        }
    }
    var result = patch.copyOf()
    for (field in extra.asReversed()) {
        val bytes = replacements.remove(field.id) ?: continue
        if (bytes.size == field.width) bytes.copyInto(result, field.offset)
        else {
            require(field.id in 330..333)
            result = result.copyOfRange(0, field.offset - 3) + encodeShrubRecord(field.id, bytes) +
                result.copyOfRange(field.offset + field.width, result.size)
        }
    }
    for ((id, bytes) in replacements) {
        require(id in rackIds)
        result += encodeShrubRecord(id, bytes)
    }
    return ShrubTone(category, result)
}
