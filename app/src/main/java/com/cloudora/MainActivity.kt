package com.cloudora

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.cloudora.core.navigation.Screen
import com.cloudora.core.theme.BrandBlue
import com.cloudora.core.theme.CloudoraTheme
import com.cloudora.feature.accounts.AccountsScreen
import com.cloudora.feature.accounts.AccountsViewModel
import com.cloudora.feature.backup.BackupScreen
import com.cloudora.feature.backup.BackupViewModel
import com.cloudora.feature.cleanup.CleanupViewModel
import com.cloudora.feature.cleanup.FreeUpStorageScreen
import com.cloudora.feature.dashboard.DashboardScreen
import com.cloudora.feature.dashboard.DashboardViewModel
import com.cloudora.feature.gallery.GalleryScreen
import com.cloudora.feature.gallery.GalleryViewModel
import com.cloudora.feature.settings.SettingsScreen
import com.cloudora.feature.settings.SettingsViewModel

class MainActivity : ComponentActivity() {

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // Permissions handled
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkAndRequestPermissions()

        val appContainer = (application as CloudoraApp).container

        setContent {
            CloudoraTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    CloudoraMainNavigation(appContainer = appContainer)
                }
            }
        }
    }

    private fun checkAndRequestPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_IMAGES)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }

        if (permissionsToRequest.isNotEmpty()) {
            requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
        }
    }
}

@Composable
fun CloudoraMainNavigation(appContainer: com.cloudora.core.di.AppContainer) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    // ViewModels
    val dashboardViewModel: DashboardViewModel = viewModel(
        factory = DashboardViewModel.Factory(appContainer)
    )
    val galleryViewModel: GalleryViewModel = viewModel(
        factory = GalleryViewModel.Factory(appContainer)
    )
    val backupViewModel: BackupViewModel = viewModel(
        factory = BackupViewModel.Factory(appContainer)
    )
    val accountsViewModel: AccountsViewModel = viewModel(
        factory = AccountsViewModel.Factory(appContainer)
    )
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.Factory(appContainer)
    )

    val dashboardState by dashboardViewModel.uiState.collectAsState()
    val backupState by backupViewModel.uiState.collectAsState()

    val showBottomBar = currentRoute in Screen.bottomNavItems.map { it.route }

    Scaffold(
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    Screen.bottomNavItems.forEach { screen ->
                        val isSelected = currentRoute == screen.route
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = {
                                if (currentRoute != screen.route) {
                                    navController.navigate(screen.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (screen == Screen.Backup && backupState.activeUploads.isNotEmpty()) {
                                            Badge { Text("${backupState.activeUploads.size}") }
                                        } else if (screen == Screen.Home && dashboardState.cleanupEligibility.eligibleFilesCount > 0) {
                                            Badge { Text("Clean") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = (if (isSelected) screen.selectedIcon else screen.unselectedIcon)
                                            ?: screen.selectedIcon!!,
                                        contentDescription = screen.title
                                    )
                                }
                            },
                            label = {
                                Text(
                                    text = screen.title,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = BrandBlue,
                                selectedTextColor = BrandBlue,
                                indicatorColor = BrandBlue.copy(alpha = 0.15f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Home.route) {
                DashboardScreen(
                    viewModel = dashboardViewModel,
                    onNavigateToFreeUp = {
                        navController.navigate(Screen.FreeUpStorage.route)
                    },
                    onNavigateToAccounts = {
                        navController.navigate(Screen.Accounts.route)
                    },
                    onNavigateToBackup = {
                        navController.navigate(Screen.Backup.route)
                    },
                    onMediaClick = {
                        navController.navigate(Screen.Gallery.route)
                    }
                )
            }

            composable(Screen.Gallery.route) {
                GalleryScreen(
                    viewModel = galleryViewModel
                )
            }

            composable(Screen.Backup.route) {
                BackupScreen(
                    viewModel = backupViewModel
                )
            }

            composable(Screen.Accounts.route) {
                AccountsScreen(
                    viewModel = accountsViewModel
                )
            }

            composable(Screen.Settings.route) {
                SettingsScreen(
                    viewModel = settingsViewModel
                )
            }

            composable(Screen.FreeUpStorage.route) {
                val cleanupViewModel: CleanupViewModel = viewModel(
                    factory = CleanupViewModel.Factory(
                        container = appContainer,
                        context = appContainer.context
                    )
                )
                FreeUpStorageScreen(
                    viewModel = cleanupViewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }
        }
    }
}

