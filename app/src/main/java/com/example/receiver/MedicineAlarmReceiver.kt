package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.domain.MedicineScheduleHelper
import com.example.service.MedicineReminderService

/**
 * Triggered offline by Android AlarmManager when a scheduled medicine time arrives.
 * Delegates immediately to [MedicineReminderService] so TTS voice announcements continue
 * reliably even when the screen is off or the app is closed.
 */
class MedicineAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != ACTION_MEDICINE_ALARM) return

        val dateKey = intent.getStringExtra(EXTRA_DATE_KEY)
            ?.takeIf { it.isNotBlank() }
            ?: MedicineScheduleHelper.todayDateKey()
        val timeHHmm = intent.getStringExtra(EXTRA_TIME_HHMM)
            ?.takeIf { it.isNotBlank() }
            ?: return

        val serviceIntent = Intent(context.applicationContext, MedicineReminderService::class.java).apply {
            this.action = MedicineReminderService.ACTION_TRIGGER_SLOT
            putExtra(MedicineReminderService.EXTRA_DATE_KEY, dateKey)
            putExtra(MedicineReminderService.EXTRA_TIME_HHMM, timeHHmm)
        }
        try {
            ContextCompat.startForegroundService(context.applicationContext, serviceIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start MedicineReminderService for $dateKey $timeHHmm: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "MedicineAlarmReceiver"
        const val ACTION_MEDICINE_ALARM = "com.example.action.MEDICINE_ALARM_TRIGGER"
        const val EXTRA_DATE_KEY = "med_date_key"
        const val EXTRA_TIME_HHMM = "med_time_hhmm"
    }
}
