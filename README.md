# Cardio Log

An Android app for slam ball, interval (rower, treadmill walk/run, exercise bike) and endurance workouts, built around a Bluetooth
chest strap (COOSPO H808S, or any strap that uses the standard Bluetooth Heart Rate service). For slam
ball it counts slams by listening through the microphone; for rowing it runs your intervals and reads
the rower over Bluetooth; for walk/run it runs run and walk intervals and calls out the treadmill speeds;
for the bike it reads speed, cadence, watts and distance; for endurance (zone 2) it alerts you whenever your
heart rate drifts below or above the zone.
Every workout coaches with voice and beeps, and tracks how fast your heart rate recovers after each set
or interval. (It started as "Slam Log".)

<p>
  <img src="docs/screenshots/slam.jpg" width="200" alt="Counting slams during a set">
  <img src="docs/screenshots/rest.jpg" width="200" alt="Rest screen timing recovery to 130 bpm">
  <img src="docs/screenshots/summary.jpg" width="200" alt="Baseline test summary: last slam to 130 bpm, first half vs second half">
  <img src="docs/screenshots/sets.jpg" width="200" alt="Heart rate chart, time in zones, and per-set results">
</p>

## Try it

Download the latest APK from [Releases](https://github.com/michaellaurio-oss/cardio-app/releases/latest)
on an Android phone (8.0 or newer) and open it to install. Android will ask you to allow installs from
your browser, and Play Protect may warn that the app is unknown; tap **Install anyway**. Any Bluetooth
chest strap that uses the standard heart rate service works.

Releases are built by GitHub Actions ([release.yml](.github/workflows/release.yml)) from the code in this repo.

## The headline metric: last slam → 130

The same recovery clock runs in all three workouts: from the last slam, the end of a rowing interval, or
the end of a run, until your heart rate falls to that workout's recovery target. The slam ball version:

After every set, the app starts a clock at your **last slam** and stops it when your heart rate falls to
your recovery target (130 bpm by default; change it in the Training workout section on Home). You see it:

- live on the rest screen, counting up, with a voice callout when you hit it ("130 in 48 seconds")
- per set on the workout summary, plus average, fastest and slowest
- on every History card, and charted across workouts on **Trends**

The final set is measured too: the recovery check after it runs at least a minute, and on until you
reach the target (up to 5 minutes). The same check follows the last rowing and walk/run interval.

- At one minute you hear the 1-minute drop, then "Keep still until 130" if you're not there yet, or
  "Workout done" if you already are.
- While it waits, the screen shows "Waiting for 130 · 138 now · 1:42 since last slam", and the reminder
  "Keep still until 130" repeats once a minute (nothing else is said).
- When you reach the target: "130 in 1 minute 42. Workout done.", then the summary.
- The button to stop early reads "End now (no time to 130 for set 10)": ending early means the last
  set has no time to target.

**Rest until HR ≤ 130** (Home screen switch): instead of a fixed rest,
rest lasts a **minimum rest** (60 s by default; set it on the Home screen) or until you're down to
130, whichever is longer. If you're not at 130 when the minimum runs out, the clock holds and counts
up until you are, then gives you 5 seconds to go. Every set gets a time-to-130.

## Baseline test: is my recovery improving?

Training workouts get bigger over time (more reps per set), and bigger sets take longer to recover from,
so they can't answer "is my recovery improving?" on their own. The **baseline test** can.

- It's the same workout every time: **10 sets × 20 reps**, same ball, resting at least 60 s and until
  HR ≤ 130. The baseline has its own minimum rest and its own recovery target (both in Baseline
  settings), so changing the training ones on the Home screen doesn't affect it.
  Home → **BASELINE** opens its own screen with your progress and the Start button. Its definition
  lives under **Baseline settings** at the bottom of that screen; only tests that match the current
  definition are compared.
- Repeat it every couple of weeks. Trends → **Is my recovery improving?** compares the latest baseline
  with the first one (average time from last slam to 130, plus the first-minute heart rate drop) and
  answers in a sentence. Changes under 3 seconds or 5% count as "about the same".
- **Baseline trends** (Baseline → Baseline trends: test vs. test) compares tests with each other. A
  chart of peak heart rate against seconds to 130 for every set shows two consecutive tests at a time
  (earlier gray and dashed, later blue and solid, each with a best-fit line), gliding to the next pair
  every 4 seconds; Pause or drag the slider to pick a pair. Cards show average recovery, recovery rate
  (how far HR had to fall, peak − 130, per second it took: adjusts for effort) and average peak, with
  the change. Below it, every measure as "% better than the first test" (the average of the first two once there are 4+), up always better. Sets where
  HR never went above 130 are left out, and a test with fewer than 2 such sets isn't charted (the screen
  says which). The heart rate drop counts only when measured over a full minute. "+ 2 sample tests" adds
  two made-up tests to preview it.
- **By reps per set** (Trends) compares training workouts only with others at the same reps per set.
- A workout can be marked or unmarked as a baseline from its summary screen. Baselines only count
  when every set was finished.
- Any workout can be **locked** from its summary screen; a locked workout has no delete button until
  you unlock it. Finished baseline tests are locked automatically. History marks them LOCKED.

## The first screen: Slam Ball · Intervals · Endurance

The first screen connects the heart rate strap and offers three workouts: **Slam Ball** (everything
above), **Intervals** and **Endurance**. **Intervals** opens with a machine choice at the top:
**Rower · Walk/Run · Bike**. Each machine keeps its own settings, connection, baseline test, history and
trends, and Intervals opens on the machine you used last. History and settings belong to each workout,
so they're on those screens rather than the first screen.

## Bike (Intervals → Bike)

- For an exercise bike that speaks the standard Bluetooth fitness machine format (tested with a YOSUDA
  bike, "YOSUDA-BK-…"). Connect it on the Bike screen (Find bike; pedal to wake its display first).
- Intervals by **time** (default 6 × 3:00) or **distance** (quarter-mile steps), **resistance** (set the
  same number on the bike's knob: the bike doesn't send it), **warm-up**, **recovery target** and rest
  until your heart rate recovers, like rowing.
- During a ride: mph, rpm and watts live, distance intervals end by themselves when the bike is connected,
  and a warning if the bike's Bluetooth drops. Each interval ends with the bell and its distance and
  average speed.
- Summary: miles, average mph, rpm, average and best watts, and per-interval mph, rpm and time to target.
- Its own **Baseline test**, **History** and **Trends** (recovery, average speed, power per heartbeat,
  cadence, miles per week).

## Rowing machine (Intervals → Rower)

- Intervals by **distance** or by **time**. Set **intervals**, **distance each** (or **time each**),
  **resistance** and rest on the Rowing screen, the same as you
  set them on the rower's monitor. Rowing has its own recovery target and rest settings.
- **Connect the rower** (Rowing screen → Find rower; on the Rogue Echo Rower's monitor choose
  Connect App first). It reads the monitor over the standard Bluetooth fitness-machine service, so the
  phone shows meters to go, pace, stroke rate and watts, and each interval **ends by itself** at its
  distance. Just row: the app runs the intervals and the rests.
- Without the rower connected, the phone shows the interval time; tap **INTERVAL DONE** when you finish.
- **Connection lost warning:** if the rower's Bluetooth drops during a workout, you hear two falling
  notes and "Rower connection lost" (again each minute while it's down), and a red banner shows
  "ROWER CONNECTION LOST · reconnecting…". The app keeps trying; you hear "Rower reconnected" when it's
  back. Meanwhile time intervals still end on the clock, and distance intervals get a big INTERVAL DONE.
- Either way, the end of the interval starts the rest and the same clock to your recovery target as
  after a slam ball set (rest until HR ≤ target, with a minimum rest, works the same way).
- Each interval records its time, **pace per 500 m**, meters, strokes, stroke rate and watts (when the
  rower is connected), average and peak heart rate, 1-minute drop and time to target. The Rowing screen lists recent rowing workouts.
- **Rower test** (bottom of the Rowing screen): connects to the rower's monitor over Bluetooth and
  shows what it sends, with a Copy report button. It's a step toward reading distance, pace and stroke
  rate straight from the rower.
- **Rowing trends** (Rowing screen → Trends, or Rowing History → See trends), compared at the same
  interval distance: time from interval end to the recovery target, pace per 500 m (average and best
  interval), power per heartbeat (watts ÷ heart rate, the clearest fitness signal), stroke rate, the
  latest workout's first half vs second half, meters per week, and bests. Each chart says whether the
  latest workout beat your previous three.
- Rowing has its own History (and CSV export), separate from slam ball's, and isn't in the slam ball
  Trends or baseline comparisons.
- **About you** (birthday, weight, max HR, heart rate warning) is on the first screen, since it applies
  to both workouts.

## Walk / Run (treadmill)

The third workout on the first screen: run intervals on a treadmill, walking between them until your
heart rate comes back down.

- **Run**: run time (default 2:00, 30-second steps) or run distance (default 0.25 mi, 0.05 mi steps),
  and **run speed**. **Walk**: **walk time** and **walk speed**, with "keep walking until HR ≤ target"
  (the walk lasts the walk time or until you've recovered, whichever is longer) or an exact walk.
  Plus **incline**, the number of intervals and walk/run's own recovery target. Speeds and incline are
  saved with the workout.
- The app calls out the speed to set as each run starts ("Run 2. Speed 6 point 5. Go!") and as each
  walk starts ("Walk, speed 3."). The end of each run rings the bell, says your pace per mile, and
  starts the clock to your recovery target, the same as rowing and slam ball.
- Every run interval ends by itself: by time on the clock, by distance when that distance at the
  set speed is up (3-2-1 beeps first). Distance and pace come from the speed you set; the treadmill
  doesn't need Bluetooth. Heart rate (and the recovery clock) comes from the chest strap as usual.
- Its own History and Trends (pace per mile, recovery to target, miles per week, bests).
- **Treadmill over Bluetooth (optional):** connect the treadmill on the Walk/Run screen (Find treadmill;
  close the Sole app first, it takes one connection at a time). Connected, the workout shows the real belt
  speed, distance and pace per mile come from the belt, and runs set by distance end when you've covered
  it. Tested with a Sole F63, which sends speed only: distance is worked out from speed over time and
  incline stays what you set. Without it, runs work on the clock and the speeds you set.
- **Incline − / +** on the workout screen: the treadmill doesn't send incline, so when you change it on
  the console, tap these too. Each run saves its average incline (summary table and CSV export).
- **Treadmill test** (bottom of the Walk/Run screen): connects to the treadmill over Bluetooth and shows
  what it sends, with a Copy report button. It only listens (apart from an optional standard "request
  control" command, which changes nothing on the F63).

## Warm-up (rowing and walk/run)

Rowing and Walk/Run each have a **Warm-up** setting (off by default, 30-second steps up to 30 min).
After "Get ready" the screen shows WARM-UP with a countdown ("Warm up for 5 minutes", with the walk speed
for walk/run, and a one-minute warning), then 3-2-1 beeps and the first interval. You can end it early.
Heart rate and calories include the warm-up; recovery timing starts with the intervals. Baseline tests
have their own warm-up setting, and only tests with the same warm-up are compared.

## Baseline tests for rowing and walk/run

Rowing and Walk/Run each have a **BASELINE TEST** button, like slam ball's: a fixed workout you repeat
every couple of weeks so recovery can be compared fairly while training changes. Each has its own
**Baseline settings** (rowing: intervals, distance or time, resistance, rest, target; walk/run: intervals,
run time or distance, run and walk speed, incline, walk, target), the same "is my recovery improving?"
verdict, and the same Baseline trends screen (test vs. test). Only tests that match the current
baseline settings are compared; finished baseline tests are locked by default.

## Endurance (zone 2)

**ENDURANCE** on the first screen (it was called Zone 2) is one steady session (any exercise: rower, treadmill, bike) that keeps
your heart rate in zone 2. The zone is 60–70% of your max heart rate by default, or your own low and high
limits. Choose the time in zone 2 (default 45 min, 5-minute steps up to 3 hours).

- **Target: Zone 2 or Free.** Zone 2 is everything below. Free is a plain clock from GO with no zone alerts
  (heart rate and its zone on screen); afterwards you see your time in each zone, including zone 2.
- **Length: Time goal or Open-ended.** Open-ended has no goal: the clock runs until you tap FINISH AND SAVE.
- **Outdoor (GPS)** for hikes, walks and runs outside: distance, speed, pace and moving time from the phone's
  GPS; climb and descent from the phone's barometer (GPS altitude if it has none); an elevation chart on the
  summary; "Climbed N feet" at the end. Asks for location permission the first time ("While using the app",
  Precise); keeps recording with the screen off. GPS runs only while the Endurance screen is open on Outdoor
  and during the session.
- The Endurance history can be filtered by machine (All · None · Rower · Treadmill · Bike · Outdoor).
- **Machine: None · Rower · Treadmill · Bike · Outdoor (GPS).** Pick a machine and connect it right on the Endurance
  screen: from when you first reach the zone it records distance and pace (rower: meters, pace /500 m,
  stroke rate, watts; treadmill: belt speed, miles, pace /mi, and the incline you log with − / +; bike:
  miles, average mph, rpm, watts). The
  summary and history show them, so you can see whether the same heart rate carries you farther over the
  weeks. "None" is heart rate only, for shiko or a walk outside. Zone 2 workouts from before the
  machine choice are counted as treadmill.
- **Elevated heart rate today?** When stress or poor sleep push your heart rate up, switch on "Raise my
  zone today" and both limits go up by 10 bpm (adjustable, 3–25). It applies today only and switches itself
  off tomorrow; workouts done with it are marked "elevated +10" in the summary, history and CSV export.
  You can also change it mid-workout: the **Elevated HR − / +** buttons on the workout screen move the zone.
  From the normal zone the first + jumps to your usual raise (+10); after that each tap moves 1 bpm (up to
  +25). The app says the new zone once you stop tapping.
- The clock counts **up**, and only while your heart rate is in the zone: time below or above it doesn't
  count, and the clock shows "paused". The session ends when your time in zone 2 reaches the goal.
- After you press Start the clock waits at 0:00 until your heart rate reaches the zone ("Zone 2. Clock
  running"). While you climb there are no alerts (only "too high" if you overshoot).
- Once you've reached the zone, if heart rate stays **below** the zone for 10 seconds you hear two rising notes and
  "Too low, 112. Speed up."; **above** it, two falling notes and "Too high, 131. Slow down." The alert
  repeats every 30 seconds while you're out, and you hear "Back in zone 2" when you return.
- If the strap stops sending for 15 seconds you hear "No heart rate. Check the strap" (again each minute).
- The screen shows your time in zone 2 against the goal with a progress bar, a big IN ZONE 2 / TOO LOW / TOO HIGH banner in green, blue or orange,
  a bar with your heart rate against the zone, and time in the zone so far.
- The summary's heart rate chart is shaded by your zone 2 limits: orange above, green in the zone, blue below.
- The summary shows the percent of time in zone 2, and time in, below and above it. Zone 2 workouts have
  their own history and are in the CSV export.

## Everything else

- **Landscape during a workout**: the workout screen turns with the phone (big number on the left, heart
  rate and buttons on the right, with no scrolling: anything too tall is shrunk to fit) and turning
  mid-workout loses nothing. The list of finished sets shows in portrait only. The other screens stay portrait.
  Zone 2 sideways fits on one screen: the in-zone clock fills the left; the zone banner, zone bar, to go /
  in zone % / elapsed and the Finish and End workout buttons are on the right.
- **Rep-based sets**: choose sets, reps per set, rest and ball weight. The set ends itself at the target.
- **Automatic rep counting** from the microphone, with +1 / −1 buttons to fix misses.
- **Slam effects**: a flash, shockwave rings and flying debris behind the rep count on every slam,
  with a screen shake; a bigger green burst when a set is finished. Can be turned off.
- **Heart rate zones** from your max heart rate, time in each zone, and a heart rate chart per workout.
- **Max heart rate warning** (optional, in About you): pick a limit and a klaxon sounds if your heart
  rate reaches it during a workout, repeating every 15 seconds while it stays there.
  Age comes from your **birthday**, so max HR (220 − age) and the zones update each year;
  a known real max HR can be entered instead.
- **1-minute recovery**: how far heart rate dropped in the first minute after each set.
- **Time per set** (Trends): how long each finished set takes, start beep to last rep, compared only at
  the same reps per set, with seconds per rep charted over time. Baseline tests show it too.
- **First half vs second half**: on each workout summary, and in Trends for the latest workout and latest
  baseline: set time, time to 130 and average HR for the first half of the sets against the second half,
  plus a chart of how much the second half slows down over time.
- **Effort rating**: after each workout, rate it 1–10 (easy → all-out). Shown in History and charted
  on Trends.
- **Calories**, estimated from heart rate, age, weight and sex (Keytel formula).
- **Voice and beeps**: set start, rest countdown and recovery results are spoken. During a set there's no
  talking (so the mic hears every slam), just a boxing-ring bell (ding-ding-ding) when 3 reps are left.
- **History and Export**: every workout is saved on the phone; Export shares every set as a CSV
  spreadsheet (email it to yourself, open it in Excel, or give it to Claude to analyze).

No accounts, no internet, no ads. Data stays on the phone.

## Build and install (Windows)

Uses a portable toolchain, no Android Studio needed:
Java 17 in `D:\Users\<you>\Android\jdk-17` and the Android SDK in `D:\Users\<you>\Android\sdk`.
Create `local.properties` (not committed) containing:

```
sdk.dir=D\:\\Users\\<you>\\Android\\sdk
```

Then:

1. On the phone: Developer options → **USB debugging** on. Plug it in and tap **Allow** on the prompt.
2. Double-click **install.bat**. It builds the app and installs it with adb.
   The first build takes a few minutes; later ones are quick and keep your data.

Manual equivalent (PowerShell, in the project folder):

```
$env:JAVA_HOME='D:\Users\<you>\Android\jdk-17'; .\gradlew.bat assembleDebug
D:\Users\<you>\Android\sdk\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
```

No cable? Copy `app\build\outputs\apk\debug\app-debug.apk` to the phone and open it there.
If adb lists the phone as `unauthorized`, unlock the phone and tap **Allow** on "Allow USB debugging?".

Requires Android 8.0 or newer.

**Lost or replaced the PC?** See [RECOVERY.md](RECOVERY.md) for rebuilding from GitHub.

**Why the signing key is committed.** `app/debug.keystore` is in the repo on purpose. Cardio Log is a
sideloaded personal app, not a Play Store release, and Android only installs an update over an
existing app if both are signed with the same key. Keeping the key with the code means any PC, and
the GitHub release build, can update the installed app without uninstalling it, which would delete
the workout history stored on the phone. It's a debug key with no other use; an app published to
the Play Store would use a private upload key instead.

## First workout checklist

1. On first launch, allow **Nearby devices** (strap) and **Microphone** (slam counting).
2. Wet the strap's electrode pads and put it on; the H808S wakes up on skin contact.
3. First screen → **Find strap** → **Connect**. Afterwards it reconnects on its own.
4. First screen → **About you**: set **birthday** and **body weight**; set **max heart rate** if you know it.
5. Slam Ball → Settings → **Test slam detection**: do 10 slams and check the count. Too many → lower sensitivity;
   missing slams → raise it.
6. Put the phone a few feet from where the ball lands, screen up, and press **Start**.

## Tuning notes

- A slam counts when a sound is several times louder than the room's background noise and above a
  minimum loudness. After a count, sound is ignored for 0.7 s so one slam isn't counted twice, which
  caps auto-counting at about 85 slams a minute.
- While the phone is beeping or talking, it needs a much louder hit to count, so it doesn't count its
  own voice.
- If the strap stops sending heart rate during a rest for 15 s, the app stops waiting for the target
  ("Lost heart rate") and moves on, instead of holding the rest.
- Loud music or other people slamming nearby can add extra reps: use −1, or lower sensitivity.
- The screen stays on during a workout. If you switch apps or the screen goes off, the workout keeps
  running: a "workout in progress" notification shows the current set or rest, and tapping it brings
  you back. (Allow notifications when asked, so you can see it.) Swiping Cardio Log away from recent
  apps still ends the workout.

## Project layout

```
app/src/main/java/com/laurio/slamlog/
  MainActivity.kt               screens, navigation, permissions
  ble/HeartRateManager.kt       Bluetooth heart rate (standard service 0x180D, characteristic 0x2A37)
  audio/SlamDetector.kt         microphone slam detection
  audio/Speaker.kt              voice callouts (text-to-speech) and beeps
  workout/WorkoutViewModel.kt   workout engine: sets, rest, recovery timing, saving
  workout/Physiology.kt         heart rate zones and calories
  workout/Progress.kt           baseline comparison, by-reps grouping, CSV export
  data/                         settings (SharedPreferences) and history (JSON in app storage)
  ui/                           Home, Workout, Summary, History, Trends, Baseline, Baseline settings, Settings, About you, effects, effort scale
install.bat                     build + install on a USB-connected phone
```

Kotlin 2.0, Jetpack Compose (Material 3), Android Gradle Plugin 8.7, Gradle 8.11.1, minSdk 26, targetSdk 35.

## Credits

- Heart rate alarm sound (`app/src/main/res/raw/klaxon.wav`): ["Ahooga Horn"](https://www.freesoundslibrary.com/ahooga-horn/)
  from Free Sounds Library (freesoundslibrary.com), licensed [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
  Changes: trimmed to 1.95 s, converted to mono WAV, short fade-out added.
