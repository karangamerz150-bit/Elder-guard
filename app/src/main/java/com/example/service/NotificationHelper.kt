package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.CountdownCalculator
import com.example.domain.CountdownState
import com.example.domain.MedicineScheduleHelper
import com.example.receiver.EmergencyNotificationActionReceiver

class NotificationHelper(private val context: Context) {

    private val appContext = context.applicationContext
    private val manager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val brandLargeIcon: Bitmap? by lazy {
        runCatching {
            BitmapFactory.decodeResource(
                appContext.resources,
                R.drawable.img_elderguard_shield_1795802995904
            )
        }.getOrNull()
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val monitoringChannel = NotificationChannel(
            CHANNEL_MONITORING,
            appContext.getString(R.string.channel_monitoring_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = appContext.getString(R.string.channel_monitoring_desc)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val emergencyChannel = NotificationChannel(
            CHANNEL_EMERGENCY,
            appContext.getString(R.string.channel_emergency_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = appContext.getString(R.string.channel_emergency_desc)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 600L, 400L, 600L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        }

        val statusChannel = NotificationChannel(
            CHANNEL_SYSTEM_STATUS,
            appContext.getString(R.string.channel_status_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = appContext.getString(R.string.channel_status_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val medicineChannel = NotificationChannel(
            CHANNEL_MEDICINE,
            appContext.getString(R.string.channel_medicine_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = appContext.getString(R.string.channel_medicine_desc)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 450L, 250L, 450L, 250L, 450L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        }

        manager.createNotificationChannel(monitoringChannel)
        manager.createNotificationChannel(emergencyChannel)
        manager.createNotificationChannel(statusChannel)
        manager.createNotificationChannel(medicineChannel)
    }

    fun buildMonitoringNotification(
        fallDetectionEnabled: Boolean,
        gyroActive: Boolean = false,
        gravityActive: Boolean = false,
        linearAccelActive: Boolean = false,
        sensorError: String? = null
    ): Notification {
        ensureChannels()
        val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            appContext,
            1001,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val activeSensors = buildList {
            add("Accelerometer")
            if (gyroActive) add("Gyroscope")
            if (gravityActive) add("Gravity")
            if (linearAccelActive) add("Linear Accel")
        }.joinToString(" + ")

        val title = when {
            sensorError != null -> "ElderGuard — Sensor Attention Needed"
            fallDetectionEnabled -> "ElderGuard Fall Monitoring Active"
            else -> "ElderGuard Background Standby"
        }
        val content = when {
            sensorError != null -> sensorError
            fallDetectionEnabled ->
                "Watching $activeSensors & Live GPS in the background. Tap to open ElderGuard."
            else -> "Background service running. Automatic fall detection is currently OFF."
        }

        return NotificationCompat.Builder(appContext, CHANNEL_MONITORING)
            .setSmallIcon(R.drawable.ic_elderguard_notification)
            .setLargeIcon(brandLargeIcon)
            .setColor(BRAND_NAVY_COLOR)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPending)
            .build()
    }

    fun buildEmergencyCountdownNotification(state: CountdownState): Notification {
        ensureChannels()
        val fullScreenIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_EMERGENCY, true)
        }
        val fullScreenPending = PendingIntent.getActivity(
            appContext,
            2001,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val okIntent = Intent(appContext, EmergencyNotificationActionReceiver::class.java).apply {
            action = EmergencyNotificationActionReceiver.ACTION_I_AM_OK
            putExtra(EmergencyNotificationActionReceiver.EXTRA_INCIDENT_ID, state.incidentId)
        }
        val okPending = PendingIntent.getBroadcast(
            appContext,
            2002,
            okIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sosIntent = Intent(appContext, EmergencyNotificationActionReceiver::class.java).apply {
            action = EmergencyNotificationActionReceiver.ACTION_SEND_SOS_NOW
            putExtra(EmergencyNotificationActionReceiver.EXTRA_INCIDENT_ID, state.incidentId)
        }
        val sosPending = PendingIntent.getBroadcast(
            appContext,
            2003,
            sosIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val timeText = CountdownCalculator.formatMmSs(state.remainingSeconds)
        val title = "POSSIBLE FALL DETECTED — $timeText"
        val body =
            "Are you okay? Estimated direction: ${state.fallDirection.displayLabel}. " +
                "If you do not respond, ElderGuard will alert your emergency contacts."

        return NotificationCompat.Builder(appContext, CHANNEL_EMERGENCY)
            .setSmallIcon(R.drawable.ic_elderguard_notification)
            .setLargeIcon(brandLargeIcon)
            .setColor(EMERGENCY_CRIMSON_COLOR)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPending)
            .setFullScreenIntent(fullScreenPending, true)
            .addAction(0, appContext.getString(R.string.emergency_button_ok), okPending)
            .addAction(0, appContext.getString(R.string.emergency_button_sos_now), sosPending)
            .build()
    }

    fun buildMedicineReminderNotification(
        group: com.example.domain.ActiveMedicineReminderGroup
    ): Notification {
        ensureChannels()
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_MEDICINE_REMINDER, true)
        }
        val fullScreenPending = PendingIntent.getActivity(
            appContext,
            3001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val unacked = group.unacknowledgedDoses
        val namesList = unacked.joinToString(", ") { it.medicineName }
        val displayTime12Hour = MedicineScheduleHelper.formatTime12Hour(group.scheduledTimeHHmm)
        val title = if (unacked.size > 1) {
            "Medication Care ($displayTime12Hour) — ${unacked.size} Medicines"
        } else {
            "Medication Care ($displayTime12Hour)"
        }
        val body = "Please take your scheduled medicine: $namesList. Tap 'Medicine Taken' or 'Remind Me Again'."

        val ackActionIntent = Intent(appContext, EmergencyNotificationActionReceiver::class.java).apply {
            action = EmergencyNotificationActionReceiver.ACTION_MEDICINE_ACK_GROUP
            putExtra(EmergencyNotificationActionReceiver.EXTRA_MED_DATE_KEY, group.scheduledDateKey)
            putExtra(EmergencyNotificationActionReceiver.EXTRA_MED_TIME_HHMM, group.scheduledTimeHHmm)
        }
        val ackActionPending = PendingIntent.getBroadcast(
            appContext,
            3002,
            ackActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeActionIntent = Intent(appContext, EmergencyNotificationActionReceiver::class.java).apply {
            action = EmergencyNotificationActionReceiver.ACTION_MEDICINE_SNOOZE
            putExtra(EmergencyNotificationActionReceiver.EXTRA_MED_DATE_KEY, group.scheduledDateKey)
            putExtra(EmergencyNotificationActionReceiver.EXTRA_MED_TIME_HHMM, group.scheduledTimeHHmm)
        }
        val snoozeActionPending = PendingIntent.getBroadcast(
            appContext,
            3003,
            snoozeActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val buttonLabel = if (unacked.size > 1) {
            appContext.getString(R.string.medicine_button_ok_all)
        } else {
            appContext.getString(R.string.medicine_button_ok_single)
        }

        return NotificationCompat.Builder(appContext, CHANNEL_MEDICINE)
            .setSmallIcon(R.drawable.ic_elderguard_notification)
            .setLargeIcon(brandLargeIcon)
            .setColor(BRAND_NAVY_COLOR)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPending)
            .setFullScreenIntent(fullScreenPending, true)
            .addAction(0, buttonLabel, ackActionPending)
            .addAction(0, appContext.getString(R.string.medicine_button_remind_again), snoozeActionPending)
            .build()
    }

    fun showEmergencyNotification(state: CountdownState) {
        try {
            manager.notify(NOTIFICATION_ID_EMERGENCY, buildEmergencyCountdownNotification(state))
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS denied on Android 13+; UI still reflects ServiceStateHolder
        }
    }

    fun cancelEmergencyNotification() {
        manager.cancel(NOTIFICATION_ID_EMERGENCY)
    }

    fun showMedicineReminderNotification(group: com.example.domain.ActiveMedicineReminderGroup) {
        try {
            manager.notify(NOTIFICATION_ID_MEDICINE, buildMedicineReminderNotification(group))
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS denied on Android 13+; UI still reflects ServiceStateHolder
        }
    }

    fun cancelMedicineReminderNotification() {
        manager.cancel(NOTIFICATION_ID_MEDICINE)
    }

    fun showSystemNotice(title: String, body: String, notificationId: Int = NOTIFICATION_ID_REBOOT) {
        ensureChannels()
        val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            appContext,
            notificationId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_SYSTEM_STATUS)
            .setSmallIcon(R.drawable.ic_elderguard_notification)
            .setLargeIcon(brandLargeIcon)
            .setColor(BRAND_NAVY_COLOR)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        try {
            manager.notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Ignore when notification permission denied
        }
    }

    companion object {
        private const val BRAND_NAVY_COLOR = 0xFF0B1F3A.toInt()
        private const val EMERGENCY_CRIMSON_COLOR = 0xFFC62828.toInt()

        const val CHANNEL_MONITORING = "elderguard_monitoring_channel"
        const val CHANNEL_EMERGENCY = "elderguard_emergency_channel"
        const val CHANNEL_SYSTEM_STATUS = "elderguard_system_status_channel"
        const val CHANNEL_MEDICINE = "elderguard_medicine_channel"

        const val NOTIFICATION_ID_MONITORING = 4101
        const val NOTIFICATION_ID_EMERGENCY = 4102
        const val NOTIFICATION_ID_REBOOT = 4103
        const val NOTIFICATION_ID_MEDICINE = 4104
    }
}
