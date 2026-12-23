package com.example.domain.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AudioWorkspaceTab {
    LIVE,
    AUDIO_STUDIO,
    TTS,
    VOICES,
    HISTORY
}

enum class LiveConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR
}

enum class LiveTranscriptSpeaker {
    USER,
    MODEL,
    SYSTEM
}

data class LiveTranscriptEntry(
    val id: String,
    val speaker: LiveTranscriptSpeaker,
    val text: String,
    val timestampMillis: Long,
    val finalized: Boolean = false
)

enum class VadState {
    SILENCE,
    SPEECH_STARTED,
    SPEAKING,
    SPEECH_ENDED
}

enum class LiveLanguageMode(val defaultBcp47: String) {
    AUTO_PERSIAN_FIRST("fa-IR"),
    PERSIAN("fa-IR"),
    ENGLISH("en-US")
}

/**
 * Independent Gemini Live interaction & diagnostic modes:
 * - FULL_DUPLEX_AEC: Bidirectional voice with hardware AEC (`MODE_IN_COMMUNICATION` +
 *   `VOICE_COMMUNICATION` + `USAGE_VOICE_COMMUNICATION`) and server-side `ActivityHandling.INTERRUPT`.
 * - HALF_DUPLEX_NO_BARGE_IN: Temporarily gates mic audio transmission to the server while the model
 *   is speaking or draining its playback queue, lets `AudioTrack` complete uninterrupted, then
 *   automatically resumes mic streaming without recreating the session.
 * - SERVER_NO_INTERRUPT: Uses Firebase AI Logic `RealtimeInputConfig.ActivityHandling.NO_INTERRUPT`
 *   with local barge-in disabled while keeping mic streaming active.
 */
enum class LiveInteractionMode {
    FULL_DUPLEX_AEC,
    HALF_DUPLEX_NO_BARGE_IN,
    SERVER_NO_INTERRUPT
}

data class VadSettings(
    val enabled: Boolean = true,
    /** 0.0f = least sensitive (noisy room), 1.0f = most sensitive (quiet room). */
    val sensitivity: Float = 0.6f,
    /** Hangover window before declaring end-of-speech so natural Persian mid-sentence pauses aren't clipped. */
    val silenceHangoverMs: Long = 1600L,
    /** Number of pre-speech PCM frames buffered and flushed at speech onset to preserve word beginnings. */
    val prefixBufferFrames: Int = 5,
    /** Allows user voice or Interrupt button to immediately stop AI playback. */
    val bargeInEnabled: Boolean = true
) {
    /** Linear normalized RMS threshold derived from sensitivity (0.005 .. 0.035). */
    fun rmsThreshold(): Float {
        val clamped = sensitivity.coerceIn(0f, 1f)
        return 0.035f - (clamped * 0.030f)
    }

    /** Server-side start-of-speech sensitivity uses HIGH when slider >= 0.35f so quiet Persian word starts aren't lost. */
    fun highServerSensitivity(): Boolean = sensitivity >= 0.35f
}

data class AudioLanguageOption(
    val code: String,
    val labelEn: String,
    val labelFa: String
)

object OfficialAudioLanguages {
    val supported: List<AudioLanguageOption> = listOf(
        AudioLanguageOption("fa-IR", "Persian (Iran)", "فارسی (ایران)"),
        AudioLanguageOption("en-US", "English (US)", "انگلیسی (آمریکا)"),
        AudioLanguageOption("en-GB", "English (UK)", "انگلیسی (بریتانیا)"),
        AudioLanguageOption("ar-XA", "Arabic", "عربی"),
        AudioLanguageOption("de-DE", "German", "آلمانی"),
        AudioLanguageOption("fr-FR", "French", "فرانسوی"),
        AudioLanguageOption("es-ES", "Spanish", "اسپانیایی"),
        AudioLanguageOption("tr-TR", "Turkish", "ترکی استانبولی"),
        AudioLanguageOption("ja-JP", "Japanese", "ژاپنی"),
        AudioLanguageOption("ko-KR", "Korean", "کره‌ای")
    )

    fun find(code: String): AudioLanguageOption =
        supported.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: supported.first()
}

data class OfficialVoiceProfile(
    val name: String,
    val traitEn: String,
    val traitFa: String,
    val genderTagEn: String,
    val genderTagFa: String,
    val recommendedForLive: Boolean = true,
    val recommendedForTts: Boolean = true
)

/**
 * Verified official Google prebuilt voices supported by Gemini Live API & Gemini TTS SpeechConfig.
 */
object OfficialVoiceCatalog {
    val voices: List<OfficialVoiceProfile> = listOf(
        OfficialVoiceProfile("Kore", "Firm, clear, balanced studio voice", "رسا، شفاف و متعادل (استودیویی)", "Female", "زن"),
        OfficialVoiceProfile("Puck", "Upbeat, energetic, conversational", "پرانرژی، صمیمی و محاوره‌ای", "Male", "مرد"),
        OfficialVoiceProfile("Charon", "Informative, calm, steady narration", "آرام، مستند و اطلاع‌رسان", "Male", "مرد"),
        OfficialVoiceProfile("Fenrir", "Excitable, rich, expressive delivery", "پویا، گرم و پرحرارت", "Male", "مرد"),
        OfficialVoiceProfile("Aoede", "Breezy, natural, warm cadence", "روان، طبیعی و دلنشین", "Female", "زن"),
        OfficialVoiceProfile("Zephyr", "Bright, crisp, articulate", "شفاف، روشن و دقیق", "Female", "زن"),
        OfficialVoiceProfile("Leda", "Youthful, friendly, approachable", "جوان، دوستانه و روان", "Female", "زن"),
        OfficialVoiceProfile("Orus", "Firm, authoritative, confident", "محکم، رسمی و بااعتمادبه‌نفس", "Male", "مرد"),
        OfficialVoiceProfile("Callirrhoe", "Easy-going, relaxed storytelling", "آرام و مناسب روایتگری", "Female", "زن"),
        OfficialVoiceProfile("Autonoe", "Bright, polished presenter voice", "حرفه‌ای و مناسب اجرا و ارائه", "Female", "زن"),
        OfficialVoiceProfile("Enceladus", "Soft, gentle, breathy tone", "ملایم، نرم و آرامش‌بخش", "Male", "مرد"),
        OfficialVoiceProfile("Iapetus", "Clear, grounded documentary tone", "واضح، جدی و مستندگونه", "Male", "مرد"),
        OfficialVoiceProfile("Umbriel", "Easy-going, conversational podcast host", "راحت و مناسب مجری پادکست", "Male", "مرد"),
        OfficialVoiceProfile("Algieba", "Smooth, polished audiobook voice", "نرم و مناسب کتاب صوتی", "Male", "مرد"),
        OfficialVoiceProfile("Despina", "Smooth, warm customer-care tone", "نرم، صمیمی و راهنما", "Female", "زن"),
        OfficialVoiceProfile("Sulafat", "Warm, empathetic conversational voice", "گرم، همدلانه و گفت‌وگویی", "Female", "زن")
    )

    const val DEFAULT_VOICE_NAME = "Kore"
    const val DEFAULT_SECONDARY_VOICE_NAME = "Puck"

    fun findByName(name: String): OfficialVoiceProfile =
        voices.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: voices.first()
}

enum class AudioAnalysisTask(
    val id: String,
    val requiresQuestion: Boolean = false,
    val requiresTargetLanguage: Boolean = false,
    val jsonOutput: Boolean = false
) {
    TRANSCRIBE("transcribe"),
    SUMMARIZE("summarize"),
    KEY_POINTS("key_points"),
    QA("qa", requiresQuestion = true),
    SPEAKER_DIARIZATION("speaker_diarization"),
    CONVERSATION_ANALYSIS("conversation_analysis"),
    TIMESTAMPS("timestamps"),
    TRANSLATE("translate", requiresTargetLanguage = true),
    STRUCTURED_JSON("structured_json", jsonOutput = true),
    STRUCTURED_MARKDOWN("structured_markdown")
}

data class SelectedAudioFile(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
)

enum class TtsMode {
    SINGLE_SPEAKER,
    DUAL_DIALOGUE
}

enum class TtsStyleOption(val directiveEn: String) {
    NATURAL("natural conversational delivery"),
    NEWS_ANCHOR("clear, authoritative news broadcast delivery"),
    STORYTELLER("expressive, engaging audiobook storytelling"),
    PODCAST("relaxed, lively podcast host style"),
    EDUCATIONAL("clear, well-paced instructional narration"),
    DRAMATIC("expressive theatrical dramatic reading")
}

enum class TtsToneOption(val directiveEn: String) {
    BALANCED("balanced neutral tone"),
    WARM("warm, friendly, welcoming tone"),
    FORMAL("professional, formal tone"),
    ENTHUSIASTIC("upbeat, energetic, enthusiastic tone"),
    CALM("calm, soothing, gentle tone")
}

enum class TtsSpeedOption(val directiveEn: String, val multiplierLabel: String) {
    SLOW("slow and deliberate pace", "0.85x"),
    NORMAL("natural steady speaking pace", "1.0x"),
    BRISK("brisk, energetic pace", "1.15x")
}

data class TtsRequestSpec(
    val modelId: String,
    val mode: TtsMode,
    val text: String,
    val primaryVoice: String,
    val secondaryVoice: String = OfficialVoiceCatalog.DEFAULT_SECONDARY_VOICE_NAME,
    val speaker1Name: String = "Speaker 1",
    val speaker2Name: String = "Speaker 2",
    val languageCode: String = "fa-IR",
    val style: TtsStyleOption = TtsStyleOption.NATURAL,
    val tone: TtsToneOption = TtsToneOption.BALANCED,
    val speed: TtsSpeedOption = TtsSpeedOption.NORMAL
)

data class TtsGeneratedAudio(
    val wavBytes: ByteArray,
    val localFilePath: String,
    val sampleRateHz: Int,
    val durationSeconds: Int,
    val modelId: String,
    val voiceSummary: String
)

enum class AudioSessionType {
    LIVE_VOICE,
    AUDIO_ANALYSIS,
    TTS_SINGLE,
    TTS_DIALOGUE
}

@Keep
@IgnoreExtraProperties
data class AudioSessionDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sessionType: String = AudioSessionType.LIVE_VOICE.name,
    val title: String = "",
    val modelId: String = "",
    val voiceName: String? = null,
    val secondaryVoiceName: String? = null,
    val language: String = "fa-IR",
    val durationSeconds: Int = 0,
    val transcriptJson: String? = null,
    val resultText: String? = null,
    val storagePath: String? = null,
    val downloadUrl: String? = null,
    val localFilePath: String? = null,
    val audioSavedToCloud: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedType(): AudioSessionType =
        AudioSessionType.entries.firstOrNull { it.name == sessionType } ?: AudioSessionType.LIVE_VOICE
}

@Keep
@IgnoreExtraProperties
data class VoicePreferenceDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val voiceName: String = "",
    val favorite: Boolean = false,
    val defaultVoice: Boolean = false,
    val preferredLanguage: String = "fa-IR",
    val speechStyle: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
