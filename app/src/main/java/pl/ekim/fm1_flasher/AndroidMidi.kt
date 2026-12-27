package pl.ekim.fm1_flasher

import android.hardware.usb.UsbDevice
import android.media.midi.*
import android.os.Handler
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class UsbMidi(val info: MidiDeviceInfo, val usb: UsbDevice, val generation: Long = 0) {
    val endpoint get() = Endpoint(info.id, usb.deviceName, generation)
    val label get() = "${info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: usb.productName ?: "USB MIDI"}\n" +
        "${usb.deviceName} · %04X:%04X · MIDI #%d".format(usb.vendorId, usb.productId, info.id)
}

class AndroidMidi(private val manager: MidiManager?, private val main: Handler) {
    private val generations = mutableMapOf<Int, Long>()
    private val paths = mutableMapOf<Int, String>()
    private var sequence = 0L
    private val retired = mutableSetOf<Int>()
    private val ambiguousSerials = mutableSetOf<String>()
    @Synchronized fun added(id: Int) { retired.remove(id) }
    @Synchronized fun removed(id: Int) { generations.remove(id); retired.add(id) }
    @Synchronized fun removedPath(path: String) { paths.filterValues { it == path }.keys.toList().forEach { removed(it) } }
    @Synchronized internal fun interfaces(): List<UsbMidi> {
        val manager = manager ?: return emptyList()
        val infos = manager.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM)
        return infos.filter {
            it.id !in retired && it.type == MidiDeviceInfo.TYPE_USB
        }.mapNotNull { info ->
            info.properties.getParcelable(MidiDeviceInfo.PROPERTY_USB_DEVICE, UsbDevice::class.java)?.let { usb ->
                val path = usb.deviceName
                if (paths[info.id] != path) generations.remove(info.id)
                paths[info.id] = path
                UsbMidi(info, usb, generations.getOrPut(info.id) { ++sequence })
            }
        }
    }

    @Synchronized fun devices(): List<UsbMidi> {
        val attached = interfaces().filter { it.info.inputPortCount > 0 && it.info.outputPortCount > 0 }
        return attached.groupBy { it.usb.deviceName }.values.flatMap { group ->
            val private = group.filter { privatePair(it.info) != null }
            private.takeIf { it.size == 1 } ?: group
        }.sortedBy { it.usb.deviceName }
    }

    private fun privatePair(info: MidiDeviceInfo): Pair<Int, Int>? {
        val ports = info.ports.filter { port ->
            val name = port.name.orEmpty()
            name.startsWith("SMK-37 ", ignoreCase = true) && name.endsWith(" Private", ignoreCase = true)
        }
        val input = ports.singleOrNull { it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT } ?: return null
        val output = ports.singleOrNull { it.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT } ?: return null
        return (input.portNumber to output.portNumber).takeIf { input.name.equals(output.name, ignoreCase = true) }
    }

    @Synchronized fun unitSerial(target: UsbMidi): String? {
        val serial = runCatching { target.usb.serialNumber }.getOrNull()?.trim()
            ?.takeIf { it.isNotBlank() && it.any { digit -> digit != '0' } && it.any { digit -> !digit.equals('f', true) } }
            ?: return null
        val current = devices()
        val matching = current.filter { runCatching { it.usb.serialNumber }.getOrNull()?.trim() == serial }
            .map { it.usb.deviceName }.distinct()
        if (matching.size > 1) ambiguousSerials += serial
        return serial.takeIf { it !in ambiguousSerials &&
            current.any { port -> port.endpoint == target.endpoint } && matching.singleOrNull() == target.usb.deviceName }
    }

    fun open(target: UsbMidi, firstPortForRom: Boolean = false, dx7: Boolean = false, bankRead: Boolean = false, mapper: Boolean = false): MidiConnection {
        MidiSessionGuard.acquire()
        try {
            val connection = openUnlocked(target, firstPortForRom, dx7, bankRead, mapper)
            return object : MidiConnection by connection {
                override val unitSerial get() = this@AndroidMidi.unitSerial(target)
                private var closed = false
                override fun close() {
                    if (closed) return
                    closed = true
                    try { connection.close() } finally { MidiSessionGuard.release() }
                }
            }
        } catch (failure: Exception) { MidiSessionGuard.release(); throw failure }
    }

    private fun openUnlocked(target: UsbMidi, firstPortForRom: Boolean, dx7: Boolean, bankRead: Boolean, mapper: Boolean): MidiConnection {
        val manager = manager ?: failed(msg(R.string.midi_unavailable))
        check(devices().any { it.endpoint == target.endpoint }) { failed(msg(R.string.usb_port_gone)) }
        check(devices().count { it.usb.deviceName == target.usb.deviceName } == 1) { failed(msg("fleet_ports_ambiguous")) }
        if (firstPortForRom) {
            val usbInterfaces = manager.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM).filter {
                it.type == MidiDeviceInfo.TYPE_USB &&
                    it.properties.getParcelable(MidiDeviceInfo.PROPERTY_USB_DEVICE, UsbDevice::class.java)?.deviceName == target.usb.deviceName
            }
            check(usbInterfaces.singleOrNull()?.id == target.info.id) { failed(msg("fleet_ports_ambiguous")) }
        }
        val ready = CountDownLatch(1)
        val lock = Any()
        var opened: MidiDevice? = null
        var expired = false
        manager.openDevice(target.info, { device ->
            synchronized(lock) {
                if (expired) device?.close() else { opened = device; ready.countDown() }
            }
        }, main)
        try {
            check(ready.await(8, TimeUnit.SECONDS)) { failed(msg(R.string.midi_open_timeout)) }
        } catch (failure: Exception) {
            synchronized(lock) { expired = true; opened?.close() }
            throw failure
        }
        check(devices().any { it.endpoint == target.endpoint }) { synchronized(lock) { opened?.close() }; failed(msg(R.string.usb_port_gone)) }
        val device = synchronized(lock) { opened } ?: failed(msg(R.string.midi_busy))
        try {
            val pair = if (firstPortForRom) 0 to 0 else privatePair(target.info) ?: run {
                check(target.info.inputPortCount == 1 && target.info.outputPortCount == 1) { failed(msg("fleet_ports_ambiguous")) }
                0 to 0
            }
            val (inputIndex, outputIndex) = pair
            val input = device.openInputPort(inputIndex) ?: failed(msg(R.string.midi_write_busy))
            try {
                val output = device.openOutputPort(outputIndex) ?: failed(msg(R.string.midi_read_busy))
                try { return Link(target.endpoint, device, input, output, dx7, bankRead, mapper) }
                catch (failure: Exception) { output.close(); throw failure }
            } catch (failure: Exception) { input.close(); throw failure }
        } catch (failure: Exception) { device.close(); throw failure }
    }

    private inner class Link(
        override val endpoint: Endpoint, private val device: MidiDevice,
        private val input: MidiInputPort, private val output: MidiOutputPort, dx7: Boolean, bankRead: Boolean, mapper: Boolean,
    ) : MidiConnection {
        private val queue = MidiFrames(dx7, bankRead, mapper)
        private val failure = AtomicReference<Exception?>()
        @Volatile private var closed = false
        @Volatile private var disconnected = false
        private val callback = object : MidiManager.DeviceCallback() {
            override fun onDeviceRemoved(info: MidiDeviceInfo) {
                if (info.id == endpoint.id) disconnected = true
            }
        }
        private val receiver = object : MidiReceiver() {
            override fun onSend(data: ByteArray, offset: Int, count: Int, timestamp: Long) {
                try { queue.accept(data, offset, count) }
                catch (problem: Exception) { failure.compareAndSet(null, problem) }
            }
        }
        init {
            manager?.registerDeviceCallback(MidiManager.TRANSPORT_MIDI_BYTE_STREAM, { command -> main.post(command) }, callback)
            try {
                check(devices().any { it.endpoint == endpoint }) { failed(msg(R.string.midi_disconnected)) }
                output.connect(receiver)
            } catch (failure: Exception) { manager?.unregisterDeviceCallback(callback); throw failure }
        }

        override fun send(bytes: ByteArray) {
            checkAlive()
            input.send(bytes, 0, bytes.size)
        }

        override fun receive(timeoutMs: Long): ByteArray? {
            val deadline = System.nanoTime() / 1_000_000 + timeoutMs
            while (true) {
                checkAlive()
                val remaining = deadline - System.nanoTime() / 1_000_000
                if (remaining <= 0) return null
                queue.poll(remaining.coerceAtMost(200))?.let { return it }
            }
        }

        private fun checkAlive() {
            failure.get()?.let { throw IOException(it.message, it) }
            if (closed || disconnected) failed(msg(R.string.midi_disconnected))
        }

        override fun close() {
            if (closed) return
            closed = true
            runCatching { manager?.unregisterDeviceCallback(callback) }
            runCatching { output.disconnect(receiver) }
            runCatching { output.close() }
            runCatching { input.close() }
            runCatching { device.close() }
        }
    }
}

internal class MidiFrames(dx7: Boolean, bankRead: Boolean = false, mapper: Boolean = false) {
    // A SUPER16 backup is pushed in a burst, unlike the request/response installer.
    private val frames = LinkedBlockingQueue<ByteArray>(if (bankRead) 2048 else 128)
    private val assembler = SysExAssembler(dx7 || bankRead) {
        check(frames.offer(it)) { failed(msg(R.string.midi_buffer_full)) }
    }
    private val controls = if (!mapper) null else MidiStreamParser { packet, error ->
        if (error.isEmpty() && packet.size == 3 && packet[0].toInt() == -65 && packet[1].toInt() == 119)
            check(frames.offer(packet)) { failed(msg(R.string.midi_buffer_full)) }
    }

    @Synchronized fun accept(bytes: ByteArray, offset: Int, count: Int) {
        assembler.accept(bytes, offset, count)
        controls?.accept(bytes.copyOfRange(offset, offset + count))
    }
    fun poll(timeoutMs: Long): ByteArray? = frames.poll(timeoutMs, TimeUnit.MILLISECONDS)
}
