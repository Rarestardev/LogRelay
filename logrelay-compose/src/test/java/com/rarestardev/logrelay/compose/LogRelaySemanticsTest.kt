package com.rarestardev.logrelay.compose

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LogRelaySemanticsTest {

    @Test
    fun `semantics keys expose expected names and store privacy mode and tag`() {
        assertEquals("LogRelayPrivacyMode", LogRelayPrivacyModeKey.name)
        assertEquals("LogRelayTag", LogRelayTagKey.name)

        val config = SemanticsConfiguration().apply {
            logRelayPrivacyMode = LogRelayPrivacyMode.MASKED
            logRelayTag = "otp_input"
        }

        assertEquals(LogRelayPrivacyMode.MASKED, config[LogRelayPrivacyModeKey])
        assertEquals("otp_input", config[LogRelayTagKey])

        config.logRelayPrivacyMode = LogRelayPrivacyMode.UNMASKED
        assertEquals(LogRelayPrivacyMode.UNMASKED, config[LogRelayPrivacyModeKey])
    }

    @Test
    fun `privacy and tag modifiers attach elements to Modifier`() {
        assertNotEquals(Modifier, Modifier.logRelayMask())
        assertNotEquals(Modifier, Modifier.logRelayUnmask())
        assertNotEquals(Modifier, Modifier.logRelayTag("pay_button"))
    }
}
