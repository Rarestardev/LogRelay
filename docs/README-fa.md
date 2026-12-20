# راهنمای جامع کتابخانه LogRelay v2 (نسخه فارسی)

**LogRelay v2** یک SDK سبک، مدرن و آماده تولید (Production-Ready) به زبان Kotlin برای **موبایل اندروید و Android TV** است که برای **Observability، عیب‌یابی تیکت پشتیبانی، ثبت کرش و ANR، تحلیل مسیر کاربر (Breadcrumbs) و حفظ حریم خصوصی منطبق با قوانین Google Play** طراحی شده است.

> نسخه PDF قابل ویرایش این راهنما: [`LogRelay-v2-Guide-fa.pdf`](LogRelay-v2-Guide-fa.pdf)

---

## ۱. ماژول‌های پروژه

| ماژول | کاربرد |
| :--- | :--- |
| `:logrelay` | هسته اصلی SDK: لاگ ساختاریافته JSON v2، سشن و کاربر، Breadcrumbs، کرش‌ریپورت، ANR Watchdog، صف آفلاین Room با سقف حجم، Gzip، Retry، ماسک خودکار PII، Rate Limiter، Sampling، کد پیگیری تیکت پشتیبانی، `LogRelayOkHttpInterceptor` و قوانین `consumer-rules.pro`. |
| `:logrelay-compose` | ماژول اختیاری Jetpack Compose شامل `Modifier`های رصد و حریم خصوصی (`logRelayMask`, `logRelayUnmask`, `logRelayTag`, `logRelayTrackClick`, `logRelayTrackScreen`, `logRelayTrackImpression`). |
| `:logrelay-media3` | ماژول اختیاری برای ExoPlayer / Media3 جهت ثبت خودکار خطاهای پخش ویدیو و Breadcrumbهای وضعیت پلیر (`LogRelayMedia3Listener`). |
| `:app` | اپ نمونه مدرن با Jetpack Compose + Material 3 (تم روشن/تیره) شامل داشبورد زنده، شبیه‌ساز سناریوها و نمایشگر زنده JSON و Breadcrumbs. |

---

## ۲. قابلیت‌های کلیدی نسخه ۲

- **ساختار استاندارد JSON v2 با حفظ سازگاری v1:** تمام متدهای قبلی (`initialize`, `log`, `v/d/i/w/e/wtf`, `clearAllLogs`, `stop`, `getAllLogs`) بدون تغییر کار می‌کنند و متدهای `trackEvent(name, params)` و `trackScreen(screenName)` نیز اضافه شده‌اند.
- **مدیریت Session، Install ID و کاربر:** تولید خودکار `sessionId` (UUID برای هر اجرا) و `installId` اختصاصی اپ در `SharedPreferences` بدون استفاده از هیچ شناسه سخت‌افزاری ممنوعه (IMEI/MAC/Serial/ANDROID_ID)، به همراه `setUser(userId, attributes)` و `clearUser()` با به‌روزرسانی آنی.
- **کد پیگیری تیکت پشتیبانی (`flushWithTicketId`):** تولید کد کوتاه و خوانا (مثل `LR-8F3A2C`)، ثبت رویداد تیکت، ارسال فوری صف و برگرداندن کد برای نمایش به کاربر یا ارسال همراه تیکت پشتیبانی.
- **ردپای کاربر (Breadcrumbs):** Ring Buffer در حافظه (پیش‌فرض ۳۰ رویداد/صفحه/درخواست شبکه آخر با timestamp UTC) که هنگام بروز `WARN`، `ERROR`، `WTF`، `CRASH` یا `ANR` به‌صورت خودکار به گزارش ضمیمه می‌شود.
- **ثبت کرش‌های هندل‌نشده و ANR Watchdog:** پیاده‌سازی امن `UncaughtExceptionHandler` (با chain به handler قبلی و ذخیره اتمی روی دیسک برای ارسال در اجرای بعدی) + تشخیص فریز شدن Main Thread (ANR) همراه با StackTrace و Breadcrumbs.
- **متادیتای کامل دستگاه، صفحه و شبکه (۲۳ فیلد):** شامل `manufacturer`, `model`, `brand`, `androidVersion`, `apiLevel`, `screenPx`, `screenDp`, `densityDpi`, `orientation`, `abi`, `ramFreeMb`, `ramTotalMb`, `storageFreeMb`, `networkType`, `vpnActive`, `locale`, `isForeground`, `appVersionName`, `appVersionCode`, `buildFlavor`, `platform` (`mobile`/`tv`), `timestampUtc`, `timezone`.
- **هلپرهای تخصصی و آداپتورهای خودکار:** `logApiError` (با پاک‌سازی خودکار توکن‌ها و پارامترهای حساس URL)، `LogRelayOkHttpInterceptor`، `logPlayerError` و `LogRelayMedia3Listener`.
- **صف آفلاین سبک با سقف حجم، Gzip و Retry:** صف ماندگار Room با سقف حجم قابل تنظیم (`maxQueueBytes` پیش‌فرض ۲ مگابایت، مناسب Android TVهای کم‌حافظه)، ارسال دسته‌ای (`batchSize`)، فشرده‌سازی Gzip، Retry با Exponential Backoff و flush خودکار هنگام رفتن به پس‌زمینه.
- **امنیت، حریم خصوصی و انطباق با گوگل‌پلی:** ماسک خودکار PII (`token`, `authorization`, `password`, `otp`, `api_key`, شماره تلفن و کلیدهای دلخواه)، اجبار HTTPS در حالت Release، Rate Limiter، Sampling قابل تنظیم، و سوئیچ `setTrackingEnabled(Boolean)` برای رعایت Families Policy و بخش کودک.
- **Compose Privacy & Tracking Modifiers (`:logrelay-compose`):** کنترل مستقیم رصد یا ماسک/آنماسک کردن هر Composable از طریق `Modifier.logRelayMask()`، `Modifier.logRelayUnmask()`، `Modifier.logRelayTag()`، `Modifier.logRelayTrackClick()` و `Modifier.logRelayTrackScreen()`.
- **آماده برای R8 / ProGuard:** فایل `consumer-rules.pro` از مدل‌های Gson و Entityهای Room در بیلدهای Minified محافظت می‌کند.

---

## ۳. نصب با JitPack

در `settings.gradle.kts` ریپازیتوری JitPack را اضافه کنید:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

و در `build.gradle.kts` ماژول اپ:

```kotlin
dependencies {
    // هسته اصلی LogRelay (الزامی)
    implementation("com.github.Rarestardev.LogRelay:logrelay:2.0.0")

    // ماژول اختیاری Modifierهای Jetpack Compose
    implementation("com.github.Rarestardev.LogRelay:logrelay-compose:2.0.0")

    // ماژول اختیاری آداپتور Media3 / ExoPlayer
    implementation("com.github.Rarestardev.LogRelay:logrelay-media3:2.0.0")
}
```

---

## ۴. نمونه کدهای کاربردی (Kotlin)

### راه‌اندازی در کلاس `Application`

```kotlin
// مقداردهی اولیه SDK در متد onCreate کلاس Application
LogTracker.initialize(
    context = this,
    config = LogConfig(
        serverUrl = "https://logs.example.com/", // در حالت Release فقط HTTPS مجاز است
        authToken = "your-api-token",            // هرگز در Logcat چاپ نمی‌شود
        isDebugBuild = BuildConfig.DEBUG,        // کنترل قوانین امنیتی Release
        batchSize = 20,                          // تعداد رکورد در هر ارسال دسته‌ای
        maxQueueBytes = 2L * 1024 * 1024,        // سقف ۲ مگابایت برای صف آفلاین
        enableGzip = true,                       // فشرده‌سازی Gzip بدنه درخواست
        enableCrashReporting = true,             // ثبت کرش‌های هندل‌نشده
        enableAnrWatchdog = true,                // پایش فریز شدن Main Thread
        eventSampleRate = 1.0                    // نرخ نمونه‌برداری ایونت‌های عادی
    )
)
```

### مدیریت کاربر، ایونت‌ها و کد پیگیری تیکت پشتیبانی

```kotlin
// ثبت کاربر پس از ورود (فیلدهای حساس مثل شماره تلفن خودکار ماسک می‌شوند)
LogTracker.setUser(
    userId = "usr_42891",
    attributes = mapOf("plan" to "vip", "phone" to "+989121234567")
)

// ثبت صفحه و ایونت ساختاریافته
LogTracker.trackScreen("VideoPlayerScreen")
LogTracker.trackEvent("playback_started", mapOf("quality" to "1080p"))

// هنگام ثبت تیکت پشتیبانی: ارسال فوری و دریافت کد پیگیری کوتاه
val ticketId = LogTracker.flushWithTicketId(note = "User reported buffering")

// پاک کردن اطلاعات کاربر پس از خروج
LogTracker.clearUser()

// غیرفعال‌سازی ردیابی در بخش کودک (Google Play Families Policy)
LogTracker.setTrackingEnabled(false)
```

### استفاده از Modifierهای Compose (`:logrelay-compose`)

```kotlin
// رصد خودکار ورود به صفحه
Column(modifier = Modifier.logRelayTrackScreen("CheckoutScreen")) {
    // ماسک کردن فیلد حساس OTP برای جلوگیری از افشای داده کاربر
    OutlinedTextField(
        value = otp,
        onValueChange = { otp = it },
        modifier = Modifier
            .logRelayMask()
            .logRelayTag("otp_input")
    )

    // آنماسک کردن دکمه امن و ثبت خودکار Breadcrumb کلیک
    Button(
        onClick = { /* submit */ },
        modifier = Modifier
            .logRelayUnmask()
            .logRelayTrackClick("checkout_submit_btn") { submitOrder() }
    ) {
        Text("تأیید و پرداخت")
    }
}
```

---

## ۵. قرارداد API سمت سرور (متد `POST` و WebSocket)

LogRelay از دو حالت ارسال از طریق `LogConfig.connectionMode` پشتیبانی می‌کند:

### حالت HTTP دسته‌ای (`LogConnectionMode.NORMAL` — پیش‌فرض)
اندپوینت سرور شما **باید متد `POST`** را در مسیر `<serverUrl>/<uploadPath>` (مثلاً `https://logs.example.com/api/v2/logs/batch`) بپذیرد:

- **متد HTTP:** حتماً `POST`
- **هدرها:**
  - `Content-Type: application/json; charset=utf-8`
  - `Authorization: Bearer <authToken>` (در صورت تنظیم `authToken`)
  - `Content-Encoding: gzip` (وقتی `enableGzip = true` است؛ اگر سرور شما بدنه Gzip را باز نمی‌کند، `enableGzip = false` بگذارید)
- **بدنه درخواست (JSON):** آبجکت شامل `schemaVersion: 2` و آرایه `events: [...]`
- **پاسخ مورد انتظار سرور:** هر کد وضعیت `2xx` به معنای تحویل موفق است و رکوردها از صف محلی Room پاک می‌شوند؛ در غیر این صورت Retry با Exponential Backoff انجام می‌شود.

### حالت وب‌سوکت زنده (`LogConnectionMode.WEB_SOCKET`)
پشتیبانی از **WebSocket حذف نشده است** و در کنار ارسال HTTP حفظ شده است:
- اتصال به `serverUrl` (با اجبار `wss://` در حالت Release) و ارسال هدر `Authorization: Bearer <authToken>`.
- ارسال زنده هر رکورد JSON نسخه ۲ روی سوکت؛ در صورت قطعی اتصال، رکوردها در صف آفلاین محلی باقی می‌مانند و از طریق HTTP `POST` / WorkManager همگام‌سازی می‌شوند.

```kotlin
// راه‌اندازی LogRelay در حالت ارسال زنده WebSocket (با پشتیبان صف آفلاین)
LogTracker.initialize(
    context = this,
    config = LogConfig(
        serverUrl = "wss://logs.example.com/ws/logs",  // در حالت Release فقط wss:// مجاز است
        authToken = "your-api-token",                  // ارسال در هدر Authorization: Bearer
        connectionMode = LogConnectionMode.WEB_SOCKET, // استریم زنده رکوردهای JSON نسخه ۲
        isDebugBuild = BuildConfig.DEBUG,
        enforceHttpsInRelease = true
    )
)

// بستن تمیز اتصال WebSocket در صورت نیاز
LogTracker.stop()
```


---

## ۶. انطباق با قوانین Google Play Data Safety

| دسته داده | وضعیت در LogRelay v2 | توضیحات |
| :--- | :--- | :--- |
| شناسه‌های سخت‌افزاری (IMEI, MAC, Serial, ANDROID_ID) | **جمع‌آوری نمی‌شود** | صرفاً از `installId` و `sessionId` اختصاصی اپ (UUID v4) استفاده می‌شود. |
| اسرار و PII (`token`, `password`, `otp`, شماره تلفن) | **ماسک خودکار پیش از ذخیره** | توسط `PiiScrubber` پیش از ذخیره روی دیسک و ارسال شبکه جایگزین `[REDACTED]` می‌شوند. |
| امنیت انتقال داده | **HTTPS اجباری در Release** | درخواست‌های غیررمزنگاری‌شده (`http://` و `ws://`) در حالت Release مسدود می‌شوند. |
| بخش کودک (Families Policy) | **پشتیبانی کامل** | با `setTrackingEnabled(false)` تمام لاگ‌ها و ارسال‌ها فوراً متوقف می‌شوند. |

---

## ۷. نقشه راه (Roadmap)

- **v2.0 (تکمیل‌شده):** هسته Observability، Breadcrumbs، کرش‌ریپورت، ANR Watchdog، صف آفلاین با Gzip، ماسک خودکار PII، Compose Modifiers، آداپتورهای OkHttp و Media3، اپ نمونه Material 3 و CI.
- **v2.1:** پلاگین Gradle برای آپلود خودکار فایل Mapping و پشتیبانی از R8 ReTrace در سمت سرور.
- **v2.2:** یکپارچه‌سازی عمیق‌تر با Compose Navigation و تحلیل پیشرفته فریم‌های کند (Jank Metrics).
