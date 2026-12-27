package pl.ekim.fm1_flasher

import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** FlasherWorker owns the series. Only UI replies and cancellation cross threads. */
internal class BankMidiFlow(
    private val library: BankLibrary,
    private val endpoint: Endpoint,
    private val open: () -> MidiConnection,
    private val current: () -> Boolean,
    private val publish: (BankProgress) -> Unit,
) {
    private val replies = ArrayBlockingQueue<BankAction>(1)
    @Volatile private var cancelled = false
    @Volatile private var progress = BankProgress()

    fun cancel() { cancelled = true }
    fun reply(action: BankAction) {
        if (action.id.isNotEmpty() && action.id == progress.token) replies.offer(action)
    }

    private fun alive() = check(!cancelled && current())
    private fun show(next: BankProgress) {
        progress = next
        publish(next)
    }
    private fun prompt(stage: BankStage, slot: BankSlot?, op: BankOp, token: String = UUID.randomUUID().toString()): BankAction {
        replies.clear()
        show(progress.copy(stage = stage, slot = slot, token = token))
        val until = System.nanoTime() + TimeUnit.MINUTES.toNanos(3)
        while (System.nanoTime() < until) {
            alive()
            val reply = replies.poll(150, TimeUnit.MILLISECONDS) ?: continue
            if (reply.id != token) continue
            check(reply.op == op)
            alive()
            show(progress.copy(token = ""))
            return reply
        }
        error("DX7 timeout")
    }

    private fun <T> connected(block: (MidiConnection) -> T): T {
        alive()
        return open().use { link ->
            check(link.endpoint == endpoint)
            // A stale export/echo must fail the probe, never be skipped as an unrelated reply.
            link.send(Protocol.identityQuery)
            check(Protocol.identity(checkNotNull(link.receive(2000))) == Dx7Transfer.profile)
            check(link.receive(200) == null)
            alive()
            block(link)
        }
    }

    private fun export(slot: BankSlot): Dx7Bank {
        prompt(BankStage.ARM, slot, BankOp.ARM)
        return connected { link ->
            show(progress.copy(stage = BankStage.LISTEN))
            val interruptible = object : MidiConnection by link {
                override fun receive(timeoutMs: Long): ByteArray? {
                    val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
                    while (System.nanoTime() < until) {
                        alive()
                        link.receive(200)?.let { return it }
                    }
                    return null
                }
            }
            val bank = Dx7Transfer.receive(interruptible, 60_000)
            check(link.receive(200) == null)
            alive()
            bank
        }
    }

    private fun transfer(before: BankSetRef, selected: Map<BankSlot, BankRef>) {
        val session = BankSession(endpoint, Dx7Transfer.profile, UUID.randomUUID().toString(),
            { alive(); endpoint }, { library.sets().singleOrNull { it.id == before.id } }, { ref ->
                check(ref in library.list())
                library.load(ref)
            })
        val plan = BankWritePlan.create(session, before, selected)
        show(progress.copy(preview = plan.preview, stage = BankStage.CONNECT))
        if (plan.changes.isNotEmpty()) {
            val approval = prompt(BankStage.PREVIEW, null, BankOp.CONFIRM, plan.token)
            plan.confirm(approval.id)
        }
        for (change in plan.changes) {
            val slot = change.slot
            try {
                // Check the baseline again after approval, even for the first slot.
                val baseline = export(slot)
                connected { plan.send(it, baseline) }
                show(progress.copy(results = plan.results, stage = BankStage.CONNECT))
                val declared = prompt(BankStage.DECLARE, slot, BankOp.DECLARE)
                plan.declare(BankSlot.valueOf(declared.name))
                show(progress.copy(results = plan.results, stage = BankStage.CONNECT))
                // No output port stays open across the manual import and new export.
                val received = export(slot)
                val manual = prompt(BankStage.MANUAL, slot, BankOp.MANUAL)
                plan.verify(received, manual.name == slot.name)
                show(progress.copy(results = plan.results, stage = BankStage.CONNECT))
            } catch (failure: Exception) {
                val results = plan.results
                val unresolved = results.lastOrNull()?.let { it.slot == slot && it.evidence == BankEvidence.MISMATCH } != true
                show(progress.copy(results = if (unresolved) results + BankResult(slot, BankEvidence.UNVERIFIED) else results))
                throw failure
            }
        }
        show(progress.copy(stage = BankStage.FINISHED, slot = null))
    }

    fun run(action: BankAction) {
        try {
            show(BankProgress())
            val selected = if (action.op == BankOp.PLAN) {
                require(action.slots.isNotEmpty() && action.id.isEmpty())
                val refs = library.list().associateBy { it.id }
                action.slots.mapValues { refs.getValue(it.value).also(library::load) }
            } else emptyMap()
            connected { }
            val slots = if (action.id.isEmpty()) BankSlot.entries else listOf(BankSlot.valueOf(action.id))
            val banks = slots.map { slot ->
                export(slot).also { show(progress.copy(stage = BankStage.CONNECT, captured = progress.captured + slot)) }
            }
            alive()
            val date = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
            val name = "FM-1 V016 · ${slots.joinToString("")} · $date"
            val copy = if (slots.size == 1) null else library.importSet(banks, name)
            val savedId = copy?.id ?: library.importSyx(banks.single().syx(), name).id
            show(progress.copy(stage = BankStage.SAVED, backup = name, slot = null, savedId = savedId))
            if (selected.isNotEmpty()) transfer(checkNotNull(copy), selected)
        } catch (failure: Exception) {
            show(progress.copy(stage = BankStage.STOPPED, token = "", possibleEcho = failure is AmbiguousBankEcho))
            throw failure
        }
    }
}
