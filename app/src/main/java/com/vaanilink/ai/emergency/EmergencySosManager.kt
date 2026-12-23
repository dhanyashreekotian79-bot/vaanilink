package com.vaanilink.ai.emergency

import com.vaanilink.ai.data.local.dao.EmergencyAuditDao
import com.vaanilink.ai.data.local.dao.EmergencyIncidentDao
import com.vaanilink.ai.data.local.entity.EmergencyAuditEntity
import com.vaanilink.ai.data.local.entity.EmergencyIncidentEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Coordinates one-tap Emergency SOS triggers, unconditional P0 priority assignment,
 * continuous offline GPS tracking (with manual landmark fallback), discovery initiation,
 * and false-SOS cancellation with persistent audit events in Room.
 */
class EmergencySosManager(
    private val scope: CoroutineScope,
    private val locationCaptureManager: LocationCaptureManager,
    private val incidentDao: EmergencyIncidentDao? = null,
    private val auditDao: EmergencyAuditDao? = null,
    private val onStartDiscoveryRequested: () -> Unit = {},
    private val timeProviderMs: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { "SOS-" + UUID.randomUUID().toString() }
) {
    private val _inMemoryIncidents = MutableStateFlow<List<EmergencyIncident>>(emptyList())
    private val _inMemoryAudit = MutableStateFlow<List<EmergencyAuditLog>>(emptyList())

    val currentLocation: StateFlow<OfflineLocationFix> = locationCaptureManager.currentLocation
    val isTrackingLocation: StateFlow<Boolean> = locationCaptureManager.isListening

    val incidents: StateFlow<List<EmergencyIncident>> =
        incidentDao?.observeAll()
            ?.map { list -> list.map { it.toDomainModel() } }
            ?.stateIn(scope, SharingStarted.Eagerly, emptyList())
            ?: _inMemoryIncidents.asStateFlow()

    val activeIncident: StateFlow<EmergencyIncident?> =
        incidents.map { list -> list.firstOrNull { it.isActive } }
            .stateIn(scope, SharingStarted.Eagerly, null)

    val auditLogs: StateFlow<List<EmergencyAuditLog>> =
        auditDao?.observeRecent()
            ?.map { list -> list.map { it.toDomainModel() } }
            ?.stateIn(scope, SharingStarted.Eagerly, emptyList())
            ?: _inMemoryAudit.asStateFlow()

    fun refreshLocation(): OfflineLocationFix = locationCaptureManager.captureSnapshot()

    fun updateManualLandmark(landmark: String) {
        locationCaptureManager.updateManualLandmark(landmark)
        val current = activeIncident.value ?: return
        val updatedLocation = locationCaptureManager.currentLocation.value
        val updated = current.copy(
            location = updatedLocation,
            updatedAtMs = timeProviderMs()
        )
        scope.launch {
            saveIncident(updated)
            recordAudit(
                messageId = updated.messageId,
                eventType = "LANDMARK_UPDATED",
                detail = "Manual location landmark updated for active SOS."
            )
        }
    }

    /**
     * Immediately triggers a P0 critical SOS incident without requiring typed text.
     * Captures offline GPS (or last-known / manual landmark), persists to Room, starts
     * movement tracking, and initiates nearby peer discovery.
     */
    fun triggerSos(
        category: EmergencyCategory,
        customDescription: String = "",
        manualLandmark: String = "",
        hasActiveRelayOrPeer: Boolean = false
    ): EmergencyIncident {
        if (manualLandmark.isNotBlank()) {
            locationCaptureManager.updateManualLandmark(manualLandmark)
        }
        val initialFix = locationCaptureManager.captureSnapshot()
        val now = timeProviderMs()
        val messageId = idGenerator()
        val description = customDescription.trim().ifBlank { category.defaultSosMessage }
        val initialStage = if (hasActiveRelayOrPeer) {
            EmergencyDeliveryStage.QUEUED
        } else {
            EmergencyDeliveryStage.SEARCHING_NEARBY
        }

        val incident = EmergencyIncident(
            messageId = messageId,
            category = category,
            // Manual SOS is ALWAYS P0 Critical and cannot be downgraded.
            priority = EmergencyPriority.P0,
            description = description,
            location = initialFix,
            stage = initialStage,
            isActive = true,
            createdAtMs = now,
            updatedAtMs = now
        )

        updateInMemoryIncident(incident)
        scope.launch {
            saveIncident(incident)
            recordAudit(
                messageId = messageId,
                eventType = "SOS_TRIGGERED",
                detail = "P0 SOS (${category.label}) created. ${initialFix.coordinatesDisplay()} (${initialFix.accuracyDisplay()})."
            )
        }

        // Start continuous GPS movement tracking and nearby device discovery.
        locationCaptureManager.startContinuousUpdates { newFix ->
            updateActiveLocation(messageId, newFix)
        }
        onStartDiscoveryRequested()
        return incident
    }

    fun updateActiveStage(stage: EmergencyDeliveryStage) {
        val current = activeIncident.value ?: return
        if (current.stage == stage) return
        val updated = current.copy(stage = stage, updatedAtMs = timeProviderMs())
        updateInMemoryIncident(updated)
        scope.launch {
            saveIncident(updated)
            recordAudit(
                messageId = updated.messageId,
                eventType = "STAGE_CHANGED",
                detail = "SOS stage -> ${stage.label}"
            )
        }
    }

    /**
     * Cancels a false-alarm SOS cleanly while retaining an immutable audit event.
     */
    fun cancelFalseSos(reason: String = "User cancelled false SOS"): EmergencyIncident? {
        val current = activeIncident.value ?: _inMemoryIncidents.value.firstOrNull { it.isActive }
            ?: return null
        val now = timeProviderMs()
        locationCaptureManager.stopContinuousUpdates()
        val cancelled = current.copy(
            stage = EmergencyDeliveryStage.CANCELLED,
            isActive = false,
            updatedAtMs = now,
            cancelledAtMs = now
        )
        updateInMemoryIncident(cancelled)
        scope.launch {
            saveIncident(cancelled)
            recordAudit(
                messageId = cancelled.messageId,
                eventType = "SOS_CANCELLED_FALSE_ALARM",
                detail = reason.trim().ifBlank { "False SOS cancelled by user" }
            )
        }
        return cancelled
    }

    fun release() {
        locationCaptureManager.stopContinuousUpdates()
    }

    private fun updateActiveLocation(messageId: String, newFix: OfflineLocationFix) {
        val current = activeIncident.value ?: _inMemoryIncidents.value.firstOrNull { it.messageId == messageId }
            ?: return
        if (!current.isActive || current.messageId != messageId) return
        val updated = current.copy(location = newFix, updatedAtMs = timeProviderMs())
        updateInMemoryIncident(updated)
        scope.launch {
            saveIncident(updated)
            recordAudit(
                messageId = messageId,
                eventType = "LOCATION_UPDATED",
                detail = "Movement update: ${newFix.coordinatesDisplay()} (${newFix.accuracyDisplay()})."
            )
        }
    }

    private fun updateInMemoryIncident(incident: EmergencyIncident) {
        _inMemoryIncidents.update { current ->
            listOf(incident) + current.filterNot { it.messageId == incident.messageId }
        }
    }

    private suspend fun saveIncident(incident: EmergencyIncident) {
        incidentDao?.upsert(EmergencyIncidentEntity.fromDomainModel(incident))
    }

    private suspend fun recordAudit(messageId: String, eventType: String, detail: String) {
        val now = timeProviderMs()
        val log = EmergencyAuditLog(
            messageId = messageId,
            eventType = eventType,
            detail = detail,
            timestampMs = now
        )
        _inMemoryAudit.update { current -> listOf(log) + current.take(99) }
        auditDao?.insert(
            EmergencyAuditEntity(
                messageId = messageId,
                eventType = eventType,
                detail = detail,
                timestampMs = now
            )
        )
    }
}
