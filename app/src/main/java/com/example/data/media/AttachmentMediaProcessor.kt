package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import com.example.domain.model.AttachmentUploadState
import com.example.domain.model.ChatAttachmentMeta
import com.example.domain.model.Modality
import com.example.domain.model.ModelSpec
import com.example.domain.model.StagedAttachment
import com.google.firebase.Firebase
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.storage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface PreparedInlinePart {
    data class TextSnippet(val fileName: String, val content: String) : PreparedInlinePart
    data class BinaryInline(
        val fileName: String,
        val mimeType: String,
        val bytes: ByteArray
    ) : PreparedInlinePart
}

data class CloudUploadOutcome(
    val storagePath: String?,
    val downloadUrl: String?,
    val storageUnavailableReason: String? = null
)

class AttachmentMediaProcessor(private val context: Context) {

    private val stagedCacheDir: File
        get() = File(context.cacheDir, STAGED_CACHE_DIR_NAME).apply { mkdirs() }

    /**
     * Inspects metadata via ContentResolver WITHOUT loading file bytes into RAM.
     * Validates MIME type, model modality support, and Gemini's 20 MB inline limit.
     * For valid attachments, streams a bounded local copy into app-private cache while the
     * Photo Picker / SAF temporary URI read grant is active so later sends never lose access.
     */
    suspend fun inspectUri(uri: Uri, activeModel: ModelSpec): StagedAttachment =
        withContext(Dispatchers.IO) {
            pruneStaleCacheFiles()

            var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "attachment"
            var sizeBytes = -1L

            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val localFile = File(uri.path!!)
                if (localFile.exists() && localFile.isFile) {
                    if (localFile.name.isNotBlank()) displayName = localFile.name
                    sizeBytes = localFile.length()
                }
            } else {
                runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) {
                                cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                            }
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                sizeBytes = cursor.getLong(sizeIdx)
                            }
                        }
                    }
                }

                if (sizeBytes < 0L) {
                    sizeBytes = runCatching {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                            afd.length
                        } ?: -1L
                    }.getOrDefault(-1L)
                }
            }

            val resolvedMime = resolveMimeType(
                rawMime = if (uri.scheme == "file") null else runCatching { context.contentResolver.getType(uri) }.getOrNull(),
                fileName = displayName
            )
            val modality = mapMimeToModality(resolvedMime)
            val id = UUID.randomUUID().toString().replace("-", "").take(16)

            val (initialState, initialErrorReason) = validateAttachment(
                mimeType = resolvedMime,
                sizeBytes = sizeBytes,
                modality = modality,
                activeModel = activeModel
            )

            var finalUriString = uri.toString()
            var finalSizeBytes = sizeBytes
            var finalState = initialState
            var finalErrorReason = initialErrorReason

            if (initialState == AttachmentUploadState.READY_INLINE) {
                val maxCopyCap = if (isSupportedImageMime(resolvedMime)) {
                    MAX_CLOUD_STORAGE_BYTES
                } else {
                    MAX_INLINE_BYTES
                }
                val cachedOutcome = runCatching {
                    copyUriToStagedCache(
                        uri = uri,
                        attachmentId = id,
                        displayName = displayName,
                        preferredMime = resolvedMime,
                        maxBytes = maxCopyCap
                    )
                }
                cachedOutcome.onSuccess { (cachedFile, copiedBytes) ->
                    finalUriString = Uri.fromFile(cachedFile).toString()
                    if (copiedBytes > 0L) {
                        finalSizeBytes = copiedBytes
                    }
                }.onFailure { err ->
                    if (err is FileTooLargeException) {
                        finalState = AttachmentUploadState.TOO_LARGE_FOR_INLINE
                        finalErrorReason = err.message
                    } else {
                        // Keep original URI so prepareInlinePart can still attempt resilient open
                        Log.w(TAG, "Unable to pre-cache picked URI ($uri): ${err.message}")
                    }
                }
            }

            val meta = ChatAttachmentMeta(
                id = id,
                displayName = displayName.take(120),
                mimeType = resolvedMime,
                sizeBytes = finalSizeBytes.coerceAtLeast(0L),
                modality = modality ?: Modality.DOCUMENT
            )

            StagedAttachment(
                meta = meta,
                localUri = finalUriString,
                uploadState = finalState,
                errorReason = finalErrorReason
            )
        }

    fun revalidateForModel(staged: StagedAttachment, activeModel: ModelSpec): StagedAttachment {
        val modality = mapMimeToModality(staged.meta.mimeType)
        val (state, reason) = validateAttachment(
            mimeType = staged.meta.mimeType,
            sizeBytes = staged.meta.sizeBytes,
            modality = modality,
            activeModel = activeModel
        )
        return staged.copy(uploadState = state, errorReason = reason)
    }

    /**
     * Deletes a staged file ONLY if it resides inside this processor's app-private staged cache directory.
     */
    fun deleteStagedCacheFile(localUri: String) {
        runCatching {
            val uri = Uri.parse(localUri)
            if (uri.scheme != "file" || uri.path.isNullOrBlank()) return
            val target = File(uri.path!!).canonicalFile
            val cacheRoot = stagedCacheDir.canonicalFile
            if (target.parentFile == cacheRoot && target.exists()) {
                target.delete()
            }
        }
    }

    /**
     * Memory-safe bounded loader for inline Gemini API parts.
     * - Images: bounds-first downsampling (inJustDecodeBounds + inSampleSize) to <= 2048px.
     * - Text files: bounded UTF-8 read up to 512 KB.
     * - PDF / Audio / Video: strict streaming byte cap refusing to allocate > remainingBudgetBytes.
     */
    suspend fun prepareInlinePart(
        staged: StagedAttachment,
        remainingBudgetBytes: Long
    ): Result<PreparedInlinePart> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(staged.localUri)
            val mime = staged.meta.mimeType
            val cap = minOf(MAX_INLINE_BYTES, remainingBudgetBytes).coerceAtLeast(0L)

            when {
                isTextMime(mime) -> {
                    val textBytes = readBoundedBytes(uri, minOf(MAX_TEXT_FILE_BYTES, cap), mime)
                    val text = textBytes.toString(Charsets.UTF_8)
                    PreparedInlinePart.TextSnippet(staged.meta.displayName, text)
                }

                isSupportedImageMime(mime) -> {
                    val (bytes, encodedMime) = decodeAndCompressImageMemorySafe(uri, mime, cap)
                    PreparedInlinePart.BinaryInline(
                        fileName = staged.meta.displayName,
                        mimeType = encodedMime,
                        bytes = bytes
                    )
                }

                else -> {
                    if (staged.meta.sizeBytes > cap) {
                        throw FileTooLargeException(
                            "${staged.meta.displayName} exceeds the 19 MB inline payload cap."
                        )
                    }
                    val bytes = readBoundedBytes(uri, cap, mime)
                    PreparedInlinePart.BinaryInline(
                        fileName = staged.meta.displayName,
                        mimeType = mime,
                        bytes = bytes
                    )
                }
            }
        }
    }

    /**
     * Streams attachment directly from ContentResolver or cached file URI to Firebase Storage
     * without loading the file into RAM. Degrades gracefully if Firebase Storage
     * has not been enabled yet in the Firebase Console.
     */
    suspend fun uploadToFirebaseStorage(
        uid: String,
        conversationId: String,
        staged: StagedAttachment,
        onProgress: (Float) -> Unit
    ): CloudUploadOutcome = withContext(Dispatchers.IO) {
        val uri = Uri.parse(staged.localUri)
        val safeName = staged.meta.displayName
            .replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            .take(64)
        val storagePath = "users/$uid/chat_attachments/$conversationId/${staged.meta.id}_$safeName"
        try {
            val ref = Firebase.storage.reference.child(storagePath)
            val task = ref.putFile(uri)
            task.addOnProgressListener { snap ->
                if (snap.totalByteCount > 0L) {
                    val pct = (snap.bytesTransferred.toFloat() / snap.totalByteCount.toFloat())
                        .coerceIn(0f, 1f)
                    onProgress(pct)
                }
            }
            task.await()
            val url = ref.downloadUrl.await().toString()
            onProgress(1f)
            CloudUploadOutcome(storagePath = storagePath, downloadUrl = url)
        } catch (e: StorageException) {
            Log.w(TAG, "Firebase Storage upload skipped/failed (${e.errorCode}): ${e.message}")
            CloudUploadOutcome(
                storagePath = null,
                downloadUrl = null,
                storageUnavailableReason = e.message ?: "Firebase Storage unavailable"
            )
        } catch (e: Exception) {
            Log.w(TAG, "Firebase Storage upload error: ${e.message}")
            CloudUploadOutcome(
                storagePath = null,
                downloadUrl = null,
                storageUnavailableReason = e.message ?: "Storage upload failed"
            )
        }
    }

    private fun copyUriToStagedCache(
        uri: Uri,
        attachmentId: String,
        displayName: String,
        preferredMime: String,
        maxBytes: Long
    ): Pair<File, Long> {
        val safeName = displayName
            .replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            .take(48)
            .ifBlank { "attachment" }
        val targetFile = File(stagedCacheDir, "${attachmentId}_$safeName")
        var copied = 0L
        try {
            openResilientInputStream(uri, preferredMime).use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        copied += read
                        if (copied > maxBytes) {
                            throw FileTooLargeException(
                                "File exceeds safety limit (${maxBytes / (1024 * 1024)} MB)."
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            if (copied == 0L) {
                targetFile.delete()
                throw IOException("Selected file is empty.")
            }
            return targetFile to copied
        } catch (t: Throwable) {
            targetFile.delete()
            throw t
        }
    }

    private fun pruneStaleCacheFiles() {
        runCatching {
            val cutoff = System.currentTimeMillis() - CACHE_TTL_MS
            stagedCacheDir.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        }
    }

    private fun openResilientInputStream(uri: Uri, preferredMime: String? = null): InputStream {
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            val file = File(uri.path!!)
            if (file.exists() && file.canRead()) {
                return FileInputStream(file)
            }
            throw IOException("Cached media file is no longer available.")
        }

        val resolver = context.contentResolver
        var lastError: Throwable? = null

        // 1. Standard ContentResolver input stream
        runCatching { resolver.openInputStream(uri) }
            .onSuccess { if (it != null) return it }
            .onFailure { lastError = it }

        // 2. Typed asset file descriptor (handles Android Photo Picker / OEM virtualized media)
        runCatching {
            resolver.openTypedAssetFileDescriptor(uri, preferredMime ?: "*/*", null)?.createInputStream()
        }.onSuccess { if (it != null) return it }
            .onFailure { lastError = it }

        // 3. Generic asset file descriptor
        runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.createInputStream()
        }.onSuccess { if (it != null) return it }
            .onFailure { lastError = it }

        // 4. ParcelFileDescriptor fallback
        runCatching {
            resolver.openFileDescriptor(uri, "r")?.let { pfd ->
                ParcelFileDescriptor.AutoCloseInputStream(pfd)
            }
        }.onSuccess { if (it != null) return it }
            .onFailure { lastError = it }

        throw IOException(
            "Unable to open media stream: ${lastError?.message ?: "ContentResolver returned null"}",
            lastError
        )
    }

    private fun decodeAndCompressImageMemorySafe(
        uri: Uri,
        mimeType: String,
        maxBytes: Long
    ): Pair<ByteArray, String> {
        val localFile = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            File(uri.path!!).takeIf { it.exists() && it.canRead() }
        } else {
            null
        }

        // Pass 1: Read image bounds WITHOUT allocating pixels.
        // Note: BitmapFactory.decodeStream/decodeFile ALWAYS returns null when inJustDecodeBounds = true.
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (localFile != null) {
            BitmapFactory.decodeFile(localFile.absolutePath, boundsOpts)
        } else {
            openResilientInputStream(uri, mimeType).use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
        }

        val sampleSize = computeInSampleSize(
            width = boundsOpts.outWidth,
            height = boundsOpts.outHeight,
            maxDimension = MAX_IMAGE_DIMENSION_PX
        )
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        // Pass 2: Decode downsampled bitmap via BitmapFactory, with ImageDecoder fallback for HEIC/HEIF
        var bitmap: Bitmap? = if (localFile != null) {
            BitmapFactory.decodeFile(localFile.absolutePath, decodeOpts)
        } else {
            openResilientInputStream(uri, mimeType).use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }

        if (bitmap == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            bitmap = runCatching {
                val source = if (localFile != null) {
                    ImageDecoder.createSource(localFile)
                } else {
                    ImageDecoder.createSource(context.contentResolver, uri)
                }
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val srcW = info.size.width
                    val srcH = info.size.height
                    val longest = maxOf(srcW, srcH)
                    if (longest > MAX_IMAGE_DIMENSION_PX && srcW > 0 && srcH > 0) {
                        val scale = MAX_IMAGE_DIMENSION_PX.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (srcW * scale).toInt().coerceAtLeast(1),
                            (srcH * scale).toInt().coerceAtLeast(1)
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.onFailure { err ->
                Log.w(TAG, "ImageDecoder fallback failed: ${err.message}")
            }.getOrNull()
        }

        // Fallback: if decoding failed on an already-native Gemini image format under the inline cap, send raw bytes directly
        if (bitmap == null) {
            val nativeMime = when (mimeType.lowercase()) {
                "image/jpg", "image/jpeg" -> "image/jpeg"
                "image/png" -> "image/png"
                "image/webp" -> "image/webp"
                else -> null
            }
            if (nativeMime != null) {
                val rawBytes = readBoundedBytes(uri, maxBytes, nativeMime)
                if (rawBytes.isNotEmpty()) {
                    return rawBytes to nativeMime
                }
            }
            throw IOException("Unable to decode image ($mimeType).")
        }

        try {
            val out = ByteArrayOutputStream()
            val keepPng = mimeType == "image/png" && bitmap.width * bitmap.height <= 1_000_000
            var actualMime = if (keepPng) "image/png" else "image/jpeg"
            val initialFormat = if (keepPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG

            var quality = 88
            bitmap.compress(initialFormat, quality, out)
            while (out.size() > maxBytes && quality > 45) {
                out.reset()
                quality -= 15
                actualMime = "image/jpeg"
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
            if (out.size() > maxBytes) {
                throw FileTooLargeException("Compressed image still exceeds inline payload limit.")
            }
            return out.toByteArray() to actualMime
        } finally {
            bitmap.recycle()
        }
    }

    private fun readBoundedBytes(uri: Uri, maxBytes: Long, preferredMime: String? = null): ByteArray {
        openResilientInputStream(uri, preferredMime).use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw FileTooLargeException(
                        "File exceeds inline memory-safe limit (${maxBytes / (1024 * 1024)} MB)."
                    )
                }
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    companion object {
        private const val TAG = "AttachmentProcessor"
        private const val STAGED_CACHE_DIR_NAME = "staged_attachments"
        private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        const val MAX_INLINE_BYTES: Long = 19L * 1024L * 1024L
        const val MAX_TOTAL_REQUEST_BYTES: Long = 19L * 1024L * 1024L
        const val MAX_TEXT_FILE_BYTES: Long = 512L * 1024L
        const val MAX_CLOUD_STORAGE_BYTES: Long = 50L * 1024L * 1024L
        private const val MAX_IMAGE_DIMENSION_PX: Int = 2048

        fun resolveMimeType(rawMime: String?, fileName: String): String {
            val cleanedRaw = rawMime?.lowercase()?.substringBefore(';')?.trim()
            if (!cleanedRaw.isNullOrBlank() && cleanedRaw != "application/octet-stream") {
                return if (cleanedRaw == "image/jpg") "image/jpeg" else cleanedRaw
            }
            return when (fileName.substringAfterLast('.', "").lowercase()) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "heic" -> "image/heic"
                "heif" -> "image/heif"
                "pdf" -> "application/pdf"
                "txt", "log" -> "text/plain"
                "md", "markdown" -> "text/markdown"
                "json" -> "application/json"
                "csv" -> "text/csv"
                "kt", "java", "py", "js", "ts", "xml", "html", "css", "yaml", "yml" -> "text/plain"
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "aac" -> "audio/aac"
                "m4a" -> "audio/mp4"
                "ogg" -> "audio/ogg"
                "flac" -> "audio/flac"
                "mp4" -> "video/mp4"
                "webm" -> "video/webm"
                "mov" -> "video/quicktime"
                else -> cleanedRaw ?: "application/octet-stream"
            }
        }

        fun mapMimeToModality(mimeType: String): Modality? {
            val m = mimeType.lowercase()
            return when {
                isSupportedImageMime(m) -> Modality.IMAGE
                m == "application/pdf" -> Modality.DOCUMENT
                isTextMime(m) -> Modality.TEXT
                m.startsWith("audio/") -> Modality.AUDIO
                m.startsWith("video/") -> Modality.VIDEO
                else -> null
            }
        }

        fun isSupportedImageMime(mime: String): Boolean {
            val m = mime.lowercase()
            return m == "image/jpeg" ||
                m == "image/jpg" ||
                m == "image/png" ||
                m == "image/webp" ||
                m == "image/heic" ||
                m == "image/heif"
        }

        fun isTextMime(mime: String): Boolean =
            mime.startsWith("text/") || mime == "application/json" || mime == "application/xml"

        fun validateAttachment(
            mimeType: String,
            sizeBytes: Long,
            modality: Modality?,
            activeModel: ModelSpec
        ): Pair<AttachmentUploadState, String?> {
            if (modality == null) {
                return AttachmentUploadState.UNSUPPORTED_MEDIA to "Unsupported file type: $mimeType"
            }
            if (modality !in activeModel.inputModalities) {
                return AttachmentUploadState.UNSUPPORTED_MEDIA to
                    "${activeModel.displayNameEn} does not support ${modality.name} inputs."
            }
            // Images can be safely downsampled even if raw camera JPEG is slightly larger;
            // non-image binary files > 19 MB cannot be sent inline via Gemini Developer API.
            if (!isSupportedImageMime(mimeType) && sizeBytes > MAX_INLINE_BYTES) {
                return AttachmentUploadState.TOO_LARGE_FOR_INLINE to
                    "File size (${formatFileSize(sizeBytes)}) exceeds Gemini inline 20 MB limit. Large files require Firebase Storage + Vertex AI File API."
            }
            if (isSupportedImageMime(mimeType) && sizeBytes > MAX_CLOUD_STORAGE_BYTES) {
                return AttachmentUploadState.TOO_LARGE_FOR_INLINE to
                    "Image exceeds 50 MB safety limit."
            }
            return AttachmentUploadState.READY_INLINE to null
        }

        fun computeInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
            if (width <= 0 || height <= 0) return 1
            var sampleSize = 1
            var maxSide = maxOf(width, height)
            while (maxSide > maxDimension) {
                sampleSize *= 2
                maxSide /= 2
            }
            return sampleSize
        }

        fun formatFileSize(bytes: Long): String = when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
            else -> "${"%.2f".format(bytes / (1024.0 * 1024.0))} MB"
        }
    }
}

class FileTooLargeException(message: String) : IOException(message)
