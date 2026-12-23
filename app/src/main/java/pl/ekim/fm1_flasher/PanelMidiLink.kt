package pl.ekim.fm1_flasher

import android.media.midi.MidiDevice
import android.media.midi.MidiManager
import android.media.midi.MidiReceiver
import android.os.Handler
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal interface PanelLink : Closeable {
    fun send(bytes: ByteArray)
}

/** The waiter owns the handle only after validation. A late callback still owns its result. */
internal class PanelOpen<T : Closeable>(private val timeoutSeconds: Long = 5) {
    private val ready = CountDownLatch(1)
    private var done = false
    private var device: T? = null

    @Synchronized fun complete(value: T?) {
        if (done) value?.close()
        else {
            device = value
            ready.countDown()
        }
    }

    fun await(valid: () -> Boolean): T {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        try {
            while (!ready.await(25, TimeUnit.MILLISECONDS)) {
                check(valid()) { "usb_port_gone" }
                check(System.nanoTime() < deadline) { "midi_open_timeout" }
            }
            check(valid()) { "usb_port_gone" }
            return synchronized(this) { checkNotNull(device) { "midi_busy" }.also { device = null } }
        } finally {
            synchronized(this) { done = true; device?.close() }
        }
    }
}

internal class PanelPorts<I : Closeable, O : Closeable>(
    val input: I, val output: O, private val handles: MutableList<Closeable>,
) : Closeable {
    override fun close() = closeHandles(handles)
}

private fun closeHandles(handles: MutableList<Closeable>) {
    var first: Exception? = null
    while (handles.isNotEmpty()) {
        try { handles.removeAt(handles.lastIndex).close() }
        catch (failure: Exception) { if (first == null) first = failure }
    }
    if (first != null) throw IllegalStateException("midi_disconnected", first)
}

internal fun <D : Closeable, I : Closeable, O : Closeable> openPanelPorts(
    route: PanelRoute, valid: () -> Boolean,
    open: (Endpoint) -> D, input: (D, Int) -> I?, output: (D, Int) -> O?,
): PanelPorts<I, O> {
    require(route.to.toInstrument && !route.from.toInstrument)
    val endpoints = listOf(route.to.endpoint, route.from.endpoint).distinct()
    require(endpoints.all { it.usbPath == route.usbPath })
    val handles = mutableListOf<Closeable>()
    fun <T : Closeable> retain(handle: T?): T {
        handles.add(checkNotNull(handle) { "midi_busy" })
        check(valid()) { "usb_port_gone" }
        return handle
    }
    try {
        check(valid()) { "usb_port_gone" }
        val devices = endpoints.associateWith { retain(open(it)) }
        val to = retain(input(devices.getValue(route.to.endpoint), route.to.portNumber))
        val from = retain(output(devices.getValue(route.from.endpoint), route.from.portNumber))
        return PanelPorts(to, from, handles)
    } catch (failure: Exception) {
        closeHandles(handles)
        throw failure
    }
}

internal fun AndroidMidi.openPanel(
    manager: MidiManager, main: Handler, route: PanelRoute, valid: () -> Boolean,
    receive: (ByteArray, Int, Int) -> Unit,
): PanelLink {
    val ports = openPanelPorts(route, valid, { endpoint ->
        val info = interfaces().singleOrNull { it.endpoint == endpoint }?.info ?: error("usb_port_gone")
        val pending = PanelOpen<MidiDevice>()
        manager.openDevice(info, pending::complete, main)
        pending.await(valid)
    }, MidiDevice::openInputPort, MidiDevice::openOutputPort)
    val receiver = object : MidiReceiver() {
        override fun onSend(data: ByteArray, offset: Int, count: Int, timestamp: Long) =
            receive(data, offset, count)
    }
    try { ports.output.connect(receiver) }
    catch (failure: Exception) { ports.close(); throw failure }
    return object : PanelLink {
        override fun send(bytes: ByteArray) = ports.input.send(bytes, 0, bytes.size)
        override fun close() {
            try { ports.output.disconnect(receiver) } finally { ports.close() }
        }
    }
}
