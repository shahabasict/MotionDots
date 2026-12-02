package com.motiondots.app.motion.sim

import com.motiondots.app.motion.MotionEngine
import com.motiondots.app.motion.MotionState
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

const val G = 9.80665

/**
 * Phone mounting: the device axes expressed in vehicle coordinates.
 * Vehicle frame: X = right, Y = forward, Z = up.
 * Each of x/y/z must be a unit vector and (x, y, z) must be right-handed.
 */
data class Mount(val name: String, val x: DoubleArray, val y: DoubleArray, val z: DoubleArray) {
    /** Express a vehicle-frame vector in device coordinates. */
    fun toDevice(v: DoubleArray): DoubleArray = doubleArrayOf(dot(x, v), dot(y, v), dot(z, v))

    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    /** This mount after the phone is additionally pitched by [theta] radians about the vehicle's lateral (X) axis. */
    fun pitched(theta: Double): Mount {
        fun rot(v: DoubleArray) = doubleArrayOf(v[0], v[1] * cos(theta) - v[2] * sin(theta), v[1] * sin(theta) + v[2] * cos(theta))
        return Mount(name, rot(x), rot(y), rot(z))
    }

    companion object {
        /** Face up, top edge toward the front of the car. The most natural flat mount. */
        val FLAT_TOP_FORWARD = Mount("flat, top toward front", d(1, 0, 0), d(0, 1, 0), d(0, 0, 1))

        /** Face up, top edge toward the rear of the car. */
        val FLAT_TOP_REAR = Mount("flat, top toward rear", d(-1, 0, 0), d(0, -1, 0), d(0, 0, 1))

        /** Face up, top edge toward the left door (landscape-style). */
        val FLAT_TOP_LEFT = Mount("flat, top toward left", d(0, 1, 0), d(-1, 0, 0), d(0, 0, 1))

        /** Cradle: top toward the front, pitched up 30 degrees about the lateral axis. */
        val CRADLE_PITCH_30: Mount = run {
            val t = 30.0 * PI / 180.0
            Mount("cradle, pitched 30 deg", d(1, 0, 0), doubleArrayOf(0.0, cos(t), sin(t)), doubleArrayOf(0.0, -sin(t), cos(t)))
        }

        private fun d(a: Int, b: Int, c: Int) = doubleArrayOf(a.toDouble(), b.toDouble(), c.toDouble())
    }
}

/** True vehicle motion at an instant. Accelerations in m/s^2, yaw rate in rad/s (positive = turning left). */
data class VehicleInput(
    val aForward: Double = 0.0,
    val aRight: Double = 0.0,
    val aUp: Double = 0.0,
    val yawRate: Double = 0.0
)

class Scenario(
    val name: String,
    /** Seconds of stationary warm-up before the event (engine is running throughout). */
    val leadSeconds: Double,
    /** Length of the event window in seconds. */
    val eventSeconds: Double,
    /** Seconds simulated after the event to look for rebound/drift. */
    val tailSeconds: Double,
    /** Vehicle motion as a function of time since the START OF THE EVENT (t >= 0 inside the event). */
    val input: (Double) -> VehicleInput,
    /** Per-axis white-ish vibration amplitude (m/s^2) added to the accelerometer for the whole run. */
    val vibrationAmplitude: Double = 0.0,
    /** Optional phone pitch (radians, about the vehicle lateral axis) as a function of time since event start. */
    val tilt: ((Double) -> Double)? = null
)

data class SimSample(
    val tEvent: Double,       // seconds relative to event start (negative = lead-in)
    val state: MotionState,
    val truth: VehicleInput,
    /** Raw sensor values handed to the engine (device frame), and the timestamp used. */
    val accel: FloatArray = FloatArray(3),
    val gyro: FloatArray = FloatArray(3),
    val tsMs: Long = 0L
)

object DriveSimulator {
    const val ACCEL_NOISE = 0.02   // m/s^2 sigma, typical phone MEMS accelerometer
    const val GYRO_NOISE = 0.002   // rad/s sigma

    /**
     * Run a scenario through a fresh MotionEngine and return one sample per period.
     *
     * @param interleaved if true, accelerometer and gyroscope are delivered as separate engine calls
     *   (like SensorBridge does) with 0-3 ms of timestamp jitter between them; otherwise one combined call.
     */
    fun run(
        scenario: Scenario,
        mount: Mount,
        hz: Int = 100,
        interleaved: Boolean = false,
        seed: Long = 42L,
        noise: Boolean = true,
        /** Constant gyroscope bias in the device frame (rad/s), added to every gyro reading. */
        gyroBias: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0),
        /** Pass an existing engine to continue a session; otherwise a fresh one is used. */
        engine: MotionEngine = MotionEngine(),
        /** Timestamp origin (ms); pass the previous run's end to continue a session. */
        baseMs: Long = 1_000_000L
    ): List<SimSample> {
        val rnd = Random(seed)
        val periodMs = 1000 / hz
        val total = scenario.leadSeconds + scenario.eventSeconds + scenario.tailSeconds
        val steps = (total * hz).toInt()
        val out = ArrayList<SimSample>(steps)
        var lastAccel = floatArrayOf(0f, 0f, G.toFloat())
        var lastGyro = floatArrayOf(0f, 0f, 0f)

        for (i in 0 until steps) {
            val t = i * periodMs / 1000.0
            val tEvent = t - scenario.leadSeconds
            val truth = if (tEvent >= 0 && tEvent <= scenario.eventSeconds) scenario.input(tEvent) else VehicleInput()

            // Specific force measured by the accelerometer = vehicle acceleration + 1 g "up" reaction.
            val specific = doubleArrayOf(truth.aRight, truth.aForward, truth.aUp + G)
            val tiltFn = scenario.tilt
            val m = if (tiltFn != null) mount.pitched(tiltFn(tEvent)) else mount
            val thetaDot = if (tiltFn != null) (tiltFn(tEvent + 1e-3) - tiltFn(tEvent - 1e-3)) / 2e-3 else 0.0
            val a = m.toDevice(specific)
            // Angular velocity of the phone relative to the world, expressed in the device frame.
            val w = m.toDevice(doubleArrayOf(thetaDot, 0.0, truth.yawRate))
            val vib = scenario.vibrationAmplitude
            val ax = (a[0] + (if (noise) rnd.nextGaussian() * ACCEL_NOISE else 0.0) + vibration(t, vib, 0.0, rnd)).toFloat()
            val ay = (a[1] + (if (noise) rnd.nextGaussian() * ACCEL_NOISE else 0.0) + vibration(t, vib, 1.3, rnd)).toFloat()
            val az = (a[2] + (if (noise) rnd.nextGaussian() * ACCEL_NOISE else 0.0) + vibration(t, vib, 2.6, rnd)).toFloat()
            val gx = (w[0] + gyroBias[0] + (if (noise) rnd.nextGaussian() * GYRO_NOISE else 0.0)).toFloat()
            val gy = (w[1] + gyroBias[1] + (if (noise) rnd.nextGaussian() * GYRO_NOISE else 0.0)).toFloat()
            val gz = (w[2] + gyroBias[2] + (if (noise) rnd.nextGaussian() * GYRO_NOISE else 0.0)).toFloat()

            val tsMs = baseMs + i * periodMs
            val state: MotionState
            if (!interleaved) {
                state = engine.addSample(ax, ay, az, gx, gy, gz, tsMs)
            } else {
                // Accelerometer event, then gyro event a few ms later (ms-truncated like SensorBridge).
                lastAccel = floatArrayOf(ax, ay, az)
                engine.addSample(lastAccel[0], lastAccel[1], lastAccel[2], lastGyro[0], lastGyro[1], lastGyro[2], tsMs)
                lastGyro = floatArrayOf(gx, gy, gz)
                state = engine.addSample(lastAccel[0], lastAccel[1], lastAccel[2], lastGyro[0], lastGyro[1], lastGyro[2], tsMs + rnd.nextInt(4))
            }
            out.add(SimSample(tEvent, state, truth, floatArrayOf(ax, ay, az), floatArrayOf(gx, gy, gz), tsMs))
        }
        return out
    }

    private fun vibration(t: Double, amp: Double, phase: Double, rnd: Random): Double {
        if (amp <= 0.0) return 0.0
        return amp * (0.6 * sin(2 * PI * 18.0 * t + phase) + 0.4 * rnd.nextGaussian())
    }
}

/** Smooth 0..1 ramp used to build jerk-limited acceleration profiles. */
fun smoothstep(x: Double): Double {
    val c = x.coerceIn(0.0, 1.0)
    return c * c * (3 - 2 * c)
}

/** Trapezoid with smooth ramps: rises over [ramp], holds, falls over [ramp], total duration [dur]. */
fun profile(t: Double, dur: Double, peak: Double, ramp: Double = 0.6): Double {
    if (t < 0 || t > dur) return 0.0
    return peak * smoothstep(t / ramp) * smoothstep((dur - t) / ramp)
}
