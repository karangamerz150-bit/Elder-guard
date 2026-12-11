package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.MainActivity
import com.example.data.local.MedicineEntity
import com.example.domain.MedicineScheduleHelper
import com.example.receiver.MedicineAlarmReceiver
import java.util.TimeZone

/**
 * Offline AlarmManager scheduler for prescribed medicines.
 * Groups medicines sharing the same HH:mm time into a single reliable alarm slot so
 * multiple medicines due at the same time trigger and announce together cleanly.
 */
class MedicineAlarmScheduler(private val context: Context) {

    private val appContext = context.applicationContext
    private val alarmManager =
        appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    data class ScheduledSlotSummary(
        val scheduledCount: Int,
        val usedExactAlarm: Boolean
    )

    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                alarmManager.canScheduleExactAlarms()
            } catch (_: Exception) {
                false
            }
        } else {
            true
        }
    }

    fun rescheduleAllActiveMedicines(
        medicines: List<MedicineEntity>,
        remindersEnabled: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): ScheduledSlotSummary {
        // First clear previously scheduled HH:mm slots tracked in SharedPreferences
        cancelAllTrackedAlarms()

        if (!remindersEnabled) {
            return ScheduledSlotSummary(scheduledCount = 0, usedExactAlarm = canScheduleExactAlarms())
        }

        val activeMedicines = medicines.filter { !it.paused }
        if (activeMedicines.isEmpty()) {
            return ScheduledSlotSummary(scheduledCount = 0, usedExactAlarm = canScheduleExactAlarms())
        }

        // Compute the earliest upcoming trigger per unique HH:mm slot across active medicines
        val nextTriggerByTime = mutableMapOf<String, Pair<String, Long>>() // timeHHmm -> (dateKey, epochMs)

        for (med in activeMedicines) {
            val times = MedicineScheduleHelper.parseTimesCsv(med.scheduledTimesCsv)
            for (timeHHmm in times) {
                val trigger = MedicineScheduleHelper.computeNextTriggerSlot(
                    timeHHmm = timeHHmm,
                    startDateKey = med.startDateKey,
                    endDateKey = med.endDateKey,
                    nowMs = nowMs,
                    timeZone = timeZone
                ) ?: continue

                val existing = nextTriggerByTime[timeHHmm]
                if (existing == null || trigger.second < existing.second) {
                    nextTriggerByTime[timeHHmm] = trigger
                }
            }
        }

        val exactAllowed = canScheduleExactAlarms()
        val trackedCodes = mutableSetOf<String>()

        for ((timeHHmm, dateAndEpoch) in nextTriggerByTime) {
            val (dateKey, triggerAtMs) = dateAndEpoch
            val requestCode = requestCodeForTime(timeHHmm)
            val pendingIntent = buildAlarmPendingIntent(requestCode, dateKey, timeHHmm)

            try {
                if (exactAllowed) {
                    val showAppIntent = Intent(appContext, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(MainActivity.EXTRA_OPEN_MEDICINE_REMINDER, true)
                    }
                    val showPending = PendingIntent.getActivity(
                        appContext,
                        requestCode + 50000,
                        showAppIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    alarmManager.setAlarmClock(
                        AlarmManager.AlarmClockInfo(triggerAtMs, showPending),
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMs,
                        pendingIntent
                    )
                }
                trackedCodes.add(timeHHmm)
            } catch (e: SecurityException) {
                Log.w(TAG, "Exact alarm denied by OS for $timeHHmm, falling back to inexact: ${e.message}")
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    pendingIntent
                )
                trackedCodes.add(timeHHmm)
            }
        }

        saveTrackedSlots(trackedCodes)
        return ScheduledSlotSummary(
            scheduledCount = trackedCodes.size,
            usedExactAlarm = exactAllowed
        )
    }

    /**
     * Schedules a real one-shot snooze alarm via AlarmManager so "Remind Me Again" genuinely
     * re-triggers the full-screen medicine alarm even when the app is minimized or locked.
     * Uses a separate requestCode namespace so it never overwrites the regular daily schedule.
     */
    fun scheduleSnoozeAlarm(
        dateKey: String,
        timeHHmm: String,
        snoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val safeMinutes = snoozeMinutes.coerceIn(1, 60)
        val triggerAtMs = nowMs + safeMinutes * 60_000L
        val requestCode = snoozeRequestCodeForTime(timeHHmm)
        val pendingIntent = buildAlarmPendingIntent(
            requestCode = requestCode,
            dateKey = dateKey,
            timeHHmm = timeHHmm,
            isSnooze = true
        )
        val exactAllowed = canScheduleExactAlarms()
        try {
            if (exactAllowed) {
                val showAppIntent = Intent(appContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_OPEN_MEDICINE_REMINDER, true)
                }
                val showPending = PendingIntent.getActivity(
                    appContext,
                    requestCode + 50000,
                    showAppIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAtMs, showPending),
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    pendingIntent
                )
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact snooze alarm denied by OS, falling back to inexact: ${e.message}")
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMs,
                pendingIntent
            )
        }
        val snoozes = getTrackedSnoozeSlots().toMutableSet()
        snoozes.add(timeHHmm)
        saveTrackedSnoozeSlots(snoozes)
        return triggerAtMs
    }

    fun cancelSnoozeAlarm(timeHHmm: String) {
        val requestCode = snoozeRequestCodeForTime(timeHHmm)
        val intent = Intent(appContext, MedicineAlarmReceiver::class.java).apply {
            action = MedicineAlarmReceiver.ACTION_MEDICINE_ALARM
        }
        val pending = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
        val remaining = getTrackedSnoozeSlots().toMutableSet()
        remaining.remove(timeHHmm)
        saveTrackedSnoozeSlots(remaining)
    }

    fun cancelAllTrackedAlarms() {
        val tracked = getTrackedSlots()
        for (timeHHmm in tracked) {
            val requestCode = requestCodeForTime(timeHHmm)
            val intent = Intent(appContext, MedicineAlarmReceiver::class.java).apply {
                action = MedicineAlarmReceiver.ACTION_MEDICINE_ALARM
            }
            val pending = PendingIntent.getBroadcast(
                appContext,
                requestCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pending != null) {
                alarmManager.cancel(pending)
                pending.cancel()
            }
        }
        saveTrackedSlots(emptySet())

        val trackedSnoozes = getTrackedSnoozeSlots()
        for (timeHHmm in trackedSnoozes) {
            cancelSnoozeAlarm(timeHHmm)
        }
    }

    private fun buildAlarmPendingIntent(
        requestCode: Int,
        dateKey: String,
        timeHHmm: String,
        isSnooze: Boolean = false
    ): PendingIntent {
        val intent = Intent(appContext, MedicineAlarmReceiver::class.java).apply {
            action = MedicineAlarmReceiver.ACTION_MEDICINE_ALARM
            putExtra(MedicineAlarmReceiver.EXTRA_DATE_KEY, dateKey)
            putExtra(MedicineAlarmReceiver.EXTRA_TIME_HHMM, timeHHmm)
            putExtra(EXTRA_IS_SNOOZE, isSnooze)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun requestCodeForTime(timeHHmm: String): Int {
        val parsed = MedicineScheduleHelper.parseHHmm(timeHHmm) ?: return 70000
        return 70000 + parsed.first * 60 + parsed.second
    }

    private fun snoozeRequestCodeForTime(timeHHmm: String): Int {
        val parsed = MedicineScheduleHelper.parseHHmm(timeHHmm) ?: return 85000
        return 85000 + parsed.first * 60 + parsed.second
    }

    private fun prefs() =
        appContext.getSharedPreferences("elderguard_medicine_alarms", Context.MODE_PRIVATE)

    private fun getTrackedSlots(): Set<String> =
        prefs().getStringSet(KEY_TRACKED_TIMES, emptySet()) ?: emptySet()

    private fun saveTrackedSlots(times: Set<String>) {
        prefs().edit().putStringSet(KEY_TRACKED_TIMES, times).apply()
    }

    private fun getTrackedSnoozeSlots(): Set<String> =
        prefs().getStringSet(KEY_TRACKED_SNOOZES, emptySet()) ?: emptySet()

    private fun saveTrackedSnoozeSlots(times: Set<String>) {
        prefs().edit().putStringSet(KEY_TRACKED_SNOOZES, times).apply()
    }

    companion object {
        private const val TAG = "MedicineAlarmScheduler"
        private const val KEY_TRACKED_TIMES = "tracked_times"
        private const val KEY_TRACKED_SNOOZES = "tracked_snoozes"
        const val EXTRA_IS_SNOOZE = "extra_med_is_snooze"
        const val DEFAULT_SNOOZE_MINUTES = 5
    }
}
