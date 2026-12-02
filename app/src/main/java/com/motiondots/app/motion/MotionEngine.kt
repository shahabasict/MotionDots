package com.motiondots.app.motion

import kotlin.math.*

/**
 * MotionState represents a compact passenger/screen-relative motion signal snapshot.
 *
 * Conventions: forward positive = vehicle's direction of travel, lateral positive = vehicle's right.
 * Felt force is the NEGATIVE of acceleration (a passenger is pushed back when the car accelerates,
 * pushed to the right in a left turn).
 */
data class MotionState(
    val forwardAcceleration: Float = 0f, // m/s^2 (positive forward)
    val lateralAcceleration: Float = 0f, // m/s^2 (positive right)
    val feltForward: Float = 0f, // felt force (negated accel)
    val feltLateral: Float = 0f,
    val handlingConfidence: Float = 0f, // 0..1 heuristic
    val timestamp: Long = 0L,
    /** True once the phone-to-vehicle axis has been learned from cornering. */
    val axisCalibrated: Boolean = false,
    /** 0..1 confidence in the learned axis (0 while uncalibrated). */
    val axisConfidence: Float = 0f
)

/**
 * MotionEngine - pure Kotlin vehicle-motion signals from accelerometer + gyroscope.
 *
 * Pipeline (all vectors in the device frame):
 *  1. Gravity is initialised from the first accelerometer sample (assumes the phone starts at rest) and then
 *     propagated with the gyroscope. A world-fixed vector seen from a device that rotates by omega rotates by
 *     -omega in device coordinates.
 *  2. The accelerometer corrects gravity only when it looks like a gravity measurement: the correction weight
 *     falls off with the residual |accel - gravity|, so sustained linear acceleration (a long launch) is not
 *     absorbed into the gravity estimate. Fast correction is used for the first 2 s and when the residual stays
 *     large for a long time (recovery from a bad estimate).
 *  3. Linear acceleration = accel - gravity, projected onto the horizontal plane (perpendicular to gravity).
 *  4. The vehicle's right axis is learned from cornering: in a turn the centripetal acceleration points toward
 *     the inside of the turn and its sign is given by the yaw rate about the vertical, so
 *     right ~ -sum(yawRate * horizontalAccel). Forward = up x right. Until enough cornering has been seen,
 *     a default assumes the phone is flat with its top toward the front (or upright facing the occupant).
 *  5. Short low-pass (~100 ms), dead-zone, tanh limiting.
 *
 * Gyroscope bias is estimated online while the phone is still (low rotation rate and the accelerometer agrees
 * with gravity) and subtracted from every gyro reading. A gap longer than 1 s in sensor delivery restarts the
 * gravity estimate (the phone may have been moved while nothing was reported).
 *
 * Known limits: the axis is only learned from cornering, so straight-line-only driving keeps the default axis.
 */
class MotionEngine {
    // gravity estimate in device coordinates (m/s^2), pointing UP like the accelerometer reading at rest
    private var gx = 0.0
    private var gy = 0.0
    private var gz = 9.80665

    // cornering evidence for the vehicle's right axis, device coordinates
    private var ex = 0.0
    private var ey = 0.0
    private var ez = 0.0

    // gyroscope bias estimate, device coordinates (rad/s), and a short-term mean of the raw gyro
    private var bx = 0.0
    private var by = 0.0
    private var bz = 0.0
    private var mx = 0.0
    private var my = 0.0
    private var mz = 0.0
    private var amx = 0.0   // short-term mean of the accelerometer
    private var amy = 0.0
    private var amz = 0.0

    private var filtForward = 0.0
    private var filtLateral = 0.0

    private var lastTs: Long? = null
    private var elapsed = 0.0       // seconds since first sample
    private var highResTime = 0.0   // seconds the accel/gravity residual has been large
    private var warmStart = 0.0     // elapsed time of the last (re)start of the gravity estimate

    // constants
    private val gravityTau = 8.0          // seconds, accelerometer gravity correction when it looks like gravity
    private val warmupSeconds = 2.0       // fast gravity convergence after start
    private val warmupTau = 0.5
    private val gateScale = 0.15          // m/s^2, residual at which the gravity correction weight halves
    private val accelFilterTau = 0.1      // seconds
    private val deadZone = 0.15           // m/s^2
    private val limit = 3.0               // soft limit scale for tanh
    private val axisForgetTau = 900.0     // seconds
    private val axisCalibratedThreshold = 0.25
    private val axisFullConfidence = 1.5
    private val maxGapSeconds = 1.0       // longer silence restarts the gravity estimate
    private val biasTauFast = 1.5         // seconds, bias estimate time constant during the first 10 s
    private val biasTau = 8.0
    private val biasFastSeconds = 10.0
    private val biasMax = 0.05            // rad/s clamp
    private val biasStillSteady = 0.015   // rad/s: gyro must be steady (deviation from its short-term mean)
    private val biasStillAccel = 0.1      // m/s^2: accelerometer must be steady too
    private val biasStillMax = 0.05       // rad/s: and within this of the current bias estimate

    fun reset() {
        gx = 0.0; gy = 0.0; gz = 9.80665
        ex = 0.0; ey = 0.0; ez = 0.0
        bx = 0.0; by = 0.0; bz = 0.0; mx = 0.0; my = 0.0; mz = 0.0; amx = 0.0; amy = 0.0; amz = 0.0
        filtForward = 0.0; filtLateral = 0.0
        lastTs = null; elapsed = 0.0; highResTime = 0.0; warmStart = 0.0
    }

    /** Expose the current gravity estimate for diagnostics/tests (m/s^2) */
    fun getEstimatedGravity(): Triple<Float, Float, Float> = Triple(gx.toFloat(), gy.toFloat(), gz.toFloat())

    /**
     * Add a sample: accelerometer in m/s^2, gyroscope in rad/s, timestamp in milliseconds (monotonic).
     * Returns the new MotionState.
     */
    fun addSample(
        accelX: Float,
        accelY: Float,
        accelZ: Float,
        gyroX: Float,
        gyroY: Float,
        gyroZ: Float,
        timestampMs: Long
    ): MotionState {
        val ax = accelX.toDouble(); val ay = accelY.toDouble(); val az = accelZ.toDouble()
        // bias-corrected angular velocity
        val wx = gyroX - bx; val wy = gyroY - by; val wz = gyroZ - bz

        val last = lastTs
        val first = last == null
        val rawDt = if (first) 0.0 else ((timestampMs - last!!) / 1000.0).coerceAtLeast(0.0)
        val restart = first || rawDt > maxGapSeconds
        val dt = if (restart) 0.0 else rawDt
        lastTs = timestampMs
        elapsed += rawDt

        if (restart) {
            // First sample, or sensors were silent for a while: assume the phone is at rest and the reading IS gravity.
            gx = ax; gy = ay; gz = az
            mx = gyroX.toDouble(); my = gyroY.toDouble(); mz = gyroZ.toDouble()
            amx = ax; amy = ay; amz = az
            warmStart = elapsed
            highResTime = 0.0
        }

        val gyroMag = sqrt(wx * wx + wy * wy + wz * wz)

        // 1) Gyro propagation of gravity. Device rotates by +omega -> world-fixed vector rotates by -omega.
        if (dt > 0.0 && gyroMag > 1e-9) {
            rotateInPlaceGravity(wx / gyroMag, wy / gyroMag, wz / gyroMag, -gyroMag * dt)
        }

        // Current gravity direction (up) in device coordinates
        var gnorm = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(1e-6)

        // Tilt-type rotation of the phone relative to the vehicle also rotates the learned right axis.
        // Rotation about the vertical (vehicle yaw) must not: the axis is fixed to the phone, and so is the vehicle.
        if (dt > 0.0 && gyroMag > 1e-9) {
            val ux = gx / gnorm; val uy = gy / gnorm; val uz = gz / gnorm
            val wUp = wx * ux + wy * uy + wz * uz
            val px = wx - wUp * ux; val py = wy - wUp * uy; val pz = wz - wUp * uz
            val pMag = sqrt(px * px + py * py + pz * pz)
            if (pMag > 1e-9) {
                val r = rotate(ex, ey, ez, px / pMag, py / pMag, pz / pMag, -pMag * dt)
                ex = r[0]; ey = r[1]; ez = r[2]
            }
        }

        // 2) Gated accelerometer correction of gravity
        if (dt > 0.0) {
            val rx = ax - gx; val ry = ay - gy; val rz = az - gz
            val res = sqrt(rx * rx + ry * ry + rz * rz)
            if (res > 0.5) highResTime += dt else highResTime = max(0.0, highResTime - 2 * dt)
            // Gyroscope bias: while the phone is not rotating, whatever the gyro reports is bias. Not rotating is judged
            // from the sensors alone (not from the gravity estimate, which a large bias would corrupt and so deadlock
            // the learning): gyro steady, accelerometer steady (stopped, or cruising/plateau accel with no turn),
            // and a bias-sized reading. Steady slow curves below the limit are absorbed too, but they carry little
            // cornering evidence anyway.
            val gdev = sqrt((gyroX - mx) * (gyroX - mx) + (gyroY - my) * (gyroY - my) + (gyroZ - mz) * (gyroZ - mz))
            val adev = sqrt((ax - amx) * (ax - amx) + (ay - amy) * (ay - amy) + (az - amz) * (az - amz))
            val am = (dt / 0.3).coerceIn(0.0, 1.0)
            mx += (gyroX - mx) * am; my += (gyroY - my) * am; mz += (gyroZ - mz) * am
            amx += (ax - amx) * am; amy += (ay - amy) * am; amz += (az - amz) * am
            if (gdev < biasStillSteady && adev < biasStillAccel && gyroMag < biasStillMax) {
                val ab = (dt / (if (elapsed < biasFastSeconds) biasTauFast else biasTau)).coerceIn(0.0, 1.0)
                bx = (bx + (gyroX - bx) * ab).coerceIn(-biasMax, biasMax)
                by = (by + (gyroY - by) * ab).coerceIn(-biasMax, biasMax)
                bz = (bz + (gyroZ - bz) * ab).coerceIn(-biasMax, biasMax)
            }
            val mod = 1.0 + gyroMag * 5.0
            val alpha: Double
            if (elapsed - warmStart < warmupSeconds) {
                alpha = (dt / (warmupTau * mod)).coerceIn(0.0, 1.0)
            } else {
                val floor = 0.02 + 0.5 * min(1.0, highResTime / 30.0)
                val gate = max(floor, 1.0 / (1.0 + (res / gateScale) * (res / gateScale)))
                alpha = (dt * gate / (gravityTau * mod)).coerceIn(0.0, 1.0)
            }
            gx += rx * alpha; gy += ry * alpha; gz += rz * alpha
        }

        gnorm = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(1e-6)
        val ux = gx / gnorm; val uy = gy / gnorm; val uz = gz / gnorm

        // 3) Linear acceleration and its horizontal part (perpendicular to gravity)
        val linX = ax - gx; val linY = ay - gy; val linZ = az - gz
        val vert = linX * ux + linY * uy + linZ * uz
        val hx = linX - vert * ux; val hy = linY - vert * uy; val hz = linZ - vert * uz
        val hMag = sqrt(hx * hx + hy * hy + hz * hz)

        // 4) Learn the vehicle's right axis from cornering: right ~ -sum(yawRate * h)
        if (dt > 0.0) {
            val decay = exp(-dt / axisForgetTau)
            ex *= decay; ey *= decay; ez *= decay
            val yaw = wx * ux + wy * uy + wz * uz // rotation rate about the vertical, + = turning left
            if (hMag > 0.3 && gyroMag < 0.8) {
                ex += -yaw * hx * dt; ey += -yaw * hy * dt; ez += -yaw * hz * dt
            }
        }
        // horizontal part of the evidence
        val eVert = ex * ux + ey * uy + ez * uz
        val ehx = ex - eVert * ux; val ehy = ey - eVert * uy; val ehz = ez - eVert * uz
        val eMag = sqrt(ehx * ehx + ehy * ehy + ehz * ehz)
        val calibrated = eMag >= axisCalibratedThreshold

        // basis: right r, forward f = up x right
        val rxv: Double; val ryv: Double; val rzv: Double
        if (calibrated) {
            rxv = ehx / eMag; ryv = ehy / eMag; rzv = ehz / eMag
        } else {
            // default: forward = device +Y (top toward the front); if the phone is upright, forward = -Z
            var fx = -uy * ux; var fy = 1.0 - uy * uy; var fz = -uy * uz // y minus its vertical part
            var fn = sqrt(fx * fx + fy * fy + fz * fz)
            if (fn < 0.5) {
                fx = uz * ux; fy = uz * uy; fz = -1.0 + uz * uz // (0,0,-1) minus its vertical part
                fn = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-6)
            }
            fx /= fn; fy /= fn; fz /= fn
            // right = forward x up
            rxv = fy * uz - fz * uy; ryv = fz * ux - fx * uz; rzv = fx * uy - fy * ux
        }
        // forward = up x right
        val fxv = uy * rzv - uz * ryv; val fyv = uz * rxv - ux * rzv; val fzv = ux * ryv - uy * rxv

        val forwardRaw = hx * fxv + hy * fyv + hz * fzv
        val lateralRaw = hx * rxv + hy * ryv + hz * rzv

        // 5) initial low-pass filter (~100ms)
        if (restart) {
            filtForward = forwardRaw
            filtLateral = lateralRaw
        } else if (dt > 0.0) {
            val alphaA = (dt / (accelFilterTau + dt)).coerceIn(0.0, 1.0)
            filtForward += (forwardRaw - filtForward) * alphaA
            filtLateral += (lateralRaw - filtLateral) * alphaA
        }

        // 6) felt force = -filtered acceleration, dead zone, tanh limiting
        var feltF = -filtForward
        var feltL = -filtLateral
        if (abs(feltF) < deadZone) feltF = 0.0
        if (abs(feltL) < deadZone) feltL = 0.0
        val feltFlimited = tanhLimit(feltF, limit)
        val feltLlimited = tanhLimit(feltL, limit)

        val handlingConfidence = tanh(gyroMag * 0.5)

        return MotionState(
            forwardAcceleration = forwardRaw.toFloat(),
            lateralAcceleration = lateralRaw.toFloat(),
            feltForward = feltFlimited.toFloat(),
            feltLateral = feltLlimited.toFloat(),
            handlingConfidence = handlingConfidence.toFloat(),
            timestamp = timestampMs,
            axisCalibrated = calibrated,
            axisConfidence = if (calibrated) min(1.0, eMag / axisFullConfidence).toFloat() else 0f
        )
    }

    private fun rotateInPlaceGravity(kx: Double, ky: Double, kz: Double, angle: Double) {
        val r = rotate(gx, gy, gz, kx, ky, kz, angle)
        gx = r[0]; gy = r[1]; gz = r[2]
    }

    /** Rodrigues rotation of v about unit axis k by angle (radians, right-hand rule). */
    private fun rotate(vx: Double, vy: Double, vz: Double, kx: Double, ky: Double, kz: Double, angle: Double): DoubleArray {
        val c = cos(angle); val s = sin(angle)
        val dot = kx * vx + ky * vy + kz * vz
        return doubleArrayOf(
            vx * c + (ky * vz - kz * vy) * s + kx * dot * (1 - c),
            vy * c + (kz * vx - kx * vz) * s + ky * dot * (1 - c),
            vz * c + (kx * vy - ky * vx) * s + kz * dot * (1 - c)
        )
    }

    private fun tanhLimit(x: Double, limit: Double): Double = tanh(x / limit) * limit
}
