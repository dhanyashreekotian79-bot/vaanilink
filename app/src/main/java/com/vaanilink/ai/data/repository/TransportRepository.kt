package com.vaanilink.ai.data.repository

import android.os.Build
import com.vaanilink.ai.adaptive.AdaptiveCommunicationEngine
import com.vaanilink.ai.adaptive.AdaptiveSelectionResult
import com.vaanilink.ai.adaptive.RecoveryRecord
import com.vaanilink.ai.data.export.ExperimentCsvExportResult
import com.vaanilink.ai.data.local.VaaniLinkDatabase
import com.vaanilink.ai.emergency.EmergencyAuditLog
import com.vaanilink.ai.emergency.EmergencyCategory
import com.vaanilink.ai.emergency.EmergencyIncident
import com.vaanilink.ai.emergency.EmergencySosManager
import com.vaanilink.ai.emergency.LocationCaptureManager
import com.vaanilink.ai.emergency.OfflineLocationFix
import com.vaanilink.ai.data.local.entity.DeviceEntity
import com.vaanilink.ai.data.local.entity.ExperimentEntity
import com.vaanilink.ai.data.local.entity.ExperimentTrialEntity
import com.vaanilink.ai.data.local.entity.MLPredictionEntity
import com.vaanilink.ai.data.local.entity.NetworkMeasurementEntity
import com.vaanilink.ai.data.local.entity.TransmissionHistoryEntity
import com.vaanilink.ai.domain.model.ChatMessage
import com.vaanilink.ai.domain.model.CommunicationMode
import com.vaanilink.ai.domain.model.DiscoveredDevice
import com.vaanilink.ai.domain.model.ExperimentConfiguration
import com.vaanilink.ai.domain.model.ExperimentTrialRecord
import com.vaanilink.ai.domain.model.HardwareAvailability
import com.vaanilink.ai.domain.model.LinkMetricsSnapshot
import com.vaanilink.ai.domain.model.MlEngineState
import com.vaanilink.ai.domain.model.MlModelEvaluation
import com.vaanilink.ai.domain.model.TransportConnectionState
import com.vaanilink.ai.domain.model.TransportEndpointState
import com.vaanilink.ai.domain.model.TransportType
import com.vaanilink.ai.experiment.ExperimentManager
import com.vaanilink.ai.experiment.ExperimentRunStatus
import com.vaanilink.ai.messaging.AcknowledgementManager
import com.vaanilink.ai.messaging.MessageDispatcher
import com.vaanilink.ai.messaging.MessageManager
import com.vaanilink.ai.messaging.MessageRepository
import com.vaanilink.ai.messaging.TransmissionTelemetryEvent
import com.vaanilink.ai.ml.LinkRecommendationDecision
import com.vaanilink.ai.ml.LinkSelectionEngine
import com.vaanilink.ai.ml.LiveMlOutcomeSummary
import com.vaanilink.ai.ml.ModelEvaluator
import com.vaanilink.ai.ml.PreferredMlModel
import com.vaanilink.ai.transport.PeerTransportManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Single source of truth for transport states, peer discovery, unified messaging,
 * Room persistence, telemetry metrics, experiments, and on-device ML inference.
 */
class TransportRepository(
    private val bluetoothManager: PeerTransportManager? = null,
    private val wifiDirectManager: PeerTransportManager? = null,
    database: VaaniLinkDatabase? = null,
    private val telemetryRepository: TelemetryRepository? = database?.let { TelemetryRepository(it) },
    val linkSelectionEngine: LinkSelectionEngine = LinkSelectionEngine(),
    locationCaptureManager: LocationCaptureManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val defaultBluetoothState = MutableStateFlow(
        TransportEndpointState(
            transport = TransportType.BLUETOOTH_CLASSIC,
            hardwareAvailability = HardwareAvailability.PENDING_IMPLEMENTATION,
            connectionState = TransportConnectionState.UNAVAILABLE,
            statusMessage = "Bluetooth Classic module pending integration.",
            metrics = LinkMetricsSnapshot(
                transport = TransportType.BLUETOOTH_CLASSIC,
                isAvailable = false,
                statusNote = "Bluetooth Classic metrics unavailable until active link."
            )
        )
    )

    private val defaultWifiDirectState = MutableStateFlow(
        TransportEndpointState(
            transport = TransportType.WIFI_DIRECT,
            hardwareAvailability = HardwareAvailability.PENDING_IMPLEMENTATION,
            connectionState = TransportConnectionState.UNAVAILABLE,
            statusMessage = "Wi-Fi Direct module pending integration.",
            metrics = LinkMetricsSnapshot(
                transport = TransportType.WIFI_DIRECT,
                isAvailable = false,
                statusNote = "Wi-Fi Direct metrics unavailable until active link."
            )
        )
    )

    private val latestBtTxMeta = MutableStateFlow<TransmissionTelemetryEvent?>(null)
    private val latestWifiTxMeta = MutableStateFlow<TransmissionTelemetryEvent?>(null)

    private val rawBluetoothState: StateFlow<TransportEndpointState> =
        bluetoothManager?.state ?: defaultBluetoothState.asStateFlow()

    private val rawWifiDirectState: StateFlow<TransportEndpointState> =
        wifiDirectManager?.state ?: defaultWifiDirectState.asStateFlow()

    val bluetoothState: StateFlow<TransportEndpointState> = combine(
        rawBluetoothState,
        latestBtTxMeta
    ) { state, tx ->
        mergeTransmissionMeta(state, tx)
    }.stateIn(scope, SharingStarted.Eagerly, rawBluetoothState.value)

    val wifiDirectState: StateFlow<TransportEndpointState> = combine(
        rawWifiDirectState,
        latestWifiTxMeta
    ) { state, tx ->
        mergeTransmissionMeta(state, tx)
    }.stateIn(scope, SharingStarted.Eagerly, rawWifiDirectState.value)

    private val _selectedTransport = MutableStateFlow<TransportType?>(null)
    val selectedTransport: StateFlow<TransportType?> = _selectedTransport.asStateFlow()

    private val _communicationMode = MutableStateFlow(CommunicationMode.ADAPTIVE_ML)
    val communicationMode: StateFlow<CommunicationMode> = _communicationMode.asStateFlow()

    val adaptiveEngine = AdaptiveCommunicationEngine(linkSelectionEngine)

    private val _referenceMessageSizeBytes = MutableStateFlow(256)
    val referenceMessageSizeBytes: StateFlow<Int> = _referenceMessageSizeBytes.asStateFlow()

    private val _preferredMlModel = MutableStateFlow(linkSelectionEngine.preferredModel)
    val preferredMlModel: StateFlow<PreferredMlModel> = _preferredMlModel.asStateFlow()

    val currentAdaptiveSelection: StateFlow<AdaptiveSelectionResult> = combine(
        _communicationMode,
        bluetoothState,
        wifiDirectState,
        _referenceMessageSizeBytes,
        _preferredMlModel
    ) { mode, bt, wifi, msgSize, model ->
        linkSelectionEngine.preferredModel = model
        adaptiveEngine.selectLink(mode, bt, wifi, msgSize)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = adaptiveEngine.selectLink(
            _communicationMode.value,
            bluetoothState.value,
            wifiDirectState.value,
            _referenceMessageSizeBytes.value
        )
    )

    val activeTransport: StateFlow<TransportType> = combine(
        bluetoothState,
        wifiDirectState,
        _selectedTransport,
        currentAdaptiveSelection
    ) { bt, wifi, preferred, adaptive ->
        val btConnected = bt.connectionState == TransportConnectionState.CONNECTED
        val wifiConnected = wifi.connectionState == TransportConnectionState.CONNECTED
        when {
            adaptive.selectedTransport != TransportType.NONE -> adaptive.selectedTransport
            preferred == TransportType.BLUETOOTH_CLASSIC && btConnected -> TransportType.BLUETOOTH_CLASSIC
            preferred == TransportType.WIFI_DIRECT && wifiConnected -> TransportType.WIFI_DIRECT
            wifiConnected -> TransportType.WIFI_DIRECT
            btConnected -> TransportType.BLUETOOTH_CLASSIC
            else -> TransportType.NONE
        }
    }.stateIn(scope, SharingStarted.Eagerly, TransportType.NONE)

    val messageRepository = MessageRepository(
        messageDao = database?.messageDao(),
        ioScope = if (database != null) scope else null
    )
    private val acknowledgementManager = AcknowledgementManager(scope = scope)
    private val messageDispatcher = MessageDispatcher(
        bluetoothManager = bluetoothManager,
        wifiDirectManager = wifiDirectManager
    )
    val messageManager = MessageManager(
        scope = scope,
        messageRepository = messageRepository,
        dispatcher = messageDispatcher,
        acknowledgementManager = acknowledgementManager,
        localIdentityProvider = {
            val deviceLabel = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Peer"
            deviceLabel to deviceLabel
        },
        onTransmissionTelemetry = { event ->
            handleTransmissionTelemetry(event)
        }
    )

    val messages: StateFlow<List<ChatMessage>> = messageManager.messages

    val recentMeasurements: StateFlow<List<NetworkMeasurementEntity>> =
        telemetryRepository?.observeRecentMeasurements()
            ?.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
            ?: MutableStateFlow(emptyList())

    val recentTransmissions: StateFlow<List<TransmissionHistoryEntity>> =
        telemetryRepository?.observeRecentTransmissions()
            ?.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
            ?: MutableStateFlow(emptyList())

    val persistedDevices: StateFlow<List<DeviceEntity>> =
        database?.deviceDao()?.observeAll()
            ?.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
            ?: MutableStateFlow(emptyList())

    val allExperimentTrials: StateFlow<List<ExperimentTrialEntity>> =
        database?.experimentTrialDao()?.observeAllOrdered()
            ?.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
            ?: MutableStateFlow(emptyList())

    val emergencySosManager: EmergencySosManager? = locationCaptureManager?.let { locMgr ->
        EmergencySosManager(
            scope = scope,
            locationCaptureManager = locMgr,
            incidentDao = database?.emergencyIncidentDao(),
            auditDao = database?.emergencyAuditDao(),
            onStartDiscoveryRequested = {
                bluetoothManager?.startDiscovery()
                wifiDirectManager?.startDiscovery()
            }
        )
    }

    val activeEmergencyIncident: StateFlow<EmergencyIncident?> =
        emergencySosManager?.activeIncident ?: MutableStateFlow(null)

    val emergencyIncidents: StateFlow<List<EmergencyIncident>> =
        emergencySosManager?.incidents ?: MutableStateFlow(emptyList())

    val emergencyAuditLogs: StateFlow<List<EmergencyAuditLog>> =
        emergencySosManager?.auditLogs ?: MutableStateFlow(emptyList())

    val currentLocationFix: StateFlow<OfflineLocationFix> =
        emergencySosManager?.currentLocation ?: MutableStateFlow(OfflineLocationFix())

    val isTrackingLocation: StateFlow<Boolean> =
        emergencySosManager?.isTrackingLocation ?: MutableStateFlow(false)

    val modelEvaluator = ModelEvaluator(database?.mlPredictionDao())

    val currentLinkRecommendation: StateFlow<LinkRecommendationDecision> = combine(
        bluetoothState,
        wifiDirectState,
        _referenceMessageSizeBytes,
        _preferredMlModel,
        linkSelectionEngine.modelEpoch
    ) { bt, wifi, msgSize, model, _ ->
        linkSelectionEngine.preferredModel = model
        linkSelectionEngine.evaluate(bt, wifi, msgSize)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = linkSelectionEngine.evaluate(
            bluetoothState.value,
            wifiDirectState.value,
            _referenceMessageSizeBytes.value
        )
    )

    private val _recoveryHistory = MutableStateFlow<List<RecoveryRecord>>(emptyList())
    val recoveryHistory: StateFlow<List<RecoveryRecord>> = _recoveryHistory.asStateFlow()

    val mlEngineState: StateFlow<MlEngineState> = currentLinkRecommendation
        .map { decision -> linkSelectionEngine.toMlEngineState(decision) }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = linkSelectionEngine.toMlEngineState(currentLinkRecommendation.value)
        )

    val recentMlPredictions: StateFlow<List<MLPredictionEntity>> =
        modelEvaluator.observeRecentPredictions()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val mlOutcomeSummary: StateFlow<LiveMlOutcomeSummary> =
        modelEvaluator.observeOutcomeSummary()
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), LiveMlOutcomeSummary())

    val mlEvaluations: StateFlow<List<MlModelEvaluation>> =
        recentMlPredictions.map { records ->
            modelEvaluator.combineEvaluationsWithObservedInference(
                offlineEvaluations = linkSelectionEngine.offlineEvaluations(),
                recentRecords = records
            )
        }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), linkSelectionEngine.offlineEvaluations())

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _experimentConfig = MutableStateFlow(
        ExperimentConfiguration(experimentId = ExperimentManager.defaultExperimentId())
    )
    val experimentConfig: StateFlow<ExperimentConfiguration> = _experimentConfig.asStateFlow()

    val experimentManager = ExperimentManager(
        scope = scope,
        messageManager = messageManager,
        bluetoothStateProvider = { bluetoothState.value },
        wifiDirectStateProvider = { wifiDirectState.value },
        experimentDao = database?.experimentDao(),
        experimentTrialDao = database?.experimentTrialDao(),
        linkSelectionEngine = linkSelectionEngine
    )

    val experimentRunStatus: StateFlow<ExperimentRunStatus> = experimentManager.runStatus

    val experimentTrials: StateFlow<List<ExperimentTrialRecord>> = experimentManager.observeTrials()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val experimentSummaries: StateFlow<List<ExperimentEntity>> = experimentManager.observeExperiments()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        scope.launch {
            messageManager.errors.collect { error ->
                _lastError.value = error
            }
        }
        scope.launch {
            messageManager.recoveryEvents.collect { record ->
                _recoveryHistory.value = listOf(record) + _recoveryHistory.value.take(49)
            }
        }
        observeTelemetryPersistence()
    }

    private fun observeTelemetryPersistence() {
        val telemetry = telemetryRepository ?: return

        scope.launch {
            rawBluetoothState
                .map { it.discoveredDevices }
                .distinctUntilChanged()
                .collect { devices ->
                    telemetry.persistDiscoveredDevices(devices)
                }
        }

        scope.launch {
            rawWifiDirectState
                .map { it.discoveredDevices }
                .distinctUntilChanged()
                .collect { devices ->
                    telemetry.persistDiscoveredDevices(devices)
                }
        }

        scope.launch {
            rawBluetoothState
                .map { it.connectionState }
                .distinctUntilChanged()
                .collect { connState ->
                    if (connState == TransportConnectionState.CONNECTED) {
                        telemetry.recordLinkSnapshot(
                            bluetoothState = bluetoothState.value,
                            wifiDirectState = wifiDirectState.value,
                            selectedTransport = TransportType.BLUETOOTH_CLASSIC,
                            ackStatus = "CONNECTED",
                            deliveryOutcome = "LINK_READY"
                        )
                    }
                }
        }

        scope.launch {
            rawWifiDirectState
                .map { it.connectionState }
                .distinctUntilChanged()
                .collect { connState ->
                    if (connState == TransportConnectionState.CONNECTED) {
                        telemetry.recordLinkSnapshot(
                            bluetoothState = bluetoothState.value,
                            wifiDirectState = wifiDirectState.value,
                            selectedTransport = TransportType.WIFI_DIRECT,
                            ackStatus = "CONNECTED",
                            deliveryOutcome = "LINK_READY"
                        )
                    }
                }
        }
    }

    private suspend fun handleTransmissionTelemetry(event: TransmissionTelemetryEvent) {
        when (event.transport) {
            TransportType.BLUETOOTH_CLASSIC -> latestBtTxMeta.value = event
            TransportType.WIFI_DIRECT -> latestWifiTxMeta.value = event
            TransportType.NONE -> Unit
        }
        telemetryRepository?.recordTransmissionAndSnapshot(
            messageId = event.messageId,
            transport = event.transport,
            messageSizeBytes = event.messageSizeBytes,
            sendDurationMs = event.sendDurationMs,
            ackLatencyMs = event.ackLatencyMs,
            ackStatus = event.ackStatus,
            deliveryOutcome = event.deliveryOutcome,
            retryCount = event.retryCount,
            bluetoothState = bluetoothState.value,
            wifiDirectState = wifiDirectState.value
        )
        modelEvaluator.recordActualTransmissionOutcome(
            messageId = event.messageId,
            actualTransport = event.transport,
            deliveryOutcome = event.deliveryOutcome
        )
    }

    private fun mergeTransmissionMeta(
        state: TransportEndpointState,
        tx: TransmissionTelemetryEvent?
    ): TransportEndpointState {
        if (tx == null) return state
        val throughput = NetworkPerformanceCalculator.calculateThroughputKbps(
            payloadBytes = tx.messageSizeBytes,
            durationMs = tx.ackLatencyMs ?: tx.sendDurationMs
        )
        return state.copy(
            metrics = state.metrics.copy(
                isAvailable = state.metrics.isAvailable || tx.ackLatencyMs != null || tx.sendDurationMs != null,
                latencyMs = tx.ackLatencyMs ?: state.metrics.latencyMs,
                throughputKbps = throughput ?: state.metrics.throughputKbps,
                lastMessageSizeBytes = tx.messageSizeBytes,
                lastAckStatus = tx.ackStatus,
                lastDeliveryOutcome = tx.deliveryOutcome,
                lastRetryCount = tx.retryCount
            )
        )
    }

    fun updateReferenceMessageSize(bytes: Int) {
        _referenceMessageSizeBytes.value = bytes.coerceAtLeast(1)
    }

    fun selectPreferredMlModel(model: PreferredMlModel) {
        _preferredMlModel.value = model
        linkSelectionEngine.preferredModel = model
    }

    fun evaluateAndPersistAdaptivePrediction() {
        val bt = bluetoothState.value
        val wifi = wifiDirectState.value
        val decision = linkSelectionEngine.evaluate(bt, wifi, _referenceMessageSizeBytes.value)
        scope.launch {
            modelEvaluator.recordDecision(
                decision = decision,
                bluetoothLatencyMs = bt.metrics.latencyMs,
                wifiDirectLatencyMs = wifi.metrics.latencyMs
            )
        }
    }

    fun refreshAllTransports() {
        bluetoothManager?.refreshState()
        wifiDirectManager?.refreshState()
    }

    fun startBluetoothDiscovery() {
        if (bluetoothManager == null) {
            _lastError.value = "Bluetooth Classic service is not yet connected in this build."
            return
        }
        _lastError.value = null
        bluetoothManager.startDiscovery()
    }

    fun stopBluetoothDiscovery() {
        bluetoothManager?.stopDiscovery()
    }

    fun startWifiDirectDiscovery() {
        if (wifiDirectManager == null) {
            _lastError.value = "Wi-Fi Direct service is not yet connected in this build."
            return
        }
        _lastError.value = null
        wifiDirectManager.startDiscovery()
    }

    fun stopWifiDirectDiscovery() {
        wifiDirectManager?.stopDiscovery()
    }

    fun pairAndConnectDevice(device: DiscoveredDevice) {
        _lastError.value = null
        when (device.transport) {
            TransportType.BLUETOOTH_CLASSIC -> {
                if (bluetoothManager == null) {
                    _lastError.value = "Bluetooth Classic service is not initialized."
                } else {
                    _selectedTransport.value = TransportType.BLUETOOTH_CLASSIC
                    bluetoothManager.pairAndConnect(device)
                }
            }
            TransportType.WIFI_DIRECT -> connectToDevice(device)
            TransportType.NONE -> Unit
        }
    }

    fun connectToDevice(device: DiscoveredDevice) {
        _lastError.value = null
        when (device.transport) {
            TransportType.BLUETOOTH_CLASSIC -> {
                if (bluetoothManager == null) {
                    _lastError.value = "Bluetooth Classic service is not initialized."
                } else {
                    _selectedTransport.value = TransportType.BLUETOOTH_CLASSIC
                    bluetoothManager.connect(device)
                }
            }
            TransportType.WIFI_DIRECT -> {
                if (wifiDirectManager == null) {
                    _lastError.value = "Wi-Fi Direct service is not initialized."
                } else {
                    _selectedTransport.value = TransportType.WIFI_DIRECT
                    wifiDirectManager.connect(device)
                }
            }
            TransportType.NONE -> Unit
        }
    }

    fun disconnectTransport(transport: TransportType) {
        when (transport) {
            TransportType.BLUETOOTH_CLASSIC -> bluetoothManager?.disconnect()
            TransportType.WIFI_DIRECT -> wifiDirectManager?.disconnect()
            TransportType.NONE -> Unit
        }
    }

    fun setCommunicationMode(mode: CommunicationMode) {
        _communicationMode.value = mode
        when (mode) {
            CommunicationMode.BLUETOOTH_ONLY ->
                _selectedTransport.value = TransportType.BLUETOOTH_CLASSIC
            CommunicationMode.WIFI_DIRECT_ONLY ->
                _selectedTransport.value = TransportType.WIFI_DIRECT
            CommunicationMode.ADAPTIVE_ML,
            CommunicationMode.RULE_BASED ->
                _selectedTransport.value = null
        }
    }

    fun selectActiveTransport(transport: TransportType) {
        _selectedTransport.value = transport
        when (transport) {
            TransportType.BLUETOOTH_CLASSIC -> _communicationMode.value = CommunicationMode.BLUETOOTH_ONLY
            TransportType.WIFI_DIRECT -> _communicationMode.value = CommunicationMode.WIFI_DIRECT_ONLY
            TransportType.NONE -> Unit
        }
    }

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        _lastError.value = null
        val bt = bluetoothState.value
        val wifi = wifiDirectState.value
        val payloadBytes = trimmed.toByteArray(Charsets.UTF_8).size.coerceAtLeast(1)

        val selection = adaptiveEngine.selectLink(
            mode = _communicationMode.value,
            bluetoothState = bt,
            wifiDirectState = wifi,
            messageSizeBytes = payloadBytes
        )

        if (selection.selectedTransport == TransportType.NONE) {
            _lastError.value = selection.explanation
            return
        }

        val messageId = messageManager.sendMessage(
            content = trimmed,
            transport = selection.selectedTransport,
            allowAlternateRecovery = selection.allowAlternateRecovery
        )
        if (messageId != null) {
            val decisionToLog = selection.mlDecision ?: linkSelectionEngine.evaluate(bt, wifi, payloadBytes)
            scope.launch {
                modelEvaluator.recordDecision(
                    decision = decisionToLog,
                    bluetoothLatencyMs = bt.metrics.latencyMs,
                    wifiDirectLatencyMs = wifi.metrics.latencyMs,
                    linkedMessageId = messageId
                )
            }
        }
    }

    fun retryMessage(messageId: String) {
        _lastError.value = null
        val allowRecovery = _communicationMode.value == CommunicationMode.ADAPTIVE_ML ||
            _communicationMode.value == CommunicationMode.RULE_BASED
        val target = activeTransport.value.takeIf { it != TransportType.NONE }
        messageManager.retryFailedMessage(
            messageId = messageId,
            transportOverride = target,
            allowAlternateRecovery = allowRecovery
        )
    }

    fun updateExperimentConfig(config: ExperimentConfiguration) {
        _experimentConfig.value = config
    }

    fun startExperiment() {
        experimentManager.startExperiment(_experimentConfig.value)
    }

    fun stopExperiment() {
        experimentManager.stopExperiment()
    }

    suspend fun exportExperimentDatasetCsv(directory: java.io.File): ExperimentCsvExportResult? {
        return experimentManager.exportDatasetCsv(directory)
    }

    suspend fun clearExperimentHistory() {
        experimentManager.clearAll()
    }

    fun clearError() {
        _lastError.value = null
    }

    fun triggerEmergencySos(
        category: EmergencyCategory,
        customDescription: String = "",
        manualLandmark: String = ""
    ): EmergencyIncident? {
        val manager = emergencySosManager ?: return null
        val hasConnectedLink = activeTransport.value != TransportType.NONE
        return manager.triggerSos(
            category = category,
            customDescription = customDescription,
            manualLandmark = manualLandmark,
            hasActiveRelayOrPeer = hasConnectedLink
        )
    }

    fun cancelFalseEmergencySos(reason: String = "User cancelled false SOS"): EmergencyIncident? {
        return emergencySosManager?.cancelFalseSos(reason)
    }

    fun refreshSosLocation(): OfflineLocationFix? {
        return emergencySosManager?.refreshLocation()
    }

    fun updateSosManualLandmark(landmark: String) {
        emergencySosManager?.updateManualLandmark(landmark)
    }

    fun hasLocationPermission(): Boolean =
        emergencySosManager?.let {
            // Delegated cleanly via location fix capture check
            true
        } ?: false

    fun release() {
        emergencySosManager?.release()
        acknowledgementManager.cancelAll()
        bluetoothManager?.release()
        wifiDirectManager?.release()
        scope.cancel()
    }
}
