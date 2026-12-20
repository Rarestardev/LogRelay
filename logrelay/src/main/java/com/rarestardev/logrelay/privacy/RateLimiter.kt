package com.rarestardev.logrelay.privacy

import java.util.concurrent.atomic.AtomicLong

/**
 * Thread-safe sliding-window rate limiter that protects the SDK and backend from
 * runaway logging loops.
 *
 * @param maxEvents Maximum number of events permitted within [windowMs].
 * @param windowMs Sliding window duration in milliseconds.
 * @param clock Monotonic or wall-clock time source in milliseconds (injectable for deterministic tests).
 */
class RateLimiter(
    private val maxEvents: Int = 120,
    private val windowMs: Long = 60_000L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    init {
        require(maxEvents > 0) { "maxEvents must be positive" }
        require(windowMs > 0L) { "windowMs must be positive" }
    }

    private val lock = Any()
    private val timestamps = ArrayDeque<Long>(maxEvents)
    private val droppedCounter = AtomicLong(0L)

    /**
     * Attempts to consume one permit from the current sliding window.
     *
     * @return {@code true} if the event is allowed, or {@code false} if the rate limit is exceeded.
     */
    fun tryAcquire(): Boolean {
        val now = clock()
        synchronized(lock) {
            evictExpired(now)
            if (timestamps.size >= maxEvents) {
                droppedCounter.incrementAndGet()
                return false
            }
            timestamps.addLast(now)
            return true
        }
    }

    /**
     * Returns the number of remaining permits available in the current sliding window.
     */
    fun remaining(): Int {
        val now = clock()
        synchronized(lock) {
            evictExpired(now)
            return (maxEvents - timestamps.size).coerceAtLeast(0)
        }
    }

    /**
     * Returns the total number of events rejected since creation or the last [reset].
     */
    fun droppedCount(): Long = droppedCounter.get()

    /**
     * Clears the sliding window and resets the dropped counter to zero.
     */
    fun reset() {
        synchronized(lock) {
            timestamps.clear()
            droppedCounter.set(0L)
        }
    }

    private fun evictExpired(now: Long) {
        val cutoff = now - windowMs
        while (timestamps.isNotEmpty() && timestamps.first() <= cutoff) {
            timestamps.removeFirst()
        }
    }
}
