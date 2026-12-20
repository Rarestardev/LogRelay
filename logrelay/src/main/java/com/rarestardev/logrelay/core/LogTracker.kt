package com.rarestardev.logrelay.core

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.rarestardev.logrelay.anr.AnrReport
import com.rarestardev.logrelay.anr.AnrWatchdog
import com.rarestardev.logrelay.api.LogWebSocketManager
import com.rarestardev.logrelay.api.LogWithHttpManager
import com.rarestardev.logrelay.api.RetrofitClient
import com.rarestardev.logrelay.breadcrumbs.BreadcrumbBuffer
import com.rarestardev.logrelay.crash.CrashHandler
import com.rarestardev.logrelay.database.LogEntity
import com.rarestardev.logrelay.database.LogRelayDatabase
import com.rarestardev.logrelay.metadata.DeviceMetadataProvider
import com.rarestardev.logrelay.model.Breadcrumb
import com.rarestardev.logrelay.model.DeviceMetadata
import com.rarestardev.logrelay.model.LogEventPayload
import com.rarestardev.logrelay.model.QueueStats
import com.rarestardev.logrelay.model.RecordType
import com.rarestardev.logrelay.model.ThrowablePayload
import com.rarestardev.logrelay.model.UserContext
import com.rarestardev.logrelay.privacy.EventSampler
import com.rarestardev.logrelay.privacy.PiiScrubber
import com.rarestardev.logrelay.privacy.RateLimiter
import com.rarestardev.logrelay.queue.OfflineQueueManager
import com.rarestardev.logrelay.queue.QueuedRecord
import com.rarestardev.logrelay.queue.RoomQueueStorage
import com.rarestardev.logrelay.serialization.PayloadSerializer
import com.rarestardev.logrelay.session.SessionManager
import com.rarestardev.logrelay.session.SharedPreferencesInstallIdStore
import com.rarestardev.logrelay.util.InternalLogger
import com.rarestardev.logrelay.util.TimeUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import java.io.File
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Main entry point for the LogRelay v2 Observability SDK for Android Mobile and Android TV.
 *
 * Provides structured JSON logging, event and screen tracking, user-journey breadcrumbs,
 * automatic PII redaction, crash persistence, rich device/network metadata, specialized API
 * and media player error helpers, rate limiting, and a disk-capped offline queue with Gzip
 * batching and exponential backoff retry.
 *
 * All v1 methods ({@code initialize}, {@code log}, {@code v/d/i/w/e/wtf}, {@code clearAllLogs},
 * {@code stop}, {@code getAllLogs}) remain fully source-compatible.
 */
object LogTracker {

    private const val CRASH_DIR_NAME = "logrelay_crashes"
    private const val TICKET_ID_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private const val TICKET_ID_LENGTH = 6
    private const val WORK_NAME = "LogSyncWorker"

    @Volatile
    private var config: LogConfig? = null

    @Volatile
    private var database: LogRelayDatabase? = null

    @Volatile
    private var webSocketManager: LogWebSocketManager? = null

    @Volatile
    private var httpManager: LogWithHttpManager? = null

    @Volatile
    private var piiScrubber: PiiScrubber = PiiScrubber()

    @Volatile
    private var rateLimiter: RateLimiter = RateLimiter()

    @Volatile
    private var breadcrumbBuffer: BreadcrumbBuffer = BreadcrumbBuffer()

    @Volatile
    private var payloadSerializer: PayloadSerializer = PayloadSerializer()

    @Volatile
    private var sessionManager: SessionManager? = null

    @Volatile
    private var deviceMetadataProvider: DeviceMetadataProvider? = null

    @Volatile
    private var offlineQueueManager: OfflineQueueManager? = null

    @Volatile
    private var crashHandler: CrashHandler? = null

    @Volatile
    private var eventSampler: EventSampler = EventSampler()

    @Volatile
    private var anrWatchdog: AnrWatchdog? = null

    @Volatile
    private var initializedAtMs: Long = 0L

    private val ticketRandom = SecureRandom()

    private val trackingEnabled = AtomicBoolean(true)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bridgeJobs: List<Job> = emptyList()

    private val _latestPayloadJson = MutableStateFlow<String?>(null)
    private val _breadcrumbsFlow = MutableStateFlow<List<Breadcrumb>>(emptyList())
    private val _queueStatsFlow = MutableStateFlow(QueueStats())
    private val _currentUserFlow = MutableStateFlow<UserContext?>(null)
    private val _trackingEnabledFlow = MutableStateFlow(true)
    private val _lastTicketIdFlow = MutableStateFlow<String?>(null)

    /**
     * Emits the most recently generated canonical LogRelay v2 JSON payload (pretty-printed)
     * for live inspection, debugging, and sample app visualization.
     */
    val latestPayloadJson: StateFlow<String?> = _latestPayloadJson.asStateFlow()

    /**
     * Emits the live chronological list of breadcrumbs currently held in the ring buffer.
     */
    val breadcrumbsFlow: StateFlow<List<Breadcrumb>> = _breadcrumbsFlow.asStateFlow()

    /**
     * Emits live offline queue depth, byte usage, drop counters, and last flush outcome.
     */
    val queueStatsFlow: StateFlow<QueueStats> = _queueStatsFlow.asStateFlow()

    /**
     * Emits the currently active [UserContext], or {@code null} when no user is logged in.
     */
    val currentUserFlow: StateFlow<UserContext?> = _currentUserFlow.asStateFlow()

    /**
     * Emits whether SDK tracking is currently enabled (supports Google Play Families Policy / kids mode).
     */
    val trackingEnabledFlow: StateFlow<Boolean> = _trackingEnabledFlow.asStateFlow()

    /**
     * Emits the most recently generated support ticket reference ID (e.g., {@code "LR-8F3A2C"}).
     */
    val lastTicketIdFlow: StateFlow<String?> = _lastTicketIdFlow.asStateFlow()

    /**
     * Initializes [LogTracker] with the supplied [config]. Call once in {@code Application.onCreate()}.
     *
     * Validates HTTPS transport security in release builds, sets up the offline queue,
     * registers foreground/background lifecycle callbacks (with automatic background flush),
     * installs the chained crash handler, and drains any pending crash reports from previous runs.
     *
     * @param context Application or Activity context (only the application context is retained).
     * @param config SDK configuration.
     * @throws SecurityException if [LogConfig.enforceHttpsInRelease] is {@code true},
     * [LogConfig.isDebugBuild] is {@code false}, and [LogConfig.serverUrl] uses cleartext HTTP/WS.
     */
    fun initialize(context: Context, config: LogConfig) {
        val appContext = context.applicationContext

        // Enforce transport security before touching any network component
        RetrofitClient.validateEndpointSecurity(
            url = config.serverUrl,
            isDebugBuild = config.isDebugBuild,
            enforceHttpsInRelease = config.enforceHttpsInRelease,
        )

        // Clean up any previous lifecycle/bridge bindings if re-initialized
        bridgeJobs.forEach { it.cancel() }
        bridgeJobs = emptyList()
        deviceMetadataProvider?.unregisterLifecycleCallbacks()
        crashHandler?.uninstall()
        anrWatchdog?.stop()
        anrWatchdog = null
        webSocketManager?.disconnect()
        initializedAtMs = System.currentTimeMillis()

        this.config = config
        trackingEnabled.set(config.trackingEnabledByDefault)
        _trackingEnabledFlow.value = config.trackingEnabledByDefault

        val scrubber = PiiScrubber(config.customRedactedKeys)
        val serializer = PayloadSerializer(scrubber)
        val breadcrumbs = BreadcrumbBuffer(
            capacity = config.breadcrumbCapacity.coerceAtLeast(1),
            piiScrubber = scrubber,
        )
        val sampler = EventSampler(
            sampleRate = config.eventSampleRate,
            minLogLevel = config.minLogLevel,
        )
        this.eventSampler = sampler

        val limiter = RateLimiter(
            maxEvents = config.rateLimitMaxEvents.coerceAtLeast(1),
            windowMs = config.rateLimitWindowMs.coerceAtLeast(1L),
        )
        val session = SessionManager(
            installIdStore = SharedPreferencesInstallIdStore(appContext),
            piiScrubber = scrubber,
        )
        val metadataProvider = DeviceMetadataProvider(
            context = appContext,
            buildFlavor = config.buildFlavor,
            configMappingUuid = config.mappingUuid,
        )

        this.piiScrubber = scrubber
        this.payloadSerializer = serializer
        this.breadcrumbBuffer = breadcrumbs
        this.rateLimiter = limiter
        this.sessionManager = session
        this.deviceMetadataProvider = metadataProvider

        val db = LogRelayDatabase.getInstance(appContext)
        this.database = db

        val httpUrl = convertToHttpUrl(config.serverUrl)
        RetrofitClient.init(
            url = httpUrl,
            token = config.authToken,
            enableGzip = config.enableGzip,
            isDebugBuild = config.isDebugBuild,
            enforceHttpsInRelease = config.enforceHttpsInRelease,
        )

        val restManager = LogWithHttpManager(config)
        this.httpManager = restManager

        if (config.connectionMode == LogConnectionMode.WEB_SOCKET) {
            val wsManager = LogWebSocketManager(config)
            this.webSocketManager = wsManager
            wsManager.connect()
        } else {
            this.webSocketManager = null
        }

        val queueManager = OfflineQueueManager(
            storage = RoomQueueStorage(db.logRelayDao()),
            uploader = restManager,
            maxQueueBytes = config.maxQueueBytes,
            batchSize = config.batchSize,
            maxRetryAttempts = config.maxRetryAttempts,
            baseRetryDelayMs = config.baseRetryDelayMs,
            maxRetryDelayMs = config.maxRetryDelayMs,
        )
        this.offlineQueueManager = queueManager

        // Bridge component StateFlows into LogTracker's stable public flows
        bridgeJobs = listOf(
            scope.launch { breadcrumbs.breadcrumbsFlow.collect { _breadcrumbsFlow.value = it } },
            scope.launch { queueManager.queueStatsFlow.collect { _queueStatsFlow.value = it } },
            scope.launch { session.currentUserFlow.collect { _currentUserFlow.value = it } },
        )

        // Track foreground/background transitions and flush automatically on backgrounding
        metadataProvider.registerLifecycleCallbacks {
            if (trackingEnabled.get()) {
                flushNow()
            }
        }

        // Install crash handler and drain any persisted crashes from previous launches
        val crashDir = File(appContext.filesDir, CRASH_DIR_NAME)
        val handler = CrashHandler(crashDir) { thread, throwable ->
            buildCrashJsonSync(thread, throwable)
        }
        this.crashHandler = handler
        if (config.enableCrashReporting) {
            handler.install()
        }

        if (config.enableAnrWatchdog) {
            val watchdog = AnrWatchdog(
                anrThresholdMs = config.anrThresholdMs,
                onAnrDetected = { report -> recordAnr(report) },
            )
            this.anrWatchdog = watchdog
            watchdog.start()
        }

        scope.launch {
            queueManager.refreshStats()
            drainPendingCrashes(handler, queueManager)
        }

        if (config.periodicSyncEnabled) {
            schedulePeriodicSync(appContext, config)
        }
    }

    /**
     * Returns {@code true} if [initialize] has been called.
     */
    fun isInitialized(): Boolean = config != null

    /**
     * Enables or disables all tracking, breadcrumb collection, and network transmission.
     *
     * Designed for Google Play Families Policy / kids profiles and user privacy opt-out toggles.
     */
    fun setTrackingEnabled(enabled: Boolean) {
        trackingEnabled.set(enabled)
        _trackingEnabledFlow.value = enabled
        if (!enabled) {
            breadcrumbBuffer.clear()
        }
    }

    /**
     * Returns {@code true} if tracking is currently enabled.
     */
    fun isTrackingEnabled(): Boolean = trackingEnabled.get()

    /**
     * Associates subsequent observability records with an authenticated user.
     *
     * Updates state immediately and thread-safely so post-login events always carry the fresh user.
     * Sensitive keys in [attributes] are automatically scrubbed.
     *
     * @param userId Application-level user identifier.
     * @param attributes Optional user metadata map.
     */
    fun setUser(userId: String, attributes: Map<String, Any?> = emptyMap()) {
        sessionManager?.setUser(userId, attributes)
            ?: run {
                val scrubbed = piiScrubber.scrubMap(attributes)
                _currentUserFlow.value = UserContext(userId = userId, attributes = scrubbed)
            }
    }

    /**
     * Clears the active user context immediately (e.g., on logout) so subsequent records
     * never leak stale user details.
     */
    fun clearUser() {
        sessionManager?.clearUser()
        _currentUserFlow.value = null
    }

    /**
     * Returns the currently active [UserContext], or {@code null} if logged out.
     */
    fun getCurrentUser(): UserContext? = sessionManager?.getCurrentUser() ?: _currentUserFlow.value

    /**
     * Returns the per-launch UUID v4 session identifier.
     */
    fun getSessionId(): String = sessionManager?.sessionId ?: "uninitialized-session"

    /**
     * Returns the persistent app-scoped UUID v4 install identifier (zero hardware IDs).
     */
    fun getInstallId(): String = sessionManager?.installId ?: "uninitialized-install"

    /**
     * Captures a fresh [DeviceMetadata] snapshot, or {@code null} if [initialize] has not been called.
     */
    fun getDeviceMetadata(): DeviceMetadata? = deviceMetadataProvider?.collect()

    /**
     * Records a user-journey breadcrumb into the in-memory ring buffer.
     *
     * @param category Short category label (e.g., {@code "ui"}, {@code "navigation"}, {@code "network"}).
     * @param message Human-readable breadcrumb description (PII-scrubbed automatically).
     * @param level Severity level (default: {@code "INFO"}).
     * @param data Optional key-value metadata (PII-scrubbed automatically).
     */
    fun addBreadcrumb(
        category: String,
        message: String,
        level: String = "INFO",
        data: Map<String, Any?> = emptyMap(),
    ) {
        if (!trackingEnabled.get()) return
        breadcrumbBuffer.add(category = category, message = message, level = level, data = data)
    }

    /**
     * Returns a chronological snapshot of the current breadcrumbs in the ring buffer.
     */
    fun getBreadcrumbs(): List<Breadcrumb> = breadcrumbBuffer.snapshot()

    /**
     * Clears all breadcrumbs currently stored in the ring buffer.
     */
    fun clearBreadcrumbs() {
        breadcrumbBuffer.clear()
    }

    /**
     * Tracks a structured custom event with canonical LogRelay v2 JSON output and records
     * a corresponding breadcrumb.
     *
     * @param name Event name (e.g., {@code "checkout_started"}, {@code "ticket_created"}).
     * @param params Optional structured key-value parameters (PII-scrubbed automatically).
     */
    fun trackEvent(name: String, params: Map<String, Any?> = emptyMap()) {
        if (!trackingEnabled.get()) return
        addBreadcrumb(
            category = "event",
            message = name,
            level = "INFO",
            data = params,
        )
        recordInternal(
            recordType = RecordType.EVENT,
            tag = LogTags.ANALYTICS,
            name = name,
            message = "Event: $name",
            level = "INFO",
            params = params,
            throwable = null,
        )
    }

    /**
     * Tracks a screen view transition with canonical LogRelay v2 JSON output and records
     * a {@code "navigation"} breadcrumb.
     *
     * @param screenName Logical screen or route name (e.g., {@code "HomeScreen"}, {@code "PlayerScreen"}).
     * @param params Optional screen metadata parameters (PII-scrubbed automatically).
     */
    fun trackScreen(screenName: String, params: Map<String, Any?> = emptyMap()) {
        if (!trackingEnabled.get()) return
        addBreadcrumb(
            category = "navigation",
            message = "Viewed $screenName",
            level = "INFO",
            data = params + ("screen" to screenName),
        )
        recordInternal(
            recordType = RecordType.SCREEN,
            tag = LogTags.SCREEN,
            name = screenName,
            message = "Screen: $screenName",
            level = "INFO",
            params = params + ("screenName" to screenName),
            throwable = null,
        )
    }

    /**
     * Records a structured HTTP/API error with automatic token/query-parameter stripping on
     * [endpoint], PII redaction on [errorSnippet], and automatic breadcrumb attachment.
     *
     * @param endpoint Request URL or path (credentials and sensitive query params are scrubbed).
     * @param httpMethod HTTP verb (e.g., {@code "GET"}, {@code "POST"}).
     * @param httpStatus HTTP status code (e.g., {@code 500}, {@code 401}, or {@code 0} for timeout).
     * @param durationMs Request round-trip duration in milliseconds.
     * @param errorSnippet Optional response body snippet or error message (PII-scrubbed).
     * @param extra Additional structured parameters.
     */
    fun logApiError(
        endpoint: String,
        httpMethod: String,
        httpStatus: Int,
        durationMs: Long,
        errorSnippet: String? = null,
        extra: Map<String, Any?> = emptyMap(),
    ) {
        if (!trackingEnabled.get()) return
        val cleanEndpoint = piiScrubber.scrubUrl(endpoint)
        val cleanSnippet = errorSnippet?.let { piiScrubber.scrubString(it) }
        val normalizedMethod = httpMethod.trim().uppercase(Locale.US)

        val params = LinkedHashMap<String, Any?>(extra.size + 5).apply {
            putAll(extra)
            put("endpoint", cleanEndpoint)
            put("httpMethod", normalizedMethod)
            put("httpStatus", httpStatus)
            put("durationMs", durationMs)
            if (cleanSnippet != null) {
                put("errorSnippet", cleanSnippet)
            }
        }

        addBreadcrumb(
            category = "network",
            message = "$normalizedMethod $cleanEndpoint -> HTTP $httpStatus (${durationMs}ms)",
            level = "ERROR",
            data = mapOf("httpStatus" to httpStatus, "durationMs" to durationMs),
        )

        recordInternal(
            recordType = RecordType.API_ERROR,
            tag = LogTags.API,
            name = "api_error",
            message = "API Error $normalizedMethod $cleanEndpoint (HTTP $httpStatus in ${durationMs}ms)",
            level = "ERROR",
            params = params,
            throwable = null,
        )
    }

    /**
     * Records a structured video/media player error for Mobile and Android TV playback diagnostics,
     * with automatic breadcrumb attachment.
     *
     * @param contentId Identifier of the video/audio asset being played.
     * @param playerErrorCode Player-specific error code (e.g., ExoPlayer/Media3 error code).
     * @param quality Optional active rendition/resolution (e.g., {@code "1080p"}, {@code "4K"}).
     * @param streamType Optional stream protocol (e.g., {@code "HLS"}, {@code "DASH"}, {@code "MP4"}).
     * @param positionMs Optional playback position in milliseconds when the error occurred.
     * @param extra Additional structured parameters.
     */
    fun logPlayerError(
        contentId: String,
        playerErrorCode: String,
        quality: String? = null,
        streamType: String? = null,
        positionMs: Long? = null,
        extra: Map<String, Any?> = emptyMap(),
    ) {
        if (!trackingEnabled.get()) return
        val params = LinkedHashMap<String, Any?>(extra.size + 5).apply {
            putAll(extra)
            put("contentId", contentId)
            put("playerErrorCode", playerErrorCode)
            if (quality != null) put("quality", quality)
            if (streamType != null) put("streamType", streamType)
            if (positionMs != null) put("positionMs", positionMs)
        }

        addBreadcrumb(
            category = "player",
            message = "Player error $playerErrorCode on content $contentId",
            level = "ERROR",
            data = mapOf(
                "contentId" to contentId,
                "playerErrorCode" to playerErrorCode,
                "quality" to quality,
            ),
        )

        recordInternal(
            recordType = RecordType.PLAYER_ERROR,
            tag = LogTags.PLAYER,
            name = "player_error",
            message = "Player Error $playerErrorCode for content=$contentId",
            level = "ERROR",
            params = params,
            throwable = null,
        )
    }

    /**
     * Triggers an immediate asynchronous flush of the offline queue (e.g., when a user submits
     * a support ticket).
     *
     * @param onComplete Optional callback invoked with {@code true} if all eligible records
     * were delivered, or {@code false} otherwise.
     */
    fun flushNow(onComplete: ((Boolean) -> Unit)? = null) {
        scope.launch {
            val result = flushNowSuspend()
            onComplete?.invoke(result)
        }
    }

    /**
     * Suspends until all currently eligible offline queue batches have been flushed.
     *
     * @return {@code true} if all eligible batches succeeded (or queue was empty), {@code false} otherwise.
     */
    suspend fun flushNowSuspend(): Boolean {
        if (!trackingEnabled.get()) return false
        val queue = offlineQueueManager ?: return false
        return queue.flushAll()
    }

    /**
     * Generates a short, human-readable support ticket reference ID (e.g., {@code "LR-8F3A2C"}).
     */
    fun generateTicketId(): String {
        val sb = StringBuilder(3 + TICKET_ID_LENGTH)
        sb.append("LR-")
        repeat(TICKET_ID_LENGTH) {
            sb.append(TICKET_ID_ALPHABET[ticketRandom.nextInt(TICKET_ID_ALPHABET.length)])
        }
        return sb.toString()
    }

    /**
     * Records a support ticket correlation breadcrumb and structured event tagged with a newly
     * generated reference ID (e.g., {@code "LR-8F3A2C"}), then immediately flushes the offline queue.
     *
     * @param note Optional user-provided summary or ticket category (automatically PII-scrubbed).
     * @param onComplete Optional callback invoked with the generated {@code ticketId} and whether
     * the immediate flush succeeded.
     * @return The generated short ticket reference ID so it can be displayed to the user immediately.
     */
    fun flushWithTicketId(
        note: String? = null,
        onComplete: ((ticketId: String, flushed: Boolean) -> Unit)? = null,
    ): String {
        val ticketId = generateTicketId()
        _lastTicketIdFlow.value = ticketId

        if (!trackingEnabled.get()) {
            onComplete?.invoke(ticketId, false)
            return ticketId
        }

        val params = LinkedHashMap<String, Any?>(3).apply {
            put("ticket_id", ticketId)
            if (!note.isNullOrBlank()) put("note", piiScrubber.scrubString(note))
            put("attachedBreadcrumbs", breadcrumbBuffer.snapshot().size)
        }

        breadcrumbBuffer.add(
            category = "support",
            message = "Support ticket submitted: $ticketId",
            level = "INFO",
            data = mapOf("ticket_id" to ticketId),
        )

        recordInternal(
            recordType = RecordType.EVENT,
            tag = LogTags.SUPPORT,
            name = "support_ticket_submitted",
            message = "Support ticket $ticketId",
            level = "INFO",
            params = params,
            throwable = null,
            bypassSampling = true,
        )

        scope.launch {
            val flushed = flushNowSuspend()
            onComplete?.invoke(ticketId, flushed)
        }
        return ticketId
    }

    /**
     * Suspending variant of [flushWithTicketId] that returns a [Pair] of {@code (ticketId, flushed)}.
     *
     * @param note Optional user-provided summary or ticket category (automatically PII-scrubbed).
     */
    suspend fun flushWithTicketIdSuspend(note: String? = null): Pair<String, Boolean> {
        val ticketId = generateTicketId()
        _lastTicketIdFlow.value = ticketId

        if (!trackingEnabled.get()) {
            return ticketId to false
        }

        val params = LinkedHashMap<String, Any?>(3).apply {
            put("ticket_id", ticketId)
            if (!note.isNullOrBlank()) put("note", piiScrubber.scrubString(note))
            put("attachedBreadcrumbs", breadcrumbBuffer.snapshot().size)
        }

        breadcrumbBuffer.add(
            category = "support",
            message = "Support ticket submitted: $ticketId",
            level = "INFO",
            data = mapOf("ticket_id" to ticketId),
        )

        val queuedRecord = buildQueuedRecord(
            recordType = RecordType.EVENT,
            tag = LogTags.SUPPORT,
            name = "support_ticket_submitted",
            message = "Support ticket $ticketId",
            level = "INFO",
            params = params,
            throwable = null,
        )

        val queue = offlineQueueManager
        if (queue != null) {
            queue.enqueue(queuedRecord)
            val flushed = queue.flushAll()
            return ticketId to flushed
        }
        return ticketId to false
    }

    /**
     * Records an application startup duration metric (cold or warm start) for performance observability.
     *
     * @param durationMs Measured startup duration in milliseconds.
     * @param coldStart {@code true} for a cold process launch, {@code false} for a warm/lukewarm start.
     * @param extra Optional additional scrubbed attributes.
     */
    fun recordAppStart(
        durationMs: Long,
        coldStart: Boolean = true,
        extra: Map<String, Any?> = emptyMap(),
    ) {
        if (!trackingEnabled.get()) return
        val params = LinkedHashMap<String, Any?>(extra.size + 3).apply {
            putAll(extra)
            put("durationMs", durationMs.coerceAtLeast(0L))
            put("coldStart", coldStart)
            if (initializedAtMs > 0L) put("sdkInitEpochMs", initializedAtMs)
        }
        breadcrumbBuffer.add(
            category = "app_lifecycle",
            message = "App ${if (coldStart) "cold" else "warm"} start in ${durationMs}ms",
            level = "INFO",
            data = mapOf("durationMs" to durationMs, "coldStart" to coldStart),
        )
        recordInternal(
            recordType = RecordType.EVENT,
            tag = LogTags.APP_LIFECYCLE,
            name = "app_start",
            message = "App start (${durationMs}ms)",
            level = "INFO",
            params = params,
            throwable = null,
        )
    }

    /**
     * Returns the epoch timestamp in milliseconds when [initialize] was last invoked, or {@code 0L}
     * if [LogTracker] has not been initialized yet.
     */
    fun getInitializationTimestampMs(): Long = initializedAtMs

    /**
     * Records an Application Not Responding (ANR) stall captured by [AnrWatchdog].
     *
     * ANR records always bypass sampling and rate limiting and automatically include recent breadcrumbs.
     */
    fun recordAnr(report: AnrReport) {
        if (!trackingEnabled.get()) return
        val params = mapOf(
            "durationMs" to report.durationMs,
            "blockedThread" to report.threadName,
        )
        recordInternal(
            recordType = RecordType.ANR,
            tag = LogTags.ANR,
            name = "anr_detected",
            message = "Main thread blocked for >= ${report.durationMs}ms",
            level = "ERROR",
            params = params,
            throwable = report.asThrowable(),
            bypassSampling = true,
        )
    }


    /**
     * Logs a structured message to the offline queue and active transport.
     *
     * Preserves v1 signature and defaults while emitting canonical LogRelay v2 JSON payloads.
     */
    fun log(tag: String, message: String, level: String = "INFO", throwable: Throwable? = null) {
        if (!trackingEnabled.get()) return
        recordInternal(
            recordType = RecordType.LOG,
            tag = tag,
            name = null,
            message = message,
            level = level,
            params = emptyMap(),
            throwable = throwable,
        )
    }

    /**
     * Clears all logs from the local offline queue database.
     */
    fun clearAllLogs() {
        scope.launch {
            offlineQueueManager?.clear() ?: database?.logRelayDao()?.clearAllLogs()
        }
    }

    /**
     * Stops active connections, unregisters lifecycle callbacks, and uninstalls the crash handler.
     */
    fun stop() {
        webSocketManager?.disconnect()
        deviceMetadataProvider?.unregisterLifecycleCallbacks()
        crashHandler?.uninstall()
        anrWatchdog?.stop()
        anrWatchdog = null
    }

    /**
     * Returns a reactive [Flow] of all [LogEntity] rows currently stored in the local database,
     * ordered chronologically.
     */
    fun getAllLogs(): Flow<List<LogEntity>> {
        return database?.logRelayDao()?.getAllLogs() ?: emptyFlow()
    }

    /** Logs an {@code ERROR} level message with optional [throwable] and automatic breadcrumbs. */
    fun e(tag: String, message: String, throwable: Throwable? = null) {
        log(tag, message, "ERROR", throwable)
        InternalLogger.e(tag, message, throwable)
    }

    /** Logs an {@code INFO} level message. */
    fun i(tag: String, message: String) {
        log(tag, message, "INFO")
        InternalLogger.i(tag, message)
    }

    /** Logs a {@code DEBUG} level message. */
    fun d(tag: String, message: String) {
        log(tag, message, "DEBUG")
        InternalLogger.d(tag, message)
    }

    /** Logs a {@code WARNING} level message with optional [throwable] and automatic breadcrumbs. */
    fun w(tag: String, message: String, throwable: Throwable? = null) {
        log(tag, message, "WARNING", throwable)
        InternalLogger.w(tag, message, throwable)
    }

    /** Logs an {@code ASSERT} ({@code WTF}) level message with optional [throwable] and automatic breadcrumbs. */
    fun wtf(tag: String, message: String, throwable: Throwable? = null) {
        log(tag, message, "ASSERT", throwable)
        InternalLogger.wtf(tag, message, throwable)
    }

    /** Logs a {@code VERBOSE} level message with optional [throwable]. */
    fun v(tag: String, message: String, throwable: Throwable? = null) {
        log(tag, message, "VERBOSE", throwable)
        InternalLogger.v(tag, message, throwable)
    }

    private fun recordInternal(
        recordType: RecordType,
        tag: String,
        name: String?,
        message: String,
        level: String,
        params: Map<String, Any?>,
        throwable: Throwable?,
        bypassSampling: Boolean = false,
    ) {
        val normalizedLevel = level.trim().uppercase(Locale.US)
        if (!bypassSampling && !eventSampler.shouldRecord(recordType, normalizedLevel)) {
            return
        }

        if (recordType != RecordType.CRASH && recordType != RecordType.ANR && !rateLimiter.tryAcquire()) {
            offlineQueueManager?.recordRateLimitDrop()
            return
        }

        val queuedRecord = buildQueuedRecord(
            recordType = recordType,
            tag = tag,
            name = name,
            message = message,
            level = normalizedLevel,
            params = params,
            throwable = throwable,
        )

        scope.launch {
            val queue = offlineQueueManager
            if (queue != null) {
                queue.enqueue(queuedRecord)
                when (config?.connectionMode) {
                    LogConnectionMode.WEB_SOCKET -> {
                        webSocketManager?.sendJson(queuedRecord.payloadJson)
                    }
                    LogConnectionMode.NORMAL -> {
                        val pending = queue.queueStatsFlow.value.pendingCount
                        val threshold = config?.batchSize ?: 20
                        if (pending >= threshold) {
                            queue.flushAll()
                        }
                    }
                    null -> Unit
                }
            } else {
                database?.logRelayDao()?.insertLog(
                    LogEntity(
                        tag = queuedRecord.tag,
                        message = queuedRecord.message,
                        level = queuedRecord.level,
                        throwable = queuedRecord.throwable,
                        timestamp = queuedRecord.timestamp,
                        payloadJson = queuedRecord.payloadJson,
                        payloadBytes = queuedRecord.payloadBytes,
                        recordType = queuedRecord.recordType,
                    ),
                )
            }
        }
    }

    private fun buildQueuedRecord(
        recordType: RecordType,
        tag: String,
        name: String?,
        message: String,
        level: String,
        params: Map<String, Any?>,
        throwable: Throwable?,
    ): QueuedRecord {
        val normalizedLevel = level.trim().uppercase(Locale.US)
        val nowMs = System.currentTimeMillis()
        val nowIso = TimeUtil.formatUtcIso(nowMs)
        val timezone = TimeUtil.currentTimezoneId()

        val metadata = deviceMetadataProvider?.collect() ?: fallbackMetadata(nowIso, timezone)
        val throwablePayload = throwable?.let { t ->
            ThrowablePayload(
                type = t.javaClass.name,
                message = t.message,
                stackTrace = t.stackTraceToString(),
            )
        }

        val rawPayload = LogEventPayload(
            schemaVersion = LogEventPayload.SCHEMA_VERSION,
            eventId = UUID.randomUUID().toString(),
            recordType = recordType,
            level = normalizedLevel,
            tag = tag,
            name = name,
            message = message,
            params = params,
            throwable = throwablePayload,
            breadcrumbs = null,
            sessionId = getSessionId(),
            installId = getInstallId(),
            user = getCurrentUser(),
            device = metadata,
            timestampUtc = nowIso,
            timezone = timezone,
        )

        val breadcrumbs = breadcrumbBuffer.snapshot()
        val compactJson = payloadSerializer.serialize(rawPayload, breadcrumbs)
        _latestPayloadJson.value = payloadSerializer.serializePretty(rawPayload, breadcrumbs)

        val scrubbedMessage = piiScrubber.scrubString(message)
        val scrubbedStack = throwable?.stackTraceToString()?.let { piiScrubber.scrubString(it) }
        return QueuedRecord(
            tag = tag,
            message = scrubbedMessage,
            level = normalizedLevel,
            recordType = recordType.name,
            payloadJson = compactJson,
            payloadBytes = compactJson.toByteArray(Charsets.UTF_8).size,
            throwable = scrubbedStack,
            timestamp = nowMs,
        )
    }

    private fun buildCrashJsonSync(thread: Thread, throwable: Throwable): String {
        val nowIso = TimeUtil.formatUtcIso()
        val timezone = TimeUtil.currentTimezoneId()
        val metadata = deviceMetadataProvider?.collect() ?: fallbackMetadata(nowIso, timezone)
        val payload = LogEventPayload(
            schemaVersion = LogEventPayload.SCHEMA_VERSION,
            eventId = UUID.randomUUID().toString(),
            recordType = RecordType.CRASH,
            level = "FATAL",
            tag = LogTags.CRASH,
            name = "uncaught_exception",
            message = "Uncaught exception on thread '${thread.name}': ${throwable.message ?: throwable.javaClass.simpleName}",
            params = mapOf(
                "threadName" to thread.name,
                "threadId" to @Suppress("DEPRECATION") thread.id,
            ),
            throwable = ThrowablePayload(
                type = throwable.javaClass.name,
                message = throwable.message,
                stackTrace = throwable.stackTraceToString(),
            ),
            breadcrumbs = null,
            sessionId = getSessionId(),
            installId = getInstallId(),
            user = getCurrentUser(),
            device = metadata,
            timestampUtc = nowIso,
            timezone = timezone,
        )
        return payloadSerializer.serialize(payload, breadcrumbBuffer.snapshot())
    }

    private suspend fun drainPendingCrashes(
        handler: CrashHandler,
        queue: OfflineQueueManager,
    ) {
        val pendingCrashes = handler.loadPendingCrashes()
        if (pendingCrashes.isEmpty()) return

        for (crash in pendingCrashes) {
            val record = QueuedRecord(
                tag = LogTags.CRASH,
                message = "Recovered uncaught crash from previous session",
                level = "FATAL",
                recordType = RecordType.CRASH.name,
                payloadJson = crash.payloadJson,
                payloadBytes = crash.payloadJson.toByteArray(Charsets.UTF_8).size,
                timestamp = crash.file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
            )
            val enqueued = queue.enqueue(record)
            if (enqueued) {
                handler.deleteCrashFile(crash.file)
                _latestPayloadJson.value = payloadSerializer.formatPrettyJson(crash.payloadJson)
            }
        }

        if (trackingEnabled.get()) {
            queue.flushAll()
        }
    }

    private fun convertToHttpUrl(url: String): String {
        return when {
            url.startsWith("wss://", ignoreCase = true) -> "https://" + url.substring(6)
            url.startsWith("ws://", ignoreCase = true) -> "http://" + url.substring(5)
            else -> url
        }
    }

    private fun schedulePeriodicSync(context: Context, config: LogConfig) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val data = workDataOf("uploadPath" to config.uploadPath)

        val syncRequest = PeriodicWorkRequestBuilder<LogSyncWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setInputData(data)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            syncRequest,
        )
    }

    private fun fallbackMetadata(nowIso: String, timezone: String): DeviceMetadata {
        return DeviceMetadata(
            manufacturer = "unknown",
            model = "unknown",
            brand = "unknown",
            androidVersion = "unknown",
            apiLevel = 0,
            screenPx = "0x0",
            screenDp = "0x0",
            densityDpi = 0,
            orientation = "unknown",
            abi = "unknown",
            ramFreeMb = 0L,
            ramTotalMb = 0L,
            storageFreeMb = 0L,
            networkType = "offline",
            vpnActive = false,
            locale = Locale.getDefault().toLanguageTag(),
            isForeground = false,
            appVersionName = "unknown",
            appVersionCode = 0L,
            buildFlavor = config?.buildFlavor ?: "default",
            platform = "mobile",
            timestampUtc = nowIso,
            timezone = timezone,
        )
    }
}