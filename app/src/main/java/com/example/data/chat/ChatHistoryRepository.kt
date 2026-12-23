package com.example.data.chat

import android.content.Context
import com.example.R
import com.example.data.firebase.FirestoreErrorHandler
import com.example.data.firebase.FirestoreOperationType
import com.example.domain.model.ChatAttachmentMeta
import com.example.domain.model.ChatConversationDoc
import com.example.domain.model.ChatMessageDoc
import com.example.domain.model.ChatMessageStatus
import com.example.domain.model.ChatSessionConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ChatHistoryRepository(private val context: Context) {

    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }

    private fun requireUserId(): String =
        Firebase.auth.currentUser?.uid
            ?: throw IllegalStateException("Authenticated Google user is required for chat history.")

    private fun conversationsCollection(uid: String) =
        db.collection("users").document(uid).collection("conversations")

    private fun messagesCollection(uid: String, conversationId: String) =
        conversationsCollection(uid).document(conversationId).collection("messages")

    fun observeConversations(uid: String): Flow<List<ChatConversationDoc>> {
        return conversationsCollection(uid)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { snap ->
                snap.documents.mapNotNull { doc ->
                    doc.toObject(
                        ChatConversationDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
    }

    fun observeMessages(uid: String, conversationId: String): Flow<List<ChatMessageDoc>> {
        return messagesCollection(uid, conversationId)
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .snapshots()
            .map { snap ->
                snap.documents.mapNotNull { doc ->
                    doc.toObject(
                        ChatMessageDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
    }

    suspend fun createConversation(
        title: String,
        config: ChatSessionConfig,
        initialPreview: String = ""
    ): Result<String> {
        val uid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val convId = "conv_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val path = "users/$uid/conversations/$convId"
        return runCatching {
            val safeTitle = title.trim().take(160).ifEmpty { "New Gemini Chat" }
            val sysInst = config.systemInstruction.trim().take(4000).ifEmpty { null }
            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "modelId" to config.modelId.take(128),
                "lastMessagePreview" to initialPreview.trim().take(300),
                "messageCount" to 0,
                "temperature" to config.temperature.toDouble().coerceIn(0.0, 2.0),
                "topP" to config.topP.toDouble().coerceIn(0.0, 1.0),
                "topK" to config.topK.coerceIn(1, 100),
                "maxOutputTokens" to config.maxOutputTokens.coerceIn(64, 65536),
                "thinkingLevel" to config.thinkingLevel,
                "systemInstruction" to sysInst,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            conversationsCollection(uid).document(convId).set(payload).await()
            convId
        }.onFailure { error ->
            FirestoreErrorHandler.handleFirestoreError(error, FirestoreOperationType.CREATE, path)
        }
    }

    suspend fun renameConversation(conversationId: String, newTitle: String): Result<Unit> {
        val uid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val path = "users/$uid/conversations/$conversationId"
        val cleanTitle = newTitle.trim().take(160)
        if (cleanTitle.isEmpty()) {
            return Result.failure(IllegalArgumentException("Title cannot be empty."))
        }
        return runCatching {
            conversationsCollection(uid).document(conversationId).update(
                mapOf(
                    "title" to cleanTitle,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Unit
        }.onFailure { error ->
            FirestoreErrorHandler.handleFirestoreError(error, FirestoreOperationType.UPDATE, path)
        }
    }

    suspend fun updateConversationConfig(
        conversationId: String,
        config: ChatSessionConfig
    ): Result<Unit> {
        val uid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val path = "users/$uid/conversations/$conversationId"
        return runCatching {
            val sysInst = config.systemInstruction.trim().take(4000)
            val updates = mutableMapOf<String, Any>(
                "modelId" to config.modelId.take(128),
                "temperature" to config.temperature.toDouble().coerceIn(0.0, 2.0),
                "topP" to config.topP.toDouble().coerceIn(0.0, 1.0),
                "topK" to config.topK.coerceIn(1, 100),
                "maxOutputTokens" to config.maxOutputTokens.coerceIn(64, 65536),
                "thinkingLevel" to config.thinkingLevel,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (sysInst.isNotEmpty()) {
                updates["systemInstruction"] = sysInst
            } else {
                updates["systemInstruction"] = FieldValue.delete()
            }
            conversationsCollection(uid).document(conversationId).update(updates).await()
            Unit
        }.onFailure { error ->
            FirestoreErrorHandler.handleFirestoreError(error, FirestoreOperationType.UPDATE, path)
        }
    }

    suspend fun appendMessage(
        conversationId: String,
        role: String,
        text: String,
        modelId: String,
        status: ChatMessageStatus,
        attachments: List<ChatAttachmentMeta> = emptyList(),
        errorMessage: String? = null,
        usedFailover: Boolean = false,
        nextMessageCount: Int
    ): Result<String> {
        val uid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val msgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val path = "users/$uid/conversations/$conversationId/messages/$msgId"
        return runCatching {
            val trimmedText = text.take(120_000)
            val attachmentsJson = ChatAttachmentMeta.toJson(attachments)
            val cleanError = errorMessage?.trim()?.take(1000)?.ifEmpty { null }

            val msgPayload = mapOf(
                "userId" to uid,
                "conversationId" to conversationId,
                "role" to if (role == "model") "model" else "user",
                "text" to trimmedText,
                "modelId" to modelId.take(128),
                "status" to status.name,
                "attachmentsJson" to attachmentsJson,
                "errorMessage" to cleanError,
                "usedFailover" to usedFailover,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            val preview = when {
                trimmedText.isNotBlank() -> trimmedText.replace('\n', ' ').take(300)
                attachments.isNotEmpty() -> attachments.joinToString(", ") { it.displayName }.take(300)
                else -> ""
            }

            val batch = db.batch()
            val msgRef = messagesCollection(uid, conversationId).document(msgId)
            val convRef = conversationsCollection(uid).document(conversationId)
            batch.set(msgRef, msgPayload)
            batch.update(
                convRef,
                mapOf(
                    "lastMessagePreview" to preview,
                    "messageCount" to nextMessageCount.coerceAtLeast(0),
                    "modelId" to modelId.take(128),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            msgId
        }.onFailure { error ->
            FirestoreErrorHandler.handleFirestoreError(error, FirestoreOperationType.CREATE, path)
        }
    }

    suspend fun deleteConversation(conversationId: String): Result<Unit> {
        val uid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val path = "users/$uid/conversations/$conversationId"
        return runCatching {
            val msgs = messagesCollection(uid, conversationId).get().await()
            msgs.documents.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { doc -> batch.delete(doc.reference) }
                batch.commit().await()
            }
            conversationsCollection(uid).document(conversationId).delete().await()
            Unit
        }.onFailure { error ->
            FirestoreErrorHandler.handleFirestoreError(error, FirestoreOperationType.DELETE, path)
        }
    }
}
