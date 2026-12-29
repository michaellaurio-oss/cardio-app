package com.laurio.slamlog.workout

import com.laurio.slamlog.data.Activity
import com.laurio.slamlog.data.MachineBaseline
import com.laurio.slamlog.data.Session
import com.laurio.slamlog.data.Units
import com.laurio.slamlog.data.UserSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** The answer to "Is my recovery improving?" */
data class Verdict(val headline: String, val detail: String, val improving: Boolean?)

/** Time to target at one reps-per-set level, first workout vs latest. */
data class RepLevel(val reps: Int, val workouts: Int, val first: Double, val latest: Double, val best: Double)

object Progress {
    private val day = SimpleDateFormat("MMM d", Locale.US)

    /**
     * Finished baseline tests that match today's baseline definition (sets, reps, ball weight,
     * rest mode, minimum rest) and have a time to the baseline target, oldest first. Only these are compared with each other.
     */
    fun baselines(sessions: List<Session>, s: UserSettings, activity: Activity = Activity.SLAM): List<Session> = sessions
        .filter { it.activity == activity && it.baseline && whyNotCompared(it, s) == null }
        .sortedBy { it.startMillis }

    /**
     * Why a baseline test isn't in the comparison (it doesn't match the current baseline settings),
     * or null if it is. Workouts saved before the minimum rest was recorded (0) are allowed.
     */
    fun whyNotCompared(t: Session, s: UserSettings): String? =
        if (t.isMachine) whyMachineNotCompared(t, s.machineBaseline(t.activity)) else when {
        !t.completed -> "not every set was finished"
        t.targetReps != s.baselineReps -> "${t.targetReps} reps per set (baseline is ${s.baselineReps})"
        t.ballWeightLbs != s.baselineBallLbs -> "${t.ballWeightLbs} lb ball (baseline is ${s.baselineBallLbs} lb)"
        t.plannedSets != 0 && t.plannedSets != s.baselineSets -> "${t.plannedSets} sets (baseline is ${s.baselineSets})"
        t.restUntilTarget != s.baselineRestUntilTarget -> "a different rest mode"
        s.baselineRestUntilTarget && t.minRestSec != 0 && t.minRestSec != s.baselineMinRestSec ->
            "${mmss(t.minRestSec)} minimum rest (baseline is ${mmss(s.baselineMinRestSec)})"
        t.avgTimeToTarget(s.baselineTargetHr) == null -> "no time to ${s.baselineTargetHr} (timed to a different target, or HR never got there)"
        else -> null
    }

    /** The rowing / walk-run version: same intervals, machine settings and rest as the baseline definition. */
    private fun whyMachineNotCompared(t: Session, b: MachineBaseline): String? {
        fun mph(tenths: Int) = "%.1f mph".format(Locale.US, tenths / 10.0)
        val bEach = if (b.byTime) mmss(b.intervalSec) else Units.distance(t.activity, b.distanceM)
        return when {
            !t.completed -> "not every interval was finished"
            t.plannedSets != 0 && t.plannedSets != b.intervals -> "${t.plannedSets} intervals (baseline is ${b.intervals})"
            b.byTime && t.intervalSec != b.intervalSec ->
                "${if (t.intervalSec > 0) mmss(t.intervalSec) else Units.distance(t.activity, t.distanceM)} intervals (baseline is $bEach)"
            !b.byTime && (t.intervalSec > 0 || kotlin.math.abs(t.distanceM - b.distanceM) > 2) ->
                "${if (t.intervalSec > 0) mmss(t.intervalSec) else Units.distance(t.activity, t.distanceM)} intervals (baseline is $bEach)"
            (t.isRow || t.isBike) && t.resistance != b.resistance -> "resistance ${t.resistance} (baseline is ${b.resistance})"
            t.isRun && t.speedTenthsMph != b.speedTenthsMph -> "run at ${mph(t.speedTenthsMph)} (baseline is ${mph(b.speedTenthsMph)})"
            t.isRun && t.walkSpeedTenthsMph != b.walkSpeedTenthsMph -> "walk at ${mph(t.walkSpeedTenthsMph)} (baseline is ${mph(b.walkSpeedTenthsMph)})"
            t.isRun && t.inclineTenths != b.inclineTenths -> "a different incline"
            t.warmupSec != b.warmupSec ->
                "${if (t.warmupSec > 0) "${mmss(t.warmupSec)} warm-up" else "no warm-up"} (baseline: ${if (b.warmupSec > 0) mmss(b.warmupSec) else "none"})"
            t.restUntilTarget != b.restUntilTarget -> "a different rest mode"
            b.restUntilTarget && t.minRestSec != b.restSec -> "${mmss(t.minRestSec)} minimum rest (baseline is ${mmss(b.restSec)})"
            t.avgTimeToTarget(b.targetHr) == null -> "no time to ${b.targetHr} (timed to a different target, or HR never got there)"
            else -> null
        }
    }

    /** Baseline tests left out of the comparison, each with the reason, newest first. */
    fun excludedBaselines(sessions: List<Session>, s: UserSettings, activity: Activity = Activity.SLAM): List<Pair<Session, String>> = sessions
        .filter { it.baseline && it.activity == activity }
        .mapNotNull { t -> whyNotCompared(t, s)?.let { t to it } }
        .sortedByDescending { it.first.startMillis }

    /**
     * Compares recent baseline tests with early ones. With 4 or more tests it averages the first two
     * and the last two, so one off day (poor sleep, caffeine, heat) can't flip the answer; with 2 or 3
     * it compares the first and the latest. Differences under 3 seconds or 5% count as "about the same".
     */
    fun verdict(baselines: List<Session>, target: Int, activity: Activity = Activity.SLAM): Verdict {
        if (baselines.isEmpty()) {
            return Verdict(
                "No baseline test yet",
                (if (activity == Activity.SLAM) "Tap BASELINE on the Slam Ball screen to run one. " else "Tap START BASELINE to run one. ") +
                    "It's the same workout every time, so it's a fair yardstick. Repeat it every couple of weeks.",
                null,
            )
        }
        if (baselines.size == 1) {
            val f = baselines.first().avgTimeToTarget(target)!!
            return Verdict(
                "First baseline: ${mmss(f.roundToInt())} to $target",
                "Do another baseline test in a week or two to see how it changes.",
                null,
            )
        }
        val n = if (baselines.size >= 4) 2 else 1
        val early = baselines.take(n)
        val recent = baselines.takeLast(n)
        val f = early.map { it.avgTimeToTarget(target)!! }.average()
        val l = recent.map { it.avgTimeToTarget(target)!! }.average()
        val diff = f - l // positive = faster now
        val pct = if (f > 0) diff / f * 100 else 0.0
        val improving = when {
            diff >= 3 && pct >= 5 -> true
            diff <= -3 && pct <= -5 -> false
            else -> null
        }
        val headline = when (improving) {
            true -> "Yes, your recovery is improving"
            false -> "Recovery is slower than when you started"
            null -> "About the same so far"
        }
        fun dates(list: List<Session>) = list.joinToString(" & ") { day.format(Date(it.startMillis)) }
        val detail = buildString {
            append("Average time from ${if (activity == Activity.SLAM) "last slam" else "the end of each interval"} to $target: ")
            if (n == 1) {
                append("${mmss(f.roundToInt())} on ${dates(early)} → ${mmss(l.roundToInt())} on ${dates(recent)}")
            } else {
                append("${mmss(f.roundToInt())} (first two tests, ${dates(early)}) → ")
                append("${mmss(l.roundToInt())} (last two, ${dates(recent)})")
            }
            if (improving != null) {
                append(" (${abs(diff).roundToInt()} s ${if (diff > 0) "faster" else "slower"}, ${abs(pct).roundToInt()}%)")
            }
            append(". ")
            val r1 = early.mapNotNull { it.avgRecoveryBpm }.takeIf { it.isNotEmpty() }?.average()
            val r2 = recent.mapNotNull { it.avgRecoveryBpm }.takeIf { it.isNotEmpty() }?.average()
            if (r1 != null && r2 != null) {
                append("First-minute heart rate drop: ${r1.roundToInt()} → ${r2.roundToInt()} bpm. ")
            }
            append("Based on ${baselines.size} baseline tests.")
        }
        return Verdict(headline, detail, improving)
    }

    /** Average set time grouped by reps per set (a 20-rep set only compared with 20-rep sets). */
    fun setTimeByReps(sessions: List<Session>): List<RepLevel> = sessions
        .filter { it.avgSetSec != null }
        .groupBy { it.targetReps }
        .map { (reps, list) ->
            val sorted = list.sortedBy { it.startMillis }
            val times = sorted.map { it.avgSetSec!! }
            RepLevel(reps, sorted.size, times.first(), times.last(), times.min())
        }
        .sortedBy { it.reps }

    /** Time to target grouped by reps per set, so 20-rep workouts are only compared with 20-rep workouts. */
    fun byReps(sessions: List<Session>, target: Int): List<RepLevel> = sessions
        .filter { it.avgTimeToTarget(target) != null }
        .groupBy { it.targetReps }
        .map { (reps, list) ->
            val sorted = list.sortedBy { it.startMillis }
            val times = sorted.map { it.avgTimeToTarget(target)!! }
            RepLevel(reps, sorted.size, times.first(), times.last(), times.min())
        }
        .sortedBy { it.reps }
}

/** All workouts as CSV, one row per set, for a spreadsheet (or to share with Claude). */
fun buildCsv(sessions: List<Session>): String {
    val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    val sb = StringBuilder()
    sb.append("date,baseline,planned_sets,reps_per_set,ball_lb,rest_until_target,felt_1_to_10,")
    sb.append("set,reps,set_seconds,avg_hr,peak_hr,hr_drop_1min,target_hr,seconds_last_slam_to_target,")
    sb.append("activity,meters,row_resistance,pace_sec_per_500m_row_or_mile_run,row_strokes,row_avg_spm,avg_watts,interval_sec,")
    sb.append("run_speed_mph,run_incline_pct,walk_speed_mph,warmup_sec,")
    sb.append("zone2_low_bpm,zone2_high_bpm,zone2_in_sec,zone2_below_sec,zone2_above_sec,zone2_elevated_bpm,interval_incline_pct,zone2_machine,endurance_free,climb_m,descent_m,moving_sec\n")
    sessions.sortedBy { it.startMillis }.forEach { s ->
        s.sets.forEach { set ->
            sb.append(stamp.format(Date(s.startMillis))).append(',')
            sb.append(if (s.baseline) "yes" else "no").append(',')
            sb.append(if (s.plannedSets > 0) s.plannedSets else s.sets.size).append(',')
            sb.append(s.targetReps).append(',')
            sb.append(s.ballWeightLbs).append(',')
            sb.append(if (s.restUntilTarget) "yes" else "no").append(',')
            sb.append(s.rpe ?: "").append(',')
            sb.append(set.number).append(',')
            sb.append(set.reps).append(',')
            sb.append(set.durationSec).append(',')
            sb.append(if (set.avgHr > 0) set.avgHr else "").append(',')
            sb.append(if (set.peakHr > 0) set.peakHr else "").append(',')
            sb.append(set.recoveryBpm ?: "").append(',')
            sb.append(if (set.targetHr > 0) set.targetHr else "").append(',')
            sb.append(set.timeToTargetSec ?: "").append(',')
            sb.append(s.activity.key).append(',')
            sb.append(if (s.isMachine) (if (set.meters > 0) set.meters else s.distanceM).takeIf { it > 0 } ?: ""
                else if (s.isZone2 && set.meters > 0) set.meters else "").append(',')
            sb.append(if ((s.isRow || s.isBike) && s.resistance > 0) s.resistance else "").append(',')
            sb.append((s.pace(set) ?: s.zone2Pace)?.let { "%.1f".format(Locale.US, it) } ?: "").append(',')
            sb.append(if (set.strokes > 0) set.strokes else "").append(',')
            sb.append(if (set.avgSpm > 0) "%.1f".format(Locale.US, set.avgSpm) else "").append(',')
            sb.append(if (set.avgWatts > 0) set.avgWatts else "").append(',')
            sb.append(if (s.isMachine && s.intervalSec > 0) s.intervalSec else "").append(',')
            sb.append(if (s.isRun && s.speedTenthsMph > 0) "%.1f".format(Locale.US, s.speedTenthsMph / 10.0) else "").append(',')
            sb.append(if (s.isRun) "%.1f".format(Locale.US, s.inclineTenths / 10.0) else "").append(',')
            sb.append(if (s.isRun && s.walkSpeedTenthsMph > 0) "%.1f".format(Locale.US, s.walkSpeedTenthsMph / 10.0) else "").append(',')
            sb.append(if (s.warmupSec > 0) s.warmupSec else "").append(',')
            if (s.isZone2) {
                sb.append(s.zone2LowBpm).append(',').append(s.zone2HighBpm).append(',').append(s.zone2InSec).append(',')
                sb.append(s.zone2BelowSec).append(',').append(s.zone2AboveSec).append(',')
                sb.append(if (s.zone2ElevatedBpm > 0) s.zone2ElevatedBpm else "").append(',')
            } else sb.append(",,,,,")
            sb.append(if (s.isRun || s.zone2On == Activity.RUN) "%.1f".format(Locale.US, set.inclineTenths / 10.0) else "").append(',')
            sb.append(if (s.isZone2) s.zone2Machine else "").append(',')
            sb.append(if (s.isZone2 && s.zone2Free) "yes" else "").append(',')
            val out = s.zone2On == Activity.OUTDOOR
            sb.append(if (out) s.climbM else "").append(',').append(if (out) s.descentM else "").append(',')
            sb.append(if (out) s.movingSec else "").append('\n')
        }
    }
    return sb.toString()
}
