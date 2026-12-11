package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.service.FallMonitoringService

/**
 * AlarmManager watchdog invoked when a persisted 120-second countdown reaches its deadline,
 * ensuring pending emergency alerts recover even if Android interrupted the process mid-countdown.
 */
class CountdownRecoveryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_CHECK_COUNTDOWN) return
        val incidentId = intent.getStringExtra(FallMonitoringService.EXTRA_INCIDENT_ID)
        Log.i(TAG, "Countdown recovery watchdog triggered for incident=$incidentId")
        try {
            val serviceIntent = Intent(context.applicationContext, FallMonitoringService::class.java).apply {
                action = FallMonitoringService.ACTION_RECOVER_STATE
                if (incidentId != null) {
                    putExtra(FallMonitoringService.EXTRA_INCIDENT_ID, incidentId)
                }
            }
            ContextCompat.startForegroundService(context.applicationContext, serviceIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Unable to launch recovery service from watchdog: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "CountdownRecoveryRx"
        const val ACTION_CHECK_COUNTDOWN = "com.example.action.CHECK_COUNTDOWN_RECOVERY"
    }
}
