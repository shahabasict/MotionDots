package com.motiondots.app.recording

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.FileProvider
import com.motiondots.app.motion.MotionState
import com.motiondots.app.sensor.SensorBridge
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedRecording(val csv: File, val report: File, val rows: Int, val durationS: Double)

/**
 * Owns one recording session. Attach [tap] to a SensorBridge; call [start], [marker], [stop].
 * Files go to <external files>/recordings (pull with adb or use [shareIntent]).
 */
class RecordingController(private val context: Context) : RecorderApi {

    private val lock = Any()
    private var recorder: SessionRecorder? = null
    private var startedAtMs = 0L
    private var sessionName = ""

    @Volatile private var seen = 0L
    @Volatile private var lastSampleAtMs = 0L

    override val isRecording: Boolean get() = synchronized(lock) { recorder != null }
    override val rowCount: Int get() = synchronized(lock) { recorder?.size ?: 0 }
    override val markerCount: Int get() = synchronized(lock) { recorder?.markerCount ?: 0 }
    override val samplesSeen: Long get() = seen
    override fun msSinceLastSample(): Long =
        if (seen == 0L) Long.MAX_VALUE else SystemClock.elapsedRealtime() - lastSampleAtMs

    val tap = SensorBridge.SampleTap { tsMs, accel, gyro, state -> record(tsMs, accel, gyro, state) }

    private fun record(tsMs: Long, accel: FloatArray, gyro: FloatArray, state: MotionState) {
        lastSampleAtMs = SystemClock.elapsedRealtime()
        seen++
        synchronized(lock) { recorder?.addSample(tsMs, accel, gyro, state) }
    }

    fun outputDir(): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "recordings").apply { mkdirs() }
    }

    override fun start(name: String, mount: String, notes: String) {
        synchronized(lock) {
            if (recorder != null) return
            startedAtMs = System.currentTimeMillis()
            sessionName = sanitizeName(name)
            val meta = LinkedHashMap<String, String>()
            meta["session"] = name.ifBlank { "unnamed" }
            meta["mount"] = mount.ifBlank { "not described" }
            meta["notes"] = notes
            meta["started_at"] = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(startedAtMs))
            meta["device"] = "${Build.MANUFACTURER} ${Build.MODEL}"
            meta["android"] = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
            meta["app_version"] = try {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
            } catch (e: Exception) { "?" }
            meta["engine"] = "MotionEngine phase 11I/11J (unchanged by recorder)"
            meta["sampling"] = "SENSOR_DELAY_GAME"
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            describe(sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER))?.let { meta["accelerometer"] = it }
            describe(sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE))?.let { meta["gyroscope"] = it }
            recorder = SessionRecorder(meta)
        }
    }

    override fun marker(label: String) {
        synchronized(lock) { recorder?.addMarker(label) }
    }

    /** Stops recording and writes the CSV and Markdown report. Returns null if nothing was recording. */
    override fun stop(): SavedRecording? {
        val rec: Recording
        val name: String
        synchronized(lock) {
            val r = recorder ?: return null
            recorder = null
            rec = r.toRecording()
            name = sessionName
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(startedAtMs))
        val base = "motiondots_${stamp}_$name"
        val dir = outputDir()
        val csv = File(dir, "$base.csv")
        val report = File(dir, "${base}_report.md")
        csv.writeText(RecordingCsv.toCsv(rec))
        report.writeText(ReportGenerator.generate(rec, "MotionDots recording report: ${rec.meta["session"]}"))
        val dur = if (rec.samples.size > 1) (rec.samples.last().tMs - rec.samples.first().tMs) / 1000.0 else 0.0
        return SavedRecording(csv, report, rec.samples.size, dur)
    }

    fun shareIntent(saved: SavedRecording): Intent {
        val auth = "${context.packageName}.fileprovider"
        val uris = arrayListOf(
            FileProvider.getUriForFile(context, auth, saved.csv),
            FileProvider.getUriForFile(context, auth, saved.report)
        )
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "MotionDots recording ${saved.csv.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Share MotionDots recording").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun describe(s: Sensor?): String? =
        s?.let { "${it.name} (${it.vendor}), range ${it.maximumRange}, resolution ${it.resolution}, min delay ${it.minDelay} us" }

    private fun sanitizeName(n: String): String =
        n.trim().ifBlank { "session" }.replace(Regex("[^A-Za-z0-9_-]+"), "_").take(40)
}
