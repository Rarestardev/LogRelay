package com.rarestardev.logrelay

import com.google.gson.JsonParser
import com.rarestardev.logrelay.model.Breadcrumb
import com.rarestardev.logrelay.model.DeviceMetadata
import com.rarestardev.logrelay.model.LogEventPayload
import com.rarestardev.logrelay.model.RecordType
import com.rarestardev.logrelay.model.UserContext
import com.rarestardev.logrelay.privacy.PiiScrubber
import com.rarestardev.logrelay.serialization.PayloadSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PayloadSerializerTest {

    private fun sampleDevice(): DeviceMetadata = DeviceMetadata(
        manufacturer = "Google",
        model = "Pixel 9",
        brand = "google",
        androidVersion = "15",
        apiLevel = 35,
        screenPx = "1080x2424",
        screenDp = "411x923",
        densityDpi = 420,
        orientation = "portrait",
        abi = "arm64-v8a",
        ramFreeMb = 4096L,
        ramTotalMb = 12288L,
        storageFreeMb = 32768L,
        networkType = "wifi",
        vpnActive = false,
        locale = "en-US",
        isForeground = true,
        appVersionName = "2.0.0",
        appVersionCode = 200L,
        buildFlavor = "prod",
        platform = "mobile",
        timestampUtc = "2026-12-20T05:30:00.000Z",
        timezone = "Asia/Tehran",
    )

    private fun sampleBreadcrumbs(): List<Breadcrumb> = listOf(
        Breadcrumb(
            category = "navigation",
            message = "Opened PlayerScreen",
            level = "INFO",
            data = mapOf("contentId" to "mv_101", "token" to "secret_tok"),
            timestampUtc = "2026-12-20T05:29:55.000Z",
        ),
    )

    @Test
    fun `serializes canonical v2 json with breadcrumbs attached on ERROR and PII scrubbed`() {
        val serializer = PayloadSerializer()
        val payload = LogEventPayload(
            eventId = "evt-1",
            recordType = RecordType.API_ERROR,
            level = "ERROR",
            tag = "API_ERROR",
            name = "api_error",
            message = "Failed with Bearer secret_jwt_token",
            params = mapOf(
                "endpoint" to "https://api.example.com/v1/login?otp=123456&page=1",
                "httpMethod" to "POST",
                "httpStatus" to 500,
                "durationMs" to 842L,
                "password" to "hunter2",
            ),
            sessionId = "sess-1",
            installId = "inst-1",
            user = UserContext("user_42", mapOf("plan" to "pro", "phone" to "09123456789")),
            device = sampleDevice(),
            timestampUtc = "2026-12-20T05:30:00.000Z",
            timezone = "Asia/Tehran",
        )

        val json = serializer.serialize(payload, sampleBreadcrumbs())
        val root = JsonParser.parseString(json).asJsonObject

        assertEquals(2, root.get("schemaVersion").asInt)
        assertEquals("API_ERROR", root.get("recordType").asString)
        assertEquals("Failed with Bearer [REDACTED]", root.get("message").asString)

        val params = root.getAsJsonObject("params")
        assertEquals(500, params.get("httpStatus").asInt)
        assertEquals(842L, params.get("durationMs").asLong)
        assertEquals(PiiScrubber.REDACTED, params.get("password").asString)
        assertTrue(params.get("endpoint").asString.contains("otp=[REDACTED]"))

        val userAttrs = root.getAsJsonObject("user").getAsJsonObject("attributes")
        assertEquals("pro", userAttrs.get("plan").asString)
        assertEquals(PiiScrubber.REDACTED, userAttrs.get("phone").asString)

        // Breadcrumbs must be present on ERROR and scrubbed
        assertTrue(root.has("breadcrumbs"))
        val crumbs = root.getAsJsonArray("breadcrumbs")
        assertEquals(1, crumbs.size())
        assertEquals(
            PiiScrubber.REDACTED,
            crumbs[0].asJsonObject.getAsJsonObject("data").get("token").asString,
        )

        // Device numeric metadata stays numeric
        val device = root.getAsJsonObject("device")
        assertEquals(35, device.get("apiLevel").asInt)
        assertEquals(4096L, device.get("ramFreeMb").asLong)
        assertEquals(200L, device.get("appVersionCode").asLong)
    }

    @Test
    fun `omits breadcrumbs on DEBUG and INFO records but attaches on WARNING and CRASH`() {
        val serializer = PayloadSerializer()
        val crumbs = sampleBreadcrumbs()

        val debugPayload = LogEventPayload(
            eventId = "evt-debug",
            recordType = RecordType.LOG,
            level = "DEBUG",
            tag = "UI_EVENT",
            message = "Button hovered",
            sessionId = "sess-1",
            installId = "inst-1",
            device = sampleDevice(),
            timestampUtc = "2026-12-20T05:30:00.000Z",
            timezone = "Asia/Tehran",
        )
        val debugJson = JsonParser.parseString(serializer.serialize(debugPayload, crumbs)).asJsonObject
        assertFalse(debugJson.has("breadcrumbs"))

        val warnJson = JsonParser.parseString(
            serializer.serialize(debugPayload.copy(level = "WARNING"), crumbs),
        ).asJsonObject
        assertTrue(warnJson.has("breadcrumbs"))
        assertEquals(1, warnJson.getAsJsonArray("breadcrumbs").size())

        val crashJson = JsonParser.parseString(
            serializer.serialize(debugPayload.copy(recordType = RecordType.CRASH, level = "INFO"), crumbs),
        ).asJsonObject
        assertTrue(crashJson.has("breadcrumbs"))
    }
}
