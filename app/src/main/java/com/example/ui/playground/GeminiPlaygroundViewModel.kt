package com.example.ui.playground

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.auth
import com.example.data.ai.GeminiChatEngine
import com.example.data.ai.GeminiErrorClassifier
import com.example.data.ai.GeminiStreamUpdate
import com.example.data.audio.VoiceMessageRecorder
import com.example.data.audio.VoiceRecordingState
import com.example.data.chat.ChatHistoryRepository
import com.example.data.firebase.FirestoreErrorHandler
import com.example.data.firebase.FirestoreOperationType
import com.example.data.media.AttachmentMediaProcessor
import com.example.data.media.ExplicitMediaCreationMode
import com.example.data.media.GeminiImageGenerationEngine
import com.example.data.media.GeneratedImageRecord
import com.example.data.media.GeneratedMediaGalleryRepository
import com.example.data.media.ImageAspectRatioOption
import com.example.data.media.ImageGenerationRequest
import com.example.data.media.ImageResolutionOption
import com.example.data.media.MediaBackendJobStatus
import com.example.data.media.MediaExecutionStatus
import com.example.data.media.MediaIntentType
import com.example.data.media.MusicGenerationRequestSpec
import com.example.data.media.MusicVocalMode
import com.example.data.media.OfficialVideoMusicService
import com.example.data.media.PreparedInlinePart
import com.example.data.media.UniversalMediaGenerationRouter
import com.example.data.media.VideoAspectRatioOption
import com.example.data.media.VideoDurationOption
import com.example.data.media.VideoGenerationMode
import com.example.data.media.VideoGenerationRequestSpec
import com.example.data.profile.PersonalProfilePromptBuilder
import com.example.data.profile.PersonalProfileRepository
import com.example.data.registry.ModelRegistryRepository
import com.example.data.registry.RegistryState
import com.example.domain.model.AiCategory
import com.example.domain.model.AttachmentUploadState
import com.example.domain.model.ChatAttachmentMeta
import com.example.domain.model.ChatConversationDoc
import com.example.domain.model.ChatMessageDoc
import com.example.domain.model.ChatMessageStatus
import com.example.domain.model.ChatSessionConfig
import com.example.domain.model.ClassifiedGeminiError
import com.example.domain.model.Modality
import com.example.domain.model.ModelSpec
import com.example.domain.model.PendingSharePayload
import com.example.domain.model.StagedAttachment
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ProcessingPhase {
    IDLE,
    PREPARING_MEDIA,
    UPLOADING_MEDIA,
    CONNECTING,
    STREAMING,
    GENERATING_IMAGE
}

data class StreamingTurnState(
    val phase: ProcessingPhase = ProcessingPhase.IDLE,
    val activeModelId: String = "",
    val partialText: String = "",
    val usedFailover: Boolean = false,
    val progressLabel: String? = null
) {
    val isBusy: Boolean
        get() = phase != ProcessingPhase.IDLE
}

data class GeminiPlaygroundUiState(
    val availableGeminiModels: List<ModelSpec> = emptyList(),
    val availableImageModels: List<ModelSpec> = emptyList(),
    val activeModel: ModelSpec? = null,
    val config: ChatSessionConfig = ChatSessionConfig(),
    val conversations: List<ChatConversationDoc> = emptyList(),
    val filteredConversations: List<ChatConversationDoc> = emptyList(),
    val historySearchQuery: String = "",
    val activeConversationId: String? = null,
    val activeConversationTitle: String = "",
    val messages: List<ChatMessageDoc> = emptyList(),
    val inputText: String = "",
    val stagedAttachments: List<StagedAttachment> = emptyList(),
    val voiceRecording: VoiceRecordingState = VoiceRecordingState(),
    val streaming: StreamingTurnState = StreamingTurnState(),
    val activeError: ClassifiedGeminiError? = null,
    val lastFailedPrompt: String? = null,
    val firestoreNotice: String? = null,
    val transientToast: String? = null,
    // Phase 4 Media Creation & Routing State
    val explicitMediaMode: ExplicitMediaCreationMode = ExplicitMediaCreationMode.AUTO,
    val selectedImageModelId: String = UniversalMediaGenerationRouter.DEFAULT_IMAGE_MODEL_ID,
    val imageAspectRatio: ImageAspectRatioOption = ImageAspectRatioOption.SQUARE_1_1,
    val imageResolution: ImageResolutionOption = ImageResolutionOption.RES_1K,
    val videoDuration: VideoDurationOption = VideoDurationOption.SEC_6,
    val videoAspectRatio: VideoAspectRatioOption = VideoAspectRatioOption.LANDSCAPE_16_9,
    val musicVocalMode: MusicVocalMode = MusicVocalMode.INSTRUMENTAL,
    val musicGenre: String = "Ambient",
    val musicMood: String = "Calm",
    val lastRoutingBadge: String? = null,
    val unactivatedMediaNotice: MediaBackendJobStatus? = null,
    val pendingTtsRedirectPrompt: String? = null,
    val generatedGallery: List<GeneratedImageRecord> = emptyList(),
    val isPersonalProfileActive: Boolean = false
)

private data class PlaygroundLocalState(
    val activeConversationId: String? = null,
    val config: ChatSessionConfig = ChatSessionConfig(),
    val historySearchQuery: String = "",
    val inputText: String = "",
    val stagedAttachments: List<StagedAttachment> = emptyList(),
    val streaming: StreamingTurnState = StreamingTurnState(),
    val activeError: ClassifiedGeminiError? = null,
    val lastFailedPrompt: String? = null,
    val lastFailedParts: List<PreparedInlinePart> = emptyList(),
    val firestoreNotice: String? = null,
    val transientToast: String? = null,
    val explicitMediaMode: ExplicitMediaCreationMode = ExplicitMediaCreationMode.AUTO,
    val selectedImageModelId: String = UniversalMediaGenerationRouter.DEFAULT_IMAGE_MODEL_ID,
    val imageAspectRatio: ImageAspectRatioOption = ImageAspectRatioOption.SQUARE_1_1,
    val imageResolution: ImageResolutionOption = ImageResolutionOption.RES_1K,
    val videoDuration: VideoDurationOption = VideoDurationOption.SEC_6,
    val videoAspectRatio: VideoAspectRatioOption = VideoAspectRatioOption.LANDSCAPE_16_9,
    val musicVocalMode: MusicVocalMode = MusicVocalMode.INSTRUMENTAL,
    val musicGenre: String = "Ambient",
    val musicMood: String = "Calm",
    val lastRoutingBadge: String? = null,
    val unactivatedMediaNotice: MediaBackendJobStatus? = null,
    val pendingTtsRedirectPrompt: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiPlaygroundViewModel(
    private val userId: String,
    private val registryRepository: ModelRegistryRepository,
    private val chatHistoryRepository: ChatHistoryRepository,
    private val mediaProcessor: AttachmentMediaProcessor,
    private val chatEngine: GeminiChatEngine,
    private val voiceRecorder: VoiceMessageRecorder,
    private val imageGenerationEngine: GeminiImageGenerationEngine? = null,
    private val galleryRepository: GeneratedMediaGalleryRepository? = null,
    private val videoMusicService: OfficialVideoMusicService? = null,
    private val personalProfileRepository: PersonalProfileRepository? = null
) : ViewModel() {

    private val localState = MutableStateFlow(PlaygroundLocalState())
    private val conversationsFlow = MutableStateFlow<List<ChatConversationDoc>>(emptyList())
    private val activeConvIdFlow = MutableStateFlow<String?>(null)
    private val messagesFlow = MutableStateFlow<List<ChatMessageDoc>>(emptyList())
    private val galleryFlow = galleryRepository?.records ?: MutableStateFlow(emptyList())
    private val profileFlow = personalProfileRepository?.bundle ?: MutableStateFlow(com.example.data.profile.UserPersonalProfileBundle())

    private var activeGenerationJob: Job? = null

    private val phase4ExtrasFlow = combine(galleryFlow, profileFlow) { gallery, profileBundle ->
        gallery to (profileBundle.profile.enabled && (profileBundle.profile.hasAnyContent() || profileBundle.memories.isNotEmpty()))
    }

    val uiState: StateFlow<GeminiPlaygroundUiState> = combine(
        combine(registryRepository.state, conversationsFlow, messagesFlow) { r, c, m -> Triple(r, c, m) },
        localState,
        voiceRecorder.state,
        phase4ExtrasFlow
    ) { (registryState, conversations, messages), local, voiceState, (gallery, profileActive) ->
        val allModels = (registryState as? RegistryState.Ready)?.snapshot?.models.orEmpty()
        val geminiModels = allModels.filter { it.category == AiCategory.GEMINI }
        val imageModels = allModels.filter { it.canGenerateImagesDirect() }
        val activeModel = geminiModels.firstOrNull { it.id == local.config.modelId }
            ?: geminiModels.firstOrNull { it.apiModelId == local.config.modelId }
            ?: geminiModels.firstOrNull { it.defaultInCategory }
            ?: geminiModels.firstOrNull()

        val effectiveConfig = if (activeModel != null) {
            local.config.clampForModel(activeModel)
        } else {
            local.config
        }

        val query = local.historySearchQuery.trim().lowercase()
        val filteredConvs = if (query.isEmpty()) {
            conversations
        } else {
            conversations.filter { conv ->
                conv.title.lowercase().contains(query) ||
                    conv.lastMessagePreview.lowercase().contains(query) ||
                    conv.modelId.lowercase().contains(query)
            }
        }

        val activeConv = conversations.firstOrNull { it.id == local.activeConversationId }

        GeminiPlaygroundUiState(
            availableGeminiModels = geminiModels,
            availableImageModels = imageModels,
            activeModel = activeModel,
            config = effectiveConfig,
            conversations = conversations,
            filteredConversations = filteredConvs,
            historySearchQuery = local.historySearchQuery,
            activeConversationId = local.activeConversationId,
            activeConversationTitle = activeConv?.title.orEmpty(),
            messages = messages,
            inputText = local.inputText,
            stagedAttachments = local.stagedAttachments,
            voiceRecording = voiceState,
            streaming = local.streaming,
            activeError = local.activeError,
            lastFailedPrompt = local.lastFailedPrompt,
            firestoreNotice = local.firestoreNotice,
            transientToast = local.transientToast,
            explicitMediaMode = local.explicitMediaMode,
            selectedImageModelId = local.selectedImageModelId,
            imageAspectRatio = local.imageAspectRatio,
            imageResolution = local.imageResolution,
            videoDuration = local.videoDuration,
            videoAspectRatio = local.videoAspectRatio,
            musicVocalMode = local.musicVocalMode,
            musicGenre = local.musicGenre,
            musicMood = local.musicMood,
            lastRoutingBadge = local.lastRoutingBadge,
            unactivatedMediaNotice = local.unactivatedMediaNotice,
            pendingTtsRedirectPrompt = local.pendingTtsRedirectPrompt,
            generatedGallery = gallery,
            isPersonalProfileActive = profileActive
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = GeminiPlaygroundUiState()
    )

    init {
        viewModelScope.launch {
            registryRepository.loadInitial()
            galleryRepository?.loadForUser(userId)
            personalProfileRepository?.loadForUser(userId)
            val ready = registryRepository.state.value as? RegistryState.Ready
            val defaultModel = ready?.snapshot?.models
                ?.filter { it.category == AiCategory.GEMINI }
                ?.firstOrNull { it.defaultInCategory }
            if (defaultModel != null && localState.value.activeConversationId == null) {
                localState.value = localState.value.copy(
                    config = ChatSessionConfig.defaultForModel(defaultModel)
                )
            }
        }
        observeConversations()
        observeActiveMessages()
    }

    private fun observeConversations() {
        viewModelScope.launch {
            chatHistoryRepository.observeConversations(userId)
                .catch { cause ->
                    if (FirestoreErrorHandler.isRealCancellation(cause)) throw cause
                    val activeUid = runCatching { com.google.firebase.Firebase.auth.currentUser?.uid }.getOrNull()
                    if (activeUid != userId) return@catch
                    val structured = FirestoreErrorHandler.handleFirestoreError(
                        cause,
                        FirestoreOperationType.LIST,
                        "users/$userId/conversations"
                    )
                    localState.value = localState.value.copy(
                        firestoreNotice = "${structured.code}: ${structured.message}"
                    )
                }
                .collect { docs ->
                    conversationsFlow.value = docs
                    if (localState.value.firestoreNotice != null) {
                        localState.value = localState.value.copy(firestoreNotice = null)
                    }
                }
        }
    }

    private fun observeActiveMessages() {
        viewModelScope.launch {
            activeConvIdFlow
                .flatMapLatest { convId ->
                    if (convId == null) {
                        flowOf(emptyList())
                    } else {
                        chatHistoryRepository.observeMessages(userId, convId)
                            .catch { cause ->
                                if (FirestoreErrorHandler.isRealCancellation(cause)) throw cause
                                val activeUid = runCatching { com.google.firebase.Firebase.auth.currentUser?.uid }.getOrNull()
                                if (activeUid != userId) return@catch
                                val structured = FirestoreErrorHandler.handleFirestoreError(
                                    cause,
                                    FirestoreOperationType.LIST,
                                    "users/$userId/conversations/$convId/messages"
                                )
                                localState.value = localState.value.copy(
                                    firestoreNotice = "${structured.code}: ${structured.message}"
                                )
                                emit(emptyList())
                            }
                    }
                }
                .collect { docs ->
                    messagesFlow.value = docs
                }
        }
    }

    fun selectModelById(modelId: String) {
        val geminiModels = uiState.value.availableGeminiModels
        val spec = geminiModels.firstOrNull { it.id == modelId }
            ?: geminiModels.firstOrNull { it.apiModelId == modelId }
            ?: return

        val updatedConfig = localState.value.config.copy(modelId = spec.id).clampForModel(spec)
        val revalidatedAttachments = localState.value.stagedAttachments.map { staged ->
            mediaProcessor.revalidateForModel(staged, spec)
        }
        localState.value = localState.value.copy(
            config = updatedConfig,
            stagedAttachments = revalidatedAttachments,
            activeError = null
        )

        val convId = localState.value.activeConversationId
        if (convId != null) {
            viewModelScope.launch {
                chatHistoryRepository.updateConversationConfig(convId, updatedConfig)
            }
        }
    }

    fun setSearchGroundingMode(mode: com.example.domain.model.SearchGroundingMode) {
        val next = localState.value.config.withSearchMode(mode)
        localState.value = localState.value.copy(config = next)
    }

    fun cycleSearchGroundingMode() {
        val current = localState.value.config.effectiveSearchMode()
        val nextMode = when (current) {
            com.example.domain.model.SearchGroundingMode.AUTO -> com.example.domain.model.SearchGroundingMode.ON
            com.example.domain.model.SearchGroundingMode.ON -> com.example.domain.model.SearchGroundingMode.OFF
            com.example.domain.model.SearchGroundingMode.OFF -> com.example.domain.model.SearchGroundingMode.AUTO
        }
        setSearchGroundingMode(nextMode)
    }

    fun openWithModelFromHub(registryModelId: String) {
        val allModels = (registryRepository.state.value as? RegistryState.Ready)?.snapshot?.models.orEmpty()
        val picked = allModels.firstOrNull { it.id == registryModelId }
        if (picked != null && picked.canGenerateImagesDirect()) {
            startNewConversation()
            localState.value = localState.value.copy(
                explicitMediaMode = ExplicitMediaCreationMode.IMAGE,
                selectedImageModelId = picked.apiModelId
            )
            return
        }
        if (picked != null && picked.category == AiCategory.VIDEO && Modality.VIDEO in picked.outputModalities) {
            startNewConversation()
            localState.value = localState.value.copy(explicitMediaMode = ExplicitMediaCreationMode.VIDEO)
            return
        }
        if (picked != null && picked.category == AiCategory.MUSIC) {
            startNewConversation()
            localState.value = localState.value.copy(explicitMediaMode = ExplicitMediaCreationMode.MUSIC)
            return
        }
        val resolvedGeminiId = when {
            picked == null -> registryModelId
            picked.category == AiCategory.GEMINI -> picked.id
            else -> picked.apiModelId
        }
        startNewConversation(preferredModelId = resolvedGeminiId)
    }

    // ==================== PHASE 4 MEDIA GENERATION & CONTINUATION CONTROLS ====================

    fun setExplicitMediaMode(mode: ExplicitMediaCreationMode) {
        localState.value = localState.value.copy(
            explicitMediaMode = mode,
            unactivatedMediaNotice = null
        )
    }

    fun selectImageModelId(modelId: String) {
        localState.value = localState.value.copy(selectedImageModelId = modelId)
    }

    fun setImageAspectRatio(option: ImageAspectRatioOption) {
        localState.value = localState.value.copy(imageAspectRatio = option)
    }

    fun setImageResolution(option: ImageResolutionOption) {
        localState.value = localState.value.copy(imageResolution = option)
    }

    fun setVideoDuration(option: VideoDurationOption) {
        localState.value = localState.value.copy(videoDuration = option)
    }

    fun setVideoAspectRatio(option: VideoAspectRatioOption) {
        localState.value = localState.value.copy(videoAspectRatio = option)
    }

    fun setMusicVocalMode(mode: MusicVocalMode) {
        localState.value = localState.value.copy(musicVocalMode = mode)
    }

    fun setMusicGenre(genre: String) {
        localState.value = localState.value.copy(musicGenre = genre)
    }

    fun setMusicMood(mood: String) {
        localState.value = localState.value.copy(musicMood = mood)
    }

    fun dismissUnactivatedMediaNotice() {
        localState.value = localState.value.copy(unactivatedMediaNotice = null)
    }

    fun consumePendingTtsRedirect() {
        localState.value = localState.value.copy(pendingTtsRedirectPrompt = null)
    }

    fun exportGeneratedImageToUri(localFilePath: String, targetUri: Uri, successMessage: String) {
        val repo = galleryRepository ?: return
        viewModelScope.launch {
            repo.exportImageToUri(localFilePath, targetUri)
                .onSuccess { localState.value = localState.value.copy(transientToast = successMessage) }
                .onFailure { err ->
                    localState.value = localState.value.copy(
                        transientToast = err.localizedMessage ?: "Export failed"
                    )
                }
        }
    }

    fun buildShareGeneratedImageIntent(localFilePath: String, chooserTitle: String): Intent? =
        runCatching { galleryRepository?.buildShareImageIntent(localFilePath, chooserTitle) }.getOrNull()

    fun deleteGalleryImage(recordId: String) {
        val repo = galleryRepository ?: return
        viewModelScope.launch { repo.deleteRecord(userId, recordId) }
    }

    fun stageGeneratedImageForEditing(localFilePath: String) {
        val file = File(localFilePath)
        if (!file.exists()) return
        val activeModel = uiState.value.activeModel ?: return
        viewModelScope.launch {
            val staged = mediaProcessor.inspectUri(Uri.fromFile(file), activeModel)
            localState.value = localState.value.copy(
                stagedAttachments = (localState.value.stagedAttachments + staged).take(6),
                explicitMediaMode = ExplicitMediaCreationMode.IMAGE,
                transientToast = "تصویر برای ویرایش آماده شد؛ تغییر دلخواه را بنویسید / Image staged for editing"
            )
        }
    }

    /**
     * Starts a brand-new Playground conversation seeded with bounded context from an imported
     * Google Takeout Gemini thread, keeping the original imported record 100% immutable.
     */
    fun startContinuationFromImportedHistory(seedPrompt: String) {
        startNewConversation()
        localState.value = localState.value.copy(
            inputText = seedPrompt,
            explicitMediaMode = ExplicitMediaCreationMode.AUTO
        )
    }

    fun startNewConversation(preferredModelId: String? = null) {
        stopGeneration()
        val geminiModels = uiState.value.availableGeminiModels
        val targetSpec = geminiModels.firstOrNull { it.id == preferredModelId || it.apiModelId == preferredModelId }
            ?: uiState.value.activeModel
            ?: geminiModels.firstOrNull()

        val nextConfig = if (targetSpec != null) {
            ChatSessionConfig.defaultForModel(targetSpec)
        } else {
            ChatSessionConfig()
        }

        val previousStaged = localState.value.stagedAttachments
        previousStaged.forEach { mediaProcessor.deleteStagedCacheFile(it.localUri) }

        activeConvIdFlow.value = null
        messagesFlow.value = emptyList()
        localState.value = localState.value.copy(
            activeConversationId = null,
            config = nextConfig,
            stagedAttachments = emptyList(),
            activeError = null,
            lastFailedPrompt = null,
            lastFailedParts = emptyList()
        )
    }

    fun selectConversation(conversation: ChatConversationDoc) {
        stopGeneration()
        val spec = uiState.value.availableGeminiModels.firstOrNull {
            it.id == conversation.modelId || it.apiModelId == conversation.modelId
        }
        val restoredConfig = conversation.toConfig().let { cfg ->
            if (spec != null) cfg.clampForModel(spec) else cfg
        }
        localState.value.stagedAttachments.forEach { mediaProcessor.deleteStagedCacheFile(it.localUri) }
        activeConvIdFlow.value = conversation.id
        localState.value = localState.value.copy(
            activeConversationId = conversation.id,
            config = restoredConfig,
            stagedAttachments = emptyList(),
            activeError = null,
            lastFailedPrompt = null,
            lastFailedParts = emptyList()
        )
    }

    fun renameConversation(conversationId: String, newTitle: String) {
        viewModelScope.launch {
            chatHistoryRepository.renameConversation(conversationId, newTitle)
                .onFailure { error ->
                    localState.value = localState.value.copy(
                        firestoreNotice = error.message
                    )
                }
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            if (localState.value.activeConversationId == conversationId) {
                startNewConversation()
            }
            chatHistoryRepository.deleteConversation(conversationId)
                .onFailure { error ->
                    localState.value = localState.value.copy(
                        firestoreNotice = error.message
                    )
                }
        }
    }

    fun updateHistorySearchQuery(query: String) {
        localState.value = localState.value.copy(historySearchQuery = query)
    }

    fun updateInputText(text: String) {
        localState.value = localState.value.copy(inputText = text)
    }

    fun updateConfig(newConfig: ChatSessionConfig) {
        val activeModel = uiState.value.availableGeminiModels.firstOrNull {
            it.id == newConfig.modelId
        } ?: uiState.value.activeModel
        val clamped = if (activeModel != null) newConfig.clampForModel(activeModel) else newConfig
        val revalidated = if (activeModel != null) {
            localState.value.stagedAttachments.map { mediaProcessor.revalidateForModel(it, activeModel) }
        } else {
            localState.value.stagedAttachments
        }
        localState.value = localState.value.copy(
            config = clamped,
            stagedAttachments = revalidated
        )
        val convId = localState.value.activeConversationId
        if (convId != null) {
            viewModelScope.launch {
                chatHistoryRepository.updateConversationConfig(convId, clamped)
            }
        }
    }

    fun resetConfigToModelDefaults() {
        val activeModel = uiState.value.activeModel ?: return
        updateConfig(ChatSessionConfig.defaultForModel(activeModel))
    }

    fun addAttachmentsFromUris(uris: List<Uri>) {
        val activeModel = uiState.value.activeModel ?: return
        viewModelScope.launch {
            val inspected = uris.map { uri -> mediaProcessor.inspectUri(uri, activeModel) }
            val existingUris = localState.value.stagedAttachments.map { it.localUri }.toSet()
            val uniqueNew = inspected.filter { it.localUri !in existingUris }
            localState.value = localState.value.copy(
                stagedAttachments = (localState.value.stagedAttachments + uniqueNew).take(6),
                activeError = null
            )
        }
    }

    fun applyIncomingShare(payload: PendingSharePayload) {
        val existingText = localState.value.inputText
        val mergedText = when {
            payload.sharedText.isNullOrBlank() -> existingText
            existingText.isBlank() -> payload.sharedText
            else -> "$existingText\n${payload.sharedText}"
        }
        localState.value = localState.value.copy(inputText = mergedText)
        if (payload.sharedUris.isNotEmpty()) {
            addAttachmentsFromUris(payload.sharedUris.map { Uri.parse(it) })
        }
    }

    fun removeStagedAttachment(attachmentId: String) {
        val removed = localState.value.stagedAttachments.firstOrNull { it.meta.id == attachmentId }
        if (removed != null) {
            mediaProcessor.deleteStagedCacheFile(removed.localUri)
        }
        localState.value = localState.value.copy(
            stagedAttachments = localState.value.stagedAttachments.filterNot { it.meta.id == attachmentId }
        )
    }

    fun dismissError() {
        localState.value = localState.value.copy(activeError = null)
    }

    fun dismissFirestoreNotice() {
        localState.value = localState.value.copy(firestoreNotice = null)
    }

    fun consumeToast() {
        localState.value = localState.value.copy(transientToast = null)
    }

    fun startVoiceRecording() {
        if (localState.value.streaming.isBusy) return
        val started = voiceRecorder.startRecording()
        if (!started) {
            val err = voiceRecorder.state.value.errorMessage
            if (!err.isNullOrBlank()) {
                localState.value = localState.value.copy(transientToast = err)
                voiceRecorder.clearError()
            }
        }
    }

    fun cancelVoiceRecording() {
        voiceRecorder.cancelRecording()
    }

    fun stopAndSendVoiceMessage() {
        val activeModel = uiState.value.activeModel ?: run {
            voiceRecorder.cancelRecording()
            return
        }
        val recordedFile = voiceRecorder.stopRecording()
        if (recordedFile == null) {
            localState.value = localState.value.copy(
                transientToast = "پیام صوتی خیلی کوتاه بود / Voice note was too short"
            )
            return
        }
        viewModelScope.launch {
            val stagedVoice = mediaProcessor.inspectUri(Uri.fromFile(recordedFile), activeModel)
            // inspectUri copied the recording into staged_attachments cache; remove original temp file if cached separately
            if (stagedVoice.localUri != Uri.fromFile(recordedFile).toString()) {
                recordedFile.delete()
            }
            localState.value = localState.value.copy(
                stagedAttachments = (localState.value.stagedAttachments + stagedVoice).take(6),
                activeError = null
            )
            if (stagedVoice.canSendInline) {
                sendMessage()
            }
        }
    }

    override fun onCleared() {
        voiceRecorder.release()
        super.onCleared()
    }

    fun sendMessage() {
        if (localState.value.streaming.isBusy) return
        val activeModel = uiState.value.activeModel ?: return
        val prompt = localState.value.inputText.trim()
        val staged = localState.value.stagedAttachments
        if (prompt.isEmpty() && staged.isEmpty()) return

        // Block sending invalid or oversized attachments before touching RAM or network
        val invalid = staged.firstOrNull { !it.canSendInline }
        if (invalid != null) {
            val errorCat = if (invalid.uploadState == AttachmentUploadState.TOO_LARGE_FOR_INLINE) {
                com.example.domain.model.GeminiErrorCategory.FILE_TOO_LARGE
            } else {
                com.example.domain.model.GeminiErrorCategory.UNSUPPORTED_MEDIA
            }
            localState.value = localState.value.copy(
                activeError = ClassifiedGeminiError(
                    category = errorCat,
                    technicalDetail = invalid.errorReason ?: "Invalid attachment: ${invalid.meta.displayName}",
                    retryable = false
                )
            )
            return
        }

        val currentConfig = localState.value.config.clampForModel(activeModel)
        val historySnapshot = messagesFlow.value

        activeGenerationJob = viewModelScope.launch {
            localState.value = localState.value.copy(
                inputText = "",
                activeError = null,
                streaming = StreamingTurnState(
                    phase = if (staged.isNotEmpty()) ProcessingPhase.PREPARING_MEDIA else ProcessingPhase.CONNECTING,
                    activeModelId = activeModel.apiModelId
                )
            )

            // 1. Ensure Firestore conversation exists first
            val conversationId = ensureConversation(
                titleSeed = prompt.ifBlank { staged.firstOrNull()?.meta?.displayName ?: "Multimodal Chat" },
                config = currentConfig
            ) ?: run {
                localState.value = localState.value.copy(
                    inputText = prompt,
                    streaming = StreamingTurnState()
                )
                return@launch
            }

            // 2. Prepare inline parts memory-safely (bounded <= 19 MB total) & optionally archive to Firebase Storage
            val preparedParts = mutableListOf<PreparedInlinePart>()
            val uploadedMetas = mutableListOf<ChatAttachmentMeta>()
            var remainingBudget = AttachmentMediaProcessor.MAX_TOTAL_REQUEST_BYTES

            for (item in staged) {
                val partResult = mediaProcessor.prepareInlinePart(item, remainingBudget)
                val part = partResult.getOrElse { err ->
                    val classified = GeminiErrorClassifier.classify(
                        throwable = err,
                        activeModelId = activeModel.apiModelId,
                        availableFallbackModelIds = uiState.value.availableGeminiModels.map { it.apiModelId }
                    )
                    localState.value = localState.value.copy(
                        inputText = prompt,
                        streaming = StreamingTurnState(),
                        activeError = classified
                    )
                    return@launch
                }

                when (part) {
                    is PreparedInlinePart.BinaryInline -> remainingBudget -= part.bytes.size.toLong()
                    is PreparedInlinePart.TextSnippet -> remainingBudget -= part.content.toByteArray().size.toLong()
                }
                preparedParts.add(part)

                // Stream attachment metadata copy to Firebase Storage if large (> 256 KB) for cross-device reference
                var meta = item.meta
                if (item.meta.sizeBytes >= 256 * 1024L) {
                    localState.value = localState.value.copy(
                        streaming = localState.value.streaming.copy(phase = ProcessingPhase.UPLOADING_MEDIA)
                    )
                    val upload = mediaProcessor.uploadToFirebaseStorage(
                        uid = userId,
                        conversationId = conversationId,
                        staged = item,
                        onProgress = { progress ->
                            localState.value = localState.value.copy(
                                stagedAttachments = localState.value.stagedAttachments.map { s ->
                                    if (s.meta.id == item.meta.id) {
                                        s.copy(
                                            uploadState = AttachmentUploadState.UPLOADING,
                                            uploadProgress = progress
                                        )
                                    } else s
                                }
                            )
                        }
                    )
                    if (upload.storagePath != null) {
                        meta = meta.copy(
                            storagePath = upload.storagePath,
                            downloadUrl = upload.downloadUrl
                        )
                    }
                }
                uploadedMetas.add(meta)
            }

            // Clear staged attachments once validated & accepted into user message
            staged.forEach { mediaProcessor.deleteStagedCacheFile(it.localUri) }
            localState.value = localState.value.copy(stagedAttachments = emptyList())

            // 2.5 Phase 4 Universal Media Generation Router (semantic intent + strict Registry capability separation)
            val allRegistryModels = (registryRepository.state.value as? RegistryState.Ready)?.snapshot?.models.orEmpty()
            val attachedModalities = uploadedMetas.map { it.modality }.toSet()
            val latestGeneratedImagePath = findLatestGeneratedImagePath(historySnapshot)
            val routing = UniversalMediaGenerationRouter.route(
                prompt = prompt,
                attachedModalities = attachedModalities,
                hasEditableConversationImage = latestGeneratedImagePath != null,
                explicitMode = localState.value.explicitMediaMode,
                selectedChatModel = activeModel,
                preferredImageModelId = localState.value.selectedImageModelId,
                registryModels = allRegistryModels
            )

            // Handle unactivated Video (Veo) & Music (Lyria) honestly BEFORE wasting chat tokens or writing fake prompts
            if (routing.executionStatus == MediaExecutionStatus.BACKEND_NOT_ENABLED_VIDEO ||
                routing.executionStatus == MediaExecutionStatus.BACKEND_NOT_ENABLED_MUSIC
            ) {
                val service = videoMusicService
                val jobStatus = if (routing.executionStatus == MediaExecutionStatus.BACKEND_NOT_ENABLED_VIDEO) {
                    service?.submitVideoGeneration(
                        VideoGenerationRequestSpec(
                            modelId = routing.targetModel?.apiModelId ?: "veo-3.1-generate-001",
                            mode = if (Modality.IMAGE in attachedModalities) VideoGenerationMode.IMAGE_TO_VIDEO else VideoGenerationMode.TEXT_TO_VIDEO,
                            prompt = prompt,
                            duration = localState.value.videoDuration,
                            aspectRatio = localState.value.videoAspectRatio
                        )
                    )
                } else {
                    service?.submitMusicGeneration(
                        MusicGenerationRequestSpec(
                            modelId = routing.targetModel?.apiModelId ?: "lyria-3-pro-preview",
                            prompt = prompt,
                            vocalMode = localState.value.musicVocalMode,
                            genre = localState.value.musicGenre,
                            mood = localState.value.musicMood
                        )
                    )
                }
                localState.value = localState.value.copy(
                    streaming = StreamingTurnState(),
                    lastRoutingBadge = routing.targetModel?.apiModelId ?: routing.intent.name,
                    unactivatedMediaNotice = jobStatus
                )
                return@launch
            }

            // Handle Speech/TTS redirect cleanly
            if (routing.executionStatus == MediaExecutionStatus.SUPPORTED_REDIRECT_TTS) {
                localState.value = localState.value.copy(
                    streaming = StreamingTurnState(),
                    lastRoutingBadge = "TTS · ${routing.targetModel?.apiModelId ?: "gemini-3.8-flash-tts"}",
                    pendingTtsRedirectPrompt = prompt
                )
                return@launch
            }

            // 3. Persist User Message in Firestore before invoking Gemini / Nano Banana
            val userMsgCount = historySnapshot.size + 1
            chatHistoryRepository.appendMessage(
                conversationId = conversationId,
                role = "user",
                text = prompt,
                modelId = routing.targetModel?.apiModelId ?: activeModel.apiModelId,
                status = ChatMessageStatus.COMPLETED,
                attachments = uploadedMetas,
                nextMessageCount = userMsgCount
            )

            // 4A. Real Native Image Generation / Editing via Nano Banana (Firebase AI Logic)
            if (routing.executionStatus == MediaExecutionStatus.SUPPORTED_DIRECT_IMAGE &&
                imageGenerationEngine != null &&
                routing.targetModel != null
            ) {
                executeNativeImageTurn(
                    conversationId = conversationId,
                    targetImageModel = routing.targetModel,
                    isEdit = routing.intent == MediaIntentType.IMAGE_EDIT,
                    wasAutoRouted = routing.wasAutoRouted,
                    batchCount = routing.requestedBatchCount,
                    userPrompt = prompt,
                    preparedParts = preparedParts,
                    fallbackConversationImagePath = latestGeneratedImagePath,
                    historySnapshot = historySnapshot,
                    nextModelMsgCount = userMsgCount + 1
                )
                return@launch
            }

            // 4B. Standard Gemini Multimodal Chat with controlled Personal AI Profile injection
            val effectiveConfigWithProfile = applyPersonalProfileToConfig(currentConfig)
            localState.value = localState.value.copy(
                lastRoutingBadge = activeModel.apiModelId,
                unactivatedMediaNotice = null
            )
            executeModelStream(
                conversationId = conversationId,
                activeModel = activeModel,
                config = effectiveConfigWithProfile,
                historyForModel = historySnapshot,
                userPrompt = prompt,
                preparedParts = preparedParts,
                nextModelMsgCount = userMsgCount + 1
            )
        }
    }

    private fun findLatestGeneratedImagePath(history: List<ChatMessageDoc>): String? {
        for (msg in history.asReversed()) {
            val att = msg.parsedAttachments().lastOrNull {
                it.modality == Modality.IMAGE && !it.localFilePath.isNullOrBlank() && File(it.localFilePath).exists()
            }
            if (att != null) return att.localFilePath
        }
        return null
    }

    private fun applyPersonalProfileToConfig(baseConfig: ChatSessionConfig): ChatSessionConfig {
        val repo = personalProfileRepository ?: return baseConfig
        val bundle = repo.currentCachedBundle(userId)
        val profileBlock = PersonalProfilePromptBuilder.buildChatSystemContext(bundle)
        if (profileBlock.isNullOrBlank()) return baseConfig
        val combined = PersonalProfilePromptBuilder.combineWithSessionInstruction(
            sessionSystemInstruction = baseConfig.systemInstruction,
            profileContextBlock = profileBlock
        )
        return baseConfig.copy(systemInstruction = combined)
    }

    private suspend fun executeNativeImageTurn(
        conversationId: String,
        targetImageModel: ModelSpec,
        isEdit: Boolean,
        wasAutoRouted: Boolean,
        batchCount: Int,
        userPrompt: String,
        preparedParts: List<PreparedInlinePart>,
        fallbackConversationImagePath: String?,
        historySnapshot: List<ChatMessageDoc>,
        nextModelMsgCount: Int
    ) {
        val engine = imageGenerationEngine ?: return
        val sourceImageBytes: ByteArray? = preparedParts
            .filterIsInstance<PreparedInlinePart.BinaryInline>()
            .firstOrNull { it.mimeType.startsWith("image/") }
            ?.bytes
            ?: if (isEdit && fallbackConversationImagePath != null) {
                runCatching { File(fallbackConversationImagePath).readBytes() }.getOrNull()
            } else {
                null
            }

        val recentContextSummary = historySnapshot
            .takeLast(4)
            .filter { it.text.isNotBlank() }
            .joinToString(" | ") { "${it.role}: ${it.text.take(120)}" }
            .ifBlank { null }

        val routingBadge = buildString {
            append(if (isEdit) "ویرایش تصویر" else "تولید تصویر")
            append(" · ")
            append(targetImageModel.apiModelId)
            if (wasAutoRouted) append(" (خودکار)")
        }

        localState.value = localState.value.copy(
            lastRoutingBadge = routingBadge,
            unactivatedMediaNotice = null,
            streaming = StreamingTurnState(
                phase = ProcessingPhase.GENERATING_IMAGE,
                activeModelId = targetImageModel.apiModelId,
                progressLabel = if (batchCount > 1) "0/$batchCount" else null
            )
        )

        val request = ImageGenerationRequest(
            modelId = targetImageModel.apiModelId,
            prompt = userPrompt,
            aspectRatio = localState.value.imageAspectRatio,
            resolution = localState.value.imageResolution,
            sourceImageBytes = sourceImageBytes,
            priorEditContextSummary = recentContextSummary,
            batchCount = batchCount
        )

        val result = engine.generateOrEdit(
            request = request,
            onProgress = { done, total ->
                localState.value = localState.value.copy(
                    streaming = localState.value.streaming.copy(
                        progressLabel = "$done/$total"
                    )
                )
            }
        )

        result.fold(
            onSuccess = { batch ->
                val savedMetas = batch.images.mapIndexed { idx, output ->
                    val savedRecord = galleryRepository?.saveGeneratedImage(
                        userId = userId,
                        output = output,
                        prompt = userPrompt,
                        isEdit = isEdit,
                        conversationId = conversationId
                    )
                    ChatAttachmentMeta(
                        id = savedRecord?.id ?: "gen_${System.currentTimeMillis()}_$idx",
                        displayName = savedRecord?.fileName ?: "generated_${idx + 1}.png",
                        mimeType = "image/png",
                        sizeBytes = output.pngBytes.size.toLong(),
                        modality = Modality.IMAGE,
                        localFilePath = savedRecord?.localFilePath,
                        isGeneratedMedia = true,
                        routingBadge = routingBadge
                    )
                }

                val caption = batch.companionText?.takeIf { it.isNotBlank() }
                    ?: if (isEdit) {
                        "تصویر با مدل ${targetImageModel.apiModelId} (${localState.value.imageAspectRatio.wireLabel} · ${localState.value.imageResolution.wireLabel}) ویرایش شد."
                    } else {
                        "تصویر با مدل ${targetImageModel.apiModelId} (${localState.value.imageAspectRatio.wireLabel} · ${localState.value.imageResolution.wireLabel}) تولید شد."
                    }

                chatHistoryRepository.appendMessage(
                    conversationId = conversationId,
                    role = "model",
                    text = caption,
                    modelId = targetImageModel.apiModelId,
                    status = ChatMessageStatus.COMPLETED,
                    attachments = savedMetas,
                    nextMessageCount = nextModelMsgCount
                )

                localState.value = localState.value.copy(
                    streaming = StreamingTurnState(),
                    activeError = null,
                    lastFailedPrompt = null,
                    lastFailedParts = emptyList()
                )
            },
            onFailure = { error ->
                val classified = GeminiErrorClassifier.classify(
                    throwable = error,
                    activeModelId = targetImageModel.apiModelId,
                    availableFallbackModelIds = uiState.value.availableImageModels.map { it.apiModelId }
                )
                localState.value = localState.value.copy(
                    streaming = StreamingTurnState(),
                    activeError = classified,
                    lastFailedPrompt = userPrompt,
                    lastFailedParts = preparedParts
                )
            }
        )
    }

    fun retryLastTurn(overrideModelId: String? = null) {
        if (localState.value.streaming.isBusy) return
        val prompt = localState.value.lastFailedPrompt ?: return
        val convId = localState.value.activeConversationId ?: return
        val parts = localState.value.lastFailedParts

        if (overrideModelId != null) {
            selectModelById(overrideModelId)
        }
        val activeModel = uiState.value.activeModel ?: return
        val config = localState.value.config.clampForModel(activeModel)

        // Exclude trailing error or duplicate user message from history context
        val allMsgs = messagesFlow.value
        val historyForModel = allMsgs.dropLastWhile { it.parsedStatus() == ChatMessageStatus.ERROR }
            .let { list ->
                if (list.isNotEmpty() && list.last().role == "user" && list.last().text == prompt) {
                    list.dropLast(1)
                } else {
                    list
                }
            }

        activeGenerationJob = viewModelScope.launch {
            localState.value = localState.value.copy(activeError = null)
            executeModelStream(
                conversationId = convId,
                activeModel = activeModel,
                config = config,
                historyForModel = historyForModel,
                userPrompt = prompt,
                preparedParts = parts,
                nextModelMsgCount = allMsgs.size + 1
            )
        }
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
    }

    private suspend fun ensureConversation(
        titleSeed: String,
        config: ChatSessionConfig
    ): String? {
        val existing = localState.value.activeConversationId
        if (existing != null) return existing

        val derivedTitle = titleSeed
            .replace('\n', ' ')
            .trim()
            .take(56)
            .ifEmpty { "Gemini Chat" }

        return chatHistoryRepository.createConversation(
            title = derivedTitle,
            config = config,
            initialPreview = titleSeed.take(120)
        ).fold(
            onSuccess = { newId ->
                activeConvIdFlow.value = newId
                localState.value = localState.value.copy(activeConversationId = newId)
                newId
            },
            onFailure = { err ->
                localState.value = localState.value.copy(
                    firestoreNotice = err.message ?: "Failed to create Firestore conversation."
                )
                null
            }
        )
    }

    private suspend fun executeModelStream(
        conversationId: String,
        activeModel: ModelSpec,
        config: ChatSessionConfig,
        historyForModel: List<ChatMessageDoc>,
        userPrompt: String,
        preparedParts: List<PreparedInlinePart>,
        nextModelMsgCount: Int
    ) {
        val geminiModels = uiState.value.availableGeminiModels
        val fallbackPriority = listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-4-hydrogen")
        val fallbackModels = buildList {
            for (apiId in fallbackPriority) {
                if (apiId != activeModel.apiModelId) {
                    geminiModels.firstOrNull { it.apiModelId == apiId }?.let { add(it) }
                }
            }
            geminiModels.forEach { spec ->
                if (spec.apiModelId != activeModel.apiModelId && none { it.apiModelId == spec.apiModelId }) {
                    add(spec)
                }
            }
        }

        var partialBuffer = ""
        var activeModelUsed = activeModel.apiModelId
        var failoverUsed = false

        try {
            localState.value = localState.value.copy(
                streaming = StreamingTurnState(
                    phase = ProcessingPhase.CONNECTING,
                    activeModelId = activeModel.apiModelId,
                    partialText = "",
                    usedFailover = false
                )
            )

            chatEngine.streamTurn(
                primarySpec = activeModel,
                fallbackSpecs = fallbackModels,
                config = config,
                historyMessages = historyForModel,
                userPrompt = userPrompt,
                preparedParts = preparedParts
            ).collect { update ->
                when (update) {
                    is GeminiStreamUpdate.Started -> {
                        activeModelUsed = update.modelId
                        failoverUsed = update.usedFailover
                        localState.value = localState.value.copy(
                            streaming = localState.value.streaming.copy(
                                phase = ProcessingPhase.CONNECTING,
                                activeModelId = update.modelId,
                                usedFailover = update.usedFailover
                            )
                        )
                    }

                    is GeminiStreamUpdate.Delta -> {
                        partialBuffer = update.accumulatedText
                        activeModelUsed = update.modelId
                        failoverUsed = update.usedFailover
                        localState.value = localState.value.copy(
                            streaming = StreamingTurnState(
                                phase = ProcessingPhase.STREAMING,
                                activeModelId = update.modelId,
                                partialText = update.accumulatedText,
                                usedFailover = update.usedFailover
                            )
                        )
                    }

                    is GeminiStreamUpdate.Completed -> {
                        partialBuffer = update.fullText
                        activeModelUsed = update.modelId
                        failoverUsed = update.usedFailover
                        chatHistoryRepository.appendMessage(
                            conversationId = conversationId,
                            role = "model",
                            text = update.fullText,
                            modelId = update.modelId,
                            status = ChatMessageStatus.COMPLETED,
                            usedFailover = update.usedFailover,
                            nextMessageCount = nextModelMsgCount
                        )
                        localState.value = localState.value.copy(
                            streaming = StreamingTurnState(),
                            activeError = null,
                            lastFailedPrompt = null,
                            lastFailedParts = emptyList()
                        )
                    }
                }
            }
        } catch (cancel: CancellationException) {
            // User tapped Stop: preserve partial output cleanly without corrupting Firestore history
            withContext(NonCancellable) {
                if (partialBuffer.isNotBlank()) {
                    chatHistoryRepository.appendMessage(
                        conversationId = conversationId,
                        role = "model",
                        text = partialBuffer,
                        modelId = activeModelUsed,
                        status = ChatMessageStatus.STOPPED_PARTIAL,
                        usedFailover = failoverUsed,
                        nextMessageCount = nextModelMsgCount
                    )
                }
                localState.value = localState.value.copy(streaming = StreamingTurnState())
            }
            throw cancel
        } catch (error: Exception) {
            Log.e(TAG, "Gemini stream turn failed on $activeModelUsed", error)
            val classified = GeminiErrorClassifier.classify(
                throwable = error,
                activeModelId = activeModel.apiModelId,
                availableFallbackModelIds = geminiModels.map { it.apiModelId }
            )

            // If partial tokens arrived before connection dropped, save as STOPPED_PARTIAL so nothing is lost
            if (partialBuffer.isNotBlank()) {
                chatHistoryRepository.appendMessage(
                    conversationId = conversationId,
                    role = "model",
                    text = partialBuffer,
                    modelId = activeModelUsed,
                    status = ChatMessageStatus.STOPPED_PARTIAL,
                    errorMessage = classified.technicalDetail,
                    usedFailover = failoverUsed,
                    nextMessageCount = nextModelMsgCount
                )
            }

            localState.value = localState.value.copy(
                streaming = StreamingTurnState(),
                activeError = classified,
                lastFailedPrompt = userPrompt,
                lastFailedParts = preparedParts
            )
        } finally {
            if (localState.value.streaming.isBusy) {
                localState.value = localState.value.copy(streaming = StreamingTurnState())
            }
        }
    }

    class Factory(
        private val userId: String,
        private val registryRepository: ModelRegistryRepository,
        private val chatHistoryRepository: ChatHistoryRepository,
        private val mediaProcessor: AttachmentMediaProcessor,
        private val chatEngine: GeminiChatEngine,
        private val voiceRecorder: VoiceMessageRecorder,
        private val imageGenerationEngine: GeminiImageGenerationEngine? = null,
        private val galleryRepository: GeneratedMediaGalleryRepository? = null,
        private val videoMusicService: OfficialVideoMusicService? = null,
        private val personalProfileRepository: PersonalProfileRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GeminiPlaygroundViewModel(
                userId = userId,
                registryRepository = registryRepository,
                chatHistoryRepository = chatHistoryRepository,
                mediaProcessor = mediaProcessor,
                chatEngine = chatEngine,
                voiceRecorder = voiceRecorder,
                imageGenerationEngine = imageGenerationEngine,
                galleryRepository = galleryRepository,
                videoMusicService = videoMusicService,
                personalProfileRepository = personalProfileRepository
            ) as T
        }
    }

    companion object {
        private const val TAG = "GeminiPlaygroundVM"
    }
}
