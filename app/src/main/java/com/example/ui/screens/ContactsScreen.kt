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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.EmergencyContactEntity
import com.example.ui.components.AnimatedPressButton
import com.example.ui.components.HighContrastCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.DeepForestTeal
import com.example.ui.theme.EmergencyCrimson
import com.example.ui.theme.OnSoftMint
import com.example.ui.theme.RoyalBlue
import com.example.ui.theme.SoftMintSurface
import com.example.ui.theme.WarmAmberOchre

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactsScreen(
    contacts: List<EmergencyContactEntity>,
    onSaveContact: (
        existingId: String?,
        name: String,
        phone: String,
        relationship: String,
        primary: Boolean,
        selected: Boolean
    ) -> String?,
    onToggleSelected: (EmergencyContactEntity) -> Unit,
    onSetPrimary: (EmergencyContactEntity) -> Unit,
    onDeleteContact: (EmergencyContactEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingContact by remember { mutableStateOf<EmergencyContactEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var deletingContact by remember { mutableStateOf<EmergencyContactEntity?>(null) }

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
                        .background(DeepForestTeal),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.People,
                        contentDescription = "Family Contacts",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Family Contacts",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "People who get your help SMS (+91)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // GIANT ADD FAMILY BUTTON
        item {
            AnimatedPressButton(
                onClick = {
                    editingContact = null
                    showAddDialog = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .testTag("add_contact_button"),
                shape = RoundedCornerShape(22.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RoyalBlue,
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(30.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Add Family",
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        if (contacts.isEmpty()) {
            item {
                HighContrastCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.People,
                            contentDescription = "No contacts",
                            tint = WarmAmberOchre,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No Family Added Yet",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap the blue Add Family button above to add a phone number.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(contacts, key = { it.id }) { contact ->
                HighContrastCard(
                    borderColor = if (contact.selectedForAlerts) DeepForestTeal else MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.testTag("contact_card_${contact.id}")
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = contact.name,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (contact.relationship.isNotBlank()) {
                                    Text(
                                        text = contact.relationship,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (contact.primaryContact) {
                                StatusPill(
                                    label = "Main ★",
                                    containerColor = SoftMintSurface,
                                    contentColor = OnSoftMint
                                )
                            }
                        }

                        Text(
                            text = contact.phoneNumber,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = RoyalBlue
                        )

                        HorizontalDivider()

                        // CLEAR SEND ALERTS ON/OFF SWITCH
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (contact.selectedForAlerts) "Gets Help SMS: ON" else "Gets Help SMS: OFF",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (contact.selectedForAlerts) DeepForestTeal else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Switch(
                                checked = contact.selectedForAlerts,
                                onCheckedChange = { onToggleSelected(contact) },
                                modifier = Modifier.testTag("select_contact_${contact.id}"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = DeepForestTeal
                                )
                            )
                        }

                        // CLEAR LABELED ACTION BUTTONS
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onSetPrimary(contact) },
                                enabled = !contact.primaryContact,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("set_primary_${contact.id}"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = if (contact.primaryContact) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                    contentDescription = "Main contact",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (contact.primaryContact) "Main" else "Make Main",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    editingContact = contact
                                    showAddDialog = true
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("edit_contact_${contact.id}"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "Edit ${contact.name}",
                                    tint = DeepForestTeal,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Edit", color = DeepForestTeal, fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = { deletingContact = contact },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("delete_contact_${contact.id}"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Delete ${contact.name}",
                                    tint = EmergencyCrimson,
                                    modifier = Modifier.size(18.dp)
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

    if (showAddDialog) {
        ContactEditorDialog(
            initial = editingContact,
            isFirstContact = contacts.isEmpty(),
            onDismiss = { showAddDialog = false },
            onSave = { name, phone, relation, isPrimary, isSelected ->
                val error = onSaveContact(
                    editingContact?.id,
                    name,
                    phone,
                    relation,
                    isPrimary,
                    isSelected
                )
                if (error == null) {
                    showAddDialog = false
                }
                error
            }
        )
    }

    val toDelete = deletingContact
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { deletingContact = null },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "Remove ${toDelete.name}?",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Text(
                    "They will stop getting emergency SMS alerts.",
                    style = MaterialTheme.typography.bodyLarge
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteContact(toDelete)
                        deletingContact = null
                    },
                    modifier = Modifier.height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmergencyCrimson)
                ) {
                    Text("YES, REMOVE", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { deletingContact = null },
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
private fun ContactEditorDialog(
    initial: EmergencyContactEntity?,
    isFirstContact: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean, Boolean) -> String?
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var phone by remember(initial) { mutableStateOf(initial?.phoneNumber ?: "") }
    var relationship by remember(initial) { mutableStateOf(initial?.relationship ?: "") }
    var primary by remember(initial, isFirstContact) { mutableStateOf(initial?.primaryContact ?: isFirstContact) }
    var selected by remember(initial) { mutableStateOf(initial?.selectedForAlerts ?: true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val quickRelations = listOf("Son", "Daughter", "Spouse", "Doctor", "Friend")

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = if (initial == null) "Add Family" else "Edit Contact",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text("Name") },
                    placeholder = { Text("e.g. Rahul") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_name_input")
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it; errorMsg = null },
                    label = { Text("Phone Number (+91)") },
                    placeholder = { Text("98765 43210") },
                    supportingText = { Text("10-digit Indian mobile number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_phone_input")
                )

                Text(
                    text = "Who is this? (Optional)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickRelations.forEach { preset ->
                        FilterChip(
                            selected = relationship.equals(preset, ignoreCase = true),
                            onClick = { relationship = preset },
                            label = { Text(preset, fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = RoyalBlue,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = relationship,
                    onValueChange = { relationship = it },
                    label = { Text("Relation") },
                    placeholder = { Text("Son, Daughter, Neighbor...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_relationship_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Send help SMS", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Switch(checked = selected, onCheckedChange = { selected = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Main contact", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Switch(checked = primary, onCheckedChange = { primary = it })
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
                    val err = onSave(name, phone, relationship, primary, selected)
                    if (err != null) errorMsg = err
                },
                modifier = Modifier
                    .height(54.dp)
                    .testTag("save_contact_dialog_button"),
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
}
