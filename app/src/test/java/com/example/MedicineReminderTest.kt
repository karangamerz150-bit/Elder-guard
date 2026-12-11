package com.example

import com.example.domain.MedicineScheduleHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class MedicineReminderTest {

    @Test
    fun `validates strictly user-entered medicine details and rejects invalid inputs`() {
        // Reject blank name
        assertFalse(
            MedicineScheduleHelper.validateMedicineInput(
                name = "   ",
                timesHHmm = listOf("08:00"),
                startDateKey = "2026-11-27",
                endDateKey = null,
                instructions = ""
            ).isValid
        )

        // Reject missing/invalid times
        assertFalse(
            MedicineScheduleHelper.validateMedicineInput(
                name = "Amlodipine",
                timesHHmm = listOf("25:99"),
                startDateKey = "2026-11-27",
                endDateKey = null,
                instructions = ""
            ).isValid
        )

        // Reject end date earlier than start date
        assertFalse(
            MedicineScheduleHelper.validateMedicineInput(
                name = "Amlodipine",
                timesHHmm = listOf("08:00"),
                startDateKey = "2026-11-27",
                endDateKey = "2026-11-20",
                instructions = ""
            ).isValid
        )

        // Accept valid user-entered medicine, deduplicating & sorting times
        val valid = MedicineScheduleHelper.validateMedicineInput(
            name = "Prescribed Morning Tablet",
            timesHHmm = listOf("20:00", "08:00", "08:00"),
            startDateKey = "2026-11-27",
            endDateKey = "2026-12-31",
            instructions = "After breakfast"
        )
        assertTrue(valid.isValid)
        assertEquals(listOf("08:00", "20:00"), valid.normalizedTimes)
    }

    @Test
    fun `computes exact next alarm trigger slot respecting start and end dates`() {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        // Anchor: 2026-11-27 07:30 local
        val nowMs = MedicineScheduleHelper.toEpochMs("2026-11-27", "07:30")!!

        // 08:00 today is still in the future -> schedules today
        val sameDay = MedicineScheduleHelper.computeNextTriggerSlot(
            timeHHmm = "08:00",
            startDateKey = "2026-11-27",
            endDateKey = "2026-11-30",
            nowMs = nowMs,
            timeZone = TimeZone.getDefault()
        )
        assertNotNull(sameDay)
        assertEquals("2026-11-27", sameDay!!.first)
        assertTrue(sameDay.second > nowMs)

        // 07:00 today already passed -> schedules tomorrow (2026-11-28)
        val nextDay = MedicineScheduleHelper.computeNextTriggerSlot(
            timeHHmm = "07:00",
            startDateKey = "2026-11-27",
            endDateKey = "2026-11-30",
            nowMs = nowMs,
            timeZone = TimeZone.getDefault()
        )
        assertNotNull(nextDay)
        assertEquals("2026-11-28", nextDay!!.first)

        // Expired schedule (end date in the past) -> returns null
        val expired = MedicineScheduleHelper.computeNextTriggerSlot(
            timeHHmm = "08:00",
            startDateKey = "2026-11-01",
            endDateKey = "2026-11-26",
            nowMs = nowMs,
            timeZone = TimeZone.getDefault()
        )
        assertNull(expired)
        assertNotNull(tz)
    }

    @Test
    fun `spoken TTS announcement reads ONLY exact user-entered medicine names for 1, 2, or 3+ medicines`() {
        val single = MedicineScheduleHelper.buildSpokenAnnouncement(listOf("Morning Blood Pressure Tablet"))
        assertEquals(
            "Medicine time. Please take your prescribed medicine: Morning Blood Pressure Tablet.",
            single
        )

        val pair = MedicineScheduleHelper.buildSpokenAnnouncement(listOf("Tablet A", "Tablet B"))
        assertEquals(
            "Medicine time. Please take your prescribed medicines: Tablet A, and Tablet B.",
            pair
        )

        val triple = MedicineScheduleHelper.buildSpokenAnnouncement(listOf("Tablet A", "Tablet B", "Tablet C"))
        assertEquals(
            "Medicine time. Please take your prescribed medicines: Tablet A, Tablet B, and Tablet C.",
            triple
        )

        // Safety note must explicitly warn against doubling a missed dose
        assertTrue(MedicineScheduleHelper.MISSED_DOSE_SAFETY_NOTE.contains("do not double", ignoreCase = true))
    }

    @Test
    fun `formats 12-hour display times accurately for elderly readability`() {
        assertEquals("12:00 AM", MedicineScheduleHelper.formatDisplayTime("00:00"))
        assertEquals("7:00 AM", MedicineScheduleHelper.formatDisplayTime("07:00"))
        assertEquals("8:05 AM", MedicineScheduleHelper.formatDisplayTime("08:05"))
        assertEquals("12:00 PM", MedicineScheduleHelper.formatDisplayTime("12:00"))
        assertEquals("12:30 PM", MedicineScheduleHelper.formatDisplayTime("12:30"))
        assertEquals("1:30 PM", MedicineScheduleHelper.formatDisplayTime("13:30"))
        assertEquals("8:45 PM", MedicineScheduleHelper.formatDisplayTime("20:45"))
        assertEquals("9:15 PM", MedicineScheduleHelper.formatDisplayTime("21:15"))
    }

    @Test
    fun `12-hour mobile clock picker converts AM and PM times accurately to canonical schedule times`() {
        // Examples explicitly required: 7:00 AM, 1:30 PM, 8:45 PM, 12:00 PM + edge cases 12:00 AM & 11:59 PM
        assertEquals("07:00", MedicineScheduleHelper.to24HourHHmm(hour12 = 7, minute = 0, isPm = false))
        assertEquals("13:30", MedicineScheduleHelper.to24HourHHmm(hour12 = 1, minute = 30, isPm = true))
        assertEquals("20:45", MedicineScheduleHelper.to24HourHHmm(hour12 = 8, minute = 45, isPm = true))
        assertEquals("12:00", MedicineScheduleHelper.to24HourHHmm(hour12 = 12, minute = 0, isPm = true))
        assertEquals("00:00", MedicineScheduleHelper.to24HourHHmm(hour12 = 12, minute = 0, isPm = false))
        assertEquals("23:59", MedicineScheduleHelper.to24HourHHmm(hour12 = 11, minute = 59, isPm = true))

        // Round-trip back from 24-hour canonical string to 12-hour picker state
        val sevenAm = MedicineScheduleHelper.from24HourTo12Hour("07:00")
        assertEquals(7, sevenAm.hour12)
        assertEquals(0, sevenAm.minute)
        assertFalse(sevenAm.isPm)

        val oneThirtyPm = MedicineScheduleHelper.from24HourTo12Hour("13:30")
        assertEquals(1, oneThirtyPm.hour12)
        assertEquals(30, oneThirtyPm.minute)
        assertTrue(oneThirtyPm.isPm)

        val eightFortyFivePm = MedicineScheduleHelper.from24HourTo12Hour("20:45")
        assertEquals(8, eightFortyFivePm.hour12)
        assertEquals(45, eightFortyFivePm.minute)
        assertTrue(eightFortyFivePm.isPm)

        val noonPm = MedicineScheduleHelper.from24HourTo12Hour("12:00")
        assertEquals(12, noonPm.hour12)
        assertEquals(0, noonPm.minute)
        assertTrue(noonPm.isPm)

        val midnightAm = MedicineScheduleHelper.from24HourTo12Hour("00:00")
        assertEquals(12, midnightAm.hour12)
        assertEquals(0, midnightAm.minute)
        assertFalse(midnightAm.isPm)
    }

    @Test
    fun `multiple medicines with different AM and PM reminder times schedule independently`() {
        val nowMs = MedicineScheduleHelper.toEpochMs("2026-11-27", "06:00")!!
        val morningSlot = MedicineScheduleHelper.computeNextTriggerSlot(
            timeHHmm = MedicineScheduleHelper.to24HourHHmm(7, 0, isPm = false),
            startDateKey = "2026-11-27",
            endDateKey = null,
            nowMs = nowMs
        )
        val afternoonSlot = MedicineScheduleHelper.computeNextTriggerSlot(
            timeHHmm = MedicineScheduleHelper.to24HourHHmm(1, 30, isPm = true),
            startDateKey = "2026-11-27",
            endDateKey = null,
            nowMs = nowMs
        )
        val eveningSlot = MedicineScheduleHelper.computeNextTriggerSlot(
            timeHHmm = MedicineScheduleHelper.to24HourHHmm(8, 45, isPm = true),
            startDateKey = "2026-11-27",
            endDateKey = null,
            nowMs = nowMs
        )

        assertNotNull(morningSlot)
        assertNotNull(afternoonSlot)
        assertNotNull(eveningSlot)
        assertTrue(morningSlot!!.second < afternoonSlot!!.second)
        assertTrue(afternoonSlot.second < eveningSlot!!.second)
    }
}
