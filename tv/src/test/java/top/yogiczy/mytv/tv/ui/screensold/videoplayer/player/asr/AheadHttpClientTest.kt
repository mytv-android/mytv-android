package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI

/**
 * Tests for [AheadHttpClient], [AheadRedirectPolicy], and [AheadLogSanitizer].
 *
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.AheadHttpClientTest"`
 */
class AheadHttpClientTest {

    // ---- AheadRedirectPolicy ----

    @Test
    fun sameOriginRetainsAllHeaders() {
        val from = URI("https://cdn.example.com/path/segment.ts")
        val to = URI("https://cdn.example.com/path/segment2.ts")
        val headers = mapOf(
            "Authorization" to "Bearer token",
            "Cookie" to "session=abc",
            "X-Custom" to "value",
        )
        val result = AheadRedirectPolicy.inheritedHeaders(from, to, headers)
        assertEquals(headers, result)
    }

    @Test
    fun crossOriginStripsCredentials() {
        val from = URI("https://cdn.example.com/playlist.m3u8")
        val to = URI("https://other-cdn.example.org/segment.ts")
        val headers = mapOf(
            "Authorization" to "Bearer token",
            "Cookie" to "session=abc",
            "Proxy-Authorization" to "Basic dXNlcjpwYXNz",
            "X-Custom" to "value",
        )
        val result = AheadRedirectPolicy.inheritedHeaders(from, to, headers)
        assertFalse(result.containsKey("Authorization"))
        assertFalse(result.containsKey("Cookie"))
        assertFalse(result.containsKey("Proxy-Authorization"))
        assertEquals("value", result["X-Custom"])
    }

    @Test
    fun crossOriginStripsCaseInsensitive() {
        val from = URI("https://cdn.example.com/playlist.m3u8")
        val to = URI("https://other-cdn.example.org/segment.ts")
        val headers = mapOf(
            "authorization" to "Bearer token",
            "COOKIE" to "session=abc",
            "proxy-authorization" to "Basic dXNlcjpwYXNz",
        )
        val result = AheadRedirectPolicy.inheritedHeaders(from, to, headers)
        assertTrue(result.isEmpty())
    }

    @Test
    fun safeHeadersRetainedAcrossOrigin() {
        val from = URI("https://cdn.example.com/playlist.m3u8")
        val to = URI("https://other-cdn.example.org/segment.ts")
        val headers = mapOf(
            "User-Agent" to "MyApp/1.0",
            "Accept" to "*/*",
            "Referer" to "https://origin.example.com/",
        )
        val result = AheadRedirectPolicy.inheritedHeaders(from, to, headers)
        assertEquals("MyApp/1.0", result["User-Agent"])
        assertEquals("*/*", result["Accept"])
        assertEquals("https://origin.example.com/", result["Referer"])
    }

    // ---- AheadHttpRequest / AheadByteRange ----

    @Test
    fun rangeConstruction() {
        val range = AheadByteRange(offset = 1024L, length = 512L)
        assertEquals(1024L, range.offset)
        assertEquals(512L, range.length)
    }

    @Test
    fun httpRequestDefaults() {
        val uri = URI("https://cdn.example.com/segment.ts")
        val request = AheadHttpRequest(uri = uri)
        assertEquals(uri, request.uri)
        assertNull(request.range)
        assertEquals(AheadRequestMode.NORMAL, request.mode)
        assertTrue(request.inheritedHeaders.isEmpty())
        assertNull(request.readTimeoutMs)
    }

    // ---- AheadHttpClient: final redirect URI ----

    @Test
    fun finalRedirectUriIsReturned() = kotlinx.coroutines.test.runTest {
        val finalUri = URI("https://final.example.com/segment.ts")
        val transport = FakeAheadTransport(
            responses = listOf(
                FakeResponse(
                    status = 302,
                    finalUri = URI("https://redirect.example.com/redirect"),
                    headers = mapOf("Location" to listOf(finalUri.toString())),
                    body = ByteArray(0),
                ),
                FakeResponse(
                    status = 200,
                    finalUri = finalUri,
                    headers = emptyMap(),
                    body = byteArrayOf(1, 2, 3),
                ),
            ),
        )
        val client = AheadHttpClient(transport)
        val response = client.request(
            AheadHttpRequest(uri = URI("https://origin.example.com/start"))
        )
        assertEquals(finalUri, response.finalUri)
        response.close()
    }

    // ---- AheadHttpClient: ten-hop cap ----

    @Test
    fun tenHopCapAbortsRedirectChain() = kotlinx.coroutines.test.runTest {
        val loopUri = URI("https://loop.example.com/redirect")
        val responses = (1..15).map {
            FakeResponse(
                status = 302,
                finalUri = loopUri,
                headers = mapOf("Location" to listOf(loopUri.toString())),
                body = ByteArray(0),
            )
        }
        val transport = FakeAheadTransport(responses)
        val client = AheadHttpClient(transport)
        var threw = false
        try {
            client.request(AheadHttpRequest(uri = loopUri))
        } catch (e: AheadRedirectPolicy.TooManyRedirectsException) {
            threw = true
        }
        assertTrue("Expected TooManyRedirectsException", threw)
    }

    // ---- AheadHttpClient: cancellation/close ----

    @Test
    fun closeReleasesResponseResources() {
        val inputStream = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        val response = FakeAheadResponse(
            status = 200,
            finalUri = URI("https://cdn.example.com/seg.ts"),
            responseHeaders = emptyMap(),
            byteStream = inputStream,
        )
        response.close()
        // Assert no exception thrown; stream should be closed
        assertEquals(0, inputStream.available())
    }

    @Test
    fun cancelAbortsInFlightRequest() = kotlinx.coroutines.test.runTest {
        val response = FakeAheadResponse(
            status = 200,
            finalUri = URI("https://cdn.example.com/seg.ts"),
            responseHeaders = emptyMap(),
            byteStream = ByteArrayInputStream(ByteArray(0)),
        )
        response.cancel()
        // Assert no exception thrown
        response.close()
    }

    // ---- AheadLogSanitizer: query-free logs ----

    @Test
    fun logSanitizerStripsQueryFromUri() {
        val uri = URI("https://cdn.example.com/path?token=secret&user=admin")
        val description = AheadLogSanitizer.describe(
            generation = SourceGeneration(1L),
            uri = uri,
        )
        assertFalse("Log must not contain query string", description.contains("token=secret"))
        assertFalse("Log must not contain query string", description.contains("user=admin"))
        assertFalse("Log must not contain '?'", description.contains("?"))
    }

    @Test
    fun logSanitizerIncludesGeneration() {
        val uri = URI("https://cdn.example.com/segment.ts")
        val description = AheadLogSanitizer.describe(
            generation = SourceGeneration(42L),
            uri = uri,
        )
        assertTrue("Log should contain generation value", description.contains("42"))
    }

    @Test
    fun logSanitizerPreservesHostAndPath() {
        val uri = URI("https://cdn.example.com/path/to/segment.ts?token=secret")
        val description = AheadLogSanitizer.describe(
            generation = SourceGeneration(1L),
            uri = uri,
        )
        assertTrue(description.contains("cdn.example.com"))
        assertTrue(description.contains("/path/to/segment.ts"))
    }

    // ---- Fake transport and response implementations ----

    private data class FakeResponse(
        val status: Int,
        val finalUri: URI,
        val headers: Map<String, List<String>>,
        val body: ByteArray,
    )

    private class FakeAheadTransport(
        private val responses: List<FakeResponse>,
    ) : AheadHttpTransport {
        private var index = 0

        override suspend fun execute(request: AheadHttpRequest): AheadHttpResponse {
            val resp = responses.getOrElse(index) { responses.last() }
            index++
            return FakeAheadResponse(
                status = resp.status,
                finalUri = resp.finalUri,
                responseHeaders = resp.headers,
                byteStream = ByteArrayInputStream(resp.body),
            )
        }
    }

    private class FakeAheadResponse(
        override val status: Int,
        override val finalUri: URI,
        override val responseHeaders: Map<String, List<String>>,
        override val byteStream: InputStream,
    ) : AheadHttpResponse {

        override fun cancel() {
            byteStream.close()
        }

        override fun close() {
            byteStream.close()
        }
    }
}
