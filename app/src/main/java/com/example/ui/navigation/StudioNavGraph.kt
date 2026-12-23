package com.example.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.SpatialAudio
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.telemetry.ApiUsageMonitor
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.PendingSharePayload
import com.example.domain.model.StudioSettings
import com.example.ui.audio.AudioHubScreen
import com.example.ui.audio.AudioStudioViewModel
import com.example.ui.hub.ModelDetailScreen
import com.example.ui.hub.ModelHubScreen
import com.example.ui.hub.ModelHubViewModel
import com.example.ui.i18n.AudioStudioStrings
import com.example.ui.i18n.LocalStudioStrings
import com.example.ui.i18n.PlaygroundStrings
import com.example.ui.playground.GeminiPlaygroundScreen
import com.example.ui.playground.GeminiPlaygroundViewModel
import com.example.ui.settings.StudioSettingsScreen
import com.example.data.backup.AppBackupManager
import com.example.data.preferences.StudioPreferencesStore
import com.example.data.profile.PersonalProfileRepository
import com.example.data.takeout.GoogleAccountsRepository
import com.example.data.takeout.ImportedHistoryRepository
import com.example.domain.model.AudioWorkspaceTab
import com.example.ui.phase4.AccountsAndTakeoutScreen
import com.example.ui.phase4.BackupRestoreScreen
import com.example.ui.phase4.PersonalProfileScreen
import com.google.firebase.auth.FirebaseUser

object StudioRoutes {
    const val ROUTE_MODEL_HUB = "model_hub"
    const val ROUTE_GEMINI_PLAYGROUND = "gemini_playground"
    const val ROUTE_AUDIO_STUDIO = "audio_studio"
    const val ROUTE_MODEL_DETAIL = "model_detail/{encodedModelId}"
    const val ROUTE_SETTINGS = "settings"
    const val ROUTE_PERSONAL_PROFILE = "personal_profile"
    const val ROUTE_BACKUP_RESTORE = "backup_restore"
    const val ROUTE_ACCOUNTS_TAKEOUT = "accounts_takeout"

    fun detailRoute(modelId: String): String =
        "model_detail/${Uri.encode(modelId)}"
}

@Composable
fun StudioNavGraph(
    currentUser: FirebaseUser,
    settings: StudioSettings,
    hubViewModel: ModelHubViewModel,
    playgroundViewModel: GeminiPlaygroundViewModel,
    audioStudioViewModel: AudioStudioViewModel,
    usageMonitor: ApiUsageMonitor,
    preferencesStore: StudioPreferencesStore,
    personalProfileRepository: PersonalProfileRepository,
    backupManager: AppBackupManager,
    accountsRepository: GoogleAccountsRepository,
    importedHistoryRepository: ImportedHistoryRepository,
    pendingShare: PendingSharePayload?,
    onConsumePendingShare: () -> Unit,
    onUpdateTheme: (AppThemeMode) -> Unit,
    onUpdateLanguage: (AppLanguage) -> Unit,
    onSaveRegistryUrl: (String) -> Unit,
    onSwitchGoogleAccount: () -> Unit,
    onSignOut: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val studioStrings = LocalStudioStrings.current
    val playgroundStrings = remember(studioStrings.isPersian) {
        PlaygroundStrings.forLanguage(studioStrings.isPersian)
    }
    val audioStrings = remember(studioStrings.isPersian) {
        AudioStudioStrings.forLanguage(studioStrings.isPersian)
    }

    val isTopLevel = currentRoute == StudioRoutes.ROUTE_MODEL_HUB ||
        currentRoute == StudioRoutes.ROUTE_GEMINI_PLAYGROUND ||
        currentRoute == StudioRoutes.ROUTE_AUDIO_STUDIO

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(pendingShare) {
        val share = pendingShare ?: return@LaunchedEffect
        playgroundViewModel.applyIncomingShare(share)
        onConsumePendingShare()
        navigateTopLevel(StudioRoutes.ROUTE_GEMINI_PLAYGROUND)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (isTopLevel && !useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        NavigationBarItem(
                            selected = currentRoute == StudioRoutes.ROUTE_MODEL_HUB,
                            onClick = { navigateTopLevel(StudioRoutes.ROUTE_MODEL_HUB) },
                            icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                            label = { Text(playgroundStrings.tabHub) },
                            modifier = Modifier.testTag("nav_tab_hub")
                        )
                        NavigationBarItem(
                            selected = currentRoute == StudioRoutes.ROUTE_GEMINI_PLAYGROUND,
                            onClick = { navigateTopLevel(StudioRoutes.ROUTE_GEMINI_PLAYGROUND) },
                            icon = { Icon(Icons.Rounded.Forum, contentDescription = null) },
                            label = { Text(playgroundStrings.tabPlayground) },
                            modifier = Modifier.testTag("nav_tab_playground")
                        )
                        NavigationBarItem(
                            selected = currentRoute == StudioRoutes.ROUTE_AUDIO_STUDIO,
                            onClick = { navigateTopLevel(StudioRoutes.ROUTE_AUDIO_STUDIO) },
                            icon = { Icon(Icons.Rounded.SpatialAudio, contentDescription = null) },
                            label = { Text(audioStrings.navTabAudioLive) },
                            modifier = Modifier.testTag("nav_tab_audio_studio")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isTopLevel && useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        NavigationRailItem(
                            selected = currentRoute == StudioRoutes.ROUTE_MODEL_HUB,
                            onClick = { navigateTopLevel(StudioRoutes.ROUTE_MODEL_HUB) },
                            icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                            label = { Text(playgroundStrings.tabHub) },
                            modifier = Modifier.testTag("nav_rail_hub")
                        )
                        NavigationRailItem(
                            selected = currentRoute == StudioRoutes.ROUTE_GEMINI_PLAYGROUND,
                            onClick = { navigateTopLevel(StudioRoutes.ROUTE_GEMINI_PLAYGROUND) },
                            icon = { Icon(Icons.Rounded.Forum, contentDescription = null) },
                            label = { Text(playgroundStrings.tabPlayground) },
                            modifier = Modifier.testTag("nav_rail_playground")
                        )
                        NavigationRailItem(
                            selected = currentRoute == StudioRoutes.ROUTE_AUDIO_STUDIO,
                            onClick = { navigateTopLevel(StudioRoutes.ROUTE_AUDIO_STUDIO) },
                            icon = { Icon(Icons.Rounded.SpatialAudio, contentDescription = null) },
                            label = { Text(audioStrings.navTabAudioLive) },
                            modifier = Modifier.testTag("nav_rail_audio_studio")
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = StudioRoutes.ROUTE_MODEL_HUB
                    ) {
                        composable(StudioRoutes.ROUTE_MODEL_HUB) {
                            ModelHubScreen(
                                viewModel = hubViewModel,
                                currentUser = currentUser,
                                onOpenModelDetail = { modelId ->
                                    navController.navigate(StudioRoutes.detailRoute(modelId)) {
                                        launchSingleTop = true
                                    }
                                },
                                onOpenInPlayground = { modelId ->
                                    playgroundViewModel.openWithModelFromHub(modelId)
                                    navigateTopLevel(StudioRoutes.ROUTE_GEMINI_PLAYGROUND)
                                },
                                onOpenInAudioStudio = { model ->
                                    audioStudioViewModel.openWithModelFromHub(model)
                                    navigateTopLevel(StudioRoutes.ROUTE_AUDIO_STUDIO)
                                },
                                onOpenSettings = {
                                    navController.navigate(StudioRoutes.ROUTE_SETTINGS) {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }

                        composable(StudioRoutes.ROUTE_GEMINI_PLAYGROUND) {
                            GeminiPlaygroundScreen(
                                viewModel = playgroundViewModel,
                                onOpenTtsWithText = { promptText ->
                                    audioStudioViewModel.selectTab(AudioWorkspaceTab.TTS)
                                    audioStudioViewModel.updateTtsText(promptText)
                                    navigateTopLevel(StudioRoutes.ROUTE_AUDIO_STUDIO)
                                }
                            )
                        }

                        composable(StudioRoutes.ROUTE_AUDIO_STUDIO) {
                            AudioHubScreen(viewModel = audioStudioViewModel)
                        }

                        composable(
                            route = StudioRoutes.ROUTE_MODEL_DETAIL,
                            arguments = listOf(navArgument("encodedModelId") { type = NavType.StringType })
                        ) { backStack ->
                            val encoded = backStack.arguments?.getString("encodedModelId").orEmpty()
                            val modelId = Uri.decode(encoded)
                            ModelDetailScreen(
                                modelId = modelId,
                                viewModel = hubViewModel,
                                onOpenInPlayground = { chosenId ->
                                    playgroundViewModel.openWithModelFromHub(chosenId)
                                    navigateTopLevel(StudioRoutes.ROUTE_GEMINI_PLAYGROUND)
                                },
                                onOpenInAudioStudio = { chosenModel ->
                                    audioStudioViewModel.openWithModelFromHub(chosenModel)
                                    navigateTopLevel(StudioRoutes.ROUTE_AUDIO_STUDIO)
                                },
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        composable(StudioRoutes.ROUTE_SETTINGS) {
                            StudioSettingsScreen(
                                settings = settings,
                                currentUser = currentUser,
                                hubViewModel = hubViewModel,
                                usageMonitor = usageMonitor,
                                onUpdateTheme = onUpdateTheme,
                                onUpdateLanguage = onUpdateLanguage,
                                onSaveRegistryUrl = onSaveRegistryUrl,
                                onSignOut = onSignOut,
                                onOpenPersonalProfile = {
                                    navController.navigate(StudioRoutes.ROUTE_PERSONAL_PROFILE) {
                                        launchSingleTop = true
                                    }
                                },
                                onOpenBackupRestore = {
                                    navController.navigate(StudioRoutes.ROUTE_BACKUP_RESTORE) {
                                        launchSingleTop = true
                                    }
                                },
                                onOpenAccountsAndTakeout = {
                                    navController.navigate(StudioRoutes.ROUTE_ACCOUNTS_TAKEOUT) {
                                        launchSingleTop = true
                                    }
                                },
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        composable(StudioRoutes.ROUTE_PERSONAL_PROFILE) {
                            PersonalProfileScreen(
                                userId = currentUser.uid,
                                isPersian = studioStrings.isPersian,
                                repository = personalProfileRepository,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        composable(StudioRoutes.ROUTE_BACKUP_RESTORE) {
                            BackupRestoreScreen(
                                userId = currentUser.uid,
                                isPersian = studioStrings.isPersian,
                                backupManager = backupManager,
                                preferencesStore = preferencesStore,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }

                        composable(StudioRoutes.ROUTE_ACCOUNTS_TAKEOUT) {
                            AccountsAndTakeoutScreen(
                                activeUid = currentUser.uid,
                                activeDisplayName = currentUser.displayName.orEmpty(),
                                activeEmail = currentUser.email.orEmpty(),
                                isPersian = studioStrings.isPersian,
                                accountsRepository = accountsRepository,
                                importedHistoryRepository = importedHistoryRepository,
                                onSwitchGoogleAccount = onSwitchGoogleAccount,
                                onContinueInPlayground = { seedPrompt ->
                                    playgroundViewModel.startContinuationFromImportedHistory(seedPrompt)
                                    navigateTopLevel(StudioRoutes.ROUTE_GEMINI_PLAYGROUND)
                                },
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
