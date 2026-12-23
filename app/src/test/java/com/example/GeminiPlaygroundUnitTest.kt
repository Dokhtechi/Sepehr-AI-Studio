package com.example

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.GeminiChatEngine
import com.example.data.ai.GeminiErrorClassifier
import com.example.data.ai.GroundingWebSource
import com.example.data.media.AttachmentMediaProcessor
import com.example.data.media.PreparedInlinePart
import com.example.data.registry.ModelRegistryRepository
import com.example.domain.model.AttachmentUploadState
import com.example.domain.model.ChatAttachmentMeta
import com.example.domain.model.ChatSessionConfig
import com.example.domain.model.GeminiErrorCategory
import com.example.domain.model.Modality
import com.example.ui.playground.MarkdownBlock
import com.example.ui.playground.MarkdownParser
import com.google.firebase.ai.type.ThinkingLevel
import java.io.File
import java.io.FileOutputStream
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiPlaygroundUnitTest {

    @Test
    fun thinkingConfigClampingPreventsInvalidMinimalOnHydrogenAndFlash() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val models = ModelRegistryRepository(context).loadInitial().getOrThrow().models

        val hydrogen = models.first { it.apiModelId == "gemini-4-hydrogen" }
        val flash = models.first { it.apiModelId == "gemini-3.8-flash" }
        val lite = models.first { it.apiModelId == "gemini-3.5-flash-lite" }

        val badConfig = ChatSessionConfig(
            modelId = hydrogen.id,
            temperature = 4.5f,
            topP = 1.8f,
            topK = 250,
            maxOutputTokens = 999_999,
            thinkingLevel = "MINIMAL"
        )

        val clampedHydrogen = badConfig.clampForModel(hydrogen)
        assertEquals("LOW", clampedHydrogen.thinkingLevel)
        assertEquals(ThinkingLevel.LOW, GeminiChatEngine.resolveThinkingLevel(hydrogen, "MINIMAL"))
        assertEquals(2.0f, clampedHydrogen.temperature, 0.001f)
        assertEquals(1.0f, clampedHydrogen.topP, 0.001f)
        assertEquals(100, clampedHydrogen.topK)
        assertEquals(hydrogen.maxOutputTokens, clampedHydrogen.maxOutputTokens)

        val clampedFlash = badConfig.clampForModel(flash)
        assertEquals("LOW", clampedFlash.thinkingLevel)

        val clampedLite = badConfig.clampForModel(lite)
        assertEquals("MINIMAL", clampedLite.thinkingLevel)
        assertEquals(ThinkingLevel.MINIMAL, GeminiChatEngine.resolveThinkingLevel(lite, "MINIMAL"))
    }

    @Test
    fun attachmentValidationEnforcesModalityAnd20MbMemorySafety() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val hydrogen = ModelRegistryRepository(context).loadInitial().getOrThrow()
            .models.first { it.apiModelId == "gemini-4-hydrogen" }

        // Valid image, PDF, TXT, audio, video under 19 MB
        listOf(
            "image/jpeg" to 2L * 1024 * 1024,
            "image/png" to 1L * 1024 * 1024,
            "image/webp" to 512L * 1024,
            "application/pdf" to 8L * 1024 * 1024,
            "text/plain" to 32L * 1024,
            "audio/mpeg" to 5L * 1024 * 1024,
            "video/mp4" to 15L * 1024 * 1024
        ).forEach { (mime, size) ->
            val modality = AttachmentMediaProcessor.mapMimeToModality(mime)
            val (state, _) = AttachmentMediaProcessor.validateAttachment(mime, size, modality, hydrogen)
            assertEquals("Expected READY_INLINE for $mime", AttachmentUploadState.READY_INLINE, state)
        }

        // Oversized video (25 MB) must be rejected without RAM allocation
        val (tooLargeState, reason) = AttachmentMediaProcessor.validateAttachment(
            mimeType = "video/mp4",
            sizeBytes = 25L * 1024 * 1024,
            modality = Modality.VIDEO,
            activeModel = hydrogen
        )
        assertEquals(AttachmentUploadState.TOO_LARGE_FOR_INLINE, tooLargeState)
        assertNotNull(reason)

        // Unsupported executable MIME rejected
        val (unsupportedState, _) = AttachmentMediaProcessor.validateAttachment(
            mimeType = "application/x-msdownload",
            sizeBytes = 1024L,
            modality = AttachmentMediaProcessor.mapMimeToModality("application/x-msdownload"),
            activeModel = hydrogen
        )
        assertEquals(AttachmentUploadState.UNSUPPORTED_MEDIA, unsupportedState)

        // Memory-safe downsampling calculation for ultra-high-res camera photo
        assertEquals(4, AttachmentMediaProcessor.computeInSampleSize(8000, 6000, 2048))
        assertEquals(1, AttachmentMediaProcessor.computeInSampleSize(1280, 720, 2048))
    }

    @Test
    fun attachmentMetadataRoundTripsJsonWithStorageRefs() {
        val items = listOf(
            ChatAttachmentMeta(
                id = "att1",
                displayName = "architecture.pdf",
                mimeType = "application/pdf",
                sizeBytes = 2_450_000L,
                modality = Modality.DOCUMENT,
                storagePath = "users/u1/chat_attachments/conv_1/att1_architecture.pdf",
                downloadUrl = "https://storage.googleapis.com/example/att1"
            )
        )
        val json = ChatAttachmentMeta.toJson(items)
        val decoded = ChatAttachmentMeta.fromJson(json)
        assertEquals(1, decoded.size)
        assertEquals("architecture.pdf", decoded[0].displayName)
        assertEquals(Modality.DOCUMENT, decoded[0].modality)
        assertEquals(items[0].storagePath, decoded[0].storagePath)
        assertEquals(items[0].downloadUrl, decoded[0].downloadUrl)
    }

    @Test
    fun errorClassifierCoversAllTenRequiredCategoriesAndFailoverSafety() {
        val fallbacks = listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite")

        assertEquals(
            GeminiErrorCategory.NETWORK,
            GeminiErrorClassifier.classify(UnknownHostException("offline"), "gemini-4-hydrogen", fallbacks).category
        )
        assertEquals(
            GeminiErrorCategory.AUTH,
            GeminiErrorClassifier.classify(Exception("401 Unauthenticated"), "gemini-4-hydrogen", fallbacks).category
        )
        assertEquals(
            GeminiErrorCategory.PERMISSION_DENIED,
            GeminiErrorClassifier.classify(Exception("403 App Check token invalid"), "gemini-4-hydrogen", fallbacks).category
        )
        assertEquals(
            GeminiErrorCategory.QUOTA_EXCEEDED,
            GeminiErrorClassifier.classify(Exception("RESOURCE_EXHAUSTED quota limit"), "gemini-4-hydrogen", fallbacks).category
        )
        assertEquals(
            GeminiErrorCategory.RATE_LIMIT,
            GeminiErrorClassifier.classify(Exception("HTTP 429 Too Many Requests"), "gemini-4-hydrogen", fallbacks).category
        )
        val modelNotFound = GeminiErrorClassifier.classify(
            Exception("404 model gemini-old not found"),
            "gemini-old",
            fallbacks
        )
        assertEquals(GeminiErrorCategory.MODEL_NOT_FOUND, modelNotFound.category)
        assertEquals("gemini-4-hydrogen", modelNotFound.suggestedFallbackModelId)

        assertEquals(
            GeminiErrorCategory.UNSUPPORTED_MEDIA,
            GeminiErrorClassifier.classify(Exception("Unsupported MIME type"), "gemini-4-hydrogen", fallbacks).category
        )
        assertEquals(
            GeminiErrorCategory.FILE_TOO_LARGE,
            GeminiErrorClassifier.classify(Exception("413 Payload Too Large"), "gemini-4-hydrogen", fallbacks).category
        )
        assertEquals(
            GeminiErrorCategory.TIMEOUT,
            GeminiErrorClassifier.classify(Exception("Request deadline exceeded"), "gemini-4-hydrogen", fallbacks).category
        )
        assertEquals(
            GeminiErrorCategory.SERVER_ERROR,
            GeminiErrorClassifier.classify(Exception("503 Service Overloaded"), "gemini-4-hydrogen", fallbacks).category
        )

        // Never fail over on CancellationException
        assertFalse(GeminiErrorClassifier.isTransientFailoverEligible(CancellationException("User stopped")))
    }

    @Test
    fun markdownParserHandlesHeadingsTablesCodeBlocksAndJson() {
        val sample = """
            # Architecture Summary
            
            | Layer | Responsibility |
            | --- | --- |
            | Domain | Models & Contracts |
            | Data | Firebase AI & Firestore |
            
            ```kotlin
            fun greet(name: String) = "Hello, ${'$'}name"
            ```
            
            ```json
            {"model":"gemini-4-hydrogen","streaming":true}
            ```
        """.trimIndent()

        val blocks = MarkdownParser.parse(sample)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.text == "Architecture Summary" })
        val table = blocks.filterIsInstance<MarkdownBlock.Table>().first()
        assertEquals(listOf("Layer", "Responsibility"), table.headers)
        assertEquals(2, table.rows.size)

        val codeBlocks = blocks.filterIsInstance<MarkdownBlock.CodeBlock>()
        assertEquals(2, codeBlocks.size)
        assertEquals("kotlin", codeBlocks[0].language)
        assertEquals("json", codeBlocks[1].language)
        assertTrue(codeBlocks[1].isValidJson)
        assertTrue(MarkdownParser.formatJsonPretty(codeBlocks[1].code).contains("\n"))
    }

    @Test
    fun imageAttachmentInspectAndPrepareInlineSucceedsWithoutStreamError() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val hydrogen = ModelRegistryRepository(context).loadInitial().getOrThrow()
            .models.first { it.apiModelId == "gemini-4-hydrogen" }

        // Create a real JPEG file on disk simulating a user-picked camera photo
        val sourceFile = File(context.cacheDir, "1000191218.jpg")
        val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(40, 120, 210))
        FileOutputStream(sourceFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()

        try {
            val processor = AttachmentMediaProcessor(context)
            val staged = processor.inspectUri(Uri.fromFile(sourceFile), hydrogen)
            assertEquals(AttachmentUploadState.READY_INLINE, staged.uploadState)
            assertEquals("image/jpeg", staged.meta.mimeType)
            assertEquals(Modality.IMAGE, staged.meta.modality)
            assertTrue(staged.meta.sizeBytes > 0L)
            assertTrue(staged.localUri.startsWith("file://"))

            // Even if original source file disappears (simulating expired Photo Picker URI grant),
            // cached copy must prepare cleanly without "Unable to open image stream."
            sourceFile.delete()

            val prepared = processor.prepareInlinePart(
                staged = staged,
                remainingBudgetBytes = AttachmentMediaProcessor.MAX_TOTAL_REQUEST_BYTES
            ).getOrThrow()
            assertTrue(prepared is PreparedInlinePart.BinaryInline)
            val binary = prepared as PreparedInlinePart.BinaryInline
            assertEquals("image/jpeg", binary.mimeType)
            assertTrue(binary.bytes.isNotEmpty())

            // Cleanup removes cached staged file
            processor.deleteStagedCacheFile(staged.localUri)
            val cachedPath = Uri.parse(staged.localUri).path
            assertNotNull(cachedPath)
            assertFalse(File(cachedPath!!).exists())

            // Also verify image/jpg and HEIC/HEIF normalization & support
            assertEquals("image/jpeg", AttachmentMediaProcessor.resolveMimeType("image/jpg", "photo.jpg"))
            assertTrue(AttachmentMediaProcessor.isSupportedImageMime("image/heic"))
            assertTrue(AttachmentMediaProcessor.isSupportedImageMime("image/heif"))
        } finally {
            sourceFile.delete()
        }
    }

    @Test
    fun googleSearchGroundingEnabledByDefaultAndFormatsSources() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val hydrogen = ModelRegistryRepository(context).loadInitial().getOrThrow()
            .models.first { it.apiModelId == "gemini-4-hydrogen" }

        val defaultConfig = ChatSessionConfig.defaultForModel(hydrogen)
        assertTrue(defaultConfig.googleSearchEnabled)

        val sysPrompt = GeminiChatEngine.buildEffectiveSystemInstruction(
            userInstruction = "پاسخ کوتاه بده",
            googleSearchEnabled = true,
            todayIsoDate = "2026-12-22"
        )
        assertNotNull(sysPrompt)
        assertTrue(sysPrompt!!.contains("2026-12-22"))
        assertTrue(sysPrompt.contains("Google Search"))
        assertTrue(sysPrompt.contains("پاسخ کوتاه بده"))

        val offPrompt = GeminiChatEngine.buildEffectiveSystemInstruction(
            userInstruction = "",
            googleSearchEnabled = false
        )
        assertEquals(null, offPrompt)

        val grounded = GeminiChatEngine.appendGroundingFooter(
            bodyText = "این یک خلاصه خبری به‌روز است.",
            sources = listOf(GroundingWebSource("Reuters News", "https://www.reuters.com/world/example")),
            queries = listOf("latest news 2026")
        )
        assertTrue(grounded.contains("منابع جستجوی گوگل"))
        assertTrue(grounded.contains("[Reuters News](https://www.reuters.com/world/example)"))
        assertTrue(grounded.contains("latest news 2026"))

        // Verify multi-stage quota & Search failover cascade rotates cleanly to non-search fallback
        val allModels = ModelRegistryRepository(context).loadInitial().getOrThrow().models
        val flash = allModels.first { it.apiModelId == "gemini-3.8-flash" }
        val lite = allModels.first { it.apiModelId == "gemini-3.5-flash-lite" }

        val plan = GeminiChatEngine.buildAttemptPlan(
            primarySpec = hydrogen,
            fallbackSpecs = listOf(flash, lite),
            googleSearchEnabled = true
        )
        assertEquals("gemini-4-hydrogen", plan[0].modelSpec.apiModelId)
        assertTrue(plan[0].googleSearchEnabled)
        assertFalse(plan[0].isFailover)

        assertEquals("gemini-3.8-flash", plan[1].modelSpec.apiModelId)
        assertTrue(plan[1].googleSearchEnabled)
        assertTrue(plan[1].isFailover)

        assertEquals("gemini-4-hydrogen", plan[2].modelSpec.apiModelId)
        assertFalse(plan[2].googleSearchEnabled)
        assertTrue(plan[2].searchDroppedDueToQuota)

        assertTrue(plan.any { it.modelSpec.apiModelId == "gemini-3.5-flash-lite" && !it.googleSearchEnabled && it.searchDroppedDueToQuota })

        val quotaFallbackNote = GeminiChatEngine.appendGroundingFooter(
            bodyText = "پاسخ بر اساس دانش پایه مدل.",
            sources = emptyList(),
            queries = emptyList(),
            searchDroppedDueToQuota = true
        )
        assertTrue(quotaFallbackNote.contains("سهمیه جستجوی زنده گوگل"))
    }
}
