package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "emergency_contacts")
data class EmergencyContactEntity(
    @PrimaryKey val id: String = "contact_${UUID.randomUUID().toString().replace("-", "")}",
    val name: String,
    val phoneNumber: String,
    val relationship: String,
    val primaryContact: Boolean = false,
    val selectedForAlerts: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)
