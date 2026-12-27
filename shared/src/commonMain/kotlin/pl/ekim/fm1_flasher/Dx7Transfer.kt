package pl.ekim.fm1_flasher

object Dx7Transfer {
    fun send(link: MidiConnection, bank: Dx7Bank) {
        link.send(bank.syx(0))
    }

    val profile = FirmwareIdentity("FM-1", "016")

    /** Caller arms a newly opened USB input after operator action. No dump requests. */
    fun receive(link: MidiConnection, timeoutMs: Long): Dx7Bank {
        require(timeoutMs > 0)
        return Dx7Bank.parseSyx(checkNotNull(link.receive(timeoutMs)))
    }
}

enum class BankStage { CONNECT, ARM, LISTEN, SAVED, STOPPED, PREVIEW, DECLARE, MANUAL, FINISHED }

data class BankProgress(
    val stage: BankStage = BankStage.CONNECT,
    val slot: BankSlot? = null,
    val token: String = "",
    val backup: String = "",
    val possibleEcho: Boolean = false,
    val preview: List<BankChange> = emptyList(),
    val results: List<BankResult> = emptyList(),
    val captured: List<BankSlot> = emptyList(),
    val savedId: String? = null,
)
