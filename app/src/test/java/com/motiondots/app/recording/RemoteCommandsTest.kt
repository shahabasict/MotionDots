package com.motiondots.app.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RemoteCommandsTest {

    private class FakeRecorder(var lastSampleAgeMs: Long = 10, var seen: Long = 500) : RecorderApi {
        var recording = false
        var markers = mutableListOf<String>()
        var startedWith: Triple<String, String, String>? = null
        override val isRecording get() = recording
        override val rowCount get() = if (recording) 123 else 0
        override val markerCount get() = markers.size
        override val samplesSeen get() = seen
        override fun msSinceLastSample() = if (seen == 0L) Long.MAX_VALUE else lastSampleAgeMs
        override fun start(name: String, mount: String, notes: String) { recording = true; startedWith = Triple(name, mount, notes) }
        override fun marker(label: String) { markers.add(label) }
        override fun stop(): SavedRecording? {
            if (!recording) return null
            recording = false
            return SavedRecording(File("/x/a.csv"), File("/x/a_report.md"), 321, 12.34)
        }
    }

    private fun run(cmd: String, rec: RecorderApi?, vararg args: Pair<String, String>, onSaved: (SavedRecording) -> Unit = {}) =
        RemoteCommands.handle(cmd, args.toMap(), rec, onSaved)

    @Test
    fun without_a_recorder_every_command_explains_what_to_do() {
        for (c in listOf("STATUS", "START", "MARKER", "STOP")) {
            val r = run(c, null)
            assertFalse(c, r.ok)
            assertTrue(r.text, r.text.startsWith("ERR no_recorder"))
        }
    }

    @Test
    fun status_reports_live_sensors_and_counters() {
        val r = run("STATUS", FakeRecorder())
        assertTrue(r.text, r.ok)
        assertTrue(r.text, r.text.startsWith("OK status live=1 samples=500 last_sample_ms=10 recording=0"))
    }

    @Test
    fun status_says_not_live_when_no_sample_ever_arrived() {
        val r = run("STATUS", FakeRecorder(seen = 0))
        assertTrue(r.text, r.ok)
        assertTrue(r.text, r.text.contains("live=0") && r.text.contains("last_sample_ms=-1"))
    }

    @Test
    fun start_passes_arguments_and_starts_recording() {
        val rec = FakeRecorder()
        val r = run("START", rec, "name" to "A_stationary", "mount" to "flat on table", "notes" to "n")
        assertTrue(r.text, r.ok)
        assertEquals(Triple("A_stationary", "flat on table", "n"), rec.startedWith)
        assertTrue(r.text, r.text.contains("recording=1"))
    }

    @Test
    fun start_is_refused_when_sensors_are_not_flowing() {
        val r = run("START", FakeRecorder(lastSampleAgeMs = 5000))
        assertFalse(r.ok)
        assertTrue(r.text, r.text.startsWith("ERR sensors_not_flowing"))
        val r2 = run("START", FakeRecorder(seen = 0))
        assertTrue(r2.text, r2.text.startsWith("ERR sensors_not_flowing"))
    }

    @Test
    fun start_twice_is_refused() {
        val rec = FakeRecorder()
        run("START", rec)
        val r = run("START", rec)
        assertFalse(r.ok)
        assertTrue(r.text, r.text.startsWith("ERR already_recording"))
    }

    @Test
    fun marker_needs_a_label_and_an_active_recording() {
        val rec = FakeRecorder()
        assertTrue(run("MARKER", rec, "label" to "LEFT").text.startsWith("ERR not_recording"))
        run("START", rec)
        assertTrue(run("MARKER", rec, "label" to "  ").text.startsWith("ERR missing_label"))
        val ok = run("MARKER", rec, "label" to "TILT PITCH")
        assertTrue(ok.text, ok.ok)
        assertEquals(listOf("TILT PITCH"), rec.markers)
        assertTrue(ok.text, ok.text.contains("label=TILT_PITCH"))
    }

    @Test
    fun stop_returns_paths_and_calls_the_saved_hook() {
        val rec = FakeRecorder()
        run("START", rec)
        var hooked: SavedRecording? = null
        val r = run("STOP", rec, onSaved = { hooked = it })
        assertTrue(r.text, r.ok)
        assertTrue(r.text, r.text.contains("rows=321") && r.text.contains("duration_s=12.3"))
        assertTrue(r.text, r.text.contains("csv=") && r.text.contains("a.csv") && r.text.contains("report="))
        assertEquals("a.csv", hooked?.csv?.name)
    }

    @Test
    fun stop_without_recording_and_unknown_commands_are_errors() {
        assertTrue(run("STOP", FakeRecorder()).text.startsWith("ERR not_recording"))
        assertTrue(run("DANCE", FakeRecorder()).text.startsWith("ERR unknown_command"))
    }

    @Test
    fun commands_are_case_insensitive() {
        assertTrue(run("status", FakeRecorder()).ok)
    }
}
