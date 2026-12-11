package com.example

import com.example.domain.AccelerometerSample
import com.example.domain.FallDetectionEngine
import com.example.domain.FallDirection
import com.example.domain.GyroscopeSample
import com.example.domain.SensitivityPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FallDetectionEngineTest {

    private fun feedCalmUprightBaseline(engine: FallDetectionEngine, startMs: Long = 0L) {
        for (i in 0..10) {
            engine.processSample(
                AccelerometerSample(ax = 0f, ay = 9.81f, az = 0f, timestampMs = startMs + i * 50L)
            )
            engine.processGyroscopeSample(
                GyroscopeSample(wx = 0.05f, wy = 0.02f, wz = 0.03f, timestampMs = startMs + i * 50L)
            )
        }
    }

    @Test
    fun `detects real forward fall and estimates FORWARD direction`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED)
        feedCalmUprightBaseline(engine, 0L)

        // Phase 1: Free-fall dip (< 5.4 m/s^2)
        engine.processSample(AccelerometerSample(0.2f, 2.0f, 0.3f, 600L))
        // Phase 2: High-G forward impact (+Z dominant)
        engine.processSample(AccelerometerSample(1.0f, 4.0f, 28.0f, 750L))

        // Phase 3: Post-impact stillness lying face-down/forward (gravity now on +Z axis)
        var detected = false
        var direction = FallDirection.UNKNOWN
        for (i in 1..15) {
            val res = engine.processSample(
                AccelerometerSample(0.2f, 0.5f, 9.8f, 750L + i * 100L)
            )
            if (res.detected) {
                detected = true
                direction = res.estimatedDirection
            }
        }

        assertTrue("Expected forward fall to be detected", detected)
        assertEquals(FallDirection.FORWARD, direction)
    }

    @Test
    fun `detects abnormal slip or tumble via Gyroscope + Accelerometer fusion without classic free-fall`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED)
        feedCalmUprightBaseline(engine, 0L)

        // Rapid abnormal angular tumble on gyroscope (> 4.2 rad/s) — e.g. slipping sideways to the right
        engine.processGyroscopeSample(GyroscopeSample(wx = 0.4f, wy = 0.3f, wz = -5.8f, timestampMs = 620L))
        // Sudden lateral impact / jerk spike without dropping below classic free-fall threshold
        engine.processSample(AccelerometerSample(ax = 19.5f, ay = 6.5f, az = 1.2f, timestampMs = 700L))

        // Post-impact stillness lying on right side (+X gravity)
        var detected = false
        var direction = FallDirection.UNKNOWN
        for (i in 1..15) {
            val res = engine.processSample(
                AccelerometerSample(ax = 9.75f, ay = 0.4f, az = 0.2f, timestampMs = 700L + i * 100L)
            )
            if (res.detected) {
                detected = true
                direction = res.estimatedDirection
            }
        }

        assertTrue("Expected gyro + accel abnormal motion fall to be detected", detected)
        assertEquals(FallDirection.RIGHT, direction)
    }

    @Test
    fun `rejects quick phone twist on gyroscope alone without impact or posture change`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED)
        feedCalmUprightBaseline(engine, 0L)

        // Quick wrist twist (gyro spike) with normal 1g accelerometer and upright posture
        engine.processGyroscopeSample(GyroscopeSample(wx = 5.5f, wy = 1.0f, wz = 0.5f, timestampMs = 600L))
        var anyDetected = false
        for (i in 1..15) {
            val res = engine.processSample(
                AccelerometerSample(ax = 0.2f, ay = 9.8f, az = 0.1f, timestampMs = 600L + i * 100L)
            )
            if (res.detected) anyDetected = true
        }
        assertFalse("Gyroscope rotation without impact/fall must not trigger false alarm", anyDetected)
    }

    @Test
    fun `estimates BACKWARD, LEFT, RIGHT, and UNKNOWN fall directions`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED)

        assertEquals(
            FallDirection.BACKWARD,
            engine.estimateDirection(
                preGx = 0f, preGy = 9.81f, preGz = 0f,
                postGx = 0f, postGy = 0.2f, postGz = -9.8f,
                impactAx = 0f, impactAy = 2f, impactAz = -24f
            )
        )
        assertEquals(
            FallDirection.LEFT,
            engine.estimateDirection(
                preGx = 0f, preGy = 9.81f, preGz = 0f,
                postGx = -9.8f, postGy = 0.2f, postGz = 0f,
                impactAx = -24f, impactAy = 2f, impactAz = 0f
            )
        )
        assertEquals(
            FallDirection.RIGHT,
            engine.estimateDirection(
                preGx = 0f, preGy = 9.81f, preGz = 0f,
                postGx = 9.8f, postGy = 0.2f, postGz = 0f,
                impactAx = 24f, impactAy = 2f, impactAz = 0f
            )
        )
        // Diagonal / ambiguous signal must honestly return UNKNOWN
        assertEquals(
            FallDirection.UNKNOWN,
            engine.estimateDirection(
                preGx = 0f, preGy = 9.81f, preGz = 0f,
                postGx = 6.9f, postGy = 0.2f, postGz = 6.9f,
                impactAx = 15f, impactAy = 2f, impactAz = 15f
            )
        )
    }

    @Test
    fun `rejects false positive from running or continuous motion after impact`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED)
        feedCalmUprightBaseline(engine, 0L)

        // Brief dip + footstep impact spike
        engine.processSample(AccelerometerSample(0.2f, 3.0f, 0.2f, 600L))
        engine.processSample(AccelerometerSample(2.0f, 25.0f, 2.0f, 750L))

        // Continued vigorous running motion after impact -> must NOT trigger fall
        var anyDetected = false
        for (i in 1..20) {
            val accelY = if (i % 2 == 0) 17.5f else 3.5f
            val res = engine.processSample(
                AccelerometerSample(1.5f, accelY, 1.5f, 750L + i * 100L)
            )
            if (res.detected) anyDetected = true
        }
        assertFalse("Continuous running motion should be rejected as false positive", anyDetected)
    }

    @Test
    fun `rejects false positive from sitting heavily upright with minimal tilt`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED)
        feedCalmUprightBaseline(engine, 0L)

        engine.processSample(AccelerometerSample(0f, 4.0f, 0f, 600L))
        engine.processSample(AccelerometerSample(0.5f, 24.0f, 0.5f, 750L))

        // Phone remains upright (~10 degrees tilt) -> must reject
        var anyDetected = false
        for (i in 1..16) {
            val res = engine.processSample(
                AccelerometerSample(0.5f, 9.75f, 0.8f, 750L + i * 100L)
            )
            if (res.detected) anyDetected = true
        }
        assertFalse("Upright sitting bump should not trigger fall alert", anyDetected)
    }

    @Test
    fun `prevents duplicate triggers during cooldown window and emergency lock`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED, cooldownMs = 15_000L)
        feedCalmUprightBaseline(engine, 0L)

        // First fall at t=600..2200
        engine.processSample(AccelerometerSample(0f, 2.0f, 0f, 600L))
        engine.processSample(AccelerometerSample(0f, 3.0f, 28.0f, 750L))
        var triggerCount = 0
        for (i in 1..15) {
            if (engine.processSample(AccelerometerSample(0f, 0.2f, 9.8f, 750L + i * 100L)).detected) {
                triggerCount++
            }
        }
        assertEquals(1, triggerCount)

        // Second fall 3 seconds later inside 15s cooldown -> must NOT fire again
        engine.processSample(AccelerometerSample(0f, 2.0f, 0f, 5_000L))
        engine.processSample(AccelerometerSample(0f, 3.0f, 28.0f, 5_150L))
        for (i in 1..15) {
            if (engine.processSample(AccelerometerSample(0f, 0.2f, 9.8f, 5_150L + i * 100L)).detected) {
                triggerCount++
            }
        }
        assertEquals("Cooldown must block duplicate triggers for same incident", 1, triggerCount)
    }

    @Test
    fun `fuses TYPE_GRAVITY and TYPE_LINEAR_ACCELERATION and computes live pitch and roll`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED)
        for (i in 0..8) {
            val t = i * 50L
            engine.processGravitySample(com.example.domain.GravitySample(0f, 9.81f, 0f, t))
            engine.processLinearAccelerationSample(com.example.domain.LinearAccelerationSample(0.1f, 0.1f, 0.1f, t))
            engine.processSample(AccelerometerSample(0f, 9.81f, 0f, t))
            engine.processGyroscopeSample(GyroscopeSample(0.01f, 0.01f, 0.01f, t))
        }
        val (uprightPitch, _) = engine.getEstimatedOrientationDegrees()
        assertTrue("Upright phone should have high pitch magnitude", kotlin.math.abs(uprightPitch) > 70f)

        // Sudden tumble with hardware linear acceleration impact + gyro spike + gravity shifting to +Z
        engine.processGyroscopeSample(GyroscopeSample(wx = 4.6f, wy = 0.3f, wz = 0.2f, timestampMs = 520L))
        engine.processLinearAccelerationSample(com.example.domain.LinearAccelerationSample(1.0f, 2.0f, 16.5f, 560L))
        engine.processSample(AccelerometerSample(1.0f, 3.0f, 24.5f, 560L))

        var detected = false
        for (i in 1..15) {
            val t = 560L + i * 100L
            engine.processGravitySample(com.example.domain.GravitySample(0.1f, 0.2f, 9.8f, t))
            engine.processLinearAccelerationSample(com.example.domain.LinearAccelerationSample(0.1f, 0.1f, 0.1f, t))
            engine.processGyroscopeSample(GyroscopeSample(0.02f, 0.02f, 0.02f, t))
            val res = engine.processSample(AccelerometerSample(0.1f, 0.2f, 9.8f, t))
            if (res.detected) detected = true
        }
        assertTrue("Expected 4-sensor fused fall to trigger detection", detected)
    }

    @Test
    fun `rejects gently lying down or placing phone on a table without high impact`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED)
        feedCalmUprightBaseline(engine, 0L)

        // Slow, gentle rotation from upright (+Y) to flat (+Z) over 2 seconds — no free-fall or high impact
        var anyDetected = false
        for (i in 1..20) {
            val t = 600L + i * 100L
            val fraction = i / 20f
            val ay = 9.81f * (1f - fraction)
            val az = 9.81f * fraction
            engine.processGyroscopeSample(GyroscopeSample(wx = 0.6f, wy = 0.1f, wz = 0.1f, timestampMs = t))
            val res = engine.processSample(AccelerometerSample(0f, ay, az, t))
            if (res.detected) anyDetected = true
        }
        assertFalse("Gently lying down or placing phone on table must NOT trigger fall alert", anyDetected)
    }

    @Test
    fun `rejects accidental phone drop when user immediately picks phone back up`() {
        val engine = FallDetectionEngine(SensitivityPreset.BALANCED)
        feedCalmUprightBaseline(engine, 0L)

        // Phone slips out of hand: brief free-fall + floor impact
        engine.processSample(AccelerometerSample(0.2f, 1.8f, 0.2f, 600L))
        engine.processSample(AccelerometerSample(1.0f, 3.0f, 26.0f, 750L))

        // Within 400ms, user picks phone back up (active gyro rotation + movement)
        var anyDetected = false
        for (i in 1..15) {
            val t = 750L + i * 100L
            engine.processGyroscopeSample(GyroscopeSample(wx = 2.8f, wy = 1.9f, wz = 1.2f, timestampMs = t))
            val res = engine.processSample(AccelerometerSample(1.5f, 11.8f, 2.5f, t))
            if (res.detected) anyDetected = true
        }
        assertFalse("Accidental phone drop immediately picked up must NOT trigger fall alert", anyDetected)
    }
}

