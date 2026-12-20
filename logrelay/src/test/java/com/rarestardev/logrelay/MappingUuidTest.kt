package com.rarestardev.logrelay

import com.google.gson.JsonParser
import com.rarestardev.logrelay.core.LogConfig
import com.rarestardev.logrelay.metadata.DeviceMetadataProvider
import com.rarestardev.logrelay.metadata.MappingUuidResolver
import com.rarestardev.logrelay.model.DeviceMetadata
import com.rarestardev.logrelay.model.LogEventPayload
import com.rarestardev.logrelay.model.RecordType
import com.rarestardev.logrelay.model.ThrowablePayload
import com.rarestardev.logrelay.serialization.PayloadSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class MappingUuidTest {

    private fun sampleDevice(mappingUuid: String?): DeviceMetadata = DeviceMetadata(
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
        appVersionName = "2.1.0",
        appVersionCode = 210L,
        buildFlavor = "prod",
        platform = "mobile",
        timestampUtc = "2026-12-20T09:00:00.000Z",
        timezone = "Asia/Tehran",
        mappingUuid = mappingUuid,
    )

    @Test
    fun `config mappingUuid overrides manifest value`() {
        val resolved = MappingUuidResolver.resolve(
            configMappingUuid = "  cfg-uuid-1234  ",
            manifestMappingUuid = "manifest-uuid-9999",
        )
        assertEquals("cfg-uuid-1234", resolved)
    }

    @Test
    fun `blank config mappingUuid falls back to manifest value`() {
        assertEquals(
            "manifest-uuid-9999",
            MappingUuidResolver.resolve(
                configMappingUuid = "   ",
                manifestMappingUuid = "  manifest-uuid-9999  ",
            ),
        )
        assertEquals(
            "manifest-uuid-9999",
            MappingUuidResolver.resolve(
                configMappingUuid = null,
                manifestMappingUuid = "manifest-uuid-9999",
            ),
        )
    }

    @Test
    fun `returns null when both config and manifest mappingUuid are blank or null`() {
        assertNull(MappingUuidResolver.resolve(null, null))
        assertNull(MappingUuidResolver.resolve("", "   "))
    }

    @Test
    fun `exposes canonical manifest meta-data key constant`() {
        assertEquals("com.rarestardev.logrelay.MAPPING_UUID", MappingUuidResolver.MAPPING_UUID_META_KEY)
        assertEquals("com.rarestardev.logrelay.MAPPING_UUID", DeviceMetadataProvider.MAPPING_UUID_META_KEY)
    }

    @Test
    fun `LogConfig defaults mappingUuid to null and retains explicit override`() {
        val defaultConfig = LogConfig(serverUrl = "https://logs.example.com")
        assertNull(defaultConfig.mappingUuid)

        val explicitConfig = LogConfig(
            serverUrl = "https://logs.example.com",
            mappingUuid = "550e8400-e29b-41d4-a716-446655440000",
        )
        assertEquals("550e8400-e29b-41d4-a716-446655440000", explicitConfig.mappingUuid)
    }

    @Test
    fun `serializes mappingUuid inside CRASH and ANR payloads and omits when null`() {
        val serializer = PayloadSerializer()
        val uuid = "550e8400-e29b-41d4-a716-446655440000"

        val crashPayload = LogEventPayload(
            eventId = "crash-1",
            recordType = RecordType.CRASH,
            level = "FATAL",
            tag = "CrashHandler",
            message = "Uncaught RuntimeException",
            throwable = ThrowablePayload(
                type = "java.lang.RuntimeException",
                message = "Boom",
                stackTrace = "a.b.c(SourceFile:42)",
            ),
            sessionId = "sess-1",
            installId = "inst-1",
            device = sampleDevice(mappingUuid = uuid),
            timestampUtc = "2026-12-20T09:00:00.000Z",
            timezone = "Asia/Tehran",
        )
        val crashJson = JsonParser.parseString(serializer.serialize(crashPayload)).asJsonObject
        assertEquals(uuid, crashJson.getAsJsonObject("device").get("mappingUuid").asString)

        val anrPayload = crashPayload.copy(
            eventId = "anr-1",
            recordType = RecordType.ANR,
            level = "ERROR",
            tag = "AnrWatchdog",
            message = "Main thread blocked for 5000 ms",
        )
        val anrJson = JsonParser.parseString(serializer.serialize(anrPayload)).asJsonObject
        assertEquals(uuid, anrJson.getAsJsonObject("device").get("mappingUuid").asString)

        val noUuidPayload = crashPayload.copy(
            eventId = "crash-2",
            device = sampleDevice(mappingUuid = null),
        )
        val noUuidJson = JsonParser.parseString(serializer.serialize(noUuidPayload)).asJsonObject
        assertFalse(noUuidJson.getAsJsonObject("device").has("mappingUuid"))
    }
}
