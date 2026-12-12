package pl.ekim.fm1_flasher

class AmbiguousBankEcho : IllegalStateException("DX7 • echo")

class BankSession(
    val endpoint: Endpoint,
    val profile: FirmwareIdentity,
    val nonce: String,
    val current: () -> Endpoint?,
    val freshCopy: () -> BankSetRef?,
    val load: (BankRef) -> Dx7Bank,
)

data class BankChange(val slot: BankSlot, val ref: BankRef, val positions: List<Int>)
enum class BankEvidence { SENT, DECLARED, MATCH, MISMATCH, UNVERIFIED }
data class BankResult(val slot: BankSlot, val evidence: BankEvidence, val positions: List<Int> = emptyList())

/** Single worker, single approval. No resumable state and no physical slot addressing. */
class BankWritePlan private constructor(
    private val session: BankSession,
    private val backup: BankSetRef,
    private val selected: Map<BankSlot, BankRef>,
) {
    private enum class Phase { PREVIEW, READY, SENT, DECLARED, STOPPED }
    private var phase = Phase.PREVIEW
    private var index = 0
    private val history = mutableListOf<BankResult>()
    val results get() = history.toList()
    val token get() = session.nonce

    private fun load(ref: BankRef) = session.load(ref).also {
        check(it.payloadHash == ref.payloadHash && FirmwarePackage.sha256(it.syx()) == ref.sha256)
    }
    private fun validate() {
        check(session.current() == session.endpoint && session.profile == Dx7Transfer.profile)
        check(session.freshCopy() == backup && backup.slots.keys == BankSlot.entries.toSet())
        backup.slots.values.forEach(::load)
        selected.values.forEach(::load)
    }
    init {
        require(selected.isNotEmpty() && token.isNotBlank())
        validate()
    }
    val preview = BankSlot.entries.mapNotNull { slot ->
        selected[slot]?.let { BankChange(slot, it, load(backup.slots.getValue(slot)).differences(load(it))) }
    }
    val changes = preview.filter { it.positions.isNotEmpty() }

    fun confirm(value: String) {
        check(phase == Phase.PREVIEW)
        phase = Phase.STOPPED
        check(value == token)
        validate()
        phase = Phase.READY
    }
    fun send(link: MidiConnection, baseline: Dx7Bank) {
        check(phase == Phase.READY)
        phase = Phase.STOPPED
        val step = changes[index]
        validate()
        check(link.endpoint == session.endpoint && baseline.payloadHash == backup.slots.getValue(step.slot).payloadHash)
        val bank = load(step.ref)
        check(session.current() == session.endpoint)
        Dx7Transfer.send(link, bank)
        history += BankResult(step.slot, BankEvidence.SENT)
        phase = Phase.SENT
    }
    fun declare(letter: BankSlot) {
        check(phase == Phase.SENT)
        phase = Phase.STOPPED
        check(changes[index].slot == letter)
        history += BankResult(letter, BankEvidence.DECLARED)
        phase = Phase.DECLARED
    }
    fun verify(export: Dx7Bank, manualExport: Boolean) {
        check(phase == Phase.DECLARED)
        phase = Phase.STOPPED
        check(manualExport)
        validate()
        val step = changes[index]
        val expected = load(step.ref)
        // Even a delayed loopback can arrive after opening a fresh input. Human timing
        // alone cannot authenticate a byte-for-byte copy of the transmitted envelope.
        if (expected.syx(0).contentEquals(export.syx())) throw AmbiguousBankEcho()
        val positions = expected.differences(export)
        history += BankResult(step.slot, if (positions.isEmpty()) BankEvidence.MATCH else BankEvidence.MISMATCH, positions)
        check(positions.isEmpty())
        index++
        phase = Phase.READY
    }

    companion object {
        fun create(session: BankSession, before: BankSetRef, selected: Map<BankSlot, BankRef>) =
            BankWritePlan(session, before.copy(slots = before.slots.toMap()), selected.toMap())
    }
}
