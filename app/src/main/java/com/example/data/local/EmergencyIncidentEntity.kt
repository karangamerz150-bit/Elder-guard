package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.FallDirection
import com.example.domain.IncidentStatus
import com.example.domain.TriggerSource
import java.util.UUID

@Entity(tableName = "emergency_incidents")
data class EmergencyIncidentEntity(
    @PrimaryKey val id: String = "inc_${UUID.randomUUID().toString().replace("-", "")}",
    val triggerSource: String = TriggerSource.AUTO_FALL.name,
    val fallDirection: String = FallDirection.UNKNOWN.name,
    val status: String = IncidentStatus.COUNTDOWN_ACTIVE.name,
    val countdownDurationSec: Int = 120,
    val countdownStartEpochMs: Long = System.currentTimeMillis(),
    val countdownStartElapsedMs: Long = 0L,
    val countdownEndEpochMs: Long? = null,
    val userResponded: Boolean = false,
    val sosActivated: Boolean = false,
    val smsDispatched: Boolean = false,
    val isTestDryRun: Boolean = false,
    val recipientSummary: String = "",
    val smsStatusSummary: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationAccuracyMeters: Float? = null,
    val locationTimestampMs: Long? = null,
    val mapsUrl: String? = null,
    val batteryPercent: Int = -1,
    val charging: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)
