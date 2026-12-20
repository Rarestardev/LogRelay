package com.rarestardev.logrelay.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Configuration-cache-compatible Gradle task that uploads an Android variant's R8/ProGuard
 * {@code mapping.txt} artifact to the configured LogRelay backend server.
 */
abstract class UploadMappingTask : DefaultTask() {

    /** Android application ID of the variant being uploaded. */
    @get:Input
    abstract val applicationId: Property<String>

    /** App versionName of the variant being uploaded. */
    @get:Input
    abstract val versionName: Property<String>

    /** App versionCode of the variant being uploaded. */
    @get:Input
    abstract val versionCode: Property<Long>

    /** Product flavor or variant label (e.g., {@code "prod"} or {@code "release"}). */
    @get:Input
    abstract val buildFlavor: Property<String>

    /** Unique UUID v4 injected into the build's manifest meta-data. */
    @get:Input
    abstract val mappingUuid: Property<String>

    /** Base URL of the LogRelay backend server. */
    @get:Input
    abstract val serverUrl: Property<String>

    /** Relative or absolute backend upload endpoint path. */
    @get:Input
    abstract val uploadPath: Property<String>

    /** Optional Bearer token sent in the {@code Authorization} header. */
    @get:Input
    @get:Optional
    abstract val uploadToken: Property<String>

    /** When {@code true}, Gzip-compresses {@code mapping.txt} before uploading. */
    @get:Input
    abstract val gzipMapping: Property<Boolean>

    /** When {@code true}, validates inputs and logs summary without sending an HTTP request. */
    @get:Input
    abstract val dryRun: Property<Boolean>

    /** When {@code true}, throws a [GradleException] if the upload fails. */
    @get:Input
    abstract val failOnUploadError: Property<Boolean>

    /** Path to the R8/ProGuard {@code mapping.txt} artifact produced by AGP. */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mappingFile: RegularFileProperty

    /**
     * Executes the mapping upload (or dry-run validation).
     */
    @TaskAction
    fun upload() {
        val file = mappingFile.orNull?.asFile
        if (file == null || !file.exists()) {
            logger.lifecycle("[LogRelay] Skipping mapping upload: no obfuscation mapping.txt artifact found for this variant.")
            return
        }

        val resolvedServerUrl = serverUrl.orNull?.trim().orEmpty()
        if (resolvedServerUrl.isEmpty()) {
            val msg = "[LogRelay] serverUrl is not configured in logRelay { ... }; cannot upload mapping.txt."
            if (failOnUploadError.get()) {
                throw GradleException(msg)
            }
            logger.warn(msg)
            return
        }

        val request = MappingUploadRequest(
            applicationId = applicationId.get(),
            versionName = versionName.get(),
            versionCode = versionCode.get(),
            buildFlavor = buildFlavor.get(),
            mappingUuid = mappingUuid.get(),
            mappingFile = file,
            serverUrl = resolvedServerUrl,
            uploadPath = uploadPath.get(),
            uploadToken = uploadToken.orNull,
            gzipMapping = gzipMapping.get(),
            dryRun = dryRun.get(),
        )

        val result = MappingUploader.upload(request) { line ->
            logger.lifecycle(line)
        }

        if (!result.success && failOnUploadError.get()) {
            throw GradleException("LogRelay mapping upload failed: ${result.message}")
        }
    }
}
