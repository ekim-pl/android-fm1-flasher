package pl.ekim.fm1_flasher

import kotlin.test.*

class Jpt8Test {
    private val endpoint = Endpoint(1, "usb")
    private val family = FirmwareSounds.JPT8
    private fun patch(name: String, performance: Boolean = false) = ByteArray(160).also {
        it[0] = if (performance) 0x5a else 0xa5.toByte()
        name.encodeToByteArray().copyInto(it, 4)
        it[53] = 1
        it[76] = 200.toByte()
        if (performance) {
            it[19] = 1
            it[101] = 1
            it[124] = 99
        }
    }

    @Test fun onlyPinnedModelAndV016CanStartAnInstall() {
        for (synth in SmkSynth.entries) {
            val identity = checkNotNull(FirmwareIdentity.fromProduct(synth.product))
            val stock = identity.copy(version = "016")
            assertNull(InstallPolicy.block(stock, identity, synth.hash, "unit"))
            assertNotNull(InstallPolicy.block(stock, identity, synth.hash, null))
            assertNotNull(InstallPolicy.block(stock, identity, "a".repeat(64), "unit"))
            assertNotNull(InstallPolicy.block(identity, identity, synth.hash, "unit"))
            assertNotNull(InstallPolicy.block(stock.copy(version = "8000001"), identity, synth.hash, "unit"))
            val other = if (stock.model.endsWith("Pro")) "SMK-37 Elite" else "SMK-37 Pro"
            assertNotNull(InstallPolicy.block(stock.copy(model = other), identity, synth.hash, "unit"))
            assertNotNull(InstallPolicy.block(stock.copy(model = other), identity.copy(model = other), synth.hash, "unit"))
        }
    }

    @Test fun s8pAndEditedPerformancePreserveSlotAndPartData() {
        val raw = ByteArray(0xC0 + 1280)
        "S8P ".encodeToByteArray().copyInto(raw)
        "Lead".encodeToByteArray().copyInto(raw, 0x50)
        "JUPITER-8".encodeToByteArray().copyInto(raw, 0x90)
        "PATs".encodeToByteArray().copyInto(raw, 0xA0)
        raw[0xA9] = 5
        raw[0xC0 + 4 * 29] = 100
        val converted = UserBank.parse(SoundBank.importBytes(raw, family))
        assertTrue(converted.singlePreset)
        assertEquals("Lead", converted.names[0]?.get(0))
        assertEquals(117, converted.extractPreset(0).u(76))
        raw[0x90] = 0
        assertFails { SoundBank.importBytes(raw, family) }

        val performance = patch("Split", true)
        val file = UserBank.parse(Jpt8Bank(List(64) { if (it == 2) performance else null }).encode())
        val base = SoundBank.describe("a", "Backup", file)
        val source = SoundBank.describe("b", "Lead", converted)
        val draft = SoundDraft(base, listOf(base, source), listOf(
            SoundEdit(SoundEditKind.COPY, 63, 0, "b"),
            SoundEdit(SoundEditKind.RENAME, 2, value = "Two"),
            SoundEdit(SoundEditKind.SYNTH, 2, parameters = mapOf(76 to 42)),
        ))
        val result = UserBank.parse(draft.encode("Edited") { file })
        assertEquals(mapOf(2 to "Two", 63 to "Lead"), result.names[0])
        assertContentEquals(patch("Two", true).apply { this[76] = 42 }, result.extractPreset(2))
        assertContentEquals(converted.extractPreset(0), result.extractPreset(63))
        assertFails { UserBank.parse(performance.apply { this[101] = 0 }) }
        assertFails { UserBank.parse("""{"format":"jpt8-user-bank","version":1,"places":[]}""".encodeToByteArray()) }
    }

    @Test fun panelSwitchesKeepOtherBitsAndTheOtherPart() {
        val raw = patch("Duo", true)
        val synth = SynthPatch.read(UserBank.parse(raw), 0, 0)
        val a = synth.edit(mapOf(160 to 3, 161 to 2, 170 to 1, 173 to 1, 174 to 2))
        val data = a.jpt8Record(null)
        assertEquals(0x93, data.u(93))
        assertEquals(5, data.u(50))
        assertEquals(2, data.u(141))
        assertEquals(1, a[173])
        assertEquals(2, a[174])
        assertEquals(1, a.edit(mapOf(173 to 3)).jpt8Record(null).u(50))
        assertFails { a.edit(mapOf(160 to 4)) }
    }

    private inner class Keyboard(val model: String = "SMK-37 Pro") : MidiConnection {
        override val endpoint = this@Jpt8Test.endpoint
        override val unitSerial = "unit"
        val device = FleetDevice("keys", "keys", endpoint = endpoint, identity = FirmwareIdentity(model, "900"), serial = unitSerial)
        val slots = MutableList(64) { ByteArray(160) }.apply { set(2, patch("Pad", true)) }
        val commands = mutableListOf<Int>()
        var working = patch("Current")
        var fault = ""
        fun live() = session.liveSession(this, device, family)
        private fun crcOf(bytes: ByteArray): ByteArray {
            val value = StoredArchive.crc(bytes)
            return ByteArray(5) { (value ushr (it * 7) and 127).toByte() }
        }
        var backup: ByteArray? = null
        private val staged = mutableMapOf<Int, ByteArray>()
        private val replies = ArrayDeque<ByteArray>()
        private val session = FlashSession({ _, _ -> error("Reconnect") }, { _, _ -> }, now = { 0L })

        override fun close() = Unit
        override fun receive(timeoutMs: Long) = replies.removeFirstOrNull()
        override fun send(bytes: ByteArray) {
            if (bytes.contentEquals(Protocol.identityQuery)) {
                replies += Protocol.frame(17, "${model}_900".encodeToByteArray().copyOf(27))
                return
            }
            assertContentEquals(byteArrayOf(-16, 125, 74, 80), bytes.copyOf(4))
            assertEquals(-9, bytes.last().toInt())
            val command = bytes.u(4)
            commands.add(command)
            if (fault == "silent") return
            val response = bytes.copyOf(6).also { it[4] = (command or 64).toByte() }
            val slot = bytes.u(6)
            var rc = 0
            val data = when (command) {
                1 -> byteArrayOf(1, if (fault == "foreign") 2 else 1, 0, 64, 32, 1) +
                    (if (fault == "stock") "v1.8" else "v1.8-L1").encodeToByteArray()
                7, 8 -> {
                    if (command == 8) {
                        assertEquals(200, bytes.size)
                        val attempt = unpackMidiGroups(bytes.copyOfRange(11, 194))
                        assertContentEquals(crcOf(attempt), bytes.copyOfRange(194, 199))
                        if (!crcOf(working).contentEquals(bytes.copyOfRange(6, 11))) rc = 6
                        else if (fault != "readback") working = attempt
                    }
                    packMidiGroups(working) + crcOf(working)
                }
                3 -> {
                    val record = slots[slot]
                    val crc = StoredArchive.crc(record)
                    val packed = record.toList().chunked(7).flatMap { group ->
                        val mask = group.indices.sumOf { (group[it].toInt() ushr 7 and 1) shl it }
                        listOf(mask.toByte()) + group.map { (it.toInt() and 127).toByte() }
                    }.toByteArray()
                    if (fault == "crc") packed[0] = 0x7f
                    packed + ByteArray(5) { (crc ushr (it * 7) and 127).toByte() }
                }
                4 -> {
                    assertNotNull(backup)
                    assertEquals(196, bytes.size)
                    val record = unpackMidiGroups(bytes.copyOfRange(7, 190))
                    val crc = StoredArchive.crc(record)
                    repeat(5) { assertEquals(crc ushr (7 * it) and 127, bytes.u(190 + it)) }
                    if (fault == "reject") rc = 2 else staged[slot] = record
                    byteArrayOf()
                }
                5 -> {
                    if (fault != "readback") staged.forEach { (slot, bytes) -> slots[slot] = bytes }
                    staged.clear()
                    byteArrayOf()
                }
                6 -> {
                    staged.clear()
                    byteArrayOf()
                }
                else -> error("Unexpected command")
            }
            replies += response + rc.toByte() + data + (-9).toByte()
        }

        fun read() = session.readBanks(this, BankReadRequest(device, family))
        fun write(raw: ByteArray, destination: Int = 0) {
            val selection = UserBankSelection(UserBank.parse(raw), 0, destination)
            val request = BankTransferRequest(device, family, emptySet(), selection)
            session.sendBanks(this, request, null) {
                if (fault == "backup") error("Disk full")
                backup = it
            }
        }
    }

    @Test fun liveRequiresExtensionAndEditsOnlyTheSelectedBuffer() {
        val stock = Keyboard().apply { fault = "stock" }
        assertEquals(msg("jpt8_live_required"), assertFailsWith<OperationFailed> { stock.live().start() }.text)
        assertEquals(listOf(1), stock.commands)
        for (model in listOf("SMK-37 Pro", "SMK-37 Elite")) {
            val keys = Keyboard(model)
            keys.live().use { live ->
                assertEquals(14, live.start().nameLimit)
                live.change(mapOf(76 to 253, 49 to 3, 160 to 2))
                val saved = live.capture("New")
                assertEquals(253, saved.u(76))
                assertEquals(2, saved.u(93))
                assertEquals("New", saved.liveName(4, 14))
                assertFailsWith<InvalidInput> { live.load(UserBank.parse(patch("Duo", true)), 0) }
                live.load(UserBank.parse(patch("Bass")), 0)
                assertEquals(200, keys.working.u(76))
                live.heartbeat()
                keys.working[3] = 1
                assertFailsWith<OperationFailed> { live.change(mapOf(76 to 5)) }
                assertEquals(200, keys.working.u(76))
            }
            assertTrue(keys.commands.all { it in listOf(1, 7, 8) })
        }
    }

    @Test fun patchAndFullBankAreBackedUpAndReadBackOnBothModels() {
        for (model in listOf("SMK-37 Pro", "SMK-37 Elite")) {
            val keyboard = Keyboard(model)
            val bank = keyboard.read()
            assertEquals(1, bank.count)
            assertEquals("JPT-8-backup.json", bank.filename)
            keyboard.write(patch("Lead"), 63)
            assertContentEquals(bank.bytes(), keyboard.backup)
            assertContentEquals(patch("Lead"), keyboard.slots[63])
            assertEquals(1, keyboard.commands.count { it == 4 })
            keyboard.write(bank.bytes())
            assertContentEquals(ByteArray(160), keyboard.slots[63])
            assertContentEquals(patch("Pad", true), keyboard.slots[2])
            assertEquals(65, keyboard.commands.count { it == 4 })
            assertEquals(2, keyboard.commands.count { it == 5 })
        }
    }

    @Test fun rejectOtherFirmwareInvalidCrcAndUnsafeOrUnverifiedWrites() {
        for (fault in listOf("silent", "foreign", "crc", "backup", "reject", "readback")) {
            val keyboard = Keyboard()
            keyboard.fault = fault
            assertFails { keyboard.write(patch("Lead"), 3) }
            if (fault == "reject") assertEquals(6, keyboard.commands.last())
            if (fault == "silent" || fault == "foreign") assertTrue(keyboard.commands.all { it == 1 })
            if (fault != "readback") assertFalse(5 in keyboard.commands)
            if (fault !in listOf("reject", "readback")) assertFalse(4 in keyboard.commands)
        }
        val keyboard = Keyboard()
        assertFails { keyboard.write(patch("Lead"), 64) }
        assertTrue(keyboard.commands.isEmpty())
    }
}
