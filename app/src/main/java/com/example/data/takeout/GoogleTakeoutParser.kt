package com.example.data.takeout

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Official Google Takeout Gemini Apps export parser.
 *
 * Supports official exports downloaded from https://takeout.google.com (My Activity -> Gemini Apps):
 * - Full Google Takeout `.zip` archives containing `MyActivity.json` and/or `MyActivity.html` + bundled attachments
 * - Standalone `MyActivity.json` or `MyActivity.html` files
 *
 * Security & durability guarantees:
 * - Zero cookies, zero scraping, zero unofficial web APIs.
 * - Strict Zip Slip canonical path containment for extracted attachments.
 * - Fault-tolerant per-entry parsing: malformed records are counted and reported without losing healthy chats.
 * - Deterministic SHA-256 conversation & turn fingerprints for duplicate prevention on re-import.
 * - Never modifies or deletes the original Takeout source file.
 */
object GoogleTakeoutParser {

    private const val MAX_ZIP_ENTRIES = 2_000
    private const val MAX_SINGLE_ENTRY_BYTES = 25L * 1024L * 1024L

    fun parseInputStream(
        inputStream: InputStream,
        sourceFileName: String,
        fallbackAccountEmail: String,
        attachmentsOutputDir: File
    ): TakeoutParseResult {
        val rawBytes = inputStream.readBytes()
        if (rawBytes.isEmpty()) {
            throw IllegalArgumentException("Selected Takeout file is empty.")
        }

        val lowerName = sourceFileName.lowercase(Locale.US)
        val isZipSignature = rawBytes.size >= 4 &&
            rawBytes[0] == 0x50.toByte() &&
            rawBytes[1] == 0x4B.toByte()

        return when {
            isZipSignature || lowerName.endsWith(".zip") -> parseTakeoutZip(
                zipBytes = rawBytes,
                sourceFileName = sourceFileName,
                fallbackAccountEmail = fallbackAccountEmail,
                attachmentsOutputDir = attachmentsOutputDir
            )

            lowerName.endsWith(".json") || rawBytes.decodeToString().trimStart().startsWith("[") ||
                rawBytes.decodeToString().trimStart().startsWith("{") -> {
                val rawText = rawBytes.decodeToString()
                parseMyActivityJson(
                    rawJson = rawText,
                    sourceFileName = sourceFileName,
                    accountEmail = detectEmailInText(rawText) ?: fallbackAccountEmail,
                    extractedMediaByName = emptyMap()
                )
            }

            lowerName.endsWith(".html") || lowerName.endsWith(".htm") ||
                rawBytes.decodeToString().contains("<html", ignoreCase = true) -> {
                val rawHtml = rawBytes.decodeToString()
                parseMyActivityHtml(
                    rawHtml = rawHtml,
                    sourceFileName = sourceFileName,
                    accountEmail = detectEmailInText(rawHtml) ?: fallbackAccountEmail,
                    extractedMediaByName = emptyMap()
                )
            }

            else -> throw IllegalArgumentException(
                "Unsupported file format. Please select an official Google Takeout .zip, MyActivity.json, or MyActivity.html file."
            )
        }
    }

    private fun parseTakeoutZip(
        zipBytes: ByteArray,
        sourceFileName: String,
        fallbackAccountEmail: String,
        attachmentsOutputDir: File
    ): TakeoutParseResult {
        attachmentsOutputDir.mkdirs()
        val canonicalRoot = attachmentsOutputDir.canonicalPath + File.separator

        val jsonEntries = mutableListOf<Pair<String, String>>()
        val htmlEntries = mutableListOf<Pair<String, String>>()
        val extractedMediaByName = LinkedHashMap<String, File>()
        val warnings = mutableListOf<String>()
        var detectedEmail: String? = null
        var entryCount = 0

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    warnings.add("Archive exceeded $MAX_ZIP_ENTRIES entries; remaining entries were skipped for safety.")
                    break
                }
                val name = entry.name
                if (!entry.isDirectory && !name.contains("..")) {
                    val lower = name.lowercase(Locale.US)
                    val isGeminiPath = lower.contains("gemini") || lower.contains("bard") ||
                        lower.endsWith("myactivity.json") || lower.endsWith("myactivity.html")

                    when {
                        lower.endsWith(".json") && isGeminiPath -> {
                            val content = readBoundedBytes(zis, MAX_SINGLE_ENTRY_BYTES).decodeToString()
                            if (detectedEmail == null) detectedEmail = detectEmailInText(content)
                            jsonEntries.add(name to content)
                        }

                        (lower.endsWith(".html") || lower.endsWith(".htm")) && isGeminiPath -> {
                            val content = readBoundedBytes(zis, MAX_SINGLE_ENTRY_BYTES).decodeToString()
                            if (detectedEmail == null) detectedEmail = detectEmailInText(content)
                            htmlEntries.add(name to content)
                        }

                        lower.endsWith("archive_browser.html") -> {
                            val content = readBoundedBytes(zis, 512L * 1024L).decodeToString()
                            if (detectedEmail == null) detectedEmail = detectEmailInText(content)
                        }

                        isGeminiPath && isAttachmentExtension(lower) -> {
                            val safeBaseName = File(name).name.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
                            if (safeBaseName.isNotBlank()) {
                                val target = File(attachmentsOutputDir, "tk_${System.currentTimeMillis()}_${extractedMediaByName.size}_$safeBaseName")
                                if (!target.canonicalPath.startsWith(canonicalRoot)) {
                                    throw SecurityException("Unsafe archive entry path detected: $name")
                                }
                                val fileBytes = readBoundedBytes(zis, MAX_SINGLE_ENTRY_BYTES)
                                target.writeBytes(fileBytes)
                                extractedMediaByName[File(name).name] = target
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val resolvedEmail = detectedEmail ?: fallbackAccountEmail

        // Prefer structured MyActivity.json when present; fall back to MyActivity.html
        if (jsonEntries.isNotEmpty()) {
            val allConvs = mutableListOf<ImportedGeminiConversation>()
            var malformed = 0
            val allWarnings = warnings.toMutableList()
            jsonEntries.forEach { (entryName, rawJson) ->
                val res = parseMyActivityJson(
                    rawJson = rawJson,
                    sourceFileName = "$sourceFileName::$entryName",
                    accountEmail = resolvedEmail,
                    extractedMediaByName = extractedMediaByName
                )
                allConvs.addAll(res.conversations)
                malformed += res.malformedEntriesCount
                allWarnings.addAll(res.warnings)
            }
            return TakeoutParseResult(
                conversations = allConvs,
                extractedAttachmentCount = extractedMediaByName.size,
                malformedEntriesCount = malformed,
                warnings = allWarnings.distinct(),
                detectedAccountEmail = resolvedEmail.ifBlank { null },
                sourceFormat = "Google Takeout ZIP (MyActivity.json)"
            )
        }

        if (htmlEntries.isNotEmpty()) {
            val allConvs = mutableListOf<ImportedGeminiConversation>()
            var malformed = 0
            val allWarnings = warnings.toMutableList()
            htmlEntries.forEach { (entryName, rawHtml) ->
                val res = parseMyActivityHtml(
                    rawHtml = rawHtml,
                    sourceFileName = "$sourceFileName::$entryName",
                    accountEmail = resolvedEmail,
                    extractedMediaByName = extractedMediaByName
                )
                allConvs.addAll(res.conversations)
                malformed += res.malformedEntriesCount
                allWarnings.addAll(res.warnings)
            }
            return TakeoutParseResult(
                conversations = allConvs,
                extractedAttachmentCount = extractedMediaByName.size,
                malformedEntriesCount = malformed,
                warnings = allWarnings.distinct(),
                detectedAccountEmail = resolvedEmail.ifBlank { null },
                sourceFormat = "Google Takeout ZIP (MyActivity.html)"
            )
        }

        throw IllegalArgumentException(
            "No Gemini Apps MyActivity.json or MyActivity.html file was found inside this Takeout ZIP archive."
        )
    }

    fun parseMyActivityJson(
        rawJson: String,
        sourceFileName: String,
        accountEmail: String,
        extractedMediaByName: Map<String, File>
    ): TakeoutParseResult {
        val trimmed = rawJson.trim()
        val array = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("activities")
                    ?: obj.optJSONArray("conversations")
                    ?: obj.optJSONArray("items")
                    ?: throw IllegalArgumentException("JSON object does not contain a recognizable Takeout activity array.")
            }
            else -> throw IllegalArgumentException("Invalid JSON format in Takeout file.")
        }

        val grouped = LinkedHashMap<String, MutableList<Pair<Long, List<ImportedGeminiTurn>>>>()
        val warnings = mutableListOf<String>()
        var malformedCount = 0
        val now = System.currentTimeMillis()

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            if (obj == null) {
                malformedCount++
                continue
            }
            try {
                val rawTitle = obj.optString("title", "").trim()
                val timeIso = obj.optString("time", "").trim()
                val timeMs = parseTimestampMillis(timeIso) ?: (now - (array.length() - i) * 1000L)
                val titleUrl = obj.optString("titleUrl", "").trim()

                val userPrompt = cleanTakeoutPromptTitle(rawTitle)
                val modelReply = extractJsonModelResponse(obj)

                if (userPrompt.isBlank() && modelReply.isBlank()) {
                    malformedCount++
                    continue
                }

                val attachments = extractJsonAttachments(obj, extractedMediaByName)
                val groupKey = extractConversationGroupKey(titleUrl, timeMs)
                val turnsForEntry = mutableListOf<ImportedGeminiTurn>()

                if (userPrompt.isNotBlank()) {
                    val fp = sha256Hex("user|$timeIso|$userPrompt")
                    turnsForEntry.add(
                        ImportedGeminiTurn(
                            id = "turn_u_${fp.take(12)}",
                            role = "user",
                            text = userPrompt,
                            timestampIso = timeIso,
                            timestampMillis = timeMs,
                            attachments = attachments,
                            fingerprint = fp
                        )
                    )
                }
                if (modelReply.isNotBlank()) {
                    val fp = sha256Hex("model|$timeIso|$modelReply")
                    turnsForEntry.add(
                        ImportedGeminiTurn(
                            id = "turn_m_${fp.take(12)}",
                            role = "model",
                            text = modelReply,
                            timestampIso = timeIso,
                            timestampMillis = timeMs + 1L,
                            attachments = emptyList(),
                            fingerprint = fp
                        )
                    )
                }

                grouped.getOrPut(groupKey) { mutableListOf() }.add(timeMs to turnsForEntry)
            } catch (e: Exception) {
                malformedCount++
                if (warnings.size < 5) {
                    warnings.add("Skipped malformed JSON activity item #$i: ${e.message}")
                }
            }
        }

        val conversations = grouped.entries.mapIndexed { idx, (groupKey, entries) ->
            val orderedTurns = entries
                .sortedBy { it.first }
                .flatMap { it.second }
                .distinctBy { it.fingerprint }
            val firstUser = orderedTurns.firstOrNull { it.role == "user" }?.text
                ?: orderedTurns.firstOrNull()?.text
                ?: "Imported Gemini Chat #${idx + 1}"
            val started = orderedTurns.minOfOrNull { it.timestampMillis } ?: now
            val ended = orderedTurns.maxOfOrNull { it.timestampMillis } ?: now
            val convFp = sha256Hex(
                "conv|$groupKey|" + orderedTurns.joinToString("|") { it.fingerprint }
            )
            ImportedGeminiConversation(
                id = "imp_${convFp.take(16)}",
                title = firstUser.lineSequence().firstOrNull()?.trim()?.take(96)?.ifBlank { "Imported Gemini Chat" }
                    ?: "Imported Gemini Chat",
                sourceAccountEmail = accountEmail.trim(),
                sourceFileName = sourceFileName,
                importedAtMillis = now,
                startedAtMillis = started,
                lastMessageAtMillis = ended,
                fingerprint = convFp,
                isImportedHistory = true,
                turns = orderedTurns
            )
        }.filter { it.turns.isNotEmpty() }.sortedByDescending { it.lastMessageAtMillis }

        return TakeoutParseResult(
            conversations = conversations,
            extractedAttachmentCount = extractedMediaByName.size,
            malformedEntriesCount = malformedCount,
            warnings = warnings,
            detectedAccountEmail = accountEmail.ifBlank { null },
            sourceFormat = "MyActivity.json"
        )
    }

    fun parseMyActivityHtml(
        rawHtml: String,
        sourceFileName: String,
        accountEmail: String,
        extractedMediaByName: Map<String, File>
    ): TakeoutParseResult {
        val now = System.currentTimeMillis()
        val warnings = mutableListOf<String>()
        var malformedCount = 0

        // Google Takeout HTML wraps each activity in an outer-cell / content-cell block
        val cellRegex = Regex(
            """<div[^>]*class="[^"]*outer-cell[^"]*"[^>]*>(.*?)</div>\s*</div>\s*</div>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val fallbackCellRegex = Regex(
            """<div[^>]*class="[^"]*content-cell[^"]*"[^>]*>(.*?)</div>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        val blocks = cellRegex.findAll(rawHtml).map { it.groupValues[1] }.toList()
            .ifEmpty { fallbackCellRegex.findAll(rawHtml).map { it.groupValues[1] }.toList() }

        val conversations = mutableListOf<ImportedGeminiConversation>()
        blocks.forEachIndexed { idx, block ->
            val cleanedLines = stripHtmlToLines(block)
                .filter { it.isNotBlank() && !it.equals("Gemini Apps", ignoreCase = true) && !it.equals("Products:", ignoreCase = true) }
            if (cleanedLines.isEmpty()) {
                malformedCount++
                return@forEachIndexed
            }

            val promptLine = cleanTakeoutPromptTitle(cleanedLines.first())
            val timeLine = cleanedLines.lastOrNull { looksLikeTimestamp(it) }.orEmpty()
            val timeMs = parseTimestampMillis(timeLine) ?: (now - (blocks.size - idx) * 1000L)
            val responseLines = cleanedLines.drop(1).filterNot { it == timeLine }
            val responseText = responseLines.joinToString("\n").trim()

            if (promptLine.isBlank() && responseText.isBlank()) {
                malformedCount++
                return@forEachIndexed
            }

            val matchedAttachments = extractedMediaByName.entries
                .filter { (fileName, _) -> block.contains(fileName, ignoreCase = true) }
                .map { (fileName, file) ->
                    ImportedGeminiAttachment(
                        fileName = fileName,
                        mimeType = guessMimeType(fileName),
                        localFilePath = file.absolutePath,
                        sizeBytes = file.length()
                    )
                }

            val turns = mutableListOf<ImportedGeminiTurn>()
            if (promptLine.isNotBlank()) {
                val fp = sha256Hex("html_u|$timeLine|$promptLine")
                turns.add(
                    ImportedGeminiTurn(
                        id = "turn_u_${fp.take(12)}",
                        role = "user",
                        text = promptLine,
                        timestampIso = timeLine,
                        timestampMillis = timeMs,
                        attachments = matchedAttachments,
                        fingerprint = fp
                    )
                )
            }
            if (responseText.isNotBlank()) {
                val fp = sha256Hex("html_m|$timeLine|$responseText")
                turns.add(
                    ImportedGeminiTurn(
                        id = "turn_m_${fp.take(12)}",
                        role = "model",
                        text = responseText,
                        timestampIso = timeLine,
                        timestampMillis = timeMs + 1L,
                        fingerprint = fp
                    )
                )
            }

            val convFp = sha256Hex("html_conv|" + turns.joinToString("|") { it.fingerprint })
            conversations.add(
                ImportedGeminiConversation(
                    id = "imp_${convFp.take(16)}",
                    title = promptLine.take(96).ifBlank { "Imported Gemini HTML #${idx + 1}" },
                    sourceAccountEmail = accountEmail.trim(),
                    sourceFileName = sourceFileName,
                    importedAtMillis = now,
                    startedAtMillis = timeMs,
                    lastMessageAtMillis = turns.maxOfOrNull { it.timestampMillis } ?: timeMs,
                    fingerprint = convFp,
                    isImportedHistory = true,
                    turns = turns
                )
            )
        }

        if (conversations.isEmpty()) {
            warnings.add("No Gemini conversation entries were detected in this HTML file.")
        }

        return TakeoutParseResult(
            conversations = conversations.sortedByDescending { it.lastMessageAtMillis },
            extractedAttachmentCount = extractedMediaByName.size,
            malformedEntriesCount = malformedCount,
            warnings = warnings,
            detectedAccountEmail = accountEmail.ifBlank { null },
            sourceFormat = "MyActivity.html"
        )
    }

    private fun extractJsonModelResponse(obj: JSONObject): String {
        val parts = mutableListOf<String>()
        val safeHtmlArr = obj.optJSONArray("safeHtmlItem")
        if (safeHtmlArr != null) {
            for (i in 0 until safeHtmlArr.length()) {
                val html = safeHtmlArr.optJSONObject(i)?.optString("html", "").orEmpty()
                val text = stripHtmlToLines(html).joinToString("\n").trim()
                if (text.isNotEmpty()) parts.add(text)
            }
        }
        val directResponse = obj.optString("response", "").trim()
        if (directResponse.isNotEmpty()) parts.add(directResponse)
        val subtitles = obj.optJSONArray("subtitles")
        if (parts.isEmpty() && subtitles != null) {
            for (i in 0 until subtitles.length()) {
                val name = subtitles.optJSONObject(i)?.optString("name", "")?.trim().orEmpty()
                if (name.isNotEmpty() && !name.startsWith("Gemini", ignoreCase = true)) {
                    parts.add(name)
                }
            }
        }
        return parts.joinToString("\n\n").trim()
    }

    private fun extractJsonAttachments(
        obj: JSONObject,
        extractedMediaByName: Map<String, File>
    ): List<ImportedGeminiAttachment> {
        val arr = obj.optJSONArray("attachedFiles") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i)
                val fileName = item?.optString("name", "")?.trim()
                    ?: arr.optString(i, "").trim()
                if (fileName.isNotEmpty()) {
                    val extracted = extractedMediaByName[File(fileName).name]
                    add(
                        ImportedGeminiAttachment(
                            fileName = File(fileName).name,
                            mimeType = guessMimeType(fileName),
                            localFilePath = extracted?.absolutePath,
                            sizeBytes = extracted?.length() ?: 0L
                        )
                    )
                }
            }
        }
    }

    private fun extractConversationGroupKey(titleUrl: String, timeMs: Long): String {
        if (titleUrl.isNotBlank()) {
            // e.g. https://gemini.google.com/app/1a2b3c4d or .../c/xyz
            val match = Regex("""/(?:app|c|chat)/([a-zA-Z0-9_\-]+)""").find(titleUrl)
            if (match != null) return "url_${match.groupValues[1]}"
            return "url_${sha256Hex(titleUrl).take(12)}"
        }
        // Group prompts without URL by 30-minute session bucket
        val bucket = timeMs / (30L * 60L * 1000L)
        return "session_$bucket"
    }

    private fun cleanTakeoutPromptTitle(raw: String): String {
        val prefixes = listOf("Prompted ", "Asked ", "Submitted ", "درخواست ", "پرسش ")
        var cleaned = raw.trim()
        prefixes.forEach { prefix ->
            if (cleaned.startsWith(prefix, ignoreCase = true)) {
                cleaned = cleaned.removePrefix(prefix).trim()
            }
        }
        return cleaned
    }

    private fun stripHtmlToLines(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val withNewlines = html
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""</(?:p|div|li|h[1-6]|tr)>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<script[^>]*>.*?</script>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("""<style[^>]*>.*?</style>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("""<[^>]+>"""), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
        return withNewlines.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun parseTimestampMillis(raw: String): Long? {
        if (raw.isBlank()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "MMM d, yyyy, h:mm:ss a z",
            "MMM d, yyyy, HH:mm:ss z",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(raw)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun looksLikeTimestamp(line: String): Boolean =
        Regex("""\b20\d{2}\b""").containsMatchIn(line) &&
            (line.contains(":") || line.contains("UTC") || line.contains("GMT") || line.contains("AM") || line.contains("PM"))

    private fun detectEmailInText(text: String): String? =
        Regex("""[a-zA-Z0-9._%+\-]+@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,}""")
            .find(text.take(40_000))
            ?.value

    private fun isAttachmentExtension(lowerPath: String): Boolean =
        listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".pdf", ".mp3", ".wav", ".m4a", ".mp4", ".txt")
            .any { lowerPath.endsWith(it) }

    private fun guessMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "mp4" -> "video/mp4"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    private fun readBoundedBytes(zis: ZipInputStream, maxBytes: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = zis.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("Takeout archive entry exceeds maximum safe size limit.")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
