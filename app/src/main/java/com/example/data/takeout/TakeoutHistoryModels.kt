package com.example.data.takeout

import org.json.JSONArray
import org.json.JSONObject

data class ConnectedGoogleAccountRecord(
    val uid: String,
    val displayName: String,
    val email: String,
    val photoUrl: String? = null,
    val addedAtMillis: Long = System.currentTimeMillis(),
    val lastActiveMillis: Long = System.currentTimeMillis(),
    val lastSyncMillis: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("uid", uid)
        put("displayName", displayName)
        put("email", email)
        if (!photoUrl.isNullOrBlank()) put("photoUrl", photoUrl)
        put("addedAtMillis", addedAtMillis)
        put("lastActiveMillis", lastActiveMillis)
        put("lastSyncMillis", lastSyncMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): ConnectedGoogleAccountRecord = ConnectedGoogleAccountRecord(
            uid = obj.optString("uid", ""),
            displayName = obj.optString("displayName", ""),
            email = obj.optString("email", ""),
            photoUrl = obj.optString("photoUrl", "").ifBlank { null },
            addedAtMillis = obj.optLong("addedAtMillis", 0L),
            lastActiveMillis = obj.optLong("lastActiveMillis", 0L),
            lastSyncMillis = obj.optLong("lastSyncMillis", 0L)
        )
    }
}

data class ImportedGeminiAttachment(
    val fileName: String,
    val mimeType: String,
    val localFilePath: String? = null,
    val sizeBytes: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("fileName", fileName)
        put("mimeType", mimeType)
        if (!localFilePath.isNullOrBlank()) put("localFilePath", localFilePath)
        put("sizeBytes", sizeBytes)
    }

    companion object {
        fun fromJson(obj: JSONObject): ImportedGeminiAttachment = ImportedGeminiAttachment(
            fileName = obj.optString("fileName", "attachment"),
            mimeType = obj.optString("mimeType", "application/octet-stream"),
            localFilePath = obj.optString("localFilePath", "").ifBlank { null },
            sizeBytes = obj.optLong("sizeBytes", 0L)
        )
    }
}

data class ImportedGeminiTurn(
    val id: String,
    val role: String, // "user" or "model"
    val text: String,
    val timestampIso: String,
    val timestampMillis: Long,
    val attachments: List<ImportedGeminiAttachment> = emptyList(),
    val fingerprint: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("role", role)
        put("text", text)
        put("timestampIso", timestampIso)
        put("timestampMillis", timestampMillis)
        put("attachments", JSONArray().apply { attachments.forEach { put(it.toJson()) } })
        put("fingerprint", fingerprint)
    }

    companion object {
        fun fromJson(obj: JSONObject): ImportedGeminiTurn {
            val attArr = obj.optJSONArray("attachments")
            val atts = buildList {
                if (attArr != null) {
                    for (i in 0 until attArr.length()) {
                        add(ImportedGeminiAttachment.fromJson(attArr.getJSONObject(i)))
                    }
                }
            }
            return ImportedGeminiTurn(
                id = obj.optString("id", ""),
                role = obj.optString("role", "user"),
                text = obj.optString("text", ""),
                timestampIso = obj.optString("timestampIso", ""),
                timestampMillis = obj.optLong("timestampMillis", 0L),
                attachments = atts,
                fingerprint = obj.optString("fingerprint", "")
            )
        }
    }
}

data class ImportedGeminiConversation(
    val id: String,
    val title: String,
    val sourceAccountEmail: String,
    val sourceFileName: String,
    val importedAtMillis: Long,
    val startedAtMillis: Long,
    val lastMessageAtMillis: Long,
    val fingerprint: String,
    val isImportedHistory: Boolean = true,
    val turns: List<ImportedGeminiTurn>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("sourceAccountEmail", sourceAccountEmail)
        put("sourceFileName", sourceFileName)
        put("importedAtMillis", importedAtMillis)
        put("startedAtMillis", startedAtMillis)
        put("lastMessageAtMillis", lastMessageAtMillis)
        put("fingerprint", fingerprint)
        put("isImportedHistory", isImportedHistory)
        put("turns", JSONArray().apply { turns.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(obj: JSONObject): ImportedGeminiConversation {
            val turnArr = obj.optJSONArray("turns")
            val turns = buildList {
                if (turnArr != null) {
                    for (i in 0 until turnArr.length()) {
                        add(ImportedGeminiTurn.fromJson(turnArr.getJSONObject(i)))
                    }
                }
            }
            return ImportedGeminiConversation(
                id = obj.optString("id", ""),
                title = obj.optString("title", "Imported Gemini Chat"),
                sourceAccountEmail = obj.optString("sourceAccountEmail", ""),
                sourceFileName = obj.optString("sourceFileName", ""),
                importedAtMillis = obj.optLong("importedAtMillis", 0L),
                startedAtMillis = obj.optLong("startedAtMillis", 0L),
                lastMessageAtMillis = obj.optLong("lastMessageAtMillis", 0L),
                fingerprint = obj.optString("fingerprint", ""),
                isImportedHistory = obj.optBoolean("isImportedHistory", true),
                turns = turns
            )
        }
    }
}

enum class TakeoutDuplicatePolicy {
    SKIP_DUPLICATES,
    MERGE_NEW_TURNS
}

data class TakeoutParseResult(
    val conversations: List<ImportedGeminiConversation>,
    val extractedAttachmentCount: Int,
    val malformedEntriesCount: Int,
    val warnings: List<String>,
    val detectedAccountEmail: String?,
    val sourceFormat: String
)

data class TakeoutImportReport(
    val importedConversations: Int,
    val skippedDuplicateConversations: Int,
    val mergedNewTurns: Int,
    val extractedAttachments: Int,
    val malformedEntriesCount: Int,
    val warnings: List<String>,
    val detectedAccountEmail: String?,
    val sourceFormat: String
)
