package com.vaanilink.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.vaanilink.ai.data.local.VaaniLinkDatabase
import com.vaanilink.ai.domain.model.DiscoveredDevice
import com.vaanilink.ai.domain.model.ExperimentConfiguration
import com.vaanilink.ai.domain.model.ExperimentMode
import com.vaanilink.ai.domain.model.HardwareAvailability
import com.vaanilink.ai.domain.model.LinkMetricsSnapshot
import com.vaanilink.ai.domain.model.MessageType
import com.vaanilink.ai.domain.model.TransportConnectionState
import com.vaanilink.ai.domain.model.TransportEndpointState
import com.vaanilink.ai.domain.model.TransportType
import com.vaanilink.ai.experiment.ExperimentManager
import com.vaanilink.ai.experiment.LinkSelectionPolicy
import com.vaanilink.ai.experiment.PreTransmissionFeatures
import com.vaanilink.ai.messaging.AcknowledgementManager
import com.vaanilink.ai.messaging.MessageDispatcher
import com.vaanilink.ai.messaging.MessageManager
import com.vaanilink.ai.messaging.MessagePacket
import com.vaanilink.ai.messaging.MessageProtocol
import com.vaanilink.ai.messaging.MessageRepository
import com.vaanilink.ai.transport.PeerTransportManager
import com.vaanilink.ai.transport.TransportEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ExperimentAndDatasetTest {

    private lateinit var db: VaaniLinkDatabase
    private lateinit var tempDir: File

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = VaaniLinkDatabase.inMemory(context)
        tempDir = createTempDirectory("vaanilink_exp_test").toFile()
    }

    @After
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
    }

    private class AutoAckDriver(
        override val transportType: TransportType,
        initialMetrics: LinkMetricsSnapshot
    ) : PeerTransportManager {
        val mutableState = MutableStateFlow(
            TransportEndpointState(
                transport = transportType,
                hardwareAvailability = HardwareAvailability.SUPPORTED_ENABLED,
                connectionState = TransportConnectionState.CONNECTED,
                connectedDeviceName = "Peer ${transportType.displayName}",
                connectedDeviceAddress = "11:22:33:44:55:66",
                metrics = initialMetrics
            )
        )
        override val state: StateFlow<TransportEndpointState> = mutableState.asStateFlow()

        val mutableEvents = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 32)
        override val events: Flow<TransportEvent> = mutableEvents.asSharedFlow()

        override fun refreshState() = Unit
        override fun startDiscovery() = Unit
        override fun stopDiscovery() = Unit
        override fun connect(device: DiscoveredDevice) = Unit
        override fun disconnect() = Unit

        override suspend fun sendEncodedFrame(encodedFrame: String): Boolean {
            val packet = MessageProtocol.decode(encodedFrame, transportType) ?: return false
            if (packet.messageType == MessageType.TEXT) {
                mutableEvents.emit(
                    TransportEvent.PacketReceived(
                        MessagePacket(
                            messageId = packet.messageId,
                            senderId = "remote-peer",
                            receiverId = packet.senderId,
                            senderName = "Remote",
                            content = "ACK",
                            timestampMs = System.currentTimeMillis(),
                            transport = transportType,
                            messageType = MessageType.ACK,
                            sequenceNumber = packet.sequenceNumber
                        )
                    )
                )
            }
            return true
        }

        override suspend fun sendTextMessage(messageId: String, text: String): Boolean = true

        override fun recordAckTelemetry(latencyMs: Long, throughputKbps: Double) {
            mutableState.value = mutableState.value.copy(
                metrics = mutableState.value.metrics.copy(
                    isAvailable = true,
                    latencyMs = latencyMs,
                    throughputKbps = throughputKbps
                )
            )
        }

        override fun release() = Unit
    }

    @Test
    fun selectionPolicyRespectsPayloadSizeAndPreTransmissionMetrics() {
        val smallFeatures = PreTransmissionFeatures(
            bluetoothAvailable = true,
            wifiDirectAvailable = true,
            bluetoothDiscoveryTimeMs = 1200L,
            wifiDirectDiscoveryTimeMs = 1500L,
            bluetoothConnectionTimeMs = 500L,
            wifiDirectConnectionTimeMs = 1900L,
            bluetoothLatencyMs = 18L,
            wifiDirectLatencyMs = 24L,
            bluetoothThroughputKbps = 120.0,
            wifiDirectThroughputKbps = 950.0,
            bluetoothRssiDbm = -60,
            wifiDirectRssiDbm = null,
            messageSizeBytes = 256
        )
        assertEquals(
            TransportType.BLUETOOTH_CLASSIC,
            LinkSelectionPolicy.recommendPreferredLink(smallFeatures)
        )

        val largeFeatures = smallFeatures.copy(messageSizeBytes = 2048)
        assertEquals(
            TransportType.WIFI_DIRECT,
            LinkSelectionPolicy.recommendPreferredLink(largeFeatures)
        )
        assertEquals(
            TransportType.NONE,
            LinkSelectionPolicy.selectTransportForExperiment(ExperimentMode.ADAPTIVE_ML, largeFeatures)
        )
    }

    @Test
    fun experimentRunnerCollectsTrialsWithoutFutureOutcomeLeakageAndExportsExactDatasetColumns() {
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val btDriver = AutoAckDriver(
                TransportType.BLUETOOTH_CLASSIC,
                LinkMetricsSnapshot(
                    transport = TransportType.BLUETOOTH_CLASSIC,
                    isAvailable = true,
                    discoveryTimeMs = 1100L,
                    connectionTimeMs = 450L,
                    signalStrengthDbm = -59
                )
            )
            val wifiDriver = AutoAckDriver(
                TransportType.WIFI_DIRECT,
                LinkMetricsSnapshot(
                    transport = TransportType.WIFI_DIRECT,
                    isAvailable = true,
                    discoveryTimeMs = 1600L,
                    connectionTimeMs = 1800L,
                    signalStrengthDbm = null
                )
            )

            val msgRepo = MessageRepository(db.messageDao(), scope)
            val ackMgr = AcknowledgementManager(scope, ackTimeoutMs = 2_000L, maxRetries = 1)
            val dispatcher = MessageDispatcher(btDriver, wifiDriver)
            val msgMgr = MessageManager(scope, msgRepo, dispatcher, ackMgr)

            val expMgr = ExperimentManager(
                scope = scope,
                messageManager = msgMgr,
                bluetoothStateProvider = { btDriver.state.value },
                wifiDirectStateProvider = { wifiDriver.state.value },
                experimentDao = db.experimentDao(),
                experimentTrialDao = db.experimentTrialDao(),
                interTrialDelayMs = 20L
            )

            expMgr.startExperiment(
                ExperimentConfiguration(
                    experimentId = "EXP_TEST_01",
                    mode = ExperimentMode.RULE_BASED,
                    selectedPeerAddress = "11:22:33:44:55:66",
                    selectedPeerName = "Peer",
                    payloadBytes = 256,
                    trialCount = 3,
                    maxDurationSeconds = 30
                )
            )

            // Wait for completion (up to 12s under CI/Robolectric load)
            for (tick in 1..240) {
                if (!expMgr.runStatus.value.isRunning && expMgr.runStatus.value.completedTrials == 3) {
                    break
                }
                delay(50L)
            }

            val summary = db.experimentDao().getAllOnce().single()
            assertEquals("EXP_TEST_01", summary.experimentId)
            assertEquals("COMPLETED", summary.status)
            assertEquals(3, summary.successCount)
            assertEquals(0, summary.failureCount)

            val trials = db.experimentTrialDao().getAllForExport()
            assertEquals(3, trials.size)

            // First trial must NOT contain its own future outcome as pre-transmission latency
            assertNull(trials[0].bluetoothLatencyMs)
            assertNotNull(trials[0].ackLatencyMs)
            assertTrue(trials[0].delivered)
            assertEquals(256, trials[0].messageSizeBytes)
            assertEquals(450L, trials[0].connectionOverheadMs)
            assertNull(trials[0].wifiDirectRssiDbm)

            val export = expMgr.exportDatasetCsv(tempDir)
            assertNotNull(export)
            assertEquals(3, export!!.rowCount)

            val lines = export.mlDatasetFile.readLines()
            assertEquals(4, lines.size) // header + 3 rows
            assertEquals(
                "bluetooth_available,wifi_direct_available,bluetooth_discovery_time,wifi_discovery_time," +
                    "bluetooth_connection_time,wifi_connection_time,bluetooth_latency,wifi_latency," +
                    "bluetooth_throughput,wifi_throughput,bluetooth_rssi,wifi_rssi,message_size,preferred_link",
                lines.first()
            )
            assertTrue(lines[1].endsWith(",256,BLUETOOTH_CLASSIC"))

            scope.coroutineContext[Job]?.cancelAndJoin()
        }
    }
}
