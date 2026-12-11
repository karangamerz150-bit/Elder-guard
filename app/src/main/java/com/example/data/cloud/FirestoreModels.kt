package com.example.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudContact(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val phoneNumber: String = "",
    val relationship: String = "",
    val primaryContact: Boolean = false,
    val selectedForAlerts: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudIncident(
    @DocumentId val id: String = "",
    val userId: String = "",
    val triggerSource: String = "AUTO_FALL",
    val fallDirection: String = "UNKNOWN",
    val status: String = "COUNTDOWN_ACTIVE",
    val countdownDurationSec: Long = 120L,
    val countdownStartEpochMs: Long = 0L,
    val countdownEndEpochMs: Long? = null,
    val userResponded: Boolean = false,
    val sosActivated: Boolean = false,
    val smsDispatched: Boolean = false,
    val recipientSummary: String = "",
    val smsStatusSummary: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationAccuracyMeters: Double? = null,
    val locationTimestampMs: Long? = null,
    val mapsUrl: String? = null,
    val batteryPercent: Long = -1L,
    val charging: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CareCircleStatus(
    @DocumentId val id: String = "",
    val elderUserId: String = "",
    val elderName: String = "",
    val monitoringActive: Boolean = false,
    val fallDetectionEnabled: Boolean = true,
    val locationSharingEnabled: Boolean = false,
    val batteryPercent: Long = -1L,
    val charging: Boolean = false,
    val activeAlertStatus: String = "NONE",
    val lastFallDirection: String? = null,
    val lastIncidentSummary: String? = null,
    val lastIncidentEpochMs: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationAccuracyMeters: Double? = null,
    val locationTimestampMs: Long? = null,
    val mapsUrl: String? = null,
    val authorizedCaregiverEmails: List<String> = emptyList(),
    val allowFamilyMedicineManagement: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudMedicine(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val timesPerDay: Long = 1L,
    val scheduledTimesCsv: String = "08:00",
    val startDateKey: String = "",
    val endDateKey: String? = null,
    val instructions: String = "",
    val paused: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
