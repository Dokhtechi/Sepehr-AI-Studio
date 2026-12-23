package com.example.data.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.firebase.FirestoreErrorHandler
import com.example.data.firebase.FirestoreOperationType
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface GoogleSignInResult {
    data class Success(val user: FirebaseUser) : GoogleSignInResult
    data object Cancelled : GoogleSignInResult
    data object NoSavedCredential : GoogleSignInResult
    data class Error(val message: String) : GoogleSignInResult
}

fun Context?.findActivity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

class GoogleAuthManager(private val appContext: Context) {

    private val auth: FirebaseAuth by lazy { Firebase.auth }
    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
    }

    val currentUser: FirebaseUser?
        get() = auth.currentUser

    fun observeAuthState(): Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser)
        }
        auth.addAuthStateListener(listener)
        trySend(auth.currentUser)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    suspend fun attemptSilentSignIn(uiContext: Context): GoogleSignInResult {
        if (auth.currentUser != null) {
            return GoogleSignInResult.Success(auth.currentUser!!)
        }
        val activity = uiContext.findActivity()
            ?: return GoogleSignInResult.Error("Unable to resolve host Activity.")
        val webClientId = resolveWebClientId()
            ?: return GoogleSignInResult.Error("Missing default_web_client_id configuration.")

        return try {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setServerClientId(webClientId)
                .setFilterByAuthorizedAccounts(true)
                .setAutoSelectEnabled(true)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()

            val credentialManager = CredentialManager.create(activity)
            val result = credentialManager.getCredential(activity, request)
            signInWithGoogleCredential(result.credential)
        } catch (e: CancellationException) {
            throw e
        } catch (_: NoCredentialException) {
            GoogleSignInResult.NoSavedCredential
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (e: GetCredentialException) {
            Log.d(TAG, "Silent Google Sign-In unavailable: ${e.message}")
            GoogleSignInResult.NoSavedCredential
        } catch (e: Exception) {
            Log.w(TAG, "Silent sign-in failed", e)
            GoogleSignInResult.NoSavedCredential
        }
    }

    suspend fun signInInteractive(uiContext: Context): GoogleSignInResult {
        val activity = uiContext.findActivity()
            ?: return GoogleSignInResult.Error("Unable to resolve host Activity.")
        val webClientId = resolveWebClientId()
            ?: return GoogleSignInResult.Error("Missing default_web_client_id configuration.")

        return try {
            val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(signInOption)
                .build()

            val credentialManager = CredentialManager.create(activity)
            val result = credentialManager.getCredential(activity, request)
            signInWithGoogleCredential(result.credential)
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Google Sign-In failed: ${e.type} - ${e.message}", e)
            GoogleSignInResult.Error(e.message ?: "Google Sign-In failed.")
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected sign-in failure", e)
            GoogleSignInResult.Error(e.message ?: "Unexpected sign-in error.")
        }
    }

    suspend fun signOut(uiContext: Context): Result<Unit> = withContext(NonCancellable) {
        runCatching {
            val previousUidHash = maskUid(auth.currentUser?.uid)
            val credentialManager = CredentialManager.create(uiContext.findActivity() ?: appContext)
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: ClearCredentialException) {
                Log.w(TAG, "Credential state clear warning: ${e.message}")
            }
            auth.signOut()
            Log.i(TAG, "Auth transition: signOut completed (prevUid=$previousUidHash)")
            Unit
        }
    }

    /**
     * Verifies that the currently active Firebase Auth UID matches [expectedUid] and ensures
     * a valid ID token is attached before performing owner-scoped Firestore operations.
     */
    suspend fun verifyActiveUid(expectedUid: String, forceRefreshToken: Boolean = false): Result<String> {
        val user = auth.currentUser
            ?: return Result.failure(IllegalStateException("No signed-in Google user."))
        if (user.uid != expectedUid) {
            return Result.failure(
                SecurityException("Active Google account changed. Please retry with the active account.")
            )
        }
        return runCatching {
            user.getIdToken(forceRefreshToken).await()
            user.uid
        }
    }

    private suspend fun signInWithGoogleCredential(
        credential: androidx.credentials.Credential
    ): GoogleSignInResult {
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            return GoogleSignInResult.Error("Received unexpected credential type.")
        }

        val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
        val firebaseCredential = GoogleAuthProvider.getCredential(
            googleIdTokenCredential.idToken,
            null
        )
        val authResult = auth.signInWithCredential(firebaseCredential).await()
        val user = authResult.user
            ?: return GoogleSignInResult.Error("Firebase sign-in returned no user.")

        // Force-refresh Firebase Auth ID token immediately after sign-in / account switch
        // so Cloud Firestore attaches the new user's auth token before any listener or write starts.
        runCatching { user.getIdToken(true).await() }
            .onFailure { err ->
                Log.w(TAG, "ID token refresh warning after sign-in (uid=${maskUid(user.uid)}): ${err.javaClass.simpleName}")
            }

        Log.i(TAG, "Auth transition: signIn completed (uid=${maskUid(user.uid)})")
        syncUserProfile(user)
        return GoogleSignInResult.Success(user)
    }

    private suspend fun syncUserProfile(user: FirebaseUser) {
        val path = "users/${user.uid}"
        val docRef = db.collection("users").document(user.uid)
        val displayName = user.displayName?.trim()?.take(120)?.ifEmpty { null }
            ?: user.email?.substringBefore("@")?.take(120)?.ifEmpty { null }
            ?: "AI Studio User"
        val email = user.email?.trim()?.take(254)?.ifEmpty { null }
        val photoUrl = user.photoUrl?.toString()?.trim()?.take(500)?.ifEmpty { null }

        try {
            val existing = docRef.get().await()
            if (existing.exists()) {
                val updateData = mapOf(
                    "displayName" to displayName,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.update(updateData).await()
            } else {
                val createData = mapOf(
                    "userId" to user.uid,
                    "displayName" to displayName,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(createData).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(
                e,
                FirestoreOperationType.UPDATE,
                path
            )
        }
    }

    private fun resolveWebClientId(): String? {
        val resId = appContext.resources.getIdentifier(
            "default_web_client_id",
            "string",
            appContext.packageName
        )
        if (resId == 0) return null
        return appContext.getString(resId).takeIf { it.isNotBlank() }
    }

    companion object {
        private const val TAG = "GoogleAuthManager"

        /** Privacy-safe non-reversible short UID fingerprint for diagnostic logs (never logs email or token). */
        fun maskUid(uid: String?): String {
            if (uid.isNullOrBlank()) return "none"
            val hash = uid.hashCode().toUInt().toString(16).padStart(8, '0')
            return "uid#$hash"
        }
    }
}
