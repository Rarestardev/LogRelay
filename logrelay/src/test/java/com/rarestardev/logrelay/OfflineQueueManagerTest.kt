package com.rarestardev.logrelay

import com.rarestardev.logrelay.queue.BatchUploader
import com.rarestardev.logrelay.queue.OfflineQueueManager
import com.rarestardev.logrelay.queue.QueueStorage
import com.rarestardev.logrelay.queue.QueuedRecord
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineQueueManagerTest {

    private class FakeQueueStorage : QueueStorage {
        private var nextId = 1L
        private val items = mutableListOf<QueuedRecord>()

        override suspend fun insert(record: QueuedRecord): Long {
            val assigned = nextId++
            items.add(record.copy(id = assigned))
            return assigned
        }

        override suspend fun getReadyBatch(nowMs: Long, limit: Int): List<QueuedRecord> {
            return items
                .filter { it.nextRetryAtMs <= nowMs }
                .sortedWith(compareBy<QueuedRecord> { it.timestamp }.thenBy { it.id })
                .take(limit)
        }

        override suspend fun deleteByIds(ids: List<Long>) {
            val set = ids.toSet()
            items.removeAll { it.id in set }
        }

        override suspend fun updateRetry(id: Long, retryCount: Int, nextRetryAtMs: Long) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(retryCount = retryCount, nextRetryAtMs = nextRetryAtMs)
            }
        }

        override suspend fun totalBytes(): Long = items.sumOf { it.payloadBytes.toLong() }

        override suspend fun count(): Long = items.size.toLong()

        override suspend fun getOldest(limit: Int): List<QueuedRecord> {
            return items
                .sortedWith(compareBy<QueuedRecord> { it.timestamp }.thenBy { it.id })
                .take(limit)
        }

        override suspend fun clear() {
            items.clear()
        }

        fun snapshot(): List<QueuedRecord> = items.toList()
    }

    private fun makeRecord(name: String, bytes: Int, ts: Long): QueuedRecord {
        val json = """{"msg":"$name"}"""
        return QueuedRecord(
            tag = "TEST",
            message = name,
            level = "INFO",
            recordType = "LOG",
            payloadJson = json,
            payloadBytes = bytes,
            timestamp = ts,
        )
    }

    @Test
    fun `evicts oldest entries when maxQueueBytes cap is exceeded`() = runTest {
        val storage = FakeQueueStorage()
        val manager = OfflineQueueManager(
            storage = storage,
            uploader = object : BatchUploader {
                override suspend fun upload(records: List<QueuedRecord>): Boolean = true
            },
            maxQueueBytes = 250L,
            batchSize = 10,
        )

        assertTrue(manager.enqueue(makeRecord("r1", 100, 1L)))
        assertTrue(manager.enqueue(makeRecord("r2", 100, 2L)))
        // Adding 100 bytes exceeds 250 -> r1 should be evicted
        assertTrue(manager.enqueue(makeRecord("r3", 100, 3L)))

        val remaining = storage.snapshot().map { it.message }
        assertEquals(listOf("r2", "r3"), remaining)
        assertEquals(200L, storage.totalBytes())
        assertEquals(1L, manager.queueStatsFlow.value.droppedByQueueCap)

        // Single record larger than maxQueueBytes is dropped immediately
        assertFalse(manager.enqueue(makeRecord("huge", 300, 4L)))
        assertEquals(2L, manager.queueStatsFlow.value.droppedByQueueCap)
    }

    @Test
    fun `flushes records in configured batch sizes and removes delivered rows`() = runTest {
        val storage = FakeQueueStorage()
        val batchSizes = mutableListOf<Int>()
        val manager = OfflineQueueManager(
            storage = storage,
            uploader = object : BatchUploader {
                override suspend fun upload(records: List<QueuedRecord>): Boolean {
                    batchSizes.add(records.size)
                    return true
                }
            },
            maxQueueBytes = 10_000L,
            batchSize = 2,
        )

        repeat(5) { idx ->
            manager.enqueue(makeRecord("m$idx", 50, idx.toLong()))
        }

        val ok = manager.flushAll()
        assertTrue(ok)
        assertEquals(listOf(2, 2, 1), batchSizes)
        assertEquals(0L, storage.count())
        assertEquals(true, manager.queueStatsFlow.value.lastFlushSuccess)
    }

    @Test
    fun `applies exponential backoff on failure and drops record after maxRetryAttempts`() = runTest {
        var now = 1_000L
        val storage = FakeQueueStorage()
        var shouldSucceed = false
        val manager = OfflineQueueManager(
            storage = storage,
            uploader = object : BatchUploader {
                override suspend fun upload(records: List<QueuedRecord>): Boolean = shouldSucceed
            },
            maxQueueBytes = 10_000L,
            batchSize = 10,
            maxRetryAttempts = 3,
            baseRetryDelayMs = 1_000L,
            maxRetryDelayMs = 10_000L,
            clock = { now },
            jitterProvider = { 1.0 },
        )

        manager.enqueue(makeRecord("flaky", 50, 1L))

        // Attempt 1 fails -> retryCount=1, nextRetryAtMs = 1000 + 1000 = 2000
        assertFalse(manager.flushAll())
        assertEquals(1, storage.snapshot().first().retryCount)
        assertEquals(2_000L, storage.snapshot().first().nextRetryAtMs)

        // Before backoff expires, batch is not eligible -> flushAll sees nothing ready
        now = 1_500L
        assertTrue(manager.flushAll())
        assertEquals(1L, storage.count())

        // Attempt 2 fails at t=2000 -> retryCount=2, nextRetryAtMs = 2000 + 2000 = 4000
        now = 2_000L
        assertFalse(manager.flushAll())
        assertEquals(2, storage.snapshot().first().retryCount)
        assertEquals(4_000L, storage.snapshot().first().nextRetryAtMs)

        // Attempt 3 fails at t=4000 -> reaches maxRetryAttempts (3), record is dropped
        now = 4_000L
        assertFalse(manager.flushAll())
        assertEquals(0L, storage.count())
    }
}
