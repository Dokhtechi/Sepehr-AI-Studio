package com.example.data.ai

import android.content.Context
import android.util.Log
import com.example.data.audio.LiveAudioHardware
import com.example.data.audio.LiveDiagEvent
import com.example.data.audio.LiveDiagEventType
import com.example.data.audio.LiveDiagnosticLogger
import com.example.data.audio.LiveTurnCoordinator
import com.example.data.audio.PcmWavCodec
import com.example.data.audio.VoiceActivityDetector
import com.example.data.telemetry.ApiUsageMonitor
import com.example.domain.contract.ClientQuotaGuard
import com.example.domain.contract.QuotaDecision
import com.example.domain.model.LiveConnectionState
import com.example.domain.model.LiveInteractionMode
import com.example.domain.model.LiveLanguageMode
import com.example.domain.model.LiveTranscriptEntry
import com.example.domain.model.LiveTranscriptSpeaker
import com.example.domain.model.OfficialAudioLanguages
import com.example.domain.model.VadSettings
import com.example.domain.model.VadState
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ActivityDetectionConfig
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveServerGoAway
import com.google.firebase.ai.type.LiveServerSetupComplete
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.LiveSessionResumptionUpdate
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.RealtimeInputConfig
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SessionResumptionConfig
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

data class LiveSessionConfig(
    val modelId: String,
    val voiceName: String,
    val languageCode: String,
    val vadSettings: VadSettings,
    val systemPrompt: String = "",
    val languageMode: LiveLanguageMode = LiveLanguageMode.AUTO_PERSIAN_FIRST,
    val interactionMode: LiveInteractionMode = LiveInteractionMode.FULL_DUPLEX_AEC
)

data class LiveEngineSnapshot(
    val connectionState: LiveConnectionState = LiveConnectionState.DISCONNECTED,
    val vadState: VadState = VadState.SILENCE,
    val muted: Boolean = false,
    val modelSpeaking: Boolean = false,
    val micTransmissionPausedForModel: Boolean = false,
    val durationSeconds: Int = 0,
    val inputLevel: Float = 0f,
    val outputLevel: Float = 0f,
    val inputWaveBars: List<Float> = List(24) { 0.05f },
    val outputWaveBars: List<Float> = List(24) { 0.05f },
    val transcript: List<LiveTranscriptEntry> = emptyList(),
    val errorMessage: String? = null,
    val serverNotice: String? = null,
    val resumptionHandle: String? = null,
    val activeModelId: String = "",
    val interactionMode: LiveInteractionMode = LiveInteractionMode.FULL_DUPLEX_AEC,
    val activeSessionId: String = "",
    val audioModeLabel: String = "NORMAL",
    val aecActive: Boolean = false
)

/**
 * Real bidirectional Gemini Live voice engine backed by Firebase AI Logic (`Firebase.ai.liveModel`).
 *
 * Phase 3.6 Root-Cause Fixes:
 * 1. Hardware AEC Audio Pipeline (`LiveAudioHardware`): enters `AudioManager.MODE_IN_COMMUNICATION`,
 *    opens `AudioRecord` with `VOICE_COMMUNICATION`, and routes `AudioTrack` with `USAGE_VOICE_COMMUNICATION`
 *    so Android HAL actually cancels loudspeaker echo instead of feeding Gemini's voice back into the mic.
 * 2. Eliminated Split-Brain Barge-In: removed local RMS auto-barge-in that previously flushed `AudioTrack`
 *    behind the server's back. Server-side `ActivityHandling.INTERRUPT` is now the single automatic
 *    barge-in authority in `FULL_DUPLEX_AEC`; manual Interrupt button explicitly notifies the server.
 * 3. Fixed `LiveTurnCoordinator` `isWritingChunk` race condition + 280ms post-drain acoustic tail guard.
 * 4. Added `sessionMutex` + initial `SessionResumptionConfig()` so sessions cannot overlap and receive
 *    resumption handles from Turn 1.
 * 5. Added two independent diagnostic modes (`HALF_DUPLEX_NO_BARGE_IN` and `SERVER_NO_INTERRUPT`) and a
 *    millisecond-precision, privacy-safe `LiveDiagnosticLogger` covering all 22 required Live events.
 */
@OptIn(PublicPreviewAPI::class)
class GeminiLiveEngine(
    context: Context? = null,
    private val quotaGuard: ClientQuotaGuard,
    private val usageMonitor: ApiUsageMonitor? = null
) {
    private val hardware = LiveAudioHardware(context = context)
    private val vad = VoiceActivityDetector()
    private val turnCoordinator = LiveTurnCoordinator(tailDrainDelayMs = POST_DRAIN_ACOUSTIC_TAIL_MS)
    private val diagnosticLogger = LiveDiagnosticLogger()

    private val vadSettingsRef = AtomicReference(VadSettings())
    private val interactionModeRef = AtomicReference(LiveInteractionMode.FULL_DUPLEX_AEC)
    private val mutedRef = AtomicBoolean(false)
    private val modelSpeakingRef = AtomicBoolean(false)
    private val manualInterruptIgnoreUntilMs = AtomicLong(0L)
    private val sessionSequence = AtomicInteger(0)
    private val coroutineSequence = AtomicInteger(0)

    private val sessionMutex = Mutex()
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var liveSession: LiveSession? = null
    private var captureJob: Job? = null
    private var receiveJob: Job? = null
    private var timerJob: Job? = null
    @Volatile
    private var currentSessionId: String = ""

    // Bounded PCM buffer of model voice output (up to ~60s @ 24kHz) for session replay/export
    private val recordedOutputPcm = ByteArrayOutputStream()
    private val pcmBufferLock = Any()

    private val _snapshot = MutableStateFlow(LiveEngineSnapshot())
    val snapshot: StateFlow<LiveEngineSnapshot> = _snapshot.asStateFlow()

    val diagnosticEvents: StateFlow<List<LiveDiagEvent>> = diagnosticLogger.events

    fun exportDiagnosticLogReport(): String = diagnosticLogger.formatReport()

    fun clearDiagnosticLogs() = diagnosticLogger.clear()

    fun updateVadSettings(settings: VadSettings) {
        vadSettingsRef.set(settings)
    }

    /**
     * Toggles microphone mute WITHOUT disconnecting the session, recreating receive loops,
     * or clearing conversation history.
     */
    fun setMuted(muted: Boolean) {
        mutedRef.set(muted)
        _snapshot.update {
            it.copy(
                muted = muted,
                inputLevel = if (muted) 0f else it.inputLevel,
                vadState = if (muted) VadState.SILENCE else it.vadState
            )
        }
        logDiag(
            eventType = LiveDiagEventType.MIC_AUDIO_LEVEL,
            coroutineId = "ui-mute",
            reason = if (muted) "mic_muted_by_user_session_preserved" else "mic_unmuted_by_user_session_preserved"
        )
    }

    /**
     * Manual Interrupt AI button handler.
     * In `SERVER_NO_INTERRUPT` mode, local barge-in is intentionally disabled so Stage 5 testing
     * stays strictly isolated. In other modes, flushes queued audio immediately, suppresses stale
     * in-flight tail packets for up to 800ms, and sends `sendStartActivityRealtime()` to the server
     * while preserving the active LiveSession and conversation transcript.
     */
    fun interruptModelSpeech() {
        val mode = interactionModeRef.get()
        if (mode == LiveInteractionMode.SERVER_NO_INTERRUPT) {
            logDiag(
                eventType = LiveDiagEventType.LOCAL_BARGE_IN,
                coroutineId = "ui-interrupt",
                reason = "ignored_because_SERVER_NO_INTERRUPT_mode_active"
            )
            return
        }
        manualInterruptIgnoreUntilMs.set(System.currentTimeMillis() + MANUAL_INTERRUPT_STALE_PACKET_GUARD_MS)
        logDiag(
            eventType = LiveDiagEventType.LOCAL_BARGE_IN,
            coroutineId = "ui-interrupt",
            reason = "manual_user_interrupt_button"
        )
        val dropped = turnCoordinator.onInterrupted {
            hardware.interruptOutputPlayback(
                onStopped = {
                    logDiag(
                        eventType = LiveDiagEventType.AUDIO_TRACK_STOPPED,
                        coroutineId = "ui-interrupt",
                        reason = "manual_local_barge_in_flush"
                    )
                },
                onRestarted = {
                    logDiag(
                        eventType = LiveDiagEventType.AUDIO_TRACK_RESTARTED,
                        coroutineId = "ui-interrupt",
                        reason = "ready_for_next_turn_after_manual_barge_in"
                    )
                }
            )
        }
        logDiag(
            eventType = LiveDiagEventType.AUDIO_QUEUE_CLEARED,
            coroutineId = "ui-interrupt",
            reason = "manual_local_barge_in droppedChunks=$dropped"
        )
        modelSpeakingRef.set(false)
        finalizeOpenTurns()
        _snapshot.update {
            it.copy(
                modelSpeaking = false,
                micTransmissionPausedForModel = false,
                outputLevel = 0f
            )
        }
        val session = liveSession ?: return
        engineScope.launch {
            runCatching {
                session.sendStartActivityRealtime()
            }.onFailure { t ->
                logDiag(
                    eventType = LiveDiagEventType.EXCEPTION,
                    coroutineId = "ui-interrupt-send",
                    reason = "sendStartActivityRealtime_failed:${t.javaClass.simpleName}"
                )
            }
        }
    }

    suspend fun startSession(
        config: LiveSessionConfig,
        resumeExistingTranscript: Boolean = false
    ) = sessionMutex.withLock {
        val quota = quotaGuard.tryAcquire()
        if (quota is QuotaDecision.Throttled) {
            _snapshot.update {
                it.copy(
                    connectionState = LiveConnectionState.ERROR,
                    errorMessage = "Rate limit reached. Please wait ${quota.retryAfterMs / 1000}s before starting a new Live session."
                )
            }
            return@withLock
        }

        val previousTranscript = if (resumeExistingTranscript) _snapshot.value.transcript else emptyList()
        val previousHandle = if (resumeExistingTranscript) _snapshot.value.resumptionHandle else null
        val hadPreviousSession = currentSessionId.isNotBlank()

        stopSessionInternal(resetTranscript = false, reason = "starting_new_or_resumed_session")

        val newSessionId = "s${sessionSequence.incrementAndGet()}-${UUID.randomUUID().toString().take(4)}"
        currentSessionId = newSessionId
        vadSettingsRef.set(config.vadSettings)
        interactionModeRef.set(config.interactionMode)
        vad.reset()
        mutedRef.set(false)
        modelSpeakingRef.set(false)
        manualInterruptIgnoreUntilMs.set(0L)
        synchronized(pcmBufferLock) {
            recordedOutputPcm.reset()
        }

        _snapshot.value = LiveEngineSnapshot(
            connectionState = if (resumeExistingTranscript) LiveConnectionState.RECONNECTING else LiveConnectionState.CONNECTING,
            transcript = previousTranscript,
            resumptionHandle = previousHandle,
            activeModelId = config.modelId,
            interactionMode = config.interactionMode,
            activeSessionId = newSessionId
        )

        if (hadPreviousSession && previousHandle.isNullOrBlank()) {
            logDiag(
                eventType = LiveDiagEventType.SESSION_RECREATED,
                coroutineId = "startSession",
                reason = "new_session_without_resumption_handle mode=${config.interactionMode.name}"
            )
        }

        try {
            val instructionText = buildLiveSystemInstruction(
                languageMode = config.languageMode,
                languageCode = config.languageCode,
                extraSystemPrompt = config.systemPrompt
            )

            val startSensitivity = if (config.vadSettings.highServerSensitivity()) {
                ActivityDetectionConfig.Sensitivity.HIGH
            } else {
                ActivityDetectionConfig.Sensitivity.LOW
            }

            val activityHandling = resolveServerActivityHandling(
                interactionMode = config.interactionMode,
                vadSettings = config.vadSettings
            )

            val realtimeConfig = RealtimeInputConfig.builder()
                .setAutomaticActivityDetection(
                    ActivityDetectionConfig.builder()
                        .setStartSensitivity(startSensitivity)
                        .setEndSensitivity(ActivityDetectionConfig.Sensitivity.LOW)
                        .setPrefixPaddingMs(PERSIAN_PREFIX_PADDING_MS)
                        .setSilenceDurationMs(config.vadSettings.silenceHangoverMs.toInt().coerceIn(800, 3000))
                        .build()
                )
                .setActivityHandling(activityHandling)
                .build()

            val generationConfig = liveGenerationConfig {
                responseModality = ResponseModality.AUDIO
                speechConfig = SpeechConfig(
                    voice = Voice(config.voiceName)
                )
                inputAudioTranscription = AudioTranscriptionConfig()
                outputAudioTranscription = AudioTranscriptionConfig()
                realtimeInputConfig = realtimeConfig
            }

            usageMonitor?.recordRequest(modelId = config.modelId, usedGoogleSearch = false)
            val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                modelName = config.modelId,
                generationConfig = generationConfig,
                systemInstruction = content { text(instructionText) }
            )

            // Always pass SessionResumptionConfig so server emits resumption handles from Turn 1,
            // and resumes prior context seamlessly when previousHandle is available.
            val resumptionConfig = if (!previousHandle.isNullOrBlank()) {
                SessionResumptionConfig(previousHandle)
            } else {
                SessionResumptionConfig()
            }

            val session = withTimeout(CONNECT_TIMEOUT_MS) {
                liveModel.connect(resumptionConfig)
            }
            liveSession = session

            if (resumeExistingTranscript) {
                logDiag(
                    eventType = LiveDiagEventType.SESSION_RECONNECTED,
                    coroutineId = "startSession",
                    reason = "reconnected_with_handle=${!previousHandle.isNullOrBlank()} model=${config.modelId}"
                )
                if (!previousHandle.isNullOrBlank()) {
                    logDiag(
                        eventType = LiveDiagEventType.SESSION_RESUMED,
                        coroutineId = "startSession",
                        reason = "resumed_existing_session_handle_without_resending_prompt"
                    )
                }
            }

            val playbackStarted = hardware.startOutputPlayback(PcmWavCodec.LIVE_OUTPUT_SAMPLE_RATE)
            val micStarted = hardware.startInputCapture()
            if (!micStarted || !playbackStarted) {
                logDiag(
                    eventType = LiveDiagEventType.EXCEPTION,
                    coroutineId = "startSession",
                    reason = "hardware_init_failed micStarted=$micStarted playbackStarted=$playbackStarted"
                )
                stopSessionInternal(resetTranscript = false, reason = "hardware_init_failed")
                _snapshot.update {
                    it.copy(
                        connectionState = LiveConnectionState.ERROR,
                        errorMessage = if (!micStarted) {
                            "Microphone initialization failed. Check RECORD_AUDIO permission and ensure no other app holds the mic."
                        } else {
                            "Audio playback initialization failed on this device."
                        }
                    )
                }
                return@withLock
            }

            _snapshot.update {
                it.copy(
                    connectionState = LiveConnectionState.CONNECTED,
                    errorMessage = null,
                    audioModeLabel = hardware.audioModeLabel,
                    aecActive = hardware.isAecActive
                )
            }

            val playbackCoroutineId = "play-${coroutineSequence.incrementAndGet()}"
            // Dedicated non-blocking ordered playback queue draining seamlessly into single AudioTrack
            turnCoordinator.startPlaybackLoop(
                scope = engineScope,
                writePcm = { pcmBytes ->
                    hardware.writeOutputPcm(pcmBytes)
                },
                onChunkPlaying = { pcmBytes ->
                    modelSpeakingRef.set(true)
                    val rms = PcmWavCodec.computeNormalizedRms(pcmBytes)
                    pushOutputWave(rms, speaking = true)
                },
                onTurnPlaybackCompleted = {
                    modelSpeakingRef.set(false)
                    finalizeOpenTurns()
                    pushOutputWave(0f, speaking = false)
                    _snapshot.update { it.copy(micTransmissionPausedForModel = false) }
                    logDiag(
                        eventType = LiveDiagEventType.TURN_COMPLETE,
                        coroutineId = playbackCoroutineId,
                        reason = "audio_queue_fully_drained_plus_tail_guard_${POST_DRAIN_ACOUSTIC_TAIL_MS}ms"
                    )
                },
                onPlaybackException = { err ->
                    logDiag(
                        eventType = LiveDiagEventType.EXCEPTION,
                        coroutineId = playbackCoroutineId,
                        reason = "playback_loop_error:${err.javaClass.simpleName}:${err.message.orEmpty()}"
                    )
                }
            )

            startDurationTimer()
            startReceiveLoop(session)
            startMicrophoneLoop(session)
        } catch (ce: CancellationException) {
            stopSessionInternal(resetTranscript = false, reason = "start_session_cancelled")
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Gemini Live connection error", t)
            logDiag(
                eventType = LiveDiagEventType.EXCEPTION,
                coroutineId = "startSession",
                reason = "connect_failed:${t.javaClass.simpleName}:${t.message.orEmpty()}"
            )
            stopSessionInternal(resetTranscript = false, reason = "connect_exception")
            val classified = GeminiErrorClassifier.classify(
                throwable = t,
                activeModelId = config.modelId,
                availableFallbackModelIds = listOf("gemini-3.8-live", "gemini-4-live"),
                usedGoogleSearch = false
            )
            usageMonitor?.recordError(classified.category, classified.technicalDetail)
            _snapshot.update {
                it.copy(
                    connectionState = LiveConnectionState.ERROR,
                    errorMessage = classified.technicalDetail
                )
            }
        }
    }

    /**
     * Allows sending a typed follow-up text prompt inside the active continuous Live session.
     */
    suspend fun sendTextTurn(prompt: String) {
        val trimmed = prompt.trim()
        val session = liveSession ?: return
        if (trimmed.isEmpty()) return
        appendOrUpdateTranscript(
            speaker = LiveTranscriptSpeaker.USER,
            deltaText = trimmed,
            finalized = true,
            replaceTurn = true
        )
        runCatching {
            session.send(trimmed)
        }.onFailure { t ->
            logDiag(
                eventType = LiveDiagEventType.EXCEPTION,
                coroutineId = "sendTextTurn",
                reason = "send_text_failed:${t.javaClass.simpleName}"
            )
            _snapshot.update { it.copy(errorMessage = t.localizedMessage ?: "Failed to send message") }
        }
    }

    /**
     * Returns recorded model audio from this Live session wrapped as WAV bytes (if any audio arrived).
     */
    fun exportRecordedOutputWav(): ByteArray? {
        val pcm = synchronized(pcmBufferLock) {
            if (recordedOutputPcm.size() == 0) return null
            recordedOutputPcm.toByteArray()
        }
        return PcmWavCodec.encodePcm16ToWav(pcm, PcmWavCodec.LIVE_OUTPUT_SAMPLE_RATE, 1)
    }

    suspend fun stopSession() = sessionMutex.withLock {
        stopSessionInternal(resetTranscript = false, reason = "user_or_lifecycle_stop")
        _snapshot.update {
            it.copy(
                connectionState = LiveConnectionState.DISCONNECTED,
                vadState = VadState.SILENCE,
                modelSpeaking = false,
                micTransmissionPausedForModel = false,
                inputLevel = 0f,
                outputLevel = 0f,
                audioModeLabel = hardware.audioModeLabel,
                aecActive = false
            )
        }
    }

    fun clearTranscript() {
        _snapshot.update { it.copy(transcript = emptyList(), errorMessage = null, serverNotice = null) }
    }

    /**
     * Synchronously stops microphone capture and speaker playback on the calling thread.
     * Used on lifecycle ON_STOP / navigation leave to guarantee zero lingering mic capture.
     */
    fun stopHardwareImmediately() {
        captureJob?.cancel()
        captureJob = null
        timerJob?.cancel()
        timerJob = null
        turnCoordinator.stop()
        hardware.releaseAll()
        modelSpeakingRef.set(false)
    }

    fun release() {
        stopHardwareImmediately()
        synchronized(pcmBufferLock) {
            recordedOutputPcm.reset()
        }
        _snapshot.value = LiveEngineSnapshot()
        engineScope.launch {
            sessionMutex.withLock {
                stopSessionInternal(resetTranscript = true, reason = "engine_released")
            }
        }
    }

    private fun startDurationTimer() {
        timerJob?.cancel()
        timerJob = engineScope.launch {
            while (isActive) {
                delay(1000L)
                _snapshot.update { it.copy(durationSeconds = it.durationSeconds + 1) }
            }
        }
    }

    private fun startMicrophoneLoop(session: LiveSession) {
        captureJob?.cancel()
        val micCoroutineId = "mic-${coroutineSequence.incrementAndGet()}"
        captureJob = engineScope.launch {
            val frameBuffer = ByteArray(hardware.inputFrameByteSize)
            var lastLevelLogMs = 0L
            var lastSentLogMs = 0L
            var framesSentSinceLastLog = 0
            var wasPausedForModel = false

            logDiag(
                eventType = LiveDiagEventType.MIC_START,
                coroutineId = micCoroutineId,
                reason = "source=${hardware.activeAudioSourceName} audioMode=${hardware.audioModeLabel} aec=${hardware.isAecActive} mode=${interactionModeRef.get().name}"
            )

            while (isActive && !session.isClosed()) {
                val readBytes = hardware.readInputFrame(frameBuffer)
                if (readBytes <= 0) {
                    delay(15L)
                    continue
                }

                val isMuted = mutedRef.get()
                if (isMuted) {
                    pushInputWave(0f, VadState.SILENCE)
                    continue
                }

                val mode = interactionModeRef.get()
                val playbackActive = turnCoordinator.isPlaybackActive
                val modelSpeaking = modelSpeakingRef.get()
                val canSendToServer = shouldSendMicFrameToServer(
                    muted = false,
                    interactionMode = mode,
                    modelSpeaking = modelSpeaking,
                    playbackActive = playbackActive
                )

                // Stage 4: HALF_DUPLEX_NO_BARGE_IN temporarily pauses mic transmission while the model
                // is speaking or draining its AudioTrack queue, then resumes automatically on completion.
                if (!canSendToServer) {
                    if (!wasPausedForModel) {
                        wasPausedForModel = true
                        _snapshot.update { it.copy(micTransmissionPausedForModel = true) }
                        logDiag(
                            eventType = LiveDiagEventType.MIC_AUDIO_SENT,
                            coroutineId = micCoroutineId,
                            reason = "half_duplex_mic_tx_paused_while_model_speaking_or_draining"
                        )
                    }
                    pushInputWave(0f, VadState.SILENCE)
                    continue
                } else if (wasPausedForModel) {
                    wasPausedForModel = false
                    _snapshot.update { it.copy(micTransmissionPausedForModel = false) }
                    logDiag(
                        eventType = LiveDiagEventType.MIC_AUDIO_SENT,
                        coroutineId = micCoroutineId,
                        reason = "half_duplex_mic_tx_resumed_after_full_turn_drain"
                    )
                }

                // Exact Little-Endian 16-bit PCM mono frame (16 kHz) with zero corruption or truncation
                val chunk = frameBuffer.copyOf(readBytes)
                val settings = vadSettingsRef.get()
                val decision = vad.processFrame(
                    pcmFrame = chunk,
                    frameDurationMs = LiveAudioHardware.FRAME_DURATION_MS.toLong(),
                    settings = settings
                )
                pushInputWave(decision.amplitude, decision.state)

                val nowMs = System.currentTimeMillis()
                if (decision.speechStartedNow) {
                    logDiag(
                        eventType = LiveDiagEventType.SPEECH_ACTIVITY_START,
                        coroutineId = micCoroutineId,
                        reason = "local_vad_onset rms=${formatRms(decision.amplitude)}"
                    )
                }
                if (decision.speechEndedNow) {
                    logDiag(
                        eventType = LiveDiagEventType.SPEECH_ACTIVITY_END,
                        coroutineId = micCoroutineId,
                        reason = "local_vad_hangover_elapsed_${settings.silenceHangoverMs}ms"
                    )
                }
                if (nowMs - lastLevelLogMs >= DIAG_MIC_THROTTLE_MS) {
                    lastLevelLogMs = nowMs
                    logDiag(
                        eventType = LiveDiagEventType.MIC_AUDIO_LEVEL,
                        coroutineId = micCoroutineId,
                        reason = "rms=${formatRms(decision.amplitude)} vad=${decision.state.name} aec=${hardware.isAecActive}"
                    )
                }

                // Note: Automatic local RMS barge-in has been intentionally removed (Phase 3.6 Root Cause #2 fix)
                // to eliminate split-brain audio flushes behind the server's back. Server-side ActivityHandling
                // is the single authoritative automatic barge-in trigger when in FULL_DUPLEX_AEC mode.
                try {
                    session.sendAudioRealtime(InlineData(chunk, INPUT_PCM_MIME))
                    framesSentSinceLastLog++
                    if (nowMs - lastSentLogMs >= DIAG_MIC_THROTTLE_MS) {
                        val batchCount = framesSentSinceLastLog
                        framesSentSinceLastLog = 0
                        lastSentLogMs = nowMs
                        logDiag(
                            eventType = LiveDiagEventType.MIC_AUDIO_SENT,
                            coroutineId = micCoroutineId,
                            reason = "frames=$batchCount bytesPerFrame=$readBytes mode=${mode.name}"
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(TAG, "Error streaming mic frame", t)
                    logDiag(
                        eventType = LiveDiagEventType.EXCEPTION,
                        coroutineId = micCoroutineId,
                        reason = "mic_send_error:${t.javaClass.simpleName}:${t.message.orEmpty()}"
                    )
                    if (session.isClosed()) break
                }
            }
        }
    }

    private fun startReceiveLoop(session: LiveSession) {
        receiveJob?.cancel()
        val rxCoroutineId = "rx-${coroutineSequence.incrementAndGet()}"
        receiveJob = engineScope.launch {
            try {
                session.receive().collect { message ->
                    when (message) {
                        is LiveServerSetupComplete -> {
                            _snapshot.update {
                                it.copy(connectionState = LiveConnectionState.CONNECTED)
                            }
                        }

                        is LiveServerContent -> {
                            // 1. Server-confirmed barge-in interruption: single authoritative auto-barge-in source
                            if (message.interrupted) {
                                manualInterruptIgnoreUntilMs.set(0L)
                                logDiag(
                                    eventType = LiveDiagEventType.INTERRUPTED,
                                    coroutineId = rxCoroutineId,
                                    reason = "server_content_interrupted_true"
                                )
                                logDiag(
                                    eventType = LiveDiagEventType.SERVER_BARGE_IN,
                                    coroutineId = rxCoroutineId,
                                    reason = "server_cancelled_model_turn_due_to_detected_user_speech"
                                )
                                val dropped = turnCoordinator.onInterrupted {
                                    hardware.interruptOutputPlayback(
                                        onStopped = {
                                            logDiag(
                                                eventType = LiveDiagEventType.AUDIO_TRACK_STOPPED,
                                                coroutineId = rxCoroutineId,
                                                reason = "server_barge_in_flush"
                                            )
                                        },
                                        onRestarted = {
                                            logDiag(
                                                eventType = LiveDiagEventType.AUDIO_TRACK_RESTARTED,
                                                coroutineId = rxCoroutineId,
                                                reason = "ready_for_next_turn_after_server_barge_in"
                                            )
                                        }
                                    )
                                }
                                logDiag(
                                    eventType = LiveDiagEventType.AUDIO_QUEUE_CLEARED,
                                    coroutineId = rxCoroutineId,
                                    reason = "server_barge_in droppedChunks=$dropped"
                                )
                                modelSpeakingRef.set(false)
                                finalizeOpenTurns()
                                _snapshot.update {
                                    it.copy(
                                        modelSpeaking = false,
                                        micTransmissionPausedForModel = false,
                                        outputLevel = 0f
                                    )
                                }
                            }

                            // 2. Partial/incremental user speech transcription (privacy-safe length-only diagnostic log)
                            val userText = message.inputTranscription?.text
                            if (!userText.isNullOrBlank()) {
                                logDiag(
                                    eventType = LiveDiagEventType.INPUT_TRANSCRIPTION,
                                    coroutineId = rxCoroutineId,
                                    reason = "chars=${userText.length}"
                                )
                                appendOrUpdateTranscript(
                                    speaker = LiveTranscriptSpeaker.USER,
                                    deltaText = userText,
                                    finalized = false,
                                    replaceTurn = false
                                )
                            }

                            // 3. Partial/incremental model spoken transcription (privacy-safe length-only diagnostic log)
                            val modelText = message.outputTranscription?.text
                            if (!modelText.isNullOrBlank()) {
                                logDiag(
                                    eventType = LiveDiagEventType.OUTPUT_TRANSCRIPTION,
                                    coroutineId = rxCoroutineId,
                                    reason = "chars=${modelText.length}"
                                )
                                appendOrUpdateTranscript(
                                    speaker = LiveTranscriptSpeaker.MODEL,
                                    deltaText = modelText,
                                    finalized = false,
                                    replaceTurn = false
                                )
                            }

                            // 4. Enqueue ordered PCM audio chunks WITHOUT blocking the receive loop
                            val ignoreStaleAfterManualInterrupt =
                                System.currentTimeMillis() < manualInterruptIgnoreUntilMs.get()
                            val parts = message.content?.parts.orEmpty()
                            for (part in parts) {
                                when (part) {
                                    is InlineDataPart -> {
                                        if (part.mimeType.startsWith("audio/", ignoreCase = true) && part.inlineData.isNotEmpty()) {
                                            if (ignoreStaleAfterManualInterrupt) {
                                                continue
                                            }
                                            val audioBytes = part.inlineData
                                            modelSpeakingRef.set(true)
                                            val enqueued = turnCoordinator.onAudioChunkReceived(audioBytes)
                                            appendRecordedOutputPcm(audioBytes)
                                            if (enqueued.isFirstChunkOfTurn) {
                                                logDiag(
                                                    eventType = LiveDiagEventType.MODEL_RESPONSE_STARTED,
                                                    coroutineId = rxCoroutineId,
                                                    reason = "first_audio_chunk bytes=${audioBytes.size} mime=${part.mimeType}"
                                                )
                                            }
                                            if (enqueued.receivedChunksInTurn == 1 || enqueued.receivedChunksInTurn % 10 == 0) {
                                                logDiag(
                                                    eventType = LiveDiagEventType.MODEL_AUDIO_CHUNK_RECEIVED,
                                                    coroutineId = rxCoroutineId,
                                                    reason = "chunk=#${enqueued.receivedChunksInTurn} bytes=${audioBytes.size}"
                                                )
                                            }
                                        }
                                    }

                                    is TextPart -> {
                                        if (modelText.isNullOrBlank() && part.text.isNotBlank()) {
                                            appendOrUpdateTranscript(
                                                speaker = LiveTranscriptSpeaker.MODEL,
                                                deltaText = part.text,
                                                finalized = false,
                                                replaceTurn = false
                                            )
                                        }
                                    }

                                    else -> Unit
                                }
                            }

                            // 5. Distinct handling of generationComplete vs turnComplete
                            if (message.generationComplete && !message.turnComplete) {
                                turnCoordinator.onGenerationComplete()
                                logDiag(
                                    eventType = LiveDiagEventType.GENERATION_COMPLETE,
                                    coroutineId = rxCoroutineId,
                                    reason = "server_generation_complete_audio_still_draining"
                                )
                            }
                            if (message.turnComplete) {
                                manualInterruptIgnoreUntilMs.set(0L)
                                val drainedImmediately = turnCoordinator.onTurnComplete()
                                logDiag(
                                    eventType = LiveDiagEventType.TURN_COMPLETE,
                                    coroutineId = rxCoroutineId,
                                    reason = "server_turn_complete drainedImmediately=$drainedImmediately"
                                )
                                if (drainedImmediately) {
                                    modelSpeakingRef.set(false)
                                    finalizeOpenTurns()
                                    pushOutputWave(0f, speaking = false)
                                    _snapshot.update { it.copy(micTransmissionPausedForModel = false) }
                                }
                            }
                        }

                        is LiveSessionResumptionUpdate -> {
                            if (message.resumable == true && !message.newHandle.isNullOrBlank()) {
                                _snapshot.update { it.copy(resumptionHandle = message.newHandle) }
                            }
                        }

                        is LiveServerGoAway -> {
                            val secs = message.timeLeft?.inWholeSeconds ?: 0L
                            logDiag(
                                eventType = LiveDiagEventType.SESSION_DISCONNECTED,
                                coroutineId = rxCoroutineId,
                                reason = "server_go_away timeLeftSec=$secs"
                            )
                            _snapshot.update {
                                it.copy(
                                    serverNotice = "Server requested session refresh (${secs}s left). Tap Reconnect to continue seamlessly."
                                )
                            }
                        }

                        else -> Unit
                    }
                }
                if (_snapshot.value.connectionState == LiveConnectionState.CONNECTED) {
                    logDiag(
                        eventType = LiveDiagEventType.SESSION_DISCONNECTED,
                        coroutineId = rxCoroutineId,
                        reason = "receive_stream_closed_by_server"
                    )
                    sessionMutex.withLock {
                        stopSessionInternal(resetTranscript = false, reason = "receive_stream_closed")
                    }
                    _snapshot.update {
                        it.copy(
                            connectionState = LiveConnectionState.DISCONNECTED,
                            modelSpeaking = false,
                            micTransmissionPausedForModel = false
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Live receive loop terminated with error", t)
                logDiag(
                    eventType = LiveDiagEventType.EXCEPTION,
                    coroutineId = rxCoroutineId,
                    reason = "receive_loop_error:${t.javaClass.simpleName}:${t.message.orEmpty()}"
                )
                val activeId = _snapshot.value.activeModelId
                val hasHandle = !_snapshot.value.resumptionHandle.isNullOrBlank()
                sessionMutex.withLock {
                    stopSessionInternal(resetTranscript = false, reason = "receive_loop_exception")
                }
                val classified = GeminiErrorClassifier.classify(
                    throwable = t,
                    activeModelId = activeId,
                    availableFallbackModelIds = listOf("gemini-3.8-live", "gemini-4-live"),
                    usedGoogleSearch = false
                )
                usageMonitor?.recordError(classified.category, classified.technicalDetail)
                val resumeHint = if (hasHandle) {
                    " Tap Reconnect to resume with your saved session handle."
                } else {
                    ""
                }
                _snapshot.update {
                    it.copy(
                        connectionState = LiveConnectionState.ERROR,
                        modelSpeaking = false,
                        micTransmissionPausedForModel = false,
                        errorMessage = classified.technicalDetail + resumeHint
                    )
                }
            }
        }
    }

    private suspend fun stopSessionInternal(resetTranscript: Boolean, reason: String = "stop") {
        val hadActiveResources = liveSession != null || captureJob != null || receiveJob != null
        captureJob?.cancel()
        captureJob = null
        receiveJob?.cancel()
        receiveJob = null
        timerJob?.cancel()
        timerJob = null
        turnCoordinator.stop()

        if (hadActiveResources) {
            logDiag(
                eventType = LiveDiagEventType.AUDIO_TRACK_STOPPED,
                coroutineId = "stopSession",
                reason = "releasing_audio_hardware:$reason"
            )
        }
        hardware.releaseAll()
        modelSpeakingRef.set(false)
        manualInterruptIgnoreUntilMs.set(0L)

        val session = liveSession
        liveSession = null
        if (session != null) {
            withContext(Dispatchers.IO) {
                runCatching { session.stopReceiving() }
                runCatching { session.close() }
            }
            logDiag(
                eventType = LiveDiagEventType.SESSION_DISCONNECTED,
                coroutineId = "stopSession",
                reason = reason
            )
        }
        if (resetTranscript) {
            _snapshot.update { it.copy(transcript = emptyList()) }
        }
    }

    private fun logDiag(
        eventType: LiveDiagEventType,
        coroutineId: String,
        reason: String = ""
    ) {
        val snap = _snapshot.value
        val micStateLabel = when {
            mutedRef.get() -> "MUTED"
            snap.micTransmissionPausedForModel -> "PAUSED_HALF_DUPLEX"
            snap.connectionState == LiveConnectionState.CONNECTED -> "STREAMING"
            else -> "STOPPED"
        }
        diagnosticLogger.record(
            eventType = eventType,
            sessionId = currentSessionId.ifBlank { "none" },
            turnId = turnCoordinator.activeTurnEpoch,
            audioQueueId = turnCoordinator.audioQueueId,
            coroutineId = coroutineId,
            receivedChunks = turnCoordinator.receivedChunksInTurn,
            playedChunks = turnCoordinator.playedChunksInTurn,
            queueSize = turnCoordinator.pendingChunkCount,
            audioRecordState = hardware.audioRecordStateLabel,
            audioTrackState = hardware.audioTrackStateLabel,
            micState = micStateLabel,
            modelSpeaking = modelSpeakingRef.get(),
            bargeInState = "${interactionModeRef.get().name}(bargeIn=${vadSettingsRef.get().bargeInEnabled})",
            sessionState = snap.connectionState.name,
            reason = reason
        )
    }

    private fun pushInputWave(rms: Float, vadState: VadState) {
        val boosted = (kotlin.math.sqrt(rms.coerceAtLeast(0f).toDouble()).toFloat() * 1.85f)
            .coerceIn(0.05f, 1f)
        _snapshot.update { current ->
            val updatedBars = (current.inputWaveBars.drop(1) + boosted)
            current.copy(
                vadState = vadState,
                inputLevel = boosted,
                inputWaveBars = updatedBars
            )
        }
    }

    private fun pushOutputWave(rms: Float, speaking: Boolean) {
        val boosted = if (speaking) (rms * 4.5f).coerceIn(0.08f, 1f) else 0.04f
        _snapshot.update { current ->
            val updatedBars = (current.outputWaveBars.drop(1) + boosted)
            current.copy(
                modelSpeaking = speaking,
                outputLevel = if (speaking) boosted else 0f,
                outputWaveBars = updatedBars
            )
        }
    }

    private fun appendRecordedOutputPcm(pcm: ByteArray) {
        synchronized(pcmBufferLock) {
            if (recordedOutputPcm.size() + pcm.size <= MAX_RECORDED_PCM_BYTES) {
                recordedOutputPcm.write(pcm)
            }
        }
    }

    private fun appendOrUpdateTranscript(
        speaker: LiveTranscriptSpeaker,
        deltaText: String,
        finalized: Boolean,
        replaceTurn: Boolean
    ) {
        _snapshot.update { current ->
            val list = current.transcript.toMutableList()
            val last = list.lastOrNull()
            if (!replaceTurn && last != null && last.speaker == speaker && !last.finalized) {
                val joined = mergeTranscriptDelta(last.text, deltaText)
                list[list.lastIndex] = last.copy(text = joined, finalized = finalized)
            } else {
                if (last != null && !last.finalized) {
                    list[list.lastIndex] = last.copy(finalized = true)
                }
                list.add(
                    LiveTranscriptEntry(
                        id = UUID.randomUUID().toString(),
                        speaker = speaker,
                        text = deltaText.trim(),
                        timestampMillis = System.currentTimeMillis(),
                        finalized = finalized
                    )
                )
            }
            current.copy(transcript = list)
        }
    }

    private fun finalizeOpenTurns() {
        _snapshot.update { current ->
            if (current.transcript.none { !it.finalized }) current
            else current.copy(transcript = current.transcript.map { it.copy(finalized = true) })
        }
    }

    companion object {
        private const val TAG = "GeminiLiveEngine"

        const val INPUT_PCM_MIME = "audio/pcm;rate=16000"

        val LIVE_SUPPORTED_AUDIO_MIMES: Set<String> = setOf(
            "audio/pcm",
            "audio/pcm;rate=16000",
            "audio/ogg"
        )

        const val IS_FIREBASE_LIVE_SDK_PREVIEW: Boolean = true

        private const val CONNECT_TIMEOUT_MS = 20_000L
        private const val PERSIAN_PREFIX_PADDING_MS = 350
        private const val POST_DRAIN_ACOUSTIC_TAIL_MS = 280L
        private const val MANUAL_INTERRUPT_STALE_PACKET_GUARD_MS = 800L
        private const val DIAG_MIC_THROTTLE_MS = 500L
        private const val MAX_RECORDED_PCM_BYTES = 24_000 * 2 * 60

        /**
         * Determines the exact Firebase AI Logic `ActivityHandling` policy for each interaction mode.
         * Stage 5 (`SERVER_NO_INTERRUPT`) independently enforces `NO_INTERRUPT`.
         */
        @OptIn(PublicPreviewAPI::class)
        fun resolveServerActivityHandling(
            interactionMode: LiveInteractionMode,
            vadSettings: VadSettings
        ): RealtimeInputConfig.ActivityHandling = when (interactionMode) {
            LiveInteractionMode.SERVER_NO_INTERRUPT ->
                RealtimeInputConfig.ActivityHandling.NO_INTERRUPT
            LiveInteractionMode.FULL_DUPLEX_AEC,
            LiveInteractionMode.HALF_DUPLEX_NO_BARGE_IN ->
                if (vadSettings.bargeInEnabled) {
                    RealtimeInputConfig.ActivityHandling.INTERRUPT
                } else {
                    RealtimeInputConfig.ActivityHandling.NO_INTERRUPT
                }
        }

        /**
         * Stage 4 Half-Duplex gate: returns false when mic is muted OR when in `HALF_DUPLEX_NO_BARGE_IN`
         * while the model is still speaking or draining its playback queue.
         */
        fun shouldSendMicFrameToServer(
            muted: Boolean,
            interactionMode: LiveInteractionMode,
            modelSpeaking: Boolean,
            playbackActive: Boolean
        ): Boolean {
            if (muted) return false
            if (interactionMode == LiveInteractionMode.HALF_DUPLEX_NO_BARGE_IN && (modelSpeaking || playbackActive)) {
                return false
            }
            return true
        }

        private fun formatRms(rms: Float): String = String.format(Locale.US, "%.4f", rms)

        /**
         * Builds the conversational System Instruction tailored for fluent, coherent Persian
         * and bilingual voice interaction without filler loops or abrupt mid-sentence cutoffs.
         */
        fun buildLiveSystemInstruction(
            languageMode: LiveLanguageMode,
            languageCode: String = "fa-IR",
            extraSystemPrompt: String = ""
        ): String = buildString {
            when (languageMode) {
                LiveLanguageMode.PERSIAN -> {
                    appendLine("تو یک دستیار صوتی هوشمند، دقیق، روان و حرفه‌ای به زبان فارسی معیار ایران هستی.")
                    appendLine("همیشه به زبان فارسی طبیعی، سلیس، واضح و محترمانه پاسخ بده و اصطلاحات تخصصی انگلیسی (مانند Wastewater Treatment Plant یا Blower) را در صورت نیاز به‌درستی درون جمله فارسی حفظ کن و توضیح بده.")
                }
                LiveLanguageMode.AUTO_PERSIAN_FIRST -> {
                    appendLine("تو یک دستیار صوتی هوشمند، دقیق، روان و حرفه‌ای با اولویت زبان فارسی معیار ایران هستی.")
                    appendLine("زبان پیش‌فرض مکالمه فارسی معیار و طبیعی است. اگر کاربر به فارسی یا ترکیب فارسی و اصطلاحات تخصصی انگلیسی صحبت کرد، کاملاً به فارسی روان پاسخ بده و اصطلاحات تخصصی انگلیسی را دقیق حفظ کن. تنها در صورتی که کاربر تمام پرسش خود را به انگلیسی یا زبان دیگری بیان کرد، به همان زبان پاسخ بده.")
                }
                LiveLanguageMode.ENGLISH -> {
                    val langOption = OfficialAudioLanguages.find(languageCode)
                    appendLine("You are an intelligent, clear, natural voice assistant in AI Studio Mobile.")
                    appendLine("Respond in fluent, natural ${if (languageCode.startsWith("en")) langOption.labelEn else "English"} unless the user explicitly asks to switch languages.")
                }
            }

            appendLine()
            appendLine("Behavioral rules (MANDATORY):")
            appendLine("1. Listen patiently until the user finishes their complete thought, even if they pause naturally mid-sentence.")
            appendLine("2. Answer the user's exact question directly, clearly, coherently, and in a logical structured order.")
            appendLine("3. NEVER repeat empty confirmation fillers (such as «درسته», «حتماً», «بله بله», «متوجه شدم», 'Sure, sure', 'Okay okay').")
            appendLine("4. NEVER insert generic mid-conversation reset phrases (such as «چطور می‌توانم کمکتان کنم؟», «چطور می‌توانم کمک کنم؟», or 'How can I help you today?') when you are already answering or continuing a topic.")
            appendLine("5. Always finish your explanation to a natural, complete logical conclusion; never stop abruptly mid-sentence or fragment a single answer into disconnected pieces.")
            appendLine("6. Preserve full multi-turn conversation context across follow-up questions and user interruptions (barge-ins). If interrupted, address the new clarification naturally without restarting from scratch.")
            appendLine("7. When a question has multiple parts (e.g., engineering comparisons or multi-step optimizations), cover every part cleanly and concisely.")

            if (extraSystemPrompt.isNotBlank()) {
                appendLine()
                append("Additional user instruction: ").append(extraSystemPrompt.trim())
            }
        }.trim()

        /**
         * Merges incremental live transcription chunks cleanly for Persian, English, and mixed
         * technical utterances without breaking Persian ZWNJ or punctuation spacing.
         */
        fun mergeTranscriptDelta(existing: String, delta: String): String {
            if (existing.isBlank()) return delta.trim()
            if (delta.isBlank()) return existing
            val trimmedExisting = existing.trimEnd()
            val trimmedDelta = delta.trimStart()
            if (trimmedDelta.startsWith(trimmedExisting)) return trimmedDelta.trim()
            val firstChar = trimmedDelta.first()
            val isPunctuation = firstChar in ".,!?;:،؛؟)"
            val endsWithJoiner = trimmedExisting.endsWith('\u200C') || trimmedExisting.endsWith('(')
            val needsSpace = !existing.endsWith(" ") && !delta.startsWith(" ") && !isPunctuation && !endsWithJoiner
            return if (needsSpace) "$trimmedExisting $trimmedDelta" else "$trimmedExisting$trimmedDelta"
        }
    }
}
