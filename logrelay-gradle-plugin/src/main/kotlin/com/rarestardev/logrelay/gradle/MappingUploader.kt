package com.rarestardev.logrelay.gradle

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Duration
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPOutputStream

/**
 * Immutable input parameters for uploading an R8/ProGuard {@code mapping.txt} file.
 *
 * @property applicationId Android application ID (e.g., {@code "com.example.app"}).
 * @property versionName Human-readable app version name (e.g., {@code "2.1.0"}).
 * @property versionCode Numeric app version code (e.g., {@code 210}).
 * @property buildFlavor Product flavor or build variant label (e.g., {@code "prod"}).
 * @property mappingUuid Unique UUID v4 injected into the build's manifest meta-data.
 * @property mappingFile Path to the R8/ProGuard {@code mapping.txt} file on disk.
 * @property serverUrl Base URL of the LogRelay backend server.
 * @property uploadPath Endpoint path relative to [serverUrl] (default: {@code "api/v2/mappings/upload"}).
 * @property uploadToken Optional Bearer token for the {@code Authorization} header.
 * @property gzipMapping When {@code true}, Gzip-compresses the mapping file before uploading.
 * @property dryRun When {@code true}, skips the HTTP request and returns a validated dry-run summary.
 */
data class MappingUploadRequest(
    val applicationId: String,
    val versionName: String,
    val versionCode: Long,
    val buildFlavor: String,
    val mappingUuid: String,
    val mappingFile: File,
    val serverUrl: String,
    val uploadPath: String = LogRelayPluginExtension.DEFAULT_UPLOAD_PATH,
    val uploadToken: String? = null,
    val gzipMapping: Boolean = true,
    val dryRun: Boolean = false,
)

/**
 * Structured outcome returned by [MappingUploader.upload].
 *
 * @property success {@code true} if the dry-run passed or the server responded with HTTP {@code 2xx}.
 * @property dryRun {@code true} when executed in dry-run mode without network I/O.
 * @property statusCode HTTP status code returned by the server, or {@code 0} for dry-run / I/O failures.
 * @property message Human-readable status or error message.
 * @property sha256 Lowercase hex SHA-256 digest of the uncompressed {@code mapping.txt}.
 * @property originalBytes Uncompressed size of {@code mapping.txt} in bytes.
 * @property uploadedBytes Size of the mapping file part sent (or prepared in dry-run) in bytes.
 * @property targetUrl Resolved target upload URL.
 */
data class MappingUploadResult(
    val success: Boolean,
    val dryRun: Boolean,
    val statusCode: Int,
    val message: String,
    val sha256: String,
    val originalBytes: Long,
    val uploadedBytes: Long,
    val targetUrl: String,
)

/**
 * Pure, dependency-free HTTP uploader for R8/ProGuard {@code mapping.txt} artifacts.
 *
 * Uses JDK 11+ [HttpClient] and [GZIPOutputStream] so the Gradle plugin introduces zero HTTP
 * library conflicts in consumer builds.
 */
object MappingUploader {

    private const val CRLF = "\r\n"
    private const val CONNECT_TIMEOUT_SECONDS = 15L
    private const val REQUEST_TIMEOUT_SECONDS = 60L

    /**
     * Uploads (or dry-runs) the R8/ProGuard mapping file described by [request].
     *
     * @param request Upload request parameters.
     * @param logger Optional callback receiving structured lifecycle log lines.
     * @return [MappingUploadResult] describing the outcome.
     * @throws IllegalArgumentException if required inputs are missing or [MappingUploadRequest.mappingFile] does not exist.
     * @throws SecurityException if the target URL uses cleartext HTTP for a non-localhost host.
     */
    fun upload(
        request: MappingUploadRequest,
        logger: (String) -> Unit = {},
    ): MappingUploadResult {
        require(request.applicationId.isNotBlank()) { "applicationId must not be blank" }
        require(request.mappingUuid.isNotBlank()) { "mappingUuid must not be blank" }
        require(request.serverUrl.isNotBlank()) { "serverUrl must not be blank" }
        require(request.mappingFile.exists() && request.mappingFile.isFile) {
            "Mapping file does not exist: ${request.mappingFile.absolutePath}"
        }

        val targetUrl = buildTargetUrl(request.serverUrl, request.uploadPath)
        validateTransportSecurity(targetUrl)

        val rawBytes = request.mappingFile.readBytes()
        val sha256 = sha256Hex(rawBytes)
        val payloadBytes = if (request.gzipMapping) gzipBytes(rawBytes) else rawBytes

        if (request.dryRun) {
            val summary = buildString {
                append("[LogRelay] DRY-RUN mapping upload validated: ")
                append("targetUrl=").append(targetUrl)
                append(", applicationId=").append(request.applicationId)
                append(", version=").append(request.versionName).append(" (").append(request.versionCode).append(")")
                append(", buildFlavor=").append(request.buildFlavor)
                append(", mappingUuid=").append(request.mappingUuid)
                append(", gzip=").append(request.gzipMapping)
                append(", originalBytes=").append(rawBytes.size)
                append(", uploadedBytes=").append(payloadBytes.size)
                append(", sha256=").append(sha256)
            }
            logger(summary)
            return MappingUploadResult(
                success = true,
                dryRun = true,
                statusCode = 0,
                message = "Dry-run completed; no network request sent.",
                sha256 = sha256,
                originalBytes = rawBytes.size.toLong(),
                uploadedBytes = payloadBytes.size.toLong(),
                targetUrl = targetUrl,
            )
        }

        val boundary = "----LogRelayBoundary" + UUID.randomUUID().toString().replace("-", "")
        val multipartBody = buildMultipartBody(
            boundary = boundary,
            request = request,
            payloadBytes = payloadBytes,
        )

        val httpRequestBuilder = HttpRequest.newBuilder()
            .uri(URI.create(targetUrl))
            .timeout(Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
            .header("Content-Type", "multipart/form-data; boundary=$boundary")
            .header("Accept", "application/json")
            .header("X-LogRelay-Mapping-Sha256", sha256)
            .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))

        val token = request.uploadToken?.trim()?.takeIf { it.isNotEmpty() }
        if (token != null) {
            httpRequestBuilder.header("Authorization", "Bearer $token")
        }

        val client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
            .build()

        return try {
            val response = client.send(httpRequestBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            val statusCode = response.statusCode()
            val ok = statusCode in 200..299
            val bodySnippet = response.body().orEmpty().trim().take(300)
            val message = if (ok) {
                "Uploaded mapping.txt successfully (HTTP $statusCode)."
            } else {
                "Mapping upload failed with HTTP $statusCode${if (bodySnippet.isNotEmpty()) ": $bodySnippet" else ""}"
            }
            logger("[LogRelay] $message [uuid=${request.mappingUuid}, sha256=$sha256, bytes=${payloadBytes.size}]")
            MappingUploadResult(
                success = ok,
                dryRun = false,
                statusCode = statusCode,
                message = message,
                sha256 = sha256,
                originalBytes = rawBytes.size.toLong(),
                uploadedBytes = payloadBytes.size.toLong(),
                targetUrl = targetUrl,
            )
        } catch (ex: Exception) {
            val message = "Mapping upload failed due to network/I/O error: ${ex.message ?: ex.javaClass.simpleName}"
            logger("[LogRelay] $message")
            MappingUploadResult(
                success = false,
                dryRun = false,
                statusCode = 0,
                message = message,
                sha256 = sha256,
                originalBytes = rawBytes.size.toLong(),
                uploadedBytes = payloadBytes.size.toLong(),
                targetUrl = targetUrl,
            )
        }
    }

    /**
     * Computes the lowercase hexadecimal SHA-256 digest of [file].
     */
    fun computeSha256(file: File): String = sha256Hex(file.readBytes())

    /**
     * Computes the lowercase hexadecimal SHA-256 digest of [bytes].
     */
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(separator = "") { b -> "%02x".format(Locale.US, b) }
    }

    /**
     * Compresses [raw] bytes using standard Gzip format.
     */
    fun gzipBytes(raw: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { gzip ->
            gzip.write(raw)
        }
        return output.toByteArray()
    }

    /**
     * Joins [serverUrl] and [uploadPath] into a clean normalized endpoint URL.
     */
    fun buildTargetUrl(serverUrl: String, uploadPath: String): String {
        val trimmedPath = uploadPath.trim()
        if (trimmedPath.startsWith("http://", ignoreCase = true) ||
            trimmedPath.startsWith("https://", ignoreCase = true)
        ) {
            return trimmedPath
        }
        val cleanBase = serverUrl.trim().trimEnd('/')
        val cleanPath = trimmedPath.trimStart('/')
        return if (cleanPath.isEmpty()) cleanBase else "$cleanBase/$cleanPath"
    }

    /**
     * Enforces HTTPS transport security for all non-localhost targets.
     *
     * @throws SecurityException if [targetUrl] uses cleartext HTTP for a remote host.
     */
    fun validateTransportSecurity(targetUrl: String) {
        val uri = URI.create(targetUrl)
        val scheme = uri.scheme?.lowercase(Locale.US)
        val host = uri.host?.lowercase(Locale.US)?.trim('[', ']')
        if (scheme == "https") return
        val isLocalhost = host == "localhost" || host == "127.0.0.1" || host == "::1"
        if (scheme == "http" && isLocalhost) return
        throw SecurityException(
            "LogRelay mapping uploader requires https:// for non-localhost endpoints (got: $targetUrl)",
        )
    }

    private fun buildMultipartBody(
        boundary: String,
        request: MappingUploadRequest,
        payloadBytes: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()

        fun appendText(text: String) {
            out.write(text.toByteArray(StandardCharsets.UTF_8))
        }

        fun addFormField(name: String, value: String) {
            appendText("--$boundary$CRLF")
            appendText("Content-Disposition: form-data; name=\"$name\"$CRLF")
            appendText("Content-Type: text/plain; charset=utf-8$CRLF$CRLF")
            appendText(value)
            appendText(CRLF)
        }

        addFormField("applicationId", request.applicationId)
        addFormField("versionName", request.versionName)
        addFormField("versionCode", request.versionCode.toString())
        addFormField("buildFlavor", request.buildFlavor)
        addFormField("mappingUuid", request.mappingUuid)

        val fileName = if (request.gzipMapping) "mapping.txt.gz" else "mapping.txt"
        val contentType = if (request.gzipMapping) "application/gzip" else "text/plain; charset=utf-8"

        appendText("--$boundary$CRLF")
        appendText("Content-Disposition: form-data; name=\"mapping\"; filename=\"$fileName\"$CRLF")
        appendText("Content-Type: $contentType$CRLF$CRLF")
        out.write(payloadBytes)
        appendText(CRLF)
        appendText("--$boundary--$CRLF")

        return out.toByteArray()
    }
}
