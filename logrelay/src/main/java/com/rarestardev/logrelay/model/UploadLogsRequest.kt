package com.rarestardev.logrelay.model

import com.google.gson.annotations.SerializedName
import com.rarestardev.logrelay.database.LogEntity

/**
 * Batch upload request wrapper used for legacy-compatible REST uploads.
 *
 * @property logs List of queued [LogEntity] rows included in this batch.
 * @property schemaVersion Schema version indicator (defaults to {@code 2}).
 */
data class UploadLogsRequest(
    @SerializedName("logs") val logs: List<LogEntity>,
    @SerializedName("schemaVersion") val schemaVersion: Int = LogEventPayload.SCHEMA_VERSION,
)
