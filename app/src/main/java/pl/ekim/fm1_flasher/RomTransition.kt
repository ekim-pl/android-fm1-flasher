package pl.ekim.fm1_flasher

/** Two consecutive observations required. A USB path can be reused after a detach. */
internal class RomTransition {
    private var candidate: Endpoint? = null

    fun observe(midiPresent: Boolean, downloads: List<Endpoint>): Boolean {
        check(downloads.size <= 1) { "ROM • multiple download endpoints" }
        val port = downloads.singleOrNull()
        if (candidate != null) {
            check(!midiPresent && candidate == port) { "ROM • endpoint changed" }
            return true
        }
        if (!midiPresent) candidate = port
        return false
    }

    companion object {
        fun returned(old: Set<Endpoint>, first: List<Endpoint>, second: List<Endpoint>): Endpoint? {
            val fresh = first.filterNot(old::contains).singleOrNull() ?: return null
            return fresh.takeIf { second.filterNot(old::contains).singleOrNull() == fresh }
        }
    }
}
