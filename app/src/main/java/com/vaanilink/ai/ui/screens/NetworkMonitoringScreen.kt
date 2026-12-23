package com.vaanilink.ai.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaanilink.ai.data.local.entity.TransmissionHistoryEntity
import com.vaanilink.ai.domain.model.LinkMetricsSnapshot
import com.vaanilink.ai.ui.components.MetricTile
import com.vaanilink.ai.ui.components.SectionHeader
import com.vaanilink.ai.ui.components.StatusBadge
import com.vaanilink.ai.ui.components.UnavailableStateBanner
import com.vaanilink.ai.ui.components.VaaniCard
import com.vaanilink.ai.ui.theme.StatusError
import com.vaanilink.ai.ui.theme.StatusSuccess
import com.vaanilink.ai.ui.theme.StatusWarning
import com.vaanilink.ai.ui.viewmodel.NetworkMonitoringViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NetworkMonitoringScreen(
    viewModel: NetworkMonitoringViewModel
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val anyAvailable = state.bluetoothMetrics.isAvailable || state.wifiDirectMetrics.isAvailable

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = "Network Monitoring",
                subtitle = "Measured latency, throughput, connection times, signal strength, and history"
            )
        }

        if (!anyAvailable) {
            item {
                UnavailableStateBanner(
                    title = "No Live Link Measurements Yet",
                    description = "Connect via Bluetooth Classic or Wi-Fi Direct and exchange messages to measure real discovery time, setup time, ACK latency, payload throughput, and signal strength. Missing values remain Unavailable rather than 0.",
                    icon = Icons.Rounded.NetworkCheck
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { viewModel.exportMeasurementsCsv() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export CSV")
                }
                OutlinedButton(
                    onClick = { viewModel.clearHistory() },
                    enabled = state.recentTransmissions.isNotEmpty() || state.recentMeasurements.isNotEmpty()
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear")
                }
            }
        }

        state.exportStatusMessage?.let { msg ->
            item {
                VaaniCard(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        item {
            SectionHeader(
                title = "Bluetooth Classic Telemetry",
                subtitle = "Availability: ${if (state.bluetoothAvailable) "Enabled" else "Unavailable"} • ${state.bluetoothState.label}"
            )
        }
        item {
            TelemetryGrid(snapshot = state.bluetoothMetrics, primaryIcon = Icons.Rounded.Bluetooth)
        }

        item {
            SectionHeader(
                title = "Wi-Fi Direct Telemetry",
                subtitle = "Availability: ${if (state.wifiDirectAvailable) "Enabled" else "Unavailable"} • ${state.wifiDirectState.label}"
            )
        }
        item {
            TelemetryGrid(snapshot = state.wifiDirectMetrics, primaryIcon = Icons.Rounded.Wifi)
        }

        item {
            SectionHeader(
                title = "Transmission History",
                subtitle = "${state.recentTransmissions.size} persisted records (${state.recentMeasurements.size} snapshots)"
            )
        }

        if (state.recentTransmissions.isEmpty()) {
            item {
                UnavailableStateBanner(
                    title = "No Persisted Transmission History",
                    description = "Completed and failed message transmissions with measured bytes, ACK latency, and throughput are saved automatically.",
                    icon = Icons.Rounded.History
                )
            }
        } else {
            items(state.recentTransmissions, key = { it.id }) { tx ->
                TransmissionHistoryCard(record = tx)
            }
        }
    }
}

@Composable
private fun TelemetryGrid(
    snapshot: LinkMetricsSnapshot,
    primaryIcon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "ACK Latency",
                value = snapshot.latencyMs?.let { "$it ms" } ?: "Unavailable",
                icon = Icons.Rounded.Speed,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Throughput",
                value = snapshot.throughputKbps?.let {
                    String.format(Locale.US, "%.1f kbps", it)
                } ?: "Unavailable",
                icon = primaryIcon,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "Discovery Time",
                value = snapshot.discoveryTimeMs?.let { "$it ms" } ?: "Unavailable",
                icon = Icons.Rounded.Schedule,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Connection Setup",
                value = snapshot.connectionTimeMs?.let { "$it ms" } ?: "Unavailable",
                icon = Icons.Rounded.Schedule,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "Signal (RSSI)",
                value = snapshot.signalStrengthDbm?.let { "$it dBm" } ?: "Unavailable",
                icon = Icons.Rounded.SignalCellularAlt,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Last Payload",
                value = snapshot.lastMessageSizeBytes?.let { "$it B" } ?: "Unavailable",
                icon = primaryIcon,
                modifier = Modifier.weight(1f)
            )
        }
        VaaniCard {
            Text(
                text = "ACK Status: ${snapshot.lastAckStatus ?: "Unavailable"}",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Delivery Outcome: ${snapshot.lastDeliveryOutcome ?: "Unavailable"}",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Retry Count: ${snapshot.lastRetryCount?.toString() ?: "Unavailable"}",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun TransmissionHistoryCard(record: TransmissionHistoryEntity) {
    val formatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }
    val statusColor = when (record.deliveryOutcome) {
        "DELIVERED" -> StatusSuccess
        "FAILED" -> StatusError
        else -> StatusWarning
    }

    VaaniCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = record.transport.replace('_', ' '),
                style = MaterialTheme.typography.titleMedium
            )
            StatusBadge(label = record.deliveryOutcome, color = statusColor)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Payload: ${record.messageSizeBytes} B • ACK: ${record.ackStatus} • Retries: ${record.retryCount}",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "ACK Latency: ${record.ackLatencyMs?.let { "$it ms" } ?: "Unavailable"} • Throughput: ${
                record.throughputKbps?.let { String.format(Locale.US, "%.2f kbps", it) } ?: "Unavailable"
            }",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "Send Duration: ${record.sendDurationMs?.let { "$it ms" } ?: "Unavailable"} • RSSI: ${
                record.rssiDbm?.let { "$it dBm" } ?: "Unavailable"
            }",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = formatter.format(Date(record.timestampMs)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
