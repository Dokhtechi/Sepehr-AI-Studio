package com.example.data.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.data.telemetry.ApiUsageMonitor
import com.example.domain.contract.ClientQuotaGuard
import com.example.domain.contract.QuotaDecision
import com.example.domain.model.GeminiErrorCategory
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

enum class ImageAspectRatioOption(val wireLabel: String, val sdkRatio: AspectRatio?) {
    SQUARE_1_1("1:1", null),
    LANDSCAPE_16_9("16:9", AspectRatio.LANDSCAPE_16x9),
    PORTRAIT_9_16("9:16", AspectRatio.PORTRAIT_9x16),
    LANDSCAPE_4_3("4:3", AspectRatio.LANDSCAPE_4x3),
    PORTRAIT_3_4("3:4", AspectRatio.PORTRAIT_3x4)
}

enum class ImageResolutionOption(val wireLabel: String, val sdkSize: ImageSize) {
    RES_1K("1K", ImageSize.SIZE_1K),
    RES_2K("2K", ImageSize.SIZE_2K),
    RES_4K("4K", ImageSize.SIZE_4K)
}

data class ImageGenerationRequest(
    val modelId: String = UniversalMediaGenerationRouter.DEFAULT_IMAGE_MODEL_ID,
    val prompt: String,
    val aspectRatio: ImageAspectRatioOption = ImageAspectRatioOption.SQUARE_1_1,
    val resolution: ImageResolutionOption = ImageResolutionOption.RES_1K,
    val sourceImageBytes: ByteArray? = null,
    val priorEditContextSummary: String? = null,
    val batchCount: Int = 1
)

data class GeneratedImageOutput(
    val pngBytes: ByteArray,
    val width: Int,
    val height: Int,
    val modelId: String,
    val aspectRatioLabel: String,
    val resolutionLabel: String,
    val captionText: String? = null
)

data class ImageGenerationBatchResult(
    val images: List<GeneratedImageOutput>,
    val companionText: String?,
    val modelId: String
)

/**
 * Real native image generation and image editing engine backed exclusively by Firebase AI Logic
 * (Nano Banana family: gemini-nano-banana-3, gemini-nano-banana-2.1, gemini-3.1-flash-image,
 * gemini-3.1-flash-lite-image, gemini-3-pro-image).
 *
 * Strictly adheres to Firebase AI Logic Kotlin SDK rules:
 * - Uses ImageConfig.builder().setAspectRatio(...).setImageSize(...).build()
 * - Requests ResponseModality.TEXT and ResponseModality.IMAGE
 * - NEVER sets ThinkingLevel.LOW or temperature/topP/topK on image models (avoids HTTP 400)
 * - NEVER fabricates fake canvas images or returns text prompts in place of real synthesis
 */
class GeminiImageGenerationEngine(
    private val quotaGuard: ClientQuotaGuard,
    private val usageMonitor: ApiUsageMonitor? = null
) {

    suspend fun generateOrEdit(
        request: ImageGenerationRequest,
        onProgress: (completedCount: Int, totalCount: Int) -> Unit = { _, _ -> }
    ): Result<ImageGenerationBatchResult> = withContext(Dispatchers.IO) {
        val cleanPrompt = request.prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Image prompt cannot be empty."))
        }
        val safeModelId = request.modelId.trim().ifEmpty { UniversalMediaGenerationRouter.DEFAULT_IMAGE_MODEL_ID }
        require(safeModelId in OFFICIAL_IMAGE_MODEL_IDS) {
            "Model $safeModelId is not a certified Firebase AI Logic image generation model."
        }

        val totalToGenerate = request.batchCount.coerceIn(1, MAX_BATCH_COUNT)
        val sourceBitmap = request.sourceImageBytes?.let { bytes ->
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: return@withContext Result.failure(IllegalArgumentException("Unable to decode input image for editing."))
        }

        val outputs = mutableListOf<GeneratedImageOutput>()
        val textParts = mutableListOf<String>()

        try {
            val imageConfigBuilder = ImageConfig.builder()
                .setImageSize(request.resolution.sdkSize)
            request.aspectRatio.sdkRatio?.let { ratio ->
                imageConfigBuilder.setAspectRatio(ratio)
            }
            val imageConfigSpec = imageConfigBuilder.build()

            val genConfig = generationConfig {
                responseModalities = listOf(ResponseModality.TEXT, ResponseModality.IMAGE)
                imageConfig = imageConfigSpec
            }

            val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = safeModelId,
                generationConfig = genConfig
            )

            for (index in 0 until totalToGenerate) {
                currentCoroutineContext().ensureActive()
                when (val decision = quotaGuard.tryAcquire()) {
                    is QuotaDecision.Allowed -> Unit
                    is QuotaDecision.Throttled -> {
                        val seconds = (decision.retryAfterMs / 1000L).coerceAtLeast(1L)
                        return@withContext Result.failure(
                            IllegalStateException("Rate limit guard active. Please wait ${seconds}s.")
                        )
                    }
                }

                usageMonitor?.recordRequest(modelId = safeModelId, usedGoogleSearch = false)

                val promptText = buildEffectiveImagePrompt(
                    userPrompt = cleanPrompt,
                    priorEditContextSummary = request.priorEditContextSummary,
                    variationIndex = if (totalToGenerate > 1) index + 1 else null,
                    totalVariations = if (totalToGenerate > 1) totalToGenerate else null
                )

                val turnContent = content(role = "user") {
                    if (sourceBitmap != null) {
                        image(sourceBitmap)
                    }
                    text(promptText)
                }

                val response = withTimeout(IMAGE_GEN_TIMEOUT_MS) {
                    model.generateContent(turnContent)
                }

                response.usageMetadata?.let { meta ->
                    usageMonitor?.recordReportedTokens(
                        promptTokens = meta.promptTokenCount.takeIf { it > 0 },
                        outputTokens = meta.candidatesTokenCount?.takeIf { it > 0 },
                        totalTokens = meta.totalTokenCount.takeIf { it > 0 }
                    )
                }

                val candidateParts = response.candidates.firstOrNull()?.content?.parts.orEmpty()
                val generatedBitmaps = candidateParts.filterIsInstance<ImagePart>().map { it.image }
                val companion = response.text?.trim()?.takeIf { it.isNotEmpty() }
                if (companion != null) textParts.add(companion)

                if (generatedBitmaps.isEmpty()) {
                    val reason = companion ?: "Model $safeModelId did not return an image output."
                    throw IllegalStateException(reason)
                }

                generatedBitmaps.forEach { bmp ->
                    val png = encodeBitmapToPng(bmp)
                    outputs.add(
                        GeneratedImageOutput(
                            pngBytes = png,
                            width = bmp.width,
                            height = bmp.height,
                            modelId = safeModelId,
                            aspectRatioLabel = request.aspectRatio.wireLabel,
                            resolutionLabel = request.resolution.wireLabel,
                            captionText = companion
                        )
                    )
                }
                onProgress(index + 1, totalToGenerate)
            }

            Result.success(
                ImageGenerationBatchResult(
                    images = outputs,
                    companionText = textParts.distinct().joinToString("\n\n").ifBlank { null },
                    modelId = safeModelId
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Image generation failed on $safeModelId: ${t.message}", t)
            val msg = t.message.orEmpty()
            val cat = when {
                msg.contains("402") || msg.contains("billing", ignoreCase = true) ||
                    msg.contains("blaze", ignoreCase = true) || msg.contains("payment", ignoreCase = true) ->
                    GeminiErrorCategory.BILLING_REQUIRED
                msg.contains("429") || msg.contains("quota", ignoreCase = true) ->
                    GeminiErrorCategory.QUOTA_EXCEEDED
                msg.contains("403") || msg.contains("permission", ignoreCase = true) ->
                    GeminiErrorCategory.PERMISSION_DENIED
                else -> GeminiErrorCategory.UNKNOWN
            }
            usageMonitor?.recordError(cat, msg, isHttp429 = msg.contains("429"))
            Result.failure(t)
        } finally {
            sourceBitmap?.recycle()
        }
    }

    private fun encodeBitmapToPng(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    companion object {
        private const val TAG = "GeminiImageGenEngine"
        private const val IMAGE_GEN_TIMEOUT_MS = 65_000L
        private const val MAX_BATCH_COUNT = 4

        val OFFICIAL_IMAGE_MODEL_IDS: Set<String> = setOf(
            "gemini-nano-banana-3",
            "gemini-nano-banana-2.1",
            "gemini-3.1-flash-image",
            "gemini-3.1-flash-lite-image",
            "gemini-3-pro-image"
        )

        fun buildEffectiveImagePrompt(
            userPrompt: String,
            priorEditContextSummary: String?,
            variationIndex: Int?,
            totalVariations: Int?
        ): String = buildString {
            if (!priorEditContextSummary.isNullOrBlank()) {
                append("Conversation visual context: ")
                append(priorEditContextSummary.trim().take(600))
                append("\n\n")
            }
            append(userPrompt.trim())
            if (variationIndex != null && totalVariations != null && totalVariations > 1) {
                append("\n(Create distinct artistic variation #$variationIndex of $totalVariations while faithfully honoring the prompt.)")
            }
        }
    }
}
