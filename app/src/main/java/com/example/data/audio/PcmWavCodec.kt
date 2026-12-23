package com.example.data.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure PCM-16 / RIFF-WAVE audio utilities for Gemini Live (16 kHz in / 24 kHz out)
 * and Gemini TTS WAV packaging, waveform amplitude extraction, and duration calculation.
 */
object PcmWavCodec {
    const val LIVE_INPUT_SAMPLE_RATE = 16_000
    const val LIVE_OUTPUT_SAMPLE_RATE = 24_000
    const val TTS_DEFAULT_SAMPLE_RATE = 24_000
    const val CHANNELS_MONO = 1
    const val BITS_PER_SAMPLE_16 = 16

    /**
     * Wraps raw little-endian 16-bit PCM bytes into a standard 44-byte RIFF/WAVE container.
     */
    fun encodePcm16ToWav(
        pcmBytes: ByteArray,
        sampleRateHz: Int = TTS_DEFAULT_SAMPLE_RATE,
        channels: Int = CHANNELS_MONO
    ): ByteArray {
        val safeRate = sampleRateHz.coerceIn(8_000, 96_000)
        val safeChannels = channels.coerceIn(1, 2)
        val bitsPerSample = BITS_PER_SAMPLE_16
        val byteRate = safeRate * safeChannels * (bitsPerSample / 8)
        val blockAlign = safeChannels * (bitsPerSample / 8)
        val dataSize = pcmBytes.size
        val riffChunkSize = 36 + dataSize

        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        // RIFF header
        buffer.put('R'.code.toByte())
        buffer.put('I'.code.toByte())
        buffer.put('F'.code.toByte())
        buffer.put('F'.code.toByte())
        buffer.putInt(riffChunkSize)
        buffer.put('W'.code.toByte())
        buffer.put('A'.code.toByte())
        buffer.put('V'.code.toByte())
        buffer.put('E'.code.toByte())

        // fmt sub-chunk
        buffer.put('f'.code.toByte())
        buffer.put('m'.code.toByte())
        buffer.put('t'.code.toByte())
        buffer.put(' '.code.toByte())
        buffer.putInt(16) // PCM fmt chunk length
        buffer.putShort(1.toShort()) // AudioFormat = 1 (PCM)
        buffer.putShort(safeChannels.toShort())
        buffer.putInt(safeRate)
        buffer.putInt(byteRate)
        buffer.putShort(blockAlign.toShort())
        buffer.putShort(bitsPerSample.toShort())

        // data sub-chunk
        buffer.put('d'.code.toByte())
        buffer.put('a'.code.toByte())
        buffer.put('t'.code.toByte())
        buffer.put('a'.code.toByte())
        buffer.putInt(dataSize)
        buffer.put(pcmBytes)

        return buffer.array()
    }

    fun isWavContainer(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        return bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
    }

    fun parseSampleRateFromMimeType(
        mimeType: String?,
        defaultRate: Int = TTS_DEFAULT_SAMPLE_RATE
    ): Int {
        if (mimeType.isNullOrBlank()) return defaultRate
        val match = Regex("rate=(\\d+)", RegexOption.IGNORE_CASE).find(mimeType)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(8_000, 96_000)
            ?: defaultRate
    }

    /**
     * Computes normalized RMS amplitude in [0f, 1f] for little-endian 16-bit PCM samples.
     */
    fun computeNormalizedRms(pcm16Bytes: ByteArray, length: Int = pcm16Bytes.size): Float {
        val validBytes = min(length, pcm16Bytes.size)
        val sampleCount = validBytes / 2
        if (sampleCount <= 0) return 0f

        var sumSquares = 0.0
        var idx = 0
        while (idx + 1 < validBytes) {
            val low = pcm16Bytes[idx].toInt() and 0xFF
            val high = pcm16Bytes[idx + 1].toInt()
            val sample = (high shl 8) or low
            val normalized = sample / 32768.0
            sumSquares += normalized * normalized
            idx += 2
        }
        val rms = sqrt(sumSquares / sampleCount).toFloat()
        return rms.coerceIn(0f, 1f)
    }

    fun estimatePcmDurationSeconds(
        pcmByteSize: Int,
        sampleRateHz: Int = TTS_DEFAULT_SAMPLE_RATE,
        channels: Int = CHANNELS_MONO
    ): Int {
        val bytesPerSecond = sampleRateHz.coerceAtLeast(8_000) * channels.coerceAtLeast(1) * 2
        if (bytesPerSecond <= 0 || pcmByteSize <= 0) return 0
        return ((pcmByteSize + bytesPerSecond - 1) / bytesPerSecond).coerceAtLeast(1)
    }

    fun parseWavDurationSeconds(wavBytes: ByteArray): Int {
        if (!isWavContainer(wavBytes) || wavBytes.size < 44) return 0
        val bb = ByteBuffer.wrap(wavBytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        val byteRate = bb.getInt(28)
        val dataSize = bb.getInt(40).coerceAtMost(wavBytes.size - 44)
        if (byteRate <= 0 || dataSize <= 0) return 0
        return ((dataSize + byteRate - 1) / byteRate).coerceAtLeast(1)
    }
}
