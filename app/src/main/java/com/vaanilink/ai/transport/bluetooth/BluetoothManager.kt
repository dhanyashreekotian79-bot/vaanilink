package com.vaanilink.ai.transport.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.vaanilink.ai.domain.model.DiscoveredDevice
import com.vaanilink.ai.domain.model.HardwareAvailability
import com.vaanilink.ai.domain.model.LinkMetricsSnapshot
import com.vaanilink.ai.domain.model.TransportConnectionState
import com.vaanilink.ai.domain.model.TransportEndpointState
import com.vaanilink.ai.domain.model.TransportType
import com.vaanilink.ai.transport.PeerTransportManager
import com.vaanilink.ai.transport.TransportEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates Bluetooth Classic hardware checks, runtime permissions, discovery,
 * RFCOMM client/server connections, connection monitoring, and framed messaging.
 */
class BluetoothManager(
    private val context: Context
) : PeerTransportManager {

    override val transportType: TransportType = TransportType.BLUETOOTH_CLASSIC

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val systemBtManager =
        context.getSystemService(android.bluetooth.BluetoothManager::class.java)

    private fun adapter(): BluetoothAdapter? = systemBtManager?.adapter

    private val _state = MutableStateFlow(
        TransportEndpointState(transport = TransportType.BLUETOOTH_CLASSIC)
    )
    override val state: StateFlow<TransportEndpointState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 64)
    override val events: Flow<TransportEvent> = _events.asSharedFlow()

    private val discovery: BluetoothDiscovery = BluetoothDiscovery(
        context = context,
        adapterProvider = ::adapter,
        onStateRefreshRequested = ::refreshState,
        onDiscoveryError = { msg ->
            scope.launch {
                _events.emit(TransportEvent.ErrorOccurred(TransportType.BLUETOOTH_CLASSIC, msg))
            }
            _state.update { current ->
                current.copy(
                    connectionState = if (current.connectionState == TransportConnectionState.CONNECTING) {
                        if (current.hardwareAvailability == HardwareAvailability.SUPPORTED_ENABLED) {
                            TransportConnectionState.DISCONNECTED
                        } else {
                            TransportConnectionState.UNAVAILABLE
                        }
                    } else {
                        current.connectionState
                    },
                    statusMessage = msg
                )
            }
        },
        onPairingStatus = { status ->
            _state.update {
                it.copy(
                    connectionState = TransportConnectionState.CONNECTING,
                    statusMessage = status
                )
            }
        },
        onBondCompleted = { address, name ->
            connection.connectToDevice(address, name)
        }
    )

    private val messageService = BluetoothMessageService(
        scope = scope,
        localDeviceNameProvider = ::localDeviceName,
        onEvent = { event -> _events.emit(event) },
        onDisconnected = { reason ->
            handleDisconnect(reason)
        }
    )

    private val connection: BluetoothConnection = BluetoothConnection(
        scope = scope,
        adapterProvider = ::adapter,
        hasConnectPermission = discovery::hasConnectPermission,
        hasScanPermission = discovery::hasScanPermission,
        onConnecting = { peerName ->
            _state.update {
                it.copy(
                    connectionState = TransportConnectionState.CONNECTING,
                    statusMessage = "Connecting to $peerName over RFCOMM..."
                )
            }
        },
        onConnected = { socket, remoteName, remoteAddress, connectionTimeMs, roleLabel ->
            discovery.markConnectedDevice(remoteAddress, connected = true)
            messageService.attachSocket(socket)
            _state.update { current ->
                val discoveredMatch = discovery.devices.value
                    .firstOrNull { it.address == remoteAddress }
                val matchedRssi = discoveredMatch?.rssiDbm
                val resolvedName = discoveredMatch?.name
                    ?.takeIf { !it.startsWith("Bluetooth Peer (") && !it.startsWith("Bluetooth Device (") }
                    ?: remoteName
                current.copy(
                    connectionState = TransportConnectionState.CONNECTED,
                    connectedDeviceName = resolvedName,
                    connectedDeviceAddress = remoteAddress,
                    roleLabel = roleLabel,
                    statusMessage = "Connected to $resolvedName ($roleLabel)",
                    metrics = current.metrics.copy(
                        isAvailable = true,
                        discoveryTimeMs = discovery.lastDiscoveryTimeMs.value,
                        connectionTimeMs = connectionTimeMs,
                        signalStrengthDbm = matchedRssi,
                        statusNote = "Connected ($roleLabel) in $connectionTimeMs ms"
                    )
                )
            }
        },
        onError = { msg ->
            scope.launch {
                _events.emit(TransportEvent.ErrorOccurred(TransportType.BLUETOOTH_CLASSIC, msg))
            }
            _state.update { current ->
                current.copy(
                    connectionState = if (current.hardwareAvailability == HardwareAvailability.SUPPORTED_ENABLED) {
                        TransportConnectionState.DISCONNECTED
                    } else {
                        TransportConnectionState.UNAVAILABLE
                    },
                    statusMessage = msg
                )
            }
        }
    )

    private var aclReceiverRegistered = false
    private val aclReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
                val disconnectedDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java
                    )
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                val activeAddress = _state.value.connectedDeviceAddress
                if (activeAddress != null && disconnectedDevice?.address == activeAddress) {
                    handleDisconnect("Bluetooth ACL link disconnected by peer.")
                }
            }
        }
    }

    init {
        discovery.register()
        registerAclReceiver()
        observeDiscoveryFlows()
        refreshState()
    }

    private fun registerAclReceiver() {
        if (aclReceiverRegistered) return
        val filter = IntentFilter(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        ContextCompat.registerReceiver(
            context,
            aclReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        aclReceiverRegistered = true
    }

    private fun observeDiscoveryFlows() {
        scope.launch {
            discovery.devices.collect { devices ->
                _state.update { it.copy(discoveredDevices = devices) }
            }
        }
        scope.launch {
            discovery.isDiscovering.collect { scanning ->
                _state.update { current ->
                    val nextConnState = when {
                        current.connectionState == TransportConnectionState.CONNECTED ||
                            current.connectionState == TransportConnectionState.CONNECTING ->
                            current.connectionState
                        scanning -> TransportConnectionState.DISCOVERING
                        current.hardwareAvailability == HardwareAvailability.SUPPORTED_ENABLED ->
                            TransportConnectionState.DISCONNECTED
                        else -> current.connectionState
                    }
                    current.copy(
                        isDiscovering = scanning,
                        connectionState = nextConnState
                    )
                }
            }
        }
        scope.launch {
            discovery.lastDiscoveryTimeMs.collect { discoveryTime ->
                if (discoveryTime != null) {
                    _state.update { current ->
                        current.copy(
                            metrics = current.metrics.copy(
                                isAvailable = true,
                                discoveryTimeMs = discoveryTime
                            )
                        )
                    }
                }
            }
        }
    }

    override fun refreshState() {
        val btAdapter = adapter()
        val availability = when {
            btAdapter == null -> HardwareAvailability.NOT_SUPPORTED
            !discovery.hasScanPermission() || !discovery.hasConnectPermission() ->
                HardwareAvailability.PERMISSION_REQUIRED
            btAdapter.isEnabled -> HardwareAvailability.SUPPORTED_ENABLED
            else -> HardwareAvailability.SUPPORTED_DISABLED
        }

        if (availability == HardwareAvailability.SUPPORTED_ENABLED) {
            discovery.loadBondedDevices()
            if (_state.value.connectionState != TransportConnectionState.CONNECTED &&
                _state.value.connectionState != TransportConnectionState.CONNECTING
            ) {
                connection.startAcceptServer()
            }
        } else {
            connection.stopAcceptServer()
        }

        _state.update { current ->
            val nextConnection = when {
                availability != HardwareAvailability.SUPPORTED_ENABLED ->
                    TransportConnectionState.UNAVAILABLE
                current.connectionState == TransportConnectionState.CONNECTED ||
                    current.connectionState == TransportConnectionState.CONNECTING ->
                    current.connectionState
                current.isDiscovering -> TransportConnectionState.DISCOVERING
                else -> TransportConnectionState.DISCONNECTED
            }
            val msg = when (availability) {
                HardwareAvailability.NOT_SUPPORTED ->
                    "Bluetooth Classic hardware is not supported on this device."
                HardwareAvailability.PERMISSION_REQUIRED ->
                    "Grant Bluetooth Scan & Connect permissions to discover and pair peers."
                HardwareAvailability.SUPPORTED_DISABLED ->
                    "Bluetooth is disabled. Enable Bluetooth to scan and accept connections."
                HardwareAvailability.SUPPORTED_ENABLED ->
                    if (nextConnection == TransportConnectionState.CONNECTED) {
                        current.statusMessage
                    } else {
                        "Bluetooth Classic ready. Listening for incoming RFCOMM connections."
                    }
                else -> current.statusMessage
            }
            current.copy(
                hardwareAvailability = availability,
                connectionState = nextConnection,
                statusMessage = msg
            )
        }
    }

    override fun startDiscovery() {
        refreshState()
        discovery.startDiscovery()
    }

    override fun stopDiscovery() {
        discovery.stopDiscovery()
    }

    override fun pairAndConnect(device: DiscoveredDevice) {
        if (!canInitiateSingleDeviceAction(device)) return
        discovery.stopDiscovery()
        if (device.isPairedOrSaved) {
            connection.connectToDevice(device.address, device.name)
        } else {
            discovery.pairDevice(device.address, device.name)
        }
    }

    override fun connect(device: DiscoveredDevice) {
        if (!canInitiateSingleDeviceAction(device)) return
        discovery.stopDiscovery()
        connection.connectToDevice(device.address, device.name)
    }

    private fun canInitiateSingleDeviceAction(device: DiscoveredDevice): Boolean {
        val current = _state.value
        if (discovery.isPairingInProgress() || current.connectionState == TransportConnectionState.CONNECTING) {
            scope.launch {
                _events.emit(
                    TransportEvent.ErrorOccurred(
                        TransportType.BLUETOOTH_CLASSIC,
                        "Already pairing/connecting to a single Bluetooth device. Cancel or wait first."
                    )
                )
            }
            return false
        }
        if (current.connectionState == TransportConnectionState.CONNECTED &&
            current.connectedDeviceAddress != device.address
        ) {
            scope.launch {
                _events.emit(
                    TransportEvent.ErrorOccurred(
                        TransportType.BLUETOOTH_CLASSIC,
                        "Already connected to ${current.connectedDeviceName ?: "a peer"}. Disconnect first to connect another device."
                    )
                )
            }
            return false
        }
        return true
    }

    override fun disconnect() {
        handleDisconnect("Disconnected by user.")
    }

    override suspend fun sendEncodedFrame(encodedFrame: String): Boolean {
        if (_state.value.connectionState != TransportConnectionState.CONNECTED) {
            return false
        }
        return messageService.sendEncodedFrame(encodedFrame)
    }

    override suspend fun sendTextMessage(messageId: String, text: String): Boolean {
        if (_state.value.connectionState != TransportConnectionState.CONNECTED) {
            return false
        }
        return messageService.sendTextMessage(messageId, text)
    }

    override fun recordAckTelemetry(latencyMs: Long, throughputKbps: Double) {
        _state.update { current ->
            current.copy(
                metrics = current.metrics.copy(
                    isAvailable = true,
                    latencyMs = latencyMs,
                    throughputKbps = throughputKbps,
                    statusNote = "Live RFCOMM ACK telemetry measured"
                )
            )
        }
    }

    override fun release() {
        messageService.detach()
        connection.closeAll()
        discovery.stopDiscovery()
        discovery.unregister()
        if (aclReceiverRegistered) {
            runCatching { context.unregisterReceiver(aclReceiver) }
            aclReceiverRegistered = false
        }
        scope.cancel()
    }

    private fun handleDisconnect(reason: String) {
        scope.launch {
            val prevAddress = _state.value.connectedDeviceAddress
            discovery.clearPendingPairing()
            messageService.detach()
            connection.closeActiveSocket()
            discovery.markConnectedDevice(prevAddress, connected = false)
            _state.update { current ->
                current.copy(
                    connectionState = if (current.hardwareAvailability == HardwareAvailability.SUPPORTED_ENABLED) {
                        TransportConnectionState.DISCONNECTED
                    } else {
                        TransportConnectionState.UNAVAILABLE
                    },
                    connectedDeviceName = null,
                    connectedDeviceAddress = null,
                    roleLabel = null,
                    statusMessage = reason,
                    metrics = LinkMetricsSnapshot(
                        transport = TransportType.BLUETOOTH_CLASSIC,
                        isAvailable = discovery.lastDiscoveryTimeMs.value != null,
                        discoveryTimeMs = discovery.lastDiscoveryTimeMs.value,
                        statusNote = reason
                    )
                )
            }
            if (_state.value.hardwareAvailability == HardwareAvailability.SUPPORTED_ENABLED) {
                connection.startAcceptServer()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun localDeviceName(): String {
        val btAdapter = adapter() ?: return Build.MODEL ?: "Android Peer"
        return try {
            if (discovery.hasConnectPermission()) {
                btAdapter.name?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Android Peer"
            } else {
                Build.MODEL ?: "Android Peer"
            }
        } catch (_: SecurityException) {
            Build.MODEL ?: "Android Peer"
        }
    }
}
