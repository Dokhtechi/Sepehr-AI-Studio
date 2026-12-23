# AI Studio Mobile (اندروید · Kotlin + Jetpack Compose)

اپلیکیشن موبایل حرفه‌ای **AI Studio Mobile** برای کار با اکوسیستم رسمی مدل‌های Google Gemini و Firebase AI Logic، با طراحی Material 3 دوزبانه (فارسی RTL و انگلیسی LTR)، معماری Clean Architecture + MVVM و ذخیره‌سازی ابری امن در Firestore.

---

## ۱. امکانات فعلی برنامه (فازهای ۱ تا ۴.۸)

- **Model Hub & Model Registry پویا (`model_registry.json`):** فهرست کامل مدل‌های رسمی در ۸ دسته (`GEMINI`, `LIVE`, `IMAGES`, `VIDEO`, `AUDIO`, `MUSIC`, `AGENTS`, `GEMMA`) همراه با تفکیک دقیق قابلیت تحلیل از تولید، جست‌وجو، فیلتر، علاقه‌مندی‌ها و نسخه کاتالوگ `2026.12.3`.
- **Gemini Playground چندرسانه‌ای:** مکالمه جریانی (Streaming) با پشتیبانی از متن، تصویر، صوت، PDF و ویدیو، پارامترهای حرفه‌ای (`Temperature`, `Top-P`, `Top-K`, `MaxOutputTokens`, `ThinkingLevel`), تنظیمات Google Search Grounding هوشمند با مدیریت سهمیه (`Quota Guard`), تاریخچه ابری در Firestore و Failover خودکار به `gemini-3.5-flash-lite`.
- **مسیریاب چندرسانه‌ای و تولید/ویرایش واقعی تصویر (فاز ۴.۱ / ۴.۷):** پشتیبانی از خانواده رسمی Nano Banana در Firebase AI Logic:
  - `gemini-nano-banana-3` (پیش‌فرض جدید دسامبر ۲۰۲۶)
  - `gemini-nano-banana-2.1`
  - `gemini-3.1-flash-image`
  - `gemini-3.1-flash-lite-image`
  - `gemini-3-pro-image`
  - تولید تکی و چندتایی (۱ تا ۴ تصویر)، ویرایش گفت‌وگویی تصویر، گالری ایزوله به‌ازای هر حساب، ذخیره با SAF و اشتراک‌گذاری با `FileProvider`. *(نیازمند پلن Blaze در پروژه Firebase)*
- **Gemini Live & Audio Studio (فاز ۳ / ۳.۵ / ۳.۶):** مکالمه صوتی بلادرنگ دوطرفه با **AEC سخت‌افزاری**، مدیریت هوشمند نوبت و Barge-In، تحلیل فایل صوتی (`Audio Analysis`) و تبدیل متن به گفتار (`TTS Studio` با `gemini-3.8-flash-tts` و `gemini-3.8-flash-lite-tts`).
- **پشتیبان‌گیری و بازیابی کامل رمزگذاری‌شده (فاز ۴.۳):** پشتیبان‌گیری محلی و SAF با رمزگذاری اختیاری **AES-256-GCM + PBKDF2-HMAC-SHA256**، بررسی یکپارچگی **SHA-256**، محافظت Zip Slip، دامنه‌های بازیابی انتخابی (`REPLACE_ALL`, `MERGE_DEDUP`, `CHATS_ONLY`, `MEDIA_ONLY`, `SETTINGS_PROFILE_ONLY`) و نسخه بازگشت اضطراری خودکار (Pre-Restore Rollback).
- **پروفایل شخصی و حافظه انتخابی (فاز ۴.۴):** ذخیره ایزوله به‌ازای هر UID، کلید اصلی روشن/خاموش (بدون حذف داده‌ها)، تشخیص تعارض حافظه، مسدودسازی ذخیره کلیدها و رمزها، و تزریق کنترل‌شده و مقاوم در برابر Prompt Injection در Playground و Live.
- **مدیریت چندحسابه Google و واردسازی رسمی Google Takeout (فاز ۴.۵):** جداسازی کامل داده‌ها بر اساس UID، واردسازی فایل‌های رسمی Google Takeout (`.zip`, `MyActivity.json`, `MyActivity.html` + پیوست‌ها) بدون Scraping یا Cookie، جلوگیری از تکرار با SHA-256 و ادامه مکالمه واردشده در گفت‌وگوی جدید بدون دستکاری آرشیو اصلی.

---

## ۲. پیش‌نیازهای توسعه و نسخه‌های دقیق محیط

| ابزار / کتابخانه | نسخه دقیق پروژه |
|---|---|
| **JDK** | OpenJDK 21 LTS (Temurin 21) |
| **Gradle Wrapper** | `9.3.1` |
| **Android Gradle Plugin (AGP)** | `9.1.1` |
| **Kotlin** | `2.4.21` |
| **Compile / Target / Min SDK** | `37` / `37` / `24` |
| **Firebase BoM** | `35.1.0` (`firebase-ai`, `firebase-auth`, `firebase-firestore`, `firebase-appcheck`) |
| **Compose BoM** | `2026.06.01` |
| **Application ID** | `com.aistudio.androidstudiomobile.kxrmpq` (ثابت) |
| **Version Name / Code** | `4.7.0` / `2` |

---

## ۳. دریافت پروژه (Clone) و Build محلی

```bash
git clone <YOUR_GITHUB_REPO_URL>
cd <REPO_DIR>
chmod +x gradlew
```

### اجرای تست‌های خودکار (Unit + Robolectric)
```bash
./gradlew :app:testDebugUnitTest --console=plain
```

### ساخت Debug APK محلی
```bash
./gradlew :app:assembleDebug --console=plain
```

### مسیر خروجی APK
```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## ۴. ساخت خودکار APK با GitHub Actions و دریافت Artifact

این مخزن شامل دو Workflow آماده در پوشه `.github/workflows/` است:

1. **`.github/workflows/android-build.yml`** (اجرا روی Push/PR به `main` یا `master` و اجرای دستی):
   - نصب JDK 21 و Android SDK
   - اجرای کامل تمام تست‌های Unit و Robolectric (در صورت شکست هر تست، Build متوقف می‌شود)
   - ساخت Debug APK واقعی
   - آپلود Artifact با نام **`AI-Studio-Mobile-Debug-APK`** (نگهداری ۳۰ روزه) شامل فایل APK و فایل متنی `build-info.txt` (نسخه، شماره Build، Commit SHA، تاریخ، نسخه Gradle/JDK و هش SHA-256).

2. **`.github/workflows/android-release.yml`** (انتشار دستی یا روی Tag مانند `v4.7.0`):
   - حالت `debug-prerelease`: انتشار نسخه Debug با برچسب شفاف Pre-Release.
   - حالت `signed-release`: ساخت و انتشار نسخه رسمی Release فقط در صورت تعریف GitHub Secrets امضا.

> برای راهنمای ساده و قدم‌به‌قدم (بدون نیاز به دستورات پیچیده Git)، فایل **`GITHUB_BUILD_GUIDE.md`** را مطالعه کنید.

---

## ۵. تنظیم GitHub Secrets برای امضای پایدار و Release

در مسیر `GitHub Repository -> Settings -> Secrets and variables -> Actions` می‌توانید Secretهای زیر را تعریف کنید:

### برای به‌روزرسانی مستقیم Debug APK روی گوشی فعلی + کارکرد Google Sign-In
- `ANDROID_DEBUG_KEYSTORE_BASE64`: محتوای فایل محلی `debug.keystore.base64` پروژه (برای حفظ گواهی SHA-1 ثبت‌شده در Firebase و نصب روی نسخه قبلی بدون حذف داده‌ها).

### برای انتشار اختیاری Release APK امضاشده
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

*(هیچ کلید خصوصی یا keystore هرگز در سورس مخزن ذخیره نمی‌شود و در لاگ‌ها نیز چاپ نمی‌شود.)*

---

## ۶. تنظیم Firebase و نکات امنیتی

- اپلیکیشن از پروژه Firebase با شناسه `gen-lang-client-0767520057` و App Check استفاده می‌کند و نیازی به ذخیره `GEMINI_API_KEY` در کلاینت ندارد.
- فایل `app/google-services.json` حاوی تنظیمات عمومی کلاینت اپلیکیشن است (Service Account Private Key نیست). امنیت داده‌ها از طریق `firestore.rules` (Zero-Trust)، Google Sign-In و Firebase App Check تضمین می‌شود.
- **هشدار امنیتی:** هرگز فایل‌های `.env`، `debug.keystore`، `debug.keystore.base64`، `*.jks`، Service Account JSON یا OAuth Secretها را در Git Commit نکنید (تمامی این موارد در `.gitignore` مسدود شده‌اند).

---

## ۷. محدودیت‌های شفاف سرویس‌های فعلی

- **تولید تصویر (`gemini-nano-banana-3` و سایر مدل‌های Nano Banana):** مسیر SDK واقعی و آماده است، اما اجرای API آن توسط Google نیازمند پلن **Firebase Blaze** است. همچنین در نسخه فعلی Android SDK (`Firebase BoM 35.1.0`) رزولوشن‌های `1K`/`2K`/`4K` پشتیبانی می‌شوند (`8K` در API موجود است ولی در `ImageSize` فعلی کلاینت عرضه نشده است).
- **تولید ویدیو (`veo-3.1-generate-001`) و تولید موسیقی (`lyria-3-pro-preview` / `lyria-3-clip-preview`):** به‌دلیل عدم پشتیبانی مستقیم در SDK کلاینت Firebase AI Logic، فعلاً غیرفعال هستند و نیازمند Backend اختصاصی Vertex AI، Cloud Storage و تأیید Billing شما هستند.
- **پشتیبان‌گیری ابری (Firebase Storage):** تا زمان تأیید شما برای فعال‌سازی Billing غیرفعال نگه داشته شده است؛ پشتیبان‌گیری محلی رمزگذاری‌شده + SAF کاملاً فعال است.
