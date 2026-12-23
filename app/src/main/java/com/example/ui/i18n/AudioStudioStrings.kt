package com.example.ui.i18n

import com.example.domain.model.AudioAnalysisTask
import com.example.domain.model.AudioSessionType
import com.example.domain.model.AudioWorkspaceTab
import com.example.domain.model.LiveConnectionState
import com.example.domain.model.TtsMode
import com.example.domain.model.TtsSpeedOption
import com.example.domain.model.TtsStyleOption
import com.example.domain.model.TtsToneOption
import com.example.domain.model.VadState

data class AudioStudioStrings(
    val isPersian: Boolean,
    val navTabAudioLive: String,
    val screenTitle: String,
    val openInLiveStudio: String,
    val openInTtsStudio: String,
    val openInAudioStudio: String,

    // Tabs
    val tabLive: String,
    val tabAudioStudio: String,
    val tabTts: String,
    val tabVoices: String,
    val tabHistory: String,

    // Live Studio
    val liveHeadline: String,
    val liveSubtitle: String,
    val startLiveCall: String,
    val endLiveCall: String,
    val reconnectLiveCall: String,
    val muteMic: String,
    val unmuteMic: String,
    val interruptAi: String,
    val saveLiveSession: String,
    val clearTranscript: String,
    val inputWaveformLabel: String,
    val outputWaveformLabel: String,
    val modelLabel: String,
    val voiceLabel: String,
    val secondaryVoiceLabel: String,
    val languageLabel: String,
    val liveLanguageModeLabel: String,
    val liveModeAutoPersianFirst: String,
    val liveModePersian: String,
    val liveModeEnglish: String,
    val vadSectionTitle: String,
    val vadEnabledLabel: String,
    val vadSensitivityLabel: String,
    val vadHangoverLabel: String,
    val vadBargeInLabel: String,
    val micPermissionTitle: String,
    val micPermissionRationale: String,
    val micPermissionGrant: String,
    val micPermissionDeniedNotice: String,
    val liveTextPromptHint: String,
    val liveSendPrompt: String,
    val liveTranscriptTitle: String,
    val liveTranscriptEmpty: String,
    val speakerYou: String,
    val speakerAi: String,
    val liveModelStableBadge: String,
    val liveModelPreviewBadge: String,
    val liveSdkPreviewBadge: String,
    val liveStatusSeparationHint: String,
    val liveInteractionModeLabel: String,
    val liveModeFullDuplexAec: String,
    val liveModeHalfDuplexNoBargeIn: String,
    val liveModeServerNoInterrupt: String,
    val liveModeFullDuplexHint: String,
    val liveModeHalfDuplexHint: String,
    val liveModeServerNoInterruptHint: String,
    val liveMicPausedForModelBadge: String,
    val liveDiagPanelTitle: String,
    val liveDiagEmpty: String,
    val liveDiagCopyLog: String,
    val liveDiagClearLog: String,
    val liveDiagCopied: String,

    // Audio Studio (10 capabilities)
    val pickAudioFile: String,
    val changeAudioFile: String,
    val supportedFormatsHint: String,
    val selectTaskLabel: String,
    val qaQuestionHint: String,
    val targetLanguageLabel: String,
    val runAnalysis: String,
    val stopAnalysis: String,
    val analysisOutputTitle: String,
    val exportTxt: String,
    val exportPdf: String,
    val shareResult: String,
    val copyResult: String,
    val saveToHistory: String,

    // TTS Studio
    val ttsSingleMode: String,
    val ttsDialogueMode: String,
    val ttsScriptHintSingle: String,
    val ttsScriptHintDialogue: String,
    val speaker1Label: String,
    val speaker2Label: String,
    val insertSampleDialogue: String,
    val styleLabel: String,
    val toneLabel: String,
    val speedLabel: String,
    val generateSpeech: String,
    val generatingSpeech: String,
    val saveWav: String,
    val shareWav: String,
    val playAudio: String,
    val pauseAudio: String,
    val cloudBackupToggle: String,
    val cloudBackupHint: String,
    val cloudBackupDisabledHint: String,

    // Voice Library
    val voicesSubtitle: String,
    val previewVoice: String,
    val previewingVoice: String,
    val defaultVoiceBadge: String,
    val setAsDefaultVoice: String,
    val favoriteVoice: String,
    val favoritesOnlyFilter: String,

    // Audio History
    val historySearchHint: String,
    val historyEmptyTitle: String,
    val historyEmptySubtitle: String,
    val renameAction: String,
    val deleteAction: String,
    val viewTranscriptAction: String,
    val replayAction: String,
    val cloudSavedBadge: String,
    val localOnlyBadge: String,
    val confirmDeleteTitle: String,
    val confirmDeleteMessage: String,
    val cancelAction: String,
    val saveAction: String,
    val newTitleHint: String,
    val savedSuccess: String,
    val exportedSuccess: String,
    val copiedSuccess: String
) {
    fun tabLabel(tab: AudioWorkspaceTab): String = when (tab) {
        AudioWorkspaceTab.LIVE -> tabLive
        AudioWorkspaceTab.AUDIO_STUDIO -> tabAudioStudio
        AudioWorkspaceTab.TTS -> tabTts
        AudioWorkspaceTab.VOICES -> tabVoices
        AudioWorkspaceTab.HISTORY -> tabHistory
    }

    fun connectionLabel(state: LiveConnectionState): String = if (isPersian) {
        when (state) {
            LiveConnectionState.DISCONNECTED -> "قطع"
            LiveConnectionState.CONNECTING -> "در حال اتصال..."
            LiveConnectionState.CONNECTED -> "متصل (زنده)"
            LiveConnectionState.RECONNECTING -> "اتصال مجدد..."
            LiveConnectionState.ERROR -> "خطای اتصال"
        }
    } else {
        when (state) {
            LiveConnectionState.DISCONNECTED -> "Disconnected"
            LiveConnectionState.CONNECTING -> "Connecting..."
            LiveConnectionState.CONNECTED -> "Connected (Live)"
            LiveConnectionState.RECONNECTING -> "Reconnecting..."
            LiveConnectionState.ERROR -> "Connection Error"
        }
    }

    fun vadStateLabel(state: VadState): String = if (isPersian) {
        when (state) {
            VadState.SILENCE -> "سکوت (فیلتر فعال)"
            VadState.SPEECH_STARTED -> "شروع گفتار تشخیص داده شد"
            VadState.SPEAKING -> "در حال صحبت..."
            VadState.SPEECH_ENDED -> "پایان گفتار"
        }
    } else {
        when (state) {
            VadState.SILENCE -> "Silence (Gated)"
            VadState.SPEECH_STARTED -> "Speech Started"
            VadState.SPEAKING -> "Speaking..."
            VadState.SPEECH_ENDED -> "End of Speech"
        }
    }

    fun taskLabel(task: AudioAnalysisTask): String = if (isPersian) {
        when (task) {
            AudioAnalysisTask.TRANSCRIBE -> "تبدیل صوت به متن"
            AudioAnalysisTask.SUMMARIZE -> "خلاصه‌سازی"
            AudioAnalysisTask.KEY_POINTS -> "نکات کلیدی"
            AudioAnalysisTask.QA -> "پرسش‌وپاسخ صوتی"
            AudioAnalysisTask.SPEAKER_DIARIZATION -> "تشخیص گویندگان"
            AudioAnalysisTask.CONVERSATION_ANALYSIS -> "تحلیل مکالمه"
            AudioAnalysisTask.TIMESTAMPS -> "تایم‌استمپ بخش‌ها"
            AudioAnalysisTask.TRANSLATE -> "ترجمه صوت"
            AudioAnalysisTask.STRUCTURED_JSON -> "خروجی JSON"
            AudioAnalysisTask.STRUCTURED_MARKDOWN -> "متن ساختاریافته"
        }
    } else {
        when (task) {
            AudioAnalysisTask.TRANSCRIBE -> "Transcribe"
            AudioAnalysisTask.SUMMARIZE -> "Summarize"
            AudioAnalysisTask.KEY_POINTS -> "Key Points"
            AudioAnalysisTask.QA -> "Audio Q&A"
            AudioAnalysisTask.SPEAKER_DIARIZATION -> "Speaker Diarization"
            AudioAnalysisTask.CONVERSATION_ANALYSIS -> "Conversation Analysis"
            AudioAnalysisTask.TIMESTAMPS -> "Section Timestamps"
            AudioAnalysisTask.TRANSLATE -> "Translate Audio"
            AudioAnalysisTask.STRUCTURED_JSON -> "Structured JSON"
            AudioAnalysisTask.STRUCTURED_MARKDOWN -> "Structured Markdown"
        }
    }

    fun ttsModeLabel(mode: TtsMode): String = when (mode) {
        TtsMode.SINGLE_SPEAKER -> ttsSingleMode
        TtsMode.DUAL_DIALOGUE -> ttsDialogueMode
    }

    fun styleLabel(style: TtsStyleOption): String = if (isPersian) {
        when (style) {
            TtsStyleOption.NATURAL -> "طبیعی"
            TtsStyleOption.NEWS_ANCHOR -> "خبری"
            TtsStyleOption.STORYTELLER -> "داستان‌گویی"
            TtsStyleOption.PODCAST -> "پادکست"
            TtsStyleOption.EDUCATIONAL -> "آموزشی"
            TtsStyleOption.DRAMATIC -> "دراماتیک"
        }
    } else {
        when (style) {
            TtsStyleOption.NATURAL -> "Natural"
            TtsStyleOption.NEWS_ANCHOR -> "News Anchor"
            TtsStyleOption.STORYTELLER -> "Storyteller"
            TtsStyleOption.PODCAST -> "Podcast"
            TtsStyleOption.EDUCATIONAL -> "Educational"
            TtsStyleOption.DRAMATIC -> "Dramatic"
        }
    }

    fun toneLabel(tone: TtsToneOption): String = if (isPersian) {
        when (tone) {
            TtsToneOption.BALANCED -> "متعادل"
            TtsToneOption.WARM -> "صمیمی"
            TtsToneOption.FORMAL -> "رسمی"
            TtsToneOption.ENTHUSIASTIC -> "پرانرژی"
            TtsToneOption.CALM -> "آرام"
        }
    } else {
        when (tone) {
            TtsToneOption.BALANCED -> "Balanced"
            TtsToneOption.WARM -> "Warm"
            TtsToneOption.FORMAL -> "Formal"
            TtsToneOption.ENTHUSIASTIC -> "Enthusiastic"
            TtsToneOption.CALM -> "Calm"
        }
    }

    fun speedLabel(speed: TtsSpeedOption): String = if (isPersian) {
        when (speed) {
            TtsSpeedOption.SLOW -> "آهسته (0.85x)"
            TtsSpeedOption.NORMAL -> "معمولی (1.0x)"
            TtsSpeedOption.BRISK -> "سریع (1.15x)"
        }
    } else {
        when (speed) {
            TtsSpeedOption.SLOW -> "Slow (0.85x)"
            TtsSpeedOption.NORMAL -> "Normal (1.0x)"
            TtsSpeedOption.BRISK -> "Brisk (1.15x)"
        }
    }

    fun sessionTypeLabel(type: AudioSessionType): String = if (isPersian) {
        when (type) {
            AudioSessionType.LIVE_VOICE -> "مکالمه زنده"
            AudioSessionType.AUDIO_ANALYSIS -> "تحلیل صوت"
            AudioSessionType.TTS_SINGLE -> "TTS تک‌گوینده"
            AudioSessionType.TTS_DIALOGUE -> "TTS دیالوگ"
        }
    } else {
        when (type) {
            AudioSessionType.LIVE_VOICE -> "Live Voice"
            AudioSessionType.AUDIO_ANALYSIS -> "Audio Analysis"
            AudioSessionType.TTS_SINGLE -> "Single TTS"
            AudioSessionType.TTS_DIALOGUE -> "Dialogue TTS"
        }
    }

    companion object {
        fun forLanguage(isPersian: Boolean): AudioStudioStrings = if (isPersian) Persian else English

        val English = AudioStudioStrings(
            isPersian = false,
            navTabAudioLive = "Live & Audio",
            screenTitle = "Live & Audio Studio",
            openInLiveStudio = "Open in Gemini Live",
            openInTtsStudio = "Open in TTS Studio",
            openInAudioStudio = "Open in Audio Studio",
            tabLive = "Gemini Live",
            tabAudioStudio = "Audio Studio",
            tabTts = "Text to Speech",
            tabVoices = "Voices",
            tabHistory = "History",
            liveHeadline = "Real-Time Voice Session",
            liveSubtitle = "Bidirectional speech-to-speech with live transcription, VAD silence gating, and barge-in.",
            startLiveCall = "Start Live Voice",
            endLiveCall = "End Session",
            reconnectLiveCall = "Reconnect",
            muteMic = "Mute",
            unmuteMic = "Unmute",
            interruptAi = "Interrupt AI",
            saveLiveSession = "Save Session",
            clearTranscript = "Clear",
            inputWaveformLabel = "Mic Input (16 kHz)",
            outputWaveformLabel = "Gemini Voice (24 kHz)",
            modelLabel = "Model",
            voiceLabel = "Voice",
            secondaryVoiceLabel = "Second Speaker Voice",
            languageLabel = "Language",
            liveLanguageModeLabel = "Live Language Mode",
            liveModeAutoPersianFirst = "Auto (Persian First)",
            liveModePersian = "Persian",
            liveModeEnglish = "English",
            vadSectionTitle = "Voice Activity Detection (VAD)",
            vadEnabledLabel = "Silence Gate (Avoid Sending Dead Silence)",
            vadSensitivityLabel = "VAD Sensitivity",
            vadHangoverLabel = "Pause Tolerance",
            vadBargeInLabel = "Auto Barge-In (Interrupt AI When You Speak)",
            micPermissionTitle = "Microphone Permission Required",
            micPermissionRationale = "Gemini Live needs microphone access only during active voice sessions. The microphone stops immediately when you end the call.",
            micPermissionGrant = "Allow Microphone",
            micPermissionDeniedNotice = "Microphone permission was denied. Grant RECORD_AUDIO permission in system settings to use Gemini Live.",
            liveTextPromptHint = "Send a text follow-up inside this live call...",
            liveSendPrompt = "Send",
            liveTranscriptTitle = "Live Transcript",
            liveTranscriptEmpty = "Start a Live session and speak — both your words and Gemini's spoken replies appear here in real time.",
            speakerYou = "You",
            speakerAi = "Gemini",
            liveModelStableBadge = "Model: Stable (GA)",
            liveModelPreviewBadge = "Model: Preview",
            liveSdkPreviewBadge = "Firebase Live SDK: Public Preview",
            liveStatusSeparationHint = "Model stability is independent from Firebase AI Logic Live SDK's Public Preview (@PublicPreviewAPI) channel.",
            liveInteractionModeLabel = "Live Audio & Barge-In Mode",
            liveModeFullDuplexAec = "Full-Duplex + AEC",
            liveModeHalfDuplexNoBargeIn = "No Barge-In Test",
            liveModeServerNoInterrupt = "Server NO_INTERRUPT",
            liveModeFullDuplexHint = "Bidirectional audio with hardware AEC (MODE_IN_COMMUNICATION + VOICE_COMMUNICATION) and server-only barge-in.",
            liveModeHalfDuplexHint = "Test mode: pauses mic transmission while Gemini speaks & finishes AudioTrack playback, then auto-resumes mic without reconnecting.",
            liveModeServerNoInterruptHint = "Test mode: sends RealtimeInputConfig.NO_INTERRUPT to server and disables local barge-in while keeping mic streaming active.",
            liveMicPausedForModelBadge = "Mic TX paused (playing full reply)",
            liveDiagPanelTitle = "Live Diagnostic Log",
            liveDiagEmpty = "Start a Live session to record millisecond audio, turn, queue, and interruption events.",
            liveDiagCopyLog = "Copy Log",
            liveDiagClearLog = "Clear",
            liveDiagCopied = "Diagnostic log copied to clipboard.",
            pickAudioFile = "Choose Audio File",
            changeAudioFile = "Change File",
            supportedFormatsHint = "Audio Studio supports WAV, MP3, AAC, FLAC, M4A (max 13 MB raw so Base64 + JSON stays under 20 MB). OGG is excluded here (handled separately in Gemini Live).",
            selectTaskLabel = "Processing Mode",
            qaQuestionHint = "Ask a specific question about this audio recording...",
            targetLanguageLabel = "Translate Into",
            runAnalysis = "Process Audio",
            stopAnalysis = "Stop",
            analysisOutputTitle = "Analysis Output",
            exportTxt = "Save TXT",
            exportPdf = "Save PDF",
            shareResult = "Share",
            copyResult = "Copy",
            saveToHistory = "Save to History",
            ttsSingleMode = "Single Speaker",
            ttsDialogueMode = "2-Speaker Dialogue",
            ttsScriptHintSingle = "Enter text to convert into natural Gemini speech...",
            ttsScriptHintDialogue = "Host: Welcome to AI Studio Mobile!\nGuest: Glad to be here — let's explore Gemini TTS.",
            speaker1Label = "Speaker 1 Name",
            speaker2Label = "Speaker 2 Name",
            insertSampleDialogue = "Load 2-Speaker Template",
            styleLabel = "Delivery Style",
            toneLabel = "Tone",
            speedLabel = "Speed",
            generateSpeech = "Generate Audio",
            generatingSpeech = "Synthesizing...",
            saveWav = "Export WAV",
            shareWav = "Share WAV",
            playAudio = "Play",
            pauseAudio = "Pause",
            cloudBackupToggle = "Also save WAV file to Firebase Storage",
            cloudBackupHint = "Off by default to save cloud storage; transcripts & metadata still sync to Firestore.",
            cloudBackupDisabledHint = "Disabled until Firebase Storage is activated and storage.rules is deployed. Transcripts & metadata still sync securely to Firestore; WAV stays local.",
            voicesSubtitle = "Official Google Gemini prebuilt voices. Tap Preview to synthesize a real voice sample via Gemini TTS.",
            previewVoice = "Preview",
            previewingVoice = "Loading...",
            defaultVoiceBadge = "Default",
            setAsDefaultVoice = "Set Default",
            favoriteVoice = "Favorite",
            favoritesOnlyFilter = "Favorites Only",
            historySearchHint = "Search live calls, transcripts, or TTS clips...",
            historyEmptyTitle = "No Audio Sessions Yet",
            historyEmptySubtitle = "Saved Gemini Live calls, Audio Studio analyses, and TTS clips will appear here.",
            renameAction = "Rename",
            deleteAction = "Delete",
            viewTranscriptAction = "Transcript",
            replayAction = "Replay",
            cloudSavedBadge = "Cloud WAV",
            localOnlyBadge = "Local / Text",
            confirmDeleteTitle = "Delete Audio Session?",
            confirmDeleteMessage = "This permanently removes the session metadata and any linked audio file.",
            cancelAction = "Cancel",
            saveAction = "Save",
            newTitleHint = "Session title",
            savedSuccess = "Saved to Audio History.",
            exportedSuccess = "File exported successfully.",
            copiedSuccess = "Copied to clipboard."
        )

        val Persian = AudioStudioStrings(
            isPersian = true,
            navTabAudioLive = "صوت و لایو",
            screenTitle = "استودیو صوت و لایو",
            openInLiveStudio = "باز کردن در Gemini Live",
            openInTtsStudio = "باز کردن در استودیو TTS",
            openInAudioStudio = "باز کردن در استودیو تحلیل صوت",
            tabLive = "مکالمه زنده",
            tabAudioStudio = "تحلیل فایل صوتی",
            tabTts = "تبدیل متن به گفتار",
            tabVoices = "کتابخانه صداها",
            tabHistory = "تاریخچه صوتی",
            liveHeadline = "مکالمه صوتی بلادرنگ",
            liveSubtitle = "گفت‌وگوی دوطرفه با نمایش زنده متن مکالمه، تشخیص هوشمند سکوت (VAD) و قطع کلام.",
            startLiveCall = "شروع مکالمه صوتی",
            endLiveCall = "پایان مکالمه",
            reconnectLiveCall = "اتصال مجدد",
            muteMic = "قطع میکروفون",
            unmuteMic = "وصل میکروفون",
            interruptAi = "قطع صحبت هوش مصنوعی",
            saveLiveSession = "ذخیره در تاریخچه",
            clearTranscript = "پاک کردن",
            inputWaveformLabel = "ورودی میکروفون (16 kHz)",
            outputWaveformLabel = "پاسخ صوتی جمینای (24 kHz)",
            modelLabel = "مدل",
            voiceLabel = "صدای پاسخ",
            secondaryVoiceLabel = "صدای گوینده دوم",
            languageLabel = "زبان مکالمه",
            liveLanguageModeLabel = "حالت زبان مکالمه زنده",
            liveModeAutoPersianFirst = "خودکار (اولویت فارسی)",
            liveModePersian = "فارسی",
            liveModeEnglish = "انگلیسی",
            vadSectionTitle = "تشخیص فعالیت گفتاری (VAD)",
            vadEnabledLabel = "فیلتر سکوت (جلوگیری از ارسال مداوم سکوت)",
            vadSensitivityLabel = "حساسیت تشخیص گفتار",
            vadHangoverLabel = "تحمل مکث بین جملات",
            vadBargeInLabel = "قطع کلام خودکار هنگام صحبت شما",
            micPermissionTitle = "نیازمند دسترسی میکروفون",
            micPermissionRationale = "بخش Gemini Live تنها هنگام مکالمه فعال از میکروفون استفاده می‌کند و با پایان نشست بلافاصله میکروفون متوقف می‌شود.",
            micPermissionGrant = "اعطای دسترسی میکروفون",
            micPermissionDeniedNotice = "دسترسی میکروفون رد شده است. برای مکالمه زنده، مجوز RECORD_AUDIO را در تنظیمات گوشی فعال کنید.",
            liveTextPromptHint = "ارسال پیام متنی مکمل در همین مکالمه زنده...",
            liveSendPrompt = "ارسال",
            liveTranscriptTitle = "متن زنده مکالمه",
            liveTranscriptEmpty = "مکالمه زنده را شروع کنید و صحبت کنید؛ متن صحبت شما و پاسخ هوش مصنوعی به‌صورت هم‌زمان اینجا نمایش داده می‌شود.",
            speakerYou = "شما",
            speakerAi = "جمینای",
            liveModelStableBadge = "مدل: پایدار (GA)",
            liveModelPreviewBadge = "مدل: پیش‌نمایش",
            liveSdkPreviewBadge = "واسط Firebase Live: پیش‌نمایش عمومی",
            liveStatusSeparationHint = "پایداری مدل (GA) از حالت پیش‌نمایش عمومی (Public Preview) واسط Firebase AI Logic Live کاملاً مجزاست.",
            liveInteractionModeLabel = "حالت صوتی و کنترل قطع کلام (Barge-In)",
            liveModeFullDuplexAec = "دوطرفه + AEC سخت‌افزاری",
            liveModeHalfDuplexNoBargeIn = "آزمایش بدون Barge-In",
            liveModeServerNoInterrupt = "NO_INTERRUPT سرور",
            liveModeFullDuplexHint = "مکالمه دوطرفه با حذف اکو سخت‌افزاری (MODE_IN_COMMUNICATION + VOICE_COMMUNICATION) و قطع کلام صرفاً از سمت سرور.",
            liveModeHalfDuplexHint = "حالت آزمایش بدون Barge-In: هنگام پاسخ‌گویی و تخلیه صف AudioTrack، ارسال میکروفون موقتاً متوقف و پس از پایان کامل پاسخ خودکار وصل می‌شود (بدون قطع نشست).",
            liveModeServerNoInterruptHint = "حالت آزمایش NO_INTERRUPT: تنظیم ActivityHandling.NO_INTERRUPT روی سرور و غیرفعال‌سازی قطع کلام محلی در حالی که میکروفون به ارسال ادامه می‌دهد.",
            liveMicPausedForModelBadge = "ارسال میکروفون موقتاً متوقف (در حال پخش پاسخ)",
            liveDiagPanelTitle = "لاگ تشخیصی زنده (Live Diagnostics)",
            liveDiagEmpty = "با شروع مکالمه زنده، رویدادهای میلی‌ثانیه‌ای میکروفون، صف صوتی، نوبت‌ها و قطع‌شدن‌ها اینجا ثبت می‌شود.",
            liveDiagCopyLog = "کپی لاگ",
            liveDiagClearLog = "پاک کردن",
            liveDiagCopied = "لاگ تشخیصی در کلیپ‌بورد کپی شد.",
            pickAudioFile = "انتخاب فایل صوتی",
            changeAudioFile = "تغییر فایل",
            supportedFormatsHint = "پردازش مستقیم Audio Studio از WAV، MP3، AAC، FLAC و M4A پشتیبانی می‌کند (حداکثر ۱۳ مگابایت خام تا با Base64 و JSON زیر ۲۰ مگابایت بماند). قالب OGG اینجا غیرفعال و مختص مسیر مجزای Gemini Live است.",
            selectTaskLabel = "عملیات پردازش صوت",
            qaQuestionHint = "سؤال خود درباره محتوای این فایل صوتی را بنویسید...",
            targetLanguageLabel = "زبان مقصد ترجمه",
            runAnalysis = "شروع پردازش صوت",
            stopAnalysis = "توقف",
            analysisOutputTitle = "خروجی پردازش صوت",
            exportTxt = "خروجی TXT",
            exportPdf = "خروجی PDF",
            shareResult = "اشتراک‌گذاری",
            copyResult = "کپی متن",
            saveToHistory = "ذخیره در تاریخچه",
            ttsSingleMode = "تک‌گوینده",
            ttsDialogueMode = "دیالوگ دوگوینده",
            ttsScriptHintSingle = "متن مورد نظر برای تبدیل به گفتار طبیعی جمینای را بنویسید...",
            ttsScriptHintDialogue = "مجری: به استودیو صوتی AI Studio Mobile خوش آمدید!\nمهمان: سلام! امروز قابلیت تبدیل متن به گفتار دوگوینده را بررسی می‌کنیم.",
            speaker1Label = "نام گوینده اول",
            speaker2Label = "نام گوینده دوم",
            insertSampleDialogue = "درج نمونه دیالوگ دوگوینده",
            styleLabel = "سبک بیان",
            toneLabel = "لحن گفتار",
            speedLabel = "سرعت خوانش",
            generateSpeech = "تولید صوت",
            generatingSpeech = "در حال تولید صدا...",
            saveWav = "ذخیره WAV",
            shareWav = "اشتراک فایل WAV",
            playAudio = "پخش",
            pauseAudio = "توقف پخش",
            cloudBackupToggle = "ذخیره فایل WAV در Firebase Storage",
            cloudBackupHint = "به‌صورت پیش‌فرض خاموش است تا فضای ابری مصرف نشود؛ متن و مشخصات نشست در Firestore ذخیره می‌شود.",
            cloudBackupDisabledHint = "تا زمان فعال‌سازی Firebase Storage و استقرار قوانین storage.rules غیرفعال است. متن و تاریخچه به‌صورت امن در Firestore ذخیره شده و فایل WAV محلی باقی می‌ماند.",
            voicesSubtitle = "صداهای رسمی و واقعی گوگل جمینای. دکمه «پخش نمونه» یک نمونه واقعی با API رسمی TTS تولید و پخش می‌کند.",
            previewVoice = "پخش نمونه",
            previewingVoice = "در حال تولید...",
            defaultVoiceBadge = "پیش‌فرض",
            setAsDefaultVoice = "انتخاب پیش‌فرض",
            favoriteVoice = "علاقه‌مندی",
            favoritesOnlyFilter = "فقط علاقه‌مندی‌ها",
            historySearchHint = "جستجو در مکالمات زنده، متن‌ها و فایل‌های TTS...",
            historyEmptyTitle = "هنوز تاریخچه صوتی ثبت نشده است",
            historyEmptySubtitle = "مکالمات زنده، تحلیل‌های فایل صوتی و خروجی‌های TTS ذخیره‌شده در اینجا نمایش داده می‌شوند.",
            renameAction = "تغییر نام",
            deleteAction = "حذف",
            viewTranscriptAction = "مشاهده متن",
            replayAction = "پخش مجدد",
            cloudSavedBadge = "ذخیره ابری WAV",
            localOnlyBadge = "محلی / متنی",
            confirmDeleteTitle = "حذف نشست صوتی؟",
            confirmDeleteMessage = "این نشست همراه با متن و فایل صوتی مرتبط به‌طور کامل حذف خواهد شد.",
            cancelAction = "انصراف",
            saveAction = "ذخیره",
            newTitleHint = "عنوان جدید نشست",
            savedSuccess = "در تاریخچه صوتی ذخیره شد.",
            exportedSuccess = "فایل با موفقیت ذخیره شد.",
            copiedSuccess = "در کلیپ‌بورد کپی شد."
        )
    }
}
