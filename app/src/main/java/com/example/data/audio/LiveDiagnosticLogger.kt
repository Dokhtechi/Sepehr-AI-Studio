package com.example.data.audio

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LiveDiagEventType {
    MIC_START,
    MIC_AUDIO_SENT,
    MIC_AUDIO_LEVEL,
    INPUT_TRANSCRIPTION,
    SPEECH_ACTIVITY_START,
    SPEECH_ACTIVITY_END,
    MODEL_RESPONSE_STARTED,
    MODEL_AUDIO_CHUNK_RECEIVED,
    OUTPUT_TRANSCRIPTION,
    GENERATION_COMPLETE,
    TURN_COMPLETE,
    INTERRUPTED,
    LOCAL_BARGE_IN,
    SERVER_BARGE_IN,
    AUDIO_QUEUE_CLEARED,
    AUDIO_TRACK_STOPPED,
    AUDIO_TRACK_RESTARTED,
    SESSION_DISCONNECTED,
    SESSION_RECONNECTED,
    SESSION_RESUMED,
    SESSION_RECREATED,
    EXCEPTION
}

data class LiveDiagEvent(
    val timestampMs: Long,
    val formattedTime: String,
    val sessionId: String,
    val turnId: Long,
    val audioQueueId: String,
    val coroutineId: String,
    val eventType: LiveDiagEventType,
    val receivedChunks: Int,
    val playedChunks: Int,
    val queueSize: Int,
    val audioRecordState: String,
    val audioTrackState: String,
    val micState: String,
    val modelSpeaking: Boolean,
    val bargeInState: String,
    val sessionState: String,
    val reason: String = ""
) {
    fun toCompactLine(): String = buildString {
        append(formattedTime)
        append(" | ").append(eventType.name)
        append(" | sid=").append(sessionId)
        append(" turn=").append(turnId)
        append(" qid=").append(audioQueueId)
        append(" cor=").append(coroutineId)
        append(" | rx=").append(receivedChunks)
        append(" txPlay=").append(playedChunks)
        append(" q=").append(queueSize)
        append(" | rec=").append(audioRecordState)
        append(" trk=").append(audioTrackState)
        append(" mic=").append(micState)
        append(" spk=").append(modelSpeaking)
        append(" | mode=").append(bargeInState)
        append(" state=").append(sessionState)
        if (reason.isNotBlank()) {
            append(" | reason=").append(reason)
        }
    }
}

/**
 * Structured, privacy-safe millisecond diagnostic logger for Gemini Live sessions.
 *
 * Security & privacy guarantees:
 * - Never records API keys, OAuth/Bearer tokens, Firebase credentials, or full private user/AI speech transcripts.
 * - Keeps a bounded in-memory ring buffer exposed via StateFlow so real-device logs can be inspected or copied
 *   directly from the Live Studio UI.
 */
class LiveDiagnosticLogger(
    private val maxEvents: Int = DEFAULT_MAX_EVENTS
) {
    private val lock = Any()
    private val ringBuffer = ArrayDeque<LiveDiagEvent>(maxEvents)
    private val _events = MutableStateFlow<List<LiveDiagEvent>>(emptyList())
    val events: StateFlow<List<LiveDiagEvent>> = _events.asStateFlow()

    fun record(
        eventType: LiveDiagEventType,
        sessionId: String,
        turnId: Long,
        audioQueueId: String,
        coroutineId: String,
        receivedChunks: Int,
        playedChunks: Int,
        queueSize: Int,
        audioRecordState: String,
        audioTrackState: String,
        micState: String,
        modelSpeaking: Boolean,
        bargeInState: String,
        sessionState: String,
        reason: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): LiveDiagEvent {
        val sanitizedReason = sanitizeReason(reason)
        val entry = LiveDiagEvent(
            timestampMs = nowMs,
            formattedTime = formatTimestamp(nowMs),
            sessionId = sessionId.ifBlank { "none" },
            turnId = turnId,
            audioQueueId = audioQueueId.ifBlank { "none" },
            coroutineId = coroutineId.ifBlank { "unknown" },
            eventType = eventType,
            receivedChunks = receivedChunks,
            playedChunks = playedChunks,
            queueSize = queueSize,
            audioRecordState = audioRecordState,
            audioTrackState = audioTrackState,
            micState = micState,
            modelSpeaking = modelSpeaking,
            bargeInState = bargeInState,
            sessionState = sessionState,
            reason = sanitizedReason
        )
        val snapshot: List<LiveDiagEvent>
        synchronized(lock) {
            if (ringBuffer.size >= maxEvents) {
                ringBuffer.removeFirst()
            }
            ringBuffer.addLast(entry)
            snapshot = ringBuffer.toList()
        }
        _events.value = snapshot
        runCatching {
            Log.d(TAG, entry.toCompactLine())
        }
        return entry
    }

    fun clear() {
        synchronized(lock) {
            ringBuffer.clear()
        }
        _events.value = emptyList()
    }

    fun formatReport(): String {
        val current = _events.value
        if (current.isEmpty()) return "=== Gemini Live Diagnostic Log (0 events) ==="
        val interruptedCount = current.count {
            it.eventType == LiveDiagEventType.INTERRUPTED ||
                it.eventType == LiveDiagEventType.SERVER_BARGE_IN ||
                it.eventType == LiveDiagEventType.LOCAL_BARGE_IN
        }
        val queueClearedCount = current.count { it.eventType == LiveDiagEventType.AUDIO_QUEUE_CLEARED }
        val exceptionCount = current.count { it.eventType == LiveDiagEventType.EXCEPTION }
        val reconnectCount = current.count {
            it.eventType == LiveDiagEventType.SESSION_RECONNECTED ||
                it.eventType == LiveDiagEventType.SESSION_RESUMED ||
                it.eventType == LiveDiagEventType.SESSION_RECREATED
        }

        return buildString {
            appendLine("=== Gemini Live Diagnostic Log ===")
            appendLine("Events: ${current.size} | Interrupts: $interruptedCount | QueueClears: $queueClearedCount | Reconnects: $reconnectCount | Exceptions: $exceptionCount")
            appendLine("Privacy: No API keys, tokens, or private transcripts recorded.")
            appendLine("--------------------------------------------------")
            current.forEach { ev ->
                appendLine(ev.toCompactLine())
            }
        }.trimEnd()
    }

    companion object {
        private const val TAG = "GeminiLiveDiag"
        private const val DEFAULT_MAX_EVENTS = 400
        private val SECRET_PATTERN = Regex(
            "(AIza[0-9A-Za-z\\-_]{16,}|Bearer\\s+[0-9A-Za-z\\-._~+/]+=*|ya29\\.[0-9A-Za-z\\-_]+|api[_-]?key\\s*=\\s*\\S+)",
            RegexOption.IGNORE_CASE
        )

        fun sanitizeReason(raw: String): String {
            if (raw.isBlank()) return ""
            val scrubbed = SECRET_PATTERN.replace(raw, "[REDACTED]")
                .replace("\n", " ")
                .replace("\r", " ")
                .trim()
            return if (scrubbed.length > 160) scrubbed.take(157) + "..." else scrubbed
        }

        private fun formatTimestamp(ms: Long): String {
            val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
            return fmt.format(Date(ms))
        }
    }
}
