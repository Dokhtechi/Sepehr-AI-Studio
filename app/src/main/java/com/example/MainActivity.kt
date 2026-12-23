package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.firebase.configureAppCheck
import com.example.di.StudioAppContainer
import com.example.domain.model.PendingSharePayload
import com.example.domain.model.StudioSettings
import com.example.ui.audio.AudioStudioViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.hub.ModelHubViewModel
import com.example.ui.navigation.StudioNavGraph
import com.example.ui.playground.GeminiPlaygroundViewModel
import com.example.ui.theme.AiStudioMobileTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Isolated [ViewModelStoreOwner] bound to a single authenticated Google session.
 * When the user signs out or switches accounts (A -> B -> A), [clear] is invoked BEFORE
 * `FirebaseAuth.signOut()` so every account-scoped ViewModel (`ModelHubViewModel`,
 * `GeminiPlaygroundViewModel`, `AudioStudioViewModel`) immediately receives `onCleared()`,
 * cleanly removing all Firestore snapshot listeners before auth credentials change.
 */
class AccountSessionStoreOwner : ViewModelStoreOwner {
    override val viewModelStore: ViewModelStore = ViewModelStore()

    fun clear() {
        viewModelStore.clear()
    }
}

/**
 * Activity-scoped host that survives configuration changes (e.g., rotation) for the SAME UID
 * while guaranteeing a brand-new [AccountSessionStoreOwner] whenever the user signs out or
 * switches accounts (including returning from Account B back to Account A).
 */
class AccountSessionHostViewModel : ViewModel() {
    private var activeUid: String? = null
    private var activeStoreOwner: AccountSessionStoreOwner? = null
    private var generation: Long = 0L

    fun sessionFor(uid: String): Pair<AccountSessionStoreOwner, Long> {
        val current = activeStoreOwner
        if (activeUid == uid && current != null) {
            return current to generation
        }
        clearActiveSession()
        val fresh = AccountSessionStoreOwner()
        generation += 1L
        activeUid = uid
        activeStoreOwner = fresh
        return fresh to generation
    }

    fun clearActiveSession() {
        activeStoreOwner?.clear()
        activeStoreOwner = null
        activeUid = null
    }

    override fun onCleared() {
        super.onCleared()
        clearActiveSession()
    }
}

class MainActivity : ComponentActivity() {

    private val appContainer by lazy { StudioAppContainer(applicationContext) }
    private val pendingShareFlow = MutableStateFlow<PendingSharePayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase calls.
        configureAppCheck(this, intent)

        extractShareIntent(intent)?.let { pendingShareFlow.value = it }

        enableEdgeToEdge()

        setContent {
            val settings by appContainer.preferencesStore.settingsFlow
                .collectAsStateWithLifecycle(initialValue = StudioSettings())
            val currentUser by remember(appContainer) {
                appContainer.authManager.observeAuthState()
            }.collectAsStateWithLifecycle(initialValue = appContainer.authManager.currentUser)
            val pendingShare by pendingShareFlow.collectAsStateWithLifecycle()

            val sessionHost: AccountSessionHostViewModel = viewModel()
            var isTransitioningAccount by remember { mutableStateOf(false) }

            val scope = rememberCoroutineScope()
            val uiContext = LocalContext.current

            fun detachAccountSessionAndCaches() {
                sessionHost.clearActiveSession()
                appContainer.personalProfileRepository.clearMemoryCache()
                appContainer.generatedMediaGalleryRepository.clearMemoryCache()
                appContainer.importedHistoryRepository.clearMemoryCache()
                appContainer.appBackupManager.clearCachedHistory()
            }

            AiStudioMobileTheme(
                themeMode = settings.themeMode,
                appLanguage = settings.language
            ) { isDark ->
                LaunchedEffect(isDark) {
                    enableEdgeToEdge(
                        statusBarStyle = if (isDark) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT
                            )
                        },
                        navigationBarStyle = if (isDark) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT
                            )
                        }
                    )
                }

                val activeUser = currentUser
                if (isTransitioningAccount) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (activeUser == null) {
                    LaunchedEffect(Unit) {
                        detachAccountSessionAndCaches()
                    }
                    AuthScreen(
                        authManager = appContainer.authManager,
                        currentLanguage = settings.language,
                        onToggleLanguage = { nextLang ->
                            scope.launch { appContainer.preferencesStore.setLanguage(nextLang) }
                        }
                    )
                } else {
                    val (sessionStoreOwner, sessionGen) = remember(activeUser.uid) {
                        sessionHost.sessionFor(activeUser.uid)
                    }
                    key(activeUser.uid, sessionGen) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides sessionStoreOwner) {
                            LaunchedEffect(activeUser.uid, sessionGen) {
                                appContainer.googleAccountsRepository.recordSignedInAccount(
                                    uid = activeUser.uid,
                                    displayName = activeUser.displayName.orEmpty(),
                                    email = activeUser.email.orEmpty(),
                                    photoUrl = activeUser.photoUrl?.toString()
                                )
                                appContainer.personalProfileRepository.loadForUser(activeUser.uid)
                            }
                            val hubViewModel: ModelHubViewModel = viewModel(
                                key = "model_hub_${activeUser.uid}_$sessionGen",
                                factory = ModelHubViewModel.Factory(
                                    userId = activeUser.uid,
                                    registryRepository = appContainer.registryRepository,
                                    favoritesRepository = appContainer.favoritesRepository
                                )
                            )
                            val playgroundViewModel: GeminiPlaygroundViewModel = viewModel(
                                key = "gemini_playground_${activeUser.uid}_$sessionGen",
                                factory = GeminiPlaygroundViewModel.Factory(
                                    userId = activeUser.uid,
                                    registryRepository = appContainer.registryRepository,
                                    chatHistoryRepository = appContainer.chatHistoryRepository,
                                    mediaProcessor = appContainer.mediaProcessor,
                                    chatEngine = appContainer.geminiChatEngine,
                                    voiceRecorder = appContainer.voiceMessageRecorder,
                                    imageGenerationEngine = appContainer.geminiImageGenerationEngine,
                                    galleryRepository = appContainer.generatedMediaGalleryRepository,
                                    videoMusicService = appContainer.officialVideoMusicService,
                                    personalProfileRepository = appContainer.personalProfileRepository
                                )
                            )
                            val audioStudioViewModel: AudioStudioViewModel = viewModel(
                                key = "audio_studio_${activeUser.uid}_$sessionGen",
                                factory = AudioStudioViewModel.Factory(
                                    userId = activeUser.uid,
                                    registryRepository = appContainer.registryRepository,
                                    liveEngine = appContainer.geminiLiveEngine,
                                    audioAnalysisEngine = appContainer.audioAnalysisEngine,
                                    ttsEngine = appContainer.geminiTtsEngine,
                                    historyRepository = appContainer.audioHistoryRepository,
                                    exporter = appContainer.audioResultExporter,
                                    personalProfileRepository = appContainer.personalProfileRepository
                                )
                            )
                            StudioNavGraph(
                                currentUser = activeUser,
                                settings = settings,
                                hubViewModel = hubViewModel,
                                playgroundViewModel = playgroundViewModel,
                                audioStudioViewModel = audioStudioViewModel,
                                usageMonitor = appContainer.apiUsageMonitor,
                                preferencesStore = appContainer.preferencesStore,
                                personalProfileRepository = appContainer.personalProfileRepository,
                                backupManager = appContainer.appBackupManager,
                                accountsRepository = appContainer.googleAccountsRepository,
                                importedHistoryRepository = appContainer.importedHistoryRepository,
                                pendingShare = pendingShare,
                                onConsumePendingShare = { pendingShareFlow.value = null },
                                onUpdateTheme = { mode ->
                                    scope.launch { appContainer.preferencesStore.setThemeMode(mode) }
                                },
                                onUpdateLanguage = { lang ->
                                    scope.launch { appContainer.preferencesStore.setLanguage(lang) }
                                },
                                onSaveRegistryUrl = { url ->
                                    scope.launch { appContainer.preferencesStore.setCustomRegistryUrl(url) }
                                },
                                onSwitchGoogleAccount = {
                                    scope.launch {
                                        isTransitioningAccount = true
                                        try {
                                            // Detach ALL Firestore listeners & clear ViewModels BEFORE signing out!
                                            detachAccountSessionAndCaches()
                                            appContainer.authManager.signOut(uiContext)
                                            appContainer.authManager.signInInteractive(uiContext)
                                        } finally {
                                            isTransitioningAccount = false
                                        }
                                    }
                                },
                                onSignOut = {
                                    scope.launch {
                                        isTransitioningAccount = true
                                        try {
                                            // Detach ALL Firestore listeners & clear ViewModels BEFORE signing out!
                                            detachAccountSessionAndCaches()
                                            appContainer.authManager.signOut(uiContext)
                                        } finally {
                                            isTransitioningAccount = false
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractShareIntent(intent)?.let { pendingShareFlow.value = it }
    }

    private fun extractShareIntent(intent: Intent?): PendingSharePayload? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                val uris = listOfNotNull(uri?.toString())
                if (text.isNullOrBlank() && uris.isEmpty()) null
                else PendingSharePayload(sharedText = text, sharedUris = uris)
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val uris: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                }
                val strUris = uris.map { it.toString() }
                if (text.isNullOrBlank() && strUris.isEmpty()) null
                else PendingSharePayload(sharedText = text, sharedUris = strUris)
            }

            else -> null
        }
    }
}
