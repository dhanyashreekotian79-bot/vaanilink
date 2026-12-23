package com.vaanilink.ai.transport.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.vaanilink.ai.domain.model.DiscoveredDevice
import com.vaanilink.ai.domain.model.TransportType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Handles Bluetooth Classic peer discovery via BluetoothAdapter and system BroadcastReceivers,
 * separating live nearby scan results from saved bonded devices, supporting createBond() pairing,
 * extracting RSSI/device category, and measuring discovery timing.
 */
class BluetoothDiscovery(
    private val context: Context,
    private val adapterProvider: () -> BluetoothAdapter?,
    private val onStateRefreshRequested: () -> Unit,
    private val onDiscoveryError: (String) -> Unit,
    private val onPairingStatus: (String) -> Unit = {},
    private val onBondCompleted: (address: String, name: String) -> Unit = { _, _ -> }
) {
    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices: StateFlow<List<DiscoveredDevice>> = _devices.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _lastDiscoveryTimeMs = MutableStateFlow<Long?>(null)
    val lastDiscoveryTimeMs: StateFlow<Long?> = _lastDiscoveryTimeMs.asStateFlow()

    private var discoveryStartElapsedMs: Long? = null
    private var receiverRegistered = false
    private var pendingPairAddress: String? = null
    private var pendingPairName: String? = null
    private var pairTimeoutJob: Job? = null
    private val pairScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    companion object {
        private const val PAIRING_TIMEOUT_MS = 30_000L
    }

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    if (adapterProvider()?.isEnabled != true) {
                        _isDiscovering.value = false
                    }
                    onStateRefreshRequested()
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    _isDiscovering.value = true
                    discoveryStartElapsedMs = SystemClock.elapsedRealtime()
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isDiscovering.value = false
                    discoveryStartElapsedMs?.let { startedAt ->
                        _lastDiscoveryTimeMs.value =
                            (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(1L)
                    }
                    discoveryStartElapsedMs = null
                    refreshCachedNamesFromAdapter()
                    onStateRefreshRequested()
                }
                BluetoothDevice.ACTION_FOUND -> {
                    val device = extractBluetoothDevice(intent) ?: return
                    val extraName = intent.getStringExtra(BluetoothDevice.EXTRA_NAME)
                        ?.takeIf { it.isNotBlank() }
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
                        .toInt()
                        .takeIf { it != Short.MIN_VALUE.toInt() }
                    upsertDevice(device, rssi, seenInLiveScan = true, extraName = extraName)
                }
                BluetoothDevice.ACTION_NAME_CHANGED -> {
                    val device = extractBluetoothDevice(intent) ?: return
                    val extraName = intent.getStringExtra(BluetoothDevice.EXTRA_NAME)
                        ?.takeIf { it.isNotBlank() }
                    upsertDevice(device, rssiDbm = null, seenInLiveScan = false, extraName = extraName)
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device = extractBluetoothDevice(intent) ?: return
                    val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                    val prevState = intent.getIntExtra(
                        BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE,
                        BluetoothDevice.ERROR
                    )
                    upsertDevice(device, rssiDbm = null, seenInLiveScan = false)

                    val addr = device.address
                    if (addr != null && addr == pendingPairAddress) {
                        val name = safeDeviceName(device)
                        when (bondState) {
                            BluetoothDevice.BOND_BONDING ->
                                onPairingStatus("Pairing with $name... Confirm prompt on both devices.")
                            BluetoothDevice.BOND_BONDED -> {
                                clearPendingPairing()
                                pairScope.launch {
                                    // Give Android Bluetooth SDP cache time to populate after bonding.
                                    delay(400L)
                                    onBondCompleted(addr, name)
                                }
                            }
                            BluetoothDevice.BOND_NONE -> {
                                if (prevState == BluetoothDevice.BOND_BONDING) {
                                    clearPendingPairing()
                                    onDiscoveryError(
                                        "Bluetooth pairing with $name was cancelled or rejected."
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun register() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        receiverRegistered = true
    }

    fun unregister() {
        clearPendingPairing()
        pairScope.cancel()
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(receiver) }
        receiverRegistered = false
    }

    fun clearPendingPairing() {
        pairTimeoutJob?.cancel()
        pairTimeoutJob = null
        pendingPairAddress = null
        pendingPairName = null
    }

    fun isPairingInProgress(): Boolean = pendingPairAddress != null

    @SuppressLint("MissingPermission")
    fun loadBondedDevices() {
        val adapter = adapterProvider() ?: return
        if (!hasConnectPermission() || !adapter.isEnabled) return
        try {
            val bonded = adapter.bondedDevices.orEmpty().map { btDevice ->
                DiscoveredDevice(
                    id = btDevice.address,
                    name = safeDeviceName(btDevice),
                    address = btDevice.address,
                    transport = TransportType.BLUETOOTH_CLASSIC,
                    isPairedOrSaved = true,
                    isLiveNearby = false,
                    deviceCategory = deviceCategoryLabel(btDevice),
                    statusLabel = "Paired (Saved)"
                )
            }
            _devices.update { existing ->
                val byAddress = existing.associateBy { it.address }.toMutableMap()
                bonded.forEach { item ->
                    val prev = byAddress[item.address]
                    byAddress[item.address] = if (prev != null) {
                        prev.copy(
                            name = item.name,
                            isPairedOrSaved = true,
                            deviceCategory = item.deviceCategory ?: prev.deviceCategory,
                            statusLabel = when {
                                prev.isConnected -> "Connected"
                                prev.isLiveNearby -> "Live Nearby • Paired"
                                else -> "Paired (Saved)"
                            }
                        )
                    } else {
                        item
                    }
                }
                sortDevices(byAddress.values.toList())
            }
        } catch (se: SecurityException) {
            onDiscoveryError("Missing Bluetooth connect permission: ${se.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        val adapter = adapterProvider()
        if (adapter == null) {
            onDiscoveryError("Bluetooth hardware is not available on this device.")
            return false
        }
        if (!hasScanPermission() || !hasConnectPermission()) {
            onDiscoveryError("Bluetooth runtime permissions are required before scanning.")
            return false
        }
        if (!adapter.isEnabled) {
            onDiscoveryError("Bluetooth is turned off. Please enable Bluetooth in system settings.")
            return false
        }

        // Clear stale scan flags so only actively responding nearby peers are tagged Live Nearby.
        _devices.update { list ->
            sortDevices(
                list.filter { it.isPairedOrSaved || it.isConnected }
                    .map {
                        it.copy(
                            isLiveNearby = false,
                            rssiDbm = null,
                            statusLabel = if (it.isConnected) "Connected" else "Paired (Saved)"
                        )
                    }
            )
        }
        loadBondedDevices()

        return try {
            if (adapter.isDiscovering) {
                adapter.cancelDiscovery()
            }
            discoveryStartElapsedMs = SystemClock.elapsedRealtime()
            val started = adapter.startDiscovery()
            if (!started) {
                discoveryStartElapsedMs = null
                _isDiscovering.value = false
                onDiscoveryError("Bluetooth adapter declined startDiscovery().")
            } else {
                _isDiscovering.value = true
            }
            started
        } catch (se: SecurityException) {
            _isDiscovering.value = false
            onDiscoveryError("Bluetooth scan permission denied: ${se.message}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        val adapter = adapterProvider() ?: return
        if (!hasScanPermission()) return
        try {
            if (adapter.isDiscovering) {
                adapter.cancelDiscovery()
            }
        } catch (_: SecurityException) {
        } finally {
            _isDiscovering.value = false
        }
    }

    @SuppressLint("MissingPermission")
    fun pairDevice(address: String, displayName: String) {
        val adapter = adapterProvider()
        if (adapter == null || !adapter.isEnabled) {
            onDiscoveryError("Enable Bluetooth before pairing.")
            return
        }
        if (!hasConnectPermission()) {
            onDiscoveryError("Bluetooth connect permission is required to pair.")
            return
        }
        if (pendingPairAddress != null && pendingPairAddress != address) {
            onDiscoveryError(
                "Already pairing with ${pendingPairName ?: pendingPairAddress}. Pair one device at a time."
            )
            return
        }
        stopDiscovery()
        try {
            val device = adapter.getRemoteDevice(address)
            val resolvedName = safeDeviceName(device).ifBlank { displayName }
            if (device.bondState == BluetoothDevice.BOND_BONDED) {
                clearPendingPairing()
                onBondCompleted(address, resolvedName)
                return
            }
            pendingPairAddress = address
            pendingPairName = resolvedName
            if (device.bondState == BluetoothDevice.BOND_BONDING) {
                onPairingStatus("Already pairing with $resolvedName. Accept system prompt on both phones.")
                return
            }
            onPairingStatus("Preparing Bluetooth pairing with $resolvedName...")
            pairTimeoutJob?.cancel()
            pairTimeoutJob = pairScope.launch {
                // Allow cancelDiscovery() to finish in the Bluetooth HAL before createBond().
                delay(300L)
                if (pendingPairAddress != address) return@launch
                val started = runCatching { device.createBond() }.getOrDefault(false)
                if (started) {
                    onPairingStatus("Sent Bluetooth pairing request to $resolvedName...")
                    delay(PAIRING_TIMEOUT_MS)
                    if (pendingPairAddress == address) {
                        clearPendingPairing()
                        onDiscoveryError(
                            "Bluetooth pairing with $resolvedName timed out. Accept the prompt on both phones or pair in BT Settings."
                        )
                    }
                } else {
                    clearPendingPairing()
                    onDiscoveryError("Could not start Bluetooth pairing with $resolvedName. Try BT Settings.")
                }
            }
        } catch (se: SecurityException) {
            clearPendingPairing()
            onDiscoveryError("Bluetooth pairing permission denied: ${se.message}")
        } catch (iae: IllegalArgumentException) {
            clearPendingPairing()
            onDiscoveryError("Invalid Bluetooth address for pairing: ${iae.message}")
        }
    }

    fun markConnectedDevice(address: String?, connected: Boolean) {
        _devices.update { list ->
            val mapped = list.map { item ->
                if (address != null && item.address == address) {
                    item.copy(
                        isConnected = connected,
                        statusLabel = when {
                            connected -> "Connected"
                            item.isLiveNearby && item.isPairedOrSaved -> "Live Nearby • Paired"
                            item.isLiveNearby -> "Live Nearby"
                            item.isPairedOrSaved -> "Paired (Saved)"
                            else -> "Discovered"
                        }
                    )
                } else if (connected) {
                    item.copy(
                        isConnected = false,
                        statusLabel = when {
                            item.isLiveNearby && item.isPairedOrSaved -> "Live Nearby • Paired"
                            item.isLiveNearby -> "Live Nearby"
                            item.isPairedOrSaved -> "Paired (Saved)"
                            else -> "Discovered"
                        }
                    )
                } else {
                    item
                }
            }
            sortDevices(mapped)
        }
    }

    @SuppressLint("MissingPermission")
    private fun upsertDevice(
        device: BluetoothDevice,
        rssiDbm: Int?,
        seenInLiveScan: Boolean,
        extraName: String? = null
    ) {
        val address = device.address ?: return
        val paired = try {
            if (hasConnectPermission()) device.bondState == BluetoothDevice.BOND_BONDED else false
        } catch (_: SecurityException) {
            false
        }
        val deviceType = try {
            if (hasConnectPermission()) device.type else BluetoothDevice.DEVICE_TYPE_UNKNOWN
        } catch (_: SecurityException) {
            BluetoothDevice.DEVICE_TYPE_UNKNOWN
        }
        // Ignore BLE-only beacons/accessories for Classic RFCOMM unless already bonded.
        if (!paired && deviceType == BluetoothDevice.DEVICE_TYPE_LE) {
            return
        }
        val category = deviceCategoryLabel(device)

        val firstDiscoveredElapsed = discoveryStartElapsedMs
        if (seenInLiveScan && firstDiscoveredElapsed != null && _lastDiscoveryTimeMs.value == null) {
            _lastDiscoveryTimeMs.value =
                (SystemClock.elapsedRealtime() - firstDiscoveredElapsed).coerceAtLeast(1L)
        }

        _devices.update { current ->
            val index = current.indexOfFirst { it.address == address }
            val prev = current.getOrNull(index)
            val name = safeDeviceName(device, extraName = extraName, existingName = prev?.name)
            val isLive = seenInLiveScan || (prev?.isLiveNearby == true)
            val isConnected = prev?.isConnected == true
            val updated = DiscoveredDevice(
                id = address,
                name = name,
                address = address,
                transport = TransportType.BLUETOOTH_CLASSIC,
                isPairedOrSaved = paired,
                isLiveNearby = isLive,
                deviceCategory = category ?: prev?.deviceCategory,
                isConnected = isConnected,
                rssiDbm = rssiDbm ?: prev?.rssiDbm,
                statusLabel = when {
                    isConnected -> "Connected"
                    isLive && paired -> "Live Nearby • Paired"
                    isLive -> "Live Nearby"
                    paired -> "Paired (Saved)"
                    else -> "Discovered"
                }
            )
            val next = if (index >= 0) {
                current.toMutableList().apply { set(index, updated) }
            } else {
                current + updated
            }
            sortDevices(next)
        }
    }

    @SuppressLint("MissingPermission")
    private fun refreshCachedNamesFromAdapter() {
        val adapter = adapterProvider() ?: return
        if (!hasConnectPermission()) return
        _devices.update { current ->
            val refreshed = current.map { item ->
                val resolved = runCatching {
                    val remote = adapter.getRemoteDevice(item.address)
                    safeDeviceName(remote, extraName = null, existingName = item.name)
                }.getOrDefault(item.name)
                if (resolved != item.name) item.copy(name = resolved) else item
            }
            sortDevices(refreshed)
        }
    }

    private fun sortDevices(list: List<DiscoveredDevice>): List<DiscoveredDevice> {
        return list.sortedWith(
            compareByDescending<DiscoveredDevice> { it.isConnected }
                .thenByDescending { it.isLiveNearby }
                .thenByDescending { it.deviceCategory == "Phone" }
                .thenByDescending { it.rssiDbm ?: Int.MIN_VALUE }
                .thenBy { it.name.lowercase() }
        )
    }

    @SuppressLint("MissingPermission")
    private fun deviceCategoryLabel(device: BluetoothDevice): String? {
        return try {
            val major = if (hasConnectPermission()) device.bluetoothClass?.majorDeviceClass else null
            when (major) {
                BluetoothClass.Device.Major.PHONE -> "Phone"
                BluetoothClass.Device.Major.COMPUTER -> "Computer"
                BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio / Accessory"
                BluetoothClass.Device.Major.WEARABLE -> "Wearable"
                BluetoothClass.Device.Major.PERIPHERAL -> "Peripheral"
                null -> null
                else -> "Bluetooth Device"
            }
        } catch (_: SecurityException) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(
        device: BluetoothDevice,
        extraName: String? = null,
        existingName: String? = null
    ): String {
        return try {
            if (hasConnectPermission()) {
                val aliasName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    device.alias?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                val resolved = extraName?.takeIf { it.isNotBlank() }
                    ?: aliasName
                    ?: device.name?.takeIf { it.isNotBlank() }
                if (resolved != null) {
                    resolved
                } else if (!existingName.isNullOrBlank() &&
                    !existingName.startsWith("Bluetooth Peer (") &&
                    !existingName.startsWith("Bluetooth Device (") &&
                    existingName != device.address
                ) {
                    existingName
                } else {
                    "Bluetooth Device (${device.address})"
                }
            } else {
                device.address ?: "Unknown Bluetooth Device"
            }
        } catch (_: SecurityException) {
            device.address ?: "Unknown Bluetooth Device"
        }
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
