package com.example.data.firebase

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException

enum class FirestoreOperationType {
    GET,
    LIST,
    CREATE,
    UPDATE,
    DELETE
}

data class FirestoreAppError(
    val operation: FirestoreOperationType,
    val path: String,
    val code: String,
    val message: String,
    val isPermissionDenied: Boolean,
    val isNetworkUnavailable: Boolean
)

object FirestoreErrorHandler {
    private const val TAG = "FirestoreErrorHandler"

    fun handleFirestoreError(
        exception: Throwable,
        operation: FirestoreOperationType,
        path: String
    ): FirestoreAppError {
        val unwrapped = unwrapFirestoreException(exception)
        val fsCode = unwrapped?.code
        val codeName = fsCode?.name ?: exception::class.java.simpleName
        val detail = unwrapped?.message ?: exception.message ?: "Unknown Firestore error"

        val structured = FirestoreAppError(
            operation = operation,
            path = path,
            code = codeName,
            message = detail,
            isPermissionDenied = fsCode == FirebaseFirestoreException.Code.PERMISSION_DENIED,
            isNetworkUnavailable = fsCode == FirebaseFirestoreException.Code.UNAVAILABLE ||
                fsCode == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
        )

        Log.e(
            TAG,
            "Firestore ${operation.name} failed on [$path] (code=$codeName): $detail",
            exception
        )
        return structured
    }

    /**
     * Unwraps Flow cancellation exceptions caused by Firestore listener failures
     * (e.g., PERMISSION_DENIED) so UI layers can display accurate feedback instead of
     * silently swallowing permission/connectivity errors.
     */
    fun unwrapFirestoreException(throwable: Throwable): FirebaseFirestoreException? {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 8) {
            if (current is FirebaseFirestoreException) {
                return current
            }
            current = current.cause
            depth++
        }
        return null
    }

    fun isRealCancellation(throwable: Throwable): Boolean {
        return throwable is CancellationException && unwrapFirestoreException(throwable) == null
    }
}
