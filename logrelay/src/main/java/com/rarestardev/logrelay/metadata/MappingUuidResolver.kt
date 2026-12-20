package com.rarestardev.logrelay.metadata

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Resolves the R8/ProGuard mapping UUID used to correlate obfuscated crash and ANR stack traces
 * with the corresponding {@code mapping.txt} uploaded by the LogRelay Gradle plugin.
 *
 * Resolution priority:
 * 1. Explicit [com.rarestardev.logrelay.core.LogConfig.mappingUuid] override (if non-blank).
 * 2. {@code <meta-data android:name="com.rarestardev.logrelay.MAPPING_UUID" ... />} from
 *    {@code AndroidManifest.xml} (if non-blank).
 * 3. {@code null} when neither source provides a value.
 */
object MappingUuidResolver {

    /**
     * Manifest {@code <meta-data>} key populated by the LogRelay Gradle plugin via the
     * {@code logRelayMappingUuid} manifest placeholder.
     */
    const val MAPPING_UUID_META_KEY: String = "com.rarestardev.logrelay.MAPPING_UUID"

    /**
     * Resolves the effective mapping UUID from an explicit configuration value and a manifest
     * meta-data value without requiring an Android [Context].
     *
     * @param configMappingUuid Optional override from [com.rarestardev.logrelay.core.LogConfig.mappingUuid].
     * @param manifestMappingUuid Optional value read from {@code AndroidManifest.xml} meta-data.
     * @return Trimmed mapping UUID, or {@code null} if both inputs are {@code null} or blank.
     */
    fun resolve(configMappingUuid: String?, manifestMappingUuid: String?): String? {
        val fromConfig = configMappingUuid?.trim()?.takeIf { it.isNotEmpty() }
        if (fromConfig != null) return fromConfig
        return manifestMappingUuid?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Resolves the effective mapping UUID using [configMappingUuid] first and falling back to
     * {@code ApplicationInfo.metaData} under [MAPPING_UUID_META_KEY].
     *
     * @param context Application or Activity context.
     * @param configMappingUuid Optional override from [com.rarestardev.logrelay.core.LogConfig.mappingUuid].
     * @return Trimmed mapping UUID, or {@code null} when unavailable.
     */
    fun resolve(context: Context, configMappingUuid: String?): String? {
        val fromConfig = configMappingUuid?.trim()?.takeIf { it.isNotEmpty() }
        if (fromConfig != null) return fromConfig

        val manifestValue = runCatching {
            val appContext = context.applicationContext
            val pm = appContext.packageManager
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(
                    appContext.packageName,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(appContext.packageName, PackageManager.GET_META_DATA)
            }
            appInfo.metaData?.getString(MAPPING_UUID_META_KEY)
        }.getOrNull()

        return resolve(configMappingUuid = null, manifestMappingUuid = manifestValue)
    }
}
