package com.example

import com.example.data.local.EmergencyContactEntity
import com.example.domain.BatterySnapshot
import com.example.domain.CountdownCalculator
import com.example.domain.EmergencyMessageBuilder
import com.example.domain.FallDirection
import com.example.domain.LocationSnapshot
import com.example.domain.PhoneValidator
import com.example.domain.SmsDeliveryState
import com.example.domain.SmsRecipientResult
import com.example.domain.TriggerSource
import com.example.hardware.SmsAlertDispatcher
import com.example.hardware.SmsGateway
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountdownAndSmsLogicTest {

    @Test
    fun `120 second countdown uses elapsedRealtime and does not restart on recovery`() {
        val startElapsed = 100_000L
        val startWall = 1_700_000_000_000L

        val remaining = CountdownCalculator.computeRemainingSeconds(
            startElapsedMs = startElapsed,
            startWallMs = startWall,
            durationSec = 120,
            nowElapsedMs = startElapsed + 45_000L,
            nowWallMs = startWall + 45_000L
        )
        assertEquals(75, remaining)
        assertEquals("01:15", CountdownCalculator.formatMmSs(remaining))

        val overdue = CountdownCalculator.computeRemainingSeconds(
            startElapsedMs = startElapsed,
            startWallMs = startWall,
            durationSec = 120,
            nowElapsedMs = startElapsed + 130_000L,
            nowWallMs = startWall + 130_000L
        )
        assertEquals(0, overdue)
    }

    @Test
    fun `countdown recovers remaining seconds via wall clock after device reboot resets elapsedRealtime`() {
        val startElapsed = 500_000L
        val startWall = 1_700_000_000_000L

        val remainingAfterReboot = CountdownCalculator.computeRemainingSeconds(
            startElapsedMs = startElapsed,
            startWallMs = startWall,
            durationSec = 120,
            nowElapsedMs = 12_000L,
            nowWallMs = startWall + 80_000L
        )
        assertEquals(40, remainingAfterReboot)
    }

    @Test
    fun `emergency and live-location SMS use pure GSM-7 ASCII and report GPS honestly`() {
        val noGpsMsg = EmergencyMessageBuilder.buildAlertSms(
            userName = "Savitri Devi",
            triggerSource = TriggerSource.AUTO_FALL,
            fallDirection = FallDirection.LEFT,
            countdownDurationSec = 120,
            location = null,
            battery = BatterySnapshot(percent = 64, isCharging = false)
        )
        assertTrue(noGpsMsg.contains("ELDERGUARD EMERGENCY ALERT!"))
        assertTrue(noGpsMsg.contains("Name: Savitri Devi"))
        assertTrue(noGpsMsg.contains("Possible fall direction: Left"))
        assertTrue(noGpsMsg.contains("Unavailable"))
        assertTrue(noGpsMsg.contains("Battery level: 64%"))
        assertTrue("SMS must be pure 7-bit ASCII for Indian carriers", noGpsMsg.all { it.code in 0x0A..0x7E })

        val now = 1_700_000_600_000L
        val staleLoc = LocationSnapshot(
            latitude = 28.6139,
            longitude = 77.2090,
            accuracyMeters = 15f,
            timestampMs = now - (25 * 60_000L)
        )
        val staleMsg = EmergencyMessageBuilder.buildAlertSms(
            userName = "Savitri Devi",
            triggerSource = TriggerSource.AUTO_FALL,
            fallDirection = FallDirection.UNKNOWN,
            countdownDurationSec = 120,
            location = staleLoc,
            battery = BatterySnapshot(percent = 80, isCharging = true),
            nowMs = now
        )
        assertTrue(staleMsg.contains("https://maps.google.com/?q=28.6139,77.209"))
        assertTrue("Old location must be labeled not live", staleMsg.contains("not live"))
        assertTrue(staleMsg.contains("80% (Charging)"))
        assertTrue(staleMsg.all { it.code in 0x0A..0x7E })

        val liveLoc = LocationSnapshot(
            latitude = 19.0760,
            longitude = 72.8777,
            accuracyMeters = 8f,
            timestampMs = now - 5_000L
        )
        val liveShareMsg = EmergencyMessageBuilder.buildAlertSms(
            userName = "Savitri Devi",
            triggerSource = TriggerSource.LIVE_LOCATION_SHARE,
            fallDirection = FallDirection.UNKNOWN,
            countdownDurationSec = 120,
            location = liveLoc,
            battery = BatterySnapshot(percent = 91, isCharging = false),
            nowMs = now
        )
        assertTrue(liveShareMsg.contains("ELDERGUARD LIVE LOCATION"))
        assertTrue(liveShareMsg.contains("https://maps.google.com/?q=19.076,72.8777"))
        assertTrue(liveShareMsg.all { it.code in 0x0A..0x7E })

        val followUpMsg = EmergencyMessageBuilder.buildLiveLocationFollowUpSms(
            userName = "Savitri Devi",
            updateNumber = 1,
            location = liveLoc,
            battery = BatterySnapshot(percent = 90, isCharging = false),
            nowMs = now
        )
        assertTrue(followUpMsg.contains("LIVE LOCATION UPDATE #1"))
        assertTrue(followUpMsg.contains("https://maps.google.com/?q=19.076,72.8777"))
        assertTrue(followUpMsg.all { it.code in 0x0A..0x7E })
    }

    @Test
    fun `SMS dispatcher blocks non-Indian numbers and activates fallback for valid Indian numbers when denied`() {
        val deniedGateway = object : SmsGateway {
            override fun hasSmsPermission(): Boolean = false
            override fun isSimReady(): Boolean = true
            override fun sendMultipartSms(
                incidentId: String,
                contact: EmergencyContactEntity,
                messageBody: String
            ): SmsRecipientResult = SmsRecipientResult(
                contactId = contact.id,
                contactName = contact.name,
                phoneNumber = contact.phoneNumber,
                state = SmsDeliveryState.PERMISSION_DENIED,
                detail = "SEND_SMS denied"
            )
        }

        val dispatcher = SmsAlertDispatcher(deniedGateway)
        val indianContact = EmergencyContactEntity(
            id = "c1",
            name = "Priya",
            phoneNumber = "+91 98765 43210",
            relationship = "Daughter"
        )
        val foreignContact = EmergencyContactEntity(
            id = "c2",
            name = "Foreign",
            phoneNumber = "+1 555 222 3333",
            relationship = "Friend"
        )

        val report = dispatcher.dispatchAlerts("inc_1", listOf(indianContact, foreignContact), "Alert body")
        assertTrue("Fallback must be required when SEND_SMS is denied for valid Indian number", report.fallbackRequired)
        assertEquals(listOf("+919876543210"), report.fallbackPhones)
        assertEquals(SmsDeliveryState.PERMISSION_DENIED, report.results[0].state)
        assertEquals(SmsDeliveryState.INVALID_INDIAN_NUMBER, report.results[1].state)
        assertFalse(report.summaryText.contains("Delivered"))
    }

    @Test
    fun `strict Indian phone validator accepts only +91 6-9 10-digit numbers and rejects non-Indian numbers`() {
        // Valid Indian formats normalize to +91XXXXXXXXXX
        assertEquals("+919876543210", PhoneValidator.normalizeIndianPhoneOrNull("9876543210"))
        assertEquals("+919876543210", PhoneValidator.normalizeIndianPhoneOrNull("09876543210"))
        assertEquals("+919876543210", PhoneValidator.normalizeIndianPhoneOrNull("919876543210"))
        assertEquals("+919876543210", PhoneValidator.normalizeIndianPhoneOrNull("+91 98765-43210"))
        assertEquals("+916000012345", PhoneValidator.normalizeIndianPhoneOrNull("+916000012345"))
        assertTrue(PhoneValidator.validateContact("Rohan", "+91 98765 43210", "Son").isValid)

        // Reject non-Indian numbers, landlines starting with 0-5, and short strings
        assertNull(PhoneValidator.normalizeIndianPhoneOrNull("+15551234567"))
        assertNull(PhoneValidator.normalizeIndianPhoneOrNull("+447911123456"))
        assertNull(PhoneValidator.normalizeIndianPhoneOrNull("5123456789"))
        assertNull(PhoneValidator.normalizeIndianPhoneOrNull("12345"))
        assertFalse(PhoneValidator.validateContact("John", "+1 555 123 4567", "Son").isValid)
        assertFalse(PhoneValidator.validateContact("", "+919876543210", "Son").isValid)

        assertFalse(PhoneValidator.validateEmail("not-an-email").isValid)
        assertTrue(PhoneValidator.validateEmail("family@gmail.com").isValid)
    }

    @Test
    fun `SmsAcknowledgementMatcher matches ONLY exact OK from authorized Indian numbers`() {
        val authorizedPhone = "+919876543210"

        // Exact "OK" (case-insensitive, trimmed whitespace) across valid Indian carrier sender formats
        assertTrue(
            com.example.domain.SmsAcknowledgementMatcher.matchesRecipientAck(
                incomingSender = "+919876543210",
                incomingBody = "OK",
                expectedRecipientPhone = authorizedPhone
            )
        )
        assertTrue(
            com.example.domain.SmsAcknowledgementMatcher.matchesRecipientAck(
                incomingSender = "9876543210",
                incomingBody = "  ok \n",
                expectedRecipientPhone = authorizedPhone
            )
        )
        assertTrue(
            com.example.domain.SmsAcknowledgementMatcher.matchesRecipientAck(
                incomingSender = "09876543210",
                incomingBody = "Ok",
                expectedRecipientPhone = authorizedPhone
            )
        )
        assertTrue(
            com.example.domain.SmsAcknowledgementMatcher.matchesRecipientAck(
                incomingSender = "919876543210",
                incomingBody = "oK",
                expectedRecipientPhone = authorizedPhone
            )
        )

        // Reject partial / unrelated messages
        assertFalse(
            com.example.domain.SmsAcknowledgementMatcher.matchesRecipientAck(
                incomingSender = "+919876543210",
                incomingBody = "OKAY",
                expectedRecipientPhone = authorizedPhone
            )
        )
        assertFalse(
            com.example.domain.SmsAcknowledgementMatcher.matchesRecipientAck(
                incomingSender = "+919876543210",
                incomingBody = "OK I am coming",
                expectedRecipientPhone = authorizedPhone
            )
        )
        assertFalse(
            com.example.domain.SmsAcknowledgementMatcher.matchesRecipientAck(
                incomingSender = "+919876543210",
                incomingBody = "Are you ok?",
                expectedRecipientPhone = authorizedPhone
            )
        )

        // Reject unauthorized contact or non-Indian / short-code sender
        assertFalse(
            com.example.domain.SmsAcknowledgementMatcher.matchesRecipientAck(
                incomingSender = "+919876543211",
                incomingBody = "OK",
                expectedRecipientPhone = authorizedPhone
            )
        )
        assertFalse(
            com.example.domain.SmsAcknowledgementMatcher.matchesRecipientAck(
                incomingSender = "AD-JIOINF",
                incomingBody = "OK",
                expectedRecipientPhone = authorizedPhone
            )
        )
    }

    @Test
    fun `initial alert and per-recipient reminder SMS ask contact to Reply OK in pure GSM-7 ASCII`() {
        val now = 1_700_000_600_000L
        val loc = LocationSnapshot(28.6139, 77.2090, 10f, now - 4_000L)
        val initial = EmergencyMessageBuilder.buildAlertSms(
            userName = "Ramesh Sharma",
            triggerSource = TriggerSource.AUTO_FALL,
            fallDirection = FallDirection.FORWARD,
            countdownDurationSec = 120,
            location = loc,
            battery = BatterySnapshot(75, false),
            nowMs = now
        )
        assertTrue(initial.contains("Reply OK"))
        assertTrue(initial.all { it.code in 0x0A..0x7E })

        val reminder = EmergencyMessageBuilder.buildUnacknowledgedReminderSms(
            userName = "Ramesh Sharma",
            reminderNumber = 2,
            maxReminders = 3,
            location = loc,
            battery = BatterySnapshot(74, false),
            nowMs = now
        )
        assertTrue(reminder.contains("REMINDER #2/3"))
        assertTrue(reminder.contains("Reply OK"))
        assertTrue(reminder.contains("https://maps.google.com/?q=28.6139,77.209"))
        assertTrue(reminder.all { it.code in 0x0A..0x7E })
    }
}

