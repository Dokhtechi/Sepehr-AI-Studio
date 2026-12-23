package com.example.data.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class VoiceRecordingState(
    val isRecording: Boolean = false,
    val elapsedSeconds: Int = 0,
    val amplitude: Float = 0f,
    val errorMessage: String? = null
)

/**
 * Real Android voice message recorder for Gemini Playground.
 * Captures compact AAC (.m4a / audio/mp4) voice notes via MediaRecorder into app-private cache
 * so they can be sent inline to multimodal Gemini models.
 */
class VoiceMessageRecorder(private val context: Context) {

    private val recorderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaRecorder: MediaRecorder? = null
    private var currentOutputFile: File? = null
    private var tickerJob: Job? = null
    private var startedAtMs: Long = 0L

    private val _state = MutableStateFlow(VoiceRecordingState())
    val state: StateFlow<VoiceRecordingState> = _state.asStateFlow()

    private val voiceNotesDir: File
        get() = File(context.cacheDir, "voice_notes").apply { mkdirs() }

    @Synchronized
    fun startRecording(): Boolean {
        cancelRecording()
        pruneStaleVoiceNotes()

        val outputFile = File(voiceNotesDir, "voice_${System.currentTimeMillis()}.m4a")
        val recorder = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to instantiate MediaRecorder", t)
            _state.value = VoiceRecordingState(errorMessage = t.localizedMessage ?: "Microphone unavailable")
            return false
        }

        return try {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioSamplingRate(44_100)
            recorder.setAudioEncodingBitRate(64_000)
            recorder.setAudioChannels(1)
            recorder.setMaxDuration(MAX_DURATION_MS)
            recorder.setOutputFile(outputFile.absolutePath)
            recorder.prepare()
            recorder.start()

            mediaRecorder = recorder
            currentOutputFile = outputFile
            startedAtMs = System.currentTimeMillis()
            _state.value = VoiceRecordingState(isRecording = true, elapsedSeconds = 0, amplitude = 0.08f)
            startTicker()
            true
        } catch (se: SecurityException) {
            Log.e(TAG, "RECORD_AUDIO permission missing", se)
            runCatching { recorder.release() }
            outputFile.delete()
            _state.value = VoiceRecordingState(errorMessage = "Microphone permission is required.")
            false
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start MediaRecorder", t)
            runCatching { recorder.release() }
            outputFile.delete()
            _state.value = VoiceRecordingState(errorMessage = t.localizedMessage ?: "Unable to start recording.")
            false
        }
    }

    /**
     * Stops recording and returns the recorded `.m4a` file if valid and non-empty.
     */
    @Synchronized
    fun stopRecording(): File? {
        tickerJob?.cancel()
        tickerJob = null

        val recorder = mediaRecorder
        val file = currentOutputFile
        mediaRecorder = null
        currentOutputFile = null

        var stoppedCleanly = false
        if (recorder != null) {
            try {
                recorder.stop()
                stoppedCleanly = true
            } catch (t: Throwable) {
                // MediaRecorder.stop() throws RuntimeException if stopped < ~350ms with no valid frames
                Log.w(TAG, "MediaRecorder stop failed (recording may be too short): ${t.message}")
            } finally {
                runCatching { recorder.reset() }
                runCatching { recorder.release() }
            }
        }

        _state.value = VoiceRecordingState()

        return if (stoppedCleanly && file != null && file.exists() && file.length() > 512L) {
            file
        } else {
            file?.delete()
            null
        }
    }

    @Synchronized
    fun cancelRecording() {
        tickerJob?.cancel()
        tickerJob = null

        val recorder = mediaRecorder
        val file = currentOutputFile
        mediaRecorder = null
        currentOutputFile = null

        if (recorder != null) {
            runCatching { recorder.stop() }
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
        }
        file?.delete()
        _state.value = VoiceRecordingState()
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun release() {
        cancelRecording()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = recorderScope.launch {
            while (isActive) {
                delay(150L)
                val rec = mediaRecorder ?: break
                val elapsedSec = ((System.currentTimeMillis() - startedAtMs) / 1000L).toInt().coerceAtLeast(0)
                val amp = runCatching { (rec.maxAmplitude / 32767f).coerceIn(0f, 1f) }.getOrDefault(0f)
                val visual = kotlin.math.sqrt(amp.toDouble()).toFloat().coerceIn(0.08f, 1f)
                _state.update { current ->
                    if (!current.isRecording) current
                    else current.copy(elapsedSeconds = elapsedSec, amplitude = visual)
                }
            }
        }
    }

    private fun pruneStaleVoiceNotes() {
        runCatching {
            val cutoff = System.currentTimeMillis() - 12L * 60L * 60L * 1000L
            voiceNotesDir.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        }
    }

    companion object {
        private const val TAG = "VoiceMessageRecorder"
        private const val MAX_DURATION_MS = 180_000 // 3 minutes max per inline voice message
    }
}
