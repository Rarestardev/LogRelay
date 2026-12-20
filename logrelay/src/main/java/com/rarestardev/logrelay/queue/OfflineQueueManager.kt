package com.rarestardev.logrelay.queue

import com.rarestardev.logrelay.database.LogEntity
import com.rarestardev.logrelay.database.LogRelayDao
import com.rarestardev.logrelay.model.QueueStats
import com.rarestardev.logrelay.util.TimeUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min
import kotlin.random.Random

/**
 * Storage-agnostic representation of a queued observability record.
 *
 * @property id Storage-assigned unique row identifier.
 * @property tag Logical tag.
 * @property message Scrubbed human-readable message.
 * @property level Severity level.
 * @property recordType Serialized [com.rarestardev.logrelay.model.RecordType] name.
 * @property payloadJson Canonical v2 JSON string.
 * @property payloadBytes UTF-8 byte length of [payloadJson].
 * @property throwable Optional scrubbed stack trace.
 * @property timestamp Creation epoch time in milliseconds.
 * @property retryCount Consecutive failed upload attempts.
 * @property nextRetryAtMs Earliest epoch time in milliseconds eligible for retry.
 */
data class QueuedRecord(
    val id: Long = 0L,
    val tag: String,
    val message: String,
    val level: String,
    val recordType: String,
    val payloadJson: String,
    val payloadBytes: Int = payloadJson.toByteArray(Charsets.UTF_8).size,
    val throwable: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val retryCount: Int = 0,
    val nextRetryAtMs: Long = 0L,
)

/**
 * Persistence abstraction for [OfflineQueueManager], enabling pure JVM unit testing
 * alongside the production Room implementation ([RoomQueueStorage]).
 */
interface QueueStorage {
    /** Inserts [record] and returns its assigned ID. */
    suspend fun insert(record: QueuedRecord): Long

    /** Returns up to [limit] records eligible for upload at or before [nowMs]. */
    suspend fun getReadyBatch(nowMs: Long, limit: Int): List<QueuedRecord>

    /** Deletes records matching [ids]. */
    suspend fun deleteByIds(ids: List<Long>)

    /** Updates retry state for a single record after a failed upload attempt. */
    suspend fun updateRetry(id: Long, retryCount: Int, nextRetryAtMs: Long)

    /** Returns total serialized bytes currently stored in the queue. */
    suspend fun totalBytes(): Long

    /** Returns total number of records currently stored in the queue. */
    suspend fun count(): Long

    /** Returns up to [limit] oldest records for disk-cap eviction. */
    suspend fun getOldest(limit: Int): List<QueuedRecord>

    /** Removes all records from the queue. */
    suspend fun clear()
}

/**
 * Transport abstraction invoked by [OfflineQueueManager] to upload a batch of records.
 */
interface BatchUploader {
    /**
     * Attempts to upload [records] to the backend.
     *
     * @return {@code true} if the server accepted the batch, {@code false} if delivery failed.
     */
    suspend fun upload(records: List<QueuedRecord>): Boolean
}

/**
 * Production [QueueStorage] implementation backed by Room's [LogRelayDao].
 */
class RoomQueueStorage(private val dao: LogRelayDao) : QueueStorage {

    override suspend fun insert(record: QueuedRecord): Long {
        return dao.insertLogReturningId(record.toEntity())
    }

    override suspend fun getReadyBatch(nowMs: Long, limit: Int): List<QueuedRecord> {
        return dao.getReadyBatch(nowMs, limit).map { it.toQueuedRecord() }
    }

    override suspend fun deleteByIds(ids: List<Long>) {
        if (ids.isNotEmpty()) {
            dao.deleteMultiLogs(ids)
        }
    }

    override suspend fun updateRetry(id: Long, retryCount: Int, nextRetryAtMs: Long) {
        dao.updateRetryState(id, retryCount, nextRetryAtMs)
    }

    override suspend fun totalBytes(): Long = dao.totalBytes()

    override suspend fun count(): Long = dao.count()

    override suspend fun getOldest(limit: Int): List<QueuedRecord> {
        return dao.getOldestEntries(limit).map { it.toQueuedRecord() }
    }

    override suspend fun clear() {
        dao.clearAllLogs()
    }

    private fun QueuedRecord.toEntity(): LogEntity = LogEntity(
        logId = id,
        tag = tag,
        message = message,
        level = level,
        throwable = throwable,
        timestamp = timestamp,
        payloadJson = payloadJson,
        payloadBytes = payloadBytes,
        recordType = recordType,
        retryCount = retryCount,
        nextRetryAtMs = nextRetryAtMs,
    )

    private fun LogEntity.toQueuedRecord(): QueuedRecord = QueuedRecord(
        id = logId,
        tag = tag,
        message = message,
        level = level,
        recordType = recordType,
        payloadJson = payloadJson,
        payloadBytes = payloadBytes,
        throwable = throwable,
        timestamp = timestamp,
        retryCount = retryCount,
        nextRetryAtMs = nextRetryAtMs,
    )
}

/**
 * Lightweight, disk-capped offline queue manager with configurable batching and
 * exponential backoff retry with jitter.
 *
 * Designed to stay well within strict memory and flash budgets on low-end Android TV devices.
 *
 * @param storage Persistent [QueueStorage] implementation.
 * @param uploader [BatchUploader] used to transmit batches.
 * @param maxQueueBytes Maximum total byte budget allowed on disk before oldest entries are evicted.
 * @param batchSize Maximum records uploaded per batch.
 * @param maxRetryAttempts Maximum consecutive failures before a record is dropped.
 * @param baseRetryDelayMs Initial backoff delay in milliseconds.
 * @param maxRetryDelayMs Maximum backoff delay cap in milliseconds.
 * @param clock Wall-clock supplier in milliseconds (injectable for deterministic tests).
 * @param jitterProvider Returns a multiplier in {@code [0.8, 1.2]} applied to backoff delays.
 */
class OfflineQueueManager(
    private val storage: QueueStorage,
    private val uploader: BatchUploader,
    private val maxQueueBytes: Long = 2L * 1024L * 1024L,
    private val batchSize: Int = 20,
    private val maxRetryAttempts: Int = 5,
    private val baseRetryDelayMs: Long = 5_000L,
    private val maxRetryDelayMs: Long = 300_000L,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val jitterProvider: () -> Double = { 0.8 + Random.nextDouble() * 0.4 },
) {
    init {
        require(maxQueueBytes > 0L) { "maxQueueBytes must be positive" }
        require(batchSize > 0) { "batchSize must be positive" }
        require(maxRetryAttempts > 0) { "maxRetryAttempts must be positive" }
    }

    private val writeMutex = Mutex()
    private val flushMutex = Mutex()
    private val droppedByCapCounter = AtomicLong(0L)
    private val droppedByRateLimitCounter = AtomicLong(0L)

    private val _queueStatsFlow = MutableStateFlow(QueueStats(maxQueueBytes = maxQueueBytes))

    /**
     * Reactive stream of live queue metrics for monitoring and UI inspection.
     */
    val queueStatsFlow: StateFlow<QueueStats> = _queueStatsFlow.asStateFlow()

    /**
     * Enqueues [record] into persistent storage, evicting oldest entries if adding it would
     * exceed [maxQueueBytes].
     *
     * @return {@code true} if the record was persisted, or {@code false} if the single record
     * itself exceeds [maxQueueBytes] and was dropped.
     */
    suspend fun enqueue(record: QueuedRecord): Boolean = writeMutex.withLock {
        val recordBytes = record.payloadBytes.toLong().coerceAtLeast(0L)
        if (recordBytes > maxQueueBytes) {
            droppedByCapCounter.incrementAndGet()
            refreshStatsLocked()
            return@withLock false
        }

        var currentBytes = storage.totalBytes()
        while (currentBytes + recordBytes > maxQueueBytes) {
            val oldest = storage.getOldest(EVICTION_CHUNK_SIZE)
            if (oldest.isEmpty()) break

            val idsToEvict = mutableListOf<Long>()
            var freedBytes = 0L
            for (candidate in oldest) {
                idsToEvict.add(candidate.id)
                freedBytes += candidate.payloadBytes.toLong().coerceAtLeast(0L)
                if (currentBytes - freedBytes + recordBytes <= maxQueueBytes) {
                    break
                }
            }
            storage.deleteByIds(idsToEvict)
            droppedByCapCounter.addAndGet(idsToEvict.size.toLong())
            currentBytes = storage.totalBytes()
        }

        storage.insert(record)
        refreshStatsLocked()
        true
    }

    /**
     * Flushes all currently eligible records in batches of [batchSize].
     *
     * Successful batches are removed from storage. Failed batches have their retry counters
     * incremented with exponential backoff + jitter, or are dropped once [maxRetryAttempts] is reached.
     *
     * @return {@code true} if all eligible batches were uploaded (or queue was empty), {@code false} otherwise.
     */
    suspend fun flushAll(): Boolean = flushMutex.withLock {
        var allSucceeded = true
        val now = clock()

        while (true) {
            val batch = writeMutex.withLock {
                storage.getReadyBatch(nowMs = now, limit = batchSize)
            }
            if (batch.isEmpty()) {
                break
            }

            val uploaded = runCatching { uploader.upload(batch) }.getOrDefault(false)
            if (uploaded) {
                writeMutex.withLock {
                    storage.deleteByIds(batch.map { it.id })
                    refreshStatsLocked(
                        lastFlushSuccess = true,
                        lastFlushTimestampUtc = TimeUtil.formatUtcIso(clock()),
                    )
                }
            } else {
                allSucceeded = false
                val retryNow = clock()
                writeMutex.withLock {
                    val toDrop = mutableListOf<Long>()
                    for (record in batch) {
                        val nextAttempt = record.retryCount + 1
                        if (nextAttempt >= maxRetryAttempts) {
                            toDrop.add(record.id)
                        } else {
                            val delayMs = computeBackoffDelayMs(record.retryCount)
                            storage.updateRetry(
                                id = record.id,
                                retryCount = nextAttempt,
                                nextRetryAtMs = retryNow + delayMs,
                            )
                        }
                    }
                    if (toDrop.isNotEmpty()) {
                        storage.deleteByIds(toDrop)
                    }
                    refreshStatsLocked(
                        lastFlushSuccess = false,
                        lastFlushTimestampUtc = TimeUtil.formatUtcIso(retryNow),
                    )
                }
                break
            }
        }

        if (allSucceeded) {
            writeMutex.withLock {
                refreshStatsLocked(
                    lastFlushSuccess = true,
                    lastFlushTimestampUtc = TimeUtil.formatUtcIso(clock()),
                )
            }
        }

        allSucceeded
    }

    /**
     * Computes exponential backoff delay in milliseconds for zero-based [retryCount] with jitter.
     */
    fun computeBackoffDelayMs(retryCount: Int): Long {
        val shift = retryCount.coerceIn(0, 20)
        val rawDelay = baseRetryDelayMs * (1L shl shift)
        val capped = min(rawDelay, maxRetryDelayMs)
        val jittered = (capped * jitterProvider()).toLong()
        return jittered.coerceIn(1L, maxRetryDelayMs)
    }

    /**
     * Clears all records from the offline queue and updates [queueStatsFlow].
     */
    suspend fun clear() = writeMutex.withLock {
        storage.clear()
        refreshStatsLocked()
    }

    /**
     * Increments the rate-limit drop metric exposed in [queueStatsFlow].
     */
    fun recordRateLimitDrop() {
        val dropped = droppedByRateLimitCounter.incrementAndGet()
        _queueStatsFlow.value = _queueStatsFlow.value.copy(droppedByRateLimit = dropped)
    }

    /**
     * Refreshes [queueStatsFlow] from storage without modifying queue contents.
     */
    suspend fun refreshStats() = writeMutex.withLock {
        refreshStatsLocked()
    }

    private suspend fun refreshStatsLocked(
        lastFlushSuccess: Boolean? = _queueStatsFlow.value.lastFlushSuccess,
        lastFlushTimestampUtc: String? = _queueStatsFlow.value.lastFlushTimestampUtc,
    ) {
        val count = storage.count().toInt()
        val bytes = storage.totalBytes()
        _queueStatsFlow.value = QueueStats(
            pendingCount = count,
            pendingBytes = bytes,
            maxQueueBytes = maxQueueBytes,
            lastFlushSuccess = lastFlushSuccess,
            lastFlushTimestampUtc = lastFlushTimestampUtc,
            droppedByRateLimit = droppedByRateLimitCounter.get(),
            droppedByQueueCap = droppedByCapCounter.get(),
        )
    }

    private companion object {
        const val EVICTION_CHUNK_SIZE = 20
    }
}
