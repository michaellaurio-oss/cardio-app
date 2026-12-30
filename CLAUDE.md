# CLAUDE.md: Cardio Log (formerly Slam Log)

Michael's personal Android app for slam ball and rowing machine (Rogue Echo Rower) workouts with a COOSPO
H808S heart rate chest strap. Renamed from Slam Log: the display name, the GitHub repo
(michaellaurio-oss/cardio-app, was slamball-app; old URLs redirect) and his local folder
(`D:\Users\<username>\Claude\cardio-app`) changed. The package (`com.laurio.slamlog`), application id and
storage stay the same so updates install over the old app and keep his history.
He is the only user. Explain build and install steps plainly; he is not a day-to-day Android developer.

## What matters most

- **Headline metric: time from the last slam of a set until heart rate falls to the recovery target**
  (default 130 bpm, `UserSettings.recoveryTargetHr`). Keep it prominent; don't bury it.
- **Baseline test** (default 10 sets × 20 reps, 20 lb ball, rest until HR ≤ target) is the fair
  yardstick for "is my recovery improving?" while training volume grows. Only finished baseline tests
  matching the current baseline definition are compared (`Progress.baselines`). Training workouts are
  compared only at the same reps per set (`Progress.byReps`).
- Effort rating (1–10) is collected once, after the workout, on the summary screen. Not per set.
- No speech during a set (it interferes with mic slam detection). The only in-set cue is a boxing-ring
  bell at 3 reps left (`Speaker.threeLeft`, synthesized with AudioTrack, ~0.8 s; keep it short, the mic is desensitized while it plays), plus the optional per-rep click. `UserSettings.callEvery` is unused.
- Final recovery check (`Phase.RECOVERY`, after the last set or interval, all activities): at least 60 s, then
  on until HR ≤ target (`MAX_RECOVERY_SEC` cap). At 60 s it speaks the 1-minute drop + "Keep still until N"
  (still waiting) or "Workout done"; while waiting, "Keep still until N" every 60 s and nothing else; on reaching
  the target after 60 s, "N in T. Workout done." Then `finish(afterCheck = doneSaid)`: when "Workout done" was said,
  the summary speech queues after it (no "Done.", no interrupt); otherwise (cap, lost HR) it starts with "Done." Screen: "Waiting for N · HR now · T since last slam"; the early-end
  button reads "End now (no time to N for set 10)". Michael asked for this so it's clear the check isn't 1 minute.
- Rest-until-target rest lasts `WorkoutConfig.minRestSec` (default 60) or until HR reaches the target,
  whichever is longer: the countdown holds at 5 s until the target, then goes (5 min cap). The baseline
  test uses its own `UserSettings.baselineMinRestSec` (default 60); `Session.minRestSec` records it and
  `Progress.baselines` only compares matching tests (0 = not recorded, from before it was saved; allowed).
  `Progress.whyNotCompared` gives the reason a baseline is left out; Trends/Baseline screens show it.
- The baseline also has its own recovery target, `UserSettings.baselineTargetHr` (first load defaults
  to the training `recoveryTargetHr`). `startBaseline()` passes it as `WorkoutConfig.targetHr`; the
  engine uses `targetHr()` (config value, else the training target). Baseline UI/verdict use it.
- Workout lock: `Session.locked` (null = not chosen) and `Session.isLocked` (explicit value, else
  `baseline && completed`). Locked workouts hide the delete button and `deleteSession` refuses them.
- Optional HR alarm: `UserSettings.hrAlarm` / `hrAlarmBpm` (0 = use max HR; `alarmBpm`). `checkHrAlarm` in
  `tick()` plays `Speaker.klaxon()` (the bundled "ah-OO-gah" horn, `res/raw/klaxon.wav`, ~1.9 s, CC BY 4.0: keep the README credit) on reaching it, repeats every 15 s while above,
  re-arms 5 bpm below. Set on `AboutYouScreen`, with a test button.
- Two activities (`data.Activity`): SLAM (all of the above) and ROW. `Session.activity` (old workouts: slam),
  `distanceM`, `resistance`; `isRow`, `pace500`, `totalMeters`. Rowing settings are `UserSettings.row*`;
  `startRowing()` runs the same engine with `autoCount = false`, `targetReps = 0`, and the Workout screen's
  INTERVAL DONE button calls `endSet()` (recovery clock starts at the tap). Trends/baselines get slam
  sessions only. Screen flow: `StartScreen` (strap + choice only; no History/Settings, Michael wants those
  per workout) → `HomeScreen` (Slam Ball) or `RowingScreen`. History is filtered by where it was opened from.
  The Rogue Echo Rower's M2 monitor ("ROGUE CONSOLE nnnnnn", model IP0500, fw 1.0.47) speaks standard FTMS:
  Rower Data 0x2AD1 about 1/s with stroke rate+count, avg stroke rate, total distance, pace, avg pace,
  power, avg power, "resistance" (reads ~147, probably a drag factor), energy, HR (0), elapsed. It also has a
  vendor service 0000fff0-…-e50e24dcca9e (fff1 notify / fff2 write), unused. The monitor must be on
  Connect App and takes one connection at a time. `ble/RowerManager.kt` connects (saved address in
  `SettingsStore.rowerAddress`, auto-retry on drop) and parses; the VM's `onRowerData` counts meters per
  interval from increases of the monitor's distance (resets/rest rowing ignored), ends the interval at
  `distanceM`, and stores `SetResult.meters/strokes/avgSpm/avgWatts`. Without the rower, INTERVAL DONE.
  Drop warning: `checkRower()` at the start of each `tick()` (ROW only, once the rower has been connected this
  workout, `rowerSeen`): on loss `WorkoutUi.rowerLost`, `Speaker.zoneHigh` + "Rower connection lost" (repeat every
  60 s), red `RowerLostBanner` under the workout header, big INTERVAL DONE for distance intervals; on return
  "Rower reconnected". Based on the BLE connection state only (not on data going quiet).
  A rowing interval ends with the boxing bell (`Speaker.threeLeft`), not the long beep; the spoken time and
  pace wait `BELL_MS` so they don't talk over it. Michael asked for a bell he can hear over the rower.
  `ble/RowerProbe.kt` + `RowerTestScreen` (Rowing → Rower test) is the diagnostic that found all this.
- Rowing by time: `UserSettings.rowByTime`/`rowIntervalSec` → `WorkoutConfig.intervalSec` (then `distanceM` = 0),
  saved as `Session.intervalSec`. `tick()` beeps 3-2-1 and calls `endSet()` at the time; rower meters are still
  recorded and give pace. `shape` shows "8 × 1:00".
- Walk/Run (`Activity.RUN`, treadmill): `RunScreen`, `startRun()`, settings `UserSettings.run*` (speed/incline in
  tenths, distance in hundredths of a mile). `Activity.isMachine` covers ROW and RUN (intervals, no mic);
  `WorkoutUi.machine` / VM `machine` mean that (renamed from `rowing`). `Units` gives miles and pace per mile for
  RUN, meters and /500 m for ROW; `Session.pace()`/`avgPace`/`paceUnit` (was pace500). `RowerManager(kind =
  TREADMILL)` (`vm.treadmill`) reads FTMS Treadmill Data 0x2ACD (speed, distance, incline, power) with its own
  saved address. The Walk/Run screen shows the treadmill card and the Treadmill test.
  Michael's treadmill is a Sole F63 (fw 191113V2, "MCHP"). It does have Bluetooth and advertises FTMS 1826 with
  Treadmill Data 0x2ACD about 3/s as `00 01 lo hi`: flags 0x0100 (claims HR) + instantaneous speed in 0.01 km/h
  (40 01 = 3.20 km/h = 2.0 mph, e0 01 = 3.0 mph, confirmed Dec 2026), then stops: no HR byte, no distance, no
  incline (incline changes never appear), empty features read; Request Control (op 0x00) is accepted but not
  answered and changes nothing. So `parseTreadmill` keeps fields read before a short packet ends, and the VM adds
  up run meters from speed × time between readings (`beltMeters`, gaps > 3 s skipped) when no distance is sent.
  Incline: logged by hand with Incline − / + on the workout screen (`adjustIncline(±5)`, `WorkoutUi.inclineTenths`,
  starts at the set incline), averaged per run into `SetResult.inclineTenths` (summary "Incl." column, CSV
  interval_incline_pct). Sole's private UART service (49535343-fe7d…, as QZ's solef80treadmill uses it: frames
  "5b len … 5d" to 49535343-8841, replies on -1e4d): tested Dec 2026, "OK" acks alone got nothing; the hello
  "5b 01 f0 5d" got "5b 08 f0 90 01 01 78 05 0f 12 5d" (min 0.5 / max 12.0 mph, max incline 15), then the F63 went
  into app mode: FTMS stopped, it repeated "5b 02 03 04 5d" (QZ's "start"), and the console's speed and incline
  buttons were LOCKED until the phone disconnected. Data there only flows while an app runs the treadmill
  (QZ's F63 init stops it with f1 06, sets up a workout, restarts it). Decided: never write to it; the probe
  code that did was removed. HR is what matters for walk/run. Run screen asks run time/distance + run speed, walk time
  (one value written to both `runMinRestSec`/`runRestSec`) + walk speed (`runWalkSpeedTenthsMph`, saved as
  `Session.walkSpeedTenthsMph`), incline. Speech calls the speed to set at each run and walk. `WorkoutConfig.clockEndSec`: run intervals
  end on the clock, by time or distance ÷ set speed; meters/pace come from the set speed. `RowingTrendsScreen(activity=…)` and `RowerTestScreen(treadmill=…)`
  serve both machines.
- Machine baselines: `MachineBaseline` (`UserSettings.rowBaseline`/`runBaseline`, stored as JSON strings in prefs,
  defaults `ROW_DEFAULT`/`RUN_DEFAULT`), started by `startMachineBaseline(activity)` with `baseline = true`.
  `Progress.baselines/excludedBaselines(…, activity)`; `whyNotCompared` dispatches to `whyMachineNotCompared`.
  `BaselineScreen`, `BaselineTrendsScreen` take `activity`; `MachineBaselineSettingsScreen` edits the definition.
  MainActivity's `baselineActivity` picks which baseline the BASELINE* screens show.
- Warm-up (machines only): `UserSettings.rowWarmupSec`/`runWarmupSec`, `MachineBaseline.warmupSec` →
  `WorkoutConfig.warmupSec` → `Session.warmupSec`. `Phase.WARMUP` sits between GET_READY and the first `startSet()`
  (`startWarmup()`; GET_READY skips its 3-2-1 beeps when a warm-up follows). Baselines match on warm-up.
- Zone 2 (`Activity.ZONE2`, not `isMachine`): `Zone2Screen`, `startZone2()`, settings `UserSettings.zone2*`
  (`zone2LowBpm`/`zone2HighBpm` 0 = auto 60–70% of max HR via `zone2Low`/`zone2High`; `zone2Sec`; `zone2WarmupSec`
  is unused: Michael wanted no warm-up). One "set" (`sets = 1`, `WorkoutConfig.intervalSec` = length,
  `zone2Low/High`). `zone2Tick()`: the goal is time IN the zone: the clock counts up `z2In` (`WorkoutUi.zone2InSec`) and
  `endSet()` when it reaches `intervalSec`; out of zone it pauses. Before HR first reaches the zone
  (`WorkoutUi.zone2Waiting`) only "too high" alerts; after, it counts in/below/above and alerts after 10 s out (`Speaker.zoneLow/zoneHigh` + speech,
  repeat 30 s), "Back in zone 2". `endSet()` goes straight to `finish()`
  (no rest or recovery check). Saved as `Session.zone2LowBpm/HighBpm/InSec/BelowSec/AboveSec`, `zone2Pct`.
  Elevated HR day: `UserSettings.zone2ElevatedBpm` (default 10) applies when `zone2ElevatedDay` == today's epoch
  day (`zone2ElevatedToday`, `zone2Raise`, `zone2LowNow/HighNow`, which `startZone2()` uses); saved as
  `Session.zone2ElevatedBpm` (shown in `shape`, summary, CSV). Michael asked for it for stress / poor sleep days.
  Mid-workout: `adjustZone2Raise(±1)` (0–25; from 0 the first + jumps to the saved `zone2ElevatedBpm`) shifts `cfg.zone2Low/High`, updates `WorkoutUi.zone2Raise` and today's
  setting, and speaks the new zone after 1.5 s without taps; `Zone2RaiseRow` on the workout screen (both orientations).
  Machine: `UserSettings.zone2Machine` ("none"/"row"/"run") → `WorkoutConfig.zone2Machine` (Activity?) →
  `Session.zone2Machine` (old zone 2 sessions read as "run", Michael's call); `Session.zone2On/zone2Meters/zone2Pace`.
  The VM's `feed` (the workout's own machine, or zone 2's) decides which machine's data is collected, the units,
  `activeMachine`, the rower drop warning and the incline row; zone 2 counts meters only after `z2Reached`.
  `Zone2Screen` has the Machine choice and `MachineLink` (connect/find/reconnect). Michael chose this over putting
  zone 2 under Rowing and Walk/Run (one home, shared settings, "None" for other exercise); Walk/Run keeps its name.
  No baselines or trends for zone 2.
- Screen layout (Dec 2026 restructure): `StartScreen` offers Slam Ball · Intervals · Endurance. Intervals =
  `RowingScreen` / `RunScreen` / `BikeScreen`, each topped by `IntervalsHeader` (Rower · Walk/Run · Bike,
  `UserSettings.intervalMachine` remembers the last; MainActivity `pickMachine`). Endurance = `Zone2Screen`
  (title ENDURANCE; `Activity.ZONE2` key stays "zone2"). Target: `UserSettings.zone2Free` → `WorkoutConfig/WorkoutUi/
  Session.zone2Free`: `zone2Tick` sets `z2Reached` at once, clock = `setElapsedSec`, no alerts, `FreeStatus` (HR + its
  zone), no raise row; zone time still recorded. Length: `UserSettings.zone2Open` → `intervalSec = 0` (no goal, big
  FINISH AND SAVE, spoken time every 15 min in Free). `HistoryScreen(machineFilter = true)` for Endurance.
- Outdoor (`Activity.OUTDOOR`, only ever a zone 2 "machine", `zone2Machine = "outdoor"`): `gps/OutdoorTracker`
  (`vm.outdoor`): LocationManager GPS 1 s (fixes over 25 m accuracy ignored; distance only while moving, jumps
  over 12 m/s dropped; smoothed speed), barometer `TYPE_PRESSURE` (EMA, offset tied once to GPS altitude, MSL on
  Android 14+) else GPS altitude; climb/descent with a 2 m (baro) / 6 m (GPS) dead band, `resetCounts()` when the
  clock starts. Emits `RowerData(total m, speedKmh)` into `onRowerData`. VM: `movingSec` (> 0.8 mph),
  `elevSamples` every 10 s → `Session.climbM/descentM/movingSec/elevSamples/elevSource`; `WorkoutUi.climbM/gpsFix`.
  `GpsLink` on Zone2Screen asks for location and runs GPS while shown (`stopOutdoorIfIdle` on leave). Service
  adds `FOREGROUND_SERVICE_TYPE_LOCATION` only when the permission is granted. Summary `ElevationChart`.
- Bike (`Activity.BIKE`, `isMachine`): YOSUDA-BK-xxxx, fw 0.1.20, FTMS Indoor Bike Data 0x2AD2 alternating two
  packets: flags 0x0057 (avg speed, cadence u16/2 rpm, total distance u24 m, power s16 W) and flags 0x0B00 (bytes `00 0b`:
  speed u16/100 km/h, energy, HR 0, elapsed). `RowerManager(kind = BIKE)` (`vm.bike`, `parseBike` merges both
  with the last reading); cadence goes in `RowerData.strokeRate` → `SetResult.avgSpm`. Distance is NOT taken from the bike's total-distance
  counter (it read ~5-6× too high on a real ride, Dec 2026): `onRowerData` adds up speed × time (`beltMeters`), like
  the F63. No resistance sent: the
  set value is recorded. Settings are a `MachineBaseline` (`UserSettings.bikeSetup`, JSON pref), started by
  `startBike()`; `bikeBaseline` for the test (`startMachineBaseline(BIKE)`). `Units.miles(a)` covers RUN and BIKE;
  `Units.paceText` shows the bike as mph. Drop warning (`checkRower`) covers ROW and BIKE feeds. Zone 2 machine "bike".
- Rowing analytics: `RowingTrendsScreen` (Screen.ROW_TRENDS), grouped by interval kind (same distance or same time). Verdict = latest vs
  average of the previous 3, under 2% = "about the same". Power per heartbeat = `avgWatts / avgHr`.
  Reuses `TrendChart`/`Choice`/`Legend` (internal in TrendsScreen.kt) and `HalfTable`.
- Age comes from the stored birthday (`UserSettings.birthDate`), never a stored age.

## Architecture

Single-activity Jetpack Compose app, no DI, no database library.

- `MainActivity.kt`: screen enum + navigation, permission requests (Bluetooth scan/connect, mic).
  Rotation: only the WORKOUT screen rotates (AppRoot sets `requestedOrientation`: UNSPECIFIED there, PORTRAIT
  elsewhere; Michael doesn't want the setup screens in landscape). The manifest handles `configChanges` so the
  activity is not recreated and nothing resets; `WorkoutScreen` splits into two columns in landscape
  (`mainPart` / `sidePart`, each in `ShrinkToFit`: never scrolls, scales down if too tall; the finished-sets
  card is portrait only), except zone 2 during WORK: a fixed, non-scrolling layout (`Zone2ClockCard` sized to fit
  on the left; `Zone2Status` + `Zone2RaiseRow` + Finish/End workout side by side on the right, in `ShrinkToFit`; no heart rate card). Portrait zone 2
  uses `Zone2Live` = `Zone2Clock` + `Zone2Status`. The "Listening for slams" line shows for slam ball only.
- `workout/WorkoutViewModel.kt`: the workout engine. A 1-second ticker drives phases
  `GET_READY → WORK → REST … → RECOVERY → DONE`. Records HR samples, zones, calories, per-set
  results, 1-minute HR drop, and time-to-target. `startBaseline()` runs the fixed baseline config.
- `workout/Progress.kt`: baseline filtering, the improvement verdict (≥3 s and ≥5% to count as a
  change), by-reps grouping, CSV export.
- `workout/Physiology.kt`: zones by % of max HR; Keytel calorie formula.
- `ble/HeartRateManager.kt`: standard BLE Heart Rate service (0x180D / 0x2A37); saves the strap
  address and auto-reconnects.
- `audio/SlamDetector.kt`: AudioRecord at 16 kHz, 20 ms frames, adaptive noise floor, 700 ms
  refractory period; requires louder hits while `Speaker.isBusy()`.
- `audio/Speaker.kt`: TextToSpeech + ToneGenerator.
- `workout/WorkoutService.kt`: foreground service (microphone|connectedDevice) + partial wake lock while a
  workout runs, so it survives switching apps / screen off. Holds no state: the VM starts it in
  `startWorkout()`, updates the notification via `pushStatus()`, stops it in `finish()`/`cancel()`/`onCleared()`.
- `data/`: `Models.kt` (JSON (de)serialization, so new fields must default safely for old saved
  workouts), `SessionStore.kt` (sessions.json in app storage), `SettingsStore.kt` (SharedPreferences).
- `ui/`: one file per screen (personal details live on `AboutYouScreen`, opened only from `StartScreen`; the baseline test has
  `BaselineScreen` (Home → BASELINE), `BaselineSettingsScreen` (from its bottom button) and `BaselineTrendsScreen`
  (Screen.BASELINE_TRENDS: animated pair-of-tests scatter + "% better than first" chart; numbers from
  `workout/BaselineTrends.kt`, which counts only sets whose peak went above the target; its sample tests are never saved)), plus `Components.kt`, `SlamEffects.kt` (burst/pop/shake), `Effort.kt`.

When adding a field to `Session`, `SetResult` or `UserSettings`: give it a default, write it in
`toJson`/`SettingsStore`, and read it with a fallback, so existing data on the phone keeps loading.

## Build and install

Portable toolchain on Michael's Windows PC (no Android Studio). Exact paths, his Windows username and
his phone's adb id are in `CLAUDE.local.md` (on his PC only, not committed); read it when building there.
- JDK 17: `D:\Users\<username>\Android\jdk-17`
- Android SDK: `D:\Users\<username>\Android\sdk` (platform 35, build-tools 35, platform-tools/adb)
- `local.properties` (not committed): `sdk.dir=D\:\\Users\\<username>\\Android\\sdk`
- Build: `$env:JAVA_HOME='D:\Users\<username>\Android\jdk-17'; .\gradlew.bat assembleDebug`
- Install: `adb install -r app\build\outputs\apk\debug\app-debug.apk` (keeps data). Or double-click
  `install.bat`, which does both.
- Signing: debug builds use `app/debug.keystore` (committed on purpose, standard `android` passwords),
  copied from his PC's `~/.android/debug.keystore`, which signed the installed app. Never remove or
  replace it: a different key means updates fail and the only way in is an uninstall. Recovery steps
  for a new PC are in `RECOVERY.md`; keep them current if the toolchain changes.
- Phone: Samsung. If adb shows `unauthorized`, he needs to tap Allow on the phone.
- Sharing: `.github/workflows/release.yml` builds the APK on GitHub and publishes a Release (Actions →
  Build APK for sharing → Run workflow, or push a `v*` tag). The repo is public on purpose (portfolio).

Versions match his other app (Range Log) so cached dependencies are reused: AGP 8.7.3, Kotlin 2.0.21,
Compose BOM 2024.12.01, core-ktx 1.15.0, Gradle 8.11.1.


## Conventions

- Michael also designs features in claude.ai chats in the "Cardio Workout App" project; those chats save
  decisions as project docs. At the start of a session, and whenever he refers to something not in this
  conversation, read the project docs (Projects tool) and check `git log` before answering or building:
  the repo shows what's actually built. When you build something a doc describes, update the doc's status.

- Keep the README's user-facing feature list in sync when features change.
- Keep personal details (paths with his username, device ids, email) out of committed files; put them
  in `CLAUDE.local.md` or `install.local.bat`, both gitignored.
- Don't uninstall the app to fix install problems: that deletes his workout history. Use `install -r`.
