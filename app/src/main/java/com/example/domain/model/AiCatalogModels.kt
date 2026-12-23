package com.example.domain.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AiCategory(val order: Int) {
    GEMINI(0),
    LIVE(1),
    IMAGES(2),
    VIDEO(3),
    AUDIO(4),
    MUSIC(5),
    AGENTS(6),
    GEMMA(7);

    companion object {
        fun fromWire(value: String): AiCategory? =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
    }
}

enum class Modality {
    TEXT,
    IMAGE,
    AUDIO,
    VIDEO,
    DOCUMENT,
    TOOL_CALL;

    companion object {
        fun fromWire(value: String): Modality? =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
    }
}

enum class AvailabilityStatus {
    AVAILABLE_NOW,
    PREVIEW,
    BACKEND_REQUIRED,
    ON_DEVICE_DOWNLOAD;

    companion object {
        fun fromWire(value: String): AvailabilityStatus =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) } ?: PREVIEW
    }
}

enum class RuntimeChannel {
    FIREBASE_AI_LOGIC,
    CAPABILITY_LAYER,
    BACKEND_REQUIRED,
    ON_DEVICE_LITERT,
    CLOUD_VERTEX_MAAS;

    companion object {
        fun fromWire(value: String): RuntimeChannel =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
                ?: FIREBASE_AI_LOGIC
    }
}

enum class BillingTier {
    FREEMIUM_BLAZE,
    LOW_COST_FREE_TIER,
    BLAZE_REQUIRED,
    ENTERPRISE_BACKEND,
    FREE_LOCAL;

    companion object {
        fun fromWire(value: String): BillingTier =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
                ?: FREEMIUM_BLAZE
    }
}

enum class TargetPhase {
    PHASE_2_GEMINI,
    PHASE_3_LIVE_AUDIO,
    PHASE_4_IMAGES,
    PHASE_5_VIDEO_MUSIC_AGENTS,
    PHASE_6_GEMMA;

    companion object {
        fun fromWire(value: String): TargetPhase =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
                ?: PHASE_2_GEMINI
    }
}

enum class GemmaDeploymentMode {
    LOCAL_ON_DEVICE,
    CLOUD_HOSTED;

    companion object {
        fun fromWire(value: String): GemmaDeploymentMode =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
                ?: LOCAL_ON_DEVICE
    }
}

data class AgentCapabilitySpec(
    val hostModelIds: List<String>,
    val orchestrationPattern: String,
    val supportedToolsEn: List<String>,
    val supportedToolsFa: List<String>
)

data class GemmaDeploymentSpec(
    val deploymentMode: GemmaDeploymentMode,
    val runtimeStack: String,
    val artifactFormat: String,
    val minRamGb: Int,
    val downloadSizeGb: Double,
    val privacyNoteEn: String,
    val privacyNoteFa: String
)

enum class ReleaseStage {
    STABLE,
    PREVIEW,
    EXPERIMENTAL;

    companion object {
        fun fromWire(value: String): ReleaseStage =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) } ?: PREVIEW
    }
}

enum class ModelCapability {
    TEXT_GENERATION,
    MULTIMODAL_ANALYSIS,
    IMAGE_GENERATION,
    IMAGE_EDITING,
    VIDEO_GENERATION,
    VIDEO_ANALYSIS,
    MUSIC_GENERATION,
    SPEECH_GENERATION,
    AUDIO_ANALYSIS,
    LIVE_VOICE,
    GOOGLE_SEARCH_GROUNDING,
    AGENT_ORCHESTRATION,
    ON_DEVICE_INFERENCE;

    companion object {
        fun fromWire(value: String): ModelCapability? =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
    }
}

data class ModelSpec(
    val id: String,
    val apiModelId: String,
    val category: AiCategory,
    val displayNameEn: String,
    val displayNameFa: String,
    val shortSummaryEn: String,
    val shortSummaryFa: String,
    val inputModalities: List<Modality>,
    val outputModalities: List<Modality>,
    val contextWindowTokens: Int,
    val maxOutputTokens: Int,
    val supportsStreaming: Boolean,
    val supportsFunctionCalling: Boolean,
    val supportsStructuredOutput: Boolean,
    val thinkingLevels: List<String>,
    val defaultThinkingLevel: String,
    val availability: AvailabilityStatus,
    val runtimeChannel: RuntimeChannel,
    val billingTier: BillingTier,
    val costSummaryEn: String,
    val costSummaryFa: String,
    val limitsEn: String,
    val limitsFa: String,
    val officialApi: String,
    val targetPhase: TargetPhase,
    val defaultInCategory: Boolean,
    val agentSpec: AgentCapabilitySpec? = null,
    val gemmaSpec: GemmaDeploymentSpec? = null,
    // Phase 4.2 Registry Metadata Enhancements (defaults preserve Phase 1–3 compatibility)
    val provider: String = "Google DeepMind",
    val apiBackend: String = runtimeChannel.name,
    val capabilities: List<ModelCapability> = emptyList(),
    val releaseStage: ReleaseStage = when (availability) {
        AvailabilityStatus.AVAILABLE_NOW -> ReleaseStage.STABLE
        AvailabilityStatus.PREVIEW -> ReleaseStage.PREVIEW
        AvailabilityStatus.BACKEND_REQUIRED -> ReleaseStage.PREVIEW
        AvailabilityStatus.ON_DEVICE_DOWNLOAD -> ReleaseStage.STABLE
    },
    val billingRequired: Boolean = billingTier == BillingTier.BLAZE_REQUIRED ||
        billingTier == BillingTier.ENTERPRISE_BACKEND,
    val availableRegions: List<String> = listOf("global"),
    val apiCompatibility: String = officialApi,
    val requiredBackend: String = when (runtimeChannel) {
        RuntimeChannel.FIREBASE_AI_LOGIC -> "Firebase AI Logic (Gemini Developer API)"
        RuntimeChannel.BACKEND_REQUIRED -> "Vertex AI / Cloud Backend Proxy + Cloud Billing"
        RuntimeChannel.CLOUD_VERTEX_MAAS -> "Vertex AI Model-as-a-Service Backend"
        RuntimeChannel.ON_DEVICE_LITERT -> "On-Device LiteRT / MediaPipe"
        RuntimeChannel.CAPABILITY_LAYER -> "Firebase AI Logic + Client Orchestration"
    },
    val knownLimitations: String = limitsEn
) {
    fun localizedName(isPersian: Boolean): String = if (isPersian) displayNameFa else displayNameEn
    fun localizedSummary(isPersian: Boolean): String = if (isPersian) shortSummaryFa else shortSummaryEn
    fun localizedCost(isPersian: Boolean): String = if (isPersian) costSummaryFa else costSummaryEn
    fun localizedLimits(isPersian: Boolean): String = if (isPersian) limitsFa else limitsEn

    fun effectiveCapabilities(): Set<ModelCapability> {
        if (capabilities.isNotEmpty()) return capabilities.toSet()
        return buildSet {
            if (Modality.TEXT in outputModalities) add(ModelCapability.TEXT_GENERATION)
            if (Modality.IMAGE in outputModalities) {
                add(ModelCapability.IMAGE_GENERATION)
                if (Modality.IMAGE in inputModalities) add(ModelCapability.IMAGE_EDITING)
            }
            if (Modality.VIDEO in outputModalities) add(ModelCapability.VIDEO_GENERATION)
            if (Modality.AUDIO in outputModalities && category == AiCategory.MUSIC) add(ModelCapability.MUSIC_GENERATION)
            if (Modality.AUDIO in outputModalities && category == AiCategory.AUDIO) add(ModelCapability.SPEECH_GENERATION)
            if (category == AiCategory.LIVE) add(ModelCapability.LIVE_VOICE)
            if (Modality.VIDEO in inputModalities && Modality.TEXT in outputModalities) add(ModelCapability.VIDEO_ANALYSIS)
            if (Modality.AUDIO in inputModalities && Modality.TEXT in outputModalities) add(ModelCapability.AUDIO_ANALYSIS)
            if (Modality.IMAGE in inputModalities && Modality.TEXT in outputModalities) add(ModelCapability.MULTIMODAL_ANALYSIS)
            if (category == AiCategory.AGENTS) add(ModelCapability.AGENT_ORCHESTRATION)
            if (runtimeChannel == RuntimeChannel.ON_DEVICE_LITERT) add(ModelCapability.ON_DEVICE_INFERENCE)
        }
    }

    fun supportsCapability(cap: ModelCapability): Boolean = cap in effectiveCapabilities()

    fun canGenerateImagesDirect(): Boolean =
        supportsCapability(ModelCapability.IMAGE_GENERATION) &&
            Modality.IMAGE in outputModalities &&
            runtimeChannel == RuntimeChannel.FIREBASE_AI_LOGIC
}

enum class RegistrySource {
    BUNDLED_ASSET,
    CACHED_REMOTE,
    LIVE_REMOTE
}

data class ModelRegistrySnapshot(
    val schemaVersion: Int,
    val catalogVersion: String,
    val updatedAt: String,
    val sourceName: String,
    val source: RegistrySource,
    val models: List<ModelSpec>
)

data class ModelHubFilter(
    val selectedCategory: AiCategory? = null,
    val searchQuery: String = "",
    val requiredModality: Modality? = null,
    val availabilityFilter: AvailabilityStatus? = null,
    val favoritesOnly: Boolean = false
)

/**
 * Sanitizes canonical Google model IDs (which may include '.' or '/') into a
 * Firestore-safe document ID matching ^[a-zA-Z0-9_\-]+$.
 */
fun sanitizeModelDocId(modelId: String): String {
    val sanitized = modelId
        .trim()
        .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        .take(128)
    return sanitized.ifEmpty { "model_unknown" }
}

@Keep
@IgnoreExtraProperties
data class UserProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FavoriteModelDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val modelId: String = "",
    val category: String = AiCategory.GEMINI.name,
    val displayName: String = "",
    val note: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
