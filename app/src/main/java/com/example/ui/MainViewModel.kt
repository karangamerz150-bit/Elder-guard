package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ElderGuardApp
import com.example.data.cloud.CloudSyncRepository
import com.example.data.local.ElderGuardDao
import com.example.data.local.ElderGuardSettings
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.EmergencyIncidentEntity
import com.example.data.local.EmergencyRecipientAckEntity
import com.example.data.local.MedicineDoseLogEntity
import com.example.data.local.MedicineEntity
import com.example.data.local.SettingsDataStore
import com.example.domain.ActiveMedicineReminderGroup
import com.example.domain.BatterySnapshot
import com.example.domain.CountdownState
import com.example.domain.FallDirection
import com.example.domain.MedicineDoseStatus
import com.example.domain.MedicineScheduleHelper
import com.example.domain.MonitoringHealthState
import com.example.domain.MonitoringStatusSnapshot
import com.example.domain.PermissionStatusSnapshot
import com.example.domain.PhoneValidator
import com.example.domain.SensitivityPreset
import com.example.domain.SensorDiagnosticsSnapshot
import com.example.hardware.BatteryMonitor
import com.example.hardware.DeviceReadinessChecker
import com.example.hardware.LocationFetchResult
import com.example.hardware.LocationTracker
import com.example.service.FallMonitoringService
import com.example.service.MedicineAlarmScheduler
import com.example.service.MedicineReminderService
import com.example.service.ServiceStateHolder
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

sealed interface AppInitState {
    data class Initializing(val step: String) : AppInitState
    data object Ready : AppInitState
    data class Error(val message: String) : AppInitState
}

class MainViewModel(
    private val dao: ElderGuardDao,
    private val settingsDataStore: SettingsDataStore,
    private val batteryMonitor: BatteryMonitor,
    private val locationTracker: LocationTracker,
    private val readinessChecker: DeviceReadinessChecker,
    private val medicineAlarmScheduler: MedicineAlarmScheduler,
    private val cloudSyncRepository: CloudSyncRepository
) : ViewModel() {

    val settings: StateFlow<ElderGuardSettings> = settingsDataStore.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ElderGuardSettings()
    )

    val contacts: StateFlow<List<EmergencyContactEntity>> = dao.observeContacts().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val incidents: StateFlow<List<EmergencyIncidentEntity>> = dao.observeIncidents().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val recipientAcks: StateFlow<List<EmergencyRecipientAckEntity>> = dao.observeAllRecipientAcks().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val medicines: StateFlow<List<MedicineEntity>> = dao.observeMedicines().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val doseLogs: StateFlow<List<MedicineDoseLogEntity>> = dao.observeDoseLogs().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val battery: StateFlow<BatterySnapshot> = batteryMonitor.observeBattery().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = batteryMonitor.getCurrentBattery()
    )

    val monitoringStatus: StateFlow<MonitoringStatusSnapshot> = ServiceStateHolder.monitoringStatus
    val countdownState: StateFlow<CountdownState?> = ServiceStateHolder.countdownState
    val sensorDiagnostics: StateFlow<SensorDiagnosticsSnapshot> = ServiceStateHolder.sensorDiagnostics
    val activeMedicineReminder: StateFlow<ActiveMedicineReminderGroup?> =
        ServiceStateHolder.activeMedicineReminder

    private val _permissions = MutableStateFlow(readinessChecker.checkStatus())
    val permissions: StateFlow<PermissionStatusSnapshot> = _permissions.asStateFlow()

    private val _locationBusy = MutableStateFlow(false)
    val locationBusy: StateFlow<Boolean> = _locationBusy.asStateFlow()

    private val _locationStatusNote = MutableStateFlow<String?>(null)
    val locationStatusNote: StateFlow<String?> = _locationStatusNote.asStateFlow()

    private val _userMessage = MutableStateFlow<String?>(null)
    val userMessage: StateFlow<String?> = _userMessage.asStateFlow()

    private val _initState = MutableStateFlow<AppInitState>(
        AppInitState.Initializing("Starting ElderGuard safety services...")
    )
    val initState: StateFlow<AppInitState> = _initState.asStateFlow()

    private var hasInitializedOnce = false

    fun clearUserMessage() {
        _userMessage.value = null
    }

    fun refreshReadiness() {
        _permissions.value = readinessChecker.checkStatus()
    }

    fun initializeApp(context: Context, forceRetry: Boolean = false) {
        if (hasInitializedOnce && !forceRetry && _initState.value is AppInitState.Ready) {
            refreshReadiness()
            return
        }
        viewModelScope.launch {
            _initState.value = AppInitState.Initializing("Loading safety preferences...")
            try {
                withTimeout(6_000L) {
                    val currentSettings = settingsDataStore.getCurrentSettings()

                    _initState.value = AppInitState.Initializing("Checking sensors and permissions...")
                    refreshReadiness()

                    _initState.value = AppInitState.Initializing("Verifying background protection...")
                    val pendingIncident = dao.getActiveCountdownIncident()
                    if (currentSettings.monitoringEnabled || pendingIncident != null) {
                        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_RECOVER_STATE)
                    }

                    _initState.value = AppInitState.Initializing("Syncing Medication Care schedules...")
                    ensureTodayDoseLogsInternal()
                    val allMeds = dao.getAllMedicines()
                    medicineAlarmScheduler.rescheduleAllActiveMedicines(
                        medicines = allMeds,
                        remindersEnabled = currentSettings.medicineRemindersEnabled
                    )
                    val activeMeds = dao.getActiveReminderDoseLogs()
                    if (activeMeds.isNotEmpty() && currentSettings.medicineRemindersEnabled) {
                        MedicineReminderService.sendCommand(
                            context = context,
                            action = MedicineReminderService.ACTION_RECOVER_ACTIVE,
                            foreground = true
                        )
                    }
                }
                hasInitializedOnce = true
                _initState.value = AppInitState.Ready
            } catch (timeout: TimeoutCancellationException) {
                _initState.value = AppInitState.Error(
                    "Startup verification took longer than expected. You can retry or continue directly to the dashboard."
                )
            } catch (e: Exception) {
                _initState.value = AppInitState.Error(
                    e.localizedMessage
                        ?: "Some startup checks could not complete. You can retry or continue to the dashboard."
                )
            }
        }
    }

    fun continuePastInitError() {
        hasInitializedOnce = true
        _initState.value = AppInitState.Ready
    }

    fun recoverServiceOnLaunch(context: Context) {
        initializeApp(context = context, forceRetry = false)
    }

    fun setMonitoringEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                val status = readinessChecker.checkStatus()
                _permissions.value = status
                if (!status.hasAccelerometer) {
                    _userMessage.value =
                        "No accelerometer sensor found on this device. Automatic fall detection cannot run, though Manual SOS still works."
                }
                settingsDataStore.setMonitoringEnabled(true)
                FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_START_MONITORING)
            } else {
                settingsDataStore.setMonitoringEnabled(false)
                FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_STOP_MONITORING)
            }
        }
    }

    fun triggerManualSos(context: Context) {
        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_MANUAL_SOS)
    }

    fun sendLiveLocationSmsNow(context: Context) {
        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_SEND_LIVE_LOCATION_SMS)
    }

    fun confirmUserOk(context: Context, incidentId: String? = null) {
        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_CONFIRM_OK) {
            if (incidentId != null) putExtra(FallMonitoringService.EXTRA_INCIDENT_ID, incidentId)
        }
    }

    fun sendSosNow(context: Context, incidentId: String? = null) {
        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_SEND_SOS_NOW) {
            if (incidentId != null) putExtra(FallMonitoringService.EXTRA_INCIDENT_ID, incidentId)
        }
    }

    fun retryFailedEmergencySms(context: Context, incidentId: String) {
        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_RETRY_FAILED_SMS) {
            putExtra(FallMonitoringService.EXTRA_INCIDENT_ID, incidentId)
        }
        _userMessage.value = "Retrying emergency SMS for failed contact(s)..."
    }

    fun dismissCompletedEmergencyOverlay(context: Context) {
        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_DISMISS_ALERT_OVERLAY)
    }

    fun markRecipientAcknowledgedManually(context: Context, incidentId: String, contactId: String) {
        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_MANUAL_ACK_RECIPIENT) {
            putExtra(FallMonitoringService.EXTRA_INCIDENT_ID, incidentId)
            putExtra(FallMonitoringService.EXTRA_CONTACT_ID, contactId)
        }
        _userMessage.value = "Marked contact as acknowledged. Reminders stopped for this contact."
    }

    fun stopEmergencyReminders(context: Context, incidentId: String) {
        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_STOP_EMERGENCY_REMINDERS) {
            putExtra(FallMonitoringService.EXTRA_INCIDENT_ID, incidentId)
        }
        _userMessage.value = "Stopped remaining emergency SMS reminders."
    }

    fun triggerSafeTestCountdown(
        context: Context,
        direction: FallDirection,
        dryRunNoRealSms: Boolean,
        countdownSeconds: Int
    ) {
        FallMonitoringService.sendCommand(context, FallMonitoringService.ACTION_SIMULATE_FALL) {
            putExtra(FallMonitoringService.EXTRA_FALL_DIRECTION, direction.name)
            putExtra(FallMonitoringService.EXTRA_TEST_DRY_RUN, dryRunNoRealSms)
            putExtra(FallMonitoringService.EXTRA_COUNTDOWN_SECONDS, countdownSeconds)
        }
    }

    fun refreshRealGpsNow() {
        if (_locationBusy.value) return
        viewModelScope.launch {
            _locationBusy.value = true
            _locationStatusNote.value = "Requesting real GPS fix..."
            try {
                when (val result = locationTracker.fetchBestRealLocation()) {
                    is LocationFetchResult.Available -> {
                        settingsDataStore.saveLastLocation(result.snapshot)
                        ServiceStateHolder.updateMonitoringStatus(
                            ServiceStateHolder.monitoringStatus.value.copy(
                                lastLocation = result.snapshot,
                                locationError = null,
                                lastUpdatedMs = System.currentTimeMillis()
                            )
                        )
                        _locationStatusNote.value = "GPS updated just now."
                        syncCareCircleNow()
                    }
                    is LocationFetchResult.Unavailable -> {
                        ServiceStateHolder.updateMonitoringStatus(
                            ServiceStateHolder.monitoringStatus.value.copy(
                                locationError = result.reason,
                                lastUpdatedMs = System.currentTimeMillis()
                            )
                        )
                        _locationStatusNote.value = result.reason
                    }
                }
            } finally {
                _locationBusy.value = false
                refreshReadiness()
            }
        }
    }

    // --- Medicine Reminder CRUD & Controls (Strictly User-Entered) ---

    fun saveMedicine(
        existingId: String?,
        name: String,
        timesHHmm: List<String>,
        startDateKey: String,
        endDateKey: String?,
        instructions: String
    ): String? {
        val validation = MedicineScheduleHelper.validateMedicineInput(
            name = name,
            timesHHmm = timesHHmm,
            startDateKey = startDateKey,
            endDateKey = endDateKey,
            instructions = instructions
        )
        if (!validation.isValid) return validation.errorMessage

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val normalizedTimes = validation.normalizedTimes
            val cleanEnd = endDateKey?.trim()?.takeIf { it.isNotEmpty() }
            val existing = existingId?.let { dao.getMedicineById(it) }
            val entity = if (existing != null) {
                existing.copy(
                    name = name.trim(),
                    timesPerDay = normalizedTimes.size,
                    scheduledTimesCsv = normalizedTimes.joinToString(","),
                    startDateKey = startDateKey.trim(),
                    endDateKey = cleanEnd,
                    instructions = instructions.trim(),
                    updatedAtMs = now
                )
            } else {
                MedicineEntity(
                    name = name.trim(),
                    timesPerDay = normalizedTimes.size,
                    scheduledTimesCsv = normalizedTimes.joinToString(","),
                    startDateKey = startDateKey.trim(),
                    endDateKey = cleanEnd,
                    instructions = instructions.trim(),
                    paused = false,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            }
            if (existing != null) {
                dao.deleteUpcomingLogsForMedicine(existing.id)
            }
            dao.upsertMedicine(entity)
            ensureTodayDoseLogsInternal()
            val currentSettings = settingsDataStore.getCurrentSettings()
            medicineAlarmScheduler.rescheduleAllActiveMedicines(
                medicines = dao.getAllMedicines(),
                remindersEnabled = currentSettings.medicineRemindersEnabled
            )
            cloudSyncRepository.syncMedicine(entity)
            _userMessage.value = "Saved medicine reminder for ${entity.name}."
        }
        return null
    }

    fun toggleMedicinePaused(medicine: MedicineEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val newPaused = !medicine.paused
            dao.setMedicinePaused(medicine.id, newPaused, now)
            if (!newPaused) {
                ensureTodayDoseLogsInternal()
            }
            val currentSettings = settingsDataStore.getCurrentSettings()
            medicineAlarmScheduler.rescheduleAllActiveMedicines(
                medicines = dao.getAllMedicines(),
                remindersEnabled = currentSettings.medicineRemindersEnabled
            )
            cloudSyncRepository.syncMedicine(medicine.copy(paused = newPaused, updatedAtMs = now))
            _userMessage.value = if (newPaused) {
                "Paused reminders for ${medicine.name}."
            } else {
                "Resumed reminders for ${medicine.name}."
            }
        }
    }

    fun deleteMedicine(medicine: MedicineEntity) {
        viewModelScope.launch {
            dao.deleteUpcomingLogsForMedicine(medicine.id)
            dao.deleteMedicineById(medicine.id)
            val currentSettings = settingsDataStore.getCurrentSettings()
            medicineAlarmScheduler.rescheduleAllActiveMedicines(
                medicines = dao.getAllMedicines(),
                remindersEnabled = currentSettings.medicineRemindersEnabled
            )
            cloudSyncRepository.deleteMedicine(medicine.id)
            _userMessage.value = "Deleted medicine reminder for ${medicine.name}."
        }
    }

    fun acknowledgeSingleDose(context: Context, doseLogId: String) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            dao.acknowledgeDose(doseLogId, now)
            // Notify service if active so voice loop refreshes or stops cleanly
            if (ServiceStateHolder.activeMedicineReminder.value != null) {
                MedicineReminderService.sendCommand(
                    context = context,
                    action = MedicineReminderService.ACTION_ACK_SINGLE_DOSE
                ) {
                    putExtra(MedicineReminderService.EXTRA_DOSE_LOG_ID, doseLogId)
                }
            }
        }
    }

    fun acknowledgeMedicineSlotGroup(context: Context, dateKey: String, timeHHmm: String) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            dao.acknowledgeSlotGroup(dateKey, timeHHmm, now)
            if (ServiceStateHolder.activeMedicineReminder.value != null) {
                MedicineReminderService.sendCommand(
                    context = context,
                    action = MedicineReminderService.ACTION_ACK_GROUP
                ) {
                    putExtra(MedicineReminderService.EXTRA_DATE_KEY, dateKey)
                    putExtra(MedicineReminderService.EXTRA_TIME_HHMM, timeHHmm)
                }
            }
        }
    }

    fun snoozeMedicineReminder(
        context: Context,
        dateKey: String,
        timeHHmm: String,
        snoozeMinutes: Int = MedicineAlarmScheduler.DEFAULT_SNOOZE_MINUTES
    ) {
        MedicineReminderService.sendCommand(
            context = context,
            action = MedicineReminderService.ACTION_SNOOZE_SLOT
        ) {
            putExtra(MedicineReminderService.EXTRA_DATE_KEY, dateKey)
            putExtra(MedicineReminderService.EXTRA_TIME_HHMM, timeHHmm)
            putExtra(MedicineReminderService.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
        }
        _userMessage.value = "Reminder snoozed. ElderGuard will remind you again in $snoozeMinutes minutes."
    }

    fun dismissMedicineReminderUnacknowledged(context: Context, dateKey: String, timeHHmm: String) {
        MedicineReminderService.sendCommand(
            context = context,
            action = MedicineReminderService.ACTION_DISMISS_UNACKNOWLEDGED
        ) {
            putExtra(MedicineReminderService.EXTRA_DATE_KEY, dateKey)
            putExtra(MedicineReminderService.EXTRA_TIME_HHMM, timeHHmm)
        }
    }

    fun testMedicineVoice(context: Context, medicineName: String) {
        MedicineReminderService.sendCommand(
            context = context,
            action = MedicineReminderService.ACTION_TEST_VOICE
        ) {
            putExtra(MedicineReminderService.EXTRA_TEST_MEDICINE_NAME, medicineName)
        }
        _userMessage.value = "Playing spoken voice announcement for $medicineName."
    }

    fun ensureTodayDoseLogs() {
        viewModelScope.launch { ensureTodayDoseLogsInternal() }
    }

    private suspend fun ensureTodayDoseLogsInternal() {
        val today = MedicineScheduleHelper.todayDateKey()
        val nowMs = System.currentTimeMillis()
        val activeMeds = dao.getActiveMedicines()
        for (med in activeMeds) {
            if (!MedicineScheduleHelper.isMedicineActiveOnDate(med.startDateKey, med.endDateKey, today)) {
                continue
            }
            for (timeHHmm in MedicineScheduleHelper.parseTimesCsv(med.scheduledTimesCsv)) {
                val epochMs = MedicineScheduleHelper.toEpochMs(today, timeHHmm) ?: continue
                val id = MedicineScheduleHelper.doseLogId(med.id, today, timeHHmm)
                dao.insertDoseLogIfAbsent(
                    MedicineDoseLogEntity(
                        id = id,
                        medicineId = med.id,
                        medicineName = med.name,
                        scheduledDateKey = today,
                        scheduledTimeHHmm = timeHHmm,
                        scheduledEpochMs = epochMs,
                        instructions = med.instructions,
                        status = MedicineDoseStatus.UPCOMING.name,
                        acknowledgedAtMs = null,
                        reminderRepeatCount = 0,
                        updatedAtMs = nowMs
                    )
                )
            }
        }
    }

    // --- Contacts CRUD ---

    fun saveContact(
        existingId: String?,
        name: String,
        phoneNumber: String,
        relationship: String,
        primaryContact: Boolean,
        selectedForAlerts: Boolean
    ): String? {
        val validation = PhoneValidator.validateContact(name, phoneNumber, relationship)
        if (!validation.isValid) return validation.errorMessage
        val canonicalIndianPhone = PhoneValidator.normalizeIndianPhoneOrNull(phoneNumber)
            ?: return "Only valid Indian mobile numbers (+91, 10 digits starting with 6–9) are accepted."

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val entity = if (existingId != null) {
                val existing = contacts.value.firstOrNull { it.id == existingId }
                EmergencyContactEntity(
                    id = existingId,
                    name = name.trim(),
                    phoneNumber = canonicalIndianPhone,
                    relationship = relationship.trim().ifEmpty { "Family" },
                    primaryContact = primaryContact,
                    selectedForAlerts = selectedForAlerts,
                    createdAtMs = existing?.createdAtMs ?: now,
                    updatedAtMs = now
                )
            } else {
                val shouldBePrimary = primaryContact || contacts.value.isEmpty()
                EmergencyContactEntity(
                    name = name.trim(),
                    phoneNumber = canonicalIndianPhone,
                    relationship = relationship.trim().ifEmpty { "Family" },
                    primaryContact = shouldBePrimary,
                    selectedForAlerts = selectedForAlerts,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            }
            dao.saveContactWithPrimaryRule(entity)
            if (entity.primaryContact) {
                dao.getAllContacts().forEach { cloudSyncRepository.syncContact(it) }
            } else {
                cloudSyncRepository.syncContact(entity)
            }
            _userMessage.value = "Saved ${entity.name} ($canonicalIndianPhone) as an emergency contact."
        }
        return null
    }

    fun toggleContactSelected(contact: EmergencyContactEntity) {
        viewModelScope.launch {
            val updated = contact.copy(
                selectedForAlerts = !contact.selectedForAlerts,
                updatedAtMs = System.currentTimeMillis()
            )
            dao.upsertContact(updated)
            cloudSyncRepository.syncContact(updated)
        }
    }

    fun setPrimaryContact(contact: EmergencyContactEntity) {
        viewModelScope.launch {
            val updated = contact.copy(
                primaryContact = true,
                selectedForAlerts = true,
                updatedAtMs = System.currentTimeMillis()
            )
            dao.saveContactWithPrimaryRule(updated)
            dao.getAllContacts().forEach { cloudSyncRepository.syncContact(it) }
        }
    }

    fun deleteContact(contact: EmergencyContactEntity) {
        viewModelScope.launch {
            dao.deleteContactById(contact.id)
            cloudSyncRepository.deleteContact(contact.id)
            _userMessage.value = "Removed ${contact.name}."
        }
    }

    // --- Settings & Privacy ---

    fun updateUserName(name: String) {
        viewModelScope.launch {
            settingsDataStore.setUserName(name)
            syncCareCircleNow()
        }
    }

    fun setFallDetectionEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setFallDetectionEnabled(enabled)
            syncCareCircleNow()
        }
    }

    fun setSensitivityPreset(preset: SensitivityPreset) {
        viewModelScope.launch {
            settingsDataStore.setSensitivityPreset(preset)
        }
    }

    fun setCountdownDurationSec(seconds: Int) {
        viewModelScope.launch {
            settingsDataStore.setCountdownDurationSec(seconds)
        }
    }

    fun setLocationSharingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setLocationSharingEnabled(enabled)
            syncCareCircleNow()
            _userMessage.value = if (enabled) {
                "Location sharing enabled for emergency alerts and authorized family."
            } else {
                "Location sharing stopped. Coordinates removed from shared family status."
            }
        }
    }

    fun setAlarmSoundEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setAlarmSoundEnabled(enabled) }
    }

    fun setVoicePromptEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setVoicePromptEnabled(enabled) }
    }

    fun setVibrationEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setVibrationEnabled(enabled) }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { settingsDataStore.setThemeMode(mode) }
    }

    fun setMedicineRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setMedicineRemindersEnabled(enabled)
            val allMeds = dao.getAllMedicines()
            medicineAlarmScheduler.rescheduleAllActiveMedicines(
                medicines = allMeds,
                remindersEnabled = enabled
            )
            _userMessage.value = if (enabled) {
                "Offline audible medicine reminders enabled."
            } else {
                "Medicine reminders paused."
            }
        }
    }

    fun setSmsReminderIntervalMin(minutes: Int) {
        viewModelScope.launch { settingsDataStore.setSmsReminderIntervalMin(minutes) }
    }

    fun setSmsMaxRemindersPerRecipient(count: Int) {
        viewModelScope.launch { settingsDataStore.setSmsMaxRemindersPerRecipient(count) }
    }

    fun setAllowFamilyMedicineManagement(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setAllowFamilyMedicineManagement(enabled)
            syncCareCircleNow()
            _userMessage.value = if (enabled) {
                "Authorized family caregivers can now view and help update your medicine schedule."
            } else {
                "Family medicine management turned OFF."
            }
        }
    }

    fun addCaregiverEmail(rawEmail: String): String? {
        val validation = PhoneValidator.validateEmail(rawEmail)
        if (!validation.isValid) return validation.errorMessage
        if (settings.value.authorizedCaregiverEmails.size >= 10) {
            return "You can authorize up to 10 family caregiver emails."
        }
        viewModelScope.launch {
            settingsDataStore.addAuthorizedCaregiverEmail(rawEmail)
            syncCareCircleNow()
            _userMessage.value = "Authorized ${rawEmail.trim().lowercase()} for Family Viewer access."
        }
        return null
    }

    fun removeCaregiverEmail(email: String) {
        viewModelScope.launch {
            settingsDataStore.removeAuthorizedCaregiverEmail(email)
            syncCareCircleNow()
            _userMessage.value = "Revoked Family Viewer access for $email."
        }
    }

    fun syncAllToCloudAfterSignIn() {
        viewModelScope.launch {
            if (!cloudSyncRepository.isSignedIn()) return@launch
            dao.getAllContacts().forEach { cloudSyncRepository.syncContact(it) }
            incidents.value.take(25).forEach { cloudSyncRepository.syncIncident(it) }
            dao.getAllMedicines().forEach { cloudSyncRepository.syncMedicine(it) }
            syncCareCircleNow()
            _userMessage.value = "Signed in with Google. Contacts, medicines, history, and care status synced."
        }
    }

    private suspend fun syncCareCircleNow() {
        if (!cloudSyncRepository.isSignedIn()) return
        val currentSettings = settingsDataStore.getCurrentSettings()
        val currentBattery = batteryMonitor.getCurrentBattery()
        val activeMonitoring =
            monitoringStatus.value.healthState == MonitoringHealthState.ACTIVE_MONITORING
        cloudSyncRepository.publishCareCircleStatus(
            elderName = currentSettings.userName,
            monitoringActive = activeMonitoring,
            fallDetectionEnabled = currentSettings.fallDetectionEnabled,
            locationSharingEnabled = currentSettings.locationSharingEnabled,
            battery = currentBattery,
            location = if (currentSettings.locationSharingEnabled) currentSettings.lastKnownLocation else null,
            activeAlertStatus = countdownState.value?.status?.name ?: "NONE",
            lastFallDirection = null,
            lastIncidentSummary = null,
            lastIncidentEpochMs = null,
            authorizedCaregiverEmails = currentSettings.authorizedCaregiverEmails,
            allowFamilyMedicineManagement = currentSettings.allowFamilyMedicineManagement
        )
    }

    companion object {
        fun fromContainer(container: ElderGuardApp.AppContainer): MainViewModel =
            MainViewModel(
                dao = container.dao,
                settingsDataStore = container.settingsDataStore,
                batteryMonitor = container.batteryMonitor,
                locationTracker = container.locationTracker,
                readinessChecker = container.readinessChecker,
                medicineAlarmScheduler = container.medicineAlarmScheduler,
                cloudSyncRepository = container.cloudSyncRepository
            )
    }
}
