package com.rarestardev.logrelay.core

/**
 * Immutable configuration for initializing [LogTracker].
 *
 * All v1 parameters retain their original names, positions, and default values for full
 * backward compatibility, while v2 adds production observability, security, privacy, ANR
 * detection, sampling, and offline queue tuning options.
 *
 * @property serverUrl Base URL of the ingestion server (HTTPS/HTTP for [LogConnectionMode.NORMAL]
 * or WSS/WS for [LogConnectionMode.WEB_SOCKET]).
 * @property uploadPath Relative or absolute API endpoint path for batch uploads (default: {@code "api/logs/batch"}).
 * @property authToken Optional Bearer token attached to the {@code Authorization} header.
 * @property periodicSyncEnabled When {@code true}, schedules a periodic WorkManager job to flush queued logs.
 * @property connectionMode Transport mode for log delivery (default: [LogConnectionMode.NORMAL]).
 * @property isDebugBuild Indicates whether the host app is running a debug build. Used together with
 * [enforceHttpsInRelease] to permit cleartext endpoints only during local development.
 * @property enforceHttpsInRelease When {@code true} and [isDebugBuild] is {@code false}, cleartext
 * {@code http://} and {@code ws://} endpoints are rejected with a [SecurityException].
 * @property buildFlavor Optional product flavor or environment label (e.g., {@code "prod"}, {@code "staging"}, {@code "tv"}).
 * @property breadcrumbCapacity Maximum number of recent breadcrumbs kept in the in-memory ring buffer (default: 30).
 * @property maxQueueBytes Maximum on-disk byte budget for the offline queue before oldest entries are evicted
 * (default: 2 MB, tuned for low-memory Android TV devices).
 * @property batchSize Maximum number of records sent per HTTP batch request (default: 20).
 * @property maxRetryAttempts Maximum consecutive upload failures before a record is dropped (default: 5).
 * @property baseRetryDelayMs Initial backoff delay in milliseconds after a failed upload (default: 5,000 ms).
 * @property maxRetryDelayMs Maximum exponential backoff cap in milliseconds (default: 300,000 ms).
 * @property enableGzip When {@code true}, compresses HTTP batch request bodies with Gzip ({@code Content-Encoding: gzip}).
 * @property enableCrashReporting When {@code true}, installs a chained [Thread.UncaughtExceptionHandler] that persists
 * crashes and breadcrumbs to disk for upload on the next launch.
 * @property rateLimitMaxEvents Maximum events accepted per [rateLimitWindowMs] before rate limiting engages (default: 120).
 * @property rateLimitWindowMs Sliding window duration in milliseconds for the rate limiter (default: 60,000 ms).
 * @property customRedactedKeys Additional parameter or query keys to redact automatically alongside built-in PII rules.
 * @property trackingEnabledByDefault Initial tracking state; set to {@code false} to start opted-out
 * (e.g., for Google Play Families Policy / kids profiles).
 * @property enableAnrWatchdog When {@code true}, starts a lightweight background daemon thread that detects
 * main-thread stalls exceeding [anrThresholdMs] and records structured ANR reports.
 * @property anrThresholdMs Duration in milliseconds the main thread must remain unresponsive before an ANR is
 * reported (default: 5,000 ms).
 * @property eventSampleRate Sampling probability in {@code 0.0..1.0} applied to routine logs, events, and screen
 * views (default: {@code 1.0}). High-priority records (warnings, errors, crashes, ANRs, API/player errors) always
 * bypass sampling and are captured at 100%.
 * @property minLogLevel Minimum severity level recorded for standard logs ({@code VERBOSE}, {@code DEBUG},
 * {@code INFO}, {@code WARNING}, {@code ERROR}, {@code ASSERT}; default: {@code "VERBOSE"}).
 * @property mappingUuid Optional R8/ProGuard mapping UUID correlating obfuscated crash and ANR stack traces
 * with the matching {@code mapping.txt} uploaded to the backend. When {@code null}, [com.rarestardev.logrelay.metadata.DeviceMetadataProvider]
 * falls back to the {@code com.rarestardev.logrelay.MAPPING_UUID} manifest meta-data value.
 */
data class LogConfig(
    val serverUrl: String,
    val uploadPath: String = "api/logs/batch",
    val authToken: String? = null,
    val periodicSyncEnabled: Boolean = true,
    val connectionMode: LogConnectionMode = LogConnectionMode.NORMAL,
    val isDebugBuild: Boolean = false,
    val enforceHttpsInRelease: Boolean = true,
    val buildFlavor: String = "default",
    val breadcrumbCapacity: Int = 30,
    val maxQueueBytes: Long = DEFAULT_MAX_QUEUE_BYTES,
    val batchSize: Int = 20,
    val maxRetryAttempts: Int = 5,
    val baseRetryDelayMs: Long = 5_000L,
    val maxRetryDelayMs: Long = 300_000L,
    val enableGzip: Boolean = true,
    val enableCrashReporting: Boolean = true,
    val rateLimitMaxEvents: Int = 120,
    val rateLimitWindowMs: Long = 60_000L,
    val customRedactedKeys: Set<String> = emptySet(),
    val trackingEnabledByDefault: Boolean = true,
    val enableAnrWatchdog: Boolean = true,
    val anrThresholdMs: Long = DEFAULT_ANR_THRESHOLD_MS,
    val eventSampleRate: Double = 1.0,
    val minLogLevel: String = "VERBOSE",
    val mappingUuid: String? = null,
) {
    /**
     * Default constant values for [LogConfig].
     */
    companion object {
        /** Default offline queue byte cap (2 MiB). */
        const val DEFAULT_MAX_QUEUE_BYTES: Long = 2L * 1024L * 1024L

        /** Default main-thread stall threshold for ANR detection (5 seconds). */
        const val DEFAULT_ANR_THRESHOLD_MS: Long = 5_000L
    }
}
