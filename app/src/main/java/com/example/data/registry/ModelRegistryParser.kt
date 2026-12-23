package com.example.data.registry

import com.example.domain.model.AgentCapabilitySpec
import com.example.domain.model.AiCategory
import com.example.domain.model.AvailabilityStatus
import com.example.domain.model.BillingTier
import com.example.domain.model.GemmaDeploymentMode
import com.example.domain.model.GemmaDeploymentSpec
import com.example.domain.model.Modality
import com.example.domain.model.ModelRegistrySnapshot
import com.example.domain.model.ModelSpec
import com.example.domain.model.RegistrySource
import com.example.domain.model.RuntimeChannel
import com.example.domain.model.TargetPhase
import com.example.domain.model.ModelCapability
import com.example.domain.model.ReleaseStage
import org.json.JSONArray
import org.json.JSONObject

object ModelRegistryParser {

    fun parse(rawJson: String, source: RegistrySource): ModelRegistrySnapshot {
        val root = JSONObject(rawJson)
        val schemaVersion = root.optInt("schemaVersion", 1)
        require(schemaVersion == 1) { "Unsupported Model Registry schemaVersion: $schemaVersion" }

        val catalogVersion = root.optString("catalogVersion", "1.0.0").ifBlank { "1.0.0" }
        val updatedAt = root.optString("updatedAt", "").ifBlank { "unknown" }
        val sourceName = root.optString("sourceName", "Model Registry").ifBlank { "Model Registry" }
        val modelsArray = root.getJSONArray("models")
        require(modelsArray.length() > 0) { "Model Registry contains no models." }

        val models = buildList(modelsArray.length()) {
            for (index in 0 until modelsArray.length()) {
                val obj = modelsArray.getJSONObject(index)
                add(parseModelSpec(obj))
            }
        }

        return ModelRegistrySnapshot(
            schemaVersion = schemaVersion,
            catalogVersion = catalogVersion,
            updatedAt = updatedAt,
            sourceName = sourceName,
            source = source,
            models = models
        )
    }

    private fun parseModelSpec(obj: JSONObject): ModelSpec {
        val id = obj.getString("id").trim()
        require(id.isNotEmpty()) { "Model spec missing non-empty id." }

        val apiModelId = obj.optString("apiModelId", id).trim().ifEmpty { id }
        val categoryRaw = obj.getString("category")
        val category = AiCategory.fromWire(categoryRaw)
            ?: throw IllegalArgumentException("Unknown AI category: $categoryRaw")

        val agentSpec = obj.optJSONObject("agentSpec")?.let { spec ->
            AgentCapabilitySpec(
                hostModelIds = spec.optJSONArray("hostModelIds").toStringList(),
                orchestrationPattern = spec.optString("orchestrationPattern", ""),
                supportedToolsEn = spec.optJSONArray("supportedToolsEn").toStringList(),
                supportedToolsFa = spec.optJSONArray("supportedToolsFa").toStringList()
            )
        }

        val gemmaSpec = obj.optJSONObject("gemmaSpec")?.let { spec ->
            GemmaDeploymentSpec(
                deploymentMode = GemmaDeploymentMode.fromWire(spec.optString("deploymentMode", "")),
                runtimeStack = spec.optString("runtimeStack", ""),
                artifactFormat = spec.optString("artifactFormat", ""),
                minRamGb = spec.optInt("minRamGb", 0),
                downloadSizeGb = spec.optDouble("downloadSizeGb", 0.0),
                privacyNoteEn = spec.optString("privacyNoteEn", ""),
                privacyNoteFa = spec.optString("privacyNoteFa", "")
            )
        }

        val availability = AvailabilityStatus.fromWire(obj.optString("availability", "PREVIEW"))
        val runtimeChannel = RuntimeChannel.fromWire(obj.optString("runtimeChannel", "FIREBASE_AI_LOGIC"))
        val billingTier = BillingTier.fromWire(obj.optString("billingTier", "FREEMIUM_BLAZE"))
        val officialApi = obj.optString("officialApi", "")
        val limitsEn = obj.optString("limitsEn", "")
        val defaultReleaseStage = when (availability) {
            AvailabilityStatus.AVAILABLE_NOW, AvailabilityStatus.ON_DEVICE_DOWNLOAD -> ReleaseStage.STABLE
            else -> ReleaseStage.PREVIEW
        }
        val releaseStage = if (obj.has("releaseStage")) {
            ReleaseStage.fromWire(obj.optString("releaseStage", defaultReleaseStage.name))
        } else {
            defaultReleaseStage
        }
        val billingRequired = if (obj.has("billingRequired")) {
            obj.optBoolean("billingRequired", false)
        } else {
            billingTier == BillingTier.BLAZE_REQUIRED || billingTier == BillingTier.ENTERPRISE_BACKEND
        }
        val defaultRequiredBackend = when (runtimeChannel) {
            RuntimeChannel.FIREBASE_AI_LOGIC -> "Firebase AI Logic (Gemini Developer API)"
            RuntimeChannel.BACKEND_REQUIRED -> "Vertex AI / Cloud Backend Proxy + Cloud Billing"
            RuntimeChannel.CLOUD_VERTEX_MAAS -> "Vertex AI Model-as-a-Service Backend"
            RuntimeChannel.ON_DEVICE_LITERT -> "On-Device LiteRT / MediaPipe"
            RuntimeChannel.CAPABILITY_LAYER -> "Firebase AI Logic + Client Orchestration"
        }

        return ModelSpec(
            id = id,
            apiModelId = apiModelId,
            category = category,
            displayNameEn = obj.getString("displayNameEn"),
            displayNameFa = obj.optString("displayNameFa", obj.getString("displayNameEn")),
            shortSummaryEn = obj.optString("shortSummaryEn", ""),
            shortSummaryFa = obj.optString("shortSummaryFa", obj.optString("shortSummaryEn", "")),
            inputModalities = obj.optJSONArray("inputModalities").toModalityList(),
            outputModalities = obj.optJSONArray("outputModalities").toModalityList(),
            contextWindowTokens = obj.optInt("contextWindowTokens", 0),
            maxOutputTokens = obj.optInt("maxOutputTokens", 0),
            supportsStreaming = obj.optBoolean("supportsStreaming", false),
            supportsFunctionCalling = obj.optBoolean("supportsFunctionCalling", false),
            supportsStructuredOutput = obj.optBoolean("supportsStructuredOutput", false),
            thinkingLevels = obj.optJSONArray("thinkingLevels").toStringList(),
            defaultThinkingLevel = obj.optString("defaultThinkingLevel", "NONE"),
            availability = availability,
            runtimeChannel = runtimeChannel,
            billingTier = billingTier,
            costSummaryEn = obj.optString("costSummaryEn", ""),
            costSummaryFa = obj.optString("costSummaryFa", obj.optString("costSummaryEn", "")),
            limitsEn = limitsEn,
            limitsFa = obj.optString("limitsFa", limitsEn),
            officialApi = officialApi,
            targetPhase = TargetPhase.fromWire(obj.optString("targetPhase", "PHASE_2_GEMINI")),
            defaultInCategory = obj.optBoolean("isDefaultInCategory", false),
            agentSpec = agentSpec,
            gemmaSpec = gemmaSpec,
            provider = obj.optString("provider", "Google DeepMind").ifBlank { "Google DeepMind" },
            apiBackend = obj.optString("apiBackend", runtimeChannel.name).ifBlank { runtimeChannel.name },
            capabilities = obj.optJSONArray("capabilities").toCapabilityList(),
            releaseStage = releaseStage,
            billingRequired = billingRequired,
            availableRegions = obj.optJSONArray("availableRegions").toStringList().ifEmpty { listOf("global") },
            apiCompatibility = obj.optString("apiCompatibility", officialApi).ifBlank { officialApi },
            requiredBackend = obj.optString("requiredBackend", defaultRequiredBackend).ifBlank { defaultRequiredBackend },
            knownLimitations = obj.optString("knownLimitations", limitsEn).ifBlank { limitsEn }
        )
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList(length()) {
            for (i in 0 until length()) {
                val value = optString(i, "").trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }

    private fun JSONArray?.toModalityList(): List<Modality> {
        if (this == null) return emptyList()
        return buildList(length()) {
            for (i in 0 until length()) {
                Modality.fromWire(optString(i, ""))?.let(::add)
            }
        }
    }

    private fun JSONArray?.toCapabilityList(): List<ModelCapability> {
        if (this == null) return emptyList()
        return buildList(length()) {
            for (i in 0 until length()) {
                ModelCapability.fromWire(optString(i, ""))?.let(::add)
            }
        }
    }
}
