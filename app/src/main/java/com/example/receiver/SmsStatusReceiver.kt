package com.example.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.example.domain.SmsDeliveryState
import com.example.service.FallMonitoringService

/**
 * Receives real carrier SENT and DELIVERED PendingIntent broadcasts from Android [SmsManager],
 * strictly distinguishing carrier send acceptance from confirmed handset delivery.
 */
class SmsStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val incidentId = intent.getStringExtra(EXTRA_INCIDENT_ID) ?: return
        val contactId = intent.getStringExtra(EXTRA_CONTACT_ID) ?: return
        val contactName = intent.getStringExtra(EXTRA_CONTACT_NAME) ?: "Contact"
        val phone = intent.getStringExtra(EXTRA_PHONE) ?: ""

        val (state, detail) = when (action) {
            ACTION_SMS_SENT -> mapSentResultCode(resultCode)
            ACTION_SMS_DELIVERED -> mapDeliveredResultCode(resultCode)
            else -> return
        }

        val updateIntent = Intent(context.applicationContext, FallMonitoringService::class.java).apply {
            this.action = FallMonitoringService.ACTION_SMS_STATUS_UPDATE
            putExtra(FallMonitoringService.EXTRA_INCIDENT_ID, incidentId)
            putExtra(FallMonitoringService.EXTRA_CONTACT_ID, contactId)
            putExtra(FallMonitoringService.EXTRA_CONTACT_NAME, contactName)
            putExtra(FallMonitoringService.EXTRA_PHONE, phone)
            putExtra(FallMonitoringService.EXTRA_SMS_STATE, state.name)
            putExtra(FallMonitoringService.EXTRA_SMS_DETAIL, detail)
        }
        try {
            ContextCompat.startForegroundService(context.applicationContext, updateIntent)
        } catch (_: Exception) {
            context.applicationContext.startService(updateIntent)
        }
    }

    companion object {
        const val ACTION_SMS_SENT = "com.example.action.SMS_SENT"
        const val ACTION_SMS_DELIVERED = "com.example.action.SMS_DELIVERED"

        const val EXTRA_INCIDENT_ID = "sms_incident_id"
        const val EXTRA_CONTACT_ID = "sms_contact_id"
        const val EXTRA_CONTACT_NAME = "sms_contact_name"
        const val EXTRA_PHONE = "sms_phone"
        const val EXTRA_PART_INDEX = "sms_part_index"
        const val EXTRA_PART_COUNT = "sms_part_count"

        fun mapSentResultCode(code: Int): Pair<SmsDeliveryState, String> = when (code) {
            Activity.RESULT_OK ->
                SmsDeliveryState.SENT_ACCEPTED to "SMS request accepted by cellular carrier (awaiting delivery confirmation)."
            SmsManager.RESULT_ERROR_NO_SERVICE ->
                SmsDeliveryState.NO_SIM_OR_SERVICE to "No cellular service available."
            SmsManager.RESULT_ERROR_RADIO_OFF ->
                SmsDeliveryState.NO_SIM_OR_SERVICE to "Cellular radio is off (Airplane mode)."
            SmsManager.RESULT_ERROR_NULL_PDU ->
                SmsDeliveryState.FAILED_GENERIC to "Carrier rejected SMS payload (Null PDU)."
            else ->
                SmsDeliveryState.FAILED_GENERIC to "Carrier send failed (code $code)."
        }

        fun mapDeliveredResultCode(code: Int): Pair<SmsDeliveryState, String> = when (code) {
            Activity.RESULT_OK ->
                SmsDeliveryState.DELIVERED_CONFIRMED to "Delivery confirmed by recipient's network."
            else ->
                SmsDeliveryState.SENT_ACCEPTED to "Sent to carrier; delivery report was not confirmed (code $code)."
        }
    }
}
