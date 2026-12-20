package com.rarestardev.logrelay

import com.rarestardev.logrelay.breadcrumbs.BreadcrumbBuffer
import com.rarestardev.logrelay.privacy.PiiScrubber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class BreadcrumbBufferTest {

    @Test
    fun `ring buffer evicts oldest entries when capacity is exceeded`() {
        var tick = 0
        val buffer = BreadcrumbBuffer(
            capacity = 3,
            clockIso = { "2026-12-20T00:00:0${tick++}.000Z" },
        )

        buffer.add("nav", "Screen 1")
        buffer.add("nav", "Screen 2")
        buffer.add("nav", "Screen 3")
        buffer.add("nav", "Screen 4")
        buffer.add("nav", "Screen 5")

        val snap = buffer.snapshot()
        assertEquals(3, snap.size)
        assertEquals(listOf("Screen 3", "Screen 4", "Screen 5"), snap.map { it.message })
        assertEquals(3, buffer.breadcrumbsFlow.value.size)
    }

    @Test
    fun `clear removes all breadcrumbs and resets flow`() {
        val buffer = BreadcrumbBuffer(capacity = 5)
        buffer.add("ui", "Clicked play")
        buffer.add("ui", "Clicked pause")
        assertEquals(2, buffer.size())

        buffer.clear()
        assertEquals(0, buffer.size())
        assertTrue(buffer.snapshot().isEmpty())
        assertTrue(buffer.breadcrumbsFlow.value.isEmpty())
    }

    @Test
    fun `breadcrumbs automatically scrub sensitive data`() {
        val buffer = BreadcrumbBuffer(capacity = 5)
        val entry = buffer.add(
            category = "auth",
            message = "Login with Bearer super_secret_jwt",
            data = mapOf("otp" to "482910", "screen" to "LoginScreen"),
        )

        assertEquals("Login with Bearer ${PiiScrubber.REDACTED}", entry.message)
        assertEquals(PiiScrubber.REDACTED, entry.data["otp"])
        assertEquals("LoginScreen", entry.data["screen"])
    }

    @Test
    fun `buffer is thread safe under concurrent writers`() {
        val capacity = 30
        val buffer = BreadcrumbBuffer(capacity = capacity)
        val threads = 8
        val perThread = 50
        val pool = Executors.newFixedThreadPool(threads)
        val latch = CountDownLatch(threads)

        repeat(threads) { t ->
            pool.execute {
                try {
                    repeat(perThread) { i ->
                        buffer.add("worker-$t", "Event $i")
                    }
                } finally {
                    latch.countDown()
                }
            }
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS))
        pool.shutdown()

        assertEquals(capacity, buffer.size())
        assertEquals(capacity, buffer.snapshot().size)
    }
}
