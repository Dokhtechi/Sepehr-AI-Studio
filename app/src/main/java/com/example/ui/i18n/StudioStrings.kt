package com.example.ui.i18n

import androidx.compose.runtime.staticCompositionLocalOf
import com.example.domain.model.AiCategory
import com.example.domain.model.AvailabilityStatus
import com.example.domain.model.BillingTier
import com.example.domain.model.GemmaDeploymentMode
import com.example.domain.model.Modality
import com.example.domain.model.RegistrySource
import com.example.domain.model.RuntimeChannel
import com.example.domain.model.TargetPhase

data class StudioStrings(
    val isPersian: Boolean,
    val appName: String,
    val appSubtitle: String,
    val phaseOneBadge: String,
    val signInTitle: String,
    val signInSubtitle: String,
    val signInButton: String,
    val signInLoading: String,
    val signInCancelled: String,
    val signInSecurityNote: String,
    val signOut: String,
    val signedInAs: String,
    val modelHubTitle: String,
    val allCategories: String,
    val searchPlaceholder: String,
    val clearFilters: String,
    val favoritesOnly: String,
    val filterModality: String,
    val filterAvailability: String,
    val allFilter: String,
    val noModelsTitle: String,
    val noModelsSubtitle: String,
    val modelsCountFormat: (Int) -> String,
    val defaultBadge: String,
    val contextLabel: String,
    val streamingLabel: String,
    val toolsLabel: String,
    val structuredJsonLabel: String,
    val thinkingLevelsLabel: String,
    val modelDetailsTitle: String,
    val modelIdLabel: String,
    val apiModelIdLabel: String,
    val copiedToClipboard: String,
    val copyAction: String,
    val favoriteAdd: String,
    val favoriteRemove: String,
    val favoriteSaved: String,
    val favoriteRemoved: String,
    val favoriteErrorPrefix: String,
    val sectionOverview: String,
    val sectionCapabilities: String,
    val sectionModalities: String,
    val inputModalities: String,
    val outputModalities: String,
    val sectionAccessAndBilling: String,
    val availabilityLabel: String,
    val runtimeChannelLabel: String,
    val billingTierLabel: String,
    val costDetailsLabel: String,
    val limitsLabel: String,
    val officialApiLabel: String,
    val sectionAgentsArchitecture: String,
    val agentsNotStandaloneNote: String,
    val hostModelsLabel: String,
    val orchestrationPatternLabel: String,
    val supportedToolsLabel: String,
    val sectionGemmaArchitecture: String,
    val gemmaDeploymentModeLabel: String,
    val gemmaRuntimeStackLabel: String,
    val gemmaArtifactFormatLabel: String,
    val gemmaHardwareReqLabel: String,
    val gemmaPrivacyLabel: String,
    val sectionBackendArchitecture: String,
    val backendRequiredExplanation: String,
    val backendStatusNotConfigured: String,
    val sectionExecutionRoadmap: String,
    val phaseStatusNote: String,
    val settingsTitle: String,
    val settingsAppearance: String,
    val themeDark: String,
    val themeLight: String,
    val themeSystem: String,
    val settingsLanguage: String,
    val languagePersian: String,
    val languageEnglish: String,
    val settingsRegistrySection: String,
    val registrySourceLabel: String,
    val registryVersionLabel: String,
    val registryUpdatedAtLabel: String,
    val registryUrlHint: String,
    val registryRefreshButton: String,
    val registryResetButton: String,
    val registryRefreshSuccess: String,
    val registryResetSuccess: String,
    val settingsInfrastructureSection: String,
    val firebaseAiLogicStatus: String,
    val appCheckActive: String,
    val appCheckPending: String,
    val firestoreSyncActive: String,
    val quotaPolicyLabel: String,
    val settingsUsageMonitorSection: String,
    val usageStandardRequestsLabel: String,
    val usageSearchGroundingLabel: String,
    val usageHttp429Label: String,
    val usageSearchQuotaHitsLabel: String,
    val usageLastModelLabel: String,
    val usageApiTokensLabel: String,
    val usageTokensNotReported: String,
    val usageBillingStatusLabel: String,
    val usageBillingConsoleNotice: String,
    val usageResetButton: String,
    val settingsAccountSection: String,
    val backContentDescription: String,
    val settingsContentDescription: String,
    val refreshContentDescription: String,
    val dismissError: String,
    val retryAction: String
) {
    fun categoryLabel(category: AiCategory): String = when (category) {
        AiCategory.GEMINI -> if (isPersian) "جمینای" else "Gemini"
        AiCategory.LIVE -> if (isPersian) "لایو" else "Live"
        AiCategory.IMAGES -> if (isPersian) "تصویر" else "Images"
        AiCategory.VIDEO -> if (isPersian) "ویدئو" else "Video"
        AiCategory.AUDIO -> if (isPersian) "صوت" else "Audio"
        AiCategory.MUSIC -> if (isPersian) "موسیقی" else "Music"
        AiCategory.AGENTS -> if (isPersian) "عامل‌ها" else "Agents"
        AiCategory.GEMMA -> if (isPersian) "جما" else "Gemma"
    }

    fun modalityLabel(modality: Modality): String = when (modality) {
        Modality.TEXT -> if (isPersian) "متن" else "Text"
        Modality.IMAGE -> if (isPersian) "تصویر" else "Image"
        Modality.AUDIO -> if (isPersian) "صوت" else "Audio"
        Modality.VIDEO -> if (isPersian) "ویدئو" else "Video"
        Modality.DOCUMENT -> if (isPersian) "سند" else "Document"
        Modality.TOOL_CALL -> if (isPersian) "فراخوانی ابزار" else "Tool Call"
    }

    fun availabilityLabel(status: AvailabilityStatus): String = when (status) {
        AvailabilityStatus.AVAILABLE_NOW -> if (isPersian) "آماده اجرا" else "Available"
        AvailabilityStatus.PREVIEW -> if (isPersian) "پیش‌نمایش" else "Preview"
        AvailabilityStatus.BACKEND_REQUIRED -> if (isPersian) "نیازمند Backend" else "Backend Required"
        AvailabilityStatus.ON_DEVICE_DOWNLOAD -> if (isPersian) "دانلود محلی" else "On-Device Bundle"
    }

    fun runtimeChannelLabel(channel: RuntimeChannel): String = when (channel) {
        RuntimeChannel.FIREBASE_AI_LOGIC -> "Firebase AI Logic + App Check"
        RuntimeChannel.CAPABILITY_LAYER ->
            if (isPersian) "لایه ابزار و Function Calling روی جمینای"
            else "Function Calling Layer on Gemini"
        RuntimeChannel.BACKEND_REQUIRED ->
            if (isPersian) "پروکسی Backend (Vertex AI / Gemini API)"
            else "Secured Backend Proxy (Vertex AI / Gemini API)"
        RuntimeChannel.ON_DEVICE_LITERT ->
            if (isPersian) "اجرای آفلاین روی دستگاه (LiteRT / MediaPipe)"
            else "Local On-Device Runtime (LiteRT / MediaPipe)"
        RuntimeChannel.CLOUD_VERTEX_MAAS ->
            if (isPersian) "میزبانی ابری (Vertex AI Model Garden MaaS)"
            else "Cloud Hosted (Vertex AI Model Garden MaaS)"
    }

    fun billingTierLabel(tier: BillingTier): String = when (tier) {
        BillingTier.FREEMIUM_BLAZE ->
            if (isPersian) "سهمیه رایگان + پلن Blaze" else "Free Quota + Blaze"
        BillingTier.LOW_COST_FREE_TIER ->
            if (isPersian) "اقتصادی / سهمیه رایگان" else "Low-Cost / Free Tier"
        BillingTier.BLAZE_REQUIRED ->
            if (isPersian) "نیازمند پلن Blaze" else "Blaze Plan Required"
        BillingTier.ENTERPRISE_BACKEND ->
            if (isPersian) "مصرفی ابری (Backend / Vertex AI)" else "Pay-as-you-go Backend"
        BillingTier.FREE_LOCAL ->
            if (isPersian) "کاملاً رایگان (محلی)" else "100% Free (On-Device)"
    }

    fun targetPhaseLabel(phase: TargetPhase): String = when (phase) {
        TargetPhase.PHASE_2_GEMINI ->
            if (isPersian) "فاز ۲: محیط اجرای جمینای چندوجهی" else "Phase 2: Gemini Multimodal Playground"
        TargetPhase.PHASE_3_LIVE_AUDIO ->
            if (isPersian) "فاز ۳: مکالمه زنده (Live) و صوت/TTS" else "Phase 3: Live Voice & Audio/TTS Studio"
        TargetPhase.PHASE_4_IMAGES ->
            if (isPersian) "فاز ۴: استودیو تولید و ویرایش تصویر" else "Phase 4: Image Generation & Editing Studio"
        TargetPhase.PHASE_5_VIDEO_MUSIC_AGENTS ->
            if (isPersian) "فاز ۵: ویدئو، موسیقی و عامل‌های ابزارمحور" else "Phase 5: Video, Music & Tool Agents"
        TargetPhase.PHASE_6_GEMMA ->
            if (isPersian) "فاز ۶: اجرای محلی/ابری Gemma و همگام‌سازی" else "Phase 6: Gemma Local/Cloud & Sync"
    }

    fun gemmaModeLabel(mode: GemmaDeploymentMode): String = when (mode) {
        GemmaDeploymentMode.LOCAL_ON_DEVICE ->
            if (isPersian) "اجرای محلی روی گوشی (آفلاین)" else "Local On-Device (Offline)"
        GemmaDeploymentMode.CLOUD_HOSTED ->
            if (isPersian) "میزبانی ابری (Vertex AI MaaS)" else "Cloud Hosted (Vertex AI MaaS)"
    }

    fun registrySourceLabel(source: RegistrySource): String = when (source) {
        RegistrySource.BUNDLED_ASSET ->
            if (isPersian) "نسخه رسمی درون‌برنامه‌ای (Assets)" else "Bundled Official Snapshot"
        RegistrySource.CACHED_REMOTE ->
            if (isPersian) "نسخه به‌روزرسانی‌شده کش محلی" else "Cached Remote Catalog"
        RegistrySource.LIVE_REMOTE ->
            if (isPersian) "به‌روزرسانی زنده از سرور HTTPS" else "Live Remote HTTPS Catalog"
    }

    companion object {
        val Persian = StudioStrings(
            isPersian = true,
            appName = "AI Studio Mobile",
            appSubtitle = "مرکز یکپارچه مدل‌های رسمی Google AI Studio",
            phaseOneBadge = "فاز ۱: رجیستری و مرکز مدل‌ها",
            signInTitle = "ورود به AI Studio Mobile",
            signInSubtitle = "برای همگام‌سازی مدل‌های برگزیده و دسترسی امن به سرویس‌های Firebase AI Logic با حساب گوگل وارد شوید.",
            signInButton = "ورود با حساب گوگل",
            signInLoading = "در حال احراز هویت امن…",
            signInCancelled = "ورود توسط کاربر لغو شد.",
            signInSecurityNote = "احراز هویت با Google Credential Manager و محافظت Firebase App Check؛ بدون ذخیره کلید API در کلاینت.",
            signOut = "خروج از حساب",
            signedInAs = "کاربر واردشده",
            modelHubTitle = "مرکز مدل‌ها",
            allCategories = "همه دسته‌ها",
            searchPlaceholder = "جستجو در نام، شناسه یا قابلیت مدل‌ها…",
            clearFilters = "پاک کردن فیلترها",
            favoritesOnly = "برگزیده‌ها",
            filterModality = "رسانه",
            filterAvailability = "دسترسی",
            allFilter = "همه",
            noModelsTitle = "مدلی با این فیلتر یافت نشد",
            noModelsSubtitle = "عبارت جستجو یا فیلترهای فعال را تغییر دهید تا همه مدل‌های رجیستری نمایش داده شوند.",
            modelsCountFormat = { count -> "$count مدل در فهرست" },
            defaultBadge = "پیش‌فرض",
            contextLabel = "پنجره زمینه",
            streamingLabel = "استریمینگ",
            toolsLabel = "ابزار / Function Calling",
            structuredJsonLabel = "خروجی JSON",
            thinkingLevelsLabel = "سطوح استدلال (Thinking)",
            modelDetailsTitle = "مشخصات فنی مدل",
            modelIdLabel = "شناسه رجیستری",
            apiModelIdLabel = "شناسه رسمی API",
            copiedToClipboard = "شناسه مدل کپی شد",
            copyAction = "کپی شناسه",
            favoriteAdd = "افزودن به برگزیده‌ها",
            favoriteRemove = "حذف از برگزیده‌ها",
            favoriteSaved = "در علاقه‌مندی‌های ابری ذخیره شد",
            favoriteRemoved = "از علاقه‌مندی‌ها حذف شد",
            favoriteErrorPrefix = "خطا در همگام‌سازی برگزیده‌ها: ",
            sectionOverview = "معرفی و کاربرد",
            sectionCapabilities = "قابلیت‌های فنی",
            sectionModalities = "ورودی‌ها و خروجی‌ها",
            inputModalities = "ورودی‌های مجاز",
            outputModalities = "خروجی‌ها",
            sectionAccessAndBilling = "دسترسی، هزینه و محدودیت‌ها",
            availabilityLabel = "وضعیت دسترسی",
            runtimeChannelLabel = "کانال اجرا",
            billingTierLabel = "سطح هزینه",
            costDetailsLabel = "توضیحات هزینه",
            limitsLabel = "محدودیت‌های فنی",
            officialApiLabel = "واسط رسمی API / SDK",
            sectionAgentsArchitecture = "معماری Agent (مبتنی بر ابزار، نه مدل مستقل)",
            agentsNotStandaloneNote = "در AI Studio Mobile، قابلیت Agents به عنوان لایه هماهنگ‌کننده Function Calling و Schema ابزارها روی مدل‌های میزبان جمینای طراحی شده است.",
            hostModelsLabel = "مدل‌های میزبان",
            orchestrationPatternLabel = "الگوی هماهنگی",
            supportedToolsLabel = "ابزارهای پیش‌بینی‌شده",
            sectionGemmaArchitecture = "معماری اجرای Gemma",
            gemmaDeploymentModeLabel = "روش استقرار",
            gemmaRuntimeStackLabel = "پشته اجرایی",
            gemmaArtifactFormatLabel = "قالب بسته مدل",
            gemmaHardwareReqLabel = "نیازمندی سخت‌افزار",
            gemmaPrivacyLabel = "حریم خصوصی و اجرا",
            sectionBackendArchitecture = "معماری Backend برای مدل‌های رسانه‌ای",
            backendRequiredExplanation = "این مدل به دلیل پردازش ناهمگام طولانی (LRO) و امنیت کلیدها، از طریق Backend اختصاصی و Cloud Storage فراخوانی می‌شود و هیچ خروجی جعلی تولید نمی‌کند.",
            backendStatusNotConfigured = "وضعیت سرور Backend: پیکربندی نشده (آماده اتصال در فاز ۵)",
            sectionExecutionRoadmap = "وضعیت محیط اجرا",
            phaseStatusNote = "فاز ۱ به رجیستری پویا، بررسی کامل مدل‌ها و مدیریت برگزیده‌های ابری اختصاص دارد. محیط اجرای مستقیم این دسته در فاز مربوطه فعال می‌شود:",
            settingsTitle = "تنظیمات محیط استودیو",
            settingsAppearance = "ظاهر و تم",
            themeDark = "تاریک",
            themeLight = "روشن",
            themeSystem = "سیستم",
            settingsLanguage = "زبان و جهت چیدمان",
            languagePersian = "فارسی (RTL)",
            languageEnglish = "English (LTR)",
            settingsRegistrySection = "منبع قابل به‌روزرسانی Model Registry",
            registrySourceLabel = "منبع فعلی",
            registryVersionLabel = "نسخه کاتالوگ",
            registryUpdatedAtLabel = "تاریخ به‌روزرسانی",
            registryUrlHint = "آدرس HTTPS فایل JSON رجیستری (اختیاری)",
            registryRefreshButton = "دریافت از سرور",
            registryResetButton = "بازگشت به نسخه رسمی",
            registryRefreshSuccess = "فهرست مدل‌ها با موفقیت به‌روزرسانی شد",
            registryResetSuccess = "نسخه رسمی درون‌برنامه‌ای بازیابی شد",
            settingsInfrastructureSection = "وضعیت زیرساخت و امنیت",
            firebaseAiLogicStatus = "اتصال Firebase AI Logic",
            appCheckActive = "فعال و پیکربندی‌شده",
            appCheckPending = "در انتظار تأیید",
            firestoreSyncActive = "متصل به پایگاه‌داده ابری Firestore",
            quotaPolicyLabel = "سیاست درخواست: استریمینگ + Backoff نمایی با Jitter + کنترل سهمیه کلاینت (۳۰/دقیقه)",
            settingsUsageMonitorSection = "پایشگر مصرف واقعی API (Usage Monitor)",
            usageStandardRequestsLabel = "درخواست‌های عادی Gemini",
            usageSearchGroundingLabel = "درخواست‌های جستجوی زنده (Search Grounding)",
            usageHttp429Label = "خطاهای HTTP 429 (محدودیت نرخ)",
            usageSearchQuotaHitsLabel = "اتمام سهمیه جستجوی وب",
            usageLastModelLabel = "آخرین مدل استفاده‌شده",
            usageApiTokensLabel = "توکن‌های گزارش‌شده توسط API",
            usageTokensNotReported = "هنوز توسط API گزارش نشده (بدون تخمین ساختگی)",
            usageBillingStatusLabel = "وضعیت Billing و اعتبار کلود",
            usageBillingConsoleNotice = "پروژه gen-lang-client-0767520057 · اعتبار و Billing از SDK کلاینت قابل خواندن نیست و باید در Google Cloud Console بررسی شود.",
            usageResetButton = "بازنشانی شمارنده‌ها",
            settingsAccountSection = "حساب کاربری گوگل",
            backContentDescription = "بازگشت",
            settingsContentDescription = "تنظیمات",
            refreshContentDescription = "به‌روزرسانی",
            dismissError = "بستن",
            retryAction = "تلاش مجدد"
        )

        val English = StudioStrings(
            isPersian = false,
            appName = "AI Studio Mobile",
            appSubtitle = "Unified Hub for Official Google AI Studio Models",
            phaseOneBadge = "Phase 1: Model Registry & Hub",
            signInTitle = "Sign in to AI Studio Mobile",
            signInSubtitle = "Sign in with Google to sync favorite models to Firestore and access Firebase AI Logic securely.",
            signInButton = "Sign in with Google",
            signInLoading = "Authenticating securely…",
            signInCancelled = "Sign-in was cancelled.",
            signInSecurityNote = "Protected by Google Credential Manager & Firebase App Check. Zero hardcoded client API keys.",
            signOut = "Sign Out",
            signedInAs = "Signed in as",
            modelHubTitle = "Model Hub",
            allCategories = "All",
            searchPlaceholder = "Search model names, IDs, or capabilities…",
            clearFilters = "Clear Filters",
            favoritesOnly = "Favorites",
            filterModality = "Modality",
            filterAvailability = "Availability",
            allFilter = "All",
            noModelsTitle = "No matching models",
            noModelsSubtitle = "Adjust your search query or active filters to browse the full catalog.",
            modelsCountFormat = { count -> "$count models in catalog" },
            defaultBadge = "Default",
            contextLabel = "Context Window",
            streamingLabel = "Streaming",
            toolsLabel = "Function Calling",
            structuredJsonLabel = "JSON Schema",
            thinkingLevelsLabel = "Thinking Levels",
            modelDetailsTitle = "Model Specification",
            modelIdLabel = "Registry ID",
            apiModelIdLabel = "Official API Model ID",
            copiedToClipboard = "Model ID copied",
            copyAction = "Copy ID",
            favoriteAdd = "Add to Favorites",
            favoriteRemove = "Remove Favorite",
            favoriteSaved = "Saved to cloud favorites",
            favoriteRemoved = "Removed from favorites",
            favoriteErrorPrefix = "Favorite sync failed: ",
            sectionOverview = "Overview",
            sectionCapabilities = "Technical Capabilities",
            sectionModalities = "Modalities",
            inputModalities = "Input Modalities",
            outputModalities = "Output Modalities",
            sectionAccessAndBilling = "Availability, Billing & Limits",
            availabilityLabel = "Availability",
            runtimeChannelLabel = "Runtime Channel",
            billingTierLabel = "Billing Tier",
            costDetailsLabel = "Pricing Notes",
            limitsLabel = "Limits & Constraints",
            officialApiLabel = "Official API / SDK",
            sectionAgentsArchitecture = "Agents Architecture (Capability Layer, Not Standalone Model)",
            agentsNotStandaloneNote = "In AI Studio Mobile, Agents are engineered as a structured Function Calling & tool orchestration layer running on top of host Gemini models.",
            hostModelsLabel = "Host Gemini Models",
            orchestrationPatternLabel = "Orchestration Pattern",
            supportedToolsLabel = "Tool Capabilities",
            sectionGemmaArchitecture = "Gemma Deployment Architecture",
            gemmaDeploymentModeLabel = "Deployment Mode",
            gemmaRuntimeStackLabel = "Runtime Stack",
            gemmaArtifactFormatLabel = "Artifact Format",
            gemmaHardwareReqLabel = "Hardware Requirements",
            gemmaPrivacyLabel = "Privacy & Execution",
            sectionBackendArchitecture = "Backend Media Architecture",
            backendRequiredExplanation = "Because this model requires asynchronous Long-Running Operations (LRO) and Cloud Storage delivery, it connects via a secured Backend contract and never generates mock outputs.",
            backendStatusNotConfigured = "Backend Proxy Status: Not configured (Contract ready for Phase 5)",
            sectionExecutionRoadmap = "Execution Readiness",
            phaseStatusNote = "Phase 1 establishes the updatable Model Registry, detailed catalog inspection, and cloud-synced favorites. Direct interactive runtime opens in its dedicated phase:",
            settingsTitle = "Studio Settings",
            settingsAppearance = "Appearance & Theme",
            themeDark = "Dark",
            themeLight = "Light",
            themeSystem = "System",
            settingsLanguage = "Language & Direction",
            languagePersian = "فارسی (RTL)",
            languageEnglish = "English (LTR)",
            settingsRegistrySection = "Updatable Model Registry Source",
            registrySourceLabel = "Active Source",
            registryVersionLabel = "Catalog Version",
            registryUpdatedAtLabel = "Last Updated",
            registryUrlHint = "Remote HTTPS Registry JSON URL (Optional)",
            registryRefreshButton = "Fetch Remote",
            registryResetButton = "Reset to Bundled",
            registryRefreshSuccess = "Model registry updated successfully",
            registryResetSuccess = "Restored official bundled catalog",
            settingsInfrastructureSection = "Infrastructure & Security",
            firebaseAiLogicStatus = "Firebase AI Logic",
            appCheckActive = "Configured & Active",
            appCheckPending = "Pending Attestation",
            firestoreSyncActive = "Connected to Cloud Firestore",
            quotaPolicyLabel = "Request Policy: Streaming + Exponential Backoff with Jitter + Client Quota Guard (30 RPM)",
            settingsUsageMonitorSection = "Real API Usage Monitor",
            usageStandardRequestsLabel = "Standard Gemini Requests",
            usageSearchGroundingLabel = "Google Search Grounding Requests",
            usageHttp429Label = "HTTP 429 Rate-Limit Errors",
            usageSearchQuotaHitsLabel = "Search Quota Exhaustions",
            usageLastModelLabel = "Last Active Model",
            usageApiTokensLabel = "API-Reported Tokens",
            usageTokensNotReported = "Not reported by API yet (no fabricated estimates)",
            usageBillingStatusLabel = "Billing & Cloud Credit Status",
            usageBillingConsoleNotice = "Project gen-lang-client-0767520057 · Billing/credits are not readable from client SDK; verify in Google Cloud Console.",
            usageResetButton = "Reset Counters",
            settingsAccountSection = "Google Account",
            backContentDescription = "Navigate back",
            settingsContentDescription = "Settings",
            refreshContentDescription = "Refresh",
            dismissError = "Dismiss",
            retryAction = "Retry"
        )
    }
}

val LocalStudioStrings = staticCompositionLocalOf { StudioStrings.Persian }
