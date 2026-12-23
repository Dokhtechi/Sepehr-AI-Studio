package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.registry.ModelRegistryRepository
import com.example.domain.contract.ClientQuotaGuard
import com.example.domain.contract.QuotaDecision
import com.example.domain.model.AiCategory
import com.example.domain.model.AvailabilityStatus
import com.example.domain.model.GemmaDeploymentMode
import com.example.domain.model.Modality
import com.example.domain.model.ModelHubFilter
import com.example.domain.model.RegistrySource
import com.example.domain.model.RuntimeChannel
import com.example.domain.model.sanitizeModelDocId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModelRegistryAndFilterTest {

    @Test
    fun bundledRegistryCoversAllEightCategoriesAndVerifiedModels() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val repository = ModelRegistryRepository(context)
        val result = repository.loadInitial()

        assertTrue("Registry load failed: ${result.exceptionOrNull()}", result.isSuccess)
        val snapshot = result.getOrThrow()
        assertEquals(RegistrySource.BUNDLED_ASSET, snapshot.source)

        val categoriesPresent = snapshot.models.map { it.category }.toSet()
        assertEquals(AiCategory.entries.toSet(), categoriesPresent)

        val apiIds = snapshot.models.map { it.apiModelId }.toSet()
        listOf(
            "gemini-4-hydrogen",
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-3.8-live",
            "gemini-4-live",
            "gemini-nano-banana-3",
            "gemini-nano-banana-2.1",
            "gemini-3.1-flash-image",
            "gemini-3-pro-image",
            "gemini-3.1-flash-lite-image",
            "veo-3.1-generate-001",
            "gemini-3.8-flash-tts",
            "gemini-3.8-flash-lite-tts",
            "lyria-3-pro-preview",
            "lyria-3-clip-preview",
            "google/gemma-3n-E2B-it-litert-lm",
            "google/gemma-3n-E4B-it-litert-lm",
            "gemma-4-26b-a4b-it-maas"
        ).forEach { expectedId ->
            assertTrue("Expected official model ID missing: $expectedId", expectedId in apiIds)
        }

        // Deprecated / unverified models must NOT be active in the registry
        listOf(
            "gemini-3.1-flash-tts-preview",
            "gemini-live-1",
            "gemini-live-duplex-1"
        ).forEach { forbiddenId ->
            assertTrue("Deprecated or unverified model must not be active: $forbiddenId", forbiddenId !in apiIds)
        }

        // Verify gemini-4-live model release status is Stable (AVAILABLE_NOW), distinct from Firebase Live SDK Preview
        val gemini4Live = snapshot.models.first { it.apiModelId == "gemini-4-live" }
        assertEquals(AvailabilityStatus.AVAILABLE_NOW, gemini4Live.availability)
        assertEquals(com.example.domain.model.BillingTier.FREEMIUM_BLAZE, gemini4Live.billingTier)

        // Verify Agents are modeled as capability layers on host Gemini models
        val agents = snapshot.models.filter { it.category == AiCategory.AGENTS }
        assertTrue(agents.isNotEmpty())
        agents.forEach { agent ->
            assertEquals(RuntimeChannel.CAPABILITY_LAYER, agent.runtimeChannel)
            assertNotNull(agent.agentSpec)
            assertTrue(agent.agentSpec!!.hostModelIds.isNotEmpty())
        }

        // Verify Gemma separates Local On-Device vs Cloud Hosted
        val gemmaModels = snapshot.models.filter { it.category == AiCategory.GEMMA }
        val gemmaModes = gemmaModels.mapNotNull { it.gemmaSpec?.deploymentMode }.toSet()
        assertTrue(GemmaDeploymentMode.LOCAL_ON_DEVICE in gemmaModes)
        assertTrue(GemmaDeploymentMode.CLOUD_HOSTED in gemmaModes)

        // Verify Veo 3.1 & Lyria 3 are honestly flagged as BACKEND_REQUIRED
        val backendIds = snapshot.models
            .filter { it.runtimeChannel == RuntimeChannel.BACKEND_REQUIRED }
            .map { it.apiModelId }
            .toSet()
        assertTrue("veo-3.1-generate-001" in backendIds)
        assertTrue("lyria-3-pro-preview" in backendIds)
        assertTrue("lyria-3-clip-preview" in backendIds)
    }

    @Test
    fun filterModelsSupportsSearchCategoryModalityAvailabilityAndFavorites() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val repository = ModelRegistryRepository(context)
        val models = repository.loadInitial().getOrThrow().models

        val ttsResults = ModelRegistryRepository.filterModels(
            models = models,
            filter = ModelHubFilter(searchQuery = "tts"),
            favoriteModelIds = emptySet()
        )
        assertEquals(2, ttsResults.size)
        assertTrue(ttsResults.all { it.category == AiCategory.AUDIO })

        val favOnly = ModelRegistryRepository.filterModels(
            models = models,
            filter = ModelHubFilter(favoritesOnly = true),
            favoriteModelIds = setOf("gemini-4-hydrogen", "lyria-3-pro-preview")
        )
        assertEquals(2, favOnly.size)

        val videoModality = ModelRegistryRepository.filterModels(
            models = models,
            filter = ModelHubFilter(
                requiredModality = Modality.VIDEO,
                availabilityFilter = AvailabilityStatus.BACKEND_REQUIRED
            ),
            favoriteModelIds = emptySet()
        )
        assertEquals(listOf("veo-3.1-generate-001"), videoModality.map { it.id })
    }

    @Test
    fun sanitizeModelDocIdAlwaysMatchesFirestoreRulePattern() {
        val ruleRegex = Regex("^[a-zA-Z0-9_\\-]+$")
        val samples = listOf(
            "gemini-4-hydrogen",
            "gemini-3.8-flash-tts",
            "google/gemma-3n-E2B-it-litert-lm",
            "gemini-nano-banana-2.1"
        )
        samples.forEach { raw ->
            val sanitized = sanitizeModelDocId(raw)
            assertTrue("Sanitized ID failed rule regex: $sanitized", ruleRegex.matches(sanitized))
        }
    }

    @Test
    fun clientQuotaGuardEnforcesSlidingWindowAndRecovers() {
        var now = 1_000L
        val guard = ClientQuotaGuard(
            maxRequestsPerMinute = 2,
            windowMs = 60_000L,
            clock = { now }
        )

        assertTrue(guard.tryAcquire() is QuotaDecision.Allowed)
        assertTrue(guard.tryAcquire() is QuotaDecision.Allowed)
        val throttled = guard.tryAcquire()
        assertTrue(throttled is QuotaDecision.Throttled)
        assertTrue((throttled as QuotaDecision.Throttled).retryAfterMs > 0L)

        now += 61_000L
        assertTrue(guard.tryAcquire() is QuotaDecision.Allowed)
    }
}
