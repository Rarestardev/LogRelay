# LogRelay v2

**Production-ready Android Observability, Support Diagnostics & Crash Reporting SDK for Mobile and Android TV.**

[![JitPack](https://jitpack.io/v/Rarestardev/LogRelay.svg)](https://jitpack.io/#Rarestardev/LogRelay)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-API%2024%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/about/versions/nougat)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2%2B-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![CI](https://github.com/Rarestardev/LogRelay/actions/workflows/ci.yml/badge.svg)](https://github.com/Rarestardev/LogRelay/actions/workflows/ci.yml)

LogRelay v2 upgrades traditional Android logging into a lightweight, privacy-first observability pipeline engineered for **support ticket diagnostics**, **unhandled crash reporting**, **user-journey breadcrumbs**, and **low-memory Android TV & mobile devices** — fully aligned with Google Play Data Safety & Families Policy requirements.

---

## Key Features

- **Structured JSON Schema v2:** Backward-compatible `d / i / w / e / wtf / v` APIs alongside `trackEvent(name, params)` and `trackScreen(screenName)`.
- **Session & User Lifecycle:** Automatic per-launch `sessionId` (UUID v4) and app-scoped `installId` (UUID v4 — zero restricted hardware IDs), plus `setUser(userId, attributes)`, `clearUser()`, and on-demand `flushNow()` for support tickets.
- **In-Memory Breadcrumbs Ring Buffer:** Tracks the last N (default 30) screens, events, UI clicks, and network actions and automatically attaches them to `WARN`, `ERROR`, `ASSERT`, and `CRASH` payloads.
- **Safe Uncaught Crash Handler:** Chained `UncaughtExceptionHandler` that persists crash stack traces + breadcrumbs to disk and uploads them on the next launch.
- **Rich Device, Display & Network Metadata:** `manufacturer`, `model`, `brand`, `androidVersion`, `apiLevel`, `screenPx`, `screenDp`, `densityDpi`, `orientation`, `abi`, `ramFreeMb`/`ramTotalMb`, `storageFreeMb`, `networkType` (`wifi`/`cellular`/`ethernet`/`offline`), `vpnActive`, `locale`, `isForeground`, `appVersionName`, `appVersionCode`, `buildFlavor`, `platform` (`mobile`/`tv`), `timestampUtc`, and `timezone`.
- **Specialized Error Helpers:** First-class `logApiError(...)` (scrubbing tokens/OTPs from URLs and bodies) and `logPlayerError(...)` (ExoPlayer/media diagnostics with `contentId`, `quality`, `streamType`, `positionMs`).
- **Disk-Capped Offline Queue & Gzip Batching:** Room-backed queue with configurable byte cap (ideal for low-storage Android TV boxes), Gzip HTTP compression, exponential backoff retries, background-transition flush, and WorkManager periodic sync.
- **Privacy & Play Compliance by Default:** Automatic PII/secret redaction (`token`, `authorization`, `password`, `otp`, phone numbers, Bearer/JWT tokens, plus custom keys), Release HTTPS enforcement, sliding-window `RateLimiter`, and a runtime `setTrackingEnabled(Boolean)` switch for Families Policy / Kids profiles.

---

## Architecture

```mermaid
flowchart LR
    subgraph App["Host Android / TV App"]
        A1["d/i/w/e · trackEvent · trackScreen"]
        A2["logApiError · logPlayerError"]
        A3["UncaughtExceptionHandler (CrashHandler)"]
    end

    subgraph Core["LogRelay v2 Core Pipeline"]
        RL["RateLimiter
(Sliding Window)"]
        PII["PiiScrubber
(Keys, URLs, JWT, OTP, Phone)"]
        CTX["Context Enricher
BreadcrumbBuffer + SessionManager +
DeviceMetadataProvider"]
        SER["PayloadSerializer
(Canonical JSON v2)"]
    end

    subgraph Delivery["Offline Persistence & Upload"]
        Q["OfflineQueueManager
(Disk-Capped Room Queue)"]
        UP["Batch Uploader
(Gzip · Exponential Backoff ·
HTTPS Release Guard · WorkManager)"]
    end

    SRV[("Observability / Support
Backend Server")]

    A1 --> RL
    A2 --> RL
    A3 -->|Persist to Disk -> Next Launch| Q
    RL --> PII
    PII --> CTX
    CTX --> SER
    SER --> Q
    Q --> UP
    UP -->|HTTPS POST Batch| SRV
```

---

## Installation (JitPack)

### 1. Add JitPack to `settings.gradle.kts` (or `settings.gradle`)

**Kotlin DSL (`settings.gradle.kts`):**
```kotlin
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven(url = "https://jitpack.io")
    }
}
```

**Groovy (`settings.gradle`):**
```groovy
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url 'https://jitpack.io' }
    }
}
```

### 2. Add the Dependency

**Kotlin DSL (`build.gradle.kts`):**
```kotlin
dependencies {
    implementation("com.github.Rarestardev:LogRelay:2.0.0")
}
```

**Groovy (`build.gradle`):**
```groovy
dependencies {
    implementation 'com.github.Rarestardev:LogRelay:2.0.0'
}
```

---

## Quick Start

### 1. Initialize in `Application.onCreate()`

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LogTracker.initialize(
            context = this,
            config = LogConfig(
                serverUrl = "https://logs.yourdomain.com",
                uploadPath = "api/v2/logs/batch",
                authToken = "your-ingest-token",
                isDebugBuild = BuildConfig.DEBUG,
                enforceHttpsInRelease = true,
                buildFlavor = BuildConfig.FLAVOR,
                breadcrumbCapacity = 30,
                batchSize = 20,
                maxQueueBytes = 2L * 1024L * 1024L, // 2 MB cap
                enableGzip = true,
                enableCrashReporting = true,
                customRedactedKeys = setOf("sessionSecret", "loyaltyPin"),
            ),
        )
    }
}
```

### 2. Session & User Lifecycle

```kotlin
// After login (sensitive attributes like phone/token are scrubbed automatically)
LogTracker.setUser(
    userId = "usr_84920",
    attributes = mapOf("plan" to "premium_tv", "region" to "IR"),
)

// On logout
LogTracker.clearUser()
```

### 3. Structured Logs, Events, Screens & Breadcrumbs

```kotlin
LogTracker.trackScreen("VideoPlayerScreen", mapOf("contentId" to "movie_481516"))
LogTracker.trackEvent("checkout_started", mapOf("plan" to "annual_vip"))
LogTracker.addBreadcrumb(category = "ui.click", message = "Selected 1080p stream")

LogTracker.d("Cache", "Prefetched 4 HLS segments")
LogTracker.w("Network", "Bitrate stepped down to 480p")
LogTracker.e("DRM", "Widevine license renewal failed", exception)
```

### 4. Specialized API & Video Player Error Helpers

```kotlin
// Query tokens, OTPs, and Bearer headers are automatically redacted
LogTracker.logApiError(
    endpoint = "https://api.yourdomain.com/v2/auth/verify?token=eyJ...&otp=482910",
    httpMethod = "POST",
    httpStatus = 503,
    durationMs = 1420L,
    errorSnippet = responseBodySnippet,
)

LogTracker.logPlayerError(
    contentId = "movie_481516",
    playerErrorCode = "EXO_DECODER_INIT_FAILED",
    quality = "1080p",
    streamType = "HLS",
    positionMs = 184_500L,
)
```

### 5. Immediate Flush on Support Ticket & Families Policy Toggle

```kotlin
// Flush all queued diagnostics immediately when a user submits a support ticket
LogTracker.flushNow { success ->
    // Notify UI or attach sessionId to the support ticket
}

// Disable all telemetry immediately for Kids / Families profiles
LogTracker.setTrackingEnabled(false)
```

---

## Google Play Data Safety & Privacy Compliance

| Compliance Area | LogRelay v2 Behavior |
| :--- | :--- |
| **Restricted Hardware IDs** | **Never collected.** Does not read or transmit IMEI, MAC address, hardware Serial, SIM ID, or `ANDROID_ID`. |
| **Identifiers Used** | Generates an in-memory per-launch `sessionId` (UUID v4) and an app-scoped `installId` (UUID v4 in app-private storage, reset on uninstall). |
| **PII & Secret Redaction** | Automatically masks `token`, `authorization`, `password`, `secret`, `apiKey`, `otp`, `cookie`, `phone`, Bearer/JWT tokens, and user-defined `customRedactedKeys` across params, URLs, messages, and stack traces. |
| **Transport Security** | Enforces `https://` / `wss://` in release builds (`enforceHttpsInRelease = true`) and avoids logging auth headers to Logcat. |
| **Families Policy / Consent** | Runtime kill switch via `LogTracker.setTrackingEnabled(false)` halts collection, breadcrumbs, and uploads immediately. |
| **Data Minimization** | Bounded disk queue (`maxQueueBytes`), sliding-window `RateLimiter`, and Gzip batch compression. |

---

## Sample App (Jetpack Compose + Material 3)

The included `:app` module demonstrates every LogRelay v2 feature in a clean Light & Dark Material 3 interface:

| Live Status Dashboard | Scenario Simulator | Live JSON & Breadcrumbs Inspector |
| :---: | :---: | :---: |
| Session/Install IDs, Login/Logout, Families Toggle, Queue Cap & Device/Network Cards | `D/I/W/E` Logs, `trackEvent`, `trackScreen`, API/Player Errors, Crash Test & Support Flush | Pretty-printed JSON with live `[REDACTED]` PII badges, Breadcrumbs Timeline & Room Queue |

*(Run `:app` on an emulator or device to capture Light/Dark screenshots and drop them into `docs/screenshots/`.)*

---

## Roadmap

- **`v2.0` — Observability Core (Current)**
  - Structured JSON v2 schema, Session/Install UUIDs, Breadcrumbs ring buffer, chained CrashHandler, PII Scrubber, RateLimiter, Disk-capped Room queue with Gzip + Exponential Backoff, API & Video Player helpers, Material 3 Sample App, and Unit Test suite.
- **`v2.1` — Gradle Mapping Uploader & R8 ReTrace Support**
  - Companion Gradle plugin to automatically upload ProGuard/R8 `mapping.txt` artifacts per `versionCode` / `buildFlavor` and server-side ReTrace symbolication helpers.
- **`v2.2` — ANR Watchdog & Jetpack Compose Navigation Integration**
  - Main-thread ANR watchdog with thread dumps and an optional `logrelay-compose` artifact for automatic `NavController` screen tracking and recomposition diagnostics.

---

## Contributing & Security

- Please read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.
- To report a security vulnerability or PII redaction bypass, see [SECURITY.md](SECURITY.md).
- See [CHANGELOG.md](CHANGELOG.md) for release history.

## License

Licensed under the [Apache License 2.0](LICENSE).
