package com.example.data.favorites

import android.content.Context
import com.example.R
import com.example.data.firebase.FirestoreErrorHandler
import com.example.data.firebase.FirestoreOperationType
import com.example.domain.model.FavoriteModelDoc
import com.example.domain.model.ModelSpec
import com.example.domain.model.sanitizeModelDocId
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FavoritesRepository(private val context: Context) {

    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }

    private fun requireUserId(): String =
        Firebase.auth.currentUser?.uid
            ?: throw IllegalStateException("Authenticated Google user is required for favorites.")

    private fun favoritesCollection(uid: String) =
        db.collection("users").document(uid).collection("favorites")

    fun observeFavorites(uid: String): Flow<List<FavoriteModelDoc>> {
        return favoritesCollection(uid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    doc.toObject(
                        FavoriteModelDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
    }

    suspend fun addFavorite(model: ModelSpec, note: String? = null): Result<Unit> {
        val uid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val docId = sanitizeModelDocId(model.id)
        val path = "users/$uid/favorites/$docId"
        return runCatching {
            val cleanedNote = note?.trim()?.take(500)?.ifEmpty { null }
            val docRef = favoritesCollection(uid).document(docId)
            val existing = docRef.get().await()
            if (existing.exists()) {
                val updates = mutableMapOf<String, Any>(
                    "category" to model.category.name,
                    "displayName" to model.displayNameEn.take(120),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (cleanedNote != null) {
                    updates["note"] = cleanedNote
                }
                docRef.update(updates).await()
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "modelId" to model.id,
                    "category" to model.category.name,
                    "displayName" to model.displayNameEn.take(120),
                    "note" to cleanedNote,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }

                docRef.set(payload).await()
            }
            Unit
        }.onFailure { error ->
            FirestoreErrorHandler.handleFirestoreError(error, FirestoreOperationType.CREATE, path)
        }
    }

    suspend fun removeFavorite(modelId: String): Result<Unit> {
        val uid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val docId = sanitizeModelDocId(modelId)
        val path = "users/$uid/favorites/$docId"
        return runCatching {
            favoritesCollection(uid).document(docId).delete().await()
            Unit
        }.onFailure { error ->
            FirestoreErrorHandler.handleFirestoreError(error, FirestoreOperationType.DELETE, path)
        }
    }

    suspend fun toggleFavorite(model: ModelSpec, currentlyFavorited: Boolean): Result<Unit> {
        return if (currentlyFavorited) {
            removeFavorite(model.id)
        } else {
            addFavorite(model)
        }
    }
}
