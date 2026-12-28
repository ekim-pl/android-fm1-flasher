package pl.ekim.fm1_flasher

import kotlin.io.encoding.Base64
import kotlin.test.*
import kotlinx.serialization.json.*

class ShrubTest {
    private val raw = byteArrayOf(4, 2, 1, -128, 10, 1, -7, -1, 3, 67, 57, 48, -1, 4, 220.toByte(), 22, 33, 44)
    private fun preset(data: ByteArray = raw) =
        """{"format":"shrub-patch","version":2,"shrub":"2.75","category":3,"name":"PAD","patch":"${Base64.encode(data)}","macros":["Test"]}""".encodeToByteArray()
    private val empty = List<ByteArray?>(3) { null }
    private val map = List(128) { if (it == 2) 1025 else 16383 }
    private val patterns = byteArrayOf(1, 0, 0, 0, 0, 0) + ByteArray(16) { if (it % 2 == 0) 16 else 0 } + 0.toByte()
    private fun row(name: String, data: ByteArray = raw) =
        ShrubRecord.create(name, ShrubTone(2, data), byteArrayOf(1, 2, 3), patterns).raw
    private fun bank(bytes: ByteArray? = row("ONE")) =
        ShrubFile.capture(List(128) { if (it == 7) bytes else null }, empty, map, patterns)
    private fun edit(data: ByteArray, vararg edits: SoundEdit): ByteArray {
        val file = UserBank.parse(data)
        val base = SoundBank.describe("a", "Bank", file)
        return SoundDraft(base, listOf(base), edits.toList()).encode("Edited") { file }
    }

    @Test fun singlePatchUpdatesSignedWideAndExtendedFieldsWithoutLosingUnknownData() {
        val original = UserBank.parse(preset())
        assertTrue(original.singlePreset)
        val base = SoundBank.describe("a", "One", original)
        assertEquals("One.shrub", base.filename)
        val synth = base.voices.getValue(0).synth
        assertEquals(-7, synth[10])
        assertEquals(12345, synth[322])
        assertEquals(265, synth.controls.size)
        val changed = mapOf(10 to -12, 32 to 0xabcdef, 410 to 58000, 511 to 4)
        val file = ShrubFile.parse(edit(preset(), SoundEdit(SoundEditKind.SYNTH, 0, parameters = changed)))
        val tone = file.slots[0]!!.tone
        for ((key, value) in changed) assertEquals(value, tone[key])
        assertEquals(12345, tone[322])
        assertTrue(tone.patch.toList().windowed(6).contains(raw.takeLast(6)))
        assertEquals("Test", file.json["macros"]!!.jsonArray.first().jsonPrimitive.content)
        assertFails { synth.edit(mapOf(10 to -13)) }
        assertFails { synth.edit(mapOf(510 to 1)) }
    }

    @Test fun bankEditsTravelWithSequencesDrumsAndComments() {
        val withComment = JsonObject(bank().json + ("comments" to JsonArray(List(128) { JsonPrimitive("C$it") })))
        val result = edit(withComment.toString().encodeToByteArray(),
            SoundEdit(SoundEditKind.SYNTH, 7, parameters = mapOf(39 to 65534)),
            SoundEdit(SoundEditKind.SWAP, 127, 7), SoundEdit(SoundEditKind.RENAME, 127, value = "Bright"))
        val file = ShrubFile.parse(result)
        assertEquals("BRIGHT", file.names[127])
        assertNull(file.slots[7])
        val slot = file.slots[127]!!
        assertEquals(65534, slot.tone[39])
        assertEquals("C7", file.json["comments"]!!.jsonArray[127].jsonPrimitive.content)
        assertContentEquals((byteArrayOf(3, 0, 1, 2, 3) + patterns), slot.raw.takeLast(patterns.size + 5).toByteArray())
        val single = ShrubFile.parse(file.extract(127))
        assertTrue(single.single)
        assertContentEquals(file.slots[127]!!.raw, single.slots[0]!!.raw)
        assertEquals(map, file.midi)
        assertContentEquals(patterns, file.drums)
    }

    @Test fun emptyBankCanStartFromInitAndRestoreFactory() {
        val bytes = edit(UserBank.newShrubBank(), SoundEdit(SoundEditKind.INIT, 91),
            SoundEdit(SoundEditKind.SYNTH, 91, parameters = mapOf(32 to 1000)))
        val file = ShrubFile.parse(bytes)
        assertEquals(1000, file.slots[91]!!.tone[32])
        assertNull(file.midi)
        val cleared = ShrubFile.parse(edit(bytes, SoundEdit(SoundEditKind.CLEAR, 91)))
        assertTrue(cleared.slots.all { it == null })
    }

    @Test fun malformedFilesFailClosed() {
        for (invalid in listOf(preset(byteArrayOf(32, 4, 0)), preset(byteArrayOf(4, 1, 0)),
            preset(raw + raw), preset().decodeToString().replace("2.75", "3.00").encodeToByteArray(),
            bank().bytes().copyOf(100), """{"format":"shrub-bank","version":1,"slots":[null]}""".encodeToByteArray()))
            assertFails { UserBank.parse(invalid) }
        assertFails { ShrubRecord(row("Bad").dropLast(1).toByteArray()) }
        assertFails { ShrubFile.capture(List(128) { null }, listOf(ByteArray(512), null, null), map, null) }
    }

    @Test fun singleTransfersMergeRequiredTablesAndRejectNameConflicts() {
        fun source(fill: Byte): ShrubFile {
            val file = ShrubFile.parse(preset(byteArrayOf(-1, 6, 61, 84, 69, 83, 84, 0)))
            val tables = buildJsonArray { add(buildJsonObject {
                put("name", "TEST"); put("frames", 1); put("data", Base64.encode(ByteArray(544) { fill }))
            }) }
            return ShrubFile.parse(JsonObject(file.json + ("tables" to tables)).toString().encodeToByteArray())
        }
        val incomplete = UserBank.parse(preset(byteArrayOf(-1, 6, 61, 84, 69, 83, 84, 0)))
        val description = SoundBank.describe("incomplete", "", incomplete)
        assertEquals(setOf("TEST"), description.missingTables)
        assertFalse(SoundMigration.supports(description))
        val custom = source(99)
        assertTrue(custom.missingTables().isEmpty())
        val edited = custom.slots.first()!!.tone.edit(mapOf(0 to 4))
        assertEquals(4, edited[0])
        assertTrue(edited.tableNames.isEmpty())
        val merged = bank().withPreset(custom, 127)
        assertEquals(1056, merged.waves.first()!!.size)
        val independent = ShrubFile.parse(merged.extract(127))
        assertContentEquals(merged.waves.first(), bank().withPreset(independent, 3).waves.first())
        assertContentEquals(row("ONE"), merged.slots[7]!!.raw)
        assertEquals("PAD", merged.names[127])
        assertFails { merged.withPreset(source(10), 0) }
    }

    private inner class Device : MidiConnection {
        override val endpoint = Endpoint(3, "usb", 1)
        val requests = mutableListOf<Int>()
        var version = "V2.75"
        var response: ByteArray? = null
        var backedUp = false
        var incomplete = false
        var ignoreCommit = false
        var writes = 0
        var midi = map
        var kit = patterns
        var image: ByteArray? = null
        var live = byteArrayOf(-1, 6, 61, 66, 65, 83, 83, 0)
        var generation = 7
        var liveName = ByteArray(16)
        var category: Byte = 1
        val flags = mutableListOf<Int>()
        private var staged = ByteArray(512)
        private fun unpacked(b: ByteArray, start: Int) = b.copyOfRange(start, b.lastIndex)
            .toList().chunked(8).flatMap { group ->
                group.drop(1).mapIndexed { i, value ->
                    (value.toInt() or (((group[0].toInt() shr i) and 1) shl 7)).toByte()
                }
            }.toByteArray()
        val rows = MutableList<ByteArray?>(128) { if (it == 7) row("ONE") else null }
        private var to = -1
        private var data = byteArrayOf()
        private var crc = 0
        private fun num(n: Int, length: Int = 2) = ByteArray(length) { ((n ushr (7 * it)) and 127).toByte() }
        private fun ByteArray.at(i: Int, length: Int = 2) = (0 until length).sumOf { this[i + it].toInt() shl (7 * it) }
        private fun packed(data: ByteArray) = data.toList().chunked(7).flatMap { part ->
            listOf(part.indices.sumOf { if (part[it] < 0) 1 shl it else 0 }.toByte()) + part.map { (it.toInt() and 127).toByte() }
        }.toByteArray()
        private fun write() { check(backedUp); writes++ }
        override fun send(bytes: ByteArray) {
            if (bytes.contentEquals(Protocol.identityQuery)) { response = identity("FM-1_901"); return }
            assertContentEquals(byteArrayOf(-16, 34, 36, 53), bytes.copyOf(4))
            val cmd = bytes.u(4)
            requests += cmd
            val body = when (cmd) {
                32 -> num(8) + num(1, 5) + num(511) + num(100) + num(128) + num(90) + 0.toByte() +
                    version.encodeToByteArray() + 0.toByte()
                33 -> num(2) + num(128) + byteArrayOf(category, 0) + liveName + num(live.size) + num(generation)
                34 -> {
                    val offset = bytes.at(6)
                    num(offset) + num(live.size) + num(generation) +
                        packed(live.copyOfRange(offset, minOf(live.size, offset + 160)))
                }
                35 -> {
                    flags += bytes.u(6)
                    if (bytes.u(6) and 1 != 0) live = byteArrayOf()
                    val records = unpacked(bytes, 7)
                    assertTrue(records.size <= 256)
                    ShrubTone(0, records) // every frame must end at a record boundary
                    live += records
                    num(++generation)
                }
                37 -> {
                    val first = bytes.at(6)
                    val page = ByteArray(minOf(12, 128 - first) * 18)
                    for (i in 0 until page.size / 18) if (rows[first + i] != null) page[i * 18 + 1] = 1
                    num(first) + num(128) + page
                }
                41 -> {
                    check(backedUp && bytes.u(6) == 0 && staged.size == bytes.at(7, 5))
                    staged += unpacked(bytes, 12)
                    byteArrayOf()
                }
                42 -> {
                    write()
                    val header = unpacked(bytes, 7)
                    assertEquals(224, header.size)
                    header.copyInto(staged)
                    image = staged
                    staged = ByteArray(512)
                    byteArrayOf()
                }
                43 -> { write(); image = null; byteArrayOf() }
                44 -> when (bytes.u(6)) {
                    0 -> {
                        val record = rows[bytes.u(7)]!!
                        val offset = bytes.at(8)
                        val part = record.copyOfRange(offset, minOf(record.size, offset + 17))
                        byteArrayOf(0, bytes[7], 1, 2) + ByteArray(16) + num(record.size) + num(offset) +
                            if (incomplete) byteArrayOf() else packed(part)
                    }
                    1 -> {
                        write()
                        to = bytes.u(7)
                        data = ByteArray(bytes.at(8))
                        crc = bytes.at(10, 5)
                        byteArrayOf(1)
                    }
                    2 -> {
                        var offset = bytes.at(7)
                        bytes.copyOfRange(9, bytes.lastIndex).toList().chunked(8).forEach { group ->
                            group.drop(1).forEachIndexed { i, b ->
                                data[offset++] = (b.toInt() or (((group[0].toInt() shr i) and 1) shl 7)).toByte()
                            }
                        }
                        byteArrayOf(2)
                    }
                    3 -> {
                        assertEquals(crc, StoredArchive.crc(data))
                        if (!ignoreCommit) rows[to] = data
                        byteArrayOf(3)
                    }
                    4 -> { write(); rows[bytes.u(7)] = null; byteArrayOf(4) }
                    else -> error("Unexpected slot operation")
                }
                45 -> num(128) + num(1) + num(70000, 5) + num(73440, 5) + byteArrayOf(3)
                46 -> {
                    val offset = bytes.at(7, 5)
                    val block = if (bytes.u(6) == 0) image ?: byteArrayOf() else byteArrayOf()
                    byteArrayOf(bytes[6]) + num(offset, 5) + num(block.size, 5) +
                        packed(block.copyOfRange(offset, minOf(block.size, offset + 256)))
                }
                47 -> when (bytes.u(6)) {
                    5 -> {
                        assertEquals(2, bytes.u(7))
                        category = bytes[8]
                        liveName = bytes.copyOfRange(9, 25)
                        byteArrayOf(5)
                    }
                    0 -> byteArrayOf(0) + midi.flatMap { num(it).toList() }.toByteArray()
                    1 -> { write(); midi = List(128) { bytes.at(7 + it * 2) }; byteArrayOf(1) }
                    17 -> byteArrayOf(17) + num(0) + num(kit.size) + num(0) + packed(kit)
                    18 -> {
                        when (bytes.u(7)) {
                            1 -> { write(); data = ByteArray(bytes.at(8)); crc = bytes.at(10, 5) }
                            2 -> unpacked(bytes, 10).copyInto(data, bytes.at(8))
                            3 -> { assertEquals(crc, StoredArchive.crc(data)); kit = data }
                        }
                        byteArrayOf(18)
                    }
                    else -> error("Unexpected system command")
                }
                else -> error("Unexpected request")
            }
            response = bytes.copyOf(4) + (cmd + 16).toByte() + bytes[5] + 0.toByte() + body + (-9).toByte()
        }
        override fun receive(timeoutMs: Long) = response.also { response = null }
        override fun close() = Unit
        val target = FleetDevice("fm", "FM", endpoint = endpoint, identity = FirmwareIdentity.fromProduct("FM-1_901"))
        fun read() = session().readBanks(this, BankReadRequest(target, FirmwareSounds.SHRUB))
        fun sendBank(raw: ByteArray, slot: Int = 0, failBackup: Boolean = false): SoundTransferResult {
            val selection = UserBankSelection(UserBank.parse(raw), 0, slot)
            val request = BankTransferRequest(target, FirmwareSounds.SHRUB, emptySet(), selection)
            return session().sendBanks(this, request, null) {
                if (failBackup) error("Disk full")
                assertContentEquals(rows[7], ShrubFile.parse(it).slots[7]?.raw)
                backedUp = true
            }
        }
    }

    private fun session() = FlashSession({ _, _ -> error("No reconnect") }, { _, _ -> }, now = { 0L })

    @Test fun verifyProfileAndBackupBeforeAnyWrite() {
        assertNull(FirmwareSounds.forDevice(FirmwareIdentity.fromProduct("FM-1_901")))
        val device = Device()
        device.version = "V1.01"
        assertFails { device.sendBank(preset()) }
        assertEquals(listOf(32), device.requests)
        device.version = "V2.75"
        device.incomplete = true
        assertFails { device.sendBank(preset()) }
        device.incomplete = false
        assertFails { device.sendBank(preset(), failBackup = true) }
        assertEquals(0, device.writes)
    }

    private fun bassTable(): ByteArray {
        val wave = ByteArray(512 + 544)
        "SHWT".encodeToByteArray().copyInto(wave)
        wave[4] = 1
        wave[6] = 1
        "BASS".encodeToByteArray().copyInto(wave, 32)
        wave[38] = 1
        for (i in 512 until wave.size) wave[i] = i.toByte()
        Protocol.little(544, 4).copyInto(wave, 16)
        Protocol.little(StoredArchive.crc(wave.copyOfRange(512, wave.size)).toLong(), 4).copyInto(wave, 20)
        return wave
    }

    @Test fun liveSoundIncludesCustomWaveAndFailsWhenItIsMissing() {
        val device = Device()
        session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { session ->
            session.start()
            assertFails { session.capture("Missing") }
            device.image = bassTable()
            val preset = ShrubFile.parse(session.capture("Bass"))
            val restored = bank().withPreset(preset, 24)
            assertContentEquals(device.live, restored.slots[24]!!.tone.patch)
            assertContentEquals(device.image!!.copyOfRange(512, 1056), restored.waves[0]!!.copyOfRange(512, 1056))
            assertEquals(0, device.writes)
            assertTrue(device.requests.all { it in listOf(32, 33, 34, 46) })
        }
    }

    @Test fun liveLoadsFullBankSlotAndInitWithoutPatternsOrFlashWrites() {
        val device = Device()
        val data = shrubFields.filter { (key, field) -> key < 511 && field.spec.accepts(field.initial) }
            .entries.fold(byteArrayOf()) { bytes, (key, field) -> bytes + shrubRecord(key, field.initial) }
        assertTrue(data.size > 512)
        val source = UserBank.parse(bank(row("FIRST", data)).bytes())
        session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
            live.start()
            assertFails { live.load(source, 1) }
            assertTrue(device.flags.isEmpty())
            val loaded = live.load(source, 7)
            assertEquals("FIRST", loaded.name)
            assertEquals(2, loaded.synth!![511])
            assertEquals(3, device.flags.first())
            assertTrue(device.flags.drop(1).dropLast(1).all { it == 2 })
            assertEquals(0, device.flags.last())
            assertContentEquals(data, device.live)
            val init = live.load(UserBank.parse(preset(byteArrayOf())), 0)
            assertEquals("PAD", init.name)
            assertEquals(1, device.flags.last())
            assertTrue(device.live.isEmpty())
            live.heartbeat()
            assertEquals(0, device.writes)
        }
    }

    @Test fun liveRequiresMatchingUserTablesBeforeReplacingPatch() {
        val device = Device()
        device.image = bassTable()
        session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
            live.start()
            val source = UserBank.parse(live.capture("BASS"))
            device.image = null
            assertFailsWith<InvalidInput> { live.load(source, 0) }
            device.image = bassTable().apply {
                this[512]++
                Protocol.little(StoredArchive.crc(copyOfRange(512, size)).toLong(), 4).copyInto(this, 20)
            }
            assertFailsWith<InvalidInput> { live.load(source, 0) }
            assertTrue(device.flags.isEmpty())
            device.image = bassTable()
            assertEquals("BASS", live.load(source, 0).name)
            assertEquals(listOf(1), device.flags)
            assertEquals(0, device.writes)
        }
    }

    @Test fun changedWaveMidiAndDrumsAreWrittenOnceAndReadBack() {
        val device = Device()
        val wave = bassTable()
        val kit = patterns.copyOf().apply { this[1] = 17 }
        val mapping = map.toMutableList().apply { this[33] = 511 }
        val next = ShrubFile.capture(device.rows, listOf(wave, null, null), mapping, kit)
        device.sendBank(next.bytes())
        assertEquals(3, device.writes)
        assertContentEquals(wave, device.image)
        assertContentEquals(kit, device.kit)
        assertEquals(mapping, device.midi)
        device.sendBank(next.bytes())
        assertEquals(3, device.writes)
        device.sendBank(bank().bytes())
        assertNull(device.image)
        assertEquals(6, device.writes)
    }

    @Test fun roundTripReadDiffWriteAndVerify() {
        val device = Device()
        val copy = device.read()
        assertEquals("SHRUB-backup.shrubbank", copy.filename)
        assertContentEquals(row("ONE"), ShrubFile.parse(copy.bytes()).slots[7]!!.raw)
        assertEquals(0, device.writes)
        assertEquals(SoundTransferResult.INSTALLED, device.sendBank(copy.bytes()))
        assertEquals(0, device.writes)
        assertEquals(SoundTransferResult.INSTALLED, device.sendBank(preset(), 127))
        assertEquals(1, device.writes)
        assertContentEquals(row("ONE"), device.rows[7])
        assertEquals("PAD", ShrubRecord(device.rows[127]!!).name)
        assertEquals(SoundTransferResult.INSTALLED, device.sendBank(copy.bytes()))
        assertNull(device.rows[127])
        device.ignoreCommit = true
        assertFails { device.sendBank(preset(), 8) }
    }
}
