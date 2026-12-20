package com.rarestardev.logrelay.core

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.rarestardev.logrelay.api.RetrofitClient
import com.rarestardev.logrelay.database.LogRelayDatabase
import com.rarestardev.logrelay.model.UploadLogsRequest
import com.rarestardev.logrelay.util.InternalLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Periodic WorkManager worker that flushes queued observability records to the backend.
 *
 * Delegates to [LogTracker.flushNowSuspend] when the SDK is initialized in the current process,
 * or falls back to direct Room + Retrofit batch delivery when woken in a cold background process.
 */
internal class LogSyncWorker(
    context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!LogTracker.isTrackingEnabled()) {
            return@withContext Result.success()
        }

        if (LogTracker.isInitialized()) {
            val flushed = LogTracker.flushNowSuspend()
            return@withContext if (flushed) Result.success() else Result.retry()
        }

        val database = LogRelayDatabase.getInstance(applicationContext)
        val dao = database.logRelayDao()
        val logs = dao.getAllLogsSync()
        if (logs.isEmpty()) {
            return@withContext Result.success()
        }

        return@withContext try {
            val path = inputData.getString("uploadPath") ?: "api/logs/batch"
            val response = RetrofitClient.logApiRequest.uploadBatch(path, UploadLogsRequest(logs))
            if (response.isSuccessful) {
                dao.deleteMultiLogs(logs.map { it.logId })
                InternalLogger.d(TAG, "Successfully synced ${logs.size} logs.")
                Result.success()
            } else {
                InternalLogger.e(TAG, "Failed to sync logs: HTTP ${response.code()}")
                Result.retry()
            }
        } catch (e: Exception) {
            InternalLogger.e(TAG, "Error syncing logs: ${e.message}")
            Result.retry()
        }
    }

    private companion object {
        const val TAG = "LogSyncWorker"
    }
}
