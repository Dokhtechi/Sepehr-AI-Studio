package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AudioAnalysisEngine
import com.example.data.ai.GeminiLiveEngine
import com.example.data.ai.GeminiTtsEngine
import com.example.data.audio.AudioHistoryRepository
import com.example.data.audio.AudioResultExporter
import com.example.data.audio.PcmWavCodec
import com.example.data.audio.VoiceActivityDetector
import com.example.domain.model.AudioAnalysisTask
import com.example.domain.model.OfficialVoiceCatalog
import com.example.domain.model.TtsMode
import com.example.domain.model.TtsRequestSpec
import com.example.domain.model.TtsSpeedOption
import com.example.domain.model.TtsStyleOption
import com.example.domain.model.TtsToneOption
import com.example.domain.model.VadSettings
import com.example.domain.model.VadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioStudioPhase3Test {

    private fun makePcmFrame(sampleValue: Short, samples: Int = 1600): ByteArray {
        val bb = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(samples) { bb.putShort(sampleValue) }
        return bb.array()
    }

    @Test
    fun pcmWavCodecEncodesValidRiffHeaderAndParsesDuration() {
        // 2 seconds of 24 kHz mono 16-bit PCM = 96,000 bytes
        val pcm = ByteArray(24_000 * 2 * 2)
        val wav = PcmWavCodec.encodePcm16ToWav(pcm, sampleRateHz = 24_000, channels = 1)

        assertEquals(44 + pcm.size, wav.size)
        assertTrue(PcmWavCodec.isWavContainer(wav))
        assertEquals(2, PcmWavCodec.parseWavDurationSeconds(wav))
        assertEquals(24_000, PcmWavCodec.parseSampleRateFromMimeType("audio/L16;codec=pcm;rate=24000"))
        assertEquals(16_000, PcmWavCodec.parseSampleRateFromMimeType("audio/pcm;rate=16000"))
    }

    @Test
    fun pcmWavCodecComputesNormalizedRmsAccurately() {
        val silence = makePcmFrame(0)
        val halfScale = makePcmFrame(16384)
        assertEquals(0f, PcmWavCodec.computeNormalizedRms(silence), 0.0001f)
        assertEquals(0.5f, PcmWavCodec.computeNormalizedRms(halfScale), 0.01f)
    }

    @Test
    fun vadGatesSilenceFlushesPrefixOnSpeechStartAndHandlesPauseHangover() {
        val detector = VoiceActivityDetector()
        val settings = VadSettings(
            enabled = true,
            sensitivity = 0.6f,
            silenceHangoverMs = 300L,
            prefixBufferFrames = 3
        )
        val quiet = makePcmFrame(50)
        val loud = makePcmFrame(8000)

        // Prolonged silence is gated (not transmitted)
        val d1 = detector.processFrame(quiet, 100L, settings)
        val d2 = detector.processFrame(quiet, 100L, settings)
        assertFalse(d1.shouldTransmitAudio)
        assertFalse(d2.shouldTransmitAudio)
        assertEquals(VadState.SILENCE, d2.state)

        // First active frame buffers (debounce), second active frame triggers SPEECH_STARTED + prefix flush
        val onset1 = detector.processFrame(loud, 100L, settings)
        assertFalse(onset1.speechStartedNow)
        val onset2 = detector.processFrame(loud, 100L, settings)
        assertTrue(onset2.speechStartedNow)
        assertTrue(onset2.shouldTransmitAudio)
        assertEquals(VadState.SPEECH_STARTED, onset2.state)
        assertEquals(3, onset2.prefixFramesToFlush.size)

        // Short 200ms pause remains inside hangover (< 300ms)
        val pause1 = detector.processFrame(quiet, 100L, settings)
        val pause2 = detector.processFrame(quiet, 100L, settings)
        assertEquals(VadState.SPEAKING, pause1.state)
        assertEquals(VadState.SPEAKING, pause2.state)
        assertTrue(pause2.shouldTransmitAudio)

        // 300ms accumulated silence triggers SPEECH_ENDED, subsequent silence is gated again
        val ended = detector.processFrame(quiet, 100L, settings)
        assertTrue(ended.speechEndedNow)
        assertEquals(VadState.SPEECH_ENDED, ended.state)

        val afterEnd = detector.processFrame(quiet, 100L, settings)
        assertFalse(afterEnd.shouldTransmitAudio)
        assertEquals(VadState.SILENCE, afterEnd.state)
    }

    @Test
    fun audioAnalysisEngineCoversAllTenTasksAndAudioMimeTypes() {
        assertEquals(10, AudioAnalysisTask.entries.size)
        for (task in AudioAnalysisTask.entries) {
            val prompt = AudioAnalysisEngine.buildPromptForTask(
                task = task,
                userQuestion = "What was the budget?",
                targetLanguageLabel = "Persian (Iran)",
                preferPersianOutput = true
            )
            assertTrue("Prompt for $task should not be blank", prompt.isNotBlank())
        }
        val qaPrompt = AudioAnalysisEngine.buildPromptForTask(
            task = AudioAnalysisTask.QA,
            userQuestion = "Who agreed to deliver phase 3?"
        )
        assertTrue(qaPrompt.contains("Who agreed to deliver phase 3?"))

        // Confirmed Audio Studio inline formats: WAV, MP3, AAC, FLAC, M4A
        assertEquals("audio/wav", AudioAnalysisEngine.normalizeAudioMimeType("audio/x-wav", "clip.wav"))
        assertEquals("audio/mpeg", AudioAnalysisEngine.normalizeAudioMimeType("audio/mp3", "clip.mp3"))
        assertEquals("audio/mpeg", AudioAnalysisEngine.normalizeAudioMimeType("audio/mpga", "clip.mpga"))
        assertEquals("audio/aac", AudioAnalysisEngine.normalizeAudioMimeType("audio/x-aac", "clip.aac"))
        assertEquals("audio/flac", AudioAnalysisEngine.normalizeAudioMimeType("application/octet-stream", "lossless.flac"))
        assertEquals("audio/mp4", AudioAnalysisEngine.normalizeAudioMimeType("audio/x-m4a", "memo.m4a"))

        // OGG must be excluded from Audio Studio inline analysis, while preserved separately in Gemini Live
        assertFalse("audio/ogg" in AudioAnalysisEngine.SUPPORTED_AUDIO_MIMES)
        assertTrue(AudioAnalysisEngine.isOggAudio("audio/ogg; codecs=opus", "voice.ogg"))
        assertTrue("audio/ogg" in GeminiLiveEngine.LIVE_SUPPORTED_AUDIO_MIMES)
        assertTrue(GeminiLiveEngine.IS_FIREBASE_LIVE_SDK_PREVIEW)

        // Verify 13 MB raw cap + Base64 (~33%) + prompt/JSON overhead strictly stays under 20 MB ceiling
        val thirteenMb = 13L * 1024L * 1024L
        val fourteenMb = 14L * 1024L * 1024L
        val nineteenMb = 19L * 1024L * 1024L
        val samplePrompt = AudioAnalysisEngine.buildPromptForTask(AudioAnalysisTask.TRANSCRIBE)
        assertTrue("13 MB raw (~17.33 MB Base64 + JSON) must be allowed", AudioAnalysisEngine.isWithinInlineRequestLimit(thirteenMb, samplePrompt))
        assertTrue(
            "13 MB Base64 + prompt + JSON overhead must be <= 20 MB",
            AudioAnalysisEngine.estimateTotalInlineRequestBytes(thirteenMb, samplePrompt) <= AudioAnalysisEngine.MAX_INLINE_REQUEST_BYTES
        )
        assertFalse("14 MB raw must now be rejected under conservative 13 MB raw cap", AudioAnalysisEngine.isWithinInlineRequestLimit(fourteenMb, samplePrompt))
        assertFalse("19 MB raw (~25.3 MB Base64) must be rejected", AudioAnalysisEngine.isWithinInlineRequestLimit(nineteenMb, samplePrompt))

        // Verify huge prompt + 13 MB audio exceeding 20 MB total is also caught
        val hugePrompt = "x".repeat(3 * 1024 * 1024)
        assertFalse(
            "13 MB audio + 3 MB prompt exceeds 20 MB total request size and must be rejected",
            AudioAnalysisEngine.isWithinInlineRequestLimit(thirteenMb, hugePrompt)
        )

        // Verify HTTP 413 converts to user-friendly Persian & English error messages
        val friendlyFa = AudioAnalysisEngine.formatUserFriendlyAnalysisError(
            throwable = Exception("HTTP 413 Payload Too Large"),
            modelId = "gemini-3.8-flash",
            preferPersian = true
        )
        assertTrue("Persian 413 message should mention 413 and 13 MB", friendlyFa.contains("413") && friendlyFa.contains("۱۳"))
        val friendlyEn = AudioAnalysisEngine.formatUserFriendlyAnalysisError(
            throwable = Exception("Request entity too large (413)"),
            modelId = "gemini-3.8-flash",
            preferPersian = false
        )
        assertTrue("English 413 message should mention 413 and 13 MB", friendlyEn.contains("413") && friendlyEn.contains("13 MB"))

        // Verify cloud WAV Storage upload stays strictly disabled until Storage rules are deployed
        assertFalse(AudioHistoryRepository.CLOUD_AUDIO_STORAGE_ENABLED)
    }

    @Test
    fun geminiTtsEngineFormatsSingleAndDualDialogueScripts() {
        val singleSpec = TtsRequestSpec(
            modelId = "gemini-3.8-flash-tts",
            mode = TtsMode.SINGLE_SPEAKER,
            text = "Welcome to AI Studio Mobile.",
            primaryVoice = "Kore",
            languageCode = "en-US",
            style = TtsStyleOption.PODCAST,
            tone = TtsToneOption.WARM,
            speed = TtsSpeedOption.BRISK
        )
        val singlePrompt = GeminiTtsEngine.buildTtsPrompt(singleSpec)
        assertTrue(singlePrompt.contains("podcast"))
        assertTrue(singlePrompt.contains("warm"))
        assertTrue(singlePrompt.contains("Welcome to AI Studio Mobile."))

        val unlabeledDialogue = GeminiTtsEngine.ensureDialogueLabels(
            script = "Hello there!\nHi, great to be here!",
            speaker1 = "Host",
            speaker2 = "Guest"
        )
        assertTrue(unlabeledDialogue.contains("Host: Hello there!"))
        assertTrue(unlabeledDialogue.contains("Guest: Hi, great to be here!"))
    }

    @Test
    fun officialVoiceCatalogHasVerifiedGooglePrebuiltVoices() {
        val officialGoogle30Voices = setOf(
            "Zephyr", "Kore", "Orus", "Autonoe", "Umbriel", "Erinome", "Laomedeia", "Schedar",
            "Achird", "Sadachbia", "Puck", "Fenrir", "Aoede", "Enceladus", "Algieba", "Algenib",
            "Achernar", "Gacrux", "Zubenelgenubi", "Sadaltager", "Charon", "Leda", "Callirrhoe",
            "Iapetus", "Despina", "Rasalgethi", "Alnilam", "Pulcherrima", "Vindemiatrix", "Sulafat"
        )
        val names = OfficialVoiceCatalog.voices.map { it.name }.toSet()
        assertEquals(16, OfficialVoiceCatalog.voices.size)
        assertTrue(names.containsAll(listOf("Kore", "Puck", "Charon", "Fenrir", "Aoede", "Zephyr")))
        assertTrue(
            "Every catalog voice must exist in Google's official 30-voice Gemini Live/TTS catalog",
            officialGoogle30Voices.containsAll(names)
        )
        assertTrue(OfficialVoiceCatalog.voices.all { it.traitEn.isNotBlank() && it.traitFa.isNotBlank() })
    }

    @Test
    fun audioResultExporterGeneratesValidTxtAndPdfBytes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exporter = AudioResultExporter(context)

        val txt = exporter.buildTxtBytes("Meeting Notes", "gemini-3.8-flash", "Point 1\nPoint 2")
        val txtStr = txt.toString(Charsets.UTF_8)
        assertTrue(txtStr.contains("Meeting Notes"))
        assertTrue(txtStr.contains("gemini-3.8-flash"))

        val pdf = exporter.buildPdfBytes("Meeting Notes", "gemini-3.8-flash", "Summary line 1\nSummary line 2")
        assertTrue("PDF should not be empty", pdf.size > 100)
        val header = String(pdf.copyOfRange(0, 4), Charsets.US_ASCII)
        assertEquals("%PDF", header)
    }
}
