package com.rarestardev.logrelay.util

import android.util.Log

/**
 * Safe wrapper around [android.util.Log] so SDK internal logging never crashes
 * in pure JVM unit tests where Android framework stubs are not mocked.
 */
internal object InternalLogger {

    fun v(tag: String, message: String, throwable: Throwable? = null) {
        runCatching { if (throwable != null) Log.v(tag, message, throwable) else Log.v(tag, message) }
    }

    fun d(tag: String, message: String) {
        runCatching { Log.d(tag, message) }
    }

    fun i(tag: String, message: String) {
        runCatching { Log.i(tag, message) }
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        runCatching { if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message) }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        runCatching { if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message) }
    }

    fun wtf(tag: String, message: String, throwable: Throwable? = null) {
        runCatching { if (throwable != null) Log.wtf(tag, message, throwable) else Log.wtf(tag, message) }
    }
}
