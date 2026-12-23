package com.vaanilink.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.vaanilink.ai.data.local.entity.DeviceEntity
import com.vaanilink.ai.data.local.entity.EmergencyAuditEntity
import com.vaanilink.ai.data.local.entity.EmergencyIncidentEntity
import com.vaanilink.ai.data.local.entity.ExperimentEntity
import com.vaanilink.ai.data.local.entity.ExperimentTrialEntity
import com.vaanilink.ai.data.local.entity.MLPredictionEntity
import com.vaanilink.ai.data.local.entity.MessageEntity
import com.vaanilink.ai.data.local.entity.NetworkMeasurementEntity
import com.vaanilink.ai.data.local.entity.TransmissionHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY timestampMs ASC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages ORDER BY timestampMs ASC")
    suspend fun getAllOnce(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfNew(entity: MessageEntity): Long

    @Query(
        "UPDATE messages SET transport = COALESCE(:transport, transport), " +
            "deliveryStatus = :status, retryCount = COALESCE(:retryCount, retryCount), " +
            "ackLatencyMs = COALESCE(:ackLatencyMs, ackLatencyMs), " +
            "recoveryNote = COALESCE(:recoveryNote, recoveryNote) WHERE messageId = :messageId"
    )
    suspend fun updateDeliveryStatus(
        messageId: String,
        transport: String? = null,
        status: String,
        retryCount: Int?,
        ackLatencyMs: Long?,
        recoveryNote: String? = null
    )

    @Query("DELETE FROM messages")
    suspend fun clearAll()
}

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices ORDER BY lastSeenMs DESC")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(devices: List<DeviceEntity>)

    @Query("DELETE FROM devices")
    suspend fun clearAll()
}

@Dao
interface NetworkMeasurementDao {
    @Query("SELECT * FROM network_measurements ORDER BY timestampMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<NetworkMeasurementEntity>>

    @Query("SELECT * FROM network_measurements ORDER BY timestampMs ASC")
    suspend fun getAllForExport(): List<NetworkMeasurementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: NetworkMeasurementEntity): Long

    @Query("DELETE FROM network_measurements")
    suspend fun clearAll()
}

@Dao
interface MLPredictionDao {
    @Query("SELECT * FROM ml_predictions ORDER BY timestampMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<MLPredictionEntity>>

    @Query("SELECT * FROM ml_predictions ORDER BY timestampMs DESC")
    suspend fun getAllOnce(): List<MLPredictionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MLPredictionEntity): Long

    @Query(
        "UPDATE ml_predictions SET actualTransport = :actualTransport, " +
            "actualDelivered = :actualDelivered, " +
            "predictionMatchedActual = (predictedTransport = :actualTransport) " +
            "WHERE linkedMessageId = :messageId"
    )
    suspend fun updateActualOutcome(
        messageId: String,
        actualTransport: String,
        actualDelivered: Boolean
    )

    @Query("DELETE FROM ml_predictions")
    suspend fun clearAll()
}

@Dao
interface ExperimentDao {
    @Query("SELECT * FROM experiments ORDER BY startedAtMs DESC")
    fun observeAll(): Flow<List<ExperimentEntity>>

    @Query("SELECT * FROM experiments ORDER BY startedAtMs DESC")
    suspend fun getAllOnce(): List<ExperimentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ExperimentEntity)

    @Query("DELETE FROM experiments")
    suspend fun clearAll()
}

@Dao
interface ExperimentTrialDao {
    @Query("SELECT * FROM experiment_trials ORDER BY timestampMs DESC LIMIT 200")
    fun observeRecent(): Flow<List<ExperimentTrialEntity>>

    @Query("SELECT * FROM experiment_trials ORDER BY timestampMs ASC")
    fun observeAllOrdered(): Flow<List<ExperimentTrialEntity>>

    @Query("SELECT * FROM experiment_trials ORDER BY timestampMs ASC")
    suspend fun getAllForExport(): List<ExperimentTrialEntity>

    @Query("SELECT * FROM experiment_trials WHERE experimentId = :experimentId ORDER BY trialIndex ASC")
    suspend fun getByExperimentId(experimentId: String): List<ExperimentTrialEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ExperimentTrialEntity)

    @Query("DELETE FROM experiment_trials")
    suspend fun clearAll()
}

@Dao
interface TransmissionHistoryDao {
    @Query("SELECT * FROM transmission_history ORDER BY timestampMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<TransmissionHistoryEntity>>

    @Query("SELECT * FROM transmission_history ORDER BY timestampMs ASC")
    suspend fun getAllForExport(): List<TransmissionHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TransmissionHistoryEntity): Long

    @Query("DELETE FROM transmission_history")
    suspend fun clearAll()
}

@Dao
interface EmergencyIncidentDao {
    @Query("SELECT * FROM emergency_incidents ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<EmergencyIncidentEntity>>

    @Query("SELECT * FROM emergency_incidents WHERE isActive = 1 ORDER BY createdAtMs DESC LIMIT 1")
    fun observeActive(): Flow<EmergencyIncidentEntity?>

    @Query("SELECT * FROM emergency_incidents ORDER BY createdAtMs DESC")
    suspend fun getAllOnce(): List<EmergencyIncidentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EmergencyIncidentEntity)

    @Query("DELETE FROM emergency_incidents")
    suspend fun clearAll()
}

@Dao
interface EmergencyAuditDao {
    @Query("SELECT * FROM emergency_audit_events ORDER BY timestampMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<EmergencyAuditEntity>>

    @Query("SELECT * FROM emergency_audit_events ORDER BY timestampMs DESC")
    suspend fun getAllOnce(): List<EmergencyAuditEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: EmergencyAuditEntity): Long

    @Query("DELETE FROM emergency_audit_events")
    suspend fun clearAll()
}
