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

    @Test
    fun report_flags_forward_inversion_for_top_toward_front() {
        val report = ReportGenerator.generate(syntheticDrive(Mount.FLAT_TOP_FORWARD))
        assertTrue(markerLine(report, "ACCEL").contains("MISMATCH"))
        assertTrue(markerLine(report, "BRAKE").contains("MISMATCH"))
        assertTrue(markerLine(report, "LEFT").contains("match") && !markerLine(report, "LEFT").contains("MISMATCH"))
        assertTrue(markerLine(report, "RIGHT").contains("match") && !markerLine(report, "RIGHT").contains("MISMATCH"))
    }

    @Test
    fun report_flags_lateral_inversion_for_top_toward_rear() {
        val report = ReportGenerator.generate(syntheticDrive(Mount.FLAT_TOP_REAR))
        assertTrue(!markerLine(report, "ACCEL").contains("MISMATCH") && markerLine(report, "ACCEL").contains("match"))
        assertTrue(markerLine(report, "LEFT").contains("MISMATCH"))
    }

    @Test
    fun report_detects_rotated_mount_axis() {
        val report = ReportGenerator.generate(syntheticDrive(Mount.FLAT_TOP_LEFT))
        assertTrue(report.contains("Phone appears rotated"))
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
        val path = System.getenv("MOTIONDOTS_CSV")
        assumeTrue("MOTIONDOTS_CSV not set", !path.isNullOrBlank())
        val file = File(path!!)
        val rec = RecordingCsv.parse(file.readText())
        val sb = StringBuilder()
        sb.appendLine(ReportGenerator.generate(rec, "Analysis of ${file.name} (as recorded on device)"))
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine(ReportGenerator.generate(Replay.rerun(rec), "Analysis of ${file.name} (replayed with CURRENT engine code)"))
        File(file.parentFile, file.nameWithoutExtension + "_analysis.md").writeText(sb.toString())
    }
}
