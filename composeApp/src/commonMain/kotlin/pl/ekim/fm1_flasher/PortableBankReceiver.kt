@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)
package pl.ekim.fm1_flasher

import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The UI can arm exactly the displayed input or cancel while the worker waits. */
internal class PortableBankReceiver(
    private val midi: ProbeBackend,
    private val banks: PortableBanks,
    private val state: MutableStateFlow<AppSnapshot>,
    private val visible: () -> Boolean = { true },
) {
    private val generation = MutableStateFlow(0L)
    private val armed = MutableStateFlow("")

    fun cancel() {
        generation.update { it + 1 }
        armed.value = ""
        state.update { snapshot ->
            val progress = snapshot.bankProgress
            if (progress?.stage == BankStage.ARM) snapshot.copy(bankProgress = progress.copy(token = ""))
            else snapshot
        }
    }

    fun reply(action: BankAction) {
        if (action.op == BankOp.CANCEL) cancel()
        else if (visible() && action.op == BankOp.ARM && action.id.isNotEmpty() && action.id == state.value.bankProgress?.token)
            armed.value = action.id
    }

    fun receive(action: BankAction) {
        val session = generation.value
        var progress = BankProgress()
        fun show(next: BankProgress) {
            progress = next
            state.update { it.copy(bankProgress = next) }
        }
        show(progress)
        try {
            check(visible() && action.op == BankOp.RECEIVE && state.value.experimental)
            val port = checkNotNull(midi.devices().singleOrNull())
            check(action.portId == "${port.id}:${port.generation}")
            fun alive() {
                check(generation.value == session && visible() && state.value.experimental)
                check(midi.devices().singleOrNull() == port)
            }
            val capture = BankCapture(midi as BankInput, port, ::alive)
            capture.probe()
            val slots = if (action.id.isEmpty()) BankSlot.entries else listOf(BankSlot.valueOf(action.id))
            val copies = slots.map { slot ->
                val bank = capture.receive(arm = {
                    val token = Uuid.random().toString()
                    armed.value = ""
                    show(progress.copy(stage = BankStage.ARM, slot = slot, token = token))
                    val until = monotonicTimeMillis() + 180_000
                    while (armed.value != token) {
                        alive()
                        check(monotonicTimeMillis() < until)
                        blockingPause(150)
                    }
                    show(progress.copy(stage = BankStage.CONNECT, token = ""))
                }, listening = { show(progress.copy(stage = BankStage.LISTEN)) })
                show(progress.copy(stage = BankStage.CONNECT, captured = progress.captured + slot))
                bank
            }
            alive()
            val name = "FM-1 V016 · ${slots.joinToString("")} · ${formatCatalogTime(epochMillis())}"
            val savedId = banks.saveCapture(copies, name)
            show(progress.copy(stage = BankStage.SAVED, slot = null, backup = name, savedId = savedId))
        } catch (failure: Exception) {
            show(progress.copy(stage = BankStage.STOPPED, token = ""))
            failed(msg("dx_stopped"))
        } finally { armed.value = "" }
    }
}
