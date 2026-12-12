package pl.ekim.fm1_flasher

data class VoiceEdit(val index: Int, val sourceId: String, val from: Int)

class BankEditor(initial: Dx7Bank) {
    private val history = mutableListOf(initial)
    val current get() = history.last()
    fun copyVoice(index: Int, source: Dx7Bank, from: Int) =
        replaceVoice(current, index, source, from).also { history.add(it) }

    fun undo(): Dx7Bank {
        if (history.size > 1) history.removeAt(history.lastIndex)
        return current
    }

    companion object {
        fun replaceVoice(target: Dx7Bank, index: Int, source: Dx7Bank, from: Int): Dx7Bank {
            require(index in 0..31 && from in 0..31)
            val payload = target.packed()
            source.packed().copyInto(payload, index * 128, from * 128, (from + 1) * 128)
            return Dx7Bank.parseSyx(Dx7Bank.fromPacked(payload).syx(target.channel))
        }
    }
}
