package com.vaanilink.ai.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vaanilink.ai.ui.screens.AdaptiveLinkScreen
import com.vaanilink.ai.ui.screens.DashboardScreen
import com.vaanilink.ai.ui.screens.DiscoveryScreen
import com.vaanilink.ai.ui.screens.EmergencySosScreen
import com.vaanilink.ai.ui.screens.ExperimentScreen
import com.vaanilink.ai.ui.screens.MessagingScreen
import com.vaanilink.ai.ui.screens.MlAnalyticsScreen
import com.vaanilink.ai.ui.screens.NetworkMonitoringScreen
import com.vaanilink.ai.ui.screens.SettingsScreen
import com.vaanilink.ai.ui.screens.SplashScreen
import com.vaanilink.ai.ui.viewmodel.AdaptiveLinkViewModel
import com.vaanilink.ai.ui.viewmodel.DashboardViewModel
import com.vaanilink.ai.ui.viewmodel.DiscoveryViewModel
import com.vaanilink.ai.ui.viewmodel.EmergencySosViewModel
import com.vaanilink.ai.ui.viewmodel.ExperimentViewModel
import com.vaanilink.ai.ui.viewmodel.MessagingViewModel
import com.vaanilink.ai.ui.viewmodel.MlAnalyticsViewModel
import com.vaanilink.ai.ui.viewmodel.NetworkMonitoringViewModel
import com.vaanilink.ai.ui.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaaniLinkNavHost(
    viewModelFactory: ViewModelProvider.Factory,
    onRequestPermissions: (List<String>) -> Unit,
    requiredPermissions: () -> List<String>
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Screen.Splash.route
    val showChrome = currentRoute != Screen.Splash.route
    val isPrimaryTab = Screen.primaryTabs.any { it.route == currentRoute }
    val currentScreen = Screen.allScreens.firstOrNull { it.route == currentRoute }

    Scaffold(
        topBar = {
            if (showChrome && !isPrimaryTab) {
                TopAppBar(
                    title = { Text(currentScreen?.title ?: "VaaniLink AI") },
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        },
        bottomBar = {
            if (showChrome) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Screen.primaryTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                tab.icon?.let { Icon(it, contentDescription = tab.title) }
                            },
                            label = {
                                Text(
                                    text = tab.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Splash.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Splash.route) {
                SplashScreen(
                    onFinished = {
                        navController.navigate(Screen.Dashboard.route) {
                            popUpTo(Screen.Splash.route) { inclusive = true }
                        }
                    }
                )
            }
            composable(Screen.Dashboard.route) {
                val vm: DashboardViewModel = viewModel(factory = viewModelFactory)
                DashboardScreen(
                    viewModel = vm,
                    onNavigate = { route ->
                        navController.navigate(route) {
                            launchSingleTop = true
                        }
                    }
                )
            }
            composable(Screen.Discovery.route) {
                val vm: DiscoveryViewModel = viewModel(factory = viewModelFactory)
                DiscoveryScreen(
                    viewModel = vm,
                    onRequestPermissions = { onRequestPermissions(requiredPermissions()) }
                )
            }
            composable(Screen.Messaging.route) {
                val vm: MessagingViewModel = viewModel(factory = viewModelFactory)
                MessagingScreen(
                    viewModel = vm,
                    onOpenDiscovery = {
                        navController.navigate(Screen.Discovery.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenSos = {
                        navController.navigate(Screen.EmergencySos.route) {
                            launchSingleTop = true
                        }
                    }
                )
            }
            composable(Screen.AdaptiveLink.route) {
                val vm: AdaptiveLinkViewModel = viewModel(factory = viewModelFactory)
                AdaptiveLinkScreen(viewModel = vm)
            }
            composable(Screen.NetworkMonitoring.route) {
                val vm: NetworkMonitoringViewModel = viewModel(factory = viewModelFactory)
                NetworkMonitoringScreen(viewModel = vm)
            }
            composable(Screen.MlAnalytics.route) {
                val vm: MlAnalyticsViewModel = viewModel(factory = viewModelFactory)
                MlAnalyticsScreen(viewModel = vm)
            }
            composable(Screen.ExperimentMode.route) {
                val vm: ExperimentViewModel = viewModel(factory = viewModelFactory)
                ExperimentScreen(viewModel = vm)
            }
            composable(Screen.EmergencySos.route) {
                val vm: EmergencySosViewModel = viewModel(factory = viewModelFactory)
                EmergencySosScreen(
                    viewModel = vm,
                    onRequestLocationPermission = onRequestPermissions
                )
            }
            composable(Screen.Settings.route) {
                val vm: SettingsViewModel = viewModel(factory = viewModelFactory)
                SettingsScreen(
                    viewModel = vm,
                    onRequestPermissions = onRequestPermissions
                )
            }
        }
    }
}
