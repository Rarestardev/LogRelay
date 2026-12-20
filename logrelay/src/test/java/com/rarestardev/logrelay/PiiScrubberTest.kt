package com.rarestardev.logrelay

import com.rarestardev.logrelay.privacy.PiiScrubber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PiiScrubberTest {

    @Test
    fun `scrubMap recursively redacts sensitive keys in nested maps and lists`() {
        val scrubber = PiiScrubber(customSensitiveKeys = setOf("national_code"))
        val input = mapOf(
            "username" to "mehdi",
            "password" to "S3cr3t!",
            "access_token" to "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            "Authorization" to "Bearer abc123",
            "otp" to "918273",
            "national_code" to "0012345678",
            "nested" to mapOf(
                "refreshToken" to "ref_999",
                "api_key" to "key_xyz",
                "safe" to "hello",
            ),
            "items" to listOf(
                mapOf("token" to "tok_1", "title" to "Movie A"),
                "Call me at +989123456789",
            ),
        )

        val scrubbed = scrubber.scrubMap(input)

        assertEquals("mehdi", scrubbed["username"])
        assertEquals(PiiScrubber.REDACTED, scrubbed["password"])
        assertEquals(PiiScrubber.REDACTED, scrubbed["access_token"])
        assertEquals(PiiScrubber.REDACTED, scrubbed["Authorization"])
        assertEquals(PiiScrubber.REDACTED, scrubbed["otp"])
        assertEquals(PiiScrubber.REDACTED, scrubbed["national_code"])

        @Suppress("UNCHECKED_CAST")
        val nested = scrubbed["nested"] as Map<String, Any?>
        assertEquals(PiiScrubber.REDACTED, nested["refreshToken"])
        assertEquals(PiiScrubber.REDACTED, nested["api_key"])
        assertEquals("hello", nested["safe"])

        @Suppress("UNCHECKED_CAST")
        val items = scrubbed["items"] as List<Any?>
        @Suppress("UNCHECKED_CAST")
        val firstItem = items[0] as Map<String, Any?>
        assertEquals(PiiScrubber.REDACTED, firstItem["token"])
        assertEquals("Movie A", firstItem["title"])
        assertEquals("Call me at ${PiiScrubber.REDACTED}", items[1])
    }

    @Test
    fun `scrubString masks bearer tokens inline secrets and phone numbers without mangling timestamps`() {
        val scrubber = PiiScrubber()

        assertEquals(
            "Header Bearer ${PiiScrubber.REDACTED} failed",
            scrubber.scrubString("Header Bearer eyJ123.abc.def failed"),
        )
        assertEquals(
            "otp=${PiiScrubber.REDACTED} and password: ${PiiScrubber.REDACTED}",
            scrubber.scrubString("otp=445566 and password: myPassword123"),
        )
        assertEquals(
            "User phone 09123456789".replace("09123456789", PiiScrubber.REDACTED),
            scrubber.scrubString("User phone 09123456789"),
        )
        assertEquals(
            "US phone ${PiiScrubber.REDACTED}",
            scrubber.scrubString("US phone 555-123-4567"),
        )

        // ISO timestamps and UUIDs must remain intact
        val timestamp = "Timestamp 2026-12-20T09:15:00.000Z"
        assertEquals(timestamp, scrubber.scrubString(timestamp))
    }

    @Test
    fun `scrubUrl redacts sensitive query parameters and userinfo while preserving path and safe params`() {
        val scrubber = PiiScrubber()
        val raw = "https://admin:hunter2@api.ronakfilm.com/v1/stream?movieId=42&access_token=secret123&otp=9988&quality=1080p"

        val scrubbed = scrubber.scrubUrl(raw)

        assertTrue(scrubbed.startsWith("https://[REDACTED]@api.ronakfilm.com/v1/stream?"))
        assertTrue(scrubbed.contains("movieId=42"))
        assertTrue(scrubbed.contains("quality=1080p"))
        assertTrue(scrubbed.contains("access_token=[REDACTED]"))
        assertTrue(scrubbed.contains("otp=[REDACTED]"))
        assertFalse(scrubbed.contains("hunter2"))
        assertFalse(scrubbed.contains("secret123"))
        assertFalse(scrubbed.contains("9988"))
    }
}
