package com.example.ui.i18n

import com.example.domain.model.GeminiErrorCategory
import com.example.ui.playground.ProcessingPhase

data class PlaygroundStrings(
    val isPersian: Boolean,
    val tabHub: String,
    val tabPlayground: String,
    val openInPlayground: String,
    val playgroundTitle: String,
    val newChat: String,
    val historyTitle: String,
    val searchHistoryPlaceholder: String,
    val noHistoryTitle: String,
    val noHistorySubtitle: String,
    val renameConversation: String,
    val deleteConversation: String,
    val renameDialogTitle: String,
    val conversationTitleHint: String,
    val saveAction: String,
    val cancelAction: String,
    val deleteConfirmTitle: String,
    val deleteConfirmMessage: String,
    val deleteAction: String,
    val selectGeminiModel: String,
    val promptPlaceholder: String,
    val sendContentDescription: String,
    val stopContentDescription: String,
    val attachContentDescription: String,
    val attachPhotosVideos: String,
    val attachDocumentsMedia: String,
    val removeAttachment: String,
    val copyResponse: String,
    val shareResponse: String,
    val copyCode: String,
    val formatJson: String,
    val copiedNotice: String,
    val failoverBadge: String,
    val stoppedPartialBadge: String,
    val retryButton: String,
    val switchAndRetryFormat: (String) -> String,
    val emptyWelcomeTitle: String,
    val emptyWelcomeSubtitle: String,
    val starterPrompts: List<String>,
    val settingsSheetTitle: String,
    val modelSectionLabel: String,
    val temperatureLabel: String,
    val topPLabel: String,
    val topKLabel: String,
    val maxTokensLabel: String,
    val thinkingLevelLabel: String,
    val thinkingUnsupportedNote: String,
    val systemInstructionLabel: String,
    val systemInstructionHint: String,
    val googleSearchLabel: String,
    val googleSearchSubtitle: String,
    val googleSearchActiveTag: String,
    val searchModeAutoLabel: String,
    val searchModeOnLabel: String,
    val searchModeOffLabel: String,
    val searchToggleContentDescription: String,
    val recordVoiceContentDescription: String,
    val cancelVoiceRecording: String,
    val sendVoiceMessage: String,
    val recordingVoiceLabel: String,
    val micPermissionDeniedNotice: String,
    val resetDefaultsAction: String,
    val statusReadyInline: String,
    val statusUploading: String,
    val statusUploadedCloud: String,
    val statusTooLarge: String,
    val statusUnsupported: String,
    val messagesCountFormat: (Int) -> String
) {
    fun phaseLabel(phase: ProcessingPhase): String = when (phase) {
        ProcessingPhase.IDLE -> ""
        ProcessingPhase.PREPARING_MEDIA ->
            if (isPersian) "در حال آماده‌سازی فایل‌های پیوست…" else "Preparing attachments…"
        ProcessingPhase.UPLOADING_MEDIA ->
            if (isPersian) "در حال آپلود فایل به فضای ابری…" else "Uploading attachment…"
        ProcessingPhase.CONNECTING ->
            if (isPersian) "در حال اتصال به Gemini…" else "Connecting to Gemini…"
        ProcessingPhase.STREAMING ->
            if (isPersian) "در حال دریافت پاسخ زنده (Streaming)…" else "Streaming response…"
        ProcessingPhase.GENERATING_IMAGE ->
            if (isPersian) "در حال تولید تصویر با Nano Banana…" else "Generating image with Nano Banana…"
    }

    fun errorTitle(category: GeminiErrorCategory): String = when (category) {
        GeminiErrorCategory.NETWORK ->
            if (isPersian) "خطای اتصال اینترنت" else "Network Error"
        GeminiErrorCategory.AUTH ->
            if (isPersian) "خطای احراز هویت" else "Authentication Error"
        GeminiErrorCategory.PERMISSION_DENIED ->
            if (isPersian) "عدم دسترسی یا خطای App Check" else "Permission / App Check Denied"
        GeminiErrorCategory.SEARCH_GROUNDING_QUOTA ->
            if (isPersian) "سهمیه جستجوی زنده گوگل پر شده است" else "Google Search Grounding Quota Reached"
        GeminiErrorCategory.QUOTA_EXCEEDED ->
            if (isPersian) "سهمیه مدل Gemini تکمیل شده است" else "Gemini Model Quota Exceeded"
        GeminiErrorCategory.RATE_LIMIT ->
            if (isPersian) "محدودیت نرخ لحظه‌ای (HTTP 429)" else "Rate Limit Reached (HTTP 429)"
        GeminiErrorCategory.BILLING_REQUIRED ->
            if (isPersian) "نیازمند بررسی Billing / اعتبار پروژه" else "Billing or Credit Verification Required"
        GeminiErrorCategory.MODEL_NOT_FOUND ->
            if (isPersian) "مدل انتخاب‌شده در دسترس نیست" else "Model Not Found"
        GeminiErrorCategory.UNSUPPORTED_MEDIA ->
            if (isPersian) "فرمت فایل پشتیبانی نمی‌شود" else "Unsupported Media"
        GeminiErrorCategory.FILE_TOO_LARGE ->
            if (isPersian) "حجم فایل بیش از حد مجاز است" else "File Too Large"
        GeminiErrorCategory.TIMEOUT ->
            if (isPersian) "اتمام زمان انتظار پاسخ (Timeout)" else "Request Timed Out"
        GeminiErrorCategory.SERVER_ERROR ->
            if (isPersian) "خطای موقت سرور گوگل" else "Gemini Server Error"
        GeminiErrorCategory.UNKNOWN ->
            if (isPersian) "خطا در اجرای درخواست" else "Request Failed"
    }

    fun errorDescription(category: GeminiErrorCategory): String = when (category) {
        GeminiErrorCategory.NETWORK ->
            if (isPersian) "اتصال شبکه برقرار نیست. اینترنت دستگاه را بررسی کنید و دوباره تلاش نمایید."
            else "Unable to reach Google servers. Check your internet connection and retry."
        GeminiErrorCategory.AUTH ->
            if (isPersian) "نشست کاربری گوگل منقضی شده است. از تنظیمات دوباره وارد شوید."
            else "Your Google session expired. Sign in again from Settings."
        GeminiErrorCategory.PERMISSION_DENIED ->
            if (isPersian) "درخواست توسط App Check یا مجوزهای پروژه رد شد. پیکربندی Firebase App Check را بررسی کنید."
            else "Request rejected by App Check or project permissions. Verify App Check attestation."
        GeminiErrorCategory.SEARCH_GROUNDING_QUOTA ->
            if (isPersian) "سهمیه ابزار جستجوی وب گوگل موقتاً تکمیل شده است. گفت‌وگوی عادی با Gemini بدون جستجوی وب همچنان در دسترس است؛ می‌توانید حالت جستجو را روی خاموش یا هوشمند بگذارید."
            else "Google Search Grounding quota is temporarily reached. Standard Gemini chat remains available; switch Search to Off or Auto."
        GeminiErrorCategory.QUOTA_EXCEEDED ->
            if (isPersian) "سهمیه روزانه یا مدل فعلی Gemini پر شده است (RESOURCE_EXHAUSTED). می‌توانید مدل سبک‌تر را انتخاب کنید یا وضعیت Quota را در Google Cloud Console بررسی نمایید."
            else "Gemini model quota is exhausted (RESOURCE_EXHAUSTED). Switch to a lighter model or inspect quotas in Google Cloud Console."
        GeminiErrorCategory.RATE_LIMIT ->
            if (isPersian) "تعداد درخواست‌ها در دقیقه (RPM) به سقف HTTP 429 رسید. چند ثانیه مکث کنید و دوباره تلاش کنید."
            else "Per-minute request rate (RPM) hit HTTP 429. Pause a few seconds and retry."
        GeminiErrorCategory.BILLING_REQUIRED ->
            if (isPersian) "پروژه ابری برای ادامه این درخواست نیازمند بررسی Billing یا اعتبار فعال در Google Cloud Console است."
            else "This Cloud project requires Billing or active credit verification in Google Cloud Console."
        GeminiErrorCategory.MODEL_NOT_FOUND ->
            if (isPersian) "این شناسه مدل دیگر در دسترس نیست یا تغییر کرده است. از مدل جایگزین پیشنهادی استفاده کنید."
            else "This model ID is unavailable on the API. Switch to the suggested alternative model."
        GeminiErrorCategory.UNSUPPORTED_MEDIA ->
            if (isPersian) "مدل فعلی از نوع فایل انتخاب‌شده پشتیبانی نمی‌کند. فایل را حذف کنید یا مدل مناسب انتخاب کنید."
            else "The active model does not support this file format. Remove the file or choose another model."
        GeminiErrorCategory.FILE_TOO_LARGE ->
            if (isPersian) "حجم کل فایل‌های ارسالی نباید از سقف ۲۰ مگابایت API مستقیم بیشتر باشد. فایل کوچک‌تر انتخاب کنید یا Firebase Storage را فعال نمایید."
            else "Inline media exceeds the 20 MB Gemini Developer API limit. Choose a smaller file or use Cloud Storage."
        GeminiErrorCategory.TIMEOUT ->
            if (isPersian) "پاسخ‌دهی مدل بیش از زمان مجاز طول کشید. می‌توانید مجدد تلاش کنید یا مدل سریع‌تر را انتخاب نمایید."
            else "The model took too long to respond. Retry or switch to a faster Gemini model."
        GeminiErrorCategory.SERVER_ERROR ->
            if (isPersian) "سرویس Gemini موقتاً شلوغ است. لطفاً چند ثانیه بعد دوباره تلاش کنید."
            else "Gemini servers are temporarily overloaded. Please retry in a few seconds."
        GeminiErrorCategory.UNKNOWN ->
            if (isPersian) "خطای غیرمنتظره‌ای رخ داد. جزئیات فنی زیر را بررسی و دوباره تلاش کنید."
            else "An unexpected error occurred. Review details below and try again."
    }

    companion object {
        fun forLanguage(isPersian: Boolean): PlaygroundStrings = if (isPersian) Persian else English

        val Persian = PlaygroundStrings(
            isPersian = true,
            tabHub = "مرکز مدل‌ها",
            tabPlayground = "محیط Gemini",
            openInPlayground = "اجرا در Gemini Playground",
            playgroundTitle = "Gemini Playground",
            newChat = "مکالمه جدید",
            historyTitle = "تاریخچه مکالمات",
            searchHistoryPlaceholder = "جستجو در مکالمات…",
            noHistoryTitle = "هنوز مکالمه‌ای ثبت نشده است",
            noHistorySubtitle = "اولین پیام یا فایل خود را ارسال کنید تا مکالمه به‌صورت خودکار در Firestore ذخیره شود.",
            renameConversation = "تغییر نام",
            deleteConversation = "حذف مکالمه",
            renameDialogTitle = "تغییر نام مکالمه",
            conversationTitleHint = "عنوان جدید مکالمه",
            saveAction = "ذخیره",
            cancelAction = "انصراف",
            deleteConfirmTitle = "حذف مکالمه؟",
            deleteConfirmMessage = "این مکالمه و تمام پیام‌های آن از فضای ابری حذف خواهند شد.",
            deleteAction = "حذف",
            selectGeminiModel = "انتخاب مدل Gemini",
            promptPlaceholder = "پیام خود را بنویسید یا فایل پیوست کنید…",
            sendContentDescription = "ارسال پیام",
            stopContentDescription = "توقف تولید پاسخ",
            attachContentDescription = "پیوست فایل",
            attachPhotosVideos = "تصویر و ویدئو (Photo Picker)",
            attachDocumentsMedia = "PDF، متن، صوت و سایر فایل‌ها",
            removeAttachment = "حذف پیوست",
            copyResponse = "کپی پاسخ",
            shareResponse = "اشتراک‌گذاری",
            copyCode = "کپی کد",
            formatJson = "مرتب‌سازی JSON",
            copiedNotice = "در حافظه کپی شد",
            failoverBadge = "پشتیبان خودکار",
            stoppedPartialBadge = "توقف نیمه‌کاره",
            retryButton = "تلاش مجدد",
            switchAndRetryFormat = { model -> "تغییر به $model و تلاش مجدد" },
            emptyWelcomeTitle = "محیط مکالمه واقعی Gemini",
            emptyWelcomeSubtitle = "ارسال متن، کد، تصویر، PDF، صوت و ویدئو با پاسخ زنده Streaming و ذخیره خودکار در Firestore.",
            starterPrompts = listOf(
                "معماری MVVM با Jetpack Compose را در یک جدول مقایسه کن",
                "یک نمونه JSON معتبر برای پروفایل کاربر بنویس و توضیح بده",
                "یک تابع Kotlin برای فیلتر و مرتب‌سازی فهرست با Coroutines بنویس"
            ),
            settingsSheetTitle = "تنظیمات مکالمه Gemini",
            modelSectionLabel = "مدل فعال",
            temperatureLabel = "Temperature (خلاقیت)",
            topPLabel = "Top P",
            topKLabel = "Top K",
            maxTokensLabel = "حداکثر توکن خروجی",
            thinkingLevelLabel = "سطح استدلال (Thinking Level)",
            thinkingUnsupportedNote = "این مدل از تنظیم Thinking Level پشتیبانی نمی‌کند.",
            systemInstructionLabel = "دستورالعمل سیستمی (System Instruction)",
            systemInstructionHint = "نقش، لحن یا قوانین پاسخ‌دهی مدل را تعریف کنید…",
            googleSearchLabel = "جستجوی زنده گوگل (Google Search)",
            googleSearchSubtitle = "حالت هوشمند (Auto) تنها برای پرسش‌های خبری و لحظه‌ای جستجو را فعال می‌کند تا سهمیه Search در گفت‌وگوهای عادی مصرف نشود.",
            googleSearchActiveTag = "وب",
            searchModeAutoLabel = "هوشمند",
            searchModeOnLabel = "روشن",
            searchModeOffLabel = "خاموش",
            searchToggleContentDescription = "تغییر وضعیت جستجوی زنده گوگل",
            recordVoiceContentDescription = "ضبط پیام صوتی",
            cancelVoiceRecording = "لغو ضبط صوت",
            sendVoiceMessage = "ارسال پیام صوتی",
            recordingVoiceLabel = "در حال ضبط پیام صوتی…",
            micPermissionDeniedNotice = "برای ضبط پیام صوتی، دسترسی میکروفون لازم است.",
            resetDefaultsAction = "بازگشت به پیش‌فرض مدل",
            statusReadyInline = "آماده ارسال",
            statusUploading = "در حال آپلود…",
            statusUploadedCloud = "ذخیره در فضای ابری",
            statusTooLarge = "بیش از ۲۰ مگابایت",
            statusUnsupported = "فرمت غیرمجاز",
            messagesCountFormat = { count -> "$count پیام" }
        )

        val English = PlaygroundStrings(
            isPersian = false,
            tabHub = "Model Hub",
            tabPlayground = "Gemini Chat",
            openInPlayground = "Open in Gemini Playground",
            playgroundTitle = "Gemini Playground",
            newChat = "New Chat",
            historyTitle = "Chat History",
            searchHistoryPlaceholder = "Search conversations…",
            noHistoryTitle = "No conversations yet",
            noHistorySubtitle = "Send your first prompt or file to automatically sync your conversation to Firestore.",
            renameConversation = "Rename",
            deleteConversation = "Delete",
            renameDialogTitle = "Rename Conversation",
            conversationTitleHint = "Conversation title",
            saveAction = "Save",
            cancelAction = "Cancel",
            deleteConfirmTitle = "Delete conversation?",
            deleteConfirmMessage = "This conversation and all of its messages will be permanently deleted from Firestore.",
            deleteAction = "Delete",
            selectGeminiModel = "Select Gemini Model",
            promptPlaceholder = "Message Gemini or attach media…",
            sendContentDescription = "Send message",
            stopContentDescription = "Stop generating",
            attachContentDescription = "Attach file",
            attachPhotosVideos = "Photos & Videos (Photo Picker)",
            attachDocumentsMedia = "PDF, Text, Audio & Files",
            removeAttachment = "Remove attachment",
            copyResponse = "Copy",
            shareResponse = "Share",
            copyCode = "Copy code",
            formatJson = "Format JSON",
            copiedNotice = "Copied to clipboard",
            failoverBadge = "Auto Failover",
            stoppedPartialBadge = "Stopped Partial",
            retryButton = "Retry",
            switchAndRetryFormat = { model -> "Switch to $model & Retry" },
            emptyWelcomeTitle = "Live Gemini Multimodal Playground",
            emptyWelcomeSubtitle = "Stream real answers across text, code, images, PDFs, audio, and video with Firestore history sync.",
            starterPrompts = listOf(
                "Compare Clean Architecture vs MVVM in a Markdown table",
                "Generate a valid JSON schema example for an Android app config",
                "Write a Kotlin Coroutines Flow retry helper with exponential backoff"
            ),
            settingsSheetTitle = "Conversation Settings",
            modelSectionLabel = "Active Model",
            temperatureLabel = "Temperature",
            topPLabel = "Top P",
            topKLabel = "Top K",
            maxTokensLabel = "Max Output Tokens",
            thinkingLevelLabel = "Thinking Level",
            thinkingUnsupportedNote = "This model does not expose Thinking Level controls.",
            systemInstructionLabel = "System Instruction",
            systemInstructionHint = "Define role, tone, formatting rules, or constraints…",
            googleSearchLabel = "Google Search Grounding",
            googleSearchSubtitle = "Auto mode triggers web search only for live news/current facts so normal chat never wastes Search quota.",
            googleSearchActiveTag = "Web",
            searchModeAutoLabel = "Auto",
            searchModeOnLabel = "On",
            searchModeOffLabel = "Off",
            searchToggleContentDescription = "Toggle Google Search Grounding mode",
            recordVoiceContentDescription = "Record voice message",
            cancelVoiceRecording = "Cancel voice recording",
            sendVoiceMessage = "Send voice message",
            recordingVoiceLabel = "Recording voice message…",
            micPermissionDeniedNotice = "Microphone permission is required to record voice messages.",
            resetDefaultsAction = "Reset Model Defaults",
            statusReadyInline = "Ready",
            statusUploading = "Uploading…",
            statusUploadedCloud = "Cloud synced",
            statusTooLarge = "Over 20 MB",
            statusUnsupported = "Unsupported",
            messagesCountFormat = { count -> "$count msgs" }
        )
    }
}
