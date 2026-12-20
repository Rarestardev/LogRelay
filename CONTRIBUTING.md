# Contributing to LogRelay

Thank you for your interest in contributing to **LogRelay**!

## Development Setup

- **JDK:** OpenJDK 21 (Temurin recommended)
- **Android Studio:** Ladybug / Meerkat or newer with AGP 9.3+
- **Min SDK:** API 24 (Android 7.0)

### Running Checks Locally

Before opening a pull request, please verify that unit tests, debug builds, and Android Lint pass:

```bash
./gradlew :logrelay:testDebugUnitTest :logrelay:assembleDebug :app:assembleDebug :logrelay:lintDebug
```

## Coding & Privacy Guidelines

1. **Zero Restricted Hardware IDs:** Never access IMEI, MAC address, hardware Serial, or `ANDROID_ID`.
2. **Privacy by Default:** Any new field or helper that accepts user strings, URLs, or maps must pass through `PiiScrubber`.
3. **KDoc on Public APIs:** Document all public classes, functions, and configuration parameters with clear English KDoc.
4. **Backward Compatibility:** Keep existing `LogTracker.d / i / w / e / wtf / v` signatures source-compatible within the `2.x` line.
5. **Unit Tests:** Add JUnit tests under `logrelay/src/test/` for all new core logic.

## Pull Request Process

1. Fork the repository and create a branch from `master` (e.g. `feat/anr-watchdog` or `fix/queue-eviction`).
2. Keep commits focused and descriptive.
3. Fill out the Pull Request template and link any related issue.
