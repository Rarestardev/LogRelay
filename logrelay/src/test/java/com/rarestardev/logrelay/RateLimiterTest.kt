package com.rarestardev.logrelay

import com.rarestardev.logrelay.privacy.RateLimiter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RateLimiterTest {

    @Test
    fun `allows events within limit and rejects burst beyond limit`() {
        var now = 1_000L
        val limiter = RateLimiter(maxEvents = 3, windowMs = 10_000L, clock = { now })

        assertTrue(limiter.tryAcquire())
        assertTrue(limiter.tryAcquire())
        assertTrue(limiter.tryAcquire())
        assertEquals(0, limiter.remaining())

        assertFalse(limiter.tryAcquire())
        assertFalse(limiter.tryAcquire())
        assertEquals(2L, limiter.droppedCount())
    }

    @Test
    fun `sliding window expires old events and allows new ones`() {
        var now = 1_000L
        val limiter = RateLimiter(maxEvents = 2, windowMs = 5_000L, clock = { now })

        assertTrue(limiter.tryAcquire()) // t = 1000
        now = 2_000L
        assertTrue(limiter.tryAcquire()) // t = 2000
        assertFalse(limiter.tryAcquire()) // still 2 in window

        // Advance past first event's expiry (1000 + 5000 = 6000)
        now = 6_001L
        assertEquals(1, limiter.remaining())
        assertTrue(limiter.tryAcquire())
        assertFalse(limiter.tryAcquire())

        // Reset clears window and dropped counter
        limiter.reset()
        assertEquals(2, limiter.remaining())
        assertEquals(0L, limiter.droppedCount())
    }
}
