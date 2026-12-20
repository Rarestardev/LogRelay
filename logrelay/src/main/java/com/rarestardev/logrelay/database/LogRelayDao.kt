package com.rarestardev.logrelay.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Room Data Access Object for persisting, batching, evicting, and retrying queued [LogEntity] rows.
 */
@Dao
interface LogRelayDao {

    /** Inserts a single log entity. */
    @Insert
    suspend fun insertLog(entity: LogEntity)

    /** Inserts a single log entity and returns its generated row ID. */
    @Insert
    suspend fun insertLogReturningId(entity: LogEntity): Long

    /** Deletes a single log entity. */
    @Delete
    suspend fun deleteSingleLog(entity: LogEntity)

    /** Deletes all log entities whose primary keys are in [ids]. */
    @Query("DELETE FROM log_relay_table WHERE logId IN (:ids)")
    suspend fun deleteMultiLogs(ids: List<Long>)

    /** Deletes all queued log entities. */
    @Query("DELETE FROM log_relay_table")
    suspend fun clearAllLogs()

    /** Returns the total number of queued log entities. */
    @Query("SELECT COUNT(*) FROM log_relay_table")
    suspend fun count(): Long

    /** Returns the sum of [LogEntity.payloadBytes] across all queued rows. */
    @Query("SELECT COALESCE(SUM(payloadBytes), 0) FROM log_relay_table")
    suspend fun totalBytes(): Long

    /** Streams all queued log entities ordered chronologically (oldest first). */
    @Query("SELECT * FROM log_relay_table ORDER BY timestamp ASC")
    fun getAllLogs(): Flow<List<LogEntity>>

    /** Streams up to [limit] queued log entities ordered chronologically. */
    @Query("SELECT * FROM log_relay_table ORDER BY timestamp ASC LIMIT :limit")
    fun getLogsWithLimit(limit: Int): Flow<List<LogEntity>>

    /** Synchronously returns all queued log entities ordered chronologically. */
    @Query("SELECT * FROM log_relay_table ORDER BY timestamp ASC")
    fun getAllLogsSync(): List<LogEntity>

    /** Returns up to [limit] records whose [LogEntity.nextRetryAtMs] is at or before [nowMs]. */
    @Query("SELECT * FROM log_relay_table WHERE nextRetryAtMs <= :nowMs ORDER BY timestamp ASC, logId ASC LIMIT :limit")
    suspend fun getReadyBatch(nowMs: Long, limit: Int): List<LogEntity>

    /** Returns up to [limit] oldest queued records for disk-cap eviction. */
    @Query("SELECT * FROM log_relay_table ORDER BY timestamp ASC, logId ASC LIMIT :limit")
    suspend fun getOldestEntries(limit: Int): List<LogEntity>

    /** Updates retry count and next retry eligibility timestamp after a failed upload. */
    @Query("UPDATE log_relay_table SET retryCount = :retryCount, nextRetryAtMs = :nextRetryAtMs WHERE logId = :id")
    suspend fun updateRetryState(id: Long, retryCount: Int, nextRetryAtMs: Long)
}
