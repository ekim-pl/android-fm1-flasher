package pl.ekim.fm1_flasher

import android.media.midi.MidiDeviceInfo

internal fun AndroidMidi.routes(endpoint: Endpoint, epoch: Long): List<PanelRoute> =
    panelRoutes(endpoint, epoch, interfaces().flatMap { usb ->
        usb.info.ports.map { port ->
            PanelPort(usb.endpoint, port.type == MidiDeviceInfo.PortInfo.TYPE_INPUT, port.portNumber,
                port.name.orEmpty())
        }
    })

internal fun panelRoutes(endpoint: Endpoint, epoch: Long, ports: List<PanelPort>): List<PanelRoute> {
    if (ports.none { it.endpoint == endpoint }) return emptyList()
    val (inputs, outputs) = ports.filter { it.endpoint.usbPath == endpoint.usbPath }.partition { it.toInstrument }
    return inputs.flatMap { input -> outputs.map { output -> PanelRoute(endpoint, epoch, input, output) } }
}
