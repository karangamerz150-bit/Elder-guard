package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.MedicineDoseLogEntity
import com.example.data.local.MedicineEntity
import com.example.domain.MedicineDoseStatus
import com.example.domain.MedicineScheduleHelper
import com.example.ui.components.AnimatedPressButton
import com.example.ui.components.HighContrastCard
import com.example.ui.components.MobileTimePicker12HourDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.Time12HourSelectorCard
import com.example.ui.theme.DeepForestTeal
import com.example.ui.theme.EmergencyCrimson
import com.example.ui.theme.OnSoftAmber
import com.example.ui.theme.OnSoftCrimson
import com.example.ui.theme.OnSoftMint
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.SoftAmberSurface
import com.example.ui.theme.SoftCrimsonSurface
import com.example.ui.theme.SoftMintSurface
import com.example.ui.theme.SoftRoyalSurface
import com.example.ui.theme.WarmAmberOchre
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class MedicineViewTab {
    TODAY,
    HISTORY
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MedicineScreen(
    medicines: List<MedicineEntity>,
    doseLogs: List<MedicineDoseLogEntity>,
    remindersEnabled: Boolean,
    exactAlarmGranted: Boolean,
    onEnsureTodayLogs: () -> Unit,
    onSaveMedicine: (
        existingId: String?,
        name: String,
        timesHHmm: List<String>,
        startDateKey: String,
        endDateKey: String?,
        instructions: String
    ) -> String?,
    onTogglePaused: (MedicineEntity) -> Unit,
    onDeleteMedicine: (MedicineEntity) -> Unit,
    onAcknowledgeSingleDose: (String) -> Unit,
    onAcknowledgeSlotGroup: (String, String) -> Unit,
    onTestVoice: (String) -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(MedicineViewTab.TODAY) }
    var showEditorDialog by remember { mutableStateOf(false) }
    var editingMedicine by remember { mutableStateOf<MedicineEntity?>(null) }
    var deletingMedicine by remember { mutableStateOf<MedicineEntity?>(null) }

    val todayKey = remember { MedicineScheduleHelper.todayDateKey() }

    LaunchedEffect(medicines) {
        onEnsureTodayLogs()
    }

    val todayLogsBySlot = remember(doseLogs, todayKey) {
        doseLogs
            .filter { it.scheduledDateKey == todayKey }
            .sortedWith(compareBy({ it.scheduledTimeHHmm }, { it.medicineName }))
            .groupBy { it.scheduledTimeHHmm }
    }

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
                        .background(RoyalBlue),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Medication,
                        contentDescription = "Medicines",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.section_medication_care),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Your daily medicine alarms",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (!remindersEnabled) {
            item {
                HighContrastCard(
                    containerColor = SoftAmberSurface,
                    borderColor = WarmAmberOchre
                ) {
                    Text(
                        text = "Medicine alarms are OFF. Turn them ON in Settings.",
                        style = MaterialTheme.typography.titleMedium,
                        color = OnSoftAmber,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        if (!exactAlarmGranted) {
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
                        Text(
                            text = "Allow exact alarms so medicine rings on time",
                            style = MaterialTheme.typography.bodyLarge,
                            color = OnSoftAmber,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = onOpenExactAlarmSettings,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("open_exact_alarm_settings_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = WarmAmberOchre,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Allow", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // GIANT ADD MEDICINE BUTTON + SIMPLE 2-BUTTON SWITCHER
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AnimatedPressButton(
                    onClick = {
                        editingMedicine = null
                        showEditorDialog = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .testTag("add_medicine_button"),
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalBlue,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(30.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Add Medicine",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = selectedTab == MedicineViewTab.TODAY,
                        onClick = { selectedTab = MedicineViewTab.TODAY },
                        label = {
                            Text(
                                text = "Today",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = RoyalBlue,
                            selectedLabelColor = Color.White
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("medicine_tab_today")
                    )
                    FilterChip(
                        selected = selectedTab == MedicineViewTab.HISTORY,
                        onClick = { selectedTab = MedicineViewTab.HISTORY },
                        label = {
                            Text(
                                text = "History",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = RoyalBlue,
                            selectedLabelColor = Color.White
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("medicine_tab_history")
                    )
                }
            }
        }

        if (selectedTab == MedicineViewTab.TODAY) {
            if (todayLogsBySlot.isEmpty() && medicines.isEmpty()) {
                item {
                    HighContrastCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Medication,
                                contentDescription = "No medicines yet",
                                tint = RoyalBlue,
                                modifier = Modifier.size(56.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "No Medicines Yet",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Tap the blue Add Medicine button above.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                if (todayLogsBySlot.isNotEmpty()) {
                    item {
                        Text(
                            text = "Today's Medicines",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    todayLogsBySlot.forEach { (timeHHmm, slotLogs) ->
                        item(key = "slot_${todayKey}_$timeHHmm") {
                            val unacked = slotLogs.filter {
                                it.status != MedicineDoseStatus.ACKNOWLEDGED.name
                            }
                            HighContrastCard(
                                borderColor = if (unacked.isEmpty()) DeepForestTeal else RoyalBlue
                            ) {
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
                                            text = MedicineScheduleHelper.formatDisplayTime(timeHHmm),
                                            fontSize = 26.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = RoyalBlue
                                        )
                                        StatusPill(
                                            label = if (unacked.isEmpty()) "Taken ✓" else "${unacked.size} To Take",
                                            containerColor = if (unacked.isEmpty()) SoftMintSurface else SoftAmberSurface,
                                            contentColor = if (unacked.isEmpty()) OnSoftMint else OnSoftAmber
                                        )
                                    }

                                    slotLogs.forEach { log ->
                                        val status = MedicineDoseStatus.fromNameSafe(log.status)
                                        val (pillLabel, pillBg, pillFg) = when (status) {
                                            MedicineDoseStatus.ACKNOWLEDGED -> Triple("Taken ✓", SoftMintSurface, OnSoftMint)
                                            MedicineDoseStatus.NOT_ACKNOWLEDGED -> Triple("Missed", SoftCrimsonSurface, OnSoftCrimson)
                                            MedicineDoseStatus.REMINDER_ACTIVE -> Triple("Take Now", SoftAmberSurface, OnSoftAmber)
                                            MedicineDoseStatus.UPCOMING -> Triple("Upcoming", SoftRoyalSurface, RoyalBlue)
                                        }
                                        HorizontalDivider()
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = log.medicineName,
                                                    fontSize = 21.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                if (log.instructions.isNotBlank()) {
                                                    Text(
                                                        text = log.instructions,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                if (log.acknowledgedAtMs != null) {
                                                    Text(
                                                        text = "Taken at ${formatMedTime(log.acknowledgedAtMs)}",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = DeepForestTeal,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            StatusPill(
                                                label = pillLabel,
                                                containerColor = pillBg,
                                                contentColor = pillFg
                                            )
                                        }

                                        if (status != MedicineDoseStatus.ACKNOWLEDGED) {
                                            AnimatedPressButton(
                                                onClick = { onAcknowledgeSingleDose(log.id) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(58.dp)
                                                    .testTag("today_ok_single_${log.id}"),
                                                shape = RoundedCornerShape(18.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = DeepForestTeal,
                                                    contentColor = Color.White
                                                )
                                            ) {
                                                Icon(
                                                    Icons.Filled.CheckCircle,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(26.dp)
                                                )
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Text(
                                                    text = stringResource(R.string.medicine_button_ok_single),
                                                    fontSize = 18.sp,
                                                    fontWeight = FontWeight.ExtraBold
                                                )
                                            }
                                        }
                                    }

                                    if (unacked.size >= 2) {
                                        HorizontalDivider()
                                        OutlinedButton(
                                            onClick = { onAcknowledgeSlotGroup(todayKey, timeHHmm) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                                .testTag("today_ok_all_$timeHHmm"),
                                            shape = RoundedCornerShape(16.dp)
                                        ) {
                                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = DeepForestTeal)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "All Medicines Taken ✓",
                                                color = DeepForestTeal,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // MY MEDICINES LIST
                if (medicines.isNotEmpty()) {
                    item {
                        Text(
                            text = "My Medicines (${medicines.size})",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    items(medicines, key = { it.id }) { med ->
                        val timesFormatted = MedicineScheduleHelper.parseTimesCsv(med.scheduledTimesCsv)
                            .joinToString("  •  ") { MedicineScheduleHelper.formatDisplayTime(it) }
                        HighContrastCard(
                            borderColor = if (med.paused) WarmAmberOchre else DeepForestTeal,
                            modifier = Modifier.testTag("saved_med_card_${med.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = med.name,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    StatusPill(
                                        label = if (med.paused) "Paused" else "ON",
                                        containerColor = if (med.paused) SoftAmberSurface else SoftMintSurface,
                                        contentColor = if (med.paused) OnSoftAmber else OnSoftMint
                                    )
                                }

                                Text(
                                    text = timesFormatted,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RoyalBlue
                                )
                                if (med.instructions.isNotBlank()) {
                                    Text(
                                        text = med.instructions,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onTestVoice(med.name) },
                                        modifier = Modifier.height(48.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = "Hear voice for ${med.name}",
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Hear", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { onTogglePaused(med) },
                                        modifier = Modifier.height(48.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (med.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (med.paused) "Turn ON" else "Pause", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            editingMedicine = med
                                            showEditorDialog = true
                                        },
                                        modifier = Modifier.height(48.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Edit,
                                            contentDescription = "Edit ${med.name}",
                                            tint = DeepForestTeal,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Edit", color = DeepForestTeal, fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { deletingMedicine = med },
                                        modifier = Modifier.height(48.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "Delete ${med.name}",
                                            tint = EmergencyCrimson,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Delete", color = EmergencyCrimson, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // HISTORY TAB
            if (doseLogs.isEmpty()) {
                item {
                    HighContrastCard {
                        Text(
                            text = "No medicine history yet.",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp)
                        )
                    }
                }
            } else {
                items(doseLogs, key = { it.id }) { log ->
                    val status = MedicineDoseStatus.fromNameSafe(log.status)
                    val (pillLabel, pillBg, pillFg) = when (status) {
                        MedicineDoseStatus.ACKNOWLEDGED -> Triple("Taken ✓", SoftMintSurface, OnSoftMint)
                        MedicineDoseStatus.NOT_ACKNOWLEDGED -> Triple("Missed", SoftCrimsonSurface, OnSoftCrimson)
                        else -> Triple("Waiting", SoftAmberSurface, OnSoftAmber)
                    }
                    HighContrastCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = log.medicineName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusPill(
                                    label = pillLabel,
                                    containerColor = pillBg,
                                    contentColor = pillFg
                                )
                            }
                            Text(
                                text = "${log.scheduledDateKey}  •  ${MedicineScheduleHelper.formatDisplayTime(log.scheduledTimeHHmm)}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (log.acknowledgedAtMs != null) {
                                Text(
                                    text = "Taken at ${formatMedDateTime(log.acknowledgedAtMs)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = DeepForestTeal,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditorDialog) {
        MedicineEditorDialog(
            existing = editingMedicine,
            onDismiss = { showEditorDialog = false },
            onSave = { name, times, start, end, notes ->
                val error = onSaveMedicine(editingMedicine?.id, name, times, start, end, notes)
                if (error == null) {
                    showEditorDialog = false
                }
                error
            }
        )
    }

    val toDelete = deletingMedicine
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { deletingMedicine = null },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "Delete ${toDelete.name}?",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Text(
                    text = "Alarms for ${toDelete.name} will stop.",
                    style = MaterialTheme.typography.bodyLarge
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteMedicine(toDelete)
                        deletingMedicine = null
                    },
                    modifier = Modifier.height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmergencyCrimson)
                ) {
                    Text("YES, DELETE", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { deletingMedicine = null },
                    modifier = Modifier.height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("CANCEL", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MedicineEditorDialog(
    existing: MedicineEntity?,
    onDismiss: () -> Unit,
    onSave: (String, List<String>, String, String?, String) -> String?
) {
    val defaultTimes = listOf("08:00", "13:30", "20:00", "22:00")
    val initialTimes = remember(existing) {
        existing?.let { MedicineScheduleHelper.parseTimesCsv(it.scheduledTimesCsv) }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf("08:00")
    }

    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var timesPerDay by remember(existing) { mutableIntStateOf(initialTimes.size.coerceIn(1, 4)) }
    val timeFields = remember(existing) {
        mutableStateListOf<String>().apply {
            addAll(initialTimes)
            while (size < 4) add(defaultTimes[size])
        }
    }
    var activeTimePickerIndex by remember { mutableStateOf<Int?>(null) }
    var startDate by remember(existing) {
        mutableStateOf(existing?.startDateKey ?: MedicineScheduleHelper.todayDateKey())
    }
    var endDate by remember(existing) { mutableStateOf(existing?.endDateKey ?: "") }
    var showMoreOptions by remember(existing) {
        mutableStateOf(initialTimes.size > 1 || !existing?.endDateKey.isNullOrBlank())
    }
    var instructions by remember(existing) { mutableStateOf(existing?.instructions ?: "") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = if (existing == null) "Add Medicine" else "Edit Medicine",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text("Medicine Name") },
                    placeholder = { Text("e.g. BP Tablet") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("medicine_name_input")
                )

                for (i in 0 until timesPerDay) {
                    val slotLabel = if (timesPerDay == 1) {
                        "Reminder Time"
                    } else {
                        "Time ${i + 1}"
                    }
                    Time12HourSelectorCard(
                        label = slotLabel,
                        timeHHmm = timeFields[i],
                        onClick = {
                            errorMsg = null
                            activeTimePickerIndex = i
                        },
                        modifier = Modifier.testTag("medicine_time_picker_card_$i")
                    )
                }

                OutlinedTextField(
                    value = instructions,
                    onValueChange = { instructions = it; errorMsg = null },
                    label = { Text("Note (Optional)") },
                    placeholder = { Text("e.g. After food") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("medicine_notes_input")
                )

                TextButton(
                    onClick = { showMoreOptions = !showMoreOptions },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (showMoreOptions) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (showMoreOptions) "Hide Extra Options" else "More Times or Dates",
                        fontWeight = FontWeight.Bold
                    )
                }

                if (showMoreOptions) {
                    Text(
                        text = "How many times each day?",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (1..4).forEach { count ->
                            FilterChip(
                                selected = timesPerDay == count,
                                onClick = { timesPerDay = count; errorMsg = null },
                                label = { Text("$count×", fontWeight = FontWeight.Bold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = RoyalBlue,
                                    selectedLabelColor = Color.White
                                ),
                                modifier = Modifier.testTag("times_per_day_$count")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = startDate,
                        onValueChange = { startDate = it; errorMsg = null },
                        label = { Text("Start Date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = endDate,
                        onValueChange = { endDate = it; errorMsg = null },
                        label = { Text("End Date (Optional)") },
                        placeholder = { Text("Leave blank for every day") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = EmergencyCrimson,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val activeTimes = (0 until timesPerDay).map { timeFields[it] }
                    val err = onSave(name, activeTimes, startDate, endDate.ifBlank { null }, instructions)
                    if (err != null) {
                        errorMsg = err
                    }
                },
                modifier = Modifier
                    .height(54.dp)
                    .testTag("save_medicine_confirm_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RoyalBlue,
                    contentColor = Color.White
                )
            ) {
                Text("SAVE", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.height(54.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("CANCEL", fontWeight = FontWeight.Bold)
            }
        }
    )

    val pickerIdx = activeTimePickerIndex
    if (pickerIdx != null && pickerIdx in timeFields.indices) {
        MobileTimePicker12HourDialog(
            initialTimeHHmm = timeFields[pickerIdx],
            title = if (timesPerDay == 1) "Pick Time" else "Pick Time ${pickerIdx + 1}",
            onDismiss = { activeTimePickerIndex = null },
            onConfirmHHmm = { chosenHHmm ->
                timeFields[pickerIdx] = chosenHHmm
                activeTimePickerIndex = null
                errorMsg = null
            }
        )
    }
}

private fun formatMedTime(epochMs: Long): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(epochMs))

private fun formatMedDateTime(epochMs: Long): String =
    SimpleDateFormat("MMM d • h:mm a", Locale.getDefault()).format(Date(epochMs))
