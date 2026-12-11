package com.example.service

import com.example.domain.ActiveMedicineReminderGroup
import com.example.domain.CountdownState
import com.example.domain.MonitoringStatusSnapshot
import com.example.domain.SensorDiagnosticsSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared reactive bridge updated exclusively by background services ([FallMonitoringService]
 * and [MedicineReminderService]) and observed by the UI.
 */
object ServiceStateHolder {

    private val _monitoringStatus = MutableStateFlow(MonitoringStatusSnapshot())
    val monitoringStatus: StateFlow<MonitoringStatusSnapshot> = _monitoringStatus.asStateFlow()

    private val _countdownState = MutableStateFlow<CountdownState?>(null)
    val countdownState: StateFlow<CountdownState?> = _countdownState.asStateFlow()

    private val _sensorDiagnostics = MutableStateFlow(SensorDiagnosticsSnapshot())
    val sensorDiagnostics: StateFlow<SensorDiagnosticsSnapshot> = _sensorDiagnostics.asStateFlow()

    private val _activeMedicineReminder = MutableStateFlow<ActiveMedicineReminderGroup?>(null)
    val activeMedicineReminder: StateFlow<ActiveMedicineReminderGroup?> =
        _activeMedicineReminder.asStateFlow()

    fun updateMonitoringStatus(snapshot: MonitoringStatusSnapshot) {
        _monitoringStatus.value = snapshot
    }

    fun updateCountdownState(state: CountdownState?) {
        _countdownState.value = state
    }

    fun clearCountdownIfMatches(incidentId: String) {
        if (_countdownState.value?.incidentId == incidentId) {
            _countdownState.value = null
        }
    }

    fun updateSensorDiagnostics(snapshot: SensorDiagnosticsSnapshot) {
        _sensorDiagnostics.value = snapshot
    }

    fun updateActiveMedicineReminder(group: ActiveMedicineReminderGroup?) {
        _activeMedicineReminder.value = group
    }
}
