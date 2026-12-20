package com.rarestardev.logrelay

import com.rarestardev.logrelay.network.LogRelayOkHttpInterceptor
import io.mockk.every
import io.mockk.mockk
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LogRelayOkHttpInterceptorTest {

    @Test
    fun `successful request records scrubbed network breadcrumb and no error`() {
        val breadcrumbs = mutableListOf<Triple<String, String, String>>()
        var errorCount = 0

        val interceptor = LogRelayOkHttpInterceptor(
            slowRequestThresholdMs = 5_000L,
            breadcrumbRecorder = { category, message, level, _ ->
                breadcrumbs += Triple(category, message, level)
            },
            apiErrorRecorder = { _, _, _, _, _, _ -> errorCount++ },
        )

        val request = Request.Builder()
            .url("https://api.example.com/v1/movies?token=super_secret_jwt&page=2")
            .get()
            .build()

        val response = interceptor.intercept(fakeChain(request) {
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"ok":true}""".toResponseBody("application/json".toMediaType()))
                .build()
        })

        assertEquals(200, response.code)
        assertEquals(0, errorCount)
        assertEquals(1, breadcrumbs.size)
        assertEquals("network", breadcrumbs.first().first)
        assertEquals("INFO", breadcrumbs.first().third)
        assertFalse(breadcrumbs.first().second.contains("super_secret_jwt"))
        assertTrue(breadcrumbs.first().second.contains("[REDACTED]"))
    }

    @Test
    fun `http error response logs scrubbed api error without consuming body`() {
        var capturedEndpoint = ""
        var capturedStatus = -1
        var capturedSnippet: String? = null

        val interceptor = LogRelayOkHttpInterceptor(
            breadcrumbRecorder = { _, _, _, _ -> },
            apiErrorRecorder = { endpoint, _, status, _, snippet, _ ->
                capturedEndpoint = endpoint
                capturedStatus = status
                capturedSnippet = snippet
            },
        )

        val request = Request.Builder()
            .url("https://api.example.com/v1/auth?otp=998877")
            .post("{}".toRequestBody("application/json".toMediaType()))
            .build()

        val response = interceptor.intercept(fakeChain(request) {
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(503)
                .message("Service Unavailable")
                .body("""{"error":"upstream timeout","token":"secret123"}""".toResponseBody("application/json".toMediaType()))
                .build()
        })

        assertEquals(503, capturedStatus)
        assertFalse(capturedEndpoint.contains("998877"))
        assertTrue(capturedSnippet?.contains("upstream timeout") == true)
        // Downstream caller can still read the full response body
        assertTrue(response.body.string().contains("upstream timeout"))
    }

    @Test(expected = IOException::class)
    fun `io exception is recorded as api error and rethrown`() {
        var capturedStatus = -1
        var capturedExceptionType: Any? = null

        val interceptor = LogRelayOkHttpInterceptor(
            breadcrumbRecorder = { _, _, _, _ -> },
            apiErrorRecorder = { _, _, status, _, _, extra ->
                capturedStatus = status
                capturedExceptionType = extra["exceptionType"]
            },
        )

        val request = Request.Builder()
            .url("https://api.example.com/v1/stream")
            .get()
            .build()

        try {
            interceptor.intercept(fakeChain(request) {
                throw IOException("Connection reset by peer")
            })
        } finally {
            assertEquals(0, capturedStatus)
            assertEquals(IOException::class.java.name, capturedExceptionType)
        }
    }

    private fun fakeChain(request: Request, handler: (Request) -> Response): Interceptor.Chain {
        val chain = mockk<Interceptor.Chain>(relaxed = true)
        every { chain.request() } returns request
        every { chain.proceed(any()) } answers { handler(firstArg()) }
        return chain
    }
}
