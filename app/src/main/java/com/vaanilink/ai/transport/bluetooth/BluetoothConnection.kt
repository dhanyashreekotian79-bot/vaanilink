package com.vaanilink.ai.transport.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages RFCOMM server socket listening (both secure and insecure incoming
 * connections) and client socket connection establishment on IO dispatchers
 * without blocking the main thread.
 */
class BluetoothConnection(
    private val scope: CoroutineScope,
    private val adapterProvider: () -> BluetoothAdapter?,
    private val hasConnectPermission: () -> Boolean,
    private val hasScanPermission: () -> Boolean,
    private val onConnected: (
        socket: BluetoothSocket,
        remoteName: String,
        remoteAddress: String,
        connectionTimeMs: Long,
        roleLabel: String
    ) -> Unit,
    private val onConnecting: (peerName: String) -> Unit,
    private val onError: (String) -> Unit
) {
    companion object {
        const val SERVICE_NAME = "VaaniLinkRFCOMM"
        const val INSECURE_SERVICE_NAME = "VaaniLinkRFCOMMInsecure"
        val SERVICE_UUID: UUID = UUID.fromString("8a4d2c10-6b7e-4b92-9f4e-3d5c8b21a701")
        val INSECURE_SERVICE_UUID: UUID = UUID.fromString("8a4d2c10-6b7e-4b92-9f4e-3d5c8b21a702")
    }

    private val serverSockets = mutableListOf<BluetoothServerSocket>()
    private var acceptSecureJob: Job? = null
    private var acceptInsecureJob: Job? = null
    private var connectJob: Job? = null
    private val acceptClaimed = AtomicBoolean(false)

    @Volatile
    private var activeSocket: BluetoothSocket? = null

    @SuppressLint("MissingPermission")
    fun startAcceptServer() {
        val adapter = adapterProvider() ?: return
        if (!adapter.isEnabled || !hasConnectPermission()) return
        if (acceptSecureJob?.isActive == true || acceptInsecureJob?.isActive == true) return

        acceptClaimed.set(false)
        acceptSecureJob = launchAcceptLoop(adapter, useSecure = true)
        acceptInsecureJob = launchAcceptLoop(adapter, useSecure = false)
    }

    @SuppressLint("MissingPermission")
    private fun launchAcceptLoop(adapter: BluetoothAdapter, useSecure: Boolean): Job {
        return scope.launch(Dispatchers.IO) {
            var localServer: BluetoothServerSocket? = null
            try {
                localServer = if (useSecure) {
                    adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
                } else {
                    adapter.listenUsingInsecureRfcommWithServiceRecord(
                        INSECURE_SERVICE_NAME,
                        INSECURE_SERVICE_UUID
                    )
                }
                synchronized(serverSockets) {
                    serverSockets.add(localServer)
                }
                while (currentCoroutineContext().isActive && activeSocket == null) {
                    val acceptedStart = SystemClock.elapsedRealtime()
                    val socket = localServer.accept() ?: break
                    if (!acceptClaimed.compareAndSet(false, true)) {
                        runCatching { socket.close() }
                        break
                    }
                    val elapsed = (SystemClock.elapsedRealtime() - acceptedStart).coerceAtLeast(1L)
                    activeSocket = socket
                    val remote = socket.remoteDevice
                    val name = safeRemoteName(remote)
                    val address = remote.address ?: "Unknown"
                    closeServerSocketsOnly()
                    onConnected(socket, name, address, elapsed, "RFCOMM Server")
                    break
                }
            } catch (_: IOException) {
                // Socket closed or cancelled normally during shutdown/connect switch
            } catch (se: SecurityException) {
                onError("Bluetooth accept permission denied: ${se.message}")
            } finally {
                runCatching { localServer?.close() }
                synchronized(serverSockets) {
                    serverSockets.remove(localServer)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(address: String, displayName: String) {
        val adapter = adapterProvider()
        if (adapter == null) {
            onError("Bluetooth hardware unavailable.")
            return
        }
        if (!adapter.isEnabled) {
            onError("Bluetooth is turned off. Enable Bluetooth before connecting.")
            return
        }
        if (!hasConnectPermission()) {
            onError("Bluetooth connect permission is required.")
            return
        }

        connectJob?.cancel()
        closeActiveSocket()
        stopAcceptServer()
        onConnecting(displayName)

        connectJob = scope.launch(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            try {
                if (hasScanPermission() && adapter.isDiscovering) {
                    adapter.cancelDiscovery()
                }
                val device: BluetoothDevice = adapter.getRemoteDevice(address)
                val preferSecureFirst = device.bondState == BluetoothDevice.BOND_BONDED
                val candidateSocket = connectWithFallback(device, preferSecureFirst)

                val elapsed = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(1L)
                activeSocket = candidateSocket
                val name = safeRemoteName(device).ifBlank { displayName }
                onConnected(candidateSocket, name, address, elapsed, "RFCOMM Client")
            } catch (ioe: IOException) {
                onError(
                    "Bluetooth connection failed (${ioe.message ?: "Peer unreachable"}). " +
                        "Ensure VaaniLink AI is open on $displayName and Bluetooth is enabled."
                )
                withContext(Dispatchers.Main) {
                    startAcceptServer()
                }
            } catch (se: SecurityException) {
                onError("Bluetooth permission denied while connecting: ${se.message}")
            } catch (iae: IllegalArgumentException) {
                onError("Invalid Bluetooth device address: ${iae.message}")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectWithFallback(device: BluetoothDevice, preferSecureFirst: Boolean): BluetoothSocket {
        val strategies = if (preferSecureFirst) listOf(true, false) else listOf(false, true)
        var lastError: IOException? = null
        for (useSecure in strategies) {
            var socket: BluetoothSocket? = null
            try {
                socket = if (useSecure) {
                    device.createRfcommSocketToServiceRecord(SERVICE_UUID)
                } else {
                    device.createInsecureRfcommSocketToServiceRecord(INSECURE_SERVICE_UUID)
                }
                socket.connect()
                return socket
            } catch (ioe: IOException) {
                lastError = ioe
                runCatching { socket?.close() }
            }
        }
        throw lastError ?: IOException("Unable to open RFCOMM socket")
    }

    fun stopAcceptServer() {
        acceptSecureJob?.cancel()
        acceptInsecureJob?.cancel()
        acceptSecureJob = null
        acceptInsecureJob = null
        closeServerSocketsOnly()
    }

    fun closeActiveSocket() {
        connectJob?.cancel()
        connectJob = null
        val socket = activeSocket
        activeSocket = null
        runCatching { socket?.close() }
    }

    fun closeAll() {
        closeActiveSocket()
        stopAcceptServer()
    }

    private fun closeServerSocketsOnly() {
        val snapshot = synchronized(serverSockets) {
            val copy = serverSockets.toList()
            serverSockets.clear()
            copy
        }
        snapshot.forEach { srv -> runCatching { srv.close() } }
    }

    @SuppressLint("MissingPermission")
    private fun safeRemoteName(device: BluetoothDevice): String {
        return try {
            if (hasConnectPermission()) {
                val aliasName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    device.alias?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                aliasName
                    ?: device.name?.takeIf { it.isNotBlank() }
                    ?: device.address
                    ?: "Bluetooth Peer"
            } else {
                device.address ?: "Bluetooth Peer"
            }
        } catch (_: SecurityException) {
            device.address ?: "Bluetooth Peer"
        }
    }
}
