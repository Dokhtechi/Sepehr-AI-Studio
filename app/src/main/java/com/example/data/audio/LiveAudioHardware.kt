package com.example.data.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages real Android AudioRecord (16 kHz mono PCM16 with hardware AEC/NS in VOICE_COMMUNICATION mode)
 * and real Android AudioTrack (24 kHz mono PCM16 streaming playback with USAGE_VOICE_COMMUNICATION)
 * for Gemini Live.
 *
 * Key Phase 3.6 AEC fix:
 * Android HAL AcousticEchoCanceler only cancels loudspeaker playback when:
 * 1. AudioManager is placed in MODE_IN_COMMUNICATION (requires MODIFY_AUDIO_SETTINGS permission),
 * 2. AudioRecord uses MediaRecorder.AudioSource.VOICE_COMMUNICATION, AND
 * 3. AudioTrack uses AudioAttributes.USAGE_VOICE_COMMUNICATION (so HAL uses playback as AEC far-end reference).
 */
class LiveAudioHardware(
    private val context: Context? = null
) {

    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var autoGainControl: AutomaticGainControl? = null
    private var audioTrack: AudioTrack? = null
    private val trackLock = Any()
    private val isReleased = AtomicBoolean(false)

    private var savedAudioMode: Int? = null
    private var savedSpeakerphoneOn: Boolean? = null
    private var communicationModeApplied: Boolean = false

    @Volatile
    var activeAudioSourceName: String = "NONE"
        private set

    @Volatile
    var audioModeLabel: String = "NORMAL"
        private set

    val inputFrameByteSize: Int =
        (PcmWavCodec.LIVE_INPUT_SAMPLE_RATE / 1000) * FRAME_DURATION_MS * 2 // 100 ms = 3200 bytes

    val isAecActive: Boolean
        get() = runCatching { echoCanceler?.enabled == true }.getOrDefault(false) &&
            activeAudioSourceName == "VOICE_COMMUNICATION"

    val audioRecordStateLabel: String
        get() {
            val rec = audioRecord ?: return "RELEASED"
            return when {
                rec.state != AudioRecord.STATE_INITIALIZED -> "UNINITIALIZED"
                rec.recordingState == AudioRecord.RECORDSTATE_RECORDING -> "RECORDING($activeAudioSourceName,AEC=${isAecActive})"
                else -> "STOPPED($activeAudioSourceName)"
            }
        }

    val audioTrackStateLabel: String
        get() = synchronized(trackLock) {
            val trk = audioTrack ?: return "RELEASED"
            when {
                trk.state != AudioTrack.STATE_INITIALIZED -> "UNINITIALIZED"
                trk.playState == AudioTrack.PLAYSTATE_PLAYING -> "PLAYING"
                trk.playState == AudioTrack.PLAYSTATE_PAUSED -> "PAUSED"
                else -> "STOPPED"
            }
        }

    /**
     * Configures Android AudioManager into MODE_IN_COMMUNICATION so hardware AcousticEchoCanceler
     * locks onto the voice-communication playback stream. Routes to speakerphone only when no
     * Bluetooth or wired headset is attached.
     */
    fun enterCommunicationAudioMode() {
        val appCtx = context ?: return
        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (!communicationModeApplied) {
                savedAudioMode = audioManager.mode
                @Suppress("DEPRECATION")
                savedSpeakerphoneOn = audioManager.isSpeakerphoneOn
                communicationModeApplied = true
            }
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioModeLabel = if (audioManager.mode == AudioManager.MODE_IN_COMMUNICATION) {
                "IN_COMMUNICATION"
            } else {
                "MODE_${audioManager.mode}"
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val available = audioManager.availableCommunicationDevices
                val externalHeadset = available.firstOrNull { dev ->
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                val speaker = available.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                val targetDevice = externalHeadset ?: speaker
                if (targetDevice != null) {
                    audioManager.setCommunicationDevice(targetDevice)
                }
            } else {
                @Suppress("DEPRECATION")
                val hasExternal = audioManager.isWiredHeadsetOn || audioManager.isBluetoothScoOn || audioManager.isBluetoothA2dpOn
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = !hasExternal
            }
        }.onFailure { t ->
            Log.w(TAG, "Failed to enter MODE_IN_COMMUNICATION: ${t.message}")
            audioModeLabel = "FALLBACK_NORMAL"
        }
    }

    private fun restoreAudioMode() {
        if (!communicationModeApplied) return
        val appCtx = context ?: return
        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                savedSpeakerphoneOn?.let {
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = it
                }
            }
            savedAudioMode?.let { audioManager.mode = it }
        }.onFailure { t ->
            Log.w(TAG, "Failed to restore audio mode: ${t.message}")
        }
        communicationModeApplied = false
        savedAudioMode = null
        savedSpeakerphoneOn = null
        audioModeLabel = "NORMAL"
    }

    @SuppressLint("MissingPermission")
    fun startInputCapture(): Boolean {
        stopInputCapture()
        isReleased.set(false)
        enterCommunicationAudioMode()

        val minBuf = AudioRecord.getMinBufferSize(
            PcmWavCodec.LIVE_INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            Log.e(TAG, "AudioRecord invalid minBufferSize: $minBuf")
            return false
        }
        val bufferSize = maxOf(minBuf * 2, inputFrameByteSize * 4)
        // Prioritize VOICE_COMMUNICATION first so hardware AEC actively cancels AudioTrack speaker output.
        val audioSources = listOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMMUNICATION",
            MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
            MediaRecorder.AudioSource.MIC to "MIC"
        )
        var record: AudioRecord? = null
        var chosenSourceName = "NONE"
        for ((source, name) in audioSources) {
            val candidate = try {
                AudioRecord(
                    source,
                    PcmWavCodec.LIVE_INPUT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            } catch (se: SecurityException) {
                Log.e(TAG, "RECORD_AUDIO permission missing")
                return false
            } catch (t: Throwable) {
                Log.w(TAG, "AudioRecord source $name failed: ${t.message}")
                null
            }
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                record = candidate
                chosenSourceName = name
                break
            } else {
                runCatching { candidate?.release() }
            }
        }

        if (record == null) {
            return false
        }
        activeAudioSourceName = chosenSourceName

        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(record.audioSessionId)?.apply {
                    enabled = true
                }
            }
        }
        runCatching {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(record.audioSessionId)?.apply {
                    enabled = true
                }
            }
        }
        runCatching {
            if (AutomaticGainControl.isAvailable()) {
                autoGainControl = AutomaticGainControl.create(record.audioSessionId)?.apply {
                    enabled = true
                }
            }
        }

        return try {
            record.startRecording()
            audioRecord = record
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start AudioRecord", t)
            runCatching { record.release() }
            activeAudioSourceName = "NONE"
            false
        }
    }

    /**
     * Reads one PCM16 chunk from microphone. Returns number of bytes read, or <= 0 when stopped.
     */
    fun readInputFrame(buffer: ByteArray): Int {
        val record = audioRecord ?: return -1
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return -1
        return runCatching { record.read(buffer, 0, buffer.size) }.getOrDefault(-1)
    }

    fun startOutputPlayback(sampleRateHz: Int = PcmWavCodec.LIVE_OUTPUT_SAMPLE_RATE): Boolean {
        enterCommunicationAudioMode()
        synchronized(trackLock) {
            stopOutputPlaybackLocked()
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRateHz,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return false
            // USAGE_VOICE_COMMUNICATION binds playback into Android's AEC far-end reference stream.
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRateHz)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf * 2, 16_384))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track.release() }
                return false
            }
            track.play()
            audioTrack = track
            return true
        }
    }

    fun writeOutputPcm(pcmBytes: ByteArray): Int {
        if (pcmBytes.isEmpty()) return 0
        synchronized(trackLock) {
            val track = audioTrack ?: return 0
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                runCatching { track.play() }
            }
            return runCatching {
                track.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_BLOCKING)
            }.getOrDefault(0)
        }
    }

    /**
     * Immediate barge-in interruption: halts queued AI speech audio instantaneously and prepares
     * the single session AudioTrack for the next turn without recreating the track.
     */
    fun interruptOutputPlayback(
        onStopped: () -> Unit = {},
        onRestarted: () -> Unit = {}
    ) {
        synchronized(trackLock) {
            val track = audioTrack ?: return
            runCatching {
                track.pause()
                track.flush()
                onStopped()
                track.play()
                onRestarted()
            }
        }
    }

    fun stopInputCapture() {
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { autoGainControl?.release() }
        autoGainControl = null
        val record = audioRecord
        audioRecord = null
        activeAudioSourceName = "NONE"
        if (record != null) {
            runCatching {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            }
            runCatching { record.release() }
        }
    }

    private fun stopOutputPlaybackLocked() {
        val track = audioTrack
        audioTrack = null
        if (track != null) {
            runCatching {
                track.pause()
                track.flush()
                track.stop()
            }
            runCatching { track.release() }
        }
    }

    fun releaseAll() {
        isReleased.set(true)
        stopInputCapture()
        synchronized(trackLock) {
            stopOutputPlaybackLocked()
        }
        restoreAudioMode()
    }

    companion object {
        private const val TAG = "LiveAudioHardware"
        const val FRAME_DURATION_MS = 100
    }
}

data class AudioPlaybackState(
    val activeSourceId: String? = null,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val errorMessage: String? = null
)

/**
 * Simple lifecycle-safe MediaPlayer wrapper for replaying TTS WAV files and Audio History clips.
 */
class AudioPlaybackController {
    private var mediaPlayer: MediaPlayer? = null
    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    suspend fun playFile(sourceId: String, filePath: String) = withContext(Dispatchers.Main) {
        val file = File(filePath)
        if (!file.exists()) {
            _state.value = AudioPlaybackState(errorMessage = "Audio file not found locally.")
            return@withContext
        }
        startDataSource(sourceId) { mp -> mp.setDataSource(file.absolutePath) }
    }

    suspend fun playUrl(sourceId: String, url: String) = withContext(Dispatchers.Main) {
        startDataSource(sourceId) { mp -> mp.setDataSource(url) }
    }

    private fun startDataSource(sourceId: String, configure: (MediaPlayer) -> Unit) {
        stop()
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            configure(mp)
            mp.setOnPreparedListener { player ->
                player.start()
                _state.value = AudioPlaybackState(
                    activeSourceId = sourceId,
                    playing = true,
                    positionMs = 0,
                    durationMs = player.duration.coerceAtLeast(0)
                )
            }
            mp.setOnCompletionListener {
                _state.value = _state.value.copy(
                    playing = false,
                    positionMs = _state.value.durationMs
                )
            }
            mp.setOnErrorListener { _, _, _ ->
                _state.value = AudioPlaybackState(errorMessage = "Playback failed.")
                stop()
                true
            }
            mp.prepareAsync()
            mediaPlayer = mp
        } catch (t: Throwable) {
            runCatching { mp.release() }
            _state.value = AudioPlaybackState(errorMessage = t.localizedMessage ?: "Playback error")
        }
    }

    fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        runCatching {
            if (mp.isPlaying) {
                mp.pause()
                _state.value = _state.value.copy(
                    playing = false,
                    positionMs = mp.currentPosition
                )
            } else {
                mp.start()
                _state.value = _state.value.copy(
                    playing = true,
                    positionMs = mp.currentPosition
                )
            }
        }
    }

    fun seekTo(positionMs: Int) {
        val mp = mediaPlayer ?: return
        runCatching {
            mp.seekTo(positionMs.coerceIn(0, _state.value.durationMs.coerceAtLeast(1)))
            _state.value = _state.value.copy(positionMs = mp.currentPosition)
        }
    }

    fun pollProgress() {
        val mp = mediaPlayer ?: return
        runCatching {
            if (mp.isPlaying) {
                _state.value = _state.value.copy(
                    playing = true,
                    positionMs = mp.currentPosition,
                    durationMs = mp.duration.coerceAtLeast(_state.value.durationMs)
                )
            }
        }
    }

    fun stop() {
        val mp = mediaPlayer
        mediaPlayer = null
        if (mp != null) {
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        _state.value = AudioPlaybackState()
    }
}
