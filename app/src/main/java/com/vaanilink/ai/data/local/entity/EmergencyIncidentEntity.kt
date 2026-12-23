package com.vaanilink.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.vaanilink.ai.emergency.EmergencyCategory
import com.vaanilink.ai.emergency.EmergencyDeliveryStage
import com.vaanilink.ai.emergency.EmergencyIncident
import com.vaanilink.ai.emergency.EmergencyPriority
import com.vaanilink.ai.emergency.OfflineLocationFix

@Entity(tableName = "emergency_incidents")
data class EmergencyIncidentEntity(
    @PrimaryKey val messageId: String,
    val category: String,
    val priority: String,
    val description: String,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float?,
    val locationTimestampMs: Long?,
    val locationProvider: String?,
    val isLastKnownLocation: Boolean,
    val manualLandmark: String?,
    val deliveryStage: String,
    val isActive: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val cancelledAtMs: Long?
) {
    fun toDomainModel(): EmergencyIncident {
        val fix = OfflineLocationFix(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            capturedAtMs = locationTimestampMs,
            providerName = locationProvider,
            isLastKnownFallback = isLastKnownLocation,
            manualLandmark = manualLandmark,
            statusNote = when {
                latitude != null && longitude != null ->
                    if (isLastKnownLocation) "Last known offline fix" else "GPS fix captured"
                !manualLandmark.isNullOrBlank() -> "Manual landmark saved"
                else -> "GPS coordinates unavailable"
            }
        )
        return EmergencyIncident(
            messageId = messageId,
            category = EmergencyCategory.fromName(category),
            priority = EmergencyPriority.fromCode(priority),
            description = description,
            location = fix,
            stage = EmergencyDeliveryStage.fromName(deliveryStage),
            isActive = isActive,
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs,
            cancelledAtMs = cancelledAtMs
        )
    }

    companion object {
        fun fromDomainModel(incident: EmergencyIncident): EmergencyIncidentEntity =
            EmergencyIncidentEntity(
                messageId = incident.messageId,
                category = incident.category.name,
                priority = incident.priority.code,
                description = incident.description,
                latitude = incident.location.latitude,
                longitude = incident.location.longitude,
                accuracyMeters = incident.location.accuracyMeters,
                locationTimestampMs = incident.location.capturedAtMs,
                locationProvider = incident.location.providerName,
                isLastKnownLocation = incident.location.isLastKnownFallback,
                manualLandmark = incident.location.manualLandmark,
                deliveryStage = incident.stage.name,
                isActive = incident.isActive,
                createdAtMs = incident.createdAtMs,
                updatedAtMs = incident.updatedAtMs,
                cancelledAtMs = incident.cancelledAtMs
            )
    }
}
