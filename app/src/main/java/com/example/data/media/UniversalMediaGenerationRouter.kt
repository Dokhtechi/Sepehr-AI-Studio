package com.example.data.media

import com.example.domain.model.AiCategory
import com.example.domain.model.Modality
import com.example.domain.model.ModelCapability
import com.example.domain.model.ModelSpec
import com.example.domain.model.RuntimeChannel

enum class MediaIntentType {
    TEXT,
    IMAGE,
    IMAGE_EDIT,
    VIDEO,
    MUSIC,
    SPEECH,
    AUDIO,
    VIDEO_ANALYSIS,
    AUDIO_ANALYSIS
}

enum class ExplicitMediaCreationMode {
    AUTO,
    IMAGE,
    VIDEO,
    MUSIC,
    SPEECH
}

enum class MediaExecutionStatus {
    SUPPORTED_DIRECT_IMAGE,
    SUPPORTED_DIRECT_TEXT,
    SUPPORTED_REDIRECT_TTS,
    BACKEND_NOT_ENABLED_VIDEO,
    BACKEND_NOT_ENABLED_MUSIC,
    NO_CAPABLE_MODEL
}

data class MediaRoutingDecision(
    val intent: MediaIntentType,
    val executionStatus: MediaExecutionStatus,
    val targetModel: ModelSpec?,
    val wasAutoRouted: Boolean,
    val confidence: Float,
    val reasonFa: String,
    val reasonEn: String,
    val requestedBatchCount: Int = 1
)

/**
 * Universal semantic router that separates analysis vs generation capabilities and routes
 * user requests from Gemini Playground to the right Registry-backed model or official service.
 *
 * Strictly enforces:
 * - Analysis-only models are NEVER selected for generation.
 * - Image generation/editing routes to Nano Banana / Gemini Image models when requested naturally
 *   or via explicit Media Generation mode.
 * - Video (Veo) and Music (Lyria) route to explicit backend-required contracts — NEVER silently
 *   falling back to a text model writing a fake prompt!
 */
object UniversalMediaGenerationRouter {

    private val imageNounsFa = listOf(
        "عکس", "تصویر", "نقاشی", "پوستر", "لوگو", "آیکون", "والپیپر", "پس‌زمینه", "پس زمینه",
        "تصویرسازی", "طرح گرافیکی", "پرتره", "آواتار", "کاریکاتور", "کاور", "بنر", "فوتو"
    )
    private val imageNounsEn = listOf(
        "image", "photo", "picture", "illustration", "painting", "poster", "logo", "icon",
        "wallpaper", "portrait", "avatar", "artwork", "drawing", "sketch", "thumbnail", "banner",
        "render", "concept art"
    )

    private val videoNounsFa = listOf(
        "ویدیو", "ویدئو", "کلیپ", "انیمیشن", "فیلم کوتاه", "تیزر", "موشن", "ریلز", "استوری ویدیویی"
    )
    private val videoNounsEn = listOf(
        "video", "clip", "animation", "short film", "teaser", "reel", "cinematic shot", "footage"
    )

    private val musicNounsFa = listOf(
        "موسیقی", "آهنگ", "موزیک", "ملودی", "بیت", "قطعه موسیقی", "ترانه", "نوا", "ساوندترک", "بک‌گراند موزیک"
    )
    private val musicNounsEn = listOf(
        "music", "song", "melody", "beat", "soundtrack", "instrumental", "track", "lofi", "symphony", "jingle"
    )

    private val speechNounsFa = listOf(
        "صدا", "ویس", "گفتار", "دکلمه", "گویندگی", "پادکست صوتی", "فایل صوتی", "نریشن", "خوانش"
    )
    private val speechNounsEn = listOf(
        "voice", "speech", "narration", "voiceover", "spoken audio", "read aloud", "tts", "podcast audio"
    )

    private val creationVerbsFa = listOf(
        "بساز", "تولید کن", "درست کن", "بکش", "طراحی کن", "خلق کن", "ایجاد کن",
        "ساختن", "تولید", "رسم کن", "برام بساز", "برام بکش", "برام تولید کن", "بخوان", "بخون"
    )
    private val creationVerbsEn = listOf(
        "generate", "create", "make", "draw", "paint", "render", "design", "produce",
        "compose", "synthesize", "craft", "illustrate", "animate", "turn into"
    )

    private val editVerbsFa = listOf(
        "تبدیل کن", "ویرایش کن", "ادیت کن", "تغییر بده", "تغییرش بده", "حذف کن", "اضافه کن",
        "به سبک", "سبکش را", "پس‌زمینه را", "پس زمینه را", "رتوش", "رنگ‌آمیزی", "بازسازی کن",
        "کیفیتش را", "عوض کن", "تار کن", "سیاه و سفید کن", "رنگ روغن"
    )
    private val editVerbsEn = listOf(
        "edit", "transform", "convert", "restyle", "change the background", "remove the",
        "replace the", "add to this", "in the style of", "oil painting", "watercolor",
        "retouch", "upscale", "recolor", "make this image", "turn this photo"
    )

    private val analysisVerbsFa = listOf(
        "توضیح بده", "تحلیل کن", "بررسی کن", "بگو چیه", "چیست", "چه چیزی", "متن داخل",
        "خلاصه کن", "ترجمه کن", "بنویس چی میگه", "چطوره", "اشکال", "ایراد", "تایپ کن",
        "توصیف کن", "تشخیص بده", "بخوان چی نوشته"
    )
    private val analysisVerbsEn = listOf(
        "explain", "analyze", "describe", "what is", "what does", "summarize", "transcribe",
        "translate", "identify", "review", "critique", "read the text", "caption this", "who is"
    )

    private val textOnlyMetaSignalsFa = listOf(
        "پرامپت بنویس", "پرامپت بده", "کد بنویس", "متن بنویس", "چطور بسازم", "آموزش ساخت",
        "توضیح بده چگونه", "مقاله بنویس", "داستان بنویس", "ایده بده"
    )
    private val textOnlyMetaSignalsEn = listOf(
        "write a prompt", "give me a prompt", "prompt for", "how to create", "how do i make",
        "tutorial", "write code", "write an article", "explain how"
    )

    fun route(
        prompt: String,
        attachedModalities: Set<Modality>,
        hasEditableConversationImage: Boolean,
        explicitMode: ExplicitMediaCreationMode,
        selectedChatModel: ModelSpec?,
        preferredImageModelId: String?,
        registryModels: List<ModelSpec>
    ): MediaRoutingDecision {
        val normalized = normalizeText(prompt)
        val batchCount = extractRequestedBatchCount(normalized)

        // 1. Explicit user mode selection always takes priority (deterministic & transparent)
        if (explicitMode != ExplicitMediaCreationMode.AUTO) {
            return when (explicitMode) {
                ExplicitMediaCreationMode.IMAGE -> {
                    val isEdit = Modality.IMAGE in attachedModalities ||
                        (hasEditableConversationImage && hasEditSignal(normalized))
                    val target = pickImageModel(registryModels, preferredImageModelId)
                    buildImageDecision(
                        intent = if (isEdit) MediaIntentType.IMAGE_EDIT else MediaIntentType.IMAGE,
                        target = target,
                        wasAutoRouted = false,
                        confidence = 1.0f,
                        batchCount = batchCount
                    )
                }

                ExplicitMediaCreationMode.VIDEO -> buildVideoDecision(
                    target = pickVideoModel(registryModels),
                    wasAutoRouted = false,
                    confidence = 1.0f
                )

                ExplicitMediaCreationMode.MUSIC -> buildMusicDecision(
                    target = pickMusicModel(registryModels),
                    wasAutoRouted = false,
                    confidence = 1.0f
                )

                ExplicitMediaCreationMode.SPEECH -> buildSpeechDecision(
                    target = pickSpeechModel(registryModels),
                    wasAutoRouted = false,
                    confidence = 1.0f
                )

                ExplicitMediaCreationMode.AUTO -> error("Unreachable")
            }
        }

        // 2. If user is explicitly asking for a prompt/tutorial/code (meta request), keep as TEXT
        if (textOnlyMetaSignalsFa.any { it in normalized } || textOnlyMetaSignalsEn.any { it in normalized }) {
            return buildTextDecision(selectedChatModel, MediaIntentType.TEXT, 0.92f)
        }

        // 3. Semantic scoring across creation vs analysis intents
        val hasImageAttachment = Modality.IMAGE in attachedModalities
        val hasVideoAttachment = Modality.VIDEO in attachedModalities
        val hasAudioAttachment = Modality.AUDIO in attachedModalities

        val analysisScore = countMatches(normalized, analysisVerbsFa) + countMatches(normalized, analysisVerbsEn)
        val createScore = countMatches(normalized, creationVerbsFa) + countMatches(normalized, creationVerbsEn)
        val editScore = countMatches(normalized, editVerbsFa) + countMatches(normalized, editVerbsEn)

        val imageNounScore = countMatches(normalized, imageNounsFa) + countMatches(normalized, imageNounsEn)
        val videoNounScore = countMatches(normalized, videoNounsFa) + countMatches(normalized, videoNounsEn)
        val musicNounScore = countMatches(normalized, musicNounsFa) + countMatches(normalized, musicNounsEn)
        val speechNounScore = countMatches(normalized, speechNounsFa) + countMatches(normalized, speechNounsEn)

        // 3a. Attached media with analysis intent -> keep in multimodal chat analysis
        if (hasVideoAttachment && analysisScore >= createScore) {
            return buildTextDecision(selectedChatModel, MediaIntentType.VIDEO_ANALYSIS, 0.90f)
        }
        if (hasAudioAttachment && analysisScore >= createScore && musicNounScore == 0) {
            return buildTextDecision(selectedChatModel, MediaIntentType.AUDIO_ANALYSIS, 0.90f)
        }

        // 3b. Image editing intent (with attached image OR editing a recently generated image in this chat)
        val wantsImageEdit = (hasImageAttachment && (editScore > 0 || (createScore > 0 && imageNounScore > 0 && analysisScore == 0))) ||
            (hasEditableConversationImage && editScore > 0 && analysisScore == 0 && videoNounScore == 0 && musicNounScore == 0)
        if (wantsImageEdit) {
            return buildImageDecision(
                intent = MediaIntentType.IMAGE_EDIT,
                target = pickImageModel(registryModels, preferredImageModelId),
                wasAutoRouted = true,
                confidence = 0.91f,
                batchCount = 1
            )
        }

        // 3c. Attached image with question/analysis -> multimodal text chat
        if (hasImageAttachment && analysisScore > 0) {
            return buildTextDecision(selectedChatModel, MediaIntentType.TEXT, 0.90f)
        }

        // 3d. Direct media generation intents (must have BOTH media object & creation intent, or strong unambiguous phrasing)
        val imageGenConfidence = scoreMediaIntent(imageNounScore, createScore, analysisScore)
        val videoGenConfidence = scoreMediaIntent(videoNounScore, createScore, analysisScore)
        val musicGenConfidence = scoreMediaIntent(musicNounScore, createScore, analysisScore)
        val speechGenConfidence = scoreMediaIntent(speechNounScore, createScore, analysisScore)

        val maxMediaScore = maxOf(imageGenConfidence, videoGenConfidence, musicGenConfidence, speechGenConfidence)
        if (maxMediaScore >= 0.65f) {
            return when (maxMediaScore) {
                videoGenConfidence -> buildVideoDecision(
                    target = pickVideoModel(registryModels),
                    wasAutoRouted = true,
                    confidence = videoGenConfidence
                )
                musicGenConfidence -> buildMusicDecision(
                    target = pickMusicModel(registryModels),
                    wasAutoRouted = true,
                    confidence = musicGenConfidence
                )
                imageGenConfidence -> buildImageDecision(
                    intent = MediaIntentType.IMAGE,
                    target = pickImageModel(registryModels, preferredImageModelId),
                    wasAutoRouted = true,
                    confidence = imageGenConfidence,
                    batchCount = batchCount
                )
                speechGenConfidence -> buildSpeechDecision(
                    target = pickSpeechModel(registryModels),
                    wasAutoRouted = true,
                    confidence = speechGenConfidence
                )
                else -> buildTextDecision(selectedChatModel, MediaIntentType.TEXT, 0.8f)
            }
        }

        // 4. Default: standard multimodal text chat
        return buildTextDecision(selectedChatModel, MediaIntentType.TEXT, 0.85f)
    }

    fun pickImageModel(registryModels: List<ModelSpec>, preferredId: String? = null): ModelSpec? {
        val capable = registryModels.filter { it.canGenerateImagesDirect() }
        if (capable.isEmpty()) return null
        if (!preferredId.isNullOrBlank()) {
            capable.firstOrNull { it.id == preferredId || it.apiModelId == preferredId }?.let { return it }
        }
        return capable.firstOrNull { it.apiModelId == DEFAULT_IMAGE_MODEL_ID }
            ?: capable.firstOrNull { it.defaultInCategory }
            ?: capable.first()
    }

    fun pickVideoModel(registryModels: List<ModelSpec>): ModelSpec? {
        return registryModels.firstOrNull {
            it.category == AiCategory.VIDEO &&
                Modality.VIDEO in it.outputModalities &&
                it.supportsCapability(ModelCapability.VIDEO_GENERATION)
        } ?: registryModels.firstOrNull { it.category == AiCategory.VIDEO && Modality.VIDEO in it.outputModalities }
    }

    fun pickMusicModel(registryModels: List<ModelSpec>): ModelSpec? {
        return registryModels.firstOrNull {
            it.category == AiCategory.MUSIC &&
                Modality.AUDIO in it.outputModalities &&
                it.supportsCapability(ModelCapability.MUSIC_GENERATION)
        } ?: registryModels.firstOrNull { it.category == AiCategory.MUSIC && Modality.AUDIO in it.outputModalities }
    }

    fun pickSpeechModel(registryModels: List<ModelSpec>): ModelSpec? {
        return registryModels.firstOrNull {
            it.category == AiCategory.AUDIO &&
                Modality.AUDIO in it.outputModalities &&
                it.runtimeChannel == RuntimeChannel.FIREBASE_AI_LOGIC
        }
    }

    private fun buildImageDecision(
        intent: MediaIntentType,
        target: ModelSpec?,
        wasAutoRouted: Boolean,
        confidence: Float,
        batchCount: Int
    ): MediaRoutingDecision {
        if (target == null) {
            return MediaRoutingDecision(
                intent = intent,
                executionStatus = MediaExecutionStatus.NO_CAPABLE_MODEL,
                targetModel = null,
                wasAutoRouted = wasAutoRouted,
                confidence = confidence,
                reasonFa = "هیچ مدل مجاز تولید تصویر در رجیستری فعال نیست.",
                reasonEn = "No image-generation-capable model is available in the active registry."
            )
        }
        val isEdit = intent == MediaIntentType.IMAGE_EDIT
        return MediaRoutingDecision(
            intent = intent,
            executionStatus = MediaExecutionStatus.SUPPORTED_DIRECT_IMAGE,
            targetModel = target,
            wasAutoRouted = wasAutoRouted,
            confidence = confidence,
            reasonFa = if (isEdit) {
                "مسیریابی خودکار به مدل ویرایش/تولید تصویر (${target.apiModelId})"
            } else {
                "مسیریابی به مدل رسمی تولید تصویر (${target.apiModelId})"
            },
            reasonEn = if (isEdit) {
                "Routed to official image editing model (${target.apiModelId})"
            } else {
                "Routed to official image generation model (${target.apiModelId})"
            },
            requestedBatchCount = batchCount
        )
    }

    private fun buildVideoDecision(
        target: ModelSpec?,
        wasAutoRouted: Boolean,
        confidence: Float
    ): MediaRoutingDecision = MediaRoutingDecision(
        intent = MediaIntentType.VIDEO,
        executionStatus = MediaExecutionStatus.BACKEND_NOT_ENABLED_VIDEO,
        targetModel = target,
        wasAutoRouted = wasAutoRouted,
        confidence = confidence,
        reasonFa = "تولید ویدیو با ${target?.apiModelId ?: "veo-3.1-generate-001"} نیازمند Backend اختصاصی Vertex AI و تأیید Billing است و هنوز فعال نشده است.",
        reasonEn = "Video generation via ${target?.apiModelId ?: "veo-3.1-generate-001"} requires a dedicated Vertex AI backend and billing approval, and is not yet enabled."
    )

    private fun buildMusicDecision(
        target: ModelSpec?,
        wasAutoRouted: Boolean,
        confidence: Float
    ): MediaRoutingDecision = MediaRoutingDecision(
        intent = MediaIntentType.MUSIC,
        executionStatus = MediaExecutionStatus.BACKEND_NOT_ENABLED_MUSIC,
        targetModel = target,
        wasAutoRouted = wasAutoRouted,
        confidence = confidence,
        reasonFa = "تولید موسیقی با ${target?.apiModelId ?: "lyria-3-pro-preview"} نیازمند Backend اختصاصی Vertex AI / Cloud Billing است و هنوز فعال نشده است.",
        reasonEn = "Music generation via ${target?.apiModelId ?: "lyria-3-pro-preview"} requires a dedicated Vertex AI backend with billing and is not yet enabled."
    )

    private fun buildSpeechDecision(
        target: ModelSpec?,
        wasAutoRouted: Boolean,
        confidence: Float
    ): MediaRoutingDecision = MediaRoutingDecision(
        intent = MediaIntentType.SPEECH,
        executionStatus = MediaExecutionStatus.SUPPORTED_REDIRECT_TTS,
        targetModel = target,
        wasAutoRouted = wasAutoRouted,
        confidence = confidence,
        reasonFa = "درخواست تولید گفتار/صدا برای استودیو تبدیل متن به گفتار (${target?.apiModelId ?: "gemini-3.8-flash-tts"}) شناسایی شد.",
        reasonEn = "Speech generation request detected for TTS Studio (${target?.apiModelId ?: "gemini-3.8-flash-tts"})."
    )

    private fun buildTextDecision(
        selectedModel: ModelSpec?,
        intent: MediaIntentType,
        confidence: Float
    ): MediaRoutingDecision = MediaRoutingDecision(
        intent = intent,
        executionStatus = MediaExecutionStatus.SUPPORTED_DIRECT_TEXT,
        targetModel = selectedModel,
        wasAutoRouted = false,
        confidence = confidence,
        reasonFa = "پاسخ متنی/چندرسانه‌ای با مدل فعال مکالمه",
        reasonEn = "Text/multimodal response via active chat model"
    )

    private fun scoreMediaIntent(nounScore: Int, createScore: Int, analysisScore: Int): Float {
        if (nounScore <= 0) return 0f
        if (createScore <= 0) return 0f
        if (analysisScore > createScore) return 0.35f
        val base = 0.72f + (nounScore.coerceAtMost(3) * 0.05f) + (createScore.coerceAtMost(2) * 0.05f)
        return base.coerceIn(0f, 0.98f)
    }

    private fun hasEditSignal(normalized: String): Boolean =
        editVerbsFa.any { it in normalized } || editVerbsEn.any { it in normalized }

    private fun countMatches(text: String, tokens: List<String>): Int =
        tokens.count { token -> text.contains(token) }

    private fun extractRequestedBatchCount(normalized: String): Int {
        val patterns = listOf(
            Regex("""(\d)\s*(?:تا|عدد)?\s*(?:عکس|تصویر|طرح|مدل|image|images|photo|photos|variation|variations)"""),
            Regex("""(?:۲|دو)\s*(?:تا|عدد)?\s*(?:عکس|تصویر)"""),
            Regex("""(?:۳|سه)\s*(?:تا|عدد)?\s*(?:عکس|تصویر)"""),
            Regex("""(?:۴|چهار)\s*(?:تا|عدد)?\s*(?:عکس|تصویر)""")
        )
        patterns[0].find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { n ->
            if (n in 2..4) return n
        }
        if (patterns[1].containsMatchIn(normalized)) return 2
        if (patterns[2].containsMatchIn(normalized)) return 3
        if (patterns[3].containsMatchIn(normalized)) return 4
        return 1
    }

    private fun normalizeText(raw: String): String = raw
        .lowercase()
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .replace('\u200C', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()

    const val DEFAULT_IMAGE_MODEL_ID = "gemini-nano-banana-3"
}
