package com.example.data.takeout

import android.content.Context
import com.example.data.media.GeneratedMediaGalleryRepository
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * User-isolated immutable archive for imported Google Takeout Gemini conversations.
 *
 * Guarantees:
 * - Strictly separated from live Firestore app chats (tagged `isImportedHistory = true`).
 * - Original imported conversations are read-only and never overwritten when user chooses
 *   "Continue in current app model".
 * - Duplicate prevention via deterministic SHA-256 conversation & turn fingerprints.
 */
class ImportedHistoryRepository(private val rootFilesDir: File) {

    constructor(context: Context) : this(context.filesDir)

    private val _conversations = MutableStateFlow<List<ImportedGeminiConversation>>(emptyList())
    val conversations: StateFlow<List<ImportedGeminiConversation>> = _conversations.asStateFlow()

    fun storageFile(userId: String): File {
        val safeUid = GeneratedMediaGalleryRepository.sanitizeUid(userId)
        val dir = File(rootFilesDir, "user_data/$safeUid").apply { mkdirs() }
        return File(dir, "imported_gemini_history.json")
    }

    fun attachmentsDir(userId: String): File {
        val safeUid = GeneratedMediaGalleryRepository.sanitizeUid(userId)
        return File(rootFilesDir, "user_data/$safeUid/imported_media").apply { mkdirs() }
    }

    fun clearMemoryCache() {
        _conversations.value = emptyList()
    }

    suspend fun loadForUser(userId: String): List<ImportedGeminiConversation> =
        withContext(Dispatchers.IO) {
            val file = storageFile(userId)
            val loaded = if (file.exists()) {
                runCatching {
                    val root = JSONObject(file.readText())
                    val arr = root.optJSONArray("conversations") ?: JSONArray()
                    buildList(arr.length()) {
                        for (i in 0 until arr.length()) {
                            add(ImportedGeminiConversation.fromJson(arr.getJSONObject(i)))
                        }
                    }.sortedByDescending { it.lastMessageAtMillis }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            _conversations.value = loaded
            loaded
        }

    suspend fun importFromStream(
        userId: String,
        inputStream: InputStream,
        sourceFileName: String,
        fallbackAccountEmail: String,
        duplicatePolicy: TakeoutDuplicatePolicy
    ): Result<TakeoutImportReport> = withContext(Dispatchers.IO) {
        runCatching {
            val parsed = GoogleTakeoutParser.parseInputStream(
                inputStream = inputStream,
                sourceFileName = sourceFileName,
                fallbackAccountEmail = fallbackAccountEmail,
                attachmentsOutputDir = attachmentsDir(userId)
            )
            applyParsedConversations(userId, parsed, duplicatePolicy)
        }
    }

    fun applyParsedConversations(
        userId: String,
        parsed: TakeoutParseResult,
        duplicatePolicy: TakeoutDuplicatePolicy
    ): TakeoutImportReport {
        val existing = loadForUserBlocking(userId).toMutableList()
        val existingByFp = existing.associateBy { it.fingerprint }.toMutableMap()
        val existingById = existing.associateBy { it.id }.toMutableMap()

        var importedCount = 0
        var skippedCount = 0
        var mergedTurnsCount = 0

        parsed.conversations.forEach { incoming ->
            val duplicateByFp = existingByFp[incoming.fingerprint]
            if (duplicateByFp != null) {
                skippedCount++
                return@forEach
            }
            val sameId = existingById[incoming.id]
            if (sameId != null) {
                when (duplicatePolicy) {
                    TakeoutDuplicatePolicy.SKIP_DUPLICATES -> {
                        skippedCount++
                    }
                    TakeoutDuplicatePolicy.MERGE_NEW_TURNS -> {
                        val knownTurnFps = sameId.turns.map { it.fingerprint }.toSet()
                        val newTurns = incoming.turns.filter { it.fingerprint !in knownTurnFps }
                        if (newTurns.isEmpty()) {
                            skippedCount++
                        } else {
                            val combinedTurns = (sameId.turns + newTurns).sortedBy { it.timestampMillis }
                            val updated = sameId.copy(
                                turns = combinedTurns,
                                lastMessageAtMillis = combinedTurns.maxOf { it.timestampMillis }
                            )
                            val idx = existing.indexOfFirst { it.id == sameId.id }
                            if (idx >= 0) existing[idx] = updated
                            mergedTurnsCount += newTurns.size
                        }
                    }
                }
            } else {
                existing.add(incoming)
                existingByFp[incoming.fingerprint] = incoming
                existingById[incoming.id] = incoming
                importedCount++
            }
        }

        val sorted = existing.sortedByDescending { it.lastMessageAtMillis }
        persistBlocking(userId, sorted)

        return TakeoutImportReport(
            importedConversations = importedCount,
            skippedDuplicateConversations = skippedCount,
            mergedNewTurns = mergedTurnsCount,
            extractedAttachments = parsed.extractedAttachmentCount,
            malformedEntriesCount = parsed.malformedEntriesCount,
            warnings = parsed.warnings,
            detectedAccountEmail = parsed.detectedAccountEmail,
            sourceFormat = parsed.sourceFormat
        )
    }

    suspend fun deleteImportedConversation(userId: String, conversationId: String) =
        withContext(Dispatchers.IO) {
            val remaining = loadForUserBlocking(userId).filterNot { it.id == conversationId }
            persistBlocking(userId, remaining)
        }

    suspend fun replaceAll(userId: String, items: List<ImportedGeminiConversation>) =
        withContext(Dispatchers.IO) {
            persistBlocking(userId, items.sortedByDescending { it.lastMessageAtMillis })
        }

    suspend fun mergeAll(userId: String, incoming: List<ImportedGeminiConversation>) =
        withContext(Dispatchers.IO) {
            val existing = loadForUserBlocking(userId)
            val byFp = existing.associateBy { it.fingerprint }.toMutableMap()
            incoming.forEach { item ->
                if (item.fingerprint !in byFp) byFp[item.fingerprint] = item
            }
            persistBlocking(userId, byFp.values.sortedByDescending { it.lastMessageAtMillis })
        }

    /**
     * Builds a bounded continuation context from an imported Gemini conversation so the user can
     * start a NEW conversation inside Gemini Playground without mutating the original imported archive.
     */
    fun buildContinuationSeedPrompt(conversation: ImportedGeminiConversation, isPersian: Boolean): String {
        val recentTurns = conversation.turns.takeLast(8)
        val transcript = recentTurns.joinToString("\n") { turn ->
            val speaker = if (turn.role == "model") "Gemini" else "User"
            "$speaker: ${turn.text.trim().take(420)}"
        }.take(2_600)

        return if (isPersian) {
            "ادامه مکالمه واردشده از تاریخچه Gemini («${conversation.title}»):\n\n$transcript\n\nلطفاً خلاصه‌ای کوتاه از وضعیت فعلی این گفتگو ارائه بده و بگو چگونه ادامه دهیم."
        } else {
            "Continuing imported Gemini conversation (\"${conversation.title}\"):\n\n$transcript\n\nPlease briefly recap where we left off and how we should continue."
        }
    }

    private fun loadForUserBlocking(userId: String): List<ImportedGeminiConversation> {
        val file = storageFile(userId)
        if (!file.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(file.readText())
            val arr = root.optJSONArray("conversations") ?: JSONArray()
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    add(ImportedGeminiConversation.fromJson(arr.getJSONObject(i)))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistBlocking(userId: String, items: List<ImportedGeminiConversation>) {
        val root = JSONObject().apply {
            put("schemaVersion", 1)
            put("conversations", JSONArray().apply { items.forEach { put(it.toJson()) } })
        }
        val file = storageFile(userId)
        file.parentFile?.mkdirs()
        file.writeText(root.toString(2))
        _conversations.value = items
    }
}
