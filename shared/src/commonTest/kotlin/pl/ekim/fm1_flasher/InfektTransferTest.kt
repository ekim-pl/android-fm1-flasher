package pl.ekim.fm1_flasher

import kotlin.io.encoding.Base64
import kotlin.test.*

class InfektTransferTest {
    private val pack = FirmwareSounds.INFEKT

    @Test fun onlyTheExactReleaseAndAuthorizedSourcesCanFetchBanks() {
        val main = CatalogSource.awesome
        val mirror = CatalogSource.androidDefaults(24).single { it.id == CatalogSource.AWESOME_TFH }
        val entry = CatalogEntry("tfh-infekt", "InfeKt-FM1", "J0KERPACK", "", "1.32.2", "j0kerpack/InfeKt-FM1",
            null, null, pack.firmwareHash, pack.product, "unknown", false, directUrl = InfektFactory.PACKAGE, sourceId = main.id)
        assertTrue(InfektFactory.available(main, entry))
        assertTrue(InfektFactory.available(mirror, entry.copy(sourceId = mirror.id)))
        assertFalse(InfektFactory.available(mirror.copy(builtin = false), entry.copy(sourceId = mirror.id)))
        assertFalse(InfektFactory.available(main, entry.copy(sha256 = "0".repeat(64))))
        assertFalse(InfektFactory.available(main, entry.copy(product = "FM-1_49011905")))
        assertFalse(InfektFactory.available(main, entry.copy(directUrl = InfektFactory.PACKAGE + "?other")))
        assertFalse(InfektFactory.available(main.copy(packageScopes = setOf("https://thefirmwarehub.com/fw/")), entry))
    }

    private fun checksum(data: ByteArray, start: Int) =
        (data.sliceArray(start until data.size - 2).sumOf { it.toInt() } % 128).toByte()

    // Generated fixtures keep the publisher's sound files out of the repository.
    private fun fixture(): ByteArray {
        val bytes = ByteArray(pack.size)
        var at = 0
        fun append(data: ByteArray, start: Int) {
            data[data.size - 2] = checksum(data, start)
            data[data.lastIndex] = -9
            data.copyInto(bytes, at)
            at += data.size
        }
        repeat(2) { bank ->
            repeat(128) { slot ->
                val single = byteArrayOf(-16, 0, 32, 51, 1, 0, 16, (bank + 3).toByte(), slot.toByte()).copyOf(267)
                "Bank$bank-$slot".encodeToByteArray().copyInto(single, 249)
                append(single, 5)
                if (bank == 0 && slot == 0) append(byteArrayOf(-16, 125, 73, 88, 1, 3, 0, 21, 33).copyOf(31), 4)
            }
        }
        return bytes
    }

    @Test fun rejectsAmbiguousMissingAndModifiedFactoryData() {
        val data = fixture()
        val a = Base64.encode(data, 0, InfektTransfer.BANK_A_BYTES)
        val b = Base64.encode(data, InfektTransfer.BANK_A_BYTES)
        val page = """<script id="factdata" type="application/json">{"banks":[{"syx":"$a"},{"syx":"$b"}]}</script>"""
        assertFailsWith<InvalidInput> { InfektFactory.extract(page.encodeToByteArray()) }
        for (invalid in listOf("", page + page, page.dropLast(10), page.replace(b, "!"))) {
            assertFails { InfektFactory.extract(invalid.encodeToByteArray()) }
        }
    }

    private class Link : MidiConnection {
        override val endpoint = Endpoint(1, "usb/1")
        val sent = mutableListOf<ByteArray>()
        val pending = ArrayDeque<ByteArray>()
        override fun send(bytes: ByteArray) { sent += bytes }
        override fun receive(timeoutMs: Long) = pending.removeFirstOrNull()
        override fun close() = Unit
        fun reply(op: Int, vararg args: Int) {
            pending.add(byteArrayOf(-16, 125, 66, 85, op.toByte()) + args.map { it.toByte() }.toByteArray() + (-9).toByte())
        }
        fun hello() {
            pending.add(Protocol.identityQuery)
            reply(0x41, 4)
        }
        fun bank(data: ByteArray, bank: Int) {
            reply(0x42, bank, 0)
            repeat(128) { reply(0x50, it, 0, bank + 1) }
            if (bank == 0) reply(0x51, 0, 0, 1)
            reply(0x43, bank, 1, 0, 0)
            repeat(4) { part ->
                val names = IntArray(32 * 11)
                repeat(32) { k ->
                    val program = part * 32 + k
                    val offset = (bank * 128 + program) * 267 + (if (bank + program > 0) 31 else 0)
                    names[k * 11] = 1
                    repeat(10) { names[k * 11 + it + 1] = data[offset + 249 + it].toInt() }
                }
                reply(0x54, bank, part, 0, *names)
            }
        }
    }

    fun verifyTransfers(data: ByteArray) {
        for (options in listOf(pack.options, setOf(SoundOption.INFEKT_A), setOf(SoundOption.INFEKT_B))) {
            val indices = options.map { if (it == SoundOption.INFEKT_A) 0 else 1 }
            val link = Link()
            link.hello()
            indices.forEach { link.bank(data, it) }
            val progress = mutableListOf<Int>()
            val transfer = InfektTransfer(link, { 0L }, {}, { progress += it })
            assertEquals(SoundTransferResult.INSTALLED, transfer.install(data, options))
            assertTrue(link.pending.isEmpty())
            assertEquals((1..99).toList(), progress)
            val controls = link.sent.filter { it[1].toInt() == 125 && it[2].toInt() == 66 }
            assertEquals(listOf(1) + indices.flatMap { listOf(2, 3, 7) }, controls.map { it[4].toInt() })
            assertEquals(indices, controls.filter { it[4].toInt() == 2 }.map { it[5].toInt() })
            val singles = link.sent.filter { it.size == 267 }
            assertEquals(128 * options.size, singles.size)
            singles.forEachIndexed { index, frame ->
                assertEquals(1, frame[7].toInt())
                assertEquals(index % 128, frame[8].toInt())
                assertEquals(checksum(frame, 5), frame[265])
            }
            val extensions = link.sent.filter { it.size == 31 }
            if (0 in indices) {
                val ext = extensions.single()
                assertEquals(0, ext[5].toInt())
                assertEquals(checksum(ext, 4), ext[29])
                assertContentEquals(data.copyOfRange(275, 296), ext.copyOfRange(8, 29))
            } else assertTrue(extensions.isEmpty())
        }
    }

    @Test fun writesBothOrOnlyTheSelectedBankAndChecksAllNames() = verifyTransfers(fixture())

    @Test fun refusesInvalidSelectionsCorruptDataAndOldProtocolsBeforeArming() {
        val link = Link()
        val transfer = InfektTransfer(link, { 0L }, {}, {})
        for (options in listOf(emptySet(), setOf(SoundOption.VOCALS))) assertFails { transfer.install(fixture(), options) }
        for (index in listOf(267, 290, 249, pack.size - 2)) {
            assertFails { transfer.install(fixture().also { it[index]++ }, pack.options) }
        }
        assertTrue(link.sent.isEmpty())
        link.reply(0x41, 3)
        assertFails { transfer.install(fixture(), pack.options) }
        assertEquals(1, link.sent.size)
    }

    @Test fun timeoutRefusalAndWrongSlotOrDestinationStopTheWrite() {
        for (args in listOf(null, intArrayOf(0, 3, 1), intArrayOf(1, 0, 1), intArrayOf(0, 0, 0))) {
            val link = Link()
            link.hello()
            link.reply(0x42, 0, 0)
            if (args != null) link.reply(0x50, *args)
            assertFails { InfektTransfer(link, { 0L }, {}, {}).install(fixture(), pack.options) }
            assertEquals(1, link.sent.count { it.size == 267 })
            assertContentEquals(byteArrayOf(-16, 125, 66, 85, 4, -9), link.sent.last())
        }
    }

    @Test fun failedExtensionWrongCommitOrReadbackNeverArmsBankB() {
        val data = fixture()
        for ((op, field) in listOf(0x51 to 6, 0x43 to 6, 0x43 to 8, 0x54 to 9)) {
            val link = Link()
            link.hello()
            link.bank(data, 0)
            link.pending.first { it[4].toInt() == op }[field]++
            assertFails { InfektTransfer(link, { 0L }, {}, {}).install(data, pack.options) }
            assertEquals(1, link.sent.count { it.size == 9 && it[4].toInt() == 2 })
        }
    }
}
