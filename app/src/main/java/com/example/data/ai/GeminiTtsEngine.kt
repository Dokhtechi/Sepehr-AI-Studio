package com.example.data.ai

import com.example.data.audio.AudioResultExporter
import com.example.data.audio.PcmWavCodec
import com.example.data.telemetry.ApiUsageMonitor
import com.example.domain.contract.ClientQuotaGuard
import com.example.domain.contract.QuotaDecision
import com.example.domain.model.OfficialAudioLanguages
import com.example.domain.model.TtsGeneratedAudio
import com.example.domain.model.TtsMode
import com.example.domain.model.TtsRequestSpec
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.MultiSpeakerVoiceConfig
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeakerVoiceConfig
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Real Gemini Text-to-Speech (TTS) synthesis engine via Firebase AI Logic (`Firebase.ai`).
 * Uses official `ResponseModality.AUDIO` and `SpeechConfig` (both single-speaker `Voice`
 * and dual-speaker `MultiSpeakerVoiceConfig` with `SpeakerVoiceConfig`).
 * Never fakes audio with offline Android TTS or synthetic tones.
 */
@OptIn(PublicPreviewAPI::class)
class GeminiTtsEngine(
    private val exporter: AudioResultExporter,
    private val quotaGuard: ClientQuotaGuard,
    private val usageMonitor: ApiUsageMonitor? = null
) {

    suspend fun synthesize(
        spec: TtsRequestSpec,
        sessionId: String = "tts_${UUID.randomUUID().toString().take(12)}"
    ): Result<TtsGeneratedAudio> = withContext(Dispatchers.IO) {
        runCatching {
            require(spec.text.isNotBlank()) { "Please enter text to synthesize." }
            val quota = quotaGuard.tryAcquire()
            if (quota is QuotaDecision.Throttled) {
                error("Rate limit reached. Please wait ${quota.retryAfterMs / 1000}s before generating another audio clip.")
            }

            val speechConfig = when (spec.mode) {
                TtsMode.SINGLE_SPEAKER -> SpeechConfig(
                    voice = Voice(spec.primaryVoice),
                    languageCode = spec.languageCode
                )

                TtsMode.DUAL_DIALOGUE -> {
                    val s1 = spec.speaker1Name.trim().ifBlank { "Speaker 1" }
                    val s2 = spec.speaker2Name.trim().ifBlank { "Speaker 2" }
                    SpeechConfig(
                        multiSpeakerVoiceConfig = MultiSpeakerVoiceConfig(
                            speakerVoiceConfigs = listOf(
                                SpeakerVoiceConfig(speaker = s1, voice = Voice(spec.primaryVoice)),
                                SpeakerVoiceConfig(speaker = s2, voice = Voice(spec.secondaryVoice))
                            )
                        ),
                        languageCode = spec.languageCode
                    )
                }
            }

            val config = generationConfig {
                responseModalities = listOf(ResponseModality.AUDIO)
                this.speechConfig = speechConfig
            }

            val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = spec.modelId,
                generationConfig = config
            )

            val prompt = buildTtsPrompt(spec)
            usageMonitor?.recordRequest(modelId = spec.modelId, usedGoogleSearch = false)
            val response = try {
                model.generateContent(prompt)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val classified = GeminiErrorClassifier.classify(
                    throwable = t,
                    activeModelId = spec.modelId,
                    availableFallbackModelIds = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts"),
                    usedGoogleSearch = false
                )
                usageMonitor?.recordError(classified.category, classified.technicalDetail)
                throw IllegalStateException(classified.technicalDetail, t)
            }
            response.usageMetadata?.let { meta ->
                usageMonitor?.recordReportedTokens(
                    promptTokens = meta.promptTokenCount.takeIf { it > 0 },
                    outputTokens = meta.candidatesTokenCount?.takeIf { it > 0 },
                    totalTokens = meta.totalTokenCount.takeIf { it > 0 }
                )
            }

            val audioParts = response.candidates
                .flatMap { it.content.parts }
                .filterIsInstance<InlineDataPart>()
                .filter { it.mimeType.startsWith("audio/", ignoreCase = true) && it.inlineData.isNotEmpty() }

            if (audioParts.isEmpty()) {
                val fallbackMsg = response.text?.take(200)
                error(
                    if (!fallbackMsg.isNullOrBlank()) {
                        "Model '${spec.modelId}' returned text instead of audio: $fallbackMsg"
                    } else {
                        "Model '${spec.modelId}' did not return audio data. Please verify access or try another active TTS model (gemini-3.8-flash-tts or gemini-3.8-flash-lite-tts)."
                    }
                )
            }

            val firstMime = audioParts.first().mimeType
            val sampleRate = PcmWavCodec.parseSampleRateFromMimeType(firstMime, PcmWavCodec.TTS_DEFAULT_SAMPLE_RATE)

            val wavBytes: ByteArray
            val durationSeconds: Int

            if (audioParts.size == 1 && PcmWavCodec.isWavContainer(audioParts.first().inlineData)) {
                wavBytes = audioParts.first().inlineData
                durationSeconds = PcmWavCodec.parseWavDurationSeconds(wavBytes)
            } else {
                // Concatenate raw PCM chunks and wrap in standard 44-byte RIFF/WAVE header
                val combinedPcm = audioParts.fold(ByteArray(0)) { acc, part -> acc + part.inlineData }
                wavBytes = PcmWavCodec.encodePcm16ToWav(
                    pcmBytes = combinedPcm,
                    sampleRateHz = sampleRate,
                    channels = PcmWavCodec.CHANNELS_MONO
                )
                durationSeconds = PcmWavCodec.estimatePcmDurationSeconds(
                    pcmByteSize = combinedPcm.size,
                    sampleRateHz = sampleRate,
                    channels = PcmWavCodec.CHANNELS_MONO
                )
            }

            val localFile = exporter.saveLocalWav(sessionId, wavBytes)
            val voiceSummary = if (spec.mode == TtsMode.DUAL_DIALOGUE) {
                "${spec.speaker1Name.ifBlank { "Speaker 1" }} (${spec.primaryVoice}) & ${spec.speaker2Name.ifBlank { "Speaker 2" }} (${spec.secondaryVoice})"
            } else {
                spec.primaryVoice
            }

            TtsGeneratedAudio(
                wavBytes = wavBytes,
                localFilePath = localFile.absolutePath,
                sampleRateHz = sampleRate,
                durationSeconds = durationSeconds,
                modelId = spec.modelId,
                voiceSummary = voiceSummary
            )
        }
    }

    companion object {
        /**
         * Formats style, tone, pacing, language, and speaker cues into an official Gemini TTS script prompt.
         */
        fun buildTtsPrompt(spec: TtsRequestSpec): String {
            val langOption = OfficialAudioLanguages.find(spec.languageCode)
            val cleanText = spec.text.trim()
            return when (spec.mode) {
                TtsMode.SINGLE_SPEAKER -> buildString {
                    append("Read the following text aloud in ${langOption.labelEn} (${langOption.code}) ")
                    append("with a ${spec.style.directiveEn}, ${spec.tone.directiveEn}, and ${spec.speed.directiveEn}. ")
                    append("Speak only the script text without adding extra commentary:\n\n")
                    append(cleanText)
                }

                TtsMode.DUAL_DIALOGUE -> {
                    val s1 = spec.speaker1Name.trim().ifBlank { "Speaker 1" }
                    val s2 = spec.speaker2Name.trim().ifBlank { "Speaker 2" }
                    val normalizedScript = ensureDialogueLabels(cleanText, s1, s2)
                    buildString {
                        append("Perform the following two-speaker conversation in ${langOption.labelEn} (${langOption.code}) ")
                        append("between $s1 and $s2 using a ${spec.style.directiveEn}, ${spec.tone.directiveEn}, and ${spec.speed.directiveEn}:\n\n")
                        append(normalizedScript)
                    }
                }
            }
        }

        /**
         * Ensures lines have speaker labels if the user typed alternating lines without explicit `Speaker:` prefixes.
         */
        fun ensureDialogueLabels(script: String, speaker1: String, speaker2: String): String {
            val lines = script.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return script
            val hasExplicitSpeakers = lines.any { line ->
                line.startsWith("$speaker1:", ignoreCase = true) ||
                    line.startsWith("$speaker2:", ignoreCase = true)
            }
            if (hasExplicitSpeakers) return lines.joinToString("\n")
            return lines.mapIndexed { idx, line ->
                val who = if (idx % 2 == 0) speaker1 else speaker2
                "$who: $line"
            }.joinToString("\n")
        }
    }
}
