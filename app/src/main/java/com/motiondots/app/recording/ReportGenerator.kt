package com.motiondots.app.recording

import com.motiondots.app.motion.MotionEngine
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** Builds a Markdown report from a [Recording]. Pure Kotlin so it runs on the phone and on the JVM. */
object ReportGenerator {

    private const val MARKER_WINDOW_MS = 4000L

    private fun f(v: Double, d: Int = 3) = String.format(Locale.US, "%.${d}f", v)
    private fun f(v: Float, d: Int = 3) = f(v.toDouble(), d)

    private class Stat(vals: List<Float>) {
        val n = vals.size
        val mean = if (n == 0) 0.0 else vals.sumOf { it.toDouble() } / n
        val std = if (n < 2) 0.0 else sqrt(vals.sumOf { (it - mean) * (it - mean) } / (n - 1))
        val min = vals.minOrNull()?.toDouble() ?: 0.0
        val max = vals.maxOrNull()?.toDouble() ?: 0.0
    }

    private fun statRow(name: String, vals: List<Float>): String {
        val s = Stat(vals)
        return "| $name | ${f(s.mean)} | ${f(s.std)} | ${f(s.min)} | ${f(s.max)} |"
    }

    fun generate(rec: Recording, title: String = "MotionDots recording report"): String {
        val sb = StringBuilder()
        val s = rec.samples
        val warnings = ArrayList<String>()

        sb.appendLine("# $title")
        sb.appendLine()

        sb.appendLine("## Metadata")
        sb.appendLine()
        if (rec.meta.isEmpty()) sb.appendLine("(none)") else {
            sb.appendLine("| key | value |")
            sb.appendLine("|---|---|")
            for ((k, v) in rec.meta) sb.appendLine("| $k | $v |")
        }
        sb.appendLine()

        if (s.isEmpty()) {
            sb.appendLine("**No samples recorded.**")
            return sb.toString()
        }

        // ---------------------------------------------------------- data quality
        val durationS = (s.last().tMs - s.first().tMs) / 1000.0
        val gaps = (1 until s.size).map { (s[it].tMs - s[it - 1].tMs) }
        val nonMono = gaps.count { it < 0 }
        val maxGap = gaps.maxOrNull() ?: 0L
        val bigGaps = gaps.count { it > 100 }
        val zeroDt = gaps.count { it == 0L }
        val rows = s.size
        val rate = if (durationS > 0) rows / durationS else 0.0
        sb.appendLine("## Data quality")
        sb.appendLine()
        sb.appendLine("- Rows: $rows over ${f(durationS, 1)} s (${f(rate, 1)} rows/s; each accelerometer or gyroscope event is one row, so the per-sensor rate is roughly half of this)")
        sb.appendLine("- Largest gap between rows: $maxGap ms; gaps > 100 ms: $bigGaps; rows with identical timestamp: $zeroDt; time going backwards: $nonMono")
        sb.appendLine("- Markers: ${rec.markers.size}")
        sb.appendLine()
        if (durationS < 5) warnings.add("Recording shorter than 5 s - too short for meaningful conclusions.")
        if (rate < 40) warnings.add("Low row rate (${f(rate, 1)}/s) - sensors may be throttled (app in background or screen off?).")
        if (bigGaps > 0) warnings.add("$bigGaps gaps longer than 100 ms - motion may be under-sampled there.")
        if (nonMono > 0) warnings.add("Timestamps went backwards $nonMono times - data may be corrupted.")

        // ---------------------------------------------------------- raw sensors
        val amag = s.map { hypot(hypot(it.ax.toDouble(), it.ay.toDouble()), it.az.toDouble()).toFloat() }
        val gmag = s.map { hypot(hypot(it.gx.toDouble(), it.gy.toDouble()), it.gz.toDouble()).toFloat() }
        sb.appendLine("## Raw sensors")
        sb.appendLine()
        sb.appendLine("| Signal | mean | std | min | max |")
        sb.appendLine("|---|---|---|---|---|")
        sb.appendLine(statRow("accel x (m/s^2)", s.map { it.ax }))
        sb.appendLine(statRow("accel y (m/s^2)", s.map { it.ay }))
        sb.appendLine(statRow("accel z (m/s^2)", s.map { it.az }))
        sb.appendLine(statRow("accel magnitude", amag))
        sb.appendLine(statRow("gyro x (rad/s)", s.map { it.gx }))
        sb.appendLine(statRow("gyro y (rad/s)", s.map { it.gy }))
        sb.appendLine(statRow("gyro z (rad/s)", s.map { it.gz }))
        sb.appendLine(statRow("gyro magnitude", gmag))
        sb.appendLine()
        val am = Stat(amag)
        if (am.mean < 9.0 || am.mean > 10.8) warnings.add("Mean accelerometer magnitude ${f(am.mean, 2)} is far from 9.81 - sensor scaling/units look wrong.")

        // ---------------------------------------------------------- engine output
        val ff = s.map { abs(it.feltForward) }
        val fl = s.map { abs(it.feltLateral) }
        val active = s.count { it.feltForward != 0f || it.feltLateral != 0f }
        val strong = s.count { abs(it.feltForward) > 0.5f || abs(it.feltLateral) > 0.5f }
        val peakF = s.maxByOrNull { abs(it.feltForward) }!!.feltForward
        val peakL = s.maxByOrNull { abs(it.feltLateral) }!!.feltLateral
        sb.appendLine("## Engine output")
        sb.appendLine()
        sb.appendLine("| Signal | mean | std | min | max |")
        sb.appendLine("|---|---|---|---|---|")
        sb.appendLine(statRow("forward accel (m/s^2)", s.map { it.forward }))
        sb.appendLine(statRow("lateral accel (m/s^2)", s.map { it.lateral }))
        sb.appendLine(statRow("felt forward", s.map { it.feltForward }))
        sb.appendLine(statRow("felt lateral", s.map { it.feltLateral }))
        sb.appendLine(statRow("handling confidence", s.map { it.confidence }))
        sb.appendLine()
        sb.appendLine("- Peak felt forward: ${f(peakF)}; peak felt lateral: ${f(peakL)}")
        sb.appendLine("- Output non-zero: ${f(100.0 * active / rows, 1)}% of rows; |felt| > 0.5: ${f(100.0 * strong / rows, 1)}% of rows")
        sb.appendLine()
        if (ff.maxOrNull() == 0f && fl.maxOrNull() == 0f) warnings.add("Engine output was zero for the whole recording - either no motion or the dead-zone swallowed everything.")

        // ---------------------------------------------------------- sensor convention self-check
        sb.appendLine("## Sensor convention self-check (gyro sign vs gravity)")
        sb.appendLine()
        val asRecorded = gravityTrackingError(s, false)
        val flipped = gravityTrackingError(s, true)
        if (asRecorded.first < 100) {
            sb.appendLine("Not enough hand rotation in this recording (${asRecorded.first} qualifying rows; need >= 100 rows with tilting rotation > 0.3 rad/s while the accelerometer reads about 1 g). Next time, tilt/rotate the phone slowly by hand through about 90 degrees for ~10 s before mounting it.")
        } else {
            sb.appendLine("Replays the raw data twice and measures how well the engine's gravity estimate follows the accelerometer direction while the phone is being rotated: with the gyro as recorded, and with its sign flipped.")
            sb.appendLine()
            sb.appendLine("- Rows used: ${asRecorded.first}")
            sb.appendLine("- Mean gravity-tracking error, gyro as recorded: ${f(asRecorded.second, 1)} deg")
            sb.appendLine("- Mean gravity-tracking error, gyro sign flipped: ${f(flipped.second, 1)} deg")
            if (flipped.second < 0.7 * asRecorded.second) {
                sb.appendLine("- Verdict: **SUSPECT** - the flipped gyro tracks gravity better, so this device's gyro/accelerometer axes do not follow the convention the engine assumes.")
                warnings.add("Gyro sign self-check SUSPECT: engine's rotation convention may not match this device.")
            } else {
                sb.appendLine("- Verdict: convention OK (recorded gyro sign tracks gravity at least as well as the flipped one).")
            }
        }
        sb.appendLine()

        // ---------------------------------------------------------- calibration heuristic
        sb.appendLine("## Phone-to-vehicle axis estimate (heuristic)")
        sb.appendLine()
        val pts = s.filter { hypot(hypot(it.gx.toDouble(), it.gy.toDouble()), it.gz.toDouble()) < 0.05 && hypot(it.forward.toDouble(), it.lateral.toDouble()) > 0.3 }
        if (pts.size < 50) {
            sb.appendLine("Insufficient straight-line acceleration/braking samples (${pts.size}; need >= 50 with gyro < 0.05 rad/s and horizontal accel > 0.3 m/s^2).")
        } else {
            var suu = 0.0; var svv = 0.0; var suv = 0.0
            for (p in pts) { val u = p.forward.toDouble(); val v = p.lateral.toDouble(); suu += u * u; svv += v * v; suv += u * v }
            val theta = 0.5 * atan2(2 * suv, suu - svv) * 180.0 / PI
            val mid = (suu + svv) / 2
            val rad = sqrt(((suu - svv) / 2) * ((suu - svv) / 2) + suv * suv)
            val l1 = mid + rad; val l2 = mid - rad
            sb.appendLine("- Samples used: ${pts.size}")
            sb.appendLine("- Principal axis of straight-line horizontal acceleration is ${f(theta, 1)} deg from the engine's forward axis (0 = aligned with engine forward, +-90 = aligned with engine lateral).")
            sb.appendLine("- Axis sharpness (smaller eigenvalue / larger): ${f(l2 / l1, 3)} (near 0 = clear single direction; near 1 = no dominant direction)")
            sb.appendLine("- Sign (forward vs backward) cannot be determined from this alone; use the ACCEL/BRAKE markers below.")
            if (abs(theta) > 20) warnings.add("Phone appears rotated ${f(theta, 0)} deg relative to the engine's assumed forward axis - engine axis assumption is wrong for this mount.")
        }
        sb.appendLine()

        // ---------------------------------------------------------- markers
        sb.appendLine("## Markers")
        sb.appendLine()
        if (rec.markers.isEmpty()) {
            sb.appendLine("No markers were recorded. Use the ACCEL / BRAKE / LEFT / RIGHT buttons during a drive so the sign convention can be checked.")
        } else {
            sb.appendLine("Window: ${MARKER_WINDOW_MS / 1000} s after each marker. Convention under test: ACCEL -> forward accel > 0, BRAKE -> < 0, LEFT -> lateral accel < 0, RIGHT -> > 0.")
            sb.appendLine()
            sb.appendLine("| Time (s) | Label | mean fwd accel | mean lat accel | peak felt F | peak felt L | sign check |")
            sb.appendLine("|---|---|---|---|---|---|---|")
            val t0 = s.first().tMs
            for (m in rec.markers) {
                val w = s.filter { it.tMs >= m.tMs && it.tMs <= m.tMs + MARKER_WINDOW_MS }
                if (w.isEmpty()) {
                    sb.appendLine("| ${f((m.tMs - t0) / 1000.0, 1)} | ${m.label} | - | - | - | - | no data after marker |")
                    continue
                }
                val mf = w.sumOf { it.forward.toDouble() } / w.size
                val ml = w.sumOf { it.lateral.toDouble() } / w.size
                val pf = w.maxByOrNull { abs(it.feltForward) }!!.feltForward
                val pl = w.maxByOrNull { abs(it.feltLateral) }!!.feltLateral
                val label = m.label.uppercase(Locale.US)
                val check = when {
                    label.startsWith("ACCEL") -> signCheck(mf, +1.0)
                    label.startsWith("BRAKE") -> signCheck(mf, -1.0)
                    label.startsWith("LEFT") -> signCheck(ml, -1.0)
                    label.startsWith("RIGHT") -> signCheck(ml, +1.0)
                    else -> "-"
                }
                if (check.startsWith("MISMATCH")) warnings.add("Marker '${m.label}' at ${f((m.tMs - t0) / 1000.0, 1)} s: engine sign convention does not match the real vehicle motion.")
                sb.appendLine("| ${f((m.tMs - t0) / 1000.0, 1)} | ${m.label} | ${f(mf)} | ${f(ml)} | ${f(pf)} | ${f(pl)} | $check |")
            }
        }
        sb.appendLine()

        sb.appendLine("## Warnings")
        sb.appendLine()
        if (warnings.isEmpty()) sb.appendLine("None.") else warnings.distinct().forEach { sb.appendLine("- $it") }
        sb.appendLine()
        return sb.toString()
    }

    /** Mean angle (deg) between the engine's gravity estimate and the accelerometer direction while the phone is rotating. */
    private fun gravityTrackingError(samples: List<RecordedSample>, flipGyro: Boolean): Pair<Int, Double> {
        val engine = MotionEngine()
        val sgn = if (flipGyro) -1f else 1f
        var n = 0
        var sum = 0.0
        var rotatingUntil = Long.MIN_VALUE
        for (r in samples) {
            engine.addSample(r.ax, r.ay, r.az, sgn * r.gx, sgn * r.gy, sgn * r.gz, r.tMs)
            val am = hypot(hypot(r.ax.toDouble(), r.ay.toDouble()), r.az.toDouble())
            // Only rotation that actually moves gravity in the device frame is informative: remove the part of the
            // gyro along the gravity direction (a car turning about the vertical tells us nothing about the sign).
            val up = if (am > 1e-6) doubleArrayOf(r.ax / am, r.ay / am, r.az / am) else doubleArrayOf(0.0, 0.0, 1.0)
            val along = r.gx * up[0] + r.gy * up[1] + r.gz * up[2]
            val gm = hypot(hypot(r.gx - along * up[0], r.gy - along * up[1]), r.gz - along * up[2])
            if (gm > 0.3) rotatingUntil = r.tMs + 500
            if (r.tMs <= rotatingUntil && am in 9.2..10.4) {
                val (ex, ey, ez) = engine.getEstimatedGravity()
                val en = sqrt((ex * ex + ey * ey + ez * ez).toDouble())
                if (en > 1e-6) {
                    val cosA = ((ex * r.ax + ey * r.ay + ez * r.az) / (en * am)).coerceIn(-1.0, 1.0)
                    sum += Math.toDegrees(kotlin.math.acos(cosA))
                    n++
                }
            }
        }
        return n to (if (n > 0) sum / n else 0.0)
    }

    private fun signCheck(mean: Double, expected: Double): String = when {
        abs(mean) < 0.1 -> "weak signal (|mean| < 0.1)"
        mean * expected > 0 -> "match"
        else -> "MISMATCH (opposite sign)"
    }
}
