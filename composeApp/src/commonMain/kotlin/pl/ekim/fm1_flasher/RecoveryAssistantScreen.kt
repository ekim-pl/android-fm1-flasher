package pl.ekim.fm1_flasher

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.CancellationException

internal fun AppSnapshot.revisionPackages() =
    (downloads + revisions.filter { it.available }.map { it.saved }).distinctBy { RecoveryFile(it.entry) }

internal fun AppSnapshot.recoveryPackages() = revisionPackages().map { it.entry }.filter {
    FirmwareIdentity.fromProduct(it.product)?.instrumentModel == InstrumentModel.FM1 && installBlock(it) == null
}

internal data class LoaderCheck(val midi: SmartFlash? = null, val problem: AppText? = null)

/** A new port or package must not briefly reuse the previous loader decision. */
@Composable
internal fun rememberLoaderCheck(backend: AppBackend, device: FleetDevice, entry: CatalogEntry?): LoaderCheck? {
    val current = device.identity ?: return LoaderCheck()
    if (entry == null || device.needsRomUpdate || !SmartFlash.restrictedUpdater(current, device.oldChipUpdater) ||
        FirmwareIdentity.fromProduct(entry.product)?.model != "FM-1") return LoaderCheck()
    var result by remember(backend, device, entry) { mutableStateOf<LoaderCheck?>(null) }
    LaunchedEffect(backend, device, entry) {
        result = try {
            LoaderCheck(midi = backend.inspectMidi(entry))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            LoaderCheck(problem = error.appMessage("local_file_invalid"))
        }
    }
    return result
}

/** Only prepare a backup and a plan. The ROM tools own the separate write confirmation. */
fun AppSnapshot.romFirmwarePreview(device: FleetDevice, entry: CatalogEntry): AppAction? {
    val endpoint = device.endpoint ?: return null
    if (!usbRecovery || !experimental || busy || flashing || queueRunning || device !in fleet ||
        jobs.any { it.outcome == JobOutcome.QUEUED || it.outcome == JobOutcome.RUNNING }) return null
    val port = "${endpoint.id}:${endpoint.usbPath}:${endpoint.generation}"
    if (target?.id != port || ports.singleOrNull()?.id != port || identity != device.identity ||
        identity?.model != "FM-1" || FirmwareIdentity.fromProduct(entry.product)?.model != "FM-1") return null
    if (downloads.singleOrNull { it.entry.key == entry.key }?.entry != entry || installBlock(entry) != null ||
        !device.chip.allows(entry) && entry.chip != "unknown" &&
        !(device.chip == FlashChip.UNKNOWN && entry.chip == "old")) return null
    return AppAction(AppActionKind.TOOLS_PREPARE, entry.key, FlashOperation.FIRMWARE.name,
        confirmedHash = entry.sha256, romPort = port, autoFirmwareChip = device.chip)
}

@Composable
internal fun RomPreviewButton(backend: AppBackend, device: FleetDevice, entry: CatalogEntry,
    preview: AppAction, last: FlashJob?, tools: () -> Unit, label: String) {
    var preparing by remember(preview) { mutableStateOf(false) }
    PrimaryAction(label, !preparing) {
        val live = backend.state.value
        if (!preparing && live.romFirmwarePreview(device, entry) == preview &&
            last == live.jobs.lastOrNull { it.deviceId == device.id }) {
            preparing = true
            tools()
            backend.perform(preview)
        }
    }
}

@Composable
internal fun RecoveryAssistantScreen(
    state: AppSnapshot, language: String, backend: AppBackend, id: String, initial: CatalogEntry?,
    exact: Boolean = false, back: () -> Unit, library: () -> Unit, tools: () -> Unit, tasks: () -> Unit,
) {
    fun t(key: String) = resolveCoreText(msg(key), language)
    val device = state.fleet.singleOrNull { it.id == id && it.endpoint != null }
    val last = state.jobs.lastOrNull { it.deviceId == id }
    val saved = state.recoveryPackages()
    val locked = state.jobs.any { it.outcome == JobOutcome.QUEUED || it.outcome == JobOutcome.RUNNING }
    val editable = !locked && !state.busy && !state.flashing
    SettingsPage("Recovery Assistant", t("back"), back, busy = state.busy) {
        if (device?.identity == null) {
            Text(t("ra_identify"))
            RecoveryTools(state, tools, ::t)
        } else {
            val identity = checkNotNull(device.identity)
            var selected by remember(id, device.endpoint, identity) {
                mutableStateOf(if (exact) initial else RecoveryAssistant.suggested(device, saved, last)
                    ?: initial?.takeIf { !RecoveryAssistant.tagged(identity) })
            }
            val entry = selected?.takeIf { it in saved }
            val check = rememberLoaderCheck(backend, device, entry)
            val advice = remember(device, entry, saved, last, check) {
                RecoveryAssistant.plan(device, entry, saved, last, check?.midi)
            }
            EkimCard {
                Text(device.displayAlias, style = MaterialTheme.typography.titleLarge)
                Text(identity.toString(), fontFamily = FontFamily.Monospace)
                if (advice.selectable) {
                    Choice(t("flash_chip_label"), t(device.chip.labelKey), FlashChip.entries.map { it.name to t(it.labelKey) },
                        { backend.perform(AppAction(AppActionKind.DEVICE_CHIP, id, it)) }, enabled = editable && device.detectedJedec == null)
                    Text(t(if (state.isIos) "ios_chip_help" else "fleet_chip_evidence"), style = MaterialTheme.typography.bodySmall)
                    if (saved.isNotEmpty()) Choice(t("fleet_package"), entry?.let(state::offerLabel) ?: t("no_package_selected"),
                        saved.mapIndexed { i, file -> i.toString() to "${state.offerLabel(file)} · ${file.sha256.take(8)}" },
                        { key -> selected = saved.getOrNull(key.toInt()) }, enabled = editable && !exact)
                }
            }
            if (locked) StatusNotice(t("ra_queue"), NoticeTone.Warning)
            if (check == null) {
                Text(t("checking_local_package"))
                return@SettingsPage
            }
            if (check.problem != null) {
                StatusNotice(resolveCoreText(check.problem, language), NoticeTone.Error)
                return@SettingsPage
            }
            Text(t(advice.hint), style = MaterialTheme.typography.titleMedium)
            val first = advice.first
            var failure by remember(advice) { mutableStateOf<AppText?>(null) }
            if (first != null) {
                var ready by remember(advice) { mutableStateOf(false) }
                var overlap by remember(advice) { mutableStateOf(false) }
                val steps = listOfNotNull(first, advice.next)
                LaunchedEffect(advice) {
                    try {
                        var from = identity
                        for (step in steps) {
                            val info = check.midi?.takeIf { step == entry } ?: backend.inspectMidi(step)
                            info.requireSafeSize()
                            if (info.writer == MidiWriter.UNKNOWN) failed(msg("ra_writer"))
                            if (info.overlapsV15Data(from)) overlap = true
                            from = checkNotNull(FirmwareIdentity.fromProduct(step.product))
                        }
                        ready = true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        failure = error.appMessage("local_file_invalid")
                    }
                }
                steps.forEachIndexed { index, step ->
                    EkimCard {
                        Text(t(if (index == 0) "ra_now" else "ra_later"), style = MaterialTheme.typography.labelLarge)
                        Text(state.offerLabel(step), style = MaterialTheme.typography.titleMedium)
                        Text(step.product)
                        Text("SHA-256 ${step.sha256}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
                failure?.let { StatusNotice(resolveCoreText(it, language), NoticeTone.Warning) }
                if (!ready && failure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (overlap) StatusNotice(t("smart_layout"), NoticeTone.Warning)
                StatusNotice(t("ra_warning"), NoticeTone.Warning)
                PrimaryAction(t("ra_add"), editable && ready) {
                    val live = backend.state.value
                    val files = live.recoveryPackages()
                    if (ready && !live.busy && !live.flashing && device in live.fleet && steps.all { it in files } &&
                        last == live.jobs.lastOrNull { it.deviceId == id }) {
                        ready = false
                        backend.perform(AppAction(AppActionKind.QUEUE_ADD, id, first.key, recovery = advice.approve(device)))
                        tasks()
                    }
                }
            }
            if (advice.rom || failure != null) {
                val preview = entry?.takeIf { advice.rom }?.let { state.romFirmwarePreview(device, it) }
                if (entry != null && preview != null) {
                    Text("${state.offerLabel(entry)} · ${entry.sha256.take(12)}")
                    RomPreviewButton(backend, device, entry, preview, last, tools, t("smart_rom_preview"))
                }
                RecoveryTools(state, tools, ::t)
            }
            if (first == null || failure != null) TextButton(library) { Text(t("fleet_open_library")) }
        }
    }
}

@Composable private fun RecoveryTools(state: AppSnapshot, tools: () -> Unit, t: (String) -> String) {
    EkimCard {
        Text(t("ra_usb"))
        if (state.usbRecovery) {
            if (state.experimental) OutlinedButton(tools, enabled = !state.busy) { Text(t("device_tools")) }
            else Text(t("experimental_disabled"))
        }
    }
}
