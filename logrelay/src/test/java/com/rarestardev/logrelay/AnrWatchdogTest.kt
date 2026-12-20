package com.rarestardev.logrelay

import com.rarestardev.logrelay.anr.AnrReport
import com.rarestardev.logrelay.anr.AnrWatchdog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AnrWatchdogTest {

    @Test
    fun `reports ANR when main thread fails to acknowledge tick within threshold`() {
        val latch = CountDownLatch(1)
        val captured = AtomicReference<AnrReport?>(null)

        val watchdog = AnrWatchdog(
            anrThresholdMs = 80L,
            // Never execute the posted runnable to simulate a blocked main thread
            mainThreadPoster = { true },
            mainThreadProvider = { Thread.currentThread() },
            debuggerConnectedProvider = { false },
            onAnrDetected = { report ->
                captured.set(report)
                latch.countDown()
            },
        )

        watchdog.start()
        try {
            assertTrue("Expected ANR callback within 1 second", latch.await(1, TimeUnit.SECONDS))
            val report = captured.get()
            assertNotNull(report)
            assertEquals(80L, report!!.durationMs)
            assertTrue(report.asThrowable().message!!.contains("Application Not Responding"))
        } finally {
            watchdog.stop()
        }
    }

    @Test
    fun `does not report ANR when debugger is attached`() {
        val captured = AtomicReference<AnrReport?>(null)

        val watchdog = AnrWatchdog(
            anrThresholdMs = 60L,
            mainThreadPoster = { true },
            mainThreadProvider = { Thread.currentThread() },
            debuggerConnectedProvider = { true },
            onAnrDetected = { report -> captured.set(report) },
        )

        watchdog.start()
        try {
            Thread.sleep(220L)
            assertNull(captured.get())
        } finally {
            watchdog.stop()
        }
    }

    @Test
    fun `does not report ANR when main thread responds promptly`() {
        val captured = AtomicReference<AnrReport?>(null)

        val watchdog = AnrWatchdog(
            anrThresholdMs = 60L,
            // Immediately execute tick runnable to simulate responsive main thread
            mainThreadPoster = { runnable ->
                runnable.run()
                true
            },
            mainThreadProvider = { Thread.currentThread() },
            debuggerConnectedProvider = { false },
            onAnrDetected = { report -> captured.set(report) },
        )

        watchdog.start()
        try {
            Thread.sleep(220L)
            assertNull(captured.get())
        } finally {
            watchdog.stop()
        }
    }
}
