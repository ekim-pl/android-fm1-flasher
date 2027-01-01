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

    @Test fun detectedFieldsUseOnlyObservedValuesAndKeepRecordOrder() {
        fun patch(low: Byte) = byteArrayOf(-1, 3, -1, low, -128, 10, 1, 4, 149.toByte(), 3, 7, 8, 9)
        val rows = MutableList<ByteArray?>(128) { null }
        rows[1] = row("ONE", patch(1))
        rows[2] = row("TWO", patch(2))
        rows[3] = row("THREE", byteArrayOf())
        val bank = ShrubFile.capture(rows, empty, map, patterns).bytes()
        val voices = SoundBank.describe("a", "Bank", UserBank.parse(bank)).voices
        val synth = voices.getValue(1).synth
        val fields = synth.detectedShrubFields
        assertEquals(setOf(149, 510), fields.map { it.id }.toSet())
        assertTrue(fields.single { it.id == 149 }.choices.isEmpty())
        val field = fields.single { it.id == 510 }
        assertEquals(setOf(32769, 32770), field.choices.keys)
        assertEquals(32769, field.value)
        assertFails { synth.edit(mapOf(510 to 32771)) }
        assertFails { voices.getValue(3).synth.edit(mapOf(510 to 32769)) }
        val changed = edit(bank, SoundEdit(SoundEditKind.SYNTH, 1, parameters = mapOf(510 to 32770)))
        val saved = ShrubFile.parse(changed)
        assertContentEquals(patch(2), saved.slots[1]!!.tone.patch)
        assertContentEquals(rows[2], saved.slots[2]!!.raw)
        assertContentEquals(rows[1], ShrubFile.parse(bank).slots[1]!!.raw)
    }

    @Test fun detectedFieldsExcludeTableNamesAndKeepAmbiguousRecordsReadOnly() {
        val rows = MutableList<ByteArray?>(128) { null }
        rows[1] = row("ONE", byteArrayOf(-1, 3, 61, 65, 0, -22, 1, 0, -21, 1, 0, -70, 1, 2))
        rows[2] = row("TWO", byteArrayOf(-22, 2, 1, 0, -21, 1, 1, -21, 1, 2, -70, 1, 4))
        val file = UserBank.parse(ShrubFile.capture(rows, empty, map, patterns).bytes())
        val patch = SynthPatch.read(file, 0, 1)
        assertEquals(setOf(234, 235, 186), patch.detectedShrubFields.map { it.id }.toSet())
        assertTrue(patch.detectedShrubFields.all { it.choices.isEmpty() })
        assertFails { patch.edit(mapOf(235 to 1)) }
        assertFails { patch.edit(mapOf(186 to 4)) }
    }

    @Test fun liveOffersDeviceValuesChecksReadbackAndRebasesAfterLoad() {
        fun patch(low: Byte) = byteArrayOf(-1, 3, -1, low, -128)
        val device = compatibleUpdate().apply {
            live = patch(1)
            rows[7] = row("OTHER", patch(2) + byteArrayOf(-1, 2, -2, 1))
            rows[8] = row("THIRD", patch(3) + byteArrayOf(-1, 2, -2, 2))
        }
        session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
            val field = live.start().synth!!.detectedShrubFields.single()
            assertEquals(setOf(32769, 32770, 32771), field.choices.keys)
            assertTrue(field.choices.getValue(32770).contains("008 OTHER"))
            assertFails { live.change(mapOf(510 to 32772, 10 to 1)) }
            assertFails { live.change(mapOf(509 to 1)) }
            assertTrue(device.flags.isEmpty())
            live.change(mapOf(510 to 32770))
            assertContentEquals(patch(2), ShrubFile.parse(live.capture("CHECK")).slots[0]!!.tone.patch)
            live.change(mapOf(510 to 32769))
            assertContentEquals(patch(1), device.live)
            assertEquals(listOf(0, 0), device.flags)
            val pages = device.requests.count { it == 37 }
            val loaded = live.load(UserBank.parse(preset(byteArrayOf(-1, 2, -2, 1))), 0)
            assertEquals(setOf(1, 2), loaded.synth!!.detectedShrubFields.single().choices.keys)
            assertEquals(pages, device.requests.count { it == 37 })
            assertFails { live.change(mapOf(510 to 32770)) }
            device.ignoreEdit = true
            assertFailsWith<OperationFailed> { live.change(mapOf(509 to 2)) }
            device.generation++
            assertFailsWith<OperationFailed> { live.change(mapOf(509 to 2)) }
            assertEquals(listOf(0, 0, 1, 0), device.flags)
        }
        assertEquals(0, device.writes)
        assertFalse(46 in device.requests)
    }

    @Test fun liveBlocksConflictingWidthsDuplicatesAndIncompleteBankReads() {
        for (incomplete in listOf(false, true)) {
            val device = compatibleUpdate().apply {
                this.incomplete = incomplete
                live = byteArrayOf(-22, 2, 1, 0, -21, 1, 1, -21, 1, 2, -1, 2, -1, 1)
                rows[7] = row("OTHER", byteArrayOf(-22, 1, 2, -21, 1, 3, -1, 2, -1, 2))
            }
            session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
                val fields = live.start().synth!!.detectedShrubFields
                assertEquals(if (incomplete) emptyList() else listOf(510),
                    fields.filter { it.choices.isNotEmpty() }.map { it.id })
                assertFails { live.change(mapOf(234 to 2)) }
                assertFails { live.change(mapOf(235 to 3)) }
                if (incomplete) assertFails { live.change(mapOf(510 to 2)) }
                assertTrue(device.flags.isEmpty())
                live.change(mapOf(10 to 1))
            }
        }
    }

    @Test fun detectedRangesAllowIntermediateCodesAndKeepSignedCurveOrder() {
        val raw = byteArrayOf(-4, 2, 1, 0, -1, 2, 93, -1, -1, 2, 91, 4, -22, 1, 1)
        val patch = SynthPatch.read(UserBank.parse(preset(raw)), 0, 0)
        val fields = patch.detectedShrubFields.associateBy { it.id }
        val curve = assertNotNull(fields.getValue(348).range)
        assertEquals(-1, curve.position(255))
        assertEquals(129, curve.code(-127))
        assertEquals(0, curve.code(0))
        assertEquals(127, curve.code(127))
        val parameters = mapOf(252 to 43210, 348 to 129, 346 to 27, 234 to 0)
        val saved = edit(preset(raw), SoundEdit(SoundEditKind.SYNTH, 0, parameters = parameters))
        assertContentEquals(byteArrayOf(-4, 2, -54, -88, -1, 2, 93, -127, -1, 2, 91, 27, -22, 1, 0),
            ShrubFile.parse(saved).slots[0]!!.tone.patch)
        for ((key, value) in listOf(252 to -1, 252 to 65536, 348 to 128, 348 to 256, 348 to -1,
            346 to 22, 346 to 23, 346 to 28, 234 to 2, 253 to 10)) {
            assertFails { patch.edit(mapOf(key to value)) }
        }
    }

    @Test fun liveAcceptsFullRangesAndCanLeaveAnOmittedDefault() {
        val device = compatibleUpdate().apply { live = byteArrayOf(-4, 2, 1, 0) }
        session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
            live.start()
            assertFails { live.change(mapOf(252 to 65536)) }
            assertTrue(device.flags.isEmpty())
            live.change(mapOf(252 to 43210))
            assertContentEquals(byteArrayOf(-4, 2, -54, -88), device.live)
            live.change(mapOf(252 to 0))
            assertTrue(device.live.isEmpty())
            live.change(mapOf(252 to 65535))
            assertContentEquals(byteArrayOf(-4, 2, -1, -1), device.live)
            device.live = byteArrayOf()
            assertFailsWith<OperationFailed> { live.change(mapOf(252 to 1)) }
            assertEquals(3, device.flags.size)
        }
    }

    @Test fun detectedRangesExcludeMalformedAndDrawnFields() {
        val raw = byteArrayOf(-4, 2, 1, 0, -1, 4, 75, 1, 2, 3, -1, 2, 93, -128, -22, 2, 1, 0)
        val patch = SynthPatch.read(UserBank.parse(preset(raw)), 0, 0)
        assertTrue(patch.detectedShrubFields.all { it.choices.isEmpty() && it.range == null })
        for (id in listOf(252, 330, 348, 234)) assertFails { patch.edit(mapOf(id to 1)) }
    }

    private val drawing = byteArrayOf(-1, 17, 75, 3, 0, 0, 1, 0, -128, 0, 64, 2, 0, 7, -1, -1, 3, 0, -128)
    private val harmonics = byteArrayOf(-107, 48) + ByteArray(48) { it.toByte() }

    @Test fun editsHarmonicsPointsAndRackTogetherWithoutTouchingOtherBytes() {
        val original = harmonics + drawing + byteArrayOf(-70, 1, 1, -1, 2, -1, 13)
        val file = UserBank.parse(preset(original))
        val synth = SynthPatch.read(file, 0, 0)
        val groups = synth.shrubGroups.associateBy { it.id }
        val rack = groups.getValue(186)
        val osc = groups.getValue(149)
        val shape = groups.getValue(330)
        assertEquals(listOf(1, 5, 6, 7, 8, 0, 0), rack.slots())
        val changes = mapOf(osc.key(23) to 255, osc.key(47) to 128, shape.key(3) to 0,
            shape.key(4) to 50000, shape.key(5) to 200, rack.key(0) to rack.assign(0, 5))
        val saved = edit(preset(original), SoundEdit(SoundEditKind.SYNTH, 0, parameters = changes))
        val patch = ShrubFile.parse(saved).slots[0]!!.tone.patch
        val expected = original.copyOf()
        expected[25] = -1
        expected[49] = -128
        byteArrayOf(0, 0, 80, -61, -56).copyInto(expected, 59)
        expected[71] = 5
        assertContentEquals(expected + byteArrayOf(-69, 1, 1), patch)
        val loaded = SynthPatch.read(UserBank.parse(saved), 0, 0)
        assertEquals(listOf(5, 1, 6, 7, 8, 0, 0), loaded.shrubGroups.single { it.id == 186 }.slots())
        for ((key, value) in listOf(osc.key(23) to 256, shape.key(0) to 1, shape.key(6) to 65534,
            shape.key(4) to -1, shape.key(5) to 256, rack.key(0) to 17, rack.key(0) to 12, 330 to 4))
            assertFails { synth.edit(mapOf(key to value)) }
    }

    @Test fun malformedGroupsStayOpaqueAndVerticalSegmentsAreValid() {
        val old = preset(drawing).decodeToString().replace("2.75", "2.50").encodeToByteArray()
        val legacy = SynthPatch.read(UserBank.parse(old), 0, 0)
        assertTrue(legacy.shrubGroups.isEmpty())
        assertFails { legacy.edit(mapOf(330 * 128 + 1 to 5)) }
        for (invalid in listOf(harmonics + harmonics, byteArrayOf(-107, 1, 1),
            drawing.copyOf().apply { this[3] = 4 }, drawing.copyOf().apply { this[4] = 1 },
            byteArrayOf(-70, 1, 5), byteArrayOf(-70, 1, 14), byteArrayOf(-70, 1, 1, -70, 1, 1))) {
            assertTrue(SynthPatch.read(UserBank.parse(preset(invalid)), 0, 0).shrubGroups.isEmpty())
        }
        val vertical = drawing.copyOf().apply { this[10] = 0 }
        assertEquals(330, SynthPatch.read(UserBank.parse(preset(vertical)), 0, 0).shrubGroups.single().id)
    }

    @Test fun insertAndDeletePointsRoundTripWithOtherRecordsAndSidecars() {
        val second = drawing.copyOf().apply { this[2] = 76 }
        val original = drawing + harmonics + second + raw
        val bank = bank(row("TEST", original)).bytes()
        val synth = SynthPatch.read(UserBank.parse(bank), 0, 7)
        val shape = synth.shrubGroups.single { it.id == 330 }
        val other = synth.shrubGroups.single { it.id == 331 }
        val added = shape.insertAfter(0)
        assertEquals(listOf(8192, 1, 128), added.values.subList(3, 6))
        assertEquals(shape.values, added.removePoint(1).values)
        val edits = added.drawingParameters() + other.removePoint(1).drawingParameters() +
            (149 * 128 to 191) + (10 to -4)
        val saved = edit(bank, SoundEdit(SoundEditKind.SYNTH, 7, parameters = edits))
        val next = SynthPatch.read(UserBank.parse(saved), 0, 7)
        val groups = next.shrubGroups.associateBy { it.id }
        assertEquals(added.values, groups.getValue(330).values)
        assertEquals(other.removePoint(1).values, groups.getValue(331).values)
        assertEquals(191, groups.getValue(149).values[0])
        assertEquals(-4, next[10])
        val before = ShrubFile.parse(bank).slots[7]!!
        val after = ShrubFile.parse(saved).slots[7]!!
        assertEquals(before.raw.takeLast(patterns.size + 5), after.raw.takeLast(patterns.size + 5))
        val resized = synth.edit(added.drawingParameters())
        assertEquals(synth.shrubSize + 5, resized.shrubSize)
        assertEquals(synth, resized.edit(shape.drawingParameters()))
        assertFails { synth.edit(added.drawingParameters() - added.key(1)) }
        assertFails { synth.edit(added.drawingParameters() + (added.key(15) to 0)) }
    }

    @Test fun pointBoundsAndVerticalSegmentsArePreserved() {
        val original = ShrubTone(0, drawing).groups.single()
        assertFails { original.removePoint(0) }
        assertFails { original.removePoint(2) }
        assertFails { original.insertAfter(2) }
        val two = original.removePoint(1)
        assertFails { two.removePoint(1) }
        val vertical = original.updated(mapOf(original.key(3) to 0))
        assertEquals(0, vertical.insertAfter(0).values[3])
        var shape = two
        repeat(31) { shape = shape.insertAfter(0) }
        assertEquals(33, shape.pointCount)
        assertFails { shape.insertAfter(1) }
        assertEquals(166, shape.payloads().getValue(330).size)
    }

    @Test fun liveReplacesWholeDrawingAcrossSizeChangesAndChecksReadback() {
        val device = compatibleUpdate().apply { live = drawing.copyOf() }
        session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
            val start = live.start().synth!!.shrubGroups.single()
            var shape = start
            repeat(30) { shape = shape.insertAfter(1) }
            live.change(shape.drawingParameters())
            assertEquals(169, device.live.size)
            live.change(mapOf(shape.key(94) to 4567))
            assertEquals(4567, ShrubTone(0, device.live).groups.single().values[94])
            live.change(start.removePoint(1).drawingParameters())
            assertEquals(14, device.live.size)
            live.change(start.drawingParameters())
            assertContentEquals(drawing, device.live)
            device.ignoreEdit = true
            assertFailsWith<OperationFailed> { live.change(start.insertAfter(0).drawingParameters()) }
            assertEquals(List(5) { 0 }, device.flags)
            assertEquals(0, device.writes)
        }
    }

    @Test fun liveChangesOneWholeDrawingAndChecksItsReadback() {
        val device = compatibleUpdate().apply { live = drawing.copyOf() }
        session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
            val shape = live.start().synth!!.shrubGroups.single()
            assertFails { live.change(mapOf(shape.key(0) to 1)) }
            assertFails { live.change(mapOf(58 to 123)) }
            assertTrue(device.flags.isEmpty())
            live.change(mapOf(shape.key(4) to 65535))
            assertContentEquals(drawing.copyOf().apply { this[11] = -1; this[12] = -1 }, device.live)
            device.ignoreEdit = true
            assertFailsWith<OperationFailed> { live.change(mapOf(shape.key(4) to 100)) }
            assertEquals(listOf(0, 0), device.flags)
            assertEquals(0, device.writes)
        }
    }

    @Test fun liveDetectsUnknownFieldsWithoutSendingAnEdit() {
        val device = compatibleUpdate().apply { live = byteArrayOf(-1, 2, -1, 12) }
        session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
            val synth = assertNotNull(live.start().synth)
            val field = synth.detectedShrubFields.single()
            assertEquals(510, field.id)
            assertTrue(field.choices.isEmpty())
            assertFails { live.change(mapOf(510 to 1)) }
            assertFalse(35 in device.requests)
        }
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
        var parameterCount = 511
        var layout = 1
        var protocol = 8
        var helloTail = byteArrayOf()
        var response: ByteArray? = null
        var backedUp = false
        var incomplete = false
        var ignoreCommit = false
        var ignoreEdit = false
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
                32 -> num(protocol) + num(layout, 5) + num(parameterCount) + num(100) + num(128) + num(90) + 0.toByte() +
                    version.encodeToByteArray() + 0.toByte() + helloTail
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
                    if (!ignoreEdit) {
                        // Model replacement when the working patch contains just the edited record.
                        val sameDrawing = live.size >= 3 && records.size >= 3 && live[0] == (-1).toByte() &&
                            records[0] == live[0] && live.u(2) in 75..78 && live[2] == records[2]
                        live = if (bytes.u(6) == 0 && (sameDrawing ||
                            live.size == records.size && live.take(2) == records.take(2))) records else live + records
                    }
                    if (live.contentEquals(byteArrayOf(-4, 2, 0, 0))) live = byteArrayOf()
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
        fun sendBank(raw: ByteArray, slot: Int = 0, failBackup: Boolean = false,
                     afterBackup: () -> Unit = {}): SoundTransferResult {
            val selection = UserBankSelection(UserBank.parse(raw), 0, slot)
            val request = BankTransferRequest(target, FirmwareSounds.SHRUB, emptySet(), selection)
            return session().sendBanks(this, request, null) {
                if (failBackup) error("Disk full")
                assertContentEquals(rows[7], ShrubFile.parse(it).slots[7]?.raw)
                backedUp = true
                afterBackup()
            }
        }
    }

    private fun session() = FlashSession({ _, _ -> error("No reconnect") }, { _, _ -> }, now = { 0L })

    @Test fun shrub291LiveAndBankExportsKeepFirmwareVersion() {
        val device = Device().apply {
            version = "V2.91"
            parameterCount = 517
            live = byteArrayOf()
        }
        session().liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
            val init = live.start()
            assertFalse(init.controls(assertNotNull(init.synth)).any { it.id >= 511 })
            assertFails { live.change(mapOf(511 to 1)) }
            live.change(mapOf(10 to -7))
            val saved = live.capture("Check")
            val file = ShrubFile.parse(saved)
            assertEquals("2.91", file.json.getValue("shrub").jsonPrimitive.content)
            assertEquals(-7, file.slots.first()!!.tone[10])
            val edited = edit(saved, SoundEdit(SoundEditKind.SYNTH, 0, parameters = mapOf(10 to -5)))
            assertEquals(-5, live.load(UserBank.parse(edited), 0).synth!![10])
        }
        val copy = ShrubFile.parse(device.read().bytes())
        assertEquals("2.91", ShrubFile.parse(copy.extract(7)).json.getValue("shrub").jsonPrimitive.content)
        assertEquals(0, device.writes)
        assertEquals(SoundTransferResult.INSTALLED, device.sendBank(copy.bytes()))
        assertEquals(0, device.writes)
        assertEquals(SoundTransferResult.INSTALLED, device.sendBank(copy.extract(7), 12))
        assertContentEquals(device.rows[7], device.rows[12])
        assertEquals(1, device.writes)
    }

    @Test fun changingToAnotherSupportedShrubVersionAfterBackupStopsTheWrite() {
        val device = Device()
        assertFailsWith<OperationFailed> {
            device.sendBank(preset()) {
                device.version = "V2.91"
                device.parameterCount = 517
            }
        }
        assertTrue(device.backedUp)
        assertEquals(32, device.requests.last())
        assertEquals(0, device.writes)
    }

    private fun compatibleUpdate() = Device().apply {
        version = "V2.92"
        parameterCount = 517
        layout = 0x156B444B
        live = byteArrayOf()
    }

    @Test fun compatibleUpdatesUseTheReportedVersionForLiveAndBanks() {
        for (version in listOf("2.92", "2.93", "2.94", "2.100", "2.91.1")) {
            val device = compatibleUpdate().apply {
                this.version = "V$version"
                if (version == "2.93") helloTail = byteArrayOf(0, 1, 2, 3, 9)
                if (version == "2.94") helloTail = byteArrayOf(0, 1, 2, 3, 9, 0, 127, 42)
            }
            val probe = session()
            assertNull(probe.probeShrub(device, FirmwareIdentity("FM-1", "900")))
            assertTrue(device.requests.isEmpty())
            assertEquals(version, probe.probeShrub(device, device.target.identity!!))
            assertEquals(listOf(32), device.requests)
            probe.liveSession(device, device.target, FirmwareSounds.SHRUB).use { live ->
                assertEquals(version, live.start().shrubVersion)
                live.change(mapOf(10 to -7))
                val saved = live.capture("Updated")
                val file = ShrubFile.parse(saved)
                assertEquals(version, file.json.getValue("shrub").jsonPrimitive.content)
                assertEquals(version, live.load(UserBank.parse(saved), 0).shrubVersion)
            }
            val bank = ShrubFile.parse(device.read().bytes())
            val slot = bank.extract(7)
            assertEquals(version, ShrubFile.parse(slot).json.getValue("shrub").jsonPrimitive.content)
            assertEquals(SoundTransferResult.INSTALLED, device.sendBank(slot, 12))
            assertContentEquals(device.rows[7], device.rows[12])
        }
    }

    @Test fun appendedHelloFieldsMayChangeWithoutChangingIdentityOrExportedData() {
        val device = compatibleUpdate().apply {
            version = "V2.94"
            helloTail = byteArrayOf(1, 2, 3, 4, 15)
        }
        val original = device.read().bytes()
        device.helloTail += byteArrayOf(127)
        assertContentEquals(original, device.read().bytes())
        val result = device.sendBank(preset()) {
            device.helloTail = device.helloTail.copyOf(5) + ByteArray(64) { it.toByte() }
        }
        assertEquals(SoundTransferResult.INSTALLED, result)
        assertEquals(1, device.writes)
    }

    @Test fun changedShrubUnitAfterBackupStopsTheWriteEvenOnIdenticalFirmware() {
        val device = compatibleUpdate().apply {
            version = "V2.93"
            helloTail = byteArrayOf(1, 0, 0, 0, 0, 42, 0)
        }
        assertFailsWith<OperationFailed> {
            device.sendBank(preset()) { device.helloTail[0] = 2 }
        }
        assertTrue(device.backedUp)
        assertEquals(0, device.writes)
    }

    @Test fun unknownLayoutProtocolOrVersionCannotAuthorizeEditing() {
        val incompatible = listOf(
            compatibleUpdate().apply { helloTail = ByteArray(4) },
            compatibleUpdate().apply { helloTail = byteArrayOf(0, 1, 2, 3, 16) },
            compatibleUpdate().apply { helloTail = byteArrayOf(0, 1, 2, 3, 16, 0, 0) },
            compatibleUpdate().apply { layout++; helloTail = ByteArray(8) },
            compatibleUpdate().apply { layout++ },
            compatibleUpdate().apply { protocol++ },
            compatibleUpdate().apply { parameterCount++ },
            compatibleUpdate().apply { version = "V3.00" },
            compatibleUpdate().apply { version = "V2.92-beta" },
            compatibleUpdate().apply { version = "V2.92\u0000extra" },
        )
        for (device in incompatible) {
            assertNull(session().probeShrub(device, device.target.identity!!))
            assertFailsWith<OperationFailed> { device.sendBank(preset()) }
            assertEquals(listOf(32, 32), device.requests)
            assertEquals(0, device.writes)
        }
    }

    @Test fun mismatchedShrubVersionsAndParameterCountsStopAtHello() {
        for ((v, count) in listOf("V2.75" to 517, "V2.91" to 511, "V2.92" to 517)) {
            val device = Device().apply { version = v; parameterCount = count }
            assertFails { device.sendBank(preset()) }
            assertEquals(listOf(32), device.requests)
            assertEquals(0, device.writes)
        }
    }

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
