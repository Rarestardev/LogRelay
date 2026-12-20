package com.rarestardev.logrelay.api

import com.rarestardev.logrelay.core.LogConfig
import com.rarestardev.logrelay.database.LogEntity
import com.rarestardev.logrelay.util.InternalLogger
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * Manages a persistent WebSocket connection for real-time observability delivery.
 */
internal class LogWebSocketManager(private val config: LogConfig) {

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null
    private val gson = RetrofitClient.gson

    /**
     * Connects to the configured WebSocket endpoint after validating transport security.
     */
    fun connect() {
        if (webSocket != null) return

        RetrofitClient.validateEndpointSecurity(
            url = config.serverUrl,
            isDebugBuild = config.isDebugBuild,
            enforceHttpsInRelease = config.enforceHttpsInRelease,
        )

        val requestBuilder = Request.Builder().url(config.serverUrl)
        config.authToken?.let { token ->
            requestBuilder.addHeader("Authorization", "Bearer $token")
        }

        val request = requestBuilder.build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                InternalLogger.d(TAG, "WebSocket Connected")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                InternalLogger.d(TAG, "Message received")
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                InternalLogger.d(TAG, "WebSocket Closing: $reason")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                InternalLogger.e(TAG, "WebSocket Failure: ${t.message}")
                this@LogWebSocketManager.webSocket = null
            }
        })
    }

    /**
     * Sends a canonical JSON payload string over the active WebSocket connection.
     *
     * @return {@code true} if the message was enqueued on the socket, {@code false} if disconnected.
     */
    fun sendJson(payloadJson: String): Boolean {
        val socket = webSocket
        if (socket == null) {
            InternalLogger.w(TAG, "WebSocket not connected. Record retained in offline queue.")
            return false
        }
        return socket.send(payloadJson)
    }

    /**
     * Sends a single [LogEntity] to the server, preferring its canonical v2 JSON payload.
     */
    fun sendLog(logEntity: LogEntity): Boolean {
        val json = logEntity.payloadJson.ifBlank { gson.toJson(logEntity) }
        return sendJson(json)
    }

    /**
     * Closes the active WebSocket connection cleanly.
     */
    fun disconnect() {
        webSocket?.close(1000, "App Closing")
        webSocket = null
    }

    private companion object {
        const val TAG = "LogWebSocketManager"
    }
}
