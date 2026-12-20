package com.rarestardev.logrelay.model

import com.google.gson.annotations.SerializedName

/**
 * Classifies the kind of observability record produced by [com.rarestardev.logrelay.core.LogTracker].
 */
enum class RecordType {
    /** Standard log line ({@code v/d/i/w/e/wtf/log}). */
    LOG,

    /** Structured custom product or diagnostic event ({@code trackEvent}). */
    EVENT,

    /** Screen view transition ({@code trackScreen}). */
    SCREEN,

    /** Structured HTTP/API error report ({@code logApiError}). */
    API_ERROR,

    /** Structured video/media playback error report ({@code logPlayerError}). */
    PLAYER_ERROR,

    /** Unhandled fatal crash report captured by the crash handler. */
    CRASH,

    /** Application Not Responding (ANR) stall captured by the ANR watchdog. */
    ANR
}

/**
 * A single user-journey breadcrumb captured in the in-memory ring buffer.
 *
 * @property category Short category such as {@code "navigation"}, {@code "event"}, {@code "network"}, or {@code "ui"}.
 * @property message Human-readable description of the breadcrumb.
 * @property level Severity level (e.g., {@code "INFO"}, {@code "WARNING"}, {@code "ERROR"}).
 * @property data Optional scrubbed key-value metadata attached to the breadcrumb.
 * @property timestampUtc ISO-8601 UTC timestamp of when the breadcrumb was recorded.
 */
data class Breadcrumb(
    @SerializedName("category") val category: String,
    @SerializedName("message") val message: String,
    @SerializedName("level") val level: String = "INFO",
    @SerializedName("data") val data: Map<String, Any?> = emptyMap(),
    @SerializedName("timestampUtc") val timestampUtc: String,
)

/**
 * Authenticated user context attached to observability records.
 *
 * @property userId Application-level user identifier (never a hardware identifier).
 * @property attributes Optional scrubbed user attributes (e.g., plan tier, role, region).
 */
data class UserContext(
    @SerializedName("userId") val userId: String,
    @SerializedName("attributes") val attributes: Map<String, Any?> = emptyMap(),
)

/**
 * Structured representation of a captured [Throwable].
 *
 * @property type Fully-qualified exception class name.
 * @property message Scrubbed exception message, if present.
 * @property stackTrace Scrubbed stack trace string.
 */
data class ThrowablePayload(
    @SerializedName("type") val type: String,
    @SerializedName("message") val message: String?,
    @SerializedName("stackTrace") val stackTrace: String,
)

/**
 * Privacy-safe device, display, memory, network, and application metadata snapshot.
 *
 * Collects zero restricted hardware identifiers (no IMEI, MAC address, serial, or ANDROID_ID).
 *
 * @property manufacturer Hardware manufacturer (e.g., {@code "Google"}, {@code "Samsung"}).
 * @property model Device model name.
 * @property brand Device brand name.
 * @property androidVersion Android OS release string (e.g., {@code "14"}).
 * @property apiLevel Android SDK integer level (e.g., {@code 34}).
 * @property screenPx Display resolution in physical pixels (e.g., {@code "1080x2400"}).
 * @property screenDp Display dimensions in density-independent pixels (e.g., {@code "411x914"}).
 * @property densityDpi Screen density in DPI (e.g., {@code 420}).
 * @property orientation Current screen orientation ({@code "portrait"}, {@code "landscape"}, or {@code "unknown"}).
 * @property abi Primary CPU ABI (e.g., {@code "arm64-v8a"}).
 * @property ramFreeMb Available system RAM in megabytes.
 * @property ramTotalMb Total system RAM in megabytes.
 * @property storageFreeMb Available internal storage in megabytes.
 * @property networkType Active transport type: {@code "wifi"}, {@code "cellular"}, {@code "ethernet"}, or {@code "offline"}.
 * @property vpnActive {@code true} if an active VPN transport is detected.
 * @property locale Device locale language tag (e.g., {@code "en-US"}, {@code "fa-IR"}).
 * @property isForeground {@code true} if the host application currently has a started Activity in the foreground.
 * @property appVersionName Host app {@code versionName}.
 * @property appVersionCode Host app {@code longVersionCode}.
 * @property buildFlavor Configured build flavor or environment label.
 * @property platform Device form factor: {@code "mobile"} or {@code "tv"}.
 * @property timestampUtc ISO-8601 UTC timestamp when this snapshot was collected.
 * @property timezone Device timezone identifier (e.g., {@code "Asia/Tehran"}).
 * @property mappingUuid Optional R8/ProGuard mapping UUID linking obfuscated crash and ANR stack traces to the exact {@code mapping.txt} for this build.
 */
data class DeviceMetadata(
    @SerializedName("manufacturer") val manufacturer: String,
    @SerializedName("model") val model: String,
    @SerializedName("brand") val brand: String,
    @SerializedName("androidVersion") val androidVersion: String,
    @SerializedName("apiLevel") val apiLevel: Int,
    @SerializedName("screenPx") val screenPx: String,
    @SerializedName("screenDp") val screenDp: String,
    @SerializedName("densityDpi") val densityDpi: Int,
    @SerializedName("orientation") val orientation: String,
    @SerializedName("abi") val abi: String,
    @SerializedName("ramFreeMb") val ramFreeMb: Long,
    @SerializedName("ramTotalMb") val ramTotalMb: Long,
    @SerializedName("storageFreeMb") val storageFreeMb: Long,
    @SerializedName("networkType") val networkType: String,
    @SerializedName("vpnActive") val vpnActive: Boolean,
    @SerializedName("locale") val locale: String,
    @SerializedName("isForeground") val isForeground: Boolean,
    @SerializedName("appVersionName") val appVersionName: String,
    @SerializedName("appVersionCode") val appVersionCode: Long,
    @SerializedName("buildFlavor") val buildFlavor: String,
    @SerializedName("platform") val platform: String,
    @SerializedName("timestampUtc") val timestampUtc: String,
    @SerializedName("timezone") val timezone: String,
    @SerializedName("mappingUuid") val mappingUuid: String? = null,
)

/**
 * Live diagnostic snapshot of the offline queue and delivery pipeline.
 *
 * @property pendingCount Number of records currently stored in the offline queue.
 * @property pendingBytes Approximate total serialized payload size in bytes currently queued on disk.
 * @property maxQueueBytes Configured maximum queue byte budget.
 * @property lastFlushSuccess Outcome of the most recent flush attempt, or {@code null} if no flush has run yet.
 * @property lastFlushTimestampUtc ISO-8601 UTC timestamp of the most recent flush attempt, if any.
 * @property droppedByRateLimit Cumulative count of records dropped by the rate limiter in this process.
 * @property droppedByQueueCap Cumulative count of records evicted or dropped due to the queue byte cap.
 */
data class QueueStats(
    val pendingCount: Int = 0,
    val pendingBytes: Long = 0L,
    val maxQueueBytes: Long = 2L * 1024L * 1024L,
    val lastFlushSuccess: Boolean? = null,
    val lastFlushTimestampUtc: String? = null,
    val droppedByRateLimit: Long = 0L,
    val droppedByQueueCap: Long = 0L,
)

/**
 * Canonical LogRelay v2 JSON observability envelope.
 *
 * @property schemaVersion Payload schema version (always {@code 2} for LogRelay v2).
 * @property eventId Unique UUID v4 identifier for this record.
 * @property recordType Classification of this record ([RecordType]).
 * @property level Severity level (e.g., {@code "DEBUG"}, {@code "INFO"}, {@code "WARNING"}, {@code "ERROR"}, {@code "ASSERT"}).
 * @property tag Logical component or feature tag.
 * @property name Optional structured event or screen name.
 * @property message Scrubbed human-readable message.
 * @property params Scrubbed structured key-value parameters.
 * @property throwable Optional structured exception details.
 * @property breadcrumbs Recent user-journey breadcrumbs, automatically attached for
 * {@code WARNING}, {@code ERROR}, {@code ASSERT}/{@code WTF}, and {@code CRASH} records.
 * @property sessionId Per-launch UUID v4 session identifier.
 * @property installId App-scoped persistent UUID v4 install identifier.
 * @property user Optional authenticated user context set via {@code setUser}.
 * @property device Rich device, display, memory, and network metadata snapshot.
 * @property timestampUtc ISO-8601 UTC timestamp when this record was created.
 * @property timezone Device timezone identifier.
 */
data class LogEventPayload(
    @SerializedName("schemaVersion") val schemaVersion: Int = SCHEMA_VERSION,
    @SerializedName("eventId") val eventId: String,
    @SerializedName("recordType") val recordType: RecordType,
    @SerializedName("level") val level: String,
    @SerializedName("tag") val tag: String,
    @SerializedName("name") val name: String? = null,
    @SerializedName("message") val message: String,
    @SerializedName("params") val params: Map<String, Any?> = emptyMap(),
    @SerializedName("throwable") val throwable: ThrowablePayload? = null,
    @SerializedName("breadcrumbs") val breadcrumbs: List<Breadcrumb>? = null,
    @SerializedName("sessionId") val sessionId: String,
    @SerializedName("installId") val installId: String,
    @SerializedName("user") val user: UserContext? = null,
    @SerializedName("device") val device: DeviceMetadata,
    @SerializedName("timestampUtc") val timestampUtc: String,
    @SerializedName("timezone") val timezone: String,
) {
    /**
     * Schema constants for [LogEventPayload].
     */
    companion object {
        /** Current canonical JSON schema version. */
        const val SCHEMA_VERSION: Int = 2
    }
}