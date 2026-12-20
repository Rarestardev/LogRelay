package com.rarestardev.logrelay

import com.rarestardev.logrelay.core.LogTracker
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TicketIdFlushTest {

    @Test
    fun `generateTicketId produces LR-prefixed 6-char uppercase alphanumeric code`() {
        val pattern = Regex("^LR-[A-Z0-9]{6}$")
        val first = LogTracker.generateTicketId()
        val second = LogTracker.generateTicketId()

        assertTrue("Expected $first to match $pattern", pattern.matches(first))
        assertTrue("Expected $second to match $pattern", pattern.matches(second))
        assertNotEquals(first, second)
    }

    @Test
    fun `flushWithTicketIdSuspend returns valid ticket id and updates latest payload`() = runTest {
        LogTracker.setTrackingEnabled(true)
        val (ticketId, _) = LogTracker.flushWithTicketIdSuspend(note = "Playback stalled")

        assertTrue(Regex("^LR-[A-Z0-9]{6}$").matches(ticketId))
        assertEquals(ticketId, LogTracker.lastTicketIdFlow.value)
        assertTrue(LogTracker.latestPayloadJson.value?.contains(ticketId) == true)
    }
}
