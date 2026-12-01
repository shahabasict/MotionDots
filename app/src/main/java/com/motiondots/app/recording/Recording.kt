package com.motiondots.app.recording

import com.motiondots.app.motion.MotionEngine
import com.motiondots.app.motion.MotionState

/**
 * One engine input/output row. Raw sensor values are stored exactly as handed to [MotionEngine.addSample]
 * (same timestamp, same values), so a recording can be replayed through any engine version offline.
 */
data class RecordedSample(
    val tMs: Long,
    val ax: Float, val ay: Float, val az: Float,
    val gx: Float, val gy: Float, val gz: Float,
    // engine output at the time of recording
    val forward: Float, val lateral: Float,
    val feltForward: Float, val feltLateral: Float,
    val confidence: Float
)

/** A labelled moment, e.g. "ACCEL" or "LEFT". [tMs] is the timestamp of the last sample at that moment. */
data class Marker(val tMs: Long, val label: String)

data class Recording(
    val meta: Map<String, String>,
    val samples: List<RecordedSample>,
    val markers: List<Marker>
)

/** In-memory recorder. Not thread-safe by design on its own; callers synchronise (see RecordingController). */
class SessionRecorder(
    val meta: LinkedHashMap<String, String>,
    private val maxSamples: Int = 1_500_000
) {
    private val samples = ArrayList<RecordedSample>()
    private val markers = ArrayList<Marker>()
    var dropped = 0
        private set

    val size: Int get() = samples.size
    val lastTimestampMs: Long get() = samples.lastOrNull()?.tMs ?: 0L
    val markerCount: Int get() = markers.size

    fun addSample(tMs: Long, a: FloatArray, g: FloatArray, s: MotionState) {
        if (samples.size >= maxSamples) { dropped++; return }
        samples.add(
            RecordedSample(
                tMs, a[0], a[1], a[2], g[0], g[1], g[2],
                s.forwardAcceleration, s.lateralAcceleration, s.feltForward, s.feltLateral, s.handlingConfidence
            )
        )
    }

    fun addMarker(label: String) {
        markers.add(Marker(lastTimestampMs, sanitizeLabel(label)))
    }

    fun toRecording(): Recording {
        val m = LinkedHashMap(meta)
        if (dropped > 0) m["dropped_samples"] = dropped.toString()
        return Recording(m, ArrayList(samples), ArrayList(markers))
    }

    companion object {
        fun sanitizeLabel(s: String) = s.replace(',', ';').replace('\n', ' ').replace('\r', ' ').trim()
    }
}

/** Re-run the raw sensor columns of a recording through a fresh [MotionEngine] (current code) in order. */
object Replay {
    fun rerun(rec: Recording): Recording {
        val engine = MotionEngine()
        val out = rec.samples.map { r ->
            val s = engine.addSample(r.ax, r.ay, r.az, r.gx, r.gy, r.gz, r.tMs)
            r.copy(
                forward = s.forwardAcceleration, lateral = s.lateralAcceleration,
                feltForward = s.feltForward, feltLateral = s.feltLateral, confidence = s.handlingConfidence
            )
        }
        val meta = LinkedHashMap(rec.meta)
        meta["replayed_with_current_engine"] = "true"
        return Recording(meta, out, rec.markers)
    }
}
