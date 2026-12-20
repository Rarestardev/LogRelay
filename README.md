<p align="center">
  <img src="docs/social-preview.png" alt="LogRelay v2 — Android &amp; Android TV Observability SDK" width="100%" />
</p>

<h1 align="center">LogRelay v2</h1>

<p align="center">
  <strong>Privacy-first Android &amp; Android TV Observability, Crash Reporting &amp; Support Diagnostics SDK</strong>
</p>

<p align="center">
  <a href="https://jitpack.io/#Rarestardev/LogRelay"><img src="https://jitpack.io/v/Rarestardev/LogRelay.svg" alt="JitPack" /></a>
  <img src="https://img.shields.io/badge/Min%20SDK-24%20(Android%207.0)-brightgreen" alt="Min SDK 24" />
  <img src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/License-Apache%202.0-blue.svg" alt="Apache 2.0 License" />
  <a href="https://github.com/Rarestardev/LogRelay/actions/workflows/ci.yml"><img src="https://github.com/Rarestardev/LogRelay/actions/workflows/ci.yml/badge.svg" alt="Android CI" /></a>
</p>

---

### Documentation & Persian Guide / مستندات فارسی

- **English Guide:** You are reading it below.
- **Persian Documentation (مستندات کامل فارسی):** [docs/README-fa.md](docs/README-fa.md)
- **Editable Persian PDF Guide (راهنمای فارسی PDF قابل ویرایش):** [docs/LogRelay-v2-Guide-fa.pdf](docs/LogRelay-v2-Guide-fa.pdf)

---

## Why LogRelay v2?

**LogRelay v2** is a lightweight, modular, Google Play compliant observability SDK built specifically for **Android Mobile & Android TV** applications:

- **Structured JSON v2 Payloads** — Backward-compatible `d/i/w/e/wtf` logging plus `trackEvent()`, `trackScreen()`, `logApiError()`, `logPlayerError()`, `recordAppStart()`, and `flushWithTicketId()`.
- **Automatic PII & Secret Scrubbing** — Recursively redacts `token`, `authorization`, `password`, `otp`, phone numbers, query strings, and custom keys before anything touches disk or the network.
- **Zero Restricted Hardware IDs** — Uses a per-launch UUID `sessionId` and app-scoped `installId` (never IMEI, MAC, Serial, or `ANDROID_ID`), plus `setTrackingEnabled(false)` for **Google Play Families Policy** / kids profiles.
- **User-Journey Breadcrumbs & Crash/ANR Reporting** — 30-event in-memory ring buffer auto-attached on `WARN`/`ERROR`/`CRASH`/`ANR`, chained `UncaughtExceptionHandler` with atomic disk persistence, and a lightweight `AnrWatchdog` daemon.
- **Low-Memory Android TV Ready** — Disk-capped Room offline queue (default 2 MiB), Gzip batch uploads, exponential backoff retry, background auto-flush, WorkManager periodic sync, rate limiting, and event sampling.
- **Modular Optional Adapters** — Keep your core tiny and opt into `:logrelay-compose` (privacy & tracking Modifiers), `LogRelayOkHttpInterceptor`, and `:logrelay-media3` (ExoPlayer/Media3 listener).
- **Production R8/ProGuard Safe** — Ships with automatic `consumer-rules.pro` so release builds with `isMinifyEnabled = true` never strip Gson models or Room entities.

---

## Architecture

```mermaid
flowchart LR
    App["App / Compose / OkHttp / Media3"] --> Tracker["LogTracker v2 API"]
    Tracker --> Sampler["EventSampler & RateLimiter"]
    Tracker --> Crumbs["BreadcrumbBuffer (Ring 30)"]
    Tracker --> Crash["CrashHandler & AnrWatchdog"]
    Sampler --> Scrubber["PiiScrubber (Redaction)"]
    Crumbs --> Serializer["PayloadSerializer (JSON v2)"]
    Crash --> Serializer
    Scrubber --> Serializer
    Serializer --> Queue["Room Offline Queue (Disk-Capped)"]
    Queue --> Uploader["Gzip Batch Uploader + Exponential Backoff"]
    Uploader --> Server["HTTPS / WSS Ingestion Server"]
```

---

## Installation (JitPack)

Add JitPack to your `settings.gradle.kts`:

```kotlin
// settings.gradle.kts — Register JitPack repository for LogRelay artifacts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") } // Required to resolve com.github.Rarestardev artifacts
    }
}
```

Add the core SDK (and any optional modules you need) to your module's `build.gradle.kts`:

```kotlin
// app/build.gradle.kts — Add LogRelay core and optional adapters
dependencies {
    // Core observability SDK (Room offline queue, OkHttp/Retrofit Gzip batching, Crash/ANR, PII scrubber)
    implementation("com.github.Rarestardev.LogRelay:logrelay:2.0.0")

    // Optional: Jetpack Compose privacy & interaction Modifiers (mask/unmask/tag/click/screen)
    implementation("com.github.Rarestardev.LogRelay:logrelay-compose:2.0.0")

    // Optional: Media3 / ExoPlayer automatic playback error & buffering listener
    implementation("com.github.Rarestardev.LogRelay:logrelay-media3:2.0.0")
}
```

> **R8 / ProGuard:** Every module bundles its own `consumer-rules.pro` automatically — no manual keep rules are required in your app.

---

## Quick Start

### 1. Initialize in `Application.onCreate()`

```kotlin
// MyApp.kt — Configure and initialize LogRelay once at app startup
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val startMs = System.currentTimeMillis() // Capture startup time for cold-start tracking

        LogTracker.initialize(
            context = this,
            config = LogConfig(
                serverUrl = "https://logs.example.com",       // HTTPS enforced automatically in release builds
                uploadPath = "api/logs/batch",                // Batch ingestion endpoint
                authToken = BuildConfig.LOG_API_TOKEN,        // Bearer token (never printed to Logcat)
                isDebugBuild = BuildConfig.DEBUG,             // Allows http:// only in debug builds
                buildFlavor = "prod-tv",                      // Environment / flavor label attached to metadata
                breadcrumbCapacity = 30,                      // Keep last 30 user-journey breadcrumbs in RAM
                maxQueueBytes = 2L * 1024L * 1024L,           // Cap offline Room queue at 2 MiB (Android TV friendly)
                enableGzip = true,                            // Compress batch HTTP uploads with Gzip
                enableCrashReporting = true,                  // Chain UncaughtExceptionHandler + persist crashes
                enableAnrWatchdog = true,                     // Detect main-thread stalls (> 5s) automatically
                anrThresholdMs = 5_000L,                      // ANR detection threshold in milliseconds
                eventSampleRate = 0.25,                       // Sample 25% of routine events (errors/crashes always 100%)
                minLogLevel = "INFO",                         // Ignore VERBOSE/DEBUG logs in release builds
                customRedactedKeys = setOf("national_id"),    // Extra keys scrubbed alongside built-in PII rules
            ),
        )

        // Record cold-start latency metric for performance dashboards
        LogTracker.recordAppStart(durationMs = System.currentTimeMillis() - startMs, coldStart = true)
    }
}
```

### 2. User Context, Events, Screens & Support Ticket Flush

```kotlin
// AuthViewModel.kt — Attach authenticated user context after login (and clear on logout)
LogTracker.setUser(
    userId = "usr_98421",                                     // App-level ID (never IMEI/MAC)
    attributes = mapOf("plan" to "vip", "region" to "IR"),    // Scrubbed automatically
)

// Track structured screen views and custom product events
LogTracker.trackScreen("movie_details", mapOf("contentId" to "mv_404"))
LogTracker.trackEvent("checkout_started", mapOf("plan" to "monthly", "otp" to "123456")) // "otp" -> "[REDACTED]"

// SupportScreen.kt — Generate a short correlation ID (e.g. "LR-8F3A2C") and flush immediately
val ticketCode = LogTracker.flushWithTicketId(note = "Buffering on 4K stream") { ticketId, flushed ->
    // Show ticketId to the user so support can look up their exact session + 30 breadcrumbs
    showBanner("Support reference: $ticketId (synced=$flushed)")
}

// KidsProfileSwitch.kt — Instantly disable all telemetry for Google Play Families Policy
LogTracker.setTrackingEnabled(false)

// Clear user context cleanly on logout
LogTracker.clearUser()
```

### 3. Automatic OkHttp Instrumentation (`LogRelayOkHttpInterceptor`)

```kotlin
// NetworkModule.kt — Attach LogRelayOkHttpInterceptor to your existing OkHttpClient
val okHttpClient = OkHttpClient.Builder()
    .addInterceptor(
        LogRelayOkHttpInterceptor(
            slowRequestThresholdMs = 3_000L, // Automatically logs "slow_http_request" if latency >= 3s
        ),
    )
    .build()
// Every request records a scrubbed "network" breadcrumb; HTTP >= 400 and IOExceptions auto-call logApiError().
```

### 4. Jetpack Compose Privacy & Tracking Modifiers (`:logrelay-compose`)

```kotlin
// CheckoutScreen.kt — Declarative privacy masking & automatic interaction tracking in Compose
@Composable
fun CheckoutScreen(onSubmit: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .logRelayTrackScreen("checkout"), // Automatically calls LogTracker.trackScreen("checkout")
    ) {
        // Mark sensitive inputs as MASKED in Compose semantics so they are never exposed
        OutlinedTextField(
            value = otpCode,
            onValueChange = { otpCode = it },
            modifier = Modifier
                .logRelayMask()               // Marks node as LogRelayPrivacyMode.MASKED
                .logRelayTag("otp_input"),    // Stable observability tag
        )

        // Explicitly unmask a safe CTA and auto-record a UI breadcrumb + click event on tap
        Box(
            modifier = Modifier
                .logRelayUnmask()                                // Marks node as LogRelayPrivacyMode.UNMASKED
                .logRelayTrackClick("checkout_submit") {         // Records UI breadcrumb + "ui_click_checkout_submit"
                    onSubmit()
                },
        ) {
            Text("Confirm Payment")
        }
    }
}
```

### 5. Media3 / ExoPlayer Listener (`:logrelay-media3`)

```kotlin
// PlayerController.kt — Attach LogRelayMedia3Listener to automatically capture playback errors & buffering
val mediaListener = LogRelayMedia3Listener(
    contentIdProvider = { currentMovie.id },       // Active content identifier
    streamTypeProvider = { "HLS" },                // Stream protocol (HLS / DASH / MP4)
    qualityProvider = { activeRenditionLabel },    // Current video quality (e.g., "1080p", "4K")
    positionMsProvider = { exoPlayer.currentPosition }, // Playback position at error time
)
exoPlayer.addListener(mediaListener)
// PlaybackExceptions auto-call LogTracker.logPlayerError(); BUFFERING/READY/ENDED add "player" breadcrumbs.
```

---

## Backend API Contract (HTTP `POST` & WebSocket)

LogRelay supports two transport modes via `LogConfig.connectionMode`:

### 1. HTTP Batch Upload (`LogConnectionMode.NORMAL` — Default)
Your ingestion endpoint **must accept HTTP `POST`** requests at `<serverUrl>/<uploadPath>` (for example `https://logs.example.com/api/v2/logs/batch`).

- **HTTP Method:** `POST` (required)
- **Headers:**
  - `Content-Type: application/json; charset=utf-8`
  - `Authorization: Bearer <authToken>` (sent automatically when `authToken` is configured)
  - `Content-Encoding: gzip` (sent automatically when `enableGzip = true`; set `enableGzip = false` if your server does not decompress Gzip request bodies)
- **Request Body (`JSON`):**
  ```json
  {
    "schemaVersion": 2,
    "events": [
      {
        "schemaVersion": 2,
        "eventId": "9f2b1c4a-...",
        "recordType": "API_ERROR",
        "level": "ERROR",
        "tag": "NETWORK",
        "message": "HTTP 500 on /api/v1/checkout",
        "sessionId": "...",
        "installId": "...",
        "timestampUtc": "2026-12-20T09:30:00Z",
        "breadcrumbs": [ ... ],
        "device": { ... }
      }
    ]
  }
  ```
- **Expected Response:** Any `2xx` HTTP status code marks the batch as delivered and removes those records from the local Room queue. Non-`2xx` responses or network errors trigger exponential backoff retries.

### 2. Real-Time WebSocket (`LogConnectionMode.WEB_SOCKET`)
WebSocket delivery is **retained** alongside HTTP batching. When `connectionMode = LogConnectionMode.WEB_SOCKET`:
- Connects to `serverUrl` (`wss://` is enforced in release builds when `enforceHttpsInRelease = true`) with `Authorization: Bearer <authToken>`.
- Streams each canonical v2 JSON event frame in real time as it is captured.
- If the socket is disconnected, records stay safely in the local offline queue and can still flush over HTTP `POST` (or WorkManager periodic sync).

```kotlin
// Configure LogRelay for real-time WebSocket streaming (with offline queue fallback)
LogTracker.initialize(
    context = this,
    config = LogConfig(
        serverUrl = "wss://logs.example.com/ws/logs", // Must be wss:// in release builds
        authToken = "your-api-token",                 // Sent in Authorization: Bearer header
        connectionMode = LogConnectionMode.WEB_SOCKET, // Stream canonical v2 JSON frames live
        isDebugBuild = BuildConfig.DEBUG,
        enforceHttpsInRelease = true
    )
)

// Optional: close the WebSocket cleanly when shutting down
LogTracker.stop()
```

## Google Play Data Safety & Privacy Compliance

| Privacy Area | LogRelay v2 Behavior |
| :--- | :--- |
| **Hardware Identifiers** | **Never collected.** Zero access to IMEI, MAC, Serial, IMSI, or `ANDROID_ID`. Uses app-scoped UUID `installId` & per-launch `sessionId`. |
| **PII & Secret Redaction** | Automatic recursive scrubbing for `token`, `authorization`, `password`, `otp`, `secret`, `api_key`, bearer headers, phone numbers, and custom keys. |
| **Transport Encryption** | Enforces `https://` and `wss://` in release builds (`enforceHttpsInRelease = true`); cleartext throws `SecurityException`. |
| **Families Policy / Opt-Out** | One-call `LogTracker.setTrackingEnabled(false)` halts all logging, breadcrumbs, and uploads immediately. |
| **Compose Sensitive UI** | `Modifier.logRelayMask()` / `Modifier.logRelayUnmask()` mark sensitive composables in the semantics tree. |
| **Disk Footprint (Android TV)** | Bounded Room queue (`maxQueueBytes = 2 MiB`) with FIFO eviction so storage never grows unbounded. |

---

## Sample App (`:app`)

The included Material 3 Jetpack Compose sample app (Light & Dark themes) showcases the entire SDK live:

1. **Live Dashboard** — Displays `sessionId`, `installId`, Login/Logout user switching, Families Policy toggle, queue usage meter, and all 23 device/display/network/VPN metadata fields.
2. **Scenario Simulator** — One-tap triggers for `D/I/W/E` logs, custom events, screen views, breadcrumbs, API errors (with live token/OTP scrubbing), Media3 player errors, Compose privacy modifiers (`logRelayMask` / `logRelayUnmask` / `logRelayTrackClick`), simulated uncaught crash, and **Support Ticket + Flush Now** returning a live `LR-XXXXXX` code.
3. **Payload & Breadcrumbs Inspector** — Live pretty-printed JSON v2 viewer proving automatic `[REDACTED]` scrubbing alongside the chronological 30-item breadcrumb timeline.

---

## Roadmap

- **v2.0 (Current — Observability Core & Adapters):** Structured JSON v2, Breadcrumbs, CrashHandler, AnrWatchdog, PII Scrubber, EventSampler, Disk-Capped Offline Queue + Gzip Batching, Support Ticket IDs (`LR-XXXXXX`), `LogRelayOkHttpInterceptor`, `:logrelay-compose`, `:logrelay-media3`, and `consumer-rules.pro`.
- **v2.1 (Symbolication & Mapping):** Gradle plugin for automatic R8/ProGuard `mapping.txt` uploads and server-side ReTrace stack-trace deobfuscation.
- **v2.2 (Navigation & Deep Profiling):** Compose Navigation `NavController` auto-listener, frame-drop/jank metrics for Android TV Leanback & Compose TV, and OpenTelemetry OTLP exporter.

---

## License

Licensed under the **Apache License 2.0** — see [LICENSE](LICENSE) for details.
