package pl.ekim.fm1_flasher

import kotlin.test.*
import kotlinx.serialization.json.*

class Jr106Test {
    private val family = FirmwareSounds.JR106
    private val patch = Jr106Patch.initial.edit(mapOf(5 to -64, 34 to 3, 107 to 127)).copy(
        name = "BrightPad 12", category = 3, pattern = listOf(68, 27, 0, 4) + List(28) { 0 })
    private fun single() = Jr106Bank(listOf(patch)).encode()

    @Test fun createEditMoveAndExtractJunoPatches() {
        val empty = UserBank.parse(UserBank.newJr106Bank())
        val base = SoundBank.describe("empty", "New", empty)
        val input = SoundBank.describe("pad", "Pad", UserBank.parse(SoundBank.importBytes(single(), family)))
        assertEquals("U11", base.position(0))
        assertEquals("U48", base.position(31))
        assertEquals("Pad.json", input.filename)
        val draft = SoundDraft(base, listOf(base, input), listOf(
            SoundEdit(SoundEditKind.INIT, 0),
            SoundEdit(SoundEditKind.COPY, 31, 0, "pad"),
            SoundEdit(SoundEditKind.SWAP, 0, 31),
            SoundEdit(SoundEditKind.RENAME, 0, value = "Soft pad"),
            SoundEdit(SoundEditKind.SYNTH, 0, parameters = mapOf(107 to 47, 5 to -25)),
        ))
        val bank = UserBank.parse(draft.encode("Merged") { empty })
        assertEquals(mapOf(0 to "Soft pad", 31 to "INIT"), bank.names[0])
        val voice = UserBank.parse(bank.extractPreset(0))
        assertTrue(voice.singlePreset)
        assertEquals(patch.edit(mapOf(107 to 47, 5 to -25)).copy(name = "Soft pad"), voice.jr106?.slots?.single())
        assertFails { patch.edit(mapOf(107 to 128)) }
        assertFails { patch.edit(mapOf(34 to 4)) }
        assertFails { bank.extractPreset(19) }
        assertFails { SoundBank.importBytes(single(), FirmwareSounds.JPT8) }
        assertFalse(UserBankSelection(voice, 0, 32).valid(family))
        assertFalse(UserBankSelection(bank, 0, 1).valid(family))
        assertFalse(family.candidate(FirmwareIdentity("SMK-37 Elite", "900")))
    }

    @Test fun importCurrentTrackFromFeluccaEditor() {
        val track = buildJsonObject {
            put("format", "felucca-patch")
            put("version", 1)
            put("presetName", "Long patch name")
            put("engineName", "JUNO")
            put("engine", 13)
            putJsonArray("p") { patch.params.forEach { add(it) } }
            putJsonArray("steps") {
                repeat(64) { index ->
                    addJsonObject {
                        put("time", index % 3)
                        put("n", 2)
                        putJsonArray("notes") { add(65); add(70) }
                        put("flags", 2)
                    }
                }
            }
        }.toString()
        val file = UserBank.parse(SoundBank.importBytes(track.encodeToByteArray(), family))
        val voice = checkNotNull(file.jr106?.slots?.single())
        assertEquals("Long patch n", voice.name)
        assertEquals(patch.params, voice.params)
        assertEquals(listOf(65, 2, 0, 4, 0, 0), voice.pattern.take(6))
        assertFails { SoundBank.importBytes(track.replace("JUNO", "SLICE").encodeToByteArray(), family) }
    }

    @Test fun rejectAmbiguousOrCorruptLibraryFiles() {
        val raw = Jr106Bank(List(32) { if (it < 2) patch else null }).encode().decodeToString()
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertEquals(111, obj.array("paramLabels").size)
        assertEquals("E0", obj.array("paramLabels")[103].jsonPrimitive.content)
        for ((key, replacement) in listOf(
            "JUNO" to "SLICE", "\"slot\":1" to "\"slot\":0", "\"slot\":1" to "\"slot\":32",
            "\"pCount\":111" to "\"pCount\":110", "\"E0\"" to "\"E3\"", "BrightPad 12" to "Name too long",
            "68,27" to "68,28", "\"category\":3" to "\"category\":9", "\"params\":[104" to "\"params\":[128",
            "\"engine\":13" to "\"engine\":2", "\"patches\"" to "\"missing\"",
        )) {
            assertTrue(key in raw)
            assertFails(key) { UserBank.parse(raw.replace(key, replacement).encodeToByteArray()) }
        }
        // The web editor omits the category and encodes a silent pattern as null.
        val imported = single().decodeToString().replace("\"category\":3,", "")
            .substringBefore("\"pattern\":") + "\"pattern\":null}]}"
        assertEquals(patch.copy(category = 8, pattern = List(32) { 0 }), UserBank.parse(imported.encodeToByteArray()).jr106?.slots?.single())
    }

    private inner class Keyboard(val fault: String = "") : MidiConnection {
        override val endpoint = Endpoint(1, "usb")
        override val unitSerial = "unit"
        val device = FleetDevice("keys", "keys", endpoint = endpoint, identity = FirmwareIdentity("SMK-37 Pro", "900"), serial = unitSerial)
        fun live() = session.liveSession(this, device, family)
        val params = Jr106Patch.initial.params.toMutableList()
        val writes = mutableListOf<Int>()
        var backup: ByteArray? = null
        private val session = FlashSession({ _, _ -> error("Reconnect") }, { _, _ -> }, now = { 0L })
        private val replies = ArrayDeque<ByteArray>()
        private val prefix = byteArrayOf(-16, 125, 70, 76)
        private val empty = byteArrayOf(0, 0, 0) + ByteArray(222) { if (it % 2 == 0) 0 else 64 } + ByteArray(34)
        private val slots = MutableList(32) { empty }
        override fun close() = Unit
        override fun receive(timeoutMs: Long) = replies.removeFirstOrNull()
        override fun send(bytes: ByteArray) {
            if (bytes.contentEquals(Protocol.identityQuery)) {
                replies += Protocol.frame(17, "SMK-37 Pro_900".encodeToByteArray().copyOf(27))
                return
            }
            if (bytes.contentEquals(byteArrayOf(-16, 125, 74, 80, 1, 1, -9))) {
                if (fault == "jpt8") replies += byteArrayOf(-16, 125, 74, 80, 65, 1, 0, 1, -9)
                return
            }
            assertContentEquals(prefix, bytes.copyOf(4))
            assertEquals(-9, bytes.last().toInt())
            assertTrue(bytes.drop(1).dropLast(1).all { it >= 0 })
            val cmd = bytes.u(4)
            val slot = bytes.u(5)
            val result = when (cmd) {
                1 -> {
                    if (fault == "silent") return
                    val last = if (fault == "felucca") "SLICE" else "JUNO"
                    "FELUCCA v1.6.1\u0000".encodeToByteArray() +
                        byteArrayOf(14, if (fault == "layout") 110 else 111, 27, 64, 103) +
                        ("ANALOG - PHASE LOFI SAMPLE VOICE TRIO WHEEL GRAIN PHYS DRUM NOISE FM6 $last ")
                            .replace(' ', '\u0000').encodeToByteArray() + byteArrayOf(4, 16)
                }
                27 -> byteArrayOf(0, 4, 13, 0, 0, 64, 0, if (fault == "armed") 1 else 0) + ByteArray(18)
                29 -> byteArrayOf(0, 13, 0) + ByteArray(222) {
                    val raw = params[it / 2] + 8192
                    ((raw shr ((it % 2) * 7)) and 127).toByte()
                }
                30 -> byteArrayOf(0, bytes[6], 1, 61, 0, 0, 0, 0, 1, 99, 0, 0, 0, 100, 2, 8, 0)
                31 -> {
                    assertEquals(0, slot)
                    if (fault != "ignored") params[bytes.u(6)] = bytes.u(7) + 128 * bytes.u(8) - 8192
                    bytes.copyOfRange(5, 9)
                }
                17 -> {
                    assertEquals(7, bytes.size)
                    val content = slots[slot].copyOf()
                    if (slot == 31 && (fault == "badRead" || fault == "changed" && backup != null)) content[2] = 1
                    byteArrayOf(slot.toByte()) + content
                }
                18, 21 -> {
                    assertNotNull(backup)
                    writes.add(slot)
                    if (fault == "timeout") return
                    if (cmd == 21) {
                        assertEquals(7, bytes.size)
                        slots[slot] = empty
                    } else {
                        assertEquals(13, bytes.u(6))
                        val start = bytes.indexOf(0) + 1
                        assertEquals(start + 222 + 32 + 18 + 1, bytes.size)
                        assertTrue(bytes.copyOfRange(bytes.size - 19, bytes.size - 2).all { it.toInt() == 0 })
                        assertEquals(-64, bytes.u(start + 10) + 128 * bytes.u(start + 11) - 8192)
                        if (fault != "readback") slots[slot] = byteArrayOf(1) +
                            bytes.copyOfRange(6, bytes.size - 18) + bytes[bytes.size - 2]
                    }
                    byteArrayOf(slot.toByte(), if (fault == "reject") 2 else 0)
                }
                else -> error("Unexpected command $cmd")
            }
            replies += prefix + cmd.toByte() + result + (-9).toByte()
        }

        fun read() = session.readBanks(this, BankReadRequest(device, family))
        fun write(raw: ByteArray, destination: Int = 0) {
            val selection = UserBankSelection(UserBank.parse(raw), 0, destination)
            session.sendBanks(this, BankTransferRequest(device, family, emptySet(), selection), null) {
                if (fault == "backup") error("Disk full")
                backup = it
            }
        }
    }

    @Test fun liveUsesJunoTrackAndReadsBackParametersAndStepsWithoutWritingSlots() {
        val keys = Keyboard()
        keys.live().use { session ->
            assertEquals(12, session.start().nameLimit)
            session.change(mapOf(5 to -38, 107 to 12))
            val saved = UserBank.parse(session.capture("Edited"))
            val tone = checkNotNull(saved.jr106?.slots?.single())
            assertEquals(-38, tone.params[5])
            assertEquals(12, tone.params[107])
            assertEquals(listOf(61, 9), tone.pattern.take(2))
            val fresh = session.load(UserBank.parse(single()), 0)
            assertEquals(-64, fresh.synth?.get(5))
            assertEquals(127, keys.params[107])
            keys.params[107] = 4
            assertFailsWith<OperationFailed> { session.change(mapOf(107 to 20)) }
            assertEquals(4, keys.params[107])
        }
        assertTrue(keys.writes.isEmpty())
        for (fault in listOf("armed", "jpt8", "layout", "felucca", "silent"))
            assertFailsWith<OperationFailed> { Keyboard(fault).live().start() }
        Keyboard("ignored").live().use {
            it.start()
            assertFailsWith<OperationFailed> { it.change(mapOf(5 to -38)) }
        }
    }

    @Test fun readBackupReplaceAndClearOnlyChangedSlots() {
        val keyboard = Keyboard()
        val before = keyboard.read()
        assertEquals("Jr-106-backup.json", before.filename)
        assertContentEquals(UserBank.newJr106Bank(), before.bytes())
        keyboard.write(single(), 31)
        assertContentEquals(before.bytes(), keyboard.backup)
        val one = keyboard.read()
        assertEquals(1, one.count)
        assertContentEquals(single(), UserBank.parse(one.bytes()).extractPreset(31))
        keyboard.write(one.bytes())
        assertEquals(listOf(31), keyboard.writes)
        val bank = Jr106Bank(List(32) { if (it == 2 || it == 7) patch else null }).encode()
        keyboard.write(bank)
        assertContentEquals(one.bytes(), keyboard.backup)
        assertEquals(listOf(31, 2, 7, 31), keyboard.writes)
        assertContentEquals(bank, keyboard.read().bytes())
    }

    @Test fun noWritesOnFailedPreflightAndNoRetriesOnUnconfirmedWrite() {
        for (fault in listOf("silent", "jpt8", "felucca", "layout", "badRead", "changed", "backup")) {
            val keyboard = Keyboard(fault)
            assertFails(fault) { keyboard.write(single(), 31) }
            assertTrue(keyboard.writes.isEmpty(), fault)
        }
        for (fault in listOf("reject", "timeout", "readback")) {
            val keyboard = Keyboard(fault)
            assertFails(fault) { keyboard.write(Jr106Bank(List(32) { patch }).encode()) }
            assertEquals(listOf(0), keyboard.writes, fault)
            assertContentEquals(UserBank.newJr106Bank(), keyboard.backup)
        }
    }
}
