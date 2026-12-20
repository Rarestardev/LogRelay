package com.rarestardev.logrelay.network

import com.rarestardev.logrelay.core.LogTracker
import com.rarestardev.logrelay.privacy.PiiScrubber
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OkHttp [Interceptor] that automatically instruments outbound HTTP requests for LogRelay.
 *
 * For every request, this interceptor:
 * - Measures request duration in milliseconds.
 * - Scrubs sensitive query parameters and tokens from the URL via [PiiScrubber].
 * - Records a {@code "network"} breadcrumb for user-journey diagnostics.
 * - Automatically reports HTTP status {@code >= 400} responses and [IOException] failures via
 *   [LogTracker.logApiError].
 * - Optionally records a {@code "slow_http_request"} event when latency exceeds [slowRequestThresholdMs].
 *
 * @param piiScrubber Redactor applied to URLs and error snippets.
 * @param slowRequestThresholdMs Latency threshold in milliseconds above which successful requests
 * are logged as slow (default: 3,000 ms; pass {@code <= 0} to disable).
 * @param maxErrorSnippetBytes Maximum response body bytes peeked on HTTP errors without consuming
 * the downstream response stream (default: 512 bytes).
 * @param breadcrumbRecorder Callback recording network breadcrumbs (defaults to [LogTracker.addBreadcrumb]).
 * @param apiErrorRecorder Callback recording API errors (defaults to [LogTracker.logApiError]).
 * @param slowRequestRecorder Callback recording slow requests (defaults to [LogTracker.trackEvent]).
 */
class LogRelayOkHttpInterceptor(
    private val piiScrubber: PiiScrubber = PiiScrubber(),
    private val slowRequestThresholdMs: Long = DEFAULT_SLOW_REQUEST_THRESHOLD_MS,
    private val maxErrorSnippetBytes: Long = DEFAULT_MAX_ERROR_SNIPPET_BYTES,
    private val breadcrumbRecorder: (
        category: String,
        message: String,
        level: String,
        data: Map<String, Any?>,
    ) -> Unit = { category, message, level, data ->
        LogTracker.addBreadcrumb(category = category, message = message, level = level, data = data)
    },
    private val apiErrorRecorder: (
        endpoint: String,
        httpMethod: String,
        httpStatus: Int,
        durationMs: Long,
        errorSnippet: String?,
        extra: Map<String, Any?>,
    ) -> Unit = { endpoint, method, status, durationMs, snippet, extra ->
        LogTracker.logApiError(
            endpoint = endpoint,
            httpMethod = method,
            httpStatus = status,
            durationMs = durationMs,
            errorSnippet = snippet,
            extra = extra,
        )
    },
    private val slowRequestRecorder: (
        endpoint: String,
        httpMethod: String,
        httpStatus: Int,
        durationMs: Long,
    ) -> Unit = { endpoint, method, status, durationMs ->
        LogTracker.trackEvent(
            name = "slow_http_request",
            params = mapOf(
                "endpoint" to endpoint,
                "httpMethod" to method,
                "httpStatus" to status,
                "durationMs" to durationMs,
            ),
        )
    },
) : Interceptor {

    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val method = request.method.uppercase()
        val cleanUrl = piiScrubber.scrubUrl(request.url.toString())
        val startNs = System.nanoTime()

        return try {
            val response = chain.proceed(request)
            val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(0L)
            val statusCode = response.code
            val isError = statusCode >= HTTP_ERROR_MIN_STATUS

            breadcrumbRecorder(
                "network",
                "$method $cleanUrl -> $statusCode (${durationMs}ms)",
                if (isError) "ERROR" else "INFO",
                mapOf(
                    "endpoint" to cleanUrl,
                    "httpMethod" to method,
                    "httpStatus" to statusCode,
                    "durationMs" to durationMs,
                ),
            )

            if (isError) {
                val rawSnippet = runCatching {
                    response.peekBody(maxErrorSnippetBytes).string().take(maxErrorSnippetBytes.toInt())
                }.getOrNull()
                val scrubbedSnippet = rawSnippet?.let { piiScrubber.scrubString(it) }
                apiErrorRecorder(
                    cleanUrl,
                    method,
                    statusCode,
                    durationMs,
                    scrubbedSnippet,
                    emptyMap(),
                )
            } else if (slowRequestThresholdMs > 0L && durationMs >= slowRequestThresholdMs) {
                slowRequestRecorder(cleanUrl, method, statusCode, durationMs)
            }

            response
        } catch (ioe: IOException) {
            val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(0L)
            val scrubbedMessage = ioe.message?.let { piiScrubber.scrubString(it) }

            breadcrumbRecorder(
                "network",
                "$method $cleanUrl -> IOException (${durationMs}ms)",
                "ERROR",
                mapOf(
                    "endpoint" to cleanUrl,
                    "httpMethod" to method,
                    "durationMs" to durationMs,
                    "exceptionType" to ioe.javaClass.simpleName,
                ),
            )

            apiErrorRecorder(
                cleanUrl,
                method,
                0,
                durationMs,
                scrubbedMessage,
                mapOf("exceptionType" to ioe.javaClass.name),
            )
            throw ioe
        }
    }

    /**
     * Default tuning constants for [LogRelayOkHttpInterceptor].
     */
    companion object {
        /** Default threshold above which successful requests are flagged as slow (3 seconds). */
        const val DEFAULT_SLOW_REQUEST_THRESHOLD_MS: Long = 3_000L

        /** Default maximum number of error response body bytes peeked per failed request. */
        const val DEFAULT_MAX_ERROR_SNIPPET_BYTES: Long = 512L

        private const val HTTP_ERROR_MIN_STATUS: Int = 400
    }
}
