package com.motiondots.app.recording

import com.motiondots.app.motion.sim.DriveSimulator
import com.motiondots.app.motion.sim.Mount
import com.motiondots.app.motion.sim.Scenario
import com.motiondots.app.motion.sim.VehicleInput
import com.motiondots.app.motion.sim.profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class RecordingTest {

    /** A 60 s synthetic drive with four manoeuvres, recorded exactly like the phone does. */
    private fun syntheticDrive(mount: Mount): Recording {
        val sc = Scenario("combined", 20.0, 60.0, 5.0, { t ->
            val w = profile(t - 30, 6.0, 0.3, 1.0) + profile(t - 42, 6.0, -0.3, 1.0)
            VehicleInput(aForward = profile(t - 5, 4.0, 2.0) + profile(t - 20, 3.0, -3.0), aRight = -10.0 * w, yawRate = w)
        })
        val samples = DriveSimulator.run(sc, mount)
        val meta = linkedMapOf("session" to "synthetic", "mount" to mount.name, "device" to "simulator")
        val rec = SessionRecorder(meta)
        val marks = mutableListOf(5.0 to "ACCEL", 20.0 to "BRAKE", 30.0 to "LEFT", 42.0 to "RIGHT")
        for (s in samples) {
            rec.addSample(s.tsMs, s.accel, s.gyro, s.state)
            if (marks.isNotEmpty() && s.tEvent >= marks[0].first) { rec.addMarker(marks[0].second); marks.removeAt(0) }
        }
        return rec.toRecording()
    }

    @Test
    fun csv_round_trip_preserves_everything() {
        val rec = syntheticDrive(Mount.FLAT_TOP_FORWARD)
        val parsed = RecordingCsv.parse(RecordingCsv.toCsv(rec))
        assertEquals(rec.samples.size, parsed.samples.size)
        assertEquals(rec.samples.first(), parsed.samples.first())
        assertEquals(rec.samples[rec.samples.size / 2], parsed.samples[rec.samples.size / 2])
        assertEquals(rec.samples.last(), parsed.samples.last())
        assertEquals(rec.markers, parsed.markers)
        assertEquals(rec.meta, parsed.meta)
    }

    @Test
    fun replay_with_same_engine_reproduces_recorded_output() {
        val rec = syntheticDrive(Mount.FLAT_TOP_REAR)
        val re = Replay.rerun(RecordingCsv.parse(RecordingCsv.toCsv(rec)))
        for (i in rec.samples.indices step 97) {
            assertEquals(rec.samples[i].feltForward, re.samples[i].feltForward, 1e-5f)
            assertEquals(rec.samples[i].feltLateral, re.samples[i].feltLateral, 1e-5f)
        }
    }

    private fun markerLine(report: String, label: String) =
        report.lines().first { it.startsWith("|") && it.contains("| $label |") }

    private fun isMatch(line: String) = line.contains("match") && !line.contains("MISMATCH")

    @Test
    fun report_all_markers_match_for_natural_mount() {
        // ACCEL/BRAKE come before any turn, so the default axis (top toward front) is what is being tested.
        val report = ReportGenerator.generate(syntheticDrive(Mount.FLAT_TOP_FORWARD))
        for (label in listOf("ACCEL", "BRAKE", "LEFT", "RIGHT")) assertTrue(label, isMatch(markerLine(report, label)))
    }

    @Test
    fun report_flags_uncalibrated_axis_for_top_toward_rear_then_matches_after_turns() {
        // Before the first turn the engine cannot know the phone is reversed: report must flag it.
        // After cornering the engine has learned the axes: LEFT/RIGHT must match.
        val report = ReportGenerator.generate(syntheticDrive(Mount.FLAT_TOP_REAR))
        assertTrue(markerLine(report, "ACCEL").contains("MISMATCH"))
        assertTrue(markerLine(report, "BRAKE").contains("MISMATCH"))
        assertTrue(isMatch(markerLine(report, "LEFT")))
        assertTrue(isMatch(markerLine(report, "RIGHT")))
    }

    @Test
    fun report_detects_rotated_mount_axis() {
        val report = ReportGenerator.generate(syntheticDrive(Mount.FLAT_TOP_LEFT))
        assertTrue(report.contains("Phone appears rotated"))
    }

    private fun tiltRecording(flipGyro: Boolean): Recording {
        val sc = Scenario("tilt", 10.0, 6.0, 4.0, { _ -> VehicleInput() }, tilt = { t -> Math.toRadians(50.0) * com.motiondots.app.motion.sim.smoothstep(t / 1.5) })
        val rec = SessionRecorder(linkedMapOf("session" to "tilt"))
        for (x in DriveSimulator.run(sc, Mount.FLAT_TOP_FORWARD)) {
            val g = if (flipGyro) floatArrayOf(-x.gyro[0], -x.gyro[1], -x.gyro[2]) else x.gyro
            rec.addSample(x.tsMs, x.accel, g, x.state)
        }
        return rec.toRecording()
    }

    @Test
    fun self_check_accepts_correct_gyro_convention() {
        val report = ReportGenerator.generate(tiltRecording(false))
        assertTrue(report, report.contains("convention OK"))
    }

    @Test
    fun self_check_flags_a_flipped_gyro_convention() {
        val report = ReportGenerator.generate(tiltRecording(true))
        assertTrue(report, report.contains("SUSPECT"))
    }

    @Test
    fun self_check_asks_for_rotation_when_there_is_none() {
        val report = ReportGenerator.generate(syntheticDrive(Mount.FLAT_TOP_FORWARD))
        assertTrue(report.contains("Not enough hand rotation"))
    }

    @Test
    fun empty_recording_does_not_crash() {
        val report = ReportGenerator.generate(Recording(emptyMap(), emptyList(), emptyList()))
        assertTrue(report.contains("No samples recorded"))
    }

    /** Writes the sample artefacts (format example for the Mac agent) to app/build/recording-samples. */
    @Test
    fun write_sample_artifacts() {
        val dir = File(System.getProperty("user.dir"), "build/recording-samples").apply { mkdirs() }
        for ((name, mount) in listOf("top_front" to Mount.FLAT_TOP_FORWARD, "top_rear" to Mount.FLAT_TOP_REAR)) {
            val rec = syntheticDrive(mount)
            File(dir, "synthetic_$name.csv").writeText(RecordingCsv.toCsv(rec))
            File(dir, "synthetic_${name}_report.md").writeText(ReportGenerator.generate(rec, "Synthetic drive ($name)"))
        }
    }

    /**
     * Offline analysis of a recording brought back from a device:
     *   set MOTIONDOTS_CSV=<path to .csv> and run
     *   gradlew testDebugUnitTest --tests "*RecordingTest.analyze_recording_from_env"
     * Writes <csv>_analysis.md next to the CSV: the report as recorded, plus a replay with the CURRENT engine code.
     */
    @Test
    fun analyze_recording_from_env() {
        val spec = System.getenv("MOTIONDOTS_CSV")
        assumeTrue("MOTIONDOTS_CSV not set", !spec.isNullOrBlank())
        // MOTIONDOTS_CSV may hold several entries separated by '|'; an entry that is a directory means "every .csv in it".
        val files = spec!!.split('|').map { it.trim() }.filter { it.isNotEmpty() }.flatMap { entry ->
            val f = File(entry)
            if (f.isDirectory) f.listFiles { x -> x.extension.equals("csv", true) }?.sortedBy { it.name }.orEmpty() else listOf(f)
        }
        assertTrue("no CSV files found in MOTIONDOTS_CSV=$spec", files.isNotEmpty())
        for (file in files) analyzeOne(file)
    }

    private fun analyzeOne(file: File) {
        val rec = RecordingCsv.parse(file.readText())
        val sb = StringBuilder()
        sb.appendLine(ReportGenerator.generate(rec, "Analysis of ${file.name} (as recorded on device)"))
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine(ReportGenerator.generate(Replay.rerun(rec), "Analysis of ${file.name} (replayed with CURRENT engine code)"))
        File(file.parentFile, file.nameWithoutExtension + "_analysis.md").writeText(sb.toString())
    }
}
