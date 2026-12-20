package com.rarestardev.logrelay.gradle

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import java.util.Locale
import java.util.UUID

/**
 * Gradle plugin ({@code id("com.rarestardev.logrelay")}) that automates R8/ProGuard deobfuscation
 * plumbing for Android application modules:
 *
 * 1. Registers the {@code logRelay} DSL extension ([LogRelayPluginExtension]).
 * 2. For each Android application variant, generates a unique UUID v4 and injects it into
 *    {@code manifestPlaceholders["logRelayMappingUuid"]} so the host app's manifest can declare:
 *    {@code <meta-data android:name="com.rarestardev.logrelay.MAPPING_UUID" android:value="${logRelayMappingUuid}" />}.
 * 3. Registers an {@code uploadLogRelayMapping<VariantName>} task ([UploadMappingTask]) wired to
 *    AGP's [SingleArtifact.OBFUSCATION_MAPPING_FILE].
 */
class LogRelayGradlePlugin : Plugin<Project> {

    /**
     * Applies the LogRelay Gradle plugin to [project].
     */
    override fun apply(project: Project) {
        val extension = project.extensions.create(
            EXTENSION_NAME,
            LogRelayPluginExtension::class.java,
        )

        project.plugins.withId("com.android.application") {
            val androidComponents = project.extensions.findByType(
                ApplicationAndroidComponentsExtension::class.java,
            ) ?: return@withId

            androidComponents.onVariants { variant ->
                val mappingUuid = UUID.randomUUID().toString()
                variant.manifestPlaceholders.put(MANIFEST_PLACEHOLDER_KEY, mappingUuid)

                val capitalizedName = variant.name.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                }
                val taskName = "uploadLogRelayMapping$capitalizedName"
                val primaryOutput = variant.outputs.firstOrNull()
                val resolvedFlavor = variant.flavorName?.takeIf { it.isNotBlank() }
                    ?: variant.buildType
                    ?: variant.name

                project.tasks.register(taskName, UploadMappingTask::class.java) { task ->
                    task.group = TASK_GROUP
                    task.description = "Uploads the R8/ProGuard mapping.txt for variant '${variant.name}' to LogRelay."
                    task.applicationId.set(variant.applicationId)
                    task.versionName.set(
                        primaryOutput?.versionName?.map { it ?: "unknown" }
                            ?: project.provider { "unknown" },
                    )
                    task.versionCode.set(
                        primaryOutput?.versionCode?.map { (it ?: 0).toLong() }
                            ?: project.provider { 0L },
                    )
                    task.buildFlavor.set(resolvedFlavor)
                    task.mappingUuid.set(mappingUuid)
                    task.mappingFile.set(variant.artifacts.get(SingleArtifact.OBFUSCATION_MAPPING_FILE))
                    task.serverUrl.set(extension.serverUrl)
                    task.uploadPath.set(extension.uploadPath)
                    task.uploadToken.set(extension.uploadToken)
                    task.gzipMapping.set(extension.gzipMapping)
                    task.dryRun.set(extension.dryRun)
                    task.failOnUploadError.set(extension.failOnUploadError)
                    task.onlyIf { extension.enabled.get() }
                }
            }
        }
    }

    /**
     * Constants used by [LogRelayGradlePlugin].
     */
    companion object {
        /** Name of the Gradle DSL extension. */
        const val EXTENSION_NAME: String = "logRelay"

        /** Gradle task group for LogRelay tasks. */
        const val TASK_GROUP: String = "logrelay"

        /** Manifest placeholder key injected for each Android application variant. */
        const val MANIFEST_PLACEHOLDER_KEY: String = "logRelayMappingUuid"
    }
}
