package com.example.data.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class GeneratedImageRecord(
    val id: String,
    val userId: String,
    val prompt: String,
    val modelId: String,
    val aspectRatio: String,
    val resolution: String,
    val width: Int,
    val height: Int,
    val fileName: String,
    val localFilePath: String,
    val sizeBytes: Long,
    val isEdit: Boolean,
    val conversationId: String?,
    val createdAtMillis: Long
)

/**
 * User-isolated local gallery for generated and edited images.
 * Stores PNG files under filesDir/user_data/<uid>/generated_images/ so they are:
 * - strictly isolated per Google account UID
 * - preserved across app restarts
 * - automatically included in encrypted Backup & Restore
 * - shareable via FileProvider and saveable to any folder via SAF CreateDocument
 */
class GeneratedMediaGalleryRepository(private val context: Context) {

    private val _records = MutableStateFlow<List<GeneratedImageRecord>>(emptyList())
    val records: StateFlow<List<GeneratedImageRecord>> = _records.asStateFlow()

    fun userImagesDir(userId: String): File {
        val safeUid = sanitizeUid(userId)
        return File(context.filesDir, "user_data/$safeUid/generated_images").apply { mkdirs() }
    }

    private fun indexFile(userId: String): File {
        val safeUid = sanitizeUid(userId)
        val dir = File(context.filesDir, "user_data/$safeUid").apply { mkdirs() }
        return File(dir, "generated_gallery.json")
    }

    fun clearMemoryCache() {
        _records.value = emptyList()
    }

    suspend fun loadForUser(userId: String): List<GeneratedImageRecord> = withContext(Dispatchers.IO) {
        val file = indexFile(userId)
        if (!file.exists()) {
            _records.value = emptyList()
            return@withContext emptyList()
        }
        val list = runCatching {
            val arr = JSONArray(file.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val path = obj.optString("localFilePath", "")
                    if (path.isNotBlank() && File(path).exists()) {
                        add(
                            GeneratedImageRecord(
                                id = obj.optString("id", "img_$i"),
                                userId = userId,
                                prompt = obj.optString("prompt", ""),
                                modelId = obj.optString("modelId", ""),
                                aspectRatio = obj.optString("aspectRatio", "1:1"),
                                resolution = obj.optString("resolution", "1K"),
                                width = obj.optInt("width", 0),
                                height = obj.optInt("height", 0),
                                fileName = obj.optString("fileName", "generated.png"),
                                localFilePath = path,
                                sizeBytes = obj.optLong("sizeBytes", File(path).length()),
                                isEdit = obj.optBoolean("isEdit", false),
                                conversationId = obj.optString("conversationId", "").ifBlank { null },
                                createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }.sortedByDescending { it.createdAtMillis }
        }.getOrDefault(emptyList())
        _records.value = list
        list
    }

    suspend fun saveGeneratedImage(
        userId: String,
        output: GeneratedImageOutput,
        prompt: String,
        isEdit: Boolean,
        conversationId: String?
    ): GeneratedImageRecord = withContext(Dispatchers.IO) {
        val id = "img_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val fileName = "${id}.png"
        val destFile = File(userImagesDir(userId), fileName)
        destFile.writeBytes(output.pngBytes)

        val record = GeneratedImageRecord(
            id = id,
            userId = userId,
            prompt = prompt.trim().take(1000),
            modelId = output.modelId,
            aspectRatio = output.aspectRatioLabel,
            resolution = output.resolutionLabel,
            width = output.width,
            height = output.height,
            fileName = fileName,
            localFilePath = destFile.absolutePath,
            sizeBytes = destFile.length(),
            isEdit = isEdit,
            conversationId = conversationId,
            createdAtMillis = System.currentTimeMillis()
        )
        val current = loadForUser(userId).toMutableList()
        current.add(0, record)
        persistIndex(userId, current)
        _records.value = current
        record
    }

    suspend fun deleteRecord(userId: String, recordId: String) = withContext(Dispatchers.IO) {
        val current = loadForUser(userId)
        val target = current.firstOrNull { it.id == recordId }
        if (target != null) {
            runCatching { File(target.localFilePath).delete() }
        }
        val remaining = current.filterNot { it.id == recordId }
        persistIndex(userId, remaining)
        _records.value = remaining
    }

    suspend fun exportImageToUri(localFilePath: String, targetUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val src = File(localFilePath)
                require(src.exists()) { "Image file no longer exists on device." }
                context.contentResolver.openOutputStream(targetUri)?.use { out ->
                    src.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("Unable to open destination file stream.")
                Unit
            }
        }

    fun buildShareImageIntent(localFilePath: String, chooserTitle: String): Intent {
        val file = File(localFilePath)
        require(file.exists()) { "Image file does not exist." }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle)
    }

    private fun persistIndex(userId: String, records: List<GeneratedImageRecord>) {
        val arr = JSONArray()
        records.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("id", rec.id)
                    put("userId", rec.userId)
                    put("prompt", rec.prompt)
                    put("modelId", rec.modelId)
                    put("aspectRatio", rec.aspectRatio)
                    put("resolution", rec.resolution)
                    put("width", rec.width)
                    put("height", rec.height)
                    put("fileName", rec.fileName)
                    put("localFilePath", rec.localFilePath)
                    put("sizeBytes", rec.sizeBytes)
                    put("isEdit", rec.isEdit)
                    if (!rec.conversationId.isNullOrBlank()) put("conversationId", rec.conversationId)
                    put("createdAtMillis", rec.createdAtMillis)
                }
            )
        }
        indexFile(userId).writeText(arr.toString(2))
    }

    companion object {
        fun sanitizeUid(uid: String): String =
            uid.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "anonymous" }.take(96)
    }
}
