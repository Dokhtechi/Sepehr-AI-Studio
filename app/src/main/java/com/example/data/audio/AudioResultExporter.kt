package com.example.data.audio

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Handles local WAV persistence, TXT & PDF export (via Android PdfDocument),
 * SAF CreateDocument writing, and FileProvider sharing without requiring broad storage permissions.
 */
class AudioResultExporter(private val context: Context) {

    private val savedAudioDir: File
        get() = File(context.filesDir, "saved_audio").apply { mkdirs() }

    private val exportCacheDir: File
        get() = File(context.cacheDir, "audio_exports").apply { mkdirs() }

    suspend fun saveLocalWav(sessionId: String, wavBytes: ByteArray): File =
        withContext(Dispatchers.IO) {
            val safeId = sessionId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            val file = File(savedAudioDir, "${safeId}.wav")
            file.writeBytes(wavBytes)
            file
        }

    fun deleteLocalFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val file = File(path)
            if (file.exists() && file.canonicalPath.startsWith(context.filesDir.canonicalPath)) {
                file.delete()
            }
        }
    }

    fun buildTxtBytes(
        title: String,
        modelId: String,
        body: String
    ): ByteArray {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val content = buildString {
            appendLine("AI Studio Mobile — Audio Studio Export")
            appendLine("Title: $title")
            appendLine("Model: $modelId")
            appendLine("Generated: $timestamp")
            appendLine("========================================")
            appendLine()
            append(body.trim())
            appendLine()
        }
        return content.toByteArray(Charsets.UTF_8)
    }

    /**
     * Generates a clean, multi-page A4 PDF document using Android's native PdfDocument + StaticLayout.
     */
    fun buildPdfBytes(
        title: String,
        modelId: String,
        body: String
    ): ByteArray {
        return try {
            renderWithAndroidPdfDocument(title, modelId, body)
        } catch (_: Throwable) {
            buildPurePdf14Bytes(title, modelId, body)
        }
    }

    private fun renderWithAndroidPdfDocument(
        title: String,
        modelId: String,
        body: String
    ): ByteArray {
        val pageWidth = 595 // A4 @ 72dpi
        val pageHeight = 842
        val margin = 44
        val contentWidth = pageWidth - (margin * 2)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#4B5563")
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1F2937")
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val dividerPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1f
        }

        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val fullLayout = StaticLayout.Builder
            .obtain(body.ifBlank { "—" }, 0, body.ifBlank { "—" }.length, bodyPaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(4f, 1.15f)
            .setIncludePad(false)
            .build()

        val pdf = PdfDocument()
        try {
            var lineIndex = 0
            var pageNumber = 1
            val totalLines = fullLayout.lineCount.coerceAtLeast(1)

            while (lineIndex < totalLines) {
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                val page = pdf.startPage(pageInfo)
                val canvas = page.canvas

                var cursorY = margin.toFloat()
                if (pageNumber == 1) {
                    val headerLayout = StaticLayout.Builder
                        .obtain(title.ifBlank { "Audio Studio Export" }, 0, title.ifBlank { "Audio Studio Export" }.length, titlePaint, contentWidth)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .build()
                    canvas.save()
                    canvas.translate(margin.toFloat(), cursorY)
                    headerLayout.draw(canvas)
                    canvas.restore()
                    cursorY += headerLayout.height + 6f

                    canvas.drawText("Model: $modelId   |   $timestamp", margin.toFloat(), cursorY + 10f, metaPaint)
                    cursorY += 22f
                    canvas.drawLine(margin.toFloat(), cursorY, (pageWidth - margin).toFloat(), cursorY, dividerPaint)
                    cursorY += 16f
                }

                val maxY = (pageHeight - margin - 20).toFloat()
                while (lineIndex < totalLines) {
                    val lineHeight = (fullLayout.getLineBottom(lineIndex) - fullLayout.getLineTop(lineIndex)).toFloat()
                    if (cursorY + lineHeight > maxY && cursorY > margin + 20f) {
                        break
                    }
                    val start = fullLayout.getLineStart(lineIndex)
                    val end = fullLayout.getLineEnd(lineIndex)
                    val lineText = fullLayout.text.subSequence(start, end).toString().trimEnd('\n', '\r')
                    val baselineOffset = (fullLayout.getLineBaseline(lineIndex) - fullLayout.getLineTop(lineIndex)).toFloat()
                    canvas.drawText(lineText, margin.toFloat(), cursorY + baselineOffset, bodyPaint)
                    cursorY += lineHeight
                    lineIndex++
                }

                canvas.drawText(
                    "AI Studio Mobile · Page $pageNumber",
                    margin.toFloat(),
                    (pageHeight - 20).toFloat(),
                    metaPaint
                )

                pdf.finishPage(page)
                pageNumber++
            }

            val out = ByteArrayOutputStream()
            pdf.writeTo(out)
            val result = out.toByteArray()
            if (result.size < 16) error("Empty PdfDocument output")
            return result
        } finally {
            runCatching { pdf.close() }
        }
    }

    /**
     * Standards-compliant minimal PDF 1.4 fallback generator used when native Skia PdfDocument is unavailable.
     */
    private fun buildPurePdf14Bytes(title: String, modelId: String, body: String): ByteArray {
        val escapedLines = (listOf(title, "Model: $modelId", "") + body.lines())
            .take(45)
            .map { line ->
                line.replace("\\", "\\\\")
                    .replace("(", "\\(")
                    .replace(")", "\\)")
                    .replace(Regex("[^\\x20-\\x7E]"), "?")
            }
        val streamContent = buildString {
            appendLine("BT")
            appendLine("/F1 11 Tf")
            appendLine("44 790 Td")
            appendLine("15 TL")
            escapedLines.forEachIndexed { idx, line ->
                if (idx == 0) appendLine("($line) Tj") else appendLine("T* ($line) Tj")
            }
            appendLine("ET")
        }
        val streamBytes = streamContent.toByteArray(Charsets.US_ASCII)
        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))

        writeAscii("%PDF-1.4\n")
        offsets += out.size(); writeAscii("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n")
        offsets += out.size(); writeAscii("2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n")
        offsets += out.size(); writeAscii("3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >> endobj\n")
        offsets += out.size(); writeAscii("4 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n")
        offsets += out.size(); writeAscii("5 0 obj << /Length ${streamBytes.size} >>\nstream\n")
        out.write(streamBytes)
        writeAscii("\nendstream\nendobj\n")

        val xrefPos = out.size()
        writeAscii("xref\n0 ${offsets.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        offsets.forEach { offset -> writeAscii("%010d 00000 n \n".format(offset)) }
        writeAscii("trailer << /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        return out.toByteArray()
    }

    suspend fun writeBytesToUri(uri: Uri, bytes: ByteArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(bytes)
                    stream.flush()
                } ?: error("Cannot open output stream for selected destination.")
            }
        }

    suspend fun buildShareFileIntent(
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        chooserTitle: String
    ): Intent = withContext(Dispatchers.IO) {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
        val file = File(exportCacheDir, safeName)
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(shareIntent, chooserTitle)
    }
}
