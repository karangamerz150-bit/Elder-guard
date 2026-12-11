package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ElderGuardDao {

    // --- Contacts ---
    @Query("SELECT * FROM emergency_contacts ORDER BY primaryContact DESC, name ASC")
    fun observeContacts(): Flow<List<EmergencyContactEntity>>

    @Query("SELECT * FROM emergency_contacts ORDER BY primaryContact DESC, name ASC")
    suspend fun getAllContacts(): List<EmergencyContactEntity>

    @Query("SELECT * FROM emergency_contacts WHERE selectedForAlerts = 1 ORDER BY primaryContact DESC, name ASC")
    suspend fun getSelectedAlertContacts(): List<EmergencyContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContact(contact: EmergencyContactEntity)

    @Query("UPDATE emergency_contacts SET primaryContact = 0 WHERE id != :exceptId")
    suspend fun clearOtherPrimaryContacts(exceptId: String)

    @Transaction
    suspend fun saveContactWithPrimaryRule(contact: EmergencyContactEntity) {
        if (contact.primaryContact) {
            clearOtherPrimaryContacts(contact.id)
        }
        upsertContact(contact)
    }

    @Query("DELETE FROM emergency_contacts WHERE id = :contactId")
    suspend fun deleteContactById(contactId: String)

    // --- Emergency Incidents ---
    @Query("SELECT * FROM emergency_incidents ORDER BY createdAtMs DESC")
    fun observeIncidents(): Flow<List<EmergencyIncidentEntity>>

    @Query("SELECT * FROM emergency_incidents WHERE id = :incidentId LIMIT 1")
    suspend fun getIncidentById(incidentId: String): EmergencyIncidentEntity?

    @Query("SELECT * FROM emergency_incidents WHERE status = 'COUNTDOWN_ACTIVE' ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun getActiveCountdownIncident(): EmergencyIncidentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIncident(incident: EmergencyIncidentEntity)

    @Update
    suspend fun updateIncident(incident: EmergencyIncidentEntity)

    /**
     * Atomic duplicate-prevention lock: returns 1 ONLY for the first caller that claims SMS dispatch
     * for [incidentId]. Any subsequent caller (e.g., retry, race, or process restart) receives 0.
     */
    @Query(
        """
        UPDATE emergency_incidents
        SET smsDispatched = 1,
            sosActivated = 1,
            status = 'SOS_DISPATCHING',
            countdownEndEpochMs = :nowMs,
            updatedAtMs = :nowMs
        WHERE id = :incidentId AND smsDispatched = 0 AND userResponded = 0
        """
    )
    suspend fun tryClaimSmsDispatchLock(incidentId: String, nowMs: Long): Int

    @Query(
        """
        UPDATE emergency_incidents
        SET status = :status,
            smsStatusSummary = :smsStatusSummary,
            recipientSummary = :recipientSummary,
            latitude = :latitude,
            longitude = :longitude,
            locationAccuracyMeters = :accuracy,
            locationTimestampMs = :locationTimeMs,
            mapsUrl = :mapsUrl,
            batteryPercent = :batteryPercent,
            charging = :charging,
            updatedAtMs = :nowMs
        WHERE id = :incidentId
        """
    )
    suspend fun updateIncidentOutcome(
        incidentId: String,
        status: String,
        smsStatusSummary: String,
        recipientSummary: String,
        latitude: Double?,
        longitude: Double?,
        accuracy: Float?,
        locationTimeMs: Long?,
        mapsUrl: String?,
        batteryPercent: Int,
        charging: Boolean,
        nowMs: Long
    )

    @Query(
        """
        UPDATE emergency_incidents
        SET status = :status,
            smsStatusSummary = :smsStatusSummary,
            updatedAtMs = :nowMs
        WHERE id = :incidentId
        """
    )
    suspend fun updateIncidentSmsStatus(
        incidentId: String,
        status: String,
        smsStatusSummary: String,
        nowMs: Long
    )

    @Query(
        """
        UPDATE emergency_incidents
        SET status = 'CANCELLED_BY_USER',
            userResponded = 1,
            sosActivated = 0,
            countdownEndEpochMs = :nowMs,
            smsStatusSummary = 'Cancelled by user (I AM OK)',
            updatedAtMs = :nowMs
        WHERE id = :incidentId AND smsDispatched = 0
        """
    )
    suspend fun cancelCountdownIncident(incidentId: String, nowMs: Long): Int

    // --- Per-Recipient Emergency SMS Acknowledgements ---
    @Query("SELECT * FROM emergency_recipient_acks ORDER BY updatedAtMs DESC")
    fun observeAllRecipientAcks(): Flow<List<EmergencyRecipientAckEntity>>

    @Query("SELECT * FROM emergency_recipient_acks WHERE incidentId = :incidentId ORDER BY contactName ASC")
    fun observeRecipientAcksForIncident(incidentId: String): Flow<List<EmergencyRecipientAckEntity>>

    @Query("SELECT * FROM emergency_recipient_acks WHERE incidentId = :incidentId ORDER BY contactName ASC")
    suspend fun getRecipientAcksForIncident(incidentId: String): List<EmergencyRecipientAckEntity>

    @Query("SELECT * FROM emergency_recipient_acks WHERE acknowledged = 0 AND remindersStopped = 0 ORDER BY updatedAtMs DESC")
    suspend fun getUnacknowledgedActiveRecipients(): List<EmergencyRecipientAckEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecipientAcks(acks: List<EmergencyRecipientAckEntity>)

    @Query(
        """
        UPDATE emergency_recipient_acks
        SET smsDeliveryState = :state,
            deliveryDetail = :detail,
            updatedAtMs = :nowMs
        WHERE incidentId = :incidentId AND contactId = :contactId
        """
    )
    suspend fun updateRecipientDeliveryState(
        incidentId: String,
        contactId: String,
        state: String,
        detail: String,
        nowMs: Long
    )

    /**
     * Marks ONLY the specific (incidentId, contactId) recipient as acknowledged.
     * Guarded by `acknowledged = 0` so duplicate "OK" replies never overwrite the first acknowledgement timestamp.
     */
    @Query(
        """
        UPDATE emergency_recipient_acks
        SET acknowledged = 1,
            acknowledgedAtMs = :ackTimeMs,
            acknowledgedVia = :via,
            remindersStopped = 1,
            updatedAtMs = :ackTimeMs
        WHERE incidentId = :incidentId AND contactId = :contactId AND acknowledged = 0
        """
    )
    suspend fun markRecipientAcknowledged(
        incidentId: String,
        contactId: String,
        ackTimeMs: Long,
        via: String
    ): Int

    @Query(
        """
        UPDATE emergency_recipient_acks
        SET reminderCountSent = reminderCountSent + 1,
            lastReminderAtMs = :nowMs,
            updatedAtMs = :nowMs
        WHERE incidentId = :incidentId AND contactId = :contactId AND acknowledged = 0 AND remindersStopped = 0
        """
    )
    suspend fun incrementRecipientReminderCount(incidentId: String, contactId: String, nowMs: Long)

    @Query(
        """
        UPDATE emergency_recipient_acks
        SET remindersStopped = 1,
            updatedAtMs = :nowMs
        WHERE incidentId = :incidentId
        """
    )
    suspend fun stopAllRemindersForIncident(incidentId: String, nowMs: Long)

    // --- Medicines (Strictly User-Entered) ---
    @Query("SELECT * FROM medicines ORDER BY paused ASC, name ASC")
    fun observeMedicines(): Flow<List<MedicineEntity>>

    @Query("SELECT * FROM medicines ORDER BY paused ASC, name ASC")
    suspend fun getAllMedicines(): List<MedicineEntity>

    @Query("SELECT * FROM medicines WHERE paused = 0 ORDER BY name ASC")
    suspend fun getActiveMedicines(): List<MedicineEntity>

    @Query("SELECT * FROM medicines WHERE id = :medicineId LIMIT 1")
    suspend fun getMedicineById(medicineId: String): MedicineEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedicine(medicine: MedicineEntity)

    @Query("UPDATE medicines SET paused = :paused, updatedAtMs = :nowMs WHERE id = :medicineId")
    suspend fun setMedicinePaused(medicineId: String, paused: Boolean, nowMs: Long)

    @Query("DELETE FROM medicines WHERE id = :medicineId")
    suspend fun deleteMedicineById(medicineId: String)

    // --- Medicine Dose Logs ---
    @Query("SELECT * FROM medicine_dose_logs ORDER BY scheduledEpochMs DESC, medicineName ASC")
    fun observeDoseLogs(): Flow<List<MedicineDoseLogEntity>>

    @Query("SELECT * FROM medicine_dose_logs WHERE scheduledDateKey = :dateKey ORDER BY scheduledTimeHHmm ASC, medicineName ASC")
    fun observeDoseLogsForDate(dateKey: String): Flow<List<MedicineDoseLogEntity>>

    @Query("SELECT * FROM medicine_dose_logs WHERE scheduledDateKey = :dateKey AND scheduledTimeHHmm = :timeHHmm ORDER BY medicineName ASC")
    suspend fun getDoseLogsBySlot(dateKey: String, timeHHmm: String): List<MedicineDoseLogEntity>

    @Query("SELECT * FROM medicine_dose_logs WHERE status = 'REMINDER_ACTIVE' ORDER BY scheduledEpochMs ASC, medicineName ASC")
    suspend fun getActiveReminderDoseLogs(): List<MedicineDoseLogEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDoseLogIfAbsent(log: MedicineDoseLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDoseLog(log: MedicineDoseLogEntity)

    @Query("UPDATE medicine_dose_logs SET status = :status, updatedAtMs = :nowMs WHERE id = :doseLogId")
    suspend fun updateDoseStatus(doseLogId: String, status: String, nowMs: Long)

    /**
     * Acknowledges ONLY the single specified dose. Never modifies sibling medicines scheduled at the same time.
     */
    @Query(
        """
        UPDATE medicine_dose_logs
        SET status = 'ACKNOWLEDGED',
            acknowledgedAtMs = :nowMs,
            updatedAtMs = :nowMs
        WHERE id = :doseLogId AND status != 'ACKNOWLEDGED'
        """
    )
    suspend fun acknowledgeDose(doseLogId: String, nowMs: Long): Int

    /**
     * Acknowledges ONLY unacknowledged doses belonging to the exact (dateKey, timeHHmm) time-slot group.
     */
    @Query(
        """
        UPDATE medicine_dose_logs
        SET status = 'ACKNOWLEDGED',
            acknowledgedAtMs = :nowMs,
            updatedAtMs = :nowMs
        WHERE scheduledDateKey = :dateKey
          AND scheduledTimeHHmm = :timeHHmm
          AND status != 'ACKNOWLEDGED'
        """
    )
    suspend fun acknowledgeSlotGroup(dateKey: String, timeHHmm: String, nowMs: Long): Int

    @Query(
        """
        UPDATE medicine_dose_logs
        SET status = 'NOT_ACKNOWLEDGED',
            updatedAtMs = :nowMs
        WHERE scheduledDateKey = :dateKey
          AND scheduledTimeHHmm = :timeHHmm
          AND status = 'REMINDER_ACTIVE'
        """
    )
    suspend fun markSlotRemainingNotAcknowledged(dateKey: String, timeHHmm: String, nowMs: Long): Int

    @Query(
        """
        UPDATE medicine_dose_logs
        SET reminderRepeatCount = reminderRepeatCount + 1,
            updatedAtMs = :nowMs
        WHERE id = :doseLogId
        """
    )
    suspend fun incrementDoseRepeatCount(doseLogId: String, nowMs: Long)

    @Query("DELETE FROM medicine_dose_logs WHERE medicineId = :medicineId AND status = 'UPCOMING'")
    suspend fun deleteUpcomingLogsForMedicine(medicineId: String)
}
