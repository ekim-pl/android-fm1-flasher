package pl.ekim.fm1_flasher

import kotlin.test.*

class DanZaiTransferTest {
    private class Link(vararg replies: ByteArray) : MidiConnection {
        override val endpoint = Endpoint(1, "usb/1")
        val sent = mutableListOf<ByteArray>()
        val pending = ArrayDeque(replies.toList())
        override fun send(bytes: ByteArray) { sent += bytes }
        override fun receive(timeoutMs: Long) = pending.removeFirstOrNull()
        override fun close() = Unit
    }

    private fun transfer(link: Link) = DanZaiTransfer(link, { 0L }, {}, {})
    private fun reply(cmd: Int, vararg data: Int) =
        byteArrayOf(0xf0.toByte(), 0x7d, 0x46, 0x4c, cmd.toByte()) + data.map { it.toByte() }.toByteArray() + 0xf7.toByte()

    private fun bank() = ByteArray(515) { it.toByte() }.also {
        "S16K".encodeToByteArray().copyInto(it)
        Protocol.little(200, 2).copyInto(it, 6)
        Protocol.little(it.size.toLong(), 4).copyInto(it, 8)
    }

    private fun vocals(size: Int = 512 + 259) = ByteArray(size).also {
        "FSMP".encodeToByteArray().copyInto(it)
        "BBDATA".encodeToByteArray().copyInto(it, 8)
        val data = "BBDB".encodeToByteArray() + ByteArray(size - 512 - 4) { n -> (n + 128).toByte() }
        Protocol.little(data.size.toLong(), 4).copyInto(it, 16)
        Protocol.little(StoredArchive.crc(data).toLong(), 4).copyInto(it, 20)
        data.copyInto(it, 512)
    }

    @Test fun super16RespondsToPullsWithPaddingAndAcknowledgesTheTerminal() {
        val link = Link(readRequest(0, 512), readRequest(512, 8, 3), readRequest(0xc0000000, 8, 4))
        val data = bank()
        assertEquals(SoundTransferResult.INSTALLED, transfer(link).sendSuper16(data))
        assertContentEquals(Protocol.frame(0x51, Protocol.little(515, 4) + Protocol.little(StoredArchive.crc(data).toLong(), 4)), link.sent.first())
        assertContentEquals(data.copyOfRange(0, 512), Protocol.payload(link.sent[1], 0x30)!!.copyOfRange(8, 520))
        assertContentEquals(Protocol.response(Protocol.ReadRequest(3, 512, 8), byteArrayOf(0, 1, 2, 0, 0, 0, 0, 0)), link.sent[2])
        assertContentEquals(Protocol.response(Protocol.ReadRequest(4, 0xc0000000, 8), "success\u0000".encodeToByteArray()), link.sent.last())
    }

    @Test fun super16StopsOnTimeoutDeviceFailureBadRequestsAndContinuityLoss() {
        for (request in listOf(readRequest(515, 1), readRequest(0, 513), readRequest(0, 0))) {
            val link = Link(request)
            assertFails { transfer(link).sendSuper16(bank()) }
            assertEquals(1, link.sent.size)
        }
        assertFailsWith<OperationFailed> { transfer(Link()).sendSuper16(bank()) }
        val error = Link(readRequest(0xcf000007, 8))
        assertFails { transfer(error).sendSuper16(bank()) }
        assertEquals(2, error.sent.size)
        val lost = Link(readRequest(0, 512))
        val session = DanZaiTransfer(lost, { 0L }, { check(lost.pending.isNotEmpty()) }, {})
        assertFails { session.sendSuper16(bank()) }
        assertEquals(1, lost.sent.size)
    }

    @Test fun vocalsMatchOnlyTheReviewedFirmwareAndPublisherUrl() {
        val files = "https://danzaimusic.com/firmware/bangbang/install/files"
        val puppet = assertNotNull(FirmwareSounds.forFirmware("3980de26b60a25d5f07c835ea9f1e7c37dd1ecd7b68c62a3b3d53bd1f88b6380"))
        val crew = assertNotNull(FirmwareSounds.forFirmware("c00de8b82416098954b4c9d705a03a6435011cc45ab5c060fbb059354ae9d82a"))
        val oldUrl = "$files/bangbang-fm1-1.2.1.fwsc"
        val newUrl = "$files/bangbang-fm1-2.0.3-crew.fwsc"
        assertEquals("$files/bangbang-fm1-1.2.1.bbdata", puppet.vocalsUrlFor(oldUrl))
        assertEquals("$files/bangbang-fm1-2.0.1.bbdata", crew.vocalsUrlFor(newUrl))
        assertNull(crew.vocalsUrlFor(oldUrl))
        assertNull(puppet.vocalsUrlFor(newUrl))
        assertNull(crew.vocalsUrlFor(newUrl + "?mirror"))
        assertEquals(79540, crew.size)
        assertEquals(63628, puppet.size)
        for (pack in listOf(puppet, crew)) {
            assertEquals(setOf(SoundOption.VOCALS), pack.options)
            assertFalse(pack.candidate(FirmwareIdentity("FM-1", "900")))
            assertFailsWith<InvalidInput> { pack.verify(vocals(pack.size)) }
        }
    }

    @Test fun crewVocalUpdateReplacesOldDataAndAddressesTheLastBlockAbove64KiB() {
        val link = Link(reply(15, 0, 0, 1, 66, 66, 68, 65, 84, 65, 0), reply(13, 0, 1), reply(11, 0, 0))
        repeat(309) { link.pending.addLast(reply(12, 0, 0)) }
        link.pending.addLast(reply(13, 0, 0))
        assertEquals(SoundTransferResult.INSTALLED, transfer(link).sendVocals(vocals(FirmwareSounds.BANG_BANG_203.size)))
        val lastBlock = link.sent[link.sent.lastIndex - 1]
        // The last 180 bytes start at 512 + 308 * 256, encoded in three seven-bit groups.
        assertContentEquals(byteArrayOf(12, 0, 0, 108, 4), lastBlock.copyOfRange(4, 9))
        assertEquals(13, link.sent.last()[4].toInt())
    }

    @Test fun vocalsNeverEraseAUserSampleOrAnUnrecognizedReply() {
        val user = Link(reply(15, 0, 0, 1, 65, 66, 0))
        assertEquals(SoundTransferResult.KEPT_SAMPLE, transfer(user).sendVocals(vocals()))
        assertContentEquals(reply(15), user.sent.single())
        val broken = Link(reply(15, 0))
        assertFails { transfer(broken).sendVocals(vocals()) }
        assertEquals(1, broken.sent.size)
        val unchanged = Link(reply(15, 0, 0, 1, 66, 66, 68, 65, 84, 65, 0), reply(13, 0, 0))
        assertEquals(SoundTransferResult.INSTALLED, transfer(unchanged).sendVocals(vocals()))
        assertEquals(listOf(15, 13), unchanged.sent.map { it[4].toInt() })
    }

    @Test fun vocalsUseSlotZeroSevenBitBlocksAndAHeaderCommit() {
        val link = Link(reply(15, 0, 0, 0), reply(11, 0, 0), reply(12, 0, 0), reply(12, 0, 0), reply(13, 0, 0))
        assertEquals(SoundTransferResult.INSTALLED, transfer(link).sendVocals(vocals()))
        assertEquals(listOf(15, 11, 12, 12, 13), link.sent.map { it[4].toInt() })
        assertContentEquals(byteArrayOf(0, 0, 4, 0, 112, 66, 66, 68, 66, 0, 1, 2), link.sent[2].copyOfRange(5, 17))
        assertContentEquals(byteArrayOf(0, 0, 6, 0), link.sent[3].copyOfRange(5, 9))
        assertEquals(1 + 480 + 69 + 6, link.sent.last().size)
        for (packet in link.sent) assertTrue(packet.slice(1 until packet.lastIndex).all { it >= 0 })
    }

    @Test fun invalidDataOrFailedChunkCannotCommitAVocalSample() {
        val link = Link(reply(15, 0, 0, 0), reply(11, 0, 0), reply(12, 0, 2))
        assertFails { transfer(link).sendVocals(vocals().apply { this[lastIndex] = 0 }) }
        assertTrue(link.sent.isEmpty())
        assertFails { transfer(link).sendVocals(vocals()) }
        assertEquals(listOf(15, 11, 12), link.sent.map { it[4].toInt() })
    }

    @Test fun unverifiedBankBlocksTheFlashBeforeAnyMidiCommand() {
        val link = Link()
        val image = FirmwarePackage.inspect(testPackage())
        val session = FlashSession({ _, _ -> error("Unexpected reconnect") }, { _, _ -> })
        assertFailsWith<OperationFailed> { session.flash(image, link, image.identity, bank()) }
        assertTrue(link.sent.isEmpty())
        assertFailsWith<InvalidInput> { FirmwareSounds.SUPER16.verify(ByteArray(FirmwareSounds.SUPER16.size)) }
    }
}
