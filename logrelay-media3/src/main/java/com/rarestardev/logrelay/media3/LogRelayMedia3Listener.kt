package com.rarestardev.logrelay.media3

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.rarestardev.logrelay.core.LogTracker

/**
 * Ready-to-use Media3 / ExoPlayer [Player.Listener] that automatically feeds playback diagnostics
 * and player errors into [LogTracker].
 *
 * Attach this listener to your {@code ExoPlayer} instance to:
 * - Automatically report [PlaybackException] events via [LogTracker.logPlayerError] with content ID,
 *   error code name, stream type, quality, and playback position.
 * - Record {@code "player"} breadcrumbs on playback state transitions (buffering, ready, ended)
 *   and play/pause changes.
 *
 * @param contentIdProvider Supplies the currently playing media/content identifier.
 * @param streamTypeProvider Supplies the active stream format (e.g., {@code "HLS"}, {@code "DASH"}).
 * @param qualityProvider Supplies the current video rendition/quality (e.g., {@code "1080p"}, {@code "4K"}).
 * @param positionMsProvider Supplies the current playback position in milliseconds.
 * @param breadcrumbRecorder Callback recording player breadcrumbs (defaults to [LogTracker.addBreadcrumb]).
 * @param playerErrorRecorder Callback recording player errors (defaults to [LogTracker.logPlayerError]).
 */
class LogRelayMedia3Listener(
    private val contentIdProvider: () -> String,
    private val streamTypeProvider: () -> String? = { null },
    private val qualityProvider: () -> String? = { null },
    private val positionMsProvider: () -> Long = { 0L },
    private val breadcrumbRecorder: (
        category: String,
        message: String,
        level: String,
        data: Map<String, Any?>,
    ) -> Unit = { category, message, level, data ->
        LogTracker.addBreadcrumb(category = category, message = message, level = level, data = data)
    },
    private val playerErrorRecorder: (
        contentId: String,
        playerErrorCode: String,
        quality: String?,
        streamType: String?,
        positionMs: Long,
        extra: Map<String, Any?>,
    ) -> Unit = { contentId, errorCode, quality, streamType, positionMs, extra ->
        LogTracker.logPlayerError(
            contentId = contentId,
            playerErrorCode = errorCode,
            quality = quality,
            streamType = streamType,
            positionMs = positionMs,
            extra = extra,
        )
    },
) : Player.Listener {

    override fun onPlayerError(error: PlaybackException) {
        val contentId = contentIdProvider()
        val streamType = streamTypeProvider()
        val quality = qualityProvider()
        val positionMs = positionMsProvider().coerceAtLeast(0L)
        val errorCodeName = error.errorCodeName

        breadcrumbRecorder(
            "player",
            "Playback error $errorCodeName on $contentId at ${positionMs}ms",
            "ERROR",
            mapOf(
                "contentId" to contentId,
                "errorCode" to error.errorCode,
                "errorCodeName" to errorCodeName,
                "positionMs" to positionMs,
            ),
        )

        playerErrorRecorder(
            contentId,
            errorCodeName,
            quality,
            streamType,
            positionMs,
            buildMap {
                put("numericErrorCode", error.errorCode)
                error.message?.let { put("errorMessage", it) }
            },
        )
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        val stateName = when (playbackState) {
            Player.STATE_IDLE -> "IDLE"
            Player.STATE_BUFFERING -> "BUFFERING"
            Player.STATE_READY -> "READY"
            Player.STATE_ENDED -> "ENDED"
            else -> "UNKNOWN($playbackState)"
        }
        val contentId = contentIdProvider()
        breadcrumbRecorder(
            "player",
            "Player state -> $stateName ($contentId)",
            if (playbackState == Player.STATE_BUFFERING) "WARNING" else "INFO",
            buildMap {
                put("contentId", contentId)
                put("state", stateName)
                streamTypeProvider()?.let { put("streamType", it) }
                qualityProvider()?.let { put("quality", it) }
            },
        )
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val contentId = contentIdProvider()
        breadcrumbRecorder(
            "player",
            if (isPlaying) "Playback started ($contentId)" else "Playback paused ($contentId)",
            "INFO",
            mapOf(
                "contentId" to contentId,
                "isPlaying" to isPlaying,
                "positionMs" to positionMsProvider().coerceAtLeast(0L),
            ),
        )
    }
}
