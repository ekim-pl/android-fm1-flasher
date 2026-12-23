package pl.ekim.fm1_flasher

/** All destinations share one absolute, monotonic deadline. Tempo in hundredths of BPM. */
class MidiClockTimeline(startNs: Long, bpm100: Int) {
    var dueNs = startNs
        private set
    var pulse = 0L
        private set
    private var tempo = bpm100.also { require(it in 4000..24000) }
    private var remainder = 0L
    private val numerator get() = 250_000_000_000L + remainder

    fun isMissed(nowNs: Long) = nowNs - dueNs >= numerator / tempo

    fun advance(bpm100: Int) {
        require(bpm100 in 4000..24000)
        if (tempo != bpm100) remainder = 0
        tempo = bpm100
        val n = numerator
        dueNs += n / tempo
        remainder = n % tempo
        pulse++
    }
}
