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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.domain.CountdownCalculator
import com.example.domain.CountdownState
import com.example.domain.IncidentStatus
import com.example.domain.SmsDeliveryState
import com.example.domain.TriggerSource
import com.example.ui.components.HighContrastCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.DeepForestTeal
import com.example.ui.theme.EmergencyCrimson
import com.example.ui.theme.OnSoftAmber
import com.example.ui.theme.OnSoftCrimson
import com.example.ui.theme.OnSoftMint
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.SoftAmberSurface
import com.example.ui.theme.SoftCrimsonSurface
import com.example.ui.theme.SoftMintSurface
import com.example.ui.theme.WarmAmberOchre

@Composable
fun EmergencyAlertScreen(
    state: CountdownState,
    onConfirmOk: () -> Unit,
    onSendSosNow: () -> Unit,
    onOpenSmsFallback: (List<String>, String) -> Unit,
    onMarkRecipientAcked: (String, String) -> Unit,
    onStopReminders: (String) -> Unit,
    onDismissCompleted: () -> Unit,
    onRetryFailedSms: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isCountdown = state.status == IncidentStatus.COUNTDOWN_ACTIVE
    val progress = if (state.totalDurationSec > 0) {
        (state.remainingSeconds.toFloat() / state.totalDurationSec.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val hasRetryableFailure = !state.isTestDryRun && (
        state.status == IncidentStatus.FAILED ||
            state.status == IncidentStatus.FALLBACK_REQUIRED ||
            state.smsResults.any {
                it.state == SmsDeliveryState.FAILED_GENERIC ||
                    it.state == SmsDeliveryState.NO_SIM_OR_SERVICE ||
                    it.state == SmsDeliveryState.PERMISSION_DENIED
            }
        )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (isCountdown) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.background
            ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            if (state.triggerSource == TriggerSource.TEST_SIMULATION) {
                StatusPill(
                    label = if (state.isTestDryRun) {
                        "SAFE TEST MODE (NO REAL SMS)"
                    } else {
                        "CONTROLLED TEST MODE (REAL SMS ENABLED)"
                    },
                    containerColor = SoftAmberSurface,
                    contentColor = OnSoftAmber
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            val isLiveShare = state.triggerSource == TriggerSource.LIVE_LOCATION_SHARE
            val headerTint = if (isLiveShare) DeepForestTeal else EmergencyCrimson
            Icon(
                imageVector = if (isLiveShare) Icons.Filled.MyLocation else Icons.Filled.Warning,
                contentDescription = if (isLiveShare) "Live location SMS" else "Emergency alert",
                tint = headerTint,
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = when {
                    isCountdown -> "POSSIBLE EMERGENCY DETECTED"
                    isLiveShare -> "LIVE LOCATION SMS — ${state.status.displayLabel.uppercase()}"
                    else -> state.status.displayLabel
                },
                style = MaterialTheme.typography.headlineLarge,
                color = headerTint,
                textAlign = TextAlign.Center
            )
        }

        if (isCountdown) {
            item {
                HighContrastCard(
                    containerColor = MaterialTheme.colorScheme.surface,
                    borderColor = EmergencyCrimson
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = CountdownCalculator.formatMmSs(state.remainingSeconds),
                            fontSize = 72.sp,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.displayLarge,
                            color = EmergencyCrimson,
                            modifier = Modifier.testTag("countdown_timer_text")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(12.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            color = EmergencyCrimson,
                            trackColor = SoftCrimsonSurface
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = stringResource(R.string.emergency_prompt_message),
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Surface(
                            color = SoftAmberSurface,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Possible fall direction: ${state.fallDirection.displayLabel}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = OnSoftAmber
                                )
                                Text(
                                    text = stringResource(R.string.direction_disclaimer),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OnSoftAmber,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Large Green I'M FINE button
            item {
                Button(
                    onClick = onConfirmOk,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(86.dp)
                        .testTag("emergency_i_am_ok_button"),
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DeepForestTeal,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = stringResource(R.string.emergency_button_ok),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Cancel alert — do not send SMS or location",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }
            }

            // Large Red EMERGENCY button
            item {
                Button(
                    onClick = onSendSosNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(86.dp)
                        .testTag("emergency_send_sos_now_button"),
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmergencyCrimson,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = stringResource(R.string.emergency_button_sos_now),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Send emergency SMS & live location immediately",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.92f)
                        )
                    }
                }
            }
        } else {
            // Post-dispatch real status & individual contact OK acknowledgement report
            item {
                HighContrastCard(
                    containerColor = MaterialTheme.colorScheme.surface,
                    borderColor = if (state.status == IncidentStatus.ALERT_DELIVERED ||
                        state.status == IncidentStatus.ALERT_SENT_TO_CARRIER
                    ) DeepForestTeal else WarmAmberOchre
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Real SMS & Live Location Status",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = state.statusMessage.ifBlank { state.status.displayLabel },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (state.remindersRunning) {
                            Text(
                                text = "Each contact's reminders stop independently when they reply \"OK\" by SMS (or when you mark them acknowledged below).",
                                style = MaterialTheme.typography.bodySmall,
                                color = DeepForestTeal
                            )
                        }
                    }
                }
            }

            items(state.smsResults, key = { it.contactId }) { item ->
                val (pillBg, pillFg) = when {
                    item.acknowledged -> SoftMintSurface to OnSoftMint
                    item.state == SmsDeliveryState.DELIVERED_CONFIRMED -> SoftMintSurface to OnSoftMint
                    item.state == SmsDeliveryState.SENT_ACCEPTED ||
                        item.state == SmsDeliveryState.QUEUED ||
                        item.state == SmsDeliveryState.DRY_RUN_TEST -> SoftAmberSurface to OnSoftAmber
                    else -> SoftCrimsonSurface to OnSoftCrimson
                }
                val ackBadgeLabel = when {
                    item.acknowledged && item.acknowledgedVia == "SMS_OK" -> "Acknowledged (OK)"
                    item.acknowledged -> "Acknowledged (Manual)"
                    else -> item.state.displayLabel
                }
                HighContrastCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.contactName,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = item.phoneNumber,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(
                                label = ackBadgeLabel,
                                containerColor = pillBg,
                                contentColor = pillFg
                            )
                        }

                        if (item.detail.isNotBlank()) {
                            Text(
                                text = item.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (!state.isTestDryRun && state.triggerSource != TriggerSource.LIVE_LOCATION_SHARE) {
                            val reminderLine = when {
                                item.acknowledged -> "Reminders stopped for ${item.contactName}."
                                item.remindersStopped -> "Reminders stopped (unacknowledged)."
                                item.reminderCountSent > 0 ->
                                    "Waiting for \"OK\" reply • Follow-up reminder ${item.reminderCountSent}/${item.maxReminders} sent"
                                else -> "Waiting for \"OK\" reply • Automatic follow-ups active (max ${item.maxReminders})"
                            }
                            Text(
                                text = reminderLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (item.acknowledged) DeepForestTeal else OnSoftAmber
                            )
                            if (!item.acknowledged) {
                                OutlinedButton(
                                    onClick = { onMarkRecipientAcked(state.incidentId, item.contactId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("manual_ack_${item.contactId}"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Mark ${item.contactName} Acknowledged")
                                }
                            }
                        }
                    }
                }
            }

            if (hasRetryableFailure) {
                item {
                    Button(
                        onClick = { onRetryFailedSms(state.incidentId) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .testTag("retry_failed_sms_button"),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RoyalBlue,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Retry Sending SMS",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }

            if (state.remindersRunning) {
                item {
                    OutlinedButton(
                        onClick = { onStopReminders(state.incidentId) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("stop_all_sms_reminders_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(
                            text = "Stop All Follow-Up SMS Reminders",
                            color = EmergencyCrimson,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            if (state.fallbackMessageBody != null && state.fallbackPhoneNumbers.isNotEmpty()) {
                item {
                    Button(
                        onClick = {
                            onOpenSmsFallback(state.fallbackPhoneNumbers, state.fallbackMessageBody)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .testTag("open_sms_fallback_button"),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmergencyCrimson,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Filled.Sms, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Open Messages App (SMS Fallback)",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onDismissCompleted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .testTag("dismiss_emergency_summary_button"),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text(
                        text = "Return to ElderGuard Home",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
