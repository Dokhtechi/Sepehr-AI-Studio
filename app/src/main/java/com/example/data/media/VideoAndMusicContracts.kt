package com.example.data.media

/**
 * Official Phase 4.2 architectural contracts for Video Generation (Veo) and Music Generation (Lyria).
 *
 * Official Google API status (audited 2026):
 * - Veo (`veo-3.1-generate-001`) and Lyria (`lyria-3-pro-preview`, `lyria-3-clip-preview`) are NOT
 *   directly callable from the Firebase AI Logic Android client SDK.
 * - Both require an authenticated Vertex AI / Google Cloud backend proxy (Cloud Run or Cloud Functions),
 *   Cloud Storage for generated media delivery, and Cloud Billing approval.
 *
 * Honesty & billing compliance guarantee:
 * - No paid cloud service is activated without explicit user approval.
 * - Neither contract fabricates mock video/audio nor falls back to generating a text prompt.
 */

enum class VideoGenerationMode {
    TEXT_TO_VIDEO,
    IMAGE_TO_VIDEO
}

enum class VideoDurationOption(val seconds: Int) {
    SEC_4(4),
    SEC_6(6),
    SEC_8(8)
}

enum class VideoAspectRatioOption(val wireLabel: String) {
    LANDSCAPE_16_9("16:9"),
    PORTRAIT_9_16("9:16")
}

data class VideoGenerationRequestSpec(
    val modelId: String = "veo-3.1-generate-001",
    val mode: VideoGenerationMode = VideoGenerationMode.TEXT_TO_VIDEO,
    val prompt: String,
    val duration: VideoDurationOption = VideoDurationOption.SEC_6,
    val aspectRatio: VideoAspectRatioOption = VideoAspectRatioOption.LANDSCAPE_16_9,
    val sourceImagePath: String? = null
)

enum class MusicVocalMode {
    INSTRUMENTAL,
    WITH_LYRICS
}

data class MusicGenerationRequestSpec(
    val modelId: String = "lyria-3-pro-preview",
    val prompt: String,
    val vocalMode: MusicVocalMode = MusicVocalMode.INSTRUMENTAL,
    val genre: String = "Ambient",
    val mood: String = "Calm",
    val instruments: List<String> = emptyList(),
    val durationSeconds: Int = 30
)

enum class OfficialMediaBackendStatus {
    NOT_ENABLED_BACKEND_REQUIRED,
    QUEUED,
    GENERATING,
    COMPLETED,
    FAILED
}

data class MediaBackendJobStatus(
    val status: OfficialMediaBackendStatus,
    val modelId: String,
    val mediaType: String,
    val titleFa: String,
    val titleEn: String,
    val explanationFa: String,
    val explanationEn: String,
    val requirementsFa: List<String>,
    val requirementsEn: List<String>,
    val operationId: String? = null,
    val outputUri: String? = null
)

interface OfficialVideoMusicService {
    fun isVideoBackendConfigured(): Boolean
    fun isMusicBackendConfigured(): Boolean
    suspend fun submitVideoGeneration(spec: VideoGenerationRequestSpec): MediaBackendJobStatus
    suspend fun submitMusicGeneration(spec: MusicGenerationRequestSpec): MediaBackendJobStatus
}

class UnactivatedVertexMediaService : OfficialVideoMusicService {

    override fun isVideoBackendConfigured(): Boolean = false
    override fun isMusicBackendConfigured(): Boolean = false

    override suspend fun submitVideoGeneration(spec: VideoGenerationRequestSpec): MediaBackendJobStatus {
        return MediaBackendJobStatus(
            status = OfficialMediaBackendStatus.NOT_ENABLED_BACKEND_REQUIRED,
            modelId = spec.modelId,
            mediaType = "VIDEO",
            titleFa = "تولید ویدیو (${spec.modelId}) هنوز فعال نشده است",
            titleEn = "Video generation (${spec.modelId}) is not yet enabled",
            explanationFa = "مدل رسمی Veo در SDK کلاینت Firebase AI Logic به‌صورت مستقیم پشتیبانی نمی‌شود و برای اجرای واقعی، بدون ساخت خروجی نمایشی، به Backend اختصاصی Vertex AI و تأیید هزینه (Billing) نیاز دارد.",
            explanationEn = "Official Veo models are not directly exposed in the client Firebase AI Logic SDK. Real execution requires a dedicated Vertex AI backend proxy and explicit billing approval.",
            requirementsFa = listOf(
                "فعال‌سازی Vertex AI API و سرویس Backend اختصاصی (Cloud Run یا Cloud Functions)",
                "اتصال Cloud Storage برای نگهداری امن فایل‌های ویدیویی تولیدشده (LRO)",
                "تأیید رسمی شما برای فعال‌سازی Billing پرداخت‌به‌ازای‌مصرف (Pay-as-you-go)",
                "مشخصات درخواستی ثبت‌شده: ${spec.mode.name} · ${spec.duration.seconds} ثانیه · نسبت ${spec.aspectRatio.wireLabel}"
            ),
            requirementsEn = listOf(
                "Enable Vertex AI API + dedicated authenticated backend (Cloud Run / Cloud Functions)",
                "Attach Cloud Storage bucket for long-running video operation (LRO) delivery",
                "Explicit user approval for Pay-as-you-go Cloud Billing",
                "Captured spec: ${spec.mode.name} · ${spec.duration.seconds}s · aspect ${spec.aspectRatio.wireLabel}"
            )
        )
    }

    override suspend fun submitMusicGeneration(spec: MusicGenerationRequestSpec): MediaBackendJobStatus {
        return MediaBackendJobStatus(
            status = OfficialMediaBackendStatus.NOT_ENABLED_BACKEND_REQUIRED,
            modelId = spec.modelId,
            mediaType = "MUSIC",
            titleFa = "تولید موسیقی (${spec.modelId}) هنوز فعال نشده است",
            titleEn = "Music generation (${spec.modelId}) is not yet enabled",
            explanationFa = "مدل رسمی Lyria 3 در SDK کلاینت Firebase AI Logic به‌صورت مستقیم پشتیبانی نمی‌شود و برای تولید واقعی فایل موسیقی (به‌جای پرامپت متنی نمایشی) نیازمند Backend اختصاصی Vertex AI / Gemini API و تأیید Billing است.",
            explanationEn = "Official Lyria 3 models are not directly callable from the client Firebase AI Logic SDK. Real music audio synthesis requires a dedicated Vertex AI / server backend and billing approval.",
            requirementsFa = listOf(
                "راه‌اندازی Proxy امن سمت سرور برای فراخوانی رسمی Lyria 3",
                "ذخیره‌سازی فایل صوتی خروجی و پخش/دانلود امن درون برنامه",
                "تأیید رسمی شما برای فعال‌سازی Cloud Billing",
                "مشخصات درخواستی ثبت‌شده: ${spec.vocalMode.name} · سبک ${spec.genre} · حال‌وهوا ${spec.mood} · ${spec.durationSeconds} ثانیه"
            ),
            requirementsEn = listOf(
                "Deploy authenticated server proxy for official Lyria 3 audio generation",
                "Store and stream generated music audio securely in-app",
                "Explicit user approval for Cloud Billing",
                "Captured spec: ${spec.vocalMode.name} · genre ${spec.genre} · mood ${spec.mood} · ${spec.durationSeconds}s"
            )
        )
    }
}
