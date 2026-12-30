package com.laurio.slamlog.workout

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.laurio.slamlog.audio.SlamDetector
import com.laurio.slamlog.audio.Speaker
import com.laurio.slamlog.ble.HeartRateManager
import com.laurio.slamlog.ble.RowerData
import com.laurio.slamlog.ble.RowerManager
import com.laurio.slamlog.ble.RowerProbe
import com.laurio.slamlog.data.Activity
import com.laurio.slamlog.data.MachineBaseline
import com.laurio.slamlog.data.Session
import com.laurio.slamlog.data.Units
import com.laurio.slamlog.data.SessionStore
import com.laurio.slamlog.data.SetResult
import com.laurio.slamlog.data.SettingsStore
import com.laurio.slamlog.data.UserSettings
import com.laurio.slamlog.data.WorkoutConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** WARMUP: optional, rowing and walk/run only, between GET_READY and the first interval. */
enum class Phase { IDLE, GET_READY, WARMUP, WORK, REST, RECOVERY, DONE }

data class WorkoutUi(
    val phase: Phase = Phase.IDLE,
    val setNumber: Int = 0,
    val totalSets: Int = 0,
    val reps: Int = 0,
    val targetReps: Int = 0,
    /** Countdown for get-ready, rest and the final recovery check. */
    val secondsLeft: Int = 0,
    val elapsedSec: Int = 0,
    val setElapsedSec: Int = 0,
    val calories: Double = 0.0,
    val completedSets: List<SetResult> = emptyList(),
    /** How far heart rate has dropped since the set ended (during rest). */
    val recoveryNow: Int? = null,
    /** During rest: seconds since the last slam of the set. */
    val sinceSlamSec: Int = 0,
    /** HR target for this rest, and how long it took to reach it (null = not yet). */
    val targetHr: Int = 0,
    val timeToTarget: Int? = null,
    /** Rest-until-target mode: the rest clock is paused until HR reaches the target. */
    val holding: Boolean = false,
    val baseline: Boolean = false,
    /** Rowing: intervals end with the "Interval done" button instead of reps. */
    /** Rowing or walk/run: intervals end by distance, time or the button instead of reps. */
    val machine: Boolean = false,
    val activity: Activity = Activity.SLAM,
    /** Walk/run: live treadmill speed in mph. */
    val speedMph: Double? = null,
    /** Walk/run: the incline now, tenths of a percent (changed with Incline − / +). */
    val inclineTenths: Int = 0,
    /** The machine whose data is shown: the workout's own (rowing, walk/run) or zone 2's chosen one; null = none. */
    val feed: Activity? = null,
    val distanceM: Int = 0,
    val resistance: Int = 0,
    /** Rowing by time: seconds per interval (0 = by distance). */
    val intervalSec: Int = 0,
    /** Rowing with the rower connected: meters this interval, and live stroke rate, pace and watts. */
    val rowMeters: Int = 0,
    val rowLive: Boolean = false,
    /** Rowing: the rower was connected during this workout and the Bluetooth link has dropped. */
    val rowerLost: Boolean = false,
    val spm: Double? = null,
    val paceSec: Int? = null,
    val watts: Int? = null,
    /** Zone 2: the limits, seconds in / below / above the zone so far, and where heart rate is (-1 low, 0 in, 1 high). */
    val zone2Low: Int = 0,
    val zone2High: Int = 0,
    val zone2InSec: Int = 0,
    val zone2OutSec: Int = 0,
    val zone2Side: Int? = null,
    /** Zone 2: heart rate hasn't reached the zone yet, so the timer hasn't started. */
    val zone2Waiting: Boolean = false,
    /** Zone 2: bpm the zone is raised for an elevated heart rate day (changeable mid-workout). */
    val zone2Raise: Int = 0,
    /** Endurance with the Free target: plain clock, no zone alerts. */
    val zone2Free: Boolean = false,
    /** Max heart rate, for showing the zone during a Free endurance session. */
    val maxHr: Int = 0,
    /** Outdoors: meters climbed so far, and whether GPS has a good fix. */
    val climbM: Int = 0,
    val gpsFix: Boolean = false,
) {
    val zone2: Boolean get() = activity == Activity.ZONE2
}

class WorkoutViewModel(app: Application) : AndroidViewModel(app) {
    private val settingsStore = SettingsStore(app)
    private val sessionStore = SessionStore(app)
    private val main = Handler(Looper.getMainLooper())

    private val _settings = MutableStateFlow(settingsStore.loadSettings())
    val settings: StateFlow<UserSettings> = _settings

    private val _config = MutableStateFlow(settingsStore.loadConfig())
    val config: StateFlow<WorkoutConfig> = _config

    val hr = HeartRateManager(app, settingsStore)
    /** Rower test (Rowing screen): what the rower's monitor offers over Bluetooth. */
    val rower = RowerProbe(app)
    /** The rowing machine itself (FTMS): ends intervals at their distance and records pace, strokes, watts. */
    val rowMachine = RowerManager(app, settingsStore)
    /** The treadmill (FTMS Treadmill Data): speed, distance; ends distance intervals by itself. */
    val treadmill = RowerManager(app, settingsStore, RowerManager.Kind.TREADMILL)
    /** Exercise bike (YOSUDA): FTMS Indoor Bike Data, its own saved address. */
    val bike = RowerManager(app, settingsStore, RowerManager.Kind.BIKE)
    /** Outdoors: the phone's GPS and barometer (Endurance → Outdoor). */
    val outdoor = com.laurio.slamlog.gps.OutdoorTracker(app)
    /** Outdoors: seconds moving, and elevation every 10 s, from when the session starts counting. */
    private var movingSec = 0
    private val elevSamples = mutableListOf<Int>()
    private var outdoorSec = 0

    /** The machine the current workout uses. */
    private val activeMachine: RowerManager get() = managerFor(feed)

    private fun managerFor(a: Activity?): RowerManager = when (a) {
        Activity.RUN -> treadmill
        Activity.BIKE -> bike
        else -> rowMachine
    }

    /** Which machine's data this workout records: rowing / walk-run themselves, or zone 2's chosen machine. */
    private val feed: Activity? get() = when {
        cfg.activity.isMachine -> cfg.activity
        cfg.activity == Activity.ZONE2 -> cfg.zone2Machine
        else -> null
    }

    private fun machineConnected() =
        if (feed == Activity.OUTDOOR) outdoor.state.value == com.laurio.slamlog.gps.OutdoorTracker.State.FIX
        else activeMachine.state.value == RowerManager.State.CONNECTED

    /** Where the Incline − / + row starts: the set incline for walk/run, 3% for Endurance on the treadmill (Michael's usual). */
    private fun startIncline() = when {
        cfg.activity == Activity.RUN -> cfg.inclineTenths
        cfg.activity == Activity.ZONE2 && cfg.zone2Machine == Activity.RUN -> 30
        else -> 0
    }

    /** Leaving the Endurance screen: switch GPS off unless a workout is using it. */
    fun stopOutdoorIfIdle() {
        if (_ui.value.phase == Phase.IDLE || _ui.value.phase == Phase.DONE) outdoor.stop()
    }
    private val speaker = Speaker(app).also { it.voiceEnabled = _settings.value.voice }
    private val detector = SlamDetector(
        onSlam = { main.post { onSlam() } },
        isSuppressed = { speaker.isBusy() },
    )
    val micLevel: StateFlow<Float> = detector.level

    private val _ui = MutableStateFlow(WorkoutUi())
    val ui: StateFlow<WorkoutUi> = _ui

    private val _sessions = MutableStateFlow(sessionStore.load())
    val sessions: StateFlow<List<Session>> = _sessions

    /** The session that just finished, for the summary screen. */
    var lastSession: Session? = null
    /** Seconds until the HR alarm may sound again; 0 = armed. */
    private var alarmQuietSec = 0
        private set

    private val _micError = MutableStateFlow<String?>(null)
    val micError: StateFlow<String?> = _micError

    private val _testing = MutableStateFlow(false)
    val testing: StateFlow<Boolean> = _testing
    private val _testCount = MutableStateFlow(0)
    val testCount: StateFlow<Int> = _testCount

    // ---- Per-workout bookkeeping ----
    private var cfg = WorkoutConfig()
    private var ticker: Job? = null
    private var startMillis = 0L
    private val hrSamples = ArrayList<Int>()
    private val zoneSec = IntArray(6)
    private val setHr = ArrayList<Int>()
    private var calories = 0.0
    private var restStartHr = 0
    private var restElapsed = 0
    private var recovery60: Int? = null
    /** When the latest rep counted from the mic happened (the slam itself, not when it was processed). */
    private var lastMicRepAt = 0L
    /** When +1 was last tapped. */
    private var lastTapAt = 0L
    private var setStartedAt = 0L
    private var lastSlamAt = 0L
    private var waitingForTarget = false
    /** Seconds in a row with no heart rate reading during rest (strap dropped out). */
    private var noHrSec = 0
    // Rowing, from the rower's monitor
    private var lastRowDist: Int? = null
    /** Treadmill without a distance counter (Sole F63): when the last speed reading came, to add up meters. */
    private var lastSpeedAt = 0L
    private var beltMeters = 0.0
    private var lastRowStrokes: Int? = null
    private var intervalMeters = 0
    private var intervalStrokes = 0
    /** Walk/run: the incline now (tenths of %), and its sum over this run's seconds, for the run's average. */
    private var inclineNow = 0
    private var inclineSum = 0L
    private var inclineSecs = 0
    private val spmSamples = ArrayList<Double>()
    private val wattSamples = ArrayList<Int>()
    // Zone 2
    private var z2In = 0
    private var z2Below = 0
    private var z2Above = 0
    /** Seconds in a row out of the zone, on the current side. */
    private var z2OutRun = 0
    private var z2LastSide = 0
    /** Seconds until an out-of-zone alert may repeat; and whether one was given since last in the zone. */
    private var z2Quiet = 0
    private var z2Alerted = false
    /** Heart rate has reached the zone: the timer and the counts start then. */
    private var z2Reached = false

    init {
        viewModelScope.launch { rowMachine.data.collect { d -> if (d != null && feed == Activity.ROW) onRowerData(d) } }
        viewModelScope.launch { treadmill.data.collect { d -> if (d != null && feed == Activity.RUN) onRowerData(d) } }
        viewModelScope.launch { bike.data.collect { d -> if (d != null && feed == Activity.BIKE) onRowerData(d) } }
        viewModelScope.launch { outdoor.data.collect { d -> if (d != null && feed == Activity.OUTDOOR) onRowerData(d) } }
    }

    /**
     * A reading from the rower (about once a second). Meters count only during an interval and only as
     * increases of the monitor's own counter, so a reset on the monitor (or rowing during rest) doesn't
     * count. The interval ends by itself at its distance.
     */
    private fun onRowerData(d: RowerData) {
        val prevDist = lastRowDist
        val prevStrokes = lastRowStrokes
        lastRowDist = d.distanceM
        lastRowStrokes = d.strokes
        val prevSpeedAt = lastSpeedAt
        lastSpeedAt = d.at
        val u = _ui.value
        if (feed == null || u.phase != Phase.WORK) return
        // Zone 2 counts distance from first reaching the zone, like its clock and average heart rate;
        // before that the live readings (speed, rpm, watts) still show, so he can find his pace.
        if (zone2 && !z2Reached) {
            val mph = d.speedKmh?.let { it / 1.609344 }
            val pace = if (feed == Activity.RUN || feed == Activity.BIKE || feed == Activity.OUTDOOR)
                mph?.takeIf { it > 0.5 }?.let { (3600 / it).roundToInt() } else d.paceSec
            _ui.value = u.copy(rowLive = true, spm = d.strokeRate, paceSec = pace, watts = d.watts, speedMph = mph)
            return
        }
        // Meters = speed × time between readings (gaps over 3 s, e.g. a dropout, aren't filled in) for a
        // treadmill that sends speed but no distance, and always for the bike: the YOSUDA's own distance
        // counter read about 5-6× too high (Dec 2026: 10.3 mi in 14 min at 7.9 mph), while its speed is right.
        val fromSpeed = (feed == Activity.RUN && d.distanceM == null) || feed == Activity.BIKE
        if (fromSpeed && d.speedKmh != null && prevSpeedAt > 0) {
            val dt = (d.at - prevSpeedAt) / 1000.0
            if (dt in 0.0..3.0) beltMeters += d.speedKmh / 3.6 * dt
            intervalMeters = beltMeters.toInt()
        }
        val dist = d.distanceM
        if (!fromSpeed && dist != null && prevDist != null && dist >= prevDist && dist - prevDist <= 100) intervalMeters += dist - prevDist
        val st = d.strokes
        if (st != null && prevStrokes != null && st >= prevStrokes && st - prevStrokes <= 10) intervalStrokes += st - prevStrokes
        d.strokeRate?.takeIf { it > 0 }?.let { spmSamples += it }
        d.watts?.takeIf { it > 0 }?.let { wattSamples += it }
        val mph = d.speedKmh?.let { it / 1.609344 }
        // Walk/run pace is per mile, from the belt speed.
        val pace = if (feed == Activity.RUN || feed == Activity.BIKE || feed == Activity.OUTDOOR) mph?.takeIf { it > 0.5 }?.let { (3600 / it).roundToInt() } else d.paceSec
        _ui.value = u.copy(rowMeters = intervalMeters, rowLive = true, spm = d.strokeRate, paceSec = pace, watts = d.watts, speedMph = mph)
        if (cfg.distanceM > 0 && intervalMeters >= cfg.distanceM) endSet()
    }

    // ---------- Settings ----------

    fun updateSettings(s: UserSettings) {
        _settings.value = s
        settingsStore.saveSettings(s)
        speaker.voiceEnabled = s.voice
        detector.sensitivity = s.sensitivity
    }

    fun updateConfig(c: WorkoutConfig) {
        _config.value = c
        settingsStore.saveConfig(c)
    }

    fun hasMicPermission() = granted(Manifest.permission.RECORD_AUDIO)

    /** Android 13+: needed to show the workout notification (the workout is protected either way). */
    fun hasNotificationPermission() =
        Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)

    fun hasBluetoothPermission() =
        if (Build.VERSION.SDK_INT >= 31) {
            granted(Manifest.permission.BLUETOOTH_SCAN) && granted(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            granted(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(getApplication(), p) == PackageManager.PERMISSION_GRANTED

    data class Permissions(val bluetooth: Boolean, val mic: Boolean)

    private val _permissions = MutableStateFlow(Permissions(false, false))
    /** Current permission state; refreshed after the permission prompt and whenever the app resumes. */
    val permissions: StateFlow<Permissions> = _permissions

    /** Re-check permissions (e.g. after the user changed them in system settings). */
    fun refreshPermissions() {
        val p = Permissions(hasBluetoothPermission(), hasMicPermission())
        val newlyBluetooth = p.bluetooth && !_permissions.value.bluetooth
        _permissions.value = p
        hr.canConnect = p.bluetooth
        if (newlyBluetooth) hr.autoConnect()
    }

    fun onPermissionsResult() = refreshPermissions()

    // ---------- Mic test (Settings screen) ----------

    fun startMicTest(): Boolean {
        if (_ui.value.phase != Phase.IDLE || !hasMicPermission()) return false
        detector.sensitivity = _settings.value.sensitivity
        _testCount.value = 0
        if (!detector.start()) return false
        detector.armed = true
        _testing.value = true
        return true
    }

    fun stopMicTest() {
        if (!_testing.value) return
        detector.armed = false
        detector.stop()
        _testing.value = false
    }

    // ---------- Workout flow ----------

    /** Start the fixed baseline test (same workout every time, for fair recovery comparisons). */
    fun startBaseline() {
        val s = _settings.value
        startWorkout(
            WorkoutConfig(
                sets = s.baselineSets,
                targetReps = s.baselineReps,
                restSec = _config.value.restSec,
                ballWeightLbs = s.baselineBallLbs,
                autoCount = _config.value.autoCount,
                restUntilTarget = s.baselineRestUntilTarget,
                minRestSec = s.baselineMinRestSec,
                targetHr = s.baselineTargetHr,
            ),
            baseline = true,
        )
    }

    /** Start the rowing or walk/run baseline test: its fixed definition, saved as a baseline. */
    fun startMachineBaseline(activity: Activity) = startFrom(activity, _settings.value.machineBaseline(activity), baseline = true)

    /** Start bike intervals as set on the Bike screen. */
    fun startBike() = startFrom(Activity.BIKE, _settings.value.bikeSetup, baseline = false)

    private fun startFrom(activity: Activity, b: MachineBaseline, baseline: Boolean) {
        managerFor(activity).reconnect()
        startWorkout(
            WorkoutConfig(
                sets = b.intervals,
                targetReps = 0,
                restSec = b.restSec,
                ballWeightLbs = 0,
                autoCount = false,
                restUntilTarget = b.restUntilTarget,
                minRestSec = b.restSec,
                targetHr = b.targetHr,
                activity = activity,
                distanceM = if (b.byTime) 0 else b.distanceM,
                resistance = if (activity == Activity.ROW || activity == Activity.BIKE) b.resistance else 0,
                intervalSec = if (b.byTime) b.intervalSec else 0,
                speedTenthsMph = if (activity == Activity.RUN) b.speedTenthsMph else 0,
                inclineTenths = if (activity == Activity.RUN) b.inclineTenths else 0,
                walkSpeedTenthsMph = if (activity == Activity.RUN) b.walkSpeedTenthsMph else 0,
                warmupSec = b.warmupSec,
            ),
            baseline = baseline,
        )
    }

    /** Start a rowing workout with the intervals set on the Rowing screen. */
    fun startRowing() {
        rowMachine.reconnect()
        val s = _settings.value
        startWorkout(
            WorkoutConfig(
                sets = s.rowIntervals,
                targetReps = 0,
                restSec = s.rowRestSec,
                ballWeightLbs = 0,
                autoCount = false,
                restUntilTarget = s.rowRestUntilTarget,
                minRestSec = s.rowMinRestSec,
                targetHr = s.rowTargetHr,
                activity = Activity.ROW,
                distanceM = if (s.rowByTime) 0 else s.rowDistanceM,
                resistance = s.rowResistance,
                warmupSec = s.rowWarmupSec,
                intervalSec = if (s.rowByTime) s.rowIntervalSec else 0,
            ),
        )
    }

    /** Start a walk/run workout with the intervals set on the Walk/Run screen. */
    fun startRun() {
        treadmill.reconnect()
        val s = _settings.value
        startWorkout(
            WorkoutConfig(
                sets = s.runIntervals,
                targetReps = 0,
                restSec = s.runRestSec,
                ballWeightLbs = 0,
                autoCount = false,
                restUntilTarget = s.runRestUntilTarget,
                minRestSec = s.runMinRestSec,
                targetHr = s.runTargetHr,
                activity = Activity.RUN,
                distanceM = if (s.runByTime) 0 else (s.runDistanceHundredthsMi * Units.METERS_PER_MILE / 100).roundToInt(),
                intervalSec = if (s.runByTime) s.runIntervalSec else 0,
                speedTenthsMph = s.runSpeedTenthsMph,
                inclineTenths = s.runInclineTenths,
                walkSpeedTenthsMph = s.runWalkSpeedTenthsMph,
                warmupSec = s.runWarmupSec,
            ),
        )
    }

    /** Start a zone 2 session: the clock counts up only while heart rate is in the zone, to the set time. */
    fun startZone2() {
        val s = _settings.value
        if (s.zone2Machine == "outdoor") outdoor.start()
        startWorkout(
            WorkoutConfig(
                sets = 1,
                targetReps = 0,
                ballWeightLbs = 0,
                autoCount = false,
                activity = Activity.ZONE2,
                // 0 = open-ended: no goal, he taps Finish.
                intervalSec = if (s.zone2Open) 0 else s.zone2Sec,
                zone2Free = s.zone2Free,
                zone2Low = s.zone2LowNow,
                zone2High = s.zone2HighNow,
                zone2Machine = when (s.zone2Machine) {
                    "row" -> Activity.ROW; "run" -> Activity.RUN; "bike" -> Activity.BIKE; "outdoor" -> Activity.OUTDOOR; else -> null
                },
                zone2ElevatedBpm = if (s.zone2Free) 0 else s.zone2Raise,
            ),
        )
    }

    private var raiseSpeech: kotlinx.coroutines.Job? = null
    /** Rowing: the rower has been connected in this workout; seconds since it dropped. */
    private var rowerSeen = false
    private var rowerLostSec = 0
    /** "Workout done" has been said in the final check, so the summary speech follows it without "Done." */
    private var doneSaid = false

    /**
     * Zone 2, mid-workout: raise or lower the zone (elevated heart rate) by [delta] bpm, 0–25 above normal.
     * Applies from now on, is kept for today like the switch on the Zone 2 screen, and is said aloud once
     * the taps stop.
     */
    fun adjustZone2Raise(delta: Int) {
        if (!zone2 || cfg.zone2Free) return
        val old = cfg.zone2ElevatedBpm
        // From the normal zone, the first + goes straight to your usual raise; after that, 1 bpm per tap.
        val usual = _settings.value.zone2ElevatedBpm.coerceIn(1, Z2_MAX_RAISE)
        val raise = (if (old == 0 && delta > 0) usual else old + delta).coerceIn(0, Z2_MAX_RAISE)
        if (raise == old) return
        val shift = raise - old
        cfg = cfg.copy(zone2Low = cfg.zone2Low + shift, zone2High = cfg.zone2High + shift, zone2ElevatedBpm = raise)
        _ui.value = _ui.value.copy(zone2Low = cfg.zone2Low, zone2High = cfg.zone2High, zone2Raise = raise)
        z2OutRun = 0
        val s = _settings.value
        updateSettings(
            if (raise > 0) s.copy(zone2ElevatedBpm = raise, zone2ElevatedDay = java.time.LocalDate.now().toEpochDay())
            else s.copy(zone2ElevatedDay = 0L),
        )
        raiseSpeech?.cancel()
        raiseSpeech = viewModelScope.launch {
            delay(1500)
            speaker.say("Zone ${cfg.zone2Low} to ${cfg.zone2High}.")
        }
    }

    private val machine get() = cfg.activity.isMachine
    private val zone2 get() = cfg.activity == Activity.ZONE2

    private var isBaseline = false

    fun startWorkout(config: WorkoutConfig = _config.value, baseline: Boolean = false) {
        stopMicTest()
        cfg = config
        isBaseline = baseline
        ticker?.cancel()
        hrSamples.clear()
        zoneSec.fill(0)
        setHr.clear()
        calories = 0.0
        restStartHr = 0
        restElapsed = 0
        noHrSec = 0
        alarmQuietSec = 0
        recovery60 = null
        z2In = 0; z2Below = 0; z2Above = 0; z2OutRun = 0; z2LastSide = 0; z2Quiet = 0
        z2Alerted = false; z2Reached = false; doneSaid = false
        movingSec = 0; outdoorSec = 0; elevSamples.clear()
        inclineNow = startIncline()
        rowerSeen = (feed == Activity.ROW || feed == Activity.BIKE) && machineConnected()
        rowerLostSec = 0
        startMillis = System.currentTimeMillis()
        lastSession = null

        detector.armed = false
        detector.sensitivity = _settings.value.sensitivity
        _micError.value = null
        if (cfg.autoCount) {
            when {
                !hasMicPermission() -> _micError.value = "Microphone permission is off. Tap +1 to count reps."
                !detector.start() -> _micError.value = "Couldn't open the microphone. Tap +1 to count reps."
            }
        }

        _ui.value = WorkoutUi(
            phase = Phase.GET_READY,
            totalSets = cfg.sets,
            targetReps = cfg.targetReps,
            secondsLeft = GET_READY_SEC,
            baseline = baseline,
            machine = machine,
            activity = cfg.activity,
            distanceM = cfg.distanceM,
            resistance = cfg.resistance,
            // The screen counts down whenever the interval ends on the clock (time, or walk/run distance at the set speed).
            intervalSec = cfg.clockEndSec,
            zone2Low = cfg.zone2Low,
            zone2High = cfg.zone2High,
            zone2Raise = cfg.zone2ElevatedBpm,
            zone2Free = cfg.zone2Free,
            maxHr = _settings.value.maxHr,
            inclineTenths = startIncline(),
            feed = feed,
        )
        if (zone2) {
            val length = if (cfg.intervalSec > 0) spokenTime(cfg.intervalSec) else "No time limit, tap Finish when you're done"
            speaker.say(
                if (cfg.zone2Free) "Get ready. $length."
                else "Get ready for zone 2. ${if (cfg.intervalSec > 0) "$length between" else "$length. Zone"} ${cfg.zone2Low} ${if (cfg.intervalSec > 0) "and" else "to"} ${cfg.zone2High}.",
                interrupt = true,
            )
        } else if (machine) {
            val each = if (cfg.intervalSec > 0) spokenTime(cfg.intervalSec) else Units.spokenDistance(cfg.activity, cfg.distanceM)
            speaker.say("Get ready${if (baseline) " for your baseline test" else ""}. ${cfg.sets} intervals of $each.", interrupt = true)
        } else {
            speaker.say("Get ready${if (baseline) " for your baseline test" else ""}. ${cfg.sets} sets of ${cfg.targetReps}.", interrupt = true)
        }

        ticker = viewModelScope.launch {
            var next = SystemClock.elapsedRealtime()
            while (isActive) {
                next += 1000
                delay(max(0L, next - SystemClock.elapsedRealtime()))
                tick()
                pushStatus()
            }
        }
        // Keep the workout alive if the app goes to the background (switching apps, screen off).
        WorkoutService.start(
            getApplication(),
            mic = cfg.autoCount && detector.isRunning,
            bluetooth = hasBluetoothPermission(),
            location = feed == Activity.OUTDOOR && outdoor.hasPermission(),
            text = statusText(_ui.value),
        )
    }

    /** Ongoing notification text for the foreground service. */
    private fun statusText(u: WorkoutUi): String = when (u.phase) {
        Phase.GET_READY -> "Get ready · ${u.secondsLeft} s"
        Phase.WARMUP -> "Warm-up · ${mmss(u.secondsLeft)} left"
        Phase.WORK ->
            if (u.zone2 && u.zone2Free) "Endurance · ${mmss(u.setElapsedSec)}" + (if (u.intervalSec > 0) " of ${mmss(u.intervalSec)}" else "")
            else if (u.zone2 && u.zone2Waiting) "Zone 2 · clock starts at ${u.zone2Low} bpm"
            else if (u.zone2) "Zone 2 · ${mmss(u.zone2InSec)}${if (u.intervalSec > 0) " of ${mmss(u.intervalSec)}" else ""} · " + when (u.zone2Side) {
                -1 -> "too low"; 1 -> "too high"; 0 -> "in zone"; else -> "no heart rate"
            }
            else if (u.machine) "Interval ${u.setNumber} of ${u.totalSets} · " + when {
                u.intervalSec > 0 -> "${mmss((u.intervalSec - u.setElapsedSec).coerceAtLeast(0))} left"
                u.rowLive -> "${Units.distance(u.activity, u.rowMeters)} of ${Units.distance(u.activity, u.distanceM)}"
                else -> mmss(u.setElapsedSec)
            }
            else "Set ${u.setNumber} of ${u.totalSets} · ${u.reps}/${u.targetReps} reps"
        Phase.REST ->
            if (u.holding) "Rest · waiting for ${u.targetHr} bpm · ${mmss(u.sinceSlamSec)} since ${if (u.machine) "the interval" else "last slam"}"
            else "Rest · ${mmss(u.secondsLeft)} · next: ${if (u.machine) "interval" else "set"} ${u.setNumber + 1} of ${u.totalSets}"
        Phase.RECOVERY ->
            if (u.secondsLeft <= 0 && u.timeToTarget == null && u.targetHr > 0)
                "Recovery check · waiting for ${u.targetHr} · ${mmss(u.sinceSlamSec)} since ${if (u.machine) "the interval" else "last slam"}"
            else "Recovery check · stand still"
        else -> "Workout in progress"
    }

    private var lastStatus = ""

    private fun pushStatus() {
        val text = statusText(_ui.value)
        if (text != lastStatus) {
            lastStatus = text
            WorkoutService.update(getApplication(), text)
        }
    }

    private fun stopService() {
        lastStatus = ""
        WorkoutService.stop(getApplication())
    }

    /**
     * Heart rate alarm: klaxon the moment HR reaches the threshold, again every ALARM_REPEAT_SEC while it
     * stays there, and re-armed once HR drops ALARM_RESET_BPM below it.
     */
    private fun checkHrAlarm(bpm: Int?, s: UserSettings) {
        if (!s.hrAlarm || bpm == null) return
        val limit = s.alarmBpm
        if (bpm >= limit) {
            if (alarmQuietSec <= 0) {
                speaker.klaxon()
                alarmQuietSec = ALARM_REPEAT_SEC
            } else {
                alarmQuietSec--
            }
        } else if (bpm <= limit - ALARM_RESET_BPM) {
            alarmQuietSec = 0
        }
    }

    /** Sound the heart rate alarm klaxon (the test button in About you). */
    fun testAlarm() = speaker.klaxon()

    /**
     * Rowing: warn when the rower's Bluetooth link drops during the workout (two falling notes and
     * "Rower connection lost", repeated each minute while it's down), and say so when it's back.
     * RowerManager keeps retrying on its own. Only once the rower has been connected in this workout.
     */
    private fun checkRower() {
        val f = feed
        if (f != Activity.ROW && f != Activity.BIKE) return
        val what = if (f == Activity.BIKE) "Bike" else "Rower"
        val on = activeMachine.state.value == RowerManager.State.CONNECTED
        val lost = _ui.value.rowerLost
        when {
            on -> {
                if (lost) {
                    speaker.say("$what reconnected.")
                    _ui.value = _ui.value.copy(rowerLost = false)
                }
                rowerSeen = true
                rowerLostSec = 0
            }
            rowerSeen && !lost -> {
                rowerLostSec = 0
                speaker.zoneHigh()
                sayAfterTones("$what connection lost.")
                _ui.value = _ui.value.copy(rowerLost = true)
            }
            lost -> {
                rowerLostSec++
                if (rowerLostSec % 60 == 0) {
                    speaker.zoneHigh()
                    sayAfterTones("$what still disconnected.")
                }
            }
        }
    }

    private fun tick() {
        if (_ui.value.phase != Phase.IDLE && _ui.value.phase != Phase.DONE) checkRower()
        val u = _ui.value
        if (u.phase == Phase.IDLE || u.phase == Phase.DONE) return
        val s = _settings.value
        val bpm = hr.currentBpm()

        hrSamples += bpm ?: 0
        checkHrAlarm(bpm, s)
        // Zone 2: the zone chart covers only the timed part, not the climb before the timer starts.
        val countZones = !zone2 || (u.phase == Phase.WORK && z2Reached)
        if (bpm != null && countZones) zoneSec[Physiology.zone(bpm, s.maxHr)]++
        if (bpm != null) {
            calories += Physiology.kcalPerSecond(bpm, s)
        }
        val base = u.copy(elapsedSec = u.elapsedSec + 1, calories = calories)

        when (u.phase) {
            Phase.GET_READY -> {
                val left = u.secondsLeft - 1
                _ui.value = base.copy(secondsLeft = left)
                if (cfg.warmupSec > 0) {
                    // Warm-up next: it starts quietly; the 3-2-1 beeps come before the first interval.
                    if (left <= 0) startWarmup()
                } else {
                    if (left in 1..3) speaker.beepShort()
                    if (left <= 0) startSet()
                }
            }

            Phase.WARMUP -> {
                val left = u.secondsLeft - 1
                _ui.value = base.copy(secondsLeft = left)
                if (left == 60 && cfg.warmupSec > 90) speaker.say("One minute of warm-up left.")
                if (left in 1..3) speaker.beepShort()
                if (left <= 0) startSet()
            }

            Phase.WORK -> if (zone2) zone2Tick(base, bpm) else {
                if (bpm != null) setHr += bpm
                if (cfg.activity == Activity.RUN) { inclineSum += inclineNow; inclineSecs++ }
                // Rowing: show rower readings only while the rower is actually connected, so if it drops the
                // screen goes back to the big INTERVAL DONE button (nothing else would end the interval).
                val elapsed = u.setElapsedSec + 1
                _ui.value = base.copy(
                    setElapsedSec = elapsed,
                    rowLive = machine && machineConnected(),
                )
                // Ends on the clock (by time, or walk/run distance at the set speed): 3-2-1 beeps, then it ends.
                if (machine && cfg.clockEndSec > 0 && !(cfg.activity == Activity.RUN && cfg.intervalSec == 0 && machineConnected())) {
                    val left = cfg.clockEndSec - elapsed
                    if (left in 1..3) speaker.beepShort()
                    if (left <= 0) endSet()
                }
            }

            Phase.REST, Phase.RECOVERY -> {
                restElapsed++
                // Strap dropped out? Stop waiting for the target after NO_HR_GIVE_UP_SEC with no reading,
                // so the rest (or final check) doesn't hold for minutes on a number that can't arrive.
                noHrSec = if (bpm == null) noHrSec + 1 else 0
                if (waitingForTarget && noHrSec >= NO_HR_GIVE_UP_SEC) {
                    waitingForTarget = false
                    speaker.say("Lost heart rate.")
                }
                // Rest-until-target: once the minimum rest is down to the 5-second go countdown, hold
                // there until HR reaches the target (rest = minimum or target, whichever is longer).
                val holding = u.phase == Phase.REST && cfg.restUntilTarget && waitingForTarget &&
                    u.secondsLeft <= GO_AFTER_TARGET_SEC && restElapsed < MAX_RECOVERY_SEC
                val left = if (holding) u.secondsLeft else u.secondsLeft - 1
                val drop = if (bpm != null && restStartHr > 0) restStartHr - bpm else null
                if (restElapsed == 60 && drop != null) {
                    recovery60 = drop
                    if (u.phase == Phase.REST && (left > 5 || holding)) speaker.say("One minute recovery, $drop beats.")
                }
                // Final check: at one minute say the drop, then either "Workout done" (already at the target)
                // or that it carries on until the target; while it waits, remind once a minute and nothing else.
                val justReached = waitingForTarget && bpm != null && bpm <= u.targetHr
                val stillWaiting = waitingForTarget && !justReached
                if (u.phase == Phase.RECOVERY && restElapsed == 60 && restElapsed < MAX_RECOVERY_SEC) {
                    val dropText = if (drop != null) "One minute recovery, $drop beats. " else ""
                    // (Reaching the target this very second says its own "Workout done" below.)
                    val rest = if (stillWaiting) "Keep still until ${u.targetHr}." else if (justReached) "" else "Workout done."
                    if (dropText.isNotEmpty() || rest.isNotEmpty()) speaker.say((dropText + rest).trim())
                    if (rest == "Workout done.") doneSaid = true
                } else if (u.phase == Phase.RECOVERY && stillWaiting && restElapsed > 60 &&
                    (restElapsed - 60) % 60 == 0 && restElapsed < MAX_RECOVERY_SEC) {
                    speaker.say("Keep still until ${u.targetHr}.")
                }
                val sinceSlam = ((SystemClock.elapsedRealtime() - lastSlamAt) / 1000).toInt()
                var next = base.copy(secondsLeft = left, recoveryNow = drop, sinceSlamSec = sinceSlam, holding = holding)
                if (waitingForTarget && bpm != null && bpm <= u.targetHr) {
                    waitingForTarget = false
                    next = next.copy(
                        timeToTarget = sinceSlam,
                        completedSets = setLastSet(next.completedSets) { it.copy(timeToTargetSec = sinceSlam) },
                    )
                    // In the final check after the first minute, reaching the target ends the workout.
                    val ends = u.phase == Phase.RECOVERY && restElapsed >= 60
                    speaker.say("${u.targetHr} in ${spokenTime(sinceSlam)}." + if (ends) " Workout done." else "")
                    if (ends) doneSaid = true
                    // Rest carries on to the end of the minimum; if it was already held, 5 s to go.
                    if (u.phase == Phase.REST) next = next.copy(holding = false)
                }
                _ui.value = next
                if (u.phase == Phase.REST) {
                    if (left == 10 && !(cfg.restUntilTarget && waitingForTarget)) speaker.say("10 seconds.")
                    if (left in 1..3) speaker.beepShort()
                    if (left <= 0) startSet()
                } else if ((left <= 0 && !waitingForTarget) || restElapsed >= MAX_RECOVERY_SEC) {
                    // The final check runs at least a minute, and on until HR reaches the target (5 min cap).
                    // "Workout done" has just been said, so the summary speech follows it instead of cutting it off.
                    finish(afterCheck = doneSaid)
                }
            }

            else -> Unit
        }
    }

    /**
     * One second of zone 2. Until heart rate first reaches the zone the timer waits (only "too high" can
     * alert then). After that: count time in / below / above the zone, and alert when heart rate has been
     * out for [Z2_ALERT_AFTER_SEC] in a row (again every [Z2_REPEAT_SEC] while it stays out).
     */
    private fun zone2Tick(base0: WorkoutUi, bpm: Int?) {
        val base = if (feed == Activity.OUTDOOR) base0.copy(
            gpsFix = outdoor.state.value == com.laurio.slamlog.gps.OutdoorTracker.State.FIX,
            climbM = if (z2Reached) outdoor.climb.value.roundToInt() else 0,
        ) else base0
        // Strap not sending: say so after Z2_NO_HR_SEC, and again every minute.
        noHrSec = if (bpm == null) noHrSec + 1 else 0
        if (noHrSec == Z2_NO_HR_SEC || (noHrSec > Z2_NO_HR_SEC && (noHrSec - Z2_NO_HR_SEC) % 60 == 0)) {
            speaker.say("No heart rate. Check the strap.")
        }
        val side = when {
            bpm == null -> null
            bpm < cfg.zone2Low -> -1
            bpm > cfg.zone2High -> 1
            else -> 0
        }
        // Free: the clock runs from GO and there are no zone alerts (zone time is still counted).
        if (cfg.zone2Free && !z2Reached) {
            z2Reached = true
            if (feed == Activity.OUTDOOR) outdoor.resetCounts()
        }
        if (!z2Reached && side == 0) {
            z2Reached = true
            z2Alerted = false
            speaker.beepLong()
            speaker.say("Zone 2. Clock running.")
            if (feed == Activity.OUTDOOR) outdoor.resetCounts()
        }
        if (z2Quiet > 0) z2Quiet--
        if (!z2Reached) {
            // Still climbing (or coming down): no timer, no counts, and only "too high" alerts.
            if (side == 1) {
                z2OutRun = if (z2LastSide == 1) z2OutRun + 1 else 1
                if (z2OutRun >= Z2_ALERT_AFTER_SEC && (z2Quiet <= 0 || z2OutRun == Z2_ALERT_AFTER_SEC)) {
                    speaker.zoneHigh()
                    sayAfterTones("Too high, $bpm. Slow down.")
                    z2Alerted = true
                    z2Quiet = Z2_REPEAT_SEC
                }
            } else z2OutRun = 0
            if (side != null) z2LastSide = side
            _ui.value = base.copy(zone2Side = side, zone2Waiting = true)
            return
        }
        if (bpm != null) setHr += bpm
        if (feed == Activity.RUN) { inclineSum += inclineNow; inclineSecs++ }
        val elapsed = base.setElapsedSec + 1
        when (side) { -1 -> z2Below++; 1 -> z2Above++; 0 -> z2In++ }
        if (feed == Activity.OUTDOOR) {
            // Moving time (over about 0.8 mph) and an elevation point every 10 s.
            if ((base.speedMph ?: 0.0) > 0.8) movingSec++
            if (outdoorSec++ % 10 == 0) outdoor.elevation.value?.let { elevSamples += it.roundToInt() }
        }
        if (cfg.zone2Free) {
            // Plain clock: elapsed time against the goal, if there is one.
            _ui.value = base.copy(setElapsedSec = elapsed, zone2Side = side, zone2Waiting = false,
                zone2InSec = z2In, zone2OutSec = z2Below + z2Above)
            if (cfg.intervalSec > 0) {
                val left = cfg.intervalSec - elapsed
                if (left == 60 && cfg.intervalSec > 120) speaker.say("One minute to go.")
                if (left in 1..3) speaker.beepShort()
                if (left <= 0) endSet()
            } else if (elapsed % 900 == 0) speaker.say("${spokenTime(elapsed)}.")
            return
        }
        if (side == null || side == 0) {
            if (side == 0 && z2Alerted) speaker.say("Back in zone 2.")
            if (side == 0) z2Alerted = false
            z2OutRun = 0
        } else {
            z2OutRun = if (side == z2LastSide) z2OutRun + 1 else 1
            // A new alert when it's been out long enough, or a reminder if it stays out; switching sides alerts afresh.
            if (z2OutRun >= Z2_ALERT_AFTER_SEC && (z2Quiet <= 0 || z2OutRun == Z2_ALERT_AFTER_SEC)) {
                if (side < 0) {
                    speaker.zoneLow()
                    sayAfterTones("Too low, $bpm. Speed up.")
                } else {
                    speaker.zoneHigh()
                    sayAfterTones("Too high, $bpm. Slow down.")
                }
                z2Alerted = true
                z2Quiet = Z2_REPEAT_SEC
            }
        }
        if (side != null) z2LastSide = side
        _ui.value = base.copy(
            setElapsedSec = elapsed,
            zone2Side = side,
            zone2Waiting = false,
            zone2InSec = z2In,
            zone2OutSec = z2Below + z2Above,
        )
        // The clock is time in the zone: it only moves (and only counts down to the end) while in zone 2.
        if (side == 0 && cfg.intervalSec > 0) {
            val left = cfg.intervalSec - z2In
            if (left == 60 && cfg.intervalSec > 120) speaker.say("One minute to go.")
            if (left in 1..3) speaker.beepShort()
            if (left <= 0) endSet()
        }
    }

    /** Speak once the zone 2 alert notes have played, so the voice doesn't talk over them. */
    private fun sayAfterTones(text: String) {
        viewModelScope.launch { delay(Speaker.TWO_TONE_MS + 100L); speaker.say(text) }
    }

    private fun startSet() {
        waitingForTarget = false
        closeRecoveryForLastSet()
        val u = _ui.value
        val number = u.setNumber + 1
        setHr.clear()
        intervalMeters = 0
        beltMeters = 0.0
        inclineSum = 0L
        inclineSecs = 0
        intervalStrokes = 0
        spmSamples.clear()
        wattSamples.clear()
        _ui.value = u.copy(
            phase = Phase.WORK,
            rowMeters = 0,
            rowLive = feed != null && machineConnected(),
            spm = null,
            paceSec = null,
            speedMph = null,
            watts = null,
            setNumber = number,
            reps = 0,
            setElapsedSec = 0,
            secondsLeft = 0,
            recoveryNow = null,
            sinceSlamSec = 0,
            timeToTarget = null,
            holding = false,
            zone2Waiting = zone2,
        )
        lastMicRepAt = 0L
        lastTapAt = 0L
        setStartedAt = SystemClock.elapsedRealtime()
        detector.armed = cfg.autoCount && detector.isRunning
        speaker.beepLong()
        val word = if (machine) "interval" else "set"
        if (zone2) {
            speaker.say(if (cfg.zone2Free) "Go!" else "Go! The clock only runs in zone 2, from ${cfg.zone2Low}.")
        } else if (cfg.activity == Activity.RUN) {
            // Tell him the treadmill speed to set for the run.
            val sp = if (cfg.speedTenthsMph > 0) " Speed ${spokenSpeed(cfg.speedTenthsMph)}." else ""
            speaker.say((if (number == cfg.sets && cfg.sets > 1) "Last run." else "Run $number.") + "$sp Go!")
        } else {
            speaker.say(if (number == cfg.sets && cfg.sets > 1) "Last $word. Go!" else "${word.replaceFirstChar { it.uppercase() }} $number. Go!")
        }
    }

    private fun onSlam() {
        if (_testing.value) {
            _testCount.value += 1
            speaker.tick()
            return
        }
        if (_ui.value.phase == Phase.WORK && cfg.autoCount) addRep(1, fromMic = true)
    }

    /** +1 / -1 buttons, and automatic counting. */
    fun addRep(delta: Int, fromMic: Boolean = false) {
        val u = _ui.value
        if (u.phase != Phase.WORK) return
        val reps = max(0, u.reps + delta)
        _ui.value = u.copy(reps = reps)
        if (delta <= 0) return
        if (fromMic) {
            lastMicRepAt = detector.lastHitAt.takeIf { it > 0 } ?: SystemClock.elapsedRealtime()
        } else {
            lastTapAt = SystemClock.elapsedRealtime()
        }

        // No speech while slamming: the phone's own voice makes the mic harder to trigger.
        // Just a boxing-ring bell when 3 reps are left, and the optional click per rep.
        val left = cfg.targetReps - reps
        when {
            left <= 0 -> endSet()
            left == 3 && cfg.targetReps > 3 -> speaker.threeLeft()
            _settings.value.repTick -> speaker.tick()
        }
        pushStatus()
    }

    private fun currentSetResult(u: WorkoutUi) = SetResult(
        number = u.setNumber,
        reps = u.reps,
        durationSec = u.setElapsedSec,
        avgHr = if (setHr.isEmpty()) 0 else setHr.average().roundToInt(),
        peakHr = setHr.maxOrNull() ?: 0,
        // If the rower dropped partway, its count is short: leave meters at 0 so pace uses the planned distance.
        meters = when {
            feed == null -> 0
            machineConnected() || (intervalMeters > 0 && intervalMeters >= cfg.distanceM) -> intervalMeters
            // Walk/run by time without the treadmill: distance from the speed you set.
            cfg.activity == Activity.RUN && cfg.intervalSec > 0 && cfg.speedTenthsMph > 0 ->
                (cfg.speedTenthsMph / 10.0 * Units.METERS_PER_MILE / 3600 * u.setElapsedSec).roundToInt()
            else -> 0
        },
        strokes = if (feed != null) intervalStrokes else 0,
        avgSpm = if (feed != null && spmSamples.isNotEmpty()) spmSamples.average() else 0.0,
        avgWatts = if (feed != null && wattSamples.isNotEmpty()) wattSamples.average().roundToInt() else 0,
        inclineTenths = if (feed != Activity.RUN) 0
            else if (inclineSecs > 0) (inclineSum.toDouble() / inclineSecs).roundToInt() else inclineNow,
    )

    /**
     * Walk/run: log an incline change made on the treadmill (the F63 doesn't send incline), in 0.5% steps,
     * 0–15%. Each run interval saves its average incline.
     */
    fun adjustIncline(deltaTenths: Int) {
        if (feed != Activity.RUN) return
        // Whole percents (the F63's steps); a half-percent setting from before rounds to the nearest.
        inclineNow = (((inclineNow + 5) / 10) * 10 + deltaTenths).coerceIn(0, 150)
        _ui.value = _ui.value.copy(inclineTenths = inclineNow)
    }

    /** Finish the current set (target reached or "End set" tapped). */
    fun endSet() {
        val u = _ui.value
        if (u.phase != Phase.WORK) return
        if (zone2) {
            // One steady session: no rest or recovery check, straight to the summary.
            _ui.value = u.copy(completedSets = u.completedSets + currentSetResult(u))
            speaker.threeLeft()
            finish()
            return
        }
        detector.armed = false
        val now = SystemClock.elapsedRealtime()
        val target = targetHr()
        val bpmNow = hr.currentBpm()
        restStartHr = max(bpmNow ?: 0, setHr.takeLast(3).maxOrNull() ?: 0)
        restElapsed = 0
        noHrSec = 0
        recovery60 = null
        // Clock starts at the last slam (or now, if no reps were counted).
        lastSlamAt = lastSlamTime(now)
        val sinceSlam = ((now - lastSlamAt) / 1000).toInt()
        // Already at or below the target? Then it took no time. No HR at all? Can't measure.
        val already = bpmNow != null && bpmNow <= target
        waitingForTarget = !already && (bpmNow != null || hr.state.value == HeartRateManager.State.CONNECTED)
        val result = currentSetResult(u).copy(targetHr = target, timeToTargetSec = if (already) sinceSlam else null)
        val sets = u.completedSets + result
        val common = u.copy(
            completedSets = sets,
            recoveryNow = null,
            sinceSlamSec = sinceSlam,
            targetHr = target,
            timeToTarget = result.timeToTargetSec,
        )
        // Rowing: the boxing bell marks the end of the interval (it's easy to miss a beep over the fan),
        // and the spoken time and pace wait until it has rung.
        if (machine) speaker.threeLeft() else speaker.beepLong()
        val sayAfterBell: (String) -> Unit = { text ->
            if (machine) viewModelScope.launch { delay(Speaker.BELL_MS + 150L); speaker.say(text) } else speaker.say(text)
        }
        if (u.setNumber >= cfg.sets) {
            _ui.value = common.copy(phase = Phase.RECOVERY, secondsLeft = 60)
            sayAfterBell("Workout complete. Stand still for the recovery check.")
        } else {
            // Rest until target: the minimum rest counts down, then holds if HR isn't there yet.
            val restLen = if (cfg.restUntilTarget) cfg.minRestSec else cfg.restSec
            _ui.value = common.copy(phase = Phase.REST, secondsLeft = restLen, holding = false)
            sayAfterBell(
                if (machine && cfg.intervalSec > 0) "Interval ${u.setNumber} done." +
                    (if (intervalMeters > 0) " ${Units.spokenDistance(cfg.activity, intervalMeters)}, ${spokenPaceOrSpeed(u.setElapsedSec, intervalMeters)}." else "") +
                    (if (cfg.activity == Activity.RUN) " Walk" + (if (cfg.walkSpeedTenthsMph > 0) ", speed ${spokenSpeed(cfg.walkSpeedTenthsMph)}." else ".") else " Rest.")
                else if (machine) "Interval ${u.setNumber} done in ${spokenTime(u.setElapsedSec)}." +
                    (if (intervalMeters > 0) " " + spokenPaceOrSpeed(u.setElapsedSec, intervalMeters).replaceFirstChar { it.uppercase() } + "." else "") +
                    (if (cfg.activity == Activity.RUN) " Walk" + (if (cfg.walkSpeedTenthsMph > 0) ", speed ${spokenSpeed(cfg.walkSpeedTenthsMph)}." else ".") else " Rest.")
                else "Set ${u.setNumber} done. ${u.reps} reps. Rest.",
            )
        }
    }

    /** "pace 2 05" (rowing, walk/run) or "average 15.2 miles per hour" (bike) for [meters] in [sec]. */
    private fun spokenPaceOrSpeed(sec: Int, meters: Int): String =
        if (cfg.activity == Activity.BIKE) "average %.1f miles per hour".format(java.util.Locale.US, meters / Units.METERS_PER_MILE / (sec / 3600.0))
        else "pace ${spokenPace(sec * Units.paceMeters(cfg.activity) / meters)}"

    /** Warm-up before the first interval (rowing, walk/run, bike). */
    private fun startWarmup() {
        _ui.value = _ui.value.copy(phase = Phase.WARMUP, secondsLeft = cfg.warmupSec)
        val sp = if (cfg.activity == Activity.RUN && cfg.walkSpeedTenthsMph > 0) " Speed ${spokenSpeed(cfg.walkSpeedTenthsMph)}." else ""
        speaker.say("Warm up for ${spokenTime(cfg.warmupSec)}.$sp")
    }

    /** This workout's recovery target: the baseline's own, or the training target. */
    private fun targetHr(): Int = if (cfg.targetHr > 0) cfg.targetHr else _settings.value.recoveryTargetHr

    fun skipRest() {
        when (_ui.value.phase) {
            Phase.REST -> startSet()
            Phase.RECOVERY -> finish()
            Phase.GET_READY -> if (cfg.warmupSec > 0) startWarmup() else startSet()
            Phase.WARMUP -> startSet()
            else -> Unit
        }
    }

    /** Effort rating for a saved workout (summary screen). Returns the updated workout. */
    fun rateSession(session: Session, value: Int): Session {
        val updated = session.copy(rpe = value.coerceIn(1, 10))
        sessionStore.save(updated)
        _sessions.value = sessionStore.load()
        if (lastSession?.id == updated.id) lastSession = updated
        return updated
    }

    fun addRestTime(sec: Int) {
        val u = _ui.value
        if (u.phase == Phase.REST) _ui.value = u.copy(secondsLeft = u.secondsLeft + sec)
    }

    /**
     * The moment of the set's last slam, which starts the recovery clock.
     *
     * - Normally the last rep the mic counted.
     * - If the mic heard a slam it didn't count (the final slam missed, then fixed with +1 or
     *   "End set now"), that slam is used instead, but only if it came within [MISSED_SLAM_WINDOW_MS]
     *   of the last counted one, so setting the ball down afterwards doesn't count.
     * - With mic counting off, the last +1 tap is the best available.
     * - With nothing at all, the moment the set ended.
     */
    private fun lastSlamTime(now: Long): Long {
        val micOn = cfg.autoCount && detector.isRunning
        val counted = if (micOn) lastMicRepAt.takeIf { it > 0 } ?: lastTapAt else lastTapAt
        val heard = detector.lastHitAt.takeIf { micOn && it > setStartedAt && it <= now }
        return when {
            heard != null && counted == 0L -> heard
            heard != null && heard > counted && heard - counted <= MISSED_SLAM_WINDOW_MS -> heard
            counted > 0L -> counted
            else -> now
        }
    }

    private fun setLastSet(sets: List<SetResult>, change: (SetResult) -> SetResult): List<SetResult> =
        if (sets.isEmpty()) sets else sets.dropLast(1) + change(sets.last())

    /** "6 point 5" for 6.5 mph; "3" for 3.0. */
    private fun spokenSpeed(tenths: Int): String = if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10} point ${tenths % 10}"

    /** "1 52" for 1:52 per 500 m, the way rowers say it. */
    private fun spokenPace(sec: Double): String {
        val s = sec.roundToInt()
        return if (s < 60) "$s" else "${s / 60} ${"%02d".format(s % 60).let { if (it.startsWith("0")) "oh ${it[1]}" else it }}"
    }

    private fun spokenTime(sec: Int): String =
        if (sec < 60) "$sec seconds" else if (sec % 60 == 0) (if (sec == 60) "1 minute" else "${sec / 60} minutes")
        else "${sec / 60} ${if (sec / 60 == 1) "minute" else "minutes"} ${sec % 60}"

    /** Fill in heart rate recovery for the set that just ended. */
    private fun closeRecoveryForLastSet() {
        val u = _ui.value
        val last = u.completedSets.lastOrNull()
        if (restElapsed > 0 && last != null && last.recoveryBpm == null) {
            val bpm = hr.currentBpm()
            val rec = recovery60 ?: if (bpm != null && restStartHr > 0) restStartHr - bpm else null
            val recSec = if (recovery60 != null) 60 else restElapsed
            val updated = last.copy(recoveryBpm = rec, recoverySec = if (rec != null) recSec else 0)
            _ui.value = u.copy(completedSets = u.completedSets.dropLast(1) + updated)
        }
        restElapsed = 0
        recovery60 = null
        restStartHr = 0
    }

    /** "End workout" button. Saves whatever was done, or discards if nothing was. */
    fun endWorkout() {
        val u = _ui.value
        if (u.phase == Phase.WORK && (u.reps > 0 || (zone2 && u.setElapsedSec > 0))) {
            _ui.value = u.copy(completedSets = u.completedSets + currentSetResult(u))
        }
        if (_ui.value.completedSets.isEmpty()) cancel() else finish()
    }

    private fun cancel() {
        ticker?.cancel()
        outdoor.stop()
        raiseSpeech?.cancel()
        stopService()
        detector.armed = false
        detector.stop()
        _ui.value = WorkoutUi()
        speaker.say("Workout cancelled.", interrupt = true)
    }

    private fun finish(afterCheck: Boolean = false) {
        raiseSpeech?.cancel()
        closeRecoveryForLastSet()
        ticker?.cancel()
        stopService()
        detector.armed = false
        detector.stop()
        val u = _ui.value
        val valid = hrSamples.filter { it > 0 }
        val session = Session(
            id = startMillis,
            startMillis = startMillis,
            durationSec = u.elapsedSec,
            ballWeightLbs = cfg.ballWeightLbs,
            targetReps = cfg.targetReps,
            sets = u.completedSets,
            avgHr = if (valid.isEmpty()) 0 else valid.average().roundToInt(),
            maxHr = valid.maxOrNull() ?: 0,
            calories = calories,
            zoneSec = zoneSec.toList(),
            hrSamples = hrSamples.toList(),
            baseline = isBaseline,
            plannedSets = cfg.sets,
            restUntilTarget = cfg.restUntilTarget,
            minRestSec = if (cfg.restUntilTarget) cfg.minRestSec else 0,
            activity = cfg.activity,
            distanceM = cfg.distanceM,
            resistance = cfg.resistance,
            intervalSec = cfg.intervalSec,
            speedTenthsMph = cfg.speedTenthsMph,
            inclineTenths = cfg.inclineTenths,
            walkSpeedTenthsMph = cfg.walkSpeedTenthsMph,
            warmupSec = cfg.warmupSec,
            zone2LowBpm = cfg.zone2Low,
            zone2HighBpm = cfg.zone2High,
            zone2InSec = z2In,
            zone2BelowSec = z2Below,
            zone2AboveSec = z2Above,
            zone2ElevatedBpm = if (zone2) cfg.zone2ElevatedBpm else 0,
            zone2Machine = if (zone2) cfg.zone2Machine?.key ?: "none" else "",
            zone2Free = zone2 && cfg.zone2Free,
            climbM = if (feed == Activity.OUTDOOR) outdoor.climb.value.roundToInt() else 0,
            descentM = if (feed == Activity.OUTDOOR) outdoor.descent.value.roundToInt() else 0,
            movingSec = if (feed == Activity.OUTDOOR) movingSec else 0,
            elevSamples = if (feed == Activity.OUTDOOR) elevSamples.toList() else emptyList(),
            elevSource = if (feed != Activity.OUTDOOR) "" else if (outdoor.hasBarometer) "baro" else "gps",
        )
        if (feed == Activity.OUTDOOR) outdoor.stop()
        sessionStore.save(session)
        _sessions.value = sessionStore.load()
        lastSession = session
        _ui.value = u.copy(phase = Phase.DONE)

        val target = targetHr()
        val avgToTarget = session.avgTimeToTarget(target)
        val cal = if (valid.isEmpty()) "" else " ${calories.roundToInt()} calories."
        val rec = if (avgToTarget != null) " Average time to $target, ${spokenTime(avgToTarget.roundToInt())}." else ""
        waitingForTarget = false
        if (zone2) {
            val pct = session.zone2Pct?.let { " $it percent in zone 2." } ?: ""
            val dist = session.zone2Meters?.let { " " + Units.spokenDistance(session.zone2On!!, it) + "." } ?: ""
            val climb = if (session.zone2On == Activity.OUTDOOR && session.climbM > 0)
                " Climbed ${(session.climbM * Units.FEET_PER_METER).roundToInt()} feet." else ""
            // Delayed so it doesn't talk over the bell.
            viewModelScope.launch {
                delay(Speaker.BELL_MS + 150L)
                val time = spokenTime(session.sets.sumOf { it.durationSec })
                speaker.say("Done. " + (if (cfg.zone2Free) "$time.$dist$climb$cal" else "$time of zone 2.$pct$dist$climb$cal") +
                    " How hard was it? Rate it on screen.", interrupt = true)
            }
            return
        }
        val what = if (machine && session.totalMeters == 0) "${session.sets.size} intervals."
        else if (machine) "${Units.spokenDistance(cfg.activity, session.totalMeters)} in ${session.sets.size} intervals."
        else "${session.totalReps} slams in ${session.sets.size} sets."
        speaker.say((if (afterCheck) "" else "Done. ") + "$what$rec$cal How hard was it? Rate it on screen.", interrupt = !afterCheck)
    }

    /** Called once the summary screen is showing. */
    fun acknowledgeDone() {
        if (_ui.value.phase == Phase.DONE) _ui.value = WorkoutUi()
    }

    /** Mark or unmark a saved workout as a baseline test. Returns the updated workout. */
    fun setBaseline(session: Session, value: Boolean): Session {
        // A finished baseline is locked by default; unmarking it keeps it locked until unlocked on purpose.
        val keepLock = if (session.locked == null && session.isLocked) true else session.locked
        val updated = session.copy(baseline = value, locked = keepLock)
        sessionStore.save(updated)
        _sessions.value = sessionStore.load()
        if (lastSession?.id == updated.id) lastSession = updated
        return updated
    }

    /**
     * Writes all workouts to a CSV file (one row per set) in the app's cache and returns it,
     * ready to share. Older exports are removed so the cache doesn't grow.
     */
    /** CSV of [list] (default: every workout) in the app's cache, ready to share. */
    fun exportCsvFile(list: List<Session> = _sessions.value): File {
        val dir = File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return File(dir, "cardio-log-workouts-$stamp.csv").apply { writeText(buildCsv(list)) }
    }

    fun setLocked(session: Session, value: Boolean): Session {
        val updated = session.copy(locked = value)
        sessionStore.save(updated)
        _sessions.value = sessionStore.load()
        if (lastSession?.id == updated.id) lastSession = updated
        return updated
    }

    /** Deletes a workout, unless it's locked. Returns whether it was deleted. */
    fun deleteSession(id: Long): Boolean {
        if (_sessions.value.firstOrNull { it.id == id }?.isLocked == true) return false
        sessionStore.delete(id)
        _sessions.value = sessionStore.load()
        return true
    }

    override fun onCleared() {
        ticker?.cancel()
        stopService()
        detector.stop()
        hr.release()
        rower.stopScan()
        rower.disconnect()
        rowMachine.release()
        treadmill.release()
        bike.release()
        outdoor.stop()
        speaker.shutdown()
    }

    companion object {
        private const val GET_READY_SEC = 10
        private const val MAX_RECOVERY_SEC = 300
        private const val GO_AFTER_TARGET_SEC = 5
        private const val NO_HR_GIVE_UP_SEC = 15
        private const val ALARM_REPEAT_SEC = 15
        private const val ALARM_RESET_BPM = 5
        private const val Z2_ALERT_AFTER_SEC = 10
        private const val Z2_REPEAT_SEC = 30
        private const val Z2_NO_HR_SEC = 15
        private const val Z2_MAX_RAISE = 25
        /** A missed final slam comes within a few seconds of the one before it. */
        private const val MISSED_SLAM_WINDOW_MS = 4_000L
    }
}
