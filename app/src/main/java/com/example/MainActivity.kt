package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.AdShieldViewModel
import com.example.ui.screens.ActivityLogScreen
import com.example.ui.screens.AppsExclusionScreen
import com.example.ui.screens.BlocklistsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AdShieldTheme
import com.example.vpn.VpnConnectionState

private object AdShieldRoutes {
    const val HOME = "home"
    const val ACTIVITY = "activity"
    const val APPS = "apps"
    const val RULES = "rules"
    const val SETTINGS = "settings"
}

private data class NavDestinationItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: AdShieldViewModel = viewModel()
            val preferences by viewModel.userPreferences.collectAsStateWithLifecycle()

            AdShieldTheme(themeMode = preferences.themeMode) {
                AdShieldAppRoot(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdShieldAppRoot(viewModel: AdShieldViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val homeStats by viewModel.homeStatsState.collectAsStateWithLifecycle()
    val activityState by viewModel.activityUiState.collectAsStateWithLifecycle()
    val appsState by viewModel.appsUiState.collectAsStateWithLifecycle()
    val blocklistsState by viewModel.blocklistsUiState.collectAsStateWithLifecycle()
    val preferences by viewModel.userPreferences.collectAsStateWithLifecycle()
    val batteryExempted by viewModel.batteryExempted.collectAsStateWithLifecycle()
    val diagnosticsResult by viewModel.diagnosticsResult.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpnProtection()
        } else {
            viewModel.onVpnPermissionDenied()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Proceed with VPN consent/start regardless of notification grant so DNS filtering still works
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpnProtection()
        }
    }

    val requestStartOrStopVpn: () -> Unit = {
        when (homeStats.vpnStatus.connectionState) {
            VpnConnectionState.CONNECTED, VpnConnectionState.CONNECTING -> {
                viewModel.stopVpnProtection()
            }
            VpnConnectionState.DISCONNECTED -> {
                val needsNotificationPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED

                if (needsNotificationPerm) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    val prepareIntent = VpnService.prepare(context)
                    if (prepareIntent != null) {
                        vpnPermissionLauncher.launch(prepareIntent)
                    } else {
                        viewModel.startVpnProtection()
                    }
                }
            }
        }
    }

    val navItems = remember {
        listOf(
            NavDestinationItem(
                route = AdShieldRoutes.HOME,
                labelRes = R.string.nav_home,
                selectedIcon = Icons.Filled.Shield,
                unselectedIcon = Icons.Outlined.Shield,
                testTag = "nav_home"
            ),
            NavDestinationItem(
                route = AdShieldRoutes.ACTIVITY,
                labelRes = R.string.nav_activity,
                selectedIcon = Icons.AutoMirrored.Filled.ListAlt,
                unselectedIcon = Icons.AutoMirrored.Outlined.ListAlt,
                testTag = "nav_activity"
            ),
            NavDestinationItem(
                route = AdShieldRoutes.APPS,
                labelRes = R.string.nav_apps,
                selectedIcon = Icons.Filled.Apps,
                unselectedIcon = Icons.Outlined.Apps,
                testTag = "nav_apps"
            ),
            NavDestinationItem(
                route = AdShieldRoutes.RULES,
                labelRes = R.string.nav_rules,
                selectedIcon = Icons.Filled.Rule,
                unselectedIcon = Icons.Outlined.Rule,
                testTag = "nav_rules"
            ),
            NavDestinationItem(
                route = AdShieldRoutes.SETTINGS,
                labelRes = R.string.nav_settings,
                selectedIcon = Icons.Filled.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                testTag = "nav_settings"
            )
        )
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AdShieldRoutes.HOME

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = AdShieldRoutes.HOME
                    ) {
                        composable(AdShieldRoutes.HOME) {
                            HomeScreen(
                                stats = homeStats,
                                onToggleVpn = requestStartOrStopVpn,
                                onNavigateToActivity = { navigateToTab(AdShieldRoutes.ACTIVITY) },
                                onNavigateToRules = { navigateToTab(AdShieldRoutes.RULES) }
                            )
                        }
                        composable(AdShieldRoutes.ACTIVITY) {
                            ActivityLogScreen(
                                uiState = activityState,
                                onFilterChange = viewModel::setActivityFilter,
                                onSearchChange = viewModel::setActivitySearch,
                                onWhitelistDomain = viewModel::whitelistDomainFromLog,
                                onBlockDomain = viewModel::blockDomainFromLog,
                                onClearLogs = viewModel::clearLogs
                            )
                        }
                        composable(AdShieldRoutes.APPS) {
                            AppsExclusionScreen(
                                uiState = appsState,
                                onSearchChange = viewModel::setAppsSearch,
                                onToggleExclusion = viewModel::toggleAppExclusion
                            )
                        }
                        composable(AdShieldRoutes.RULES) {
                            BlocklistsScreen(
                                uiState = blocklistsState,
                                onToggleCategory = viewModel::toggleCategory,
                                onRefreshLists = viewModel::refreshBlocklists,
                                onAddCustomRule = viewModel::addCustomRule,
                                onRemoveCustomRule = viewModel::removeCustomRule
                            )
                        }
                        composable(AdShieldRoutes.SETTINGS) {
                            SettingsScreen(
                                preferences = preferences,
                                batteryExempted = batteryExempted,
                                diagnosticsResult = diagnosticsResult,
                                onSelectDnsServer = viewModel::setUpstreamDnsServer,
                                onAutoStartChange = viewModel::setAutoStartOnBoot,
                                onThemeModeChange = viewModel::setThemeMode,
                                onRefreshBatteryStatus = viewModel::refreshBatteryStatus,
                                onTestDomainLookup = viewModel::testDomainLookup
                            )
                        }
                    }
                }
            }
        }
    }
}
