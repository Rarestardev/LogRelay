package com.rarestardev.logrelay.crash

import com.rarestardev.logrelay.util.InternalLogger
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Represents a persisted uncaught crash report loaded from internal app storage on next launch.
 *
 * @property file Backing crash file on disk.
 * @property payloadJson Canonical LogRelay v2 JSON crash payload (including breadcrumbs and metadata).
 */
data class PendingCrash(
    val file: File,
    val payloadJson: String,
)

/**
 * Safe chained [Thread.UncaughtExceptionHandler] that synchronously and atomically persists
 * uncaught crash payloads (with breadcrumbs, session, user, and device metadata) to app internal
 * storage before delegating to any previously installed handler.
 *
 * @param crashDir Dedicated directory inside app internal storage (e.g., {@code filesDir/logrelay_crashes}).
 * @param payloadBuilder Callback invoked synchronously on crash to build the scrubbed v2 JSON payload.
 */
class CrashHandler(
    private val crashDir: File,
    private val payloadBuilder: (Thread, Throwable) -> String,
) : Thread.UncaughtExceptionHandler {

    private var previousHandler: Thread.UncaughtExceptionHandler? = null
    private val installed = AtomicBoolean(false)

    /**
     * Installs this handler as the default uncaught exception handler, chaining to the
     * existing default handler if present. Safe to call multiple times.
     */
    fun install() {
        if (installed.compareAndSet(false, true)) {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current !== this) {
                previousHandler = current
                Thread.setDefaultUncaughtExceptionHandler(this)
            }
        }
    }

    /**
     * Restores the previously installed default uncaught exception handler.
     */
    fun uninstall() {
        if (installed.compareAndSet(true, false)) {
            if (Thread.getDefaultUncaughtExceptionHandler() === this) {
                Thread.setDefaultUncaughtExceptionHandler(previousHandler)
            }
            previousHandler = null
        }
    }

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            persistCrashSync(thread, throwable)
        } catch (t: Throwable) {
            InternalLogger.e(TAG, "Failed to persist crash payload: ${t.message}")
        } finally {
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    /**
     * Synchronously builds and atomically writes the crash payload to [crashDir].
     *
     * @return The written crash [File], or {@code null} if writing failed.
     */
    fun persistCrashSync(thread: Thread, throwable: Throwable): File? {
        if (!crashDir.exists() && !crashDir.mkdirs()) {
            return null
        }
        val payloadJson = payloadBuilder(thread, throwable)
        val baseName = "crash_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        val tmpFile = File(crashDir, "$baseName.tmp")
        val finalFile = File(crashDir, "$baseName.json")

        tmpFile.writeText(payloadJson, Charsets.UTF_8)
        return if (tmpFile.renameTo(finalFile)) {
            finalFile
        } else {
            // Fallback direct write if atomic rename is unavailable on the filesystem
            finalFile.writeText(payloadJson, Charsets.UTF_8)
            tmpFile.delete()
            finalFile
        }
    }

    /**
     * Reads all pending persisted crash files sorted oldest-first.
     */
    fun loadPendingCrashes(): List<PendingCrash> {
        if (!crashDir.exists() || !crashDir.isDirectory) return emptyList()
        val files = crashDir.listFiles { file ->
            file.isFile && file.name.endsWith(".json")
        }?.sortedBy { it.lastModified() } ?: return emptyList()

        return files.mapNotNull { file ->
            runCatching {
                val content = file.readText(Charsets.UTF_8)
                if (content.isNotBlank()) PendingCrash(file, content) else {
                    file.delete()
                    null
                }
            }.getOrNull()
        }
    }

    /**
     * Deletes a persisted crash file once it has been safely enqueued or uploaded.
     */
    fun deleteCrashFile(file: File): Boolean {
        return runCatching { file.delete() }.getOrDefault(false)
    }

    private companion object {
        const val TAG = "LogRelayCrashHandler"
    }
}
