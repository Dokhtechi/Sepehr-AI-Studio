package com.example.data.ai

import android.util.Log
import com.example.data.media.PreparedInlinePart
import com.example.data.telemetry.ApiUsageMonitor
import com.example.domain.contract.ClientQuotaGuard
import com.example.domain.contract.QuotaDecision
import com.example.domain.model.ChatMessageDoc
import com.example.domain.model.ChatMessageStatus
import com.example.domain.model.ChatSessionConfig
import com.example.domain.model.GeminiErrorCategory
import com.example.domain.model.ModelSpec
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

data class GroundingWebSource(
    val title: String,
    val uri: String
)

data class StreamAttemptSpec(
    val modelSpec: ModelSpec,
    val googleSearchEnabled: Boolean,
    val isFailover: Boolean,
    val searchDroppedDueToQuota: Boolean
)

sealed interface GeminiStreamUpdate {
    data class Started(val modelId: String, val usedFailover: Boolean) : GeminiStreamUpdate
    data class Delta(val accumulatedText: String, val modelId: String, val usedFailover: Boolean) :
        GeminiStreamUpdate

    data class Completed(
        val fullText: String,
        val modelId: String,
        val usedFailover: Boolean
    ) : GeminiStreamUpdate
}

class GeminiChatEngine(
    private val quotaGuard: ClientQuotaGuard,
    private val usageMonitor: ApiUsageMonitor? = null
) {

    /**
     * Streams a real multi-turn multimodal Gemini response via Firebase AI Logic
     * (Gemini Developer API backend) with Smart Google Search Grounding (`AUTO` / `ON` / `OFF`),
     * Registry-validated ThinkingConfig, bounded Exponential Backoff with Jitter for transient
     * HTTP 429/503 errors, real API Usage Monitor tracking, and automatic Search-quota fallback
     * so normal chat ALWAYS continues even if live Search Grounding quota is temporarily exhausted.
     */
    fun streamTurn(
        primarySpec: ModelSpec,
        fallbackSpecs: List<ModelSpec>,
        config: ChatSessionConfig,
        historyMessages: List<ChatMessageDoc>,
        userPrompt: String,
        preparedParts: List<PreparedInlinePart>
    ): Flow<GeminiStreamUpdate> = flow {
        when (val decision = quotaGuard.tryAcquire()) {
            is QuotaDecision.Allowed -> Unit
            is QuotaDecision.Throttled -> {
                val seconds = (decision.retryAfterMs / 1000L).coerceAtLeast(1L)
                throw IllegalStateException("Rate limit guard active. Please wait ${seconds}s before sending another request.")
            }
        }

        val clampedPrimaryConfig = config.clampForModel(primarySpec)
        val shouldUseSearchForTurn = SearchIntentDetector.shouldAttachGoogleSearch(
            mode = clampedPrimaryConfig.effectiveSearchMode(),
            userPrompt = userPrompt,
            hasMediaAttachments = preparedParts.isNotEmpty()
        )
        val sdkHistory = buildSdkHistory(historyMessages)
        val userTurnContent = buildUserTurnContent(userPrompt, preparedParts)
        val attempts = buildAttemptPlan(
            primarySpec = primarySpec,
            fallbackSpecs = fallbackSpecs,
            googleSearchEnabled = shouldUseSearchForTurn
        )

        var lastError: Exception? = null
        var hadTimeout = false

        for ((index, attempt) in attempts.withIndex()) {
            if (hadTimeout && index > 1) break

            val attemptConfig = clampedPrimaryConfig.copy(
                modelId = attempt.modelSpec.id,
                thinkingLevel = if (attempt.modelSpec.apiModelId == primarySpec.apiModelId) {
                    clampedPrimaryConfig.thinkingLevel
                } else {
                    attempt.modelSpec.defaultThinkingLevel
                },
                googleSearchEnabled = attempt.googleSearchEnabled
            ).clampForModel(attempt.modelSpec)

            val timeoutMs = if (index == 0) PRIMARY_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
            val maxTransientRetries = if (index == 0 && !attempt.googleSearchEnabled) MAX_TRANSIENT_BACKOFF_RETRIES else 0

            var transientRetry = 0
            while (true) {
                val buffer = StringBuilder()
                val sources = LinkedHashMap<String, GroundingWebSource>()
                val queries = LinkedHashSet<String>()
                var emittedAnyText = false
                var reportedPromptTokens: Int? = null
                var reportedOutputTokens: Int? = null
                var reportedTotalTokens: Int? = null

                try {
                    usageMonitor?.recordRequest(
                        modelId = attempt.modelSpec.apiModelId,
                        usedGoogleSearch = attempt.googleSearchEnabled
                    )
                    emit(GeminiStreamUpdate.Started(attempt.modelSpec.apiModelId, usedFailover = attempt.isFailover))
                    val model = createGenerativeModel(
                        spec = attempt.modelSpec,
                        config = attemptConfig,
                        searchDroppedDueToQuota = attempt.searchDroppedDueToQuota
                    )
                    withTimeout(timeoutMs) {
                        val chat = model.startChat(history = sdkHistory)
                        chat.sendMessageStream(userTurnContent).collect { chunk ->
                            collectGroundingMetadata(chunk, sources, queries)
                            chunk.usageMetadata?.let { meta ->
                                if (meta.promptTokenCount > 0) reportedPromptTokens = meta.promptTokenCount
                                meta.candidatesTokenCount?.takeIf { it > 0 }?.let { reportedOutputTokens = it }
                                if (meta.totalTokenCount > 0) reportedTotalTokens = meta.totalTokenCount
                            }
                            val delta = chunk.text
                            if (!delta.isNullOrEmpty()) {
                                emittedAnyText = true
                                buffer.append(delta)
                                emit(
                                    GeminiStreamUpdate.Delta(
                                        accumulatedText = buffer.toString(),
                                        modelId = attempt.modelSpec.apiModelId,
                                        usedFailover = attempt.isFailover
                                    )
                                )
                            }
                        }
                    }
                    usageMonitor?.recordReportedTokens(
                        promptTokens = reportedPromptTokens,
                        outputTokens = reportedOutputTokens,
                        totalTokens = reportedTotalTokens
                    )

                    val resultText = appendGroundingFooter(
                        bodyText = buffer.toString(),
                        sources = sources.values.toList(),
                        queries = queries.toList(),
                        searchDroppedDueToQuota = attempt.searchDroppedDueToQuota
                    )
                    if (resultText.isBlank()) {
                        throw IllegalStateException("Model ${attempt.modelSpec.apiModelId} returned an empty response.")
                    }
                    emit(
                        GeminiStreamUpdate.Completed(
                            fullText = resultText,
                            modelId = attempt.modelSpec.apiModelId,
                            usedFailover = attempt.isFailover
                        )
                    )
                    return@flow
                } catch (e: TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                    lastError = e
                    hadTimeout = true
                    usageMonitor?.recordError(GeminiErrorCategory.TIMEOUT, e.message)
                    if (emittedAnyText || index == attempts.lastIndex) {
                        throw e
                    }
                    Log.w(TAG, "Attempt ${index + 1} (${attempt.modelSpec.apiModelId}) timed out; failing over", e)
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    val classified = GeminiErrorClassifier.classify(
                        throwable = e,
                        activeModelId = attempt.modelSpec.apiModelId,
                        availableFallbackModelIds = fallbackSpecs.map { it.apiModelId },
                        usedGoogleSearch = attempt.googleSearchEnabled
                    )
                    usageMonitor?.recordError(
                        category = classified.category,
                        detail = classified.technicalDetail,
                        isHttp429 = classified.category == GeminiErrorCategory.RATE_LIMIT ||
                            e.message.orEmpty().contains("429")
                    )

                    // Bounded exponential backoff with jitter ONLY for transient HTTP 429/503 (never daily quota / billing)
                    if (!emittedAnyText &&
                        classified.isRetryableWithBackoff &&
                        transientRetry < maxTransientRetries
                    ) {
                        val backoffMs = GeminiErrorClassifier.computeBackoffDelayMs(transientRetry)
                        transientRetry++
                        Log.w(
                            TAG,
                            "Transient ${classified.category} on ${attempt.modelSpec.apiModelId}; backoff retry $transientRetry/$maxTransientRetries after ${backoffMs}ms"
                        )
                        delay(backoffMs)
                        continue
                    }

                    val canFailover = !emittedAnyText &&
                        index < attempts.lastIndex &&
                        GeminiErrorClassifier.isTransientFailoverEligible(e)
                    if (!canFailover) {
                        throw e
                    }
                    Log.w(
                        TAG,
                        "Attempt ${index + 1} (${attempt.modelSpec.apiModelId}, search=${attempt.googleSearchEnabled}, cat=${classified.category}) rotating to next attempt",
                        e
                    )
                    break
                }
            }
        }

        throw lastError ?: IllegalStateException("All Gemini failover attempts failed.")
    }

    private fun createGenerativeModel(
        spec: ModelSpec,
        config: ChatSessionConfig,
        searchDroppedDueToQuota: Boolean = false
    ): GenerativeModel {
        val resolvedThinking = resolveThinkingLevel(spec, config.thinkingLevel)
        val genConfig = generationConfig {
            temperature = config.temperature
            topP = config.topP
            topK = config.topK
            maxOutputTokens = config.maxOutputTokens
            if (resolvedThinking != null) {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = resolvedThinking
                }
            }
        }

        val combinedSystemText = buildEffectiveSystemInstruction(
            userInstruction = config.systemInstruction,
            googleSearchEnabled = config.googleSearchEnabled,
            searchDroppedDueToQuota = searchDroppedDueToQuota
        )
        val systemContent = combinedSystemText?.let { sysText -> content { text(sysText) } }

        val activeTools = if (config.googleSearchEnabled) {
            listOf(Tool.googleSearch())
        } else {
            null
        }

        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = spec.apiModelId,
            generationConfig = genConfig,
            tools = activeTools,
            systemInstruction = systemContent
        )
    }

    private fun collectGroundingMetadata(
        chunk: GenerateContentResponse,
        sourcesOut: LinkedHashMap<String, GroundingWebSource>,
        queriesOut: LinkedHashSet<String>
    ) {
        val metadata = chunk.candidates.firstOrNull()?.groundingMetadata ?: return
        metadata.webSearchQueries.forEach { query ->
            val clean = query.trim()
            if (clean.isNotEmpty()) queriesOut.add(clean)
        }
        metadata.groundingChunks.forEach { groundingChunk ->
            val web = groundingChunk.web ?: return@forEach
            val uri = web.uri?.trim().orEmpty()
            if (uri.startsWith("https://") || uri.startsWith("http://")) {
                val title = web.title?.trim()?.takeIf { it.isNotEmpty() }
                    ?: web.domain?.trim()?.takeIf { it.isNotEmpty() }
                    ?: uri
                sourcesOut.putIfAbsent(uri, GroundingWebSource(title = title, uri = uri))
            }
        }
    }

    private fun buildSdkHistory(messages: List<ChatMessageDoc>): List<Content> {
        val validMessages = messages.filter { msg ->
            msg.parsedStatus() != ChatMessageStatus.ERROR && msg.text.isNotBlank()
        }
        val normalized = mutableListOf<Content>()
        var expectedRole: String? = null
        for (msg in validMessages) {
            val role = if (msg.role == "model") "model" else "user"
            if (normalized.isEmpty() && role != "user") continue
            if (role == expectedRole) continue
            normalized.add(content(role = role) { text(msg.text) })
            expectedRole = role
        }
        if (normalized.isNotEmpty() && normalized.last().role == "user") {
            normalized.removeAt(normalized.lastIndex)
        }
        return normalized
    }

    private fun buildUserTurnContent(
        userPrompt: String,
        parts: List<PreparedInlinePart>
    ): Content = content(role = "user") {
        parts.forEach { part ->
            when (part) {
                is PreparedInlinePart.TextSnippet -> {
                    text("--- Attached file: ${part.fileName} ---\n${part.content}\n--- End of ${part.fileName} ---")
                }
                is PreparedInlinePart.BinaryInline -> {
                    inlineData(part.bytes, part.mimeType)
                }
            }
        }
        val trimmedPrompt = userPrompt.trim()
        if (trimmedPrompt.isNotEmpty()) {
            text(trimmedPrompt)
        } else if (parts.isNotEmpty()) {
            val hasAudioOnly = parts.all { it is PreparedInlinePart.BinaryInline && it.mimeType.startsWith("audio/") }
            if (hasAudioOnly) {
                text("Listen carefully to the user's voice message and respond directly, naturally, and helpfully in the same language they spoke.")
            } else {
                text("Please analyze the attached file(s) thoroughly.")
            }
        }
    }

    companion object {
        private const val TAG = "GeminiChatEngine"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 30_000L
        private const val MAX_TRANSIENT_BACKOFF_RETRIES = 2

        /**
         * Builds a quota-resilient attempt cascade:
         * - Primary model with requested Search setting
         * - Fallback model with Search enabled (if requested) to survive per-model RPM caps
         * - Primary & lightweight fallback WITHOUT Search if Search Grounding quota is exhausted
         */
        fun buildAttemptPlan(
            primarySpec: ModelSpec,
            fallbackSpecs: List<ModelSpec>,
            googleSearchEnabled: Boolean
        ): List<StreamAttemptSpec> {
            val plan = mutableListOf<StreamAttemptSpec>()
            val seen = mutableSetOf<Pair<String, Boolean>>()
            fun addUnique(spec: ModelSpec, search: Boolean, isFailover: Boolean, droppedSearch: Boolean) {
                val key = spec.apiModelId to search
                if (seen.add(key)) {
                    plan.add(
                        StreamAttemptSpec(
                            modelSpec = spec,
                            googleSearchEnabled = search,
                            isFailover = isFailover,
                            searchDroppedDueToQuota = droppedSearch
                        )
                    )
                }
            }

            addUnique(primarySpec, googleSearchEnabled, isFailover = false, droppedSearch = false)

            val distinctFallbacks = fallbackSpecs
                .filter { it.apiModelId != primarySpec.apiModelId }
                .distinctBy { it.apiModelId }

            if (googleSearchEnabled) {
                distinctFallbacks.firstOrNull()?.let { fb ->
                    addUnique(fb, search = true, isFailover = true, droppedSearch = false)
                }
                addUnique(primarySpec, search = false, isFailover = true, droppedSearch = true)
                distinctFallbacks.forEach { fb ->
                    addUnique(fb, search = false, isFailover = true, droppedSearch = true)
                }
            } else {
                distinctFallbacks.forEach { fb ->
                    addUnique(fb, search = false, isFailover = true, droppedSearch = false)
                }
            }

            return plan
        }

        fun buildEffectiveSystemInstruction(
            userInstruction: String,
            googleSearchEnabled: Boolean,
            todayIsoDate: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
            searchDroppedDueToQuota: Boolean = false
        ): String? {
            val trimmedUser = userInstruction.trim()
            val runtimeNote = when {
                googleSearchEnabled ->
                    "Current date: $todayIsoDate. Live Google Search grounding is enabled. " +
                        "For recent events, news, current facts, or time-sensitive questions, actively use Google Search to verify up-to-date information instead of claiming your knowledge is outdated."
                searchDroppedDueToQuota ->
                    "Live Google Search grounding is temporarily unavailable because the Search quota was reached. " +
                        "Answer helpfully using your base knowledge, explicitly clarify that live web search is temporarily unavailable right now, and NEVER present outdated facts as live real-time news."
                else -> null
            }
            return when {
                runtimeNote == null -> trimmedUser.takeIf { it.isNotEmpty() }
                trimmedUser.isEmpty() -> runtimeNote
                else -> "$trimmedUser\n\n$runtimeNote"
            }
        }

        fun appendGroundingFooter(
            bodyText: String,
            sources: List<GroundingWebSource>,
            queries: List<String>,
            searchDroppedDueToQuota: Boolean = false
        ): String {
            val cleanBody = bodyText.trimEnd()
            if (cleanBody.isBlank()) return bodyText
            val isPersian = cleanBody.any { it in '\u0600'..'\u06FF' }

            if (sources.isEmpty() && queries.isEmpty()) {
                return if (searchDroppedDueToQuota) {
                    val note = if (isPersian) {
                        "\n\n---\n*توجه: سهمیه جستجوی زنده گوگل موقتاً تکمیل شده است؛ این پاسخ از دانش پایه مدل (بدون جستجوی وب زنده) تولید شد و گفت‌وگوی عادی همچنان فعال است.*"
                    } else {
                        "\n\n---\n*Note: Live Google Search grounding quota is temporarily reached; this answer used base model knowledge without live web search while normal chat remains active.*"
                    }
                    cleanBody + note
                } else {
                    bodyText
                }
            }

            val sb = StringBuilder(cleanBody)
            sb.append("\n\n---\n")
            if (sources.isNotEmpty()) {
                val heading = if (isPersian) "**منابع جستجوی گوگل (Google Search):**" else "**Google Search Sources:**"
                sb.append(heading).append("\n")
                sources.take(6).forEach { src ->
                    val safeTitle = src.title
                        .replace("[", "(")
                        .replace("]", ")")
                        .replace("\n", " ")
                        .take(100)
                    sb.append("- [").append(safeTitle).append("](").append(src.uri).append(")\n")
                }
            }
            if (queries.isNotEmpty()) {
                val queryLabel = if (isPersian) "عبارت‌های جستجو:" else "Search queries:"
                sb.append("\n*").append(queryLabel).append(" ")
                    .append(queries.take(4).joinToString(" · "))
                    .append("*")
            }
            return sb.toString().trimEnd()
        }

        fun resolveThinkingLevel(spec: ModelSpec, requested: String): ThinkingLevel? {
            if (spec.thinkingLevels.isEmpty()) return null
            val safeName = if (requested in spec.thinkingLevels) {
                requested
            } else {
                spec.defaultThinkingLevel
            }
            return when (safeName.uppercase()) {
                "MINIMAL" -> ThinkingLevel.MINIMAL
                "LOW" -> ThinkingLevel.LOW
                "MEDIUM" -> ThinkingLevel.MEDIUM
                "HIGH" -> ThinkingLevel.HIGH
                else -> null
            }
        }
    }
}
