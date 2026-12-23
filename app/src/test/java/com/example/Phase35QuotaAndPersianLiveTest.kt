package com.example

import com.example.data.ai.GeminiChatEngine
import com.example.data.ai.GeminiErrorClassifier
import com.example.data.ai.GeminiLiveEngine
import com.example.data.ai.SearchIntentDetector
import com.example.data.audio.LiveTurnCoordinator
import com.example.data.audio.LiveTurnPhase
import com.example.data.audio.VoiceActivityDetector
import com.example.data.telemetry.ApiUsageMonitor
import com.example.domain.model.ChatSessionConfig
import com.example.domain.model.GeminiErrorCategory
import com.example.domain.model.LiveLanguageMode
import com.example.domain.model.SearchGroundingMode
import com.example.domain.model.VadSettings
import com.example.domain.model.VadState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Phase35QuotaAndPersianLiveTest {

    // ==================== PART 1: QUOTA & SMART SEARCH GROUNDING ====================

    @Test
    fun smartSearchRouting_skipsSearchForNormalChat_andTriggersForLiveQueries() {
        // Normal Persian & English chats must NOT burn Google Search Grounding quota in AUTO mode
        assertFalse(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.AUTO, "سلام، حالت چطوره؟"))
        assertFalse(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.AUTO, "یک تابع Kotlin برای مرتب‌سازی بنویس"))
        assertFalse(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.AUTO, "تفاوت بتن تیپ ۵ و تیپ ۲ چیست؟"))
        assertFalse(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.AUTO, "هیکل این پسر چطوره", hasMediaAttachments = true))

        // Live news, prices, weather, 2026+ events, and explicit web search requests MUST trigger Search
        assertTrue(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.AUTO, "آیا در یک سال اخیر آمریکا به ایران حمله کرده؟"))
        assertTrue(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.AUTO, "قیمت دلار امروز چنده؟"))
        assertTrue(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.AUTO, "در گوگل جستجو کن آخرین اخبار هوش مصنوعی چیست"))
        assertTrue(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.AUTO, "What is the latest news in 2026?"))

        // Explicit ON / OFF overrides
        assertTrue(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.ON, "سلام"))
        assertFalse(SearchIntentDetector.shouldAttachGoogleSearch(SearchGroundingMode.OFF, "قیمت دلار امروز چنده؟"))
    }

    @Test
    fun errorClassifier_separatesSearchQuota_ModelQuota_RateLimit429_andBilling() {
        val searchQuota = GeminiErrorClassifier.classify(
            throwable = RuntimeException("429 RESOURCE_EXHAUSTED: Google Search grounding quota exceeded"),
            activeModelId = "gemini-4-hydrogen",
            availableFallbackModelIds = listOf("gemini-3.8-flash"),
            usedGoogleSearch = true
        )
        assertEquals(GeminiErrorCategory.SEARCH_GROUNDING_QUOTA, searchQuota.category)
        assertTrue(searchQuota.isSearchGroundingRelated)
        assertFalse(searchQuota.isRetryableWithBackoff)

        val dailyQuota = GeminiErrorClassifier.classify(
            throwable = RuntimeException("RESOURCE_EXHAUSTED: generate_requests_per_model_per_day free_tier_requests exhausted"),
            activeModelId = "gemini-4-hydrogen",
            availableFallbackModelIds = listOf("gemini-3.5-flash-lite"),
            usedGoogleSearch = false
        )
        assertEquals(GeminiErrorCategory.QUOTA_EXCEEDED, dailyQuota.category)
        assertFalse(dailyQuota.isRetryableWithBackoff)

        val transient429 = GeminiErrorClassifier.classify(
            throwable = RuntimeException("HTTP 429 Too Many Requests: rate limit per minute reached"),
            activeModelId = "gemini-4-hydrogen",
            availableFallbackModelIds = listOf("gemini-3.8-flash"),
            usedGoogleSearch = false
        )
        assertEquals(GeminiErrorCategory.RATE_LIMIT, transient429.category)
        assertTrue(transient429.isRetryableWithBackoff)

        val billingError = GeminiErrorClassifier.classify(
            throwable = RuntimeException("HTTP 402 Payment Required: billing account disabled or credit exhausted"),
            activeModelId = "gemini-4-hydrogen",
            availableFallbackModelIds = emptyList(),
            usedGoogleSearch = false
        )
        assertEquals(GeminiErrorCategory.BILLING_REQUIRED, billingError.category)
        assertFalse(billingError.retryable)
        assertFalse(billingError.isRetryableWithBackoff)
    }

    @Test
    fun exponentialBackoffWithJitter_isBoundedAndMonotonicWithoutJitter() {
        val d0 = GeminiErrorClassifier.computeBackoffDelayMs(retryIndex = 0, baseDelayMs = 800L, maxDelayMs = 4000L, jitterFraction = 0.25, randomUnit = 0.0)
        val d1 = GeminiErrorClassifier.computeBackoffDelayMs(retryIndex = 1, baseDelayMs = 800L, maxDelayMs = 4000L, jitterFraction = 0.25, randomUnit = 0.0)
        val d2 = GeminiErrorClassifier.computeBackoffDelayMs(retryIndex = 2, baseDelayMs = 800L, maxDelayMs = 4000L, jitterFraction = 0.25, randomUnit = 0.0)
        val dMaxJitter = GeminiErrorClassifier.computeBackoffDelayMs(retryIndex = 10, baseDelayMs = 800L, maxDelayMs = 4000L, jitterFraction = 0.25, randomUnit = 1.0)

        assertEquals(800L, d0)
        assertEquals(1600L, d1)
        assertEquals(3200L, d2)
        assertEquals(5000L, dMaxJitter) // 4000 capped + 25% jitter = 5000ms hard ceiling
    }

    @Test
    fun usageMonitor_separatesStandardVsSearchRequests_andNeverFabricatesTokens() {
        val monitor = ApiUsageMonitor(context = null)
        assertEquals(0L, monitor.snapshot.value.totalRequests)
        assertFalse(monitor.snapshot.value.hasApiReportedTokens)

        monitor.recordRequest(modelId = "gemini-4-hydrogen", usedGoogleSearch = false)
        monitor.recordRequest(modelId = "gemini-3.8-flash", usedGoogleSearch = false)
        monitor.recordRequest(modelId = "gemini-4-hydrogen", usedGoogleSearch = true)
        monitor.recordError(GeminiErrorCategory.RATE_LIMIT, "HTTP 429 RPM", isHttp429 = true)
        monitor.recordError(GeminiErrorCategory.SEARCH_GROUNDING_QUOTA, "Search quota reached")

        // Null / zero token reports must NOT toggle hasApiReportedTokens
        monitor.recordReportedTokens(promptTokens = null, outputTokens = null, totalTokens = null)
        monitor.recordReportedTokens(promptTokens = 0, outputTokens = 0, totalTokens = 0)
        assertFalse(monitor.snapshot.value.hasApiReportedTokens)

        val snap = monitor.snapshot.value
        assertEquals(2L, snap.standardGeminiRequests)
        assertEquals(1L, snap.searchGroundingRequests)
        assertEquals(3L, snap.totalRequests)
        assertEquals(1L, snap.http429Errors)
        assertEquals(1L, snap.searchQuotaExhaustedEvents)
        assertEquals(2L, snap.requestsByModel["gemini-4-hydrogen"])
        assertEquals(1L, snap.requestsByModel["gemini-3.8-flash"])

        // Only real API-reported tokens flip hasApiReportedTokens = true
        monitor.recordReportedTokens(promptTokens = 120, outputTokens = 340, totalTokens = 460)
        assertTrue(monitor.snapshot.value.hasApiReportedTokens)
        assertEquals(460L, monitor.snapshot.value.reportedTotalTokens)

        monitor.reset()
        assertEquals(0L, monitor.snapshot.value.totalRequests)
        assertFalse(monitor.snapshot.value.hasApiReportedTokens)
    }

    @Test
    fun searchQuotaFallback_instructsModelNotToPresentStaleFactsAsLive() {
        val cfg = ChatSessionConfig().withSearchMode(SearchGroundingMode.AUTO)
        assertEquals(SearchGroundingMode.AUTO, cfg.effectiveSearchMode())

        val fallbackInstruction = GeminiChatEngine.buildEffectiveSystemInstruction(
            userInstruction = "",
            googleSearchEnabled = false,
            searchDroppedDueToQuota = true
        ).orEmpty()
        assertTrue(fallbackInstruction.contains("temporarily unavailable"))
        assertTrue(fallbackInstruction.contains("NEVER present outdated facts"))

        val footer = GeminiChatEngine.appendGroundingFooter(
            bodyText = "این پاسخ بر اساس دانش پایه تولید شده است.",
            sources = emptyList(),
            queries = emptyList(),
            searchDroppedDueToQuota = true
        )
        assertTrue(footer.contains("سهمیه جستجوی زنده گوگل"))
        assertTrue(footer.contains("گفت‌وگوی عادی همچنان فعال است"))
    }

    // ==================== PART 2: 7 MANDATORY PERSIAN LIVE QUALITY SCENARIOS ====================

    @Test
    fun persianLiveScenario1_simpleGreeting_usesAutoPersianFirstAndBansFillerLoops() {
        val instruction = GeminiLiveEngine.buildLiveSystemInstruction(
            languageMode = LiveLanguageMode.AUTO_PERSIAN_FIRST,
            languageCode = "fa-IR"
        )
        assertTrue(instruction.contains("فارسی معیار"))
        assertTrue(instruction.contains("درسته"))
        assertTrue(instruction.contains("حتماً"))
        assertTrue(instruction.contains("چطور می‌توانم کمک کنم"))

        val merged = GeminiLiveEngine.mergeTranscriptDelta(
            "سلام، امروز می‌خواهم",
            "درباره هوش مصنوعی با تو صحبت کنم."
        )
        assertEquals("سلام، امروز می‌خواهم درباره هوش مصنوعی با تو صحبت کنم.", merged)
    }

    @Test
    fun persianLiveScenario2_technicalConcreteComparison_orderedPlaybackQueueDrainsBeforeTurnComplete() = runBlocking {
        // Scenario 2: "تفاوت بتن تیپ ۵ و بتن تیپ ۲ در محیط‌های دارای سولفات چیست؟"
        val coordinator = LiveTurnCoordinator()
        val playedChunks = mutableListOf<ByteArray>()
        var turnFinishedCount = 0

        val chunk1 = byteArrayOf(1, 2, 3, 4)
        val chunk2 = byteArrayOf(5, 6, 7, 8)
        val chunk3 = byteArrayOf(9, 10, 11, 12)

        coordinator.startPlaybackLoop(
            scope = this,
            writePcm = { bytes ->
                delay(25L) // Simulate blocking AudioTrack.write()
                playedChunks.add(bytes)
            },
            onTurnPlaybackCompleted = {
                turnFinishedCount++
            }
        )

        coordinator.onAudioChunkReceived(chunk1)
        coordinator.onAudioChunkReceived(chunk2)
        // generationComplete arrives BEFORE chunk3 and turnComplete — MUST NOT cut playback
        coordinator.onGenerationComplete()
        assertEquals(LiveTurnPhase.GENERATION_COMPLETE_DRAINING, coordinator.phase)
        assertEquals(0, turnFinishedCount)

        coordinator.onAudioChunkReceived(chunk3)
        val immediateDone = coordinator.onTurnComplete()
        // Because chunks are still playing, turn MUST NOT be marked finished yet
        assertFalse(immediateDone)
        assertEquals(0, turnFinishedCount)

        // Wait until ordered queue fully drains
        delay(160L)
        assertEquals(3, playedChunks.size)
        assertArrayEquals(chunk1, playedChunks[0])
        assertArrayEquals(chunk2, playedChunks[1])
        assertArrayEquals(chunk3, playedChunks[2])
        assertEquals(1, turnFinishedCount)
        assertEquals(LiveTurnPhase.IDLE, coordinator.phase)

        coordinator.stop()
    }

    @Test
    fun persianLiveScenario3_multiPartWastewaterEnergy_completesBothPartsSequentially() = runBlocking {
        // Scenario 3: "می‌خواهم مصرف انرژی یک تصفیه‌خانه فاضلاب را کاهش بدهم؛ اول درباره هوادهی توضیح بده و بعد درباره پمپاژ."
        val instruction = GeminiLiveEngine.buildLiveSystemInstruction(LiveLanguageMode.PERSIAN)
        assertTrue(instruction.contains("multiple parts"))
        assertTrue(instruction.contains("complete logical conclusion"))

        val coordinator = LiveTurnCoordinator()
        val playedOrder = mutableListOf<Int>()
        var completed = false
        coordinator.startPlaybackLoop(
            scope = this,
            writePcm = { bytes ->
                delay(15L)
                playedOrder.add(bytes[0].toInt())
            },
            onTurnPlaybackCompleted = { completed = true }
        )

        // Part 1 (aeration) + Part 2 (pumping) chunks
        for (i in 1..6) {
            coordinator.onAudioChunkReceived(byteArrayOf(i.toByte(), 0))
        }
        coordinator.onTurnComplete()
        delay(180L)

        assertEquals(listOf(1, 2, 3, 4, 5, 6), playedOrder)
        assertTrue(completed)
        coordinator.stop()
    }

    @Test
    fun persianLiveScenario4_naturalMidSentencePauses_doNotCutSpeechPrematurely() {
        // Default Persian VAD hangover is 1600ms so a 1000ms pause between clauses keeps speech active
        val defaultSettings = VadSettings()
        assertEquals(1600L, defaultSettings.silenceHangoverMs)
        assertEquals(5, defaultSettings.prefixBufferFrames)

        val vad = VoiceActivityDetector()
        val voiceFrame = createPcm16Frame(amplitude = 6000)
        val pauseFrame = createPcm16Frame(amplitude = 15)

        // User starts speaking first clause (2 consecutive active frames trigger VAD onset debounce)
        vad.processFrame(voiceFrame, frameDurationMs = 100L, settings = defaultSettings)
        val onset = vad.processFrame(voiceFrame, frameDurationMs = 100L, settings = defaultSettings)
        assertTrue(onset.speechStartedNow)
        assertEquals(VadState.SPEECH_STARTED, onset.state)

        // User pauses for 1000ms mid-sentence (10 x 100ms frames) — must NOT trigger SPEECH_ENDED
        var endedDuringMidPause = false
        repeat(10) {
            val d = vad.processFrame(pauseFrame, frameDurationMs = 100L, settings = defaultSettings)
            if (d.speechEndedNow || d.state == VadState.SPEECH_ENDED) {
                endedDuringMidPause = true
            }
        }
        assertFalse("1000ms natural Persian mid-sentence pause must not trigger premature end-of-speech", endedDuringMidPause)

        // User resumes second clause seamlessly
        val resumed = vad.processFrame(voiceFrame, frameDurationMs = 100L, settings = defaultSettings)
        assertEquals(VadState.SPEAKING, resumed.state)

        // After user truly finishes (>= 1600ms silence), SPEECH_ENDED fires cleanly
        var endedAfterFullSilence = false
        repeat(17) {
            val d = vad.processFrame(pauseFrame, frameDurationMs = 100L, settings = defaultSettings)
            if (d.speechEndedNow) endedAfterFullSilence = true
        }
        assertTrue(endedAfterFullSilence)
    }

    @Test
    fun persianLiveScenario5_mixedPersianAndEnglishTechnicalTerms_preservedAccurately() {
        val autoInstruction = GeminiLiveEngine.buildLiveSystemInstruction(LiveLanguageMode.AUTO_PERSIAN_FIRST)
        assertTrue(autoInstruction.contains("اصطلاحات تخصصی انگلیسی"))

        val persianInstruction = GeminiLiveEngine.buildLiveSystemInstruction(LiveLanguageMode.PERSIAN)
        assertTrue(persianInstruction.contains("Wastewater Treatment Plant"))
        assertTrue(persianInstruction.contains("Blower"))

        var transcript = ""
        val deltas = listOf(
            "در طراحی یک",
            "Wastewater Treatment Plant",
            "چطور می‌توانیم مصرف انرژی",
            "Blowerها را کاهش بدهیم",
            "؟"
        )
        deltas.forEach { delta ->
            transcript = GeminiLiveEngine.mergeTranscriptDelta(transcript, delta)
        }
        assertEquals(
            "در طراحی یک Wastewater Treatment Plant چطور می‌توانیم مصرف انرژی Blowerها را کاهش بدهیم؟",
            transcript
        )
    }

    @Test
    fun persianLiveScenario6_midAnswerBargeIn_flushesAudioWithoutDroppingSessionOrHistory() = runBlocking {
        val coordinator = LiveTurnCoordinator()
        val played = mutableListOf<Int>()
        var flushCalled = 0

        coordinator.startPlaybackLoop(
            scope = this,
            writePcm = { bytes ->
                delay(40L)
                played.add(bytes[0].toInt())
            }
        )

        // Model starts speaking a long answer (5 chunks)
        for (i in 1..5) {
            coordinator.onAudioChunkReceived(byteArrayOf(i.toByte(), 0))
        }
        delay(20L) // First chunk in flight

        val epochBefore = coordinator.activeTurnEpoch
        // User interrupts mid-answer ("صبر کن، فقط بخش هوادهی را توضیح بده")
        coordinator.onInterrupted { flushCalled++ }

        assertEquals(1, flushCalled)
        assertEquals(0, coordinator.pendingChunkCount)
        assertEquals(LiveTurnPhase.INTERRUPTED, coordinator.phase)
        assertTrue(coordinator.activeTurnEpoch > epochBefore)

        // Next answer on the SAME continuous session plays cleanly without interference from flushed turn
        val nextChunk = byteArrayOf(99, 0)
        coordinator.onAudioChunkReceived(nextChunk)
        coordinator.onTurnComplete()
        delay(100L)

        assertTrue(played.contains(99))
        assertFalse("Flushed trailing chunks from interrupted turn must not play", played.contains(5))
        coordinator.stop()
    }

    @Test
    fun persianLiveScenario7_multiTurnContinuity_preservesMultipleTurnsAcrossFollowUps() = runBlocking {
        val coordinator = LiveTurnCoordinator()
        val completedTurns = mutableListOf<Int>()
        var turnCounter = 0

        coordinator.startPlaybackLoop(
            scope = this,
            writePcm = { delay(10L) },
            onTurnPlaybackCompleted = {
                turnCounter++
                completedTurns.add(turnCounter)
            }
        )

        // Turn 1 -> Turn 2 -> Turn 3 on one continuous coordinator (same LiveSession)
        repeat(3) { idx ->
            coordinator.onAudioChunkReceived(byteArrayOf((idx + 1).toByte(), 1))
            coordinator.onTurnComplete()
            delay(50L)
        }

        assertEquals(listOf(1, 2, 3), completedTurns)
        assertEquals(LiveTurnPhase.IDLE, coordinator.phase)

        val enInstruction = GeminiLiveEngine.buildLiveSystemInstruction(LiveLanguageMode.ENGLISH, "en-US")
        assertTrue(enInstruction.contains("Preserve full multi-turn conversation context"))
        coordinator.stop()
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
