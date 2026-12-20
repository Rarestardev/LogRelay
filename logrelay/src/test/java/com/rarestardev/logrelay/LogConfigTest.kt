package com.rarestardev.logrelay

import com.rarestardev.logrelay.api.RetrofitClient
import com.rarestardev.logrelay.core.LogConfig
import com.rarestardev.logrelay.core.LogConnectionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogConfigTest {

    @Test
    fun `default values of LogConfig match v2 production defaults`() {
        val config = LogConfig(serverUrl = "https://logs.example.com")

        assertEquals("https://logs.example.com", config.serverUrl)
        assertEquals("api/logs/batch", config.uploadPath)
        assertEquals(LogConnectionMode.NORMAL, config.connectionMode)
        assertTrue(config.periodicSyncEnabled)
        assertFalse(config.isDebugBuild)
        assertTrue(config.enforceHttpsInRelease)
        assertEquals(30, config.breadcrumbCapacity)
        assertEquals(LogConfig.DEFAULT_MAX_QUEUE_BYTES, config.maxQueueBytes)
        assertEquals(20, config.batchSize)
        assertTrue(config.enableGzip)
        assertTrue(config.enableCrashReporting)
        assertEquals(120, config.rateLimitMaxEvents)
        assertEquals(60_000L, config.rateLimitWindowMs)
        assertTrue(config.trackingEnabledByDefault)
    }

    @Test
    fun `custom values of LogConfig are preserved`() {
        val config = LogConfig(
            serverUrl = "wss://stream.example.com",
            connectionMode = LogConnectionMode.WEB_SOCKET,
            periodicSyncEnabled = false,
            isDebugBuild = true,
            breadcrumbCapacity = 50,
            batchSize = 10,
            customRedactedKeys = setOf("national_id"),
            trackingEnabledByDefault = false,
        )

        assertEquals("wss://stream.example.com", config.serverUrl)
        assertEquals(LogConnectionMode.WEB_SOCKET, config.connectionMode)
        assertFalse(config.periodicSyncEnabled)
        assertTrue(config.isDebugBuild)
        assertEquals(50, config.breadcrumbCapacity)
        assertEquals(10, config.batchSize)
        assertTrue("national_id" in config.customRedactedKeys)
        assertFalse(config.trackingEnabledByDefault)
    }

    @Test(expected = SecurityException::class)
    fun `cleartext http url is rejected in release mode when enforceHttpsInRelease is true`() {
        RetrofitClient.validateEndpointSecurity(
            url = "http://logs.example.com",
            isDebugBuild = false,
            enforceHttpsInRelease = true,
        )
    }

    @Test(expected = SecurityException::class)
    fun `cleartext ws url is rejected in release mode when enforceHttpsInRelease is true`() {
        RetrofitClient.validateEndpointSecurity(
            url = "ws://logs.example.com",
            isDebugBuild = false,
            enforceHttpsInRelease = true,
        )
    }

    @Test
    fun `cleartext url is allowed in debug builds and https or wss is allowed in release`() {
        RetrofitClient.validateEndpointSecurity("http://10.0.2.2:8080", isDebugBuild = true, enforceHttpsInRelease = true)
        RetrofitClient.validateEndpointSecurity("https://logs.example.com", isDebugBuild = false, enforceHttpsInRelease = true)
        RetrofitClient.validateEndpointSecurity("wss://logs.example.com", isDebugBuild = false, enforceHttpsInRelease = true)
    }
}
