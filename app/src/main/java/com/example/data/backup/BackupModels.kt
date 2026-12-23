package com.example.data.backup

import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AutoBackupSchedule
import com.example.domain.model.StudioSettings
import org.json.JSONArray
import org.json.JSONObject

enum class RestoreMode {
    REPLACE_ALL,
    MERGE_DEDUP,
    CHATS_ONLY,
    MEDIA_ONLY,
    SETTINGS_PROFILE_ONLY
}

data class BackupChatMessageSnapshot(
    val id: String,
    val conversationId: String,
    val role: String,
    val text: String,
    val modelId: String,
    val status: String,
    val attachmentsJson: String? = null,
    val errorMessage: String? = null,
    val usedFailover: Boolean = false,
    val createdAtMillis: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("conversationId", conversationId)
        put("role", role)
        put("text", text)
        put("modelId", modelId)
        put("status", status)
        if (!attachmentsJson.isNullOrBlank()) put("attachmentsJson", attachmentsJson)
        if (!errorMessage.isNullOrBlank()) put("errorMessage", errorMessage)
        put("usedFailover", usedFailover)
        put("createdAtMillis", createdAtMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): BackupChatMessageSnapshot = BackupChatMessageSnapshot(
            id = obj.optString("id", ""),
            conversationId = obj.optString("conversationId", ""),
            role = obj.optString("role", "user"),
            text = obj.optString("text", ""),
            modelId = obj.optString("modelId", "gemini-4-hydrogen"),
            status = obj.optString("status", "COMPLETED"),
            attachmentsJson = obj.optString("attachmentsJson", "").ifBlank { null },
            errorMessage = obj.optString("errorMessage", "").ifBlank { null },
            usedFailover = obj.optBoolean("usedFailover", false),
            createdAtMillis = obj.optLong("createdAtMillis", 0L)
        )
    }
}

data class BackupChatConversationSnapshot(
    val id: String,
    val title: String,
    val modelId: String,
    val lastMessagePreview: String,
    val temperature: Double = 1.0,
    val topP: Double = 0.95,
    val topK: Int = 40,
    val maxOutputTokens: Int = 8192,
    val thinkingLevel: String = "LOW",
    val systemInstruction: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val messages: List<BackupChatMessageSnapshot> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("modelId", modelId)
        put("lastMessagePreview", lastMessagePreview)
        put("temperature", temperature)
        put("topP", topP)
        put("topK", topK)
        put("maxOutputTokens", maxOutputTokens)
        put("thinkingLevel", thinkingLevel)
        put("systemInstruction", systemInstruction)
        put("createdAtMillis", createdAtMillis)
        put("updatedAtMillis", updatedAtMillis)
        put("messages", JSONArray().apply { messages.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(obj: JSONObject): BackupChatConversationSnapshot {
            val arr = obj.optJSONArray("messages")
            val msgs = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        add(BackupChatMessageSnapshot.fromJson(arr.getJSONObject(i)))
                    }
                }
            }
            return BackupChatConversationSnapshot(
                id = obj.optString("id", ""),
                title = obj.optString("title", "Restored Chat"),
                modelId = obj.optString("modelId", "gemini-4-hydrogen"),
                lastMessagePreview = obj.optString("lastMessagePreview", ""),
                temperature = obj.optDouble("temperature", 1.0),
                topP = obj.optDouble("topP", 0.95),
                topK = obj.optInt("topK", 40),
                maxOutputTokens = obj.optInt("maxOutputTokens", 8192),
                thinkingLevel = obj.optString("thinkingLevel", "LOW"),
                systemInstruction = obj.optString("systemInstruction", ""),
                createdAtMillis = obj.optLong("createdAtMillis", 0L),
                updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
                messages = msgs
            )
        }
    }
}

data class BackupFavoriteSnapshot(
    val modelId: String,
    val category: String,
    val displayName: String,
    val note: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("modelId", modelId)
        put("category", category)
        put("displayName", displayName)
        if (!note.isNullOrBlank()) put("note", note)
    }

    companion object {
        fun fromJson(obj: JSONObject): BackupFavoriteSnapshot = BackupFavoriteSnapshot(
            modelId = obj.optString("modelId", ""),
            category = obj.optString("category", "GEMINI"),
            displayName = obj.optString("displayName", ""),
            note = obj.optString("note", "").ifBlank { null }
        )
    }
}

data class BackupManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val appVersion: String = "4.0",
    val createdAtMillis: Long,
    val userId: String,
    val encrypted: Boolean,
    val chatsCount: Int,
    val messagesCount: Int,
    val favoritesCount: Int,
    val mediaFilesCount: Int,
    val importedChatsCount: Int,
    val memoriesCount: Int,
    val containsSecrets: Boolean = false,
    val entrySha256Map: Map<String, String> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        put("appVersion", appVersion)
        put("createdAtMillis", createdAtMillis)
        put("userId", userId)
        put("encrypted", encrypted)
        put("chatsCount", chatsCount)
        put("messagesCount", messagesCount)
        put("favoritesCount", favoritesCount)
        put("mediaFilesCount", mediaFilesCount)
        put("importedChatsCount", importedChatsCount)
        put("memoriesCount", memoriesCount)
        put("containsSecrets", false)
        put("entrySha256Map", JSONObject().apply {
            entrySha256Map.forEach { (k, v) -> put(k, v) }
        })
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

        fun fromJson(raw: String): BackupManifest {
            val obj = JSONObject(raw)
            val hashesObj = obj.optJSONObject("entrySha256Map")
            val hashes = LinkedHashMap<String, String>()
            if (hashesObj != null) {
                val keys = hashesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    hashes[key] = hashesObj.optString(key, "")
                }
            }
            return BackupManifest(
                schemaVersion = obj.optInt("schemaVersion", 0),
                appVersion = obj.optString("appVersion", "unknown"),
                createdAtMillis = obj.optLong("createdAtMillis", 0L),
                userId = obj.optString("userId", ""),
                encrypted = obj.optBoolean("encrypted", false),
                chatsCount = obj.optInt("chatsCount", 0),
                messagesCount = obj.optInt("messagesCount", 0),
                favoritesCount = obj.optInt("favoritesCount", 0),
                mediaFilesCount = obj.optInt("mediaFilesCount", 0),
                importedChatsCount = obj.optInt("importedChatsCount", 0),
                memoriesCount = obj.optInt("memoriesCount", 0),
                containsSecrets = obj.optBoolean("containsSecrets", false),
                entrySha256Map = hashes
            )
        }
    }
}

data class BackupHistoryEntry(
    val id: String,
    val fileName: String,
    val localFilePath: String?,
    val createdAtMillis: Long,
    val sizeBytes: Long,
    val encrypted: Boolean,
    val chatsCount: Int,
    val mediaCount: Int,
    val locationLabel: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("fileName", fileName)
        if (!localFilePath.isNullOrBlank()) put("localFilePath", localFilePath)
        put("createdAtMillis", createdAtMillis)
        put("sizeBytes", sizeBytes)
        put("encrypted", encrypted)
        put("chatsCount", chatsCount)
        put("mediaCount", mediaCount)
        put("locationLabel", locationLabel)
    }

    companion object {
        fun fromJson(obj: JSONObject): BackupHistoryEntry = BackupHistoryEntry(
            id = obj.optString("id", ""),
            fileName = obj.optString("fileName", "backup.aistudiobak"),
            localFilePath = obj.optString("localFilePath", "").ifBlank { null },
            createdAtMillis = obj.optLong("createdAtMillis", 0L),
            sizeBytes = obj.optLong("sizeBytes", 0L),
            encrypted = obj.optBoolean("encrypted", false),
            chatsCount = obj.optInt("chatsCount", 0),
            mediaCount = obj.optInt("mediaCount", 0),
            locationLabel = obj.optString("locationLabel", "Local")
        )
    }
}

data class BackupInspectionSummary(
    val manifest: BackupManifest,
    val totalArchiveBytes: Long,
    val integrityVerified: Boolean,
    val encrypted: Boolean
)

data class RestoreResultReport(
    val mode: RestoreMode,
    val restoredChats: Int,
    val restoredMessages: Int,
    val restoredMediaFiles: Int,
    val restoredProfileAndSettings: Boolean,
    val restoredImportedChats: Int,
    val rollbackSnapshotPath: String?,
    val rolledBackOnFailure: Boolean = false
)

fun StudioSettings.toBackupJson(): JSONObject = JSONObject().apply {
    put("themeMode", themeMode.name)
    put("language", language.name)
    put("customRegistryUrl", customRegistryUrl)
    put("autoBackupSchedule", autoBackupSchedule.name)
    put("lastBackupMillis", lastBackupMillis)
}

fun studioSettingsFromBackupJson(obj: JSONObject): StudioSettings = StudioSettings(
    themeMode = runCatching { AppThemeMode.valueOf(obj.optString("themeMode", "DARK")) }
        .getOrDefault(AppThemeMode.DARK),
    language = runCatching { AppLanguage.valueOf(obj.optString("language", "PERSIAN")) }
        .getOrDefault(AppLanguage.PERSIAN),
    customRegistryUrl = obj.optString("customRegistryUrl", ""),
    autoBackupSchedule = runCatching { AutoBackupSchedule.valueOf(obj.optString("autoBackupSchedule", "OFF")) }
        .getOrDefault(AutoBackupSchedule.OFF),
    lastBackupMillis = obj.optLong("lastBackupMillis", 0L)
)
