package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ElderGuardApp
import com.example.data.cloud.CareCircleStatus
import com.example.data.cloud.CloudMedicine
import com.example.domain.MedicineScheduleHelper
import com.example.ui.CaregiverUiState
import com.example.ui.CaregiverViewModel
import com.example.ui.components.ElderSectionHeader
import com.example.ui.components.GoogleAccountCard
import com.example.ui.components.HighContrastCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.DeepForestTeal
import com.example.ui.theme.EmergencyCrimson
import com.example.ui.theme.OnSoftAmber
import com.example.ui.theme.OnSoftCrimson
import com.example.ui.theme.OnSoftMint
import com.example.ui.theme.SoftAmberSurface
import com.example.ui.theme.SoftCrimsonSurface
import com.example.ui.theme.SoftMintSurface
import com.example.ui.theme.WarmAmberOchre
import com.google.firebase.auth.FirebaseUser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FamilyCaregiverScreen(
    currentUser: FirebaseUser?,
    onSignedIn: () -> Unit,
    onSignedOut: () -> Unit,
    onOpenMapsUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            ElderSectionHeader(
                title = "Family Caregiver Viewer",
                subtitle = "Authorized family members can sign in with Google to view their loved one's private monitoring status, battery level, shared location, and opt-in medicine schedule."
            )
        }

        item {
            GoogleAccountCard(
                currentUser = currentUser,
                title = "Caregiver Google Account",
                signedOutDescription = "Sign in with the Google account that your family member authorized inside their ElderGuard Settings.",
                onSignedIn = onSignedIn,
                onSignedOut = onSignedOut
            )
        }

        if (currentUser != null) {
            val uid = currentUser.uid
            val email = currentUser.email.orEmpty().trim().lowercase()
            if (email.isBlank()) {
                item {
                    HighContrastCard(containerColor = SoftAmberSurface, borderColor = WarmAmberOchre) {
                        Text(
                            text = "Your Google account does not expose an email address needed to match authorized care circles.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = OnSoftAmber,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                item(key = "caregiver_stream_$uid") {
                    key(uid) {
                        AuthenticatedCaregiverFeed(
                            currentUserId = uid,
                            caregiverEmail = email,
                            onOpenMapsUrl = onOpenMapsUrl
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedCaregiverFeed(
    currentUserId: String,
    caregiverEmail: String,
    onOpenMapsUrl: (String) -> Unit
) {
    val caregiverViewModel: CaregiverViewModel = viewModel(
        key = "caregiver_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) as ElderGuardApp
                CaregiverViewModel(
                    repository = app.container.cloudSyncRepository,
                    caregiverEmail = caregiverEmail
                )
            }
        }
    )

    val state by caregiverViewModel.uiState.collectAsStateWithLifecycle()
    val statusMessage by caregiverViewModel.statusMessage.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!statusMessage.isNullOrBlank()) {
            HighContrastCard(containerColor = SoftMintSurface, borderColor = DeepForestTeal) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = statusMessage!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = OnSoftMint,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { caregiverViewModel.clearStatusMessage() }) {
                        Text("OK")
                    }
                }
            }
        }

        when (val ui = state) {
            CaregiverUiState.Loading -> {
                HighContrastCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Checking authorized family circles...", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            is CaregiverUiState.Error -> {
                HighContrastCard(containerColor = SoftCrimsonSurface, borderColor = EmergencyCrimson) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "Unable to Load Family Status",
                            style = MaterialTheme.typography.titleLarge,
                            color = OnSoftCrimson
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = ui.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = OnSoftCrimson
                        )
                    }
                }
            }

            is CaregiverUiState.Success -> {
                if (ui.elders.isEmpty()) {
                    HighContrastCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FamilyRestroom,
                                contentDescription = "No shared elders",
                                tint = DeepForestTeal,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "No Shared Family Profiles Yet",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Ask your loved one to sign in to ElderGuard on their phone and add \"$caregiverEmail\" under Settings -> Authorized Family Caregivers.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    ui.elders.forEach { elder ->
                        ElderStatusCaregiverCard(
                            elder = elder,
                            caregiverViewModel = caregiverViewModel,
                            onOpenMapsUrl = onOpenMapsUrl
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ElderStatusCaregiverCard(
    elder: CareCircleStatus,
    caregiverViewModel: CaregiverViewModel,
    onOpenMapsUrl: (String) -> Unit
) {
    val isAlertActive = elder.activeAlertStatus in setOf(
        "COUNTDOWN_ACTIVE",
        "SOS_DISPATCHING",
        "ALERT_SENT_TO_CARRIER",
        "ALERT_DELIVERED",
        "FALLBACK_REQUIRED"
    )
    val updatedMs = elder.updatedAt?.toDate()?.time
    val updatedLabel = updatedMs?.let { formatDateTime(it) } ?: "Syncing..."

    var showAddMedicineDialog by remember { mutableStateOf(false) }

    HighContrastCard(
        borderColor = if (isAlertActive) EmergencyCrimson else if (elder.monitoringActive) DeepForestTeal else WarmAmberOchre,
        modifier = Modifier.testTag("caregiver_elder_card_${elder.elderUserId}")
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = elder.elderName.ifBlank { "ElderGuard Member" },
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    label = when {
                        isAlertActive -> "EMERGENCY ALERT"
                        elder.monitoringActive -> "Monitoring ON"
                        else -> "Monitoring OFF"
                    },
                    containerColor = when {
                        isAlertActive -> SoftCrimsonSurface
                        elder.monitoringActive -> SoftMintSurface
                        else -> SoftAmberSurface
                    },
                    contentColor = when {
                        isAlertActive -> OnSoftCrimson
                        elder.monitoringActive -> OnSoftMint
                        else -> OnSoftAmber
                    },
                    icon = if (isAlertActive) Icons.Filled.Warning else Icons.Filled.Shield
                )
            }

            Text(
                text = "Status updated: $updatedLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!elder.lastIncidentSummary.isNullOrBlank()) {
                HorizontalDivider()
                Text(
                    text = "Latest Event: ${elder.lastIncidentSummary}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isAlertActive) EmergencyCrimson else MaterialTheme.colorScheme.onSurface
                )
                if (!elder.lastFallDirection.isNullOrBlank()) {
                    Text(
                        text = "Estimated direction: ${elder.lastFallDirection} (not a medical assessment)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (elder.charging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryFull,
                    contentDescription = "Battery",
                    tint = if (elder.batteryPercent >= 20) DeepForestTeal else EmergencyCrimson
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (elder.batteryPercent < 0) {
                        "Battery: Unavailable"
                    } else if (elder.charging) {
                        "Battery: ${elder.batteryPercent}% (Charging)"
                    } else {
                        "Battery: ${elder.batteryPercent}%"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (elder.locationSharingEnabled && elder.latitude != null && elder.longitude != null) {
                val locTs = elder.locationTimestampMs ?: 0L
                val ageMin = if (locTs > 0L) ((System.currentTimeMillis() - locTs).coerceAtLeast(0L) / 60_000L) else -1L
                val freshnessNote = when {
                    ageMin in 0..5 -> "Recent GPS fix ($ageMin min ago)"
                    ageMin > 5 -> "Older GPS fix from ${formatDateTime(locTs)} (not live)"
                    else -> "Shared GPS fix"
                }
                val acc = elder.locationAccuracyMeters?.let { " • ±${it.toInt()}m accuracy" } ?: ""

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.LocationOn, contentDescription = "Location", tint = DeepForestTeal)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "$freshnessNote$acc",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                val url = elder.mapsUrl ?: "https://maps.google.com/?q=${elder.latitude},${elder.longitude}"
                Button(
                    onClick = { onOpenMapsUrl(url) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("caregiver_open_map_${elder.elderUserId}"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Open Shared Location in Google Maps")
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.LocationOff, contentDescription = "Location off", tint = WarmAmberOchre)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (!elder.locationSharingEnabled) {
                            "Location sharing is currently turned OFF by the user."
                        } else {
                            "No GPS location available yet."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Optional Family Caregiver Assisted Medicine Schedule (Only when elder explicitly opted in)
            if (elder.allowFamilyMedicineManagement) {
                HorizontalDivider()
                ElderCaregiverMedicinesSection(
                    elder = elder,
                    caregiverViewModel = caregiverViewModel,
                    onClickAdd = { showAddMedicineDialog = true }
                )
            }
        }
    }

    if (showAddMedicineDialog) {
        CaregiverAddMedicineDialog(
            elderName = elder.elderName.ifBlank { "Family Member" },
            onDismiss = { showAddMedicineDialog = false },
            onSave = { name, times, startDate, endDate, notes ->
                val error = caregiverViewModel.addMedicineForElder(
                    elderUserId = elder.elderUserId,
                    name = name,
                    timesHHmm = times,
                    startDateKey = startDate,
                    endDateKey = endDate,
                    instructions = notes
                )
                if (error == null) {
                    showAddMedicineDialog = false
                }
                error
            }
        )
    }
}

@Composable
private fun ElderCaregiverMedicinesSection(
    elder: CareCircleStatus,
    caregiverViewModel: CaregiverViewModel,
    onClickAdd: () -> Unit
) {
    val medicinesFlow = remember(elder.elderUserId) {
        caregiverViewModel.observeElderMedicines(elder.elderUserId)
    }
    val medicines: List<CloudMedicine> by medicinesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Medication,
                contentDescription = "Shared medicines",
                tint = DeepForestTeal
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Medicine Schedule (Caregiver Assisted)",
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (medicines.isEmpty()) {
            Text(
                text = "No cloud-synced medicines listed yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            medicines.forEach { med ->
                val formattedTimes = MedicineScheduleHelper.parseTimesCsv(med.scheduledTimesCsv)
                    .joinToString(", ") { MedicineScheduleHelper.formatDisplayTime(it) }
                Text(
                    text = "• ${med.name}: $formattedTimes${if (med.paused) " (Paused)" else ""}",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (med.instructions.isNotBlank()) {
                    Text(
                        text = "  Notes: ${med.instructions}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        OutlinedButton(
            onClick = onClickAdd,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("caregiver_add_medicine_${elder.elderUserId}"),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add Prescribed Medicine for ${elder.elderName.ifBlank { "Member" }}")
        }
    }
}

@Composable
private fun CaregiverAddMedicineDialog(
    elderName: String,
    onDismiss: () -> Unit,
    onSave: (name: String, timesHHmm: List<String>, startDateKey: String, endDateKey: String?, instructions: String) -> String?
) {
    var name by remember { mutableStateOf("") }
    var timesCsv by remember { mutableStateOf("08:00") }
    var startDate by remember { mutableStateOf(MedicineScheduleHelper.todayDateKey()) }
    var endDate by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Prescribed Medicine for $elderName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter only medicines prescribed by a doctor. Use 24-hour times separated by commas (e.g., 08:00, 20:00).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMessage = null },
                    label = { Text("Exact Medicine Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = timesCsv,
                    onValueChange = { timesCsv = it; errorMessage = null },
                    label = { Text("Times (HH:mm, comma-separated)") },
                    placeholder = { Text("08:00, 20:00") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = startDate,
                    onValueChange = { startDate = it; errorMessage = null },
                    label = { Text("Start Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = endDate,
                    onValueChange = { endDate = it; errorMessage = null },
                    label = { Text("Optional End Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = instructions,
                    onValueChange = { instructions = it },
                    label = { Text("Optional Doctor Instructions") },
                    placeholder = { Text("e.g., After breakfast") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = EmergencyCrimson
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedTimes = timesCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    errorMessage = onSave(
                        name,
                        parsedTimes,
                        startDate,
                        endDate.takeIf { it.isNotBlank() },
                        instructions
                    )
                }
            ) {
                Text("Save Medicine")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun formatDateTime(epochMs: Long): String =
    SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(epochMs))
