package com.laurio.slamlog.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import android.content.ClipData
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.laurio.slamlog.data.Session
import com.laurio.slamlog.data.Units
import com.laurio.slamlog.workout.mmss
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val dayFmt = SimpleDateFormat("EEE, MMM d, yyyy · h:mm a", Locale.US)

@Composable
fun HistoryScreen(
    allSessions: List<Session>,
    onOpen: (Session) -> Unit,
    /** Null hides "See trends". */
    onTrends: (() -> Unit)?,
    onExport: () -> File,
    title: String = "HISTORY",
    /** Endurance: show a machine filter (All · None · Rower · Treadmill · Bike). */
    machineFilter: Boolean = false,
    onBack: () -> Unit,
) {
    var machine by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("all") }
    val sessions = if (!machineFilter || machine == "all") allSessions
        else allSessions.filter { (it.zone2Machine.ifEmpty { "none" }) == machine }
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 26.sp, fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                TextButton(onClick = onBack) { Text("Back") }
            }
        }
        if (machineFilter && allSessions.isNotEmpty()) item {
            Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("all" to "All", "none" to "None", "row" to "Rower", "run" to "Treadmill", "bike" to "Bike", "outdoor" to "Outdoor").forEach { (k, label) ->
                    Choice(label, machine == k) { machine = k }
                }
            }
        }
        if (sessions.isEmpty()) {
            item { Text("No workouts yet. Your first one will show up here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            item {
                SectionCard {
                    Label("All time")
                    Row {
                        Stat("workouts", "${sessions.size}", Modifier.weight(1f))
                        if (sessions.all { it.isZone2 }) {
                            Stat("hours in zone", "%.1f".format(sessions.sumOf { it.zone2InSec } / 3600.0), Modifier.weight(1f), color = Mint)
                            val inZ = sessions.sumOf { it.zone2InSec }
                            val all = sessions.sumOf { it.zone2InSec + it.zone2BelowSec + it.zone2AboveSec }
                            Stat("in zone", if (all > 0) "${(100.0 * inZ / all).roundToInt()}%" else "—", Modifier.weight(1f))
                        } else if (sessions.all { it.isRun || it.isBike }) {
                            Stat("miles", "%.1f".format(sessions.sumOf { it.totalMeters } / Units.METERS_PER_MILE), Modifier.weight(1f), color = Orange)
                            Stat("intervals", "%,d".format(sessions.sumOf { it.sets.size }), Modifier.weight(1f))
                        } else if (sessions.all { it.isRow }) {
                            Stat("m rowed", "%,d".format(sessions.sumOf { it.totalMeters }), Modifier.weight(1f), color = Orange)
                            Stat("intervals", "%,d".format(sessions.sumOf { it.sets.size }), Modifier.weight(1f))
                        } else {
                            Stat("slams", "%,d".format(sessions.sumOf { it.totalReps }), Modifier.weight(1f), color = Orange)
                            Stat("lb moved", "%,d".format(sessions.sumOf { it.totalReps * it.ballWeightLbs }), Modifier.weight(1f))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onTrends != null) Button(onClick = onTrends, modifier = Modifier.weight(1f)) { Text("See trends") }
                        OutlinedButton(onClick = {
                            val file = onExport()
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_SUBJECT, "Cardio Log ${title.lowercase()}")
                                putExtra(Intent.EXTRA_STREAM, uri)
                                clipData = ClipData.newRawUri(file.name, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(send, "Export workouts"))
                        }, modifier = Modifier.weight(1f)) { Text("Export") }
                    }
                    Text(
                        "Export shares every set as a spreadsheet file (CSV): email it to yourself or save it to Drive, " +
                            "then you can open it in Excel or share it with Claude.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(sessions, key = { it.id }) { s ->
            SectionCard(Modifier.clickable { onOpen(s) }) {
                Text(dayFmt.format(Date(s.startMillis)), fontWeight = FontWeight.SemiBold)
                Row {
                    Column(Modifier.weight(1f)) {
                        val tags = listOfNotNull(
                            if (s.isZone2) "ENDURANCE" else if (s.isRun) "WALK/RUN" else if (s.isBike) "BIKE" else if (s.isRow) "ROWING" else if (s.baseline) "BASELINE TEST" else "SLAM BALL",
                            if (s.isMachine && s.baseline) "BASELINE TEST" else null,
                            if (s.isLocked) "LOCKED" else null,
                        )
                        if (tags.isNotEmpty()) {
                            Text(tags.joinToString(" · "), color = Sky, fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        if (s.isZone2) {
                            Text(s.shape + (s.zone2Pct?.let { " · $it% in zone" } ?: ""))
                        } else if (s.isMachine) {
                            val pace = s.avgPace?.let { " · " + Units.paceText(s.activity, it) } ?: ""
                            Text("${Units.distance(s.activity, s.totalMeters)} · ${s.shape}$pace")
                        } else {
                            Text("${s.totalReps} slams · ${s.sets.size} × ${s.targetReps} · ${s.ballWeightLbs} lb")
                        }
                        val hr = if (s.avgHr > 0) " · avg ${s.avgHr} bpm · ${s.calories.roundToInt()} cal" else ""
                        Text("${mmss(s.durationSec)}$hr", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        s.rpe?.let {
                            Text("Felt $it/10 · ${effortLabel(it)}", style = MaterialTheme.typography.bodySmall,
                                color = effortColor(it), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    val target = s.sets.firstOrNull { it.targetHr > 0 }?.targetHr
                    val avg = target?.let { s.avgTimeToTarget(it) }
                    if (target != null && avg != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(mmss(avg.roundToInt()), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Sky)
                            Text("to $target", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
