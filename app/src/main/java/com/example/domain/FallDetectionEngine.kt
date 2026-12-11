package com.example.domain

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt

data class AccelerometerSample(
    val ax: Float,
    val ay: Float,
    val az: Float,
    val timestampMs: Long
) {
    val magnitude: Float
        get() = sqrt(ax * ax + ay * ay + az * az)
}

data class GyroscopeSample(
    val wx: Float, // Angular velocity around X axis (pitch, rad/s)
    val wy: Float, // Angular velocity around Y axis (yaw, rad/s)
    val wz: Float, // Angular velocity around Z axis (roll, rad/s)
    val timestampMs: Long
) {
    val angularSpeedRadPerSec: Float
        get() = sqrt(wx * wx + wy * wy + wz * wz)
}

data class GravitySample(
    val gx: Float,
    val gy: Float,
    val gz: Float,
    val timestampMs: Long
) {
    val magnitude: Float
        get() = sqrt(gx * gx + gy * gy + gz * gz)
}

data class LinearAccelerationSample(
    val lx: Float,
    val ly: Float,
    val lz: Float,
    val timestampMs: Long
) {
    val magnitude: Float
        get() = sqrt(lx * lx + ly * ly + lz * lz)
}

data class FallDetectionResult(
    val detected: Boolean,
    val estimatedDirection: FallDirection = FallDirection.UNKNOWN,
    val peakImpactMs2: Float = 0f,
    val peakLinearImpactMs2: Float = 0f,
    val peakAngularSpeedRadPerSec: Float = 0f,
    val tiltChangeDegrees: Float = 0f,
    val reason: String = ""
)

/**
 * Dedicated, UI-independent multi-sensor fusion fall-detection engine combining:
 * - TYPE_ACCELEROMETER (required primary motion sensor)
 * - TYPE_GYROSCOPE (rotational velocity / abnormal tumble & direction fusion)
 * - TYPE_GRAVITY (clean orientation/posture estimation when hardware sensor is available;
 *   automatically falls back to low-pass complementary gravity estimation when unavailable)
 * - TYPE_LINEAR_ACCELERATION (gravity-removed impact energy when available; automatically
 *   falls back to accel minus estimated gravity when unavailable)
 *
 * False-positive reduction filters reject:
 * - Normal walking / running (high post-impact motion ratio)
 * - Sitting down or picking up the phone (minimal orientation/gravity shift)
 * - Gently lying down or placing the phone on a table (gradual tilt with no impact/tumble)
 * - Accidental phone drop immediately picked up (post-bounce handling movement)
 *
 * Fall direction is always an estimate and is never presented as a guaranteed medical assessment.
 */
class FallDetectionEngine(
    private var preset: SensitivityPreset = SensitivityPreset.BALANCED,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS
) {
    private enum class Phase {
        MONITORING,
        FREE_FALL_OR_TUMBLE,
        IMPACT_CONFIRMING
    }

    private var phase: Phase = Phase.MONITORING

    // Low-pass / hardware gravity vector representing device orientation (m/s^2)
    private var baselineGx: Float = 0f
    private var baselineGy: Float = GRAVITY_MS2
    private var baselineGz: Float = 0f
    private var hasBaseline: Boolean = false

    // Latest hardware TYPE_GRAVITY vector if available
    private var hwGravityX: Float = 0f
    private var hwGravityY: Float = GRAVITY_MS2
    private var hwGravityZ: Float = 0f
    private var lastHwGravityTimestampMs: Long = Long.MIN_VALUE / 2

    // Latest hardware TYPE_LINEAR_ACCELERATION peak
    private var lastHwLinearPeakMs2: Float = 0f
    private var lastHwLinearTimestampMs: Long = Long.MIN_VALUE / 2

    // Snapshot captured right before abnormal fall motion starts
    private var preFallGx: Float = 0f
    private var preFallGy: Float = GRAVITY_MS2
    private var preFallGz: Float = 0f

    // Gyroscope abnormal motion tracking
    private var lastGyroPeakSpeed: Float = 0f
    private var lastGyroPeakTimestampMs: Long = Long.MIN_VALUE / 2
    private var latestGyroSpeed: Float = 0f
    private var latestGyroTimestampMs: Long = Long.MIN_VALUE / 2
    private var peakGyroWx: Float = 0f
    private var peakGyroWy: Float = 0f
    private var peakGyroWz: Float = 0f

    // Previous accelerometer magnitude for sudden jerk detection
    private var prevAccelMag: Float = GRAVITY_MS2
    private var prevAccelTimeMs: Long = 0L

    private var anomalyStartTimestampMs: Long = 0L
    private var impactTimestampMs: Long = 0L
    private var peakImpactMagnitude: Float = 0f
    private var peakLinearImpactMagnitude: Float = 0f
    private var peakAx: Float = 0f
    private var peakAy: Float = 0f
    private var peakAz: Float = 0f
    private var incidentPeakGyroSpeed: Float = 0f
    private var triggeredViaGyroFusion: Boolean = false
    private var freeFallMinMagnitude: Float = GRAVITY_MS2

    private var postImpactSampleCount: Int = 0
    private var postImpactSumGx: Float = 0f
    private var postImpactSumGy: Float = 0f
    private var postImpactSumGz: Float = 0f
    private var postImpactHighMotionCount: Int = 0
    private var postImpactGyroActiveCount: Int = 0

    private var lastTriggerTimestampMs: Long = Long.MIN_VALUE / 2
    private var emergencyActiveLock: Boolean = false

    fun updateSensitivity(newPreset: SensitivityPreset) {
        preset = newPreset
    }

    fun setEmergencyActiveLock(active: Boolean) {
        emergencyActiveLock = active
        if (active) {
            resetPendingPhase()
        }
    }

    fun reset() {
        resetPendingPhase()
        hasBaseline = false
        lastHwGravityTimestampMs = Long.MIN_VALUE / 2
        lastHwLinearPeakMs2 = 0f
        lastHwLinearTimestampMs = Long.MIN_VALUE / 2
        lastGyroPeakSpeed = 0f
        lastGyroPeakTimestampMs = Long.MIN_VALUE / 2
        latestGyroSpeed = 0f
        latestGyroTimestampMs = Long.MIN_VALUE / 2
        prevAccelMag = GRAVITY_MS2
        prevAccelTimeMs = 0L
        lastTriggerTimestampMs = Long.MIN_VALUE / 2
        emergencyActiveLock = false
    }

    /**
     * Computes live pitch & roll angles (degrees) from current gravity vector for diagnostics.
     * Upright portrait phone (0, +9.81, 0) -> Pitch ~ +90 deg; flat on table (0, 0, +9.81) -> Pitch ~ 0 deg.
     */
    fun getEstimatedOrientationDegrees(): Pair<Float, Float> {
        val gx = baselineGx
        val gy = baselineGy
        val gz = baselineGz
        val pitch = Math.toDegrees(atan2(gy.toDouble(), sqrt((gx * gx + gz * gz).toDouble()))).toFloat()
        val roll = Math.toDegrees(atan2(gx.toDouble(), gz.toDouble())).toFloat()
        return pitch to roll
    }

    /**
     * Processes real hardware TYPE_GRAVITY samples (m/s^2) for cleaner orientation tracking.
     */
    fun processGravitySample(sample: GravitySample) {
        if (sample.magnitude < 2.0f) return
        hwGravityX = sample.gx
        hwGravityY = sample.gy
        hwGravityZ = sample.gz
        lastHwGravityTimestampMs = sample.timestampMs

        if (phase == Phase.MONITORING) {
            if (!hasBaseline) {
                baselineGx = sample.gx
                baselineGy = sample.gy
                baselineGz = sample.gz
                hasBaseline = true
            } else {
                baselineGx = GRAVITY_SMOOTH_ALPHA * baselineGx + (1f - GRAVITY_SMOOTH_ALPHA) * sample.gx
                baselineGy = GRAVITY_SMOOTH_ALPHA * baselineGy + (1f - GRAVITY_SMOOTH_ALPHA) * sample.gy
                baselineGz = GRAVITY_SMOOTH_ALPHA * baselineGz + (1f - GRAVITY_SMOOTH_ALPHA) * sample.gz
            }
        }
    }

    /**
     * Processes real hardware TYPE_LINEAR_ACCELERATION samples (gravity-free acceleration, m/s^2).
     */
    fun processLinearAccelerationSample(sample: LinearAccelerationSample) {
        if (emergencyActiveLock) return
        val mag = sample.magnitude
        val now = sample.timestampMs
        if (now - lastHwLinearTimestampMs > ABNORMAL_FUSION_WINDOW_MS) {
            lastHwLinearPeakMs2 = 0f
        }
        if (mag >= lastHwLinearPeakMs2) {
            lastHwLinearPeakMs2 = mag
            lastHwLinearTimestampMs = now
        }
        if (phase == Phase.IMPACT_CONFIRMING && mag > peakLinearImpactMagnitude) {
            peakLinearImpactMagnitude = mag
        }
    }

    /**
     * Processes real hardware TYPE_GYROSCOPE angular velocity samples (rad/s).
     */
    fun processGyroscopeSample(sample: GyroscopeSample) {
        if (emergencyActiveLock) return
        val speed = sample.angularSpeedRadPerSec
        val now = sample.timestampMs
        latestGyroSpeed = speed
        latestGyroTimestampMs = now

        if (now - lastTriggerTimestampMs < cooldownMs) return

        // Decay stale peak if outside fusion window
        if (now - lastGyroPeakTimestampMs > ABNORMAL_FUSION_WINDOW_MS) {
            lastGyroPeakSpeed = 0f
        }

        if (speed >= lastGyroPeakSpeed) {
            lastGyroPeakSpeed = speed
            lastGyroPeakTimestampMs = now
            peakGyroWx = sample.wx
            peakGyroWy = sample.wy
            peakGyroWz = sample.wz
        }

        // If gyroscope detects sudden abnormal angular tumble while calm, latch baseline and watch for impact
        if (phase == Phase.MONITORING && speed >= preset.gyroAbnormalRadPerSec) {
            snapshotPreFallBaseline()
            anomalyStartTimestampMs = now
            incidentPeakGyroSpeed = speed
            triggeredViaGyroFusion = true
            phase = Phase.FREE_FALL_OR_TUMBLE
        } else if (phase == Phase.FREE_FALL_OR_TUMBLE && speed > incidentPeakGyroSpeed) {
            incidentPeakGyroSpeed = speed
            peakGyroWx = sample.wx
            peakGyroWy = sample.wy
            peakGyroWz = sample.wz
        } else if (phase == Phase.IMPACT_CONFIRMING) {
            val elapsedSinceImpact = now - impactTimestampMs
            if (elapsedSinceImpact <= IMPACT_REBOUND_MS && speed > incidentPeakGyroSpeed) {
                incidentPeakGyroSpeed = speed
            }
        }
    }

    /**
     * Processes real hardware TYPE_ACCELEROMETER samples (m/s^2).
     */
    fun processSample(sample: AccelerometerSample): FallDetectionResult {
        if (emergencyActiveLock) {
            return FallDetectionResult(detected = false, reason = "Emergency already active")
        }

        val mag = sample.magnitude
        val now = sample.timestampMs
        val deltaMag = abs(mag - prevAccelMag)
        val hasRecentAbnormalGyro = (now - lastGyroPeakTimestampMs) <= ABNORMAL_FUSION_WINDOW_MS &&
            lastGyroPeakSpeed >= preset.gyroAbnormalRadPerSec

        val hasFreshHwGravity = (now - lastHwGravityTimestampMs) <= HW_SENSOR_FRESH_MS
        val hasFreshHwLinear = (now - lastHwLinearTimestampMs) <= HW_SENSOR_FRESH_MS

        // Estimate linear acceleration (either from TYPE_LINEAR_ACCELERATION or gravity subtraction)
        val estimatedLinearMag = if (hasFreshHwLinear) {
            lastHwLinearPeakMs2
        } else {
            val gx = if (hasFreshHwGravity) hwGravityX else baselineGx
            val gy = if (hasFreshHwGravity) hwGravityY else baselineGy
            val gz = if (hasFreshHwGravity) hwGravityZ else baselineGz
            val lx = sample.ax - gx
            val ly = sample.ay - gy
            val lz = sample.az - gz
            sqrt(lx * lx + ly * ly + lz * lz)
        }

        if (!hasBaseline) {
            baselineGx = if (hasFreshHwGravity) hwGravityX else sample.ax
            baselineGy = if (hasFreshHwGravity) hwGravityY else sample.ay
            baselineGz = if (hasFreshHwGravity) hwGravityZ else sample.az
            hasBaseline = true
        }

        prevAccelMag = mag
        prevAccelTimeMs = now

        if (now - lastTriggerTimestampMs < cooldownMs) {
            updateCalmBaseline(sample, mag, hasFreshHwGravity)
            return FallDetectionResult(detected = false, reason = "Cooldown active")
        }

        when (phase) {
            Phase.MONITORING -> {
                if (mag < preset.freeFallThresholdMs2) {
                    // Path 1: Free-fall dip
                    snapshotPreFallBaseline()
                    anomalyStartTimestampMs = now
                    freeFallMinMagnitude = mag
                    incidentPeakGyroSpeed = if (hasRecentAbnormalGyro) lastGyroPeakSpeed else 0f
                    triggeredViaGyroFusion = hasRecentAbnormalGyro
                    phase = Phase.FREE_FALL_OR_TUMBLE
                } else if (
                    hasRecentAbnormalGyro &&
                    (mag >= preset.abnormalJerkImpactMs2 || estimatedLinearMag >= preset.linearImpactThresholdMs2) &&
                    deltaMag >= ABNORMAL_JERK_DELTA_MS2
                ) {
                    // Path 2: Immediate abnormal sudden movement (Gyro tumble + sudden accel/linear impact)
                    snapshotPreFallBaseline()
                    anomalyStartTimestampMs = now
                    incidentPeakGyroSpeed = lastGyroPeakSpeed
                    triggeredViaGyroFusion = true
                    beginImpactConfirmation(sample, mag, estimatedLinearMag, now)
                } else {
                    updateCalmBaseline(sample, mag, hasFreshHwGravity)
                }
            }

            Phase.FREE_FALL_OR_TUMBLE -> {
                if (mag < freeFallMinMagnitude) {
                    freeFallMinMagnitude = mag
                }
                if (now - anomalyStartTimestampMs > IMPACT_WINDOW_MS) {
                    resetPendingPhase()
                    updateCalmBaseline(sample, mag, hasFreshHwGravity)
                } else {
                    val requiredImpact = if (triggeredViaGyroFusion || hasRecentAbnormalGyro) {
                        preset.abnormalJerkImpactMs2
                    } else {
                        preset.impactThresholdMs2
                    }
                    val impactHit = mag >= requiredImpact ||
                        (hasFreshHwLinear && estimatedLinearMag >= preset.linearImpactThresholdMs2 * 1.15f)
                    if (impactHit) {
                        if (hasRecentAbnormalGyro && lastGyroPeakSpeed > incidentPeakGyroSpeed) {
                            incidentPeakGyroSpeed = lastGyroPeakSpeed
                        }
                        beginImpactConfirmation(sample, mag, estimatedLinearMag, now)
                    }
                }
            }

            Phase.IMPACT_CONFIRMING -> {
                val elapsedSinceImpact = now - impactTimestampMs
                if (elapsedSinceImpact <= IMPACT_REBOUND_MS) {
                    if (mag > peakImpactMagnitude) {
                        peakImpactMagnitude = mag
                        peakAx = sample.ax
                        peakAy = sample.ay
                        peakAz = sample.az
                    }
                    if (estimatedLinearMag > peakLinearImpactMagnitude) {
                        peakLinearImpactMagnitude = estimatedLinearMag
                    }
                } else {
                    postImpactSampleCount++
                    // Prefer hardware TYPE_GRAVITY when fresh for cleaner post-fall posture vector
                    postImpactSumGx += if (hasFreshHwGravity) hwGravityX else sample.ax
                    postImpactSumGy += if (hasFreshHwGravity) hwGravityY else sample.ay
                    postImpactSumGz += if (hasFreshHwGravity) hwGravityZ else sample.az

                    if (abs(mag - GRAVITY_MS2) > POST_IMPACT_MOTION_TOLERANCE) {
                        postImpactHighMotionCount++
                    }
                    val hasPostImpactGyroReading =
                        latestGyroTimestampMs > (impactTimestampMs + IMPACT_REBOUND_MS) &&
                            (now - latestGyroTimestampMs) <= HW_SENSOR_FRESH_MS
                    if (hasPostImpactGyroReading && latestGyroSpeed > POST_IMPACT_GYRO_STILLNESS_TOLERANCE) {
                        postImpactGyroActiveCount++
                    }
                }

                if (elapsedSinceImpact >= STILLNESS_WINDOW_MS) {
                    val result = evaluatePostImpactWindow()
                    resetPendingPhase()
                    if (result.detected) {
                        lastTriggerTimestampMs = now
                    }
                    return result
                }
            }
        }

        return FallDetectionResult(detected = false)
    }

    private fun beginImpactConfirmation(
        sample: AccelerometerSample,
        mag: Float,
        linearMag: Float,
        now: Long
    ) {
        impactTimestampMs = now
        peakImpactMagnitude = mag
        peakLinearImpactMagnitude = linearMag
        peakAx = sample.ax
        peakAy = sample.ay
        peakAz = sample.az
        postImpactSampleCount = 0
        postImpactSumGx = 0f
        postImpactSumGy = 0f
        postImpactSumGz = 0f
        postImpactHighMotionCount = 0
        postImpactGyroActiveCount = 0
        phase = Phase.IMPACT_CONFIRMING
    }

    private fun evaluatePostImpactWindow(): FallDetectionResult {
        if (postImpactSampleCount < MIN_POST_IMPACT_SAMPLES) {
            return FallDetectionResult(detected = false, reason = "Insufficient post-impact samples")
        }

        val avgGx = postImpactSumGx / postImpactSampleCount
        val avgGy = postImpactSumGy / postImpactSampleCount
        val avgGz = postImpactSumGz / postImpactSampleCount

        val highMotionRatio = postImpactHighMotionCount.toFloat() / postImpactSampleCount.toFloat()
        val postGyroRatio = postImpactGyroActiveCount.toFloat() / postImpactSampleCount.toFloat()

        // Reject walking, running, or immediately picking up a dropped phone
        if (highMotionRatio > MAX_POST_IMPACT_ACTIVITY_RATIO || postGyroRatio > MAX_POST_IMPACT_GYRO_RATIO) {
            return FallDetectionResult(
                detected = false,
                peakImpactMs2 = peakImpactMagnitude,
                peakLinearImpactMs2 = peakLinearImpactMagnitude,
                peakAngularSpeedRadPerSec = incidentPeakGyroSpeed,
                reason = "Rejected: active movement or phone pickup detected after impact"
            )
        }

        val tiltAngleDeg = angleBetweenDegrees(
            preFallGx, preFallGy, preFallGz,
            avgGx, avgGy, avgGz
        )

        val effectiveTiltMin = if (incidentPeakGyroSpeed >= preset.gyroAbnormalRadPerSec * 1.25f) {
            (preset.tiltThresholdDegrees - 8f).coerceAtLeast(22f)
        } else {
            preset.tiltThresholdDegrees
        }

        // Reject sitting heavily upright, picking up phone upright, or mild bumps
        if (tiltAngleDeg < effectiveTiltMin && peakImpactMagnitude < HARD_FALL_OVERRIDE_MS2) {
            return FallDetectionResult(
                detected = false,
                peakImpactMs2 = peakImpactMagnitude,
                peakLinearImpactMs2 = peakLinearImpactMagnitude,
                peakAngularSpeedRadPerSec = incidentPeakGyroSpeed,
                tiltChangeDegrees = tiltAngleDeg,
                reason = "Rejected: minimal posture change (${"%.0f".format(tiltAngleDeg)} deg)"
            )
        }

        val direction = estimateDirection(
            preGx = preFallGx,
            preGy = preFallGy,
            preGz = preFallGz,
            postGx = avgGx,
            postGy = avgGy,
            postGz = avgGz,
            impactAx = peakAx,
            impactAy = peakAy,
            impactAz = peakAz,
            gyroWx = peakGyroWx,
            gyroWz = peakGyroWz
        )

        val fusionLabel = if (incidentPeakGyroSpeed >= preset.gyroAbnormalRadPerSec) {
            "Multi-sensor Accel+Gyro fusion"
        } else {
            "Accelerometer free-fall + impact"
        }

        return FallDetectionResult(
            detected = true,
            estimatedDirection = direction,
            peakImpactMs2 = peakImpactMagnitude,
            peakLinearImpactMs2 = peakLinearImpactMagnitude,
            peakAngularSpeedRadPerSec = incidentPeakGyroSpeed,
            tiltChangeDegrees = tiltAngleDeg,
            reason = "$fusionLabel (impact ${"%.1f".format(peakImpactMagnitude)} m/s2, linear ${"%.1f".format(peakLinearImpactMagnitude)} m/s2, gyro ${"%.1f".format(incidentPeakGyroSpeed)} rad/s, tilt ${"%.0f".format(tiltAngleDeg)} deg)"
        )
    }

    internal fun estimateDirection(
        preGx: Float,
        preGy: Float,
        preGz: Float,
        postGx: Float,
        postGy: Float,
        postGz: Float,
        impactAx: Float,
        impactAy: Float,
        impactAz: Float,
        gyroWx: Float = 0f,
        gyroWz: Float = 0f
    ): FallDirection {
        val dGx = postGx - preGx
        val dGy = postGy - preGy
        val dGz = postGz - preGz

        val absPreX = abs(preGx)
        val absPreY = abs(preGy)
        val absPreZ = abs(preGz)

        // Upright portrait carry: +X right, -X left, +Z forward, -Z backward
        if (absPreY >= absPreX && absPreY >= absPreZ) {
            val lateralScore = dGx + (impactAx * 0.25f) - (gyroWz * 0.6f)
            val frontBackScore = dGz + (impactAz * 0.25f) - (gyroWx * 0.6f)
            return classifyAxes(lateralScore = lateralScore, frontBackScore = frontBackScore)
        }

        // Landscape pocket / holster carry
        if (absPreX > absPreY && absPreX >= absPreZ) {
            val lateralScore = dGy + (impactAy * 0.25f)
            val frontBackScore = dGz + (impactAz * 0.25f)
            return classifyAxes(lateralScore = lateralScore, frontBackScore = frontBackScore)
        }

        // Flat / chest-mounted carry
        val lateralScore = dGx + (impactAx * 0.25f)
        val frontBackScore = dGy + (impactAy * 0.25f)
        return classifyAxes(lateralScore = lateralScore, frontBackScore = frontBackScore)
    }

    private fun classifyAxes(lateralScore: Float, frontBackScore: Float): FallDirection {
        val absLat = abs(lateralScore)
        val absFb = abs(frontBackScore)
        val maxAxis = maxOf(absLat, absFb)
        val minAxis = minOf(absLat, absFb)

        if (maxAxis < MIN_DIRECTION_CONFIDENCE_SIGNAL) return FallDirection.UNKNOWN
        if (minAxis > 0f && (maxAxis / minAxis) < MIN_AXIS_DOMINANCE_RATIO) return FallDirection.UNKNOWN

        return if (absFb >= absLat) {
            if (frontBackScore > 0f) FallDirection.FORWARD else FallDirection.BACKWARD
        } else {
            if (lateralScore > 0f) FallDirection.RIGHT else FallDirection.LEFT
        }
    }

    private fun snapshotPreFallBaseline() {
        preFallGx = baselineGx
        preFallGy = baselineGy
        preFallGz = baselineGz
    }

    private fun updateCalmBaseline(sample: AccelerometerSample, mag: Float, hasFreshHwGravity: Boolean) {
        if (hasFreshHwGravity) return // Hardware TYPE_GRAVITY already maintains clean baseline
        if (abs(mag - GRAVITY_MS2) <= 2.2f) {
            baselineGx = BASELINE_ALPHA * baselineGx + (1f - BASELINE_ALPHA) * sample.ax
            baselineGy = BASELINE_ALPHA * baselineGy + (1f - BASELINE_ALPHA) * sample.ay
            baselineGz = BASELINE_ALPHA * baselineGz + (1f - BASELINE_ALPHA) * sample.az
        }
    }

    private fun resetPendingPhase() {
        phase = Phase.MONITORING
        anomalyStartTimestampMs = 0L
        impactTimestampMs = 0L
        peakImpactMagnitude = 0f
        peakLinearImpactMagnitude = 0f
        incidentPeakGyroSpeed = 0f
        triggeredViaGyroFusion = false
        freeFallMinMagnitude = GRAVITY_MS2
        postImpactSampleCount = 0
        postImpactHighMotionCount = 0
        postImpactGyroActiveCount = 0
    }

    private fun angleBetweenDegrees(
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float
    ): Float {
        val m1 = sqrt(x1 * x1 + y1 * y1 + z1 * z1)
        val m2 = sqrt(x2 * x2 + y2 * y2 + z2 * z2)
        if (m1 < 0.1f || m2 < 0.1f) return 0f
        val cosTheta = ((x1 * x2 + y1 * y2 + z1 * z2) / (m1 * m2)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cosTheta.toDouble())).toFloat()
    }

    companion object {
        private const val GRAVITY_MS2 = 9.81f
        private const val BASELINE_ALPHA = 0.85f
        private const val GRAVITY_SMOOTH_ALPHA = 0.70f
        private const val HW_SENSOR_FRESH_MS = 600L
        const val ABNORMAL_FUSION_WINDOW_MS = 1_000L
        const val ABNORMAL_JERK_DELTA_MS2 = 8.0f
        const val IMPACT_WINDOW_MS = 1_000L
        const val IMPACT_REBOUND_MS = 220L
        const val STILLNESS_WINDOW_MS = 1_200L
        private const val MIN_POST_IMPACT_SAMPLES = 3
        private const val POST_IMPACT_MOTION_TOLERANCE = 3.6f
        private const val POST_IMPACT_GYRO_STILLNESS_TOLERANCE = 1.6f
        private const val MAX_POST_IMPACT_ACTIVITY_RATIO = 0.45f
        private const val MAX_POST_IMPACT_GYRO_RATIO = 0.45f
        private const val HARD_FALL_OVERRIDE_MS2 = 34.0f
        private const val MIN_DIRECTION_CONFIDENCE_SIGNAL = 4.0f
        private const val MIN_AXIS_DOMINANCE_RATIO = 1.25f
        const val DEFAULT_COOLDOWN_MS = 15_000L
    }
}
