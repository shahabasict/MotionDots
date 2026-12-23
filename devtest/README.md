# devtest - run the real-phone tests with one script

No AI agent needed. You plug in an Android phone, run one command, follow the spoken/printed prompts, and bring back one zip.

> **`devtest/run.sh` is not in this repo yet.** A corporate proxy on the development machine blocks pushing `.sh` files (see `DECISIONS.md`, 2026-12-23). Until that is solved, the scripts are provided as written **prompts**: `devtest/run.txt` (the runner), `devtest/test/mock-adb.txt` and `devtest/test/selftest.txt` (optional self-test). Paste each `.txt` into an LLM chat, save the code it returns as the matching `.sh` file next to it (`chmod +x` them), then follow the steps below. A generated script is not the one that was tested here, so run `bash devtest/test/selftest.sh` first; it needs no phone.

## Before you start (about 5 minutes, once)

1. **Phone**: Settings > About phone > tap *Build number* 7 times > back > *Developer options* > **USB debugging ON**.
   - Xiaomi/Poco/Oppo/Vivo/Realme also need *Install via USB* ON (and sometimes *USB debugging (Security settings)*).
2. **Cable**: a data cable (not charge-only). Plug the phone into the Mac. When the phone asks *Allow USB debugging?* tap **Allow** (tick *Always allow*).
3. **Mac**: a terminal and internet access. Nothing else. No admin rights are needed; the script downloads a JDK, Gradle and the Android command-line tools as zips/tarballs into `~/.motiondots-tools`.
   - Apple Silicon: the Android build tools are Intel binaries and need Rosetta 2. If the script warns about it: `softwareupdate --install-rosetta --agree-to-license` (needs an admin password, one time).
4. **Android licences**: the first run shows the Android SDK licence text and asks you to type `y`. The script deliberately does not accept it for you.

## Run

```bash
git clone https://github.com/shahabasict/MotionDots.git
cd MotionDots
bash devtest/run.sh
```

The first run takes 10-20 minutes (downloads and the first Gradle build). Later runs take a few minutes plus the sessions.

What it does, in order: set up tools, check the phone, run the unit tests, build and install the app, record guided sessions, copy the recordings off the phone, analyse them, write `REPORT.md`, and zip everything.

### The sessions

| Session | What you do | Time | Purpose |
|---|---|---|---|
| **A** stationary (default) | Put the phone flat on a table and leave it alone | about 80 s | sensor noise, gyro bias, engine quiet at rest |
| **B** hand tilt (default) | Hold the phone and tilt it when told (up/down/left/right, then wobble) | about 70 s | **checks the gyro sign convention on your real phone - the most important result** |
| **C** desk pushes (`--sessions A,B,C`) | Slide the phone forward/back on a desk when told | about 60 s | rough sign sanity check only |
| **D** real vehicle (separate commands, see below) | Phone rides in a car, driver never touches it | as long as the drive | the real test |

The script speaks the instructions on macOS (`say`) and beeps; add `--quiet` to turn that off. It presses START/STOP and drops the markers on the phone itself, so you only move the phone.

### Real-vehicle test (session D)

```bash
bash devtest/run.sh --drive-start     # installs, starts recording, tells you when to unplug
# unplug, mount the phone, drive (the driver never touches it; a passenger may tap ACCEL/BRAKE/LEFT/RIGHT
# on the phone at the START of each real manoeuvre), come back, plug in
bash devtest/run.sh --drive-stop      # stops, copies, analyses, zips
```

The recording lives in the app's memory until you stop it, so do not close the app or restart the phone during the drive. The screen stays on by itself while the app is in front.

### Other options

```
--check           set up tools and check the phone only
--sessions A,B,C  choose sessions
--skip-tests      skip the unit tests
--serial ID       choose one phone when several are plugged in
--quiet --yes     no speech; do not wait for Enter before each session
--push            also push the results to a git branch device-results/<id> (needs git credentials)
```

## What you bring back

`device-results/motiondots-results_<time>_<phone>.zip` (the script prints the path and opens Finder on it). It holds `REPORT.md` (start here), the raw CSVs, per-recording analysis, and all logs. It contains the phone model and Android version and the sensor list. It does not contain the serial number, accounts or anything else from the phone.

**If something fails, bring the zip back anyway.** It is written even when the run stops early, and the logs say where it stopped.

## If the script cannot drive the app (manual mode)

The script controls the app through a debug-only broadcast receiver. If the phone does not answer it, the script says so and switches to manual mode: for each session it tells you to tap START RECORDING / STOP AND SAVE in the app (Diagnostics tab > *Record test session*) and still guides the timing and collects the files.

## Self-test (no phone needed)

`bash devtest/test/selftest.sh` runs the whole script against a fake `adb`. It checks the script's logic, parsing, report and zip. It cannot prove that a real phone's `adb` output matches the fake's, which is why the first real run is the real test.

## Known limits

- Never run on a real phone before this was written; the first run may hit phone-specific problems. The zip's logs are there to diagnose them.
- Session C and D marker checks are only as good as the human timing; session B and A do not depend on timing.
- Pinned download sources: Temurin JDK 17 (adoptium.net), Gradle 7.6.6 (services.gradle.org), Android command-line tools r9477386 (dl.google.com). No checksums are verified; the sha256 of the JDK archive is logged.
