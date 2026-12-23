package com.example.data.audio

import com.example.domain.model.VadSettings
import com.example.domain.model.VadState

data class VadDecision(
    val state: VadState,
    val amplitude: Float,
    val shouldTransmitAudio: Boolean,
    val prefixFramesToFlush: List<ByteArray> = emptyList(),
    val speechStartedNow: Boolean = false,
    val speechEndedNow: Boolean = false
)

/**
 * Real local Voice Activity Detector (VAD) with:
 * - RMS energy threshold calibrated from configurable sensitivity
 * - Pre-speech ring buffer so leading syllables aren't clipped
 * - Speech onset debounce (2 consecutive active frames)
 * - Configurable hangover silence window to tolerate natural user pauses
 * - Silence gating so prolonged dead silence frames are NOT sent repeatedly over WebSocket
 */
class VoiceActivityDetector {

    private val prefixRing = ArrayDeque<ByteArray>()
    private var inSpeech = false
    private var consecutiveSpeechFrames = 0
    private var accumulatedSilenceMs = 0L

    fun reset() {
        prefixRing.clear()
        inSpeech = false
        consecutiveSpeechFrames = 0
        accumulatedSilenceMs = 0L
    }

    fun processFrame(
        pcmFrame: ByteArray,
        frameDurationMs: Long,
        settings: VadSettings
    ): VadDecision {
        val rms = PcmWavCodec.computeNormalizedRms(pcmFrame)
        val copy = pcmFrame.copyOf()

        if (!settings.enabled) {
            return VadDecision(
                state = if (rms >= 0.015f) VadState.SPEAKING else VadState.SILENCE,
                amplitude = rms,
                shouldTransmitAudio = true
            )
        }

        val threshold = settings.rmsThreshold()
        val isActive = rms >= threshold

        if (!inSpeech) {
            if (isActive) {
                consecutiveSpeechFrames++
                if (consecutiveSpeechFrames >= ONSET_FRAMES_REQUIRED) {
                    inSpeech = true
                    accumulatedSilenceMs = 0L
                    val flushed = prefixRing.toList()
                    prefixRing.clear()
                    return VadDecision(
                        state = VadState.SPEECH_STARTED,
                        amplitude = rms,
                        shouldTransmitAudio = true,
                        prefixFramesToFlush = flushed,
                        speechStartedNow = true
                    )
                } else {
                    appendPrefix(copy, settings.prefixBufferFrames)
                    return VadDecision(
                        state = VadState.SILENCE,
                        amplitude = rms,
                        shouldTransmitAudio = false
                    )
                }
            } else {
                consecutiveSpeechFrames = 0
                appendPrefix(copy, settings.prefixBufferFrames)
                return VadDecision(
                    state = VadState.SILENCE,
                    amplitude = rms,
                    shouldTransmitAudio = false
                )
            }
        } else {
            // Currently inside active speech turn
            if (isActive) {
                accumulatedSilenceMs = 0L
                return VadDecision(
                    state = VadState.SPEAKING,
                    amplitude = rms,
                    shouldTransmitAudio = true
                )
            } else {
                accumulatedSilenceMs += frameDurationMs.coerceAtLeast(1L)
                if (accumulatedSilenceMs >= settings.silenceHangoverMs) {
                    inSpeech = false
                    consecutiveSpeechFrames = 0
                    accumulatedSilenceMs = 0L
                    return VadDecision(
                        state = VadState.SPEECH_ENDED,
                        amplitude = rms,
                        shouldTransmitAudio = true, // send final trailing silence frame
                        speechEndedNow = true
                    )
                }
                // Still within natural pause hangover window — transmit frame so server VAD hears full pause
                return VadDecision(
                    state = VadState.SPEAKING,
                    amplitude = rms,
                    shouldTransmitAudio = true
                )
            }
        }
    }

    private fun appendPrefix(frame: ByteArray, maxFrames: Int) {
        val cap = maxFrames.coerceIn(0, 12)
        if (cap == 0) return
        if (prefixRing.size >= cap) {
            prefixRing.removeFirst()
        }
        prefixRing.addLast(frame)
    }

    companion object {
        private const val ONSET_FRAMES_REQUIRED = 2
    }
}
