package com.rarestardev.logrelay.breadcrumbs

import com.rarestardev.logrelay.model.Breadcrumb
import com.rarestardev.logrelay.privacy.PiiScrubber
import com.rarestardev.logrelay.util.TimeUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe in-memory ring buffer that retains the most recent user-journey [Breadcrumb]s.
 *
 * When the buffer reaches [capacity], the oldest breadcrumb is evicted to make room for new ones.
 * All breadcrumb messages and data maps are automatically scrubbed through [piiScrubber].
 *
 * @param capacity Maximum number of breadcrumbs retained (must be positive, default: 30).
 * @param piiScrubber Redactor applied to breadcrumb messages and metadata.
 * @param clockIso Supplier returning ISO-8601 UTC timestamps (injectable for deterministic tests).
 */
class BreadcrumbBuffer(
    private val capacity: Int = DEFAULT_CAPACITY,
    private val piiScrubber: PiiScrubber = PiiScrubber(),
    private val clockIso: () -> String = { TimeUtil.formatUtcIso() },
) {
    init {
        require(capacity > 0) { "BreadcrumbBuffer capacity must be positive" }
    }

    private val lock = Any()
    private val buffer = ArrayDeque<Breadcrumb>(capacity)
    private val _breadcrumbsFlow = MutableStateFlow<List<Breadcrumb>>(emptyList())

    /**
     * Reactive stream of the current breadcrumbs in chronological order (oldest first).
     */
    val breadcrumbsFlow: StateFlow<List<Breadcrumb>> = _breadcrumbsFlow.asStateFlow()

    /**
     * Appends a new breadcrumb to the ring buffer, evicting the oldest entry if full.
     *
     * @param category Short category label (e.g., {@code "navigation"}, {@code "event"}, {@code "network"}).
     * @param message Human-readable breadcrumb message (automatically PII-scrubbed).
     * @param level Severity level (default: {@code "INFO"}).
     * @param data Optional key-value metadata (automatically PII-scrubbed).
     * @return The scrubbed [Breadcrumb] stored in the buffer.
     */
    fun add(
        category: String,
        message: String,
        level: String = "INFO",
        data: Map<String, Any?> = emptyMap(),
    ): Breadcrumb {
        val entry = Breadcrumb(
            category = category,
            message = piiScrubber.scrubString(message),
            level = level.uppercase(),
            data = piiScrubber.scrubMap(data),
            timestampUtc = clockIso(),
        )
        val updatedSnapshot: List<Breadcrumb>
        synchronized(lock) {
            if (buffer.size >= capacity) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            updatedSnapshot = buffer.toList()
        }
        _breadcrumbsFlow.value = updatedSnapshot
        return entry
    }

    /**
     * Returns an immutable chronological snapshot (oldest to newest) of all buffered breadcrumbs.
     */
    fun snapshot(): List<Breadcrumb> = synchronized(lock) { buffer.toList() }

    /**
     * Removes all breadcrumbs from the buffer.
     */
    fun clear() {
        synchronized(lock) {
            buffer.clear()
        }
        _breadcrumbsFlow.value = emptyList()
    }

    /**
     * Returns the current number of buffered breadcrumbs.
     */
    fun size(): Int = synchronized(lock) { buffer.size }

    /**
     * Returns the configured maximum capacity of this ring buffer.
     */
    fun capacity(): Int = capacity

    /**
     * Default constants for [BreadcrumbBuffer].
     */
    companion object {
        /** Default ring buffer capacity. */
        const val DEFAULT_CAPACITY: Int = 30
    }
}
