package pl.ekim.fm1_flasher

import kotlin.test.*

class DeviceInspectorTest {
    private val endpoint = Endpoint(1, "PRIVATE_USB", 5)
    private val device = FleetDevice("PRIVATE_ID", "PRIVATE_ALIAS", endpoint = endpoint,
        identity = FirmwareIdentity("FM-1", "529"), chip = FlashChip.OLD, serial = "PRIVATE_SERIAL")
    private val info = DeviceDiagnostics(0xB36014, 123, FlashLayout.SIZE, "0123456789abcdef", "3.1", "MIDI")

    @Test fun matchingAttachmentOnlyAndConflictDoesNotChangeSelection() {
        val other = device.copy(id = "another", endpoint = endpoint.copy(id = 2))
        val log = InspectionLog().midi(other, 1).midi(device, 2).memory(info, device, 3)
        assertEquals(2, log.readings.count { it.current })
        val reading = log.readings.first()
        assertTrue(reading.conflict)
        assertFalse(reading.forDisplay(device.copy(chip = FlashChip.NEW)).conflict)
        assertFalse(reading.forDisplay(other).current)
        assertFalse(reading.forDisplay(device.copy(endpoint = endpoint.copy(generation = 6))).current)
        assertEquals(FlashChip.OLD, device.chip)
        assertNull(log.readings.first { it.owner == other.id }.jedec)
        val detached = log.retain(listOf(other.endpoint!!, endpoint.copy(generation = 6)))
        assertFalse(detached.readings.first().current)
        assertTrue(detached.readings.first { it.owner == other.id }.current)
        assertFalse(detached.retain(listOf(endpoint)).readings.first().current)
    }

    @Test fun romIsIndependentAndUnknownChipIsNeverGuessed() {
        val log = InspectionLog().midi(device, 1).memory(info.copy(transport = "ROM", flashId = 123), null, 2)
        val rom = log.readings.first()
        assertNull(rom.owner)
        assertNull(rom.firmware)
        assertEquals(FlashChip.UNKNOWN, rom.detected)
        assertEquals(256, rom.sectors)
        assertFalse(log.clearMemory().readings.first().current)
        assertTrue(log.clearMemory().readings.last().current)
        assertNull(rom.copy(capacity = 0).sectors)
    }

    @Test fun onlyAllowlistedReportFieldsLeaveTheApp() {
        val row = InspectionLog().memory(info.copy(loader = "PRIVATE_PATH"), device, 7).readings.first()
        val report = row.report("0.24.0-nightly.79", false)
        assertContains(report, "FM-1_529")
        assertContains(report, "0xB36014")
        assertContains(report, "CHIP_CONFLICT")
        assertFalse(report.contains("PRIVATE"))
        assertFalse(report.contains(info.uid!!))
        val hostile = device.copy(identity = FirmwareIdentity("PRIVATE_MODEL", "PRIVATE_VERSION"))
        val text = InspectionLog().midi(hostile, 8).readings.first().report("PRIVATE_TOKEN", true)
        assertFalse(text.contains("PRIVATE"))
        assertContains(text, "UNRECOGNIZED")
    }

    @Test fun unknownTransportAndAmbiguousLoaderNeverInferAnInstrument() {
        val loader = device.copy(identity = FirmwareIdentity("ota-SMK37", "PRIVATE_VERSION"))
        val log = InspectionLog().midi(loader, 1)
        val text = log.readings.first().report("0.24.0", true)
        assertContains(text, "AMBIGUOUS_LOADER")
        assertFalse(text.contains("PRIVATE"))
        assertEquals(log, log.memory(info.copy(transport = "other"), loader, 2))
        assertEquals(log, log.memory(info, null, 2))
        assertEquals(FlashChip.OLD, flashChipForJedec(0x856014))
    }

    @Test fun readingsAreBoundedAndAnOldSessionCannotBecomeLive() {
        var log = InspectionLog()
        repeat(40) { log = log.midi(device, it.toLong()) }
        assertEquals(1, log.readings.count { it.current })
        assertEquals(16, log.readings.size)
        assertEquals(38L, log.readings[1].time)
        assertTrue(log.disconnected().readings.none { it.current })
    }
}
