package com.rarestardev.logrelay.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Thread-safe UTC timestamp formatting helpers compatible with Android API 24+.
 */
internal object TimeUtil {

    private val utcFormatter: ThreadLocal<SimpleDateFormat> = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat {
            return SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
        }
    }

    /**
     * Formats [epochMs] as an ISO-8601 UTC timestamp string (e.g., {@code 2026-12-20T05:30:00.123Z}).
     */
    fun formatUtcIso(epochMs: Long = System.currentTimeMillis()): String {
        val formatter = utcFormatter.get() ?: SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return formatter.format(Date(epochMs))
    }

    /**
     * Returns the current device timezone identifier (e.g., {@code Asia/Tehran}, {@code UTC}).
     */
    fun currentTimezoneId(): String = TimeZone.getDefault().id
}
