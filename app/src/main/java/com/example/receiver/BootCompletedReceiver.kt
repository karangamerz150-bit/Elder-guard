package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.ElderGuardApp
import com.example.service.FallMonitoringService
import com.example.service.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restores previously enabled background fall monitoring after device reboot or app update,
 * subject to Android OS background foreground-service restrictions. Notifies the user clearly
 * if manual reopening is required.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? ElderGuardApp ?: return@launch
                val settings = app.container.settingsDataStore.getCurrentSettings()
                val activeIncident = app.container.dao.getActiveCountdownIncident()

                // 1. Always restore offline medicine reminder alarms after reboot / app update
                try {
                    val allMedicines = app.container.dao.getAllMedicines()
                    app.container.medicineAlarmScheduler.rescheduleAllActiveMedicines(
                        medicines = allMedicines,
                        remindersEnabled = settings.medicineRemindersEnabled
                    )
                    val activeMedLogs = app.container.dao.getActiveReminderDoseLogs()
                    if (activeMedLogs.isNotEmpty() && settings.medicineRemindersEnabled) {
                        com.example.service.MedicineReminderService.sendCommand(
                            context = context.applicationContext,
                            action = com.example.service.MedicineReminderService.ACTION_RECOVER_ACTIVE,
                            foreground = true
                        )
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Medicine alarm reschedule after $action warning: ${e.message}")
                }

                // 2. Restore background fall monitoring if previously enabled
                if (settings.monitoringEnabled || activeIncident != null) {
                    try {
                        val serviceIntent = Intent(
                            context.applicationContext,
                            FallMonitoringService::class.java
                        ).apply {
                            this.action = FallMonitoringService.ACTION_RECOVER_STATE
                        }
                        ContextCompat.startForegroundService(context.applicationContext, serviceIntent)
                        app.container.settingsDataStore.setRebootManualActionNeeded(false)
                        Log.i(TAG, "Successfully requested FallMonitoringService restart after $action")
                    } catch (e: Exception) {
                        // Android 14/15+ OEM or FGS boot restriction blocked automatic start -> notify user honestly
                        Log.w(TAG, "OS restricted automatic FGS start after reboot: ${e.message}")
                        app.container.settingsDataStore.setRebootManualActionNeeded(true)
                        app.container.notificationHelper.showSystemNotice(
                            title = "Tap to Resume ElderGuard Monitoring",
                            body = "Your phone restarted. Android requires you to open ElderGuard once to resume background fall monitoring.",
                            notificationId = NotificationHelper.NOTIFICATION_ID_REBOOT
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootCompletedReceiver"
    }
}
