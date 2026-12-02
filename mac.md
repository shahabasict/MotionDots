# mac.md - Device test instructions (for the agent running on the Mac)

You are testing the MotionDots Android app on a real phone and reporting the results back through git. The Windows development machine has no phone, so **you are the only source of real sensor data**. Everything so far was validated in simulation only, so your job is to find out where reality disagrees.

**What the user does:** plugs in an Android phone with USB debugging ON, accepts the "Allow USB debugging" prompt on the phone, and performs the few physical movements you ask for. Nothing else. You do everything else yourself.

**What you must not do:** change any source code, push to `main`, or fix problems you find. Report them instead. The developers decide what to change.

---

## 0. What MotionDots is (30-second version)

An Android app (Kotlin, Jetpack Compose, package `com.motiondots.app`) that reads accelerometer + gyroscope and turns them into "felt force" signals (forward/lateral) for motion-sickness dots. The signal comes from `MotionEngine`. The app has a **Diagnostics** tab with a **Record test session** card that saves a CSV of raw sensor data plus a Markdown report. Your main deliverable is those recordings, checked and packaged.

Read these first (all in the repo root): `RECORDING.md`, `DECISIONS.md`, `LEVEL1_RESULTS.md`. Don't skip `RECORDING.md`, because the CSV format and report meaning are described there.

---

## 1. What you need (checklist - verify, and install what's missing)

| # | Need | How to check / get it |
|---|---|---|
| 1 | Git with push access to `https://github.com/shahabasict/MotionDots.git` | `git ls-remote origin` must work. If it asks for credentials, ask the user to sign in. |
| 2 | JDK **17** (not 21/22: the project uses Gradle 7.6 + AGP 7.4) | `java -version` must say 17. Else `brew install --cask temurin@17` and `export JAVA_HOME=$(/usr/libexec/java_home -v 17)`. |
| 3 | Android SDK: `platform-tools` (adb), `platforms;android-33`, `build-tools;33.0.2` | `brew install --cask android-commandlinetools`, then `sdkmanager "platform-tools" "platforms;android-33" "build-tools;33.0.2"`. Set `ANDROID_HOME` (e.g. `~/Library/Android/sdk`) and add `platform-tools` to `PATH`. |
| 4 | SDK licenses accepted | **The user must accept these**: run `sdkmanager --licenses` and ask the user to answer `y`. Do not auto-answer on their behalf. |
| 5 | A Gradle to bootstrap the wrapper (the wrapper jar is gitignored and **not in the repo**) | `brew install gradle`, then in the repo: `gradle wrapper --gradle-version 7.6.6`. Alternative: download the 7.6.6 distribution zip and use it directly. |
| 6 | Network access to Maven Central / Google Maven | If you see `PKIX path building failed` / TLS errors, a corporate proxy is intercepting traffic: tell the user, and import the proxy's root certificate into a copy of the JDK truststore (see `DECISIONS.md`, "Zscaler" entry, for what worked on Windows). |
| 7 | The phone: USB data cable, **Developer options -> USB debugging ON**, screen unlocked | `adb devices` must list the phone as `device` (not `unauthorized`, not empty). If `unauthorized`, ask the user to tap Allow on the phone. |
| 8 | Phone stays awake and unlocked while charging | Ask the user to enable Developer options -> *Stay awake* (while charging). Also run `adb shell svc power stayon usb`. Set screen timeout to the maximum. A locked screen stops the sensors from recording. |

Write down anything you had to install; it goes in the report.

---

## 2. Get the code and prove the build works

```bash
git clone https://github.com/shahabasict/MotionDots.git && cd MotionDots   # or: git pull on an existing clone
git log --oneline -3          # expect the latest commit to mention "Harden MotionEngine after adversarial testing"
gradle wrapper --gradle-version 7.6.6          # only if gradlew fails with "Could not find or load main class org.gradle.wrapper.GradleWrapperMain"
./gradlew assembleDebug testDebugUnitTest
```

Expected: `BUILD SUCCESSFUL`, APK at `app/build/outputs/apk/debug/app-debug.apk`, and **43 tests, 0 failures, 1 skipped** (the skipped one is the env-gated analysis test). If the counts differ or anything fails, **stop and report it**. Do not continue to the device tests with a broken baseline unless the failure is clearly environmental (e.g. missing SDK).

Test counts per class are in `app/build/test-results/testDebugUnitTest/*.xml`.

---

## 3. Inspect the phone (no user action needed)

```bash
adb devices -l
adb shell getprop ro.product.manufacturer ; adb shell getprop ro.product.model
adb shell getprop ro.build.version.release ; adb shell getprop ro.build.version.sdk
adb shell dumpsys sensorservice | grep -iE "accelerometer|gyroscope" | head -10
```

Record: manufacturer, model, Android version/API, the accelerometer and gyroscope names, and their reported rates. **If there is no accelerometer or no gyroscope, stop and report.**

---

## 4. Install and launch

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell am start -n com.motiondots.app/.MainActivity
```

Take a screenshot to prove it launched (`adb exec-out screencap -p > launch.png`). Then open the **Diagnostics** tab and scroll to the **Record test session** card. Useful UI facts:

- Bottom tabs: **Home**, **Diagnostics**. The recording card is the last card on Diagnostics.
- Card fields: *Session name*, *How the phone is placed*, *Notes (optional)*, button **START RECORDING**.
- While recording: marker buttons **ACCEL, BRAKE, LEFT, RIGHT, BUMP, STEADY** and **STOP AND SAVE**.
- After stopping: the saved file paths are shown plus **SHARE CSV + REPORT**.

You can drive the UI with `adb shell uiautomator dump /sdcard/ui.xml` (then `adb pull` it and read the `text=` and `bounds=` of each node), `adb shell input tap X Y`, `input swipe` (to scroll) and `input text` (spaces as `%s`). Compose text fields need a tap to focus first. If automation proves flaky on this phone, ask the user to do the taps and tell them exactly which button to press and when; note in the report that the UI could not be automated.

**Check and record:** did the app crash (`adb logcat -d | grep -E "AndroidRuntime|FATAL|motiondots"`)? Did the Diagnostics screen show live engine values?

---

## 5. Test sessions

Every session is: set the fields -> **START RECORDING** -> (do the movement) -> **STOP AND SAVE** -> pull the files. Keep the app in the foreground the whole time.

Pull recordings after each session (or all at the end):

```bash
mkdir -p out && adb pull /sdcard/Android/data/com.motiondots.app/files/recordings/ out/
```

Confirm each CSV exists and is non-empty (roughly 1 MB per minute) and that the matching `_report.md` exists. If the path is empty or missing, try `adb shell run-as com.motiondots.app ls files/recordings` and report the discrepancy.

When a session needs the user to move the phone, **tell them in plain words what to do and wait for them to confirm** before starting the timer. Give each instruction with a duration. Never ask them to hold the phone while driving.

### Session A - stationary baseline (fully automatable, ~60 s)
Ask the user to put the phone **flat on a stable table, screen up, top edge pointing away from them, and not touch it**.
- Name: `A_stationary`; placement: `flat on table, top edge pointing away from me`.
- Start, wait 60 s, stop.
- *What this tells us:* sensor noise, gyro bias, and whether the engine stays quiet at rest. The report's engine output should be essentially zero.

### Session B - hand tilt (needs the user, ~30 s) **the most important one**
This verifies that the real phone's gyro/accelerometer follow the convention the engine assumes. The report has a **Sensor convention self-check** section that needs this data.
- Name: `B_handtilt`; placement: `hand held then flat on table`.
- Start. Tell the user: (1) "Hold the phone still for 5 seconds." (2) "Now tilt and rotate it slowly by hand through about 90 degrees, in a few different directions (forward/back, left/right, and a bit of twist), for about 10 seconds. Keep it a normal hold, not shaken." (3) "Now lay it flat on the table and don't touch it for 10 seconds." Then stop.
- Expected in the report: `Verdict: convention OK`. If it says `SUSPECT`, **this is the most important finding**: say so at the top of your report. If it says "Not enough hand rotation", repeat the session with bigger, steadier tilts.

### Session C - desk push test (optional, needs the user, ~1 min)
Phone flat on a table with a smooth surface, top edge pointing away. The user pushes the phone forward about 30 cm quickly and stops it, 5 times, then does the same sideways (to the right) 5 times. Use marker `STEADY` between pushes if you like. This is informational only: the sign check compares a 4 s window, which a push-and-stop mostly cancels, so don't expect clean MATCH/MISMATCH rows. Look instead at the `peak felt F/L` columns and the CSV traces.

### Session D - real vehicle (only if the user has a car and a passenger/driver arrangement)
Follow the drive script in `RECORDING.md` exactly: phone mounted (describe it precisely in the placement field, e.g. `flat on dash, top toward front`), ~30 s stationary, then ACCEL, STEADY, BRAKE, LEFT, RIGHT markers tapped at the **start** of each real manoeuvre, repeated at least 3 times, straight-line accelerate/brake without steering. **The driver must never touch the phone or the app:** a passenger or you taps markers. Safety first; skip this session if the user can't do it safely. If you can do a second drive with the phone in a different orientation (e.g. portrait in a cradle), that is valuable.

If there is no car, skip D and say so; it's fine.

---

## 6. Analyse each recording (on the Mac)

For each CSV (use an absolute path):

```bash
MOTIONDOTS_CSV=/absolute/path/to/motiondots_..._A_stationary.csv ./gradlew testDebugUnitTest --tests "*RecordingTest.analyze_recording_from_env"
```

This writes `<csv>_analysis.md` next to the CSV: the report as recorded on the phone, then the same report from replaying the raw data through the **current** engine code on your Mac. Read both. For each session note:

- **Data quality:** rows/s (expect roughly 100 or more), largest gap, any non-monotonic timestamps.
- **Raw sensors:** mean accelerometer magnitude should be about 9.81 m/s^2. Gyro means at rest are the gyro bias: record the values.
- **Sensor convention self-check** (Session B especially): the verdict and both error numbers.
- **Axis estimate** and the **Markers table** (sign checks) where markers were used.
- **Warnings** section: copy every warning.
- Anything that looks wrong or suspicious, in your own words.

Also capture the app log: `adb logcat -d > out/logcat.txt` (include it in the results).

---

## 7. Write the report and push it

Create a folder in the repo: `device-results/<YYYYMMDD>_<phone-model>/` containing:

- every pulled `*.csv`, `*_report.md` and `*_analysis.md`
- `logcat.txt`, and `launch.png` plus any other screenshots that show a problem
- **`MAC_REPORT.md`** - your own summary, using this structure:

```markdown
# Device test report - <phone model> - <date>

## Summary (5 lines max)
Overall verdict, the single most important finding, anything that blocks further work.

## Environment
Mac/macOS, JDK, SDK versions, what had to be installed, commit hash tested (`git rev-parse HEAD`).

## Build and unit tests
Pass/fail, test counts per class.

## Phone
Manufacturer/model, Android version, accelerometer and gyroscope names and rates.

## App behaviour
Launched? Crashes? Did the Record card work (start/markers/stop/files saved/share sheet opened)? What had to be done manually vs automated?

## Sessions
| Session | Placement | Duration | Rows/s | Self-check verdict | Calibrated? | Notes |
|---|---|---|---|---|---|---|

## Findings
Numbered. For each: what you saw, the evidence (file + the line/table in the report), and how confident you are.
Always include: gyro-sign self-check result, gyro bias at rest (per axis), mean accel magnitude, engine output when stationary.

## Things I could not do / skipped
Honest list (e.g. no car available, session C skipped).

## Questions for the developers
```

Be factual: state numbers, quote the report lines, and clearly separate what you measured from what you guess. Do not claim a result you did not see.

Then publish it **on a new branch, never on `main`**:

```bash
git checkout -b device-results/<YYYYMMDD>-<phone-model>
git add device-results/
git commit -m "Device test results: <phone model>, <date>"
git push -u origin device-results/<YYYYMMDD>-<phone-model>
```

Commit only the `device-results/` folder. If the push fails (credentials, size), zip the folder to `~/Desktop/motiondots-device-results-<YYYYMMDD>.zip` and tell the user exactly where it is. Recordings contain only accelerometer and gyroscope values (no location, no personal data), so it is fine to commit them.

---

## 8. Final message to the user

End with a short message containing: the verdict in one or two sentences (especially the gyro-sign self-check result), the branch name you pushed (or the zip path), and anything you need the user to do next (e.g. "please do Session D when you have a car"). The user will bring the results back to the Windows machine, where the engine will be tuned against your data.

---

## Appendix: known limits of the app (so you don't report them as new bugs)

- Recording only works while the Diagnostics screen is open in the foreground with the screen on. There is no background service yet.
- Dots over other apps (overlay) and the Home screen settings are not implemented yet; the Home toggle is visual only.
- The engine learns the phone-to-vehicle axes from the first real turn. Before that, forward is assumed to be the phone's top edge (or the direction the screen faces, if the phone is upright). A phone mounted any other way reads inverted/rotated until the first turn. This is expected.
- Straight-line-only drives never calibrate.
- Sampling is `SENSOR_DELAY_GAME` (about 50 Hz per sensor, so roughly 100 rows/s in the CSV).
- The sample files in `sample_recordings/` are synthetic (simulator), not real data.
