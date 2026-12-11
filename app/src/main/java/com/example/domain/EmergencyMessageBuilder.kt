package com.example.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Formats pure 7-bit GSM-7 ASCII SMS alerts (avoiding Unicode characters like em-dash or +/- symbols
 * that force UCS-2 70-char splitting on Indian Jio/Airtel/Vi carriers) for maximum SIM delivery reliability.
 */
object EmergencyMessageBuilder {

    fun buildAlertSms(
        userName: String,
        triggerSource: TriggerSource,
        fallDirection: FallDirection,
        countdownDurationSec: Int,
        location: LocationSnapshot?,
        battery: BatterySnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val cleanName = sanitizeGsm7(userName.trim().ifEmpty { "ElderGuard User" })
        val minutes = (countdownDurationSec / 60).coerceAtLeast(1)

        val reasonLines = when (triggerSource) {
            TriggerSource.AUTO_FALL ->
                "A possible fall has been detected.\n" +
                    "The person has not responded within $minutes minutes."

            TriggerSource.MANUAL_SOS ->
                "Manual SOS emergency alert activated immediately by the user."

            TriggerSource.LIVE_LOCATION_SHARE ->
                "Live location check-in sent by the user."

            TriggerSource.TEST_SIMULATION ->
                "CONTROLLED TEST ALERT: Simulated fall countdown completed with no response."
        }

        val locationLine = buildHonestLocationLine(location, nowMs)

        val directionLine = when (triggerSource) {
            TriggerSource.MANUAL_SOS -> "Not applicable (Manual SOS)"
            TriggerSource.LIVE_LOCATION_SHARE -> "Not applicable (Live Location Update)"
            else -> "${fallDirection.displayLabel} (estimated - not a medical assessment)"
        }

        val header = if (triggerSource == TriggerSource.LIVE_LOCATION_SHARE) {
            "ELDERGUARD LIVE LOCATION UPDATE"
        } else {
            "ELDERGUARD EMERGENCY ALERT!"
        }

        val footer = if (triggerSource == TriggerSource.LIVE_LOCATION_SHARE) {
            "Tap the Google Maps link above to view their reported position."
        } else {
            "Please contact them immediately and check whether they need assistance.\nReply OK to confirm you received this alert."
        }

        return buildString {
            appendLine(header)
            appendLine()
            appendLine(reasonLines)
            appendLine()
            appendLine("Name: $cleanName")
            if (triggerSource != TriggerSource.LIVE_LOCATION_SHARE) {
                appendLine("Possible fall direction: $directionLine")
            }
            appendLine("Location: $locationLine")
            appendLine("Battery level: ${battery.displayText}")
            appendLine()
            append(footer)
        }
    }

    /**
     * Per-recipient reminder SMS sent ONLY to emergency contacts who have not yet replied "OK".
     */
    fun buildUnacknowledgedReminderSms(
        userName: String,
        reminderNumber: Int,
        maxReminders: Int,
        location: LocationSnapshot?,
        battery: BatterySnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val cleanName = sanitizeGsm7(userName.trim().ifEmpty { "ElderGuard User" })
        val locationLine = buildHonestLocationLine(location, nowMs)
        return buildString {
            appendLine("ELDERGUARD REMINDER #$reminderNumber/$maxReminders!")
            appendLine("$cleanName has an unacknowledged emergency alert.")
            appendLine("Location: $locationLine")
            appendLine("Battery: ${battery.displayText}")
            append("Reply OK to confirm and stop reminders to your phone.")
        }
    }

    fun buildLiveLocationFollowUpSms(
        userName: String,
        updateNumber: Int,
        location: LocationSnapshot?,
        battery: BatterySnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val cleanName = sanitizeGsm7(userName.trim().ifEmpty { "ElderGuard User" })
        val locationLine = buildHonestLocationLine(location, nowMs)
        return buildString {
            appendLine("ELDERGUARD LIVE LOCATION UPDATE #$updateNumber")
            appendLine("Name: $cleanName")
            appendLine("Location: $locationLine")
            appendLine("Battery: ${battery.displayText}")
            append("Emergency alert is active. Reply OK to acknowledge.")
        }
    }

    private fun buildHonestLocationLine(location: LocationSnapshot?, nowMs: Long): String {
        if (location == null) {
            return "Unavailable (GPS off, no fix yet, or location permission denied)"
        }
        val timeStr = formatShortTime(location.timestampMs)
        val accNote = location.accuracyMeters?.let { " (+/-${it.toInt()}m)" } ?: ""
        return if (location.isFresh(nowMs)) {
            "${location.mapsUrl} (Live GPS at $timeStr$accNote)"
        } else {
            "${location.mapsUrl} (Last known fix from $timeStr$accNote - not live)"
        }
    }

    private fun sanitizeGsm7(input: String): String =
        input.replace('\u2014', '-').replace('\u2013', '-').replace('\u00B1', '~')

    private fun formatShortTime(epochMs: Long): String {
        val sdf = SimpleDateFormat("h:mm:ss a", Locale.US)
        return sdf.format(Date(epochMs))
    }
}
