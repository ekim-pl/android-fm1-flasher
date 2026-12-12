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
    private fun prompt(stage: BankStage, slot: BankSlot?, op: BankOp): BankAction {
        val token = UUID.randomUUID().toString()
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
            val session = FlashSession({ _, _ -> error("No reconnect") }, { _, _ -> })
            check(session.identify(link) == Dx7Transfer.profile)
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

    fun run(action: BankAction) {
        try {
            show(BankProgress())
            connected { }
            val slots = if (action.id.isEmpty()) BankSlot.entries else listOf(BankSlot.valueOf(action.id))
            val banks = slots.map { slot ->
                export(slot).also { show(progress.copy(stage = BankStage.CONNECT, captured = progress.captured + slot)) }
            }
            alive()
            val date = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
            val name = "FM-1 V016 · ${slots.joinToString("")} · $date"
            if (slots.size == 1) library.importSyx(banks.single().syx(), name)
            else library.importSet(banks, name)
            show(progress.copy(stage = BankStage.SAVED, backup = name, slot = null))
        } catch (failure: Exception) {
            show(progress.copy(stage = BankStage.STOPPED, token = ""))
            throw failure
        }
    }
}
