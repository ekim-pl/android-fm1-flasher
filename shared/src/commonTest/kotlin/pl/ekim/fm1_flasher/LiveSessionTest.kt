package pl.ekim.fm1_flasher

import kotlin.test.*

class LiveSessionTest {
    private class Wire(vararg replies: ByteArray) : MidiConnection {
        override val endpoint = Endpoint(2, "FM")
        val sent = mutableListOf<ByteArray>()
        private val incoming = ArrayDeque(replies.toList())
        override fun send(bytes: ByteArray) { sent += bytes }
        override fun receive(timeoutMs: Long) = incoming.removeFirstOrNull()
        override fun close() = Unit
        fun open(pack: FirmwareSounds): LiveSession {
            val device = FleetDevice("fm", "FM", endpoint = endpoint, identity = FirmwareIdentity.fromProduct(pack.product))
            return FlashSession({ _, _ -> error("No reconnect") }, { _, _ -> }, now = { 0L }).liveSession(this, device, pack)
        }
    }

    private val infekt = FirmwareSounds.INFEKT
    private val shrub = FirmwareSounds.SHRUB
    private val super16 = FirmwareSounds.SUPER16
    private val stat = byteArrayOf(3, 0, 1, 21, 65, 66, 67, 68)
    private fun re(cmd: Int, bytes: ByteArray = byteArrayOf()) =
        byteArrayOf(-16, 125, 82, 69, cmd.toByte()) + bytes + (-9).toByte()
    private val hello = re(65, byteArrayOf(1, 2, 0, 0) + stat)
    private fun dump(size: Int = 265): ByteArray {
        val raw = ByteArray(size + (size + 6) / 7)
        raw[193] = 73
        raw[size + 193 / 7] = (1 shl (193 % 7)).toByte()
        "Test".encodeToByteArray().copyInto(raw, 240)
        if (size == 265) raw[264] = 7
        return re(66, stat + byteArrayOf((size shr 7).toByte(), (size and 127).toByte()) + raw)
    }

    @Test fun infektReadsExtendedBufferAndSendsOnlyChangedParameters() {
        val wire = Wire(identity("FM-1_490"), identity(infekt.product), hello, dump(), hello,
            re(67, byteArrayOf(127, 2)), re(67, byteArrayOf(1, 0)))
        wire.open(infekt).use {
            val view = it.start()
            assertEquals("P4 · Test", view.name)
            val synth = assertNotNull(view.synth)
            assertEquals(201, synth[193])
            assertEquals(7, synth[276])
            assertEquals(4, wire.sent.size)
            it.change(mapOf(193 to 200, 276 to 11))
            assertContentEquals(re(3, byteArrayOf(1, 3, 1, 65, 1, 72, 2, 8, 0, 11)), wire.sent.last())
        }
        assertContentEquals(re(4), wire.sent.last())
    }

    @Test fun liveInfektCaptureReadsBackTheDeviceAndKeepsRoutingAndGlide() {
        val updated = dump().apply {
            this[15 + 17] = 45
            this[15 + 18] = 83 // changed on the panel, not in the initial dump
            this[15 + 264] = 11
        }
        val wire = Wire(identity(infekt.product), hello, dump(), hello, re(67, byteArrayOf(1, 0)),
            hello, updated, hello)
        wire.open(infekt).use {
            it.start()
            it.change(mapOf(17 to 45, 276 to 11))
            assertFails { it.capture("   ") }
            assertFails { it.capture("Non-ASCIIą") }
            assertFails { it.capture("Longer Than Ten") }
            assertFails { it.capture("Bass", 128) }
            val raw = it.capture("Bass", 127)
            assertEquals(298, raw.size)
            val copy = SoundBank.describe("id", "Bass", UserBank.parse(raw))
            assertEquals("Bass.syx", copy.filename)
            val voice = copy.voices.values.single()
            assertEquals("A128", copy.position(voice.slot))
            assertEquals("Bass", voice.name)
            assertEquals(45, voice.synth[17])
            assertEquals(83, voice.synth[18])
            assertEquals(201, voice.synth[193])
            assertEquals(11, voice.synth[276])
            it.heartbeat()
        }
        assertEquals(listOf(1, 2, 1, 3, 1, 2, 1, 4), wire.sent.drop(1).map { it.u(4) })
    }

    @Test fun liveCaptureRejectsChangedInfektPresetAndSuper16Mapper() {
        val wire = Wire(identity(infekt.product), hello, dump(), hello, dump().apply { this[8]++ })
        wire.open(infekt).use {
            it.start()
            assertFails { it.capture("Wrong") }
        }
        val mapper = Wire(identity(super16.product), byteArrayOf(-65, 119, 32))
        mapper.open(super16).use {
            it.start()
            assertFails { it.capture("No sound") }
            assertEquals(2, mapper.sent.size)
        }
    }

    private fun bu(cmd: Int, vararg args: Byte) = byteArrayOf(-16, 125, 66, 85, cmd.toByte()) + args + (-9).toByte()

    @Test fun infektLibraryPreviewIsUnarmedAndRebasesEditsEvenWhenReloadingSameSound() {
        val updated = dump().apply { this[15 + 17] = 51 }
        val preview = arrayOf(hello, bu(65, 4), bu(80, 12, 0, 0), bu(81, 12, 0, 0), hello, updated)
        val wire = Wire(identity(infekt.product), hello, dump(), *preview, hello, re(67, byteArrayOf(1, 0)), *preview)
        wire.open(infekt).use { session ->
            val initial = assertNotNull(session.start().synth)
            val bytes = InfektFile.livePreset(initial.edit(mapOf(17 to 51)), "Test", 12)
            val file = UserBank.parse(bytes)
            assertFails { session.load(file, 12) }
            assertFails { session.load(UserBank.parse(UserBank.newShrubBank()), 0) }
            assertEquals(3, wire.sent.size)
            val loaded = session.load(file, 396)
            assertEquals(51, loaded.synth!![17])
            assertEquals(201, loaded.synth[193])
            assertEquals(7, loaded.synth[276])
            assertContentEquals(bu(1), wire.sent[4])
            val single = wire.sent[5]
            assertEquals(0, single.u(7))
            assertEquals(12, single.u(8))
            assertEquals(InfektFile.checksum(single, 5), single[265])
            val extra = wire.sent[6]
            assertEquals(0, extra.u(5))
            assertEquals(InfektFile.checksum(extra, 4), extra[extra.size - 2])
            session.change(mapOf(17 to 23))
            assertEquals(51, session.load(file, 396).synth!![17])
            assertContentEquals(bytes, InfektFile.livePreset(SynthPatch.read(file, 3, 12), "Test", 12))
        }
        assertFalse(wire.sent.any { it.size > 4 && it.copyOf(4).contentEquals(bu(1).copyOf(4)) && it.u(4) != 1 })
    }

    @Test fun infektRejectsBankAcknowledgementAndStaleReadback() {
        for (destination in listOf<Byte>(0, 1)) {
            val wire = Wire(identity(infekt.product), hello, dump(), hello, bu(65, 4), bu(80, 1, 0, destination),
                bu(81, 1, 0, 0), hello, dump())
            wire.open(infekt).use { session ->
                val source = session.start().synth!!.edit(mapOf(17 to 65))
                val file = UserBank.parse(InfektFile.livePreset(source, "Test", 1))
                assertFails { session.load(file, 385) }
                if (destination != 0.toByte()) assertEquals(267, wire.sent.last().size)
            }
        }
    }

    @Test fun infektStopsOnPartOrPatchChangeAndRefusal() {
        for (index in listOf(0, 3)) {
            val changed = stat.copyOf().apply { this[index]++ }
            val wire = Wire(identity(infekt.product), hello, dump(), re(72, changed), hello)
            wire.open(infekt).use {
                it.start()
                assertFails { it.change(mapOf(17 to 45)) }
            }
            assertFalse(wire.sent.any { it.contentEquals(re(3)) || it.size > 7 && it.u(4) == 3 })
        }
        val wire = Wire(identity(infekt.product), hello, dump(), hello, re(67, byteArrayOf(1, 2)))
        wire.open(infekt).use {
            it.start()
            assertFails { it.change(mapOf(17 to 45)) }
        }
        assertContentEquals(re(4), wire.sent.last())
    }

    @Test fun infektDoesNotInventMissingExtensions() {
        val wire = Wire(identity(infekt.product), re(65, ByteArray(4) + stat), dump(256))
        wire.open(infekt).use { session ->
            val view = session.start()
            val controls = view.controls(assertNotNull(view.synth))
            assertTrue(controls.none { it.id >= 256 || 200 in it.options })
            assertFails { session.change(mapOf(276 to 3)) }
        }
        assertEquals(4, wire.sent.size)
    }

    private fun reply(cmd: Int, seq: Int, data: ByteArray) =
        byteArrayOf(-16, 34, 36, 53, (cmd + 16).toByte(), seq.toByte(), 0) + data + (-9).toByte()
    private val shrubHello = reply(32, 1, byteArrayOf(8, 0, 1, 0, 0, 0, 0, 127, 3, 100, 0, 0, 1, 90, 0, 0) +
        "V2.75".encodeToByteArray() + 0.toByte())
    private fun state(seq: Int, gen: Int = 4) = reply(33, seq, byteArrayOf(7, 0, 64, 1, 2, 0) +
        "Pad".encodeToByteArray().copyOf(16) + byteArrayOf(3, 0, gen.toByte(), 0, 120, 0))
    private fun patch(gen: Int = 4) = reply(34, 3, byteArrayOf(0, 0, 3, 0, gen.toByte(), 0, 4, 10, 1, 121))

    @Test fun shrubLiveSetsDefaultsSignedAndExtendedRecordsWithoutSaving() {
        val wire = Wire(identity(shrub.product), shrubHello, state(2), patch(), state(4), reply(35, 5, byteArrayOf(5, 0)),
            state(6, 5), reply(35, 7, byteArrayOf(6, 0)), state(8, 6), state(9, 7))
        wire.open(shrub).use { session ->
            val view = session.start()
            val synth = assertNotNull(view.synth)
            assertEquals("Pad", view.name)
            assertEquals(-7, synth[10])
            assertFalse(view.controls(synth).any { it.id == 511 })
            assertFails { session.change(mapOf(511 to 2)) }
            session.change(mapOf(10 to 0))
            assertContentEquals(byteArrayOf(-16, 34, 36, 53, 35, 5, 0, 0, 10, 1, 0, -9), wire.sent.last())
            session.change(mapOf(10 to -12, 322 to 0x8034))
            assertContentEquals(byteArrayOf(-16, 34, 36, 53, 35, 7, 0, 12, 10, 1, 116, 127, 3, 67, 52, 1, 0, -9), wire.sent.last())
            session.heartbeat()
            assertFails { session.change(mapOf(10 to 4)) }
        }
        assertEquals(listOf(32, 33, 34, 33, 35, 33, 35, 33, 33), wire.sent.drop(1).map { it.u(4) })
    }

    @Test fun liveShrubCaptureReadsEditedToneOnlyAndChecksGenerationAfterRead() {
        val current = reply(34, 7, byteArrayOf(0, 0, 3, 0, 5, 0, 4, 10, 1, 116))
        val wire = Wire(identity(shrub.product), shrubHello, state(2), patch(), state(4), reply(35, 5, byteArrayOf(5, 0)),
            state(6, 5), current, state(8, 5), state(9, 5), current.copyOf().apply { this[5] = 10 }, state(11, 6))
        wire.open(shrub).use {
            it.start()
            it.change(mapOf(10 to -12))
            val raw = it.capture("Deep pad")
            val copy = SoundBank.describe("id", "Deep pad", UserBank.parse(raw))
            assertEquals("Deep pad.shrub", copy.filename)
            assertTrue(copy.singlePreset)
            val voice = copy.voices.getValue(0)
            assertEquals("Deep pad", voice.name)
            assertEquals(-12, voice.synth[10])
            assertEquals(2, voice.synth[511])
            assertFails { it.capture("Changed") }
        }
        assertEquals(listOf(32, 33, 34, 33, 35, 33, 34, 33, 33, 34, 33), wire.sent.drop(1).map { it.u(4) })
    }

    @Test fun shrubRejectsOther901FirmwareAndInconsistentPatch() {
        val wrong = Wire(identity(shrub.product), shrubHello.copyOf().apply { this[7] = 7 })
        wrong.open(shrub).use { assertFails { it.start() } }
        assertEquals(2, wrong.sent.size)
        val changed = Wire(identity(shrub.product), shrubHello, state(2), patch(5))
        changed.open(shrub).use { assertFails { it.start() } }
        assertEquals(4, changed.sent.size)
    }

    @Test fun super16RequiresMapperAndJamBeforeControllingThePanel() {
        val wire = Wire(identity(super16.product), byteArrayOf(-65, 119, 32), byteArrayOf(-65, 119, 64))
        wire.open(super16).use {
            assertFalse(it.start().jam)
            assertEquals(2, wire.sent.size)
            assertFails { it.change(mapOf(8 to 80, 1 to 5)) }
            assertFails { it.change(mapOf(119 to 127)) }
            assertFails { it.change(mapOf(9 to 128)) }
            it.change(mapOf(4 to 80, 134 to -8))
            assertContentEquals(byteArrayOf(-65, 4, 80), wire.sent[2])
            assertContentEquals(byteArrayOf(-66, 6, 56), wire.sent[3])
            assertFails { it.heartbeat() }
        }
        assertContentEquals(byteArrayOf(-65, 119, 0), wire.sent.last())
        val jam = Wire(identity(super16.product), byteArrayOf(-65, 119, 64))
        jam.open(super16).use {
            assertTrue(it.start().jam)
            it.change(mapOf(22 to 127))
            assertContentEquals(byteArrayOf(-65, 22, 127), jam.sent.last())
        }
    }

    @Test fun noControlOnWrongVersionMissingHandshakeOrClosedSession() {
        val wrong = Wire(identity("FM-1_86010001"))
        assertFails { wrong.open(super16) }
        assertEquals(1, wrong.sent.size)
        val silent = Wire(identity(super16.product), byteArrayOf(-65, 119, 127))
        val session = silent.open(super16)
        session.use { assertFails { it.start() } }
        assertFails { session.change(mapOf(8 to 10)) }
        assertEquals(3, silent.sent.size)
    }
}
