package com.example.di

import android.content.Context
import com.example.data.ai.AudioAnalysisEngine
import com.example.data.ai.GeminiChatEngine
import com.example.data.ai.GeminiLiveEngine
import com.example.data.ai.GeminiTtsEngine
import com.example.data.audio.AudioHistoryRepository
import com.example.data.audio.AudioResultExporter
import com.example.data.audio.VoiceMessageRecorder
import com.example.data.auth.GoogleAuthManager
import com.example.data.chat.ChatHistoryRepository
import com.example.data.favorites.FavoritesRepository
import com.example.data.media.AttachmentMediaProcessor
import com.example.data.preferences.StudioPreferencesStore
import com.example.data.registry.ModelRegistryRepository
import com.example.data.telemetry.ApiUsageMonitor
import com.example.domain.contract.AiRequestPolicy
import com.example.domain.contract.ClientQuotaGuard
import com.example.domain.contract.CloudGemmaMaasContract
import com.example.domain.contract.DefaultLocalGemmaInspector
import com.example.domain.contract.LocalGemmaLiteRtContract
import com.example.domain.contract.MediaBackendContract
import com.example.domain.contract.UnconfiguredCloudGemmaMaas
import com.example.domain.contract.UnconfiguredMediaBackend

import com.example.data.backup.AppBackupManager
import com.example.data.backup.FirestoreBackupDataBridge
import com.example.data.media.GeminiImageGenerationEngine
import com.example.data.media.GeneratedMediaGalleryRepository
import com.example.data.media.OfficialVideoMusicService
import com.example.data.media.UnactivatedVertexMediaService
import com.example.data.profile.PersonalProfileRepository
import com.example.data.takeout.GoogleAccountsRepository
import com.example.data.takeout.ImportedHistoryRepository
import kotlinx.coroutines.flow.first

class StudioAppContainer(context: Context) {
    private val appContext = context.applicationContext

    val preferencesStore: StudioPreferencesStore by lazy {
        StudioPreferencesStore(appContext)
    }

    val authManager: GoogleAuthManager by lazy {
        GoogleAuthManager(appContext)
    }

    val registryRepository: ModelRegistryRepository by lazy {
        ModelRegistryRepository(appContext)
    }

    val favoritesRepository: FavoritesRepository by lazy {
        FavoritesRepository(appContext)
    }

    val chatHistoryRepository: ChatHistoryRepository by lazy {
        ChatHistoryRepository(appContext)
    }

    val mediaProcessor: AttachmentMediaProcessor by lazy {
        AttachmentMediaProcessor(appContext)
    }

    val apiUsageMonitor: ApiUsageMonitor by lazy {
        ApiUsageMonitor(appContext)
    }

    val geminiChatEngine: GeminiChatEngine by lazy {
        GeminiChatEngine(quotaGuard = quotaGuard, usageMonitor = apiUsageMonitor)
    }

    val geminiImageGenerationEngine: GeminiImageGenerationEngine by lazy {
        GeminiImageGenerationEngine(quotaGuard = quotaGuard, usageMonitor = apiUsageMonitor)
    }

    val generatedMediaGalleryRepository: GeneratedMediaGalleryRepository by lazy {
        GeneratedMediaGalleryRepository(appContext)
    }

    val officialVideoMusicService: OfficialVideoMusicService by lazy {
        UnactivatedVertexMediaService()
    }

    val personalProfileRepository: PersonalProfileRepository by lazy {
        PersonalProfileRepository(appContext)
    }

    val importedHistoryRepository: ImportedHistoryRepository by lazy {
        ImportedHistoryRepository(appContext)
    }

    val googleAccountsRepository: GoogleAccountsRepository by lazy {
        GoogleAccountsRepository(appContext)
    }

    val appBackupManager: AppBackupManager by lazy {
        AppBackupManager(
            rootFilesDir = appContext.filesDir,
            profileRepository = personalProfileRepository,
            importedHistoryRepository = importedHistoryRepository,
            accountsRepository = googleAccountsRepository,
            dataBridge = FirestoreBackupDataBridge(
                context = appContext,
                getSettings = { preferencesStore.settingsFlow.first() },
                applySettings = { restored -> preferencesStore.applyRestoredSettings(restored) }
            )
        )
    }

    val voiceMessageRecorder: VoiceMessageRecorder by lazy {
        VoiceMessageRecorder(appContext)
    }

    val audioResultExporter: AudioResultExporter by lazy {
        AudioResultExporter(appContext)
    }

    val audioHistoryRepository: AudioHistoryRepository by lazy {
        AudioHistoryRepository(appContext)
    }

    val geminiLiveEngine: GeminiLiveEngine by lazy {
        GeminiLiveEngine(
            context = appContext,
            quotaGuard = quotaGuard,
            usageMonitor = apiUsageMonitor
        )
    }

    val audioAnalysisEngine: AudioAnalysisEngine by lazy {
        AudioAnalysisEngine(context = appContext, quotaGuard = quotaGuard, usageMonitor = apiUsageMonitor)
    }

    val geminiTtsEngine: GeminiTtsEngine by lazy {
        GeminiTtsEngine(exporter = audioResultExporter, quotaGuard = quotaGuard, usageMonitor = apiUsageMonitor)
    }

    val defaultRequestPolicy: AiRequestPolicy = AiRequestPolicy(
        streamingEnabled = true,
        connectTimeoutMs = 15_000L,
        firstTokenTimeoutMs = 20_000L,
        streamIdleTimeoutMs = 15_000L,
        totalTimeoutMs = 120_000L,
        maxRetries = 2,
        failoverModelId = "gemini-3.5-flash-lite",
        maxRequestsPerMinute = 30
    )

    val quotaGuard: ClientQuotaGuard by lazy {
        ClientQuotaGuard(maxRequestsPerMinute = defaultRequestPolicy.maxRequestsPerMinute)
    }

    val mediaBackendContract: MediaBackendContract by lazy {
        UnconfiguredMediaBackend()
    }

    val localGemmaContract: LocalGemmaLiteRtContract by lazy {
        DefaultLocalGemmaInspector()
    }

    val cloudGemmaContract: CloudGemmaMaasContract by lazy {
        UnconfiguredCloudGemmaMaas()
    }
}
