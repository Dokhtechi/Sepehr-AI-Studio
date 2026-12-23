package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.LiveSessionConfig
import com.example.data.backup.AppBackupManager
import com.example.data.backup.BackupChatConversationSnapshot
import com.example.data.backup.BackupChatMessageSnapshot
import com.example.data.backup.BackupCloudDataBridge
import com.example.data.backup.BackupDecryptionException
import com.example.data.backup.BackupFavoriteSnapshot
import com.example.data.backup.RestoreMode
import com.example.data.media.ExplicitMediaCreationMode
import com.example.data.media.GeminiImageGenerationEngine
import com.example.data.media.GeneratedImageOutput
import com.example.data.media.GeneratedMediaGalleryRepository
import com.example.data.media.MediaExecutionStatus
import com.example.data.media.MediaIntentType
import com.example.data.media.UniversalMediaGenerationRouter
import com.example.data.profile.MemoryCategory
import com.example.data.profile.PersonalProfile
import com.example.data.profile.PersonalProfilePromptBuilder
import com.example.data.profile.PersonalProfileRepository
import com.example.data.profile.ResponseDetailLevel
import com.example.data.profile.ResponseToneStyle
import com.example.data.profile.UserPersonalProfileBundle
import com.example.data.registry.ModelRegistryRepository
import com.example.data.takeout.GoogleAccountsRepository
import com.example.data.takeout.ImportedHistoryRepository
import com.example.data.takeout.TakeoutDuplicatePolicy
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AutoBackupSchedule
import com.example.domain.model.ChatAttachmentMeta
import com.example.domain.model.LiveInteractionMode
import com.example.domain.model.LiveLanguageMode
import com.example.domain.model.Modality
import com.example.domain.model.ModelCapability
import com.example.domain.model.StudioSettings
import com.example.domain.model.VadSettings
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase 4.7 Final Production Verification Suite:
 * 1. Official Firebase AI Logic Image Models (`gemini-nano-banana-3` + 4 preserved models)
 * 2. Image generation/editing routing, batch-2, gallery save/load, chat attachment JSON persistence
 * 3. Full Backup & Restore with chats, PNG image, WAV audio, PDF document, settings, profile + memories
 *    (wipe -> restore -> byte-level media check -> Merge vs Replace -> corrupted file & wrong passphrase)
 * 4. Google Takeout ordering, timestamps, attachments, duplicate prevention, immutable continuation
 * 5. Multi-Account strict UID isolation (chats, image gallery, profile/memories, backups, sign-out safety)
 * 6. Gemini Live regression: FULL_DUPLEX_AEC & AUTO_PERSIAN_FIRST defaults preserved + personal profile context
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase47ProductionVerificationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class InMemoryBackupBridge(
        val chats: MutableMap<String, MutableList<BackupChatConversationSnapshot>> = mutableMapOf(),
        val favorites: MutableMap<String, MutableList<BackupFavoriteSnapshot>> = mutableMapOf(),
        var settings: StudioSettings = StudioSettings()
    ) : BackupCloudDataBridge {
        override suspend fun exportChats(userId: String) = chats[userId].orEmpty().toList()
        override suspend fun exportFavorites(userId: String) = favorites[userId].orEmpty().toList()
        override suspend fun exportSettings() = settings

        override suspend fun restoreChats(
            userId: String,
            chats: List<BackupChatConversationSnapshot>,
            replaceExisting: Boolean
        ): Pair<Int, Int> {
            val list = this.chats.getOrPut(userId) { mutableListOf() }
            if (replaceExisting) list.clear()
            val existingIds = list.map { it.id }.toSet()
            var addedC = 0
            var addedM = 0
            chats.forEach { conv ->
                if (replaceExisting || conv.id !in existingIds) {
                    list.add(conv)
                    addedC++
                    addedM += conv.messages.size
                }
            }
            return addedC to addedM
        }

        override suspend fun restoreFavorites(
            userId: String,
            favorites: List<BackupFavoriteSnapshot>,
            replaceExisting: Boolean
        ) {
            val list = this.favorites.getOrPut(userId) { mutableListOf() }
            if (replaceExisting) list.clear()
            val existing = list.map { it.modelId }.toSet()
            favorites.forEach { fav ->
                if (replaceExisting || fav.modelId !in existing) list.add(fav)
            }
        }

        override suspend fun restoreSettings(settings: StudioSettings) {
            this.settings = settings
        }
    }

    @Test
    fun phase47_section1_nanoBanana3AndAllFourLegacyImageModelsAreRegisteredAndSupported() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val models = ModelRegistryRepository(context).loadInitial().getOrThrow().models

        val requiredImageModels = listOf(
            "gemini-nano-banana-3",
            "gemini-nano-banana-2.1",
            "gemini-3.1-flash-image",
            "gemini-3.1-flash-lite-image",
            "gemini-3-pro-image"
        )

        requiredImageModels.forEach { modelId ->
            val spec = models.firstOrNull { it.apiModelId == modelId }
            assertNotNull("Required image model missing from registry: $modelId", spec)
            assertTrue("$modelId must support direct image generation", spec!!.canGenerateImagesDirect())
            assertTrue("$modelId must support IMAGE_GENERATION", spec.supportsCapability(ModelCapability.IMAGE_GENERATION))
            assertTrue("$modelId must support IMAGE_EDITING", spec.supportsCapability(ModelCapability.IMAGE_EDITING))
            assertTrue("$modelId must be flagged billingRequired=true (Blaze)", spec.billingRequired)
            assertTrue("$modelId must be allowed by GeminiImageGenerationEngine", modelId in GeminiImageGenerationEngine.OFFICIAL_IMAGE_MODEL_IDS)
        }

        val nano3 = models.first { it.apiModelId == "gemini-nano-banana-3" }
        assertTrue("gemini-nano-banana-3 should be default in IMAGES category", nano3.defaultInCategory)
        assertEquals("gemini-nano-banana-3", UniversalMediaGenerationRouter.DEFAULT_IMAGE_MODEL_ID)

        // Verify gemini-3-pro-image accurately does NOT claim video input
        val proImage = models.first { it.apiModelId == "gemini-3-pro-image" }
        assertFalse("gemini-3-pro-image does not accept video input", Modality.VIDEO in proImage.inputModalities)
    }

    @Test
    fun phase47_section2_imageRoutingPersianEnglishBatch2MultiTurnEditAndGalleryPersistence() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val models = ModelRegistryRepository(context).loadInitial().getOrThrow().models
        val textModel = models.first { it.apiModelId == "gemini-4-hydrogen" }

        // 1. Persian prompt
        val faDecision = UniversalMediaGenerationRouter.route(
            prompt = "یک عکس از غروب آفتاب کنار دریای خزر بساز",
            attachedModalities = emptySet(),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = textModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.IMAGE, faDecision.intent)
        assertEquals(MediaExecutionStatus.SUPPORTED_DIRECT_IMAGE, faDecision.executionStatus)
        assertEquals("gemini-nano-banana-3", faDecision.targetModel?.apiModelId)

        // 2. English prompt
        val enDecision = UniversalMediaGenerationRouter.route(
            prompt = "Generate a minimalist architectural photo of a modern museum in daylight",
            attachedModalities = emptySet(),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = textModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.IMAGE, enDecision.intent)
        assertEquals(MediaExecutionStatus.SUPPORTED_DIRECT_IMAGE, enDecision.executionStatus)

        // 3. Batch of 2 images in one prompt
        val batch2Decision = UniversalMediaGenerationRouter.route(
            prompt = "۲ تا عکس از یک گربه ایرانی روی قالیچه بساز",
            attachedModalities = emptySet(),
            hasEditableConversationImage = false,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = textModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.IMAGE, batch2Decision.intent)
        assertEquals(2, batch2Decision.requestedBatchCount)

        // 4. Multi-turn conversational Persian edit of prior generated image
        val editTurn1 = UniversalMediaGenerationRouter.route(
            prompt = "این عکس را به سبک آبرنگ تبدیل کن",
            attachedModalities = emptySet(),
            hasEditableConversationImage = true,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = textModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.IMAGE_EDIT, editTurn1.intent)

        val editTurn2 = UniversalMediaGenerationRouter.route(
            prompt = "پس‌زمینه را عوض کن و آسمان شب پرستاره اضافه کن",
            attachedModalities = emptySet(),
            hasEditableConversationImage = true,
            explicitMode = ExplicitMediaCreationMode.AUTO,
            selectedChatModel = textModel,
            preferredImageModelId = null,
            registryModels = models
        )
        assertEquals(MediaIntentType.IMAGE_EDIT, editTurn2.intent)

        // 5. Save, reload, and serialize chat attachment metadata cleanly
        val galleryRepo = GeneratedMediaGalleryRepository(context)
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
        val saved = galleryRepo.saveGeneratedImage(
            userId = "uid_gallery_verify",
            output = GeneratedImageOutput(
                pngBytes = fakePng,
                width = 1024,
                height = 1024,
                modelId = "gemini-nano-banana-3",
                aspectRatioLabel = "1:1",
                resolutionLabel = "1K"
            ),
            prompt = "یک عکس از غروب آفتاب کنار دریای خزر بساز",
            isEdit = false,
            conversationId = "conv_img_1"
        )
        assertTrue(File(saved.localFilePath).exists())
        assertArrayEquals(fakePng, File(saved.localFilePath).readBytes())
        assertEquals(1, galleryRepo.loadForUser("uid_gallery_verify").size)

        val meta = ChatAttachmentMeta(
            id = saved.id,
            displayName = saved.fileName,
            mimeType = "image/png",
            sizeBytes = saved.sizeBytes,
            modality = Modality.IMAGE,
            localFilePath = saved.localFilePath,
            isGeneratedMedia = true,
            routingBadge = "gemini-nano-banana-3"
        )
        val json = ChatAttachmentMeta.toJson(listOf(meta))
        val decoded = ChatAttachmentMeta.fromJson(json)
        assertEquals(1, decoded.size)
        assertEquals(saved.localFilePath, decoded.first().localFilePath)
        assertTrue(decoded.first().isGeneratedMedia)
        assertEquals("gemini-nano-banana-3", decoded.first().routingBadge)
    }

    @Test
    fun phase47_section3_fullBackupAndRestoreWithChatImageAudioPdfSettingsProfileMergeReplaceAndCorruption() = runTest {
        val root = tempFolder.newFolder("p47_backup_full")
        val profileRepo = PersonalProfileRepository(root)
        val importedRepo = ImportedHistoryRepository(root)
        val accountsRepo = GoogleAccountsRepository(root)
        val uid = "uid_full_test"

        val bridge = InMemoryBackupBridge(
            chats = mutableMapOf(
                uid to mutableListOf(
                    BackupChatConversationSnapshot(
                        id = "conv_alpha",
                        title = "Multimodal Study Session",
                        modelId = "gemini-4-hydrogen",
                        lastMessagePreview = "خلاصه PDF آماده شد",
                        messages = listOf(
                            BackupChatMessageSnapshot("m1", "conv_alpha", "user", "این فایل PDF را خلاصه کن", "gemini-4-hydrogen", "COMPLETED"),
                            BackupChatMessageSnapshot("m2", "conv_alpha", "model", "خلاصه PDF آماده شد", "gemini-4-hydrogen", "COMPLETED")
                        )
                    )
                )
            ),
            favorites = mutableMapOf(
                uid to mutableListOf(
                    BackupFavoriteSnapshot("gemini-nano-banana-3", "IMAGES", "Nano Banana 3")
                )
            ),
            settings = StudioSettings(
                themeMode = AppThemeMode.DARK,
                language = AppLanguage.PERSIAN,
                autoBackupSchedule = AutoBackupSchedule.DAILY
            )
        )

        profileRepo.saveProfile(
            uid,
            PersonalProfile(
                enabled = true,
                preferredName = "Mehdi",
                occupation = "Systems Engineer",
                detailLevel = ResponseDetailLevel.DETAILED,
                tone = ResponseToneStyle.FORMAL
            )
        )
        profileRepo.addApprovedMemory(uid, "Always respond with structured Persian bullet points", MemoryCategory.STYLE)

        // Create real binary files for Image (PNG), Audio (WAV header), and PDF document (%PDF-1.7)
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7, 6)
        val wavBytes = "RIFF\u0024\u0000\u0000\u0000WAVEfmt ".toByteArray(Charsets.ISO_8859_1) + ByteArray(32) { it.toByte() }
        val pdfBytes = "%PDF-1.7\n1 0 obj << /Type /Catalog >> endobj\n%%EOF".toByteArray(Charsets.UTF_8)

        val imgFile = File(root, "user_data/$uid/generated_images/sunset_nano3.png").apply {
            parentFile?.mkdirs(); writeBytes(pngBytes)
        }
        val wavFile = File(root, "saved_audio/tts_sample.wav").apply {
            parentFile?.mkdirs(); writeBytes(wavBytes)
        }
        val pdfFile = File(root, "user_data/$uid/imported_media/architecture_spec.pdf").apply {
            parentFile?.mkdirs(); writeBytes(pdfBytes)
        }

        val manager = AppBackupManager(root, profileRepo, importedRepo, accountsRepo, bridge)
        val passphrase = "Phase47!VerifiedPassword"
        val (archiveBytes, manifest) = manager.createBackupArchiveBytes(uid, passphrase)

        assertEquals(1, manifest.chatsCount)
        assertEquals(2, manifest.messagesCount)
        assertEquals(3, manifest.mediaFilesCount) // PNG + WAV + PDF
        assertEquals(1, manifest.memoriesCount)
        assertFalse(manifest.containsSecrets)

        // Wipe EVERYTHING
        bridge.chats[uid]?.clear()
        bridge.favorites[uid]?.clear()
        bridge.settings = StudioSettings(language = AppLanguage.ENGLISH, themeMode = AppThemeMode.LIGHT)
        profileRepo.replaceBundle(uid, UserPersonalProfileBundle())
        imgFile.delete(); wavFile.delete(); pdfFile.delete()
        assertFalse(imgFile.exists()); assertFalse(wavFile.exists()); assertFalse(pdfFile.exists())

        // Restore with REPLACE_ALL
        val replaceReport = manager.restoreFromBackupBytes(uid, archiveBytes, RestoreMode.REPLACE_ALL, passphrase).getOrThrow()
        assertEquals(1, replaceReport.restoredChats)
        assertEquals(2, replaceReport.restoredMessages)
        assertEquals(3, replaceReport.restoredMediaFiles)
        assertTrue(replaceReport.restoredProfileAndSettings)

        // Verify byte-for-byte restoration of PNG, WAV, and PDF
        assertTrue(imgFile.exists()); assertArrayEquals(pngBytes, imgFile.readBytes())
        assertTrue(wavFile.exists()); assertArrayEquals(wavBytes, wavFile.readBytes())
        assertTrue(pdfFile.exists()); assertArrayEquals(pdfBytes, pdfFile.readBytes())

        // Verify messages, settings, and profile
        assertEquals("خلاصه PDF آماده شد", bridge.chats[uid]?.first()?.messages?.last()?.text)
        assertEquals(AppLanguage.PERSIAN, bridge.settings.language)
        assertEquals(AutoBackupSchedule.DAILY, bridge.settings.autoBackupSchedule)
        assertEquals("Mehdi", profileRepo.loadForUser(uid).profile.preferredName)
        assertEquals(1, profileRepo.loadForUser(uid).memories.size)

        // Verify MERGE_DEDUP keeps an added chat and doesn't duplicate conv_alpha
        bridge.chats[uid]?.add(
            BackupChatConversationSnapshot(
                id = "conv_beta",
                title = "Post-Restore Chat",
                modelId = "gemini-4-hydrogen",
                lastMessagePreview = "New turn",
                messages = listOf(BackupChatMessageSnapshot("m3", "conv_beta", "user", "New turn", "gemini-4-hydrogen", "COMPLETED"))
            )
        )
        val mergeReport = manager.restoreFromBackupBytes(uid, archiveBytes, RestoreMode.MERGE_DEDUP, passphrase).getOrThrow()
        assertEquals(0, mergeReport.restoredChats)
        assertEquals(2, bridge.chats[uid]?.size)

        // Verify wrong passphrase and corrupted archive are rejected cleanly
        val wrongPass = manager.inspectBackupBytes(archiveBytes, "IncorrectPassphrase")
        assertTrue(wrongPass.isFailure)
        assertTrue(wrongPass.exceptionOrNull() is BackupDecryptionException)

        val corrupted = archiveBytes.copyOf().apply { this[size / 2] = (this[size / 2].toInt() xor 0x5A).toByte() }
        assertTrue(manager.inspectBackupBytes(corrupted, passphrase).isFailure)
    }

    @Test
    fun phase47_section4_and_5_multiAccountStrictIsolationAndTakeoutContinuation() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val root = tempFolder.newFolder("p47_multi_account")
        val profileRepo = PersonalProfileRepository(root)
        val importedRepo = ImportedHistoryRepository(root)
        val accountsRepo = GoogleAccountsRepository(root)
        val galleryRepo = GeneratedMediaGalleryRepository(context)
        val bridge = InMemoryBackupBridge()
        val backupManager = AppBackupManager(root, profileRepo, importedRepo, accountsRepo, bridge)

        val uid1 = "google_uid_account_one"
        val uid2 = "google_uid_account_two"

        accountsRepo.recordSignedInAccount(uid1, "Account One", "acc1@example.com", null)
        accountsRepo.recordSignedInAccount(uid2, "Account Two", "acc2@example.com", null)

        // Populate Account 1 data
        profileRepo.saveProfile(uid1, PersonalProfile(enabled = true, preferredName = "Sara"))
        profileRepo.addApprovedMemory(uid1, "Account One private memory", MemoryCategory.IDENTITY)
        bridge.chats[uid1] = mutableListOf(
            BackupChatConversationSnapshot("c1", "Account 1 Secret Chat", "gemini-4-hydrogen", "Secret", messages = emptyList())
        )
        val fakePng1 = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 1, 1, 1)
        galleryRepo.saveGeneratedImage(
            uid1,
            GeneratedImageOutput(fakePng1, 512, 512, "gemini-nano-banana-3", "1:1", "1K"),
            prompt = "Account 1 image",
            isEdit = false,
            conversationId = "c1"
        )

        // Populate Account 2 data
        profileRepo.saveProfile(uid2, PersonalProfile(enabled = true, preferredName = "Omid"))
        bridge.chats[uid2] = mutableListOf(
            BackupChatConversationSnapshot("c2", "Account 2 Chat", "gemini-4-hydrogen", "Hello", messages = emptyList())
        )

        // Import Takeout into Account 1 ONLY
        val takeoutJson = """
            [
              {
                "header": "Gemini Apps",
                "title": "Prompted Design a Persian audio studio",
                "titleUrl": "https://gemini.google.com/app/thread_99",
                "time": "2026-11-01T08:00:00.000Z",
                "safeHtmlItem": [{"html": "<p>Start with AudioRecord + AEC.</p>"}]
              },
              {
                "header": "Gemini Apps",
                "title": "Prompted Add VAD next",
                "titleUrl": "https://gemini.google.com/app/thread_99",
                "time": "2026-11-01T08:05:00.000Z",
                "safeHtmlItem": [{"html": "<p>Use energy + hysteresis thresholds.</p>"}]
              }
            ]
        """.trimIndent()
        val takeoutZip = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("Takeout/My Activity/Gemini Apps/MyActivity.json"))
                zos.write(takeoutJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            baos.toByteArray()
        }
        val impReport = importedRepo.importFromStream(
            uid1, ByteArrayInputStream(takeoutZip), "takeout_acc1.zip", "acc1@example.com", TakeoutDuplicatePolicy.SKIP_DUPLICATES
        ).getOrThrow()
        assertEquals(1, impReport.importedConversations)

        // Verify strict Account 1 vs Account 2 separation
        assertEquals("Sara", profileRepo.loadForUser(uid1).profile.preferredName)
        assertEquals("Omid", profileRepo.loadForUser(uid2).profile.preferredName)
        assertEquals(1, profileRepo.loadForUser(uid1).memories.size)
        assertEquals(0, profileRepo.loadForUser(uid2).memories.size)
        assertEquals(1, importedRepo.loadForUser(uid1).size)
        assertEquals(0, importedRepo.loadForUser(uid2).size)
        assertTrue(galleryRepo.loadForUser(uid1).isNotEmpty())
        assertTrue(galleryRepo.loadForUser(uid2).isEmpty())

        // Verify chronological turn order & immutable continuation
        val impConv = importedRepo.loadForUser(uid1).first()
        assertEquals(4, impConv.turns.size)
        assertTrue(impConv.turns[0].timestampMillis <= impConv.turns[2].timestampMillis)
        val seed = importedRepo.buildContinuationSeedPrompt(impConv, isPersian = true)
        assertTrue(seed.contains("Design a Persian audio studio"))
        assertEquals(4, importedRepo.loadForUser(uid1).first().turns.size)

        // Verify separate backups per UID
        val (_, manifest1) = backupManager.createBackupArchiveBytes(uid1, null)
        val (_, manifest2) = backupManager.createBackupArchiveBytes(uid2, null)
        assertEquals(uid1, manifest1.userId)
        assertEquals(uid2, manifest2.userId)
        assertNotEquals(backupManager.localBackupsDir(uid1).canonicalPath, backupManager.localBackupsDir(uid2).canonicalPath)

        // Signing out / removing Account 1 metadata MUST NOT delete Account 2's data
        accountsRepo.removeAccountMetadata(uid1)
        assertEquals("Omid", profileRepo.loadForUser(uid2).profile.preferredName)
        assertEquals(1, bridge.chats[uid2]?.size)
    }

    @Test
    fun phase47_section6_geminiLiveDefaultsAndPersonalProfileInjectionRemainIntact() {
        val profileBundle = UserPersonalProfileBundle(
            profile = PersonalProfile(
                enabled = true,
                preferredName = "Kaveh",
                occupation = "Mobile Developer",
                detailLevel = ResponseDetailLevel.BALANCED,
                tone = ResponseToneStyle.FRIENDLY,
                customInstruction = "Speak natural Persian"
            )
        )
        val liveSystemPrompt = PersonalProfilePromptBuilder.buildLiveSystemContext(profileBundle)
        assertTrue(liveSystemPrompt.contains("Kaveh"))
        assertTrue(liveSystemPrompt.contains("Speak natural Persian"))

        val config = LiveSessionConfig(
            modelId = "gemini-3.8-live",
            voiceName = "Aoede",
            languageCode = "fa-IR",
            vadSettings = VadSettings(),
            systemPrompt = liveSystemPrompt
        )
        // Confirm untouched stable Phase 3.6 defaults
        assertEquals(LiveInteractionMode.FULL_DUPLEX_AEC, config.interactionMode)
        assertEquals(LiveLanguageMode.AUTO_PERSIAN_FIRST, config.languageMode)
        assertEquals(liveSystemPrompt, config.systemPrompt)
    }
}
