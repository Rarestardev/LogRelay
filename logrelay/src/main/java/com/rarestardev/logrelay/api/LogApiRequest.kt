package com.rarestardev.logrelay.api

import com.rarestardev.logrelay.model.UploadLogsRequest
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Url

/**
 * Retrofit HTTP service interface for uploading batched observability records to the backend.
 */
interface LogApiRequest {

    /**
     * Uploads a legacy-compatible [UploadLogsRequest] batch to [url].
     */
    @POST
    suspend fun uploadBatch(
        @Url url: String,
        @Body request: UploadLogsRequest,
    ): Response<Unit>

    /**
     * Uploads a canonical LogRelay v2 JSON batch payload directly to [url].
     */
    @POST
    suspend fun uploadJsonBatch(
        @Url url: String,
        @Body body: RequestBody,
    ): Response<Unit>
}
