package com.example.data.profile

import android.content.Context
import com.example.data.media.GeneratedMediaGalleryRepository
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * User-isolated repository for Personal AI Profile and explicit Opt-In Memory.
 * Stored strictly under filesDir/user_data/<sanitized_uid>/personal_profile.json so:
 * - switching Google accounts never leaks one user's profile/memory into another
 * - disabling the profile keeps all user data safely preserved
 * - full Backup & Restore can export/restore it cleanly with zero secrets
 */
class PersonalProfileRepository(private val rootFilesDir: File) {

    constructor(context: Context) : this(context.filesDir)

    private val _bundle = MutableStateFlow(UserPersonalProfileBundle())
    val bundle: StateFlow<UserPersonalProfileBundle> = _bundle.asStateFlow()

    @Volatile
    private var loadedUserId: String? = null

    fun profileFileForUser(userId: String): File {
        val safeUid = GeneratedMediaGalleryRepository.sanitizeUid(userId)
        val dir = File(rootFilesDir, "user_data/$safeUid").apply { mkdirs() }
        return File(dir, "personal_profile.json")
    }

    suspend fun loadForUser(userId: String): UserPersonalProfileBundle = withContext(Dispatchers.IO) {
        val file = profileFileForUser(userId)
        val parsed = if (file.exists()) {
            runCatching { UserPersonalProfileBundle.fromJson(file.readText()) }
                .getOrDefault(UserPersonalProfileBundle())
        } else {
            UserPersonalProfileBundle()
        }
        loadedUserId = userId
        _bundle.value = parsed
        parsed
    }

    fun clearMemoryCache() {
        loadedUserId = null
        _bundle.value = UserPersonalProfileBundle()
    }

    fun currentCachedBundle(userId: String): UserPersonalProfileBundle {
        if (loadedUserId == userId) return _bundle.value
        val file = profileFileForUser(userId)
        val parsed = if (file.exists()) {
            runCatching { UserPersonalProfileBundle.fromJson(file.readText()) }
                .getOrDefault(UserPersonalProfileBundle())
        } else {
            UserPersonalProfileBundle()
        }
        loadedUserId = userId
        _bundle.value = parsed
        return parsed
    }

    suspend fun saveProfile(userId: String, profile: PersonalProfile): UserPersonalProfileBundle =
        withContext(Dispatchers.IO) {
            val current = loadForUser(userId)
            val updated = current.copy(
                profile = profile.copy(updatedAtMillis = System.currentTimeMillis())
            )
            persist(userId, updated)
            updated
        }

    suspend fun setMasterEnabled(userId: String, enabled: Boolean): UserPersonalProfileBundle =
        withContext(Dispatchers.IO) {
            val current = loadForUser(userId)
            val updated = current.copy(
                profile = current.profile.copy(
                    enabled = enabled,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            persist(userId, updated)
            updated
        }

    suspend fun addApprovedMemory(
        userId: String,
        content: String,
        category: MemoryCategory
    ): Result<OptInMemoryItem> = withContext(Dispatchers.IO) {
        val clean = content.trim().take(500)
        if (clean.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Memory content cannot be empty."))
        }
        if (containsPotentialSecret(clean)) {
            return@withContext Result.failure(
                IllegalArgumentException("Sensitive keys, tokens, or passwords cannot be saved into AI Memory.")
            )
        }
        val current = loadForUser(userId)
        val now = System.currentTimeMillis()
        val item = OptInMemoryItem(
            id = "mem_${UUID.randomUUID().toString().replace("-", "").take(14)}",
            content = clean,
            category = category,
            createdAtMillis = now,
            updatedAtMillis = now,
            userApproved = true
        )
        val updated = current.copy(memories = listOf(item) + current.memories)
        persist(userId, updated)
        Result.success(item)
    }

    suspend fun updateMemory(
        userId: String,
        memoryId: String,
        newContent: String,
        newCategory: MemoryCategory
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = newContent.trim().take(500)
        if (clean.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Memory cannot be empty."))
        if (containsPotentialSecret(clean)) {
            return@withContext Result.failure(
                IllegalArgumentException("Sensitive keys or tokens cannot be stored in AI Memory.")
            )
        }
        val current = loadForUser(userId)
        val updatedList = current.memories.map { item ->
            if (item.id == memoryId) {
                item.copy(
                    content = clean,
                    category = newCategory,
                    updatedAtMillis = System.currentTimeMillis()
                )
            } else {
                item
            }
        }
        persist(userId, current.copy(memories = updatedList))
        Result.success(Unit)
    }

    suspend fun deleteMemory(userId: String, memoryId: String) = withContext(Dispatchers.IO) {
        val current = loadForUser(userId)
        persist(userId, current.copy(memories = current.memories.filterNot { it.id == memoryId }))
    }

    suspend fun replaceBundle(userId: String, bundle: UserPersonalProfileBundle) =
        withContext(Dispatchers.IO) {
            persist(userId, bundle)
        }

    suspend fun mergeBundle(userId: String, incoming: UserPersonalProfileBundle) =
        withContext(Dispatchers.IO) {
            val current = loadForUser(userId)
            val mergedProfile = if (incoming.profile.updatedAtMillis >= current.profile.updatedAtMillis &&
                incoming.profile.hasAnyContent()
            ) {
                incoming.profile
            } else {
                current.profile
            }
            val existingByNorm = current.memories.associateBy { normalizeForCompare(it.content) }.toMutableMap()
            incoming.memories.forEach { item ->
                val norm = normalizeForCompare(item.content)
                if (norm.isNotEmpty() && norm !in existingByNorm) {
                    existingByNorm[norm] = item
                }
            }
            val mergedMemories = existingByNorm.values.sortedByDescending { it.updatedAtMillis }
            persist(userId, UserPersonalProfileBundle(profile = mergedProfile, memories = mergedMemories))
        }

    /**
     * Detects potential duplicate or conflicting memory items before user commits a new memory.
     */
    fun detectConflicts(
        candidateText: String,
        existingMemories: List<OptInMemoryItem>,
        ignoreId: String? = null
    ): List<MemoryConflictWarning> {
        val candidateTokens = tokenize(candidateText)
        if (candidateTokens.isEmpty()) return emptyList()
        val normCandidate = normalizeForCompare(candidateText)

        return existingMemories.mapNotNull { existing ->
            if (existing.id == ignoreId) return@mapNotNull null
            val normExisting = normalizeForCompare(existing.content)
            if (normExisting == normCandidate) {
                return@mapNotNull MemoryConflictWarning(
                    existingItem = existing,
                    similarityScore = 1.0f,
                    reasonFa = "مورد کاملاً مشابهی قبلاً در حافظه ثبت شده است.",
                    reasonEn = "An identical memory entry already exists."
                )
            }
            val existingTokens = tokenize(existing.content)
            val intersection = candidateTokens.intersect(existingTokens).size
            val union = candidateTokens.union(existingTokens).size
            val jaccard = if (union == 0) 0f else intersection.toFloat() / union.toFloat()
            if (jaccard >= 0.45f) {
                MemoryConflictWarning(
                    existingItem = existing,
                    similarityScore = jaccard,
                    reasonFa = "این مورد با یک حافظه ثبت‌شده قبلی هم‌پوشانی یا تعارض احتمالی دارد؛ می‌توانید مورد قبلی را ویرایش یا جایگزین کنید.",
                    reasonEn = "This entry overlaps or may conflict with an existing memory; consider editing or replacing it."
                )
            } else {
                null
            }
        }.sortedByDescending { it.similarityScore }
    }

    private fun persist(userId: String, bundle: UserPersonalProfileBundle) {
        val file = profileFileForUser(userId)
        file.parentFile?.mkdirs()
        file.writeText(bundle.toJson().toString(2))
        loadedUserId = userId
        _bundle.value = bundle
    }

    companion object {
        private val secretPatterns = listOf(
            Regex("""AIza[0-9A-Za-z_\-]{20,}"""),
            Regex("""sk-[0-9A-Za-z]{20,}"""),
            Regex("""ya29\.[0-9A-Za-z_\-]{20,}"""),
            Regex("""(?i)(api[_\s-]?key|access[_\s-]?token|refresh[_\s-]?token|password|bearer)\s*[:=]\s*\S{8,}""")
        )

        fun containsPotentialSecret(text: String): Boolean =
            secretPatterns.any { it.containsMatchIn(text) }

        private fun normalizeForCompare(text: String): String = text
            .lowercase()
            .replace('ي', 'ی')
            .replace('ك', 'ک')
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        private fun tokenize(text: String): Set<String> = normalizeForCompare(text)
            .split(" ")
            .filter { it.length >= 2 }
            .toSet()
    }
}
