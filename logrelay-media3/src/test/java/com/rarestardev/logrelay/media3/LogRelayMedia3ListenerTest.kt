package com.rarestardev.logrelay.media3

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogRelayMedia3ListenerTest {

    @Test
    fun `onPlayerError reports structured player error and error breadcrumb`() {
        val breadcrumbs = mutableListOf<Triple<String, String, String>>()
        var capturedContentId = ""
        var capturedErrorCode = ""
        var capturedQuality: String? = null
        var capturedStreamType: String? = null
        var capturedPosition = -1L

        val listener = LogRelayMedia3Listener(
            contentIdProvider = { "movie_7741" },
            streamTypeProvider = { "HLS" },
            qualityProvider = { "1080p" },
            positionMsProvider = { 42_500L },
            breadcrumbRecorder = { cat, msg, lvl, _ -> breadcrumbs += Triple(cat, msg, lvl) },
            playerErrorRecorder = { cid, code, qual, stream, pos, _ ->
                capturedContentId = cid
                capturedErrorCode = code
                capturedQuality = qual
                capturedStreamType = stream
                capturedPosition = pos
            },
        )

        val error = PlaybackException(
            "Socket timeout",
            null,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        )

        listener.onPlayerError(error)

        assertEquals("movie_7741", capturedContentId)
        assertEquals("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT", capturedErrorCode)
        assertEquals("1080p", capturedQuality)
        assertEquals("HLS", capturedStreamType)
        assertEquals(42_500L, capturedPosition)
        assertEquals(1, breadcrumbs.size)
        assertEquals("player", breadcrumbs.first().first)
        assertEquals("ERROR", breadcrumbs.first().third)
    }

    @Test
    fun `onPlaybackStateChanged records buffering and ready breadcrumbs`() {
        val breadcrumbs = mutableListOf<Pair<String, String>>()
        val listener = LogRelayMedia3Listener(
            contentIdProvider = { "series_ep_03" },
            breadcrumbRecorder = { _, msg, lvl, _ -> breadcrumbs += msg to lvl },
            playerErrorRecorder = { _, _, _, _, _, _ -> },
        )

        listener.onPlaybackStateChanged(Player.STATE_BUFFERING)
        listener.onPlaybackStateChanged(Player.STATE_READY)
        listener.onPlaybackStateChanged(Player.STATE_ENDED)

        assertEquals(3, breadcrumbs.size)
        assertTrue(breadcrumbs[0].first.contains("BUFFERING"))
        assertEquals("WARNING", breadcrumbs[0].second)
        assertTrue(breadcrumbs[1].first.contains("READY"))
        assertEquals("INFO", breadcrumbs[1].second)
        assertTrue(breadcrumbs[2].first.contains("ENDED"))
    }
}
