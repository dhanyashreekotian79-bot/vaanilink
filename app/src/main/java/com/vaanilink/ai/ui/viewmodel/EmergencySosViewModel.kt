package com.vaanilink.ai.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vaanilink.ai.data.repository.TransportRepository
import com.vaanilink.ai.domain.model.TransportEndpointState
import com.vaanilink.ai.emergency.EmergencyAuditLog
import com.vaanilink.ai.emergency.EmergencyCategory
import com.vaanilink.ai.emergency.EmergencyIncident
import com.vaanilink.ai.emergency.LocationCaptureManager
import com.vaanilink.ai.emergency.OfflineLocationFix
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class EmergencySosUiState(
    val selectedCategory: EmergencyCategory = EmergencyCategory.LOST_PERSON,
    val customDescription: String = "",
    val manualLandmark: String = "",
    val location: OfflineLocationFix = OfflineLocationFix(),
    val hasLocationPermission: Boolean = true,
    val isLocationServiceEnabled: Boolean = true,
    val isTrackingLocation: Boolean = false,
    val activeIncident: EmergencyIncident? = null,
    val incidentHistory: List<EmergencyIncident> = emptyList(),
    val auditLogs: List<EmergencyAuditLog> = emptyList(),
    val bluetoothState: TransportEndpointState,
    val wifiDirectState: TransportEndpointState
)

class EmergencySosViewModel(
    private val repository: TransportRepository,
    private val locationCaptureManager: LocationCaptureManager
) : ViewModel() {

    private val _selectedCategory = MutableStateFlow(EmergencyCategory.LOST_PERSON)
    private val _customDescription = MutableStateFlow("")
    private val _manualLandmark = MutableStateFlow("")
    private val _permissionRefreshTick = MutableStateFlow(0)

    val uiState: StateFlow<EmergencySosUiState> = combine(
        _selectedCategory,
        _customDescription,
        _manualLandmark,
        repository.currentLocationFix,
        repository.isTrackingLocation,
        repository.activeEmergencyIncident,
        repository.emergencyIncidents,
        repository.emergencyAuditLogs,
        repository.bluetoothState,
        repository.wifiDirectState,
        _permissionRefreshTick
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        EmergencySosUiState(
            selectedCategory = values[0] as EmergencyCategory,
            customDescription = values[1] as String,
            manualLandmark = values[2] as String,
            location = values[3] as OfflineLocationFix,
            hasLocationPermission = locationCaptureManager.hasLocationPermission(),
            isLocationServiceEnabled = locationCaptureManager.isLocationServiceEnabled(),
            isTrackingLocation = values[4] as Boolean,
            activeIncident = values[5] as EmergencyIncident?,
            incidentHistory = values[6] as List<EmergencyIncident>,
            auditLogs = values[7] as List<EmergencyAuditLog>,
            bluetoothState = values[8] as TransportEndpointState,
            wifiDirectState = values[9] as TransportEndpointState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = EmergencySosUiState(
            bluetoothState = repository.bluetoothState.value,
            wifiDirectState = repository.wifiDirectState.value,
            hasLocationPermission = locationCaptureManager.hasLocationPermission(),
            isLocationServiceEnabled = locationCaptureManager.isLocationServiceEnabled()
        )
    )

    fun selectCategory(category: EmergencyCategory) {
        _selectedCategory.value = category
    }

    fun updateDescription(text: String) {
        _customDescription.value = text
    }

    fun updateManualLandmark(landmark: String) {
        _manualLandmark.value = landmark
        repository.updateSosManualLandmark(landmark)
    }

    fun refreshLocationAndPermissions() {
        _permissionRefreshTick.value += 1
        repository.refreshSosLocation()
    }

    fun triggerSos() {
        repository.triggerEmergencySos(
            category = _selectedCategory.value,
            customDescription = _customDescription.value,
            manualLandmark = _manualLandmark.value
        )
    }

    fun cancelFalseSos() {
        repository.cancelFalseEmergencySos("False SOS cancelled by sender")
    }
}
