package pl.ekim.fm1_flasher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.midi.MidiManager
import android.os.Handler
import kotlinx.coroutines.flow.MutableStateFlow

internal interface HubConnections {
    fun grant(target: ClockTarget, result: (Boolean) -> Unit)
    fun valid(target: ClockTarget): Boolean
    fun open(target: ClockTarget, valid: () -> Boolean, record: (Int) -> Unit): ClockPort
}

internal class HubReservation {
    private var current: Any? = null
    fun reserve(): Any? = if (current != null) null else Any().also { current = it }
    fun isCurrent(token: Any) = current === token
    fun release() { current = null }
}

/** Main-thread owner. Hardware handles and MIDI writes belong exclusively to HubSession. */
internal class HubCoordinator(
    private val service: FlasherService, private val main: Handler,
    private val manager: MidiManager?, private val midi: AndroidMidi,
    private val available: () -> Boolean,
) : HubActions {
    override val state = MutableStateFlow(HubState())
    private var ui: HubState
        get() = state.value
        set(value) { state.value = value }
    val busy get() = ui.locked
    private val gate = HubReservation()
    private val usb = service.getSystemService(UsbManager::class.java)
    private val bleIds = mutableMapOf<Int,String>()
    private var session: HubSession? = null
    private var usbRoutes = emptyList<UsbClockRoute>()
    private val discovery = BleClockDiscovery(service,main,{ output ->
        ui = ui.copy(outputs=ui.outputs + output)
    },{ reason -> ui = ui.copy(scanning=false,error=reason) })

    private fun routes(): List<UsbClockRoute> {
        val s = service.state
        val loaders = s.fleet.filter { it.identity?.isLoader == true }.mapNotNull { it.endpoint?.usbPath }.toMutableSet()
        if (s.identity?.isLoader == true) s.target?.usb?.deviceName?.let { loaders.add(it) }
        return midi.clockRoutes(loaders,service::usbEpoch)
    }

    override fun refresh() {
        usbRoutes = routes()
        val current = ui.outputs.associateBy { it.id }
        val outputs = usbRoutes.mapIndexed { index, r ->
            val old = current[r.target.id]
            val fleet = service.state.fleet.singleOrNull { it.endpoint == r.endpoint }
            val name = fleet?.displayAlias ?: old?.name ?: "USB MIDI"
            val detail = "${r.endpoint.usbPath.substringAfterLast('/')} · MIDI #${r.endpoint.id} · ${r.port+1} ${r.name}"
            val color = fleet?.color ?: old?.color ?: index % 6
            old?.copy(name=name,detail=detail,color=color,fleetId=fleet?.id)
                ?: HubOutput(HubRoute(r.target),name,detail,color,fleet?.id)
        } + ui.outputs.filter { it.transport == ClockTransport.BLE }
        replace(outputs)
    }

    private fun replace(outputs: List<HubOutput>) {
        val lost = ui.selected.any { previous -> outputs.none { it.id == previous.id } }
        ui = ui.copy(outputs=outputs,confirmed=if (lost) emptySet() else ui.confirmed)
        if (lost && busy) abort("midi_disconnected")
    }

    fun removed(id: Int) {
        val key = bleIds.remove(id) ?: return
        replace(ui.outputs.filterNot { it.id == key })
    }

    override fun select(id: String) {
        if (busy) return
        val item = ui.outputs.singleOrNull { it.id == id } ?: return
        val next = ui.outputs.map { if (it.id == id) it.copy(selected=!item.selected) else it }
        val candidate = ui.copy(outputs=next,confirmed=emptySet(),error=null)
        ui = when (candidate.decision) {
            ClockDecision.DUPLICATE, ClockDecision.LIMIT -> ui.copy(error="hub_duplicate")
            else -> candidate
        }
    }

    override fun confirmDistinct(confirmed: Boolean) {
        if (!busy) ui = ui.copy(confirmed=if (confirmed) ui.selected.map { it.id }.toSet() else emptySet())
    }

    fun scan(allowed: Boolean) {
        if (busy || !available()) return
        cancelScan()
        replace(ui.outputs.filter { it.transport == ClockTransport.USB })
        if (!allowed) { ui = ui.copy(error="hub_ble_error"); return }
        ui = ui.copy(scanning=true,error=null)
        discovery.scan()
    }
    override fun cancelScan() = discovery.stop()

    override fun update(route: HubRoute) {
        val old = ui.selected.singleOrNull { it.route.target == route.target } ?: return
        if (busy && (!ui.connected || old.route.mode != route.mode)) return
        ui = ui.copy(outputs=ui.outputs.map { if (it.id == route.id) it.copy(route=route) else it })
        if (ui.connected) session?.controls?.update(route)
    }

    override fun rename(id: String, alias: String, color: Int) {
        if (busy || color !in DeviceColor.entries.indices || alias.isBlank()) return
        val item = ui.selected.singleOrNull { it.id == id } ?: return
        val name = alias.trim().take(48)
        item.fleetId?.let { fleetId ->
            if (service.state.busy) return
            service.configureDevice(fleetId,name,color=color)
        }
        ui = ui.copy(outputs=ui.outputs.map { if (it.id == id) it.copy(name=name,color=color) else it })
    }

    override fun setTempo(bpm: Int) {
        ui = ui.copy(bpm=bpm.coerceIn(40,240))
        session?.setTempo(ui.bpm*100)
    }
    override fun xy(id: String, point: XyPoint) {
        if (!ui.connected) return
        ui = ui.withPosition(id,point)
        session?.controls?.xy(id,point.x,point.y)
    }
    override fun testNote(id: String) { if (ui.connected) session?.controls?.testNote(id) }
    override fun releaseNote() { if (ui.connected) session?.controls?.releaseNote() }
    override fun sendProgram(id: String) {
        if (ui.connected && session?.controls?.sendProgram(id) != true) ui = ui.copy(error="midi_busy")
    }

    fun connect(play: Boolean, permission: (UsbDevice,(Boolean) -> Unit) -> Unit) {
        if (play && ui.phase == HubPhase.READY && ui.hasClock) { session?.startClock(); return }
        if (busy || ui.scanning) return
        if (!available() || manager == null) { ui = ui.copy(error="midi_busy"); return }
        val requested = ui.selected.map { it.id }.toSet()
        refresh()
        if (requested != ui.selected.map { it.id }.toSet()) {
            ui = ui.copy(error="midi_disconnected")
            return
        }
        val wired = usbRoutes.associateBy { it.target }
        val radios = discovery.candidates.devices.toMap()
        connect(play, object : HubConnections {
            override fun grant(target: ClockTarget, result: (Boolean) -> Unit) {
                val route = wired[target]
                val device = midi.interfaces().singleOrNull { it.endpoint == route?.endpoint }?.usb
                    ?: return result(false)
                permission(device) { granted -> result(granted && usb.hasPermission(device)) }
            }

            override fun valid(target: ClockTarget): Boolean {
                if (target.transport == ClockTransport.BLE) return service.bleAllowed() && target.id in radios
                val route = wired[target] ?: return false
                return route in routes() && usb.deviceList[target.deviceKey]?.let(usb::hasPermission) == true
            }

            override fun open(target: ClockTarget, valid: () -> Boolean, record: (Int) -> Unit): ClockPort {
                val route = wired[target]
                val info = route?.let { r -> midi.interfaces().singleOrNull { it.endpoint == r.endpoint }?.info }
                return manager.openClockPort(main,info,radios[target.id],route?.port,valid,record)
            }
        })
    }

    internal fun connect(play: Boolean, ports: HubConnections) {
        if (busy || ui.scanning || !available() || ui.decision != ClockDecision.READY || play && !ui.hasClock) return
        val token = gate.reserve() ?: return
        val selected = ui.selected.map { it.route }
        ui = ui.copy(phase=HubPhase.PERMISSION,error=null,opened=0,pulse=0,lateUs=0,spanUs=0)
        service.startService(Intent(service,FlasherService::class.java).setAction("MIDI_HUB"))
        val wired = selected.filter { it.target.transport == ClockTransport.USB }
        fun next(index: Int) {
            if (!gate.isCurrent(token)) return
            if (!available() || ui.decision != ClockDecision.READY) return abort("midi_busy")
            if (index == wired.size) {
                launch(token,selected,play,ports)
                return
            }
            ports.grant(wired[index].target) { granted ->
                if (gate.isCurrent(token)) {
                    if (granted) next(index+1) else abort("usb_permission_denied")
                }
            }
        }
        next(0)
    }

    private fun launch(token: Any, selected: List<HubRoute>, play: Boolean, ports: HubConnections) {
        ui = ui.copy(phase=HubPhase.OPENING)
        val worker = HubSession({ progress -> main.post {
            if (gate.isCurrent(token) && ui.phase != HubPhase.CLOSING) ui = ui.copy(
                phase=when {
                    progress.playing -> HubPhase.PLAYING
                    progress.ready -> HubPhase.READY
                    else -> HubPhase.OPENING
                }, opened=progress.opened, pulse=progress.pulse,lateUs=progress.lateNs/1000,spanUs=progress.spanNs/1000)
        } }, { reason -> main.post { if (gate.isCurrent(token)) finish(reason) } })
        session = worker
        fun valid(target: ClockTarget) = worker.running && ports.valid(target)
        worker.open(selected,{ target ->
            ports.open(target,{ valid(target) }) { id ->
                if (gate.isCurrent(token) && target.transport == ClockTransport.BLE) bleIds[id] = target.id
            }
        },ui.bpm*100,play) { selected.all { valid(it.target) } }
        if (selected.any { it.target.transport == ClockTransport.BLE }) main.postDelayed(checkRadio,500)
    }

    private val checkRadio = object : Runnable {
        @SuppressLint("MissingPermission")
        override fun run() {
            if (!busy || ui.phase == HubPhase.CLOSING) return
            if (!service.bleAllowed() || !runCatching {
                    service.getSystemService(BluetoothManager::class.java).adapter?.isEnabled == true
                }.getOrDefault(false)) {
                replace(ui.outputs.filter { it.transport == ClockTransport.USB })
            } else main.postDelayed(this,500)
        }
    }

    private fun finish(reason: String?) {
        main.removeCallbacks(checkRadio)
        gate.release()
        bleIds.clear()
        session = null
        ui = ui.copy(phase=HubPhase.OFF,opened=0,error=reason ?: ui.error)
        if (!service.state.busy) service.stopSelf()
    }

    private fun abort(reason: String?) {
        if (!busy || ui.phase == HubPhase.CLOSING) return
        ui = ui.copy(phase=HubPhase.CLOSING,error=reason)
        session?.stop() ?: finish(reason)
    }
    override fun stop() { cancelScan(); abort(null) }
}
