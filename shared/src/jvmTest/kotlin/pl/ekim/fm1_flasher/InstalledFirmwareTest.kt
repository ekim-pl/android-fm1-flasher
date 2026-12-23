package pl.ekim.fm1_flasher

import kotlin.test.assertEquals
import kotlin.test.Test

class InstalledFirmwareTest {
    @Test fun upstreamLabelsAndModelWarnings() {
        val cases = checkNotNull(javaClass.getResourceAsStream("/firmware.tsv")).bufferedReader().use { it.readLines() }
        for (line in cases.filterNot { it.startsWith('#') }) {
            val fields = line.split('\t')
            val text = fields.drop(3).joinToString("\u0000", postfix = "\u0000").replace("\\r\\n", "\r\n")
            val (label, models) = InstalledFirmware.identify(text, fields[0].toInt(16))
            assertEquals(fields[1], label ?: "unknown", line)
            assertEquals(fields[2], models.joinToString(",").ifEmpty { "-" }, line)
        }
    }
}
