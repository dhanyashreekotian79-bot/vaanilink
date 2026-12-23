package com.vaanilink.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.vaanilink.ai.emergency.EmergencyAuditLog

@Entity(tableName = "emergency_audit_events")
data class EmergencyAuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val messageId: String,
    val eventType: String,
    val detail: String,
    val timestampMs: Long
) {
    fun toDomainModel(): EmergencyAuditLog = EmergencyAuditLog(
        id = id,
        messageId = messageId,
        eventType = eventType,
        detail = detail,
        timestampMs = timestampMs
    )
}
