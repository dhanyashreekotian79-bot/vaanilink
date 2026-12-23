package com.vaanilink.ai.emergency

enum class EmergencyPriority(
    val code: String,
    val label: String,
    val rank: Int
) {
    P0("P0", "Critical Emergency", 0),
    P1("P1", "Urgent", 1),
    P2("P2", "Normal", 2);

    companion object {
        fun fromCode(code: String): EmergencyPriority =
            entries.firstOrNull { it.code == code } ?: P2
    }
}

enum class EmergencyCategory(
    val label: String,
    val defaultSosMessage: String
) {
    LOST_PERSON(
        label = "Lost person",
        defaultSosMessage = "I am lost and need immediate rescue."
    ),
    MEDICAL_EMERGENCY(
        label = "Medical emergency",
        defaultSosMessage = "Medical emergency. Need urgent medical rescue."
    ),
    INJURY(
        label = "Injury",
        defaultSosMessage = "Person injured and needs immediate rescue."
    ),
    TRAPPED_PERSON(
        label = "Trapped person",
        defaultSosMessage = "Person trapped in emergency zone. Immediate rescue needed."
    ),
    WILD_ANIMAL_DANGER(
        label = "Wild animal danger",
        defaultSosMessage = "Immediate wild animal danger. Urgent rescue needed."
    ),
    FIRE_OR_NATURAL_DISASTER(
        label = "Fire or natural disaster",
        defaultSosMessage = "Fire or natural disaster emergency. Immediate help required."
    ),
    OTHER_EMERGENCY(
        label = "Other emergency",
        defaultSosMessage = "Emergency SOS triggered. Immediate rescue assistance needed."
    );

    companion object {
        fun fromName(raw: String?): EmergencyCategory =
            entries.firstOrNull { it.name == raw } ?: OTHER_EMERGENCY
    }
}

enum class EmergencyDeliveryStage(val label: String) {
    SEARCHING_NEARBY("Searching for nearby devices"),
    CONNECTED_TO_RELAY("Connected to relay"),
    QUEUED("Emergency queued"),
    FORWARDING("Emergency forwarding"),
    FORWARDED_TO_NEXT("Forwarded to next device"),
    DELIVERED_TO_RESCUE("Delivered to rescue department"),
    ACKNOWLEDGED_BY_RESCUE("Acknowledged by rescue department"),
    NO_ROUTE_AVAILABLE("No route available"),
    CANCELLED("Cancelled (False SOS)");

    companion object {
        fun fromName(raw: String?): EmergencyDeliveryStage =
            entries.firstOrNull { it.name == raw } ?: QUEUED
    }
}

data class OfflineLocationFix(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val capturedAtMs: Long? = null,
    val providerName: String? = null,
    val isLastKnownFallback: Boolean = false,
    val manualLandmark: String? = null,
    val statusNote: String = "Location not captured yet"
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null

    val isAccuracyKnown: Boolean
        get() = accuracyMeters != null && accuracyMeters > 0f && !accuracyMeters.isNaN()

    fun accuracyDisplay(): String = if (isAccuracyKnown) {
        "±%.1f m".format(java.util.Locale.US, accuracyMeters)
    } else {
        "Accuracy unknown"
    }

    fun coordinatesDisplay(): String = if (hasCoordinates) {
        "%.6f, %.6f".format(java.util.Locale.US, latitude, longitude)
    } else {
        "GPS coordinates unavailable"
    }
}

data class EmergencyIncident(
    val messageId: String,
    val category: EmergencyCategory,
    val priority: EmergencyPriority,
    val description: String,
    val location: OfflineLocationFix,
    val stage: EmergencyDeliveryStage,
    val isActive: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val cancelledAtMs: Long? = null
)

data class EmergencyAuditLog(
    val id: Long = 0L,
    val messageId: String,
    val eventType: String,
    val detail: String,
    val timestampMs: Long
)
