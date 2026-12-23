# Recording and reporting - hand-off guide

Purpose: capture a real test session on a phone, produce a CSV + Markdown report, and bring it back to be analysed (and replayed through new engine code) on the Windows dev machine. Added in Phase 12. The recorder only observes `MotionEngine`; it does not change its behaviour.

## What is recorded
Every engine call made by `SensorBridge` (one row per accelerometer or gyroscope event, so roughly 2x the per-sensor rate): timestamp, raw accelerometer (m/s^2), raw gyroscope (rad/s), and the engine's outputs at that moment. Because the raw inputs and timestamps are stored exactly, any engine version can be replayed on the same data offline.
Plus labelled **markers** (ACCEL, BRAKE, LEFT, RIGHT, BUMP, STEADY) tapped by the tester, and metadata (device, Android version, sensor specs, how the phone is mounted, notes).

CSV format: see `RecordingCsv.kt`. `#` lines are metadata, then header `t_ms,ax,ay,az,gx,gy,gz,fwd,lat,feltF,feltL,conf,marker`. Marker rows have only `t_ms` and the label.

> **Update 2026-12-22:** there is no Mac agent any more. The whole device test is automated by `devtest/run.sh` (see `devtest/README.md`); it drives the recorder over adb and produces the zip to bring back. The manual steps below still work and are what the script's MANUAL fallback mode asks you to do.

## Running a test on a device (manual steps)
1. Get the app onto the phone: build from source (`./gradlew assembleDebug`; note `gradle/wrapper/gradle-wrapper.jar` is gitignored, so run `gradle wrapper --gradle-version 7.6.6` once, or open the project in Android Studio; needs JDK 17 and Android SDK platform 33), then `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
2. Open the app -> **Diagnostics** tab -> scroll to the **Record test session** card.
3. Fill in *Session name* (no spaces needed), *How the phone is placed* (be specific: e.g. "flat on dash, top toward front" or "in cradle, portrait, pitched 30 deg"), optional notes.
   **Before mounting the phone** (recommended, once per session): tap START RECORDING first, hold the phone still for ~5 s, then tilt/rotate it slowly by hand through about 90 degrees in a few directions for ~10 s, then place it in its mount and keep it still for ~10 s. This lets the report verify the gyro/accelerometer sign convention on this device (see *Sensor convention self-check* below) and lets the engine learn gyroscope bias.
4. Tap **START RECORDING**. Keep the app open on this screen with the screen on (the app keeps it awake). Sensors are throttled in the background, and there is no foreground service yet.
5. Drive/perform the manoeuvres. Tap the marker button **at the start** of each real manoeuvre: ACCEL (pull away / accelerate in a straight line), BRAKE, LEFT (left turn), RIGHT (right turn), BUMP, STEADY (constant speed). Suggested script: 30 s stationary -> ACCEL -> STEADY -> BRAKE -> LEFT -> RIGHT -> stop. Do each at least 3 times if possible, and straight-line ACCEL/BRAKE without steering.
6. Tap **STOP AND SAVE**. Leaving the Diagnostics tab also saves automatically.

Recommended session set: (a) phone flat top-toward-front, (b) phone in a different orientation (e.g. portrait in a cradle), (c) a stationary session in the car with engine on (vibration baseline). One real drive is far better than none.

## Getting the files out
- **Share button** in the app (CSV + report), or
- `adb pull /sdcard/Android/data/com.motiondots.app/files/recordings/ ./recordings/`

## Bringing results back here
Copy the `.csv` (and the `_report.md`) into the repo folder `recordings/` (or anywhere) and tell the dev-machine agent the path. The `.csv` is the important one: the report can be regenerated from it.

## Analysing a recording on the dev machine
```
set MOTIONDOTS_CSV=C:\path\to\motiondots_..._drive1.csv
gradlew.bat testDebugUnitTest --tests "*RecordingTest.analyze_recording_from_env"
```
This writes `<csv>_analysis.md` beside the CSV: the report as recorded, followed by the same report from replaying the raw data through the CURRENT engine code (use this for before/after when engine fixes land).

## How to read the report
- **Data quality**: rows/s should be ~100+ (two events per ~50 Hz period). Low rate or big gaps => sensors throttled.
- **Sensor convention self-check**: replays the raw data with the gyro as recorded and with its sign flipped, and shows which one tracks gravity better while the phone is being tilted by hand. `SUSPECT` means this device does not follow the convention the engine assumes: report it, do not trust the other numbers. 'Not enough hand rotation' means the tilting step above was skipped.
- **Axis estimate**: angle between the principal axis of straight-line acceleration and the engine's forward axis. Large angle => engine's hard-wired axis assumption is wrong for this mount (Level 1 finding 1).
- **Markers table / sign check**: compares the engine's sign convention with what actually happened. MISMATCH rows are the key evidence for calibration.
- **Warnings**: auto-generated list of problems.

## Limitations (known)
- No foreground service: recording only works while the Diagnostics screen is open, screen on.
- Sampling is `SENSOR_DELAY_GAME` (~50 Hz per sensor); deliberately unchanged so results stay comparable to earlier phases.
- Memory buffer is capped at 1.5M rows (~2 h at 200 rows/s); extra rows are dropped and noted in metadata.
- The axis estimate cannot tell forward from backward without ACCEL/BRAKE markers.

## Example output
`sample_recordings/` holds a synthetic example (generated by `RecordingTest.write_sample_artifacts`) showing the exact CSV format, a report, and an analysis. It is simulated data, not a real drive.
