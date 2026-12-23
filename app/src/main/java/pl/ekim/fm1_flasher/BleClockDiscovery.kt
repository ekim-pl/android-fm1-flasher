package pl.ekim.fm1_flasher

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.ParcelUuid

internal class BleCandidates<T> {
    private var generation = 0L
    private var active = false
    val devices = linkedMapOf<String,T>()
    fun begin(): Long {
        devices.clear()
        active = true
        return ++generation
    }
    fun observe(epoch: Long, device: T): String? {
        if (!active || epoch != generation || device in devices.values) return null
        return "ble:$epoch:${devices.size}".also { devices[it] = device }
    }
    fun end() { active = false }
}

internal val bleGrants = arrayOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT)
internal fun Context.bleAllowed() = bleGrants.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

@SuppressLint("MissingPermission")
internal class BleClockDiscovery(private val context: Context, private val main: Handler,
    private val found: (HubOutput) -> Unit, private val finished: (String?) -> Unit) {
    val candidates = BleCandidates<BluetoothDevice>()
    private val service = ParcelUuid.fromString("03B80E5A-EDE8-4B33-A751-6CE34EC70000")
    private var cancel: (() -> Unit)? = null
    private val timeout = Runnable { stop() }

    fun stop(reason: String? = null) {
        val stopScan = cancel ?: return
        cancel = null
        candidates.end()
        main.removeCallbacks(timeout)
        runCatching { stopScan() }
        finished(reason)
    }

    fun scan() {
        stop()
        val epoch = candidates.begin()
        try {
            check(context.bleAllowed())
            val scanner = checkNotNull(context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner)
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (!context.bleAllowed()) return
                    val record = result.scanRecord ?: return
                    if (record.deviceName != "JIANT FM-1" && record.serviceUuids?.contains(service) != true) return
                    val device = result.device
                    val id = candidates.observe(epoch,device) ?: return
                    val suffix = device.address.replace(":","").takeLast(4)
                    val target = ClockTarget(id,ClockTransport.BLE,id)
                    found(HubOutput(HubRoute(target), record.deviceName ?: "BLE MIDI",
                        "BLE · $suffix · #${candidates.devices.size}", candidates.devices.size % DeviceColor.entries.size))
                }
                override fun onScanFailed(errorCode: Int) {
                    if (current === this) stop("hub_ble_error")
                }
            }
            current = callback
            cancel = { current = null; scanner.stopScan(callback) }
            scanner.startScan(callback)
            main.postDelayed(timeout,10000)
        } catch (_: Exception) {
            candidates.end()
            if (cancel != null) stop("hub_ble_error") else finished("hub_ble_error")
        }
    }
    private var current: ScanCallback? = null
}
