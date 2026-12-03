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
            Text("ZONE 2", fontSize = 28.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary,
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

        SectionCard {
            Label("Session")
            Stepper("Zone 2 time", mmss(s.zone2Sec),
                onMinus = { set { it.copy(zone2Sec = (it.zone2Sec - 5 * 60).coerceAtLeast(5 * 60)) } },
                onPlus = { set { it.copy(zone2Sec = (it.zone2Sec + 5 * 60).coerceAtMost(180 * 60)) } })
            Stepper("Warm-up", if (s.zone2WarmupSec == 0) "Off" else mmss(s.zone2WarmupSec),
                onMinus = { set { it.copy(zone2WarmupSec = (it.zone2WarmupSec - 60).coerceAtLeast(0)) } },
                onPlus = { set { it.copy(zone2WarmupSec = (it.zone2WarmupSec + 60).coerceAtMost(30 * 60)) } })
            Text(
                "After the warm-up, if your heart rate stays below ${s.zone2Low} or above ${s.zone2High} for 10 seconds, " +
                    "you hear two rising notes and \"Too low, speed up\", or two falling notes and \"Too high, slow down\", " +
                    "repeated every 30 seconds until you're back in the zone. \"Too low\" waits until you've first reached " +
                    "the zone (or 2 minutes), so the climb at the start doesn't set it off. Rowing, treadmill, bike: any " +
                    "steady exercise works.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text("START  ·  ${mmss(s.zone2Sec)} at ${s.zone2Low}–${s.zone2High}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        if (list.isNotEmpty()) {
            SectionCard {
                Label("Recent zone 2")
                list.take(6).forEach { z ->
                    Column(Modifier.fillMaxWidth().clickable { onOpen(z) }.padding(vertical = 4.dp)) {
                        Text("${z2Day.format(Date(z.startMillis))} · ${z.shape}", fontWeight = FontWeight.SemiBold)
                        val pct = z.zone2Pct?.let { "$it% in zone" } ?: "no heart rate"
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
