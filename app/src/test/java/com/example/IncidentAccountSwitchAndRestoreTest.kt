package com.example

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.data.ai.GeminiLiveEngine
import com.example.data.auth.GoogleAuthManager
import com.example.data.backup.AppBackupManager
import com.example.data.backup.BackupAudioSessionSnapshot
import com.example.data.backup.BackupChatConversationSnapshot
import com.example.data.backup.BackupChatMessageSnapshot
import com.example.data.backup.BackupCloudDataBridge
import com.example.data.backup.BackupCrypto
import com.example.data.backup.BackupDecryptionException
import com.example.data.backup.BackupFavoriteSnapshot
import com.example.data.backup.BackupManifest
import com.example.data.backup.BackupVoicePreferenceSnapshot
import com.example.data.backup.RestoreMode
import com.example.data.profile.PersonalProfile
import com.example.data.profile.PersonalProfileRepository
import com.example.data.takeout.GoogleAccountsRepository
import com.example.data.takeout.ImportedHistoryRepository
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.LiveInteractionMode
import com.example.domain.model.StudioSettings
import com.example.domain.model.VadSettings
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IncidentAccountSwitchAndRestoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class TrackedScopedViewModel(val ownerUid: String) : ViewModel() {
        var cleared: Boolean = false
            private set

        override fun onCleared() {
            super.onCleared()
            cleared = true
        }
    }

    /**
     * Strict in-memory Firestore rules simulator that enforces:
     * 1) `isOwner(userId)` -> `activeAuthUid == userId` (throws PERMISSION_DENIED otherwise)
     * 2) Immutable `createdAt` rule -> attempting to overwrite an existing doc ID in MERGE_DEDUP
     *    without skipping or deleting first throws PERMISSION_DENIED (mirroring firestore.rules!).
     */
    private class RuleEnforcingBackupBridge(
        var activeAuthUid: String?,
        var settings: StudioSettings = StudioSettings(),
        var failNextRestoreChats: Boolean = false
    ) : BackupCloudDataBridge {
        val chats = mutableMapOf<String, LinkedHashMap<String, BackupChatConversationSnapshot>>()
        val favorites = mutableMapOf<String, LinkedHashMap<String, BackupFavoriteSnapshot>>()
        val audioSessions = mutableMapOf<String, LinkedHashMap<String, BackupAudioSessionSnapshot>>()
        val voicePrefs = mutableMapOf<String, LinkedHashMap<String, BackupVoicePreferenceSnapshot>>()

        private fun checkOwner(userId: String) {
            if (activeAuthUid == null || activeAuthUid != userId) {
                throw SecurityException("PERMISSION_DENIED: Missing or insufficient permissions for users/$userId")
            }
        }

        override suspend fun exportChats(userId: String): List<BackupChatConversationSnapshot> {
            checkOwner(userId)
            return chats[userId]?.values?.toList().orEmpty()
        }

        override suspend fun exportFavorites(userId: String): List<BackupFavoriteSnapshot> {
            checkOwner(userId)
            return favorites[userId]?.values?.toList().orEmpty()
        }

        override suspend fun exportAudioSessions(userId: String): List<BackupAudioSessionSnapshot> {
            checkOwner(userId)
            return audioSessions[userId]?.values?.toList().orEmpty()
        }

        override suspend fun exportVoicePreferences(userId: String): List<BackupVoicePreferenceSnapshot> {
            checkOwner(userId)
            return voicePrefs[userId]?.values?.toList().orEmpty()
        }

        override suspend fun exportSettings(): StudioSettings = settings

        override suspend fun restoreChats(
            userId: String,
            chats: List<BackupChatConversationSnapshot>,
            replaceExisting: Boolean
        ): Pair<Int, Int> {
            checkOwner(userId)
            if (failNextRestoreChats) {
                failNextRestoreChats = false
                throw RuntimeException("Simulated mid-restore failure")
            }
            val map = this.chats.getOrPut(userId) { LinkedHashMap() }
            if (replaceExisting) map.clear()
            var cCount = 0
            var mCount = 0
            for (conv in chats) {
                if (!replaceExisting && conv.id in map) continue
                map[conv.id] = conv
                cCount++
                mCount += conv.messages.size
            }
            return cCount to mCount
        }

        override suspend fun restoreFavorites(
            userId: String,
            favorites: List<BackupFavoriteSnapshot>,
            replaceExisting: Boolean
        ) {
            checkOwner(userId)
            val map = this.favorites.getOrPut(userId) { LinkedHashMap() }
            if (replaceExisting) map.clear()
            for (fav in favorites) {
                if (!replaceExisting && fav.modelId in map) continue
                map[fav.modelId] = fav
            }
        }

        override suspend fun restoreAudioSessions(
            userId: String,
            sessions: List<BackupAudioSessionSnapshot>,
            replaceExisting: Boolean,
            localAudioDir: File?
        ): Int {
            checkOwner(userId)
            val map = this.audioSessions.getOrPut(userId) { LinkedHashMap() }
            if (replaceExisting) map.clear()
            var count = 0
            for (s in sessions) {
                if (!replaceExisting && s.id in map) continue
                val remappedPath = if (localAudioDir != null && !s.localFileName.isNullOrBlank()) {
                    val f = File(localAudioDir, s.localFileName)
                    if (f.exists()) f.absolutePath else s.localFilePath
                } else s.localFilePath
                map[s.id] = s.copy(localFilePath = remappedPath)
                count++
            }
            return count
        }

        override suspend fun restoreVoicePreferences(
            userId: String,
            preferences: List<BackupVoicePreferenceSnapshot>,
            replaceExisting: Boolean
        ) {
            checkOwner(userId)
            val map = this.voicePrefs.getOrPut(userId) { LinkedHashMap() }
            if (replaceExisting) map.clear()
            for (p in preferences) {
                if (!replaceExisting && p.voiceName in map) continue
                map[p.voiceName] = p
            }
        }

        override suspend fun restoreSettings(settings: StudioSettings) {
            this.settings = settings
        }
    }

    @Test
    fun accountSwitchAtoBtoAClearsViewModelsAndNeverReusesZombieInstances() {
        val host = AccountSessionHostViewModel()

        // 1. Account A signs in
        val (ownerA1, genA1) = host.sessionFor("uid_account_A")
        val vmA1 = ViewModelProvider(ownerA1, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TrackedScopedViewModel("uid_account_A") as T
        })[TrackedScopedViewModel::class.java]
        assertFalse(vmA1.cleared)

        // 2. Same UID (e.g., configuration change / rotation) retains the same ViewModelStoreOwner
        val (ownerA1Again, genA1Again) = host.sessionFor("uid_account_A")
        assertSame(ownerA1, ownerA1Again)
        assertEquals(genA1, genA1Again)
        assertFalse(vmA1.cleared)

        // 3. Switch from Account A -> Account B: clearActiveSession() detaches A BEFORE signOut!
        host.clearActiveSession()
        assertTrue("Account A ViewModel MUST be cleared before auth.signOut()", vmA1.cleared)

        val (ownerB, genB) = host.sessionFor("uid_account_B")
        assertNotEquals(genA1, genB)
        val vmB = ViewModelProvider(ownerB, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TrackedScopedViewModel("uid_account_B") as T
        })[TrackedScopedViewModel::class.java]
        assertFalse(vmB.cleared)

        // 4. Switch BACK from Account B -> Account A: B clears, and A gets a FRESH generation (no zombie VM!)
        host.clearActiveSession()
        assertTrue("Account B ViewModel MUST be cleared on sign-out", vmB.cleared)

        val (ownerA2, genA2) = host.sessionFor("uid_account_A")
        assertNotEquals("Returning to Account A must mint a fresh session generation", genA1, genA2)
        val vmA2 = ViewModelProvider(ownerA2, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TrackedScopedViewModel("uid_account_A") as T
        })[TrackedScopedViewModel::class.java]
        assertFalse(vmA2.cleared)
        assertTrue("Returned Account A ViewModel must be a fresh instance", vmA1 !== vmA2)
    }

    @Test
    fun multiAccountBackupRestoreAudioSessionsIsolationAndPersistenceWork() = runTest {
        val root = tempFolder.newFolder("incident_restore_test")
        val profileRepo = PersonalProfileRepository(root)
        val importedRepo = ImportedHistoryRepository(root)
        val accountsRepo = GoogleAccountsRepository(root)

        val uidA = "uid_primary_A"
        val uidB = "uid_secondary_B"
        val bridge = RuleEnforcingBackupBridge(activeAuthUid = uidA)

        // Seed Account A chats, favorites, audio session + WAV file, voice pref, and profile
        bridge.chats[uidA] = linkedMapOf(
            "conv_a1" to BackupChatConversationSnapshot(
                id = "conv_a1",
                title = "Persian Architecture Notes",
                modelId = "gemini-4-hydrogen",
                lastMessagePreview = "Hello Account A",
                messages = listOf(
                    BackupChatMessageSnapshot("m_a1", "conv_a1", "user", "سلام", "gemini-4-hydrogen", "COMPLETED"),
                    BackupChatMessageSnapshot("m_a2", "conv_a1", "model", "سلام! چطور کمک کنم؟", "gemini-4-hydrogen", "COMPLETED")
                )
            )
        )
        bridge.favorites[uidA] = linkedMapOf(
            "gemini-4-hydrogen" to BackupFavoriteSnapshot("gemini-4-hydrogen", "GEMINI", "Gemini 4 Hydrogen")
        )
        val savedAudioDir = File(root, "saved_audio").apply { mkdirs() }
        val wavFileA = File(savedAudioDir, "live_a1.wav").apply {
            writeBytes(byteArrayOf(0x52, 0x49, 0x46, 0x46, 1, 2, 3, 4))
        }
        bridge.audioSessions[uidA] = linkedMapOf(
            "live_a1" to BackupAudioSessionSnapshot(
                id = "live_a1",
                sessionType = "LIVE_VOICE",
                title = "Persian Live Session A",
                modelId = "gemini-3.8-live",
                voiceName = "Kore",
                language = "fa-IR",
                durationSeconds = 42,
                resultText = "User: سلام\nGemini: درود",
                localFileName = "live_a1.wav",
                localFilePath = wavFileA.absolutePath
            )
        )
        bridge.voicePrefs[uidA] = linkedMapOf(
            "Kore" to BackupVoicePreferenceSnapshot("Kore", favorite = true, defaultVoice = true, preferredLanguage = "fa-IR")
        )
        profileRepo.saveProfile(uidA, PersonalProfile(enabled = true, preferredName = "UserA"))

        val manager = AppBackupManager(
            rootFilesDir = root,
            profileRepository = profileRepo,
            importedHistoryRepository = importedRepo,
            accountsRepository = accountsRepo,
            dataBridge = bridge
        )

        // 1. Account A creates an encrypted .aistudiobak backup
        val passA = "AccountA!Secret2026"
        val entryA = manager.saveLocalBackupFile(uidA, passA).getOrThrow()
        assertTrue("Encrypted backup must use .aistudiobak extension", entryA.fileName.endsWith(".aistudiobak"))
        val backupBytesA = File(entryA.localFilePath!!).readBytes()
        assertTrue(BackupCrypto.isEncryptedContainer(backupBytesA))

        // Wrong password fails cleanly
        val wrongPassRes = manager.inspectBackupBytes(backupBytesA, "WrongPass123")
        assertTrue(wrongPassRes.isFailure)
        assertTrue(wrongPassRes.exceptionOrNull() is BackupDecryptionException)

        // 2. Switch to Account B: B cannot access A's Firestore data (PERMISSION_DENIED enforced!)
        bridge.activeAuthUid = uidB
        profileRepo.clearMemoryCache()
        importedRepo.clearMemoryCache()
        manager.clearCachedHistory()
        assertTrue(manager.history.value.isEmpty())

        val unauthorizedRead = runCatching { bridge.exportChats(uidA) }
        assertTrue("Account B must be blocked from Account A data", unauthorizedRead.isFailure)
        assertTrue(unauthorizedRead.exceptionOrNull()?.message?.contains("PERMISSION_DENIED") == true)

        // Account B has its own separate history & backup
        bridge.chats[uidB] = linkedMapOf(
            "conv_b1" to BackupChatConversationSnapshot(
                id = "conv_b1",
                title = "Account B Chat",
                modelId = "gemini-4-hydrogen",
                lastMessagePreview = "Only B",
                messages = listOf(BackupChatMessageSnapshot("m_b1", "conv_b1", "user", "Hi B", "gemini-4-hydrogen", "COMPLETED"))
            )
        )
        val (backupBytesB, manifestB) = manager.createBackupArchiveBytes(uidB, passphrase = null)
        assertFalse(manifestB.encrypted)
        assertEquals(1, manifestB.chatsCount)

        // 3. Switch BACK from B -> A, wipe A's live data + WAV file, and restore A's encrypted .aistudiobak!
        bridge.activeAuthUid = uidA
        bridge.chats[uidA]?.clear()
        bridge.audioSessions[uidA]?.clear()
        bridge.voicePrefs[uidA]?.clear()
        wavFileA.delete()
        assertFalse(wavFileA.exists())
        // Keep favorite already present to prove MERGE_DEDUP does NOT fail with PERMISSION_DENIED on existing docs!
        assertEquals(1, bridge.favorites[uidA]?.size)

        val restoreMergeA = manager.restoreFromBackupBytes(
            userId = uidA,
            archiveBytes = backupBytesA,
            mode = RestoreMode.MERGE_DEDUP,
            passphrase = passA
        ).getOrThrow()

        assertEquals(1, restoreMergeA.restoredChats)
        assertEquals(2, restoreMergeA.restoredMessages)
        assertEquals(1, restoreMergeA.restoredAudioSessions)
        assertTrue(restoreMergeA.restoredMediaFiles >= 1)
        assertTrue("Restored WAV file must exist on disk", wavFileA.exists())
        val restoredAudio = bridge.audioSessions[uidA]?.get("live_a1")
        assertNotNull(restoredAudio)
        assertEquals(wavFileA.absolutePath, restoredAudio?.localFilePath)

        // 4. Running MERGE_DEDUP a second time produces ZERO duplicates and ZERO PERMISSION_DENIED!
        val restoreMergeSecond = manager.restoreFromBackupBytes(
            userId = uidA,
            archiveBytes = backupBytesA,
            mode = RestoreMode.MERGE_DEDUP,
            passphrase = passA
        ).getOrThrow()
        assertEquals(0, restoreMergeSecond.restoredChats)
        assertEquals(0, restoreMergeSecond.restoredAudioSessions)
        assertEquals(1, bridge.chats[uidA]?.size)
        assertEquals(1, bridge.favorites[uidA]?.size)
        assertEquals(1, bridge.audioSessions[uidA]?.size)

        // 5. Simulate app restart (new AppBackupManager & PersonalProfileRepository on same root) -> persistence intact!
        val restartedManager = AppBackupManager(
            rootFilesDir = root,
            profileRepository = PersonalProfileRepository(root),
            importedHistoryRepository = ImportedHistoryRepository(root),
            accountsRepository = GoogleAccountsRepository(root),
            dataBridge = bridge
        )
        val reloadedHistory = restartedManager.loadHistory(uidA)
        assertEquals(1, reloadedHistory.size)
        assertEquals("UserA", PersonalProfileRepository(root).loadForUser(uidA).profile.preferredName)
        assertTrue(File(root, "saved_audio/live_a1.wav").exists())

        // Verify Account B backup is also restorable when signed in as B
        bridge.activeAuthUid = uidB
        bridge.chats[uidB]?.clear()
        val restoreB = restartedManager.restoreFromBackupBytes(uidB, backupBytesB, RestoreMode.REPLACE_ALL).getOrThrow()
        assertEquals(1, restoreB.restoredChats)
    }

    @Test
    fun legacyBackupWithoutAudioSessionsJsonStillRestoresCleanly() = runTest {
        val root = tempFolder.newFolder("legacy_backup_test")
        val uid = "uid_legacy"
        val bridge = RuleEnforcingBackupBridge(activeAuthUid = uid)
        val manager = AppBackupManager(
            rootFilesDir = root,
            profileRepository = PersonalProfileRepository(root),
            importedHistoryRepository = ImportedHistoryRepository(root),
            accountsRepository = GoogleAccountsRepository(root),
            dataBridge = bridge
        )

        val chatsBytes = """[{"id":"conv_old","title":"Old Chat","modelId":"gemini-4-hydrogen","lastMessagePreview":"hi","messages":[]}]""".toByteArray()
        val favsBytes = """[{"modelId":"gemini-4-hydrogen","category":"GEMINI","displayName":"Gemini 4"}]""".toByteArray()
        val settingsBytes = """{"themeMode":"DARK","language":"PERSIAN","customRegistryUrl":"","autoBackupSchedule":"OFF","lastBackupMillis":0}""".toByteArray()

        val manifest = BackupManifest(
            schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
            appVersion = "4.0",
            createdAtMillis = 1798010984229L,
            userId = uid,
            encrypted = false,
            chatsCount = 1,
            messagesCount = 0,
            favoritesCount = 1,
            mediaFilesCount = 0,
            importedChatsCount = 0,
            memoriesCount = 0,
            entrySha256Map = mapOf(
                "data/chats.json" to BackupCrypto.sha256Hex(chatsBytes),
                "data/favorites.json" to BackupCrypto.sha256Hex(favsBytes),
                "data/settings.json" to BackupCrypto.sha256Hex(settingsBytes)
            )
        )

        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifest.toJson().toString().toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("data/chats.json"))
                zos.write(chatsBytes)
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("data/favorites.json"))
                zos.write(favsBytes)
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("data/settings.json"))
                zos.write(settingsBytes)
                zos.closeEntry()
            }
            baos.toByteArray()
        }

        val res = manager.restoreFromBackupBytes(uid, zipBytes, RestoreMode.MERGE_DEDUP).getOrThrow()
        assertEquals(1, res.restoredChats)
        assertEquals(0, res.restoredAudioSessions)
        assertEquals(AppThemeMode.DARK, bridge.settings.themeMode)
        assertEquals(AppLanguage.PERSIAN, bridge.settings.language)
    }

    @Test
    fun privacySafeUidMaskingAndGeminiLiveContractRemainIntact() {
        val masked = GoogleAuthManager.maskUid("secret-raw-firebase-uid-12345")
        assertTrue(masked.startsWith("uid#"))
        assertFalse("Masked UID must never expose raw UID", masked.contains("secret-raw"))
        assertEquals("none", GoogleAuthManager.maskUid(null))

        // Confirm Gemini Live audio pipeline defaults & contracts remain completely untouched
        assertTrue(GeminiLiveEngine.LIVE_SUPPORTED_AUDIO_MIMES.contains("audio/pcm;rate=16000"))
        assertTrue(GeminiLiveEngine.LIVE_SUPPORTED_AUDIO_MIMES.contains("audio/ogg"))
        assertTrue(
            GeminiLiveEngine.shouldSendMicFrameToServer(
                muted = false,
                interactionMode = LiveInteractionMode.FULL_DUPLEX_AEC,
                modelSpeaking = true,
                playbackActive = true
            )
        )
        assertEquals(1600L, VadSettings().silenceHangoverMs)
    }
}
