package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.ActiveMedicineReminderGroup
import com.example.domain.MedicineDoseStatus
import com.example.domain.MedicineScheduleHelper
import com.example.ui.components.HighContrastCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.DeepForestTeal
import com.example.ui.theme.OnSoftAmber
import com.example.ui.theme.OnSoftMint
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.SoftAmberSurface
import com.example.ui.theme.SoftMintSurface
import com.example.ui.theme.WarmAmberOchre

@Composable
fun MedicineReminderOverlayScreen(
    group: ActiveMedicineReminderGroup,
    onAcknowledgeSingle: (String) -> Unit,
    onAcknowledgeAllInGroup: () -> Unit,
    onDismissUnacknowledged: () -> Unit,
    onRemindMeAgain: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val unackedCount = group.unacknowledgedDoses.size
    val displayTime12Hour = MedicineScheduleHelper.formatDisplayTime(group.scheduledTimeHHmm)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Icon(
                imageVector = Icons.Filled.Alarm,
                contentDescription = "Medication Care Alarm",
                tint = RoyalBlue,
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "MEDICATION CARE",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            StatusPill(
                label = "Scheduled Time: $displayTime12Hour",
                containerColor = SoftMintSurface,
                contentColor = OnSoftMint,
                icon = Icons.Filled.VolumeUp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (unackedCount > 1) {
                    "You have $unackedCount medicines scheduled for $displayTime12Hour. Tap 'Medicine Taken' on each medicine below or confirm all together."
                } else {
                    "It is time for your scheduled medicine ($displayTime12Hour). Tap 'Medicine Taken' once you have taken it, or tap 'Remind Me Again' for a 5-minute reminder."
                },
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        // Individual cards for EACH medicine in this exact time-slot group
        items(group.doses, key = { it.doseLogId }) { dose ->
            val taken = dose.status == MedicineDoseStatus.ACKNOWLEDGED
            HighContrastCard(
                containerColor = if (taken) SoftMintSurface else MaterialTheme.colorScheme.surface,
                borderColor = if (taken) DeepForestTeal else WarmAmberOchre,
                modifier = Modifier.testTag("active_med_card_${dose.doseLogId}")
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Medication,
                                contentDescription = null,
                                tint = RoyalBlue,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = dose.medicineName,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        StatusPill(
                            label = dose.status.displayLabel,
                            containerColor = if (taken) SoftMintSurface else SoftAmberSurface,
                            contentColor = if (taken) OnSoftMint else OnSoftAmber
                        )
                    }

                    Text(
                        text = "Scheduled: ${MedicineScheduleHelper.formatDisplayTime(dose.scheduledTimeHHmm)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = RoyalBlue,
                        fontWeight = FontWeight.SemiBold
                    )

                    if (dose.instructions.isNotBlank()) {
                        Text(
                            text = "Note: ${dose.instructions}",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (!taken) {
                        Button(
                            onClick = { onAcknowledgeSingle(dose.doseLogId) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp)
                                .testTag("med_ok_single_${dose.doseLogId}"),
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DeepForestTeal,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.medicine_button_ok_single),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Separate combined button ONLY when 2+ unacknowledged medicines share this time slot
        if (unackedCount >= 2) {
            item {
                Button(
                    onClick = onAcknowledgeAllInGroup,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .testTag("med_ok_all_group_button"),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DeepForestTeal,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.medicine_button_ok_all),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Prominent "Remind Me Again" snooze option (schedules real 5-minute AlarmManager snooze)
        item {
            Button(
                onClick = onRemindMeAgain,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .testTag("med_remind_again_button"),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RoyalBlue,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.Snooze,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "${stringResource(R.string.medicine_button_remind_again)} (5 min)",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Secondary honest option to stop alarm WITHOUT falsely marking medicine as taken
        item {
            OutlinedButton(
                onClick = onDismissUnacknowledged,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("med_not_taken_dismiss_button"),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = "Stop Alarm (Mark Not Taken)",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        item {
            HighContrastCard(
                containerColor = SoftAmberSurface.copy(alpha = 0.6f),
                borderColor = WarmAmberOchre
            ) {
                Text(
                    text = MedicineScheduleHelper.MISSED_DOSE_SAFETY_NOTE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnSoftAmber,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}
