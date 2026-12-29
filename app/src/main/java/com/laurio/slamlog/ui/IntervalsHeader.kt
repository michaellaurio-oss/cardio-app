package com.laurio.slamlog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.laurio.slamlog.data.Activity

/**
 * Top of the Intervals screens: the title, Back, and the machine choice (Rower · Walk/Run · Bike).
 * Each machine keeps its own screen, settings, baseline, history and trends; [onPick] switches between them.
 */
@Composable
fun IntervalsHeader(machine: Activity, onPick: (Activity) -> Unit, onBack: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("INTERVALS", fontSize = 28.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Rower", machine == Activity.ROW) { if (machine != Activity.ROW) onPick(Activity.ROW) }
            Choice("Walk/Run", machine == Activity.RUN) { if (machine != Activity.RUN) onPick(Activity.RUN) }
            Choice("Bike", machine == Activity.BIKE) { if (machine != Activity.BIKE) onPick(Activity.BIKE) }
        }
    }
}
