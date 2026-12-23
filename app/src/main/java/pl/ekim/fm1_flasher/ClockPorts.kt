package pl.ekim.fm1_flasher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.os.Handler

internal data class UsbClockRoute(val endpoint: Endpoint, val epoch: Long, val port: Int, val name: String) {
    val target = ClockTarget("usb:${endpoint.id}:${endpoint.generation}:$epoch:$port",ClockTransport.USB,endpoint.usbPath)
}

internal fun usbClockRoutes(ports: List<PanelPort>, loaderPaths: Set<String>, epoch: (String) -> Long) =
    ports.filter { it.toInstrument && it.endpoint.usbPath !in loaderPaths &&
        !it.name.endsWith(" Private",ignoreCase=true) }.map {
        UsbClockRoute(it.endpoint,epoch(it.endpoint.usbPath),it.portNumber,it.name)
    }

internal fun AndroidMidi.clockRoutes(loaderPaths: Set<String>, epoch: (String) -> Long) =
    usbClockRoutes(interfaces().flatMap { usb -> usb.info.ports.map {
        PanelPort(usb.endpoint,it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT,it.portNumber,it.name.orEmpty())
    } }, loaderPaths, epoch)

/** Called on one worker. Late callbacks retain ownership via PanelOpen. */
@SuppressLint("MissingPermission")
internal fun MidiManager.openClockPort(main: Handler, info: MidiDeviceInfo?, ble: BluetoothDevice?,
    number: Int?, valid: () -> Boolean, opened: (Int) -> Unit): ClockPort {
    check(valid()) { "midi_disconnected" }
    val pending = PanelOpen<MidiDevice>(if (ble != null) 10 else 5)
    val callback = MidiManager.OnDeviceOpenedListener { device ->
        if (device != null) opened(device.info.id)
        pending.complete(device)
    }
    if (ble != null) openBluetoothDevice(ble,callback,main)
    else openDevice(checkNotNull(info),callback,main)
    val device = pending.await(valid)
    try {
        val port = number ?: device.info.ports.singleOrNull { it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT }
            ?.portNumber ?: error("fleet_ports_ambiguous")
        val input = device.openInputPort(port) ?: error("midi_write_busy")
        return object : ClockPort {
            override fun send(bytes: ByteArray, dueNs: Long) = input.send(bytes,0,bytes.size,dueNs)
            override fun close() { try { input.close() } finally { device.close() } }
        }
    } catch (e: Exception) { device.close(); throw e }
}
