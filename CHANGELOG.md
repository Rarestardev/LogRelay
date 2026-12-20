# Changelog

All notable changes to **LogRelay** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [2.0.0] - 2026-12-20

### Added
- **Structured Observability Schema v2:** Added `trackEvent(name, params)` and `trackScreen(screenName, params)` alongside backward-compatible `d / i / w / e / wtf / v` methods.
- **Session & User Lifecycle:** Added `SessionManager` with per-launch `sessionId` (UUID v4), app-scoped `installId` (UUID v4), `setUser(userId, attributes)`, `clearUser()`, and `flushNow()`.
- **Breadcrumbs Ring Buffer:** Added thread-safe `BreadcrumbBuffer` (default 30 items) automatically attached to `WARN`, `ERROR`, `ASSERT`, and `CRASH` records.
- **Uncaught Crash Reporting:** Added chained `CrashHandler` persisting crash stack traces and breadcrumbs to disk for automatic upload on next launch.
- **Rich Device, Display & Network Metadata:** Added `DeviceMetadataProvider` capturing hardware, screen px/dp/dpi, orientation, ABI, RAM/storage, network type, VPN state, foreground state, and Mobile/TV platform detection.
- **Specialized Error Helpers:** Added `logApiError(...)` and `logPlayerError(...)` for structured backend and media playback diagnostics.
- **Offline Queue & Gzip Batch Upload:** Added disk-capped Room queue (`OfflineQueueManager`), Gzip request compression, exponential backoff retries, background flush, and WorkManager sync.
- **Privacy & Security Controls:** Added `PiiScrubber` (auto-redacting tokens, auth headers, passwords, OTPs, phone numbers, and custom keys), sliding-window `RateLimiter`, release HTTPS enforcement, and `setTrackingEnabled(Boolean)` for Google Play Families Policy compliance.
- **Unit Test Suite:** Added JUnit tests for `BreadcrumbBuffer`, `PiiScrubber`, `RateLimiter`, `PayloadSerializer`, `OfflineQueueManager`, and `LogConfig`.
- **Redesigned Sample App:** Rebuilt `:app` in Jetpack Compose + Material 3 with Light/Dark theme switcher, Live Status Dashboard, Scenario Simulator, and Live JSON/Breadcrumbs Inspector.
- **Open-Source Standards:** Switched to Apache-2.0 license, added GitHub Actions CI, issue/PR templates, `CONTRIBUTING.md`, `SECURITY.md`, and updated `jitpack.yml` to OpenJDK 21.

## [1.0.1] - 2026-09-13

### Added
- Initial release of LogRelay with Room local storage, HTTP/WebSocket transport, WorkManager periodic sync, and basic Compose sample viewer.
