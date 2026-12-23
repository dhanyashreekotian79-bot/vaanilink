package com.vaanilink.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaanilink.ai.domain.model.TransportConnectionState
import com.vaanilink.ai.domain.model.TransportType
import com.vaanilink.ai.ui.components.SectionHeader
import com.vaanilink.ai.ui.components.StatusBadge
import com.vaanilink.ai.ui.components.VaaniCard
import com.vaanilink.ai.ui.components.statusColorFor
import com.vaanilink.ai.ui.navigation.Screen
import com.vaanilink.ai.ui.theme.NavyDeep
import com.vaanilink.ai.ui.theme.RoyalBlue
import com.vaanilink.ai.ui.theme.StatusError
import com.vaanilink.ai.ui.theme.VioletAccent
import com.vaanilink.ai.ui.viewmodel.DashboardViewModel

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigate: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    title = "VaaniLink AI",
                    subtitle = "Adaptive P2P Communication Hub",
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { viewModel.refresh() }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh transport status"
                    )
                }
            }
        }

        // Prominent Emergency SOS Quick Action
        item {
            Button(
                onClick = { onNavigate(Screen.EmergencySos.route) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = StatusError,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = "EMERGENCY SOS (OFFLINE RESCUE)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Current Connection Hero Card
        item {
            val activePeer = when (state.activeTransport) {
                TransportType.BLUETOOTH_CLASSIC -> state.bluetooth.connectedDeviceName
                TransportType.WIFI_DIRECT -> state.wifiDirect.connectedDeviceName
                TransportType.NONE -> null
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(NavyDeep, RoyalBlue, VioletAccent)
                        )
                    )
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "CURRENT CONNECTION",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                    Text(
                        text = activePeer ?: "No Active Peer Connected",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = state.activeTransport.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                        Text(
                            text = "${state.nearbyDeviceCount} nearby devices",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.88f)
                        )
                    }
                }
            }
        }

        // Transport Status Pair
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TransportMiniCard(
                    title = "Bluetooth Classic",
                    icon = Icons.Rounded.Bluetooth,
                    connectionState = state.bluetooth.connectionState,
                    detail = state.bluetooth.hardwareAvailability.label,
                    modifier = Modifier.weight(1f)
                )
                TransportMiniCard(
                    title = "Wi-Fi Direct",
                    icon = Icons.Rounded.Wifi,
                    connectionState = state.wifiDirect.connectionState,
                    detail = state.wifiDirect.hardwareAvailability.label,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Nearby Devices & ML Engine Status
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VaaniCard(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Devices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Nearby Devices",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = state.nearbyDeviceCount.toString(),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "BT: ${state.bluetooth.discoveredDevices.size} • Wi-Fi: ${state.wifiDirect.discoveredDevices.size}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                VaaniCard(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = "ML Status",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = state.mlEngineState.statusLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = state.mlEngineState.predictedTransport?.displayName ?: "No active prediction",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Quick Navigation
        item {
            SectionHeader(
                title = "Quick Navigation",
                subtitle = "Access discovery, messaging, link telemetry, and experiments"
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickNavTile(
                        title = "Device Discovery",
                        subtitle = "Scan Bluetooth & Wi-Fi peers",
                        icon = Icons.Rounded.Radar,
                        onClick = { onNavigate(Screen.Discovery.route) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickNavTile(
                        title = "Messaging",
                        subtitle = "P2P text & delivery ACKs",
                        icon = Icons.Rounded.ChatBubbleOutline,
                        onClick = { onNavigate(Screen.Messaging.route) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickNavTile(
                        title = "Adaptive Link",
                        subtitle = "Link metrics & ML recommendation",
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = { onNavigate(Screen.AdaptiveLink.route) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickNavTile(
                        title = "Network Monitor",
                        subtitle = "Latency, throughput & RSSI",
                        icon = Icons.Rounded.Speed,
                        onClick = { onNavigate(Screen.NetworkMonitoring.route) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickNavTile(
                        title = "ML Analytics",
                        subtitle = "Decision Tree vs Random Forest",
                        icon = Icons.Rounded.Insights,
                        onClick = { onNavigate(Screen.MlAnalytics.route) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickNavTile(
                        title = "Experiment Mode",
                        subtitle = "Configure & export trials",
                        icon = Icons.Rounded.Science,
                        onClick = { onNavigate(Screen.ExperimentMode.route) },
                        modifier = Modifier.weight(1f)
                    )
                }
                QuickNavTile(
                    title = "Emergency SOS",
                    subtitle = "One-tap P0 rescue alert & offline GPS",
                    icon = Icons.Rounded.Warning,
                    onClick = { onNavigate(Screen.EmergencySos.route) },
                    modifier = Modifier.fillMaxWidth()
                )
                QuickNavTile(
                    title = "Settings & Permissions",
                    subtitle = "Light/Dark theme, runtime permissions & build info",
                    icon = Icons.Rounded.Settings,
                    onClick = { onNavigate(Screen.Settings.route) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun TransportMiniCard(
    title: String,
    icon: ImageVector,
    connectionState: TransportConnectionState,
    detail: String,
    modifier: Modifier = Modifier
) {
    VaaniCard(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            StatusBadge(
                label = connectionState.label,
                color = statusColorFor(connectionState)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun QuickNavTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    VaaniCard(
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(10.dp)
                    .size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
