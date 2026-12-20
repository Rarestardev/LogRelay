package com.rarestardev.logtracker

import android.app.Application
import com.rarestardev.logrelay.core.LogConfig
import com.rarestardev.logrelay.core.LogConnectionMode
import com.rarestardev.logrelay.core.LogTracker

class LogTrackerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val config = LogConfig(
            serverUrl = "https://logs.example.com",
            uploadPath = "api/v2/logs/batch",
            connectionMode = LogConnectionMode.NORMAL,
            isDebugBuild = true,
            enforceHttpsInRelease = true,
            buildFlavor = "demo",
            breadcrumbCapacity = 30,
            batchSize = 20,
            enableGzip = true,
            enableCrashReporting = true,
            customRedactedKeys = setOf("sessionSecret", "loyaltyPin"),
        )
        LogTracker.initialize(this, config)
        LogTracker.trackScreen("Dashboard")
    }
}
