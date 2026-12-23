package com.vaanilink.ai.ui.screens

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaanilink.ai.emergency.EmergencyAuditLog
import com.vaanilink.ai.emergency.EmergencyCategory
import com.vaanilink.ai.emergency.EmergencyIncident
import com.vaanilink.ai.ui.components.SectionHeader
import com.vaanilink.ai.ui.components.StatusBadge
import com.vaanilink.ai.ui.components.UnavailableStateBanner
import com.vaanilink.ai.ui.components.VaaniCard
import com.vaanilink.ai.ui.theme.StatusError
import com.vaanilink.ai.ui.theme.StatusSuccess
import com.vaanilink.ai.ui.theme.StatusWarning
import com.vaanilink.ai.ui.viewmodel.EmergencySosViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmergencySosScreen(
    viewModel: EmergencySosViewModel,
    onRequestLocationPermission: (List<String>) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val formatter = SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault())

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshLocationAndPermissions()
    }

    LaunchedEffect(Unit) {
        viewModel.refreshLocationAndPermissions()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshLocationAndPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = "Emergency SOS",
                subtitle = "Instant offline P0 rescue alert with GPS tracking & discovery"
            )
        }

        // Active SOS Status Card or Instant One-Tap Trigger Card
        state.activeIncident?.let { active ->
            item {
                VaaniCard(containerColor = StatusError.copy(alpha = 0.12f)) {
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
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = StatusError
                            )
                            Text(
                                text = "SOS ACTIVE • ${active.priority.code}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = StatusError
                            )
                        }
                        StatusBadge(label = active.stage.label, color = StatusError)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${active.category.label}: ${active.description}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Alert ID: ${active.messageId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Location: ${active.location.coordinatesDisplay()} (${active.location.accuracyDisplay()})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    active.location.manualLandmark?.let { landmark ->
                        Text(
                            text = "Landmark: $landmark",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { viewModel.cancelFalseSos() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cancel False SOS (Retains Audit Record)")
                    }
                }
            }
        }

        // SOS Trigger Configuration Card (zero typing required)
        item {
            VaaniCard {
                Text("Select Emergency Category", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EmergencyCategory.entries.forEach { category ->
                        FilterChip(
                            selected = state.selectedCategory == category,
                            onClick = { viewModel.selectCategory(category) },
                            label = { Text(category.label) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.customDescription,
                    onValueChange = { viewModel.updateDescription(it) },
                    label = { Text("Short Emergency Description (Optional)") },
                    placeholder = { Text(state.selectedCategory.defaultSosMessage) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { viewModel.triggerSos() },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StatusError,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.activeIncident == null) {
                            "TRIGGER SOS (PRIORITY P0)"
                        } else {
                            "SEND UPDATED SOS ALERT (P0)"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Offline GPS & Landmark Location Card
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
                            imageVector = if (state.location.hasCoordinates) {
                                Icons.Rounded.GpsFixed
                            } else {
                                Icons.Rounded.GpsOff
                            },
                            contentDescription = null,
                            tint = if (state.location.hasCoordinates) StatusSuccess else StatusWarning
                        )
                        Text("Offline GPS & Location", style = MaterialTheme.typography.titleMedium)
                    }
                    StatusBadge(
                        label = when {
                            state.isTrackingLocation -> "Live Tracking"
                            state.location.hasCoordinates ->
                                if (state.location.isLastKnownFallback) "Last Known" else "Fixed"
                            else -> "Unavailable"
                        },
                        color = if (state.location.hasCoordinates) StatusSuccess else StatusWarning
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Coordinates: ${state.location.coordinatesDisplay()}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Accuracy: ${state.location.accuracyDisplay()}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                state.location.capturedAtMs?.let { ts ->
                    Text(
                        text = "Captured: ${formatter.format(Date(ts))} (${state.location.providerName ?: "GPS"})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = state.location.statusNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = { viewModel.refreshLocationAndPermissions() }) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Refresh GPS")
                    }
                    if (!state.hasLocationPermission) {
                        Button(
                            onClick = {
                                onRequestLocationPermission(
                                    listOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        ) {
                            Text("Grant Location")
                        }
                    } else if (!state.isLocationServiceEnabled) {
                        Button(
                            onClick = {
                                settingsLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Enable GPS")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.manualLandmark,
                    onValueChange = { viewModel.updateManualLandmark(it) },
                    label = { Text("Manual Landmark / Location Fallback") },
                    placeholder = { Text("e.g., Near north river bridge, 500m past ranger post") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )
            }
        }

        // Emergency Incident & Audit History
        item {
            SectionHeader(
                title = "SOS & Audit History",
                subtitle = "${state.incidentHistory.size} incidents • ${state.auditLogs.size} audit events"
            )
        }

        if (state.incidentHistory.isEmpty() && state.auditLogs.isEmpty()) {
            item {
                UnavailableStateBanner(
                    title = "No SOS Incidents Recorded",
                    description = "Triggered SOS alerts, GPS updates, and false-SOS cancellation audit records will appear here.",
                    icon = Icons.Rounded.History
                )
            }
        } else {
            items(state.incidentHistory.take(10), key = { "inc_${it.messageId}" }) { incident ->
                IncidentHistoryCard(incident = incident, formatter = formatter)
            }
            items(state.auditLogs.take(10), key = { "aud_${it.id}_${it.timestampMs}" }) { log ->
                AuditEventCard(log = log, formatter = formatter)
            }
        }
    }
}

@Composable
private fun IncidentHistoryCard(
    incident: EmergencyIncident,
    formatter: SimpleDateFormat
) {
    val badgeColor = when {
        incident.isActive -> StatusError
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    VaaniCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${incident.priority.code} • ${incident.category.label}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            StatusBadge(label = incident.stage.label, color = badgeColor)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = incident.description, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = "${incident.location.coordinatesDisplay()} (${incident.location.accuracyDisplay()}) • ${
                formatter.format(Date(incident.createdAtMs))
            }",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AuditEventCard(
    log: EmergencyAuditLog,
    formatter: SimpleDateFormat
) {
    VaaniCard(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)) {
        Text(
            text = "${log.eventType} • ${formatter.format(Date(log.timestampMs))}",
            style = MaterialTheme.typography.labelLarge
        )
        Text(
            text = log.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
