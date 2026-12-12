package pl.ekim.fm1_flasher

import kotlin.test.*

class BankEditorTest {
    @Test fun oneWholeVoiceAndUndo() {
        val target = Dx7Bank.parseSyx(Dx7Bank.fromPacked(ByteArray(4096) { (it/128).toByte() }).syx(6))
        val data = ByteArray(4096) { 4 }.apply { this[1023] = 5 }
        val source = Dx7Bank.fromPacked(data)
        val editor = BankEditor(target)
        val changed = editor.copyVoice(31, source, 7)
        assertEquals(listOf(31), target.differences(changed))
        assertContentEquals(data.copyOfRange(896,1024), changed.packed().takeLast(128).toByteArray())
        assertNotEquals(target.syx()[4102], changed.syx()[4102])
        assertEquals(6, Dx7Bank.parseSyx(changed.syx()).channel)
        assertContentEquals(target.syx(), editor.undo().syx())
        assertFails { BankEditor.replaceVoice(target, 32, source, 1) }
        assertFails { BankEditor.replaceVoice(target, 1, source, -1) }
    }
}
