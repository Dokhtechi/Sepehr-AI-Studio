# DEVELOPMENT RULES — AI Studio Mobile

تمامی توسعه‌دهندگان و عامل‌های هوش مصنوعی که روی این پروژه کار می‌کنند **ملزم به رعایت قوانین زیر هستند**:

## ۱. خطوط قرمز پایداری (ممنوعیت تغییر بدون تأیید صریح کاربر)
1. **Gemini Live (دوطرفه + AEC سخت‌افزاری):**
   فایل‌های زیر روی گوشی واقعی تست و تثبیت شده‌اند و هرگونه تغییر در `AudioRecord`, `AudioTrack`, `AudioManager`, AEC, VAD, Barge-In یا چرخه نشست آن‌ها بدون مجوز فنی صریح کاربر **ممنوع** است:
   - `app/src/main/java/com/example/data/ai/GeminiLiveEngine.kt`
   - `app/src/main/java/com/example/data/audio/LiveAudioHardware.kt`
   - `app/src/main/java/com/example/data/audio/LiveTurnCoordinator.kt`
   - `app/src/main/java/com/example/data/audio/LiveDiagnosticLogger.kt`
   - `app/src/main/java/com/example/data/audio/VoiceActivityDetector.kt`
   - `app/src/main/java/com/example/ui/audio/LiveStudioSection.kt`
2. **ثبات شناسه بسته و امضا:**
   - `applicationId = "com.aistudio.androidstudiomobile.kxrmpq"` و `namespace = "com.example"` نباید تغییر کنند.
   - `signingConfigs` در `app/build.gradle.kts` و فایل‌های `debug.keystore` / `debug.keystore.base64` نباید تغییر یا حذف شوند.
   - برای هر نسخه جدید قابل نصب روی گوشی، `versionCode` باید افزایش یابد.

## ۲. اصول صداقت فنی و مدیریت هزینه (Billing)
- هرگز خروجی نمایشی یا ساختگی (مانند بازگرداندن متن پرامپت به‌جای تولید تصویر/ویدیو/موسیقی) پیاده‌سازی نکنید.
- هرگز سرویس پولی، Cloud Billing، Vertex AI Backend، یا Firebase Storage جدیدی را بدون تأیید صریح کاربر فعال نکنید.
- قابلیت‌های تحلیل (Analysis) و تولید (Generation) در `model_registry.json` باید کاملاً تفکیک بمانند.

## ۳. امنیت و حریم خصوصی
- هیچ API Key خصوصی، OAuth Token، Service Account JSON، Keystore، یا رمز عبوری نباید در Git Commit شود یا در فایل Backup ذخیره گردد.
- داده‌های کاربران مختلف (چت‌ها، گالری تصاویر، پروفایل، حافظه، تاریخچه واردشده و پشتیبان‌ها) باید همواره بر اساس `UID` ایزوله باشند.
- تغییرات `firestore.rules` تنها با حفظ الگوی Zero-Trust و تست محلی مجاز است.

## ۴. قواعد کنترل تداخل Git در توسعه چندحسابی
- پیش از شروع هر کار، آخرین وضعیت شاخه را با `git fetch` و `git status` بررسی کنید.
- **هرگز** از `git push --force` استفاده نکنید و تاریخچه مخزن را بازنویسی ننمایید.
- برای فازهای جدید، از شاخه مجزا (`feature/...`) استفاده کرده و با Pull Request و عبور موفق GitHub Actions به `main` ادغام کنید.
- پیش از هر انتشار، اجرای کامل `./gradlew :app:testDebugUnitTest --console=plain` الزامی است.
