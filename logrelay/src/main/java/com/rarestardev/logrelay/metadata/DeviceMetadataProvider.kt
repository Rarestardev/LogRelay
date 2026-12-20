package com.rarestardev.logrelay.metadata

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import androidx.core.content.pm.PackageInfoCompat
import com.rarestardev.logrelay.model.DeviceMetadata
import com.rarestardev.logrelay.util.TimeUtil
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Collects privacy-safe device, display, memory, storage, network, and application metadata
 * across Android mobile and Android TV devices (API 24+).
 *
 * Requires zero dangerous permissions (uses only {@code ACCESS_NETWORK_STATE}) and never accesses
 * restricted hardware identifiers. Also tracks foreground/background transitions via
 * [Application.ActivityLifecycleCallbacks] to trigger background flushes.
 *
 * @param context Application or Activity context (only the application context is retained).
 * @param buildFlavor Build flavor or environment label from [com.rarestardev.logrelay.core.LogConfig].
 * @param configMappingUuid Optional R8/ProGuard mapping UUID override from [com.rarestardev.logrelay.core.LogConfig].
 */
class DeviceMetadataProvider(
    context: Context,
    private val buildFlavor: String = "default",
    private val configMappingUuid: String? = null,
) {
    private val appContext: Context = context.applicationContext
    private val resolvedMappingUuid: String? by lazy {
        MappingUuidResolver.resolve(appContext, configMappingUuid)
    }
    private val startedActivities = AtomicInteger(0)
    private val isForegroundFlag = AtomicBoolean(false)
    private var lifecycleCallbacks: Application.ActivityLifecycleCallbacks? = null

    /**
     * Returns {@code true} when at least one host Activity is currently started in the foreground.
     */
    fun isAppInForeground(): Boolean = isForegroundFlag.get()

    /**
     * Registers [Application.ActivityLifecycleCallbacks] to track foreground state and invoke
     * [onAppBackgrounded] whenever the last started Activity stops.
     */
    fun registerLifecycleCallbacks(onAppBackgrounded: () -> Unit) {
        val application = appContext as? Application ?: return
        unregisterLifecycleCallbacks()

        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

            override fun onActivityStarted(activity: Activity) {
                if (startedActivities.incrementAndGet() > 0) {
                    isForegroundFlag.set(true)
                }
            }

            override fun onActivityResumed(activity: Activity) {
                isForegroundFlag.set(true)
            }

            override fun onActivityPaused(activity: Activity) = Unit

            override fun onActivityStopped(activity: Activity) {
                val remaining = startedActivities.decrementAndGet().coerceAtLeast(0)
                if (remaining == 0) {
                    startedActivities.set(0)
                    isForegroundFlag.set(false)
                    onAppBackgrounded()
                }
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }

        lifecycleCallbacks = callbacks
        application.registerActivityLifecycleCallbacks(callbacks)
    }

    /**
     * Unregisters previously registered activity lifecycle callbacks.
     */
    fun unregisterLifecycleCallbacks() {
        val application = appContext as? Application ?: return
        lifecycleCallbacks?.let {
            application.unregisterActivityLifecycleCallbacks(it)
            lifecycleCallbacks = null
        }
    }

    /**
     * Captures a complete [DeviceMetadata] snapshot safely on API 24+.
     */
    fun collect(): DeviceMetadata {
        val displayMetrics = appContext.resources.displayMetrics
        val widthPx = displayMetrics.widthPixels
        val heightPx = displayMetrics.heightPixels
        val density = displayMetrics.density.takeIf { it > 0f } ?: 1f
        val widthDp = (widthPx / density).toInt()
        val heightDp = (heightPx / density).toInt()

        val orientation = when (appContext.resources.configuration.orientation) {
            Configuration.ORIENTATION_PORTRAIT -> "portrait"
            Configuration.ORIENTATION_LANDSCAPE -> "landscape"
            else -> "unknown"
        }

        val (ramFreeMb, ramTotalMb) = readMemoryMb()
        val storageFreeMb = readFreeStorageMb()
        val (networkType, vpnActive) = readNetworkState()
        val (versionName, versionCode) = readAppVersion()

        return DeviceMetadata(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            androidVersion = Build.VERSION.RELEASE.orEmpty(),
            apiLevel = Build.VERSION.SDK_INT,
            screenPx = "${widthPx}x${heightPx}",
            screenDp = "${widthDp}x${heightDp}",
            densityDpi = displayMetrics.densityDpi,
            orientation = orientation,
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            ramFreeMb = ramFreeMb,
            ramTotalMb = ramTotalMb,
            storageFreeMb = storageFreeMb,
            networkType = networkType,
            vpnActive = vpnActive,
            locale = Locale.getDefault().toLanguageTag(),
            isForeground = isForegroundFlag.get(),
            appVersionName = versionName,
            appVersionCode = versionCode,
            buildFlavor = buildFlavor,
            platform = detectPlatform(),
            timestampUtc = TimeUtil.formatUtcIso(),
            timezone = TimeUtil.currentTimezoneId(),
            mappingUuid = resolvedMappingUuid,
        )
    }

    private fun readMemoryMb(): Pair<Long, Long> {
        return runCatching {
            val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (activityManager != null) {
                val memInfo = ActivityManager.MemoryInfo()
                activityManager.getMemoryInfo(memInfo)
                (memInfo.availMem / BYTES_PER_MB) to (memInfo.totalMem / BYTES_PER_MB)
            } else {
                0L to 0L
            }
        }.getOrDefault(0L to 0L)
    }

    private fun readFreeStorageMb(): Long {
        return runCatching {
            val statFs = StatFs(appContext.filesDir.absolutePath)
            statFs.availableBytes / BYTES_PER_MB
        }.getOrDefault(0L)
    }

    private fun readNetworkState(): Pair<String, Boolean> {
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "offline" to false
            val activeNetwork = cm.activeNetwork ?: return "offline" to false
            val caps = cm.getNetworkCapabilities(activeNetwork) ?: return "offline" to false
            val vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            val type = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "wifi"
                else -> "offline"
            }
            type to vpn
        }.getOrDefault("offline" to false)
    }

    private fun readAppVersion(): Pair<String, Long> {
        return runCatching {
            val pm = appContext.packageManager
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(appContext.packageName, 0)
            }
            val name = packageInfo.versionName ?: "unknown"
            val code = PackageInfoCompat.getLongVersionCode(packageInfo)
            name to code
        }.getOrDefault("unknown" to 0L)
    }

    private fun detectPlatform(): String {
        val uiModeManager = appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return if (isTvMode || hasLeanback) "tv" else "mobile"
    }

    /**
     * Constants exposed by [DeviceMetadataProvider].
     */
    companion object {
        /** Manifest meta-data key for the R8/ProGuard mapping UUID. */
        const val MAPPING_UUID_META_KEY: String = MappingUuidResolver.MAPPING_UUID_META_KEY

        private const val BYTES_PER_MB = 1024L * 1024L
    }
}
