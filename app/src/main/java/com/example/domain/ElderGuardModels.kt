package com.example.domain

enum class FallDirection(val displayLabel: String) {
    FORWARD("Forward"),
    BACKWARD("Backward"),
    LEFT("Left"),
    RIGHT("Right"),
    UNKNOWN("Unknown");

    companion object {
        fun fromNameSafe(raw: String?): FallDirection =
            entries.firstOrNull { it.name == raw } ?: UNKNOWN
    }
}

enum class TriggerSource(val displayLabel: String) {
    AUTO_FALL("Automatic Fall Detection"),
    MANUAL_SOS("Manual SOS Button"),
    LIVE_LOCATION_SHARE("Live Location SMS"),
    TEST_SIMULATION("Safe Test Mode");

    companion object {
        fun fromNameSafe(raw: String?): TriggerSource =
            entries.firstOrNull { it.name == raw } ?: AUTO_FALL
    }
}

enum class IncidentStatus(val displayLabel: String) {
    COUNTDOWN_ACTIVE("2-Minute Countdown Active"),
    CANCELLED_BY_USER("Cancelled — User Responded OK"),
    SOS_DISPATCHING("Sending Emergency Alerts"),
    ALERT_SENT_TO_CARRIER("SMS Request Accepted by Carrier"),
    ALERT_DELIVERED("SMS Delivery Confirmed"),
    FALLBACK_REQUIRED("Direct SMS Unavailable — SMS App Fallback Needed"),
    FAILED("Alert Failed");

    companion object {
        fun fromNameSafe(raw: String?): IncidentStatus =
            entries.firstOrNull { it.name == raw } ?: FAILED
    }
}

enum class SensitivityPreset(
    val displayLabel: String,
    val description: String,
    val freeFallThresholdMs2: Float,
    val impactThresholdMs2: Float,
    val abnormalJerkImpactMs2: Float,
    val linearImpactThresholdMs2: Float,
    val gyroAbnormalRadPerSec: Float,
    val tiltThresholdDegrees: Float
) {
    LOW(
        displayLabel = "Lower Sensitivity",
        description = "Fewer false alarms; requires stronger impact and rapid rotation.",
        freeFallThresholdMs2 = 4.6f,
        impactThresholdMs2 = 26.5f,
        abnormalJerkImpactMs2 = 23.0f,
        linearImpactThresholdMs2 = 15.0f,
        gyroAbnormalRadPerSec = 4.2f,
        tiltThresholdDegrees = 42f
    ),
    BALANCED(
        displayLabel = "Balanced (Recommended)",
        description = "Fuses accelerometer, gyroscope, gravity & linear acceleration for reliable detection.",
        freeFallThresholdMs2 = 5.4f,
        impactThresholdMs2 = 22.5f,
        abnormalJerkImpactMs2 = 19.5f,
        linearImpactThresholdMs2 = 12.0f,
        gyroAbnormalRadPerSec = 3.2f,
        tiltThresholdDegrees = 35f
    ),
    HIGH(
        displayLabel = "Higher Sensitivity",
        description = "Sensitive to sudden stumbles, slips, and softer falls.",
        freeFallThresholdMs2 = 6.2f,
        impactThresholdMs2 = 19.0f,
        abnormalJerkImpactMs2 = 16.8f,
        linearImpactThresholdMs2 = 9.5f,
        gyroAbnormalRadPerSec = 2.4f,
        tiltThresholdDegrees = 28f
    );

    companion object {
        fun fromNameSafe(raw: String?): SensitivityPreset =
            entries.firstOrNull { it.name == raw } ?: BALANCED
    }
}

enum class SmsDeliveryState(val displayLabel: String) {
    QUEUED("Sending via SIM..."),
    SENT_ACCEPTED("Sent to carrier (delivery pending)"),
    DELIVERED_CONFIRMED("Delivered to phone"),
    PERMISSION_DENIED("Blocked: SMS permission denied"),
    NO_SIM_OR_SERVICE("Unavailable: No SIM or cellular service"),
    INVALID_INDIAN_NUMBER("Blocked: Invalid non-Indian number"),
    FAILED_GENERIC("Failed to send via SIM"),
    FALLBACK_SMS_APP("Ready to send via Messages app"),
    DRY_RUN_TEST("Test mode — no real SMS sent");

    companion object {
        fun fromNameSafe(raw: String?): SmsDeliveryState =
            entries.firstOrNull { it.name == raw } ?: FAILED_GENERIC
    }
}

enum class MedicineDoseStatus(val displayLabel: String) {
    UPCOMING("Upcoming"),
    REMINDER_ACTIVE("Reminder Active"),
    ACKNOWLEDGED("Acknowledged"),
    NOT_ACKNOWLEDGED("Not Acknowledged");

    companion object {
        fun fromNameSafe(raw: String?): MedicineDoseStatus =
            entries.firstOrNull { it.name == raw } ?: UPCOMING
    }
}

enum class MonitoringHealthState {
    ACTIVE_MONITORING,
    DISABLED_BY_USER,
    ERROR_NO_SENSOR,
    ERROR_SERVICE_STOPPED
}

data class LocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val timestampMs: Long,
    val provider: String = "gps"
) {
    val mapsUrl: String
        get() = "https://maps.google.com/?q=$latitude,$longitude"

    fun ageMinutes(nowMs: Long): Long = ((nowMs - timestampMs).coerceAtLeast(0L)) / 60_000L

    fun ageSeconds(nowMs: Long): Long = ((nowMs - timestampMs).coerceAtLeast(0L)) / 1_000L

    fun isFresh(nowMs: Long, freshWindowMs: Long = 2 * 60_000L): Boolean =
        (nowMs - timestampMs) in 0..freshWindowMs
}

data class BatterySnapshot(
    val percent: Int,
    val isCharging: Boolean
) {
    val displayText: String
        get() = when {
            percent < 0 -> "Unavailable"
            isCharging -> "$percent% (Charging)"
            else -> "$percent%"
        }
}

data class SmsRecipientResult(
    val contactId: String,
    val contactName: String,
    val phoneNumber: String,
    val state: SmsDeliveryState,
    val detail: String = "",
    val acknowledged: Boolean = false,
    val acknowledgedAtMs: Long? = null,
    val acknowledgedVia: String = "",
    val reminderCountSent: Int = 0,
    val maxReminders: Int = 3,
    val remindersStopped: Boolean = false
)

data class CountdownState(
    val incidentId: String,
    val triggerSource: TriggerSource,
    val fallDirection: FallDirection,
    val totalDurationSec: Int,
    val remainingSeconds: Int,
    val status: IncidentStatus,
    val isTestDryRun: Boolean = false,
    val smsResults: List<SmsRecipientResult> = emptyList(),
    val fallbackPhoneNumbers: List<String> = emptyList(),
    val fallbackMessageBody: String? = null,
    val remindersRunning: Boolean = false,
    val statusMessage: String = ""
)

data class SensorDiagnosticsSnapshot(
    val accelerometerAvailable: Boolean = false,
    val accelerometerActive: Boolean = false,
    val accelerometerName: String = "Unavailable",
    val accelMagnitudeMs2: Float = 0f,
    val accelX: Float = 0f,
    val accelY: Float = 0f,
    val accelZ: Float = 0f,
    val accelSampleCount: Long = 0L,

    val gyroscopeAvailable: Boolean = false,
    val gyroscopeActive: Boolean = false,
    val gyroscopeName: String = "Unavailable",
    val gyroSpeedRadPerSec: Float = 0f,
    val gyroX: Float = 0f,
    val gyroY: Float = 0f,
    val gyroZ: Float = 0f,
    val gyroSampleCount: Long = 0L,

    val gravityAvailable: Boolean = false,
    val gravityActive: Boolean = false,
    val gravityName: String = "Software fallback",

    val linearAccelAvailable: Boolean = false,
    val linearAccelActive: Boolean = false,
    val linearAccelName: String = "Software fallback",
    val linearAccelMagnitudeMs2: Float = 0f,

    val estimatedPitchDeg: Float = 0f,
    val estimatedRollDeg: Float = 0f,
    val lastReadingMs: Long = 0L
)

data class MonitoringStatusSnapshot(
    val healthState: MonitoringHealthState = MonitoringHealthState.DISABLED_BY_USER,
    val serviceRunning: Boolean = false,
    val sensorActive: Boolean = false,
    val gyroActive: Boolean = false,
    val gravityActive: Boolean = false,
    val linearAccelActive: Boolean = false,
    val liveLocationStreamActive: Boolean = false,
    val sensorName: String = "",
    val errorDetail: String? = null,
    val lastLocation: LocationSnapshot? = null,
    val locationError: String? = null,
    val lastUpdatedMs: Long = 0L
)

data class ActiveMedicineDoseUi(
    val doseLogId: String,
    val medicineId: String,
    val medicineName: String,
    val scheduledTimeHHmm: String,
    val instructions: String,
    val status: MedicineDoseStatus,
    val acknowledgedAtMs: Long? = null
)

data class ActiveMedicineReminderGroup(
    val slotKey: String,
    val scheduledDateKey: String,
    val scheduledTimeHHmm: String,
    val doses: List<ActiveMedicineDoseUi>,
    val repeatCount: Int = 0,
    val lastAnnouncedMs: Long = 0L
) {
    val unacknowledgedDoses: List<ActiveMedicineDoseUi>
        get() = doses.filter { it.status != MedicineDoseStatus.ACKNOWLEDGED }
}

data class PermissionStatusSnapshot(
    val notificationsGranted: Boolean = false,
    val fineLocationGranted: Boolean = false,
    val coarseLocationGranted: Boolean = false,
    val backgroundLocationGranted: Boolean = false,
    val sendSmsGranted: Boolean = false,
    val receiveSmsGranted: Boolean = false,
    val exactAlarmGranted: Boolean = true,
    val gpsEnabled: Boolean = false,
    val simReady: Boolean = false,
    val hasAccelerometer: Boolean = true,
    val hasGyroscope: Boolean = false,
    val hasGravitySensor: Boolean = false,
    val hasLinearAccelerationSensor: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false
) {
    val hasAnyLocation: Boolean
        get() = fineLocationGranted || coarseLocationGranted
}
