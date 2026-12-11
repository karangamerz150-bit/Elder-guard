package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.service.FallMonitoringService
import com.example.service.MedicineReminderService

class EmergencyNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val incidentId = intent.getStringExtra(EXTRA_INCIDENT_ID)

        when (action) {
            ACTION_I_AM_OK -> {
                FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_CONFIRM_OK) {
                    if (incidentId != null) putExtra(FallMonitoringService.EXTRA_INCIDENT_ID, incidentId)
                }
            }
            ACTION_SEND_SOS_NOW -> {
                FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_SEND_SOS_NOW) {
                    if (incidentId != null) putExtra(FallMonitoringService.EXTRA_INCIDENT_ID, incidentId)
                }
            }
            ACTION_MEDICINE_ACK_GROUP -> {
                val dateKey = intent.getStringExtra(EXTRA_MED_DATE_KEY)
                val timeHHmm = intent.getStringExtra(EXTRA_MED_TIME_HHMM)
                MedicineReminderService.sendCommand(
                    context = context,
                    action = MedicineReminderService.ACTION_ACK_GROUP
                ) {
                    if (dateKey != null) putExtra(MedicineReminderService.EXTRA_DATE_KEY, dateKey)
                    if (timeHHmm != null) putExtra(MedicineReminderService.EXTRA_TIME_HHMM, timeHHmm)
                }
            }
            ACTION_MEDICINE_SNOOZE -> {
                val dateKey = intent.getStringExtra(EXTRA_MED_DATE_KEY)
                val timeHHmm = intent.getStringExtra(EXTRA_MED_TIME_HHMM)
                MedicineReminderService.sendCommand(
                    context = context,
                    action = MedicineReminderService.ACTION_SNOOZE_SLOT
                ) {
                    if (dateKey != null) putExtra(MedicineReminderService.EXTRA_DATE_KEY, dateKey)
                    if (timeHHmm != null) putExtra(MedicineReminderService.EXTRA_TIME_HHMM, timeHHmm)
                }
            }
        }
    }

    companion object {
        const val ACTION_I_AM_OK = "com.example.action.NOTIF_I_AM_OK"
        const val ACTION_SEND_SOS_NOW = "com.example.action.NOTIF_SEND_SOS_NOW"
        const val ACTION_MEDICINE_ACK_GROUP = "com.example.action.NOTIF_MEDICINE_ACK_GROUP"
        const val ACTION_MEDICINE_SNOOZE = "com.example.action.NOTIF_MEDICINE_SNOOZE"
        const val EXTRA_INCIDENT_ID = "notif_incident_id"
        const val EXTRA_MED_DATE_KEY = "notif_med_date_key"
        const val EXTRA_MED_TIME_HHMM = "notif_med_time_hhmm"
    }
}
