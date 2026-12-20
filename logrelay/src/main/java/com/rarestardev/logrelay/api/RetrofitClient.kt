package com.rarestardev.logrelay.api

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import okio.BufferedSink
import okio.GzipSink
import okio.buffer
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Manages the configured OkHttp and Retrofit clients used for REST batch uploads.
 *
 * Enforces HTTPS in release builds, supports transparent Gzip request compression, and ensures
 * sensitive headers such as {@code Authorization} and request bodies are never leaked to Logcat.
 */
object RetrofitClient {

    @Volatile
    private var baseUrl: String = ""

    @Volatile
    private var authToken: String? = null

    @Volatile
    private var gzipEnabled: Boolean = true

    @Volatile
    private var debugMode: Boolean = false

    @Volatile
    private var cachedApiRequest: LogApiRequest? = null

    /**
     * Shared [Gson] instance configured without HTML escaping.
     */
    val gson: Gson by lazy {
        GsonBuilder()
            .disableHtmlEscaping()
            .create()
    }

    /**
     * Validates that [url] uses an encrypted transport ({@code https://} or {@code wss://})
     * whenever [enforceHttpsInRelease] is enabled and [isDebugBuild] is {@code false}.
     *
     * @throws SecurityException if a cleartext endpoint is supplied in release mode.
     * @throws IllegalArgumentException if [url] is blank.
     */
    fun validateEndpointSecurity(
        url: String,
        isDebugBuild: Boolean,
        enforceHttpsInRelease: Boolean,
    ) {
        val trimmed = url.trim()
        require(trimmed.isNotEmpty()) { "LogRelay serverUrl must not be blank." }
        if (!isDebugBuild && enforceHttpsInRelease) {
            val lower = trimmed.lowercase(Locale.US)
            val isSecure = lower.startsWith("https://") || lower.startsWith("wss://")
            if (!isSecure) {
                throw SecurityException(
                    "Cleartext serverUrl is forbidden in release builds when enforceHttpsInRelease=true. " +
                        "Use https:// or wss://, or set isDebugBuild=true for local development.",
                )
            }
        }
    }

    /**
     * Initializes or re-initializes the HTTP client with the given endpoint and security options.
     *
     * @param url Base HTTP/HTTPS URL.
     * @param token Optional Bearer authentication token.
     * @param enableGzip When {@code true}, compresses outgoing POST bodies with Gzip.
     * @param isDebugBuild Whether the host app is a debug build.
     * @param enforceHttpsInRelease Whether cleartext URLs should be rejected in release builds.
     */
    @Synchronized
    fun init(
        url: String,
        token: String? = null,
        enableGzip: Boolean = true,
        isDebugBuild: Boolean = false,
        enforceHttpsInRelease: Boolean = true,
    ) {
        validateEndpointSecurity(url, isDebugBuild, enforceHttpsInRelease)
        baseUrl = if (url.endsWith("/")) url else "$url/"
        authToken = token
        gzipEnabled = enableGzip
        debugMode = isDebugBuild
        cachedApiRequest = null
    }

    /**
     * Returns the active [LogApiRequest] Retrofit service.
     *
     * @throws IllegalStateException if [init] has not been called yet.
     */
    val logApiRequest: LogApiRequest
        get() = cachedApiRequest ?: synchronized(this) {
            cachedApiRequest ?: buildApiRequest().also { cachedApiRequest = it }
        }

    private fun buildApiRequest(): LogApiRequest {
        if (baseUrl.isBlank()) {
            throw IllegalStateException("RetrofitClient must be initialized with a base URL before use.")
        }

        val logging = HttpLoggingInterceptor().apply {
            // Never log request/response bodies or auth tokens; default NONE even in debug.
            level = HttpLoggingInterceptor.Level.NONE
            redactHeader("Authorization")
            redactHeader("Cookie")
            redactHeader("Set-Cookie")
        }

        val clientBuilder = OkHttpClient.Builder()
            .callTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val requestBuilder = chain.request().newBuilder()
                authToken?.let { token ->
                    requestBuilder.header("Authorization", "Bearer $token")
                }
                chain.proceed(requestBuilder.build())
            }

        if (gzipEnabled) {
            clientBuilder.addInterceptor(GzipRequestInterceptor())
        }

        clientBuilder.addInterceptor(logging)

        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(clientBuilder.build())
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()

        return retrofit.create(LogApiRequest::class.java)
    }

    /**
     * OkHttp interceptor that compresses outgoing request bodies using Gzip and sets
     * the {@code Content-Encoding: gzip} header.
     */
    internal class GzipRequestInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val originalRequest = chain.request()
            val body = originalRequest.body
            if (body == null || originalRequest.header("Content-Encoding") != null) {
                return chain.proceed(originalRequest)
            }

            val compressedRequest = originalRequest.newBuilder()
                .header("Content-Encoding", "gzip")
                .method(originalRequest.method, gzip(body))
                .build()
            return chain.proceed(compressedRequest)
        }

        private fun gzip(body: RequestBody): RequestBody {
            return object : RequestBody() {
                override fun contentType(): MediaType? = body.contentType()

                override fun contentLength(): Long = -1L

                @Throws(IOException::class)
                override fun writeTo(sink: BufferedSink) {
                    GzipSink(sink).buffer().use { gzipSink ->
                        body.writeTo(gzipSink)
                    }
                }
            }
        }
    }
}
