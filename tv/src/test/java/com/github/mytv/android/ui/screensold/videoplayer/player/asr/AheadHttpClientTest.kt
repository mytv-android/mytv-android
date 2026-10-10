package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.AheadHttpClientTest"`
 */
class AheadHttpClientTest {
    @Test
    fun sameOriginNormalizesSchemeHostAndDefaultPort() {
        val headers = mapOf("Authorization" to "Bearer token")

        val result = AheadRedirectPolicy.inheritedHeaders(
            from = URI("HTTPS://CDN.Example.COM/path"),
            to = URI("https://cdn.example.com:443/next"),
            headers = headers,
        )

        assertEquals(headers, result)
    }

    @Test
    fun schemeOrEffectivePortChangeIsCrossOrigin() {
        val headers = mapOf("Authorization" to "Bearer token", "Accept" to "*/*")

        val schemeChanged = AheadRedirectPolicy.inheritedHeaders(
            from = URI("http://cdn.example.com:80/path"),
            to = URI("https://cdn.example.com:443/next"),
            headers = headers,
        )
        val portChanged = AheadRedirectPolicy.inheritedHeaders(
            from = URI("https://cdn.example.com/path"),
            to = URI("https://cdn.example.com:444/next"),
            headers = headers,
        )

        assertFalse(schemeChanged.containsKey("Authorization"))
        assertFalse(portChanged.containsKey("Authorization"))
        assertEquals("*/*", schemeChanged["Accept"])
        assertEquals("*/*", portChanged["Accept"])
    }

    @Test
    fun crossOriginStripsBuiltInAndExplicitCredentialsCaseInsensitively() {
        val headers = mapOf(
            "authorization" to "Bearer token",
            "COOKIE" to "session=abc",
            "proxy-Authorization" to "Basic credentials",
            "X-Playback-Token" to "secret",
            "X-Custom" to "value",
        )

        val result = AheadRedirectPolicy.inheritedHeaders(
            from = URI("https://cdn.example.com/playlist.m3u8"),
            to = URI("https://other.example.org/segment.ts"),
            headers = headers,
            sensitiveHeaderNames = setOf("x-playback-token"),
        )

        assertEquals(mapOf("X-Custom" to "value"), result)
    }

    @Test
    fun crossOriginRetainsStandardSafeAndUnclassifiedCustomHeaders() {
        val headers = mapOf(
            "User-Agent" to "MyApp/1.0",
            "Referer" to "https://origin.example.com/",
            "Accept" to "*/*",
            "Accept-Language" to "en",
            "Accept-Encoding" to "gzip",
            "Cache-Control" to "no-cache",
            "Pragma" to "no-cache",
            "Origin" to "https://origin.example.com",
            "Range" to "bytes=0-1",
            "X-Custom" to "value",
        )

        val result = AheadRedirectPolicy.inheritedHeaders(
            from = URI("https://cdn.example.com/playlist.m3u8"),
            to = URI("https://other.example.org/segment.ts"),
            headers = headers,
        )

        assertEquals(headers, result)
    }

    @Test
    fun sourceHeaderClassificationIsConservativeWithoutStrippingSafeCustomHeaders() {
        val headers = mapOf(
            "Authorization" to "value",
            "Cookie" to "value",
            "Proxy-Authorization" to "value",
            "X-Api-Token" to "value",
            "X-Secret" to "value",
            "X-Client-Key" to "value",
            "X-Custom-Auth" to "value",
            "X-Cookie-Id" to "value",
            "X-Custom" to "value",
            "Accept" to "*/*",
        )

        val sensitive = PlayerHeaderPolicy.sensitiveHeaderNames(headers)

        assertEquals(
            setOf(
                "authorization",
                "cookie",
                "proxy-authorization",
                "x-api-token",
                "x-secret",
                "x-client-key",
                "x-custom-auth",
                "x-cookie-id",
            ),
            sensitive,
        )
        assertFalse("x-custom" in sensitive)
        assertFalse("accept" in sensitive)
    }

    @Test
    fun playerHeadersRemoveEveryUserAgentVariantAndPreserveBlankValues() {
        val prepared = PlayerHeaderPolicy.prepare(
            linkedMapOf(
                "USER-AGENT" to "MyApp/1.0",
                "User-Agent" to "ignored duplicate",
                "X-Blank" to "",
                "X-Custom" to "value",
            )
        )

        assertEquals("ignored duplicate", prepared.userAgent)
        assertEquals(mapOf("X-Blank" to "", "X-Custom" to "value"), prepared.inheritedHeaders)
    }

    @Test
    fun playerHeadersLeaveMissingUserAgentNullForLinePathEmptyFallback() {
        val prepared = PlayerHeaderPolicy.prepare(mapOf("Accept" to "*/*"))

        assertNull(prepared.userAgent)
        assertEquals(mapOf("Accept" to "*/*"), prepared.inheritedHeaders)
    }

    @Test
    fun httpRequestDefaults() {
        val uri = URI("https://cdn.example.com/segment.ts")
        val request = AheadHttpRequest(uri = uri)

        assertEquals(uri, request.uri)
        assertNull(request.range)
        assertEquals(AheadRequestMode.NORMAL, request.mode)
        assertTrue(request.inheritedHeaders.isEmpty())
        assertTrue(request.sensitiveHeaderNames.isEmpty())
        assertNull(request.readTimeoutMs)
    }

    @Test
    fun redirectPreservesRangeAndSensitiveHeaderNames() = kotlinx.coroutines.test.runTest {
        val redirect = RecordingResponse(
            status = 302,
            finalUri = URI("https://origin.example.com/start"),
            responseHeaders = mapOf("lOcAtIoN" to listOf("https://other.example.com/final")),
        )
        val final = RecordingResponse(
            status = 200,
            finalUri = URI("https://other.example.com/final"),
        )
        val transport = RecordingTransport(listOf(redirect, final))
        val range = AheadByteRange(offset = 1024L, length = 512L)
        val sensitiveNames = setOf("X-Playback-Token")

        val response = AheadHttpClient(transport).request(
            AheadHttpRequest(
                uri = URI("https://origin.example.com/start"),
                range = range,
                inheritedHeaders = mapOf(
                    "X-Playback-Token" to "secret",
                    "X-Custom" to "value",
                ),
                sensitiveHeaderNames = sensitiveNames,
            )
        )

        assertEquals(2, transport.requests.size)
        assertEquals(range, transport.requests[1].range)
        assertEquals(sensitiveNames, transport.requests[1].sensitiveHeaderNames)
        assertFalse(transport.requests[1].inheritedHeaders.containsKey("X-Playback-Token"))
        assertEquals("value", transport.requests[1].inheritedHeaders["X-Custom"])
        assertTrue(redirect.closed)
        assertFalse(final.closed)
        assertSame(final, response)
        response.close()
    }

    @Test
    fun redirectWithoutLocationReturnsStillOpenResponse() = kotlinx.coroutines.test.runTest {
        val redirect = RecordingResponse(
            status = 304,
            finalUri = URI("https://origin.example.com/start"),
        )

        val response = AheadHttpClient(RecordingTransport(listOf(redirect))).request(
            AheadHttpRequest(uri = redirect.finalUri)
        )

        assertSame(redirect, response)
        assertFalse(redirect.closed)
        response.close()
        assertTrue(redirect.closed)
    }

    @Test
    fun tenHopCapClosesRejectedRedirectResponse() = kotlinx.coroutines.test.runTest {
        val responses = (0..10).map { index ->
            RecordingResponse(
                status = 302,
                finalUri = URI("https://loop.example.com/$index"),
                responseHeaders = mapOf("Location" to listOf("/${index + 1}")),
            )
        }

        var threw = false
        try {
            AheadHttpClient(RecordingTransport(responses)).request(
                AheadHttpRequest(uri = responses.first().finalUri)
            )
        } catch (_: AheadRedirectPolicy.TooManyRedirectsException) {
            threw = true
        }

        assertTrue("Expected TooManyRedirectsException", threw)
        assertTrue(responses.all { it.closed })
    }

    @Test
    fun closeClosesResponseStream() {
        val stream = RecordingInputStream()
        val response = RecordingResponse(
            status = 200,
            finalUri = URI("https://cdn.example.com/segment.ts"),
            byteStream = stream,
        )

        response.close()

        assertTrue(response.closed)
        assertTrue(stream.closed)
    }

    @Test
    fun cancelPropagatesToResponseAndStream() {
        val stream = RecordingInputStream()
        val response = RecordingResponse(
            status = 200,
            finalUri = URI("https://cdn.example.com/segment.ts"),
            byteStream = stream,
        )

        response.cancel()

        assertTrue(response.cancelled)
        assertTrue(stream.closed)
    }

    @Test
    fun logSanitizerRetainsPortWhileOmittingQueryAndUserInfo() {
        val description = AheadLogSanitizer.describe(
            generation = SourceGeneration(42L),
            uri = URI("https://user:password@cdn.example.com:10591/path?token=secret"),
        )

        assertEquals("gen=42 https://cdn.example.com:10591/path", description)
    }

    @Test
    fun logSanitizerRetainsHttpServerPort() {
        val description = AheadLogSanitizer.describe(
            generation = SourceGeneration(0L),
            uri = URI("http://172.16.1.4:10591/api/local.m3u8"),
        )

        assertEquals("gen=0 http://172.16.1.4:10591/api/local.m3u8", description)
    }

    @Test
    fun logSanitizerStringOverloadParsesAndOmitsQueryAndUserInfo() {
        val description = AheadLogSanitizer.describe(
            generation = SourceGeneration(7L),
            rawUri = "https://user:secret@cdn.example.com/seg?token=x",
        )

        assertEquals("gen=7 https://cdn.example.com/seg", description)
    }

    @Test
    fun logSanitizerStringOverloadUsesPlaceholderForMalformedUri() {
        val description = AheadLogSanitizer.describe(
            generation = SourceGeneration(1L),
            rawUri = "ht!tp://[broken path with spaces and ?",
        )

        assertEquals("gen=<unknown> <malformed-uri>", description)
    }

    private class RecordingTransport(
        private val responses: List<RecordingResponse>,
    ) : AheadHttpTransport {
        val requests = mutableListOf<AheadHttpRequest>()

        override suspend fun execute(request: AheadHttpRequest): AheadHttpResponse {
            requests += request
            return responses[requests.lastIndex]
        }
    }

    private class RecordingResponse(
        override val status: Int,
        override val finalUri: URI,
        override val responseHeaders: Map<String, List<String>> = emptyMap(),
        override val byteStream: RecordingInputStream = RecordingInputStream(),
    ) : AheadHttpResponse {
        var closed = false
            private set
        var cancelled = false
            private set

        override fun cancel() {
            cancelled = true
            byteStream.close()
        }

        override fun close() {
            closed = true
            byteStream.close()
        }
    }

    private class RecordingInputStream : InputStream() {
        private val delegate = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        var closed = false
            private set

        override fun read(): Int = delegate.read()

        override fun close() {
            closed = true
            delegate.close()
        }
    }
}
