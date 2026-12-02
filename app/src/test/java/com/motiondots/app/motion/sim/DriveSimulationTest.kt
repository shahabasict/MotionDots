package com.motiondots.app.motion.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Level 1 simulation: synthetic car drives fed through MotionEngine.
 *
 * Truth convention used by the simulator (and checked here):
 *  - Felt force is the NEGATIVE of vehicle acceleration (a passenger is pushed back when the car accelerates
 *    and pushed outward in a turn).
 *  - feltForward positive = pushed forward (braking); feltLateral positive = pushed right (left turn).
 *
 * Running this class also writes a human-readable report to app/build/sim-report.md.
 */
class DriveSimulationTest {

    private val mounts = listOf(Mount.FLAT_TOP_FORWARD, Mount.FLAT_TOP_REAR, Mount.FLAT_TOP_LEFT, Mount.CRADLE_PITCH_30)

    private fun launch() = Scenario("launch +2 m/s^2 for 4 s", 30.0, 4.0, 6.0, { t -> VehicleInput(aForward = profile(t, 4.0, 2.0)) })
    private fun brake() = Scenario("hard brake -3 m/s^2 for 3 s", 30.0, 3.0, 6.0, { t -> VehicleInput(aForward = profile(t, 3.0, -3.0)) })
    private fun gentle() = Scenario("gentle accel +0.8 m/s^2 for 15 s", 30.0, 15.0, 8.0, { t -> VehicleInput(aForward = profile(t, 15.0, 0.8, 1.5)) })
    private fun leftTurn() = Scenario("left turn 10 m/s, 0.3 rad/s for 6 s", 30.0, 6.0, 6.0, { t ->
        val w = profile(t, 6.0, 0.3, 1.0); VehicleInput(aRight = -10.0 * w, yawRate = w)
    })
    private fun rightTurn() = Scenario("right turn 10 m/s, 0.3 rad/s for 6 s", 30.0, 6.0, 6.0, { t ->
        val w = profile(t, 6.0, -0.3, 1.0); VehicleInput(aRight = -10.0 * w, yawRate = w)
    })
    private fun slalom() = Scenario("slalom 0.2 Hz, +-2 m/s^2 for 20 s", 30.0, 20.0, 6.0, { t ->
        val w = 0.2 * Math.sin(2 * Math.PI * 0.2 * t); VehicleInput(aRight = -10.0 * w, yawRate = w)
    })
    private fun bump() = Scenario("speed bump, vertical +5 m/s^2 for 0.15 s", 30.0, 0.5, 6.0, { t ->
        VehicleInput(aUp = if (t in 0.1..0.25) 5.0 else 0.0)
    })
    private fun vibration() = Scenario("engine vibration 0.15 m/s^2, no motion", 30.0, 20.0, 0.0, { _ -> VehicleInput() }, 0.15)
    private fun stationary() = Scenario("stationary 60 s", 0.0, 60.0, 0.0, { _ -> VehicleInput() })
    private fun tiltChange() = Scenario("phone tilted 0->40 deg over 1.5 s (car stationary)", 30.0, 10.0, 10.0, { _ -> VehicleInput() },
        tilt = { t -> Math.toRadians(40.0) * smoothstep(t / 1.5) })

    @Test
    fun picking_up_and_tilting_phone_does_not_create_felt_force() {
        for (m in listOf(Mount.FLAT_TOP_FORWARD, Mount.FLAT_TOP_REAR)) {
            val s = DriveSimulator.run(tiltChange(), m).filter { it.tEvent in 0.0..20.0 }
            val peak = s.maxOf { maxOf(abs(it.state.feltForward), abs(it.state.feltLateral)) }
            assertTrue("tilt produced felt force $peak on ${m.name}", peak < 0.3f)
        }
    }

    /** Same scenario, but the engine first sees one 6 s left turn (as in any real drive) so it can learn the axes. */
    private val calibrationOffset = 14.0
    private fun afterCalibrationTurn(sc: Scenario) = Scenario(
        sc.name + " [after one calibration turn]", sc.leadSeconds, calibrationOffset + sc.eventSeconds, sc.tailSeconds,
        { t ->
            when {
                t < 6.0 -> { val w = profile(t, 6.0, 0.3, 1.0); VehicleInput(aRight = -10.0 * w, yawRate = w) }
                t < calibrationOffset -> VehicleInput()
                else -> sc.input(t - calibrationOffset)
            }
        }, sc.vibrationAmplitude, sc.tilt?.let { f -> { t: Double -> f(t - calibrationOffset) } }
    )

    private val motionScenarios get() = listOf(launch(), brake(), gentle(), leftTurn(), rightTurn(), slalom(), bump())

    // ---------------------------------------------------------------- metrics

    data class Metrics(
        val expF: Double, val expL: Double,       // peak expected felt (signed, largest |value|)
        val engF: Double, val engL: Double,       // engine peak felt in the same window (signed, largest |value|)
        val tailF: Double, val tailL: Double,     // max |felt| in the tail (rebound / drift)
        val warmupMaxF: Double, val warmupMaxL: Double // max |felt| in the last 5 s of lead-in
    )

    private fun signedPeak(values: List<Double>): Double = values.maxByOrNull { abs(it) } ?: 0.0

    private fun measure(sc: Scenario, samples: List<SimSample>, evStart: Double = 0.0, evLen: Double = sc.eventSeconds): Metrics {
        val event = samples.filter { it.tEvent in evStart..evStart + evLen + 1.0 }
        val tail = samples.filter { it.tEvent > evStart + evLen + 1.0 }
        val lead = samples.filter { it.tEvent in evStart - 5.0..evStart }
        return Metrics(
            expF = signedPeak(event.map { -it.truth.aForward }),
            expL = signedPeak(event.map { -it.truth.aRight }),
            engF = signedPeak(event.map { it.state.feltForward.toDouble() }),
            engL = signedPeak(event.map { it.state.feltLateral.toDouble() }),
            tailF = tail.maxOfOrNull { abs(it.state.feltForward.toDouble()) } ?: 0.0,
            tailL = tail.maxOfOrNull { abs(it.state.feltLateral.toDouble()) } ?: 0.0,
            warmupMaxF = lead.maxOfOrNull { abs(it.state.feltForward.toDouble()) } ?: 0.0,
            warmupMaxL = lead.maxOfOrNull { abs(it.state.feltLateral.toDouble()) } ?: 0.0
        )
    }

    private fun fmt(v: Double) = String.format(Locale.US, "%+.2f", v)

    private fun verdict(exp: Double, eng: Double): String = when {
        abs(exp) < 0.3 -> if (abs(eng) < 0.3) "ok(none)" else "CROSSTALK"
        abs(eng) < 0.05 -> "MISSED"
        exp * eng > 0 -> if (abs(eng) >= 0.5 * abs(exp)) "ok" else "weak"
        else -> "WRONG SIGN"
    }

    // ---------------------------------------------------------------- report

    @Test
    fun generate_report() {
        val sb = StringBuilder()
        sb.appendLine("# MotionEngine Level 1 simulation report")
        sb.appendLine()
        sb.appendLine("Generated by `DriveSimulationTest.generate_report`. 100 Hz, sensor noise sigma ${DriveSimulator.ACCEL_NOISE} m/s^2 accel / ${DriveSimulator.GYRO_NOISE} rad/s gyro, seed 42.")
        sb.appendLine("Truth: felt force = -vehicle acceleration. Positive feltForward = pushed forward; positive feltLateral = pushed right.")
        sb.appendLine("Each scenario starts with 30 s stationary warm-up. `exp` = expected peak felt force, `eng` = engine peak in the same window.")
        sb.appendLine()

        // Startup / stationary scenarios
        sb.appendLine("## Startup and stationary behaviour")
        sb.appendLine()
        sb.appendLine("| Mount | max abs felt, 0-10 s | max abs felt, 10-20 s | max abs felt, 20-40 s | max abs felt, 40-60 s | gravity err (m/s^2) at 10/20/40 s |")
        sb.appendLine("|---|---|---|---|---|---|")
        for (m in mounts) {
            val samples = DriveSimulator.run(stationary(), m)
            fun win(a: Double, b: Double) = samples.filter { it.tEvent in a..b }
                .maxOf { max(abs(it.state.feltForward.toDouble()), abs(it.state.feltLateral.toDouble())) }
            // gravity error: re-run engine to read internal gravity estimate
            val g = gravityErrors(m)
            sb.appendLine("| ${m.name} | ${fmt(win(0.0, 10.0))} | ${fmt(win(10.0, 20.0))} | ${fmt(win(20.0, 40.0))} | ${fmt(win(40.0, 60.0))} | ${g} |")
        }
        sb.appendLine()

        sb.appendLine("## Engine vibration (0.15 m/s^2 amplitude, no motion)")
        sb.appendLine()
        sb.appendLine("| Mount | max abs felt after warm-up |")
        sb.appendLine("|---|---|")
        for (m in mounts) {
            val sc = vibration()
            val s = DriveSimulator.run(sc, m).filter { it.tEvent >= 0 }
            sb.appendLine("| ${m.name} | ${fmt(s.maxOf { max(abs(it.state.feltForward.toDouble()), abs(it.state.feltLateral.toDouble())) })} |")
        }
        sb.appendLine()

        // Motion scenarios
        for (sc in motionScenarios) {
            sb.appendLine("## ${sc.name}")
            sb.appendLine()
            sb.appendLine("| Mount | expF | engF | fwd verdict | expL | engL | lat verdict | tail max F/L | warm-up max F/L |")
            sb.appendLine("|---|---|---|---|---|---|---|---|---|")
            for (m in mounts) {
                val s = DriveSimulator.run(sc, m)
                val x = measure(sc, s)
                sb.appendLine("| ${m.name} | ${fmt(x.expF)} | ${fmt(x.engF)} | ${verdict(x.expF, x.engF)} | ${fmt(x.expL)} | ${fmt(x.engL)} | ${verdict(x.expL, x.engL)} | ${fmt(x.tailF)} / ${fmt(x.tailL)} | ${fmt(x.warmupMaxF)} / ${fmt(x.warmupMaxL)} |")
            }
            sb.appendLine()
        }

        // After one calibration turn
        sb.appendLine("# After one calibration turn")
        sb.appendLine()
        sb.appendLine("Same scenarios, but each drive starts with one 6 s left turn so the engine can learn the phone-to-vehicle axes.")
        sb.appendLine()
        for (base in motionScenarios) {
            val sc = afterCalibrationTurn(base)
            sb.appendLine("## ${sc.name}")
            sb.appendLine()
            sb.appendLine("| Mount | expF | engF | fwd verdict | expL | engL | lat verdict | tail max F/L |")
            sb.appendLine("|---|---|---|---|---|---|---|---|")
            for (m in mounts) {
                val s = DriveSimulator.run(sc, m)
                val x = measure(sc, s, calibrationOffset, base.eventSeconds)
                sb.appendLine("| ${m.name} | ${fmt(x.expF)} | ${fmt(x.engF)} | ${verdict(x.expF, x.engF)} | ${fmt(x.expL)} | ${fmt(x.engL)} | ${verdict(x.expL, x.engL)} | ${fmt(x.tailF)} / ${fmt(x.tailL)} |")
            }
            sb.appendLine()
        }

        sb.appendLine("## Phone tilted 0 -> 40 deg over 1.5 s with the car stationary (gyro sign check)")
        sb.appendLine()
        sb.appendLine("| Mount | max abs felt during/after tilt |")
        sb.appendLine("|---|---|")
        for (m in listOf(Mount.FLAT_TOP_FORWARD, Mount.FLAT_TOP_REAR)) {
            val s = DriveSimulator.run(tiltChange(), m).filter { it.tEvent in 0.0..20.0 }
            sb.appendLine("| ${m.name} | ${fmt(s.maxOf { max(abs(it.state.feltForward.toDouble()), abs(it.state.feltLateral.toDouble())) })} |")
        }
        sb.appendLine()

        // Sustained acceleration retention
        sb.appendLine("## Sustained acceleration: does the signal persist? (gentle accel +0.8 m/s^2 for 15 s, flat top toward rear = correct-sign mount)")
        sb.appendLine()
        sb.appendLine("| Seconds into event | expected felt | engine felt | engine forwardAcceleration (m/s^2, positive = forward) |")
        sb.appendLine("|---|---|---|---|")
        run {
            val sc = gentle()
            val s = DriveSimulator.run(sc, Mount.FLAT_TOP_REAR)
            for (sec in listOf(1.0, 3.0, 6.0, 10.0, 14.0)) {
                val x = s.minByOrNull { abs(it.tEvent - sec) }!!
                sb.appendLine("| ${sec} | ${fmt(-x.truth.aForward)} | ${fmt(x.state.feltForward.toDouble())} | ${fmt(x.state.forwardAcceleration.toDouble())} |")
            }
        }
        sb.appendLine()

        // Interleaved delivery (SensorBridge style)
        sb.appendLine("## Delivery style: combined vs interleaved accel/gyro calls (left turn, flat top toward front)")
        sb.appendLine()
        sb.appendLine("| Delivery | expL | engL | max abs felt in stationary lead-in |")
        sb.appendLine("|---|---|---|---|")
        for (inter in listOf(false, true)) {
            val sc = leftTurn()
            val s = DriveSimulator.run(sc, Mount.FLAT_TOP_FORWARD, interleaved = inter)
            val x = measure(sc, s)
            val leadMax = s.filter { it.tEvent in -10.0..0.0 }.maxOf { max(abs(it.state.feltForward.toDouble()), abs(it.state.feltLateral.toDouble())) }
            sb.appendLine("| ${if (inter) "interleaved + ms jitter" else "combined"} | ${fmt(x.expL)} | ${fmt(x.engL)} | ${fmt(leadMax)} |")
        }
        sb.appendLine()

        val out = File(System.getProperty("user.dir"), "build/sim-report.md")
        out.parentFile.mkdirs()
        out.writeText(sb.toString())
        println(sb.toString())
    }

    private fun gravityErrors(m: Mount): String {
        val engine = com.motiondots.app.motion.MotionEngine()
        val a = m.toDevice(doubleArrayOf(0.0, 0.0, G))
        var ts = 1_000_000L
        val res = ArrayList<String>()
        for (i in 0..4000) {
            engine.addSample(a[0].toFloat(), a[1].toFloat(), a[2].toFloat(), 0f, 0f, 0f, ts)
            ts += 10
            if (i == 1000 || i == 2000 || i == 4000) {
                val (gx, gy, gz) = engine.getEstimatedGravity()
                val err = Math.sqrt((gx - a[0]) * (gx - a[0]) + (gy - a[1]) * (gy - a[1]) + (gz - a[2]) * (gz - a[2]))
                res.add(String.format(Locale.US, "%.2f", err))
            }
        }
        return res.joinToString(" / ")
    }

    // ---------------------------------------------------------------- baseline assertions

    @Test
    fun outputs_are_always_finite_and_bounded() {
        for (m in mounts) for (sc in motionScenarios) {
            for (s in DriveSimulator.run(sc, m)) {
                val st = s.state
                assertFalse(st.feltForward.isNaN() || st.feltLateral.isNaN())
                assertTrue(abs(st.feltForward) <= 3.001f && abs(st.feltLateral) <= 3.001f)
                assertTrue(st.handlingConfidence in 0f..1f)
            }
        }
    }

    @Test
    fun lateral_sign_correct_for_top_toward_front_mount_cold_start() {
        val sc = leftTurn()
        val x = measure(sc, DriveSimulator.run(sc, Mount.FLAT_TOP_FORWARD))
        assertTrue("left turn should push right", x.engL > 1.0)
    }

    @Test
    fun forward_sign_correct_for_natural_mount_cold_start() {
        val sc = brake()
        val x = measure(sc, DriveSimulator.run(sc, Mount.FLAT_TOP_FORWARD))
        assertTrue("braking should push forward", x.engF > 1.0)
    }

    @Test
    fun after_one_calibration_turn_all_mounts_have_correct_signs_and_gain() {
        for (m in mounts) {
            val b = afterCalibrationTurn(brake())
            val xb = measure(b, DriveSimulator.run(b, m), calibrationOffset, 3.0)
            assertTrue("${m.name}: braking should push forward (got ${xb.engF})", xb.engF > 1.8)
            assertTrue("${m.name}: braking should not leak sideways (got ${xb.engL})", abs(xb.engL) < 0.5)

            val l = afterCalibrationTurn(launch())
            val xl = measure(l, DriveSimulator.run(l, m), calibrationOffset, 4.0)
            assertTrue("${m.name}: launch should push backward (got ${xl.engF})", xl.engF < -1.3)

            val r = afterCalibrationTurn(rightTurn())
            val xr = measure(r, DriveSimulator.run(r, m), calibrationOffset, 6.0)
            assertTrue("${m.name}: right turn should push left (got ${xr.engL})", xr.engL < -1.8)
            assertTrue("${m.name}: right turn should not leak forward (got ${xr.engF})", abs(xr.engF) < 0.4)
        }
    }

    @Test
    fun engine_reports_axis_calibrated_after_a_turn_but_not_before() {
        val sc = afterCalibrationTurn(launch())
        val s = DriveSimulator.run(sc, Mount.FLAT_TOP_REAR)
        assertTrue(s.filter { it.tEvent < 0 }.none { it.state.axisCalibrated })
        assertTrue(s.filter { it.tEvent > 9.0 }.all { it.state.axisCalibrated })
    }

    @Test
    fun bumps_and_engine_vibration_do_not_trigger_output() {
        for (m in mounts) {
            val b = DriveSimulator.run(bump(), m).filter { it.tEvent >= 0 }
            assertTrue(b.all { abs(it.state.feltForward) < 0.01f && abs(it.state.feltLateral) < 0.01f })
            if (m !== Mount.CRADLE_PITCH_30) {
                val v = DriveSimulator.run(vibration(), m).filter { it.tEvent >= 0 }
                assertTrue(v.all { abs(it.state.feltForward) < 0.01f && abs(it.state.feltLateral) < 0.01f })
            }
        }
    }

    @Test
    fun interleaved_delivery_matches_combined_delivery() {
        val sc = leftTurn()
        val a = measure(sc, DriveSimulator.run(sc, Mount.FLAT_TOP_FORWARD))
        val b = measure(sc, DriveSimulator.run(sc, Mount.FLAT_TOP_FORWARD, interleaved = true))
        assertEquals(a.engL, b.engL, 0.3)
    }

    // ---- Regression tests for the Level 1 findings (all fixed in the engine) ----

    @Test
    fun tilted_phone_is_quiet_from_the_start() { // finding 2
        val s = DriveSimulator.run(stationary(), Mount.CRADLE_PITCH_30)
        assertTrue(s.all { abs(it.state.feltForward) < 0.2f && abs(it.state.feltLateral) < 0.2f })
    }

    @Test
    fun no_rebound_after_sustained_acceleration() { // finding 3
        for (m in mounts) {
            val sc = gentle()
            val x = measure(sc, DriveSimulator.run(sc, m))
            assertTrue("${m.name}: rebound ${x.tailF}", x.tailF < 0.2)
        }
    }

    @Test
    fun sustained_acceleration_keeps_most_of_its_strength() { // finding 3
        val sc = afterCalibrationTurn(gentle())
        val s = DriveSimulator.run(sc, Mount.FLAT_TOP_FORWARD)
        val at10 = s.minByOrNull { abs(it.tEvent - (calibrationOffset + 10.0)) }!!
        // expected felt is -0.8 at 10 s; the old engine had faded to -0.26 (33%)
        assertTrue("felt at 10 s was ${at10.state.feltForward}", at10.state.feltForward < -0.55f)
    }

    @Test
    fun turns_do_not_leak_onto_the_forward_axis() { // finding 4
        for (m in mounts) {
            val sc = afterCalibrationTurn(rightTurn())
            val x = measure(sc, DriveSimulator.run(sc, m), calibrationOffset, 6.0)
            assertTrue("${m.name}: leak ${x.engF}", abs(x.engF) < 0.4)
        }
    }

    @Test
    fun flat_mount_stationary_stays_quiet() {
        val s = DriveSimulator.run(stationary(), Mount.FLAT_TOP_FORWARD)
        for (x in s) {
            assertEquals(0f, x.state.feltForward, 0.001f)
            assertEquals(0f, x.state.feltLateral, 0.001f)
        }
    }
}
