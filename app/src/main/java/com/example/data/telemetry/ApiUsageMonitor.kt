package com.example.data.telemetry

import android.content.Context
import android.content.SharedPreferences
import com.example.domain.model.GeminiErrorCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Real-time client-side API Usage Monitor.
 *
 * Strict integrity contract:
 * - Counts ONLY genuine requests dispatched by this app, strictly separating standard Gemini
 *   requests from requests that actually attached Google Search Grounding (`Tool.googleSearch()`).
 * - Tracks HTTP 429 rate-limit hits, Search quota exhaustion, model quota exhaustion, and billing errors.
 * - Accumulates input/output/total tokens ONLY when `response.usageMetadata` is actually returned
 *   by the Gemini API (`hasApiReportedTokens == true`). Never fabricates or estimates token counts.
 * - Never fabricates billing/credit balances (billing status must be verified in Google Cloud Console).
 */
data class ApiUsageSnapshot(
    val standardGeminiRequests: Long = 0L,
    val searchGroundingRequests: Long = 0L,
    val http429Errors: Long = 0L,
    val searchQuotaExhaustedEvents: Long = 0L,
    val modelQuotaExhaustedEvents: Long = 0L,
    val billingErrors: Long = 0L,
    val lastModelId: String = "",
    val requestsByModel: Map<String, Long> = emptyMap(),
    val reportedPromptTokens: Long = 0L,
    val reportedOutputTokens: Long = 0L,
    val reportedTotalTokens: Long = 0L,
    val hasApiReportedTokens: Boolean = false,
    val lastErrorCategory: GeminiErrorCategory? = null,
    val lastErrorDetail: String? = null,
    val lastUpdatedMillis: Long = 0L
) {
    val totalRequests: Long
        get() = standardGeminiRequests + searchGroundingRequests
}

class ApiUsageMonitor(
    context: Context? = null
) {
    private val prefs: SharedPreferences? = context?.applicationContext
        ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _snapshot = MutableStateFlow(loadInitial())
    val snapshot: StateFlow<ApiUsageSnapshot> = _snapshot.asStateFlow()

    fun recordRequest(modelId: String, usedGoogleSearch: Boolean) {
        val cleanModel = modelId.trim().ifBlank { "unknown" }
        synchronized(lock) {
            val cur = _snapshot.value
            val updatedByModel = cur.requestsByModel.toMutableMap()
            updatedByModel[cleanModel] = (updatedByModel[cleanModel] ?: 0L) + 1L
            val next = cur.copy(
                standardGeminiRequests = cur.standardGeminiRequests + if (usedGoogleSearch) 0L else 1L,
                searchGroundingRequests = cur.searchGroundingRequests + if (usedGoogleSearch) 1L else 0L,
                lastModelId = cleanModel,
                requestsByModel = updatedByModel,
                lastUpdatedMillis = System.currentTimeMillis()
            )
            _snapshot.value = next
            persistLocked(next)
        }
    }

    /**
     * Records token counts ONLY when genuinely returned by the Gemini API's `usageMetadata`.
     * Null or non-positive values are ignored so we never display fabricated estimates.
     */
    fun recordReportedTokens(
        promptTokens: Int?,
        outputTokens: Int?,
        totalTokens: Int?
    ) {
        val safePrompt = (promptTokens ?: 0).coerceAtLeast(0)
        val safeOutput = (outputTokens ?: 0).coerceAtLeast(0)
        val safeTotal = (totalTokens ?: (safePrompt + safeOutput)).coerceAtLeast(0)
        if (safePrompt == 0 && safeOutput == 0 && safeTotal == 0) return

        synchronized(lock) {
            val cur = _snapshot.value
            val next = cur.copy(
                reportedPromptTokens = cur.reportedPromptTokens + safePrompt,
                reportedOutputTokens = cur.reportedOutputTokens + safeOutput,
                reportedTotalTokens = cur.reportedTotalTokens + safeTotal,
                hasApiReportedTokens = true,
                lastUpdatedMillis = System.currentTimeMillis()
            )
            _snapshot.value = next
            persistLocked(next)
        }
    }

    fun recordError(
        category: GeminiErrorCategory,
        detail: String? = null,
        isHttp429: Boolean = false
    ) {
        synchronized(lock) {
            val cur = _snapshot.value
            val count429 = isHttp429 ||
                category == GeminiErrorCategory.RATE_LIMIT ||
                detail.orEmpty().contains("429")
            val next = cur.copy(
                http429Errors = cur.http429Errors + if (count429) 1L else 0L,
                searchQuotaExhaustedEvents = cur.searchQuotaExhaustedEvents +
                    if (category == GeminiErrorCategory.SEARCH_GROUNDING_QUOTA) 1L else 0L,
                modelQuotaExhaustedEvents = cur.modelQuotaExhaustedEvents +
                    if (category == GeminiErrorCategory.QUOTA_EXCEEDED) 1L else 0L,
                billingErrors = cur.billingErrors +
                    if (category == GeminiErrorCategory.BILLING_REQUIRED) 1L else 0L,
                lastErrorCategory = category,
                lastErrorDetail = detail?.take(220),
                lastUpdatedMillis = System.currentTimeMillis()
            )
            _snapshot.value = next
            persistLocked(next)
        }
    }

    fun reset() {
        synchronized(lock) {
            val cleared = ApiUsageSnapshot(lastUpdatedMillis = System.currentTimeMillis())
            _snapshot.value = cleared
            prefs?.edit()?.clear()?.apply()
        }
    }

    private fun loadInitial(): ApiUsageSnapshot {
        val p = prefs ?: return ApiUsageSnapshot()
        val rawMap = p.getString(KEY_MODELS_JSON, null)
        val parsedModels = buildMap<String, Long> {
            if (!rawMap.isNullOrBlank()) {
                runCatching {
                    val obj = JSONObject(rawMap)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.optLong(k, 0L)
                        if (v > 0L) put(k, v)
                    }
                }
            }
        }
        val errCatName = p.getString(KEY_LAST_ERROR_CAT, null)
        val errCat = errCatName?.let { name ->
            GeminiErrorCategory.entries.firstOrNull { it.name == name }
        }
        return ApiUsageSnapshot(
            standardGeminiRequests = p.getLong(KEY_STD_REQ, 0L),
            searchGroundingRequests = p.getLong(KEY_SEARCH_REQ, 0L),
            http429Errors = p.getLong(KEY_HTTP_429, 0L),
            searchQuotaExhaustedEvents = p.getLong(KEY_SEARCH_QUOTA_ERR, 0L),
            modelQuotaExhaustedEvents = p.getLong(KEY_MODEL_QUOTA_ERR, 0L),
            billingErrors = p.getLong(KEY_BILLING_ERR, 0L),
            lastModelId = p.getString(KEY_LAST_MODEL, "").orEmpty(),
            requestsByModel = parsedModels,
            reportedPromptTokens = p.getLong(KEY_PROMPT_TOKENS, 0L),
            reportedOutputTokens = p.getLong(KEY_OUTPUT_TOKENS, 0L),
            reportedTotalTokens = p.getLong(KEY_TOTAL_TOKENS, 0L),
            hasApiReportedTokens = p.getBoolean(KEY_HAS_TOKENS, false),
            lastErrorCategory = errCat,
            lastErrorDetail = p.getString(KEY_LAST_ERROR_DETAIL, null),
            lastUpdatedMillis = p.getLong(KEY_UPDATED_AT, 0L)
        )
    }

    private fun persistLocked(s: ApiUsageSnapshot) {
        val p = prefs ?: return
        val mapJson = JSONObject().apply {
            s.requestsByModel.forEach { (k, v) -> put(k, v) }
        }.toString()
        p.edit()
            .putLong(KEY_STD_REQ, s.standardGeminiRequests)
            .putLong(KEY_SEARCH_REQ, s.searchGroundingRequests)
            .putLong(KEY_HTTP_429, s.http429Errors)
            .putLong(KEY_SEARCH_QUOTA_ERR, s.searchQuotaExhaustedEvents)
            .putLong(KEY_MODEL_QUOTA_ERR, s.modelQuotaExhaustedEvents)
            .putLong(KEY_BILLING_ERR, s.billingErrors)
            .putString(KEY_LAST_MODEL, s.lastModelId)
            .putString(KEY_MODELS_JSON, mapJson)
            .putLong(KEY_PROMPT_TOKENS, s.reportedPromptTokens)
            .putLong(KEY_OUTPUT_TOKENS, s.reportedOutputTokens)
            .putLong(KEY_TOTAL_TOKENS, s.reportedTotalTokens)
            .putBoolean(KEY_HAS_TOKENS, s.hasApiReportedTokens)
            .putString(KEY_LAST_ERROR_CAT, s.lastErrorCategory?.name)
            .putString(KEY_LAST_ERROR_DETAIL, s.lastErrorDetail)
            .putLong(KEY_UPDATED_AT, s.lastUpdatedMillis)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "ai_studio_api_usage_monitor"
        private const val KEY_STD_REQ = "std_req"
        private const val KEY_SEARCH_REQ = "search_req"
        private const val KEY_HTTP_429 = "http_429"
        private const val KEY_SEARCH_QUOTA_ERR = "search_quota_err"
        private const val KEY_MODEL_QUOTA_ERR = "model_quota_err"
        private const val KEY_BILLING_ERR = "billing_err"
        private const val KEY_LAST_MODEL = "last_model"
        private const val KEY_MODELS_JSON = "models_json"
        private const val KEY_PROMPT_TOKENS = "prompt_tokens"
        private const val KEY_OUTPUT_TOKENS = "output_tokens"
        private const val KEY_TOTAL_TOKENS = "total_tokens"
        private const val KEY_HAS_TOKENS = "has_tokens"
        private const val KEY_LAST_ERROR_CAT = "last_err_cat"
        private const val KEY_LAST_ERROR_DETAIL = "last_err_detail"
        private const val KEY_UPDATED_AT = "updated_at"
    }
}
