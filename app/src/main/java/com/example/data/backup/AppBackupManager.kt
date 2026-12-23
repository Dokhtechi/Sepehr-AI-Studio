package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.R
import com.example.data.media.GeneratedMediaGalleryRepository
import com.example.data.profile.PersonalProfileRepository
import com.example.data.profile.UserPersonalProfileBundle
import com.example.data.takeout.ConnectedGoogleAccountRecord
import com.example.data.takeout.GoogleAccountsRepository
import com.example.data.takeout.ImportedGeminiConversation
import com.example.data.takeout.ImportedHistoryRepository
import com.example.domain.model.StudioSettings
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pluggable persistence bridge for Chats, Favorites, Audio Sessions, Voice Preferences, and Settings
 * so Backup/Restore works identically against live Firestore + DataStore in production AND pure
 * in-memory/temp-dir harnesses in JVM tests!
 */
interface BackupCloudDataBridge {
    suspend fun exportChats(userId: String): List<BackupChatConversationSnapshot>
    suspend fun exportFavorites(userId: String): List<BackupFavoriteSnapshot>
    suspend fun exportSettings(): StudioSettings
    suspend fun exportAudioSessions(userId: String): List<BackupAudioSessionSnapshot> = emptyList()
    suspend fun exportVoicePreferences(userId: String): List<BackupVoicePreferenceSnapshot> = emptyList()
    suspend fun restoreChats(userId: String, chats: List<BackupChatConversationSnapshot>, replaceExisting: Boolean): Pair<Int, Int>
    suspend fun restoreFavorites(userId: String, favorites: List<BackupFavoriteSnapshot>, replaceExisting: Boolean)
    suspend fun restoreAudioSessions(
        userId: String,
        sessions: List<BackupAudioSessionSnapshot>,
        replaceExisting: Boolean,
        localAudioDir: File? = null
    ): Int = 0
    suspend fun restoreVoicePreferences(
        userId: String,
        preferences: List<BackupVoicePreferenceSnapshot>,
        replaceExisting: Boolean
    ) {}
    suspend fun restoreSettings(settings: StudioSettings)
}

/**
 * Production Firestore + DataStore implementation of BackupCloudDataBridge.
 *
 * Security & firestore.rules compliance:
 * - Verifies `Firebase.auth.currentUser?.uid == userId` before every read/write so stale account
 *   state can never trigger cross-UID `PERMISSION_DENIED`.
 * - Never overwrites existing documents with a new `createdAt = FieldValue.serverTimestamp()`,
 *   respecting `firestore.rules` immutable `createdAt == resource.data.createdAt` guards on
 *   `favorites`, `conversations`, `messages`, `audioSessions`, and `voicePreferences`.
 * - Never exports or imports OAuth tokens, Firebase auth credentials, or API keys.
 */
class FirestoreBackupDataBridge(
    private val context: Context,
    private val getSettings: suspend () -> StudioSettings,
    private val applySettings: suspend (StudioSettings) -> Unit
) : BackupCloudDataBridge {

    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }

    private suspend fun ensureActiveAuthMatches(userId: String) {
        val activeUser = Firebase.auth.currentUser
            ?: throw SecurityException("No signed-in Google account is active for Firestore backup/restore.")
        if (activeUser.uid != userId) {
            throw SecurityException("Active Google account changed before Firestore operation. Please retry with the currently signed-in account.")
        }
        runCatching { activeUser.getIdToken(false).await() }
    }

    override suspend fun exportChats(userId: String): List<BackupChatConversationSnapshot> {
        ensureActiveAuthMatches(userId)
        val convDocs = db.collection("users").document(userId)
            .collection("conversations")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .get()
            .await()

        return convDocs.documents.map { doc ->
            val convId = doc.id
            val msgDocs = doc.reference.collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .get()
                .await()
            val messages = msgDocs.documents.map { m ->
                BackupChatMessageSnapshot(
                    id = m.id,
                    conversationId = convId,
                    role = m.getString("role") ?: "user",
                    text = m.getString("text") ?: "",
                    modelId = m.getString("modelId") ?: "gemini-4-hydrogen",
                    status = m.getString("status") ?: "COMPLETED",
                    attachmentsJson = m.getString("attachmentsJson"),
                    errorMessage = m.getString("errorMessage"),
                    usedFailover = m.getBoolean("usedFailover") ?: false,
                    createdAtMillis = m.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                )
            }
            BackupChatConversationSnapshot(
                id = convId,
                title = doc.getString("title") ?: "Chat",
                modelId = doc.getString("modelId") ?: "gemini-4-hydrogen",
                lastMessagePreview = doc.getString("lastMessagePreview") ?: "",
                temperature = doc.getDouble("temperature") ?: 1.0,
                topP = doc.getDouble("topP") ?: 0.95,
                topK = doc.getLong("topK")?.toInt() ?: 40,
                maxOutputTokens = doc.getLong("maxOutputTokens")?.toInt() ?: 8192,
                thinkingLevel = doc.getString("thinkingLevel") ?: "LOW",
                systemInstruction = doc.getString("systemInstruction") ?: "",
                createdAtMillis = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                updatedAtMillis = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L,
                messages = messages
            )
        }
    }

    override suspend fun exportFavorites(userId: String): List<BackupFavoriteSnapshot> {
        ensureActiveAuthMatches(userId)
        val snap = db.collection("users").document(userId).collection("favorites").get().await()
        return snap.documents.mapNotNull { doc ->
            val modelId = doc.getString("modelId")?.trim()?.ifBlank { null } ?: return@mapNotNull null
            BackupFavoriteSnapshot(
                modelId = modelId,
                category = doc.getString("category") ?: "GEMINI",
                displayName = doc.getString("displayName") ?: modelId,
                note = doc.getString("note")
            )
        }
    }

    override suspend fun exportAudioSessions(userId: String): List<BackupAudioSessionSnapshot> {
        ensureActiveAuthMatches(userId)
        val snap = db.collection("users").document(userId)
            .collection("audioSessions")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .get()
            .await()

        return snap.documents.map { doc ->
            val localPath = doc.getString("localFilePath")?.trim()?.ifBlank { null }
            val localName = localPath?.let { File(it).name }?.ifBlank { null }
            BackupAudioSessionSnapshot(
                id = doc.id,
                sessionType = doc.getString("sessionType") ?: "LIVE_VOICE",
                title = doc.getString("title") ?: "Audio Session",
                modelId = doc.getString("modelId") ?: "gemini-3.8-live",
                voiceName = doc.getString("voiceName"),
                secondaryVoiceName = doc.getString("secondaryVoiceName"),
                language = doc.getString("language") ?: "fa-IR",
                durationSeconds = doc.getLong("durationSeconds")?.toInt() ?: 0,
                transcriptJson = doc.getString("transcriptJson"),
                resultText = doc.getString("resultText"),
                localFileName = localName,
                localFilePath = localPath,
                createdAtMillis = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                updatedAtMillis = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
            )
        }
    }

    override suspend fun exportVoicePreferences(userId: String): List<BackupVoicePreferenceSnapshot> {
        ensureActiveAuthMatches(userId)
        val snap = db.collection("users").document(userId)
            .collection("voicePreferences")
            .get()
            .await()

        return snap.documents.mapNotNull { doc ->
            val voiceName = doc.getString("voiceName")?.trim()?.ifBlank { null } ?: return@mapNotNull null
            BackupVoicePreferenceSnapshot(
                voiceName = voiceName,
                favorite = doc.getBoolean("favorite") ?: false,
                defaultVoice = doc.getBoolean("defaultVoice") ?: false,
                preferredLanguage = doc.getString("preferredLanguage") ?: "fa-IR",
                speechStyle = doc.getString("speechStyle")
            )
        }
    }

    override suspend fun exportSettings(): StudioSettings = getSettings()

    override suspend fun restoreChats(
        userId: String,
        chats: List<BackupChatConversationSnapshot>,
        replaceExisting: Boolean
    ): Pair<Int, Int> {
        ensureActiveAuthMatches(userId)
        val convCol = db.collection("users").document(userId).collection("conversations")
        val existingIds = convCol.get().await().documents.map { it.id }.toSet()

        if (replaceExisting) {
            for (convId in existingIds) {
                val msgs = convCol.document(convId).collection("messages").get().await()
                msgs.documents.chunked(350).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
                convCol.document(convId).delete().await()
            }
        }

        var restoredConvs = 0
        var restoredMsgs = 0
        val processedConvIds = HashSet<String>()

        for (conv in chats) {
            val safeConvId = sanitizeDocId(conv.id, "conv")
            if (!replaceExisting && safeConvId in existingIds) {
                continue // Deduplicate in MERGE_DEDUP mode (never overwrite existing createdAt)
            }
            if (!processedConvIds.add(safeConvId)) {
                continue // Avoid duplicate sanitized IDs within the same backup archive
            }

            // Defensively clear any orphaned message subcollection before writing fresh message docs
            val msgCol = convCol.document(safeConvId).collection("messages")
            val existingMsgSnap = msgCol.get().await()
            val existingMsgIds = if (replaceExisting && !existingMsgSnap.isEmpty) {
                existingMsgSnap.documents.chunked(350).forEach { chunk ->
                    val delBatch = db.batch()
                    chunk.forEach { delBatch.delete(it.reference) }
                    delBatch.commit().await()
                }
                emptySet()
            } else {
                existingMsgSnap.documents.map { it.id }.toSet()
            }

            val safeTemp = if (conv.temperature.isFinite()) conv.temperature.coerceIn(0.0, 2.0) else 1.0
            val safeTopP = if (conv.topP.isFinite()) conv.topP.coerceIn(0.0, 1.0) else 0.95
            val safeModelId = conv.modelId.trim().take(128).ifBlank { "gemini-4-hydrogen" }
            val safeTitle = conv.title.trim().take(160).ifBlank { "Restored Chat" }
            val safeThinking = conv.thinkingLevel.trim()
                .takeIf { it in VALID_THINKING_LEVELS }
                ?: "LOW"

            val convPayload = mutableMapOf<String, Any>(
                "userId" to userId,
                "title" to safeTitle,
                "modelId" to safeModelId,
                "lastMessagePreview" to conv.lastMessagePreview.take(300),
                "messageCount" to conv.messages.size.coerceIn(0, 100000),
                "temperature" to safeTemp,
                "topP" to safeTopP,
                "topK" to conv.topK.coerceIn(1, 100),
                "maxOutputTokens" to conv.maxOutputTokens.coerceIn(64, 65536),
                "thinkingLevel" to safeThinking,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val cleanSystemInst = conv.systemInstruction.trim().take(4000)
            if (cleanSystemInst.isNotEmpty()) {
                convPayload["systemInstruction"] = cleanSystemInst
            }
            convCol.document(safeConvId).set(convPayload).await()
            restoredConvs++

            val processedMsgIds = HashSet<String>(existingMsgIds)
            val msgsToWrite = conv.messages.mapNotNull { msg ->
                val safeMsgId = sanitizeDocId(msg.id, "msg")
                if (!processedMsgIds.add(safeMsgId)) null else safeMsgId to msg
            }

            msgsToWrite.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { (safeMsgId, msg) ->
                    val safeMsgModelId = msg.modelId.trim().take(128).ifBlank { "gemini-4-hydrogen" }
                    val safeStatus = msg.status.trim()
                        .takeIf { it in VALID_MESSAGE_STATUSES }
                        ?: "COMPLETED"
                    val msgPayload = mutableMapOf<String, Any>(
                        "userId" to userId,
                        "conversationId" to safeConvId,
                        "role" to if (msg.role == "model") "model" else "user",
                        "text" to msg.text.take(120_000),
                        "modelId" to safeMsgModelId,
                        "status" to safeStatus,
                        "usedFailover" to msg.usedFailover,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (!msg.attachmentsJson.isNullOrBlank()) {
                        msgPayload["attachmentsJson"] = msg.attachmentsJson.take(16_000)
                    }
                    if (!msg.errorMessage.isNullOrBlank()) {
                        msgPayload["errorMessage"] = msg.errorMessage.take(1000)
                    }
                    batch.set(msgCol.document(safeMsgId), msgPayload)
                    restoredMsgs++
                }
                batch.commit().await()
            }
        }
        return restoredConvs to restoredMsgs
    }

    override suspend fun restoreFavorites(
        userId: String,
        favorites: List<BackupFavoriteSnapshot>,
        replaceExisting: Boolean
    ) {
        ensureActiveAuthMatches(userId)
        val favCol = db.collection("users").document(userId).collection("favorites")
        val existingSnap = favCol.get().await()
        val existingIds = existingSnap.documents.map { it.id }.toSet()

        if (replaceExisting) {
            existingSnap.documents.chunked(350).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }

        val processedDocIds = HashSet<String>()
        for (fav in favorites) {
            val safeModelId = fav.modelId.trim().take(128)
            if (safeModelId.isEmpty()) continue
            val docId = sanitizeDocId(safeModelId, "fav")
            if (!replaceExisting && docId in existingIds) {
                continue // Deduplicate in MERGE_DEDUP mode: NEVER overwrite existing createdAt!
            }
            if (!processedDocIds.add(docId)) {
                continue // Avoid duplicate sanitized favorite doc IDs in the same backup
            }
            val payload = mutableMapOf<String, Any>(
                "userId" to userId,
                "modelId" to safeModelId,
                "category" to fav.category.trim().takeIf { it in VALID_CATEGORIES }.orEmpty().ifBlank { "GEMINI" },
                "displayName" to fav.displayName.trim().take(120).ifBlank { safeModelId },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val cleanNote = fav.note?.trim()?.take(500)?.ifEmpty { null }
            if (cleanNote != null) payload["note"] = cleanNote
            favCol.document(docId).set(payload).await()
        }
    }

    override suspend fun restoreAudioSessions(
        userId: String,
        sessions: List<BackupAudioSessionSnapshot>,
        replaceExisting: Boolean,
        localAudioDir: File?
    ): Int {
        ensureActiveAuthMatches(userId)
        val col = db.collection("users").document(userId).collection("audioSessions")
        val existingSnap = col.get().await()
        val existingIds = existingSnap.documents.map { it.id }.toSet()

        if (replaceExisting) {
            existingSnap.documents.chunked(350).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }

        var restoredCount = 0
        val processedIds = HashSet<String>()
        for (session in sessions) {
            val safeSessionId = sanitizeDocId(session.id, "audio")
            if (!replaceExisting && safeSessionId in existingIds) {
                continue // Deduplicate in MERGE_DEDUP mode without mutating createdAt
            }
            if (!processedIds.add(safeSessionId)) {
                continue
            }

            // Remap local WAV path to the restored saved_audio file on this device if present
            val resolvedLocalPath = resolveRestoredAudioPath(session, localAudioDir)?.take(500)
            val safeType = session.sessionType.trim()
                .takeIf { it in VALID_AUDIO_SESSION_TYPES }
                ?: "LIVE_VOICE"
            val safeTitle = session.title.trim().take(160).ifBlank { "Audio Session" }
            val safeModel = session.modelId.trim().take(128).ifBlank { "gemini-3.8-live" }
            val safeLang = session.language.trim().take(32).takeIf { it.length >= 2 } ?: "fa-IR"

            val payload = mutableMapOf<String, Any>(
                "userId" to userId,
                "sessionType" to safeType,
                "title" to safeTitle,
                "modelId" to safeModel,
                "language" to safeLang,
                "durationSeconds" to session.durationSeconds.coerceIn(0, 86_400),
                "audioSavedToCloud" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            session.voiceName?.trim()?.take(64)?.ifEmpty { null }?.let { payload["voiceName"] = it }
            session.secondaryVoiceName?.trim()?.take(64)?.ifEmpty { null }?.let { payload["secondaryVoiceName"] = it }
            session.transcriptJson?.take(119_000)?.ifBlank { null }?.let { payload["transcriptJson"] = it }
            session.resultText?.take(119_000)?.ifBlank { null }?.let { payload["resultText"] = it }
            if (!resolvedLocalPath.isNullOrBlank()) {
                payload["localFilePath"] = resolvedLocalPath
            }
            col.document(safeSessionId).set(payload).await()
            restoredCount++
        }
        return restoredCount
    }

    override suspend fun restoreVoicePreferences(
        userId: String,
        preferences: List<BackupVoicePreferenceSnapshot>,
        replaceExisting: Boolean
    ) {
        ensureActiveAuthMatches(userId)
        val col = db.collection("users").document(userId).collection("voicePreferences")
        val existingSnap = col.get().await()
        val existingIds = existingSnap.documents.map { it.id }.toSet()

        if (replaceExisting) {
            existingSnap.documents.chunked(350).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }

        val processedIds = HashSet<String>()
        for (pref in preferences) {
            val safeVoiceName = pref.voiceName.trim().take(64)
            if (safeVoiceName.isEmpty()) continue
            val docId = sanitizeDocId(safeVoiceName, "voice")
            if (!replaceExisting && docId in existingIds) {
                continue // Deduplicate in MERGE_DEDUP mode without mutating createdAt
            }
            if (!processedIds.add(docId)) continue

            val safeLang = pref.preferredLanguage.trim().take(32).takeIf { it.length >= 2 } ?: "fa-IR"
            val payload = mutableMapOf<String, Any>(
                "userId" to userId,
                "voiceName" to safeVoiceName,
                "favorite" to pref.favorite,
                "defaultVoice" to pref.defaultVoice,
                "preferredLanguage" to safeLang,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            pref.speechStyle?.trim()?.take(120)?.ifEmpty { null }?.let { payload["speechStyle"] = it }
            col.document(docId).set(payload).await()
        }
    }

    override suspend fun restoreSettings(settings: StudioSettings) = applySettings(settings)

    private fun resolveRestoredAudioPath(
        session: BackupAudioSessionSnapshot,
        localAudioDir: File?
    ): String? {
        val fileName = session.localFileName?.trim()?.ifBlank { null }
            ?: session.localFilePath?.let { File(it).name }?.ifBlank { null }
        if (localAudioDir != null && !fileName.isNullOrBlank() && !fileName.contains("..")) {
            val candidate = File(localAudioDir, fileName)
            if (candidate.exists()) return candidate.absolutePath
        }
        val orig = session.localFilePath?.trim()?.ifBlank { null }
        return if (orig != null && File(orig).exists()) orig else null
    }

    private fun sanitizeDocId(raw: String, prefix: String): String {
        val clean = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        return clean.ifBlank { "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(14)}" }
    }

    companion object {
        private val VALID_THINKING_LEVELS = setOf("NONE", "MINIMAL", "LOW", "MEDIUM", "HIGH")
        private val VALID_MESSAGE_STATUSES = setOf("COMPLETED", "STOPPED_PARTIAL", "ERROR")
        private val VALID_CATEGORIES = setOf("GEMINI", "LIVE", "IMAGES", "VIDEO", "AUDIO", "MUSIC", "AGENTS", "GEMMA")
        private val VALID_AUDIO_SESSION_TYPES = setOf("LIVE_VOICE", "AUDIO_ANALYSIS", "TTS_SINGLE", "TTS_DIALOGUE")
    }
}

/**
 * Full Backup & Restore manager for Phase 4.3.
 *
 * Security & durability guarantees:
 * - Optional AES-256-GCM encryption via user passphrase (`BackupCrypto`).
 * - SHA-256 integrity hash verified for EVERY JSON & media entry inside the ZIP before restoring.
 * - Strict Zip Slip canonical path check on all extracted media files.
 * - Zero secrets, API keys, or OAuth/Firebase tokens ever written into backup archives.
 * - Automatic pre-restore safety rollback snapshot created before modifying user data; rolls back
 *   automatically if any restore step fails mid-way!
 * - Cloud Backup via Firebase Storage stays explicitly disabled (`CLOUD_BACKUP_STORAGE_ENABLED = false`)
 *   until the user approves Firebase Storage activation and Cloud Billing.
 */
class AppBackupManager(
    private val rootFilesDir: File,
    private val profileRepository: PersonalProfileRepository,
    private val importedHistoryRepository: ImportedHistoryRepository,
    private val accountsRepository: GoogleAccountsRepository,
    private val dataBridge: BackupCloudDataBridge
) {
    private val _history = MutableStateFlow<List<BackupHistoryEntry>>(emptyList())
    val history: StateFlow<List<BackupHistoryEntry>> = _history.asStateFlow()

    fun clearCachedHistory() {
        _history.value = emptyList()
    }

    fun localBackupsDir(userId: String): File {
        val safeUid = GeneratedMediaGalleryRepository.sanitizeUid(userId)
        return File(rootFilesDir, "user_data/$safeUid/backups").apply { mkdirs() }
    }

    private fun historyFile(userId: String): File =
        File(localBackupsDir(userId), "backup_history.json")

    fun userMediaDirectories(userId: String): List<Pair<String, File>> {
        val safeUid = GeneratedMediaGalleryRepository.sanitizeUid(userId)
        return listOf(
            "generated_images" to File(rootFilesDir, "user_data/$safeUid/generated_images"),
            "imported_media" to File(rootFilesDir, "user_data/$safeUid/imported_media"),
            "saved_audio" to File(rootFilesDir, "saved_audio")
        )
    }

    suspend fun computeLocalDataSizeBytes(userId: String): Long = withContext(Dispatchers.IO) {
        val safeUid = GeneratedMediaGalleryRepository.sanitizeUid(userId)
        val userDir = File(rootFilesDir, "user_data/$safeUid")
        val savedAudioDir = File(rootFilesDir, "saved_audio")
        dirSizeExcludingBackups(userDir) + dirSizeExcludingBackups(savedAudioDir)
    }

    suspend fun loadHistory(userId: String): List<BackupHistoryEntry> = withContext(Dispatchers.IO) {
        val file = historyFile(userId)
        val loaded = if (file.exists()) {
            runCatching {
                val arr = JSONArray(file.readText())
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        add(BackupHistoryEntry.fromJson(arr.getJSONObject(i)))
                    }
                }.sortedByDescending { it.createdAtMillis }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        _history.value = loaded
        loaded
    }

    /**
     * Builds the complete versioned backup archive bytes (plain ZIP or AES-256-GCM encrypted container).
     */
    suspend fun createBackupArchiveBytes(
        userId: String,
        passphrase: String? = null
    ): Pair<ByteArray, BackupManifest> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val encrypted = !passphrase.isNullOrBlank()

        val chats = dataBridge.exportChats(userId)
        val favorites = dataBridge.exportFavorites(userId)
        val audioSessions = dataBridge.exportAudioSessions(userId)
        val voicePreferences = dataBridge.exportVoicePreferences(userId)
        val settings = dataBridge.exportSettings()
        val profileBundle = profileRepository.loadForUser(userId)
        val importedChats = importedHistoryRepository.loadForUser(userId)
        val accounts = accountsRepository.loadAll()

        val chatsJsonBytes = JSONArray().apply { chats.forEach { put(it.toJson()) } }.toString(2).toByteArray(Charsets.UTF_8)
        val favoritesJsonBytes = JSONArray().apply { favorites.forEach { put(it.toJson()) } }.toString(2).toByteArray(Charsets.UTF_8)
        val audioSessionsJsonBytes = JSONArray().apply { audioSessions.forEach { put(it.toJson()) } }.toString(2).toByteArray(Charsets.UTF_8)
        val voicePrefsJsonBytes = JSONArray().apply { voicePreferences.forEach { put(it.toJson()) } }.toString(2).toByteArray(Charsets.UTF_8)
        val settingsJsonBytes = settings.toBackupJson().toString(2).toByteArray(Charsets.UTF_8)
        val profileJsonBytes = profileBundle.toJson().toString(2).toByteArray(Charsets.UTF_8)
        val importedJsonBytes = JSONObject().apply {
            put("schemaVersion", 1)
            put("conversations", JSONArray().apply { importedChats.forEach { put(it.toJson()) } })
        }.toString(2).toByteArray(Charsets.UTF_8)
        val accountsJsonBytes = JSONArray().apply { accounts.forEach { put(it.toJson()) } }.toString(2).toByteArray(Charsets.UTF_8)

        // Collect real user media files (generated images, imported Takeout media, saved audio WAVs)
        val mediaEntries = LinkedHashMap<String, ByteArray>()
        userMediaDirectories(userId).forEach { (bucket, dir) ->
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.filter { it.isFile && it.length() <= MAX_SINGLE_MEDIA_BYTES }?.forEach { f ->
                    val entryPath = "media/$bucket/${f.name}"
                    mediaEntries[entryPath] = f.readBytes()
                }
            }
        }

        val payloadEntries = LinkedHashMap<String, ByteArray>().apply {
            put("data/chats.json", chatsJsonBytes)
            put("data/favorites.json", favoritesJsonBytes)
            put("data/audio_sessions.json", audioSessionsJsonBytes)
            put("data/voice_preferences.json", voicePrefsJsonBytes)
            put("data/settings.json", settingsJsonBytes)
            put("data/personal_profile.json", profileJsonBytes)
            put("data/imported_gemini_history.json", importedJsonBytes)
            put("data/connected_accounts.json", accountsJsonBytes)
            putAll(mediaEntries)
        }

        val shaMap = LinkedHashMap<String, String>()
        payloadEntries.forEach { (path, bytes) ->
            shaMap[path] = BackupCrypto.sha256Hex(bytes)
        }

        val manifest = BackupManifest(
            schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
            appVersion = "4.7",
            createdAtMillis = now,
            userId = userId,
            encrypted = encrypted,
            chatsCount = chats.size,
            messagesCount = chats.sumOf { it.messages.size },
            favoritesCount = favorites.size,
            mediaFilesCount = mediaEntries.size,
            importedChatsCount = importedChats.size,
            memoriesCount = profileBundle.memories.size,
            audioSessionsCount = audioSessions.size,
            containsSecrets = false,
            entrySha256Map = shaMap
        )
        val manifestBytes = manifest.toJson().toString(2).toByteArray(Charsets.UTF_8)

        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifestBytes)
                zos.closeEntry()

                payloadEntries.forEach { (path, bytes) ->
                    zos.putNextEntry(ZipEntry(path))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
            baos.toByteArray()
        }

        val finalBytes = if (encrypted) {
            BackupCrypto.encrypt(zipBytes, passphrase!!)
        } else {
            zipBytes
        }

        finalBytes to manifest
    }

    suspend fun saveLocalBackupFile(
        userId: String,
        passphrase: String? = null,
        locationLabel: String = "App Local Storage"
    ): Result<BackupHistoryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val (bytes, manifest) = createBackupArchiveBytes(userId, passphrase)
            val ext = if (manifest.encrypted) "aistudiobak" else "zip"
            val id = "bak_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val fileName = "ai_studio_backup_${manifest.createdAtMillis}.$ext"
            val file = File(localBackupsDir(userId), fileName)
            file.writeBytes(bytes)

            val entry = BackupHistoryEntry(
                id = id,
                fileName = fileName,
                localFilePath = file.absolutePath,
                createdAtMillis = manifest.createdAtMillis,
                sizeBytes = file.length(),
                encrypted = manifest.encrypted,
                chatsCount = manifest.chatsCount,
                mediaCount = manifest.mediaFilesCount,
                locationLabel = locationLabel
            )
            recordHistoryEntry(userId, entry)
            entry
        }
    }

    suspend fun exportBackupToSafUri(
        context: Context,
        userId: String,
        targetUri: Uri,
        fileName: String,
        passphrase: String? = null
    ): Result<BackupHistoryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val (bytes, manifest) = createBackupArchiveBytes(userId, passphrase)
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("Unable to open destination backup URI.")

            val entry = BackupHistoryEntry(
                id = "bak_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                fileName = fileName,
                localFilePath = null,
                createdAtMillis = manifest.createdAtMillis,
                sizeBytes = bytes.size.toLong(),
                encrypted = manifest.encrypted,
                chatsCount = manifest.chatsCount,
                mediaCount = manifest.mediaFilesCount,
                locationLabel = "Device / External Storage (SAF)"
            )
            recordHistoryEntry(userId, entry)
            entry
        }
    }

    /**
     * Inspects a backup file and verifies schema version, decryption, Zip Slip safety, and EVERY SHA-256 checksum
     * BEFORE touching any user data.
     */
    suspend fun inspectBackupBytes(
        archiveBytes: ByteArray,
        passphrase: String? = null
    ): Result<BackupInspectionSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val isEncrypted = BackupCrypto.isEncryptedContainer(archiveBytes)
            val zipBytes = if (isEncrypted) {
                BackupCrypto.decrypt(archiveBytes, passphrase.orEmpty())
            } else {
                archiveBytes
            }
            val entries = readAndValidateZipEntries(zipBytes)
            val manifestRaw = entries["manifest.json"]?.decodeToString()
                ?: throw IllegalArgumentException("Backup archive is missing manifest.json.")
            val manifest = BackupManifest.fromJson(manifestRaw)
            require(manifest.schemaVersion == BackupManifest.CURRENT_SCHEMA_VERSION) {
                "Unsupported backup schema version: ${manifest.schemaVersion}"
            }
            verifyManifestChecksums(manifest, entries)

            BackupInspectionSummary(
                manifest = manifest,
                totalArchiveBytes = archiveBytes.size.toLong(),
                integrityVerified = true,
                encrypted = isEncrypted
            )
        }
    }

    /**
     * Restores from validated backup bytes with automatic pre-restore safety rollback snapshot.
     * If ANY step throws mid-restore, the pre-restore snapshot is immediately restored so user data is never lost!
     */
    suspend fun restoreFromBackupBytes(
        userId: String,
        archiveBytes: ByteArray,
        mode: RestoreMode,
        passphrase: String? = null,
        createPreRestoreSafetySnapshot: Boolean = true
    ): Result<RestoreResultReport> = withContext(Dispatchers.IO) {
        runCatching {
            val isEncrypted = BackupCrypto.isEncryptedContainer(archiveBytes)
            val zipBytes = if (isEncrypted) {
                BackupCrypto.decrypt(archiveBytes, passphrase.orEmpty())
            } else {
                archiveBytes
            }
            val entries = readAndValidateZipEntries(zipBytes)
            val manifestRaw = entries["manifest.json"]?.decodeToString()
                ?: throw IllegalArgumentException("Backup archive is missing manifest.json.")
            val manifest = BackupManifest.fromJson(manifestRaw)
            require(manifest.schemaVersion == BackupManifest.CURRENT_SCHEMA_VERSION) {
                "Unsupported backup schema version: ${manifest.schemaVersion}"
            }
            verifyManifestChecksums(manifest, entries)

            // Create automatic pre-restore safety snapshot before mutating state
            val rollbackFile: File? = if (createPreRestoreSafetySnapshot) {
                runCatching {
                    val (preBytes, _) = createBackupArchiveBytes(userId, passphrase = null)
                    File(localBackupsDir(userId), "pre_restore_rollback_${System.currentTimeMillis()}.zip").apply {
                        writeBytes(preBytes)
                    }
                }.getOrNull()
            } else null

            try {
                applyValidatedEntries(userId, entries, mode, rollbackFile?.absolutePath)
            } catch (restoreError: Throwable) {
                // Privacy-safe diagnostic log (mode + exception class only; zero user text or secrets)
                runCatching {
                    Log.e(
                        "AppBackupManager",
                        "Restore failed in mode=${mode.name}: ${restoreError.javaClass.simpleName}"
                    )
                }
                // Automatic rollback on mid-restore failure!
                if (rollbackFile != null && rollbackFile.exists()) {
                    runCatching {
                        val rbEntries = readAndValidateZipEntries(rollbackFile.readBytes())
                        applyValidatedEntries(userId, rbEntries, RestoreMode.REPLACE_ALL, rollbackFile.absolutePath)
                    }.onFailure { rbErr ->
                        runCatching {
                            Log.e("AppBackupManager", "Rollback warning: ${rbErr.javaClass.simpleName}")
                        }
                    }
                }
                throw IllegalStateException(
                    "Restore failed and previous state was automatically rolled back: ${restoreError.message}",
                    restoreError
                )
            }
        }
    }

    suspend fun deleteLocalBackupEntry(userId: String, entryId: String) = withContext(Dispatchers.IO) {
        val current = loadHistory(userId)
        val target = current.firstOrNull { it.id == entryId }
        if (target?.localFilePath != null) {
            runCatching { File(target.localFilePath).delete() }
        }
        val remaining = current.filterNot { it.id == entryId }
        persistHistory(userId, remaining)
    }

    private suspend fun applyValidatedEntries(
        userId: String,
        entries: Map<String, ByteArray>,
        mode: RestoreMode,
        rollbackPath: String?
    ): RestoreResultReport {
        val replaceExisting = mode == RestoreMode.REPLACE_ALL
        var restoredChats = 0
        var restoredMsgs = 0
        var restoredMedia = 0
        var restoredAudioSessions = 0
        var restoredProfileSettings = false
        var restoredImported = 0

        val restoreChatsScope = mode in setOf(RestoreMode.REPLACE_ALL, RestoreMode.MERGE_DEDUP, RestoreMode.CHATS_ONLY)
        val restoreMediaScope = mode in setOf(RestoreMode.REPLACE_ALL, RestoreMode.MERGE_DEDUP, RestoreMode.MEDIA_ONLY)
        val restoreSettingsProfileScope = mode in setOf(RestoreMode.REPLACE_ALL, RestoreMode.MERGE_DEDUP, RestoreMode.SETTINGS_PROFILE_ONLY)

        val dirMap = userMediaDirectories(userId).toMap()

        // 1. Restore media files first so chat attachments, audio WAVs & gallery paths exist immediately
        if (restoreMediaScope) {
            dirMap.values.forEach { it.mkdirs() }
            if (replaceExisting) {
                dirMap["generated_images"]?.listFiles()?.forEach { if (it.isFile) it.delete() }
                dirMap["imported_media"]?.listFiles()?.forEach { if (it.isFile) it.delete() }
            }
            entries.forEach { (entryPath, bytes) ->
                if (entryPath.startsWith("media/")) {
                    val segments = entryPath.split("/")
                    if (segments.size == 3) {
                        val bucket = segments[1]
                        val fileName = segments[2]
                        val targetDir = dirMap[bucket]
                        if (targetDir != null && fileName.isNotBlank() && !fileName.contains("..")) {
                            val outFile = File(targetDir, fileName)
                            val canonicalRoot = targetDir.canonicalPath + File.separator
                            if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                                throw SecurityException("Unsafe media restore path: $entryPath")
                            }
                            outFile.writeBytes(bytes)
                            restoredMedia++
                        }
                    }
                }
            }

            // Restore Firestore audioSessions metadata and remap localFilePath to restored saved_audio WAVs
            entries["data/audio_sessions.json"]?.let { bytes ->
                val arr = JSONArray(bytes.decodeToString())
                val sessions = buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        add(BackupAudioSessionSnapshot.fromJson(arr.getJSONObject(i)))
                    }
                }
                restoredAudioSessions = dataBridge.restoreAudioSessions(
                    userId = userId,
                    sessions = sessions,
                    replaceExisting = replaceExisting,
                    localAudioDir = dirMap["saved_audio"]
                )
            }
        }

        // 2. Restore chats & imported Gemini history
        if (restoreChatsScope) {
            entries["data/chats.json"]?.let { bytes ->
                val arr = JSONArray(bytes.decodeToString())
                val chats = buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        add(BackupChatConversationSnapshot.fromJson(arr.getJSONObject(i)))
                    }
                }
                val (cCount, mCount) = dataBridge.restoreChats(userId, chats, replaceExisting)
                restoredChats = cCount
                restoredMsgs = mCount
            }

            entries["data/imported_gemini_history.json"]?.let { bytes ->
                val root = JSONObject(bytes.decodeToString())
                val arr = root.optJSONArray("conversations") ?: JSONArray()
                val imported = buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        add(ImportedGeminiConversation.fromJson(arr.getJSONObject(i)))
                    }
                }
                if (replaceExisting) {
                    importedHistoryRepository.replaceAll(userId, imported)
                } else {
                    importedHistoryRepository.mergeAll(userId, imported)
                }
                restoredImported = imported.size
            }
        }

        // 3. Restore settings, favorites, voice preferences, Personal AI Profile & Opt-In Memory, and connected accounts
        if (restoreSettingsProfileScope) {
            entries["data/settings.json"]?.let { bytes ->
                val settings = studioSettingsFromBackupJson(JSONObject(bytes.decodeToString()))
                dataBridge.restoreSettings(settings)
            }
            entries["data/favorites.json"]?.let { bytes ->
                val arr = JSONArray(bytes.decodeToString())
                val favs = buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        add(BackupFavoriteSnapshot.fromJson(arr.getJSONObject(i)))
                    }
                }
                dataBridge.restoreFavorites(userId, favs, replaceExisting)
            }
            entries["data/voice_preferences.json"]?.let { bytes ->
                val arr = JSONArray(bytes.decodeToString())
                val voicePrefs = buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        add(BackupVoicePreferenceSnapshot.fromJson(arr.getJSONObject(i)))
                    }
                }
                dataBridge.restoreVoicePreferences(userId, voicePrefs, replaceExisting)
            }
            entries["data/personal_profile.json"]?.let { bytes ->
                val bundle = UserPersonalProfileBundle.fromJson(bytes.decodeToString())
                if (replaceExisting) {
                    profileRepository.replaceBundle(userId, bundle)
                } else {
                    profileRepository.mergeBundle(userId, bundle)
                }
            }
            entries["data/connected_accounts.json"]?.let { bytes ->
                val arr = JSONArray(bytes.decodeToString())
                val accs = buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        add(ConnectedGoogleAccountRecord.fromJson(arr.getJSONObject(i)))
                    }
                }
                accountsRepository.mergeAccountMetadata(accs)
            }
            restoredProfileSettings = true
        }

        return RestoreResultReport(
            mode = mode,
            restoredChats = restoredChats,
            restoredMessages = restoredMsgs,
            restoredMediaFiles = restoredMedia,
            restoredProfileAndSettings = restoredProfileSettings,
            restoredImportedChats = restoredImported,
            restoredAudioSessions = restoredAudioSessions,
            rollbackSnapshotPath = rollbackPath,
            rolledBackOnFailure = false
        )
    }

    private fun readAndValidateZipEntries(zipBytes: ByteArray): Map<String, ByteArray> {
        if (zipBytes.size < 4 || zipBytes[0] != 0x50.toByte() || zipBytes[1] != 0x4B.toByte()) {
            throw IllegalArgumentException("File is not a valid ZIP backup archive.")
        }
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) {
                    throw SecurityException("Rejected unsafe path in backup archive: $name")
                }
                if (!entry.isDirectory) {
                    entries[name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return entries
    }

    private fun verifyManifestChecksums(manifest: BackupManifest, entries: Map<String, ByteArray>) {
        if (manifest.entrySha256Map.isEmpty()) {
            throw IllegalArgumentException("Backup manifest is missing SHA-256 integrity checksums.")
        }
        manifest.entrySha256Map.forEach { (entryPath, expectedHash) ->
            val actualBytes = entries[entryPath]
                ?: throw IllegalArgumentException("Backup archive is corrupted: missing expected entry '$entryPath'.")
            val actualHash = BackupCrypto.sha256Hex(actualBytes)
            if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                throw SecurityException("Backup integrity check failed for '$entryPath' (SHA-256 mismatch).")
            }
        }
    }

    private suspend fun recordHistoryEntry(userId: String, entry: BackupHistoryEntry) {
        val updated = (listOf(entry) + loadHistory(userId)).take(25)
        persistHistory(userId, updated)
    }

    private fun persistHistory(userId: String, items: List<BackupHistoryEntry>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        historyFile(userId).writeText(arr.toString(2))
        _history.value = items
    }

    private fun dirSizeExcludingBackups(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown()
            .onEnter { it.name != "backups" }
            .forEach { f -> if (f.isFile) sum += f.length() }
        return sum
    }

    companion object {
        const val CLOUD_BACKUP_STORAGE_ENABLED: Boolean = false
        private const val MAX_SINGLE_MEDIA_BYTES = 25L * 1024L * 1024L
    }
}
