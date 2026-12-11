package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.ElderGuardApp
import com.example.MainActivity
import com.example.R
import com.example.data.local.EmergencyIncidentEntity
import com.example.data.local.EmergencyRecipientAckEntity
import com.example.domain.AccelerometerSample
import com.example.domain.CountdownCalculator
import com.example.domain.CountdownState
import com.example.domain.EmergencyMessageBuilder
import com.example.domain.FallDetectionEngine
import com.example.domain.FallDirection
import com.example.domain.GravitySample
import com.example.domain.GyroscopeSample
import com.example.domain.IncidentStatus
import com.example.domain.LinearAccelerationSample
import com.example.domain.LocationSnapshot
import com.example.domain.MonitoringHealthState
import com.example.domain.MonitoringStatusSnapshot
import com.example.domain.SensorDiagnosticsSnapshot
import com.example.domain.SmsAcknowledgementMatcher
import com.example.domain.SmsDeliveryState
import com.example.domain.SmsRecipientResult
import com.example.domain.TriggerSource
import com.example.hardware.LocationFetchResult
import com.example.receiver.CountdownRecoveryReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/**
 * Dedicated Android Foreground Service that owns:
 * - Motion sensor registration and real-time accelerometer processing
 * - Fall detection and estimated direction classification
 * - Emergency incident creation and Room persistence
 * - Persistent 120-second countdown using SystemClock.elapsedRealtime()
 * - Audible alarm tone, Text-to-Speech voice prompt, and vibration
 * - Real GPS + Battery capture and SIM SMS dispatch with duplicate-send lock
 * - Process interruption recovery and Cloud Firestore sync when signed in
 */
class FallMonitoringService : Service(), SensorEventListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var appContainer: ElderGuardApp.AppContainer
    private lateinit var sensorManager: SensorManager

    private val fallEngine = FallDetectionEngine()
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null
    private var gravitySensor: Sensor? = null
    private var linearAccelSensor: Sensor? = null
    private var accelRegistered = false
    private var gyroRegistered = false
    private var gravityRegistered = false
    private var linearAccelRegistered = false

    private var lastAccelMag: Float = 0f
    private var lastGyroSpeed: Float = 0f
    private var lastGravityMag: Float = 0f
    private var lastLinearAccelMag: Float = 0f
    private var lastDiagnosticsEmitMs: Long = 0L

    private var settingsCollectorJob: Job? = null
    private var countdownJob: Job? = null
    private var periodicSyncJob: Job? = null
    private var liveLocationFollowUpJob: Job? = null
    private var recipientReminderJob: Job? = null
    private var lastCareCircleLocationPushMs: Long = 0L

    private var activeIncidentId: String? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val recipientResultsByIncident =
        mutableMapOf<String, MutableMap<String, SmsRecipientResult>>()

    override fun onCreate() {
        super.onCreate()
        appContainer = (application as ElderGuardApp).container
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        appContainer.notificationHelper.ensureChannels()
        startForegroundSafely(fallDetectionEnabled = true)
        observeSettingsUpdates()
        startPeriodicTelemetrySync()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_RECOVER_STATE
        Log.i(TAG, "onStartCommand action=$action")

        serviceScope.launch {
            val settings = appContainer.settingsDataStore.getCurrentSettings()
            fallEngine.updateSensitivity(settings.sensitivityPreset)

            when (action) {
                ACTION_START_MONITORING -> {
                    appContainer.settingsDataStore.setMonitoringEnabled(true)
                    startForegroundSafely(settings.fallDetectionEnabled)
                    ensureSensorState(monitoringEnabled = true, fallDetectionEnabled = settings.fallDetectionEnabled)
                    ensureLiveLocationStream(
                        monitoringEnabled = true,
                        locationSharingEnabled = settings.locationSharingEnabled,
                        highFrequency = false
                    )
                    recoverPendingCountdownIfAny()
                    syncCareCircleStatusNow()
                }

                ACTION_STOP_MONITORING -> {
                    appContainer.settingsDataStore.setMonitoringEnabled(false)
                    liveLocationFollowUpJob?.cancel()
                    recipientReminderJob?.cancel()
                    unregisterSensors()
                    stopLiveLocationStream()
                    stopEmergencyFeedbackAndWakeLock()
                    ServiceStateHolder.updateMonitoringStatus(
                        ServiceStateHolder.monitoringStatus.value.copy(
                            healthState = MonitoringHealthState.DISABLED_BY_USER,
                            serviceRunning = false,
                            sensorActive = false,
                            gyroActive = false,
                            gravityActive = false,
                            linearAccelActive = false,
                            liveLocationStreamActive = false,
                            errorDetail = null,
                            lastUpdatedMs = System.currentTimeMillis()
                        )
                    )
                    emitSensorDiagnosticsNow()
                    syncCareCircleStatusNow(forceMonitoringOff = true)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }

                ACTION_CONFIRM_OK -> {
                    val targetId = intent?.getStringExtra(EXTRA_INCIDENT_ID) ?: activeIncidentId
                    if (targetId != null) {
                        handleConfirmOk(targetId)
                    } else {
                        ServiceStateHolder.updateCountdownState(null)
                        appContainer.notificationHelper.cancelEmergencyNotification()
                        stopEmergencyFeedbackAndWakeLock()
                    }
                }

                ACTION_SEND_SOS_NOW -> {
                    val targetId = intent?.getStringExtra(EXTRA_INCIDENT_ID) ?: activeIncidentId
                    if (targetId != null) {
                        triggerSosDispatchForIncident(targetId)
                    } else {
                        handleManualSosImmediate()
                    }
                }

                ACTION_MANUAL_SOS -> {
                    startForegroundSafely(settings.fallDetectionEnabled)
                    handleManualSosImmediate()
                }

                ACTION_SEND_LIVE_LOCATION_SMS -> {
                    startForegroundSafely(settings.fallDetectionEnabled)
                    handleSendLiveLocationSmsNow()
                }

                ACTION_RETRY_FAILED_SMS -> {
                    val incidentId = intent?.getStringExtra(EXTRA_INCIDENT_ID)
                    if (!incidentId.isNullOrBlank()) {
                        startForegroundSafely(settings.fallDetectionEnabled)
                        handleRetryFailedSms(incidentId)
                    }
                }

                ACTION_SIMULATE_FALL -> {
                    val direction = FallDirection.fromNameSafe(
                        intent?.getStringExtra(EXTRA_FALL_DIRECTION)
                    )
                    val dryRun = intent?.getBooleanExtra(EXTRA_TEST_DRY_RUN, true) ?: true
                    val customDuration = intent?.getIntExtra(
                        EXTRA_COUNTDOWN_SECONDS,
                        settings.countdownDurationSec
                    ) ?: settings.countdownDurationSec
                    startForegroundSafely(settings.fallDetectionEnabled)
                    startEmergencyIncidentCountdown(
                        triggerSource = TriggerSource.TEST_SIMULATION,
                        fallDirection = direction,
                        durationSec = customDuration,
                        isTestDryRun = dryRun
                    )
                }

                ACTION_DISMISS_ALERT_OVERLAY -> {
                    liveLocationFollowUpJob?.cancel()
                    val current = ServiceStateHolder.countdownState.value
                    if (current != null && current.status != IncidentStatus.COUNTDOWN_ACTIVE) {
                        ServiceStateHolder.updateCountdownState(null)
                        appContainer.notificationHelper.cancelEmergencyNotification()
                        if (settings.monitoringEnabled) {
                            ensureLiveLocationStream(
                                monitoringEnabled = true,
                                locationSharingEnabled = settings.locationSharingEnabled,
                                highFrequency = false
                            )
                        } else {
                            stopLiveLocationStream()
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }

                ACTION_SMS_STATUS_UPDATE -> {
                    handleSmsStatusBroadcast(intent)
                }

                ACTION_PROCESS_INCOMING_SMS -> {
                    val sender = intent?.getStringExtra(EXTRA_SMS_SENDER).orEmpty()
                    val body = intent?.getStringExtra(EXTRA_SMS_BODY).orEmpty()
                    handleIncomingSmsAck(sender, body)
                }

                ACTION_MANUAL_ACK_RECIPIENT -> {
                    val incidentId = intent?.getStringExtra(EXTRA_INCIDENT_ID)
                    val contactId = intent?.getStringExtra(EXTRA_CONTACT_ID)
                    if (!incidentId.isNullOrBlank() && !contactId.isNullOrBlank()) {
                        handleManualAckRecipient(incidentId, contactId)
                    }
                }

                ACTION_STOP_EMERGENCY_REMINDERS -> {
                    val incidentId = intent?.getStringExtra(EXTRA_INCIDENT_ID)
                    if (!incidentId.isNullOrBlank()) {
                        handleStopEmergencyReminders(incidentId)
                    }
                }

                ACTION_RECOVER_STATE -> {
                    val hasPending = recoverPendingCountdownIfAny()
                    if (settings.monitoringEnabled) {
                        startForegroundSafely(settings.fallDetectionEnabled)
                        ensureSensorState(monitoringEnabled = true, fallDetectionEnabled = settings.fallDetectionEnabled)
                        ensureLiveLocationStream(
                            monitoringEnabled = true,
                            locationSharingEnabled = settings.locationSharingEnabled,
                            highFrequency = hasPending
                        )
                        syncCareCircleStatusNow()
                    } else if (!hasPending) {
                        stopLiveLocationStream()
                        ServiceStateHolder.updateMonitoringStatus(
                            ServiceStateHolder.monitoringStatus.value.copy(
                                healthState = MonitoringHealthState.DISABLED_BY_USER,
                                serviceRunning = false,
                                sensorActive = false,
                                gyroActive = false,
                                gravityActive = false,
                                linearAccelActive = false,
                                liveLocationStreamActive = false,
                                lastUpdatedMs = System.currentTimeMillis()
                            )
                        )
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // Do NOT stop monitoring when user swipes ElderGuard away from Recent Apps.
        Log.i(TAG, "App task removed from recents; foreground monitoring continues where Android permits.")
    }

    override fun onDestroy() {
        unregisterSensors()
        stopLiveLocationStream()
        countdownJob?.cancel()
        liveLocationFollowUpJob?.cancel()
        recipientReminderJob?.cancel()
        settingsCollectorJob?.cancel()
        periodicSyncJob?.cancel()
        appContainer.alarmController.release()
        releaseWakeLock()
        val current = ServiceStateHolder.monitoringStatus.value
        if (current.serviceRunning) {
            ServiceStateHolder.updateMonitoringStatus(
                current.copy(
                    serviceRunning = false,
                    sensorActive = false,
                    gyroActive = false,
                    gravityActive = false,
                    linearAccelActive = false,
                    liveLocationStreamActive = false,
                    healthState = if (current.healthState == MonitoringHealthState.ACTIVE_MONITORING) {
                        MonitoringHealthState.ERROR_SERVICE_STOPPED
                    } else {
                        current.healthState
                    },
                    lastUpdatedMs = System.currentTimeMillis()
                )
            )
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    // --- SensorEventListener ---

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        val elapsedMs = SystemClock.elapsedRealtime()
        when (event.sensor.type) {
            Sensor.TYPE_GRAVITY -> {
                val sample = GravitySample(
                    gx = event.values[0],
                    gy = event.values[1],
                    gz = event.values[2],
                    timestampMs = elapsedMs
                )
                lastGravityMag = sample.magnitude
                fallEngine.processGravitySample(sample)
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                val sample = LinearAccelerationSample(
                    lx = event.values[0],
                    ly = event.values[1],
                    lz = event.values[2],
                    timestampMs = elapsedMs
                )
                lastLinearAccelMag = sample.magnitude
                fallEngine.processLinearAccelerationSample(sample)
            }

            Sensor.TYPE_GYROSCOPE -> {
                val sample = GyroscopeSample(
                    wx = event.values[0],
                    wy = event.values[1],
                    wz = event.values[2],
                    timestampMs = elapsedMs
                )
                lastGyroSpeed = sample.angularSpeedRadPerSec
                fallEngine.processGyroscopeSample(sample)
            }

            Sensor.TYPE_ACCELEROMETER -> {
                val sample = AccelerometerSample(
                    ax = event.values[0],
                    ay = event.values[1],
                    az = event.values[2],
                    timestampMs = elapsedMs
                )
                lastAccelMag = sample.magnitude
                val result = fallEngine.processSample(sample)
                if (result.detected) {
                    Log.w(TAG, "Possible fall detected! dir=${result.estimatedDirection} reason=${result.reason}")
                    fallEngine.setEmergencyActiveLock(true)
                    serviceScope.launch {
                        val settings = appContainer.settingsDataStore.getCurrentSettings()
                        if (settings.monitoringEnabled && settings.fallDetectionEnabled) {
                            startEmergencyIncidentCountdown(
                                triggerSource = TriggerSource.AUTO_FALL,
                                fallDirection = result.estimatedDirection,
                                durationSec = settings.countdownDurationSec,
                                isTestDryRun = false
                            )
                        } else {
                            fallEngine.setEmergencyActiveLock(false)
                        }
                    }
                }
            }
        }

        // Throttled live sensor diagnostics update (~4 Hz) for Settings diagnostics panel
        if (elapsedMs - lastDiagnosticsEmitMs >= 250L) {
            lastDiagnosticsEmitMs = elapsedMs
            emitSensorDiagnosticsNow()
        }
    }

    private fun emitSensorDiagnosticsNow() {
        val (pitch, roll) = fallEngine.getEstimatedOrientationDegrees()
        ServiceStateHolder.updateSensorDiagnostics(
            SensorDiagnosticsSnapshot(
                accelerometerAvailable = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null,
                accelerometerActive = accelRegistered,
                accelerometerName = accelerometer?.name ?: "Unavailable",
                accelMagnitudeMs2 = lastAccelMag,
                gyroscopeAvailable = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null,
                gyroscopeActive = gyroRegistered,
                gyroscopeName = gyroscope?.name ?: "Unavailable",
                gyroSpeedRadPerSec = lastGyroSpeed,
                gravityAvailable = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) != null,
                gravityActive = gravityRegistered,
                gravityName = if (gravityRegistered) "Hardware Gravity" else "Software fallback",
                linearAccelAvailable = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null,
                linearAccelActive = linearAccelRegistered,
                linearAccelName = if (linearAccelRegistered) "Hardware Linear Accel" else "Software fallback",
                linearAccelMagnitudeMs2 = lastLinearAccelMag,
                estimatedPitchDeg = pitch,
                estimatedRollDeg = roll,
                lastReadingMs = System.currentTimeMillis()
            )
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }

    // --- Core Service Workflows ---

    private fun observeSettingsUpdates() {
        settingsCollectorJob?.cancel()
        settingsCollectorJob = serviceScope.launch {
            appContainer.settingsDataStore.settingsFlow.collect { settings ->
                fallEngine.updateSensitivity(settings.sensitivityPreset)
                if (settings.monitoringEnabled) {
                    ensureSensorState(
                        monitoringEnabled = true,
                        fallDetectionEnabled = settings.fallDetectionEnabled
                    )
                    val isEmergency = activeIncidentId != null || liveLocationFollowUpJob?.isActive == true
                    ensureLiveLocationStream(
                        monitoringEnabled = true,
                        locationSharingEnabled = settings.locationSharingEnabled,
                        highFrequency = isEmergency
                    )
                    updateMonitoringNotification(
                        fallDetectionEnabled = settings.fallDetectionEnabled,
                        gyroActive = gyroRegistered
                    )
                }
            }
        }
    }

    private fun startPeriodicTelemetrySync() {
        periodicSyncJob?.cancel()
        periodicSyncJob = serviceScope.launch {
            while (isActive) {
                delay(120_000L) // Refresh GPS cache & Care Circle heartbeat every 2 minutes while monitoring
                val settings = appContainer.settingsDataStore.getCurrentSettings()
                if (settings.monitoringEnabled) {
                    ensureLiveLocationStream(
                        monitoringEnabled = true,
                        locationSharingEnabled = settings.locationSharingEnabled,
                        highFrequency = activeIncidentId != null || liveLocationFollowUpJob?.isActive == true
                    )
                    refreshLocationCacheIfEnabled(settings.locationSharingEnabled)
                    syncCareCircleStatusNow()
                }
            }
        }
    }

    private fun ensureLiveLocationStream(
        monitoringEnabled: Boolean,
        locationSharingEnabled: Boolean,
        highFrequency: Boolean
    ) {
        if (!locationSharingEnabled || (!monitoringEnabled && !highFrequency)) {
            stopLiveLocationStream()
            return
        }
        val intervalMs = if (highFrequency) 5_000L else 15_000L
        val started = appContainer.locationTracker.startLiveLocationUpdates(
            intervalMs = intervalMs,
            onLocation = { snapshot ->
                ServiceStateHolder.updateMonitoringStatus(
                    ServiceStateHolder.monitoringStatus.value.copy(
                        lastLocation = snapshot,
                        locationError = null,
                        liveLocationStreamActive = true,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
                serviceScope.launch {
                    appContainer.settingsDataStore.saveLastLocation(snapshot)
                    val now = System.currentTimeMillis()
                    val pushGapMs = if (highFrequency) 15_000L else 60_000L
                    if (now - lastCareCircleLocationPushMs >= pushGapMs) {
                        lastCareCircleLocationPushMs = now
                        syncCareCircleStatusNow(overrideLocation = snapshot)
                    }
                }
            },
            onError = { reason ->
                ServiceStateHolder.updateMonitoringStatus(
                    ServiceStateHolder.monitoringStatus.value.copy(
                        liveLocationStreamActive = false,
                        locationError = reason,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
            }
        )
        ServiceStateHolder.updateMonitoringStatus(
            ServiceStateHolder.monitoringStatus.value.copy(
                liveLocationStreamActive = started,
                lastUpdatedMs = System.currentTimeMillis()
            )
        )
    }

    private fun stopLiveLocationStream() {
        appContainer.locationTracker.stopLiveLocationUpdates()
        val current = ServiceStateHolder.monitoringStatus.value
        if (current.liveLocationStreamActive) {
            ServiceStateHolder.updateMonitoringStatus(
                current.copy(
                    liveLocationStreamActive = false,
                    lastUpdatedMs = System.currentTimeMillis()
                )
            )
        }
    }

    private fun ensureSensorState(monitoringEnabled: Boolean, fallDetectionEnabled: Boolean) {
        if (!monitoringEnabled) {
            unregisterSensors()
            ServiceStateHolder.updateMonitoringStatus(
                ServiceStateHolder.monitoringStatus.value.copy(
                    healthState = MonitoringHealthState.DISABLED_BY_USER,
                    serviceRunning = false,
                    sensorActive = false,
                    gyroActive = false,
                    gravityActive = false,
                    linearAccelActive = false,
                    errorDetail = null,
                    lastUpdatedMs = System.currentTimeMillis()
                )
            )
            emitSensorDiagnosticsNow()
            return
        }

        if (!fallDetectionEnabled) {
            unregisterSensors()
            ServiceStateHolder.updateMonitoringStatus(
                ServiceStateHolder.monitoringStatus.value.copy(
                    healthState = MonitoringHealthState.DISABLED_BY_USER,
                    serviceRunning = true,
                    sensorActive = false,
                    gyroActive = false,
                    gravityActive = false,
                    linearAccelActive = false,
                    errorDetail = "Automatic fall detection switch is turned OFF.",
                    lastUpdatedMs = System.currentTimeMillis()
                )
            )
            emitSensorDiagnosticsNow()
            return
        }

        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel == null) {
            unregisterSensors()
            ServiceStateHolder.updateMonitoringStatus(
                ServiceStateHolder.monitoringStatus.value.copy(
                    healthState = MonitoringHealthState.ERROR_NO_SENSOR,
                    serviceRunning = true,
                    sensorActive = false,
                    gyroActive = false,
                    gravityActive = false,
                    linearAccelActive = false,
                    errorDetail = "No accelerometer hardware found on this device.",
                    lastUpdatedMs = System.currentTimeMillis()
                )
            )
            updateMonitoringNotification(
                fallDetectionEnabled = false,
                gyroActive = false,
                sensorError = "Accelerometer unavailable — automatic fall detection cannot run."
            )
            emitSensorDiagnosticsNow()
            return
        }

        if (!accelRegistered) {
            val registered = sensorManager.registerListener(
                this,
                accel,
                SensorManager.SENSOR_DELAY_GAME
            )
            accelRegistered = registered
            accelerometer = accel
            if (!registered) {
                ServiceStateHolder.updateMonitoringStatus(
                    ServiceStateHolder.monitoringStatus.value.copy(
                        healthState = MonitoringHealthState.ERROR_NO_SENSOR,
                        serviceRunning = true,
                        sensorActive = false,
                        gyroActive = false,
                        gravityActive = false,
                        linearAccelActive = false,
                        errorDetail = "Android denied or failed to register motion sensor listener.",
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
                emitSensorDiagnosticsNow()
                return
            }
        }

        val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (gyro != null && !gyroRegistered) {
            gyroRegistered = sensorManager.registerListener(
                this,
                gyro,
                SensorManager.SENSOR_DELAY_GAME
            )
            gyroscope = gyro
        }

        val grav = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        if (grav != null && !gravityRegistered) {
            gravityRegistered = sensorManager.registerListener(
                this,
                grav,
                SensorManager.SENSOR_DELAY_GAME
            )
            gravitySensor = grav
        }

        val linAccel = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if (linAccel != null && !linearAccelRegistered) {
            linearAccelRegistered = sensorManager.registerListener(
                this,
                linAccel,
                SensorManager.SENSOR_DELAY_GAME
            )
            linearAccelSensor = linAccel
        }

        val activeList = buildList {
            add("Accel")
            if (gyroRegistered) add("Gyro")
            if (gravityRegistered) add("Gravity")
            if (linearAccelRegistered) add("LinearAccel")
        }.joinToString(" + ")

        ServiceStateHolder.updateMonitoringStatus(
            ServiceStateHolder.monitoringStatus.value.copy(
                healthState = MonitoringHealthState.ACTIVE_MONITORING,
                serviceRunning = true,
                sensorActive = true,
                gyroActive = gyroRegistered,
                gravityActive = gravityRegistered,
                linearAccelActive = linearAccelRegistered,
                sensorName = "$activeList (${accel.name})",
                errorDetail = null,
                lastUpdatedMs = System.currentTimeMillis()
            )
        )
        emitSensorDiagnosticsNow()
    }

    private fun unregisterSensors() {
        if (accelRegistered || gyroRegistered || gravityRegistered || linearAccelRegistered) {
            try {
                sensorManager.unregisterListener(this)
            } catch (_: Exception) {
            }
            accelRegistered = false
            gyroRegistered = false
            gravityRegistered = false
            linearAccelRegistered = false
        }
    }

    private suspend fun startEmergencyIncidentCountdown(
        triggerSource: TriggerSource,
        fallDirection: FallDirection,
        durationSec: Int,
        isTestDryRun: Boolean
    ) {
        // Prevent duplicate concurrent emergency incidents
        val existingActive = appContainer.dao.getActiveCountdownIncident()
        if (existingActive != null) {
            Log.i(TAG, "Ignoring duplicate fall trigger while incident ${existingActive.id} is active")
            resumeCountdownLoop(existingActive)
            return
        }

        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val battery = appContainer.batteryMonitor.getCurrentBattery()
        val selectedContacts = appContainer.dao.getSelectedAlertContacts()
        val recipientSummary = if (selectedContacts.isEmpty()) {
            "No emergency contacts selected"
        } else {
            selectedContacts.joinToString(", ") { "${it.name} (${it.phoneNumber})" }.take(300)
        }

        val incidentId = "inc_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val entity = EmergencyIncidentEntity(
            id = incidentId,
            triggerSource = triggerSource.name,
            fallDirection = fallDirection.name,
            status = IncidentStatus.COUNTDOWN_ACTIVE.name,
            countdownDurationSec = durationSec.coerceIn(5, 600),
            countdownStartEpochMs = nowWall,
            countdownStartElapsedMs = nowElapsed,
            userResponded = false,
            sosActivated = false,
            smsDispatched = false,
            isTestDryRun = isTestDryRun,
            recipientSummary = recipientSummary,
            smsStatusSummary = "Countdown active (${durationSec}s)",
            batteryPercent = battery.percent,
            charging = battery.isCharging,
            createdAtMs = nowWall,
            updatedAtMs = nowWall
        )

        appContainer.dao.upsertIncident(entity)
        runCatching { appContainer.cloudSyncRepository.syncIncident(entity) }
        scheduleRecoveryWatchdog(incidentId, nowWall + (entity.countdownDurationSec * 1000L))
        resumeCountdownLoop(entity)
        syncCareCircleStatusNow(
            overrideAlertStatus = IncidentStatus.COUNTDOWN_ACTIVE.name,
            overrideDirection = fallDirection,
            overrideSummary = "Possible fall detected (${fallDirection.displayLabel}) — countdown running",
            overrideIncidentEpochMs = nowWall
        )
    }

    private suspend fun recoverPendingCountdownIfAny(): Boolean {
        val pending = appContainer.dao.getActiveCountdownIncident() ?: return false
        val remaining = CountdownCalculator.computeRemainingSeconds(
            startElapsedMs = pending.countdownStartElapsedMs,
            startWallMs = pending.countdownStartEpochMs,
            durationSec = pending.countdownDurationSec,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            nowWallMs = System.currentTimeMillis()
        )
        Log.i(TAG, "Recovered pending incident ${pending.id}, remaining=${remaining}s")
        if (remaining <= 0) {
            triggerSosDispatchForIncident(pending.id)
        } else {
            resumeCountdownLoop(pending)
        }
        return true
    }

    private suspend fun resumeCountdownLoop(incident: EmergencyIncidentEntity) {
        activeIncidentId = incident.id
        fallEngine.setEmergencyActiveLock(true)
        acquireEmergencyWakeLock((incident.countdownDurationSec + 30) * 1000L)

        val settings = appContainer.settingsDataStore.getCurrentSettings()
        val direction = FallDirection.fromNameSafe(incident.fallDirection)
        val trigger = TriggerSource.fromNameSafe(incident.triggerSource)

        appContainer.alarmController.startEmergencyFeedback(
            alarmSoundEnabled = settings.alarmSoundEnabled,
            voicePromptEnabled = settings.voicePromptEnabled,
            vibrationEnabled = settings.vibrationEnabled,
            voiceMessage = getString(R.string.emergency_prompt_message)
        )

        // Attempt to bring full-screen alert UI forward where Android permits,
        // and ALWAYS post the high-priority full-screen emergency notification
        val initialRemaining = CountdownCalculator.computeRemainingSeconds(
            startElapsedMs = incident.countdownStartElapsedMs,
            startWallMs = incident.countdownStartEpochMs,
            durationSec = incident.countdownDurationSec,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            nowWallMs = System.currentTimeMillis()
        )
        val initialState = CountdownState(
            incidentId = incident.id,
            triggerSource = trigger,
            fallDirection = direction,
            totalDurationSec = incident.countdownDurationSec,
            remainingSeconds = initialRemaining,
            status = IncidentStatus.COUNTDOWN_ACTIVE,
            isTestDryRun = incident.isTestDryRun,
            statusMessage = getString(R.string.emergency_prompt_message)
        )
        ServiceStateHolder.updateCountdownState(initialState)
        appContainer.notificationHelper.showEmergencyNotification(initialState)
        runCatching {
            val openEmergencyIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(MainActivity.EXTRA_OPEN_EMERGENCY, true)
            }
            startActivity(openEmergencyIntent)
        }

        countdownJob?.cancel()
        countdownJob = serviceScope.launch {
            var lastSpoken = -1
            while (isActive) {
                val remaining = CountdownCalculator.computeRemainingSeconds(
                    startElapsedMs = incident.countdownStartElapsedMs,
                    startWallMs = incident.countdownStartEpochMs,
                    durationSec = incident.countdownDurationSec,
                    nowElapsedMs = SystemClock.elapsedRealtime(),
                    nowWallMs = System.currentTimeMillis()
                )

                val tickState = CountdownState(
                    incidentId = incident.id,
                    triggerSource = trigger,
                    fallDirection = direction,
                    totalDurationSec = incident.countdownDurationSec,
                    remainingSeconds = remaining,
                    status = IncidentStatus.COUNTDOWN_ACTIVE,
                    isTestDryRun = incident.isTestDryRun,
                    statusMessage = getString(R.string.emergency_prompt_message)
                )
                ServiceStateHolder.updateCountdownState(tickState)
                appContainer.notificationHelper.showEmergencyNotification(tickState)

                if (settings.voicePromptEnabled && remaining != lastSpoken) {
                    lastSpoken = remaining
                    appContainer.alarmController.speakCountdownReminder(remaining)
                }

                if (remaining <= 0) {
                    // Launch dispatch in a separate coroutine so it can NEVER be cancelled
                    // when countdownJob finishes or is cleared.
                    val expiredIncidentId = incident.id
                    countdownJob = null
                    serviceScope.launch {
                        triggerSosDispatchForIncident(expiredIncidentId)
                    }
                    break
                }
                delay(500L)
            }
        }
    }

    private suspend fun handleConfirmOk(incidentId: String) {
        countdownJob?.cancel()
        liveLocationFollowUpJob?.cancel()
        cancelRecoveryWatchdog(incidentId)
        stopEmergencyFeedbackAndWakeLock()
        appContainer.notificationHelper.cancelEmergencyNotification()

        val now = System.currentTimeMillis()
        appContainer.dao.cancelCountdownIncident(incidentId, now)
        val updated = appContainer.dao.getIncidentById(incidentId)
        if (updated != null) {
            runCatching { appContainer.cloudSyncRepository.syncIncident(updated) }
        }

        activeIncidentId = null
        fallEngine.setEmergencyActiveLock(false)
        ServiceStateHolder.updateCountdownState(null)

        syncCareCircleStatusNow(
            overrideAlertStatus = IncidentStatus.CANCELLED_BY_USER.name,
            overrideSummary = "User confirmed I AM OK",
            overrideIncidentEpochMs = now
        )

        val settings = appContainer.settingsDataStore.getCurrentSettings()
        if (settings.monitoringEnabled) {
            ensureLiveLocationStream(
                monitoringEnabled = true,
                locationSharingEnabled = settings.locationSharingEnabled,
                highFrequency = false
            )
        } else {
            stopLiveLocationStream()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun handleManualSosImmediate() {
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val battery = appContainer.batteryMonitor.getCurrentBattery()
        val incidentId = "sos_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        val entity = EmergencyIncidentEntity(
            id = incidentId,
            triggerSource = TriggerSource.MANUAL_SOS.name,
            fallDirection = FallDirection.UNKNOWN.name,
            status = IncidentStatus.COUNTDOWN_ACTIVE.name,
            countdownDurationSec = 120,
            countdownStartEpochMs = nowWall,
            countdownStartElapsedMs = nowElapsed,
            userResponded = false,
            sosActivated = true,
            smsDispatched = false,
            isTestDryRun = false,
            recipientSummary = "",
            smsStatusSummary = "Initiating Manual SOS...",
            batteryPercent = battery.percent,
            charging = battery.isCharging,
            createdAtMs = nowWall,
            updatedAtMs = nowWall
        )
        appContainer.dao.upsertIncident(entity)
        triggerSosDispatchForIncident(incidentId)
    }

    private suspend fun handleSendLiveLocationSmsNow() {
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val battery = appContainer.batteryMonitor.getCurrentBattery()
        val incidentId = "loc_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        val entity = EmergencyIncidentEntity(
            id = incidentId,
            triggerSource = TriggerSource.LIVE_LOCATION_SHARE.name,
            fallDirection = FallDirection.UNKNOWN.name,
            status = IncidentStatus.COUNTDOWN_ACTIVE.name,
            countdownDurationSec = 120,
            countdownStartEpochMs = nowWall,
            countdownStartElapsedMs = nowElapsed,
            userResponded = false,
            sosActivated = true,
            smsDispatched = false,
            isTestDryRun = false,
            recipientSummary = "",
            smsStatusSummary = "Acquiring live GPS fix to send SMS...",
            batteryPercent = battery.percent,
            charging = battery.isCharging,
            createdAtMs = nowWall,
            updatedAtMs = nowWall
        )
        appContainer.dao.upsertIncident(entity)
        triggerSosDispatchForIncident(incidentId)
    }

    /**
     * Atomically claims the duplicate-prevention lock for [incidentId], fetches real GPS + battery,
     * and dispatches SIM SMS to all selected emergency contacts.
     */
    private suspend fun triggerSosDispatchForIncident(incidentId: String) {
        val currentJob = coroutineContext[Job]
        if (countdownJob !== currentJob) {
            countdownJob?.cancel()
        }
        countdownJob = null
        cancelRecoveryWatchdog(incidentId)
        stopEmergencyFeedbackAndWakeLock()

        val now = System.currentTimeMillis()
        val claimedRows = appContainer.dao.tryClaimSmsDispatchLock(incidentId, now)
        if (claimedRows == 0) {
            // Duplicate prevention: this incident was already dispatched or cancelled!
            Log.i(TAG, "Duplicate SMS prevented for incident $incidentId")
            return
        }

        val incident = appContainer.dao.getIncidentById(incidentId) ?: return
        val settings = appContainer.settingsDataStore.getCurrentSettings()
        val direction = FallDirection.fromNameSafe(incident.fallDirection)
        val trigger = TriggerSource.fromNameSafe(incident.triggerSource)

        ServiceStateHolder.updateCountdownState(
            CountdownState(
                incidentId = incidentId,
                triggerSource = trigger,
                fallDirection = direction,
                totalDurationSec = incident.countdownDurationSec,
                remainingSeconds = 0,
                status = IncidentStatus.SOS_DISPATCHING,
                isTestDryRun = incident.isTestDryRun,
                statusMessage = "Capturing GPS location & battery, then sending emergency SMS..."
            )
        )

        val battery = appContainer.batteryMonitor.getCurrentBattery()
        val shouldCaptureLocation = settings.locationSharingEnabled ||
            trigger == TriggerSource.LIVE_LOCATION_SHARE
        val bestCachedLocation = ServiceStateHolder.monitoringStatus.value.lastLocation
            ?: settings.lastKnownLocation
        val location = captureBestLocationForAlert(shouldCaptureLocation, bestCachedLocation)
        val selectedContacts = appContainer.dao.getSelectedAlertContacts()

        val messageBody = EmergencyMessageBuilder.buildAlertSms(
            userName = settings.userName,
            triggerSource = trigger,
            fallDirection = direction,
            countdownDurationSec = incident.countdownDurationSec,
            location = location,
            battery = battery,
            nowMs = System.currentTimeMillis()
        )

        val dispatchReport = appContainer.smsAlertDispatcher.dispatchAlerts(
            incidentId = incidentId,
            recipients = selectedContacts,
            messageBody = messageBody,
            dryRunTest = incident.isTestDryRun
        )

        val resultMap = mutableMapOf<String, SmsRecipientResult>()
        val isRealEmergency = !incident.isTestDryRun &&
            (trigger == TriggerSource.AUTO_FALL || trigger == TriggerSource.MANUAL_SOS)
        val maxReminders = settings.smsMaxRemindersPerRecipient

        val enrichedResults = dispatchReport.results.map { res ->
            res.copy(maxReminders = maxReminders)
        }
        enrichedResults.forEach { resultMap[it.contactId] = it }
        recipientResultsByIncident[incidentId] = resultMap

        // Persist independent per-recipient acknowledgement rows for real emergencies
        if (isRealEmergency && enrichedResults.isNotEmpty()) {
            val nowAckMs = System.currentTimeMillis()
            val ackEntities = enrichedResults.map { res ->
                EmergencyRecipientAckEntity(
                    incidentId = incidentId,
                    contactId = res.contactId,
                    contactName = res.contactName,
                    phoneNumber = res.phoneNumber,
                    smsDeliveryState = res.state.name,
                    deliveryDetail = res.detail,
                    acknowledged = false,
                    acknowledgedAtMs = null,
                    acknowledgedVia = "",
                    reminderCountSent = 0,
                    maxReminders = maxReminders,
                    lastReminderAtMs = null,
                    remindersStopped = res.state != SmsDeliveryState.QUEUED,
                    updatedAtMs = nowAckMs
                )
            }
            appContainer.dao.upsertRecipientAcks(ackEntities)
        }

        val resolvedStatus = when {
            incident.isTestDryRun -> IncidentStatus.CANCELLED_BY_USER
            selectedContacts.isEmpty() -> IncidentStatus.FAILED
            dispatchReport.fallbackRequired &&
                dispatchReport.results.none { it.state == SmsDeliveryState.QUEUED } ->
                IncidentStatus.FALLBACK_REQUIRED
            dispatchReport.results.any { it.state == SmsDeliveryState.QUEUED } ->
                IncidentStatus.SOS_DISPATCHING
            else -> IncidentStatus.FAILED
        }

        val recipientSummary = if (selectedContacts.isEmpty()) {
            "No contacts selected"
        } else {
            selectedContacts.joinToString(", ") { "${it.name} (${it.phoneNumber})" }.take(300)
        }

        appContainer.dao.updateIncidentOutcome(
            incidentId = incidentId,
            status = resolvedStatus.name,
            smsStatusSummary = dispatchReport.summaryText.take(500),
            recipientSummary = recipientSummary,
            latitude = location?.latitude,
            longitude = location?.longitude,
            accuracy = location?.accuracyMeters,
            locationTimeMs = location?.timestampMs,
            mapsUrl = location?.mapsUrl,
            batteryPercent = battery.percent,
            charging = battery.isCharging,
            nowMs = System.currentTimeMillis()
        )

        val updatedIncident = appContainer.dao.getIncidentById(incidentId)
        if (updatedIncident != null) {
            runCatching { appContainer.cloudSyncRepository.syncIncident(updatedIncident) }
        }

        val shouldRunAckReminders = isRealEmergency &&
            enrichedResults.any { it.state == SmsDeliveryState.QUEUED }

        val finalOverlayState = CountdownState(
            incidentId = incidentId,
            triggerSource = trigger,
            fallDirection = direction,
            totalDurationSec = incident.countdownDurationSec,
            remainingSeconds = 0,
            status = resolvedStatus,
            isTestDryRun = incident.isTestDryRun,
            smsResults = enrichedResults,
            remindersRunning = shouldRunAckReminders,
            fallbackPhoneNumbers = dispatchReport.fallbackPhones,
            fallbackMessageBody = if (dispatchReport.fallbackRequired) dispatchReport.messageBody else null,
            statusMessage = dispatchReport.summaryText
        )
        ServiceStateHolder.updateCountdownState(finalOverlayState)
        appContainer.notificationHelper.cancelEmergencyNotification()
        appContainer.notificationHelper.showSystemNotice(
            title = if (incident.isTestDryRun) "ElderGuard Safe Test Completed" else "ElderGuard SOS Status",
            body = dispatchReport.summaryText,
            notificationId = NotificationHelper.NOTIFICATION_ID_EMERGENCY
        )

        activeIncidentId = null
        fallEngine.setEmergencyActiveLock(false)

        syncCareCircleStatusNow(
            overrideAlertStatus = resolvedStatus.name,
            overrideDirection = direction,
            overrideSummary = dispatchReport.summaryText.take(300),
            overrideIncidentEpochMs = now,
            overrideLocation = location
        )

        // Start independent per-recipient "OK" acknowledgement reminder loop (keeps GPS fresh too)
        if (shouldRunAckReminders) {
            startPerRecipientAckReminderLoop(
                incidentId = incidentId,
                userName = settings.userName,
                fallDirection = direction
            )
        }
    }

    /**
     * Retries sending SMS ONLY to emergency contacts whose previous attempt failed (or all selected
     * contacts if the initial attempt had no contacts configured). Already queued/sent/delivered
     * contacts are strictly skipped to prevent duplicate emergency SMS.
     */
    private suspend fun handleRetryFailedSms(incidentId: String) {
        val incident = appContainer.dao.getIncidentById(incidentId) ?: return
        if (incident.isTestDryRun) return

        val settings = appContainer.settingsDataStore.getCurrentSettings()
        val direction = FallDirection.fromNameSafe(incident.fallDirection)
        val trigger = TriggerSource.fromNameSafe(incident.triggerSource)
        val selectedContacts = appContainer.dao.getSelectedAlertContacts()

        val existingMap = recipientResultsByIncident.getOrPut(incidentId) {
            appContainer.dao.getRecipientAcksForIncident(incidentId)
                .associate { it.contactId to it.toUiResult() }
                .toMutableMap()
        }

        if (selectedContacts.isEmpty()) {
            val currentUi = ServiceStateHolder.countdownState.value
            if (currentUi != null && currentUi.incidentId == incidentId) {
                ServiceStateHolder.updateCountdownState(
                    currentUi.copy(
                        status = IncidentStatus.FAILED,
                        statusMessage = "No emergency contacts selected. Add at least one Indian (+91) contact in Emergency Contacts, then retry."
                    )
                )
            }
            return
        }

        val alreadySucceededStates = setOf(
            SmsDeliveryState.QUEUED,
            SmsDeliveryState.SENT_ACCEPTED,
            SmsDeliveryState.DELIVERED_CONFIRMED,
            SmsDeliveryState.DRY_RUN_TEST
        )
        val contactsToRetry = selectedContacts.filter { contact ->
            val prev = existingMap[contact.id]
            prev == null || prev.state !in alreadySucceededStates
        }

        if (contactsToRetry.isEmpty()) {
            return
        }

        val currentUiBefore = ServiceStateHolder.countdownState.value
        ServiceStateHolder.updateCountdownState(
            (currentUiBefore ?: CountdownState(
                incidentId = incidentId,
                triggerSource = trigger,
                fallDirection = direction,
                totalDurationSec = incident.countdownDurationSec,
                remainingSeconds = 0,
                status = IncidentStatus.SOS_DISPATCHING,
                isTestDryRun = false
            )).copy(
                status = IncidentStatus.SOS_DISPATCHING,
                statusMessage = "Retrying SMS to ${contactsToRetry.size} failed contact(s) with latest GPS location..."
            )
        )

        val battery = appContainer.batteryMonitor.getCurrentBattery()
        val shouldCaptureLocation = settings.locationSharingEnabled ||
            trigger == TriggerSource.LIVE_LOCATION_SHARE
        val bestCachedLocation = ServiceStateHolder.monitoringStatus.value.lastLocation
            ?: settings.lastKnownLocation
        val location = captureBestLocationForAlert(shouldCaptureLocation, bestCachedLocation)

        val messageBody = EmergencyMessageBuilder.buildAlertSms(
            userName = settings.userName,
            triggerSource = trigger,
            fallDirection = direction,
            countdownDurationSec = incident.countdownDurationSec,
            location = location,
            battery = battery,
            nowMs = System.currentTimeMillis()
        )

        val retryReport = appContainer.smsAlertDispatcher.dispatchAlerts(
            incidentId = incidentId,
            recipients = contactsToRetry,
            messageBody = messageBody,
            dryRunTest = false
        )

        val maxReminders = settings.smsMaxRemindersPerRecipient
        val isRealEmergency = trigger == TriggerSource.AUTO_FALL || trigger == TriggerSource.MANUAL_SOS
        val nowMs = System.currentTimeMillis()

        val retriedEnriched = retryReport.results.map { it.copy(maxReminders = maxReminders) }
        retriedEnriched.forEach { existingMap[it.contactId] = it }

        if (isRealEmergency && retriedEnriched.isNotEmpty()) {
            val ackEntities = retriedEnriched.map { res ->
                EmergencyRecipientAckEntity(
                    incidentId = incidentId,
                    contactId = res.contactId,
                    contactName = res.contactName,
                    phoneNumber = res.phoneNumber,
                    smsDeliveryState = res.state.name,
                    deliveryDetail = res.detail,
                    acknowledged = false,
                    acknowledgedAtMs = null,
                    acknowledgedVia = "",
                    reminderCountSent = 0,
                    maxReminders = maxReminders,
                    lastReminderAtMs = null,
                    remindersStopped = res.state != SmsDeliveryState.QUEUED,
                    updatedAtMs = nowMs
                )
            }
            appContainer.dao.upsertRecipientAcks(ackEntities)
        }

        val combinedResults = existingMap.values.toList()
        val failedPhones = combinedResults
            .filter {
                it.state == SmsDeliveryState.FAILED_GENERIC ||
                    it.state == SmsDeliveryState.NO_SIM_OR_SERVICE ||
                    it.state == SmsDeliveryState.PERMISSION_DENIED
            }
            .map { it.phoneNumber }

        val resolvedStatus = when {
            combinedResults.all { it.state == SmsDeliveryState.DELIVERED_CONFIRMED } ->
                IncidentStatus.ALERT_DELIVERED
            combinedResults.any {
                it.state == SmsDeliveryState.DELIVERED_CONFIRMED ||
                    it.state == SmsDeliveryState.SENT_ACCEPTED
            } -> IncidentStatus.ALERT_SENT_TO_CARRIER
            combinedResults.any { it.state == SmsDeliveryState.QUEUED } ->
                IncidentStatus.SOS_DISPATCHING
            failedPhones.isNotEmpty() -> IncidentStatus.FALLBACK_REQUIRED
            else -> IncidentStatus.FAILED
        }

        val summary = combinedResults.joinToString("; ") { "${it.contactName}: ${it.detail}" }
        val recipientSummary = selectedContacts.joinToString(", ") { "${it.name} (${it.phoneNumber})" }.take(300)

        appContainer.dao.updateIncidentOutcome(
            incidentId = incidentId,
            status = resolvedStatus.name,
            smsStatusSummary = summary.take(500),
            recipientSummary = recipientSummary,
            latitude = location?.latitude,
            longitude = location?.longitude,
            accuracy = location?.accuracyMeters,
            locationTimeMs = location?.timestampMs,
            mapsUrl = location?.mapsUrl,
            batteryPercent = battery.percent,
            charging = battery.isCharging,
            nowMs = nowMs
        )
        appContainer.dao.getIncidentById(incidentId)?.let {
            runCatching { appContainer.cloudSyncRepository.syncIncident(it) }
        }

        val shouldRunAckReminders = isRealEmergency &&
            combinedResults.any { !it.acknowledged && it.state in alreadySucceededStates }

        ServiceStateHolder.updateCountdownState(
            CountdownState(
                incidentId = incidentId,
                triggerSource = trigger,
                fallDirection = direction,
                totalDurationSec = incident.countdownDurationSec,
                remainingSeconds = 0,
                status = resolvedStatus,
                isTestDryRun = false,
                smsResults = combinedResults,
                remindersRunning = shouldRunAckReminders,
                fallbackPhoneNumbers = failedPhones,
                fallbackMessageBody = if (failedPhones.isNotEmpty()) messageBody else null,
                statusMessage = summary
            )
        )

        if (shouldRunAckReminders) {
            startPerRecipientAckReminderLoop(
                incidentId = incidentId,
                userName = settings.userName,
                fallDirection = direction
            )
        }
    }

    /**
     * Sends repeated follow-up SMS reminders ONLY to emergency contacts who have NOT yet
     * replied "OK" (and have not been manually acknowledged or stopped), up to each contact's
     * configured [EmergencyRecipientAckEntity.maxReminders] limit.
     *
     * When Contact 1 replies "OK", Contact 1's reminders stop immediately while Contacts 2 & 3
     * continue receiving reminders independently.
     */
    private fun startPerRecipientAckReminderLoop(
        incidentId: String,
        userName: String,
        fallDirection: FallDirection
    ) {
        recipientReminderJob?.cancel()
        liveLocationFollowUpJob?.cancel()
        ensureLiveLocationStream(
            monitoringEnabled = true,
            locationSharingEnabled = true,
            highFrequency = true
        )
        recipientReminderJob = serviceScope.launch {
            while (isActive) {
                val settings = appContainer.settingsDataStore.getCurrentSettings()
                val intervalMs = settings.smsReminderIntervalMin.coerceIn(1, 15) * 60_000L
                delay(intervalMs)

                val currentAcks = appContainer.dao.getRecipientAcksForIncident(incidentId)
                val pendingAcks = currentAcks.filter {
                    !it.acknowledged && !it.remindersStopped && it.reminderCountSent < it.maxReminders
                }

                if (pendingAcks.isEmpty()) {
                    // All recipients acknowledged, reached max reminders, or manually stopped
                    refreshCountdownOverlayFromAcks(incidentId, remindersRunning = false)
                    break
                }

                val freshLocation = captureBestLocationForAlert(
                    locationSharingEnabled = settings.locationSharingEnabled,
                    cachedLocation = settings.lastKnownLocation
                )
                val battery = appContainer.batteryMonitor.getCurrentBattery()
                val allContactsById = appContainer.dao.getAllContacts().associateBy { it.id }

                for (ack in pendingAcks) {
                    val nextNum = ack.reminderCountSent + 1
                    val contactEntity = allContactsById[ack.contactId]
                        ?: com.example.data.local.EmergencyContactEntity(
                            id = ack.contactId,
                            name = ack.contactName,
                            phoneNumber = ack.phoneNumber,
                            relationship = "",
                            primaryContact = false,
                            selectedForAlerts = true
                        )
                    val reminderBody = EmergencyMessageBuilder.buildUnacknowledgedReminderSms(
                        userName = userName,
                        reminderNumber = nextNum,
                        maxReminders = ack.maxReminders,
                        location = freshLocation,
                        battery = battery,
                        nowMs = System.currentTimeMillis()
                    )
                    appContainer.smsAlertDispatcher.dispatchAlerts(
                        incidentId = "${incidentId}_rem${nextNum}_${ack.contactId}",
                        recipients = listOf(contactEntity),
                        messageBody = reminderBody,
                        dryRunTest = false
                    )
                    appContainer.dao.incrementRecipientReminderCount(
                        incidentId = incidentId,
                        contactId = ack.contactId,
                        nowMs = System.currentTimeMillis()
                    )
                    Log.i(TAG, "Sent reminder #$nextNum/${ack.maxReminders} to unacknowledged contact ${ack.contactName}")
                }

                val afterAcks = appContainer.dao.getRecipientAcksForIncident(incidentId)
                val anyStillPending = afterAcks.any {
                    !it.acknowledged && !it.remindersStopped && it.reminderCountSent < it.maxReminders
                }
                refreshCountdownOverlayFromAcks(incidentId, remindersRunning = anyStillPending)
                syncCareCircleStatusNow(
                    overrideAlertStatus = IncidentStatus.ALERT_SENT_TO_CARRIER.name,
                    overrideSummary = buildAckStatusSummary(afterAcks),
                    overrideLocation = freshLocation
                )
                if (!anyStillPending) {
                    break
                }
            }

            // Return GPS stream to normal cadence once reminders finish
            val latestSettings = appContainer.settingsDataStore.getCurrentSettings()
            ensureLiveLocationStream(
                monitoringEnabled = latestSettings.monitoringEnabled,
                locationSharingEnabled = latestSettings.locationSharingEnabled,
                highFrequency = false
            )
        }
    }

    private suspend fun handleIncomingSmsAck(senderPhone: String, messageBody: String) {
        if (!SmsAcknowledgementMatcher.isExactAckKeyword(messageBody)) return

        val unacked = appContainer.dao.getUnacknowledgedActiveRecipients()
        if (unacked.isEmpty()) return

        val nowMs = System.currentTimeMillis()
        val matchedIncidents = mutableSetOf<String>()

        for (recipient in unacked) {
            if (SmsAcknowledgementMatcher.matchesRecipientAck(
                    incomingSender = senderPhone,
                    incomingBody = messageBody,
                    expectedRecipientPhone = recipient.phoneNumber
                )
            ) {
                val updatedRows = appContainer.dao.markRecipientAcknowledged(
                    incidentId = recipient.incidentId,
                    contactId = recipient.contactId,
                    ackTimeMs = nowMs,
                    via = "SMS_OK"
                )
                if (updatedRows > 0) {
                    matchedIncidents.add(recipient.incidentId)
                    Log.i(
                        TAG,
                        "Contact ${recipient.contactName} (${recipient.phoneNumber}) acknowledged via SMS OK for ${recipient.incidentId}"
                    )
                    appContainer.notificationHelper.showSystemNotice(
                        title = "Emergency Alert Acknowledged",
                        body = "${recipient.contactName} replied OK. Reminders to ${recipient.contactName} have stopped.",
                        notificationId = NotificationHelper.NOTIFICATION_ID_REBOOT
                    )
                }
            }
        }

        for (incId in matchedIncidents) {
            val acks = appContainer.dao.getRecipientAcksForIncident(incId)
            val stillRunning = acks.any { !it.acknowledged && !it.remindersStopped && it.reminderCountSent < it.maxReminders }
            if (!stillRunning) {
                recipientReminderJob?.cancel()
            }
            refreshCountdownOverlayFromAcks(incId, remindersRunning = stillRunning)
            val summary = buildAckStatusSummary(acks)
            val inc = appContainer.dao.getIncidentById(incId)
            if (inc != null) {
                appContainer.dao.updateIncidentSmsStatus(
                    incidentId = incId,
                    status = inc.status,
                    smsStatusSummary = summary.take(500),
                    nowMs = nowMs
                )
                appContainer.dao.getIncidentById(incId)?.let {
                    runCatching { appContainer.cloudSyncRepository.syncIncident(it) }
                }
            }
        }
    }

    private suspend fun handleManualAckRecipient(incidentId: String, contactId: String) {
        val nowMs = System.currentTimeMillis()
        val updatedRows = appContainer.dao.markRecipientAcknowledged(
            incidentId = incidentId,
            contactId = contactId,
            ackTimeMs = nowMs,
            via = "MANUAL"
        )
        if (updatedRows > 0) {
            val acks = appContainer.dao.getRecipientAcksForIncident(incidentId)
            val stillRunning = acks.any { !it.acknowledged && !it.remindersStopped && it.reminderCountSent < it.maxReminders }
            if (!stillRunning) {
                recipientReminderJob?.cancel()
            }
            refreshCountdownOverlayFromAcks(incidentId, remindersRunning = stillRunning)
            val summary = buildAckStatusSummary(acks)
            val inc = appContainer.dao.getIncidentById(incidentId)
            if (inc != null) {
                appContainer.dao.updateIncidentSmsStatus(
                    incidentId = incidentId,
                    status = inc.status,
                    smsStatusSummary = summary.take(500),
                    nowMs = nowMs
                )
            }
        }
    }

    private suspend fun handleStopEmergencyReminders(incidentId: String) {
        val nowMs = System.currentTimeMillis()
        recipientReminderJob?.cancel()
        appContainer.dao.stopAllRemindersForIncident(incidentId, nowMs)
        refreshCountdownOverlayFromAcks(incidentId, remindersRunning = false)
        val acks = appContainer.dao.getRecipientAcksForIncident(incidentId)
        val inc = appContainer.dao.getIncidentById(incidentId)
        if (inc != null && acks.isNotEmpty()) {
            appContainer.dao.updateIncidentSmsStatus(
                incidentId = incidentId,
                status = inc.status,
                smsStatusSummary = (buildAckStatusSummary(acks) + " (Reminders stopped)").take(500),
                nowMs = nowMs
            )
        }
    }

    private suspend fun refreshCountdownOverlayFromAcks(incidentId: String, remindersRunning: Boolean) {
        val acks = appContainer.dao.getRecipientAcksForIncident(incidentId)
        if (acks.isEmpty()) return
        val uiResults = acks.map { it.toUiResult() }
        val map = recipientResultsByIncident.getOrPut(incidentId) { mutableMapOf() }
        uiResults.forEach { map[it.contactId] = it }

        val currentUi = ServiceStateHolder.countdownState.value
        if (currentUi != null && currentUi.incidentId == incidentId) {
            ServiceStateHolder.updateCountdownState(
                currentUi.copy(
                    smsResults = uiResults,
                    remindersRunning = remindersRunning,
                    statusMessage = buildAckStatusSummary(acks)
                )
            )
        }
    }

    private fun buildAckStatusSummary(acks: List<EmergencyRecipientAckEntity>): String {
        return acks.joinToString("; ") { ack ->
            val ackLabel = when {
                ack.acknowledged && ack.acknowledgedVia == "SMS_OK" -> "Acknowledged (OK)"
                ack.acknowledged -> "Acknowledged (Manual)"
                ack.remindersStopped -> "Waiting (Reminders stopped)"
                ack.reminderCountSent > 0 -> "Waiting (Reminder ${ack.reminderCountSent}/${ack.maxReminders})"
                else -> "Waiting for OK"
            }
            "${ack.contactName}: $ackLabel"
        }
    }

    private fun startEmergencyLiveLocationFollowUps(
        incidentId: String,
        userName: String,
        recipients: List<com.example.data.local.EmergencyContactEntity>
    ) {
        liveLocationFollowUpJob?.cancel()
        ensureLiveLocationStream(
            monitoringEnabled = true,
            locationSharingEnabled = true,
            highFrequency = true
        )
        liveLocationFollowUpJob = serviceScope.launch {
            for (updateNumber in 1..2) {
                delay(120_000L)
                val settings = appContainer.settingsDataStore.getCurrentSettings()
                if (!settings.locationSharingEnabled) break
                val freshLocation = captureBestLocationForAlert(
                    locationSharingEnabled = true,
                    cachedLocation = settings.lastKnownLocation
                )
                val battery = appContainer.batteryMonitor.getCurrentBattery()
                val followUpBody = EmergencyMessageBuilder.buildLiveLocationFollowUpSms(
                    userName = userName,
                    updateNumber = updateNumber,
                    location = freshLocation,
                    battery = battery,
                    nowMs = System.currentTimeMillis()
                )
                val followUpId = "${incidentId}_loc$updateNumber"
                val report = appContainer.smsAlertDispatcher.dispatchAlerts(
                    incidentId = followUpId,
                    recipients = recipients,
                    messageBody = followUpBody,
                    dryRunTest = false
                )
                Log.i(TAG, "Live location follow-up #$updateNumber dispatched: ${report.summaryText}")
                syncCareCircleStatusNow(
                    overrideAlertStatus = IncidentStatus.ALERT_SENT_TO_CARRIER.name,
                    overrideSummary = "Live location follow-up #$updateNumber sent",
                    overrideLocation = freshLocation
                )
            }
            // Return GPS stream to normal cadence after bounded follow-ups complete
            val latestSettings = appContainer.settingsDataStore.getCurrentSettings()
            ensureLiveLocationStream(
                monitoringEnabled = latestSettings.monitoringEnabled,
                locationSharingEnabled = latestSettings.locationSharingEnabled,
                highFrequency = false
            )
        }
    }

    private suspend fun handleSmsStatusBroadcast(intent: Intent?) {
        if (intent == null) return
        val incidentId = intent.getStringExtra(EXTRA_INCIDENT_ID) ?: return
        val contactId = intent.getStringExtra(EXTRA_CONTACT_ID) ?: return
        val contactName = intent.getStringExtra(EXTRA_CONTACT_NAME) ?: "Contact"
        val phone = intent.getStringExtra(EXTRA_PHONE) ?: ""
        val deliveryState = SmsDeliveryState.fromNameSafe(intent.getStringExtra(EXTRA_SMS_STATE))
        val detail = intent.getStringExtra(EXTRA_SMS_DETAIL) ?: deliveryState.displayLabel

        val map = recipientResultsByIncident.getOrPut(incidentId) { mutableMapOf() }
        val existing = map[contactId]
        // Never downgrade DELIVERED_CONFIRMED back to SENT_ACCEPTED
        val effectiveState = if (
            existing?.state == SmsDeliveryState.DELIVERED_CONFIRMED &&
            deliveryState == SmsDeliveryState.SENT_ACCEPTED
        ) {
            SmsDeliveryState.DELIVERED_CONFIRMED
        } else {
            deliveryState
        }

        map[contactId] = (existing ?: SmsRecipientResult(
            contactId = contactId,
            contactName = contactName,
            phoneNumber = phone,
            state = effectiveState,
            detail = detail
        )).copy(
            contactName = contactName,
            phoneNumber = phone,
            state = effectiveState,
            detail = detail
        )
        appContainer.dao.updateRecipientDeliveryState(
            incidentId = incidentId,
            contactId = contactId,
            state = effectiveState.name,
            detail = detail,
            nowMs = System.currentTimeMillis()
        )

        val allResults = map.values.toList()
        val newIncidentStatus = when {
            allResults.isNotEmpty() && allResults.all { it.state == SmsDeliveryState.DELIVERED_CONFIRMED } ->
                IncidentStatus.ALERT_DELIVERED
            allResults.any {
                it.state == SmsDeliveryState.DELIVERED_CONFIRMED ||
                    it.state == SmsDeliveryState.SENT_ACCEPTED
            } -> IncidentStatus.ALERT_SENT_TO_CARRIER
            allResults.any {
                it.state == SmsDeliveryState.NO_SIM_OR_SERVICE ||
                    it.state == SmsDeliveryState.PERMISSION_DENIED ||
                    it.state == SmsDeliveryState.FAILED_GENERIC
            } -> IncidentStatus.FALLBACK_REQUIRED
            else -> IncidentStatus.SOS_DISPATCHING
        }

        val summary = allResults.joinToString("; ") { "${it.contactName}: ${it.state.displayLabel}" }
        appContainer.dao.updateIncidentSmsStatus(
            incidentId = incidentId,
            status = newIncidentStatus.name,
            smsStatusSummary = summary.take(500),
            nowMs = System.currentTimeMillis()
        )
        val updated = appContainer.dao.getIncidentById(incidentId)
        if (updated != null) {
            runCatching { appContainer.cloudSyncRepository.syncIncident(updated) }
        }

        val currentUi = ServiceStateHolder.countdownState.value
        if (currentUi != null && currentUi.incidentId == incidentId) {
            val failedPhones = allResults
                .filter {
                    it.state == SmsDeliveryState.FAILED_GENERIC ||
                        it.state == SmsDeliveryState.NO_SIM_OR_SERVICE ||
                        it.state == SmsDeliveryState.PERMISSION_DENIED
                }
                .map { it.phoneNumber }
            ServiceStateHolder.updateCountdownState(
                currentUi.copy(
                    status = newIncidentStatus,
                    smsResults = allResults,
                    fallbackPhoneNumbers = if (failedPhones.isNotEmpty()) failedPhones else currentUi.fallbackPhoneNumbers,
                    statusMessage = summary
                )
            )
        }
    }

    private suspend fun captureBestLocationForAlert(
        locationSharingEnabled: Boolean,
        cachedLocation: LocationSnapshot?
    ): LocationSnapshot? {
        if (!locationSharingEnabled) return null
        return when (val fetch = appContainer.locationTracker.fetchBestRealLocation()) {
            is LocationFetchResult.Available -> {
                appContainer.settingsDataStore.saveLastLocation(fetch.snapshot)
                ServiceStateHolder.updateMonitoringStatus(
                    ServiceStateHolder.monitoringStatus.value.copy(
                        lastLocation = fetch.snapshot,
                        locationError = null,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
                fetch.snapshot
            }
            is LocationFetchResult.Unavailable -> {
                ServiceStateHolder.updateMonitoringStatus(
                    ServiceStateHolder.monitoringStatus.value.copy(
                        locationError = fetch.reason,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
                cachedLocation
            }
        }
    }

    private suspend fun refreshLocationCacheIfEnabled(locationSharingEnabled: Boolean) {
        if (!locationSharingEnabled) return
        when (val fetch = appContainer.locationTracker.fetchBestRealLocation(timeoutMs = 5_000L)) {
            is LocationFetchResult.Available -> {
                appContainer.settingsDataStore.saveLastLocation(fetch.snapshot)
                ServiceStateHolder.updateMonitoringStatus(
                    ServiceStateHolder.monitoringStatus.value.copy(
                        lastLocation = fetch.snapshot,
                        locationError = null,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
            }
            is LocationFetchResult.Unavailable -> {
                ServiceStateHolder.updateMonitoringStatus(
                    ServiceStateHolder.monitoringStatus.value.copy(
                        locationError = fetch.reason,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private suspend fun syncCareCircleStatusNow(
        forceMonitoringOff: Boolean = false,
        overrideAlertStatus: String? = null,
        overrideDirection: FallDirection? = null,
        overrideSummary: String? = null,
        overrideIncidentEpochMs: Long? = null,
        overrideLocation: LocationSnapshot? = null
    ) {
        val signedIn = runCatching { appContainer.cloudSyncRepository.isSignedIn() }.getOrDefault(false)
        if (!signedIn) return
        val settings = appContainer.settingsDataStore.getCurrentSettings()
        val battery = appContainer.batteryMonitor.getCurrentBattery()
        val location = overrideLocation ?: settings.lastKnownLocation
        val monitoringActive = if (forceMonitoringOff) {
            false
        } else {
            ServiceStateHolder.monitoringStatus.value.healthState == MonitoringHealthState.ACTIVE_MONITORING
        }

        runCatching {
            appContainer.cloudSyncRepository.publishCareCircleStatus(
                elderName = settings.userName,
                monitoringActive = monitoringActive,
                fallDetectionEnabled = settings.fallDetectionEnabled,
                locationSharingEnabled = settings.locationSharingEnabled,
                battery = battery,
                location = if (settings.locationSharingEnabled) location else null,
                activeAlertStatus = overrideAlertStatus ?: "NONE",
                lastFallDirection = overrideDirection,
                lastIncidentSummary = overrideSummary,
                lastIncidentEpochMs = overrideIncidentEpochMs,
                authorizedCaregiverEmails = settings.authorizedCaregiverEmails,
                allowFamilyMedicineManagement = settings.allowFamilyMedicineManagement
            )
        }
    }

    private fun startForegroundSafely(fallDetectionEnabled: Boolean) {
        val notification = appContainer.notificationHelper.buildMonitoringNotification(
            fallDetectionEnabled = fallDetectionEnabled
        )
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val hasLoc = appContainer.locationTracker.hasLocationPermission()
            if (hasLoc) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (appContainer.locationTracker.hasLocationPermission()) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
        } else {
            0
        }

        try {
            ServiceCompat.startForeground(
                this,
                NotificationHelper.NOTIFICATION_ID_MONITORING,
                notification,
                serviceType
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed startForeground with type=$serviceType, retrying minimal", e)
            val fallbackType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                NotificationHelper.NOTIFICATION_ID_MONITORING,
                notification,
                fallbackType
            )
        }
    }

    private fun updateMonitoringNotification(
        fallDetectionEnabled: Boolean,
        gyroActive: Boolean = gyroRegistered,
        sensorError: String? = null
    ) {
        val notification = appContainer.notificationHelper.buildMonitoringNotification(
            fallDetectionEnabled = fallDetectionEnabled,
            gyroActive = gyroActive,
            gravityActive = gravityRegistered,
            linearAccelActive = linearAccelRegistered,
            sensorError = sensorError
        )
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.notify(NotificationHelper.NOTIFICATION_ID_MONITORING, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS denied
        }
    }

    private fun scheduleRecoveryWatchdog(incidentId: String, triggerAtWallMs: Long) {
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(this, CountdownRecoveryReceiver::class.java).apply {
            action = CountdownRecoveryReceiver.ACTION_CHECK_COUNTDOWN
            putExtra(EXTRA_INCIDENT_ID, incidentId)
        }
        val pi = PendingIntent.getBroadcast(
            this,
            incidentId.hashCode() and 0x7FFFFFFF,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWallMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWallMs, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWallMs, pi)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to schedule recovery watchdog alarm: ${e.message}")
        }
    }

    private fun cancelRecoveryWatchdog(incidentId: String) {
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(this, CountdownRecoveryReceiver::class.java).apply {
            action = CountdownRecoveryReceiver.ACTION_CHECK_COUNTDOWN
            putExtra(EXTRA_INCIDENT_ID, incidentId)
        }
        val pi = PendingIntent.getBroadcast(
            this,
            incidentId.hashCode() and 0x7FFFFFFF,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pi)
    }

    private fun acquireEmergencyWakeLock(timeoutMs: Long) {
        releaseWakeLock()
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "ElderGuard:EmergencyCountdownWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(timeoutMs.coerceIn(15_000L, 600_000L))
            }
        } catch (e: Exception) {
            Log.w(TAG, "WakeLock acquire failed: ${e.message}")
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun stopEmergencyFeedbackAndWakeLock() {
        appContainer.alarmController.stop()
        releaseWakeLock()
    }

    companion object {
        private const val TAG = "FallMonitoringService"

        const val ACTION_START_MONITORING = "com.example.action.START_MONITORING"
        const val ACTION_STOP_MONITORING = "com.example.action.STOP_MONITORING"
        const val ACTION_CONFIRM_OK = "com.example.action.CONFIRM_OK"
        const val ACTION_SEND_SOS_NOW = "com.example.action.SEND_SOS_NOW"
        const val ACTION_MANUAL_SOS = "com.example.action.MANUAL_SOS"
        const val ACTION_SEND_LIVE_LOCATION_SMS = "com.example.action.SEND_LIVE_LOCATION_SMS"
        const val ACTION_RETRY_FAILED_SMS = "com.example.action.RETRY_FAILED_SMS"
        const val ACTION_SIMULATE_FALL = "com.example.action.SIMULATE_FALL"
        const val ACTION_DISMISS_ALERT_OVERLAY = "com.example.action.DISMISS_ALERT_OVERLAY"
        const val ACTION_SMS_STATUS_UPDATE = "com.example.action.SMS_STATUS_UPDATE"
        const val ACTION_PROCESS_INCOMING_SMS = "com.example.action.PROCESS_INCOMING_SMS"
        const val ACTION_MANUAL_ACK_RECIPIENT = "com.example.action.MANUAL_ACK_RECIPIENT"
        const val ACTION_STOP_EMERGENCY_REMINDERS = "com.example.action.STOP_EMERGENCY_REMINDERS"
        const val ACTION_RECOVER_STATE = "com.example.action.RECOVER_STATE"

        const val EXTRA_INCIDENT_ID = "extra_incident_id"
        const val EXTRA_FALL_DIRECTION = "extra_fall_direction"
        const val EXTRA_TEST_DRY_RUN = "extra_test_dry_run"
        const val EXTRA_COUNTDOWN_SECONDS = "extra_countdown_seconds"
        const val EXTRA_CONTACT_ID = "extra_contact_id"
        const val EXTRA_CONTACT_NAME = "extra_contact_name"
        const val EXTRA_PHONE = "extra_phone"
        const val EXTRA_SMS_STATE = "extra_sms_state"
        const val EXTRA_SMS_DETAIL = "extra_sms_detail"
        const val EXTRA_SMS_SENDER = "extra_sms_sender"
        const val EXTRA_SMS_BODY = "extra_sms_body"

        fun sendCommand(context: Context, action: String, extras: Intent.() -> Unit = {}) {
            val intent = Intent(context.applicationContext, FallMonitoringService::class.java).apply {
                this.action = action
                extras()
            }
            if (action == ACTION_STOP_MONITORING ||
                action == ACTION_DISMISS_ALERT_OVERLAY ||
                action == ACTION_MANUAL_ACK_RECIPIENT ||
                action == ACTION_STOP_EMERGENCY_REMINDERS
            ) {
                try {
                    context.applicationContext.startService(intent)
                } catch (_: IllegalStateException) {
                    ContextCompat.startForegroundService(context.applicationContext, intent)
                }
            } else {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }
        }
    }
}
