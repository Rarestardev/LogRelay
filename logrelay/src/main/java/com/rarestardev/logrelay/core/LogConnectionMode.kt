package com.rarestardev.logrelay.core

/**
 * Transport mode used by [LogTracker] to deliver queued records to the backend.
 */
enum class LogConnectionMode {
    /**
     * Streams records in real time over a persistent WebSocket connection while still
     * persisting them to the local offline queue as a fallback.
     */
    WEB_SOCKET,

    /**
     * Uploads records in compressed JSON batches over HTTPS/HTTP REST requests.
     */
    NORMAL
}
