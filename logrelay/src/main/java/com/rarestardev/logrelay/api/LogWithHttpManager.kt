package com.rarestardev.logrelay.api

import com.rarestardev.logrelay.core.LogConfig
import com.rarestardev.logrelay.database.LogEntity
import com.rarestardev.logrelay.model.LogEventPayload
import com.rarestardev.logrelay.model.UploadLogsRequest
import com.rarestardev.logrelay.queue.BatchUploader
import com.rarestardev.logrelay.queue.QueuedRecord
import com.rarestardev.logrelay.util.InternalLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Uploads queued observability batches over HTTPS/HTTP REST using [RetrofitClient].
 */
internal class LogWithHttpManager(
    private val config: LogConfig,
) : BatchUploader {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun upload(records: List<QueuedRecord>): Boolean {
        if (records.isEmpty()) return true
        return try {
            val eventsArray = records.joinToString(separator = ",") { record ->
                if (record.payloadJson.isNotBlank()) {
                    record.payloadJson
                } else {
                    RetrofitClient.gson.toJson(record)
                }
            }
            val batchJson = """{"schemaVersion":${LogEventPayload.SCHEMA_VERSION},"events":[$eventsArray]}"""
            val requestBody = batchJson.toRequestBody(JSON_MEDIA_TYPE)
            val response = RetrofitClient.logApiRequest.uploadJsonBatch(
                url = config.uploadPath,
                body = requestBody,
            )
            if (response.isSuccessful) {
                InternalLogger.d(TAG, "Uploaded batch of ${records.size} records.")
                true
            } else {
                InternalLogger.e(TAG, "Batch upload failed with HTTP ${response.code()}")
                false
            }
        } catch (e: Exception) {
            InternalLogger.e(TAG, "Error uploading batch: ${e.message}")
            false
        }
    }

    /**
     * Legacy compatibility helper for uploading [LogEntity] rows asynchronously.
     */
    fun sendLogWithHttp(logs: List<LogEntity>) {
        if (logs.isEmpty()) return
        val requestData = UploadLogsRequest(logs)
        scope.launch {
            try {
                val response = RetrofitClient.logApiRequest.uploadBatch(
                    url = config.uploadPath,
                    request = requestData,
                )
                if (response.isSuccessful) {
                    InternalLogger.d(TAG, "Logs uploaded successfully")
                } else {
                    InternalLogger.e(TAG, "Failed to upload logs: ${response.code()}")
                }
            } catch (e: Exception) {
                InternalLogger.e(TAG, "Error uploading logs: ${e.message}")
            }
        }
    }

    private companion object {
        const val TAG = "LogWithHttpManager"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
