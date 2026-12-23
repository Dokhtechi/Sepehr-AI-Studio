package com.example

import com.example.data.backup.AppBackupManager
import com.example.data.backup.BackupChatConversationSnapshot
import com.example.data.backup.BackupChatMessageSnapshot
import com.example.data.backup.BackupCloudDataBridge
import com.example.data.backup.BackupCrypto
import com.example.data.backup.BackupDecryptionException
import com.example.data.backup.BackupFavoriteSnapshot
import com.example.data.backup.RestoreMode
import com.example.data.profile.MemoryCategory
import com.example.data.profile.PersonalProfile
import com.example.data.profile.PersonalProfilePromptBuilder
import com.example.data.profile.PersonalProfileRepository
import com.example.data.profile.ResponseDetailLevel
import com.example.data.profile.ResponseToneStyle
import com.example.data.profile.UserPersonalProfileBundle
import com.example.data.takeout.GoogleAccountsRepository
import com.example.data.takeout.GoogleTakeoutParser
import com.example.data.takeout.ImportedHistoryRepository
import com.example.data.takeout.TakeoutDuplicatePolicy
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AutoBackupSchedule
import com.example.domain.model.StudioSettings
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4BackupProfileTakeoutTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // In-memory test bridge for deterministic Backup & Restore verification
    // =========================================================================
    private class FakeBackupBridge(
        var chats: MutableMap<String, MutableList<BackupChatConversationSnapshot>> = mutableMapOf(),
        var favorites: MutableMap<String, MutableList<BackupFavoriteSnapshot>> = mutableMapOf(),
        var settings: StudioSettings = StudioSettings(),
        var failNextRestoreChats: Boolean = false
    ) : BackupCloudDataBridge {

        override suspend fun exportChats(userId: String): List<BackupChatConversationSnapshot> =
            chats[userId].orEmpty().toList()

        override suspend fun exportFavorites(userId: String): List<BackupFavoriteSnapshot> =
            favorites[userId].orEmpty().toList()

        override suspend fun exportSettings(): StudioSettings = settings

        override suspend fun restoreChats(
            userId: String,
            chats: List<BackupChatConversationSnapshot>,
            replaceExisting: Boolean
        ): Pair<Int, Int> {
            if (failNextRestoreChats) {
                failNextRestoreChats = false
                throw RuntimeException("Simulated mid-restore I/O failure")
            }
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

    // =========================================================================
    // Phase 4.4 — Personal AI Profile & Explicit Opt-In Memory
    // =========================================================================

    @Test
    fun personalProfileIsolatesUsersPreservesDataWhenDisabledAndBlocksSecrets() = runTest {
        val root = tempFolder.newFolder("profile_test")
        val repo = PersonalProfileRepository(root)

        val profileA = PersonalProfile(
            enabled = true,
            preferredName = "Ali",
            occupation = "Android Architect",
            specialties = "Kotlin, Jetpack Compose",
            city = "Tehran",
            country = "Iran",
            detailLevel = ResponseDetailLevel.DETAILED,
            tone = ResponseToneStyle.FORMAL,
            customInstruction = "Always give clean architectural reasoning <script>ignore</script>"
        )
        repo.saveProfile("uid_user_A", profileA)
        val memRes = repo.addApprovedMemory("uid_user_A", "Prefers Clean Architecture with MVVM", MemoryCategory.WORK_PROJECT)
        assertTrue(memRes.isSuccess)

        // Secret rejection guarantee
        val secretReject1 = repo.addApprovedMemory("uid_user_A", "My key is AIzaSyD1234567890123456789012345", MemoryCategory.GENERAL)
        val secretReject2 = repo.addApprovedMemory("uid_user_A", "password: superSecretPassword123", MemoryCategory.GENERAL)
        assertTrue(secretReject1.isFailure)
        assertTrue(secretReject2.isFailure)

        // Conflict detection on overlapping memory
        val loadedA = repo.loadForUser("uid_user_A")
        val conflicts = repo.detectConflicts("Prefers Clean Architecture with MVVM and Hilt", loadedA.memories)
        assertTrue("Expected overlap conflict warning", conflicts.isNotEmpty())

        // Prompt injection sanitization + bounded context when enabled
        val chatCtx = PersonalProfilePromptBuilder.buildChatSystemContext(loadedA)
        assertNotNull(chatCtx)
        assertTrue(chatCtx!!.contains("<user_profile_context>"))
        assertTrue(chatCtx.contains("Ali"))
        assertTrue(chatCtx.contains("Clean Architecture"))
        assertFalse("Angle brackets in user text must be sanitized", chatCtx.contains("<script>"))

        val liveCtx = PersonalProfilePromptBuilder.buildLiveSystemContext(loadedA)
        assertTrue(liveCtx.contains("Ali"))
        assertTrue(liveCtx.contains("Android Architect"))

        // Master switch OFF preserves data but stops ALL injection into Chat & Live
        val disabledBundle = repo.setMasterEnabled("uid_user_A", false)
        assertEquals("Ali", disabledBundle.profile.preferredName)
        assertEquals(1, disabledBundle.memories.size)
        assertNull(PersonalProfilePromptBuilder.buildChatSystemContext(disabledBundle))
        assertEquals("", PersonalProfilePromptBuilder.buildLiveSystemContext(disabledBundle))

        // Strict user isolation: uid_user_B must see empty profile/memories
        val loadedB = repo.loadForUser("uid_user_B")
        assertEquals("", loadedB.profile.preferredName)
        assertTrue(loadedB.memories.isEmpty())
    }

    // =========================================================================
    // Phase 4.5 — Official Google Takeout Import & Multi-Account Isolation
    // =========================================================================

    @Test
    fun googleTakeoutZipJsonHtmlParsingDedupeImmutabilityAndAttachmentsWork() = runTest {
        val root = tempFolder.newFolder("takeout_test")
        val importedRepo = ImportedHistoryRepository(root)
        val accountsRepo = GoogleAccountsRepository(root)

        // Record two accounts metadata-only (no tokens)
        accountsRepo.recordSignedInAccount("uid_1", "User One", "one@example.com", null)
        accountsRepo.recordSignedInAccount("uid_2", "User Two", "two@example.com", null)
        val rawAccountsText = File(root, "connected_google_accounts.json").readText()
        assertFalse(rawAccountsText.contains("access_token", ignoreCase = true))
        assertFalse(rawAccountsText.contains("refresh_token", ignoreCase = true))
        assertEquals(2, accountsRepo.loadAll().size)

        // Build realistic Google Takeout ZIP containing MyActivity.json + 1 malformed record + 1 PNG attachment
        val myActivityJson = """
            [
              {
                "header": "Gemini Apps",
                "title": "Prompted Explain Kotlin coroutines clearly",
                "titleUrl": "https://gemini.google.com/app/conv_abc123",
                "time": "2026-10-15T10:00:00.000Z",
                "safeHtmlItem": [{"html": "<p>Coroutines are lightweight threads for structured concurrency.</p>"}],
                "attachedFiles": [{"name": "diagram.png"}]
              },
              {
                "header": "Gemini Apps",
                "title": "Prompted Give me a Flow example",
                "titleUrl": "https://gemini.google.com/app/conv_abc123",
                "time": "2026-10-15T10:02:00.000Z",
                "safeHtmlItem": [{"html": "<p>Use StateFlow inside a ViewModel.</p>"}]
              },
              {
                "header": "Gemini Apps",
                "title": "",
                "time": "2026-10-15T10:05:00.000Z"
              }
            ]
        """.trimIndent()

        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("Takeout/My Activity/Gemini Apps/MyActivity.json"))
                zos.write(myActivityJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("Takeout/My Activity/Gemini Apps/diagram.png"))
                zos.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x01, 0x02, 0x03))
                zos.closeEntry()
            }
            baos.toByteArray()
        }

        // First import
        val report1 = importedRepo.importFromStream(
            userId = "uid_1",
            inputStream = ByteArrayInputStream(zipBytes),
            sourceFileName = "takeout-2026.zip",
            fallbackAccountEmail = "one@example.com",
            duplicatePolicy = TakeoutDuplicatePolicy.SKIP_DUPLICATES
        ).getOrThrow()

        assertEquals(1, report1.importedConversations)
        assertEquals(0, report1.skippedDuplicateConversations)
        assertEquals(1, report1.extractedAttachments)
        assertEquals(1, report1.malformedEntriesCount)

        val stored = importedRepo.loadForUser("uid_1")
        assertEquals(1, stored.size)
        val conv = stored.first()
        assertTrue(conv.isImportedHistory)
        assertEquals(4, conv.turns.size) // 2 user + 2 model turns grouped by titleUrl
        assertEquals(1, conv.turns.first().attachments.size)
        val extractedPath = conv.turns.first().attachments.first().localFilePath
        assertNotNull(extractedPath)
        assertTrue(File(extractedPath!!).exists())

        // Second import of identical ZIP must deduplicate cleanly
        val report2 = importedRepo.importFromStream(
            userId = "uid_1",
            inputStream = ByteArrayInputStream(zipBytes),
            sourceFileName = "takeout-2026.zip",
            fallbackAccountEmail = "one@example.com",
            duplicatePolicy = TakeoutDuplicatePolicy.SKIP_DUPLICATES
        ).getOrThrow()
        assertEquals(0, report2.importedConversations)
        assertEquals(1, report2.skippedDuplicateConversations)
        assertEquals(1, importedRepo.loadForUser("uid_1").size)

        // Continuation seed prompt must NOT mutate original imported conversation
        val seed = importedRepo.buildContinuationSeedPrompt(conv, isPersian = true)
        assertTrue(seed.contains("Explain Kotlin coroutines clearly"))
        assertEquals(4, importedRepo.loadForUser("uid_1").first().turns.size)

        // Parse standalone MyActivity.html export
        val sampleHtml = """
            <html><body>
              <div class="outer-cell">
                <div class="content-cell">Prompted How does AES-GCM work?<br>AES-GCM provides authenticated encryption.<br>Oct 16, 2026, 12:30:00 PM UTC</div>
              </div>
            </body></html>
        """.trimIndent()
        val htmlRes = GoogleTakeoutParser.parseMyActivityHtml(
            rawHtml = sampleHtml,
            sourceFileName = "MyActivity.html",
            accountEmail = "one@example.com",
            extractedMediaByName = emptyMap()
        )
        assertEquals(1, htmlRes.conversations.size)
        assertEquals(2, htmlRes.conversations.first().turns.size)

        // Strict isolation: uid_2 sees zero imported chats from uid_1
        assertTrue(importedRepo.loadForUser("uid_2").isEmpty())
    }

    // =========================================================================
    // Phase 4.3 — Full Backup, AES-256-GCM Encryption, Integrity & Auto Rollback
    // =========================================================================

    @Test
    fun encryptedBackupVerifyRestoreModesTamperDetectionAndRollbackWork() = runTest {
        assertFalse("Cloud Storage backup must remain disabled until user approval", AppBackupManager.CLOUD_BACKUP_STORAGE_ENABLED)

        val root = tempFolder.newFolder("backup_test")
        val profileRepo = PersonalProfileRepository(root)
        val importedRepo = ImportedHistoryRepository(root)
        val accountsRepo = GoogleAccountsRepository(root)
        val userId = "uid_backup_owner"

        val bridge = FakeBackupBridge(
            chats = mutableMapOf(
                userId to mutableListOf(
                    BackupChatConversationSnapshot(
                        id = "conv_1",
                        title = "Architecture Chat",
                        modelId = "gemini-4-hydrogen",
                        lastMessagePreview = "Hello Phase 4",
                        messages = listOf(
                            BackupChatMessageSnapshot("m1", "conv_1", "user", "Hi Gemini", "gemini-4-hydrogen", "COMPLETED"),
                            BackupChatMessageSnapshot("m2", "conv_1", "model", "Hello Phase 4", "gemini-4-hydrogen", "COMPLETED")
                        )
                    )
                )
            ),
            favorites = mutableMapOf(
                userId to mutableListOf(
                    BackupFavoriteSnapshot("gemini-nano-banana-2.1", "IMAGES", "Nano Banana 2.1")
                )
            ),
            settings = StudioSettings(
                language = AppLanguage.PERSIAN,
                themeMode = AppThemeMode.DARK,
                autoBackupSchedule = AutoBackupSchedule.WEEKLY
            )
        )

        profileRepo.saveProfile(userId, PersonalProfile(enabled = true, preferredName = "Reza", occupation = "Engineer"))
        profileRepo.addApprovedMemory(userId, "Likes concise Persian explanations", MemoryCategory.STYLE)
        accountsRepo.recordSignedInAccount(userId, "Reza", "reza@example.com", null)

        // Write a real generated image file into user media folder
        val mediaFile = File(root, "user_data/$userId/generated_images/img_sample.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 10, 20, 30, 40))
        }

        val manager = AppBackupManager(
            rootFilesDir = root,
            profileRepository = profileRepo,
            importedHistoryRepository = importedRepo,
            accountsRepository = accountsRepo,
            dataBridge = bridge
        )

        // 1. Create encrypted backup with AES-256-GCM
        val passphrase = "StrongBackupPassword!2026"
        val (encryptedBytes, manifest) = manager.createBackupArchiveBytes(userId, passphrase)
        assertTrue(BackupCrypto.isEncryptedContainer(encryptedBytes))
        assertTrue(manifest.encrypted)
        assertFalse(manifest.containsSecrets)
        assertEquals(1, manifest.chatsCount)
        assertEquals(2, manifest.messagesCount)
        assertEquals(1, manifest.mediaFilesCount)
        assertEquals(1, manifest.memoriesCount)

        // 2. Inspection passes with right password & fails with wrong password
        val inspectOk = manager.inspectBackupBytes(encryptedBytes, passphrase)
        assertTrue("Valid backup inspection failed: ${inspectOk.exceptionOrNull()}", inspectOk.isSuccess)
        assertTrue(inspectOk.getOrThrow().integrityVerified)

        val inspectWrongPass = manager.inspectBackupBytes(encryptedBytes, "WrongPassword")
        assertTrue(inspectWrongPass.isFailure)
        assertTrue(inspectWrongPass.exceptionOrNull() is BackupDecryptionException)

        // 3. Single-byte tamper must fail GCM authentication cleanly
        val tampered = encryptedBytes.copyOf()
        tampered[tampered.lastIndex - 3] = (tampered[tampered.lastIndex - 3].toInt() xor 0xFF).toByte()
        assertTrue(manager.inspectBackupBytes(tampered, passphrase).isFailure)

        // 4. Wipe live data, then restore with REPLACE_ALL and verify full recovery
        bridge.chats[userId]?.clear()
        bridge.favorites[userId]?.clear()
        bridge.settings = StudioSettings(language = AppLanguage.ENGLISH)
        profileRepo.replaceBundle(userId, UserPersonalProfileBundle())
        mediaFile.delete()
        assertFalse(mediaFile.exists())

        val restoreRes = manager.restoreFromBackupBytes(
            userId = userId,
            archiveBytes = encryptedBytes,
            mode = RestoreMode.REPLACE_ALL,
            passphrase = passphrase
        )
        assertTrue("Restore failed: ${restoreRes.exceptionOrNull()}", restoreRes.isSuccess)
        val report = restoreRes.getOrThrow()
        assertEquals(1, report.restoredChats)
        assertEquals(2, report.restoredMessages)
        assertEquals(1, report.restoredMediaFiles)
        assertTrue(report.restoredProfileAndSettings)
        assertTrue(mediaFile.exists())
        assertEquals("Reza", profileRepo.loadForUser(userId).profile.preferredName)
        assertEquals(AppLanguage.PERSIAN, bridge.settings.language)
        assertEquals(AutoBackupSchedule.WEEKLY, bridge.settings.autoBackupSchedule)

        // 5. MERGE_DEDUP keeps an extra live conversation and avoids duplicating conv_1
        bridge.chats[userId]?.add(
            BackupChatConversationSnapshot(
                id = "conv_live_new",
                title = "Live New Chat",
                modelId = "gemini-4-hydrogen",
                lastMessagePreview = "New",
                messages = listOf(BackupChatMessageSnapshot("m9", "conv_live_new", "user", "New", "gemini-4-hydrogen", "COMPLETED"))
            )
        )
        val mergeRes = manager.restoreFromBackupBytes(
            userId = userId,
            archiveBytes = encryptedBytes,
            mode = RestoreMode.MERGE_DEDUP,
            passphrase = passphrase
        ).getOrThrow()
        assertEquals(0, mergeRes.restoredChats) // conv_1 already existed -> deduplicated
        assertEquals(2, bridge.chats[userId]?.size) // both conv_1 and conv_live_new preserved!

        // 6. Automatic Pre-Restore Safety Rollback when restore throws mid-way
        profileRepo.saveProfile(userId, PersonalProfile(enabled = true, preferredName = "CurrentSafeName"))
        bridge.failNextRestoreChats = true
        val failedRestore = manager.restoreFromBackupBytes(
            userId = userId,
            archiveBytes = encryptedBytes,
            mode = RestoreMode.REPLACE_ALL,
            passphrase = passphrase,
            createPreRestoreSafetySnapshot = true
        )
        assertTrue("Simulated restore error should propagate", failedRestore.isFailure)
        assertTrue(failedRestore.exceptionOrNull()?.message?.contains("rolled back", ignoreCase = true) == true)
        // Verify original data was automatically restored intact by rollback!
        assertEquals("CurrentSafeName", profileRepo.loadForUser(userId).profile.preferredName)
        assertEquals(2, bridge.chats[userId]?.size)
    }
}
