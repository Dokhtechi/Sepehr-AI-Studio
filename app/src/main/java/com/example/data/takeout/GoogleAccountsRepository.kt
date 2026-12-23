package com.example.data.takeout

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tracks connected Google account metadata (UID, display name, email, photo URL, sync timestamps)
 * for multi-account switching and audit visibility.
 *
 * Security guarantee:
 * - Strictly metadata-only: NEVER stores OAuth tokens, access/refresh tokens, ID tokens, or passwords.
 * - Actual authentication and switching always go through official Google Sign-In (`GoogleAuthManager`).
 * - Each account's chats, profile, memory, media, and imported history remain strictly isolated by UID.
 */
class GoogleAccountsRepository(private val rootFilesDir: File) {

    constructor(context: Context) : this(context.filesDir)

    private val _accounts = MutableStateFlow<List<ConnectedGoogleAccountRecord>>(emptyList())
    val accounts: StateFlow<List<ConnectedGoogleAccountRecord>> = _accounts.asStateFlow()

    private fun storageFile(): File = File(rootFilesDir, "connected_google_accounts.json")

    suspend fun loadAll(): List<ConnectedGoogleAccountRecord> = withContext(Dispatchers.IO) {
        val file = storageFile()
        val items = if (file.exists()) {
            runCatching {
                val arr = JSONArray(file.readText())
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val rec = ConnectedGoogleAccountRecord.fromJson(arr.getJSONObject(i))
                        if (rec.uid.isNotBlank()) add(rec)
                    }
                }.sortedByDescending { it.lastActiveMillis }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        _accounts.value = items
        items
    }

    suspend fun recordSignedInAccount(
        uid: String,
        displayName: String,
        email: String,
        photoUrl: String?
    ): List<ConnectedGoogleAccountRecord> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val current = loadAll().toMutableList()
        val existingIdx = current.indexOfFirst { it.uid == uid }
        val updatedRecord = if (existingIdx >= 0) {
            current[existingIdx].copy(
                displayName = displayName.ifBlank { current[existingIdx].displayName },
                email = email.ifBlank { current[existingIdx].email },
                photoUrl = photoUrl ?: current[existingIdx].photoUrl,
                lastActiveMillis = now,
                lastSyncMillis = now
            )
        } else {
            ConnectedGoogleAccountRecord(
                uid = uid,
                displayName = displayName.ifBlank { email.substringBefore("@").ifBlank { "Google Account" } },
                email = email,
                photoUrl = photoUrl,
                addedAtMillis = now,
                lastActiveMillis = now,
                lastSyncMillis = now
            )
        }
        if (existingIdx >= 0) current[existingIdx] = updatedRecord else current.add(0, updatedRecord)
        val sorted = current.sortedByDescending { it.lastActiveMillis }
        persist(sorted)
        sorted
    }

    suspend fun markSynced(uid: String) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val updated = loadAll().map { rec ->
            if (rec.uid == uid) rec.copy(lastSyncMillis = now) else rec
        }
        persist(updated)
    }

    suspend fun removeAccountMetadata(uid: String): List<ConnectedGoogleAccountRecord> =
        withContext(Dispatchers.IO) {
            val remaining = loadAll().filterNot { it.uid == uid }
            persist(remaining)
            remaining
        }

    suspend fun mergeAccountMetadata(incoming: List<ConnectedGoogleAccountRecord>) =
        withContext(Dispatchers.IO) {
            val byUid = loadAll().associateBy { it.uid }.toMutableMap()
            incoming.forEach { rec ->
                if (rec.uid.isNotBlank() && rec.uid !in byUid) {
                    byUid[rec.uid] = rec
                }
            }
            persist(byUid.values.sortedByDescending { it.lastActiveMillis })
        }

    private fun persist(list: List<ConnectedGoogleAccountRecord>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        storageFile().writeText(arr.toString(2))
        _accounts.value = list
    }
}
