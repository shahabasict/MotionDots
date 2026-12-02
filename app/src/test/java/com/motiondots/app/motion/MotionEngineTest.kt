package com.motiondots.app.motion

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.cos

class MotionEngineTest {
    @Test
    fun stationary_produces_zero_motion() {
        val engine = MotionEngine()
        val ts = 1000L
        var state = engine.addSample(0f, 0f, 9.80665f, 0f, 0f, 0f, ts)
        // feed a few samples
        for (i in 1..10) {
            state = engine.addSample(0f, 0f, 9.80665f, 0f, 0f, 0f, ts + i * 100)
        }
        assertEquals(0f, state.forwardAcceleration, 0.05f)
        assertEquals(0f, state.lateralAcceleration, 0.05f)
        assertEquals(0f, state.feltForward, 0.1f)
        assertEquals(0f, state.feltLateral, 0.1f)
    }

    @Test
    fun rotating_phone_rotates_gravity_estimate_and_produces_no_linear_motion() {
        val engine = MotionEngine()
        val ts0 = 1000L
        // start upright
        engine.addSample(0f, 0f, 9.80665f, 0f, 0f, 0f, ts0)

        // rotate 90 degrees around X over 1 second -> angular velocity ~ pi/2 rad / 1s
        val totalAngle = Math.PI.toFloat() / 2f
        val duration = 1000f
        val steps = 20
        val dtMs = (duration / steps).toLong()
        val omega = totalAngle / (duration / 1000f) // rad/s

        var t = ts0
        for (i in 1..steps) {
            t += dtMs
            // compute rotated gravity vector analytically for this step angle
            val angle = omega * (i * dtMs.toFloat() / 1000f)
            val gx = 0f
            // Device rotated by +angle about X: world-up seen in device coordinates is (0, sin, cos).
            val gy = (sin(angle.toDouble()) * 9.80665).toFloat()
            val gz = (cos(angle.toDouble()) * 9.80665).toFloat()
            // supply gyro indicating rotation about X
            val state = engine.addSample(0f, gy, gz, omega, 0f, 0f, t)
            // linear felt forces should remain near zero
            assertEquals(0f, state.feltForward, 0.2f)
            assertEquals(0f, state.feltLateral, 0.2f)
        }
    }

    /** Settle at rest for 3 s so gravity is established, phone flat with top toward the front (default axis). */
    private fun settled(engine: MotionEngine, startMs: Long): Long {
        var t = startMs
        for (i in 0..300) { engine.addSample(0f, 0f, 9.80665f, 0f, 0f, 0f, t); t += 10 }
        return t
    }

    @Test
    fun forward_acceleration_has_correct_felt_sign() {
        val engine = MotionEngine()
        var t = settled(engine, 2000L)
        var state = engine.addSample(0f, 1.5f, 9.80665f, 0f, 0f, 0f, t)
        for (i in 1..20) { t += 10; state = engine.addSample(0f, 1.5f, 9.80665f, 0f, 0f, 0f, t) }
        // accelerating forward (device +Y, top toward front): forward accel positive, passenger pushed back
        assertTrue(state.forwardAcceleration > 1.0f)
        assertTrue(state.feltForward < -0.5f)
    }

    @Test
    fun braking_has_opposite_sign() {
        val engine = MotionEngine()
        var t = settled(engine, 3000L)
        var state = engine.addSample(0f, -2.0f, 9.80665f, 0f, 0f, 0f, t)
        for (i in 1..20) { t += 10; state = engine.addSample(0f, -2.0f, 9.80665f, 0f, 0f, 0f, t) }
        assertTrue(state.forwardAcceleration < -1.0f)
        assertTrue(state.feltForward > 0.5f)
    }

    @Test
    fun small_noise_within_dead_zone() {
        val engine = MotionEngine()
        var t = settled(engine, 4000L)
        var state = engine.addSample(0.01f, 0.02f, 9.80665f, 0f, 0f, 0f, t)
        state = engine.addSample(0.02f, 0.01f, 9.80665f, 0f, 0f, 0f, t + 100)
        assertEquals(0f, state.feltForward, 0.2f)
        assertEquals(0f, state.feltLateral, 0.2f)
    }

    @Test
    fun large_acceleration_is_limited_smoothly() {
        val engine = MotionEngine()
        var t = settled(engine, 5000L)
        var state = engine.addSample(30f, 0f, 9.80665f, 0f, 0f, 0f, t)
        for (i in 1..20) { t += 10; state = engine.addSample(30f, 0f, 9.80665f, 0f, 0f, 0f, t) }
        // huge lateral acceleration is limited smoothly to the configured limit (3.0)
        assertTrue(abs(state.feltLateral) > 2.5f && abs(state.feltLateral) <= 3.0f)
    }

    @Test
    fun handling_confidence_increases_with_gyro() {
        val engine = MotionEngine()
        val ts = 6000L
        val low = engine.addSample(0f, 0f, 9.8f, 0f, 0f, 0f, ts)
        val high = engine.addSample(0f, 0f, 9.8f, 2f, 1f, 0.5f, ts + 100)
        assertTrue(high.handlingConfidence >= low.handlingConfidence)
    }

    @Test
    fun timestamps_and_dt_handled_safely() {
        val engine = MotionEngine()
        val state1 = engine.addSample(0f, 0f, 9.8f, 0f, 0f, 0f, 0L)
        val state2 = engine.addSample(0f, 0f, 9.8f, 0f, 0f, 0f, 0L) // same timestamp
        assertNotNull(state1)
        assertNotNull(state2)
    }
}
