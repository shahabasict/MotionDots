package com.motiondots.app.motion.sim

import com.motiondots.app.motion.MotionEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Adversarial checks aimed at flaws the scenario simulation could share with the engine (same author, same
 * assumptions): the gyro sign on every axis (with an independently written rotation integrator), gyro bias,
 * a pause in sensor delivery, the phone being handled before the first turn, accelerating/braking inside
 * turns, and different sensor rates.
 */
class EngineRobustnessTest {

    // ------------------------------------------------------------------ small independent rotation maths

    private fun identity() = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))

    private fun mul(a: Array<DoubleArray>, b: Array<DoubleArray>) =
        Array(3) { i -> DoubleArray(3) { j -> a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j] } }

    /** Rotation matrix about unit axis k by angle a (right-hand rule). */
    private fun rodrigues(k: DoubleArray, a: Double): Array<DoubleArray> {
        val c = cos(a); val s = sin(a); val t = 1 - c
        return arrayOf(
            doubleArrayOf(t * k[0] * k[0] + c, t * k[0] * k[1] - s * k[2], t * k[0] * k[2] + s * k[1]),
            doubleArrayOf(t * k[0] * k[1] + s * k[2], t * k[1] * k[1] + c, t * k[1] * k[2] - s * k[0]),
            doubleArrayOf(t * k[0] * k[2] - s * k[1], t * k[1] * k[2] + s * k[0], t * k[2] * k[2] + c)
        )
    }

    private fun unit(v: DoubleArray): DoubleArray { val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); return doubleArrayOf(v[0] / n, v[1] / n, v[2] / n) }

    /** World "up" (0,0,1) expressed in the device frame, where R's columns are the device axes in the world. */
    private fun upInDevice(r: Array<DoubleArray>) = doubleArrayOf(r[2][0], r[2][1], r[2][2])

    private fun angleDeg(a: DoubleArray, b: DoubleArray): Double {
        val d = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]) * sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]))
        return acos(d.coerceIn(-1.0, 1.0)) * 180.0 / PI
    }

    // ------------------------------------------------------------------ 1. gyro sign on every axis

    @Test
    fun gravity_follows_an_independent_rotation_integrator_on_arbitrary_axes() {
        val axes = listOf(doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(-2.0, 1.0, 0.5), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(-1.0, -1.0, 0.2))
        for (axis in axes) {
            val k = unit(axis)
            val engine = MotionEngine()
            var r = identity()
            var ts = 0L
            var maxErr = 0.0
            for (i in 0 until 1400) {
                val t = i * 0.01
                val rate = if (t in 6.0..8.0) 1.5 * sin(PI * (t - 6.0) / 2.0) else 0.0 // ~109 degrees in total
                if (rate != 0.0) r = mul(r, rodrigues(k, rate * 0.01)) // body-frame angular velocity: R <- R * exp(w dt)
                val u = upInDevice(r)
                val g = 9.80665
                engine.addSample((g * u[0]).toFloat(), (g * u[1]).toFloat(), (g * u[2]).toFloat(),
                    (k[0] * rate).toFloat(), (k[1] * rate).toFloat(), (k[2] * rate).toFloat(), ts)
                ts += 10
                if (t > 3.0) {
                    val (ex, ey, ez) = engine.getEstimatedGravity()
                    maxErr = max(maxErr, angleDeg(doubleArrayOf(ex.toDouble(), ey.toDouble(), ez.toDouble()), u))
                }
            }
            assertTrue("axis ${axis.toList()}: gravity estimate was up to $maxErr deg off the true direction", maxErr < 4.0)
        }
    }

    // ------------------------------------------------------------------ 2. gyro bias

    private fun stationary(seconds: Double) = Scenario("stationary", 0.0, seconds, 0.0, { _ -> VehicleInput() })

    @Test
    fun small_gyro_bias_does_not_cause_persistent_false_output() {
        for (m in listOf(Mount.FLAT_TOP_FORWARD, Mount.CRADLE_PITCH_30)) {
            // 0.004 rad/s is about 0.23 deg/s per axis: typical residual bias of a consumer MEMS gyroscope
            val s = DriveSimulator.run(stationary(180.0), m, gyroBias = doubleArrayOf(0.004, -0.003, 0.003))
            val peak = s.filter { it.tEvent > 20.0 }.maxOf { max(abs(it.state.feltForward), abs(it.state.feltLateral)) }
            assertTrue("${m.name}: stationary false felt force with gyro bias = $peak", peak < 0.2f)
        }
    }

    @Test
    fun larger_gyro_bias_is_still_handled() {
        for (bias in listOf(0.01, 0.02)) for (m in listOf(Mount.FLAT_TOP_FORWARD, Mount.CRADLE_PITCH_30)) {
            val s = DriveSimulator.run(stationary(120.0), m, gyroBias = doubleArrayOf(bias, -bias, bias))
            val peak = s.filter { it.tEvent > 20.0 }.maxOf { max(abs(it.state.feltForward), abs(it.state.feltLateral)) }
            assertTrue("${m.name}: bias $bias rad/s gave false felt force $peak", peak < 0.2f)
        }
    }

    @Test
    fun a_drive_with_bias_keeps_correct_signs_and_gain_after_a_turn() {
        val bias = doubleArrayOf(0.005, -0.004, 0.004)
        val sc = Scenario("drive", 30.0, 40.0, 6.0, { t ->
            when {
                t < 6.0 -> { val y = profile(t, 6.0, 0.3, 1.0); VehicleInput(aRight = -10.0 * y, yawRate = y) }
                t in 14.0..18.0 -> VehicleInput(aForward = profile(t - 14.0, 4.0, 2.0))
                t in 26.0..29.0 -> VehicleInput(aForward = profile(t - 26.0, 3.0, -3.0))
                else -> VehicleInput()
            }
        })
        for (m in listOf(Mount.FLAT_TOP_FORWARD, Mount.FLAT_TOP_REAR, Mount.CRADLE_PITCH_30)) {
            val s = DriveSimulator.run(sc, m, gyroBias = bias)
            val launch = s.filter { it.tEvent in 14.0..19.0 }.minOf { it.state.feltForward }
            val brake = s.filter { it.tEvent in 26.0..30.0 }.maxOf { it.state.feltForward }
            assertTrue("${m.name}: launch felt $launch (want about -1.7)", launch < -1.4f)
            assertTrue("${m.name}: brake felt $brake (want about +2.3)", brake > 1.9f)
        }
    }

    @Test
    fun gyro_bias_does_not_hide_a_real_launch() {
        val sc = Scenario("launch with bias", 60.0, 4.0, 6.0, { t -> VehicleInput(aForward = profile(t, 4.0, 2.0)) })
        val s = DriveSimulator.run(sc, Mount.FLAT_TOP_FORWARD, gyroBias = doubleArrayOf(0.004, -0.003, 0.003))
        val peak = s.filter { it.tEvent in 0.0..5.0 }.minOf { it.state.feltForward }
        assertTrue("launch seen as $peak", peak < -1.3f)
    }

    @Test
    fun a_gentle_highway_curve_still_calibrates_a_reversed_phone() {
        // 0.05 rad/s at 25 m/s = 1.25 m/s^2 of cornering: slow steady curves must not be swallowed by bias learning.
        val sc = Scenario("gentle curve", 20.0, 24.0, 4.0, { t ->
            when {
                t < 10.0 -> { val w = profile(t, 10.0, 0.05, 1.0); VehicleInput(aRight = -25.0 * w, yawRate = w) }
                t in 15.0..19.0 -> VehicleInput(aForward = profile(t - 15.0, 4.0, 2.0))
                else -> VehicleInput()
            }
        })
        val s = DriveSimulator.run(sc, Mount.FLAT_TOP_REAR).filter { it.tEvent in 15.0..20.0 }
        val f = s.minOf { it.state.feltForward }
        assertTrue("launch felt $f (want about -1.7)", f < -1.4f)
    }

    // ------------------------------------------------------------------ 3. pause in sensor delivery

    @Test
    fun resumes_cleanly_after_a_long_pause_with_the_phone_moved() {
        val engine = MotionEngine()
        var ts = 0L
        for (i in 0 until 1000) { engine.addSample(0f, 0f, 9.80665f, 0f, 0f, 0f, ts); ts += 10 } // 10 s flat
        ts += 10_000 // 10 s with no samples (app backgrounded); the phone is picked up and tilted 40 deg meanwhile
        val th = Math.toRadians(40.0)
        val ay = (9.80665 * sin(th)).toFloat(); val az = (9.80665 * cos(th)).toFloat()
        var peakAfter3s = 0f
        for (i in 0 until 1000) {
            val st = engine.addSample(0f, ay, az, 0f, 0f, 0f, ts); ts += 10
            if (i > 300) peakAfter3s = max(peakAfter3s, max(abs(st.feltForward), abs(st.feltLateral)))
        }
        assertTrue("false felt force 3 s after resuming: $peakAfter3s", peakAfter3s < 0.2f)
    }

    // ------------------------------------------------------------------ 4. acceleration/braking inside turns

    private val turnLength = 12.0

    /** Four same-direction turns (roundabout-style), each with braking early / accelerating late, then a straight launch. */
    private fun turnsWithLongitudinal(trailBraking: Boolean) = Scenario("turns + longitudinal", 20.0, 54.0, 6.0, { t ->
        if (t >= 48.0) VehicleInput(aForward = profile(t - 48.0, 4.0, 2.0))
        else {
            val tt = t % turnLength
            val w = profile(tt, 6.0, 0.3, 1.0)
            val brake = if (trailBraking) profile(tt, 2.5, -1.5, 0.5) else 0.0
            val accel = profile(tt - 3.5, 2.5, 1.5, 0.5)
            VehicleInput(aForward = brake + accel, aRight = -10.0 * w, yawRate = w)
        }
    })

    @Test
    fun accelerating_and_braking_inside_turns_does_not_skew_the_learned_axis() {
        for (trail in listOf(false, true)) for (m in listOf(Mount.FLAT_TOP_FORWARD, Mount.FLAT_TOP_REAR, Mount.CRADLE_PITCH_30)) {
            val sc = turnsWithLongitudinal(trail)
            val s = DriveSimulator.run(sc, m).filter { it.tEvent in 48.0..53.0 } // the straight launch
            val f = s.minOf { it.state.feltForward }
            val l = s.maxByOrNull { abs(it.state.feltLateral) }!!.state.feltLateral
            val leak = abs(l) / abs(f)
            assertTrue("${m.name} trailBraking=$trail: launch felt F=$f, leak into lateral=$l (ratio $leak)", f < -1.3f && leak < 0.2f)
        }
    }

    // ------------------------------------------------------------------ 5. phone handled before the first turn

    @Test
    fun hand_motion_before_the_drive_does_not_prevent_correct_calibration() {
        for (seed in 1L..6L) {
            val rnd = Random(seed)
            val engine = MotionEngine()
            var r = identity()
            val w = DoubleArray(3); val hand = DoubleArray(3)
            var ts = 1_000_000L
            val dt = 0.01
            for (i in 0 until 2000) { // 20 s of the phone being waved around by hand
                for (a in 0..2) {
                    w[a] += -w[a] * dt / 1.0 + 1.2 * sqrt(dt) * rnd.nextGaussian()
                    hand[a] += -hand[a] * dt / 0.5 + 3.0 * sqrt(dt) * rnd.nextGaussian()
                }
                val mag = sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2])
                if (mag > 1e-9) r = mul(r, rodrigues(doubleArrayOf(w[0] / mag, w[1] / mag, w[2] / mag), mag * dt))
                val u = upInDevice(r)
                engine.addSample((9.80665 * u[0] + hand[0]).toFloat(), (9.80665 * u[1] + hand[1]).toFloat(), (9.80665 * u[2] + hand[2]).toFloat(),
                    w[0].toFloat(), w[1].toFloat(), w[2].toFloat(), ts)
                ts += 10
            }
            // The phone is now placed wherever the hand left it: its pose is the mount for the drive that follows.
            val mount = Mount("handled seed $seed", doubleArrayOf(r[0][0], r[1][0], r[2][0]), doubleArrayOf(r[0][1], r[1][1], r[2][1]), doubleArrayOf(r[0][2], r[1][2], r[2][2]))
            val drive = Scenario("drive", 8.0, 40.0, 6.0, { t ->
                when {
                    t < 6.0 -> { val y = profile(t, 6.0, 0.3, 1.0); VehicleInput(aRight = -10.0 * y, yawRate = y) }
                    t in 12.0..18.0 -> { val y = profile(t - 12.0, 6.0, -0.3, 1.0); VehicleInput(aRight = -10.0 * y, yawRate = y) }
                    t in 30.0..34.0 -> VehicleInput(aForward = profile(t - 30.0, 4.0, 2.0))
                    else -> VehicleInput()
                }
            })
            val s = DriveSimulator.run(drive, mount, engine = engine, baseMs = ts + 10, seed = seed)
            val launch = s.filter { it.tEvent in 30.0..35.0 }
            val f = launch.minOf { it.state.feltForward }
            val l = launch.maxByOrNull { abs(it.state.feltLateral) }!!.state.feltLateral
            assertTrue("seed $seed: launch felt F=$f lateral leak=$l calibrated=${launch.last().state.axisCalibrated}", f < -1.3f && abs(l) < 0.4f)
        }
    }

    // ------------------------------------------------------------------ 6. sensor-rate independence

    @Test
    fun result_does_not_depend_on_sensor_rate_or_delivery_style() {
        val sc = Scenario("two turns", 20.0, 24.0, 4.0, { t ->
            when {
                t < 6.0 -> { val y = profile(t, 6.0, 0.3, 1.0); VehicleInput(aRight = -10.0 * y, yawRate = y) }
                t in 14.0..20.0 -> { val y = profile(t - 14.0, 6.0, -0.3, 1.0); VehicleInput(aRight = -10.0 * y, yawRate = y) }
                else -> VehicleInput()
            }
        })
        fun peak(hz: Int, inter: Boolean): Float =
            DriveSimulator.run(sc, Mount.FLAT_TOP_REAR, hz = hz, interleaved = inter).filter { it.tEvent in 14.0..21.0 }.minOf { it.state.feltLateral }
        val ref = peak(100, false)
        for ((hz, inter) in listOf(50 to false, 200 to false, 50 to true, 100 to true)) {
            val p = peak(hz, inter)
            assertTrue("hz=$hz interleaved=$inter: peak lateral $p vs 100 Hz reference $ref", abs(p - ref) < 0.15f * abs(ref))
        }
        assertTrue("reference right-turn peak should be about -2.3 (pushes left), was $ref", ref < -1.8f)
    }
}
