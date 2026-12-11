package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.MedicineDoseStatus
import java.util.UUID

/**
 * Stores a user-entered prescribed medicine schedule.
 * ElderGuard never invents medicines, dosages, or medical instructions.
 */
@Entity(tableName = "medicines")
data class MedicineEntity(
    @PrimaryKey val id: String = "med_${UUID.randomUUID().toString().replace("-", "").take(16)}",
    val name: String,
    val timesPerDay: Int = 1,
    val scheduledTimesCsv: String, // Sorted 24h HH:mm values, e.g. "08:00,13:00,20:00"
    val startDateKey: String,      // YYYY-MM-DD
    val endDateKey: String? = null,// Optional YYYY-MM-DD
    val instructions: String = "", // Optional user-entered note
    val paused: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Records each individual scheduled dose occurrence and its exact acknowledgement status & timestamp.
 * Never automatically marked ACKNOWLEDGED when an alarm or notification triggers.
 */
@Entity(tableName = "medicine_dose_logs")
data class MedicineDoseLogEntity(
    @PrimaryKey val id: String, // Deterministic: "${medicineId}_${dateKey}_${HHmm}"
    val medicineId: String,
    val medicineName: String,
    val scheduledDateKey: String,   // YYYY-MM-DD
    val scheduledTimeHHmm: String,  // HH:mm
    val scheduledEpochMs: Long,
    val instructions: String = "",
    val status: String = MedicineDoseStatus.UPCOMING.name,
    val acknowledgedAtMs: Long? = null,
    val reminderRepeatCount: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
)
