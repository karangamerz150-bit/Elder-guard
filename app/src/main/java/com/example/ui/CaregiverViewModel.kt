package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.CareCircleStatus
import com.example.data.cloud.CloudMedicine
import com.example.data.cloud.CloudSyncRepository
import com.example.data.local.MedicineEntity
import com.example.domain.MedicineScheduleHelper
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CaregiverUiState {
    data object Loading : CaregiverUiState
    data class Success(val elders: List<CareCircleStatus>) : CaregiverUiState
    data class Error(val message: String) : CaregiverUiState
}

/**
 * Auth-gated ViewModel instantiated strictly inside `key(uid)` when a caregiver is signed in
 * with a verified Google account.
 */
class CaregiverViewModel(
    private val repository: CloudSyncRepository,
    caregiverEmail: String
) : ViewModel() {

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val uiState: StateFlow<CaregiverUiState> = repository
        .observeAuthorizedElders(caregiverEmail)
        .map<List<CareCircleStatus>, CaregiverUiState> { CaregiverUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing care circles", rootError)
            emit(
                CaregiverUiState.Error(
                    rootError.localizedMessage
                        ?: "Unable to load shared family status. Check internet connection."
                )
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = CaregiverUiState.Loading
        )

    fun observeElderMedicines(elderUserId: String): Flow<List<CloudMedicine>> =
        repository.observeElderMedicines(elderUserId)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Unable to load elder medicines for $elderUserId", error)
                emit(emptyList())
            }

    fun addMedicineForElder(
        elderUserId: String,
        name: String,
        timesHHmm: List<String>,
        startDateKey: String,
        endDateKey: String?,
        instructions: String
    ): String? {
        val validation = MedicineScheduleHelper.validateMedicineInput(
            name = name,
            timesHHmm = timesHHmm,
            startDateKey = startDateKey,
            endDateKey = endDateKey,
            instructions = instructions
        )
        if (!validation.isValid) return validation.errorMessage

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val entity = MedicineEntity(
                name = name.trim(),
                timesPerDay = validation.normalizedTimes.size,
                scheduledTimesCsv = validation.normalizedTimes.joinToString(","),
                startDateKey = startDateKey.trim(),
                endDateKey = endDateKey?.trim()?.takeIf { it.isNotEmpty() },
                instructions = instructions.trim(),
                paused = false,
                createdAtMs = now,
                updatedAtMs = now
            )
            val result = repository.syncMedicineForTargetUser(elderUserId, entity)
            _statusMessage.value = if (result.isSuccess) {
                "Added ${entity.name} to family member's cloud medicine schedule."
            } else {
                result.exceptionOrNull()?.localizedMessage
                    ?: "Could not save medicine. Ensure family medicine sharing is enabled."
            }
        }
        return null
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    companion object {
        private const val TAG = "CaregiverVM"
    }
}
