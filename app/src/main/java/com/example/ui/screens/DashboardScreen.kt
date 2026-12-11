package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ElderGuardSettings
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.EmergencyIncidentEntity
import com.example.data.local.EmergencyRecipientAckEntity
import com.example.data.local.MedicineDoseLogEntity
import com.example.data.local.MedicineEntity
import com.example.domain.BatterySnapshot
import com.example.domain.MedicineDoseStatus
import com.example.domain.MedicineScheduleHelper
import com.example.domain.MonitoringHealthState
import com.example.domain.MonitoringStatusSnapshot
import com.example.domain.PermissionStatusSnapshot
import com.example.ui.components.AnimatedPressButton
import com.example.ui.components.ElderGuardLogoBadge
import com.example.ui.components.HighContrastCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.DeepForestTeal
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElegantGold
import com.example.ui.theme.EmergencyCrimson
import com.example.ui.theme.LuminousGold
import com.example.ui.theme.OnSoftAmber
import com.example.ui.theme.OnSoftCrimson
import com.example.ui.theme.OnSoftMint
import com.example.ui.theme.OnSoftRoyal
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.RoyalBlueBright
import com.example.ui.theme.SoftAmberSurface
import com.example.ui.theme.SoftCrimsonSurface
import com.example.ui.theme.SoftMintSurface
import com.example.ui.theme.SoftRoyalSurface
import com.example.ui.theme.WarmAmberOchre

@Composable
fun DashboardScreen(
    settings: ElderGuardSettings,
    monitoringStatus: MonitoringStatusSnapshot,
    contacts: List<EmergencyContactEntity>,
    medicines: List<MedicineEntity>,
    doseLogs: List<MedicineDoseLogEntity>,
    incidents: List<EmergencyIncidentEntity>,
    recipientAcks: List<EmergencyRecipientAckEntity>,
    battery: BatterySnapshot,
    permissions: PermissionStatusSnapshot,
    locationBusy: Boolean,
    locationStatusNote: String?,
    onToggleMonitoring: (Boolean) -> Unit,
    onConfirmManualSos: () -> Unit,
    onSendLiveLocationSms: () -> Unit,
    onRefreshGps: () -> Unit,
    onOpenMedicine: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenFamily: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestCorePermissions: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSosConfirmDialog by remember { mutableStateOf(false) }
    var showLiveLocationSmsDialog by remember { mutableStateOf(false) }

    val selectedContacts = remember(contacts) { contacts.filter { it.selectedForAlerts } }
    val primaryContact = remember(contacts) {
        contacts.firstOrNull { it.primaryContact } ?: selectedContacts.firstOrNull()
    }

    val todayKey = remember { MedicineScheduleHelper.todayDateKey() }
    val todayLogs = remember(doseLogs, todayKey) {
        doseLogs.filter { it.scheduledDateKey == todayKey }.sortedBy { it.scheduledTimeHHmm }
    }
    val todayAckedCount = remember(todayLogs) {
        todayLogs.count { it.status == MedicineDoseStatus.ACKNOWLEDGED.name }
    }
    val nextDueLog = remember(todayLogs) {
        todayLogs.firstOrNull {
            it.status == MedicineDoseStatus.REMINDER_ACTIVE.name ||
                it.status == MedicineDoseStatus.UPCOMING.name
        }
    }

    val isTrulyActive = monitoringStatus.healthState == MonitoringHealthState.ACTIVE_MONITORING &&
        monitoringStatus.serviceRunning &&
        monitoringStatus.sensorActive &&
        settings.monitoringEnabled &&
        settings.fallDetectionEnabled

    val hasError = monitoringStatus.healthState == MonitoringHealthState.ERROR_NO_SENSOR ||
        monitoringStatus.healthState == MonitoringHealthState.ERROR_SERVICE_STOPPED ||
        settings.rebootManualActionNeeded

    val greetingText = remember(settings.userName) {
        val cleanName = settings.userName.trim()
        if (cleanName.isNotEmpty()) "Hello, $cleanName!" else "Hello!"
    }

    val needsPermissions = !permissions.sendSmsGranted || !permissions.hasAnyLocation || !permissions.notificationsGranted
    val needsContacts = selectedContacts.isEmpty()

    val medicineBadgeText = when {
        medicines.isEmpty() -> "Tap to Add"
        nextDueLog != null -> "Next ${MedicineScheduleHelper.formatDisplayTime(nextDueLog.scheduledTimeHHmm)}"
        todayLogs.isNotEmpty() && todayAckedCount == todayLogs.size -> "All Taken ✓"
        else -> "${medicines.size} Saved"
    }

    val contactsBadgeText = when {
        primaryContact != null -> primaryContact.name
        else -> "Add Number"
    }

    val mapBadgeText = if (locationBusy) "Sending..." else "Share Location"

    val historyBadgeText = when {
        incidents.isEmpty() -> "All Clear"
        incidents.size == 1 -> "1 Alert"
        else -> "${incidents.size} Alerts"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. FRIENDLY HELLO BAR + BATTERY
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ElderGuardLogoBadge(size = 44.dp, showGoldRing = true)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = greetingText,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    label = "${battery.percent}%",
                    containerColor = if (battery.percent >= 20) SoftRoyalSurface else SoftCrimsonSurface,
                    contentColor = if (battery.percent >= 20) OnSoftRoyal else OnSoftCrimson,
                    icon = if (battery.isCharging) {
                        Icons.Filled.BatteryChargingFull
                    } else {
                        Icons.Filled.BatteryFull
                    },
                    modifier = Modifier.testTag("dashboard_battery_pill")
                )
            }
        }

        // 2. GIANT RED SOS HELP BUTTON
        item {
            AnimatedPressButton(
                onClick = { showSosConfirmDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .testTag("sos_emergency_button"),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmergencyCrimson,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = "Emergency SOS",
                        modifier = Modifier.size(34.dp),
                        tint = Color.White
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SOS HELP",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.8.sp,
                        color = Color.White
                    )
                    Text(
                        text = "Tap to ask family for help",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.92f),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 3. GIANT ONE-TAP SAFETY SHIELD BUTTON (HONEST STATUS)
        item {
            val shieldBrush = when {
                hasError -> Brush.linearGradient(listOf(Color(0xFF8B1A1A), EmergencyCrimson))
                isTrulyActive -> Brush.linearGradient(listOf(DeepNavy, RoyalBlue, RoyalBlueBright))
                else -> Brush.linearGradient(listOf(Color(0xFF283548), Color(0xFF3E4F69)))
            }
            val borderColor = when {
                hasError -> Color(0xFFFCA5A5)
                isTrulyActive -> LuminousGold
                else -> LuminousGold.copy(alpha = 0.55f)
            }
            val titleText = when {
                hasError -> "NEEDS ATTENTION"
                isTrulyActive -> "SAFETY IS ON"
                else -> "SAFETY IS OFF"
            }
            val subtitleText = when {
                settings.rebootManualActionNeeded -> "Phone restarted. Tap to turn on."
                monitoringStatus.healthState == MonitoringHealthState.ERROR_NO_SENSOR -> "Motion sensor not found."
                monitoringStatus.healthState == MonitoringHealthState.ERROR_SERVICE_STOPPED -> "Tap to turn safety back on."
                isTrulyActive -> "Watching for falls right now"
                else -> "Tap this box to turn on"
            }
            val pillLabel = if (isTrulyActive) "TAP TO TURN OFF" else "TAP TO TURN ON"
            val pillBg = if (isTrulyActive) LuminousGold else Color.White
            val pillFg = DeepNavy

            val interactionSource = remember { MutableInteractionSource() }
            val isPressed by interactionSource.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (isPressed) 0.98f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "safety_shield_scale"
            )

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .scale(scale)
                    .clip(RoundedCornerShape(28.dp))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = { onToggleMonitoring(!isTrulyActive) }
                    )
                    .testTag("hero_monitoring_status_card"),
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(2.dp, borderColor),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(shieldBrush)
                        .padding(horizontal = 20.dp, vertical = 20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (hasError) Icons.Filled.ErrorOutline else Icons.Filled.Shield,
                                contentDescription = titleText,
                                tint = if (isTrulyActive) LuminousGold else Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titleText,
                                fontSize = 23.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.92f)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                color = pillBg,
                                contentColor = pillFg,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.testTag("monitoring_toggle_switch")
                            ) {
                                Text(
                                    text = pillLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. SIMPLE 1-STEP FIX BANNER (ONLY SHOWN IF NEEDED)
        if (needsContacts || needsPermissions) {
            item {
                HighContrastCard(
                    containerColor = SoftAmberSurface,
                    borderColor = WarmAmberOchre
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (needsContacts) {
                                    "Add 1 family phone number"
                                } else {
                                    "Allow phone permissions"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = OnSoftAmber,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = if (needsContacts) {
                                    "So we can send help SMS"
                                } else {
                                    "Needed for SMS & GPS map"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = OnSoftAmber
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        AnimatedPressButton(
                            onClick = if (needsContacts) onOpenContacts else onRequestCorePermissions,
                            modifier = Modifier
                                .height(52.dp)
                                .testTag(if (needsContacts) "dashboard_quick_add_contact" else "dashboard_grant_permissions_button"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = WarmAmberOchre,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = if (needsContacts) "Add Now" else "Allow",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // 5. BIG 2x2 PICTURE-BUTTON GRID
        item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    BigPictureTile(
                        title = "Medicines",
                        badge = medicineBadgeText,
                        icon = Icons.Filled.Medication,
                        accentColor = RoyalBlue,
                        badgeBg = SoftRoyalSurface,
                        badgeFg = OnSoftRoyal,
                        onClick = onOpenMedicine,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dashboard_open_medicine_button")
                    )
                    BigPictureTile(
                        title = "Contacts",
                        badge = contactsBadgeText,
                        icon = Icons.Filled.People,
                        accentColor = DeepForestTeal,
                        badgeBg = SoftMintSurface,
                        badgeFg = OnSoftMint,
                        onClick = onOpenContacts,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manage_contacts_link")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    BigPictureTile(
                        title = "Send Map",
                        badge = mapBadgeText,
                        icon = Icons.Filled.LocationOn,
                        accentColor = DeepNavy,
                        badgeBg = SoftRoyalSurface,
                        badgeFg = OnSoftRoyal,
                        isBusy = locationBusy,
                        onClick = { showLiveLocationSmsDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("send_live_location_sms_button")
                    )
                    BigPictureTile(
                        title = "History",
                        badge = historyBadgeText,
                        icon = Icons.Filled.History,
                        accentColor = WarmAmberOchre,
                        badgeBg = SoftAmberSurface,
                        badgeFg = OnSoftAmber,
                        onClick = onOpenHistory,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dashboard_view_history_link")
                    )
                }
            }
        }

        // 6. SIMPLE 2-BUTTON FOOTER (FAMILY APP & SETTINGS)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CompactActionTile(
                    label = "Family App",
                    icon = Icons.Filled.FamilyRestroom,
                    tint = RoyalBlue,
                    onClick = onOpenFamily,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_family_quick_button")
                )
                CompactActionTile(
                    label = "Settings",
                    icon = Icons.Filled.Settings,
                    tint = DeepNavy,
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_settings_quick_button")
                )
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }

    // SUPER-SIMPLE YES / NO SOS CONFIRMATION
    if (showSosConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showSosConfirmDialog = false },
            shape = RoundedCornerShape(26.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(SoftCrimsonSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = EmergencyCrimson,
                        modifier = Modifier.size(38.dp)
                    )
                }
            },
            title = {
                Text(
                    text = "Need Help Now?",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Text(
                    text = if (selectedContacts.isEmpty()) {
                        "Please add a family phone number in Contacts first."
                    } else {
                        "This will start a 2-minute help alert for your family."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )
            },
            confirmButton = {
                AnimatedPressButton(
                    onClick = {
                        showSosConfirmDialog = false
                        if (selectedContacts.isEmpty()) {
                            onOpenContacts()
                        } else {
                            onConfirmManualSos()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("confirm_sos_dialog_button"),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmergencyCrimson,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = if (selectedContacts.isEmpty()) "ADD FAMILY NUMBER" else "YES, SEND HELP",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showSosConfirmDialog = false },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "NO, CANCEL",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }

    // SUPER-SIMPLE YES / NO LOCATION SMS CONFIRMATION
    if (showLiveLocationSmsDialog) {
        AlertDialog(
            onDismissRequest = { showLiveLocationSmsDialog = false },
            shape = RoundedCornerShape(26.dp),
            icon = {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(SoftRoyalSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        tint = RoyalBlue,
                        modifier = Modifier.size(34.dp)
                    )
                }
            },
            title = {
                Text(
                    text = "Send My Location?",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Text(
                    text = if (selectedContacts.isEmpty()) {
                        "Please add a family phone number in Contacts first."
                    } else {
                        "We will text your Google Map link to ${selectedContacts.joinToString { it.name }}."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )
            },
            confirmButton = {
                AnimatedPressButton(
                    onClick = {
                        showLiveLocationSmsDialog = false
                        if (selectedContacts.isEmpty()) {
                            onOpenContacts()
                        } else {
                            onSendLiveLocationSms()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("confirm_live_location_sms_button"),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalBlue,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = if (selectedContacts.isEmpty()) "ADD FAMILY NUMBER" else "YES, SEND MAP",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showLiveLocationSmsDialog = false },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "NO, CANCEL",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }
}

@Composable
private fun BigPictureTile(
    title: String,
    badge: String,
    icon: ImageVector,
    accentColor: Color,
    badgeBg: Color,
    badgeFg: Color,
    onClick: () -> Unit,
    isBusy: Boolean = false,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "picture_tile_scale"
    )

    Card(
        modifier = modifier
            .height(148.dp)
            .scale(scale)
            .clip(RoundedCornerShape(26.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(accentColor),
                contentAlignment = Alignment.Center
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        color = Color.White,
                        strokeWidth = 3.dp
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = if (accentColor == DeepNavy) LuminousGold else Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Surface(
                color = badgeBg,
                contentColor = badgeFg,
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactActionTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .height(66.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
