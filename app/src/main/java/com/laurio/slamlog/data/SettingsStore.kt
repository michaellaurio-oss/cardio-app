package com.laurio.slamlog.data

import android.content.Context

class SettingsStore(context: Context) {
    private val p = context.getSharedPreferences("slamlog", Context.MODE_PRIVATE)

    fun loadSettings() = UserSettings(
        birthDate = p.getString("birthDate", null),
        weightLbs = p.getInt("weightLbs", 180),
        male = p.getBoolean("male", true),
        maxHrOverride = p.getInt("maxHrOverride", 0),
        sensitivity = p.getFloat("sensitivity", 0.5f),
        voice = p.getBoolean("voice", true),
        callEvery = p.getInt("callEvery", 5),
        repTick = p.getBoolean("repTick", true),
        recoveryTargetHr = p.getInt("recoveryTargetHr", 130),
        slamEffects = p.getBoolean("slamEffects", true),
        baselineSets = p.getInt("baselineSets", 10),
        baselineReps = p.getInt("baselineReps", 20),
        baselineBallLbs = p.getInt("baselineBallLbs", p.getInt("ballWeightLbs", 20)),
        baselineRestUntilTarget = p.getBoolean("baselineRestUntilTarget", true),
        baselineMinRestSec = p.getInt("baselineMinRestSec", 60),
        baselineTargetHr = p.getInt("baselineTargetHr", p.getInt("recoveryTargetHr", 130)),
        hrAlarm = p.getBoolean("hrAlarm", false),
        hrAlarmBpm = p.getInt("hrAlarmBpm", 0),
        rowIntervals = p.getInt("rowIntervals", 8),
        rowDistanceM = p.getInt("rowDistanceM", 500),
        rowByTime = p.getBoolean("rowByTime", false),
        rowIntervalSec = p.getInt("rowIntervalSec", 300),
        rowResistance = p.getInt("rowResistance", 5),
        rowRestUntilTarget = p.getBoolean("rowRestUntilTarget", true),
        rowMinRestSec = p.getInt("rowMinRestSec", 60),
        rowRestSec = p.getInt("rowRestSec", 90),
        rowTargetHr = p.getInt("rowTargetHr", p.getInt("recoveryTargetHr", 130)),
        rowWarmupSec = p.getInt("rowWarmupSec", 0),
        runIntervals = p.getInt("runIntervals", 6),
        runByTime = p.getBoolean("runByTime", true),
        runIntervalSec = p.getInt("runIntervalSec", 120),
        runDistanceHundredthsMi = p.getInt("runDistanceHundredthsMi", 25),
        runSpeedTenthsMph = p.getInt("runSpeedTenthsMph", 60),
        runWalkSpeedTenthsMph = p.getInt("runWalkSpeedTenthsMph", 30),
        runInclineTenths = p.getInt("runInclineTenths", 10),
        runRestUntilTarget = p.getBoolean("runRestUntilTarget", true),
        runMinRestSec = p.getInt("runMinRestSec", 60),
        runRestSec = p.getInt("runRestSec", 90),
        runTargetHr = p.getInt("runTargetHr", p.getInt("recoveryTargetHr", 130)),
        runWarmupSec = p.getInt("runWarmupSec", 0),
        rowBaseline = MachineBaseline.fromJson(p.getString("rowBaseline", null), MachineBaseline.ROW_DEFAULT),
        runBaseline = MachineBaseline.fromJson(p.getString("runBaseline", null), MachineBaseline.RUN_DEFAULT),
        bikeSetup = MachineBaseline.fromJson(p.getString("bikeSetup", null), MachineBaseline.BIKE_SETUP_DEFAULT),
        bikeBaseline = MachineBaseline.fromJson(p.getString("bikeBaseline", null), MachineBaseline.BIKE_DEFAULT),
        intervalMachine = p.getString("intervalMachine", "row") ?: "row",
        zone2LowBpm = p.getInt("zone2LowBpm", 0),
        zone2HighBpm = p.getInt("zone2HighBpm", 0),
        zone2Sec = p.getInt("zone2Sec", 45 * 60),
        zone2WarmupSec = p.getInt("zone2WarmupSec", 5 * 60),
        zone2ElevatedBpm = p.getInt("zone2ElevatedBpm", 10),
        zone2ElevatedDay = p.getLong("zone2ElevatedDay", 0L),
        zone2Machine = p.getString("zone2Machine", "none") ?: "none",
        zone2Free = p.getBoolean("zone2Free", false),
        zone2Open = p.getBoolean("zone2Open", false),
    )

    fun saveSettings(s: UserSettings) {
        p.edit()
            .putString("birthDate", s.birthDate)
            .putInt("weightLbs", s.weightLbs)
            .putBoolean("male", s.male)
            .putInt("maxHrOverride", s.maxHrOverride)
            .putFloat("sensitivity", s.sensitivity)
            .putBoolean("voice", s.voice)
            .putInt("callEvery", s.callEvery)
            .putBoolean("repTick", s.repTick)
            .putInt("recoveryTargetHr", s.recoveryTargetHr)
            .putBoolean("slamEffects", s.slamEffects)
            .putInt("baselineSets", s.baselineSets)
            .putInt("baselineReps", s.baselineReps)
            .putInt("baselineBallLbs", s.baselineBallLbs)
            .putBoolean("baselineRestUntilTarget", s.baselineRestUntilTarget)
            .putInt("baselineMinRestSec", s.baselineMinRestSec)
            .putInt("baselineTargetHr", s.baselineTargetHr)
            .putBoolean("hrAlarm", s.hrAlarm)
            .putInt("hrAlarmBpm", s.hrAlarmBpm)
            .putInt("rowIntervals", s.rowIntervals)
            .putInt("rowDistanceM", s.rowDistanceM)
            .putBoolean("rowByTime", s.rowByTime)
            .putInt("rowIntervalSec", s.rowIntervalSec)
            .putInt("rowResistance", s.rowResistance)
            .putBoolean("rowRestUntilTarget", s.rowRestUntilTarget)
            .putInt("rowMinRestSec", s.rowMinRestSec)
            .putInt("rowRestSec", s.rowRestSec)
            .putInt("rowTargetHr", s.rowTargetHr)
            .putInt("rowWarmupSec", s.rowWarmupSec)
            .putInt("runIntervals", s.runIntervals)
            .putBoolean("runByTime", s.runByTime)
            .putInt("runIntervalSec", s.runIntervalSec)
            .putInt("runDistanceHundredthsMi", s.runDistanceHundredthsMi)
            .putInt("runSpeedTenthsMph", s.runSpeedTenthsMph)
            .putInt("runWalkSpeedTenthsMph", s.runWalkSpeedTenthsMph)
            .putInt("runInclineTenths", s.runInclineTenths)
            .putBoolean("runRestUntilTarget", s.runRestUntilTarget)
            .putInt("runMinRestSec", s.runMinRestSec)
            .putInt("runRestSec", s.runRestSec)
            .putInt("runTargetHr", s.runTargetHr)
            .putInt("runWarmupSec", s.runWarmupSec)
            .putString("rowBaseline", s.rowBaseline.toJson().toString())
            .putString("runBaseline", s.runBaseline.toJson().toString())
            .putString("bikeSetup", s.bikeSetup.toJson().toString())
            .putString("bikeBaseline", s.bikeBaseline.toJson().toString())
            .putString("intervalMachine", s.intervalMachine)
            .putInt("zone2LowBpm", s.zone2LowBpm)
            .putInt("zone2HighBpm", s.zone2HighBpm)
            .putInt("zone2Sec", s.zone2Sec)
            .putInt("zone2WarmupSec", s.zone2WarmupSec)
            .putInt("zone2ElevatedBpm", s.zone2ElevatedBpm)
            .putLong("zone2ElevatedDay", s.zone2ElevatedDay)
            .putString("zone2Machine", s.zone2Machine)
            .putBoolean("zone2Free", s.zone2Free)
            .putBoolean("zone2Open", s.zone2Open)
            .apply()
    }

    fun loadConfig() = WorkoutConfig(
        sets = p.getInt("sets", 5),
        targetReps = p.getInt("targetReps", 15),
        restSec = p.getInt("restSec", 60),
        ballWeightLbs = p.getInt("ballWeightLbs", 20),
        autoCount = p.getBoolean("autoCount", true),
        restUntilTarget = p.getBoolean("restUntilTarget", false),
        minRestSec = p.getInt("minRestSec", 60),
    )

    fun saveConfig(c: WorkoutConfig) {
        p.edit()
            .putInt("sets", c.sets)
            .putInt("targetReps", c.targetReps)
            .putInt("restSec", c.restSec)
            .putInt("ballWeightLbs", c.ballWeightLbs)
            .putBoolean("autoCount", c.autoCount)
            .putBoolean("restUntilTarget", c.restUntilTarget)
            .putInt("minRestSec", c.minRestSec)
            .apply()
    }

    var deviceAddress: String?
        get() = p.getString("deviceAddress", null)
        set(v) = p.edit().putString("deviceAddress", v).apply()

    var deviceName: String?
        get() = p.getString("deviceName", null)
        set(v) = p.edit().putString("deviceName", v).apply()

    /** The rowing machine's monitor (FTMS), saved once connected. */
    var rowerAddress: String?
        get() = p.getString("rowerAddress", null)
        set(v) = p.edit().putString("rowerAddress", v).apply()

    var rowerName: String?
        get() = p.getString("rowerName", null)
        set(v) = p.edit().putString("rowerName", v).apply()

    /** The treadmill (FTMS), saved once connected. */
    var treadmillAddress: String?
        get() = p.getString("treadmillAddress", null)
        set(v) = p.edit().putString("treadmillAddress", v).apply()

    var treadmillName: String?
        get() = p.getString("treadmillName", null)
        set(v) = p.edit().putString("treadmillName", v).apply()

    var bikeAddress: String?
        get() = p.getString("bikeAddress", null)
        set(v) = p.edit().putString("bikeAddress", v).apply()

    var bikeName: String?
        get() = p.getString("bikeName", null)
        set(v) = p.edit().putString("bikeName", v).apply()
}
