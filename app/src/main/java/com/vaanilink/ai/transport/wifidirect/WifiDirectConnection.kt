package com.vaanilink.ai.transport.wifidirect

import android.annotation.SuppressLint
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Manages Wi-Fi P2P group connection initiation, Group Owner ServerSocket hosting,
 * and Client Socket connection with safe retries and connection timing.
 */
class WifiDirectConnection(
    private val scope: CoroutineScope,
    private val managerProvider: () -> WifiP2pManager?,
    private val channelProvider: () -> WifiP2pManager.Channel?,
    private val hasDiscoveryPermission: () -> Boolean,
    private val onConnecting: (peerName: String) -> Unit,
    private val onSocketEstablished: (
        socket: Socket,
        roleLabel: String,
        peerAddress: String,
        connectionTimeMs: Long
    ) -> Unit,
    private val onError: (String) -> Unit
) {
    companion object {
        const val SERVER_PORT = 8988
        private const val SOCKET_CONNECT_TIMEOUT_MS = 4_000
        private const val SERVER_ACCEPT_TIMEOUT_MS = 35_000
        private const val MAX_CLIENT_RETRIES = 16
        private const val CLIENT_RETRY_DELAY_MS = 600L
        private const val GROUP_NEGOTIATION_TIMEOUT_MS = 25_000L
    }

    private var serverSocket: ServerSocket? = null
    private var acceptSocket: Socket? = null
    private var socketJob: Job? = null
    private var negotiationTimeoutJob: Job? = null
    private var connectStartElapsedMs: Long? = null
    private var targetPeerAddress: String? = null

    @SuppressLint("MissingPermission")
    fun connectToPeer(deviceAddress: String, deviceName: String) {
        val manager = managerProvider()
        val channel = channelProvider()
        if (manager == null || channel == null) {
            onError("Wi-Fi Direct manager is not initialized.")
            return
        }
        if (!hasDiscoveryPermission()) {
            onError("Permission required before connecting to Wi-Fi Direct peers.")
            return
        }
        if ((acceptSocket?.isConnected == true && acceptSocket?.isClosed == false) ||
            (connectStartElapsedMs != null && targetPeerAddress != null && targetPeerAddress != deviceAddress)
        ) {
            onError("Already pairing/connected to a single Wi-Fi Direct peer. Disconnect or cancel first.")
            return
        }

        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            wps.setup = WpsInfo.PBC
        }

        negotiationTimeoutJob?.cancel()
        targetPeerAddress = deviceAddress
        connectStartElapsedMs = SystemClock.elapsedRealtime()
        onConnecting(deviceName)

        try {
            manager.connect(
                channel,
                config,
                object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        startNegotiationTimeout(manager, channel, deviceName)
                    }

                    override fun onFailure(reasonCode: Int) {
                        connectStartElapsedMs = null
                        onError(
                            "Wi-Fi Direct connection failed (${WifiDirectDiscovery.reasonLabel(reasonCode)}). " +
                                "Ensure Location and Wi-Fi are enabled on both devices."
                        )
                    }
                }
            )
        } catch (se: SecurityException) {
            connectStartElapsedMs = null
            onError("Wi-Fi Direct connect permission denied: ${se.message}")
        }
    }

    private fun startNegotiationTimeout(
        manager: WifiP2pManager,
        channel: WifiP2pManager.Channel,
        deviceName: String
    ) {
        negotiationTimeoutJob?.cancel()
        negotiationTimeoutJob = scope.launch {
            delay(GROUP_NEGOTIATION_TIMEOUT_MS)
            if (acceptSocket?.isConnected != true && socketJob?.isActive != true) {
                connectStartElapsedMs = null
                runCatching { manager.cancelConnect(channel, null) }
                onError(
                    "Wi-Fi Direct timed out connecting to $deviceName. " +
                        "Ensure $deviceName has Wi-Fi, Location, and VaaniLink AI open and accepts the P2P prompt."
                )
            }
        }
    }

    fun handleConnectionInfo(info: WifiP2pInfo) {
        if (!info.groupFormed) {
            negotiationTimeoutJob?.cancel()
            negotiationTimeoutJob = null
            return
        }
        val hostAddress = info.groupOwnerAddress ?: return
        negotiationTimeoutJob?.cancel()
        negotiationTimeoutJob = null
        if (acceptSocket?.isConnected == true && acceptSocket?.isClosed == false) return
        if (socketJob?.isActive == true) return

        val startedAt = connectStartElapsedMs ?: SystemClock.elapsedRealtime()
        if (info.isGroupOwner) {
            startGroupOwnerServer(startedAt)
        } else {
            connectAsGroupClient(hostAddress, startedAt)
        }
    }

    private fun startGroupOwnerServer(startedAtMs: Long) {
        socketJob = scope.launch(Dispatchers.IO) {
            var localServer: ServerSocket? = null
            try {
                // Set SO_REUSEADDR before binding so rapid group re-formation avoids EADDRINUSE.
                localServer = ServerSocket().apply {
                    reuseAddress = true
                    soTimeout = SERVER_ACCEPT_TIMEOUT_MS
                    bind(InetSocketAddress(SERVER_PORT))
                }
                serverSocket = localServer
                val clientSocket = localServer.accept().apply {
                    tcpNoDelay = true
                }
                acceptSocket = clientSocket
                val elapsed = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(1L)
                connectStartElapsedMs = null
                runCatching { localServer.close() }
                serverSocket = null
                val remoteIp = clientSocket.inetAddress?.hostAddress ?: "Group Client"
                onSocketEstablished(clientSocket, "Group Owner", remoteIp, elapsed)
            } catch (ioe: IOException) {
                if (currentCoroutineContext().isActive) {
                    cleanDeadP2pGroup()
                    onError("Wi-Fi Direct Group Owner socket error: ${ioe.message}")
                }
            } finally {
                runCatching { localServer?.close() }
                if (serverSocket === localServer) serverSocket = null
            }
        }
    }

    private fun connectAsGroupClient(ownerAddress: InetAddress, startedAtMs: Long) {
        socketJob = scope.launch(Dispatchers.IO) {
            val host = ownerAddress.hostAddress ?: return@launch
            var lastException: IOException? = null
            repeat(MAX_CLIENT_RETRIES) { attempt ->
                if (!currentCoroutineContext().isActive) return@launch
                val socket = Socket()
                try {
                    socket.connect(InetSocketAddress(host, SERVER_PORT), SOCKET_CONNECT_TIMEOUT_MS)
                    socket.tcpNoDelay = true
                    acceptSocket = socket
                    val elapsed = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(1L)
                    connectStartElapsedMs = null
                    onSocketEstablished(socket, "Group Client", host, elapsed)
                    return@launch
                } catch (ioe: IOException) {
                    lastException = ioe
                    runCatching { socket.close() }
                    if (attempt < MAX_CLIENT_RETRIES - 1) {
                        delay(CLIENT_RETRY_DELAY_MS)
                    }
                }
            }
            connectStartElapsedMs = null
            cleanDeadP2pGroup()
            onError(
                "Wi-Fi Direct Group formed with $host, but peer socket refused connection " +
                    "(${lastException?.message}). Ensure VaaniLink AI is open on the Group Owner phone."
            )
        }
    }

    private fun cleanDeadP2pGroup() {
        val manager = managerProvider()
        val channel = channelProvider()
        if (manager != null && channel != null) {
            runCatching { manager.cancelConnect(channel, null) }
            runCatching { manager.removeGroup(channel, null) }
        }
    }

    fun disconnectP2pGroup() {
        closeSocketsOnly()
        cleanDeadP2pGroup()
    }

    fun closeSocketsOnly() {
        connectStartElapsedMs = null
        targetPeerAddress = null
        negotiationTimeoutJob?.cancel()
        negotiationTimeoutJob = null
        socketJob?.cancel()
        socketJob = null
        runCatching { acceptSocket?.close() }
        runCatching { serverSocket?.close() }
        acceptSocket = null
        serverSocket = null
    }
}
