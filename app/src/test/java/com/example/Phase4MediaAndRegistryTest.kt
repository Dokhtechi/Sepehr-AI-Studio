package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.media.ExplicitMediaCreationMode
import com.example.data.media.GeminiImageGenerationEngine
import com.example.data.media.MediaExecutionStatus
import com.example.data.media.MediaIntentType
import com.example.data.media.MusicGenerationRequestSpec
import com.example.data.media.MusicVocalMode
import com.example.data.media.OfficialMediaBackendStatus
import com.example.data.media.UnactivatedVertexMediaService
import com.example.data.media.UniversalMediaGenerationRouter
import com.example.data.media.VideoAspectRatioOption
import com.example.data.media.VideoDurationOption
import com.example.data.media.VideoGenerationMode
import com.example.data.media.VideoGenerationRequestSpec
import com.example.data.registry.ModelRegistryRepository
import com.example.domain.model.Modality
import com.example.domain.model.ModelCapability
import com.example.domain.model.ReleaseStage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4MediaAndRegistryTest {

    private suspend fun loadModels() = ModelRegistryRepository(
        ApplicationProvider.getApplicationContext()
    ).loadInitial().getOrThrow().models

    @Test
    fun registrySeparatesAnalysisAndGenerationCapabilitiesStrictly() = runTest {
        val models = loadModels()

        // Text / video understanding models must NEVER claim direct image generation
        val hydrogen = models.first { it.apiModelId == "gemini-4-hydrogen" }
        assertFalse(hydrogen.canGenerateImagesDirect())
        assertFalse(hydrogen.supportsCapability(ModelCapability.IMAGE_GENERATION))
        assertFalse(hydrogen.supportsCapability(ModelCapability.VIDEO_GENERATION))

        val videoUnderstanding = models.first { it.id == "gemini-4-hydrogen-video-understanding" }
        assertFalse(videoUnderstanding.canGenerateImagesDirect())
        assertTrue(videoUnderstanding.supportsCapability(ModelCapability.VIDEO_ANALYSIS))
        assertFalse(videoUnderstanding.supportsCapability(ModelCapability.VIDEO_GENERATION))
        assertEquals("Google DeepMind", videoUnderstanding.provider)

        // Official Nano Banana image models have direct image generation + editing capability + billing flag
        val nanoBanana = models.first { it.apiModelId == "gemini-nano-banana-2.1" }
        assertTrue(nanoBanana.canGenerateImagesDirect())
        assertTrue(nanoBanana.supportsCapability(ModelCapability.IMAGE_GENERATION))
        assertTrue(nanoBanana.supportsCapability(ModelCapability.IMAGE_EDITING))
        assertTrue(nanoBanana.billingRequired)
        assertEquals(ReleaseStage.STABLE, nanoBanana.releaseStage)
        assertEquals("FIREBASE_AI_LOGIC_GOOGLE_AI", nanoBanana.apiBackend)

        // Veo & Lyria explicitly declare Vertex AI backend requirement & billing
        val veo = models.first { it.apiModelId == "veo-3.1-generate-001" }
        assertTrue(veo.supportsCapability(ModelCapability.VIDEO_GENERATION))
        assertTrue(veo.billingRequired)
        assertTrue(veo.requiredBackend.contains("Vertex AI", ignoreCase = true))

        val lyria = models.first { it.apiModelId == "lyria-3-pro-preview" }
        assertTrue(lyria.supportsCapability(ModelCapability.MUSIC_GENERATION))
        assertTrue(lyria.billingRequired)
        assertEquals(ReleaseStage.PREVIEW, lyria.releaseStage)
        assertNotNull(lyria.requiredBackend)
    }

    @Test
    fun naturalPersianImagePromptAutoRoutesFromTextModelToNanoBanana() = runTest {
        val models = loadModels()
        val selectedTextModel = models.first { it.apiModelId == "gemini-4-hydrogen" }

        val decision = UniversalMediaGenerationRouter.route(
            prompt = "یک عکس از بازی بچه با خاک بساز",
            attachedModalities = emptySet(),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = selectedTextModel,
            preferredImageModelId = null,
            registryModels = models
        )

        assertEquals(MediaIntentType.IMAGE, decision.intent)
        assertEquals(MediaExecutionStatus.SUPPORTED_DIRECT_IMAGE, decision.executionStatus)
        assertTrue(decision.wasAutoRouted)
        assertEquals("gemini-nano-banana-3", decision.targetModel?.apiModelId)
        assertEquals(1, decision.requestedBatchCount)
    }

    @Test
    fun batchImagePromptExtractsVariationCountSafely() = runTest {
        val models = loadModels()
        val selectedTextModel = models.first { it.apiModelId == "gemini-4-hydrogen" }

        val decision = UniversalMediaGenerationRouter.route(
            prompt = "۳ تا عکس از کوهستان برفی هنگام طلوع آفتاب بساز",
            attachedModalities = emptySet(),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = selectedTextModel,
            preferredImageModelId = "gemini-3-pro-image",
            registryModels = models
        )

        assertEquals(MediaIntentType.IMAGE, decision.intent)
        assertEquals(MediaExecutionStatus.SUPPORTED_DIRECT_IMAGE, decision.executionStatus)
        assertEquals("gemini-3-pro-image", decision.targetModel?.apiModelId)
        assertEquals(3, decision.requestedBatchCount)
    }

    @Test
    fun imageEditingPromptWithAttachmentOrPriorGeneratedImageRoutesToImageEdit() = runTest {
        val models = loadModels()
        val selectedTextModel = models.first { it.apiModelId == "gemini-4-hydrogen" }

        // Case 1: User attaches a photo and asks to restyle it
        val attachedEdit = UniversalMediaGenerationRouter.route(
            prompt = "این عکس را به سبک نقاشی رنگ روغن تبدیل کن",
            attachedModalities = setOf(Modality.IMAGE),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = selectedTextModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.IMAGE_EDIT, attachedEdit.intent)
        assertEquals(MediaExecutionStatus.SUPPORTED_DIRECT_IMAGE, attachedEdit.executionStatus)
        assertEquals("gemini-nano-banana-3", attachedEdit.targetModel?.apiModelId)

        // Case 2: Conversational follow-up editing a previously generated image in chat
        val followUpEdit = UniversalMediaGenerationRouter.route(
            prompt = "پس‌زمینه را تغییر بده و جنگل اضافه کن",
            attachedModalities = emptySet(),
            hasEditableConversationImage = true,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = selectedTextModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.IMAGE_EDIT, followUpEdit.intent)
        assertEquals(MediaExecutionStatus.SUPPORTED_DIRECT_IMAGE, followUpEdit.executionStatus)
    }

    @Test
    fun attachedImageAnalysisAndMetaPromptWritingStayInTextChat() = runTest {
        val models = loadModels()
        val selectedTextModel = models.first { it.apiModelId == "gemini-4-hydrogen" }

        // Analyzing an attached image must stay in multimodal text chat
        val analyzePhoto = UniversalMediaGenerationRouter.route(
            prompt = "این عکس را تحلیل کن و توضیح بده چه چیزی داخلش هست",
            attachedModalities = setOf(Modality.IMAGE),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = selectedTextModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.TEXT, analyzePhoto.intent)
        assertEquals(MediaExecutionStatus.SUPPORTED_DIRECT_TEXT, analyzePhoto.executionStatus)

        // Asking the model to write a prompt must NOT trigger image generation
        val metaPrompt = UniversalMediaGenerationRouter.route(
            prompt = "یک پرامپت بنویس برای طراحی پوستر نمایشگاه کتاب",
            attachedModalities = emptySet(),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = selectedTextModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.TEXT, metaPrompt.intent)
        assertEquals(MediaExecutionStatus.SUPPORTED_DIRECT_TEXT, metaPrompt.executionStatus)
    }

    @Test
    fun videoAndMusicRequestsRouteToHonestUnactivatedContractsWithoutFakeOutputs() = runTest {
        val models = loadModels()
        val selectedTextModel = models.first { it.apiModelId == "gemini-4-hydrogen" }
        val service = UnactivatedVertexMediaService()
        assertFalse(service.isVideoBackendConfigured())
        assertFalse(service.isMusicBackendConfigured())

        val videoDecision = UniversalMediaGenerationRouter.route(
            prompt = "یک ویدیوی ۶ ثانیه‌ای از پرواز پرنده روی دریا بساز",
            attachedModalities = emptySet(),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = selectedTextModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.VIDEO, videoDecision.intent)
        assertEquals(MediaExecutionStatus.BACKEND_NOT_ENABLED_VIDEO, videoDecision.executionStatus)
        assertEquals("veo-3.1-generate-001", videoDecision.targetModel?.apiModelId)

        val videoJob = service.submitVideoGeneration(
            VideoGenerationRequestSpec(
                prompt = "Bird flying over ocean",
                mode = VideoGenerationMode.TEXT_TO_VIDEO,
                duration = VideoDurationOption.SEC_6,
                aspectRatio = VideoAspectRatioOption.LANDSCAPE_16_9
            )
        )
        assertEquals(OfficialMediaBackendStatus.NOT_ENABLED_BACKEND_REQUIRED, videoJob.status)
        assertNull(videoJob.outputUri)
        assertTrue(videoJob.requirementsFa.any { it.contains("Billing", ignoreCase = true) })

        val musicDecision = UniversalMediaGenerationRouter.route(
            prompt = "یک موسیقی آرام بی‌کلام برای مطالعه بساز",
            attachedModalities = emptySet(),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = selectedTextModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.MUSIC, musicDecision.intent)
        assertEquals(MediaExecutionStatus.BACKEND_NOT_ENABLED_MUSIC, musicDecision.executionStatus)
        assertEquals("lyria-3-pro-preview", musicDecision.targetModel?.apiModelId)

        val musicJob = service.submitMusicGeneration(
            MusicGenerationRequestSpec(
                prompt = "Calm study ambient track",
                vocalMode = MusicVocalMode.INSTRUMENTAL,
                genre = "Ambient",
                mood = "Calm",
                durationSeconds = 30
            )
        )
        assertEquals(OfficialMediaBackendStatus.NOT_ENABLED_BACKEND_REQUIRED, musicJob.status)
        assertNull(musicJob.outputUri)
        assertTrue(musicJob.requirementsEn.any { it.contains("Billing", ignoreCase = true) })
    }

    @Test
    fun speechRequestRoutesToTtsStudioAndImageEnginePromptBuilderFormatsCleanly() = runTest {
        val models = loadModels()
        val selectedTextModel = models.first { it.apiModelId == "gemini-4-hydrogen" }

        val speechDecision = UniversalMediaGenerationRouter.route(
            prompt = "یک فایل صوتی گویندگی برای این متن بساز",
            attachedModalities = emptySet(),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = selectedTextModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.SPEECH, speechDecision.intent)
        assertEquals(MediaExecutionStatus.SUPPORTED_REDIRECT_TTS, speechDecision.executionStatus)
        assertTrue(speechDecision.targetModel?.apiModelId?.contains("tts") == true)

        val formatted = GeminiImageGenerationEngine.buildEffectiveImagePrompt(
            userPrompt = "Make the sky golden sunset",
            priorEditContextSummary = "Child playing in sand",
            variationIndex = 2,
            totalVariations = 3
        )
        assertTrue(formatted.contains("Child playing in sand"))
        assertTrue(formatted.contains("variation #2 of 3"))
    }
}
