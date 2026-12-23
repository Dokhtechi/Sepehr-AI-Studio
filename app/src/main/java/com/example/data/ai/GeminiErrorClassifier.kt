package com.example.data.ai

import com.example.domain.model.ClassifiedGeminiError
import com.example.domain.model.GeminiErrorCategory
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

object GeminiErrorClassifier {

    private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|402|403|404)\\b")
    private val TRANSIENT_PHRASES = listOf(
        "unavailable",
        "overloaded",
        "high demand",
        "resource exhausted",
        "resource_exhausted",
        "quota",
        "rate limit",
        "too many requests",
        "deadline exceeded"
    )
    private val SEARCH_GROUNDING_MARKERS = listOf(
        "grounding",
        "google_search",
        "google search",
        "search_grounding",
        "search grounding",
        "search quota",
        "web_search",
        "web search"
    )
    private val DAILY_QUOTA_MARKERS = listOf(
        "per day",
        "daily",
        "rpd",
        "requestsperday",
        "generate_requests_per_model_per_day",
        "free_tier_requests"
    )
    private val BILLING_MARKERS = listOf(
        "billing",
        "payment required",
        "402",
        "credit exhausted",
        "spending cap",
        "account disabled",
        "enable billing"
    )

    /**
     * Bounded Exponential Backoff with Jitter for transient HTTP 429 (RPM) / 503 errors ONLY.
     * Never used for infinite retries, billing errors, or exhausted daily (RPD) quotas.
     */
    fun computeBackoffDelayMs(
        retryIndex: Int,
        baseDelayMs: Long = 800L,
        maxDelayMs: Long = 4_000L,
        jitterFraction: Double = 0.25,
        randomUnit: Double = Random.nextDouble()
    ): Long {
        val safeAttempt = retryIndex.coerceIn(0, 4)
        val exponential = baseDelayMs * (1L shl safeAttempt)
        val capped = min(exponential, maxDelayMs)
        val clampedRand = randomUnit.coerceIn(0.0, 1.0)
        val jitter = (capped * jitterFraction.coerceIn(0.0, 0.5) * clampedRand).toLong()
        return capped + jitter
    }

    fun isTransientFailoverEligible(throwable: Throwable): Boolean {
        if (throwable is TimeoutCancellationException) return true
        if (throwable is CancellationException) return false
        val msg = throwable.message.orEmpty().lowercase()
        if (BILLING_MARKERS.any { it in msg }) return false
        if (throwable is RequestTimeoutException || throwable is QuotaExceededException) return true
        if (throwable is ServerException) {
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || "resource_exhausted" in msg
    }

    fun isTransientBackoffRetryEligible(throwable: Throwable, usedGoogleSearch: Boolean = false): Boolean {
        if (throwable is CancellationException) return false
        val classified = classify(throwable, activeModelId = "", availableFallbackModelIds = emptyList(), usedGoogleSearch = usedGoogleSearch)
        return classified.isRetryableWithBackoff
    }

    fun classify(
        throwable: Throwable,
        activeModelId: String,
        availableFallbackModelIds: List<String>,
        usedGoogleSearch: Boolean = false
    ): ClassifiedGeminiError {
        val raw = throwable.message.orEmpty()
        val msg = raw.lowercase()
        val suggestedFallback = availableFallbackModelIds
            .firstOrNull { it != activeModelId }

        val mentionsSearchGrounding = SEARCH_GROUNDING_MARKERS.any { it in msg }
        val mentionsDailyQuota = DAILY_QUOTA_MARKERS.any { it in msg }
        val mentionsBilling = BILLING_MARKERS.any { it in msg }
        val is429 = "429" in msg || "rate limit" in msg || "too many requests" in msg || "per minute" in msg || "rpm" in msg
        val isQuotaExhausted = throwable is QuotaExceededException || "resource_exhausted" in msg || "quota" in msg

        return when {
            throwable is TimeoutCancellationException ||
                throwable is RequestTimeoutException ||
                throwable is SocketTimeoutException ||
                "deadline exceeded" in msg ||
                "timed out" in msg -> ClassifiedGeminiError(
                category = GeminiErrorCategory.TIMEOUT,
                technicalDetail = raw.ifBlank { "Request timed out" },
                suggestedFallbackModelId = suggestedFallback,
                retryable = true,
                isRetryableWithBackoff = false
            )

            throwable is UnknownHostException ||
                throwable is ConnectException ||
                throwable is SocketException ||
                (throwable is IOException && ("network" in msg || "unable to resolve host" in msg)) ->
                ClassifiedGeminiError(
                    category = GeminiErrorCategory.NETWORK,
                    technicalDetail = raw.ifBlank { "Network unreachable" },
                    retryable = true,
                    isRetryableWithBackoff = false
                )

            "413" in msg || "payload too large" in msg || "request entity too large" in msg ||
                ("exceeds" in msg && "20" in msg) -> ClassifiedGeminiError(
                category = GeminiErrorCategory.FILE_TOO_LARGE,
                technicalDetail = raw.ifBlank { "Attachment exceeds inline payload limit (20 MB)" },
                retryable = false,
                isRetryableWithBackoff = false
            )

            "unsupported mime" in msg || "unsupported media" in msg || ("mime type" in msg && "not supported" in msg) ->
                ClassifiedGeminiError(
                    category = GeminiErrorCategory.UNSUPPORTED_MEDIA,
                    technicalDetail = raw.ifBlank { "Unsupported file format for this model" },
                    retryable = false,
                    isRetryableWithBackoff = false
                )

            "404" in msg ||
                ("model" in msg && ("not found" in msg || "deprecated" in msg || "not supported for generatecontent" in msg)) ->
                ClassifiedGeminiError(
                    category = GeminiErrorCategory.MODEL_NOT_FOUND,
                    technicalDetail = raw.ifBlank { "Model $activeModelId is unavailable" },
                    suggestedFallbackModelId = suggestedFallback,
                    retryable = false,
                    isRetryableWithBackoff = false
                )

            "401" in msg || "unauthenticated" in msg || "invalid credentials" in msg ->
                ClassifiedGeminiError(
                    category = GeminiErrorCategory.AUTH,
                    technicalDetail = raw.ifBlank { "Authentication expired or invalid" },
                    retryable = false,
                    isRetryableWithBackoff = false
                )

            mentionsBilling ->
                ClassifiedGeminiError(
                    category = GeminiErrorCategory.BILLING_REQUIRED,
                    technicalDetail = raw.ifBlank { "Billing or Cloud credit configuration required on project" },
                    retryable = false,
                    isRetryableWithBackoff = false
                )

            "403" in msg || "app check" in msg || "permission_denied" in msg || "permission denied" in msg ->
                ClassifiedGeminiError(
                    category = GeminiErrorCategory.PERMISSION_DENIED,
                    technicalDetail = raw.ifBlank { "Access denied or App Check attestation failed" },
                    retryable = false,
                    isRetryableWithBackoff = false
                )

            // Search Grounding quota exhaustion is strictly separated from standard Gemini model quota
            (mentionsSearchGrounding && (isQuotaExhausted || is429)) ||
                (usedGoogleSearch && isQuotaExhausted && !mentionsDailyQuota) ->
                ClassifiedGeminiError(
                    category = GeminiErrorCategory.SEARCH_GROUNDING_QUOTA,
                    technicalDetail = raw.ifBlank { "Google Search Grounding quota reached; standard Gemini chat remains available." },
                    suggestedFallbackModelId = suggestedFallback,
                    retryable = true,
                    isRetryableWithBackoff = false,
                    isSearchGroundingRelated = true
                )

            // Daily / hard quota exhaustion (RESOURCE_EXHAUSTED / QuotaExceededException) -> do NOT spin-retry with backoff
            isQuotaExhausted && (mentionsDailyQuota || !is429) -> ClassifiedGeminiError(
                category = GeminiErrorCategory.QUOTA_EXCEEDED,
                technicalDetail = raw.ifBlank { "Gemini model quota exhausted (RESOURCE_EXHAUSTED)" },
                suggestedFallbackModelId = suggestedFallback,
                retryable = true,
                isRetryableWithBackoff = false
            )

            // Transient HTTP 429 / RPM rate limit -> eligible for bounded exponential backoff + jitter
            is429 -> ClassifiedGeminiError(
                category = GeminiErrorCategory.RATE_LIMIT,
                technicalDetail = raw.ifBlank { "Too many requests (HTTP 429 / RPM limit)" },
                suggestedFallbackModelId = suggestedFallback,
                retryable = true,
                isRetryableWithBackoff = true
            )

            throwable is ServerException ||
                "500" in msg || "502" in msg || "503" in msg || "504" in msg || "overloaded" in msg ->
                ClassifiedGeminiError(
                    category = GeminiErrorCategory.SERVER_ERROR,
                    technicalDetail = raw.ifBlank { "Gemini backend temporarily unavailable" },
                    suggestedFallbackModelId = suggestedFallback,
                    retryable = true,
                    isRetryableWithBackoff = "503" in msg || "overloaded" in msg || "unavailable" in msg
                )

            else -> ClassifiedGeminiError(
                category = GeminiErrorCategory.UNKNOWN,
                technicalDetail = raw.ifBlank { throwable::class.java.simpleName },
                retryable = true,
                isRetryableWithBackoff = false
            )
        }
    }
}
