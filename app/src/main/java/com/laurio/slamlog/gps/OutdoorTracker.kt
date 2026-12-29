package com.laurio.slamlog.gps

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.laurio.slamlog.ble.RowerData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.max

/**
 * Outdoors (hike, walk, run): distance and speed from the phone's GPS, elevation from the barometer
 * when the phone has one (most Samsung phones do), else from GPS altitude.
 *
 * Readings come out as [RowerData] (total meters + speed) so the workout engine counts them like a
 * machine's. Climb and descent are counted here with a dead band so sensor noise doesn't add up:
 * 2 m for the barometer, 6 m for GPS altitude.
 */
class OutdoorTracker(private val context: Context) {
    enum class State { OFF, SEARCHING, FIX }

    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val pressure: Sensor? = sm.getDefaultSensor(Sensor.TYPE_PRESSURE)

    /** The phone has a barometer, so elevation changes come from air pressure. */
    val hasBarometer: Boolean get() = pressure != null

    private val _state = MutableStateFlow(State.OFF)
    val state: StateFlow<State> = _state
    private val _data = MutableStateFlow<RowerData?>(null)
    val data: StateFlow<RowerData?> = _data
    /** GPS accuracy of the last fix, meters. */
    private val _accuracy = MutableStateFlow<Float?>(null)
    val accuracy: StateFlow<Float?> = _accuracy
    /** Elevation now, meters (GPS-anchored when there's been a good fix; else relative to the start). */
    private val _elevation = MutableStateFlow<Double?>(null)
    val elevation: StateFlow<Double?> = _elevation
    /** Meters climbed and descended since the last [resetCounts]. */
    private val _climb = MutableStateFlow(0.0)
    val climb: StateFlow<Double> = _climb
    private val _descent = MutableStateFlow(0.0)
    val descent: StateFlow<Double> = _descent

    private var running = false
    private var totalM = 0.0
    private var last: Location? = null
    private var speed = 0.0

    // Barometer altitude (smoothed) and the offset that ties it to the GPS altitude.
    private var baroAlt: Double? = null
    private var baroOffset: Double? = null
    // Climb / descent dead band: the last elevation a change was counted from.
    private var anchor: Double? = null

    fun hasPermission() = ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

    /** Start GPS (and the barometer). Safe to call again; does nothing without location permission. */
    @SuppressLint("MissingPermission")
    fun start() {
        if (running || !hasPermission()) return
        running = true
        _state.value = State.SEARCHING
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gpsListener, Looper.getMainLooper())
        } catch (e: Exception) {
            running = false
            _state.value = State.OFF
            return
        }
        pressure?.let { sm.registerListener(baroListener, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { lm.removeUpdates(gpsListener) }
        runCatching { sm.unregisterListener(baroListener) }
        _state.value = State.OFF
        _data.value = null
        last = null
        speed = 0.0
    }

    /** Zero the distance, climb and descent (when a workout starts counting). */
    fun resetCounts() {
        totalM = 0.0
        _climb.value = 0.0
        _descent.value = 0.0
        anchor = _elevation.value
    }

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) = onFix(loc)
        override fun onProviderDisabled(provider: String) { _state.value = State.SEARCHING }
        override fun onProviderEnabled(provider: String) {}
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    }

    private fun onFix(loc: Location) {
        val acc = if (loc.hasAccuracy()) loc.accuracy else 99f
        _accuracy.value = acc
        if (acc > 25f) {
            // Too rough to count (under trees, in a canyon, just started).
            _state.value = State.SEARCHING
            return
        }
        _state.value = State.FIX
        val prev = last
        if (prev == null) {
            last = loc
        } else {
            val seg = prev.distanceTo(loc).toDouble()
            val dt = (loc.elapsedRealtimeNanos - prev.elapsedRealtimeNanos) / 1e9
            val moving = (loc.hasSpeed() && loc.speed > 0.4f) || seg > max(5.0, acc.toDouble())
            if (dt > 0 && moving && seg / dt < 12.0) {
                // Moving (and not a jump faster than 27 mph): count the step.
                totalM += seg
                last = loc
            } else if (!moving) {
                // Standing still: don't let jitter add up, but don't move the anchor either.
            } else last = loc
            val now = if (loc.hasSpeed()) loc.speed.toDouble() else if (dt > 0) seg / dt else 0.0
            speed = if (!moving) speed * 0.5 else speed * 0.6 + now * 0.4
        }
        // Tie elevation to GPS altitude once (sea level where the phone gives it, Android 14+).
        val gpsAlt = gpsAltitude(loc)
        if (gpsAlt != null) {
            val b = baroAlt
            if (b != null && baroOffset == null) baroOffset = gpsAlt - b
            if (pressure == null) updateElevation(gpsAlt)
        }
        val kmh = if (speed < 0.3) 0.0 else speed * 3.6
        _data.value = RowerData(totalM.toInt(), null, null, null, null, SystemClock.elapsedRealtime(), speedKmh = kmh)
    }

    private fun gpsAltitude(loc: Location): Double? {
        if (!loc.hasAltitude()) return null
        if (Build.VERSION.SDK_INT >= 34 && loc.hasMslAltitude()) return loc.mslAltitudeMeters
        return loc.altitude
    }

    private val baroListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val alt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, e.values[0]).toDouble()
            val b = baroAlt?.let { it * 0.9 + alt * 0.1 } ?: alt
            baroAlt = b
            updateElevation(b + (baroOffset ?: 0.0))
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun updateElevation(e: Double) {
        val prev = _elevation.value
        // The offset arriving shifts the whole scale: move the anchor with it, don't count it as a climb.
        if (prev != null && anchor != null && abs(e - prev) > 20) anchor = anchor!! + (e - prev)
        _elevation.value = e
        val a = anchor ?: run { anchor = e; return }
        val band = if (pressure != null) 2.0 else 6.0
        when {
            e - a >= band -> { _climb.value += e - a; anchor = e }
            a - e >= band -> { _descent.value += a - e; anchor = e }
        }
    }
}
