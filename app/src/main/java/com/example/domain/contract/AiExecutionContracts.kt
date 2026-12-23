package com.example.domain.contract

import com.example.domain.model.GemmaDeploymentMode
import kotlinx.coroutines.flow.Flow

/**
 * Central request execution policy supporting streaming, split timeouts,
 * automatic failover, and per-minute client quota protection across Phases 2-6.
 */
data class AiRequestPolicy(
    val streamingEnabled: Boolean = true,
    val connectTimeoutMs: Long = 15_000L,
    val firstTokenTimeoutMs: Long = 20_000L,
    val streamIdleTimeoutMs: Long = 15_000L,
    val totalTimeoutMs: Long = 120_000L,
    val maxRetries: Int = 2,
    val failoverModelId: String? = null,
    val maxRequestsPerMinute: Int = 15
)

sealed class AiExecutionError(val message: String, val retryable: Boolean) {
    class Network(message: String) : AiExecutionError(message, retryable = true)
    class Timeout(message: String) : AiExecutionError(message, retryable = true)
    class QuotaExceeded(val retryAfterMs: Long, message: String) :
        AiExecutionError(message, retryable = true)

    class AppCheckFailure(message: String) : AiExecutionError(message, retryable = false)
    class AuthRequired(message: String) : AiExecutionError(message, retryable = false)
    class BillingRequired(message: String) : AiExecutionError(message, retryable = false)
    class BackendNotConfigured(message: String) : AiExecutionError(message, retryable = false)
    class Unknown(message: String) : AiExecutionError(message, retryable = false)
}

sealed interface AiStreamEvent {
    data class Started(val modelId: String, val usedFailover: Boolean = false) : AiStreamEvent
    data class TokenDelta(val text: String) : AiStreamEvent
    data class ToolCallRequested(val toolName: String, val argumentsJson: String) : AiStreamEvent
    data class Completed(val fullText: String, val latencyMs: Long) : AiStreamEvent
    data class Failed(val error: AiExecutionError) : AiStreamEvent
}

/**
 * Thread-safe sliding-window client quota controller preventing burst overuse
 * and providing clear wait times before calling remote Firebase AI Logic models.
 */
class ClientQuotaGuard(
    private val maxRequestsPerMinute: Int = 15,
    private val windowMs: Long = 60_000L,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val timestamps = ArrayDeque<Long>()

    fun tryAcquire(): QuotaDecision = synchronized(lock) {
        val now = clock()
        prune(now)
        if (timestamps.size < maxRequestsPerMinute) {
            timestamps.addLast(now)
            QuotaDecision.Allowed(remainingInWindow = maxRequestsPerMinute - timestamps.size)
        } else {
            val oldest = timestamps.first()
            val retryAfter = (windowMs - (now - oldest)).coerceAtLeast(1_000L)
            QuotaDecision.Throttled(retryAfterMs = retryAfter)
        }
    }

    fun remainingQuota(): Int = synchronized(lock) {
        prune(clock())
        (maxRequestsPerMinute - timestamps.size).coerceAtLeast(0)
    }

    private fun prune(now: Long) {
        while (timestamps.isNotEmpty() && now - timestamps.first() >= windowMs) {
            timestamps.removeFirst()
        }
    }
}

sealed interface QuotaDecision {
    data class Allowed(val remainingInWindow: Int) : QuotaDecision
    data class Throttled(val retryAfterMs: Long) : QuotaDecision
}

/**
 * Contract for server-backed media models (Veo 3.1 Long-Running Operations and
 * Lyria 3 / Lyria 3 Pro music generation). Never returns synthetic/mock media.
 */
enum class BackendConnectionState {
    NOT_CONFIGURED,
    READY
}

data class MediaJobRequest(
    val modelId: String,
    val prompt: String,
    val durationSeconds: Int? = null,
    val aspectRatio: String? = null
)

sealed interface MediaJobStatus {
    data class Queued(val operationName: String) : MediaJobStatus
    data class Running(val operationName: String, val progressPercent: Int?) : MediaJobStatus
    data class Completed(val operationName: String, val storageDownloadUrl: String) : MediaJobStatus
    data class Failed(val error: AiExecutionError) : MediaJobStatus
}

interface MediaBackendContract {
    val connectionState: BackendConnectionState
    suspend fun submitJob(request: MediaJobRequest): Result<String>
    fun observeJob(operationName: String): Flow<MediaJobStatus>
}

class UnconfiguredMediaBackend : MediaBackendContract {
    override val connectionState: BackendConnectionState = BackendConnectionState.NOT_CONFIGURED

    override suspend fun submitJob(request: MediaJobRequest): Result<String> =
        Result.failure(
            IllegalStateException(
                "Backend proxy for ${request.modelId} is not configured. Deploy a secured Cloud Run / Cloud Functions endpoint backed by Vertex AI and Cloud Storage."
            )
        )

    override fun observeJob(operationName: String): Flow<MediaJobStatus> =
        kotlinx.coroutines.flow.flowOf(
            MediaJobStatus.Failed(
                AiExecutionError.BackendNotConfigured(
                    "Backend media proxy is not configured."
                )
            )
        )
}

/**
 * Explicit separation of Gemma execution paths:
 * 1) On-device LiteRT / MediaPipe runtime (.litertlm bundle)
 * 2) Cloud-hosted Vertex AI Model Garden MaaS via authenticated backend proxy
 */
data class LocalGemmaReadiness(
    val modelId: String,
    val isBundleDownloaded: Boolean,
    val installedSizeBytes: Long,
    val hasSufficientRam: Boolean
)

interface LocalGemmaLiteRtContract {
    val mode: GemmaDeploymentMode get() = GemmaDeploymentMode.LOCAL_ON_DEVICE
    suspend fun inspectLocalReadiness(modelId: String): LocalGemmaReadiness
}

interface CloudGemmaMaasContract {
    val mode: GemmaDeploymentMode get() = GemmaDeploymentMode.CLOUD_HOSTED
    val backendState: BackendConnectionState
}

class DefaultLocalGemmaInspector : LocalGemmaLiteRtContract {
    override suspend fun inspectLocalReadiness(modelId: String): LocalGemmaReadiness {
        val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)
        return LocalGemmaReadiness(
            modelId = modelId,
            isBundleDownloaded = false,
            installedSizeBytes = 0L,
            hasSufficientRam = maxHeapMb >= 256
        )
    }
}

class UnconfiguredCloudGemmaMaas : CloudGemmaMaasContract {
    override val backendState: BackendConnectionState = BackendConnectionState.NOT_CONFIGURED
}
