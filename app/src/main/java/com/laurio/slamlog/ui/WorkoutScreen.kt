package com.laurio.slamlog.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import com.laurio.slamlog.workout.Phase
import com.laurio.slamlog.workout.Physiology
import com.laurio.slamlog.workout.WorkoutViewModel
import com.laurio.slamlog.workout.WorkoutUi
import com.laurio.slamlog.data.Activity
import com.laurio.slamlog.data.Units
import com.laurio.slamlog.workout.mmss
import kotlin.math.roundToInt

@Composable
fun WorkoutScreen(vm: WorkoutViewModel) {
    val ui by vm.ui.collectAsState()
    val bpm by vm.hr.heartRate.collectAsState()
    val settings by vm.settings.collectAsState()
    val cfg by vm.config.collectAsState()
    val mic by vm.micLevel.collectAsState()
    val micError by vm.micError.collectAsState()
    var confirmEnd by remember { mutableStateOf(false) }

    // Keep the screen on for the whole workout.
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler { confirmEnd = true }

    // Slam effects: fire on every counted rep, and a bigger one when a set is finished.
    var burst by remember { mutableStateOf(0) }
    var bigBurst by remember { mutableStateOf(false) }
    var lastReps by remember { mutableStateOf(ui.reps) }
    var lastSets by remember { mutableStateOf(ui.completedSets.size) }
    LaunchedEffect(ui.reps, ui.completedSets.size) {
        val setDone = ui.completedSets.size > lastSets
        if (settings.slamEffects && (ui.reps > lastReps || setDone)) {
            bigBurst = setDone
            burst++
        }
        lastReps = ui.reps
        lastSets = ui.completedSets.size
    }
    val pop = rememberPop(burst, bigBurst)
    val shake = rememberShake(burst)
    val shakePx = with(LocalDensity.current) { (if (bigBurst) 14.dp else 8.dp).toPx() }

    val (phaseText, phaseColor) = when (ui.phase) {
        Phase.GET_READY -> "GET READY" to Amber
        Phase.WARMUP -> "WARM-UP" to Amber
        Phase.WORK -> (when (ui.activity) { Activity.ROW -> "ROW"; Activity.RUN -> "RUN"; Activity.SLAM -> "SLAM"; Activity.BIKE -> "RIDE"; Activity.ZONE2, Activity.OUTDOOR -> if (ui.zone2Free) "ENDURANCE" else "ZONE 2" }) to (if (ui.zone2 && !ui.zone2Free) zone2Color(ui.zone2Side) else Orange)
        Phase.REST -> "REST" to Mint
        Phase.RECOVERY -> "RECOVERY CHECK" to Sky
        else -> "" to MaterialTheme.colorScheme.onSurface
    }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Smaller big numbers in landscape so the rest of the left column fits the short screen.
    val big = if (landscape) 72.sp else 96.sp
    // The big number (and slam burst); then heart rate, controls and sets. Side by side in landscape.
    val mainPart: @Composable ColumnScope.() -> Unit = {
        // ---- Big number, with the slam burst drawn over it ----
        Box {
        SectionCard {
            when {
                ui.phase == Phase.WORK && ui.zone2 -> Zone2Live(ui, bpm, big)
                ui.phase == Phase.WORK && ui.machine && ui.intervalSec > 0 -> {
                    // By time: time left is the big number; it ends by itself.
                    Text(mmss((ui.intervalSec - ui.setElapsedSec).coerceAtLeast(0)), Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center, fontSize = big, fontWeight = FontWeight.Black, color = Orange)
                    Text(if (ui.rowLive) "time left · ${Units.distance(ui.activity, ui.rowMeters)} this interval" else "time left",
                        Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (ui.rowLive) MachineStats(ui)
                }
                ui.phase == Phase.WORK && ui.machine && ui.rowLive -> {
                    // Read from the rower: meters left is the big number.
                    val left = (ui.distanceM - ui.rowMeters).coerceAtLeast(0)
                    Text(if (Units.miles(ui.activity)) "%.2f".format(left / Units.METERS_PER_MILE) else "$left",
                        Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        fontSize = big, fontWeight = FontWeight.Black, color = Orange)
                    Text("${if (Units.miles(ui.activity)) "miles" else "meters"} to go · ${mmss(ui.setElapsedSec)}", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MachineStats(ui)
                }
                ui.phase == Phase.WORK && ui.machine -> {
                    Text(mmss(ui.setElapsedSec), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        fontSize = big, fontWeight = FontWeight.Black, color = Orange)
                    Text("interval time · ${Units.distance(ui.activity, ui.distanceM)}", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${machineName(ui.activity)} not connected, so tap INTERVAL DONE at " +
                        "${Units.distance(ui.activity, ui.distanceM)}. To have it end by itself, " +
                        "connect it on the ${screenName(ui.activity)} screen first.", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall, color = Amber)
                }
                ui.phase == Phase.WORK -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
                        Text("${ui.reps}", fontSize = if (landscape) 96.sp else 120.sp, fontWeight = FontWeight.Black, color = Orange,
                            modifier = Modifier.graphicsLayer { scaleX = pop; scaleY = pop })
                        Text(" / ${ui.targetReps}", fontSize = 32.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 22.dp))
                    }
                    Text("reps · set time ${mmss(ui.setElapsedSec)}", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> {
                    val since = if (ui.machine) "since the interval ended" else "since last slam"
                    val resting = ui.phase == Phase.REST || ui.phase == Phase.RECOVERY
                    val waitingOnHr = resting && ui.timeToTarget == null && ui.targetHr > 0 &&
                        (ui.holding || (ui.phase == Phase.RECOVERY && ui.secondsLeft <= 0))
                    if (waitingOnHr) {
                        // Count up from the last slam until HR reaches the target.
                        Text(mmss(ui.sinceSlamSec), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                            fontSize = big, fontWeight = FontWeight.Black, color = Sky)
                        Text(
                            if (ui.phase == Phase.RECOVERY)
                                "Waiting for ${ui.targetHr} · " + (bpm?.let { "$it now" } ?: "no heart rate") + " · ${mmss(ui.sinceSlamSec)} $since"
                            else "$since · waiting for ${ui.targetHr} bpm",
                            Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text(mmss(ui.secondsLeft), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                            fontSize = big, fontWeight = FontWeight.Black, color = phaseColor)
                        if (ui.phase == Phase.WARMUP) {
                            Text("warm-up left · then ${if (ui.activity == Activity.RUN) "run" else "interval"} 1",
                                Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (resting && ui.targetHr > 0) {
                        val reached = ui.timeToTarget
                        if (reached != null) {
                            Text("Down to ${ui.targetHr} in ${mmss(reached)}",
                                Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                                fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Mint)
                        } else if (!waitingOnHr && bpm != null) {
                            Text("${mmss(ui.sinceSlamSec)} $since · to ${ui.targetHr}…",
                                Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Sky)
                        }
                    }
                    val rec = ui.recoveryNow
                    if (resting && rec != null) {
                        Text("Heart rate down $rec bpm since the ${if (ui.machine) "interval" else "set"} ended",
                            Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
            SlamBurst(burst, if (bigBurst) Mint else Orange, bigBurst, Modifier.matchParentSize())
        }

    }
    val sidePart: @Composable ColumnScope.() -> Unit = {
        // ---- Heart rate ----
        SectionCard {
            val current = bpm
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (current != null && ui.zone2 && ui.zone2Low > 0) {
                    // Zone 2: judged by this session's limits, not the standard zones (they can differ).
                    val side = if (current < ui.zone2Low) -1 else if (current > ui.zone2High) 1 else 0
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("$current", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = zone2Color(side))
                            Text(" bpm", modifier = Modifier.padding(bottom = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(when (side) { -1 -> "Below zone 2"; 1 -> "Above zone 2"; else -> "In zone 2" } +
                            " · ${(100.0 * current / settings.maxHr).roundToInt()}% of max", color = zone2Color(side))
                    }
                } else if (current != null) {
                    val zone = Physiology.zone(current, settings.maxHr)
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("$current", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = zoneColor(zone))
                            Text(" bpm", modifier = Modifier.padding(bottom = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${Physiology.zoneNames[zone]} · ${(100.0 * current / settings.maxHr).roundToInt()}% of max",
                            color = zoneColor(zone))
                    }
                } else {
                    Text("No heart rate", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Stat("calories", "${ui.calories.roundToInt()}")
            }
        }

        // ---- Mic ----
        // cfg is the saved slam ball setup; only slam ball listens, so never show the mic for other workouts.
        if (cfg.autoCount && ui.activity == Activity.SLAM) {
            val err = micError
            if (err != null) {
                Text(err, color = MaterialTheme.colorScheme.error)
            } else if (ui.phase == Phase.WORK) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Listening for slams", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LevelBar(mic, color = Orange)
                }
            }
        }

        // ---- Controls ----
        if (ui.feed == Activity.RUN && ui.phase in setOf(Phase.WARMUP, Phase.WORK, Phase.REST)) InclineRow(ui, vm)
        when (ui.phase) {
            Phase.WORK -> if (ui.zone2 && ui.zone2Waiting) {
                Zone2RaiseRow(ui, vm) // nothing to finish yet; End workout below cancels
            } else if (ui.zone2) {
                if (!ui.zone2Free) Zone2RaiseRow(ui, vm)
                // Open-ended: this is how the session ends, so it's the main button.
                if (ui.intervalSec == 0) Button(onClick = { vm.endSet() }, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                    Text("FINISH AND SAVE", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                } else OutlinedButton(onClick = { vm.endSet() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text(if (ui.zone2Free) "Finish now and save" else "Finish zone 2 now and save")
                }
            } else if (ui.machine && ((ui.rowLive && !ui.rowerLost) || ui.intervalSec > 0)) {
                // The rower ends the interval; this is just a way out.
                OutlinedButton(onClick = { vm.endSet() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("End interval now")
                }
            } else if (ui.machine) {
                Button(onClick = { vm.endSet() }, modifier = Modifier.fillMaxWidth().height(96.dp)) {
                    Text("INTERVAL DONE", fontSize = 28.sp, fontWeight = FontWeight.Black)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = { vm.addRep(-1) }, modifier = Modifier.weight(1f).height(72.dp)) {
                        Text("−1", fontSize = 26.sp)
                    }
                    Button(onClick = { vm.addRep(1) }, modifier = Modifier.weight(2f).height(72.dp)) {
                        Text("+1", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(onClick = { vm.endSet() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("End set now")
                }
            }
            Phase.REST -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!ui.holding) {
                    OutlinedButton(onClick = { vm.addRestTime(15) }, modifier = Modifier.weight(1f).height(56.dp)) { Text("+15 s") }
                }
                Button(onClick = { vm.skipRest() }, modifier = Modifier.weight(1f).height(56.dp)) {
                    Text(if (ui.machine) "Start next interval" else "Start next set")
                }
            }
            Phase.WARMUP -> OutlinedButton(onClick = { vm.skipRest() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("End warm-up, start interval 1")
            }
            Phase.GET_READY -> Button(onClick = { vm.skipRest() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Start now")
            }
            Phase.RECOVERY -> OutlinedButton(onClick = { vm.skipRest() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                // Say what ending early costs: the last set's time to target isn't recorded.
                Text(
                    if (ui.timeToTarget == null && ui.targetHr > 0)
                        "End now (no time to ${ui.targetHr} for ${if (ui.machine) "interval" else "set"} ${ui.totalSets})"
                    else "End now and save",
                    textAlign = TextAlign.Center,
                )
            }
            else -> Unit
        }

        // ---- Finished sets ----
        if (ui.completedSets.isNotEmpty() && !ui.zone2 && !landscape) {
            SectionCard {
                Label(if (ui.machine) "Intervals done" else "Sets done")
                ui.completedSets.forEach { s ->
                    val hrPart = if (s.avgHr > 0) " · avg ${s.avgHr} · peak ${s.peakHr}" else ""
                    val recPart = s.recoveryBpm?.let { " · ↓$it" } ?: ""
                    val toTarget = s.timeToTargetSec?.let { " · ${s.targetHr} in ${mmss(it)}" } ?: ""
                    val main = if (ui.machine && ui.intervalSec > 0 && ui.distanceM == 0) {
                        val pace = if (s.meters > 0 && s.durationSec > 0) ", ${mmss((s.durationSec * Units.paceMeters(ui.activity) / s.meters).roundToInt())}${Units.paceLabel(ui.activity)}" else ""
                        val spm = if (s.avgSpm > 0) " · ${s.avgSpm.roundToInt()} spm" else ""
                        "Interval ${s.number}: " + (if (s.meters > 0) "${Units.distance(ui.activity, s.meters)}$pace" else mmss(s.durationSec)) + spm
                    } else if (ui.machine) {
                        val m = if (s.meters > 0) s.meters else ui.distanceM
                        val pace = if (m > 0 && s.durationSec > 0) " (${mmss((s.durationSec * Units.paceMeters(ui.activity) / m).roundToInt())}${Units.paceLabel(ui.activity)})" else ""
                        val spm = if (s.avgSpm > 0) " · ${s.avgSpm.roundToInt()} spm" else ""
                        "Interval ${s.number}: ${mmss(s.durationSec)}$pace$spm"
                    } else "Set ${s.number}: ${s.reps} reps in ${mmss(s.durationSec)}"
                    Text("$main$hrPart$recPart$toTarget", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        TextButton(
            onClick = { confirmEnd = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { Text("End workout") }
    }

    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationX = shake * shakePx }
            .then(if (landscape) Modifier else Modifier.verticalScroll(rememberScrollState()))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(phaseText, color = phaseColor, fontSize = 26.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            Text(mmss(ui.elapsedSec), fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (ui.rowerLost) RowerLostBanner(ui)
        if (ui.zone2 && landscape && ui.phase == Phase.WORK) Unit // shown at the top of the left column
        else if (ui.zone2) Text(
            zone2Subtitle(ui),
            style = MaterialTheme.typography.titleMedium,
        ) else Text(
            (if (ui.baseline) "Baseline test · " else "") +
                (if (ui.machine) "Interval" else "Set").let { w ->
                    if (ui.setNumber == 0) "$w 1 of ${ui.totalSets} up next" else "$w ${ui.setNumber} of ${ui.totalSets}"
                } + (if (ui.machine) " · " + (if (ui.distanceM > 0) Units.distance(ui.activity, ui.distanceM) else mmss(ui.intervalSec)) +
                    (if (ui.resistance > 0) " · resistance ${ui.resistance}" else "") else ""),
            style = MaterialTheme.typography.titleMedium,
            color = if (ui.baseline) Sky else MaterialTheme.colorScheme.onSurface,
        )

        if (landscape && ui.zone2 && ui.phase == Phase.WORK) {
            // Zone 2 sideways: the clock fills the left; status and both buttons on the right. Nothing scrolls.
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(zone2Subtitle(ui),
                        style = MaterialTheme.typography.titleMedium)
                    Zone2ClockCard(ui, Modifier.fillMaxWidth().weight(1f))
                }
                // Shrinks to fit if it's taller than the screen, so Finish and End workout are never cut off.
                ShrinkToFit(Modifier.weight(1f).fillMaxHeight()) {
                  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Zone2Status(ui, bpm)
                    if (ui.feed == Activity.RUN) InclineRow(ui, vm)
                    if (!ui.zone2Free) Zone2RaiseRow(ui, vm)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!ui.zone2Waiting) {
                            OutlinedButton(onClick = { vm.endSet() }, modifier = Modifier.weight(1f).height(52.dp)) {
                                Text(if (ui.intervalSec == 0) "Finish and save" else if (ui.zone2Free) "Finish now and save" else "Finish zone 2 now and save", textAlign = TextAlign.Center)
                            }
                        }
                        TextButton(
                            onClick = { confirmEnd = true },
                            modifier = Modifier.weight(1f).height(52.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("End workout") }
                    }
                  }
                }
            }
        } else if (landscape) {
            // Sideways: two columns that never scroll; if one is too tall it is shrunk to fit.
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ShrinkToFit(Modifier.weight(1f).fillMaxHeight()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { mainPart() }
                }
                ShrinkToFit(Modifier.weight(1f).fillMaxHeight()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { sidePart() }
                }
            }
        } else {
            mainPart()
            sidePart()
        }
    }

    if (confirmEnd) {
        val anything = ui.completedSets.isNotEmpty() || (ui.phase == Phase.WORK && (ui.reps > 0 || (ui.zone2 && ui.setElapsedSec > 0)))
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("End workout?") },
            text = { Text(if (anything) "What you've done so far will be saved." else "Nothing has been done yet, so nothing will be saved.") },
            confirmButton = {
                TextButton(onClick = { confirmEnd = false; vm.endWorkout() }) {
                    Text("End", color = Color(0xFFEF4444))
                }
            },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Keep going") } },
        )
    }
}

/** Live machine readings: rowing pace /500 m, stroke rate and watts; walk/run speed and pace per mile. */
@Composable
private fun MachineStats(ui: WorkoutUi) {
    Row {
        val on = ui.feed ?: ui.activity
        if (on == Activity.OUTDOOR) {
            Stat("mph", ui.speedMph?.let { "%.1f".format(it) } ?: "—", Modifier.weight(1f), color = Sky)
            Stat("pace /mi", ui.paceSec?.let { mmss(it) } ?: "—", Modifier.weight(1f))
            Stat("climb", Units.feet(ui.climbM), Modifier.weight(1f))
        } else if (on == Activity.BIKE) {
            Stat("mph", ui.speedMph?.let { "%.1f".format(it) } ?: "—", Modifier.weight(1f), color = Sky)
            Stat("rpm", ui.spm?.let { "${it.roundToInt()}" } ?: "—", Modifier.weight(1f))
            Stat("watts", ui.watts?.let { "$it" } ?: "—", Modifier.weight(1f))
        } else if (on == Activity.RUN) {
            Stat("mph", ui.speedMph?.let { "%.1f".format(it) } ?: "—", Modifier.weight(1f), color = Sky)
            Stat("pace /mi", ui.paceSec?.let { mmss(it) } ?: "—", Modifier.weight(1f))
        } else {
            Stat("pace /500", ui.paceSec?.let { mmss(it) } ?: "—", Modifier.weight(1f), color = Sky)
            Stat("strokes/min", ui.spm?.let { "${it.roundToInt()}" } ?: "—", Modifier.weight(1f))
            Stat("watts", ui.watts?.let { "$it" } ?: "—", Modifier.weight(1f))
        }
    }
}

/** What the machine is called, and the screen it's connected on. */
internal fun machineName(a: Activity?): String = when (a) { Activity.RUN -> "Treadmill"; Activity.BIKE -> "Bike"; Activity.OUTDOOR -> "GPS"; else -> "Rower" }
internal fun screenName(a: Activity?): String = when (a) { Activity.RUN -> "Walk/Run"; Activity.BIKE -> "Bike"; else -> "Rowing" }

/** Zone 2 colors: blue when heart rate is too low, green in the zone, orange too high, grey without a reading. */
internal fun zone2Color(side: Int?): Color = when (side) {
    -1 -> Sky
    0 -> Mint
    1 -> Orange
    else -> Color(0xFF9CA3AF)
}

/** Zone 2 during the session (portrait): the in-zone clock, then where heart rate is against the zone. */
@Composable
private fun Zone2Live(ui: WorkoutUi, bpm: Int?, big: TextUnit) {
    Zone2Clock(ui, big)
    Zone2Status(ui, bpm)
}

/** Elevated heart rate, mid-workout: raise or lower the zone a bpm at a time. */
@Composable
private fun Zone2RaiseRow(ui: WorkoutUi, vm: WorkoutViewModel) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Elevated HR", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (ui.zone2Raise > 0) "Zone +${ui.zone2Raise} bpm" else "Normal zone",
                fontWeight = FontWeight.SemiBold, color = if (ui.zone2Raise > 0) Amber else MaterialTheme.colorScheme.onSurface)
        }
        OutlinedButton(onClick = { vm.adjustZone2Raise(-1) }, enabled = ui.zone2Raise > 0,
            modifier = Modifier.height(44.dp)) { Text("−", fontSize = 22.sp) }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = { vm.adjustZone2Raise(1) }, modifier = Modifier.height(44.dp)) { Text("+", fontSize = 22.sp) }
    }
}

/** Time in zone 2 counting up to the goal (0:00 until the zone is first reached), with a progress bar. */
@Composable
private fun Zone2Clock(ui: WorkoutUi, big: TextUnit) {
    val free = ui.zone2Free
    val color = if (free) Orange else if (ui.zone2Waiting) MaterialTheme.colorScheme.onSurfaceVariant else zone2Color(ui.zone2Side)
    // Free: elapsed time. Zone 2: time in the zone.
    val clock = if (free) ui.setElapsedSec else ui.zone2InSec
    val goal = if (ui.intervalSec > 0) "of ${mmss(ui.intervalSec)}" else "no time limit"
    Text(if (ui.zone2Waiting && !free) "0:00" else mmss(clock), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        fontSize = big, lineHeight = big, fontWeight = FontWeight.Black, color = color, maxLines = 1)
    Text(
        if (free) goal + if (ui.intervalSec == 0) " · tap Finish when you're done" else ""
        else if (ui.zone2Waiting) "$goal · starts when you reach ${ui.zone2Low} bpm"
        else "$goal in zone 2".replace("no time limit in zone 2", "in zone 2 · no time limit") + if (ui.zone2Side != 0) " · paused" else "",
        Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (ui.intervalSec > 0) androidx.compose.material3.LinearProgressIndicator(
        progress = { (clock.toFloat() / ui.intervalSec.coerceAtLeast(1)).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(8.dp),
        color = Mint,
    )
}

/** Landscape: the clock in a card that fills the space it's given, with the digits sized to fit. */
@Composable
private fun Zone2ClockCard(ui: WorkoutUi, modifier: Modifier) {
    Box(
        modifier
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            // Leave about 60 dp for the line and bar under the clock; "00:00" is about 3 font-sizes wide.
            val byHeight = (maxHeight - 60.dp) * 0.95f
            val byWidth = maxWidth / 3.1f
            val size = with(LocalDensity.current) { minOf(byHeight, byWidth).coerceAtLeast(24.dp).toSp() }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Zone2Clock(ui, size)
            }
        }
    }
}

/** The IN ZONE / TOO LOW / TOO HIGH banner, the zone bar, and to go · in zone % · elapsed. */
@Composable
private fun Zone2Status(ui: WorkoutUi, bpm: Int?) {
    if (ui.zone2Free) {
        FreeStatus(ui, bpm)
        return
    }
    if (ui.zone2Waiting) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(zone2Color(ui.zone2Side).copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                .padding(12.dp),
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (ui.zone2Side == 1) "TOO HIGH" + (if (bpm != null) " · $bpm" else "") else "GETTING TO ZONE 2" +
                    (if (bpm != null) " · $bpm" else ""), fontSize = 24.sp, fontWeight = FontWeight.Black,
                    color = zone2Color(ui.zone2Side), textAlign = TextAlign.Center)
                Text(when {
                    bpm == null -> "No heart rate: check the strap"
                    ui.zone2Side == 1 -> "Ease off to ${ui.zone2High} or below to start"
                    else -> "${(ui.zone2Low - bpm).coerceAtLeast(0)} bpm to go"
                }, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        Zone2Bar(ui.zone2Low, ui.zone2High, bpm)
        // Live speed etc. while getting to the zone (distance starts counting in the zone).
        if (ui.feed == Activity.OUTDOOR && !ui.gpsFix) GpsSearching()
        if (ui.feed != null && ui.rowLive) MachineStats(ui)
        return
    }
    val (status, hint) = when (ui.zone2Side) {
        -1 -> "TOO LOW" to "Below ${ui.zone2Low}: speed up a little (clock paused)"
        1 -> "TOO HIGH" to "Above ${ui.zone2High}: ease off (clock paused)"
        0 -> "IN ZONE 2" to "${ui.zone2Low}–${ui.zone2High} bpm"
        else -> "NO HEART RATE" to "Check the strap"
    }
    Box(
        Modifier
            .fillMaxWidth()
            .background(zone2Color(ui.zone2Side).copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(status + (if (bpm != null) " · $bpm" else ""), fontSize = 28.sp, fontWeight = FontWeight.Black,
                color = zone2Color(ui.zone2Side))
            Text(hint, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        }
    }
    // Low / zone / high bar with a marker at the current heart rate.
    Zone2Bar(ui.zone2Low, ui.zone2High, bpm)
    val total = ui.zone2InSec + ui.zone2OutSec
    Row(Modifier.padding(top = 4.dp)) {
        if (ui.intervalSec > 0) Stat("to go", mmss((ui.intervalSec - ui.zone2InSec).coerceAtLeast(0)), Modifier.weight(1f), color = Mint)
        Stat("in zone %", if (total > 0) "${(100.0 * ui.zone2InSec / total).roundToInt()}%" else "—", Modifier.weight(1f))
        Stat("elapsed", mmss(ui.setElapsedSec), Modifier.weight(1f))
    }
    // Zone 2 on a machine: distance since first reaching the zone, and the machine's live readings.
    val on = ui.feed
    if (on == Activity.OUTDOOR && !ui.gpsFix) GpsSearching()
    if (on != null && ui.rowLive) {
        Text(Units.distance(on, ui.rowMeters) + " since reaching the zone", color = Sky, fontWeight = FontWeight.SemiBold)
        MachineStats(ui)
    }
}

/** Endurance, Free target: heart rate and its zone (no alerts), time to go, and the machine's readings. */
@Composable
private fun FreeStatus(ui: WorkoutUi, bpm: Int?) {
    val s = ui.maxHr
    val zone = if (bpm != null && s > 0) com.laurio.slamlog.workout.Physiology.zone(bpm, s) else null
    Box(
        Modifier
            .fillMaxWidth()
            .background((zone?.let { zoneColor(it) } ?: Color(0xFF9CA3AF)).copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (bpm != null) "$bpm BPM" else "NO HEART RATE", fontSize = 28.sp, fontWeight = FontWeight.Black,
                color = zone?.let { zoneColor(it) } ?: Color(0xFF9CA3AF))
            Text(if (zone != null && zone > 0) "Zone $zone" else if (bpm == null) "Check the strap" else "Below zone 1",
                color = MaterialTheme.colorScheme.onSurface)
        }
    }
    Row(Modifier.padding(top = 4.dp)) {
        if (ui.intervalSec > 0) Stat("to go", mmss((ui.intervalSec - ui.setElapsedSec).coerceAtLeast(0)), Modifier.weight(1f), color = Mint)
        Stat("in zone 2", mmss(ui.zone2InSec), Modifier.weight(1f))
        Stat("elapsed", mmss(ui.setElapsedSec), Modifier.weight(1f))
    }
    val on = ui.feed
    if (on == Activity.OUTDOOR && !ui.gpsFix) GpsSearching()
    if (on != null && ui.rowLive) {
        Text(Units.distance(on, ui.rowMeters), color = Sky, fontWeight = FontWeight.SemiBold)
        MachineStats(ui)
    }
}

@Composable
private fun GpsSearching() {
    Text("Finding GPS… distance and speed wait for a good fix (heart rate keeps recording).",
        color = Amber, style = MaterialTheme.typography.bodySmall)
}

/** The line under the header: "Zone 2 · 118–135 bpm (+10) · 45:00", or "Endurance · free · no time limit". */
private fun zone2Subtitle(ui: WorkoutUi): String {
    val length = if (ui.intervalSec > 0) mmss(ui.intervalSec) else "no time limit"
    return if (ui.zone2Free) "Endurance · free · $length"
    else "Zone 2 · ${ui.zone2Low}–${ui.zone2High} bpm" + (if (ui.zone2Raise > 0) " (+${ui.zone2Raise})" else "") + " · $length"
}

@Composable
private fun Zone2Bar(low: Int, high: Int, bpm: Int?) {
    // The bar spans 20 bpm either side of the zone.
    val from = low - 20
    val to = high + 20
    val frac = { v: Int -> ((v - from).toFloat() / (to - from)).coerceIn(0f, 1f) }
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(36.dp).padding(top = 8.dp)) {
        val h = size.height
        val y = h / 2
        val x1 = size.width * frac(low)
        val x2 = size.width * frac(high)
        drawRect(Sky, topLeft = androidx.compose.ui.geometry.Offset(0f, y - 8f),
            size = androidx.compose.ui.geometry.Size(x1, 16f))
        drawRect(Mint, topLeft = androidx.compose.ui.geometry.Offset(x1, y - 8f),
            size = androidx.compose.ui.geometry.Size(x2 - x1, 16f))
        drawRect(Orange, topLeft = androidx.compose.ui.geometry.Offset(x2, y - 8f),
            size = androidx.compose.ui.geometry.Size(size.width - x2, 16f))
        if (bpm != null) {
            val x = size.width * frac(bpm)
            drawCircle(Color.Black, radius = h / 2.4f, center = androidx.compose.ui.geometry.Offset(x, y))
            drawCircle(Color.White, radius = h / 3.2f, center = androidx.compose.ui.geometry.Offset(x, y))
        }
    }
}

/**
 * Lays out [content] at full width with as much height as it wants; if that is taller than the space given,
 * it is scaled down (from the top center) until it fits, so nothing has to scroll. Taps still land correctly.
 */
@Composable
private fun ShrinkToFit(modifier: Modifier, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content = content, modifier = modifier) { measurables, constraints ->
        val placeable = measurables.first().measure(
            constraints.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity),
        )
        val maxH = constraints.maxHeight
        val scale = if (placeable.height > maxH && placeable.height > 0) maxH.toFloat() / placeable.height else 1f
        layout(constraints.maxWidth, maxH) {
            placeable.placeWithLayer((constraints.maxWidth - placeable.width) / 2, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
            }
        }
    }
}

/** Rowing: the rower's Bluetooth link dropped mid-workout. The app keeps trying to reconnect. */
@Composable
private fun RowerLostBanner(ui: WorkoutUi) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column {
            val bike = ui.feed == Activity.BIKE
            val verb = if (bike) "riding" else "rowing"
            Text("${if (bike) "BIKE" else "ROWER"} CONNECTION LOST · reconnecting…", fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.error)
            Text(
                (if (ui.activity == Activity.ZONE2) "Keep $verb: the clock runs on heart rate; distance waits until it's back. "
                else if (ui.intervalSec > 0) "Keep $verb: intervals still end on the clock. "
                else "Keep $verb. If it isn't back by the end of the interval, tap INTERVAL DONE. ") +
                    (if (bike) "If it stays lost, check the bike's display is on and no other app is connected."
                    else "If it stays lost, check the monitor is still on Connect App."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Walk/run: log incline changes made on the treadmill (it doesn't send incline over Bluetooth). */
@Composable
private fun InclineRow(ui: WorkoutUi, vm: WorkoutViewModel) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Incline (set it here too)", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("%.1f%%".format(ui.inclineTenths / 10.0), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(onClick = { vm.adjustIncline(-5) }, enabled = ui.inclineTenths > 0,
            modifier = Modifier.height(48.dp)) { Text("−", fontSize = 22.sp) }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = { vm.adjustIncline(5) }, enabled = ui.inclineTenths < 150,
            modifier = Modifier.height(48.dp)) { Text("+", fontSize = 22.sp) }
    }
}
