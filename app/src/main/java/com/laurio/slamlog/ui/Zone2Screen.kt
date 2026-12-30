package com.laurio.slamlog.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.horizontalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.laurio.slamlog.ble.HeartRateManager.State
import com.laurio.slamlog.ble.RowerManager
import androidx.compose.runtime.LaunchedEffect
import kotlin.math.roundToInt
import com.laurio.slamlog.data.Session
import com.laurio.slamlog.data.UserSettings
import com.laurio.slamlog.workout.WorkoutViewModel
import com.laurio.slamlog.workout.mmss
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val z2Day = SimpleDateFormat("EEE, MMM d", Locale.US)

/** Zone 2: one steady session; the app alerts when heart rate goes below or above the zone. */
@Composable
fun Zone2Screen(
    vm: WorkoutViewModel,
    onStart: () -> Unit,
    onOpen: (Session) -> Unit,
    onHistory: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val s by vm.settings.collectAsState()
    val sessions by vm.sessions.collectAsState()
    val state by vm.hr.state.collectAsState()
    val bpm by vm.hr.heartRate.collectAsState()
    val list = sessions.filter { it.isZone2 }
    fun set(change: (UserSettings) -> UserSettings) = vm.updateSettings(change(s))
    val auto = s.zone2LowBpm == 0 || s.zone2HighBpm == 0

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ENDURANCE", fontSize = 28.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        val current = bpm
        Text(
            if (state == State.CONNECTED && current != null) "Heart rate $current bpm"
            else "Heart rate isn't connected. Go Back to connect your strap.",
            color = if (state == State.CONNECTED) Mint else MaterialTheme.colorScheme.error,
        )

        SectionCard {
            Label("Machine")
            // Wraps onto a second line so every choice is visible (no hidden sideways scrolling).
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Choice("None", s.zone2Machine == "none") { set { it.copy(zone2Machine = "none") } }
                Choice("Rower", s.zone2Machine == "row") { set { it.copy(zone2Machine = "row") } }
                Choice("Treadmill", s.zone2Machine == "run") { set { it.copy(zone2Machine = "run") } }
                Choice("Bike", s.zone2Machine == "bike") { set { it.copy(zone2Machine = "bike") } }
                Choice("Outdoor (GPS)", s.zone2Machine == "outdoor") { set { it.copy(zone2Machine = "outdoor") } }
            }
            when (s.zone2Machine) {
                "row" -> MachineLink(vm.rowMachine, "rower", "On the monitor choose Connect App first.")
                "run" -> MachineLink(vm.treadmill, "treadmill", "Close the Sole app first. Log incline changes with Incline − / + during the workout.")
                "bike" -> MachineLink(vm.bike, "bike", "Wake the bike's display and close any other bike app first.")
                "outdoor" -> GpsLink(vm)
                else -> Text("Heart rate only: shiko, a walk outside, anything steady.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionCard {
            Label("Target")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Zone 2", !s.zone2Free) { set { it.copy(zone2Free = false) } }
                Choice("Free", s.zone2Free) { set { it.copy(zone2Free = true) } }
            }
            Text(
                if (s.zone2Free) "A plain clock, no zone alerts. Go at whatever pace you like; afterwards you see your time in each heart rate zone."
                else "Stay in zone 2: the clock only runs in the zone, with alerts when you drift out.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!s.zone2Free) SectionCard {
            Label("Your zone 2")
            SwitchRow(
                "Use 60–70% of max heart rate",
                "With your max heart rate of ${s.maxHr} (set in About you) that's " +
                    "${Math.ceil(s.maxHr * 0.6).toInt()}–${(s.maxHr * 0.7).toInt()} bpm. Turn off to enter your own limits.",
                auto,
            ) { on ->
                // Turning it off starts your own limits from the current ones.
                set { if (on) it.copy(zone2LowBpm = 0, zone2HighBpm = 0) else it.copy(zone2LowBpm = it.zone2Low, zone2HighBpm = it.zone2High) }
            }
            if (!auto) {
                Stepper("Low limit", "${s.zone2LowBpm} bpm",
                    onMinus = { set { it.copy(zone2LowBpm = (it.zone2LowBpm - 1).coerceAtLeast(60)) } },
                    onPlus = { set { it.copy(zone2LowBpm = (it.zone2LowBpm + 1).coerceAtMost(it.zone2HighBpm - 5)) } })
                Stepper("High limit", "${s.zone2HighBpm} bpm",
                    onMinus = { set { it.copy(zone2HighBpm = (it.zone2HighBpm - 1).coerceAtLeast(it.zone2LowBpm + 5)) } },
                    onPlus = { set { it.copy(zone2HighBpm = (it.zone2HighBpm + 1).coerceAtMost(200)) } })
            }
        }

        if (!s.zone2Free) SectionCard {
            Label("Elevated heart rate today?")
            SwitchRow(
                "Raise my zone today",
                "For days when stress or poor sleep push your heart rate up, so you can't stay in the zone " +
                    "without slowing to a crawl. Today only: it switches itself off tomorrow.",
                s.zone2ElevatedToday,
            ) { on ->
                set { it.copy(zone2ElevatedDay = if (on) java.time.LocalDate.now().toEpochDay() else 0L) }
            }
            if (s.zone2ElevatedToday) {
                Stepper("Raise by", "+${s.zone2ElevatedBpm} bpm",
                    onMinus = { set { it.copy(zone2ElevatedBpm = (it.zone2ElevatedBpm - 1).coerceAtLeast(3)) } },
                    onPlus = { set { it.copy(zone2ElevatedBpm = (it.zone2ElevatedBpm + 1).coerceAtMost(25)) } })
                Text("Today's zone: ${s.zone2LowNow}–${s.zone2HighNow} bpm (normally ${s.zone2Low}–${s.zone2High}).",
                    color = Amber, fontWeight = FontWeight.SemiBold)
            }
        }

        SectionCard {
            Label("Session")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Length", Modifier.weight(1f))
                Choice("Time goal", !s.zone2Open) { set { it.copy(zone2Open = false) } }
                Choice("Open-ended", s.zone2Open) { set { it.copy(zone2Open = true) } }
            }
            if (!s.zone2Open) Stepper(if (s.zone2Free) "Time" else "Time in zone 2", mmss(s.zone2Sec),
                onMinus = { set { it.copy(zone2Sec = (it.zone2Sec - 5 * 60).coerceAtLeast(5 * 60)) } },
                onPlus = { set { it.copy(zone2Sec = (it.zone2Sec + 5 * 60).coerceAtMost(180 * 60)) } })
            if (s.zone2Open) Text(
                "No goal: the clock runs until you tap FINISH AND SAVE.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (s.zone2Free) Text(
                "The clock counts up from GO" + (if (s.zone2Open) "." else " and the session ends at the time you set.") +
                    " With a machine connected, distance and pace are recorded too.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            ) else Text(
                "The clock counts up only while your heart rate is in the zone, and the session ends when it reaches " +
                    "the zone 2 time. Time below or above the zone doesn't count. Once you've reached the zone, if your heart rate stays below ${s.zone2LowNow} or above ${s.zone2HighNow} for " +
                    "10 seconds, you hear two rising notes and \"Too low, speed up\", or two falling notes and \"Too high, " +
                    "slow down\", repeated every 30 seconds until you're back in the zone. With a machine connected, " +
                    "distance and pace are recorded too, from when you first reach the zone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            val length = if (s.zone2Open) "open-ended" else mmss(s.zone2Sec)
            Text(if (s.zone2Free) "START  ·  $length" else "START  ·  $length at ${s.zone2LowNow}–${s.zone2HighNow}",
                fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        if (list.isNotEmpty()) {
            SectionCard {
                Label("Recent endurance")
                list.take(6).forEach { z ->
                    Column(Modifier.fillMaxWidth().clickable { onOpen(z) }.padding(vertical = 4.dp)) {
                        Text("${z2Day.format(Date(z.startMillis))} · ${z.shape}", fontWeight = FontWeight.SemiBold)
                        val pct = (if (z.zone2Free) "free" + (if (z.avgHr > 0) " · ${z.zone2Pct ?: 0}% in zone 2" else "")
                            else z.zone2Pct?.let { "$it% in zone" } ?: "no heart rate") +
                            (z.zone2Meters?.let { " · " + com.laurio.slamlog.data.Units.distance(z.zone2On!!, it) } ?: "") +
                            (z.zone2Pace?.let { " · " + com.laurio.slamlog.data.Units.paceText(z.zone2On!!, it) } ?: "") +
                            (if (z.climbM > 0) " · ↑" + com.laurio.slamlog.data.Units.feet(z.climbM) else "")
                        val hr = if (z.avgHr > 0) " · avg ${z.avgHr} bpm" else ""
                        Text("$pct$hr", style = MaterialTheme.typography.bodySmall, color = Mint)
                    }
                }
            }
        }
        OutlinedButton(onClick = onHistory, modifier = Modifier.fillMaxWidth()) {
            Text(if (list.isEmpty()) "History" else "History (${list.size})")
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** Outdoors: location permission, GPS status, and whether the phone has a barometer. */
@Composable
private fun GpsLink(vm: WorkoutViewModel) {
    val t = vm.outdoor
    var allowed by remember { mutableStateOf(t.hasPermission()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = t.hasPermission()
        if (allowed) t.start()
    }
    // GPS runs while this screen is open (to get a fix before you start) and during the session; off otherwise.
    DisposableEffect(allowed) {
        if (allowed) t.start()
        onDispose { vm.stopOutdoorIfIdle() }
    }
    val st by t.state.collectAsState()
    val acc by t.accuracy.collectAsState()
    val elev by t.elevation.collectAsState()
    if (!allowed) {
        Text("The app needs your location to measure distance, speed and elevation.", color = MaterialTheme.colorScheme.error)
        Button(onClick = {
            ask.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
        }) { Text("Allow location") }
        Text("Choose \"While using the app\" and Precise. The workout keeps recording with the screen off.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Text(
        when (st) {
            com.laurio.slamlog.gps.OutdoorTracker.State.FIX -> "GPS ready · ±${acc?.roundToInt() ?: 0} m" +
                (elev?.let { " · elevation about " + com.laurio.slamlog.data.Units.feet(it) } ?: "")
            com.laurio.slamlog.gps.OutdoorTracker.State.SEARCHING -> "Finding GPS… (outside, with a view of the sky)" +
                (acc?.let { " · ±${it.roundToInt()} m" } ?: "")
            com.laurio.slamlog.gps.OutdoorTracker.State.OFF -> "GPS off. Turn on Location in the phone's quick settings."
        },
        color = if (st == com.laurio.slamlog.gps.OutdoorTracker.State.FIX) Mint else MaterialTheme.colorScheme.onSurface,
    )
    Text(
        (if (t.hasBarometer) "Climb and descent from the phone's barometer. " else "No barometer on this phone: climb comes from GPS, which is rougher. ") +
            "Records distance, speed, pace, moving time and an elevation chart. GPS uses about 5–10% battery an hour.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Connect a machine (rower, treadmill or bike) right here. [tail] follows the hint; by default it says
 * the workout still runs on heart rate without the machine.
 */
@Composable
internal fun MachineLink(m: RowerManager, what: String, hint: String,
                         tail: String = " Without it connected, the workout still runs on heart rate.") {
    val st by m.state.collectAsState()
    val name by m.name.collectAsState()
    val data by m.data.collectAsState()
    val devices by m.devices.collectAsState()
    val err by m.error.collectAsState()
    LaunchedEffect(Unit) { m.reconnect() }
    Text(
        when (st) {
            RowerManager.State.CONNECTED -> "Connected · ${name ?: what}" +
                (data?.speedKmh?.let { " · %.1f mph".format(it / 1.609344) } ?: "") +
                (data?.strokeRate?.takeIf { what == "bike" }?.let { " · ${it.roundToInt()} rpm" } ?: "")
            RowerManager.State.CONNECTING -> "Connecting to ${name ?: "the $what"}…"
            RowerManager.State.SCANNING -> "Searching for the $what…"
            RowerManager.State.IDLE -> if (m.hasSavedRower) "Not connected" else "No $what paired yet"
        },
        color = if (st == RowerManager.State.CONNECTED) Mint else MaterialTheme.colorScheme.onSurface,
    )
    err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (st) {
            RowerManager.State.CONNECTED, RowerManager.State.CONNECTING ->
                OutlinedButton(onClick = { m.disconnect() }) { Text("Disconnect") }
            RowerManager.State.SCANNING -> OutlinedButton(onClick = { m.stopScan() }) { Text("Stop searching") }
            RowerManager.State.IDLE -> {
                Button(onClick = { m.startScan() }) { Text("Find $what") }
                if (m.hasSavedRower) OutlinedButton(onClick = { m.reconnect() }) { Text("Reconnect") }
            }
        }
    }
    if (st == RowerManager.State.SCANNING || (st == RowerManager.State.IDLE && devices.isNotEmpty())) {
        devices.forEach { d ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, Modifier.weight(1f))
                TextButton(onClick = { m.connect(d) }) { Text("Connect") }
            }
        }
    }
    Text(hint + tail,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
