package com.rarestardev.logrelay.gradle

import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogRelayGradlePluginTest {

    @Test
    fun `applies plugin and registers logRelay extension with expected defaults`() {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("com.rarestardev.logrelay")

        val extension = project.extensions.findByName(LogRelayGradlePlugin.EXTENSION_NAME)
            as? LogRelayPluginExtension

        assertNotNull("Expected logRelay extension to be registered", extension)
        requireNotNull(extension)

        assertTrue(extension.enabled.get())
        assertEquals("api/v2/mappings/upload", extension.uploadPath.get())
        assertTrue(extension.gzipMapping.get())
        assertFalse(extension.dryRun.get())
        assertFalse(extension.failOnUploadError.get())
    }
}
