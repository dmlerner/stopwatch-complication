# Stopwatch complication: research and design

Written by the planning hop (STW-tjbcmr, 2026-11-15). Paths are relative to `life/devtools/wear/`
unless they start with `/` or `~`. If something here turns out wrong, fix it here and say why.

## 1. Make or install: make

- A web search found no Play Store app that gives a complication whose tap starts/pauses a stopwatch
  without opening an app. Closest: "Stopwatch (Wear OS)" by Electric Wave (controls on a tile, not a
  complication); CELEST "Chronograph Complication" (needs its own watch face).
- Google Clock's stopwatch (what Alex's left slot shows today) can't be driven from outside. On the
  Wear OS 6 image `com.google.android.deskclock` 6.7 exports only `StopwatchActivity` (actions
  `com.google.android.wearable.action.STOPWATCH` / `SHOW_STOPWATCH`) and two complication services;
  there is no exported service or receiver to start, pause or reset it.
- So the app keeps **its own stopwatch**. It is not the Google Clock stopwatch: time started here
  does not show in the Clock app, and the other way round.

## 2. Behaviour

| State | Single tap | Second tap within the window | Complication shows |
|---|---|---|---|
| Cleared (0:00, stopped) | starts | clears | text `Start` + stopwatch icon |
| Running | pauses | clears | ticking time, e.g. `02:35` |
| Paused | resumes | clears | frozen time, title `paused` |

- **A tap acts at once**; there is no wait to see whether a second tap follows. A double tap is
  therefore "toggle, then clear": the first tap's effect shows for a moment, the result is always
  cleared and stopped. A third quick tap starts again from zero (the clear ends the double tap).
- Double-tap window: `DOUBLE_TAP_MS = 400` between the two taps (Android's own double-tap timeout is
  300 ms; the tap takes a longer road here). One constant, tune it on the watch.
- Nothing ever opens. The APK has **no activity at all** and no launcher icon.
- The stopwatch survives process death and reboot (state is in SharedPreferences, running time is a
  wall-clock difference). No service, no notification, no alarms, no per-second work in the app.
- Haptic: a short click on start/pause, a double click on clear, so a tap is confirmed without
  looking. One constant (`HAPTICS`) turns it off. See the gotcha in section 3.

## 3. Design

App id and namespace `com.tapstopwatch`, app label "Tap Stopwatch", data source label "Tap stopwatch"
(Google's is "Stopwatch"; the names must differ in the picker). Four small files (plus `TapReceiver`'s static `firstReceive` flag and `StopwatchService.created`
for the cold-start check; the service is a `SuspendingComplicationDataSourceService`, as in nextevent):

- `Stopwatch.kt`: pure Kotlin, no Android imports, JVM unit tests. Roughly:
  ```kotlin
  data class Stopwatch(
      val accumulatedMs: Long = 0,           // counted before the current run
      val runningSinceWallMs: Long? = null,  // wall clock at the start of the current run; null = not running
      val lastTapAtMs: Long? = null,         // elapsedRealtime of the last tap that toggled; null after a clear
  ) {
      fun elapsedMs(nowWallMs: Long): Long
      fun tap(tapAtMs: Long, tapWallMs: Long, windowMs: Long = DOUBLE_TAP_MS): Stopwatch
  }
  fun formatElapsed(ms: Long): String   // must print exactly what the ticking text prints, see below
  ```
  `tap`: if `lastTapAtMs` is set and `tapAtMs - lastTapAtMs` is in `0..windowMs`, return `Stopwatch()`
  (cleared, `lastTapAtMs = null`). Otherwise toggle and set `lastTapAtMs = tapAtMs`. A negative gap
  (reboot reset `elapsedRealtime`) is not a double tap. Tap gaps use `SystemClock.elapsedRealtime()`
  (monotonic); the run start uses wall-clock time because complication time references are wall-clock
  `Instant`s and it survives a reboot.
- `Store.kt`: load/save the three fields in SharedPreferences. Save with `commit()` inside `onReceive`.
- `TapReceiver.kt` (`BroadcastReceiver`, `exported="false"`): load, `tap`, save, haptic, then
  `ComplicationDataSourceUpdateRequester.create(ctx, ComponentName(ctx, StopwatchService::class.java)).requestUpdateAll()`.
  Log one line per tap with the measured gap and the action (`Log.i`), so tests can read it in logcat.
- `StopwatchService.kt` (`ComplicationDataSourceService`): builds data from the stored state.
  `SUPPORTED_TYPES` = `SHORT_TEXT` only (Dense's rectangle and arc slots both take it),
  `UPDATE_PERIOD_SECONDS` = 0 (data is pushed on taps only), `SAFE_WATCH_FACES` = `com.denseface`
  (as `dense-face/nextevent` does).

Tap action, the same for every state:
```kotlin
PendingIntent.getBroadcast(ctx, 0,
    Intent(ctx, TapReceiver::class.java).setAction("com.tapstopwatch.TAP").addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
```
A broadcast `PendingIntent` (not an activity) is what keeps Alex on the watch face. Google's old
complication sample does the same (`samples-wear-os/WatchFace/.../provider/ComplicationToggleReceiver.java`).

Complication data (SHORT_TEXT):
- Running: `TimeDifferenceComplicationText.Builder(TimeDifferenceStyle.STOPWATCH,
  CountUpTimeReference(Instant.ofEpochMilli(runningSinceWallMs - accumulatedMs)))
  .setMinimumTimeUnit(TimeUnit.SECONDS)`. The face ticks it itself; the app does nothing per second.
  Under an hour it prints `mm:ss` (`02:35`), from an hour `h:mm` (`1:02`, no seconds), from a day
  `3d 4h`. The `h:mm` form is a known limit of this style (Google's complication has it too). If
  Alex wants seconds past an hour, switch to a `DynamicComplicationText` with this as the fallback;
  `interval-timer/app/src/main/java/com/intervaltimer/complication/ComplicationService.kt`
  (`clockText`, `dynamicCountdown`) shows how.
- Paused: `PlainComplicationText(formatElapsed(elapsed))`, title `paused`. The text must equal what
  the ticking text showed last, so nothing jumps on pause or resume. **Measured (STW-ppv1ou): the
  face rounds seconds UP** (it shows `05:07` at 5:06.2), not down as first assumed, so `formatElapsed`
  uses ceil. Floor made every pause jump back 1 s.
- Cleared: text `Start`, `MonochromaticImage` = a stopwatch icon. Dense's left slot draws the
  source's icon instead of the word when the text is exactly `Start` (Alex asked for that on
  2026-11-15; `dense-face/tools/gen_watchface.py`, "idle words"). Other faces show "Start".
- Every state: the tap action, and a content description ("Stopwatch running", "Stopwatch paused at
  2:35", "Stopwatch, tap to start"). `getPreviewData`: static `02:35`.

**Cold start, the thing to measure.** Android kills or freezes the app's process between taps, so most
taps start the process first (a few hundred ms on a watch). Two effects:
1. A tap that seems to do nothing invites a second tap. Both broadcasts then arrive close together,
   the measured gap is short, and that reads as a double tap: an accidental clear that loses the time.
2. The run starts or stops late by the cold-start time.

Recommended fix, small: for the first `onReceive` in a process that the broadcast itself started (no
other component of ours ran before it; a static flag set in `StopwatchService.onCreate` tells), use
`Process.getStartRequestedElapsedRealtime()` (API 33+) as the tap time instead of "now", if it is
less than 3 s old. Derive the tap's wall time from it: `tapWall = currentTimeMillis() -
(elapsedRealtime() - tapAt)`. Errors then go the safe way: a real double tap during a cold start can
be read as two toggles (visible, harmless, repeat it), never a slow re-tap as a clear. Measure
tap-to-receive on the emulator and the watch (logcat times of the input event and the receiver's log
line), warm and cold (`adb shell am kill com.tapstopwatch` makes the next tap cold), and write the
numbers into this file. Keep the process light: no Application class, no Compose, no coroutines.
After every install on the watch run
`adb -s <watch> shell cmd package compile -f -m speed com.tapstopwatch` (otherwise it runs
interpreted until the overnight dexopt).

**Measured on the emulator (STW-ppv1ou, StopwatchW6, Dense face, release APK).** Tap-to-receive =
logcat `DWF:GestureDetector: Tap` (face sees the tap) to the receiver's `TapStopwatch` line:
- Warm: about 37 ms (one sample).
- Cold (`am kill` first, n=8): 42 to 82 ms (typically 44), the process start being requested 6 to 9 ms after the tap.
  The cold-start fix works: the log shows `cold=true lateBy=38..77ms` and the run starts at the tap time.
- Cold first tap then a tap 700 ms later: start, then pause (`gap=698ms`); not a clear. Cold pair 250 ms apart: start, clear.
- Taps 600 ms apart are two toggles; 200 to 270 ms apart clear (from running, paused and cleared).
- After the platform's per-second tick lands, one complication update per tap (logcat shows one data load per tap), no storm, no crash.
- Residual: at the moment of a pause the face may tick once more before the paused data lands (up to about 0.5 s), so
  the display can briefly show N+1 and then settle on N. Not avoidable from the app.
- **Force stop caveat.** `am force-stop` (or Settings > Force stop) cancels the complication's PendingIntent
  (`WearServices: Pending intent was canceled`); taps then do nothing until the face reloads the data
  (reinstalling the APK did; so would re-picking the source in the editor). Plain process kill (`am kill`, low memory) is fine.
- Emulator reboot with `-no-snapshot -no-window` ends the emulator process; start it again (data persists). After
  the reboot the running time was right (05:02 after 5 min 2 s) and the next tap paused at the right value
  (the stored last-tap gap was negative, correctly not a double tap).
- Editor: leaving it needs `KEYCODE_BACK` twice (STEM_PRIMARY opens Recents on this image).
- Screenshots: `docs/screenshots/{cleared,running,paused}.png`. Ambient (KEYCODE_SLEEP) showed a sane frozen value.

**Haptic gotcha.** The receiver runs in a background process. Android drops ordinary touch
vibrations from background apps (logcat: "Ignoring incoming vibration"). Vibrate with
`USAGE_NOTIFICATION` (or try `USAGE_ACCESSIBILITY` / `USAGE_ALARM` as noisedose did). As built
(STW-bu50fg) this goes through the public `vibrate(VibrationEffect, AudioAttributes)` overload
(deprecated but public; `VibrationAttributes` is not public API), unverified until the watch ticket;
 and `VibrationEffect.createPredefined(EFFECT_CLICK / EFFECT_DOUBLE_CLICK)`; needs the
`VIBRATE` permission. The emulator has no vibrator: check on the watch with
`dumpsys vibrator_manager`. If it can't be made to work in a few lines, leave it out and say so.

**If broadcast taps don't work from the face** (not expected; the emulator ticket checks it first):
second choice is an activity with `Theme.NoDisplay` that does the tap work in `onCreate` and calls
`finish()` before anything is drawn. It breaks "no activity", so use it only if the broadcast fails,
and write here what failed.

## 4. Build setup

One Gradle module, modelled on `dense-face/nextevent` (a complication-only app) and
`interval-timer` (wrapper, signing):
- Copy `gradlew` and `gradle/wrapper/` from `interval-timer` (Gradle 8.10.2). Root plugins: AGP
  8.6.1, Kotlin 2.0.20 (no Compose plugin). JDK 17 (`jvmTarget = "17"`).
- `compileSdk = 36`, `targetSdk = 36`, `minSdk = 33`; `android.suppressUnsupportedCompileSdk=36`,
  `android.useAndroidX=true` in `gradle.properties`.
- Release builds are signed with the debug keystore: the four `android.injected.signing.*` lines from
  `dense-face/gradle.properties`. **Install release builds only** on the watch (debug builds run
  interpreted on API 37).
- Dependencies: `androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1`,
  `junit:junit:4.13.2` for tests. Nothing else is needed.
- `local.properties`: `sdk.dir=/home/you/Android/Sdk` (ignored by `.gitignore`).
- Check: `./gradlew test assembleRelease`. APK: `app/build/outputs/apk/release/app-release.apk`.

## 5. Testing on the emulator

Use this project's own AVD **`StopwatchW6`** (Wear OS 6, API 36, 426x426 round like the watch;
created 2026-11-15 from `system-images;android-36;android-wear-signed;x86_64`) on port **5604**.
Checked by the planning hop: it boots in about 40 s, Dense installs, and the editor steps below work.

```bash
~/Android/Sdk/emulator/emulator -avd StopwatchW6 -no-window -no-audio -no-snapshot -gpu host -port 5604   # run in the background
adb -s emulator-5604 shell getprop sys.boot_completed      # wait for 1
adb -s emulator-5604 shell dumpsys battery unplug          # otherwise it sits on the charging screen
adb -s emulator-5604 install -r <dense app-release.apk>    # see below
adb -s emulator-5604 install -r app/build/outputs/apk/release/app-release.apk
adb -s emulator-5604 shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE \
    --es operation set-watchface --es watchFaceId com.denseface
adb -s emulator-5604 shell input keyevent KEYCODE_HOME     # twice if the app list shows; the first boot shows a "Hello" tutorial
adb -s emulator-5604 emu kill                              # when done: never leave it running
```

- Dense APK: `dense-face/app/build/outputs/apk/release/app-release.apk` if it exists, else
  `cd dense-face && ./gradlew :app:assembleRelease` (builds from the tree as it is; changes no tracked file).
- **Don't use `emulator-5600`** (AVD `DenseW6`): the dense-face project drives it and reinstalls the
  face under you. Don't run `dense-face/tools/gen_watchface.py` or `emu_preview.sh` either: they
  rewrite tracked files in that repo, which another session may be editing.
- A second instance of `DenseW6` can't be started (`-read-only` needs every instance read-only).
- The planning hop's `StopwatchW6` instance dumped core at the moment `emulator-5600` went away
  (they share one netsim daemon, most likely). If the emulator dies in the middle of a test, start it again.

Put the complication into Dense's left slot through the editor (verified on `StopwatchW6`, 426 px):
1. Long-press the face: `input swipe 213 213 213 213 1500` (picker, content-desc "Watch face picker").
2. Tap "Edit watch face" (bounds `[161,352][265,416]`): `input tap 213 384`. The editor opens on "Color".
3. Swipe left to "Complications": `input swipe 380 213 60 213 200`.
4. The left slot is the node with bounds about `[27,169][182,246]`; its content-desc is the current
   source ("Day of the week" on a fresh emulator, "Stopwatch" on Alex's watch). Tap its centre
   (`input tap 104 207`), then find "Tap Stopwatch" / "Tap stopwatch" in the list
   (`uiautomator dump /sdcard/u.xml`, scroll with `input swipe 213 380 213 100 250`) and tap it.
5. Leave the editor: the hint says "press the crown to exit editor and confirm changes"
   (`input keyevent KEYCODE_STEM_PRIMARY`); if that opens something else, `KEYCODE_BACK` until the face shows.
Read coordinates from `uiautomator dump` each time; don't trust these numbers blindly.

Taps on the face: the left slot's centre is about (104, 207) px. `adb shell input tap` takes several
hundred ms to start, so two calls can't make a double tap. Run both in one shell so the start-up
cost cancels: `adb -s emulator-5604 shell 'input tap 104 207 & sleep 0.2; input tap 104 207; wait'`,
and read the gap the receiver logged. "Nothing opened" check after each tap:
`dumpsys window | grep mCurrentFocus` still shows the watch face (`.../SysUiActivity` or the face
runtime), and `dumpsys activity activities | grep -i tapstopwatch` prints nothing.

## 6. On the watch

- Watch facts: `connect-watch` skill (Pixel Watch 5, serial `WATCHSERIAL0`, API 37, wifi adb only,
  on adb **only while on its charger**). `noisedose/docs/plan.md` section 5: unlock pattern and
  `noisedose/tools/unlock.sh watch` / `unlock.sh watch --lock`. Always pass the watch's serial;
  Alex's phone is also on adb.
- Hold the shared lock while driving the watch's UI, so no other job does it at the same time:
  `exec 9>~/.local/state/wear-adb/lock; flock -n 9`.
- Install: `ANDROID_SERIAL=<watch> ./gradlew installRelease`, then the `cmd package compile` line above.
- The slot: the **left** rectangle slot (WFF slot id 0), which shows Google Clock's stopwatch
  (`com.google.android.deskclock/.complications.StopwatchProviderService`). Check which face is active
  first (`dumpsys wallpaper | grep mWallpaperComponent`); Dense (`com.denseface`) is expected, the
  Pixel "Analog Arc" face has the same source in its left bulb (`dense-face/docs/previous-face.md`).
- Changing a slot on an installed face is only possible through the editor (section 5 steps; the
  watch is 426 px too). The watch keeps slot choices by position. **Never uninstall `com.denseface`**:
  that wipes every slot choice.
- What interval-timer met on the watch (IVT-a3075f): long-press on the face was off
  (`settings get global gesture_touch_and_hold_watchface_enabled` = 0; set it to 1, restore it after),
  and `settings get system screen_off_timeout` was raised for the session and restored (10000).
  Record both values before changing them, restore them, and re-lock the watch.
- Google Clock stays installed and untouched; only the left slot's source changes.

### Measured on the watch (STW-qaeix6, 2026-11-15, Pixel Watch 5, Dense face, left slot)

- Installed v1.0 release, `cmd package compile -f -m speed`; slot set via the editor exactly as in section 5
  (the watch editor timed out once between steps: do the long-press, Edit and swipe in one go).
  Taps at (75, 213) hit the slot (watch slot bounds `[27,174][123,252]`; narrower than the emulator's).
- Start, ticks, pause ("paused" title, value frozen), resume, double tap (231 ms gap, one shell) clears:
  all as on the emulator. `mCurrentFocus` stayed `SysUiActivity` after every tap; no tapstopwatch activity.
- Cold start (after `am kill`): tap works, `cold=true lateBy=107ms` (emulator: ~40 ms). A second `am kill`
  right after did not kill the process (cached), so only one cold sample was taken.
- **Haptic does not work on the watch.** `dumpsys vibrator_manager` logs every tap as
  `ignored_app_ops ... usage: NOTIFICATION ... Prebaked=CLICK` (and DOUBLE_CLICK on clear): the OS drops it
  for this background app. Taps are confirmed by the face change only. Not fixed; `HAPTICS` could be set false.
- Screenshots: `docs/screenshots/watch-*.png`.

### STW-dq2lp2 (2026-11-18): slot reset after the diag bisect, Dense 4.5

- The slot (`slot_left`, id 0) had been handed NoiseDose by the bisect's index shift. Fixed in the editor
  (long-press, Edit, swipe twice to Complications, tap the slot, pick "Tap stopwatch"). Exit the editor with
  `KEYCODE_BACK` (STEM_PRIMARY opened Recents, and BACK one time too many reaches the app list).
- **The editor saved the choice but the running face kept drawing NoiseDose** until
  `am force-stop com.google.wear.watchface.runtime` restarted the runtime. Do that after any editor change that
  doesn't show.
- **Dense 4.5 layout: the slot is at the right edge, centre about (395, 193)**, not (345, 211) (tapping the
  latter hit NoiseDose's arc). Verified: tap starts (00:03), tap pauses (00:04), double tap in one shell clears
  (idle icon); focus stayed SysUiActivity. Screenshots `docs/screenshots/watch-getd-*.png`, `watch-*-getd.png`.
