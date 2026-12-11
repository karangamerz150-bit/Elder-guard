package com.example.domain

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Time12Hour(
    val hour12: Int,
    val minute: Int,
    val isPm: Boolean
) {
    init {
        require(hour12 in 1..12) { "hour12 must be between 1 and 12" }
        require(minute in 0..59) { "minute must be between 0 and 59" }
    }

    val amPmLabel: String get() = if (isPm) "PM" else "AM"
}

data class MedicineValidationResult(
    val isValid: Boolean,
    val normalizedTimes: List<String> = emptyList(),
    val errorMessage: String? = null
)

/**
 * Pure domain utility for Medicine Reminders.
 *
 * Strictly stores ONLY what the user enters — never invents medicines, dosages, or medical
 * instructions, and never suggests doubling a missed dose.
 */
object MedicineScheduleHelper {

    private val timeRegex = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$")
    private val dateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun todayDateKey(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date(nowMs))
    }

    fun formatDateKeyFromEpochMs(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date(epochMs))
    }

    fun format12Hour(hour12: Int, minute: Int, isPm: Boolean): String {
        val safeHour = hour12.coerceIn(1, 12)
        val safeMinute = minute.coerceIn(0, 59)
        return String.format(Locale.US, "%d:%02d %s", safeHour, safeMinute, if (isPm) "PM" else "AM")
    }

    fun to24HourHHmm(hour12: Int, minute: Int, isPm: Boolean): String {
        val safeHour12 = hour12.coerceIn(1, 12)
        val safeMinute = minute.coerceIn(0, 59)
        val hour24 = when {
            !isPm && safeHour12 == 12 -> 0
            !isPm -> safeHour12
            isPm && safeHour12 == 12 -> 12
            else -> safeHour12 + 12
        }
        return String.format(Locale.US, "%02d:%02d", hour24, safeMinute)
    }

    fun from24HourTo12Hour(timeHHmm: String): Time12Hour {
        val parsed = parseHHmm(timeHHmm) ?: return Time12Hour(hour12 = 8, minute = 0, isPm = false)
        val h24 = parsed.first
        val min = parsed.second
        val isPm = h24 >= 12
        val hour12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return Time12Hour(hour12 = hour12, minute = min, isPm = isPm)
    }

    fun formatTime12Hour(timeHHmm: String): String {
        val parsed = parseHHmm(timeHHmm) ?: return timeHHmm
        val t12 = from24HourTo12Hour(String.format(Locale.US, "%02d:%02d", parsed.first, parsed.second))
        return format12Hour(t12.hour12, t12.minute, t12.isPm)
    }

    fun formatDisplayTime(timeHHmm: String): String = formatTime12Hour(timeHHmm)

    fun parseHHmm(timeHHmm: String): Pair<Int, Int>? {
        val parts = timeHHmm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h to m
    }

    fun parseTimesCsv(csv: String): List<String> =
        csv.split(",")
            .map { it.trim() }
            .filter { timeRegex.matches(it) }
            .distinct()
            .sorted()

    fun validateMedicineInput(
        name: String,
        timesPerDay: Int = 1,
        timesHHmm: List<String>,
        startDateKey: String,
        endDateKey: String?,
        instructions: String
    ): MedicineValidationResult {
        val effectiveTimesPerDay = if (timesHHmm.isNotEmpty()) timesHHmm.size else timesPerDay
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            return MedicineValidationResult(false, errorMessage = "Please enter the medicine name.")
        }
        if (cleanName.length > 100) {
            return MedicineValidationResult(false, errorMessage = "Medicine name must be 100 characters or fewer.")
        }
        if (effectiveTimesPerDay !in 1..6) {
            return MedicineValidationResult(false, errorMessage = "Times per day must be between 1 and 6.")
        }
        val validTimes = timesHHmm.map { it.trim() }.filter { timeRegex.matches(it) }.distinct().sorted()
        if (validTimes.isEmpty()) {
            return MedicineValidationResult(false, errorMessage = "Please set at least one reminder time.")
        }
        if (!dateRegex.matches(startDateKey.trim())) {
            return MedicineValidationResult(false, errorMessage = "Start date must use YYYY-MM-DD format.")
        }
        val cleanEnd = endDateKey?.trim().orEmpty()
        if (cleanEnd.isNotEmpty()) {
            if (!dateRegex.matches(cleanEnd)) {
                return MedicineValidationResult(false, errorMessage = "End date must use YYYY-MM-DD format or be left blank.")
            }
            if (cleanEnd < startDateKey.trim()) {
                return MedicineValidationResult(false, errorMessage = "End date cannot be earlier than start date.")
            }
        }
        if (instructions.trim().length > 200) {
            return MedicineValidationResult(false, errorMessage = "Optional instructions must be 200 characters or fewer.")
        }
        return MedicineValidationResult(isValid = true, normalizedTimes = validTimes)
    }

    fun isActiveOnDate(
        dateKey: String,
        startDateKey: String,
        endDateKey: String?,
        paused: Boolean
    ): Boolean {
        if (paused) return false
        if (dateKey < startDateKey) return false
        if (!endDateKey.isNullOrBlank() && dateKey > endDateKey) return false
        return true
    }

    fun isMedicineActiveOnDate(
        startDateKey: String,
        endDateKey: String?,
        dateKey: String
    ): Boolean = isActiveOnDate(
        dateKey = dateKey,
        startDateKey = startDateKey,
        endDateKey = endDateKey,
        paused = false
    )

    /**
     * Computes exact local epoch millis for [dateKey] ("yyyy-MM-dd") at [timeHHmm] ("HH:mm").
     */
    fun toEpochMs(dateKey: String, timeHHmm: String): Long? {
        val dParts = dateKey.split("-")
        val tParts = timeHHmm.split(":")
        if (dParts.size != 3 || tParts.size != 2) return null
        val year = dParts[0].toIntOrNull() ?: return null
        val month = dParts[1].toIntOrNull() ?: return null
        val day = dParts[2].toIntOrNull() ?: return null
        val hour = tParts[0].toIntOrNull() ?: return null
        val minute = tParts[1].toIntOrNull() ?: return null

        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /**
     * Computes the next scheduled alarm epoch millis (> [nowMs]) for a medicine time slot.
     */
    fun computeNextTriggerEpochMs(
        timeHHmm: String,
        startDateKey: String,
        endDateKey: String?,
        paused: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Long? {
        if (paused) return null
        val tParts = timeHHmm.split(":")
        if (tParts.size != 2) return null
        val hour = tParts[0].toIntOrNull() ?: return null
        val minute = tParts[1].toIntOrNull() ?: return null

        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        // Search up to 30 days ahead in case startDateKey is in the future
        for (dayOffset in 0..30) {
            val candidate = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }
            val candidateDateKey = formatDateKeyFromEpochMs(candidate.timeInMillis)
            if (candidate.timeInMillis > nowMs &&
                isActiveOnDate(candidateDateKey, startDateKey, endDateKey, paused = false)
            ) {
                return candidate.timeInMillis
            }
        }
        return null
    }

    fun computeNextTriggerSlot(
        timeHHmm: String,
        startDateKey: String,
        endDateKey: String?,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: java.util.TimeZone = java.util.TimeZone.getDefault()
    ): Pair<String, Long>? {
        val parsed = parseHHmm(timeHHmm) ?: return null
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, parsed.first)
            set(Calendar.MINUTE, parsed.second)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
        for (dayOffset in 0..30) {
            val candidate = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }
            val candidateDateKey = sdf.format(Date(candidate.timeInMillis))
            if (candidate.timeInMillis > nowMs &&
                isActiveOnDate(candidateDateKey, startDateKey, endDateKey, paused = false)
            ) {
                return candidateDateKey to candidate.timeInMillis
            }
        }
        return null
    }

    fun buildDoseLogId(medicineId: String, dateKey: String, timeHHmm: String): String =
        "${medicineId}_${dateKey}_${timeHHmm.replace(":", "")}"

    fun doseLogId(medicineId: String, dateKey: String, timeHHmm: String): String =
        buildDoseLogId(medicineId, dateKey, timeHHmm)

    fun buildSlotKey(dateKey: String, timeHHmm: String): String =
        "${dateKey}|${timeHHmm}"

    fun slotKey(dateKey: String, timeHHmm: String): String =
        buildSlotKey(dateKey, timeHHmm)

    /**
     * Builds the clear spoken Text-to-Speech medicine reminder announcement using ONLY the user's
     * actual saved medicine names.
     */
    fun buildSpokenAnnouncement(medicineNames: List<String>): String {
        val cleanNames = medicineNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return when (cleanNames.size) {
            0 -> "Medicine time. Please check your scheduled medicine reminder."
            1 -> "Medicine time. Please take your prescribed medicine: ${cleanNames.first()}."
            2 -> "Medicine time. Please take your prescribed medicines: ${cleanNames[0]}, and ${cleanNames[1]}."
            else -> {
                val leading = cleanNames.dropLast(1).joinToString(", ")
                "Medicine time. Please take your prescribed medicines: $leading, and ${cleanNames.last()}."
            }
        }
    }

    const val MISSED_DOSE_SAFETY_NOTE =
        "If a dose was missed, do not double your next dose. Contact your doctor or pharmacist if you are unsure."
}
