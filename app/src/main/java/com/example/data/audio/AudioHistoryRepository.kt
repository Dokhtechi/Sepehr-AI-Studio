package com.example.data.audio

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.firebase.FirestoreErrorHandler
import com.example.data.firebase.FirestoreOperationType
import com.example.domain.model.AudioSessionDoc
import com.example.domain.model.AudioSessionType
import com.example.domain.model.VoicePreferenceDoc
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.storage
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

sealed interface AudioHistoryState {
    data object Loading : AudioHistoryState
    data class Ready(val sessions: List<AudioSessionDoc>) : AudioHistoryState
    data class Error(val message: String) : AudioHistoryState
}

/**
 * Owner-scoped Cloud Firestore + optional Firebase Storage repository for Phase 3 Audio History
 * and Voice Library preferences. Audio files are ONLY uploaded to Firebase Storage when the user
 * explicitly enables the cloud backup toggle (`saveAudioToCloud = true`).
 */
class AudioHistoryRepository(private val context: Context) {

    private val databaseId: String = context.getString(R.string.firestore_database_id)
    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(databaseId)
    }

    private fun sessionsCol(userId: String) =
        firestore.collection("users").document(userId).collection("audioSessions")

    private fun voicesCol(userId: String) =
        firestore.collection("users").document(userId).collection("voicePreferences")

    fun observeAudioSessions(userId: String): Flow<AudioHistoryState> = callbackFlow {
        val activeUid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
        if (activeUid != null && activeUid != userId) {
            Log.i(TAG, "Skipping audioSessions listener attach: active auth UID differs from target scope.")
            close()
            return@callbackFlow
        }
        trySend(AudioHistoryState.Loading)
        val listener = sessionsCol(userId)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    val currentUidNow = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
                    if (currentUidNow != userId) {
                        // Expected during sign-out or account switch teardown; never surface stale PERMISSION_DENIED.
                        Log.i(TAG, "Ignoring audioSessions listener error after account change.")
                        close()
                        return@addSnapshotListener
                    }
                    val info = FirestoreErrorHandler.handleFirestoreError(
                        exception = error,
                        operation = FirestoreOperationType.LIST,
                        path = "users/$userId/audioSessions"
                    )
                    trySend(AudioHistoryState.Error(info.message))
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    runCatching {
                        doc.toObject(AudioSessionDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }.getOrNull()
                }.orEmpty()
                trySend(AudioHistoryState.Ready(list))
            }
        awaitClose { listener.remove() }
    }

    fun observeVoicePreferences(userId: String): Flow<List<VoicePreferenceDoc>> = callbackFlow {
        val activeUid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
        if (activeUid != null && activeUid != userId) {
            close()
            return@callbackFlow
        }
        val listener = voicesCol(userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    val currentUidNow = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
                    if (currentUidNow != userId) {
                        close()
                        return@addSnapshotListener
                    }
                    Log.w(TAG, "observeVoicePreferences error", error)
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val prefs = snapshot?.documents?.mapNotNull { doc ->
                    runCatching {
                        doc.toObject(VoicePreferenceDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }.getOrNull()
                }.orEmpty()
                trySend(prefs)
            }
        awaitClose { listener.remove() }
    }

    suspend fun saveAudioSession(
        userId: String,
        sessionType: AudioSessionType,
        title: String,
        modelId: String,
        language: String,
        durationSeconds: Int,
        voiceName: String? = null,
        secondaryVoiceName: String? = null,
        transcriptJson: String? = null,
        resultText: String? = null,
        localFilePath: String? = null,
        audioWavBytes: ByteArray? = null,
        saveAudioToCloud: Boolean = false
    ): Result<String> = runCatching {
        val sessionId = "${sessionType.name.lowercase()}_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        var storagePath: String? = null
        var downloadUrl: String? = null
        var uploadedToCloud = false

        if (CLOUD_AUDIO_STORAGE_ENABLED && saveAudioToCloud && audioWavBytes != null && audioWavBytes.isNotEmpty()) {
            val remotePath = "users/$userId/audio_files/$sessionId/output.wav"
            try {
                val ref = Firebase.storage.reference.child(remotePath)
                ref.putBytes(audioWavBytes).await()
                downloadUrl = ref.downloadUrl.await().toString()
                storagePath = remotePath
                uploadedToCloud = true
            } catch (t: Throwable) {
                // Keep session metadata saved in Firestore even if Storage upload fails
                Log.w(TAG, "Optional Firebase Storage upload skipped/failed: ${t.message}")
            }
        }

        val payload = mapOf<String, Any?>(
            "userId" to userId,
            "sessionType" to sessionType.name,
            "title" to title.trim().ifBlank { "Audio Session" }.take(160),
            "modelId" to modelId.take(128),
            "voiceName" to voiceName?.take(64),
            "secondaryVoiceName" to secondaryVoiceName?.take(64),
            "language" to language.ifBlank { "fa-IR" }.take(32),
            "durationSeconds" to durationSeconds.coerceIn(0, 86_400),
            "transcriptJson" to transcriptJson?.take(119_000),
            "resultText" to resultText?.take(119_000),
            "storagePath" to storagePath?.take(500),
            "downloadUrl" to downloadUrl?.take(1000),
            "localFilePath" to localFilePath?.take(500),
            "audioSavedToCloud" to uploadedToCloud,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }

        sessionsCol(userId).document(sessionId).set(payload).await()
        sessionId
    }

    suspend fun renameAudioSession(
        userId: String,
        sessionId: String,
        newTitle: String
    ): Result<Unit> = runCatching {
        val clean = newTitle.trim().take(160)
        require(clean.isNotEmpty()) { "Title cannot be empty." }
        sessionsCol(userId).document(sessionId).update(
            mapOf(
                "title" to clean,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun deleteAudioSession(
        userId: String,
        session: AudioSessionDoc,
        exporter: AudioResultExporter
    ): Result<Unit> = runCatching {
        exporter.deleteLocalFile(session.localFilePath)
        if (!session.storagePath.isNullOrBlank()) {
            runCatching {
                Firebase.storage.reference.child(session.storagePath).delete().await()
            }
        }
        sessionsCol(userId).document(session.id).delete().await()
    }

    suspend fun setVoicePreference(
        userId: String,
        voiceName: String,
        favorite: Boolean,
        defaultVoice: Boolean,
        preferredLanguage: String,
        speechStyle: String? = null
    ): Result<Unit> = runCatching {
        val docId = voiceName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val ref = voicesCol(userId).document(docId)
        val existing = ref.get().await()

        if (defaultVoice) {
            // Clear defaultVoice flag on previously defaulted voices
            val currentDefaults = voicesCol(userId)
                .whereEqualTo("defaultVoice", true)
                .get()
                .await()
            for (doc in currentDefaults.documents) {
                if (doc.id != docId) {
                    doc.reference.update(
                        mapOf(
                            "defaultVoice" to false,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
        }

        if (existing.exists()) {
            val updates = mapOf<String, Any?>(
                "favorite" to favorite,
                "defaultVoice" to defaultVoice,
                "preferredLanguage" to preferredLanguage.ifBlank { "fa-IR" }.take(32),
                "speechStyle" to speechStyle?.take(120),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.update(updates).await()
        } else {
            val data = mapOf<String, Any?>(
                "userId" to userId,
                "voiceName" to voiceName.take(64),
                "favorite" to favorite,
                "defaultVoice" to defaultVoice,
                "preferredLanguage" to preferredLanguage.ifBlank { "fa-IR" }.take(32),
                "speechStyle" to speechStyle?.take(120),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(data, SetOptions.merge()).await()
        }
    }

    companion object {
        private const val TAG = "AudioHistoryRepository"

        /**
         * Cloud WAV upload to Firebase Storage remains strictly disabled until Firebase Storage
         * is activated and `storage.rules` is deployed to the Firebase project.
         * Local WAV files and owner-scoped Firestore session metadata/transcripts remain fully active.
         */
        const val CLOUD_AUDIO_STORAGE_ENABLED: Boolean = false
    }
}
