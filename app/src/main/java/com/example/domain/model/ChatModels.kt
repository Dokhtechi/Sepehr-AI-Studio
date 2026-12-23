package com.example.domain.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import org.json.JSONArray
import org.json.JSONObject

enum class SearchGroundingMode {
    AUTO,
    ON,
    OFF
}

data class ChatSessionConfig(
    val modelId: String = "gemini-4-hydrogen",
    val temperature: Float = 1.0f,
    val topP: Float = 0.95f,
    val topK: Int = 40,
    val maxOutputTokens: Int = 8192,
    val thinkingLevel: String = "LOW",
    val systemInstruction: String = "",
    val googleSearchEnabled: Boolean = true,
    val searchGroundingMode: SearchGroundingMode = SearchGroundingMode.AUTO
) {
    fun effectiveSearchMode(): SearchGroundingMode =
        if (!googleSearchEnabled) SearchGroundingMode.OFF else searchGroundingMode

    fun withSearchMode(mode: SearchGroundingMode): ChatSessionConfig = copy(
        searchGroundingMode = mode,
        googleSearchEnabled = mode != SearchGroundingMode.OFF
    )

    fun clampForModel(spec: ModelSpec): ChatSessionConfig {
        val validThinking = when {
            spec.thinkingLevels.isEmpty() -> "NONE"
            thinkingLevel in spec.thinkingLevels -> thinkingLevel
            spec.defaultThinkingLevel in spec.thinkingLevels -> spec.defaultThinkingLevel
            else -> spec.thinkingLevels.first()
        }
        val maxAllowedTokens = spec.maxOutputTokens.takeIf { it >= 64 } ?: 8192
        val normalizedMode = effectiveSearchMode()
        return copy(
            modelId = spec.id,
            temperature = temperature.coerceIn(0f, 2f),
            topP = topP.coerceIn(0f, 1f),
            topK = topK.coerceIn(1, 100),
            maxOutputTokens = maxOutputTokens.coerceIn(64, maxAllowedTokens),
            thinkingLevel = validThinking,
            systemInstruction = systemInstruction.take(4000),
            googleSearchEnabled = normalizedMode != SearchGroundingMode.OFF,
            searchGroundingMode = normalizedMode
        )
    }

    companion object {
        fun defaultForModel(spec: ModelSpec): ChatSessionConfig = ChatSessionConfig(
            modelId = spec.id,
            temperature = 1.0f,
            topP = 0.95f,
            topK = 40,
            maxOutputTokens = minOf(8192, spec.maxOutputTokens.takeIf { it >= 64 } ?: 8192),
            thinkingLevel = spec.defaultThinkingLevel.ifBlank { "NONE" },
            systemInstruction = "",
            googleSearchEnabled = true,
            searchGroundingMode = SearchGroundingMode.AUTO
        ).clampForModel(spec)
    }
}

enum class AttachmentUploadState {
    READY_INLINE,
    UPLOADING,
    UPLOADED_CLOUD,
    TOO_LARGE_FOR_INLINE,
    UNSUPPORTED_MEDIA,
    ERROR
}

data class ChatAttachmentMeta(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val modality: Modality,
    val storagePath: String? = null,
    val downloadUrl: String? = null,
    val localFilePath: String? = null,
    val isGeneratedMedia: Boolean = false,
    val routingBadge: String? = null
) {
    companion object {
        fun toJson(items: List<ChatAttachmentMeta>): String? {
            if (items.isEmpty()) return null
            val array = JSONArray()
            items.forEach { item ->
                val obj = JSONObject()
                obj.put("id", item.id)
                obj.put("name", item.displayName)
                obj.put("mimeType", item.mimeType)
                obj.put("sizeBytes", item.sizeBytes)
                obj.put("modality", item.modality.name)
                if (!item.storagePath.isNullOrBlank()) obj.put("storagePath", item.storagePath)
                if (!item.downloadUrl.isNullOrBlank()) obj.put("downloadUrl", item.downloadUrl)
                if (!item.localFilePath.isNullOrBlank()) obj.put("localFilePath", item.localFilePath)
                if (item.isGeneratedMedia) obj.put("isGeneratedMedia", true)
                if (!item.routingBadge.isNullOrBlank()) obj.put("routingBadge", item.routingBadge)
                array.put(obj)
            }
            return array.toString().take(16_000)
        }

        fun fromJson(raw: String?): List<ChatAttachmentMeta> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(raw)
                buildList(array.length()) {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val modality = Modality.fromWire(obj.optString("modality", "DOCUMENT"))
                            ?: Modality.DOCUMENT
                        add(
                            ChatAttachmentMeta(
                                id = obj.optString("id", "att_$i"),
                                displayName = obj.optString("name", "attachment"),
                                mimeType = obj.optString("mimeType", "application/octet-stream"),
                                sizeBytes = obj.optLong("sizeBytes", 0L),
                                modality = modality,
                                storagePath = obj.optString("storagePath", "").ifBlank { null },
                                downloadUrl = obj.optString("downloadUrl", "").ifBlank { null },
                                localFilePath = obj.optString("localFilePath", "").ifBlank { null },
                                isGeneratedMedia = obj.optBoolean("isGeneratedMedia", false),
                                routingBadge = obj.optString("routingBadge", "").ifBlank { null }
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}

data class StagedAttachment(
    val meta: ChatAttachmentMeta,
    val localUri: String,
    val uploadState: AttachmentUploadState,
    val uploadProgress: Float = 0f,
    val errorReason: String? = null
) {
    val canSendInline: Boolean
        get() = uploadState == AttachmentUploadState.READY_INLINE ||
            uploadState == AttachmentUploadState.UPLOADED_CLOUD
}

enum class ChatMessageStatus {
    COMPLETED,
    STOPPED_PARTIAL,
    ERROR;

    companion object {
        fun fromWire(value: String): ChatMessageStatus =
            entries.firstOrNull { it.name == value } ?: COMPLETED
    }
}

@Keep
@IgnoreExtraProperties
data class ChatConversationDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val modelId: String = "gemini-4-hydrogen",
    val lastMessagePreview: String = "",
    val messageCount: Int = 0,
    val temperature: Double = 1.0,
    val topP: Double = 0.95,
    val topK: Int = 40,
    val maxOutputTokens: Int = 8192,
    val thinkingLevel: String = "LOW",
    val systemInstruction: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toConfig(): ChatSessionConfig = ChatSessionConfig(
        modelId = modelId,
        temperature = temperature.toFloat(),
        topP = topP.toFloat(),
        topK = topK,
        maxOutputTokens = maxOutputTokens,
        thinkingLevel = thinkingLevel,
        systemInstruction = systemInstruction.orEmpty()
    )
}

@Keep
@IgnoreExtraProperties
data class ChatMessageDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val conversationId: String = "",
    val role: String = "user",
    val text: String = "",
    val modelId: String = "gemini-4-hydrogen",
    val status: String = ChatMessageStatus.COMPLETED.name,
    val attachmentsJson: String? = null,
    val errorMessage: String? = null,
    val usedFailover: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedAttachments(): List<ChatAttachmentMeta> = ChatAttachmentMeta.fromJson(attachmentsJson)
    fun parsedStatus(): ChatMessageStatus = ChatMessageStatus.fromWire(status)
}

enum class GeminiErrorCategory {
    NETWORK,
    AUTH,
    PERMISSION_DENIED,
    SEARCH_GROUNDING_QUOTA,
    QUOTA_EXCEEDED,
    RATE_LIMIT,
    BILLING_REQUIRED,
    MODEL_NOT_FOUND,
    UNSUPPORTED_MEDIA,
    FILE_TOO_LARGE,
    TIMEOUT,
    SERVER_ERROR,
    UNKNOWN
}

data class ClassifiedGeminiError(
    val category: GeminiErrorCategory,
    val technicalDetail: String,
    val suggestedFallbackModelId: String? = null,
    val retryable: Boolean = true,
    val isRetryableWithBackoff: Boolean = false,
    val isSearchGroundingRelated: Boolean = false
)

data class PendingSharePayload(
    val sharedText: String? = null,
    val sharedUris: List<String> = emptyList()
)
