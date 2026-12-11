package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.EmergencyIncidentEntity
import com.example.domain.BatterySnapshot
import com.example.domain.FallDirection
import com.example.domain.LocationSnapshot
import com.example.domain.PhoneValidator
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        }
        return uid
    }

    fun isSignedIn(): Boolean = !auth.currentUser?.uid.isNullOrBlank()

    suspend fun syncContact(contact: EmergencyContactEntity): Result<Unit> {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) return Result.success(Unit)
        val path = "users/$uid/contacts/${contact.id}"
        return try {
            requireUserId()
            val normalizedPhone = PhoneValidator.normalizeIndianPhoneOrNull(contact.phoneNumber)
                ?: return Result.failure(
                    IllegalArgumentException("Only valid Indian mobile numbers (+91) can be synced.")
                )
            val docRef = db.collection("users").document(uid)
                .collection("contacts").document(contact.id)
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "name" to contact.name.trim().take(80),
                        "phoneNumber" to normalizedPhone,
                        "relationship" to contact.relationship.trim().take(50),
                        "primaryContact" to contact.primaryContact,
                        "selectedForAlerts" to contact.selectedForAlerts,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "name" to contact.name.trim().take(80),
                        "phoneNumber" to normalizedPhone,
                        "relationship" to contact.relationship.trim().take(50),
                        "primaryContact" to contact.primaryContact,
                        "selectedForAlerts" to contact.selectedForAlerts,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteContact(contactId: String): Result<Unit> {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) return Result.success(Unit)
        val path = "users/$uid/contacts/$contactId"
        return try {
            requireUserId()
            db.collection("users").document(uid)
                .collection("contacts").document(contactId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun syncIncident(incident: EmergencyIncidentEntity): Result<Unit> {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) return Result.success(Unit)
        val path = "users/$uid/incidents/${incident.id}"
        return try {
            requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("incidents").document(incident.id)
            val existingSnap = docRef.get().await()

            if (existingSnap.exists()) {
                val existingStatus = existingSnap.getString("status")
                if (existingStatus == "CANCELLED_BY_USER" || existingStatus == "ALERT_DELIVERED") {
                    // Terminal state locked by security rules; skip redundant update
                    return Result.success(Unit)
                }
                val updateMap = mutableMapOf<String, Any?>(
                    "status" to incident.status,
                    "countdownEndEpochMs" to incident.countdownEndEpochMs,
                    "userResponded" to incident.userResponded,
                    "sosActivated" to incident.sosActivated,
                    "smsDispatched" to incident.smsDispatched,
                    "recipientSummary" to incident.recipientSummary.take(300),
                    "smsStatusSummary" to incident.smsStatusSummary.take(500),
                    "latitude" to incident.latitude,
                    "longitude" to incident.longitude,
                    "locationAccuracyMeters" to incident.locationAccuracyMeters?.toDouble(),
                    "locationTimestampMs" to incident.locationTimestampMs,
                    "mapsUrl" to incident.mapsUrl?.take(300),
                    "batteryPercent" to incident.batteryPercent.coerceIn(-1, 100),
                    "charging" to incident.charging,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                @Suppress("UNCHECKED_CAST")
                docRef.update(updateMap as Map<String, Any>).await()
            } else {
                val createMap = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "triggerSource" to incident.triggerSource,
                    "fallDirection" to incident.fallDirection,
                    "status" to incident.status,
                    "countdownDurationSec" to incident.countdownDurationSec.coerceIn(5, 600),
                    "countdownStartEpochMs" to incident.countdownStartEpochMs.coerceAtLeast(0L),
                    "countdownEndEpochMs" to incident.countdownEndEpochMs,
                    "userResponded" to incident.userResponded,
                    "sosActivated" to incident.sosActivated,
                    "smsDispatched" to incident.smsDispatched,
                    "recipientSummary" to incident.recipientSummary.take(300),
                    "smsStatusSummary" to incident.smsStatusSummary.take(500),
                    "latitude" to incident.latitude,
                    "longitude" to incident.longitude,
                    "locationAccuracyMeters" to incident.locationAccuracyMeters?.toDouble(),
                    "locationTimestampMs" to incident.locationTimestampMs,
                    "mapsUrl" to incident.mapsUrl?.take(300),
                    "batteryPercent" to incident.batteryPercent.coerceIn(-1, 100),
                    "charging" to incident.charging,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                @Suppress("UNCHECKED_CAST")
                docRef.set(createMap as Map<String, Any>).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun publishCareCircleStatus(
        elderName: String,
        monitoringActive: Boolean,
        fallDetectionEnabled: Boolean,
        locationSharingEnabled: Boolean,
        battery: BatterySnapshot,
        location: LocationSnapshot?,
        activeAlertStatus: String,
        lastFallDirection: FallDirection?,
        lastIncidentSummary: String?,
        lastIncidentEpochMs: Long?,
        authorizedCaregiverEmails: List<String>,
        allowFamilyMedicineManagement: Boolean = false
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) return Result.success(Unit)
        val path = "care_circles/$uid"
        return try {
            requireUserId()
            val cleanName = elderName.trim().ifEmpty {
                auth.currentUser?.displayName?.trim().orEmpty().ifEmpty { "ElderGuard User" }
            }.take(80)
            val cleanEmails = authorizedCaregiverEmails
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() && it.length <= 120 }
                .distinct()
                .take(10)

            val docRef = db.collection("care_circles").document(uid)
            val existingSnap = docRef.get().await()

            val includeLocation = locationSharingEnabled && location != null

            if (existingSnap.exists()) {
                val updateMap = mutableMapOf<String, Any>(
                    "elderName" to cleanName,
                    "monitoringActive" to monitoringActive,
                    "fallDetectionEnabled" to fallDetectionEnabled,
                    "locationSharingEnabled" to locationSharingEnabled,
                    "batteryPercent" to battery.percent.coerceIn(-1, 100),
                    "charging" to battery.isCharging,
                    "activeAlertStatus" to activeAlertStatus,
                    "authorizedCaregiverEmails" to cleanEmails,
                    "allowFamilyMedicineManagement" to allowFamilyMedicineManagement,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (lastFallDirection != null) {
                    updateMap["lastFallDirection"] = lastFallDirection.name
                }
                if (!lastIncidentSummary.isNullOrBlank()) {
                    updateMap["lastIncidentSummary"] = lastIncidentSummary.take(300)
                }
                if (lastIncidentEpochMs != null && lastIncidentEpochMs >= 0L) {
                    updateMap["lastIncidentEpochMs"] = lastIncidentEpochMs
                }
                if (includeLocation && location != null) {
                    updateMap["latitude"] = location.latitude
                    updateMap["longitude"] = location.longitude
                    if (location.accuracyMeters != null) {
                        updateMap["locationAccuracyMeters"] = location.accuracyMeters.toDouble()
                    }
                    updateMap["locationTimestampMs"] = location.timestampMs
                    updateMap["mapsUrl"] = location.mapsUrl.take(300)
                } else {
                    // Explicitly strip private coordinates whenever location sharing is OFF
                    updateMap["latitude"] = FieldValue.delete()
                    updateMap["longitude"] = FieldValue.delete()
                    updateMap["locationAccuracyMeters"] = FieldValue.delete()
                    updateMap["locationTimestampMs"] = FieldValue.delete()
                    updateMap["mapsUrl"] = FieldValue.delete()
                }
                docRef.update(updateMap).await()
            } else {
                val createMap = mutableMapOf<String, Any?>(
                    "elderUserId" to uid,
                    "elderName" to cleanName,
                    "monitoringActive" to monitoringActive,
                    "fallDetectionEnabled" to fallDetectionEnabled,
                    "locationSharingEnabled" to locationSharingEnabled,
                    "batteryPercent" to battery.percent.coerceIn(-1, 100),
                    "charging" to battery.isCharging,
                    "activeAlertStatus" to activeAlertStatus,
                    "lastFallDirection" to lastFallDirection?.name,
                    "lastIncidentSummary" to lastIncidentSummary?.take(300),
                    "lastIncidentEpochMs" to lastIncidentEpochMs,
                    "latitude" to if (includeLocation) location?.latitude else null,
                    "longitude" to if (includeLocation) location?.longitude else null,
                    "locationAccuracyMeters" to if (includeLocation) location?.accuracyMeters?.toDouble() else null,
                    "locationTimestampMs" to if (includeLocation) location?.timestampMs else null,
                    "mapsUrl" to if (includeLocation) location?.mapsUrl?.take(300) else null,
                    "authorizedCaregiverEmails" to cleanEmails,
                    "allowFamilyMedicineManagement" to allowFamilyMedicineManagement,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                @Suppress("UNCHECKED_CAST")
                docRef.set(createMap as Map<String, Any>).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun syncMedicine(medicine: com.example.data.local.MedicineEntity): Result<Unit> {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) return Result.success(Unit)
        return syncMedicineForTargetUser(targetUserId = uid, medicine = medicine)
    }

    suspend fun syncMedicineForTargetUser(
        targetUserId: String,
        medicine: com.example.data.local.MedicineEntity
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) return Result.failure(IllegalStateException("Sign in required."))
        val path = "users/$targetUserId/medicines/${medicine.id}"
        return try {
            requireUserId()
            val docRef = db.collection("users").document(targetUserId)
                .collection("medicines").document(medicine.id)
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val updateMap = mutableMapOf<String, Any>(
                    "name" to medicine.name.trim().take(100),
                    "timesPerDay" to medicine.timesPerDay.coerceIn(1, 6),
                    "scheduledTimesCsv" to medicine.scheduledTimesCsv.trim().take(80),
                    "startDateKey" to medicine.startDateKey.trim().take(10),
                    "instructions" to medicine.instructions.trim().take(200),
                    "paused" to medicine.paused,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!medicine.endDateKey.isNullOrBlank()) {
                    updateMap["endDateKey"] = medicine.endDateKey.trim().take(10)
                } else {
                    updateMap["endDateKey"] = FieldValue.delete()
                }
                docRef.update(updateMap).await()
            } else {
                val createMap = mutableMapOf<String, Any?>(
                    "userId" to targetUserId,
                    "name" to medicine.name.trim().take(100),
                    "timesPerDay" to medicine.timesPerDay.coerceIn(1, 6),
                    "scheduledTimesCsv" to medicine.scheduledTimesCsv.trim().take(80),
                    "startDateKey" to medicine.startDateKey.trim().take(10),
                    "endDateKey" to medicine.endDateKey?.trim()?.takeIf { it.isNotEmpty() }?.take(10),
                    "instructions" to medicine.instructions.trim().take(200),
                    "paused" to medicine.paused,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                @Suppress("UNCHECKED_CAST")
                docRef.set(createMap as Map<String, Any>).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMedicine(medicineId: String): Result<Unit> {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) return Result.success(Unit)
        val path = "users/$uid/medicines/$medicineId"
        return try {
            requireUserId()
            db.collection("users").document(uid)
                .collection("medicines").document(medicineId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeElderMedicines(elderUserId: String): Flow<List<CloudMedicine>> = flow {
        val uid = requireUserId()
        val path = "users/$elderUserId/medicines"
        emitAll(
            db.collection("users").document(elderUserId)
                .collection("medicines")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudMedicine::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Real-time caregiver query strictly aligned with `firestore.rules` allow list:
     * filters by verified lowercase caregiver email in `authorizedCaregiverEmails`.
     */
    fun observeAuthorizedElders(caregiverEmail: String): Flow<List<CareCircleStatus>> = flow {
        val uid = requireUserId()
        val normalizedEmail = caregiverEmail.trim().lowercase()
        require(normalizedEmail.isNotBlank()) { "Caregiver email is required." }
        val path = "care_circles"
        emitAll(
            db.collection(path)
                .whereArrayContains("authorizedCaregiverEmails", normalizedEmail)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CareCircleStatus::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }
}
