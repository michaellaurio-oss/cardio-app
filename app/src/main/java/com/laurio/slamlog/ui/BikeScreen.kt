package com.laurio.slamlog.ui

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
import com.laurio.slamlog.data.Activity
import com.laurio.slamlog.data.MachineBaseline
import com.laurio.slamlog.data.Session
import com.laurio.slamlog.data.Units
import com.laurio.slamlog.workout.WorkoutViewModel
import com.laurio.slamlog.workout.mmss
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val bikeDay = SimpleDateFormat("EEE, MMM d", Locale.US)

/** A quarter mile, the step for bike interval distances. */
private const val QUARTER_MILE_M = Units.METERS_PER_MILE / 4

/** Bike intervals (YOSUDA over Bluetooth): ride by time or distance, rest until heart rate recovers. */
@Composable
fun BikeScreen(
    vm: WorkoutViewModel,
    onStart: () -> Unit,
    onOpen: (Session) -> Unit,
    onHistory: () -> Unit,
    onTrends: () -> Unit,
    onBaseline: () -> Unit,
    onPick: (Activity) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val s by vm.settings.collectAsState()
    val sessions by vm.sessions.collectAsState()
    val state by vm.hr.state.collectAsState()
    val bpm by vm.hr.heartRate.collectAsState()
    val rides = sessions.filter { it.isBike }
    val bState by vm.bike.state.collectAsState()
    val bikeOn = bState == RowerManager.State.CONNECTED
    val b = s.bikeSetup
    fun set(change: (MachineBaseline) -> MachineBaseline) = vm.updateSettings(s.copy(bikeSetup = change(s.bikeSetup)))
    fun quarters(m: Int) = (m / QUARTER_MILE_M).roundToInt()
    val each = if (b.byTime) mmss(b.intervalSec) else Units.distance(Activity.BIKE, b.distanceM)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IntervalsHeader(Activity.BIKE, onPick, onBack)
        val current = bpm
        Text(
            if (state == State.CONNECTED && current != null) "Heart rate $current bpm"
            else "Heart rate isn't connected. Go Back to connect your strap.",
            color = if (state == State.CONNECTED) Mint else MaterialTheme.colorScheme.error,
        )

        SectionCard {
            Label("Bike")
            MachineLink(
                vm.bike, "bike", "Pedal a few turns to wake the bike's display, and close any other bike app first.",
                tail = if (bikeOn) " Records your speed, cadence, watts and distance."
                else " Without it, intervals by time still end on the clock; by distance, tap INTERVAL DONE.",
            )
        }

        SectionCard {
            Label("Bike workout")
            Stepper("Intervals", "${b.intervals}",
                onMinus = { set { it.copy(intervals = (it.intervals - 1).coerceAtLeast(1)) } },
                onPlus = { set { it.copy(intervals = (it.intervals + 1).coerceAtMost(30)) } })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Intervals by", Modifier.weight(1f))
                Choice("Distance", !b.byTime) { set { it.copy(byTime = false) } }
                Choice("Time", b.byTime) { set { it.copy(byTime = true) } }
            }
            if (b.byTime) {
                Stepper("Time each", mmss(b.intervalSec),
                    onMinus = { set { it.copy(intervalSec = (it.intervalSec - 30).coerceAtLeast(30)) } },
                    onPlus = { set { it.copy(intervalSec = (it.intervalSec + 30).coerceAtMost(60 * 60)) } })
            } else {
                Stepper("Distance each", Units.distance(Activity.BIKE, b.distanceM),
                    onMinus = { set { it.copy(distanceM = ((quarters(it.distanceM) - 1).coerceAtLeast(1) * QUARTER_MILE_M).roundToInt()) } },
                    onPlus = { set { it.copy(distanceM = ((quarters(it.distanceM) + 1).coerceAtMost(80) * QUARTER_MILE_M).roundToInt()) } })
            }
            Stepper("Resistance", "${b.resistance}",
                onMinus = { set { it.copy(resistance = (it.resistance - 1).coerceAtLeast(1)) } },
                onPlus = { set { it.copy(resistance = (it.resistance + 1).coerceAtMost(100)) } })
            Text("Set the same resistance on the bike's knob; the bike doesn't send it, so this is what's recorded.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Stepper("Warm-up", if (b.warmupSec == 0) "Off" else mmss(b.warmupSec),
                onMinus = { set { it.copy(warmupSec = (it.warmupSec - 30).coerceAtLeast(0)) } },
                onPlus = { set { it.copy(warmupSec = (it.warmupSec + 30).coerceAtMost(30 * 60)) } })
            Stepper("Recovery target", "${b.targetHr} bpm",
                onMinus = { set { it.copy(targetHr = (it.targetHr - 5).coerceAtLeast(80)) } },
                onPlus = { set { it.copy(targetHr = (it.targetHr + 5).coerceAtMost(200)) } })
            SwitchRow(
                "Rest until HR ≤ ${b.targetHr}",
                "Rest lasts the minimum below, or until you're down to ${b.targetHr} (then 5 s to go), whichever is longer.",
                b.restUntilTarget,
            ) { v -> set { it.copy(restUntilTarget = v) } }
            Stepper(if (b.restUntilTarget) "Minimum rest" else "Rest", mmss(b.restSec),
                onMinus = { set { it.copy(restSec = (it.restSec - 15).coerceAtLeast(15)) } },
                onPlus = { set { it.copy(restSec = (it.restSec + 15).coerceAtMost(600)) } })
            Text(
                "The end of each interval starts the rest and the clock to ${b.targetHr} bpm.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text("START RIDE  ·  ${b.intervals} × $each", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(onClick = onBaseline, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text("BASELINE TEST", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        if (rides.isNotEmpty()) {
            SectionCard {
                Label("Recent rides")
                rides.take(6).forEach { r ->
                    val target = r.sets.firstOrNull { it.targetHr > 0 }?.targetHr
                    val toTarget = target?.let { r.avgTimeToTarget(it) }
                    Column(Modifier.fillMaxWidth().clickable { onOpen(r) }.padding(vertical = 4.dp)) {
                        Text("${bikeDay.format(Date(r.startMillis))} · ${r.shape}", fontWeight = FontWeight.SemiBold)
                        val speed = r.avgPace?.let { Units.paceText(Activity.BIKE, it) } ?: "—"
                        val rec = if (toTarget != null) " · to $target in ${mmss(toTarget.roundToInt())} avg" else ""
                        Text("$speed$rec", style = MaterialTheme.typography.bodySmall, color = Sky)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onHistory, modifier = Modifier.weight(1f)) {
                Text(if (rides.isEmpty()) "History" else "History (${rides.size})")
            }
            OutlinedButton(onClick = onTrends, modifier = Modifier.weight(1f)) { Text("Trends") }
        }
        Spacer(Modifier.height(8.dp))
    }
}
