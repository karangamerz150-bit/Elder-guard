package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.ElderGuardSettings
import com.example.domain.FallDirection
import com.example.domain.PermissionStatusSnapshot
import com.example.domain.SensitivityPreset
import com.example.domain.SensorDiagnosticsSnapshot
import com.example.ui.components.AnimatedPressButton
import com.example.ui.components.ElderGuardLogoBadge
import com.example.ui.components.GoogleAccountCard
import com.example.ui.components.HighContrastCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.DeepForestTeal
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElegantGold
import com.example.ui.theme.EmergencyCrimson
import com.example.ui.theme.OnSoftAmber
import com.example.ui.theme.OnSoftMint
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.SoftAmberSurface
import com.example.ui.theme.SoftMintSurface
import com.example.ui.theme.SoftRoyalSurface
import com.example.ui.theme.WarmAmberOchre
import com.google.firebase.auth.FirebaseUser
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: ElderGuardSettings,
    permissions: PermissionStatusSnapshot,
    sensorDiagnostics: SensorDiagnosticsSnapshot,
    currentUser: FirebaseUser?,
    onUpdateUserName: (String) -> Unit,
    onToggleMonitoring: (Boolean) -> Unit,
    onToggleFallDetection: (Boolean) -> Unit,
    onSelectSensitivity: (SensitivityPreset) -> Unit,
    onSelectCountdownSec: (Int) -> Unit,
    onToggleLocationSharing: (Boolean) -> Unit,
    onToggleAlarmSound: (Boolean) -> Unit,
    onToggleVoicePrompt: (Boolean) -> Unit,
    onToggleVibration: (Boolean) -> Unit,
    onToggleMedicineReminders: (Boolean) -> Unit,
    onSelectSmsReminderInterval: (Int) -> Unit,
    onSelectSmsMaxReminders: (Int) -> Unit,
    onToggleAllowFamilyMedicine: (Boolean) -> Unit,
    onSelectThemeMode: (String) -> Unit,
    onRequestCorePermissions: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onOpenFamilyViewer: () -> Unit,
    onTriggerSafeTest: (FallDirection, Boolean, Int) -> Unit,
    onAddCaregiverEmail: (String) -> String?,
    onRemoveCaregiverEmail: (String) -> Unit,
    onSignedIn: () -> Unit,
    onSignedOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    var userNameInput by remember(settings.userName) { mutableStateOf(settings.userName) }
    var caregiverEmailInput by remember { mutableStateOf("") }
    var caregiverEmailError by remember { mutableStateOf<String?>(null) }
    var showAdvanced by remember { mutableStateOf(false) }

    // Safe Test Mode controls (inside Advanced)
    var testDirection by remember { mutableStateOf(FallDirection.FORWARD) }
    var testDryRun by remember { mutableStateOf(true) }
    var testCountdownSec by remember { mutableIntStateOf(15) }

    val corePermissionsReady = permissions.sendSmsGranted &&
        permissions.hasAnyLocation &&
        permissions.notificationsGranted

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // SIMPLE HEADER
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DeepNavy),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Settings",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Easy switches for your safety",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 1. MY NAME
        item {
            HighContrastCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "My Name",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold
                    )
                    OutlinedTextField(
                        value = userNameInput,
                        onValueChange = { userNameInput = it },
                        label = { Text("Your Name") },
                        placeholder = { Text("e.g. Ramesh") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("user_name_input")
                    )
                    AnimatedPressButton(
                        onClick = { onUpdateUserName(userNameInput) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("save_user_name_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RoyalBlue,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Save Name", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 2. SIMPLE ON / OFF SWITCHES
        item {
            HighContrastCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Easy Switches",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold
                    )

                    SettingToggleRow(
                        title = "Safety Watch",
                        subtitle = "Watches if you fall",
                        checked = settings.monitoringEnabled,
                        onCheckedChange = onToggleMonitoring,
                        testTag = "settings_monitoring_switch"
                    )
                    HorizontalDivider()

                    SettingToggleRow(
                        title = "Medicine Alarms",
                        subtitle = "Rings at medicine time",
                        checked = settings.medicineRemindersEnabled,
                        onCheckedChange = onToggleMedicineReminders,
                        testTag = "settings_medicine_reminders_switch"
                    )
                    HorizontalDivider()

                    SettingToggleRow(
                        title = "Share Location",
                        subtitle = "Sends your map link in alerts",
                        checked = settings.locationSharingEnabled,
                        onCheckedChange = onToggleLocationSharing,
                        testTag = "settings_location_sharing_switch"
                    )
                    HorizontalDivider()

                    SettingToggleRow(
                        title = "Loud Alarm",
                        subtitle = "Plays loud alert sound",
                        checked = settings.alarmSoundEnabled,
                        onCheckedChange = onToggleAlarmSound,
                        testTag = "alarm_sound_switch"
                    )
                    HorizontalDivider()

                    SettingToggleRow(
                        title = "Voice Helper",
                        subtitle = "Speaks alerts out loud",
                        checked = settings.voicePromptEnabled,
                        onCheckedChange = onToggleVoicePrompt,
                        testTag = "voice_prompt_switch"
                    )
                    HorizontalDivider()

                    SettingToggleRow(
                        title = "Vibrate",
                        subtitle = "Shakes phone during alerts",
                        checked = settings.vibrationEnabled,
                        onCheckedChange = onToggleVibration,
                        testTag = "vibration_switch"
                    )
                }
            }
        }

        // 3. SCREEN LOOK (LIGHT / DARK / AUTO)
        item {
            HighContrastCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Brightness6,
                            contentDescription = "Screen look",
                            tint = RoyalBlue,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Screen Look",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val selected = settings.themeMode.equals(mode.key, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectThemeMode(mode.key) },
                                label = {
                                    Text(
                                        text = mode.displayLabel,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = RoyalBlue,
                                    selectedLabelColor = Color.White
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("theme_mode_${mode.key}")
                            )
                        }
                    }
                }
            }
        }

        // 4. QUICK BIG BUTTONS (PERMISSIONS & FAMILY APP)
        item {
            HighContrastCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Phone Setup",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold
                        )
                        StatusPill(
                            label = if (corePermissionsReady) "Ready ✓" else "Tap Below",
                            containerColor = if (corePermissionsReady) SoftMintSurface else SoftAmberSurface,
                            contentColor = if (corePermissionsReady) OnSoftMint else OnSoftAmber
                        )
                    }

                    AnimatedPressButton(
                        onClick = onRequestCorePermissions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("settings_request_permissions_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (corePermissionsReady) DeepForestTeal else WarmAmberOchre,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Filled.Security, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (corePermissionsReady) "Permissions Ready ✓" else "Allow Permissions",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenFamilyViewer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("settings_open_family_viewer_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Filled.FamilyRestroom, contentDescription = null, tint = RoyalBlue)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Open Family App",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = RoyalBlue
                        )
                    }
                }
            }
        }

        // 5. COLLAPSIBLE "MORE / ADVANCED SETTINGS" TOGGLE
        item {
            HighContrastCard(
                borderColor = if (showAdvanced) RoyalBlue else MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .clickable { showAdvanced = !showAdvanced }
                    .testTag("toggle_advanced_settings_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "More settings",
                        tint = RoyalBlue,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "More Settings (Advanced)",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (showAdvanced) "Tap to hide extra options" else "Sensors, timer, test mode, cloud backup",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (showAdvanced) "Hide advanced" else "Show advanced",
                        tint = RoyalBlue,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }

        // ADVANCED SETTINGS (HIDDEN BY DEFAULT FOR ZERO CLUTTER)
        if (showAdvanced) {
            // Fall Sensitivity & Auto Fall Detection
            item {
                HighContrastCard {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Fall Detection Sensitivity", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        SettingToggleRow(
                            title = "Automatic Fall Detection",
                            subtitle = "Uses phone motion sensors to detect hard falls.",
                            checked = settings.fallDetectionEnabled,
                            onCheckedChange = onToggleFallDetection,
                            testTag = "settings_fall_detection_switch"
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SensitivityPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = settings.sensitivityPreset == preset,
                                    onClick = { onSelectSensitivity(preset) },
                                    label = { Text(preset.displayLabel) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SoftMintSurface,
                                        selectedLabelColor = DeepForestTeal
                                    ),
                                    modifier = Modifier.testTag("sensitivity_${preset.name}")
                                )
                            }
                        }
                        Text(
                            text = settings.sensitivityPreset.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Countdown & SMS Follow-Up Settings
            item {
                HighContrastCard {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Alert Timer & SMS Follow-Up", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Time before SMS sends automatically:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(60, 120, 180).forEach { sec ->
                                val label = when (sec) {
                                    60 -> "1 min"
                                    120 -> "2 min"
                                    else -> "3 min"
                                }
                                FilterChip(
                                    selected = settings.countdownDurationSec == sec,
                                    onClick = { onSelectCountdownSec(sec) },
                                    label = { Text(label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SoftMintSurface,
                                        selectedLabelColor = DeepForestTeal
                                    ),
                                    modifier = Modifier.testTag("countdown_${sec}s")
                                )
                            }
                        }

                        HorizontalDivider()

                        Text("SMS Follow-Up Interval (until contact replies OK)", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 3, 5).forEach { min ->
                                FilterChip(
                                    selected = settings.smsReminderIntervalMin == min,
                                    onClick = { onSelectSmsReminderInterval(min) },
                                    label = { Text("Every $min min") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SoftMintSurface,
                                        selectedLabelColor = DeepForestTeal
                                    ),
                                    modifier = Modifier.testTag("sms_interval_${min}m")
                                )
                            }
                        }

                        Text("Max Follow-Up Reminders", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 3, 5).forEach { count ->
                                FilterChip(
                                    selected = settings.smsMaxRemindersPerRecipient == count,
                                    onClick = { onSelectSmsMaxReminders(count) },
                                    label = { Text("$count×") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SoftMintSurface,
                                        selectedLabelColor = DeepForestTeal
                                    ),
                                    modifier = Modifier.testTag("sms_max_reminders_$count")
                                )
                            }
                        }
                    }
                }
            }

            // Live 4-Sensor Diagnostics
            item {
                HighContrastCard(modifier = Modifier.testTag("sensor_diagnostics_card")) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Sensors,
                                contentDescription = "Sensor Diagnostics",
                                tint = DeepForestTeal,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Motion Sensor Status", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }

                        SensorDiagRow(
                            name = "Accelerometer",
                            available = permissions.hasAccelerometer,
                            active = sensorDiagnostics.accelerometerActive,
                            reading = String.format(Locale.US, "%.2f m/s²", sensorDiagnostics.accelMagnitudeMs2)
                        )
                        SensorDiagRow(
                            name = "Gyroscope",
                            available = permissions.hasGyroscope,
                            active = sensorDiagnostics.gyroscopeActive,
                            reading = String.format(Locale.US, "%.2f rad/s", sensorDiagnostics.gyroSpeedRadPerSec)
                        )
                        SensorDiagRow(
                            name = "Gravity Sensor",
                            available = permissions.hasGravitySensor,
                            active = sensorDiagnostics.gravityActive,
                            reading = sensorDiagnostics.gravityName
                        )
                        SensorDiagRow(
                            name = "Linear Acceleration",
                            available = permissions.hasLinearAccelerationSensor,
                            active = sensorDiagnostics.linearAccelActive,
                            reading = String.format(Locale.US, "%.2f m/s²", sensorDiagnostics.linearAccelMagnitudeMs2)
                        )
                    }
                }
            }

            // Safe Test Mode
            item {
                HighContrastCard(
                    containerColor = SoftAmberSurface.copy(alpha = 0.55f),
                    borderColor = WarmAmberOchre
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Practice / Test Mode",
                            style = MaterialTheme.typography.titleLarge,
                            color = OnSoftAmber,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 30, 120).forEach { sec ->
                                FilterChip(
                                    selected = testCountdownSec == sec,
                                    onClick = { testCountdownSec = sec },
                                    label = { Text("${sec}s") }
                                )
                            }
                        }
                        SettingToggleRow(
                            title = "Practice Only (No Real SMS)",
                            subtitle = if (testDryRun) "Safe test without sending SMS" else "Will send real SMS if not cancelled",
                            checked = testDryRun,
                            onCheckedChange = { testDryRun = it },
                            testTag = "test_dry_run_switch"
                        )
                        Button(
                            onClick = { onTriggerSafeTest(testDirection, testDryRun, testCountdownSec) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("start_safe_test_button"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = WarmAmberOchre)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (testDryRun) "Start Safe Practice" else "Start Live SMS Test",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Detailed Permissions & System Settings
            item {
                HighContrastCard {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Detailed Permissions", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        PermissionCheckRow("Send SMS", permissions.sendSmsGranted)
                        PermissionCheckRow("Receive SMS (OK Reply)", permissions.receiveSmsGranted)
                        PermissionCheckRow("Location (GPS)", permissions.hasAnyLocation)
                        PermissionCheckRow("Background Location", permissions.backgroundLocationGranted)
                        PermissionCheckRow("Notifications", permissions.notificationsGranted)
                        PermissionCheckRow("Exact Alarms", permissions.exactAlarmGranted)
                        PermissionCheckRow("GPS Turned On", permissions.gpsEnabled)
                        PermissionCheckRow("SIM Card Ready", permissions.simReady)
                        PermissionCheckRow("Battery Unrestricted", permissions.ignoringBatteryOptimizations)

                        if (permissions.hasAnyLocation && !permissions.backgroundLocationGranted) {
                            OutlinedButton(
                                onClick = onRequestBackgroundLocation,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_background_location_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Allow Background Location")
                            }
                        }
                        if (!permissions.exactAlarmGranted) {
                            OutlinedButton(
                                onClick = onOpenExactAlarmSettings,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_exact_alarm_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Filled.Alarm, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Allow Exact Alarms")
                            }
                        }
                        if (!permissions.gpsEnabled) {
                            OutlinedButton(
                                onClick = onOpenLocationSettings,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Turn On GPS")
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenBatterySettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_battery_optimization_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.BatteryAlert, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Battery Settings")
                        }
                        OutlinedButton(
                            onClick = onOpenAppSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("App Permissions")
                        }
                    }
                }
            }

            // Cloud Backup & Authorized Family Caregivers
            item {
                GoogleAccountCard(
                    currentUser = currentUser,
                    title = "Cloud Backup & Sync",
                    signedOutDescription = "Sign in with Google to back up your data and share live status with authorized family.",
                    onSignedIn = onSignedIn,
                    onSignedOut = onSignedOut
                )
            }

            item {
                HighContrastCard {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Family Caregiver Emails", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        SettingToggleRow(
                            title = "Let Family Add Medicines",
                            subtitle = "Authorized relatives can help manage medicines.",
                            checked = settings.allowFamilyMedicineManagement,
                            onCheckedChange = onToggleAllowFamilyMedicine,
                            testTag = "allow_family_medicine_switch"
                        )
                        OutlinedTextField(
                            value = caregiverEmailInput,
                            onValueChange = { caregiverEmailInput = it; caregiverEmailError = null },
                            label = { Text("Family Google Email") },
                            placeholder = { Text("daughter@gmail.com") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("caregiver_email_input")
                        )
                        if (caregiverEmailError != null) {
                            Text(
                                text = caregiverEmailError!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = EmergencyCrimson
                            )
                        }
                        Button(
                            onClick = {
                                val err = onAddCaregiverEmail(caregiverEmailInput)
                                if (err == null) caregiverEmailInput = "" else caregiverEmailError = err
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("authorize_caregiver_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Allow Family Email", fontWeight = FontWeight.Bold)
                        }
                        settings.authorizedCaregiverEmails.forEach { email ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(email, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = { onRemoveCaregiverEmail(email) },
                                    modifier = Modifier.testTag("revoke_caregiver_$email")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = "Remove $email",
                                        tint = EmergencyCrimson
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // About ElderGuard
            item {
                HighContrastCard(
                    borderColor = ElegantGold.copy(alpha = 0.7f),
                    modifier = Modifier.testTag("about_elderguard_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ElderGuardLogoBadge(size = 56.dp, showGoldRing = true)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.app_tagline),
                                style = MaterialTheme.typography.bodyMedium,
                                color = ElegantGold,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Safety aid — always call 112 for urgent medical emergencies.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SensorDiagRow(
    name: String,
    available: Boolean,
    active: Boolean,
    reading: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (available && active) {
                Text(
                    text = reading,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = when {
                !available -> "Missing"
                active -> "ON"
                else -> "OFF"
            },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = when {
                !available -> EmergencyCrimson
                active -> DeepForestTeal
                else -> WarmAmberOchre
            }
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = DeepForestTeal
            )
        )
    }
}

@Composable
private fun PermissionCheckRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = if (granted) "Ready" else "Needed",
            tint = if (granted) DeepForestTeal else WarmAmberOchre,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (granted) "Ready" else "Needed",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (granted) DeepForestTeal else WarmAmberOchre
        )
    }
}
