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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.laurio.slamlog.data.Session
import com.laurio.slamlog.data.Activity
import com.laurio.slamlog.data.Units
import com.laurio.slamlog.workout.mmss
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val dateFmt = SimpleDateFormat("EEE, MMM d · h:mm a", Locale.US)

@Composable
fun SummaryScreen(session: Session, maxHr: Int, onRate: (Int) -> Unit, onToggleBaseline: (Boolean) -> Unit, onToggleLock: (Boolean) -> Unit, onDelete: () -> Unit, onDone: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    BackHandler(onBack = onDone)
    val hasHr = session.avgHr > 0
    val target = session.sets.firstOrNull { it.targetHr > 0 }?.targetHr ?: 0
    val measured = session.setsWithTarget(target)
    val times = measured.mapNotNull { it.timeToTargetSec }
    // "row" here means any machine workout (rowing or walk/run): intervals instead of slam sets.
    val row = session.isMachine
    val run = session.isRun
    val bike = session.isBike
    val z2 = session.isZone2
    val unit = if (row) "interval" else "set"

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text(if (z2) "ENDURANCE" else if (run) "WALK / RUN" else if (bike) "BIKE" else if (row) "ROWING" else "WORKOUT", fontSize = 26.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
            Text(dateFmt.format(Date(session.startMillis)), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                (if (z2 && session.zone2Free) "Endurance · " else if (z2) "Zone 2 · " else if (run) "Walk/run${if (session.baseline) " baseline test" else ""} · "
                else if (bike) "Bike${if (session.baseline) " baseline test" else ""} · "
                else if (row) "Rowing${if (session.baseline) " baseline test" else ""} · " else if (session.baseline) "Baseline test · " else "Training · ") + session.shape +
                    if (!session.completed) " · ended early" else "",
                color = if (session.baseline) Sky else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
            if (session.baseline && !session.completed) {
                Text("Baseline tests only count when every set is done.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionCard {
            Label(if (session.rpe == null) "How hard was it?" else "How hard it felt")
            EffortScale(session.rpe, onRate)
        }

        if (hasHr && target > 0) {
            SectionCard {
                Label(if (row) "Interval end → $target bpm" else "Last slam → $target bpm")
                if (times.isEmpty()) {
                    Text("Heart rate didn't get down to $target during the rests.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row {
                        Stat("average", mmss(times.average().roundToInt()), Modifier.weight(1f), color = Sky)
                        Stat("fastest", mmss(times.min()), Modifier.weight(1f), color = Mint)
                        Stat("slowest", mmss(times.max()), Modifier.weight(1f))
                    }
                    Text("Reached $target after ${times.size} of ${measured.size} ${unit}s.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        session.halves(target)?.let { h ->
            SectionCard {
                Label("First half vs second half")
                HalfTable(h, target, unit)
            }
        }

        if (z2) SectionCard {
            val pct = session.zone2Pct
            if (session.zone2Free) Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                Text(mmss(session.sets.sumOf { it.durationSec }), fontSize = 56.sp, fontWeight = FontWeight.Black, color = Orange)
                Text("  free" + (pct?.let { " · $it% in zone 2" } ?: ""), Modifier.padding(bottom = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                Text(pct?.let { "$it%" } ?: "—", fontSize = 56.sp, fontWeight = FontWeight.Black, color = Mint)
                Text("  in zone 2 (${session.zone2LowBpm}–${session.zone2HighBpm} bpm)", Modifier.padding(bottom = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Zone 2 on a machine: distance and pace from first reaching the zone.
            val on = session.zone2On
            val zm = session.zone2Meters
            if (on == Activity.OUTDOOR && zm != null) {
                Row {
                    Stat("distance", Units.distance(on, zm), Modifier.weight(1f), color = Sky)
                    Stat("pace /mi", session.zone2Pace?.let { mmss(it.roundToInt()) } ?: "—", Modifier.weight(1f))
                    Stat("climb", Units.feet(session.climbM), Modifier.weight(1f), color = Orange)
                }
                Row {
                    Stat("descent", Units.feet(session.descentM), Modifier.weight(1f))
                    Stat("moving", mmss(session.movingSec), Modifier.weight(1f))
                    val movingMph = if (session.movingSec > 0) zm / Units.METERS_PER_MILE / (session.movingSec / 3600.0) else null
                    Stat("moving mph", movingMph?.let { "%.1f".format(it) } ?: "—", Modifier.weight(1f))
                }
                if (session.elevSource == "gps") Text("Climb from GPS altitude (this phone has no barometer), so it's approximate.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (on != null && zm != null) {
                val set = session.sets.firstOrNull()
                Row {
                    Stat("distance", Units.distance(on, zm), Modifier.weight(1f), color = Sky)
                    if (on == Activity.BIKE) Stat("avg speed", session.zone2Pace?.let { Units.paceText(on, it) } ?: "—", Modifier.weight(1f))
                    else Stat("pace " + Units.paceLabel(on), session.zone2Pace?.let { mmss(it.roundToInt()) } ?: "—", Modifier.weight(1f))
                    if (on == Activity.ROW || on == Activity.BIKE) Stat("watts", set?.avgWatts?.takeIf { it > 0 }?.let { "$it" } ?: "—", Modifier.weight(1f))
                    else Stat("incline", set?.let { "%.1f%%".format(it.inclineTenths / 10.0) } ?: "—", Modifier.weight(1f))
                }
            } else if (on != null) {
                Text("${machineName(on)} chosen, but no machine data was recorded.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (session.zone2ElevatedBpm > 0) {
                Text("Elevated heart rate day: zone raised by ${session.zone2ElevatedBpm} bpm", color = Amber,
                    style = MaterialTheme.typography.bodySmall)
            }
            Row {
                Stat("in zone", mmss(session.zone2InSec), Modifier.weight(1f), color = Mint)
                Stat("too low", mmss(session.zone2BelowSec), Modifier.weight(1f), color = Sky)
                Stat("too high", mmss(session.zone2AboveSec), Modifier.weight(1f), color = Orange)
            }
            Row {
                Stat("goal", mmss(session.intervalSec), Modifier.weight(1f))
                Stat("total time", mmss(session.durationSec), Modifier.weight(1f))
                Stat("calories", if (hasHr) "${session.calories.roundToInt()}" else "—", Modifier.weight(1f))
            }
            if (hasHr) {
                Row {
                    Stat("avg HR", "${session.sets.firstOrNull()?.avgHr?.takeIf { it > 0 } ?: session.avgHr}", Modifier.weight(1f))
                    Stat("max HR", "${session.maxHr}", Modifier.weight(1f), color = zoneColor(5))
                    Spacer(Modifier.weight(1f))
                }
            }
            Text(
                "Counted from when you first reached the zone, over the seconds with a heart rate reading. " +
                    "The goal counts only time in the zone. Avg HR is from first reaching the zone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (row) SectionCard {
            Row {
                if (run || bike) Stat("miles", "%.2f".format(session.totalMeters / Units.METERS_PER_MILE), Modifier.weight(1f), color = Orange)
                else Stat("meters", "%,d".format(session.totalMeters), Modifier.weight(1f), color = Orange)
                Stat("intervals", "${session.sets.size}", Modifier.weight(1f))
                Stat("time", mmss(session.durationSec), Modifier.weight(1f))
            }
            Row {
                // The unit goes in the label: "2:28/500" is too wide for a third of the screen and wrapped.
                if (bike) Stat("avg mph", session.avgPace?.let { "%.1f".format(3600 / it) } ?: "—", Modifier.weight(1f), color = Sky)
                else Stat(if (run) "avg pace /mi" else "avg pace /500 m", session.avgPace?.let { mmss(it.roundToInt()) } ?: "—", Modifier.weight(1f), color = Sky)
                if (run) Stat("run / walk mph", if (session.speedTenthsMph > 0) "%.1f / %s".format(session.speedTenthsMph / 10.0,
                    if (session.walkSpeedTenthsMph > 0) "%.1f".format(session.walkSpeedTenthsMph / 10.0) else "—") else "—", Modifier.weight(1f))
                else Stat("resistance", if (session.resistance > 0) "${session.resistance}" else "—", Modifier.weight(1f))
                Stat("calories", if (hasHr) "${session.calories.roundToInt()}" else "—", Modifier.weight(1f))
            }
            if (session.avgSpm != null || session.avgWatts != null) {
                Row {
                    Stat(if (bike) "avg rpm" else "strokes/min", session.avgSpm?.let { "${it.roundToInt()}" } ?: "—", Modifier.weight(1f))
                    Stat("avg watts", session.avgWatts?.let { "${it.roundToInt()}" } ?: "—", Modifier.weight(1f))
                    if (bike) Stat("best watts", session.sets.maxOfOrNull { it.avgWatts }?.takeIf { it > 0 }?.let { "$it" } ?: "—", Modifier.weight(1f))
                    else Stat("strokes", "%,d".format(session.sets.sumOf { it.strokes }), Modifier.weight(1f))
                }
            }
            if (hasHr) {
                Row {
                    Stat("avg HR", "${session.avgHr}", Modifier.weight(1f))
                    Stat("max HR", "${session.maxHr}", Modifier.weight(1f), color = zoneColor(5))
                    val recs = session.sets.mapNotNull { it.recoveryBpm }
                    Stat("avg recovery", if (recs.isEmpty()) "—" else "↓${recs.average().roundToInt()}", Modifier.weight(1f), color = Mint)
                }
            }
        } else SectionCard {
            Row {
                Stat("slams", "${session.totalReps}", Modifier.weight(1f), color = Orange)
                Stat("sets", "${session.sets.size}", Modifier.weight(1f))
                Stat("time", mmss(session.durationSec), Modifier.weight(1f))
            }
            Row {
                Stat("ball", "${session.ballWeightLbs} lb", Modifier.weight(1f))
                Stat("lb moved", "%,d".format(session.totalReps * session.ballWeightLbs), Modifier.weight(1f))
                Stat("calories", if (hasHr) "${session.calories.roundToInt()}" else "—", Modifier.weight(1f))
            }
            if (hasHr) {
                Row {
                    Stat("avg HR", "${session.avgHr}", Modifier.weight(1f))
                    Stat("max HR", "${session.maxHr}", Modifier.weight(1f), color = zoneColor(5))
                    val recs = session.sets.mapNotNull { it.recoveryBpm }
                    Stat("avg recovery", if (recs.isEmpty()) "—" else "↓${recs.average().roundToInt()}", Modifier.weight(1f), color = Mint)
                }
            }
        }

        if (session.elevSamples.size >= 2) SectionCard {
            Label("Elevation")
            ElevationChart(session.elevSamples)
            Text("Lowest ${Units.feet(session.elevSamples.min())} · highest ${Units.feet(session.elevSamples.max())}, " +
                "over ${mmss(session.elevSamples.size * 10)}.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (hasHr) {
            SectionCard {
                Label("Heart rate")
                if (z2 && !session.zone2Free && session.zone2LowBpm > 0) {
                    HrChart(session.hrSamples, maxHr, zone2 = session.zone2LowBpm to session.zone2HighBpm)
                    // Legend for the three bands.
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                        Text("■ above ${session.zone2HighBpm}", color = Orange, style = MaterialTheme.typography.bodySmall)
                        Text("■ zone 2", color = Mint, style = MaterialTheme.typography.bodySmall)
                        Text("■ below ${session.zone2LowBpm}", color = Sky, style = MaterialTheme.typography.bodySmall)
                    }
                } else HrChart(session.hrSamples, maxHr)
            }
            SectionCard {
                Label(if (z2 && !session.zone2Free) "Time in zones (after the timer started)" else "Time in zones")
                ZoneBars(session.zoneSec)
            }
        }

        if (!z2) SectionCard {
            Label(if (row) "Intervals" else "Sets")
            // Walk/run: each run's average incline (logged with Incline − / + during the workout).
            val showIncline = run && session.sets.any { it.inclineTenths > 0 }
            Row {
                Header(if (row) "#" else "Set", 0.6f)
                if (row) { Header(if (bike) "mph" else "Pace", 1f); if (session.avgSpm != null) Header(if (bike) "rpm" else "spm", 0.7f); if (showIncline) Header("Incl.", 0.7f) } else Header("Reps", 0.8f)
                Header("Time", 1f)
                if (hasHr) { Header("Peak", 0.9f); Header("1-min ↓", 1f); Header(if (target > 0) "To $target" else "To target", 1.1f) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            session.sets.forEach { s ->
                Row {
                    Cell("${s.number}", 0.6f)
                    if (row) {
                        Cell(session.pace(s)?.let { if (bike) "%.1f".format(3600 / it) else mmss(it.roundToInt()) } ?: "—", 1f)
                        if (session.avgSpm != null) Cell(if (s.avgSpm > 0) "${s.avgSpm.roundToInt()}" else "—", 0.7f)
                        if (showIncline) Cell("%.1f".format(s.inclineTenths / 10.0), 0.7f)
                    } else Cell("${s.reps}", 0.8f)
                    Cell(mmss(s.durationSec), 1f)
                    if (hasHr) {
                        Cell(if (s.peakHr > 0) "${s.peakHr}" else "—", 0.9f)
                        Cell(s.recoveryBpm?.let { if (s.recoverySec >= 60) "↓$it" else "↓$it/${s.recoverySec}s" } ?: "—", 1f)
                        Cell(s.timeToTargetSec?.let { mmss(it) } ?: if (s.targetHr > 0) "not hit" else "—", 1.1f)
                    }
                }
            }
            if (hasHr) {
                Text(
                    (if (bike) "mph: average speed in the interval. To $target: time from the end of the interval until heart rate fell to $target. "
                    else if (row) "Pace: time per ${if (run) "mile" else "500 m"}. To $target: time from the end of the interval until heart rate fell to $target. "
                    else "To $target: time from the last slam of the set until heart rate fell to $target. ") +
                        "1-min ↓: how far heart rate dropped in the first minute (or over a shorter rest). " +
                        "Faster times and bigger drops mean better conditioning.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Done") }
        if (!z2) TextButton(onClick = { onToggleBaseline(!session.baseline) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (session.baseline) "Don't count this as a baseline test" else "Count this as a baseline test")
        }
        SwitchRow(
            "Lock this workout",
            if (session.isLocked) "Locked: it can't be deleted until you unlock it."
            else "Locking keeps it from being deleted by accident.",
            session.isLocked,
        ) { onToggleLock(it) }
        if (!session.isLocked) {
            TextButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Delete this workout") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this workout?") },
            text = { Text("It will be removed from your history for good.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Header(text: String, weight: Float) {
    Text(text, Modifier.weight(weight), style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Start)
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Cell(text: String, weight: Float) {
    Text(text, Modifier.weight(weight), style = MaterialTheme.typography.bodyMedium)
}

/** Outdoors: elevation over the session (a point every 10 s), as a filled line. */
@Composable
private fun ElevationChart(samples: List<Int>) {
    val line = Orange
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(120.dp).padding(top = 8.dp)) {
        val lo = samples.min()
        val hi = samples.max().coerceAtLeast(lo + 10) // at least 10 m of range, so flat walks look flat
        val stepX = size.width / (samples.size - 1)
        fun y(v: Int) = size.height - (v - lo).toFloat() / (hi - lo) * size.height
        val path = androidx.compose.ui.graphics.Path()
        samples.forEachIndexed { i, v -> if (i == 0) path.moveTo(0f, y(v)) else path.lineTo(i * stepX, y(v)) }
        val fill = androidx.compose.ui.graphics.Path().apply {
            addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        drawPath(fill, line.copy(alpha = 0.2f))
        drawPath(path, line, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
    }
}
