package com.example.ui.audio

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AudioAnalysisEngine
import com.example.data.ai.GeminiLiveEngine
import com.example.data.ai.GeminiTtsEngine
import com.example.data.ai.LiveEngineSnapshot
import com.example.data.ai.LiveSessionConfig
import com.example.data.audio.AudioHistoryRepository
import com.example.data.audio.AudioHistoryState
import com.example.data.audio.AudioPlaybackController
import com.example.data.audio.AudioPlaybackState
import com.example.data.audio.AudioResultExporter
import com.example.data.audio.LiveDiagEvent
import com.example.data.profile.PersonalProfilePromptBuilder
import com.example.data.profile.PersonalProfileRepository
import com.example.data.registry.ModelRegistryRepository
import com.example.data.registry.RegistryState
import com.example.domain.model.AiCategory
import com.example.domain.model.AudioAnalysisTask
import com.example.domain.model.AudioSessionDoc
import com.example.domain.model.AudioSessionType
import com.example.domain.model.AudioWorkspaceTab
import com.example.domain.model.LiveInteractionMode
import com.example.domain.model.LiveLanguageMode
import com.example.domain.model.LiveTranscriptEntry
import com.example.domain.model.Modality
import com.example.domain.model.ModelSpec
import com.example.domain.model.OfficialAudioLanguages
import com.example.domain.model.OfficialVoiceCatalog
import com.example.domain.model.SelectedAudioFile
import com.example.domain.model.TtsGeneratedAudio
import com.example.domain.model.TtsMode
import com.example.domain.model.TtsRequestSpec
import com.example.domain.model.TtsSpeedOption
import com.example.domain.model.TtsStyleOption
import com.example.domain.model.TtsToneOption
import com.example.domain.model.VadSettings
import com.example.domain.model.VoicePreferenceDoc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

sealed interface AudioStudioEvent {
    data class SnackbarMessage(val text: String) : AudioStudioEvent
    data class LaunchShareIntent(val intent: Intent) : AudioStudioEvent
}

data class AudioStudioUiState(
    val activeTab: AudioWorkspaceTab = AudioWorkspaceTab.LIVE,
    // Registry models grouped by Phase 3 role
    val liveModels: List<ModelSpec> = emptyList(),
    val ttsModels: List<ModelSpec> = emptyList(),
    val analysisModels: List<ModelSpec> = emptyList(),

    // Gemini Live state
    val selectedLiveModelId: String = "gemini-3.8-live",
    val selectedLiveVoice: String = OfficialVoiceCatalog.DEFAULT_VOICE_NAME,
    val selectedLiveLanguage: String = "fa-IR",
    val selectedLiveLanguageMode: LiveLanguageMode = LiveLanguageMode.AUTO_PERSIAN_FIRST,
    val selectedLiveInteractionMode: LiveInteractionMode = LiveInteractionMode.FULL_DUPLEX_AEC,
    val vadSettings: VadSettings = VadSettings(),
    val liveSaveAudioToCloud: Boolean = false,
    val isCloudAudioStorageEnabled: Boolean = AudioHistoryRepository.CLOUD_AUDIO_STORAGE_ENABLED,
    val liveSnapshot: LiveEngineSnapshot = LiveEngineSnapshot(),
    val liveDiagnosticEvents: List<LiveDiagEvent> = emptyList(),
    val savingLiveSession: Boolean = false,

    // Audio Studio (10 file processing capabilities)
    val selectedAnalysisModelId: String = "gemini-3.8-flash",
    val selectedAudioFile: SelectedAudioFile? = null,
    val selectedAnalysisTask: AudioAnalysisTask = AudioAnalysisTask.TRANSCRIBE,
    val analysisQuestion: String = "",
    val analysisTargetLanguageCode: String = "en-US",
    val analysisStreaming: Boolean = false,
    val analysisOutputText: String = "",
    val analysisError: String? = null,

    // TTS Studio (single & 2-speaker dialogue)
    val selectedTtsModelId: String = "gemini-3.8-flash-tts",
    val ttsMode: TtsMode = TtsMode.SINGLE_SPEAKER,
    val ttsText: String = "",
    val ttsPrimaryVoice: String = OfficialVoiceCatalog.DEFAULT_VOICE_NAME,
    val ttsSecondaryVoice: String = OfficialVoiceCatalog.DEFAULT_SECONDARY_VOICE_NAME,
    val ttsSpeaker1Name: String = "Host",
    val ttsSpeaker2Name: String = "Guest",
    val ttsLanguageCode: String = "fa-IR",
    val ttsStyle: TtsStyleOption = TtsStyleOption.NATURAL,
    val ttsTone: TtsToneOption = TtsToneOption.BALANCED,
    val ttsSpeed: TtsSpeedOption = TtsSpeedOption.NORMAL,
    val ttsSaveAudioToCloud: Boolean = false,
    val ttsGenerating: Boolean = false,
    val ttsError: String? = null,
    val ttsGeneratedAudio: TtsGeneratedAudio? = null,

    // Voice Library
    val voicePreferences: Map<String, VoicePreferenceDoc> = emptyMap(),
    val voiceFavoritesOnly: Boolean = false,
    val previewingVoiceName: String? = null,

    // Audio History
    val historyState: AudioHistoryState = AudioHistoryState.Loading,
    val historySearchQuery: String = "",
    val historyTypeFilter: AudioSessionType? = null,

    // Shared Audio Playback
    val playbackState: AudioPlaybackState = AudioPlaybackState()
) {
    val defaultVoiceName: String
        get() = voicePreferences.values.firstOrNull { it.defaultVoice }?.voiceName
            ?: OfficialVoiceCatalog.DEFAULT_VOICE_NAME

    val filteredHistory: List<AudioSessionDoc>
        get() {
            val all = (historyState as? AudioHistoryState.Ready)?.sessions.orEmpty()
            val q = historySearchQuery.trim().lowercase()
            return all.filter { item ->
                val matchesType = historyTypeFilter == null || item.parsedType() == historyTypeFilter
                val matchesQuery = q.isEmpty() ||
                    item.title.lowercase().contains(q) ||
                    item.modelId.lowercase().contains(q) ||
                    item.resultText.orEmpty().lowercase().contains(q) ||
                    item.transcriptJson.orEmpty().lowercase().contains(q)
                matchesType && matchesQuery
            }
        }
}

class AudioStudioViewModel(
    private val userId: String,
    private val registryRepository: ModelRegistryRepository,
    private val liveEngine: GeminiLiveEngine,
    private val audioAnalysisEngine: AudioAnalysisEngine,
    private val ttsEngine: GeminiTtsEngine,
    private val historyRepository: AudioHistoryRepository,
    private val exporter: AudioResultExporter,
    private val personalProfileRepository: PersonalProfileRepository? = null
) : ViewModel() {

    private val playbackController = AudioPlaybackController()

    private val _uiState = MutableStateFlow(AudioStudioUiState())
    val uiState: StateFlow<AudioStudioUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<AudioStudioEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<AudioStudioEvent> = _events.asSharedFlow()

    private var analysisJob: Job? = null
    private var ttsJob: Job? = null
    private var previewJob: Job? = null
    private var historyObserveJob: Job? = null
    private var voicesObserveJob: Job? = null

    init {
        observeRegistryModels()
        observeLiveEngine()
        observeHistoryAndVoices()
        observePlaybackProgress()
    }

    private fun observeRegistryModels() {
        viewModelScope.launch {
            registryRepository.state.collect { reg ->
                if (reg is RegistryState.Ready) {
                    val models = reg.snapshot.models
                    val liveList = models.filter { it.category == AiCategory.LIVE }
                    val ttsList = models.filter {
                        it.category == AiCategory.AUDIO && Modality.AUDIO in it.outputModalities
                    }
                    val analysisList = models.filter {
                        Modality.AUDIO in it.inputModalities && Modality.TEXT in it.outputModalities &&
                            (it.category == AiCategory.AUDIO || it.category == AiCategory.GEMINI)
                    }.distinctBy { it.apiModelId }

                    _uiState.update { cur ->
                        val defaultLive = liveList.firstOrNull { it.defaultInCategory }?.apiModelId
                            ?: liveList.firstOrNull()?.apiModelId ?: cur.selectedLiveModelId
                        val defaultTts = ttsList.firstOrNull { it.defaultInCategory }?.apiModelId
                            ?: ttsList.firstOrNull()?.apiModelId ?: cur.selectedTtsModelId
                        val defaultAnalysis = analysisList.firstOrNull { it.apiModelId == "gemini-3.8-flash" }?.apiModelId
                            ?: analysisList.firstOrNull()?.apiModelId ?: cur.selectedAnalysisModelId

                        cur.copy(
                            liveModels = liveList,
                            ttsModels = ttsList,
                            analysisModels = analysisList,
                            selectedLiveModelId = if (liveList.any { it.apiModelId == cur.selectedLiveModelId }) cur.selectedLiveModelId else defaultLive,
                            selectedTtsModelId = if (ttsList.any { it.apiModelId == cur.selectedTtsModelId }) cur.selectedTtsModelId else defaultTts,
                            selectedAnalysisModelId = if (analysisList.any { it.apiModelId == cur.selectedAnalysisModelId }) cur.selectedAnalysisModelId else defaultAnalysis
                        )
                    }
                }
            }
        }
    }

    private fun observeLiveEngine() {
        viewModelScope.launch {
            liveEngine.snapshot.collect { snap ->
                _uiState.update { it.copy(liveSnapshot = snap) }
            }
        }
        viewModelScope.launch {
            liveEngine.diagnosticEvents.collect { events ->
                _uiState.update { it.copy(liveDiagnosticEvents = events) }
            }
        }
    }

    private fun observeHistoryAndVoices() {
        historyObserveJob?.cancel()
        voicesObserveJob?.cancel()
        historyObserveJob = viewModelScope.launch {
            historyRepository.observeAudioSessions(userId).collect { state ->
                _uiState.update { it.copy(historyState = state) }
            }
        }
        voicesObserveJob = viewModelScope.launch {
            historyRepository.observeVoicePreferences(userId).collect { list ->
                val map = list.associateBy { it.voiceName }
                val defaultPref = list.firstOrNull { it.defaultVoice }
                _uiState.update { cur ->
                    cur.copy(
                        voicePreferences = map,
                        selectedLiveVoice = defaultPref?.voiceName ?: cur.selectedLiveVoice,
                        ttsPrimaryVoice = defaultPref?.voiceName ?: cur.ttsPrimaryVoice
                    )
                }
            }
        }
    }

    fun retryHistorySync() {
        _uiState.update { it.copy(historyState = AudioHistoryState.Loading) }
        observeHistoryAndVoices()
    }

    private fun observePlaybackProgress() {
        viewModelScope.launch {
            playbackController.state.collect { pState ->
                _uiState.update { it.copy(playbackState = pState) }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(250L)
                if (_uiState.value.playbackState.playing) {
                    playbackController.pollProgress()
                }
            }
        }
    }

    fun selectTab(tab: AudioWorkspaceTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    /**
     * Deep-links from Model Hub / Model Detail into the exact Phase 3 studio matching the model.
     */
    fun openWithModelFromHub(model: ModelSpec) {
        when {
            model.category == AiCategory.LIVE -> {
                _uiState.update {
                    it.copy(
                        activeTab = AudioWorkspaceTab.LIVE,
                        selectedLiveModelId = model.apiModelId
                    )
                }
            }

            model.category == AiCategory.AUDIO && Modality.AUDIO in model.outputModalities -> {
                _uiState.update {
                    it.copy(
                        activeTab = AudioWorkspaceTab.TTS,
                        selectedTtsModelId = model.apiModelId
                    )
                }
            }

            else -> {
                _uiState.update {
                    it.copy(
                        activeTab = AudioWorkspaceTab.AUDIO_STUDIO,
                        selectedAnalysisModelId = model.apiModelId
                    )
                }
            }
        }
    }

    // ==================== GEMINI LIVE ACTIONS ====================

    fun selectLiveModel(modelId: String) = _uiState.update { it.copy(selectedLiveModelId = modelId) }
    fun selectLiveVoice(voiceName: String) = _uiState.update { it.copy(selectedLiveVoice = voiceName) }
    fun selectLiveLanguage(langCode: String) = _uiState.update { it.copy(selectedLiveLanguage = langCode) }
    fun selectLiveLanguageMode(mode: LiveLanguageMode) = _uiState.update {
        it.copy(
            selectedLiveLanguageMode = mode,
            selectedLiveLanguage = mode.defaultBcp47
        )
    }
    fun selectLiveInteractionMode(mode: LiveInteractionMode) = _uiState.update {
        it.copy(selectedLiveInteractionMode = mode)
    }
    fun exportLiveDiagnosticReport(): String = liveEngine.exportDiagnosticLogReport()
    fun clearLiveDiagnosticLogs() = liveEngine.clearDiagnosticLogs()
    fun setLiveSaveAudioToCloud(enabled: Boolean) = _uiState.update {
        it.copy(liveSaveAudioToCloud = enabled && AudioHistoryRepository.CLOUD_AUDIO_STORAGE_ENABLED)
    }

    fun updateVadSettings(transform: (VadSettings) -> VadSettings) {
        _uiState.update { cur ->
            val updated = transform(cur.vadSettings)
            liveEngine.updateVadSettings(updated)
            cur.copy(vadSettings = updated)
        }
    }

    fun startLiveSession(resume: Boolean = false) {
        playbackController.stop()
        val state = _uiState.value
        val personalContext = personalProfileRepository
            ?.currentCachedBundle(userId)
            ?.let { PersonalProfilePromptBuilder.buildLiveSystemContext(it) }
            .orEmpty()
        viewModelScope.launch {
            liveEngine.startSession(
                config = LiveSessionConfig(
                    modelId = state.selectedLiveModelId,
                    voiceName = state.selectedLiveVoice,
                    languageCode = state.selectedLiveLanguage,
                    systemPrompt = personalContext,
                    vadSettings = state.vadSettings,
                    languageMode = state.selectedLiveLanguageMode,
                    interactionMode = state.selectedLiveInteractionMode
                ),
                resumeExistingTranscript = resume
            )
        }
    }

    fun stopLiveSession() {
        liveEngine.stopHardwareImmediately()
        viewModelScope.launch {
            liveEngine.stopSession()
        }
    }

    fun toggleLiveMute() {
        val next = !_uiState.value.liveSnapshot.muted
        liveEngine.setMuted(next)
    }

    fun interruptLiveModel() {
        liveEngine.interruptModelSpeech()
    }

    fun sendLiveTextPrompt(text: String) {
        viewModelScope.launch {
            liveEngine.sendTextTurn(text)
        }
    }

    fun clearLiveTranscript() {
        liveEngine.clearTranscript()
    }

    fun saveLiveSessionToHistory(successMsg: String) {
        val state = _uiState.value
        val snap = state.liveSnapshot
        if (snap.transcript.isEmpty() && snap.durationSeconds == 0) return

        viewModelScope.launch {
            _uiState.update { it.copy(savingLiveSession = true) }
            val wavBytes = liveEngine.exportRecordedOutputWav()
            val localFile = if (wavBytes != null) {
                runCatching { exporter.saveLocalWav("live_${System.currentTimeMillis()}", wavBytes) }.getOrNull()
            } else null

            val transcriptJson = encodeTranscriptToJson(snap.transcript)
            val plainTranscript = formatTranscriptPlainText(snap.transcript)
            val firstUserText = snap.transcript.firstOrNull()?.text?.take(48)?.ifBlank { null }
            val title = firstUserText ?: "Live Voice · ${state.selectedLiveVoice}"

            val res = historyRepository.saveAudioSession(
                userId = userId,
                sessionType = AudioSessionType.LIVE_VOICE,
                title = title,
                modelId = state.selectedLiveModelId,
                language = state.selectedLiveLanguage,
                durationSeconds = snap.durationSeconds,
                voiceName = state.selectedLiveVoice,
                transcriptJson = transcriptJson,
                resultText = plainTranscript,
                localFilePath = localFile?.absolutePath,
                audioWavBytes = wavBytes,
                saveAudioToCloud = state.liveSaveAudioToCloud
            )
            _uiState.update { it.copy(savingLiveSession = false) }
            res.onSuccess {
                _events.tryEmit(AudioStudioEvent.SnackbarMessage(successMsg))
            }.onFailure { err ->
                _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "Failed to save session"))
            }
        }
    }

    // ==================== AUDIO STUDIO (FILE PROCESSING) ====================

    fun onAudioFilePicked(uri: Uri) {
        viewModelScope.launch {
            audioAnalysisEngine.inspectSelectedAudio(uri)
                .onSuccess { file ->
                    _uiState.update {
                        it.copy(
                            selectedAudioFile = file,
                            analysisError = null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(analysisError = err.localizedMessage ?: "Unsupported audio file")
                    }
                }
        }
    }

    fun selectAnalysisModel(modelId: String) = _uiState.update { it.copy(selectedAnalysisModelId = modelId) }
    fun selectAnalysisTask(task: AudioAnalysisTask) = _uiState.update { it.copy(selectedAnalysisTask = task) }
    fun updateAnalysisQuestion(q: String) = _uiState.update { it.copy(analysisQuestion = q) }
    fun selectAnalysisTargetLanguage(code: String) = _uiState.update { it.copy(analysisTargetLanguageCode = code) }

    fun runAudioAnalysis(isPersianUi: Boolean) {
        val state = _uiState.value
        val file = state.selectedAudioFile ?: return
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    analysisStreaming = true,
                    analysisOutputText = "",
                    analysisError = null
                )
            }
            val targetLang = OfficialAudioLanguages.find(state.analysisTargetLanguageCode).labelEn
            try {
                audioAnalysisEngine.analyzeAudioStream(
                    audioFile = file,
                    modelId = state.selectedAnalysisModelId,
                    task = state.selectedAnalysisTask,
                    userQuestion = state.analysisQuestion,
                    targetLanguageLabel = targetLang,
                    preferPersianOutput = isPersianUi
                ).collect { partial ->
                    _uiState.update { it.copy(analysisOutputText = partial) }
                }
                _uiState.update { it.copy(analysisStreaming = false) }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(analysisStreaming = false) }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        analysisStreaming = false,
                        analysisError = t.localizedMessage ?: "Audio analysis failed"
                    )
                }
            }
        }
    }

    fun stopAudioAnalysis() {
        analysisJob?.cancel()
        analysisJob = null
        _uiState.update { it.copy(analysisStreaming = false) }
    }

    fun saveAnalysisToHistory(taskTitle: String, successMsg: String) {
        val state = _uiState.value
        if (state.analysisOutputText.isBlank()) return
        viewModelScope.launch {
            val fileName = state.selectedAudioFile?.displayName ?: "Audio"
            historyRepository.saveAudioSession(
                userId = userId,
                sessionType = AudioSessionType.AUDIO_ANALYSIS,
                title = "$taskTitle · $fileName",
                modelId = state.selectedAnalysisModelId,
                language = state.analysisTargetLanguageCode,
                durationSeconds = 0,
                resultText = state.analysisOutputText,
                saveAudioToCloud = false
            ).onSuccess {
                _events.tryEmit(AudioStudioEvent.SnackbarMessage(successMsg))
            }.onFailure { err ->
                _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "Failed to save"))
            }
        }
    }

    fun exportTextToUri(uri: Uri, title: String, modelId: String, body: String, asPdf: Boolean, successMsg: String) {
        viewModelScope.launch {
            val bytes = runCatching {
                if (asPdf) exporter.buildPdfBytes(title, modelId, body)
                else exporter.buildTxtBytes(title, modelId, body)
            }.getOrElse { err ->
                _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "Export failed"))
                return@launch
            }
            exporter.writeBytesToUri(uri, bytes)
                .onSuccess { _events.tryEmit(AudioStudioEvent.SnackbarMessage(successMsg)) }
                .onFailure { err -> _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "Write failed")) }
        }
    }

    fun shareTextDocument(title: String, modelId: String, body: String, asPdf: Boolean, chooserTitle: String) {
        viewModelScope.launch {
            runCatching {
                val bytes = if (asPdf) exporter.buildPdfBytes(title, modelId, body)
                else exporter.buildTxtBytes(title, modelId, body)
                val ext = if (asPdf) "pdf" else "txt"
                val mime = if (asPdf) "application/pdf" else "text/plain"
                val intent = exporter.buildShareFileIntent(
                    fileName = "audio_export_${System.currentTimeMillis()}.$ext",
                    mimeType = mime,
                    bytes = bytes,
                    chooserTitle = chooserTitle
                )
                _events.tryEmit(AudioStudioEvent.LaunchShareIntent(intent))
            }.onFailure { err ->
                _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "Share failed"))
            }
        }
    }

    // ==================== TEXT TO SPEECH (TTS STUDIO) ====================

    fun selectTtsModel(modelId: String) = _uiState.update { it.copy(selectedTtsModelId = modelId) }
    fun selectTtsMode(mode: TtsMode) = _uiState.update { it.copy(ttsMode = mode) }
    fun updateTtsText(text: String) = _uiState.update { it.copy(ttsText = text) }
    fun selectTtsPrimaryVoice(voice: String) = _uiState.update { it.copy(ttsPrimaryVoice = voice) }
    fun selectTtsSecondaryVoice(voice: String) = _uiState.update { it.copy(ttsSecondaryVoice = voice) }
    fun updateTtsSpeaker1Name(name: String) = _uiState.update { it.copy(ttsSpeaker1Name = name) }
    fun updateTtsSpeaker2Name(name: String) = _uiState.update { it.copy(ttsSpeaker2Name = name) }
    fun selectTtsLanguage(code: String) = _uiState.update { it.copy(ttsLanguageCode = code) }
    fun selectTtsStyle(style: TtsStyleOption) = _uiState.update { it.copy(ttsStyle = style) }
    fun selectTtsTone(tone: TtsToneOption) = _uiState.update { it.copy(ttsTone = tone) }
    fun selectTtsSpeed(speed: TtsSpeedOption) = _uiState.update { it.copy(ttsSpeed = speed) }
    fun setTtsSaveAudioToCloud(enabled: Boolean) = _uiState.update {
        it.copy(ttsSaveAudioToCloud = enabled && AudioHistoryRepository.CLOUD_AUDIO_STORAGE_ENABLED)
    }

    fun loadSampleDialogueTemplate(isPersian: Boolean) {
        if (isPersian) {
            _uiState.update {
                it.copy(
                    ttsMode = TtsMode.DUAL_DIALOGUE,
                    ttsSpeaker1Name = "مجری",
                    ttsSpeaker2Name = "مهمان",
                    ttsLanguageCode = "fa-IR",
                    ttsText = "مجری: سلام و خوش آمدید به استودیو صوتی AI Studio Mobile!\nمهمان: سلام! خوشحالم که امروز قابلیت دیالوگ دوگوینده جمینای را آزمایش می‌کنیم.\nمجری: بیایید با دو صدای کاملاً مجزا کیفیت طبیعی گفتار را بشنویم."
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    ttsMode = TtsMode.DUAL_DIALOGUE,
                    ttsSpeaker1Name = "Host",
                    ttsSpeaker2Name = "Guest",
                    ttsLanguageCode = "en-US",
                    ttsText = "Host: Welcome back to AI Studio Mobile!\nGuest: Thanks for having me. Multi-speaker Gemini TTS sounds remarkably natural.\nHost: Let's hear how smoothly both voices converse together."
                )
            }
        }
    }

    fun generateTtsAudio(savedSuccessMsg: String) {
        val state = _uiState.value
        if (state.ttsText.isBlank()) return
        ttsJob?.cancel()
        playbackController.stop()

        ttsJob = viewModelScope.launch {
            _uiState.update { it.copy(ttsGenerating = true, ttsError = null) }
            val spec = TtsRequestSpec(
                modelId = state.selectedTtsModelId,
                mode = state.ttsMode,
                text = state.ttsText,
                primaryVoice = state.ttsPrimaryVoice,
                secondaryVoice = state.ttsSecondaryVoice,
                speaker1Name = state.ttsSpeaker1Name,
                speaker2Name = state.ttsSpeaker2Name,
                languageCode = state.ttsLanguageCode,
                style = state.ttsStyle,
                tone = state.ttsTone,
                speed = state.ttsSpeed
            )

            ttsEngine.synthesize(spec)
                .onSuccess { audio ->
                    _uiState.update {
                        it.copy(
                            ttsGenerating = false,
                            ttsGeneratedAudio = audio,
                            ttsError = null
                        )
                    }
                    // Save session metadata to Firestore (+ optional WAV upload to Firebase Storage if enabled)
                    val sessionType = if (state.ttsMode == TtsMode.DUAL_DIALOGUE) {
                        AudioSessionType.TTS_DIALOGUE
                    } else {
                        AudioSessionType.TTS_SINGLE
                    }
                    historyRepository.saveAudioSession(
                        userId = userId,
                        sessionType = sessionType,
                        title = state.ttsText.trim().lineSequence().firstOrNull()?.take(56) ?: "TTS Clip",
                        modelId = state.selectedTtsModelId,
                        language = state.ttsLanguageCode,
                        durationSeconds = audio.durationSeconds,
                        voiceName = state.ttsPrimaryVoice,
                        secondaryVoiceName = if (state.ttsMode == TtsMode.DUAL_DIALOGUE) state.ttsSecondaryVoice else null,
                        resultText = state.ttsText.trim(),
                        localFilePath = audio.localFilePath,
                        audioWavBytes = audio.wavBytes,
                        saveAudioToCloud = state.ttsSaveAudioToCloud
                    ).onSuccess {
                        _events.tryEmit(AudioStudioEvent.SnackbarMessage(savedSuccessMsg))
                    }
                    // Auto-play the generated WAV clip immediately
                    playbackController.playFile("tts_latest", audio.localFilePath)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            ttsGenerating = false,
                            ttsError = err.localizedMessage ?: "TTS synthesis failed"
                        )
                    }
                }
        }
    }

    fun exportTtsWavToUri(uri: Uri, successMsg: String) {
        val wavBytes = _uiState.value.ttsGeneratedAudio?.wavBytes ?: return
        viewModelScope.launch {
            exporter.writeBytesToUri(uri, wavBytes)
                .onSuccess { _events.tryEmit(AudioStudioEvent.SnackbarMessage(successMsg)) }
                .onFailure { err -> _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "WAV export failed")) }
        }
    }

    fun shareTtsWav(chooserTitle: String) {
        val wavBytes = _uiState.value.ttsGeneratedAudio?.wavBytes ?: return
        viewModelScope.launch {
            runCatching {
                val intent = exporter.buildShareFileIntent(
                    fileName = "gemini_tts_${System.currentTimeMillis()}.wav",
                    mimeType = "audio/wav",
                    bytes = wavBytes,
                    chooserTitle = chooserTitle
                )
                _events.tryEmit(AudioStudioEvent.LaunchShareIntent(intent))
            }.onFailure { err ->
                _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "Share failed"))
            }
        }
    }

    // ==================== VOICE LIBRARY ====================

    fun toggleVoiceFavoritesFilter() {
        _uiState.update { it.copy(voiceFavoritesOnly = !it.voiceFavoritesOnly) }
    }

    fun toggleFavoriteVoice(voiceName: String) {
        val existing = _uiState.value.voicePreferences[voiceName]
        val nextFav = !(existing?.favorite ?: false)
        viewModelScope.launch {
            historyRepository.setVoicePreference(
                userId = userId,
                voiceName = voiceName,
                favorite = nextFav,
                defaultVoice = existing?.defaultVoice ?: false,
                preferredLanguage = existing?.preferredLanguage ?: _uiState.value.selectedLiveLanguage,
                speechStyle = existing?.speechStyle
            ).onFailure { err ->
                _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "Could not update voice"))
            }
        }
    }

    fun setDefaultVoice(voiceName: String) {
        val existing = _uiState.value.voicePreferences[voiceName]
        _uiState.update {
            it.copy(
                selectedLiveVoice = voiceName,
                ttsPrimaryVoice = voiceName
            )
        }
        viewModelScope.launch {
            historyRepository.setVoicePreference(
                userId = userId,
                voiceName = voiceName,
                favorite = existing?.favorite ?: true,
                defaultVoice = true,
                preferredLanguage = _uiState.value.selectedLiveLanguage,
                speechStyle = existing?.speechStyle
            )
        }
    }

    /**
     * Synthesizes a real short voice sample via official Gemini TTS API and plays it.
     */
    fun previewOfficialVoice(voiceName: String, isPersian: Boolean) {
        previewJob?.cancel()
        playbackController.stop()
        previewJob = viewModelScope.launch {
            _uiState.update { it.copy(previewingVoiceName = voiceName) }
            val sampleText = if (isPersian) {
                "سلام! من $voiceName هستم، یکی از صداهای رسمی هوش مصنوعی گوگل جمینای."
            } else {
                "Hello! I am $voiceName, an official Google Gemini studio voice."
            }
            val spec = TtsRequestSpec(
                modelId = _uiState.value.selectedTtsModelId,
                mode = TtsMode.SINGLE_SPEAKER,
                text = sampleText,
                primaryVoice = voiceName,
                languageCode = if (isPersian) "fa-IR" else "en-US",
                style = TtsStyleOption.NATURAL,
                tone = TtsToneOption.WARM,
                speed = TtsSpeedOption.NORMAL
            )
            ttsEngine.synthesize(spec, sessionId = "preview_${voiceName.lowercase()}")
                .onSuccess { audio ->
                    _uiState.update { it.copy(previewingVoiceName = null) }
                    playbackController.playFile("voice_preview_$voiceName", audio.localFilePath)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(previewingVoiceName = null) }
                    _events.tryEmit(
                        AudioStudioEvent.SnackbarMessage(
                            err.localizedMessage ?: "Voice preview failed"
                        )
                    )
                }
        }
    }

    // ==================== PLAYBACK & AUDIO HISTORY ====================

    fun togglePlayback(sourceId: String, localFilePath: String?, downloadUrl: String?) {
        val pState = _uiState.value.playbackState
        if (pState.activeSourceId == sourceId) {
            playbackController.togglePlayPause()
            return
        }
        viewModelScope.launch {
            when {
                !localFilePath.isNullOrBlank() && java.io.File(localFilePath).exists() ->
                    playbackController.playFile(sourceId, localFilePath)

                !downloadUrl.isNullOrBlank() ->
                    playbackController.playUrl(sourceId, downloadUrl)

                else ->
                    _events.tryEmit(AudioStudioEvent.SnackbarMessage("Audio file is not available for playback."))
            }
        }
    }

    fun seekPlayback(positionMs: Int) = playbackController.seekTo(positionMs)

    fun updateHistorySearch(query: String) = _uiState.update { it.copy(historySearchQuery = query) }
    fun selectHistoryTypeFilter(type: AudioSessionType?) = _uiState.update { it.copy(historyTypeFilter = type) }

    fun renameHistorySession(sessionId: String, newTitle: String) {
        viewModelScope.launch {
            historyRepository.renameAudioSession(userId, sessionId, newTitle)
                .onFailure { err ->
                    _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "Rename failed"))
                }
        }
    }

    fun deleteHistorySession(session: AudioSessionDoc) {
        if (_uiState.value.playbackState.activeSourceId == session.id) {
            playbackController.stop()
        }
        viewModelScope.launch {
            historyRepository.deleteAudioSession(userId, session, exporter)
                .onFailure { err ->
                    _events.tryEmit(AudioStudioEvent.SnackbarMessage(err.localizedMessage ?: "Delete failed"))
                }
        }
    }

    private fun encodeTranscriptToJson(entries: List<LiveTranscriptEntry>): String {
        val arr = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
            obj.put("id", entry.id)
            obj.put("speaker", entry.speaker.name)
            obj.put("text", entry.text)
            obj.put("timestampMillis", entry.timestampMillis)
            obj.put("finalized", entry.finalized)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun formatTranscriptPlainText(entries: List<LiveTranscriptEntry>): String =
        entries.joinToString("\n\n") { entry ->
            val label = when (entry.speaker) {
                com.example.domain.model.LiveTranscriptSpeaker.USER -> "User"
                com.example.domain.model.LiveTranscriptSpeaker.MODEL -> "Gemini"
                com.example.domain.model.LiveTranscriptSpeaker.SYSTEM -> "System"
            }
            "$label: ${entry.text}"
        }

    override fun onCleared() {
        super.onCleared()
        historyObserveJob?.cancel()
        voicesObserveJob?.cancel()
        analysisJob?.cancel()
        ttsJob?.cancel()
        previewJob?.cancel()
        liveEngine.release()
        playbackController.stop()
    }

    class Factory(
        private val userId: String,
        private val registryRepository: ModelRegistryRepository,
        private val liveEngine: GeminiLiveEngine,
        private val audioAnalysisEngine: AudioAnalysisEngine,
        private val ttsEngine: GeminiTtsEngine,
        private val historyRepository: AudioHistoryRepository,
        private val exporter: AudioResultExporter,
        private val personalProfileRepository: PersonalProfileRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AudioStudioViewModel(
                userId = userId,
                registryRepository = registryRepository,
                liveEngine = liveEngine,
                audioAnalysisEngine = audioAnalysisEngine,
                ttsEngine = ttsEngine,
                historyRepository = historyRepository,
                exporter = exporter,
                personalProfileRepository = personalProfileRepository
            ) as T
        }
    }
}
