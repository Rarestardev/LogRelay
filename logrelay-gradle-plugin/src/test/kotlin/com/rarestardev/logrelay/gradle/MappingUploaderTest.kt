package com.rarestardev.logrelay.gradle

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream

class MappingUploaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sampleMappingContent = """
        # compiler: R8
        # compiler_version: 8.7.18
        com.example.app.PlayerActivity -> a.b.c:
            1:10:void onCreate(android.os.Bundle):42:51 -> onCreate
            11:20:void playStream(java.lang.String):88:97 -> a
    """.trimIndent()

    @Test
    fun `dryRun validates inputs computes sha256 and byte counts without network call`() {
        val mappingFile = tempFolder.newFile("mapping.txt").apply {
            writeText(sampleMappingContent, StandardCharsets.UTF_8)
        }
        val logs = mutableListOf<String>()

        val result = MappingUploader.upload(
            request = MappingUploadRequest(
                applicationId = "com.ronak.ronakfilm",
                versionName = "2.1.0",
                versionCode = 210L,
                buildFlavor = "prod",
                mappingUuid = "550e8400-e29b-41d4-a716-446655440000",
                mappingFile = mappingFile,
                serverUrl = "https://logs.example.com",
                uploadToken = "secret-upload-token",
                gzipMapping = true,
                dryRun = true,
            ),
            logger = { logs += it },
        )

        assertTrue(result.success)
        assertTrue(result.dryRun)
        assertEquals(0, result.statusCode)
        assertEquals("https://logs.example.com/api/v2/mappings/upload", result.targetUrl)
        assertEquals(MappingUploader.computeSha256(mappingFile), result.sha256)
        assertEquals(mappingFile.length(), result.originalBytes)
        assertTrue(result.uploadedBytes > 0L)
        assertTrue(logs.any { it.contains("DRY-RUN") && it.contains(result.sha256) })
    }

    @Test
    fun `uploads plain mapping txt via POST multipart form-data with Bearer header`() {
        val mappingFile = tempFolder.newFile("mapping.txt").apply {
            writeText(sampleMappingContent, StandardCharsets.UTF_8)
        }
        val capturedMethod = AtomicReference<String>()
        val capturedAuth = AtomicReference<String>()
        val capturedContentType = AtomicReference<String>()
        val capturedBody = AtomicReference<ByteArray>()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v2/mappings/upload") { exchange ->
            capturedMethod.set(exchange.requestMethod)
            capturedAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            capturedContentType.set(exchange.requestHeaders.getFirst("Content-Type"))
            capturedBody.set(exchange.requestBody.readAllBytes())
            val resp = """{"status":"created","mappingUuid":"uuid-plain-1"}""".toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(201, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()

        try {
            val result = MappingUploader.upload(
                MappingUploadRequest(
                    applicationId = "com.ronak.ronakfilm",
                    versionName = "2.1.0",
                    versionCode = 210L,
                    buildFlavor = "prod",
                    mappingUuid = "uuid-plain-1",
                    mappingFile = mappingFile,
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    uploadToken = "tok-abc-123",
                    gzipMapping = false,
                    dryRun = false,
                ),
            )

            assertTrue(result.success)
            assertFalse(result.dryRun)
            assertEquals(201, result.statusCode)
            assertEquals("POST", capturedMethod.get())
            assertEquals("Bearer tok-abc-123", capturedAuth.get())
            assertTrue(capturedContentType.get().startsWith("multipart/form-data; boundary="))

            val bodyText = String(capturedBody.get(), StandardCharsets.UTF_8)
            assertTrue(bodyText.contains("name=\"applicationId\""))
            assertTrue(bodyText.contains("com.ronak.ronakfilm"))
            assertTrue(bodyText.contains("name=\"versionName\""))
            assertTrue(bodyText.contains("2.1.0"))
            assertTrue(bodyText.contains("name=\"versionCode\""))
            assertTrue(bodyText.contains("210"))
            assertTrue(bodyText.contains("name=\"buildFlavor\""))
            assertTrue(bodyText.contains("prod"))
            assertTrue(bodyText.contains("name=\"mappingUuid\""))
            assertTrue(bodyText.contains("uuid-plain-1"))
            assertTrue(bodyText.contains("name=\"mapping\"; filename=\"mapping.txt\""))
            assertTrue(bodyText.contains("com.example.app.PlayerActivity -> a.b.c:"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `uploads gzipped mapping txt gz that decompresses to exact original content`() {
        val mappingFile = tempFolder.newFile("mapping.txt").apply {
            writeText(sampleMappingContent, StandardCharsets.UTF_8)
        }
        val capturedContentType = AtomicReference<String>()
        val capturedBody = AtomicReference<ByteArray>()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v2/mappings/upload") { exchange ->
            capturedContentType.set(exchange.requestHeaders.getFirst("Content-Type"))
            capturedBody.set(exchange.requestBody.readAllBytes())
            val resp = """{"status":"created"}""".toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(201, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()

        try {
            val result = MappingUploader.upload(
                MappingUploadRequest(
                    applicationId = "com.ronak.ronakfilm.tv",
                    versionName = "2.1.0",
                    versionCode = 211L,
                    buildFlavor = "tv",
                    mappingUuid = "uuid-gzip-1",
                    mappingFile = mappingFile,
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    uploadToken = "tok-gzip",
                    gzipMapping = true,
                    dryRun = false,
                ),
            )

            assertTrue(result.success)
            assertEquals(201, result.statusCode)

            val boundary = capturedContentType.get().substringAfter("boundary=").trim()
            val gzBytes = extractFilePartBytes(capturedBody.get(), boundary, "mapping.txt.gz")
            val decompressed = GZIPInputStream(ByteArrayInputStream(gzBytes)).use {
                it.readBytes().toString(StandardCharsets.UTF_8)
            }
            assertEquals(sampleMappingContent, decompressed)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `returns failure with exact status code on 401 and 500 server responses`() {
        val mappingFile = tempFolder.newFile("mapping.txt").apply {
            writeText(sampleMappingContent, StandardCharsets.UTF_8)
        }

        for (code in listOf(401, 500)) {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/api/v2/mappings/upload") { exchange ->
                exchange.requestBody.readAllBytes()
                val resp = """{"error":"status $code"}""".toByteArray(StandardCharsets.UTF_8)
                exchange.sendResponseHeaders(code, resp.size.toLong())
                exchange.responseBody.use { it.write(resp) }
            }
            server.start()
            try {
                val result = MappingUploader.upload(
                    MappingUploadRequest(
                        applicationId = "com.ronak.ronakfilm",
                        versionName = "2.1.0",
                        versionCode = 210L,
                        buildFlavor = "prod",
                        mappingUuid = "uuid-err-$code",
                        mappingFile = mappingFile,
                        serverUrl = "http://127.0.0.1:${server.address.port}",
                        gzipMapping = false,
                        dryRun = false,
                    ),
                )
                assertFalse(result.success)
                assertEquals(code, result.statusCode)
            } finally {
                server.stop(0)
            }
        }
    }

    @Test(expected = SecurityException::class)
    fun `rejects cleartext http for non-localhost endpoints`() {
        val mappingFile = tempFolder.newFile("mapping.txt").apply {
            writeText(sampleMappingContent, StandardCharsets.UTF_8)
        }
        MappingUploader.upload(
            MappingUploadRequest(
                applicationId = "com.ronak.ronakfilm",
                versionName = "2.1.0",
                versionCode = 210L,
                buildFlavor = "prod",
                mappingUuid = "uuid-insecure",
                mappingFile = mappingFile,
                serverUrl = "http://logs.example.com",
                dryRun = true,
            ),
        )
    }

    private fun extractFilePartBytes(body: ByteArray, boundary: String, expectedFilename: String): ByteArray {
        val rawStr = String(body, StandardCharsets.ISO_8859_1)
        val fileHeaderIdx = rawStr.indexOf("filename=\"$expectedFilename\"")
        assertTrue("Expected file part $expectedFilename not found", fileHeaderIdx >= 0)
        val headerEndIdx = rawStr.indexOf("\r\n\r\n", fileHeaderIdx)
        assertTrue("Multipart header separator not found", headerEndIdx >= 0)
        val dataStart = headerEndIdx + 4
        val closingBoundary = "\r\n--$boundary--"
        val dataEnd = rawStr.indexOf(closingBoundary, dataStart)
        assertTrue("Closing boundary not found", dataEnd > dataStart)
        return body.copyOfRange(dataStart, dataEnd)
    }
}
