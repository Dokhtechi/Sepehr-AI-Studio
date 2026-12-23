# PROJECT HANDOFF — AI Studio Mobile (Phase 4.8 Continuity Document)

این سند مرجع رسمی تحویل پروژه برای ادامه بدون وقفه توسعه توسط **حساب Google دوم در AI Studio** یا **Android Studio محلی** است.

---

## ۱. نام و هدف پروژه
- **نام اپلیکیشن:** `AI Studio Mobile`
- **Package / Application ID (ثابت):** `com.aistudio.androidstudiomobile.kxrmpq`
- **Namespace:** `com.example`
- **هدف:** ساخت نسخه موبایل حرفه‌ای و عملیاتی شبیه Google AI Studio با پشتیبانی از Model Hub، Gemini Playground، Gemini Live + Audio Studio، تولید/ویرایش تصویر، پشتیبان‌گیری رمزگذاری‌شده، پروفایل شخصی، چندحسابی و واردسازی Google Takeout.

---

## ۲. وضعیت فازهای پروژه
- **فاز ۱:** Model Hub + Model Registry + احراز هویت Google + علاقه‌مندی‌ها — **تکمیل‌شده**
- **فاز ۲:** Gemini Playground چندرسانه‌ای + Streaming + تاریخچه ابری Firestore + تنظیمات پیشرفته — **تکمیل‌شده**
- **فاز ۳ / ۳.۵ / ۳.۶:** Gemini Live دوطرفه + AEC سخت‌افزاری، Audio Analysis، TTS Studio، مدیریت سهمیه Search Grounding، بهینه‌سازی مکالمه فارسی و رفع قطعی وقفه‌های مکرر لایو — **تکمیل‌شده و روی گوشی واقعی تست‌شده**
- **فاز ۴ (۴.۱ تا ۴.۸):** مسیریاب چندرسانه‌ای، تولید/ویرایش تصویر Nano Banana (شامل `gemini-nano-banana-3`)، قرارداد شفاف Veo/Lyria، پشتیبان‌گیری AES-256-GCM + Rollback، پروفایل شخصی و حافظه انتخابی، چندحسابی و Google Takeout، GitHub Actions CI و استقلال حساب — **تکمیل‌شده**
- **فاز ۵ (آتی):** هنوز آغاز **نشده** است (در انتظار تأیید کاربر).

---

## ۳. آخرین قابلیت‌های تکمیل‌شده (فاز ۴.۷ و ۴.۸)
- افزودن `gemini-nano-banana-3` (پیش‌فرض دسامبر ۲۰۲۶) و حفظ کامل `gemini-nano-banana-2.1`, `gemini-3.1-flash-image`, `gemini-3.1-flash-lite-image`, `gemini-3-pro-image`.
- افزایش `versionCode = 2` و `versionName = "4.7.0"` با حفظ کامل `applicationId` و امضای `debugConfig`.
- تهیه بسته پشتیبان قابل انتقال `phase4_backup_portable.zip` از `.phase4_backup/`.
- تکمیل Gradle Wrapper (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar`, `gradle-wrapper.properties`) و `.gitignore` امن.
- ساخت Workflowهای مستقل `.github/workflows/android-build.yml` و `.github/workflows/android-release.yml`.

---

## ۴. معماری و ساختار پوشه‌های مهم
معماری **Clean Architecture + MVVM** با Jetpack Compose و `StateFlow`:
- `app/src/main/assets/model_registry.json`: منبع رسمی مشخصات مدل‌ها (نسخه کاتالوگ `2026.12.3`).
- `app/src/main/java/com/example/di/StudioAppContainer.kt`: تزریق وابستگی دستی (Constructor Injection).
- `app/src/main/java/com/example/data/ai/`: موتورهای چت (`GeminiChatEngine`), لایو (`GeminiLiveEngine` — **خط قرمز، دست نزنید!**), صوت و TTS.
- `app/src/main/java/com/example/data/media/`: `UniversalMediaGenerationRouter`, `GeminiImageGenerationEngine`, `GeneratedMediaGalleryRepository`, `VideoAndMusicContracts`.
- `app/src/main/java/com/example/data/backup/`: `AppBackupManager`, `BackupCrypto` (AES-256-GCM), `BackupModels`.
- `app/src/main/java/com/example/data/profile/`: `PersonalProfileRepository`, `PersonalProfilePromptBuilder`, `PersonalProfileModels`.
- `app/src/main/java/com/example/data/takeout/`: `GoogleTakeoutParser`, `ImportedHistoryRepository`, `GoogleAccountsRepository`.
- `app/src/main/java/com/example/ui/`: صفحات Compose (`modelhub`, `playground`, `audio`, `settings`, `phase4`, `navigation`).

---

## ۵. نسخه‌های دقیق Toolchain و SDK
- **JDK:** `21` (Temurin LTS)
- **Gradle:** `9.3.1`
- **Android Gradle Plugin:** `9.1.1`
- **Kotlin:** `2.4.21`
- **compileSdk / targetSdk / minSdk:** `37` / `37` / `24`
- **Compose BoM:** `2026.06.01`
- **Firebase BoM:** `35.1.0` (`firebase-ai`, `firebase-auth`, `firebase-firestore`, `firebase-storage`, `firebase-appcheck-recaptcha`, `firebase-appcheck-debug`)
- **Robolectric:** `4.16.1`

---

## ۶. مدل‌های هوش مصنوعی و وضعیت واقعی هرکدام
| دسته | شناسه‌های فعال در Registry | وضعیت اجرا | محدودیت / Billing |
|---|---|---|---|
| متن و چندوجهی | `gemini-4-hydrogen`, `gemini-3.8-flash`, `gemini-3.5-flash-lite` | فعال مستقیم (Firebase AI Logic) | بدون نیاز به Blaze (سهمیه Search Grounding محدود) |
| مکالمه زنده صوتی | `gemini-3.8-live`, `gemini-4-live` | فعال مستقیم (مدل GA، واسط SDK در Public Preview) | روی گوشی واقعی با AEC سخت‌افزاری تأیید شده |
| تولید/ویرایش تصویر | `gemini-nano-banana-3` (پیش‌فرض), `gemini-nano-banana-2.1`, `gemini-3.1-flash-image`, `gemini-3.1-flash-lite-image`, `gemini-3-pro-image` | فعال در کد (Firebase AI Logic) | نیازمند **پلن Blaze**؛ SDK فعلی 1K/2K/4K را پشتیبانی می‌کند |
| تبدیل متن به گفتار | `gemini-3.8-flash-tts`, `gemini-3.8-flash-lite-tts` | فعال مستقیم (Firebase AI Logic) | بدون نیاز به Blaze |
| تولید ویدیو | `veo-3.1-generate-001` | **غیرفعال** (قرارداد معماری شفاف) | نیازمند Backend اختصاصی Vertex AI + Cloud Storage + Billing |
| تولید موسیقی | `lyria-3-pro-preview`, `lyria-3-clip-preview` | **غیرفعال** (قرارداد معماری شفاف) | نیازمند Backend اختصاصی Vertex AI + Billing |

---

## ۷. استقلال از حساب Google اول و پروژه Firebase / Google Cloud

### اطلاعات پروژه ابری فعلی (بدون Secret)
- **Firebase / GCP Project ID:** `gen-lang-client-0767520057`
- **GCP Project Number:** `520766270650`
- **Storage Bucket (غیرفعال در Backup):** `gen-lang-client-0767520057.firebasestorage.app`
- **Android App ID:** `1:520766270650:android:87d9486edec57e408ce683`
- **Debug Certificate SHA-1 ثبت‌شده:** `0ab6a36e3f5c8ce6c570e942280e23eacfe22733`
- **سرویس‌های فعال وابسته به Google Cloud Project (نه شخص حساب Google):**
  - Firebase Authentication (Google Sign-In)
  - Cloud Firestore (قوانین Zero-Trust در `firestore.rules`)
  - Firebase AI Logic (Gemini Developer API + App Check)
- **سرویس‌های وابسته به حساب Google فعلی:**
  - نشست و اعتبار محیط **Google AI Studio Build** و اتصال OAuth آن به GitHub.

### نحوه افزودن حساب Google دوم به همین پروژه Firebase/GCP (بدون انتقال مالکیت و بدون حذف داده!)
برای اینکه حساب دوم بتواند بدون تغییر `google-services.json` به همین پروژه دسترسی داشته باشد، از حساب اول مراحل زیر را انجام دهید:
1. وارد [Firebase Console](https://console.firebase.google.com/project/gen-lang-client-0767520057/settings/iam) -> **Project settings -> Users and permissions** شوید.
2. روی **Add member** کلیک کنید و ایمیل حساب Google دوم را وارد کنید.
3. با رعایت **حداقل دسترسی لازم (Least Privilege)** نقش‌های زیر را تخصیص دهید:
   - `Firebase Develop Admin` (یا `Editor` محدود در صورت نیاز به مدیریت Firestore Rules / AI Logic)
   - در صورت نیاز به مدیریت تنظیمات GCP APIها: `Service Usage Consumer` و `Viewer` در [Google Cloud IAM](https://console.cloud.google.com/iam-admin/iam?project=gen-lang-client-0767520057).
4. نیازی به انتقال مالکیت (Owner Transfer) نیست؛ تنها در صورتی که حساب اول را کاملاً کنار می‌گذارید، پس از تأیید کارکرد حساب دوم می‌توانید نقش Owner را اضافه کنید.

### اتصال حساب Google دوم به همان مخزن GitHub و ادامه توسعه
1. اگر مخزن GitHub شخصی شماست، حساب GitHub شما مستقل از حساب Google است.
2. با حساب Google دوم وارد Google AI Studio شوید، بخش **Import from GitHub** را انتخاب کنید و دسترسی GitHub App را مجدداً به همان Repository اعطا کنید.
3. از آخرین Commit شاخه `main` کار را ادامه دهید (یا مستقیماً در Android Studio با `git clone` باز کنید).

### راهکار انتقال کنترل‌شده به پروژه Firebase جدید (صرفاً راهنما — هیچ انتقالی انجام نشده است)
اگر زمانی نخواستید به پروژه `gen-lang-client-0767520057` دسترسی دهید:
1. در حساب دوم یک پروژه Firebase جدید بسازید و اپ اندروید را با همان `applicationId = com.aistudio.androidstudiomobile.kxrmpq` و همان SHA-1 ثبت کنید.
2. فایل جدید `google-services.json` را جایگزین `app/google-services.json` کنید و `firestore.rules` موجود را Deploy کنید.
3. Firebase AI Logic و App Check را فعال کنید و داده‌های کاربری را با فایل پشتیبان رمزگذاری‌شده داخل اپ بازیابی کنید.

---

## ۸. وضعیت Git، Commit و GitHub Actions
- **وضعیت محیط فعلی AI Studio:** فاقد پوشه `.git` و Remote محلی (`NO_GIT_REPO`).
- **شاخه اصلی پیشنهادی پس از Push:** `main`
- **آخرین Commit SHA:** پس از اولین Push توسط کاربر در GitHub ثبت می‌شود (لطفاً پس از Push اول، URL مخزن و Commit SHA را در این خط به‌روزرسانی کنید).
- **وضعیت GitHub Actions:** Workflowها آماده و معتبر هستند؛ پس از Push به GitHub به‌طور خودکار اجرا می‌شوند.
- **نتیجه تست‌های خودکار محلی (۲۳ دسامبر ۲۰۲۶):** **۵۷ از ۵۷ تست (Unit + Robolectric) موفق (۰ خطا)** و بیلد محلی `app-debug.apk` با موفقیت انجام شد.

---

## ۹. موارد آزمایش‌نشده روی گوشی واقعی (شفاف‌سازی)
به‌دلیل عدم دسترسی محیط کانتینر ابری به گوشی فیزیکی یا ADB:
- تولید تصویر واقعی زنده از سرورهای Nano Banana (وابسته به فعال بودن پلن Blaze)
- تست زنده روی گوشی برای فایل واقعی Google Takeout دانلودشده از حساب شخصی کاربر
- تست رگرسیون صوتی زنده Gemini Live روی میکروفون/اسپیکر فیزیکی (کدهای Live صفر تغییر داشته‌اند و تست‌های خودکار آن‌ها پاس شده‌اند)

---

## ۱۰. مراحل دقیق ادامه توسعه از آخرین نقطه توقف
1. بررسی وضعیت `git pull origin main` پیش از هر تغییر جدید.
2. مطالعه فایل `DEVELOPMENT_RULES.md`.
3. ایجاد یک Branch جدید (مثلاً `feature/phase-5-...`) و پرهیز از Commit مستقیم تغییرات بزرگ روی `main`.
4. پس از اتمام هر فاز، اجرای `./gradlew :app:testDebugUnitTest assembleDebug` و به‌روزرسانی همین فایل `PROJECT_HANDOFF.md`.
