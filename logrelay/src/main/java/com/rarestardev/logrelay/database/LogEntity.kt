package com.rarestardev.logrelay.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Room entity representing a single persisted observability record in the offline queue.
 *
 * All v1 columns ({@code logId}, {@code tag}, {@code message}, {@code level}, {@code throwable},
 * {@code timestamp}) are preserved for full backward compatibility, while v2 adds the canonical
 * JSON envelope, byte size accounting, record type, and exponential backoff retry metadata.
 *
 * @property logId Auto-generated primary key.
 * @property tag Logical tag for this record.
 * @property message Scrubbed human-readable message.
 * @property level Severity level.
 * @property throwable Optional scrubbed stack trace string.
 * @property timestamp Creation epoch timestamp in milliseconds.
 * @property payloadJson Canonical LogRelay v2 JSON payload string.
 * @property payloadBytes UTF-8 byte length of [payloadJson] for disk-cap accounting.
 * @property recordType Serialized [com.rarestardev.logrelay.model.RecordType] name.
 * @property retryCount Number of failed upload attempts so far.
 * @property nextRetryAtMs Earliest epoch millisecond timestamp when this record is eligible for retry.
 */
@Entity(tableName = "log_relay_table")
data class LogEntity(
    @PrimaryKey(autoGenerate = true) val logId: Long = 0,
    val tag: String,
    val message: String,
    val level: String,
    val throwable: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val payloadJson: String = "",
    val payloadBytes: Int = 0,
    val recordType: String = "LOG",
    val retryCount: Int = 0,
    val nextRetryAtMs: Long = 0L,
)
