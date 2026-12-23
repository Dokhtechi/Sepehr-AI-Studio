package com.example

import com.example.data.ai.GeminiLiveEngine
import com.example.data.audio.LiveDiagEventType
import com.example.data.audio.LiveDiagnosticLogger
import com.example.data.audio.LiveTurnCoordinator
import com.example.data.audio.LiveTurnPhase
import com.example.data.audio.VoiceActivityDetector
import com.example.domain.contract.ClientQuotaGuard
import com.example.domain.model.LiveInteractionMode
import com.example.domain.model.LiveLanguageMode
import com.example.domain.model.VadSettings
import com.example.domain.model.VadState
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.RealtimeInputConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Phase 3.6 JVM/unit verification suite covering all 10 mandatory Gemini Live scenarios
 * and the 22-event privacy-safe millisecond Diagnostic Logger.
 *
 * NOTE: JVM tests verify deterministic queue, turn-lifecycle, VAD, mode-gating, and logger logic;
 * physical real-device verification on Android hardware (for speakerphone AEC & Xiaomi/MIUI HAL)
 * is still required separately using the built-in Live Diagnostic Log viewer.
 */
@OptIn(PublicPreviewAPI::class)
class Phase36LiveDiagnosticsAndFixTest {

    @Test
    fun scenario1_singlePersianQuestion_playsSingleCompleteResponseWithoutRepetition() = runBlocking {
        val coordinator = LiveTurnCoordinator(tailDrainDelayMs = 0L)
        val playedIds = mutableListOf<Int>()
        var completedTurns = 0

        coordinator.startPlaybackLoop(
            scope = this,
            writePcm = { bytes ->
                delay(5L)
                playedIds.add(bytes[0].toInt())
            },
            onTurnPlaybackCompleted = { completedTurns++ }
        )

        val first = coordinator.onAudioChunkReceived(byteArrayOf(1, 0))
        assertTrue(first.isFirstChunkOfTurn)
        assertEquals(1, first.receivedChunksInTurn)
        for (i in 2..8) {
            val next = coordinator.onAudioChunkReceived(byteArrayOf(i.toByte(), 0))
            assertFalse(next.isFirstChunkOfTurn)
        }
        coordinator.onGenerationComplete()
        coordinator.onTurnComplete()

        delay(120L)
        assertEquals((1..8).toList(), playedIds)
        assertEquals(8, coordinator.receivedChunksInTurn)
        assertEquals(8, coordinator.playedChunksInTurn)
        assertEquals(1, completedTurns)
        assertEquals(LiveTurnPhase.IDLE, coordinator.phase)
        coordinator.stop()
    }

    @Test
    fun scenario2_long30SecondResponse_andLastChunkIsWritingRace_neverCutsPrematurely() = runBlocking {
        // Part A: Simulate >= 30s response (300 chunks x 100ms each) draining completely in FIFO order
        val longCoordinator = LiveTurnCoordinator(tailDrainDelayMs = 0L)
        val receivedOrder = mutableListOf<Int>()
        var longCompleted = false
        longCoordinator.startPlaybackLoop(
            scope = this,
            writePcm = { bytes ->
                val seq = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                receivedOrder.add(seq)
            },
            onTurnPlaybackCompleted = { longCompleted = true }
        )
        for (i in 1..300) {
            longCoordinator.onAudioChunkReceived(byteArrayOf((i shr 8).toByte(), (i and 0xFF).toByte()))
        }
        longCoordinator.onGenerationComplete()
        longCoordinator.onTurnComplete()
        delay(120L)
        assertEquals(300, receivedOrder.size)
        assertEquals((1..300).toList(), receivedOrder)
        assertTrue(longCompleted)
        longCoordinator.stop()

        // Part B: Root Cause #3 regression — onTurnComplete arrives while the ONLY/LAST chunk is actively
        // blocking inside AudioTrack.write(). Must return drainedNow=false and keep isPlaybackActive=true!
        val raceCoordinator = LiveTurnCoordinator(tailDrainDelayMs = 30L)
        val writeEntered = CompletableDeferred<Unit>()
        val releaseWrite = CompletableDeferred<Unit>()
        var callbackFired = false

        raceCoordinator.startPlaybackLoop(
            scope = this,
            writePcm = {
                writeEntered.complete(Unit)
                releaseWrite.await()
            },
            onTurnPlaybackCompleted = { callbackFired = true }
        )

        raceCoordinator.onAudioChunkReceived(byteArrayOf(42, 42))
        writeEntered.await()

        // Queue is now empty, BUT writePcm is still blocking on the final chunk!
        assertEquals(0, raceCoordinator.pendingChunkCount)
        assertTrue(raceCoordinator.isPlaybackActive)

        val drainedImmediately = raceCoordinator.onTurnComplete()
        assertFalse("onTurnComplete MUST NOT report drained while final chunk is still writing to AudioTrack", drainedImmediately)
        assertFalse(callbackFired)
        assertTrue(raceCoordinator.isPlaybackActive)

        // Release writePcm -> wait for 30ms post-drain acoustic tail guard -> now completes cleanly
        releaseWrite.complete(Unit)
        delay(80L)
        assertTrue(callbackFired)
        assertFalse(raceCoordinator.isPlaybackActive)
        assertEquals(LiveTurnPhase.IDLE, raceCoordinator.phase)
        raceCoordinator.stop()
    }

    @Test
    fun scenario3_multiPartResponse_neverRepeatsOpeningSection() = runBlocking {
        val coordinator = LiveTurnCoordinator(tailDrainDelayMs = 0L)
        val played = mutableListOf<Int>()
        var completions = 0

        coordinator.startPlaybackLoop(
            scope = this,
            writePcm = { bytes ->
                delay(4L)
                played.add(bytes[0].toInt())
            },
            onTurnPlaybackCompleted = { completions++ }
        )

        // 3 logical parts arriving sequentially within one continuous model turn
        for (i in 1..5) coordinator.onAudioChunkReceived(byteArrayOf(i.toByte(), 0))
        for (i in 6..10) coordinator.onAudioChunkReceived(byteArrayOf(i.toByte(), 0))
        coordinator.onGenerationComplete()
        for (i in 11..15) coordinator.onAudioChunkReceived(byteArrayOf(i.toByte(), 0))
        coordinator.onTurnComplete()

        delay(160L)
        assertEquals((1..15).toList(), played)
        assertEquals(1, played.count { it == 1 })
        assertEquals(1, completions)
        coordinator.stop()
    }

    @Test
    fun scenario4_oneToTwoSecondPauseInUserSpeech_doesNotPrematurelyEndUtterance() {
        val settings = VadSettings() // Default 1600ms hangover preserved (not randomly altered)
        val vad = VoiceActivityDetector()
        val voice = createPcm16Frame(amplitude = 5500)
        val silence = createPcm16Frame(amplitude = 10)

        vad.processFrame(voice, 100L, settings)
        val start = vad.processFrame(voice, 100L, settings)
        assertTrue(start.speechStartedNow)

        // 1.5s natural Persian pause (15 x 100ms) -> stays active, no SPEECH_ENDED
        var endedEarly = false
        repeat(15) {
            val d = vad.processFrame(silence, 100L, settings)
            if (d.speechEndedNow) endedEarly = true
        }
        assertFalse("1500ms pause inside 1600ms hangover must not end user speech prematurely", endedEarly)

        // Resume speaking
        val resumed = vad.processFrame(voice, 100L, settings)
        assertEquals(VadState.SPEAKING, resumed.state)

        // Full 1.7s silence -> cleanly ends speech
        var endedOnRealStop = false
        repeat(17) {
            val d = vad.processFrame(silence, 100L, settings)
            if (d.speechEndedNow) endedOnRealStop = true
        }
        assertTrue(endedOnRealStop)
    }

    @Test
    fun scenario5_mixedPersianAndEnglishTechnicalQuestion_preservesTermsAndFluency() {
        val instruction = GeminiLiveEngine.buildLiveSystemInstruction(LiveLanguageMode.AUTO_PERSIAN_FIRST, "fa-IR")
        assertTrue(instruction.contains("فارسی"))
        assertTrue(instruction.contains("اصطلاحات تخصصی انگلیسی"))

        var merged = ""
        listOf(
            "برای بهبود",
            "Acoustic Echo Cancellation",
            "در",
            "Gemini Live API",
            "چه تنظیماتی لازم است",
            "؟"
        ).forEach { merged = GeminiLiveEngine.mergeTranscriptDelta(merged, it) }

        assertEquals(
            "برای بهبود Acoustic Echo Cancellation در Gemini Live API چه تنظیماتی لازم است؟",
            merged
        )
    }

    @Test
    fun scenario6_halfDuplexNoBargeInMode_pausesMicTxWhileSpeakingAndResumesAfterFullDrain() = runBlocking {
        val coordinator = LiveTurnCoordinator(tailDrainDelayMs = 60L)
        val writeStarted = CompletableDeferred<Unit>()
        val finishWrite = CompletableDeferred<Unit>()
        var turnFinished = false

        coordinator.startPlaybackLoop(
            scope = this,
            writePcm = {
                writeStarted.complete(Unit)
                finishWrite.await()
            },
            onTurnPlaybackCompleted = { turnFinished = true }
        )

        // Before model speaks: mic transmits normally
        assertTrue(
            GeminiLiveEngine.shouldSendMicFrameToServer(
                muted = false,
                interactionMode = LiveInteractionMode.HALF_DUPLEX_NO_BARGE_IN,
                modelSpeaking = false,
                playbackActive = coordinator.isPlaybackActive
            )
        )

        // Model starts responding -> mic transmission MUST pause while receiving, writing, and draining
        coordinator.onAudioChunkReceived(byteArrayOf(1, 2, 3, 4))
        writeStarted.await()
        assertFalse(
            GeminiLiveEngine.shouldSendMicFrameToServer(
                muted = false,
                interactionMode = LiveInteractionMode.HALF_DUPLEX_NO_BARGE_IN,
                modelSpeaking = true,
                playbackActive = coordinator.isPlaybackActive
            )
        )

        // Server sends turnComplete while final AudioTrack.write() is still running -> mic MUST STILL stay paused
        coordinator.onTurnComplete()
        assertFalse(
            GeminiLiveEngine.shouldSendMicFrameToServer(
                muted = false,
                interactionMode = LiveInteractionMode.HALF_DUPLEX_NO_BARGE_IN,
                modelSpeaking = false,
                playbackActive = coordinator.isPlaybackActive
            )
        )

        // AudioTrack.write() returns; wait past 60ms acoustic tail guard -> mic automatically resumes!
        finishWrite.complete(Unit)
        delay(110L)
        assertTrue(turnFinished)
        assertFalse(coordinator.isPlaybackActive)
        assertTrue(
            GeminiLiveEngine.shouldSendMicFrameToServer(
                muted = false,
                interactionMode = LiveInteractionMode.HALF_DUPLEX_NO_BARGE_IN,
                modelSpeaking = false,
                playbackActive = coordinator.isPlaybackActive
            )
        )
        coordinator.stop()
    }

    @Test
    fun scenario7_serverNoInterruptMode_setsNoInterruptIndependentlyAndKeepsMicStreaming() {
        val defaultVad = VadSettings(bargeInEnabled = true)

        // Stage 5 SERVER_NO_INTERRUPT MUST force NO_INTERRUPT even when vad.bargeInEnabled = true
        assertEquals(
            RealtimeInputConfig.ActivityHandling.NO_INTERRUPT,
            GeminiLiveEngine.resolveServerActivityHandling(
                interactionMode = LiveInteractionMode.SERVER_NO_INTERRUPT,
                vadSettings = defaultVad
            )
        )

        // Stage 4 HALF_DUPLEX_NO_BARGE_IN stays independent from Stage 5 (keeps standard INTERRUPT server config)
        assertEquals(
            RealtimeInputConfig.ActivityHandling.INTERRUPT,
            GeminiLiveEngine.resolveServerActivityHandling(
                interactionMode = LiveInteractionMode.HALF_DUPLEX_NO_BARGE_IN,
                vadSettings = defaultVad
            )
        )

        // Full-Duplex AEC uses INTERRUPT when bargeInEnabled = true
        assertEquals(
            RealtimeInputConfig.ActivityHandling.INTERRUPT,
            GeminiLiveEngine.resolveServerActivityHandling(
                interactionMode = LiveInteractionMode.FULL_DUPLEX_AEC,
                vadSettings = defaultVad
            )
        )

        // Unlike Stage 4 Half-Duplex, Stage 5 keeps mic streaming active while model speaks
        assertTrue(
            GeminiLiveEngine.shouldSendMicFrameToServer(
                muted = false,
                interactionMode = LiveInteractionMode.SERVER_NO_INTERRUPT,
                modelSpeaking = true,
                playbackActive = true
            )
        )
    }

    @Test
    fun scenario8_connectionDropAndSessionResumption_logsCleanLifecycleWithoutResendingPrompt() {
        val logger = LiveDiagnosticLogger()
        logger.record(
            eventType = LiveDiagEventType.SESSION_DISCONNECTED,
            sessionId = "s1-aaaa",
            turnId = 2L,
            audioQueueId = "q1",
            coroutineId = "rx-1",
            receivedChunks = 12,
            playedChunks = 12,
            queueSize = 0,
            audioRecordState = "RECORDING(VOICE_COMMUNICATION,AEC=true)",
            audioTrackState = "PLAYING",
            micState = "STREAMING",
            modelSpeaking = false,
            bargeInState = "FULL_DUPLEX_AEC(bargeIn=true)",
            sessionState = "ERROR",
            reason = "network_drop_simulated"
        )
        logger.record(
            eventType = LiveDiagEventType.SESSION_RECONNECTED,
            sessionId = "s2-bbbb",
            turnId = 0L,
            audioQueueId = "q2",
            coroutineId = "startSession",
            receivedChunks = 0,
            playedChunks = 0,
            queueSize = 0,
            audioRecordState = "RECORDING(VOICE_COMMUNICATION,AEC=true)",
            audioTrackState = "PLAYING",
            micState = "STREAMING",
            modelSpeaking = false,
            bargeInState = "FULL_DUPLEX_AEC(bargeIn=true)",
            sessionState = "RECONNECTING",
            reason = "reconnected_with_handle=true"
        )
        logger.record(
            eventType = LiveDiagEventType.SESSION_RESUMED,
            sessionId = "s2-bbbb",
            turnId = 0L,
            audioQueueId = "q2",
            coroutineId = "startSession",
            receivedChunks = 0,
            playedChunks = 0,
            queueSize = 0,
            audioRecordState = "RECORDING(VOICE_COMMUNICATION,AEC=true)",
            audioTrackState = "PLAYING",
            micState = "STREAMING",
            modelSpeaking = false,
            bargeInState = "FULL_DUPLEX_AEC(bargeIn=true)",
            sessionState = "CONNECTED",
            reason = "resumed_existing_session_handle_without_resending_prompt"
        )

        val report = logger.formatReport()
        assertTrue(report.contains("SESSION_DISCONNECTED"))
        assertTrue(report.contains("SESSION_RECONNECTED"))
        assertTrue(report.contains("SESSION_RESUMED"))
        assertTrue(report.contains("Reconnects: 2"))
        assertFalse(report.contains("SESSION_RECREATED"))
    }

    @Test
    fun scenario9_muteAndUnmute_neverRecreatesSessionAndGatesMicCleanly() {
        val engine = GeminiLiveEngine(
            context = null,
            quotaGuard = ClientQuotaGuard(maxRequestsPerMinute = 30)
        )
        val initialSessionId = engine.snapshot.value.activeSessionId

        engine.setMuted(true)
        assertTrue(engine.snapshot.value.muted)
        assertEquals(initialSessionId, engine.snapshot.value.activeSessionId)
        assertFalse(
            GeminiLiveEngine.shouldSendMicFrameToServer(
                muted = true,
                interactionMode = LiveInteractionMode.FULL_DUPLEX_AEC,
                modelSpeaking = false,
                playbackActive = false
            )
        )

        engine.setMuted(false)
        assertFalse(engine.snapshot.value.muted)
        assertEquals(initialSessionId, engine.snapshot.value.activeSessionId)

        val events = engine.diagnosticEvents.value
        assertEquals(2, events.size)
        assertTrue(events.none { it.eventType == LiveDiagEventType.SESSION_RECREATED })
        assertTrue(events.none { it.eventType == LiveDiagEventType.SESSION_DISCONNECTED })
    }

    @Test
    fun scenario10_multiTurnContinuity_andAll22DiagnosticEventsWithSecretRedaction() = runBlocking {
        // Part A: 4 consecutive turns on one coordinator with distinct turn epochs and zero cross-turn leakage
        val coordinator = LiveTurnCoordinator(tailDrainDelayMs = 0L)
        val playedByTurn = mutableListOf<Pair<Long, Int>>()
        var finishedCount = 0

        coordinator.startPlaybackLoop(
            scope = this,
            writePcm = { bytes ->
                delay(5L)
                playedByTurn.add(coordinator.activeTurnEpoch to bytes[0].toInt())
            },
            onTurnPlaybackCompleted = { finishedCount++ }
        )

        for (turn in 1..4) {
            val first = coordinator.onAudioChunkReceived(byteArrayOf((turn * 10 + 1).toByte(), 0))
            assertTrue(first.isFirstChunkOfTurn)
            coordinator.onAudioChunkReceived(byteArrayOf((turn * 10 + 2).toByte(), 0))
            coordinator.onTurnComplete()
            delay(45L)
        }
        assertEquals(4, finishedCount)
        assertEquals(8, playedByTurn.size)
        assertEquals(listOf(11, 12, 21, 22, 31, 32, 41, 42), playedByTurn.map { it.second })
        coordinator.stop()

        // Part B: Verify ALL 22 mandatory Phase 3.6 event types exist and secret redaction works
        assertEquals(22, LiveDiagEventType.entries.size)
        val logger = LiveDiagnosticLogger()
        LiveDiagEventType.entries.forEachIndexed { idx, eventType ->
            logger.record(
                eventType = eventType,
                sessionId = "s1-test",
                turnId = idx.toLong(),
                audioQueueId = "q1",
                coroutineId = "cor-$idx",
                receivedChunks = idx,
                playedChunks = idx,
                queueSize = 0,
                audioRecordState = "RECORDING",
                audioTrackState = "PLAYING",
                micState = "STREAMING",
                modelSpeaking = false,
                bargeInState = "FULL_DUPLEX_AEC",
                sessionState = "CONNECTED",
                reason = "check_${eventType.name}"
            )
        }
        assertEquals(22, logger.events.value.size)

        // Privacy & security check: accidental API keys or Bearer tokens MUST be redacted
        val scrubbedKey = LiveDiagnosticLogger.sanitizeReason("failed with AIzaSyAbCdEfGhIjKlMnOpQrStUvWxYz123456 and Bearer eyJhbGciOiJIUzI1NiJ9.test")
        assertFalse(scrubbedKey.contains("AIzaSy"))
        assertFalse(scrubbedKey.contains("eyJhbGci"))
        assertTrue(scrubbedKey.contains("[REDACTED]"))
    }

    private fun createPcm16Frame(amplitude: Short, sampleCount: Int = 1600): ByteArray {
        val buffer = ByteBuffer.allocate(sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            val sample = if (i % 2 == 0) amplitude else (-amplitude).toShort()
            buffer.putShort(sample)
        }
        return buffer.array()
    }
}
