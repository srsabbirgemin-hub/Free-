package com.example.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.AdminGateScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.NetworkScreen
import com.example.ui.screens.SecurityScreen
import com.example.ui.screens.VideosScreen
import kotlinx.serialization.Serializable

@Serializable data object DashboardRoute
@Serializable data object VideosRoute
@Serializable data object NetworkRoute
@Serializable data object SecurityRoute

private data class NavDestinationItem<T : Any>(
  val route: T,
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamBoxApp(viewModel: MainViewModel) {
  val context = LocalContext.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  if (!uiState.security.isAdminConfigured || !uiState.auth.isUnlocked) {
    AdminGateScreen(
      isSetupMode = !uiState.security.isAdminConfigured,
      defaultUsername = uiState.security.adminUsername,
      errorMessage = uiState.auth.authError,
      onSubmit = { user, pass ->
        if (!uiState.security.isAdminConfigured) {
          viewModel.setupAdmin(user, pass)
        } else {
          viewModel.unlockAdmin(user, pass)
        }
      },
    )
    return
  }

  val navController = rememberNavController()
  val navBackStackEntry by navController.currentBackStackEntryAsState()
  val currentDestination = navBackStackEntry?.destination
  var showUploadDialog by remember { mutableStateOf(false) }

  val destinations =
    listOf(
      NavDestinationItem(
        route = DashboardRoute,
        label = "Dashboard",
        selectedIcon = Icons.Filled.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_dashboard",
      ),
      NavDestinationItem(
        route = VideosRoute,
        label = "Videos",
        selectedIcon = Icons.Filled.VideoLibrary,
        unselectedIcon = Icons.Outlined.VideoLibrary,
        testTag = "nav_videos",
      ),
      NavDestinationItem(
        route = NetworkRoute,
        label = "Network",
        selectedIcon = Icons.Filled.QrCode2,
        unselectedIcon = Icons.Outlined.QrCode2,
        testTag = "nav_network",
      ),
      NavDestinationItem(
        route = SecurityRoute,
        label = "Security",
        selectedIcon = Icons.Filled.Security,
        unselectedIcon = Icons.Outlined.Security,
        testTag = "nav_security",
      ),
    )

  fun navigateTo(route: Any) {
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
      restoreState = true
    }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useRail = maxWidth >= 600.dp

    Scaffold(
      contentWindowInsets = WindowInsets.safeDrawing,
      topBar = {
        CenterAlignedTopAppBar(
          title = { Text(text = "StreamBox Studio", style = MaterialTheme.typography.titleLarge) },
          colors =
            TopAppBarDefaults.centerAlignedTopAppBarColors(
              containerColor = MaterialTheme.colorScheme.background
            ),
        )
      },
      floatingActionButton = {
        val onVideosOrDash =
          currentDestination?.hasRoute<VideosRoute>() == true ||
            currentDestination?.hasRoute<DashboardRoute>() == true
        if (onVideosOrDash) {
          FloatingActionButton(
            onClick = {
              navigateTo(VideosRoute)
              showUploadDialog = true
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.testTag("fab_upload_video"),
          ) {
            Icon(Icons.Filled.Add, contentDescription = "Upload Video")
          }
        }
      },
      bottomBar = {
        if (!useRail) {
          NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            destinations.forEach { item ->
              val selected = currentDestination?.hasRoute(item.route::class) == true
              NavigationBarItem(
                selected = selected,
                onClick = { navigateTo(item.route) },
                icon = {
                  Icon(
                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                    contentDescription = item.label,
                  )
                },
                label = { Text(item.label) },
                modifier = Modifier.testTag(item.testTag),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (useRail) {
          NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
            destinations.forEach { item ->
              val selected = currentDestination?.hasRoute(item.route::class) == true
              NavigationRailItem(
                selected = selected,
                onClick = { navigateTo(item.route) },
                icon = {
                  Icon(
                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                    contentDescription = item.label,
                  )
                },
                label = { Text(item.label) },
                modifier = Modifier.testTag(item.testTag),
              )
            }
          }
        }

        NavHost(
          navController = navController,
          startDestination = DashboardRoute,
          modifier = Modifier.weight(1f),
        ) {
          composable<DashboardRoute> {
            DashboardScreen(
              uiState = uiState,
              onSelectMode = viewModel::selectNetworkMode,
              onStartNetwork = viewModel::startNetwork,
              onStopNetwork = viewModel::stopNetwork,
              onToggleClientBlock = viewModel::toggleClientBlock,
              onToggleRequestResolved = viewModel::toggleGuestRequestResolved,
              onDeleteRequest = viewModel::deleteGuestRequest,
              onSaveCustomHostName = viewModel::setCustomHostName,
              onSaveHotspotSsid = viewModel::setHotspotSsid,
              onOpenQrTab = { navigateTo(NetworkRoute) },
              onOpenVideosTab = { navigateTo(VideosRoute) },
            )
          }
          composable<VideosRoute> {
            VideosScreen(
              uiState = uiState,
              getThumbnailFile = viewModel::getThumbnailFile,
              getVideoFile = viewModel::getVideoFile,
              getSharedFile = viewModel::getSharedFile,
              showUploadDialog = showUploadDialog,
              onDismissUploadDialog = { showUploadDialog = false },
              onOpenUploadDialog = { showUploadDialog = true },
              onSearchChange = viewModel::setSearchQuery,
              onCategorySelect = viewModel::selectCategory,
              onUploadVideo = viewModel::uploadVideo,
              onUploadMultiple = viewModel::uploadMultipleVideos,
              onUploadFromUrl = viewModel::uploadVideoFromUrl,
              onUploadSharedFile = viewModel::uploadSharedFile,
              onClearUploadStatus = viewModel::clearUploadStatus,
              onEditVideo = viewModel::updateVideo,
              onDeleteVideo = viewModel::deleteVideo,
              onDeleteSharedFile = viewModel::deleteSharedFile,
              onConnectSafFolder = { uri -> viewModel.connectSafSyncFolder(context, uri) },
              onTryConnectDirectPath = viewModel::tryConnectDirectPath,
              onSyncFolderNow = viewModel::syncFolderNow,
              onToggleAutoSyncFolder = viewModel::setAutoSyncFolder,
              onClearSyncFolder = viewModel::clearSyncFolder,
            )
          }
          composable<NetworkRoute> {
            NetworkScreen(
              uiState = uiState,
              onSaveCustomHostName = viewModel::setCustomHostName,
              onSaveHotspotSsid = viewModel::setHotspotSsid,
            )
          }
          composable<SecurityRoute> {
            SecurityScreen(
              uiState = uiState,
              onLockAdmin = viewModel::lockAdmin,
              onChangePassword = viewModel::changeAdminPassword,
              onToggleWebAdmin = viewModel::setWebAdminEnabled,
              onToggleGuestDownload = viewModel::setAllowGuestDownload,
              onConfigureGuestPin = viewModel::configureGuestPin,
              onDisableGuestPin = viewModel::disableGuestPin,
              onRevokeSessions = viewModel::revokeAllWebSessions,
              onSetMaxUploadMb = viewModel::setMaxUploadSizeMb,
            )
          }
        }
      }
    }
  }
}
