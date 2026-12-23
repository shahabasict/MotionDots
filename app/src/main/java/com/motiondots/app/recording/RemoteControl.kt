package com.motiondots.app.recording

/** What the remote-control layer needs from a recorder. Implemented by [RecordingController]; faked in unit tests. */
interface RecorderApi {
    val isRecording: Boolean
    val rowCount: Int
    val markerCount: Int
    /** Total sensor samples that reached the recorder tap since the app started (recording or not). */
    val samplesSeen: Long
    /** Milliseconds since the last sample arrived, or [Long.MAX_VALUE] if none ever did. */
    fun msSinceLastSample(): Long
    fun start(name: String, mount: String, notes: String)
    fun marker(label: String)
    fun stop(): SavedRecording?
}

data class RemoteResult(val ok: Boolean, val text: String)

/**
 * Process-wide handle so that something outside the UI (the debug-only broadcast receiver used by devtest/run.sh)
 * can reach the recorder that the Diagnostics screen owns. The screen registers itself while it is visible.
 */
object RemoteControl {
    @Volatile
    var controller: RecorderApi? = null
}

/**
 * Pure command handling for the adb test harness, so it can be unit tested without Android.
 * Commands: STATUS, START (name, mount, notes), MARKER (label), STOP.
 * Results are one line of space-separated key=value pairs, starting with OK or ERR.
 */
object RemoteCommands {
    const val ACTION_PREFIX = "com.motiondots.app.debug."

    /** Sensors must have delivered a sample this recently for the app to count as "live". */
    const val LIVE_WITHIN_MS = 2000L

    fun handle(
        command: String,
        args: Map<String, String>,
        rec: RecorderApi?,
        onSaved: (SavedRecording) -> Unit = {}
    ): RemoteResult {
        if (rec == null) {
            return RemoteResult(false, "ERR no_recorder hint=open_the_Diagnostics_tab")
        }
        return when (command.uppercase()) {
            "STATUS" -> RemoteResult(true, status(rec))
            "START" -> {
                if (rec.isRecording) return RemoteResult(false, "ERR already_recording ${kv(rec)}")
                if (rec.msSinceLastSample() > LIVE_WITHIN_MS) {
                    return RemoteResult(false, "ERR sensors_not_flowing ${kv(rec)} hint=keep_screen_on_and_app_in_foreground")
                }
                rec.start(args["name"].orEmpty(), args["mount"].orEmpty(), args["notes"].orEmpty())
                RemoteResult(true, "OK started ${kv(rec)}")
            }
            "MARKER" -> {
                val label = args["label"].orEmpty().trim()
                if (label.isEmpty()) return RemoteResult(false, "ERR missing_label")
                if (!rec.isRecording) return RemoteResult(false, "ERR not_recording")
                rec.marker(label)
                RemoteResult(true, "OK marker label=${label.replace(' ', '_')} ${kv(rec)}")
            }
            "STOP" -> {
                if (!rec.isRecording) return RemoteResult(false, "ERR not_recording")
                val saved = rec.stop() ?: return RemoteResult(false, "ERR nothing_saved")
                onSaved(saved)
                RemoteResult(
                    true,
                    "OK stopped rows=${saved.rows} duration_s=${"%.1f".format(java.util.Locale.US, saved.durationS)} " +
                        "csv=${saved.csv.absolutePath} report=${saved.report.absolutePath}"
                )
            }
            else -> RemoteResult(false, "ERR unknown_command command=$command")
        }
    }

    private fun kv(rec: RecorderApi): String =
        "recording=${if (rec.isRecording) 1 else 0} rows=${rec.rowCount} markers=${rec.markerCount}"

    private fun status(rec: RecorderApi): String {
        val last = rec.msSinceLastSample()
        val live = last <= LIVE_WITHIN_MS
        return "OK status live=${if (live) 1 else 0} samples=${rec.samplesSeen} " +
            "last_sample_ms=${if (last == Long.MAX_VALUE) -1 else last} ${kv(rec)}"
    }
}
