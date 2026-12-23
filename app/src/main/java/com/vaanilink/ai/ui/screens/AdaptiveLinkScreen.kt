package com.vaanilink.ai.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Forest
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaanilink.ai.adaptive.RecoveryRecord
import com.vaanilink.ai.data.local.entity.MLPredictionEntity
import com.vaanilink.ai.domain.model.CommunicationMode
import com.vaanilink.ai.domain.model.LinkMetricsSnapshot
import com.vaanilink.ai.ml.ModelPredictionResult
import com.vaanilink.ai.ui.components.SectionHeader
import com.vaanilink.ai.ui.components.StatusBadge
import com.vaanilink.ai.ui.components.UnavailableStateBanner
import com.vaanilink.ai.ui.components.VaaniCard
import com.vaanilink.ai.ui.theme.StatusError
import com.vaanilink.ai.ui.theme.StatusSuccess
import com.vaanilink.ai.ui.theme.StatusWarning
import com.vaanilink.ai.ui.viewmodel.AdaptiveLinkViewModel
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdaptiveLinkScreen(
    viewModel: AdaptiveLinkViewModel
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val payloadSizes = listOf(128, 256, 512, 1024, 4096)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = "Adaptive Link Selection",
                subtitle = "Automatically recommends the best connection using live network conditions and ML models"
            )
        }

        // Recommendation & Selected Model Card
        item {
            VaaniCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = "Recommended Transport",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    StatusBadge(
                        label = if (state.decision.isMlAvailable) "ML Ready" else "Rule-Based Active",
                        color = if (state.decision.isMlAvailable) StatusSuccess else StatusWarning
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = state.adaptiveSelection.selectedTransport.displayName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = state.adaptiveSelection.explanation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Active Mode: ${state.communicationMode.label} • Engine: ${
                        if (state.decision.isMlAvailable) state.decision.selectedModelLabel else "Rule-Based Policy"
                    }",
                    style = MaterialTheme.typography.bodyMedium
                )
                // Show confidence only when properly supported by a loaded ML model
                val confidence = state.decision.confidencePercent
                Text(
                    text = if (state.decision.isMlAvailable && confidence != null) {
                        "Prediction Confidence: ${String.format(Locale.US, "%.1f%%", confidence)}"
                    } else {
                        "Prediction Confidence: Available once trained ML models are loaded"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Decision Tree & Random Forest Model Outputs + Controls
        item {
            VaaniCard {
                Text("Link Selection & Model Predictions", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))

                Text("Communication Mode", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CommunicationMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.communicationMode == mode,
                            onClick = { viewModel.setCommunicationMode(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Message Size", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    payloadSizes.forEach { size ->
                        FilterChip(
                            selected = state.messageSizeBytes == size,
                            onClick = { viewModel.setReferenceMessageSize(size) },
                            label = { Text("$size B") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                ModelPredictionRow(
                    title = "Decision Tree Prediction",
                    icon = Icons.Rounded.AccountTree,
                    result = state.decision.decisionTreePrediction
                )
                Spacer(modifier = Modifier.height(8.dp))
                ModelPredictionRow(
                    title = "Random Forest Prediction",
                    icon = Icons.Rounded.Forest,
                    result = state.decision.randomForestPrediction
                )

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { viewModel.evaluateAndSave() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Recommendation Snapshot")
                }
            }
        }

        if (!state.decision.isMlAvailable) {
            item {
                UnavailableStateBanner(
                    title = "ML Models Pending Training — Rule-Based Mode Active",
                    description = "Run real two-device experiment trials to train Decision Tree and Random Forest models. Until trained models are added, Rule-Based selection uses your live Bluetooth Classic and Wi-Fi Direct measurements.",
                    icon = Icons.Rounded.Psychology
                )
            }
        }

        // Availability & Current Measurements
        item {
            TransportMetricsCard(
                title = "Bluetooth Classic",
                available = state.bluetoothAvailable,
                icon = Icons.Rounded.Bluetooth,
                snapshot = state.bluetoothMetrics
            )
        }

        item {
            TransportMetricsCard(
                title = "Wi-Fi Direct",
                available = state.wifiDirectAvailable,
                icon = Icons.Rounded.Wifi,
                snapshot = state.wifiDirectMetrics
            )
        }

        // Prediction vs Actual Outcome Summary
        item {
            VaaniCard {
                Text("Prediction vs Outcome Evaluation", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Logged Predictions: ${state.outcomeSummary.totalPredictionsLogged} • Evaluated vs Actual: ${state.outcomeSummary.evaluatedAgainstOutcomeCount}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Agreement Rate: ${
                        state.outcomeSummary.agreementRatePercent?.let {
                            String.format(Locale.US, "%.1f%%", it)
                        } ?: "Unavailable"
                    } • Delivery When Followed: ${
                        state.outcomeSummary.deliveredWhenFollowedRatePercent?.let {
                            String.format(Locale.US, "%.1f%%", it)
                        } ?: "Unavailable"
                    }",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (state.recoveryHistory.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Recovery Events",
                    subtitle = "${state.recoveryHistory.size} recorded timeout/failover actions"
                )
            }
            items(state.recoveryHistory.take(10), key = { "${it.messageId}_${it.timestampMs}" }) { rec ->
                RecoveryEventCard(rec)
            }
        }

        if (state.recentPredictions.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Saved Recommendation History",
                    subtitle = "${state.recentPredictions.size} saved records"
                )
            }
            items(state.recentPredictions.take(10), key = { it.id }) { item ->
                PredictionHistoryCard(item)
            }
        }
    }
}

@Composable
private fun ModelPredictionRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    result: ModelPredictionResult
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge)
                when (result) {
                    is ModelPredictionResult.Predicted -> {
                        val conf = result.confidencePercent?.let {
                            String.format(Locale.US, " • %.1f%%", it)
                        }.orEmpty()
                        Text(
                            text = "${result.predictedTransport.displayName}$conf (${
                                String.format(Locale.US, "%.2f ms", result.inferenceTimeMs)
                            })",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    is ModelPredictionResult.Unavailable -> {
                        Text(
                            text = "Unavailable (${result.reason})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransportMetricsCard(
    title: String,
    available: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    snapshot: LinkMetricsSnapshot
) {
    VaaniCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            StatusBadge(
                label = if (available) "Available" else "Unavailable",
                color = if (available) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Current Latency: ${snapshot.latencyMs?.let { "$it ms" } ?: "Unavailable"}",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "Current Throughput: ${
                snapshot.throughputKbps?.let { String.format(Locale.US, "%.2f kbps", it) } ?: "Unavailable"
            }",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "Connection Time: ${snapshot.connectionTimeMs?.let { "$it ms" } ?: "Unavailable"}",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "Discovery Time: ${snapshot.discoveryTimeMs?.let { "$it ms" } ?: "Unavailable"}",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "Signal (RSSI): ${snapshot.signalStrengthDbm?.let { "$it dBm" } ?: "Unavailable"}",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun RecoveryEventCard(record: RecoveryRecord) {
    VaaniCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${record.originalTransport.displayName} → ${record.recoveredTransport?.displayName ?: "Failed"}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            StatusBadge(
                label = if (record.recovered) "Recovered" else "Unrecovered",
                color = if (record.recovered) StatusSuccess else StatusError
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = record.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PredictionHistoryCard(item: MLPredictionEntity) {
    val badgeColor = when (item.predictionMatchedActual) {
        true -> StatusSuccess
        false -> StatusError
        null -> StatusWarning
    }
    val badgeLabel = when (item.predictionMatchedActual) {
        true -> "Matched Actual"
        false -> "Overridden"
        null -> if (item.isFallback) "Fallback" else "Logged"
    }
    VaaniCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${item.predictedTransport} (${item.messageSizeBytes} B)",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            StatusBadge(label = badgeLabel, color = badgeColor)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Model: ${item.selectedModel} • Actual: ${item.actualTransport ?: "Not transmitted"}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
