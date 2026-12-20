package com.rarestardev.logrelay.anr

import android.os.Debug
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Snapshot of a detected Application Not Responding (ANR) main-thread stall.
 *
 * @property durationMs Configured ANR threshold in milliseconds that was exceeded.
 * @property threadName Name of the stalled thread (typically {@code "main"}).
 * @property stackTrace Stack trace elements captured from the stalled thread.
 */
data class AnrReport(
    val durationMs: Long,
    val threadName: String,
    val stackTrace: Array<StackTraceElement>,
) {
    /**
     * Converts this report into a synthetic [AnrException] suitable for serialization in
     * [com.rarestardev.logrelay.model.ThrowablePayload].
     */
    fun asThrowable(): AnrException {
        return AnrException(
            message = "Application Not Responding: thread '$threadName' blocked for >= ${durationMs}ms",
            capturedStackTrace = stackTrace,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AnrReport) return false
        return durationMs == other.durationMs &&
            threadName == other.threadName &&
            stackTrace.contentEquals(other.stackTrace)
    }

    override fun hashCode(): Int {
        var result = durationMs.hashCode()
        result = 31 * result + threadName.hashCode()
        result = 31 * result + stackTrace.contentHashCode()
        return result
    }
}

/**
 * Synthetic [RuntimeException] carrying the captured main-thread stack trace of an ANR event.
 */
class AnrException(
    message: String,
    capturedStackTrace: Array<StackTraceElement>,
) : RuntimeException(message) {
    init {
        stackTrace = capturedStackTrace
    }
}

/**
 * Lightweight background daemon watchdog that detects when the Android main thread fails to
 * respond within [anrThresholdMs].
 *
 * Automatically suppresses false positives while a debugger is attached ([Debug.isDebuggerConnected]).
 * Supports injectable thread/posting primitives for deterministic JVM unit testing.
 *
 * @param anrThresholdMs Duration in milliseconds before an unresponsive main thread triggers [onAnrDetected]
 * (default: 5,000 ms).
 * @param mainThreadPoster Posts a [Runnable] onto the monitored main thread (defaults to [Looper.getMainLooper]).
 * @param mainThreadProvider Returns the monitored [Thread] whose stack trace is captured on stall.
 * @param debuggerConnectedProvider Returns {@code true} when a debugger is attached and ANRs should be ignored.
 * @param onAnrDetected Callback invoked on the watchdog daemon thread when a stall is detected.
 */
class AnrWatchdog(
    private val anrThresholdMs: Long = DEFAULT_THRESHOLD_MS,
    private val mainThreadPoster: (Runnable) -> Boolean = defaultMainThreadPoster(),
    private val mainThreadProvider: () -> Thread = defaultMainThreadProvider(),
    private val debuggerConnectedProvider: () -> Boolean = { isDebuggerAttachedSafe() },
    private val onAnrDetected: (AnrReport) -> Unit,
) {

    private val running = AtomicBoolean(false)
    private val tickAck = AtomicBoolean(false)
    private val reportedForCurrentStall = AtomicBoolean(false)

    @Volatile
    private var workerThread: Thread? = null

    /**
     * Starts the watchdog daemon thread if it is not already running.
     */
    fun start() {
        if (!running.compareAndSet(false, true)) return
        val thread = Thread(
            { runLoop() },
            THREAD_NAME,
        ).apply {
            isDaemon = true
        }
        workerThread = thread
        thread.start()
    }

    /**
     * Stops the watchdog daemon thread.
     */
    fun stop() {
        if (!running.compareAndSet(true, false)) return
        workerThread?.interrupt()
        workerThread = null
    }

    /**
     * Returns {@code true} if the watchdog is currently active.
     */
    fun isRunning(): Boolean = running.get()

    private fun runLoop() {
        val threshold = anrThresholdMs.coerceAtLeast(MIN_THRESHOLD_MS)
        while (running.get()) {
            tickAck.set(false)
            val posted = runCatching {
                mainThreadPoster(
                    Runnable {
                        tickAck.set(true)
                        reportedForCurrentStall.set(false)
                    },
                )
            }.getOrDefault(false)

            if (!posted) {
                try {
                    Thread.sleep(threshold)
                } catch (_: InterruptedException) {
                    if (!running.get()) return
                }
                continue
            }

            try {
                Thread.sleep(threshold)
            } catch (_: InterruptedException) {
                if (!running.get()) return
            }

            if (!running.get()) return

            if (!tickAck.get() && !debuggerConnectedProvider()) {
                if (reportedForCurrentStall.compareAndSet(false, true)) {
                    val targetThread = runCatching { mainThreadProvider() }.getOrElse { Thread.currentThread() }
                    val report = AnrReport(
                        durationMs = threshold,
                        threadName = targetThread.name,
                        stackTrace = targetThread.stackTrace,
                    )
                    runCatching { onAnrDetected(report) }
                }
            }
        }
    }

    /**
     * Default constants and platform helpers for [AnrWatchdog].
     */
    companion object {
        /** Default ANR threshold (5 seconds). */
        const val DEFAULT_THRESHOLD_MS: Long = 5_000L
        private const val MIN_THRESHOLD_MS: Long = 50L
        private const val THREAD_NAME = "LogRelay-AnrWatchdog"

        private fun defaultMainThreadPoster(): (Runnable) -> Boolean {
            val handler = Handler(Looper.getMainLooper())
            return { runnable -> handler.post(runnable) }
        }

        private fun defaultMainThreadProvider(): () -> Thread {
            return { Looper.getMainLooper().thread }
        }

        private fun isDebuggerAttachedSafe(): Boolean {
            return runCatching { Debug.isDebuggerConnected() || Debug.waitingForDebugger() }
                .getOrDefault(false)
        }
    }
}
