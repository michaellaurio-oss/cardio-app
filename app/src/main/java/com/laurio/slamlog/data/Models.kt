package com.laurio.slamlog.data

import org.json.JSONArray
import java.time.LocalDate
import java.time.Period
import org.json.JSONObject
import kotlin.math.roundToInt

/** Which kind of workout a session is. Stored by [key] in saved workouts. */
enum class Activity(val key: String) {
    SLAM("slam"), ROW("row"), RUN("run"), ZONE2("zone2"), BIKE("bike"),
    /** Outdoors with the phone's GPS: only ever an Endurance "machine", never a workout of its own. */
    OUTDOOR("outdoor");

    /**
     * Rowing, walk/run and bike are interval workouts on a machine (no reps, no mic). ZONE2 is the
     * Endurance workout (one steady session; the key stays "zone2" so saved workouts keep loading).
     */
    val isMachine: Boolean get() = this == ROW || this == RUN || this == BIKE

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: SLAM
    }
}

/** Distances and paces in each activity's own units: rowing in meters and /500 m, walk/run in miles and /mile. */
object Units {
    const val METERS_PER_MILE = 1609.344

    /** Meters per pace unit. */
    /** Walk/run and bike count in miles; rowing in meters. */
    fun miles(a: Activity?) = a == Activity.RUN || a == Activity.BIKE || a == Activity.OUTDOOR

    const val FEET_PER_METER = 3.28084

    fun feet(m: Number): String = "%,d ft".format((m.toDouble() * FEET_PER_METER).roundToInt())

    fun paceMeters(a: Activity) = if (miles(a)) METERS_PER_MILE else 500.0

    fun paceLabel(a: Activity) = if (miles(a)) "/mi" else "/500 m"

    fun distance(a: Activity, meters: Int): String =
        if (miles(a)) "%.2f mi".format(meters / METERS_PER_MILE) else "%,d m".format(meters)

    /**
     * How a pace (seconds per [paceMeters]) reads for [a]: the bike as an average speed ("15.2 mph"),
     * the others as time per unit ("8:20/mi", "2:05/500 m").
     */
    fun paceText(a: Activity, paceSec: Double): String =
        if (a == Activity.BIKE) "%.1f mph".format(3600 / paceSec)
        else paceSec.roundToInt().let { "%d:%02d".format(it / 60, it % 60) } + paceLabel(a)

    /** Spoken, e.g. "1.25 miles" or "500 meters". */
    fun spokenDistance(a: Activity, meters: Int): String {
        if (!miles(a)) return "$meters meters"
        val mi = "%.2f".format(java.util.Locale.US, meters / METERS_PER_MILE).trimEnd('0').trimEnd('.')
        return if (mi == "1") "1 mile" else "$mi miles"
    }
}

/**
 * A rowing or walk/run baseline test: the fixed workout that's repeated so recovery can be compared fairly.
 * Rowing uses [resistance]; walk/run uses the speeds and [inclineTenths]. [restSec] is the minimum rest (walk)
 * when [restUntilTarget], else the exact rest.
 */
data class MachineBaseline(
    val intervals: Int,
    val byTime: Boolean,
    val intervalSec: Int,
    val distanceM: Int,
    val resistance: Int = 0,
    val speedTenthsMph: Int = 0,
    val walkSpeedTenthsMph: Int = 0,
    val inclineTenths: Int = 0,
    val restUntilTarget: Boolean = true,
    val restSec: Int = 60,
    val targetHr: Int = 130,
    /** Warm-up before the first interval, seconds (0 = none). */
    val warmupSec: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("intervals", intervals).put("byTime", byTime).put("intervalSec", intervalSec).put("distanceM", distanceM)
        .put("resistance", resistance).put("speedTenthsMph", speedTenthsMph).put("walkSpeedTenthsMph", walkSpeedTenthsMph)
        .put("inclineTenths", inclineTenths).put("restUntilTarget", restUntilTarget).put("restSec", restSec)
        .put("targetHr", targetHr)
        .put("warmupSec", warmupSec)

    companion object {
        val ROW_DEFAULT = MachineBaseline(intervals = 8, byTime = false, intervalSec = 300, distanceM = 500, resistance = 5)
        val RUN_DEFAULT = MachineBaseline(intervals = 6, byTime = true, intervalSec = 120, distanceM = 402,
            speedTenthsMph = 60, walkSpeedTenthsMph = 30, inclineTenths = 10)
        /** Bike intervals: the workout set on the Bike screen, and the bike baseline test. */
        val BIKE_SETUP_DEFAULT = MachineBaseline(intervals = 6, byTime = true, intervalSec = 180, distanceM = 1609, resistance = 5)
        val BIKE_DEFAULT = MachineBaseline(intervals = 6, byTime = true, intervalSec = 180, distanceM = 1609, resistance = 5)

        fun fromJson(text: String?, fallback: MachineBaseline): MachineBaseline = try {
            val o = JSONObject(text ?: return fallback)
            MachineBaseline(
                intervals = o.optInt("intervals", fallback.intervals),
                byTime = o.optBoolean("byTime", fallback.byTime),
                intervalSec = o.optInt("intervalSec", fallback.intervalSec),
                distanceM = o.optInt("distanceM", fallback.distanceM),
                resistance = o.optInt("resistance", fallback.resistance),
                speedTenthsMph = o.optInt("speedTenthsMph", fallback.speedTenthsMph),
                walkSpeedTenthsMph = o.optInt("walkSpeedTenthsMph", fallback.walkSpeedTenthsMph),
                inclineTenths = o.optInt("inclineTenths", fallback.inclineTenths),
                restUntilTarget = o.optBoolean("restUntilTarget", fallback.restUntilTarget),
                restSec = o.optInt("restSec", fallback.restSec),
                targetHr = o.optInt("targetHr", fallback.targetHr),
                warmupSec = o.optInt("warmupSec", fallback.warmupSec),
            )
        } catch (_: Exception) {
            fallback
        }
    }
}

/** What the next workout looks like. */
data class WorkoutConfig(
    val sets: Int = 5,
    val targetReps: Int = 15,
    val restSec: Int = 60,
    val ballWeightLbs: Int = 20,
    val autoCount: Boolean = true,
    /** Rest until heart rate falls to the recovery target (then 5 s to go), instead of a fixed time. */
    val restUntilTarget: Boolean = false,
    /**
     * Rest-until-target mode: the shortest a rest can be. Rest lasts this long, or until HR reaches the
     * target, whichever is longer (also the rest used when there's no heart rate).
     */
    val minRestSec: Int = 60,
    /** Recovery target for this workout; 0 = use the training target in settings. Not saved. */
    val targetHr: Int = 0,
    /** Slam ball or rowing. Not saved (rowing's settings live in [UserSettings]). */
    val activity: Activity = Activity.SLAM,
    /** Rowing: meters per interval, and the resistance set on the rower. Not saved here. */
    val distanceM: Int = 0,
    val resistance: Int = 0,
    /** Rowing by time: seconds per interval (then [distanceM] is 0). */
    val intervalSec: Int = 0,
    /** Walk/run: treadmill speed (tenths of mph) and incline (tenths of %), as set. Not saved here. */
    val speedTenthsMph: Int = 0,
    val inclineTenths: Int = 0,
    /** Walk/run: walking speed between runs (tenths of mph). */
    val walkSpeedTenthsMph: Int = 0,
    /** Rowing / walk-run: warm-up before the first interval, seconds (0 = none). Not saved here. */
    val warmupSec: Int = 0,
    /** Zone 2: the heart rate limits for the alerts. Not saved here. */
    val zone2Low: Int = 0,
    val zone2High: Int = 0,
    /** Zone 2: how much the limits were raised for an elevated heart rate day (0 = normal). */
    val zone2ElevatedBpm: Int = 0,
    /** Zone 2: the machine it's done on (ROW, RUN or BIKE), whose data is recorded too; null = none. */
    val zone2Machine: Activity? = null,
    /** Endurance with the Free target: a plain clock, no zone alerts (zone time is still recorded). */
    val zone2Free: Boolean = false,
) {
    /**
     * Seconds after which an interval ends on the clock: the set time, or for walk/run by distance the time
     * the distance takes at the set speed (his treadmill has no Bluetooth). 0 = no clock end.
     */
    val clockEndSec: Int get() = when {
        intervalSec > 0 -> intervalSec
        activity == Activity.RUN && distanceM > 0 && speedTenthsMph > 0 ->
            (distanceM / (speedTenthsMph / 10.0 * Units.METERS_PER_MILE / 3600)).toInt().coerceAtLeast(1)
        else -> 0
    }
}

/** Personal details (for zones and calories) and app preferences. */
data class UserSettings(
    /** Birthday as yyyy-mm-dd; null until entered. Age is worked out from it every day. */
    val birthDate: String? = null,
    val weightLbs: Int = 180,
    val male: Boolean = true,
    /** 0 means "use 220 minus age". */
    val maxHrOverride: Int = 0,
    /** Slam detection sensitivity, 0 (only very loud slams) to 1 (very sensitive). */
    val sensitivity: Float = 0.5f,
    val voice: Boolean = true,
    /** Call out the rep count every N reps; 0 turns it off. */
    val callEvery: Int = 5,
    /** Short tick sound each time a rep is counted. */
    val repTick: Boolean = true,
    /** Heart rate to recover down to after each set ("time from last slam to 130"). */
    val recoveryTargetHr: Int = 130,
    /** Shockwave burst and shake on screen for every counted slam. */
    val slamEffects: Boolean = true,
    /** The fixed "baseline test" used to measure recovery fairly as training volume grows. */
    val baselineSets: Int = 10,
    val baselineReps: Int = 20,
    val baselineBallLbs: Int = 20,
    val baselineRestUntilTarget: Boolean = true,
    /** Baseline's own minimum rest (rest-until-target mode), separate from the Home screen's. */
    val baselineMinRestSec: Int = 60,
    /** Baseline's own recovery target, separate from training's [recoveryTargetHr]. */
    val baselineTargetHr: Int = 130,
    /** Klaxon when heart rate reaches [hrAlarmBpm] during a workout. Off by default. */
    val hrAlarm: Boolean = false,
    /** Alarm threshold; 0 = not chosen yet, use max heart rate. */
    val hrAlarmBpm: Int = 0,
    // ---- Rowing machine workout (set the same intervals on the rower's monitor) ----
    val rowIntervals: Int = 8,
    val rowDistanceM: Int = 500,
    /** Rowing intervals by time instead of distance, and the time each. */
    val rowByTime: Boolean = false,
    val rowIntervalSec: Int = 300,
    val rowResistance: Int = 5,
    val rowRestUntilTarget: Boolean = true,
    val rowMinRestSec: Int = 60,
    val rowRestSec: Int = 90,
    /** Rowing's own recovery target (first load: the slam ball training target). */
    val rowTargetHr: Int = 130,
    /** Warm-up before the first rowing interval, seconds (0 = off). */
    val rowWarmupSec: Int = 0,
    // ---- Walk/Run on a treadmill: run intervals, walking rest until HR recovers ----
    val runIntervals: Int = 6,
    val runByTime: Boolean = true,
    val runIntervalSec: Int = 120,
    /** Distance per interval in hundredths of a mile (25 = 0.25 mi). */
    val runDistanceHundredthsMi: Int = 25,
    /** Treadmill speed in tenths of mph (60 = 6.0) and incline in tenths of % (10 = 1.0%). */
    val runSpeedTenthsMph: Int = 60,
    /** Walking speed between runs, tenths of mph (30 = 3.0). */
    val runWalkSpeedTenthsMph: Int = 30,
    val runInclineTenths: Int = 10,
    val runRestUntilTarget: Boolean = true,
    val runMinRestSec: Int = 60,
    val runRestSec: Int = 90,
    val runTargetHr: Int = 130,
    /** Warm-up before the first run, seconds (0 = off). */
    val runWarmupSec: Int = 0,
    /** Baseline tests for rowing and walk/run (slam ball's are the baseline* fields above). */
    val rowBaseline: MachineBaseline = MachineBaseline.ROW_DEFAULT,
    val runBaseline: MachineBaseline = MachineBaseline.RUN_DEFAULT,
    // ---- Zone 2: one steady session, with alerts when heart rate leaves the zone ----
    /** Zone limits in bpm; 0 = from max heart rate (60% and 70%, the app's zone 2). */
    val zone2LowBpm: Int = 0,
    val zone2HighBpm: Int = 0,
    /** Length of the zone 2 part, seconds (after the warm-up). */
    val zone2Sec: Int = 45 * 60,
    /** Warm-up before the alerts start, seconds (0 = none). */
    val zone2WarmupSec: Int = 5 * 60,
    /** "Elevated heart rate today" (stress, poor sleep): raises both zone 2 limits by this many bpm. */
    val zone2ElevatedBpm: Int = 10,
    /** The day (epoch day) it was switched on; it only applies on that day. 0 = off. */
    val zone2ElevatedDay: Long = 0,
    /** Zone 2 machine: "none", "row" (rowing machine) or "run" (treadmill). */
    val zone2Machine: String = "none",
    /** Endurance target: false = Zone 2 (clock runs in the zone, alerts), true = Free (plain clock). */
    val zone2Free: Boolean = false,
    /** Endurance length: true = open-ended (no goal; tap Finish), false = the time goal [zone2Sec]. */
    val zone2Open: Boolean = false,
    /** Bike intervals (set on the Bike screen) and the bike baseline test. */
    val bikeSetup: MachineBaseline = MachineBaseline.BIKE_SETUP_DEFAULT,
    val bikeBaseline: MachineBaseline = MachineBaseline.BIKE_DEFAULT,
    /** The machine Intervals last showed: "row", "run" or "bike". */
    val intervalMachine: String = "row",
) {
    val birthday: LocalDate?
        get() = birthDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Age today, from the birthday. 40 is a placeholder until a birthday is entered. */
    val age: Int
        get() = birthday?.let { Period.between(it, LocalDate.now()).years.coerceIn(10, 110) } ?: DEFAULT_AGE

    val hasBirthday: Boolean get() = birthday != null

    /** Age-predicted max heart rate (220 − age), unless the user entered their real max. */
    val estimatedMaxHr: Int get() = 220 - age

    val maxHr: Int get() = if (maxHrOverride > 0) maxHrOverride else estimatedMaxHr

    fun machineBaseline(a: Activity): MachineBaseline = when (a) {
        Activity.RUN -> runBaseline
        Activity.BIKE -> bikeBaseline
        else -> rowBaseline
    }

    /** The recovery target a baseline test of [a] is timed to. */
    fun baselineTarget(a: Activity): Int = if (a == Activity.SLAM) baselineTargetHr else machineBaseline(a).targetHr

    /** Zone 2 limits in use: the ones entered, else 60%–70% of max heart rate. */
    val zone2Low: Int get() = if (zone2LowBpm > 0) zone2LowBpm else Math.ceil(maxHr * 0.6).toInt()
    val zone2High: Int get() = if (zone2HighBpm > 0) zone2HighBpm else (maxHr * 0.7).toInt()

    /** Elevated heart rate switched on for today; raise by [zone2Raise] (0 when off). */
    val zone2ElevatedToday: Boolean get() = zone2ElevatedDay == java.time.LocalDate.now().toEpochDay()
    val zone2Raise: Int get() = if (zone2ElevatedToday) zone2ElevatedBpm else 0
    /** The limits a zone 2 session started now would use. */
    val zone2LowNow: Int get() = zone2Low + zone2Raise
    val zone2HighNow: Int get() = zone2High + zone2Raise

    /** Heart rate that sets off the alarm. */
    val alarmBpm: Int get() = if (hrAlarmBpm > 0) hrAlarmBpm else maxHr

    companion object {
        const val DEFAULT_AGE = 40
    }
}

/** Averages for the first and second half of a workout's sets ([setsEach] sets in each half). */
data class HalfStats(
    val setsEach: Int,
    val setSec1: Double?, val setSec2: Double?,
    val toTarget1: Double?, val toTarget2: Double?,
    val avgHr1: Double?, val avgHr2: Double?,
)

data class SetResult(
    val number: Int,
    val reps: Int,
    val durationSec: Int,
    val avgHr: Int,
    val peakHr: Int,
    /** Beats per minute the heart rate dropped after the set; null if unknown. */
    val recoveryBpm: Int? = null,
    /** Over how many seconds the recovery was measured (60 when the rest was a minute or longer). */
    val recoverySec: Int = 0,
    /** The heart rate target that applied to this set. */
    val targetHr: Int = 0,
    /** Seconds from the last slam of the set until HR fell to [targetHr]; null if it didn't get there. */
    val timeToTargetSec: Int? = null,
    /** Rowing, read from the rower: meters actually rowed, strokes, average stroke rate and watts (0 = not read). */
    val meters: Int = 0,
    val strokes: Int = 0,
    val avgSpm: Double = 0.0,
    val avgWatts: Int = 0,
    /** Walk/run: average incline during the run, tenths of a percent (logged with Incline − / + mid-workout). */
    val inclineTenths: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("number", number)
        .put("reps", reps)
        .put("durationSec", durationSec)
        .put("avgHr", avgHr)
        .put("peakHr", peakHr)
        .put("recoveryBpm", recoveryBpm ?: JSONObject.NULL)
        .put("recoverySec", recoverySec)
        .put("targetHr", targetHr)
        .put("timeToTargetSec", timeToTargetSec ?: JSONObject.NULL)
        .put("meters", meters)
        .put("strokes", strokes)
        .put("avgSpm", avgSpm)
        .put("avgWatts", avgWatts)
        .put("inclineTenths", inclineTenths)

    companion object {
        fun fromJson(o: JSONObject) = SetResult(
            number = o.optInt("number"),
            reps = o.optInt("reps"),
            durationSec = o.optInt("durationSec"),
            avgHr = o.optInt("avgHr"),
            peakHr = o.optInt("peakHr"),
            recoveryBpm = if (o.isNull("recoveryBpm")) null else o.optInt("recoveryBpm"),
            recoverySec = o.optInt("recoverySec"),
            targetHr = o.optInt("targetHr"),
            timeToTargetSec = if (o.isNull("timeToTargetSec")) null else o.optInt("timeToTargetSec"),
            meters = o.optInt("meters", 0),
            strokes = o.optInt("strokes", 0),
            avgSpm = o.optDouble("avgSpm", 0.0),
            avgWatts = o.optInt("avgWatts", 0),
                inclineTenths = o.optInt("inclineTenths", 0),
        )
    }
}

data class Session(
    val id: Long,
    val startMillis: Long,
    val durationSec: Int,
    val ballWeightLbs: Int,
    val targetReps: Int,
    val sets: List<SetResult>,
    val avgHr: Int,
    val maxHr: Int,
    val calories: Double,
    /** Seconds spent in zones 0 (below zone 1) through 5. */
    val zoneSec: List<Int>,
    /** One heart rate reading per second; 0 where no reading was available. */
    val hrSamples: List<Int>,
    /** How hard the whole workout felt, 1 (easy) to 10 (all-out); null if not rated. */
    val rpe: Int? = null,
    /** True for a baseline test (always the same workout, so recovery can be compared fairly). */
    val baseline: Boolean = false,
    /** How many sets were planned; a baseline only counts if they were all done. */
    val plannedSets: Int = 0,
    val restUntilTarget: Boolean = false,
    /** Minimum rest in rest-until-target mode; 0 = not recorded (older workouts) or a timed rest. */
    val minRestSec: Int = 0,
    /** Locked workouts can't be deleted. null = not set: finished baseline tests are locked by default. */
    val locked: Boolean? = null,
    /** Slam ball (older saved workouts) or rowing. */
    val activity: Activity = Activity.SLAM,
    /** Rowing: meters per interval and the rower's resistance setting; 0 for slam ball. */
    val distanceM: Int = 0,
    val resistance: Int = 0,
    /** Rowing by time: seconds per interval (distanceM is then 0). */
    val intervalSec: Int = 0,
    /** Walk/run: treadmill speed (tenths of mph) and incline (tenths of %) as set; 0 = not set. */
    val speedTenthsMph: Int = 0,
    val inclineTenths: Int = 0,
    /** Walk/run: walking speed between runs (tenths of mph); 0 = not set. */
    val walkSpeedTenthsMph: Int = 0,
    /** Rowing / walk-run: warm-up before the first interval, seconds (0 = none). */
    val warmupSec: Int = 0,
    /** Zone 2: the limits used, and seconds in, below and above the zone after the warm-up (0 for other workouts). */
    val zone2LowBpm: Int = 0,
    val zone2HighBpm: Int = 0,
    val zone2InSec: Int = 0,
    val zone2BelowSec: Int = 0,
    val zone2AboveSec: Int = 0,
    /** Zone 2: bpm the zone was raised for an elevated heart rate day (0 = normal). */
    val zone2ElevatedBpm: Int = 0,
    /** Zone 2: machine used, "row", "run" (treadmill) or "none"; "" for other workouts. */
    val zone2Machine: String = "",
    /** Endurance with the Free target (no zone alerts). Old sessions: false. */
    val zone2Free: Boolean = false,
    /** Outdoors (GPS): meters climbed and descended, seconds moving, elevation every 10 s (m), and its source. */
    val climbM: Int = 0,
    val descentM: Int = 0,
    val movingSec: Int = 0,
    val elevSamples: List<Int> = emptyList(),
    /** "baro" (barometer) or "gps"; "" when not outdoors. */
    val elevSource: String = "",
) {
    val totalReps: Int get() = sets.sumOf { it.reps }

    val isRow: Boolean get() = activity == Activity.ROW
    val isRun: Boolean get() = activity == Activity.RUN
    val isBike: Boolean get() = activity == Activity.BIKE
    val isZone2: Boolean get() = activity == Activity.ZONE2

    /** Zone 2 on a machine: which one (its units for distance and pace); null otherwise. */
    val zone2On: Activity? get() = if (!isZone2) null else when (zone2Machine) {
        "row" -> Activity.ROW; "run" -> Activity.RUN; "bike" -> Activity.BIKE; "outdoor" -> Activity.OUTDOOR; else -> null
    }

    /** Zone 2 on a machine: meters covered from first reaching the zone, and pace per unit; null without them. */
    val zone2Meters: Int? get() = sets.sumOf { it.meters }.takeIf { zone2On != null && it > 0 }
    val zone2Pace: Double? get() {
        val m = zone2Meters ?: return null
        val t = sets.sumOf { it.durationSec }
        return if (t > 0) t * Units.paceMeters(zone2On!!) / m else null
    }

    /** Zone 2: share of the timed part (with a heart rate reading) spent inside the zone, 0–100; null without readings. */
    val zone2Pct: Int? get() {
        val total = zone2InSec + zone2BelowSec + zone2AboveSec
        return if (isZone2 && total > 0) (100.0 * zone2InSec / total).roundToInt() else null
    }

    /** Rowing or walk/run: interval workouts on a machine. */
    val isMachine: Boolean get() = activity.isMachine

    /** Machine workouts: meters covered (as read from the machine, else intervals × planned distance). */
    val totalMeters: Int get() = if (isMachine) sets.sumOf { if (it.meters > 0) it.meters else distanceM } else 0

    /** An interval's pace in seconds per unit (500 m rowing, mile walk/run); null without a distance or time. */
    fun pace(set: SetResult): Double? {
        val m = if (set.meters > 0) set.meters else distanceM
        return if (isMachine && m > 0 && set.durationSec > 0) set.durationSec * Units.paceMeters(activity) / m else null
    }

    /** "/500 m" or "/mi". */
    val paceUnit: String get() = Units.paceLabel(activity)

    /** Rowing: averages over intervals that were read from the rower; null if none were. */
    val avgSpm: Double? get() = sets.map { it.avgSpm }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()
    val avgWatts: Double? get() = sets.map { it.avgWatts }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()

    /** Average pace over the intervals (per 500 m rowing, per mile walk/run). */
    val avgPace: Double?
        get() = sets.mapNotNull { pace(it) }.takeIf { it.isNotEmpty() }?.average()

    /** A finished set (all reps done) or, for machine workouts, any timed interval. */
    private fun finishedSet(it: SetResult) =
        it.durationSec > 0 && (isMachine || (it.reps > 0 && (targetReps == 0 || it.reps >= targetReps)))

    /** Whether the workout is protected from deletion (explicit choice, else finished baselines). */
    val isLocked: Boolean get() = locked ?: (baseline && completed)

    /** Sets measured against this heart rate target. */
    fun setsWithTarget(target: Int) = sets.filter { it.targetHr == target }

    /** Average seconds from last slam to [target], over the sets that got there; null if none did. */
    fun avgTimeToTarget(target: Int): Double? =
        setsWithTarget(target).mapNotNull { it.timeToTargetSec }.takeIf { it.isNotEmpty() }?.average()

    /** Every planned set was done (or the plan is unknown). */
    val completed: Boolean get() = plannedSets == 0 || sets.size >= plannedSets

    /** Short description like "10 × 20 · 20 lb", or for rowing "8 × 500 m · resistance 5". */
    val shape: String get() {
        val n = if (plannedSets > 0) plannedSets else sets.size
        val each = if (intervalSec > 0) "%d:%02d".format(intervalSec / 60, intervalSec % 60) else Units.distance(activity, distanceM)
        return when (activity) {
            Activity.ROW, Activity.BIKE -> "$n × $each" + (if (resistance > 0) " · resistance $resistance" else "")
            Activity.RUN -> "$n × $each" + (if (speedTenthsMph > 0) " · run %.1f".format(speedTenthsMph / 10.0) else "") +
                (if (walkSpeedTenthsMph > 0) " / walk %.1f".format(walkSpeedTenthsMph / 10.0) else "") +
                (if (speedTenthsMph > 0) " mph" else "") +
                (if (inclineTenths > 0) " · %.1f%% incline".format(inclineTenths / 10.0) else "")
            Activity.SLAM, Activity.OUTDOOR -> "$n × $targetReps · $ballWeightLbs lb"
            Activity.ZONE2 -> (if (intervalSec > 0) "%d:%02d".format(intervalSec / 60, intervalSec % 60)
                else sets.sumOf { it.durationSec }.let { "%d:%02d open".format(it / 60, it % 60) }) +
                (if (zone2Free) " · free" else if (zone2LowBpm > 0) " · $zone2LowBpm–$zone2HighBpm bpm" else "") +
                (if (zone2ElevatedBpm > 0) " · elevated +$zone2ElevatedBpm" else "") +
                (when (zone2Machine) { "row" -> " · rower"; "run" -> " · treadmill"; "bike" -> " · bike"; "outdoor" -> " · outdoors"; else -> "" })
        } + if (warmupSec > 0) " · %d:%02d warm-up".format(warmupSec / 60, warmupSec % 60) else ""
    }

    /** Finished sets (all reps done) with a duration: the ones that show how long a set takes. */
    val timedSets: List<SetResult>
        get() = sets.filter { finishedSet(it) }

    /** Average seconds to finish a set (finished sets only); null if none. */
    val avgSetSec: Double?
        get() = timedSets.map { it.durationSec }.takeIf { it.isNotEmpty() }?.average()

    /**
     * First half vs second half of the sets (the middle set is left out when the count is odd),
     * to show how much slower sets and recovery get as the workout goes on. Null below 2 sets.
     */
    fun halves(target: Int): HalfStats? {
        val n = sets.size / 2
        if (n == 0) return null
        val first = sets.take(n)
        val second = sets.takeLast(n)
        fun setSec(l: List<SetResult>) = l.filter { finishedSet(it) }
            .map { it.durationSec }.takeIf { it.isNotEmpty() }?.average()
        fun toTarget(l: List<SetResult>) = l.filter { it.targetHr == target && target > 0 }
            .mapNotNull { it.timeToTargetSec }.takeIf { it.isNotEmpty() }?.average()
        fun hr(l: List<SetResult>) = l.map { it.avgHr }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()
        return HalfStats(n, setSec(first), setSec(second), toTarget(first), toTarget(second), hr(first), hr(second))
    }

    val avgRecoveryBpm: Double?
        get() = sets.mapNotNull { it.recoveryBpm }.takeIf { it.isNotEmpty() }?.average()

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("startMillis", startMillis)
        .put("durationSec", durationSec)
        .put("ballWeightLbs", ballWeightLbs)
        .put("targetReps", targetReps)
        .put("sets", JSONArray().apply { sets.forEach { put(it.toJson()) } })
        .put("avgHr", avgHr)
        .put("maxHr", maxHr)
        .put("calories", calories)
        .put("zoneSec", JSONArray(zoneSec))
        .put("hrSamples", JSONArray(hrSamples))
        .put("rpe", rpe ?: JSONObject.NULL)
        .put("baseline", baseline)
        .put("plannedSets", plannedSets)
        .put("restUntilTarget", restUntilTarget)
        .put("minRestSec", minRestSec)
        .put("locked", locked ?: JSONObject.NULL)
        .put("activity", activity.key)
        .put("distanceM", distanceM)
        .put("resistance", resistance)
        .put("intervalSec", intervalSec)
        .put("speedTenthsMph", speedTenthsMph)
        .put("inclineTenths", inclineTenths)
        .put("walkSpeedTenthsMph", walkSpeedTenthsMph)
        .put("warmupSec", warmupSec)
        .put("zone2LowBpm", zone2LowBpm)
        .put("zone2HighBpm", zone2HighBpm)
        .put("zone2InSec", zone2InSec)
        .put("zone2BelowSec", zone2BelowSec)
        .put("zone2AboveSec", zone2AboveSec)
        .put("zone2ElevatedBpm", zone2ElevatedBpm)
        .put("zone2Machine", zone2Machine)
        .put("zone2Free", zone2Free)
        .put("climbM", climbM).put("descentM", descentM).put("movingSec", movingSec)
        .put("elevSamples", JSONArray(elevSamples)).put("elevSource", elevSource)

    companion object {
        fun fromJson(o: JSONObject): Session {
            val setsArr = o.optJSONArray("sets") ?: JSONArray()
            val zones = o.optJSONArray("zoneSec") ?: JSONArray()
            val samples = o.optJSONArray("hrSamples") ?: JSONArray()
            return Session(
                id = o.optLong("id"),
                startMillis = o.optLong("startMillis"),
                durationSec = o.optInt("durationSec"),
                ballWeightLbs = o.optInt("ballWeightLbs"),
                targetReps = o.optInt("targetReps"),
                sets = (0 until setsArr.length()).map { SetResult.fromJson(setsArr.getJSONObject(it)) },
                avgHr = o.optInt("avgHr"),
                maxHr = o.optInt("maxHr"),
                calories = o.optDouble("calories", 0.0),
                zoneSec = List(6) { i -> if (i < zones.length()) zones.optInt(i) else 0 },
                hrSamples = (0 until samples.length()).map { samples.optInt(it) },
                rpe = optIntOrNull(o, "rpe"),
                baseline = o.optBoolean("baseline", false),
                plannedSets = o.optInt("plannedSets", 0),
                restUntilTarget = o.optBoolean("restUntilTarget", false),
                minRestSec = o.optInt("minRestSec", 0),
                locked = if (o.has("locked") && !o.isNull("locked")) o.optBoolean("locked") else null,
                activity = Activity.of(o.optString("activity", "slam")),
                distanceM = o.optInt("distanceM", 0),
                resistance = o.optInt("resistance", 0),
                intervalSec = o.optInt("intervalSec", 0),
                speedTenthsMph = o.optInt("speedTenthsMph", 0),
                inclineTenths = o.optInt("inclineTenths", 0),
                walkSpeedTenthsMph = o.optInt("walkSpeedTenthsMph", 0),
                warmupSec = o.optInt("warmupSec", 0),
                zone2LowBpm = o.optInt("zone2LowBpm", 0),
                zone2HighBpm = o.optInt("zone2HighBpm", 0),
                zone2InSec = o.optInt("zone2InSec", 0),
                zone2BelowSec = o.optInt("zone2BelowSec", 0),
                zone2AboveSec = o.optInt("zone2AboveSec", 0),
                zone2ElevatedBpm = o.optInt("zone2ElevatedBpm", 0),
                // Zone 2 workouts from before the machine choice were done on the treadmill (Michael's call).
                zone2Machine = o.optString("zone2Machine", "").ifEmpty { if (o.optString("activity") == "zone2") "run" else "" },
                zone2Free = o.optBoolean("zone2Free", false),
                climbM = o.optInt("climbM", 0),
                descentM = o.optInt("descentM", 0),
                movingSec = o.optInt("movingSec", 0),
                elevSamples = o.optJSONArray("elevSamples")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList(),
                elevSource = o.optString("elevSource", ""),
            )
        }
    }
}

/** A whole number from JSON, or null when the key is missing or null. */
internal fun optIntOrNull(o: JSONObject, key: String): Int? =
    if (o.has(key) && !o.isNull(key)) o.optInt(key) else null
