package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.LocationSnapshot
import com.example.domain.SensitivityPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.elderGuardDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "elderguard_settings"
)

data class ElderGuardSettings(
    val userName: String = "",
    val monitoringEnabled: Boolean = false,
    val fallDetectionEnabled: Boolean = true,
    val sensitivityPreset: SensitivityPreset = SensitivityPreset.BALANCED,
    val countdownDurationSec: Int = 120,
    val locationSharingEnabled: Boolean = true,
    val alarmSoundEnabled: Boolean = true,
    val voicePromptEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val medicineRemindersEnabled: Boolean = true,
    val smsReminderIntervalMin: Int = 3,
    val smsMaxRemindersPerRecipient: Int = 3,
    val allowFamilyMedicineManagement: Boolean = false,
    val authorizedCaregiverEmails: List<String> = emptyList(),
    val lastKnownLocation: LocationSnapshot? = null,
    val rebootManualActionNeeded: Boolean = false,
    val themeMode: String = "SYSTEM"
)

class SettingsDataStore(private val context: Context) {

    private val dataStore: DataStore<Preferences>
        get() = context.applicationContext.elderGuardDataStore

    val settingsFlow: Flow<ElderGuardSettings> = dataStore.data.map { prefs ->
        val lat = prefs[KEY_LAST_LAT]
        val lng = prefs[KEY_LAST_LNG]
        val locTime = prefs[KEY_LAST_LOC_TIME]
        val loc = if (lat != null && lng != null && locTime != null) {
            LocationSnapshot(
                latitude = lat,
                longitude = lng,
                accuracyMeters = prefs[KEY_LAST_LOC_ACC],
                timestampMs = locTime,
                provider = prefs[KEY_LAST_LOC_PROVIDER] ?: "gps"
            )
        } else {
            null
        }

        ElderGuardSettings(
            userName = prefs[KEY_USER_NAME] ?: "",
            monitoringEnabled = prefs[KEY_MONITORING_ENABLED] ?: false,
            fallDetectionEnabled = prefs[KEY_FALL_DETECTION_ENABLED] ?: true,
            sensitivityPreset = SensitivityPreset.fromNameSafe(prefs[KEY_SENSITIVITY]),
            countdownDurationSec = (prefs[KEY_COUNTDOWN_SEC] ?: 120).coerceIn(15, 300),
            locationSharingEnabled = prefs[KEY_LOCATION_SHARING] ?: true,
            alarmSoundEnabled = prefs[KEY_ALARM_SOUND] ?: true,
            voicePromptEnabled = prefs[KEY_VOICE_PROMPT] ?: true,
            vibrationEnabled = prefs[KEY_VIBRATION] ?: true,
            medicineRemindersEnabled = prefs[KEY_MEDICINE_REMINDERS] ?: true,
            smsReminderIntervalMin = (prefs[KEY_SMS_REMINDER_INTERVAL_MIN] ?: 3).coerceIn(1, 15),
            smsMaxRemindersPerRecipient = (prefs[KEY_SMS_MAX_REMINDERS] ?: 3).coerceIn(1, 10),
            allowFamilyMedicineManagement = prefs[KEY_ALLOW_FAMILY_MEDS] ?: false,
            authorizedCaregiverEmails = (prefs[KEY_CAREGIVER_EMAILS] ?: emptySet())
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .sorted(),
            lastKnownLocation = loc,
            rebootManualActionNeeded = prefs[KEY_REBOOT_MANUAL_ACTION] ?: false,
            themeMode = prefs[KEY_THEME_MODE] ?: "SYSTEM"
        )
    }

    suspend fun getCurrentSettings(): ElderGuardSettings = settingsFlow.first()

    suspend fun setUserName(name: String) {
        dataStore.edit { it[KEY_USER_NAME] = name.trim().take(80) }
    }

    suspend fun setMonitoringEnabled(enabled: Boolean) {
        dataStore.edit {
            it[KEY_MONITORING_ENABLED] = enabled
            if (enabled) {
                it[KEY_REBOOT_MANUAL_ACTION] = false
            }
        }
    }

    suspend fun setFallDetectionEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_FALL_DETECTION_ENABLED] = enabled }
    }

    suspend fun setSensitivityPreset(preset: SensitivityPreset) {
        dataStore.edit { it[KEY_SENSITIVITY] = preset.name }
    }

    suspend fun setCountdownDurationSec(seconds: Int) {
        dataStore.edit { it[KEY_COUNTDOWN_SEC] = seconds.coerceIn(15, 300) }
    }

    suspend fun setLocationSharingEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_LOCATION_SHARING] = enabled }
    }

    suspend fun setAlarmSoundEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ALARM_SOUND] = enabled }
    }

    suspend fun setVoicePromptEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_VOICE_PROMPT] = enabled }
    }

    suspend fun setVibrationEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_VIBRATION] = enabled }
    }

    suspend fun setMedicineRemindersEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_MEDICINE_REMINDERS] = enabled }
    }

    suspend fun setSmsReminderIntervalMin(minutes: Int) {
        dataStore.edit { it[KEY_SMS_REMINDER_INTERVAL_MIN] = minutes.coerceIn(1, 15) }
    }

    suspend fun setSmsMaxRemindersPerRecipient(count: Int) {
        dataStore.edit { it[KEY_SMS_MAX_REMINDERS] = count.coerceIn(1, 10) }
    }

    suspend fun setAllowFamilyMedicineManagement(enabled: Boolean) {
        dataStore.edit { it[KEY_ALLOW_FAMILY_MEDS] = enabled }
    }

    suspend fun addAuthorizedCaregiverEmail(email: String) {
        val clean = email.trim().lowercase()
        if (clean.isBlank()) return
        dataStore.edit { prefs ->
            val current = (prefs[KEY_CAREGIVER_EMAILS] ?: emptySet()).toMutableSet()
            if (current.size < 10) {
                current.add(clean)
                prefs[KEY_CAREGIVER_EMAILS] = current
            }
        }
    }

    suspend fun removeAuthorizedCaregiverEmail(email: String) {
        val clean = email.trim().lowercase()
        dataStore.edit { prefs ->
            val current = (prefs[KEY_CAREGIVER_EMAILS] ?: emptySet()).toMutableSet()
            current.remove(clean)
            prefs[KEY_CAREGIVER_EMAILS] = current
        }
    }

    suspend fun saveLastLocation(location: LocationSnapshot) {
        dataStore.edit {
            it[KEY_LAST_LAT] = location.latitude
            it[KEY_LAST_LNG] = location.longitude
            if (location.accuracyMeters != null) {
                it[KEY_LAST_LOC_ACC] = location.accuracyMeters
            } else {
                it.remove(KEY_LAST_LOC_ACC)
            }
            it[KEY_LAST_LOC_TIME] = location.timestampMs
            it[KEY_LAST_LOC_PROVIDER] = location.provider
        }
    }

    suspend fun setRebootManualActionNeeded(needed: Boolean) {
        dataStore.edit { it[KEY_REBOOT_MANUAL_ACTION] = needed }
    }

    suspend fun setThemeMode(mode: String) {
        val normalized = when (mode.uppercase()) {
            "LIGHT", "DARK", "SYSTEM" -> mode.uppercase()
            else -> "SYSTEM"
        }
        dataStore.edit { it[KEY_THEME_MODE] = normalized }
    }

    companion object {
        private val KEY_USER_NAME = stringPreferencesKey("user_name")
        private val KEY_MONITORING_ENABLED = booleanPreferencesKey("monitoring_enabled")
        private val KEY_FALL_DETECTION_ENABLED = booleanPreferencesKey("fall_detection_enabled")
        private val KEY_SENSITIVITY = stringPreferencesKey("sensitivity_preset")
        private val KEY_COUNTDOWN_SEC = intPreferencesKey("countdown_duration_sec")
        private val KEY_LOCATION_SHARING = booleanPreferencesKey("location_sharing_enabled")
        private val KEY_ALARM_SOUND = booleanPreferencesKey("alarm_sound_enabled")
        private val KEY_VOICE_PROMPT = booleanPreferencesKey("voice_prompt_enabled")
        private val KEY_VIBRATION = booleanPreferencesKey("vibration_enabled")
        private val KEY_MEDICINE_REMINDERS = booleanPreferencesKey("medicine_reminders_enabled")
        private val KEY_SMS_REMINDER_INTERVAL_MIN = intPreferencesKey("sms_reminder_interval_min")
        private val KEY_SMS_MAX_REMINDERS = intPreferencesKey("sms_max_reminders_per_recipient")
        private val KEY_ALLOW_FAMILY_MEDS = booleanPreferencesKey("allow_family_medicine_management")
        private val KEY_CAREGIVER_EMAILS = stringSetPreferencesKey("caregiver_emails")
        private val KEY_LAST_LAT = doublePreferencesKey("last_lat")
        private val KEY_LAST_LNG = doublePreferencesKey("last_lng")
        private val KEY_LAST_LOC_ACC = floatPreferencesKey("last_loc_acc")
        private val KEY_LAST_LOC_TIME = longPreferencesKey("last_loc_time")
        private val KEY_LAST_LOC_PROVIDER = stringPreferencesKey("last_loc_provider")
        private val KEY_REBOOT_MANUAL_ACTION = booleanPreferencesKey("reboot_manual_action_needed")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
    }
}
