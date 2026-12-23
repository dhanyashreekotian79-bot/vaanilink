package com.vaanilink.ai.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.ui.graphics.vector.ImageVector

sealed class Screen(
    val route: String,
    val title: String,
    val icon: ImageVector? = null
) {
    data object Splash : Screen("splash", "VaaniLink AI")
    data object Dashboard : Screen("dashboard", "Home", Icons.Rounded.Dashboard)
    data object Discovery : Screen("discovery", "Discovery", Icons.Rounded.Radar)
    data object Messaging : Screen("messaging", "Messages", Icons.Rounded.ChatBubbleOutline)
    data object AdaptiveLink : Screen("adaptive_link", "Adaptive Link", Icons.Rounded.AutoAwesome)
    data object NetworkMonitoring : Screen("network_monitoring", "Network Monitor", Icons.Rounded.Speed)
    data object MlAnalytics : Screen("ml_analytics", "ML Analytics", Icons.Rounded.Insights)
    data object ExperimentMode : Screen("experiment_mode", "Experiments", Icons.Rounded.Science)
    data object EmergencySos : Screen("emergency_sos", "Emergency SOS", Icons.Rounded.Warning)
    data object Settings : Screen("settings", "Settings", Icons.Rounded.Settings)

    companion object {
        // Compute dynamically (or lazy) so Screen.<clinit> never reads uninitialized subclass singletons.
        val primaryTabs: List<Screen>
            get() = listOf(Dashboard, Discovery, Messaging, AdaptiveLink, Settings)

        val allScreens: List<Screen>
            get() = listOf(
                Splash,
                Dashboard,
                Discovery,
                Messaging,
                AdaptiveLink,
                NetworkMonitoring,
                MlAnalytics,
                ExperimentMode,
                EmergencySos,
                Settings
            )
    }
}
