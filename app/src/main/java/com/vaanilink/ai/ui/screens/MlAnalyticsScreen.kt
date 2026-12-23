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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Forest
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaanilink.ai.analytics.AnalyticsDateRange
import com.vaanilink.ai.analytics.AnalyticsModelFilter
import com.vaanilink.ai.analytics.StrategyCommunicationMetrics
import com.vaanilink.ai.domain.model.MlModelEvaluation
import com.vaanilink.ai.domain.model.TransportType
import com.vaanilink.ai.ui.components.ChartBarEntry
import com.vaanilink.ai.ui.components.ConfusionMatrixHeatmap
import com.vaanilink.ai.ui.components.ExperimentHistoryTrendChart
import com.vaanilink.ai.ui.components.HorizontalComparisonBarChart
import com.vaanilink.ai.ui.components.LinkDistributionChart
import com.vaanilink.ai.ui.components.ModelPerformanceComparisonChart
import com.vaanilink.ai.ui.components.SectionHeader
import com.vaanilink.ai.ui.components.StatusBadge
import com.vaanilink.ai.ui.components.UnavailableStateBanner
import com.vaanilink.ai.ui.components.VaaniCard
import com.vaanilink.ai.ui.theme.NavyPrimary
import com.vaanilink.ai.ui.theme.RoyalBlue
import com.vaanilink.ai.ui.theme.RoyalBlueSoft
import com.vaanilink.ai.ui.theme.StatusSuccess
import com.vaanilink.ai.ui.theme.StatusWarning
import com.vaanilink.ai.ui.theme.VioletAccent
import com.vaanilink.ai.ui.viewmodel.MlAnalyticsViewModel
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MlAnalyticsScreen(
    viewModel: MlAnalyticsViewModel
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dashboard = state.dashboard
    val dtEval = dashboard.modelEvaluations.firstOrNull {
        it.modelName.contains("Decision Tree", ignoreCase = true)
    }
    val rfEval = dashboard.modelEvaluations.firstOrNull {
        it.modelName.contains("Random Forest", ignoreCase = true)
    }
    val strategyColors = listOf(RoyalBlue, VioletAccent, RoyalBlueSoft, NavyPrimary, StatusSuccess)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = "ML & Network Analytics",
                subtitle = "Research evaluation across communication strategies & ML classifiers"
            )
        }

        // Interactive Filters Card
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
                            imageVector = Icons.Rounded.FilterList,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Filters", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedButton(onClick = { viewModel.clearFilters() }) {
                        Text("Reset")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                Text("Date", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AnalyticsDateRange.entries.forEach { range ->
                        FilterChip(
                            selected = state.filter.dateRange == range,
                            onClick = { viewModel.setDateRange(range) },
                            label = { Text(range.label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("Transport", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = state.filter.transport == null,
                        onClick = { viewModel.setTransport(null) },
                        label = { Text("All Transports") }
                    )
                    FilterChip(
                        selected = state.filter.transport == TransportType.BLUETOOTH_CLASSIC,
                        onClick = { viewModel.setTransport(TransportType.BLUETOOTH_CLASSIC) },
                        label = { Text("Bluetooth") }
                    )
                    FilterChip(
                        selected = state.filter.transport == TransportType.WIFI_DIRECT,
                        onClick = { viewModel.setTransport(TransportType.WIFI_DIRECT) },
                        label = { Text("Wi-Fi Direct") }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("Model / Strategy", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AnalyticsModelFilter.entries.forEach { mf ->
                        FilterChip(
                            selected = state.filter.modelFilter == mf,
                            onClick = { viewModel.setModelFilter(mf) },
                            label = { Text(mf.label) }
                        )
                    }
                }

                if (dashboard.filterOptionsMessageSizes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Message Size", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = state.filter.messageSizeBytes == null,
                            onClick = { viewModel.setMessageSize(null) },
                            label = { Text("All Sizes") }
                        )
                        dashboard.filterOptionsMessageSizes.forEach { bytes ->
                            FilterChip(
                                selected = state.filter.messageSizeBytes == bytes,
                                onClick = { viewModel.setMessageSize(bytes) },
                                label = { Text("$bytes B") }
                            )
                        }
                    }
                }

                if (dashboard.filterOptionsExperiments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Experiment ID", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = state.filter.experimentId == null,
                            onClick = { viewModel.setExperimentId(null) },
                            label = { Text("All Experiments") }
                        )
                        dashboard.filterOptionsExperiments.take(8).forEach { expId ->
                            FilterChip(
                                selected = state.filter.experimentId == expId,
                                onClick = { viewModel.setExperimentId(expId) },
                                label = { Text(expId) }
                            )
                        }
                    }
                }

                if (dashboard.filterOptionsDevices.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Device", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = state.filter.deviceAddress == null,
                            onClick = { viewModel.setDeviceAddress(null) },
                            label = { Text("All Devices") }
                        )
                        dashboard.filterOptionsDevices.take(6).forEach { dev ->
                            FilterChip(
                                selected = state.filter.deviceAddress == dev.address,
                                onClick = { viewModel.setDeviceAddress(dev.address) },
                                label = { Text(dev.name) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Filtered Scope: ${dashboard.totalFilteredTrials} experiment trials • " +
                        "${dashboard.totalFilteredTransmissions} transmissions • " +
                        "${dashboard.totalFilteredPredictions} predictions",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // SECTION 1: COMMUNICATION PERFORMANCE METRICS
        item {
            SectionHeader(
                title = "Communication Performance Metrics",
                subtitle = "Fixed Bluetooth, Fixed Wi-Fi Direct, Rule-Based, Decision Tree & Random Forest"
            )
        }

        // Strategy Summary Metrics Cards
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                dashboard.strategyMetrics.forEach { metric ->
                    StrategyMetricsCard(metric)
                }
            }
        }

        // Chart 1: Communication Delivery Success Comparison
        item {
            VaaniCard {
                Text("1. Delivery Success Rate Comparison", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalComparisonBarChart(
                    entries = dashboard.strategyMetrics.mapIndexed { idx, s ->
                        ChartBarEntry(
                            label = "${s.strategyName} (${s.sampleCount})",
                            value = s.deliverySuccessRatePercent,
                            formattedValue = s.deliverySuccessRatePercent?.let {
                                String.format(Locale.US, "%.1f%%", it)
                            } ?: "Unavailable",
                            color = strategyColors[idx % strategyColors.size]
                        )
                    },
                    fixedMaxValue = 100.0,
                    emptyMessage = "No persisted delivery trials or transmissions available for comparison."
                )
            }
        }

        // Chart 2: Average Latency Comparison
        item {
            VaaniCard {
                Text("2. Average ACK Latency Comparison", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalComparisonBarChart(
                    entries = dashboard.strategyMetrics.mapIndexed { idx, s ->
                        ChartBarEntry(
                            label = s.strategyName,
                            value = s.avgLatencyMs,
                            formattedValue = s.avgLatencyMs?.let {
                                String.format(Locale.US, "%.1f ms", it)
                            } ?: "Unavailable",
                            color = strategyColors[idx % strategyColors.size]
                        )
                    },
                    emptyMessage = "No ACK latency measurements recorded yet."
                )
            }
        }

        // Chart 3: Throughput Comparison
        item {
            VaaniCard {
                Text("3. Average Throughput Comparison", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalComparisonBarChart(
                    entries = dashboard.strategyMetrics.mapIndexed { idx, s ->
                        ChartBarEntry(
                            label = s.strategyName,
                            value = s.avgThroughputKbps,
                            formattedValue = s.avgThroughputKbps?.let {
                                String.format(Locale.US, "%.1f kbps", it)
                            } ?: "Unavailable",
                            color = strategyColors[idx % strategyColors.size]
                        )
                    },
                    emptyMessage = "No throughput measurements recorded yet."
                )
            }
        }

        // Chart 5: Link Selection Distribution
        item {
            VaaniCard {
                Text("5. Link Selection Distribution", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                LinkDistributionChart(dashboard.linkSelectionDistribution)
            }
        }

        // Chart 6: Experiment History
        item {
            VaaniCard {
                Text("6. Experiment History", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                ExperimentHistoryTrendChart(dashboard.experimentHistoryPoints)
            }
        }

        // SECTION 2: ML CLASSIFICATION METRICS
        item {
            SectionHeader(
                title = "ML Classification Metrics",
                subtitle = "Decision Tree and Random Forest classifier evaluation"
            )
        }

        if (dashboard.modelEvaluations.isEmpty()) {
            item {
                UnavailableStateBanner(
                    title = "ML Classification Metrics Pending Trained Models",
                    description = "Decision Tree and Random Forest Accuracy, Precision, Recall, Macro-F1, and Confusion Matrices will populate automatically once models trained on real two-device experiment data are added.",
                    icon = Icons.Rounded.Insights
                )
            }
        }

        item {
            ModelSummaryCard(
                title = "Decision Tree Classifier",
                icon = Icons.Rounded.AccountTree,
                evaluation = dtEval
            )
        }

        item {
            ModelSummaryCard(
                title = "Random Forest Classifier",
                icon = Icons.Rounded.Forest,
                evaluation = rfEval
            )
        }

        // Chart 4: Model Performance Comparison
        item {
            VaaniCard {
                Text("4. Model Performance Comparison", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                ModelPerformanceComparisonChart(
                    decisionTree = dtEval,
                    randomForest = rfEval
                )
            }
        }

        // Chart 7: Confusion Matrices
        item {
            VaaniCard {
                Text("7. Confusion Matrices", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                ConfusionMatrixHeatmap(
                    title = "Decision Tree Confusion Matrix",
                    matrix = dtEval?.confusionMatrix,
                    classLabels = dtEval?.classLabels ?: listOf("BLUETOOTH_CLASSIC", "WIFI_DIRECT")
                )
                Spacer(modifier = Modifier.height(14.dp))
                ConfusionMatrixHeatmap(
                    title = "Random Forest Confusion Matrix",
                    matrix = rfEval?.confusionMatrix,
                    classLabels = rfEval?.classLabels ?: listOf("BLUETOOTH_CLASSIC", "WIFI_DIRECT")
                )
            }
        }
    }
}

@Composable
private fun StrategyMetricsCard(metric: StrategyCommunicationMetrics) {
    VaaniCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(metric.strategyName, style = MaterialTheme.typography.titleMedium)
            StatusBadge(
                label = if (metric.sampleCount > 0) "${metric.sampleCount} samples" else "No Data",
                color = if (metric.sampleCount > 0) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Delivery Success: ${
                metric.deliverySuccessRatePercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "Unavailable"
            } • Recovery Rate: ${
                metric.recoverySuccessRatePercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "Unavailable"
            }",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "Avg Latency: ${
                metric.avgLatencyMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "Unavailable"
            } • Avg Throughput: ${
                metric.avgThroughputKbps?.let { String.format(Locale.US, "%.1f kbps", it) } ?: "Unavailable"
            }",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "Connection Setup Time: ${
                metric.avgConnectionTimeMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "Unavailable"
            }",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ModelSummaryCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    evaluation: MlModelEvaluation?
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
                label = if (evaluation != null) "Evaluated" else "Pending",
                color = if (evaluation != null) StatusSuccess else StatusWarning
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Accuracy: ${
                    evaluation?.accuracy?.let { String.format(Locale.US, "%.1f%%", it * 100f) } ?: "Unavailable"
                }",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Precision / Recall / Macro-F1: ${
                    if (evaluation?.precision != null && evaluation.recall != null && evaluation.f1Score != null) {
                        String.format(
                            Locale.US,
                            "%.2f / %.2f / %.2f",
                            evaluation.precision,
                            evaluation.recall,
                            evaluation.f1Score
                        )
                    } else {
                        "Unavailable"
                    }
                }",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Avg On-Device Inference Time: ${
                    evaluation?.avgInferenceMs?.let { String.format(Locale.US, "%.2f ms", it) } ?: "Unavailable"
                }",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
