package com.example.data.local

import androidx.room.Entity
import com.example.domain.SmsDeliveryState
import com.example.domain.SmsRecipientResult

/**
 * Tracks independent SMS delivery & "OK" acknowledgement status for EACH emergency contact
 * targeted by an emergency incident, preventing one contact's reply from stopping reminders to others.
 */
@Entity(
    tableName = "emergency_recipient_acks",
    primaryKeys = ["incidentId", "contactId"]
)
data class EmergencyRecipientAckEntity(
    val incidentId: String,
    val contactId: String,
    val contactName: String,
    val phoneNumber: String,
    val smsDeliveryState: String = SmsDeliveryState.QUEUED.name,
    val deliveryDetail: String = "",
    val acknowledged: Boolean = false,
    val acknowledgedAtMs: Long? = null,
    val acknowledgedVia: String = "", // "SMS_OK" or "MANUAL"
    val reminderCountSent: Int = 0,
    val maxReminders: Int = 3,
    val lastReminderAtMs: Long? = null,
    val remindersStopped: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toUiResult(): SmsRecipientResult = SmsRecipientResult(
        contactId = contactId,
        contactName = contactName,
        phoneNumber = phoneNumber,
        state = SmsDeliveryState.fromNameSafe(smsDeliveryState),
        detail = deliveryDetail,
        acknowledged = acknowledged,
        acknowledgedAtMs = acknowledgedAtMs,
        acknowledgedVia = acknowledgedVia,
        reminderCountSent = reminderCountSent,
        maxReminders = maxReminders,
        remindersStopped = remindersStopped
    )
}
