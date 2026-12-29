package com.laurio.slamlog.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import com.laurio.slamlog.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/** One reading from the rower's monitor (FTMS Rower Data). Null fields weren't in the packet. */
data class RowerData(
    /** Meters on the monitor's own counter (it may reset when a workout starts on the monitor). */
    val distanceM: Int?,
    val strokeRate: Double?,
    val strokes: Int?,
    /** Seconds per 500 m right now; null when not rowing. */
    val paceSec: Int?,
    val watts: Int?,
    /** SystemClock.elapsedRealtime() when it arrived. */
    val at: Long,
    /** Treadmill: belt speed (km/h) and incline (%). */
    val speedKmh: Double? = null,
    val inclinePct: Double? = null,
)

/**
 * Reads a rowing machine over the standard Bluetooth Fitness Machine service (FTMS 0x1826, Rower Data
 * 0x2AD1). The Rogue Echo Rower's M2 monitor ("ROGUE CONSOLE ……") uses it: put the monitor on
 * Connect App. Saves the rower and reconnects to it, like [HeartRateManager] does for the strap.
 */
@SuppressLint("MissingPermission") // Permissions are requested in MainActivity; calls are wrapped in try/catch.
class RowerManager(context: Context, private val store: SettingsStore, val kind: Kind = Kind.ROWER) {

    /** Which fitness machine: same Bluetooth service (FTMS), different data characteristic. */
    enum class Kind { ROWER, TREADMILL, BIKE }

    private var savedAddress: String?
        get() = when (kind) { Kind.ROWER -> store.rowerAddress; Kind.TREADMILL -> store.treadmillAddress; Kind.BIKE -> store.bikeAddress }
        set(v) { when (kind) { Kind.ROWER -> store.rowerAddress = v; Kind.TREADMILL -> store.treadmillAddress = v; Kind.BIKE -> store.bikeAddress = v } }

    private var savedName: String?
        get() = when (kind) { Kind.ROWER -> store.rowerName; Kind.TREADMILL -> store.treadmillName; Kind.BIKE -> store.bikeName }
        set(v) { when (kind) { Kind.ROWER -> store.rowerName = v; Kind.TREADMILL -> store.treadmillName = v; Kind.BIKE -> store.bikeName = v } }

    private val dataUuid: UUID get() = when (kind) { Kind.ROWER -> ROWER_DATA; Kind.TREADMILL -> TREADMILL_DATA; Kind.BIKE -> BIKE_DATA }
    private val nameHint: Regex get() = when (kind) { Kind.ROWER -> NAME_HINT; Kind.TREADMILL -> TREADMILL_HINT; Kind.BIKE -> BIKE_HINT }

    enum class State { IDLE, SCANNING, CONNECTING, CONNECTED }

    data class Device(val name: String, val address: String)

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter?
        get() = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    private val _state = MutableStateFlow(State.IDLE)
    val state: StateFlow<State> = _state

    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    val devices: StateFlow<List<Device>> = _devices

    private val _name = MutableStateFlow(savedName)
    val name: StateFlow<String?> = _name

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _data = MutableStateFlow<RowerData?>(null)
    val data: StateFlow<RowerData?> = _data

    private var gatt: BluetoothGatt? = null
    private var userDisconnected = false

    val hasSavedRower: Boolean get() = savedAddress != null

    /** Connected and a reading arrived in the last 5 seconds. */
    fun isLive(): Boolean =
        _state.value == State.CONNECTED && (_data.value?.let { SystemClock.elapsedRealtime() - it.at <= 5_000 } == true)

    // ---------- Scanning ----------

    fun startScan() {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null || adapter?.isEnabled != true) {
            _error.value = "Turn on Bluetooth first."
            return
        }
        _error.value = null
        _devices.value = emptyList()
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, scanCallback)
            _state.value = State.SCANNING
            handler.removeCallbacks(stopRunnable)
            handler.postDelayed(stopRunnable, 20_000)
        } catch (_: SecurityException) {
            _error.value = "Allow the Nearby devices permission to find the rower."
        }
    }

    private val stopRunnable = Runnable { stopScan() }

    fun stopScan() {
        handler.removeCallbacks(stopRunnable)
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        if (_state.value == State.SCANNING) _state.value = State.IDLE
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val record = result.scanRecord
            val name = record?.deviceName ?: runCatching { result.device.name }.getOrNull()
            val ftms = record?.serviceUuids?.contains(ParcelUuid(FTMS_SERVICE)) == true
            val looksLikeRower = name != null && nameHint.containsMatchIn(name)
            if (!ftms && !looksLikeRower) return
            val address = result.device.address
            if (_devices.value.none { it.address == address }) {
                _devices.value = _devices.value + Device(name ?: when (kind) { Kind.ROWER -> "Rowing machine"; Kind.TREADMILL -> "Treadmill"; Kind.BIKE -> "Exercise bike" }, address)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _error.value = "Bluetooth scan failed (code $errorCode). Try again."
            _state.value = State.IDLE
        }
    }

    // ---------- Connecting ----------

    fun connect(device: Device) {
        stopScan()
        savedAddress = device.address
        savedName = device.name
        _name.value = device.name
        open(device.address)
    }

    /** Connect to the saved rower, if there is one and we aren't connected already. */
    fun reconnect() {
        val address = savedAddress ?: return
        if (gatt != null || adapter?.isEnabled != true) return
        open(address)
    }

    private fun open(address: String) {
        userDisconnected = false
        _error.value = null
        closeGatt()
        try {
            val device = adapter?.getRemoteDevice(address) ?: return
            _state.value = State.CONNECTING
            gatt = device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
            // The monitor only accepts a connection while it's on Connect App; give up after a while.
            handler.removeCallbacks(connectTimeout)
            handler.postDelayed(connectTimeout, 20_000)
        } catch (_: SecurityException) {
            _state.value = State.IDLE
            _error.value = "Allow the Nearby devices permission to connect."
        } catch (_: IllegalArgumentException) {
            _state.value = State.IDLE
        }
    }

    private val connectTimeout = Runnable {
        if (_state.value == State.CONNECTING) {
            closeGatt()
            _state.value = State.IDLE
            _error.value = "Couldn't reach the rower. On its monitor choose Connect App, then tap Reconnect."
        }
    }

    fun disconnect() {
        userDisconnected = true
        handler.removeCallbacks(connectTimeout)
        handler.removeCallbacks(retry)
        try {
            gatt?.disconnect()
        } catch (_: Exception) {
        }
        closeGatt()
        _data.value = null
        if (_state.value != State.SCANNING) _state.value = State.IDLE
    }

    fun release() {
        stopScan()
        disconnect()
    }

    private fun closeGatt() {
        try {
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
    }

    private val retry = Runnable { reconnect() }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                handler.postDelayed({
                    try { g.discoverServices() } catch (_: SecurityException) {}
                }, 300)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                handler.post {
                    if (gatt !== g) {
                        runCatching { g.close() }
                        return@post
                    }
                    closeGatt()
                    _data.value = null
                    _state.value = State.IDLE
                    // Dropped mid-workout (monitor slept, out of range): try again in a few seconds.
                    if (!userDisconnected) handler.postDelayed(retry, 3_000)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val ch = g.getService(FTMS_SERVICE)?.getCharacteristic(dataUuid)
            if (ch == null) {
                handler.post {
                    _error.value = "That device doesn't send " + when (kind) { Kind.ROWER -> "rowing"; Kind.TREADMILL -> "treadmill"; Kind.BIKE -> "bike" } + " data."
                    disconnect()
                }
                return
            }
            try {
                g.setCharacteristicNotification(ch, true)
                val cccd = ch.getDescriptor(CCCD)
                if (cccd != null) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    } else {
                        @Suppress("DEPRECATION")
                        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        @Suppress("DEPRECATION")
                        g.writeDescriptor(cccd)
                    }
                }
                handler.post {
                    handler.removeCallbacks(connectTimeout)
                    _state.value = State.CONNECTED
                }
            } catch (_: SecurityException) {
                handler.post { _error.value = "Allow the Nearby devices permission to read the rower." }
            }
        }

        // Android 13+
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            if (ch.uuid == dataUuid) got(value)
        }

        // Android 12 and older
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val value = ch.value ?: return
            if (ch.uuid == dataUuid) got(value)
        }
    }

    private fun got(value: ByteArray) {
        val now = SystemClock.elapsedRealtime()
        val d = when (kind) {
            Kind.ROWER -> parse(value, now)
            Kind.TREADMILL -> parseTreadmill(value, now)
            Kind.BIKE -> parseBike(value, now, _data.value)
        } ?: return
        handler.post {
            _data.value = d
            if (_state.value != State.CONNECTED) _state.value = State.CONNECTED
        }
    }

    companion object {
        private val FTMS_SERVICE: UUID = UUID.fromString("00001826-0000-1000-8000-00805f9b34fb")
        private val BIKE_DATA: UUID = UUID.fromString("00002ad2-0000-1000-8000-00805f9b34fb")
        private val ROWER_DATA: UUID = UUID.fromString("00002ad1-0000-1000-8000-00805f9b34fb")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val TREADMILL_DATA: UUID = UUID.fromString("00002acd-0000-1000-8000-00805f9b34fb")
        private val BIKE_HINT = Regex("bike|bk|cycl|spin|yosuda|ftms|ic\\d", RegexOption.IGNORE_CASE)
        private val NAME_HINT = Regex("rogue|console|row|erg|pm5", RegexOption.IGNORE_CASE)
        private val TREADMILL_HINT = Regex("tread|run|walk|belt|ftms|horizon|sole|nordic|ifit|proform|bowflex|assault|woodway|life|matrix", RegexOption.IGNORE_CASE)

        /** Decode an FTMS Treadmill Data packet (Bluetooth SIG 0x2ACD); null if it's malformed. */
        /**
         * Decode an FTMS Indoor Bike Data packet (0x2AD2). The YOSUDA bike splits each reading over two packets
         * ("More Data"): one with average speed, cadence, distance and power, the next with speed, energy and
         * its timer. Fields a packet doesn't carry are taken from [last], so each reading is complete.
         * Cadence goes in strokeRate (rpm), as it's the bike's equivalent.
         */
        fun parseBike(d: ByteArray, at: Long, last: RowerData?): RowerData? {
            if (d.size < 2) return null
            var i = 2
            val flags = (d[0].toInt() and 0xff) or ((d[1].toInt() and 0xff) shl 8)
            fun u8() = (d[i].toInt() and 0xff).also { i += 1 }
            fun u16() = ((d[i].toInt() and 0xff) or ((d[i + 1].toInt() and 0xff) shl 8)).also { i += 2 }
            fun s16() = u16().let { if (it >= 0x8000) it - 0x10000 else it }
            fun u24() = ((d[i].toInt() and 0xff) or ((d[i + 1].toInt() and 0xff) shl 8) or
                ((d[i + 2].toInt() and 0xff) shl 16)).also { i += 3 }
            var speed = last?.speedKmh
            var cadence = last?.strokeRate
            var dist = last?.distanceM
            var watts = last?.watts
            try {
                if ((flags and 0x0001) == 0) speed = u16() / 100.0 // bit 0 inverted: 0 = speed present
                if ((flags and 0x0002) != 0) u16() // average speed
                if ((flags and 0x0004) != 0) cadence = u16() / 2.0
                if ((flags and 0x0008) != 0) u16() // average cadence
                if ((flags and 0x0010) != 0) dist = u24()
                if ((flags and 0x0020) != 0) s16() // resistance level (the YOSUDA doesn't send it)
                if ((flags and 0x0040) != 0) watts = s16()
            } catch (_: IndexOutOfBoundsException) {
                // keep what arrived
            }
            return RowerData(dist, cadence, null, null, watts, at, speedKmh = speed)
        }

        fun parseTreadmill(d: ByteArray, at: Long): RowerData? {
            if (d.size < 2) return null
            var i = 2
            val flags = (d[0].toInt() and 0xff) or ((d[1].toInt() and 0xff) shl 8)
            fun u8() = (d[i].toInt() and 0xff).also { i += 1 }
            fun u16() = ((d[i].toInt() and 0xff) or ((d[i + 1].toInt() and 0xff) shl 8)).also { i += 2 }
            fun s16() = u16().let { if (it >= 0x8000) it - 0x10000 else it }
            fun u24() = ((d[i].toInt() and 0xff) or ((d[i + 1].toInt() and 0xff) shl 8) or
                ((d[i + 2].toInt() and 0xff) shl 16)).also { i += 3 }
            var speed: Double? = null
            var dist: Int? = null
            var incline: Double? = null
            var watts: Int? = null
            return try {
                // Bit 0 is inverted: 0 means instantaneous speed is present.
                if ((flags and 0x0001) == 0) speed = u16() / 100.0
                if ((flags and 0x0002) != 0) u16() // average speed
                if ((flags and 0x0004) != 0) dist = u24()
                if ((flags and 0x0008) != 0) { incline = s16() / 10.0; s16() } // incline %, ramp angle
                if ((flags and 0x0010) != 0) { u16(); u16() } // elevation gain
                if ((flags and 0x0020) != 0) u8() // instantaneous pace
                if ((flags and 0x0040) != 0) u8() // average pace
                if ((flags and 0x0080) != 0) { u16(); u16(); u8() } // energy
                if ((flags and 0x0100) != 0) u8() // heart rate
                if ((flags and 0x0200) != 0) u8() // METs
                if ((flags and 0x0400) != 0) u16() // elapsed
                if ((flags and 0x0800) != 0) u16() // remaining
                if ((flags and 0x1000) != 0) { s16(); watts = s16() } // force on belt, power
                // Pace per 500 m isn't how runners think: leave it null; the VM works out per-mile pace.
                RowerData(dist, null, null, null, watts, at, speedKmh = speed, inclinePct = incline)
            } catch (_: IndexOutOfBoundsException) {
                // Sole F63: its packets say a heart rate follows the speed, then stop (00 01 lo hi).
                // Keep what arrived instead of throwing the speed away.
                if (speed == null && dist == null) null
                else RowerData(dist, null, null, null, watts, at, speedKmh = speed, inclinePct = incline)
            }
        }

        /** Decode an FTMS Rower Data packet (Bluetooth SIG 0x2AD1); null if it's malformed. */
        fun parse(d: ByteArray, at: Long): RowerData? {
            if (d.size < 2) return null
            var i = 2
            val flags = (d[0].toInt() and 0xff) or ((d[1].toInt() and 0xff) shl 8)
            fun u8() = (d[i].toInt() and 0xff).also { i += 1 }
            fun u16() = ((d[i].toInt() and 0xff) or ((d[i + 1].toInt() and 0xff) shl 8)).also { i += 2 }
            fun s16() = u16().let { if (it >= 0x8000) it - 0x10000 else it }
            fun u24() = ((d[i].toInt() and 0xff) or ((d[i + 1].toInt() and 0xff) shl 8) or
                ((d[i + 2].toInt() and 0xff) shl 16)).also { i += 3 }
            var spm: Double? = null
            var strokes: Int? = null
            var dist: Int? = null
            var pace: Int? = null
            var watts: Int? = null
            return try {
                // Bit 0 is inverted: 0 means stroke rate and stroke count are present.
                if ((flags and 0x0001) == 0) { spm = u8() / 2.0; strokes = u16() }
                if ((flags and 0x0002) != 0) u8() // average stroke rate
                if ((flags and 0x0004) != 0) dist = u24()
                if ((flags and 0x0008) != 0) pace = u16()
                if ((flags and 0x0010) != 0) u16() // average pace
                if ((flags and 0x0020) != 0) watts = s16()
                RowerData(dist, spm, strokes, pace?.takeIf { it in 1..1200 }, watts, at)
            } catch (_: IndexOutOfBoundsException) {
                null
            }
        }
    }
}
