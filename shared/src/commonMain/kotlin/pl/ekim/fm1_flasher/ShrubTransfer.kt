package pl.ekim.fm1_flasher

import kotlin.math.min

/** SHRUB editor protocol over complete USB MIDI SysEx frames, one outstanding request at a time. */
internal class ShrubTransfer(
    private val link: MidiConnection, private val now: () -> Long,
    private val validate: () -> Unit, private val progress: (Int) -> Unit,
) {
    private val prefix = byteArrayOf(-16, 0x22, 0x24, 0x35)
    private var sequence = 0
    private var livePreset = -1
    private var generation = -1
    private var timeout = 10000L
    private var firmware: ShrubFirmware? = null
    private var liveBank: List<ShrubRecord?>? = null
    private var liveFields = emptyMap<Int, ShrubEdit>()
    private var liveGroups = emptyList<ShrubGroup>()
    private var drawnSkew = emptySet<Int>()
    private val omittedDefaults = mutableSetOf<Int>()

    private fun number(value: Int, size: Int = 2) = ByteArray(size) { ((value ushr (it * 7)) and 127).toByte() }
    private fun ByteArray.num(pos: Int, size: Int = 2): Int {
        require(pos + size <= this.size && (size != 5 || this[pos + 4] in 0..15))
        var result = 0
        repeat(size) { result = result or (this[pos + it].toInt() shl (7 * it)) }
        return result
    }

    private fun request(cmd: Int, args: ByteArray = byteArrayOf(), timeoutMs: Long = timeout): ByteArray {
        validate()
        sequence = (sequence + 1) and 127
        val packet = prefix + cmd.toByte() + sequence.toByte() + args + (-9).toByte()
        check(packet.size <= 320)
        link.send(packet)
        val until = now() + timeoutMs
        repeat(128) {
            validate()
            val remaining = until - now()
            check(remaining > 0)
            val reply = checkNotNull(link.receive(remaining))
            if (reply.size < 8 || !prefix.indices.all { reply[it] == prefix[it] } ||
                reply.u(4) != cmd + 16 || reply.u(5) != sequence) return@repeat
            check(reply.last().toInt() == -9 && (1 until reply.lastIndex).all { reply[it] >= 0 })
            check(reply.u(6) == 0)
            return reply.copyOfRange(7, reply.lastIndex)
        }
        error("No matching SHRUB response")
    }

    fun probe(timeoutMs: Long = 500): ShrubFirmware? {
        val r = try {
            request(0x20, timeoutMs = timeoutMs)
        } catch (failure: OperationFailed) {
            throw failure
        } catch (_: IllegalStateException) {
            return null
        }
        if (r.size < 18 || r.num(0) != 8 || r.u(6) > 15 || r.num(11) != 128 ||
            r.u(15) != 0 || r.u(16) != 'V'.code) return null
        val end = (17..r.lastIndex).firstOrNull { r.u(it) == 0 } ?: return null
        // HELLO is append-only. Older replies end at NUL. If more bytes follow, require the
        // complete V2.93 unit ID and ignore later fields, which may change between requests.
        val idStart = end + 1
        val unitId = if (idStart == r.size) null else {
            if (r.size - idStart < 5 || r.u(idStart + 4) > 15) return null
            r.num(idStart, 5)
        }
        return ShrubFirmware.detect(r.decodeToString(17, end), r.num(7), r.num(2, 5), unitId)
    }

    private fun hello() {
        val detected = probe(timeout) ?: failed(msg("shrub_identity"))
        // Recheck the firmware and, when available, the unit ID after backup.
        check(firmware == null || firmware == detected) { failed(msg("shrub_identity")) }
        firmware = detected
    }

    private fun readParts(limit: Int, fetch: (Int) -> Pair<Int, ByteArray>): ByteArray? {
        var offset = 0
        var output: ByteArray? = null
        do {
            val (length, part) = fetch(offset)
            require(length in 0..limit && offset + part.size <= length)
            if (length == 0 && offset == 0) return null
            if (output == null) output = ByteArray(length)
            check(output.size == length && part.isNotEmpty())
            part.copyInto(output, offset)
            offset += part.size
        } while (offset < length)
        return output
    }

    fun startLive(): LivePatch {
        timeout = 1500L
        hello()
        val state = request(0x21)
        livePreset = state.num(0)
        generation = state.num(24)
        return livePatch(state, workingTone(state))
    }

    private fun livePatch(state: ByteArray, tone: ShrubTone): LivePatch {
        val choices = if (tone.extra.any { it.candidate }) {
            val bank = liveBank ?: readLiveBank()
            if (bank.isEmpty()) emptyMap() else observedShrubValues(bank, tone)
        } else emptyMap()
        liveGroups = tone.groups
        drawnSkew = setOf(58, 63, 245, 250).filter(tone::hasDrawing).toSet()
        omittedDefaults.clear()
        val present = tone.extra.map { it.id }.toSet()
        liveFields = choices.filterKeys { it in present && !tone.hasDrawing(it) }
        return LivePatch(state.liveName(6, 16), SynthPatch.shrubPatch(tone, choices),
            shrubVersion = checkNotNull(firmware).version)
    }

    // Scan only the device's preset records, once per Live session. Never use alternatives
    // from an imported file or a partially read bank.
    private fun readLiveBank(): List<ShrubRecord?> {
        val bank = try {
            readSlots {}.map { it?.let(::ShrubRecord) }
        } catch (failure: Exception) {
            if (failure is OperationFailed || failure is kotlin.coroutines.cancellation.CancellationException)
                throw failure
            // A missing or unreadable bank leaves the standard controls available.
            emptyList()
        }
        hello()
        checkLive()
        if (bank.isNotEmpty()) liveBank = bank
        return bank
    }

    private fun workingTone(state: ByteArray): ShrubTone {
        val bytes = readParts(4096) { offset ->
            val part = request(0x22, number(offset))
            check(part.num(0) == offset && part.num(4) == generation && part.num(2) == state.num(22))
            part.num(2) to unpackMidiGroups(part, 6)
        } ?: byteArrayOf()
        return ShrubTone(state.u(4), bytes)
    }

    fun checkLive(): ByteArray {
        val state = request(0x21)
        check(state.num(0) == livePreset && state.num(24) == generation) { failed(msg("live_changed")) }
        return state
    }

    fun livePreset(name: String): ByteArray {
        val tone = workingTone(checkLive())
        require(tone.patch.size + 20 <= 1536) { invalid(msg("shrub_size")) }
        val record = ShrubRecord.create(name, tone, null, null)
        // Reuse the bank extractor to embed only the user tables referenced by this sound.
        val waves = List(3) { if (tone.tableNames.isEmpty()) null else wave(it) }
        checkLive()
        return ShrubFile.capture(List(128) { if (it == 0) record.raw else null }, waves,
            List(128) { 16383 }, null, checkNotNull(firmware)).extract(0)
    }

    fun loadLive(file: ShrubFile, slot: Int): LivePatch {
        val record = requireNotNull(file.slots.getOrNull(slot))
        val tone = record.tone
        val frames = tone.liveFrames()
        if (tone.tableNames.isNotEmpty()) file.checkLiveTables(tone.tableNames, List(3) { wave(it) })
        checkLive()
        require(livePreset in 0..127) { invalid(msg("live_incompatible")) }
        for ((i, frame) in frames.withIndex()) {
            val reset = if (i == 0) 1 else 0
            val hold = if (i < frames.lastIndex) 2 else 0
            generation = request(0x23, byteArrayOf((reset or hold).toByte()) + packMidiGroups(frame)).num(0)
        }
        // SYSTEM NAME labels the working sound only. Keep the current device position.
        val name = record.name.map { if (it in ' '..'~') it else ' ' }.joinToString("").take(16)
        request(0x2f, byteArrayOf(5, livePreset.toByte(), tone.category.toByte()) + name.encodeToByteArray().copyOf(16))
        val state = checkLive()
        val actual = workingTone(state)
        check(actual.category == tone.category && actual.tableNames == tone.tableNames)
        return livePatch(state, actual)
    }

    private fun editGroup(changes: Map<Int, Int>) {
        val group = requireNotNull(liveGroups.singleOrNull { changes.keys.all(it::owns) })
        val next = group.updated(changes)
        val frame = next.payloads().entries.fold(byteArrayOf()) { bytes, (key, payload) ->
            bytes + encodeShrubRecord(key, payload)
        }
        require(frame.size in 1..256)
        val before = workingTone(checkLive())
        check(group.matches(before)) { failed(msg("live_changed")) }
        val growth = 5 * (next.pointCount - group.pointCount)
        if (growth > 0) require(before.patch.size + growth + 20 <= 1536) { invalid(msg("shrub_size")) }
        generation = request(0x23, byteArrayOf(0) + packMidiGroups(frame)).num(0)
        check(next.matches(workingTone(checkLive()))) { failed(msg("live_failed")) }
        liveGroups = liveGroups.map { if (it.id == next.id) next else it }
    }

    fun editLive(changes: Map<Int, Int>) {
        if (changes.keys.any(ShrubGroup::isGroupKey)) return editGroup(changes)
        require(changes.keys.none { it in drawnSkew })
        val extras = changes.filterKeys { it !in shrubFields }
        val records = changes.entries.fold(byteArrayOf()) { bytes, (key, value) ->
            if (key !in extras) bytes + shrubRecord(key, value)
            else {
                val field = requireNotNull(liveFields[key])
                require(field.accepts(value))
                bytes + encodeShrubRecord(key, value, field.width)
            }
        }
        require(records.size in 1..256)
        val state = checkLive()
        if (extras.isNotEmpty()) {
            val current = workingTone(state)
            for (id in extras.keys) {
                val fields = current.extra.filter { it.id == id }
                val present = fields.singleOrNull()?.width == liveFields.getValue(id).width
                check(!current.hasDrawing(id) && (present || (fields.isEmpty() && id in omittedDefaults))) {
                    failed(msg("live_changed"))
                }
            }
        }
        // SET_PARAMS, with neither RESET nor HOLD. Defaults must be sent explicitly.
        generation = request(0x23, byteArrayOf(0) + packMidiGroups(records)).num(0)
        if (extras.isNotEmpty()) {
            val actual = workingTone(checkLive())
            for ((id, code) in extras) {
                val spec = liveFields.getValue(id)
                val fields = actual.extra.filter { it.id == id }
                // A sparse readback may omit an explicitly sent default. Only that ID may reappear.
                if (fields.isEmpty() && spec.range?.initial == code) omittedDefaults += id
                else {
                    val field = fields.singleOrNull()
                    check(field != null && field.width == spec.width && field.code(actual.patch) == code) {
                        failed(msg("live_failed"))
                    }
                    omittedDefaults -= id
                }
            }
        }
    }

    private fun readSlot(slot: Int): ByteArray = checkNotNull(readParts(1536) { offset ->
        val r = request(0x2c, byteArrayOf(0, slot.toByte()) + number(offset))
        check(r.u(0) == 0 && r.u(1) == slot && r.num(22) == offset)
        r.num(20) to unpackMidiGroups(r, 24)
    })

    private fun wave(index: Int) = readParts(81920) { offset ->
        val r = request(0x2e, byteArrayOf(index.toByte()) + number(offset, 5))
        check(r.u(0) == index && r.num(1, 5) == offset)
        r.num(6, 5) to unpackMidiGroups(r, 11)
    }?.also { require(it.size >= 512); it.fill(0, 224, 512) }

    private fun drums(): ByteArray? {
        var generation: Int? = null
        return readParts(1536) { offset ->
            val r = request(0x2f, byteArrayOf(17) + number(offset))
            check(r.u(0) == 17 && r.num(5) == offset)
            if (generation == null) generation = r.num(1)
            check(generation == r.num(1))
            r.num(3) to unpackMidiGroups(r, 7)
        }
    }

    private fun mapping(): List<Int> {
        val data = request(0x2f, byteArrayOf(0))
        check(data.size == 257 && data.u(0) == 0)
        return List(128) { data.num(1 + 2 * it) }
    }

    private fun readSlots(onPage: (Int) -> Unit): List<ByteArray?> {
        val slots = mutableListOf<ByteArray?>()
        while (slots.size < 128) {
            val page = request(0x25, number(slots.size) + 12.toByte())
            check(page.num(0) == slots.size && page.num(2) == 128 && (page.size - 4) % 18 == 0)
            val count = (page.size - 4) / 18
            check(count in 1..12 && slots.size + count <= 128)
            repeat(count) {
                val user = page.u(5 + 18 * it) and 1 != 0
                slots.add(if (user) readSlot(slots.size) else null)
            }
            onPage(slots.size)
        }
        return slots
    }

    private fun snapshot(start: Int, span: Int): ShrubFile {
        val slots = readSlots { progress(start + span * it / 256) }
        val tables = List(3) { i ->
            wave(i).also { progress(start + span * (4 + i) / 7) }
        }
        return ShrubFile.capture(slots, tables, mapping(), drums(), checkNotNull(firmware)).also { progress(start + span) }
    }

    fun read(): ByteArray {
        hello()
        return snapshot(0, 100).bytes()
    }

    private fun writeRecord(slot: Int?, bytes: ByteArray) {
        val cmd = if (slot == null) 0x2f else 0x2c
        fun frame(op: Int, data: ByteArray = byteArrayOf()) {
            val args = if (slot == null) byteArrayOf(18, op.toByte()) else byteArrayOf(op.toByte())
            request(cmd, args + data)
        }
        val address = if (slot == null) byteArrayOf() else byteArrayOf(slot.toByte())
        frame(1, address + number(bytes.size) + number(StoredArchive.crc(bytes), 5))
        for (at in bytes.indices step 200) frame(2, number(at) + packMidiGroups(bytes.copyOfRange(at, min(at + 200, bytes.size))))
        frame(3)
    }

    private fun writeWave(index: Int, image: ByteArray?) {
        val bank = byteArrayOf(index.toByte())
        if (image == null) {
            request(0x2b, bank)
            return
        }
        if (image.size == 512) request(0x29, bank + number(512, 5))
        for (at in 512 until image.size step 256)
            request(0x29, bank + number(at, 5) + packMidiGroups(image.copyOfRange(at, min(at + 256, image.size))))
        request(0x2a, bank + packMidiGroups(image.copyOf(224)))
    }

    fun install(selection: UserBankSelection, backup: (ByteArray) -> Unit): SoundTransferResult {
        hello()
        val before = snapshot(0, 35)
        val file = checkNotNull(selection.file.shrub)
        val target = if (file.single) before.withPreset(file, selection.destination) else file
        val capacity = request(0x2d)
        val bytes = target.slots.sumOf { if (it == null) 0 else 32 + ((it.raw.size + 15) and -16) }
        check(capacity.num(0) == 128 && bytes <= capacity.num(9, 5))
        val changed = target.slots.indices.filter { !target.slots[it]?.raw.contentEquals(before.slots[it]?.raw) }
            .sortedBy { (target.slots[it]?.raw?.size ?: 0) - (before.slots[it]?.raw?.size ?: 0) }
        backup(before.bytes())
        hello()
        for ((done, slot) in changed.withIndex()) {
            val record = target.slots[slot]
            if (record == null) request(0x2c, byteArrayOf(4, slot.toByte())) else writeRecord(slot, record.raw)
            progress(35 + 25 * (done + 1) / changed.size)
        }
        for (i in 0..2) if (!before.waves[i].contentEquals(target.waves[i])) writeWave(i, target.waves[i])
        if (target.midi != null && target.midi != before.midi) {
            val args = ByteArray(257)
            args[0] = 1
            target.midi.forEachIndexed { index, value -> number(value).copyInto(args, 1 + 2 * index) }
            request(0x2f, args)
        }
        if (target.drums != null && !target.drums.contentEquals(before.drums)) writeRecord(null, target.drums)
        val after = snapshot(65, 34)
        check(target.slots.indices.all { target.slots[it]?.raw.contentEquals(after.slots[it]?.raw) })
        check(target.waves.indices.all { target.waves[it].contentEquals(after.waves[it]) })
        check((target.midi ?: before.midi) == after.midi && (target.drums ?: before.drums).contentEquals(after.drums))
        validate()
        progress(100)
        return SoundTransferResult.INSTALLED
    }
}
