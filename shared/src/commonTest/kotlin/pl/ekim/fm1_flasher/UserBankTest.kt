package pl.ekim.fm1_flasher

import kotlin.test.*

class UserBankTest {
    private fun frame(head: ByteArray, start: Int, size: Int) = head.copyOf(size).also {
        it[size - 2] = ((start until size - 2).sumOf { i -> it[i].toInt() } and 127).toByte()
        it[size - 1] = -9
    }

    private fun single(bank: Int, slot: Int) = frame(
        byteArrayOf(-16, 0, 32, 51, 1, 5, 16, bank.toByte(), slot.toByte()).copyOf(249) +
            "SLOT $slot".encodeToByteArray(), 5, 267)

    private fun extra(bank: Int, slot: Int) =
        frame(byteArrayOf(-16, 125, 73, 88, 1, bank.toByte(), slot.toByte(), 21, 33), 4, 31)

    private fun midi(track: ByteArray): ByteArray {
        val events = track + byteArrayOf(0, -1, 47, 0)
        return "MThd".encodeToByteArray() + byteArrayOf(0, 0, 0, 6, 0, 0, 0, 1, 1, -32) +
            "MTrk".encodeToByteArray() + Protocol.little(events.size.toLong(), 4).reversedArray() + events
    }

    private fun correctCrc(data: ByteArray): ByteArray {
        for ((start, end, field) in listOf(Triple(32, data.size, 12), Triple(0, 28, 28))) {
            Protocol.little(StoredArchive.crc(data.copyOfRange(start, end)).toLong(), 4).copyInto(data, field)
        }
        return data
    }

    private fun super16(): ByteArray {
        val image = ByteArray(8032 + 9)
        "S16K".encodeToByteArray().copyInto(image)
        image[4] = 1
        image[6] = 200.toByte()
        Protocol.little(image.size.toLong(), 4).copyInto(image, 8)
        "TEST".encodeToByteArray().copyInto(image, 32)
        image[53] = 4
        Protocol.little(8032, 4).copyInto(image, 60)
        image[64] = 9
        image[8032] = 1
        return correctCrc(image)
    }

    private fun synthEdit(raw: ByteArray, settings: Map<Int, Int>, copyTo: Int? = null): ByteArray {
        val file = UserBank.parse(raw)
        val ref = SoundBank.describe("a", "Bank", file)
        val slot = ref.voices.keys.first()
        val edits = listOfNotNull(SoundEdit(SoundEditKind.SYNTH, slot, parameters = settings),
            copyTo?.let { SoundEdit(SoundEditKind.COPY, it, slot, "a") })
        return SoundDraft(ref, listOf(ref), edits).encode("Bank") { file }
    }

    private fun synth(raw: ByteArray) = SoundBank.describe("a", "Bank", UserBank.parse(raw))
        .voices.values.first().synth

    @Test fun migrationSkipsOrRelocatesConflictsAndVerifiesExtensionsAndUntouchedBanks() {
        val shimmer = synthEdit(dump(3, 2), mapOf(193 to 201, 256 to 90, 276 to 14))
        val legacy = frame(extra(3, 3).also { it[7] = 20 }, 4, 30)
        val raw = dump(3, 0) + dump(3, 1) + shimmer + dump(3, 3) + legacy
        val source = UserBank.parse(raw)
        val pulse = frame(dump(4, 2).also { "PULSE     ".encodeToByteArray().copyInto(it, 249) }, 5, 267)
        val target = UserBank.parse(pulse + dump(8, 127) + extra(8, 127))
        val a = SoundBank.describe("a", "A", source)
        val b = SoundBank.describe("b", "B", target)
        fun plan(overrides: Map<Int, Int?>) = SoundMigration.plan(a, b, 3, 4, a.voices.keys, overrides)
        val proposed = plan(emptyMap())
        assertFalse(proposed.ready)
        assertEquals(1, proposed.conflicts)
        assertEquals(516, proposed.available(b).first())
        assertFails { proposed.encode(source, target) }
        val skip = plan(mapOf(386 to null))
        assertEquals(3, skip.moved)
        val skipped = UserBank.parse(skip.encode(source, target))
        skip.verify(source, target, skipped)
        assertEquals(setOf(0, 1, 2, 3), skipped.names.getValue(4).keys)
        val move = plan(mapOf(386 to 516))
        assertEquals(4, move.moved)
        val encoded = move.encode(source, target)
        val saved = UserBank.parse(encoded)
        move.verify(source, target, saved)
        assertEquals("PULSE", saved.names.getValue(4).getValue(2))
        assertEquals(30, saved.patches.getValue(4).getValue(3).extension?.size)
        assertEquals(201, SoundBank.describe("new", "", saved).voices.getValue(516).synth[193])
        assertContentEquals(extra(0, 127), saved.patches.getValue(8).getValue(127).extension)
        assertFails { move.verify(source, target, skipped) }
        val changed = UserBank.parse(encoded)
        changed.patches.getValue(8).getValue(127).single[20]++
        assertFails { move.verify(source, target, changed) }
        val badExtra = UserBank.parse(encoded)
        badExtra.patches.getValue(4).getValue(4).extension!![8]++
        assertFails { move.verify(source, target, badExtra) }
        assertFails { move.copy(codec = "unknown").encode(source, target) }
        assertFails { plan(mapOf(386 to 512)) }
        assertFails { plan(mapOf(386 to 640)) }
        assertFails { SoundMigration.plan(a, b, 3, 4, setOf(388)) }
        assertFails { UserBank.parse(dump(3, 2) + frame(extra(3, 2).also { it[4] = 2 }, 4, 31)) }
    }

    @Test fun bulkResolutionReservesEachFreePositionOnlyOnce() {
        val a = SoundBank.describe("a", "", UserBank.parse(dump(3, 0) + dump(3, 1) + dump(3, 2)))
        val partial = (0..126).fold(byteArrayOf()) { bytes, slot -> bytes + dump(4, slot) }
        val b = SoundBank.describe("b", "", UserBank.parse(partial))
        val pending = SoundMigration.plan(a, b, 3, 4, a.voices.keys)
        val moves = pending.resolveOccupied(b, skip = false)
        assertEquals(1, moves.size)
        assertEquals(639, moves[384])
        val next = SoundMigration.plan(a, b, 3, 4, a.voices.keys, moves)
        assertEquals(2, next.conflicts)
        val done = SoundMigration.plan(a, b, 3, 4, a.voices.keys, moves + next.resolveOccupied(b, skip = true))
        assertTrue(done.ready)
        assertEquals(1, done.moved)
    }

    @Test fun migrationRejectsFullBanksInvalidAddressesAndOtherEngines() {
        fun copy(id: String, data: ByteArray) = SoundBank.describe(id, id, UserBank.parse(data))
        val a = copy("a", dump(3, 0))
        val full = copy("b", (0..127).fold(byteArrayOf()) { bytes, slot -> bytes + dump(4, slot) })
        val plan = SoundMigration.plan(a, full, 3, 4, setOf(384))
        assertFalse(plan.ready)
        assertTrue(plan.available(full).isEmpty())
        assertEquals(512, plan.rows.single().duplicate)
        assertFalse(SoundMigration.plan(a, full, 3, 4, setOf(384), mapOf(384 to null)).ready)
        assertFalse(SoundMigration.plan(a, full, 3, 5, emptySet()).ready)
        assertFails { SoundMigration.plan(a, a, 3, 4, setOf(384)) }
        assertFails { SoundMigration.plan(a, copy("s", super16()), 3, 4, setOf(384)) }
        assertFails { SoundMigration.plan(a, copy("c", dump(1, 3)), 3, 4, setOf(384)) }
    }

    @Test fun infektFilterChangesOnlyItsByteAndChecksum() {
        val original = dump(3, 0) + extra(3, 0)
        val result = synthEdit(original, mapOf(40 to 91))
        assertEquals(listOf(49, 265), original.indices.filter { original[it] != result[it] })
        assertEquals(91, synth(result)[40])
        assertEquals(0, synth(original)[40])
        assertEquals(267, synthEdit(dump(3, 0), mapOf(40 to 91)).size)
    }

    @Test fun infektRoutingAndShimmerSurviveCopyAndLegacyExtension() {
        val original = dump(3, 0)
        val edits = mapOf(193 to 201, 139 to 200, 256 to 90, 257 to 3, 276 to 14)
        val edited = synthEdit(original, edits, 1151)
        val ref = SoundBank.describe("a", "Bank", UserBank.parse(edited))
        for (voice in ref.voices.values) for ((key, value) in edits) assertEquals(value, voice.synth[key])
        assertEquals(setOf(384, 1151), ref.voices.keys)
        assertEquals(3, edited[9 + 139].toInt())
        assertEquals(0, edited[9 + 193].toInt())
        val classic = synthEdit(edited, mapOf(193 to 24))
        assertEquals(24, synth(classic)[193])
        assertEquals(0, classic[267 + 8 + 8].toInt())
        val legacy = original + frame(extra(3, 0).also { it[7] = 20 }, 4, 30)
        assertEquals(5, synth(legacy)[276])
        assertEquals(legacy.size, synthEdit(legacy, mapOf(256 to 80)).size)
        assertEquals(legacy.size + 1, synthEdit(legacy, mapOf(276 to 9)).size)
    }

    @Test fun everyInfektControlMapsToAnEditableCodeAndReservedBytesAreBlocked() {
        val raw = dump(3, 0)
        val original = synth(raw)
        assertEquals(194, original.controls.map { it.id }.distinct().size)
        for (control in original.controls) {
            val value = control.options.keys.maxOrNull() ?: control.max
            assertEquals(value, synth(synthEdit(raw, mapOf(control.id to value)))[control.id], control.label)
        }
        for ((key, code) in listOf(240 to 1, 267 to 2, 39 to 128, 42 to -1, 193 to 127, 52 to 4, 276 to 16))
            assertFails { original.edit(mapOf(key to code)) }
        val room = original.adjust(mapOf(117 to 123), 112, 2)
        assertFalse(117 in room)
        assertFails { original.edit(room + (117 to 4)) }
        assertEquals(3, original.edit(room + (117 to 3))[117])
    }

    @Test fun super16PreservesOtherBitsSampleBytesAndLoopFlags() {
        val raw = correctCrc(super16().also {
            it[53] = 5
            it[56] = 0xBD.toByte()
            it[57] = 0xBC.toByte()
            it[58] = 0xE2.toByte()
            it[69] = 16
            it[8040] = 99
        })
        val original = synth(raw)
        assertEquals(13, original[25])
        assertEquals(3, original[26])
        assertEquals(5, original[27])
        assertEquals(28, original[28])
        val settings = mapOf(21 to 1, 23 to 117, 25 to 2, 27 to 6, 36 to 4250)
        val bytes = synthEdit(raw, settings)
        val patch = synth(bytes)
        for ((key, value) in settings) assertEquals(value, patch[key])
        assertEquals(7, bytes[53].toInt())
        assertEquals(0xB2.toByte(), bytes[56])
        assertEquals(0xDC.toByte(), bytes[57])
        assertContentEquals(raw.copyOfRange(72, raw.size), bytes.copyOfRange(72, bytes.size))
        val gain = synthEdit(bytes, mapOf(24 to 0, 29 to 255))
        assertEquals(0x32.toByte(), gain[56])
        assertEquals(255, synth(gain)[29])
        assertFails { patch.edit(mapOf(25 to 16)) }
        assertFails { patch.edit(mapOf(36 to 0)) }
        assertFails { patch.edit(mapOf(36 to 16384)) }
    }

    @Test fun super16RootCompensationAndUndoLeaveOriginalIntact() {
        val raw = correctCrc(super16().also { it[54] = 60; it[69] = 16 })
        val original = synth(raw)
        val up = original.adjust(emptyMap(), 22, 72)
        assertEquals(8192, up[36])
        assertEquals(up, original.adjust(up, 22, 84))
        assertTrue(original.adjust(up, 22, 60).isEmpty())
        assertEquals(4096, original[36])
        assertEquals(8192, synth(synthEdit(raw, up))[36])
    }

    @Test fun editedInfektCopiesRetainExtensionsAndNeverMutateTheirSources() {
        val raw = single(3, 0) + extra(3, 0) + single(3, 4)
        val a = UserBank.parse(raw)
        val b = UserBank.parse(single(5, 23) + extra(5, 23))
        val first = SoundBank.describe("a", "One", a)
        val second = SoundBank.describe("b", "Two", b)
        val copies = listOf(first, second)
        val edits = listOf(
            SoundEdit(SoundEditKind.COPY, 385, 5 * 128 + 23, "b"),
            SoundEdit(SoundEditKind.RENAME, 385, value = "PLUCK"),
            SoundEdit(SoundEditKind.SWAP, 1151, 384),
            SoundEdit(SoundEditKind.CLEAR, 388),
            SoundEdit(SoundEditKind.COPY, 388, 385, "a")
        )
        val draft = SoundDraft(first, copies, edits)
        val saved = draft.encode("Edited") { if (it == "a") a else b }
        val copy = UserBank.parse(saved)
        assertEquals(mapOf(3 to mapOf(1 to "PLUCK", 4 to "PLUCK"), 8 to mapOf(127 to "SLOT 0")), copy.names)
        assertContentEquals(extra(0, 1), copy.patches.getValue(3).getValue(1).extension)
        assertContentEquals(extra(0, 127), copy.patches.getValue(8).getValue(127).extension)
        assertEquals(UserBank.parse(raw).names, a.names)
        assertEquals("SLOT 23", b.names[5]?.get(23))
        assertEquals("F128", first.position(1151))
        assertEquals(2, SoundDraft(first, copies, edits.dropLast(1)).voices.size)
    }

    @Test fun editedSuper16RepacksSamplesAndKeepsDestinationCategory() {
        val original = super16()
        val other = correctCrc(super16().also {
            it[52] = 4
            it[53] = 7
            it[54] = 70
            it[55] = 55
            it[56] = -77
            it[8032] = 3
            it[8040] = 21
        })
        val a = SoundBank.describe("a", "Base", UserBank.parse(original))
        val b = SoundBank.describe("b", "Sample", UserBank.parse(other))
        val draft = SoundDraft(a, listOf(a, b), listOf(
            SoundEdit(SoundEditKind.COPY, 17, 0, "b"),
            SoundEdit(SoundEditKind.SWAP, 199, 0),
            SoundEdit(SoundEditKind.RENAME, 17, value = "bass")
        ))
        val result = draft.encode("new name") { UserBank.parse(if (it == "a") original else other) }
        assertEquals(mapOf(17 to "BASS", 199 to "TEST"), UserBank.parse(result).names.getValue(0))
        assertEquals("NEW NAME", result.decodeToString(16, 24))
        assertEquals(8050, draft.bytes)
        assertEquals(0, result[32 + 40 * 17 + 20].toInt())
        assertContentEquals(other.copyOfRange(53, 60), result.copyOfRange(53 + 40 * 17, 60 + 40 * 17))
        assertContentEquals(other.copyOfRange(8032, 8041) + original.copyOfRange(8032, 8041), result.copyOfRange(8032, 8050))
        assertContentEquals(super16(), original)
    }

    @Test fun draftsRejectIncompatibleSourcesAndInvalidSlotsAndBlockOversizeOrEmptySaves() {
        val a = SoundBank.describe("a", "Base", UserBank.parse(super16()))
        val b = SoundBank.describe("b", "Patch", UserBank.parse(single(3, 11)))
        fun change(edit: SoundEdit) = SoundDraft(a, listOf(a, b), listOf(edit))
        assertFails { change(SoundEdit(SoundEditKind.COPY, 1, 395, "b")) }
        assertFails { change(SoundEdit(SoundEditKind.SWAP, 200, 0)) }
        assertFails { change(SoundEdit(SoundEditKind.RENAME, 0, value = "x".repeat(20))) }
        val empty = change(SoundEdit(SoundEditKind.CLEAR, 0))
        assertFalse(empty.valid)
        assertFails { empty.encode("Empty") { UserBank.parse(super16()) } }
        val large = a.copy(voices = mapOf(0 to a.voices.getValue(0).copy(size = 65529)))
        val full = SoundDraft(large, listOf(large), (1..4).map { SoundEdit(SoundEditKind.COPY, it, 0, "a") })
        assertFalse(full.valid)
        assertFails { full.encode("Too large") { UserBank.parse(super16()) } }
    }

    @Test fun midiImportsBecomeReusableSysexFiles() {
        val patch = single(3, 7)
        val source = midi(byteArrayOf(0, -16, -126, 10) + patch.copyOfRange(1, 267))
        assertContentEquals(patch, SoundBank.importBytes(source, FirmwareSounds.INFEKT))
        assertFails { SoundBank.importBytes(source, FirmwareSounds.SUPER16) }
    }

    @Test fun super16ChecksBothCrcsTableOffsetsAndSampleBounds() {
        val image = super16()
        val file = UserBank.parse(image)
        assertEquals(FirmwareSounds.SUPER16, file.firmware)
        assertEquals(mapOf(0 to "TEST"), file.names.getValue(0))
        image.fill(0)
        assertContentEquals(super16(), file.samples)
        for (index in listOf(16, 28, 32, 8040)) {
            assertFails { UserBank.parse(super16().also { it[index]++ }) }
        }
        for (index in listOf(4, 6, 8, 60, 64, 66, 8032)) {
            assertFails { UserBank.parse(correctCrc(super16().also { it[index]++ })) }
        }
        assertFails { UserBank.parse(ByteArray(UserBank.MAX_BYTES + 1)) }
    }

    @Test fun infektHandlesTypeZeroMidiWithExtensionsAndContinuationEvents() {
        val single = single(3, 92)
        val ext = extra(3, 92)
        val event = byteArrayOf(0, -16, -126, 10) + single.copyOfRange(1, 267)
        val x = byteArrayOf(48, -16, 30) + ext.copyOfRange(1, 31)
        val split = byteArrayOf(0, -16, 100) + single.copyOfRange(1, 101) +
            byteArrayOf(1, -9, -127, 38) + single.copyOfRange(101, 267)
        for (bytes in listOf(single + ext, midi(event + x), midi(split + x))) {
            val file = UserBank.parse(bytes)
            assertEquals(mapOf(92 to "SLOT 92"), file.names.getValue(3))
            val patch = file.patches.getValue(3).getValue(92)
            assertEquals(0, patch.single[5].toInt())
            assertEquals(1, patch.single[7].toInt())
            assertContentEquals(extra(0, 92), patch.extension)
        }
    }

    @Test fun malformedMidiWrongSysExAndAmbiguousPatchesCannotReachTheDevice() {
        val patch = single(3, 5)
        for (invalid in listOf(ByteArray(4104), patch + patch, patch + extra(3, 4), patch + extra(4, 5),
            patch + Protocol.upgrade, patch.copyOf(266), patch.copyOf().also { it[10]++ },
            patch + extra(3, 5).also { it[9]++ }, patch + single(1, 1), midi(byteArrayOf(0, -16, 12, 1)),
            midi(byteArrayOf(0, -112, 64, 0)), midi(byteArrayOf(-1, -1, -1, -1, -1)),
            midi(byteArrayOf(0, -16, 1, 0)), midi(byteArrayOf()).copyOf(23))) {
            assertFails { UserBank.parse(invalid) }
        }
    }

    private class Link(product: String) : MidiConnection {
        override val endpoint = Endpoint(3, "usb/1", 5)
        val sent = mutableListOf<ByteArray>()
        val pending = ArrayDeque(listOf(identity(product)))
        override fun send(bytes: ByteArray) { sent += bytes }
        override fun receive(timeoutMs: Long) = pending.removeFirstOrNull()
        override fun close() = Unit
        fun reply(vararg data: Byte) {
            pending.add(byteArrayOf(-16, 125, 66, 85) + data + (-9).toByte())
        }
        fun plan(file: UserBank, source: Int, destination: Int): BankTransferRequest {
            val device = FleetDevice("fm1", "FM-1", endpoint = endpoint,
                identity = FirmwareIdentity.fromProduct(file.firmware.product))
            return BankTransferRequest(device, file.firmware, emptySet(), UserBankSelection(file, source, destination))
        }
    }

    private fun session() = FlashSession({ _, _ -> error("Unexpected reconnect") }, { _, _ -> }, now = { 0L })

    private fun Link.readPlan(firmware: FirmwareSounds, vararg indices: Int) = BankReadRequest(
        FleetDevice("fm1", "FM-1", endpoint = endpoint, identity = FirmwareIdentity.fromProduct(firmware.product)),
        firmware, indices.toSet(),
    )

    private fun dump(bank: Int, slot: Int) =
        frame(single(bank, slot).also { it[5] = 0 }, 5, 267)

    @Test fun infektBackupKeepsBankLettersSlotsAndExtensionsWithoutAnyWriteCommands() {
        val link = Link(FirmwareSounds.INFEKT.product)
        val request = link.readPlan(FirmwareSounds.INFEKT, 5, 0)
        link.reply(65, 4)
        for (bank in listOf(0, 5)) repeat(128) { slot ->
            val filled = slot == 127 || bank == 0 && slot == 0
            if (filled) link.pending.add(dump(1 + bank, slot))
            if (slot == 127) link.pending.add(extra(1 + bank, slot))
            link.reply(83, bank.toByte(), slot.toByte(), if (filled) 0 else 1, if (slot == 127) 1 else 0)
        }
        val backup = session().readBanks(link, request)
        assertEquals("InfeKt_Backup_AF.syx", backup.filename)
        assertEquals(3, backup.count)
        assertContentEquals(dump(3, 0) + dump(3, 127) + extra(3, 127) + dump(8, 127) + extra(8, 127), backup.bytes())
        val file = UserBank.parse(backup.bytes())
        assertEquals(setOf(0, 127), file.names.getValue(3).keys)
        assertEquals(setOf(127), file.names.getValue(8).keys)
        assertTrue(link.plan(file, 8, 4).validSelection())
        assertEquals(258, link.sent.size)
        assertContentEquals(Protocol.identityQuery, link.sent.first())
        assertContentEquals(byteArrayOf(-16, 125, 66, 85, 1, -9), link.sent[1])
        link.sent.drop(2).forEachIndexed { index, command ->
            assertContentEquals(byteArrayOf(-16, 125, 66, 85, 5, if (index < 128) 0 else 5,
                (index % 128).toByte(), -9), command)
        }
    }

    @Test fun infektRejectsMissingCorruptOrMisaddressedDumpsAndEmptyBanks() {
        val ok = byteArrayOf(-16, 125, 66, 85, 83, 0, 0, 0, 0, -9)
        for (replies in listOf(
            listOf(ok), listOf(dump(1, 0)), listOf(dump(2, 0), ok), listOf(dump(1, 1), ok),
            listOf(dump(1, 0).also { it[30]++ }, ok),
            listOf(dump(1, 0), ok.copyOf().also { it[8] = 1 }),
            listOf(dump(1, 0), extra(1, 0), ok),
            listOf(dump(1, 0), extra(1, 0).also { it[12]++ }, ok),
            listOf(ok.copyOf().also { it[7] = 2 }), listOf(ok.copyOf().also { it[5] = 1 }),
        )) {
            val link = Link(FirmwareSounds.INFEKT.product)
            link.reply(65, 4)
            link.pending.addAll(replies)
            assertFails { session().readBanks(link, link.readPlan(FirmwareSounds.INFEKT, 0)) }
            assertEquals(3, link.sent.size)
        }
        val empty = Link(FirmwareSounds.INFEKT.product)
        empty.reply(65, 4)
        repeat(128) { empty.reply(83, 3, it.toByte(), 1, 0) }
        val failure = assertFailsWith<OperationFailed> { session().readBanks(empty, empty.readPlan(FirmwareSounds.INFEKT, 3)) }
        assertEquals(msg("banks_empty_selection"), failure.text)
    }

    private fun Link.stream(bytes: ByteArray, offset: Int = 0, size: Int = bytes.size,
                            crc: Int = StoredArchive.crc(bytes)) {
        for (start in bytes.indices step 237) {
            pending.add(Protocol.frame(0x53, Protocol.little((start + offset).toLong(), 4) +
                bytes.copyOfRange(start, minOf(start + 237, bytes.size))))
        }
        pending.add(Protocol.frame(0x54, Protocol.little(size.toLong(), 4) + Protocol.little(crc.toLong(), 4) + 0.toByte()))
    }

    @Test fun super16BackupPreservesBytesAndIssuesOnlyGet() {
        val data = super16()
        val link = Link(FirmwareSounds.SUPER16.product)
        link.stream(data)
        val backup = session().readBanks(link, link.readPlan(FirmwareSounds.SUPER16))
        assertEquals("SUPER16-bank.s16bank", backup.filename)
        backup.bytes().fill(0)
        assertContentEquals(data, backup.bytes())
        assertEquals(mapOf(0 to "TEST"), UserBank.parse(backup.bytes()).names.getValue(0))
        assertEquals(2, link.sent.size)
        assertContentEquals(Protocol.frame(0x53, byteArrayOf()), link.sent.last())
    }

    @Test fun super16RejectsGapsBadCrcTruncationUnknownStatusAndBuiltInOnly() {
        val data = super16()
        fun fails(arrange: Link.() -> Unit): Throwable {
            val link = Link(FirmwareSounds.SUPER16.product).apply(arrange)
            return assertFails { session().readBanks(link, link.readPlan(FirmwareSounds.SUPER16)) }
        }
        fails { stream(data, offset = 1) }
        fails { stream(data, crc = 0) }
        fails { stream(data, size = 1) }
        fails { stream(data); pending.removeLast() }
        fails { stream(data.copyOf().also { it[200]++ }) }
        fails { stream(data); pending[1] = pending.first() }
        fails { pending.add(Protocol.frame(0x54, ByteArray(9).also { it[8] = 3 })) }
        val error = fails { pending.add(Protocol.frame(0x54, ByteArray(9).also { it[8] = 1 })) }
        assertEquals(msg("banks_no_super16"), (error as OperationFailed).text)
    }

    @Test fun exportCannotRunOnWrongFirmwareOrStalePort() {
        val link = Link(FirmwareSounds.SUPER16.product)
        val request = link.readPlan(FirmwareSounds.INFEKT, 0)
        assertTrue(request.current(listOf(request.device), emptyList()))
        assertFalse(request.current(listOf(request.device.copy(endpoint = null)), emptyList()))
        for (invalid in listOf(request.copy(infektBanks = emptySet()), request.copy(infektBanks = setOf(6)),
            link.readPlan(FirmwareSounds.BANG_BANG), link.readPlan(FirmwareSounds.SUPER16, 1))) {
            assertFails { session().readBanks(link, invalid) }
        }
        assertTrue(link.sent.isEmpty())
        assertFails { session().readBanks(link, request) }
        assertContentEquals(Protocol.identityQuery, link.sent.single())
    }

    @Test fun sendsOnlyRequestedSlotsToFWithExtensionsAndReadback() {
        val file = UserBank.parse(single(3, 16) + single(4, 127) + extra(4, 127) + single(4, 2) + extra(4, 2))
        val link = Link(file.firmware.product)
        val plan = link.plan(file, 4, 5)
        assertTrue(plan.current(listOf(plan.device), emptyList(), emptyList()))
        link.reply(65, 4)
        link.reply(66, 5, 0)
        for (ack in listOf(80, 81)) for (slot in listOf(2, 127)) link.reply(ack.toByte(), slot.toByte(), 0, 6)
        link.reply(67, 5, 0, 2, 0)
        repeat(4) { part ->
            val names = ByteArray(352)
            for (slot in listOf(2, 127)) if (slot / 32 == part) {
                val at = (slot % 32) * 11
                names[at] = 1
                "SLOT $slot".encodeToByteArray().copyInto(names, at + 1)
            }
            link.reply(84, 5, part.toByte(), 0, *names)
        }
        assertEquals(SoundTransferResult.INSTALLED, session().sendBanks(link, plan, null))
        assertTrue(link.pending.isEmpty())
        assertContentEquals(byteArrayOf(-16, 125, 66, 85, 2, 5, 0, 2, -9), link.sent[2])
        assertEquals(listOf(2, 127), link.sent.filter { it.size == 267 }.map { it[8].toInt() })
        assertEquals(listOf(2, 127), link.sent.filter { it.size == 31 }.map { it[6].toInt() })
        assertFalse(link.sent.any { it.contentEquals(Protocol.upgrade) })
    }

    @Test fun customSuper16TransfersWithoutLocalFirmwareOrFactorySounds() {
        val file = UserBank.parse(super16())
        val link = Link(file.firmware.product)
        val plan = link.plan(file, 0, 0)
        assertTrue(plan.current(listOf(plan.device), emptyList(), emptyList()))
        link.pending.add(readRequest(0, 512))
        link.pending.add(readRequest(0xc0000000, 8))
        assertEquals(SoundTransferResult.INSTALLED, session().sendBanks(link, plan, null))
        assertContentEquals(super16().copyOf(512), Protocol.payload(link.sent[2], 0x30)!!.copyOfRange(8, 520))
        assertFalse(link.sent.any { it.contentEquals(Protocol.upgrade) })
    }

    @Test fun rejectsWrongBankFamilyWrongDestinationAndMixedModesBeforeOpeningTransfer() {
        val file = UserBank.parse(single(3, 0))
        val link = Link(file.firmware.product)
        val plan = link.plan(file, 3, 1)
        for (bad in listOf(link.plan(file, 3, 6), link.plan(file, 2, 1), link.plan(file, 3, -1),
            plan.copy(options = setOf(SoundOption.INFEKT_A)),
            plan.copy(custom = UserBankSelection(UserBank.parse(super16()), 0, 0)))) {
            assertFalse(bad.current(listOf(plan.device), emptyList(), emptyList()))
            assertFails { session().sendBanks(link, bad, null) }
        }
        assertFails { session().sendBanks(link, plan, super16()) }
        assertTrue(link.sent.isEmpty())
    }
}
