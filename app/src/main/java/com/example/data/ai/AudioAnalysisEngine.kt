package com.example.data.ai

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.data.telemetry.ApiUsageMonitor
import com.example.domain.contract.ClientQuotaGuard
import com.example.domain.contract.QuotaDecision
import com.example.domain.model.AudioAnalysisTask
import com.example.domain.model.SelectedAudioFile
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/**
 * Real multimodal Audio Studio analysis engine backed by Firebase AI Logic (`gemini-3.8-flash` / `gemini-4-hydrogen` / `gemini-3.5-flash-lite`).
 *
 * Audio Studio (inline `generateContent`) strictly accepts: WAV, MP3, AAC, FLAC, and M4A.
 * `audio/ogg` is intentionally excluded from Audio Studio inline processing (without a verified
 * transcoder) and remains documented separately for Gemini Live's independent streaming path.
 *
 * Inline size safety: raw files are capped at 13 MB (~17.33 MB Base64), leaving generous headroom
 * for the prompt and JSON envelope under Firebase AI Logic's 20 MB total inline request ceiling.
 * Larger-file Cloud Storage (`FileDataPart`) fallback is disabled unless Firebase Storage and
 * deployed `storage.rules` are verified active.
 */
class AudioAnalysisEngine(
    private val context: Context,
    private val quotaGuard: ClientQuotaGuard,
    private val usageMonitor: ApiUsageMonitor? = null
) {

    private val stagedAudioDir: File
        get() = File(context.cacheDir, "staged_audio").apply { mkdirs() }

    suspend fun inspectSelectedAudio(uri: Uri): Result<SelectedAudioFile> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: "audio_clip"
            var size = -1L
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val localFile = File(uri.path!!)
                if (localFile.exists() && localFile.isFile) {
                    name = localFile.name
                    size = localFile.length()
                }
            } else {
                runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                        }
                    }
                }
            }
            val rawMime = if (uri.scheme == "file") "" else runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
            if (isOggAudio(rawMime, name)) {
                error(
                    "OGG (audio/ogg) is not enabled in Audio Studio inline analysis. " +
                        "Please convert to WAV, MP3, AAC, FLAC, or M4A. " +
                        "(OGG handling is separate on Gemini Live endpoints.)"
                )
            }
            val normalizedMime = normalizeAudioMimeType(rawMime, name)
            require(normalizedMime in SUPPORTED_AUDIO_MIMES) {
                "Unsupported audio format (${rawMime.ifBlank { name }}). Supported in Audio Studio: WAV, MP3, AAC, FLAC, M4A."
            }
            if (size > 0L && !isWithinInlineRequestLimit(size)) {
                val rawMb = String.format(java.util.Locale.US, "%.1f", size / (1024.0 * 1024.0))
                val totalMb = String.format(java.util.Locale.US, "%.1f", estimateTotalInlineRequestBytes(size) / (1024.0 * 1024.0))
                error(
                    "Audio file ($rawMb MB raw, ~$totalMb MB with Base64 + JSON overhead) exceeds the 13 MB raw / 20 MB total inline request limit. " +
                        "Please trim or compress the clip (Cloud Storage fallback is disabled until Firebase Storage rules are deployed)."
                )
            }

            var finalUriString = uri.toString()
            var finalSize = size
            val safeName = name.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").take(48).ifBlank { "audio_clip" }
            val cachedFile = File(stagedAudioDir, "${UUID.randomUUID().toString().take(12)}_$safeName")
            val copiedResult = runCatching {
                var total = 0L
                openResilientAudioStream(uri, normalizedMime).use { input ->
                    FileOutputStream(cachedFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (!isWithinInlineRequestLimit(total)) {
                                error("Audio file exceeds the 13 MB raw / 20 MB total inline request limit.")
                            }
                            output.write(buf, 0, read)
                        }
                        output.flush()
                    }
                }
                if (total == 0L) error("Selected audio file is empty.")
                total
            }
            copiedResult.onSuccess { copied ->
                finalUriString = Uri.fromFile(cachedFile).toString()
                finalSize = copied
            }.onFailure { err ->
                cachedFile.delete()
                if (err is IllegalStateException && err.message?.contains("13 MB") == true) {
                    throw err
                }
            }

            SelectedAudioFile(
                uriString = finalUriString,
                displayName = name,
                mimeType = normalizedMime,
                sizeBytes = finalSize.coerceAtLeast(0L)
            )
        }
    }

    fun analyzeAudioStream(
        audioFile: SelectedAudioFile,
        modelId: String,
        task: AudioAnalysisTask,
        userQuestion: String = "",
        targetLanguageLabel: String = "English",
        preferPersianOutput: Boolean = true
    ): Flow<String> = flow {
        val decision = quotaGuard.tryAcquire()
        if (decision is QuotaDecision.Throttled) {
            throw IllegalStateException("Client rate limit reached. Please wait ${decision.retryAfterMs / 1000}s and retry.")
        }

        val prompt = buildPromptForTask(
            task = task,
            userQuestion = userQuestion,
            targetLanguageLabel = targetLanguageLabel,
            preferPersianOutput = preferPersianOutput
        )
        val audioBytes = readAudioBytesBounded(Uri.parse(audioFile.uriString), prompt)
        if (!isWithinInlineRequestLimit(audioBytes.size.toLong(), prompt)) {
            throw IllegalStateException(
                formatPayloadTooLargeMessage(
                    rawBytes = audioBytes.size.toLong(),
                    promptText = prompt,
                    preferPersian = preferPersianOutput
                )
            )
        }

        val config = generationConfig {
            temperature = if (task.jsonOutput) 0.2f else 0.4f
            maxOutputTokens = 16384
            if (task.jsonOutput) {
                responseMimeType = "application/json"
            }
            when {
                modelId.contains("gemini-3.5-flash-lite") -> {
                    thinkingConfig = thinkingConfig {
                        thinkingLevel = ThinkingLevel.MINIMAL
                    }
                }
                modelId.contains("gemini-3.8") || modelId.contains("gemini-4") -> {
                    thinkingConfig = thinkingConfig {
                        thinkingLevel = ThinkingLevel.LOW
                    }
                }
            }
        }

        val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelId,
            generationConfig = config
        )

        val requestContent = content {
            part(InlineDataPart(audioBytes, audioFile.mimeType))
            text(prompt)
        }

        val accumulated = StringBuilder()
        var reportedPrompt: Int? = null
        var reportedOutput: Int? = null
        var reportedTotal: Int? = null
        usageMonitor?.recordRequest(modelId = modelId, usedGoogleSearch = false)
        try {
            model.generateContentStream(requestContent).collect { chunk ->
                chunk.usageMetadata?.let { meta ->
                    if (meta.promptTokenCount > 0) reportedPrompt = meta.promptTokenCount
                    meta.candidatesTokenCount?.takeIf { it > 0 }?.let { reportedOutput = it }
                    if (meta.totalTokenCount > 0) reportedTotal = meta.totalTokenCount
                }
                val piece = chunk.text
                if (!piece.isNullOrEmpty()) {
                    accumulated.append(piece)
                    emit(accumulated.toString())
                }
            }
            usageMonitor?.recordReportedTokens(reportedPrompt, reportedOutput, reportedTotal)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val classified = GeminiErrorClassifier.classify(t, modelId, emptyList(), usedGoogleSearch = false)
            usageMonitor?.recordError(classified.category, classified.technicalDetail)
            throw IllegalStateException(
                formatUserFriendlyAnalysisError(
                    throwable = t,
                    modelId = modelId,
                    preferPersian = preferPersianOutput
                ),
                t
            )
        }
        if (accumulated.isEmpty()) {
            error("Model returned an empty response for this audio file.")
        }
    }.flowOn(Dispatchers.IO)

    private fun openResilientAudioStream(uri: Uri, preferredMime: String? = null): InputStream {
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            val file = File(uri.path!!)
            if (file.exists() && file.canRead()) {
                return FileInputStream(file)
            }
            throw IOException("Cached audio file is no longer available.")
        }
        val resolver = context.contentResolver
        runCatching { resolver.openInputStream(uri) }.getOrNull()?.let { return it }
        runCatching { resolver.openTypedAssetFileDescriptor(uri, preferredMime ?: "audio/*", null)?.createInputStream() }
            .getOrNull()?.let { return it }
        runCatching { resolver.openAssetFileDescriptor(uri, "r")?.createInputStream() }
            .getOrNull()?.let { return it }
        runCatching { resolver.openFileDescriptor(uri, "r")?.let { ParcelFileDescriptor.AutoCloseInputStream(it) } }
            .getOrNull()?.let { return it }
        throw IOException("Unable to open selected audio file.")
    }

    private fun readAudioBytesBounded(uri: Uri, promptText: String = ""): ByteArray {
        openResilientAudioStream(uri).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (!isWithinInlineRequestLimit(total, promptText)) {
                    error("Audio file exceeds the 13 MB raw limit (~17.3 MB Base64 + JSON/prompt, under Firebase AI Logic's 20 MB total inline request ceiling).")
                }
                out.write(buf, 0, read)
            }
            if (total == 0L) error("Selected audio file is empty.")
            return out.toByteArray()
        }
    }

    companion object {
        /** Official Firebase AI Logic inline request ceiling (20 MB total including Base64, prompt & JSON). */
        const val MAX_INLINE_REQUEST_BYTES: Long = 20L * 1024L * 1024L

        /** Reserved structural overhead for JSON request envelope, metadata, and HTTP framing (512 KB). */
        const val JSON_ENVELOPE_OVERHEAD_BYTES: Long = 512L * 1024L

        /** Conservative raw file cap: 13 MB raw -> ~17.33 MB Base64 + prompt + JSON < 20 MB ceiling. */
        const val MAX_INLINE_AUDIO_BYTES: Long = 13L * 1024L * 1024L

        fun estimateBase64EncodedBytes(rawBytes: Long): Long {
            if (rawBytes <= 0L) return 0L
            return ((rawBytes + 2L) / 3L) * 4L
        }

        fun estimateTotalInlineRequestBytes(rawAudioBytes: Long, promptText: String = ""): Long {
            if (rawAudioBytes <= 0L) return 0L
            val base64Bytes = estimateBase64EncodedBytes(rawAudioBytes)
            val promptBytes = promptText.toByteArray(Charsets.UTF_8).size.toLong()
            return base64Bytes + promptBytes + JSON_ENVELOPE_OVERHEAD_BYTES
        }

        fun isWithinInlineRequestLimit(rawAudioBytes: Long, promptText: String = ""): Boolean {
            if (rawAudioBytes <= 0L) return false
            if (rawAudioBytes > MAX_INLINE_AUDIO_BYTES) return false
            return estimateTotalInlineRequestBytes(rawAudioBytes, promptText) <= MAX_INLINE_REQUEST_BYTES
        }

        /**
         * Converts raw SDK/HTTP exceptions (especially HTTP 413 Payload Too Large) into clear user messages.
         */
        fun formatUserFriendlyAnalysisError(
            throwable: Throwable,
            modelId: String,
            preferPersian: Boolean
        ): String {
            val classified = GeminiErrorClassifier.classify(
                throwable = throwable,
                activeModelId = modelId,
                availableFallbackModelIds = listOf("gemini-3.8-flash", "gemini-4-hydrogen", "gemini-3.5-flash-lite")
            )
            return when (classified.category) {
                com.example.domain.model.GeminiErrorCategory.FILE_TOO_LARGE -> {
                    if (preferPersian) {
                        "حجم نهایی درخواست صوتی (پس از کدگذاری Base64 و سربار JSON) از سقف ۲۰ مگابایت سرور فراتر رفت (خطای HTTP 413). لطفاً فایلی کوچک‌تر از ۱۳ مگابایت انتخاب کنید یا فایل را به MP3/AAC فشرده نمایید. مسیر جایگزین Cloud Storage تا زمان استقرار قوانین امنیتی Storage غیرفعال است."
                    } else {
                        "The encoded audio request (including ~33% Base64 expansion and JSON overhead) exceeded the 20 MB server inline limit (HTTP 413). Please select a clip under 13 MB raw or compress it to MP3/AAC. Cloud Storage fallback remains disabled until Firebase Storage rules are deployed."
                    }
                }

                com.example.domain.model.GeminiErrorCategory.UNSUPPORTED_MEDIA -> {
                    if (preferPersian) {
                        "قالب این فایل صوتی در Audio Studio پشتیبانی نمی‌شود. قالب‌های مجاز: WAV، MP3، AAC، FLAC و M4A (قالب OGG در پردازش مستقیم Audio Studio غیرفعال است)."
                    } else {
                        "This audio format is not supported by Audio Studio inline processing. Supported formats: WAV, MP3, AAC, FLAC, M4A (OGG is excluded from inline Audio Studio)."
                    }
                }

                else -> classified.technicalDetail
            }
        }

        private fun formatPayloadTooLargeMessage(
            rawBytes: Long,
            promptText: String,
            preferPersian: Boolean
        ): String {
            val rawMb = String.format(java.util.Locale.US, "%.1f", rawBytes / (1024.0 * 1024.0))
            val totalMb = String.format(java.util.Locale.US, "%.1f", estimateTotalInlineRequestBytes(rawBytes, promptText) / (1024.0 * 1024.0))
            return if (preferPersian) {
                "حجم فایل ($rawMb مگابایت خام؛ حدود $totalMb مگابایت با Base64 و متن درخواست) از سقف مجاز ۱۳ مگابایت خام / ۲۰ مگابایت کل فراتر است. لطفاً فایل کوتاه‌تر یا فشرده‌تری انتخاب کنید."
            } else {
                "File size ($rawMb MB raw; ~$totalMb MB after Base64 + prompt/JSON) exceeds the 13 MB raw / 20 MB total inline cap. Please choose a shorter or compressed audio clip."
            }
        }

        /**
         * Confirmed Audio Studio inline (`generateContent`) MIME types ONLY.
         * Deliberately excludes `audio/ogg` (no verified client transcoder; OGG is separated on Gemini Live).
         */
        val SUPPORTED_AUDIO_MIMES: Set<String> = setOf(
            "audio/wav",
            "audio/x-wav",
            "audio/mpeg",
            "audio/mp3",
            "audio/mpga",
            "audio/aac",
            "audio/x-aac",
            "audio/flac",
            "audio/mp4",
            "audio/x-m4a",
            "audio/m4a"
        )

        fun isOggAudio(rawMime: String, fileName: String): Boolean {
            val lower = rawMime.lowercase().substringBefore(';').trim()
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return lower == "audio/ogg" || lower == "application/ogg" || ext == "ogg" || ext == "oga"
        }

        fun normalizeAudioMimeType(rawMime: String, fileName: String): String {
            val lower = rawMime.lowercase().substringBefore(';').trim()
            if (lower in SUPPORTED_AUDIO_MIMES) {
                return when (lower) {
                    "audio/x-wav" -> "audio/wav"
                    "audio/mp3", "audio/mpga" -> "audio/mpeg"
                    "audio/x-aac" -> "audio/aac"
                    "audio/x-m4a", "audio/m4a" -> "audio/mp4"
                    else -> lower
                }
            }
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "wav" -> "audio/wav"
                "mp3", "mpga" -> "audio/mpeg"
                "aac" -> "audio/aac"
                "flac" -> "audio/flac"
                "m4a", "mp4" -> "audio/mp4"
                else -> lower
            }
        }

        /**
         * Builds structured, accurate instructions for each of the 10 Audio Studio processing tasks.
         */
        fun buildPromptForTask(
            task: AudioAnalysisTask,
            userQuestion: String = "",
            targetLanguageLabel: String = "English",
            preferPersianOutput: Boolean = true
        ): String {
            val langInstruction = if (preferPersianOutput) {
                "Write headings and analytical commentary in clear Persian (فارسی), while preserving original spoken quotes accurately."
            } else {
                "Write headings and analytical commentary in clear English."
            }

            return when (task) {
                AudioAnalysisTask.TRANSCRIBE -> """
                    Provide an accurate verbatim speech-to-text transcription of this audio recording.
                    Preserve the original spoken language(s), punctuation, and natural paragraph breaks.
                    Do not invent any words not spoken in the audio.
                """.trimIndent()

                AudioAnalysisTask.SUMMARIZE -> """
                    Listen carefully to this audio and produce a concise, structured executive summary.
                    Include: (1) One-sentence overview, (2) Core summary (3-5 sentences), (3) Main conclusions or decisions.
                    $langInstruction
                """.trimIndent()

                AudioAnalysisTask.KEY_POINTS -> """
                    Extract the most important key points, facts, action items, and takeaways from this audio as a clean Markdown bullet list.
                    Group related points logically and keep each bullet concise and faithful to the audio.
                    $langInstruction
                """.trimIndent()

                AudioAnalysisTask.QA -> {
                    val q = userQuestion.trim().ifBlank { "What is the main topic and conclusion of this audio?" }
                    """
                        Answer the user's question strictly based on the attached audio recording.
                        If the audio does not contain enough evidence to answer, clearly state that.
                        Include approximate timestamps (MM:SS) where relevant.
                        $langInstruction

                        User Question: $q
                    """.trimIndent()
                }

                AudioAnalysisTask.SPEAKER_DIARIZATION -> """
                    Transcribe this audio with speaker diarization.
                    Label distinct speakers consistently (e.g., Speaker 1, Speaker 2, or identified names if spoken) with timestamps [MM:SS] at each speaker turn.
                    At the top, list the detected speakers and their brief role/tone.
                    $langInstruction
                """.trimIndent()

                AudioAnalysisTask.CONVERSATION_ANALYSIS -> """
                    Analyze this recorded conversation in depth.
                    Provide a Markdown report with sections:
                    1. Participants & Dynamics
                    2. Topics Covered
                    3. Tone, Sentiment & Engagement
                    4. Key Agreements, Disagreements & Open Questions
                    5. Action Items / Next Steps
                    $langInstruction
                """.trimIndent()

                AudioAnalysisTask.TIMESTAMPS -> """
                    Segment this audio into logical chapters/sections with accurate start and end timestamps in [MM:SS - MM:SS] format.
                    Present a Markdown table with columns: Timestamp | Section Title | Brief Summary.
                    $langInstruction
                """.trimIndent()

                AudioAnalysisTask.TRANSLATE -> """
                    Listen to the attached audio and translate the complete spoken content naturally and accurately into $targetLanguageLabel.
                    Preserve meaning, tone, and speaker turns. If helpful, group by short timestamped paragraphs.
                """.trimIndent()

                AudioAnalysisTask.STRUCTURED_JSON -> """
                    Return a strictly valid JSON object (no markdown fences) describing this audio with the exact schema:
                    {
                      "detectedLanguage": "BCP-47 or language name",
                      "summary": "concise summary",
                      "speakers": ["Speaker 1"],
                      "keyPoints": ["point 1"],
                      "segments": [
                        { "start": "00:00", "end": "00:15", "speaker": "Speaker 1", "text": "transcript segment" }
                      ]
                    }
                    Every segment must faithfully reflect the audio.
                """.trimIndent()

                AudioAnalysisTask.STRUCTURED_MARKDOWN -> """
                    Produce a publication-ready structured Markdown transcript document for this audio:
                    - Title & Detected Language
                    - Executive Summary
                    - Key Points
                    - Full Timestamped Transcript ([MM:SS] **Speaker**: text)
                    $langInstruction
                """.trimIndent()
            }
        }
    }
}
