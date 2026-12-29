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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/**
 * One-off "Rower test": finds the rower's monitor over Bluetooth, lists what it offers, and shows what
 * it sends while rowing, so we can learn how the Rogue Echo Rower's M2 monitor talks (Rogue doesn't
 * publish it). If it uses the standard Fitness Machine service (FTMS, 0x1826), its Rower Data (0x2AD1)
 * is decoded too. Read-only apart from switching notifications on, and the optional standard FTMS
 * "Request Control" command ([requestControl]), which doesn't move a treadmill belt; nothing is saved.
 */
@SuppressLint("MissingPermission") // Permissions are requested in MainActivity; calls are wrapped in try/catch.
class RowerProbe(context: Context) {

    data class Found(val name: String, val address: String, val rssi: Int, val ftms: Boolean, val services: List<String>)

    /** Latest value from one characteristic that sends updates. */
    data class Stream(val uuid: String, val count: Int, val hex: String)

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter?
        get() = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val _found = MutableStateFlow<List<Found>>(emptyList())
    val found: StateFlow<List<Found>> = _found

    private val _status = MutableStateFlow("Not connected")
    val status: StateFlow<String> = _status

    /** Services and characteristics the monitor offers, one line each. */
    private val _layout = MutableStateFlow<List<String>>(emptyList())
    val layout: StateFlow<List<String>> = _layout

    private val _streams = MutableStateFlow<Map<String, Stream>>(emptyMap())
    val streams: StateFlow<Map<String, Stream>> = _streams

    /** Decoded FTMS Rower Data (empty if the monitor doesn't use FTMS). */
    private val _rower = MutableStateFlow<Map<String, String>>(emptyMap())
    val rower: StateFlow<Map<String, String>> = _rower

    /** What the test did (commands sent, replies), for the report. */
    private val _actions = MutableStateFlow<List<String>>(emptyList())
    val actions: StateFlow<List<String>> = _actions

    /** Every change of value per characteristic ("12 s: 00 01 00 01"), so a report shows how it moved. */
    private val history = linkedMapOf<String, MutableList<String>>()
    private var connectedAt = 0L

    /** A treadmill is being tested: wording says walk, not row. */
    var treadmillMode = false

    private var gatt: BluetoothGatt? = null
    private var connectedName = ""
    /** GATT allows one operation at a time: reads and notification switches wait here. */
    private val queue = ArrayDeque<(BluetoothGatt) -> Boolean>()
    private val reads = mutableListOf<String>()

    // ---------- Scanning ----------

    fun startScan() {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null || adapter?.isEnabled != true) {
            _status.value = "Turn on Bluetooth first."
            return
        }
        _found.value = emptyList()
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, scanCallback)
            _scanning.value = true
            handler.removeCallbacks(stopRunnable)
            handler.postDelayed(stopRunnable, 20_000)
        } catch (_: SecurityException) {
            _status.value = "Allow the Nearby devices permission first."
        }
    }

    private val stopRunnable = Runnable { stopScan() }

    fun stopScan() {
        handler.removeCallbacks(stopRunnable)
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        _scanning.value = false
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val uuids = result.scanRecord?.serviceUuids?.map { short(it.uuid) } ?: emptyList()
            val name = try { result.device.name } catch (_: SecurityException) { null }
                ?: result.scanRecord?.deviceName
            // Unnamed devices without services are phones, earbuds and the like: skip them.
            if (name.isNullOrBlank() && uuids.isEmpty()) return
            val f = Found(
                name = name ?: "(no name)",
                address = result.device.address,
                rssi = result.rssi,
                ftms = uuids.contains("1826"),
                services = uuids,
            )
            val list = _found.value.filter { it.address != f.address } + f
            // Fitness machines first, then strongest signal (nearest).
            _found.value = list.sortedWith(compareByDescending<Found> { it.ftms }.thenByDescending { it.rssi })
        }
    }

    // ---------- Connecting ----------

    fun connect(f: Found) {
        stopScan()
        disconnect()
        connectedName = f.name
        _layout.value = emptyList()
        _streams.value = emptyMap()
        _rower.value = emptyMap()
        _actions.value = emptyList()
        history.clear()
        connectedAt = System.currentTimeMillis()
        reads.clear()
        _status.value = "Connecting to ${f.name}…"
        try {
            val device = adapter?.getRemoteDevice(f.address) ?: return
            gatt = device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (_: Exception) {
            _status.value = "Couldn't connect. Try again."
        }
    }

    fun disconnect() {
        stopSoleReplies()
        queue.clear()
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
        if (connectedName.isNotEmpty()) _status.value = "Disconnected"
    }

    private fun next() {
        val g = gatt ?: return
        while (queue.isNotEmpty()) {
            val op = queue.removeFirst()
            if (try { op(g) } catch (_: Exception) { false }) return // wait for its callback
        }
        _status.value = "Connected to $connectedName. " + if (treadmillMode) "Walk for a bit." else "Row a few strokes."
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        _status.value = "Connected. Reading what it offers…"
                        try { g.discoverServices() } catch (_: SecurityException) {}
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        _status.value = "Disconnected (code $status). Is the monitor on Connect App?"
                        try { g.close() } catch (_: Exception) {}
                        if (gatt === g) gatt = null
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                val lines = mutableListOf<String>()
                g.services.forEach { s ->
                    lines += "Service ${short(s.uuid)}${SERVICE_NAMES[short(s.uuid)]?.let { " ($it)" } ?: ""}"
                    s.characteristics.forEach { c ->
                        val id = short(c.uuid)
                        lines += "  ${id}${CHAR_NAMES[id]?.let { " ($it)" } ?: ""} [${props(c.properties)}]"
                        if ((c.properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0 && id in READ_THESE) {
                            queue += { gg -> @Suppress("DEPRECATION") gg.readCharacteristic(c) }
                        }
                        val notify = (c.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                            BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
                        if (notify) queue += { gg -> enable(gg, c) }
                    }
                }
                _layout.value = lines
                next()
            }
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            handler.post { gotRead(c, value); next() }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            val value = c.value ?: ByteArray(0)
            handler.post { gotRead(c, value); next() }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            handler.post { next() }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            handler.post {
                // The Sole replies go out every second: only note their first few confirmations, and failures.
                val sole = c.uuid == SOLE_WRITE
                if (sole) soleAcks++
                if (!sole || soleAcks <= 4 || status != BluetoothGatt.GATT_SUCCESS) {
                    log("Write to ${short(c.uuid)}: " + if (status == BluetoothGatt.GATT_SUCCESS) "accepted" else "refused (code $status)")
                }
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            handler.post { gotUpdate(c, value) }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val value = c.value ?: return
            handler.post { gotUpdate(c, value) }
        }
    }

    /** Switch on notifications (or indications) for [c]. True if a descriptor write is now pending. */
    private fun enable(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        g.setCharacteristicNotification(c, true)
        val cccd = c.getDescriptor(CCCD) ?: return false
        val v = if ((c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0)
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(cccd, v) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = v
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }
    }

    private fun log(line: String) {
        _actions.value = _actions.value + "${(System.currentTimeMillis() - connectedAt) / 1000} s: $line"
    }

    /**
     * Standard FTMS "Request Control" (op code 0x00 to the Control Point 0x2AD9). Some treadmills only fill in
     * Treadmill Data once an app has control. It asks for control only: no start, speed or incline command.
     * The reply comes back as an indication on 2AD9 (80 00 01 = success) and shows under Updates received.
     */
    fun requestControl() {
        val g = gatt ?: return log("Not connected.")
        val cp = g.getService(FTMS_SERVICE)?.getCharacteristic(CONTROL_POINT) ?: return log("No FTMS Control Point.")
        val bytes = byteArrayOf(0x00)
        val ok = try {
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(cp, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cp.value = bytes
                cp.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION")
                g.writeCharacteristic(cp)
            }
        } catch (_: Exception) { false }
        log(if (ok) "Sent Request Control (00) to 2ad9." else "Couldn't send Request Control (busy? try again in a second).")
    }

    // ---------- Sole private channel (treadmills; read-only experiment) ----------
    //
    // How Sole treadmills talk on their Microchip "transparent UART" service, as the open-source QZ app
    // (qdomyos-zwift, solef80treadmill) reads them: frames "5b len … 5d" written to 49535343-8841 and
    // received on 49535343-1e4d. An 18-byte frame carries heart rate (byte 9), speed in mph ×10 (byte 10)
    // and incline (byte 11). The app keeps acknowledging with "OK" frames about once a second.
    // Only these are sent here: the two "OK" replies and the "f0" hello. Never QZ's other F63 start-up
    // frames (f1 xx are speed/incline button presses; 03/04/07/08/24 set up workouts).

    private val soleReplies = object : Runnable {
        override fun run() {
            writeSole(SOLE_OK_10, "OK 10")
            handler.postDelayed({ writeSole(SOLE_OK_06, "OK 06") }, 300)
            handler.postDelayed(this, 1000)
        }
    }
    private val _soleOn = MutableStateFlow(false)
    val soleOn: StateFlow<Boolean> = _soleOn

    /** Step A: start or stop sending the two "OK" acknowledgements once a second. */
    fun toggleSoleReplies() {
        if (_soleOn.value) stopSoleReplies()
        else {
            if (gatt == null) return log("Not connected.")
            log("Started sending OK replies (5b 04 00 10 4f 4b 5d, 5b 04 00 06 4f 4b 5d) every second.")
            _soleOn.value = true
            handler.post(soleReplies)
        }
    }

    private fun stopSoleReplies() {
        handler.removeCallbacks(soleReplies)
        if (_soleOn.value) log("Stopped OK replies.")
        _soleOn.value = false
    }

    /** Step B: the first frame QZ sends to a Sole treadmill ("5b 01 f0 5d"), once. */
    fun soleHello() = writeSole(SOLE_HELLO, "hello (f0)", logIt = true)

    private var soleWrites = 0
    private var soleAcks = 0

    private fun writeSole(bytes: ByteArray, what: String, logIt: Boolean = false) {
        val g = gatt ?: return
        val c = g.getService(SOLE_SERVICE)?.getCharacteristic(SOLE_WRITE) ?: return log("No Sole write channel.")
        val type = if ((c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val ok = try {
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, bytes, type) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                c.value = bytes
                c.writeType = type
                @Suppress("DEPRECATION")
                g.writeCharacteristic(c)
            }
        } catch (_: Exception) { false }
        soleWrites++
        // The once-a-second replies would flood the log: note the first few and any failures only.
        if (logIt || !ok || soleWrites <= 4) log("Sent $what (${hex(bytes)}): " + if (ok) "ok" else "failed")
    }

    /** Decode a Sole 18-byte data frame as QZ does; empty if it isn't one. */
    private fun parseSole(v: ByteArray): Map<String, String> {
        if (v.size != 18) return emptyMap()
        val hr = v[9].toInt() and 0xff
        val speed = (v[10].toInt() and 0xff) / 10.0
        val incline = v[11].toInt() and 0xff
        return linkedMapOf(
            "Speed (Sole)" to "%.1f mph".format(speed),
            "Incline (Sole)" to "$incline",
            "Heart rate (Sole)" to "$hr",
        )
    }

    private fun gotRead(c: BluetoothGattCharacteristic, value: ByteArray) {
        val text = value.toString(Charsets.UTF_8).filter { it.code in 32..126 }
        reads += "${CHAR_NAMES[short(c.uuid)] ?: short(c.uuid)}: $text"
        _layout.value = _layout.value.filterNot { it.startsWith("Info ") } + reads.map { "Info $it" }
    }

    private fun gotUpdate(c: BluetoothGattCharacteristic, value: ByteArray) {
        val id = short(c.uuid)
        val old = _streams.value[id]
        val h = hex(value)
        if (old?.hex != h) {
            val list = history.getOrPut(id) { mutableListOf() }
            if (list.size < 150) list += "${(System.currentTimeMillis() - connectedAt) / 1000} s: $h"
        }
        _streams.value = _streams.value + (id to Stream(id, (old?.count ?: 0) + 1, h))
        if (id == "2ad1") _rower.value = parseRowerData(value)
        if (id == SOLE_NOTIFY_ID) parseSole(value).takeIf { it.isNotEmpty() }?.let { _rower.value = it }
        if (id == "2acd") _rower.value = RowerManager.parseTreadmill(value, 0)?.let { t ->
            listOfNotNull(
                t.speedKmh?.let { "Speed" to "%.1f mph".format(it / 1.609344) },
                t.distanceM?.let { "Distance" to "$it m (%.2f mi)".format(it / 1609.344) },
                t.inclinePct?.let { "Incline" to "$it %" },
                t.watts?.let { "Power" to "$it W" },
            ).toMap()
        } ?: emptyMap()
    }

    /** Text to paste into a chat with Claude. */
    fun report(): String = buildString {
        appendLine((if (treadmillMode) "Treadmill test · " else "Rower test · ") + connectedName)
        appendLine(_status.value)
        _layout.value.forEach { appendLine(it) }
        appendLine("Updates received:")
        _streams.value.values.forEach { appendLine("  ${it.uuid}${CHAR_NAMES[it.uuid]?.let { n -> " ($n)" } ?: ""} ×${it.count}: ${it.hex}") }
        if (history.isNotEmpty()) {
            appendLine("Value changes (seconds after connecting):")
            history.forEach { (id, list) ->
                appendLine("  $id:")
                list.forEach { appendLine("    $it") }
            }
        }
        if (_actions.value.isNotEmpty()) {
            appendLine("Actions:")
            _actions.value.forEach { appendLine("  $it") }
        }
        if (_rower.value.isNotEmpty()) {
            appendLine(if (treadmillMode) "Treadmill Data decoded:" else "Rower Data decoded:")
            _rower.value.forEach { (k, v) -> appendLine("  $k: $v") }
        }
    }

    companion object {
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val FTMS_SERVICE: UUID = UUID.fromString("00001826-0000-1000-8000-00805f9b34fb")
        private val CONTROL_POINT: UUID = UUID.fromString("00002ad9-0000-1000-8000-00805f9b34fb")
        private val SOLE_SERVICE: UUID = UUID.fromString("49535343-fe7d-4ae5-8fa9-9fafd205e455")
        private val SOLE_WRITE: UUID = UUID.fromString("49535343-8841-43f4-a8d4-ecbe34729bb3")
        private const val SOLE_NOTIFY_ID = "49535343-1e4d-4bd9-ba61-23c647249616"
        private val SOLE_OK_10 = byteArrayOf(0x5b, 0x04, 0x00, 0x10, 0x4f, 0x4b, 0x5d)
        private val SOLE_OK_06 = byteArrayOf(0x5b, 0x04, 0x00, 0x06, 0x4f, 0x4b, 0x5d)
        private val SOLE_HELLO = byteArrayOf(0x5b, 0x01, 0xf0.toByte(), 0x5d)
        private val READ_THESE = setOf("2a29", "2a24", "2a26", "2a28", "2acc")

        private val SERVICE_NAMES = mapOf(
            "1800" to "Generic Access", "1801" to "Generic Attribute", "180a" to "Device Information",
            "180d" to "Heart Rate", "180f" to "Battery", "1826" to "Fitness Machine (FTMS)",
        )
        private val CHAR_NAMES = mapOf(
            "2a29" to "Manufacturer", "2a24" to "Model", "2a26" to "Firmware", "2a28" to "Software",
            "2acc" to "FTMS features", "2ad1" to "Rower Data", "2acd" to "Treadmill Data", "2ad3" to "Training Status",
            "2ad9" to "FTMS Control Point", "2ada" to "Machine Status", "2a37" to "Heart Rate",
            "2a19" to "Battery level",
        )

        /** "1826" for standard 16-bit Bluetooth ids, the full id otherwise. */
        fun short(u: UUID): String {
            val s = u.toString().lowercase()
            return if (s.endsWith("-0000-1000-8000-00805f9b34fb") && s.startsWith("0000")) s.substring(4, 8) else s
        }

        private fun hex(b: ByteArray) = b.joinToString(" ") { "%02x".format(it) }

        private fun props(p: Int) = listOfNotNull(
            if ((p and BluetoothGattCharacteristic.PROPERTY_READ) != 0) "read" else null,
            if ((p and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) "write" else null,
            if ((p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) "write-nr" else null,
            if ((p and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) "notify" else null,
            if ((p and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) "indicate" else null,
        ).joinToString(",")

        /** Decode an FTMS Rower Data packet (Bluetooth SIG 0x2AD1). */
        fun parseRowerData(d: ByteArray): Map<String, String> {
            if (d.size < 2) return emptyMap()
            var i = 2
            val flags = (d[0].toInt() and 0xff) or ((d[1].toInt() and 0xff) shl 8)
            fun u8() = (d[i].toInt() and 0xff).also { i += 1 }
            fun u16() = ((d[i].toInt() and 0xff) or ((d[i + 1].toInt() and 0xff) shl 8)).also { i += 2 }
            fun s16() = u16().let { if (it >= 0x8000) it - 0x10000 else it }
            fun u24() = ((d[i].toInt() and 0xff) or ((d[i + 1].toInt() and 0xff) shl 8) or ((d[i + 2].toInt() and 0xff) shl 16)).also { i += 3 }
            fun pace(s: Int) = "%d:%02d /500 m".format(s / 60, s % 60)
            val out = linkedMapOf<String, String>()
            return try {
                if ((flags and 0x0001) == 0) { out["Stroke rate"] = "${u8() / 2.0} spm"; out["Strokes"] = "${u16()}" }
                if ((flags and 0x0002) != 0) out["Avg stroke rate"] = "${u8() / 2.0} spm"
                if ((flags and 0x0004) != 0) out["Distance"] = "${u24()} m"
                if ((flags and 0x0008) != 0) out["Pace"] = pace(u16())
                if ((flags and 0x0010) != 0) out["Avg pace"] = pace(u16())
                if ((flags and 0x0020) != 0) out["Power"] = "${s16()} W"
                if ((flags and 0x0040) != 0) out["Avg power"] = "${s16()} W"
                if ((flags and 0x0080) != 0) out["Resistance"] = "${s16()}"
                if ((flags and 0x0100) != 0) { out["Calories"] = "${u16()}"; u16(); u8() }
                if ((flags and 0x0200) != 0) out["Heart rate"] = "${u8()} bpm"
                if ((flags and 0x0400) != 0) out["METs"] = "${u8() / 10.0}"
                if ((flags and 0x0800) != 0) out["Elapsed"] = "${u16()} s"
                if ((flags and 0x1000) != 0) out["Remaining"] = "${u16()} s"
                out
            } catch (_: IndexOutOfBoundsException) {
                out.also { it["note"] = "packet shorter than its flags say" }
            }
        }
    }
}
