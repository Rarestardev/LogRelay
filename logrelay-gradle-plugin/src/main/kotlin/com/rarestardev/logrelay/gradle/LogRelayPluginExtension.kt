package com.rarestardev.logrelay.gradle

import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.api.provider.ProviderFactory
import javax.inject.Inject

/**
 * Gradle DSL extension exposed as {@code logRelay { ... }} by [LogRelayGradlePlugin].
 *
 * Example usage in an application module's {@code build.gradle.kts}:
 *
 * <pre>
 * logRelay {
 *     serverUrl.set("https://logs.example.com")
 *     uploadPath.set("api/v2/mappings/upload")
 *     uploadToken.set(providers.environmentVariable("LOGRELAY_UPLOAD_TOKEN"))
 *     gzipMapping.set(true)
 *     dryRun.set(false)
 *     failOnUploadError.set(false)
 * }
 * </pre>
 */
abstract class LogRelayPluginExtension @Inject constructor(
    objects: ObjectFactory,
    providers: ProviderFactory,
) {

    /**
     * Master switch for the mapping upload tasks. Defaults to {@code true}.
     */
    val enabled: Property<Boolean> = objects.property(Boolean::class.java).convention(true)

    /**
     * Base URL of the LogRelay backend server (e.g., {@code "https://logs.example.com"}).
     * Must use {@code https://} for all non-localhost targets.
     */
    val serverUrl: Property<String> = objects.property(String::class.java)

    /**
     * Relative or absolute endpoint path for mapping uploads.
     * Defaults to {@code "api/v2/mappings/upload"}.
     */
    val uploadPath: Property<String> = objects.property(String::class.java)
        .convention(DEFAULT_UPLOAD_PATH)

    /**
     * Bearer token sent in the {@code Authorization} header.
     * Automatically falls back to the {@code LOGRELAY_UPLOAD_TOKEN} environment variable when unset.
     */
    val uploadToken: Property<String> = objects.property(String::class.java)
        .convention(providers.environmentVariable(ENV_UPLOAD_TOKEN))

    /**
     * When {@code true}, compresses {@code mapping.txt} with Gzip before uploading as
     * {@code mapping.txt.gz}. Defaults to {@code true}.
     */
    val gzipMapping: Property<Boolean> = objects.property(Boolean::class.java).convention(true)

    /**
     * When {@code true}, validates inputs, computes SHA-256 and payload sizes, and logs a summary
     * without performing any network request. Defaults to {@code false}.
     */
    val dryRun: Property<Boolean> = objects.property(Boolean::class.java).convention(false)

    /**
     * When {@code true}, fails the Gradle task with a [org.gradle.api.GradleException] if the
     * upload fails. Defaults to {@code false} so transient network issues do not block local builds.
     */
    val failOnUploadError: Property<Boolean> = objects.property(Boolean::class.java).convention(false)

    /**
     * Default values and environment variable names for [LogRelayPluginExtension].
     */
    companion object {
        /** Default backend endpoint path for mapping uploads. */
        const val DEFAULT_UPLOAD_PATH: String = "api/v2/mappings/upload"

        /** Environment variable consulted when [uploadToken] is not explicitly configured. */
        const val ENV_UPLOAD_TOKEN: String = "LOGRELAY_UPLOAD_TOKEN"
    }
}
