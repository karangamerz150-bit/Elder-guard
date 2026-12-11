package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.EmergencyIncidentEntity
import com.example.data.local.EmergencyRecipientAckEntity
import com.example.domain.FallDirection
import com.example.domain.IncidentStatus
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    incidents: List<EmergencyIncidentEntity>,
    recipientAcks: List<EmergencyRecipientAckEntity>,
    onOpenMapsUrl: (String) -> Unit,
    onMarkRecipientAcked: (String, String) -> Unit,
    onStopReminders: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val acksByIncident = remember(recipientAcks) {
        recipientAcks.groupBy { it.incidentId }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(WarmAmberOchre),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = "Alert History",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Alert History",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Past help alerts & shared maps",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (incidents.isEmpty()) {
            item {
                HighContrastCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "All clear",
                            tint = DeepForestTeal,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "All Clear!",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "No emergency alerts yet.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(incidents, key = { it.id }) { incident ->
                IncidentHistoryCard(
                    incident = incident,
                    acks = acksByIncident[incident.id].orEmpty(),
                    onOpenMapsUrl = onOpenMapsUrl,
                    onMarkRecipientAcked = onMarkRecipientAcked,
                    onStopReminders = onStopReminders
                )
            }
        }
    }
}

@Composable
private fun IncidentHistoryCard(
    incident: EmergencyIncidentEntity,
    acks: List<EmergencyRecipientAckEntity>,
    onOpenMapsUrl: (String) -> Unit,
    onMarkRecipientAcked: (String, String) -> Unit,
    onStopReminders: (String) -> Unit
) {
    val status = IncidentStatus.fromNameSafe(incident.status)
    val trigger = TriggerSource.fromNameSafe(incident.triggerSource)
    val direction = FallDirection.fromNameSafe(incident.fallDirection)
    val hasRunningReminders = acks.any { !it.acknowledged && !it.remindersStopped }
    var showDetails by remember(incident.id) { mutableStateOf(false) }

    val simpleTitle = when (trigger) {
        TriggerSource.AUTO_FALL -> "Fall Alert"
        TriggerSource.MANUAL_SOS -> "SOS Help"
        TriggerSource.LIVE_LOCATION_SHARE -> "Location Sent"
        TriggerSource.TEST_SIMULATION -> "Safe Practice"
    }

    val (simpleStatus, pillBg, pillFg) = when (status) {
        IncidentStatus.CANCELLED_BY_USER -> Triple("I'm Fine ✓", SoftMintSurface, OnSoftMint)
        IncidentStatus.ALERT_DELIVERED -> Triple("Delivered ✓", SoftMintSurface, OnSoftMint)
        IncidentStatus.ALERT_SENT_TO_CARRIER -> Triple("SMS Sent", SoftAmberSurface, OnSoftAmber)
        IncidentStatus.SOS_DISPATCHING -> Triple("Sending...", SoftAmberSurface, OnSoftAmber)
        else -> Triple(status.displayLabel, SoftCrimsonSurface, OnSoftCrimson)
    }

    HighContrastCard(modifier = Modifier.testTag("incident_card_${incident.id}")) {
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
                    text = simpleTitle,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    label = simpleStatus,
                    containerColor = pillBg,
                    contentColor = pillFg
                )
            }

            Text(
                text = formatSimpleTime(incident.countdownStartEpochMs),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )

            // Always show active per-contact OK tracking when reminders are running
            if (acks.isNotEmpty() && (hasRunningReminders || showDetails)) {
                HorizontalDivider()
                Text(
                    text = "Family Replies",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                acks.forEach { ack ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ack.contactName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (ack.acknowledged) "Replied OK ✓" else "Waiting for OK",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (ack.acknowledged) DeepForestTeal else OnSoftAmber
                            )
                        }
                        if (ack.acknowledged) {
                            StatusPill(
                                label = "OK ✓",
                                containerColor = SoftMintSurface,
                                contentColor = OnSoftMint
                            )
                        } else {
                            OutlinedButton(
                                onClick = { onMarkRecipientAcked(incident.id, ack.contactId) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("history_mark_ack_${ack.incidentId}_${ack.contactId}"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Mark OK", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (hasRunningReminders) {
                    Button(
                        onClick = { onStopReminders(incident.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("history_stop_reminders_${incident.id}"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmergencyCrimson,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Filled.StopCircle, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Stop Follow-Up SMS", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Big Open Map button if GPS available
            val mapsUrl = incident.mapsUrl
            if (!mapsUrl.isNullOrBlank()) {
                Button(
                    onClick = { onOpenMapsUrl(mapsUrl) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("open_incident_map_${incident.id}"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalBlue,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Filled.LocationOn, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open Map", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Collapsible details
            TextButton(
                onClick = { showDetails = !showDetails },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = if (showDetails) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (showDetails) "Hide Details" else "Show Details",
                    fontWeight = FontWeight.Bold
                )
            }

            if (showDetails) {
                HorizontalDivider()
                if (trigger != TriggerSource.MANUAL_SOS && trigger != TriggerSource.LIVE_LOCATION_SHARE) {
                    DetailLine(label = "Direction", value = direction.displayLabel)
                }
                DetailLine(
                    label = "Contacts",
                    value = incident.recipientSummary.ifBlank { "None" }
                )
                DetailLine(
                    label = "SMS Status",
                    value = incident.smsStatusSummary.ifBlank { status.displayLabel }
                )
                if (incident.batteryPercent >= 0) {
                    DetailLine(label = "Battery", value = "${incident.batteryPercent}%")
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun formatSimpleTime(epochMs: Long): String =
    SimpleDateFormat("MMM d • h:mm a", Locale.getDefault()).format(Date(epochMs))
