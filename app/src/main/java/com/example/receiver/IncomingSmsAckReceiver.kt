package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.example.domain.SmsAcknowledgementMatcher
import com.example.service.FallMonitoringService

/**
 * Receives incoming carrier SMS broadcasts (protected by android.permission.BROADCAST_SMS)
 * and forwards exact "OK" acknowledgement replies to [FallMonitoringService] so each
 * emergency contact's reminder loop stops independently without affecting other contacts.
 */
class IncomingSmsAckReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (_: Exception) {
            emptyArray()
        }
        if (messages.isNullOrEmpty()) return

        // Group multi-part SMS segments by originating address
        val bodiesBySender = linkedMapOf<String, StringBuilder>()
        for (sms in messages) {
            val sender = sms.originatingAddress?.trim().orEmpty()
            val part = sms.messageBody.orEmpty()
            if (sender.isNotBlank()) {
                bodiesBySender.getOrPut(sender) { StringBuilder() }.append(part)
            }
        }

        for ((sender, bodyBuilder) in bodiesBySender) {
            val body = bodyBuilder.toString()
            // Fast pre-filter: only wake FallMonitoringService when the exact keyword "OK" is received
            if (SmsAcknowledgementMatcher.isExactAckKeyword(body)) {
                FallMonitoringService.sendCommand(
                    context = context.applicationContext,
                    action = FallMonitoringService.ACTION_PROCESS_INCOMING_SMS
                ) {
                    putExtra(FallMonitoringService.EXTRA_SMS_SENDER, sender)
                    putExtra(FallMonitoringService.EXTRA_SMS_BODY, body)
                }
            }
        }
    }
}
