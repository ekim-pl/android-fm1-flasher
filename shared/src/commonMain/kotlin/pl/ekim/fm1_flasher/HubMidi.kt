package pl.ekim.fm1_flasher

enum class HubMode { CLOCK_TRANSPORT, CLOCK_ONLY, CONTROL_ONLY }

data class HubRoute(
    val target: ClockTarget, val mode: HubMode = HubMode.CLOCK_TRANSPORT,
    val channel: Int = 1, val xCc: Int = 74, val yCc: Int = 71, val program: Int = 0
) {
    init {
        require(channel in 1..16 && program in 0..127)
        require(xCc != yCc && xCc in HubMidi.controllers && yCc in HubMidi.controllers)
    }
    val id get() = target.id
}

sealed interface HubWarning {
    data class Section(val letter: Char) : HubWarning
    data class Project(val number: Int) : HubWarning
    data object Special : HubWarning
}

object HubMidi {
    val controllers = listOf(7, 10, 71, 74, 91, 93, 94, 102, 103)
    private fun status(base: Int, channel: Int): Byte {
        require(channel in 1..16)
        return (base + channel - 1).toByte()
    }
    private fun data(n: Int) = n.also { require(it in 0..127) }.toByte()
    fun cc(channel: Int, number: Int, value: Int) =
        byteArrayOf(status(0xb0, channel), data(number), data(value))
    fun note(channel: Int, key: Int, velocity: Int, on: Boolean) =
        byteArrayOf(status(if (on) 0x90 else 0x80, channel), data(key), data(velocity))
    fun pc(channel: Int, program: Int) = byteArrayOf(status(0xc0, channel), data(program))

    fun warning(channel: Int, program: Int): HubWarning? = when {
        channel != 16 -> null
        program in 0..3 -> HubWarning.Section("ABCD"[program])
        program in 16..23 -> HubWarning.Project(program - 15)
        else -> HubWarning.Special
    }
}
