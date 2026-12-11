package com.example.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.ElderGuardApp
import com.example.MainActivity
import com.example.data.local.MedicineDoseLogEntity
import com.example.domain.ActiveMedicineDoseUi
import com.example.domain.ActiveMedicineReminderGroup
import com.example.domain.MedicineDoseStatus
import com.example.domain.MedicineScheduleHelper
import com.example.hardware.MedicineVoiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Dedicated Foreground Service for offline audible spoken medicine reminders.
 *
 * Key guarantees:
 * - Works completely offline without internet or cloud dependency.
 * - Announces the exact user-entered medicine name(s) via Android TextToSpeech repeatedly until
 *   explicitly acknowledged by the elder (or safety timeout marks unacknowledged doses NOT_ACKNOWLEDGED).
 * - Never automatically marks any medicine as taken when triggered or timed out.
 * - When multiple medicines are due at the same time:
 *     - Individual acknowledgement marks ONLY that specific medicine as ACKNOWLEDGED and continues
 *       announcing remaining unacknowledged medicines in the group.
 *     - Combined group acknowledgement ("I TOOK ALL THESE MEDICINES") marks ONLY the medicines in
 *       the active slot group as ACKNOWLEDGED.
 */
class MedicineReminderService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var appContainer: ElderGuardApp.AppContainer
    private lateinit var voiceController: MedicineVoiceController

    private var announcementLoopJob: Job? = null
    private var activeDateKey: String? = null
    private var activeTimeHHmm: String? = null

    override fun onCreate() {
        super.onCreate()
        appContainer = (application as ElderGuardApp).container
        voiceController = MedicineVoiceController(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_RECOVER_ACTIVE

        when (action) {
            ACTION_TRIGGER_SLOT -> {
                val dateKey = intent?.getStringExtra(EXTRA_DATE_KEY)
                    ?.takeIf { it.isNotBlank() }
                    ?: MedicineScheduleHelper.todayDateKey()
                val timeHHmm = intent?.getStringExtra(EXTRA_TIME_HHMM)
                    ?.takeIf { it.isNotBlank() }
                // Immediately satisfy Android's startForegroundService() contract before async work
                promoteInitialForegroundSafely(dateKey, timeHHmm ?: "08:00")
                if (timeHHmm != null) {
                    serviceScope.launch { triggerSlot(dateKey, timeHHmm) }
                } else {
                    stopServiceCleanly()
                }
            }

            ACTION_ACK_SINGLE_DOSE -> {
                val doseLogId = intent?.getStringExtra(EXTRA_DOSE_LOG_ID)
                if (!doseLogId.isNullOrBlank()) {
                    serviceScope.launch { acknowledgeSingleDose(doseLogId) }
                }
            }

            ACTION_ACK_GROUP -> {
                val dateKey = intent?.getStringExtra(EXTRA_DATE_KEY) ?: activeDateKey
                val timeHHmm = intent?.getStringExtra(EXTRA_TIME_HHMM) ?: activeTimeHHmm
                if (!dateKey.isNullOrBlank() && !timeHHmm.isNullOrBlank()) {
                    serviceScope.launch { acknowledgeSlotGroup(dateKey, timeHHmm) }
                } else {
                    finishReminderSession()
                }
            }

            ACTION_SNOOZE_SLOT -> {
                val dateKey = intent?.getStringExtra(EXTRA_DATE_KEY) ?: activeDateKey
                val timeHHmm = intent?.getStringExtra(EXTRA_TIME_HHMM) ?: activeTimeHHmm
                val snoozeMinutes = intent?.getIntExtra(
                    EXTRA_SNOOZE_MINUTES,
                    MedicineAlarmScheduler.DEFAULT_SNOOZE_MINUTES
                ) ?: MedicineAlarmScheduler.DEFAULT_SNOOZE_MINUTES
                if (!dateKey.isNullOrBlank() && !timeHHmm.isNullOrBlank()) {
                    serviceScope.launch { snoozeSlotGroup(dateKey, timeHHmm, snoozeMinutes) }
                } else {
                    finishReminderSession()
                }
            }

            ACTION_DISMISS_UNACKNOWLEDGED -> {
                val dateKey = intent?.getStringExtra(EXTRA_DATE_KEY) ?: activeDateKey
                val timeHHmm = intent?.getStringExtra(EXTRA_TIME_HHMM) ?: activeTimeHHmm
                if (!dateKey.isNullOrBlank() && !timeHHmm.isNullOrBlank()) {
                    serviceScope.launch { dismissRemainingUnacknowledged(dateKey, timeHHmm) }
                } else {
                    finishReminderSession()
                }
            }

            ACTION_RECOVER_ACTIVE -> {
                promoteInitialForegroundSafely(MedicineScheduleHelper.todayDateKey(), "08:00")
                serviceScope.launch { recoverActiveReminders() }
            }

            ACTION_TEST_VOICE -> {
                val medName = intent?.getStringExtra(EXTRA_TEST_MEDICINE_NAME)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Sample Medicine"
                serviceScope.launch { playOneShotTestVoice(medName) }
            }
        }
        return START_STICKY
    }

    private suspend fun triggerSlot(dateKey: String, timeHHmm: String) {
        val settings = appContainer.settingsDataStore.getCurrentSettings()
        if (!settings.medicineRemindersEnabled) {
            rescheduleNextAlarms()
            stopServiceCleanly()
            return
        }

        val allMeds = appContainer.dao.getAllMedicines()
        val dueMeds = allMeds.filter { med ->
            !med.paused &&
                MedicineScheduleHelper.isMedicineActiveOnDate(med.startDateKey, med.endDateKey, dateKey) &&
                MedicineScheduleHelper.parseTimesCsv(med.scheduledTimesCsv).contains(timeHHmm)
        }

        // Always reschedule upcoming alarms right away so tomorrow's dose is guaranteed scheduled
        appContainer.medicineAlarmScheduler.rescheduleAllActiveMedicines(
            medicines = allMeds,
            remindersEnabled = settings.medicineRemindersEnabled
        )

        if (dueMeds.isEmpty()) {
            stopServiceCleanly()
            return
        }

        val nowMs = System.currentTimeMillis()
        val scheduledEpochMs = MedicineScheduleHelper.toEpochMs(dateKey, timeHHmm) ?: nowMs

        // Create or activate dose logs — NEVER mark ACKNOWLEDGED automatically
        for (med in dueMeds) {
            val doseId = MedicineScheduleHelper.doseLogId(med.id, dateKey, timeHHmm)
            val existingSlotLogs = appContainer.dao.getDoseLogsBySlot(dateKey, timeHHmm)
            val existing = existingSlotLogs.firstOrNull { it.id == doseId }
            if (existing == null) {
                appContainer.dao.upsertDoseLog(
                    MedicineDoseLogEntity(
                        id = doseId,
                        medicineId = med.id,
                        medicineName = med.name,
                        scheduledDateKey = dateKey,
                        scheduledTimeHHmm = timeHHmm,
                        scheduledEpochMs = scheduledEpochMs,
                        instructions = med.instructions,
                        status = MedicineDoseStatus.REMINDER_ACTIVE.name,
                        acknowledgedAtMs = null,
                        reminderRepeatCount = 0,
                        updatedAtMs = nowMs
                    )
                )
            } else if (existing.status != MedicineDoseStatus.ACKNOWLEDGED.name) {
                appContainer.dao.updateDoseStatus(
                    doseLogId = doseId,
                    status = MedicineDoseStatus.REMINDER_ACTIVE.name,
                    nowMs = nowMs
                )
            }
        }

        startOrRefreshSlotSession(dateKey, timeHHmm)
    }

    private suspend fun recoverActiveReminders() {
        val activeLogs = appContainer.dao.getActiveReminderDoseLogs()
        if (activeLogs.isEmpty()) {
            ServiceStateHolder.updateActiveMedicineReminder(null)
            stopServiceCleanly()
            return
        }
        val first = activeLogs.first()
        startOrRefreshSlotSession(first.scheduledDateKey, first.scheduledTimeHHmm)
    }

    private suspend fun startOrRefreshSlotSession(dateKey: String, timeHHmm: String) {
        val logs = appContainer.dao.getDoseLogsBySlot(dateKey, timeHHmm)
        val unacked = logs.filter { it.status != MedicineDoseStatus.ACKNOWLEDGED.name }

        if (unacked.isEmpty()) {
            finishReminderSession()
            return
        }

        activeDateKey = dateKey
        activeTimeHHmm = timeHHmm

        val group = buildGroupUi(dateKey, timeHHmm, logs)
        ServiceStateHolder.updateActiveMedicineReminder(group)
        promoteForeground(group)
        runCatching {
            val openMedIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(MainActivity.EXTRA_OPEN_MEDICINE_REMINDER, true)
            }
            startActivity(openMedIntent)
        }

        // Start repeating audible TTS loop until all medicines in this group are acknowledged
        announcementLoopJob?.cancel()
        announcementLoopJob = serviceScope.launch {
            val startedAtMs = System.currentTimeMillis()
            var repeatCount = 0
            while (isActive) {
                val latestLogs = appContainer.dao.getDoseLogsBySlot(dateKey, timeHHmm)
                val remaining = latestLogs.filter { it.status == MedicineDoseStatus.REMINDER_ACTIVE.name }
                if (remaining.isEmpty()) {
                    finishReminderSession()
                    break
                }

                // Safety ceiling: stop repeating after 30 minutes and mark remaining NOT_ACKNOWLEDGED
                if (System.currentTimeMillis() - startedAtMs >= MAX_REPEAT_DURATION_MS) {
                    val nowMs = System.currentTimeMillis()
                    appContainer.dao.markSlotRemainingNotAcknowledged(dateKey, timeHHmm, nowMs)
                    finishReminderSession()
                    break
                }

                // Do not talk over an active Fall Emergency countdown
                val fallEmergencyActive = ServiceStateHolder.countdownState.value != null
                if (!fallEmergencyActive) {
                    val settings = appContainer.settingsDataStore.getCurrentSettings()
                    val spoken = MedicineScheduleHelper.buildSpokenAnnouncement(
                        remaining.map { it.medicineName }
                    )
                    if (spoken.isNotBlank()) {
                        voiceController.announce(
                            spokenText = spoken,
                            playChime = settings.alarmSoundEnabled,
                            vibrate = settings.vibrationEnabled
                        )
                    }
                    repeatCount += 1
                    val nowMs = System.currentTimeMillis()
                    remaining.forEach { appContainer.dao.incrementDoseRepeatCount(it.id, nowMs) }
                    val updatedLogs = appContainer.dao.getDoseLogsBySlot(dateKey, timeHHmm)
                    val refreshedGroup = buildGroupUi(dateKey, timeHHmm, updatedLogs, repeatCount)
                    ServiceStateHolder.updateActiveMedicineReminder(refreshedGroup)
                    appContainer.notificationHelper.showMedicineReminderNotification(refreshedGroup)
                }

                delay(REPEAT_INTERVAL_MS)
            }
        }
    }

    private suspend fun acknowledgeSingleDose(doseLogId: String) {
        val nowMs = System.currentTimeMillis()
        // Marks ONLY this exact dose as ACKNOWLEDGED
        appContainer.dao.acknowledgeDose(doseLogId, nowMs)

        val dateKey = activeDateKey
        val timeHHmm = activeTimeHHmm
        if (dateKey != null && timeHHmm != null) {
            val logs = appContainer.dao.getDoseLogsBySlot(dateKey, timeHHmm)
            val remaining = logs.filter { it.status == MedicineDoseStatus.REMINDER_ACTIVE.name }
            if (remaining.isEmpty()) {
                finishReminderSession()
            } else {
                // Immediately refresh UI & notification; voice loop continues for remaining unacknowledged doses
                val updatedGroup = buildGroupUi(dateKey, timeHHmm, logs)
                ServiceStateHolder.updateActiveMedicineReminder(updatedGroup)
                appContainer.notificationHelper.showMedicineReminderNotification(updatedGroup)
            }
        }
    }

    private suspend fun acknowledgeSlotGroup(dateKey: String, timeHHmm: String) {
        val nowMs = System.currentTimeMillis()
        // Marks ONLY unacknowledged doses in this exact (dateKey, timeHHmm) group
        appContainer.dao.acknowledgeSlotGroup(dateKey, timeHHmm, nowMs)
        appContainer.medicineAlarmScheduler.cancelSnoozeAlarm(timeHHmm)
        finishReminderSession()
    }

    private suspend fun snoozeSlotGroup(dateKey: String, timeHHmm: String, snoozeMinutes: Int) {
        val nowMs = System.currentTimeMillis()
        val logs = appContainer.dao.getDoseLogsBySlot(dateKey, timeHHmm)
        val unacked = logs.filter { it.status != MedicineDoseStatus.ACKNOWLEDGED.name }
        for (dose in unacked) {
            // Keep dose pending (UPCOMING) — NEVER falsely mark as taken
            appContainer.dao.updateDoseStatus(
                doseLogId = dose.id,
                status = MedicineDoseStatus.UPCOMING.name,
                nowMs = nowMs
            )
        }
        if (unacked.isNotEmpty()) {
            appContainer.medicineAlarmScheduler.scheduleSnoozeAlarm(
                dateKey = dateKey,
                timeHHmm = timeHHmm,
                snoozeMinutes = snoozeMinutes,
                nowMs = nowMs
            )
            val names = unacked.joinToString(", ") { it.medicineName }
            appContainer.notificationHelper.showSystemNotice(
                title = "Medication Care Snoozed",
                body = "ElderGuard will remind you again in $snoozeMinutes minutes for: $names.",
                notificationId = NotificationHelper.NOTIFICATION_ID_REBOOT
            )
        }
        finishReminderSession()
    }

    private suspend fun dismissRemainingUnacknowledged(dateKey: String, timeHHmm: String) {
        val nowMs = System.currentTimeMillis()
        // Explicitly marks remaining doses NOT_ACKNOWLEDGED — never falsely marks them taken
        appContainer.dao.markSlotRemainingNotAcknowledged(dateKey, timeHHmm, nowMs)
        appContainer.medicineAlarmScheduler.cancelSnoozeAlarm(timeHHmm)
        finishReminderSession()
    }

    private suspend fun playOneShotTestVoice(medicineName: String) {
        val settings = appContainer.settingsDataStore.getCurrentSettings()
        val spoken = MedicineScheduleHelper.buildSpokenAnnouncement(listOf(medicineName))
        voiceController.announce(
            spokenText = spoken,
            playChime = settings.alarmSoundEnabled,
            vibrate = settings.vibrationEnabled
        )
        // If no real reminder is active, keep service alive briefly for TTS playback then stop cleanly
        if (ServiceStateHolder.activeMedicineReminder.value == null) {
            delay(8_000L)
            if (ServiceStateHolder.activeMedicineReminder.value == null) {
                voiceController.stopAll()
                stopSelf()
            }
        }
    }

    private fun buildGroupUi(
        dateKey: String,
        timeHHmm: String,
        logs: List<MedicineDoseLogEntity>,
        repeatCount: Int = logs.maxOfOrNull { it.reminderRepeatCount } ?: 0
    ): ActiveMedicineReminderGroup {
        val doseUis = logs.map { log ->
            ActiveMedicineDoseUi(
                doseLogId = log.id,
                medicineId = log.medicineId,
                medicineName = log.medicineName,
                scheduledTimeHHmm = log.scheduledTimeHHmm,
                instructions = log.instructions,
                status = MedicineDoseStatus.fromNameSafe(log.status),
                acknowledgedAtMs = log.acknowledgedAtMs
            )
        }
        return ActiveMedicineReminderGroup(
            slotKey = MedicineScheduleHelper.slotKey(dateKey, timeHHmm),
            scheduledDateKey = dateKey,
            scheduledTimeHHmm = timeHHmm,
            doses = doseUis,
            repeatCount = repeatCount
        )
    }

    private fun promoteInitialForegroundSafely(dateKey: String, timeHHmm: String) {
        val placeholderGroup = ActiveMedicineReminderGroup(
            slotKey = MedicineScheduleHelper.slotKey(dateKey, timeHHmm),
            scheduledDateKey = dateKey,
            scheduledTimeHHmm = timeHHmm,
            doses = listOf(
                ActiveMedicineDoseUi(
                    doseLogId = "pending",
                    medicineId = "pending",
                    medicineName = "Scheduled Medicine",
                    scheduledTimeHHmm = timeHHmm,
                    instructions = "",
                    status = MedicineDoseStatus.REMINDER_ACTIVE,
                    acknowledgedAtMs = null
                )
            ),
            repeatCount = 0
        )
        promoteForeground(placeholderGroup)
    }

    private fun promoteForeground(group: ActiveMedicineReminderGroup) {
        val notification = appContainer.notificationHelper.buildMedicineReminderNotification(group)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NotificationHelper.NOTIFICATION_ID_MEDICINE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NotificationHelper.NOTIFICATION_ID_MEDICINE, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "startForeground for MedicineReminderService failed: ${e.message}")
            appContainer.notificationHelper.showMedicineReminderNotification(group)
        }
    }

    private suspend fun rescheduleNextAlarms() {
        val settings = appContainer.settingsDataStore.getCurrentSettings()
        val meds = appContainer.dao.getAllMedicines()
        appContainer.medicineAlarmScheduler.rescheduleAllActiveMedicines(
            medicines = meds,
            remindersEnabled = settings.medicineRemindersEnabled
        )
    }

    private fun stopServiceCleanly() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    private fun finishReminderSession() {
        announcementLoopJob?.cancel()
        announcementLoopJob = null
        voiceController.stopAll()
        activeDateKey = null
        activeTimeHHmm = null
        ServiceStateHolder.updateActiveMedicineReminder(null)
        appContainer.notificationHelper.cancelMedicineReminderNotification()
        stopServiceCleanly()
    }

    override fun onDestroy() {
        announcementLoopJob?.cancel()
        voiceController.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MedicineReminderService"
        private const val REPEAT_INTERVAL_MS = 22_000L
        private const val MAX_REPEAT_DURATION_MS = 30 * 60 * 1000L

        const val ACTION_TRIGGER_SLOT = "com.example.medicine.ACTION_TRIGGER_SLOT"
        const val ACTION_ACK_SINGLE_DOSE = "com.example.medicine.ACTION_ACK_SINGLE_DOSE"
        const val ACTION_ACK_GROUP = "com.example.medicine.ACTION_ACK_GROUP"
        const val ACTION_SNOOZE_SLOT = "com.example.medicine.ACTION_SNOOZE_SLOT"
        const val ACTION_DISMISS_UNACKNOWLEDGED = "com.example.medicine.ACTION_DISMISS_UNACKNOWLEDGED"
        const val ACTION_RECOVER_ACTIVE = "com.example.medicine.ACTION_RECOVER_ACTIVE"
        const val ACTION_TEST_VOICE = "com.example.medicine.ACTION_TEST_VOICE"

        const val EXTRA_DATE_KEY = "extra_med_date_key"
        const val EXTRA_TIME_HHMM = "extra_med_time_hhmm"
        const val EXTRA_DOSE_LOG_ID = "extra_med_dose_log_id"
        const val EXTRA_SNOOZE_MINUTES = "extra_med_snooze_minutes"
        const val EXTRA_TEST_MEDICINE_NAME = "extra_med_test_name"

        fun sendCommand(
            context: Context,
            action: String,
            foreground: Boolean = false,
            extras: Intent.() -> Unit = {}
        ) {
            val intent = Intent(context.applicationContext, MedicineReminderService::class.java).apply {
                this.action = action
                extras()
            }
            if (foreground) {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            } else {
                try {
                    context.applicationContext.startService(intent)
                } catch (_: IllegalStateException) {
                    ContextCompat.startForegroundService(context.applicationContext, intent)
                }
            }
        }
    }
}
