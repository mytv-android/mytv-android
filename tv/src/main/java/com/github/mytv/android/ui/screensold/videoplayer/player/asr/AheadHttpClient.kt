package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable

/**
 * Byte range for a partial (Range) request.
 */
data class AheadByteRange(val offset: Long, val length: Long)

/**
 * Mode for an ahead HTTP request.
 * - [NORMAL] is a standard fetch.
 * - [BLOCKING_PLAYLIST] indicates this is a playlist fetch that must complete before
 *   ahead decoding can proceed; transport implementations may apply different timeout logic.
 */
enum class AheadRequestMode { NORMAL, BLOCKING_PLAYLIST }

/**
 * A single ahead HTTP request specification.
 *
 * @param uri Target URI (query string preserved but never logged).
 * @param range Optional byte range for partial requests.
 * @param inheritedHeaders Headers inherited from the player stack.
 * @param sensitiveHeaderNames Additional credential-classified header names to strip across origins.
 * @param mode Request mode.
 * @param readTimeoutMs Optional per-request read timeout override.
 */
data class AheadHttpRequest(
    val uri: java.net.URI,
    val range: AheadByteRange? = null,
    val inheritedHeaders: Map<String, String> = emptyMap(),
    val sensitiveHeaderNames: Set<String> = emptySet(),
    val mode: AheadRequestMode = AheadRequestMode.NORMAL,
    val readTimeoutMs: Long? = null,
)

/**
 * Response from an ahead HTTP request. The caller must [close] the response to release
 * the underlying connection, and may call [cancel] to abort an in-flight stream read.
 */
interface AheadHttpResponse : Closeable {
    val status: Int
    val finalUri: java.net.URI
    val responseHeaders: Map<String, List<String>>
    val byteStream: java.io.InputStream
    fun cancel()
}

/**
 * Transport abstraction for ahead HTTP requests, allowing fake-transport testing.
 */
fun interface AheadHttpTransport {
    suspend fun execute(request: AheadHttpRequest): AheadHttpResponse
}

/**
 * Client for ahead HTTP requests. Delegates execution to [AheadHttpTransport] and
 * applies manual redirect handling with cross-origin credential stripping.
 *
 * Redirect handling is manual (followRedirects = false on OkHttpClient) to ensure:
 * - Cross-origin built-in and explicitly classified credential headers are stripped.
 * - A maximum of 10 redirects is enforced to prevent redirect loops.
 * - The final URI is tracked for timeline/epoch alignment.
 * - Each redirect hop's response body is closed before the next request is issued.
 */
class AheadHttpClient(private val transport: AheadHttpTransport) {

    suspend fun request(request: AheadHttpRequest): AheadHttpResponse {
        var currentRequest = request
        var redirects = 0

        while (true) {
            val response = transport.execute(currentRequest)

            if (response.status in 300..399) {
                val location = response.responseHeaders.entries
                    .firstOrNull { (name, _) -> name.equals("Location", ignoreCase = true) }
                    ?.value
                    ?.firstOrNull()

                if (location == null) {
                    return response
                }

                if (redirects >= MAX_REDIRECTS) {
                    response.closeOnIo()
                    throw AheadRedirectPolicy.TooManyRedirectsException(
                        "Exceeded $MAX_REDIRECTS redirects",
                    )
                }

                val targetUri = currentRequest.uri.resolve(location)
                val strippedHeaders = AheadRedirectPolicy.inheritedHeaders(
                    from = currentRequest.uri,
                    to = targetUri,
                    headers = currentRequest.inheritedHeaders,
                    sensitiveHeaderNames = currentRequest.sensitiveHeaderNames,
                )
                // 未读的重定向响应体在 close() 时可能为回收连接而读 socket；
                // 协调器（HLS 播放列表抓取）跑在主线程作用域上，关闭必须切到 IO
                response.closeOnIo()
                redirects++
                currentRequest = currentRequest.copy(
                    uri = targetUri,
                    inheritedHeaders = strippedHeaders,
                )
                continue
            }

            return response
        }
    }

    companion object {
        private const val MAX_REDIRECTS = 10
    }
}

/** 在 IO 线程上关闭响应：close() 可能为回收连接而读 socket，不能在调用方（可能是主线程）上做 */
private suspend fun AheadHttpResponse.closeOnIo() = withContext(Dispatchers.IO) { close() }

/**
 * Redirect policy that strips credential-classified headers when the redirect crosses
 * to a different origin (scheme, normalized host, and effective port). Same-origin
 * redirects retain all headers.
 *
 * Stripped headers (case-insensitive):
 * - Authorization
 * - Cookie
 * - Proxy-Authorization
 */
object AheadRedirectPolicy {

    /** Thrown when the redirect chain exceeds the maximum allowed hops. */
    class TooManyRedirectsException(message: String) : Exception(message)

    private val CREDENTIAL_HEADERS = setOf(
        "authorization",
        "cookie",
        "proxy-authorization",
    )

    fun inheritedHeaders(
        from: java.net.URI,
        to: java.net.URI,
        headers: Map<String, String>,
        sensitiveHeaderNames: Set<String> = emptySet(),
    ): Map<String, String> {
        if (origin(from) == origin(to)) return headers

        val sensitiveNames = CREDENTIAL_HEADERS + sensitiveHeaderNames.map { it.lowercase() }
        return headers.filterKeys { key -> key.lowercase() !in sensitiveNames }
    }

    private fun origin(uri: java.net.URI): Origin {
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
        val port = when {
            uri.port >= 0 -> uri.port
            scheme == "http" -> 80
            scheme == "https" -> 443
            else -> -1
        }
        return Origin(scheme, host, port)
    }

    private data class Origin(
        val scheme: String?,
        val host: String?,
        val port: Int,
    )
}

/**
 * Sanitizes log output for ahead HTTP requests, ensuring query strings are never logged
 * (they may contain tokens, session IDs, or other sensitive data).
 *
 * Output format: `gen=<generation> <scheme>://<host>:<port><path>`
 */
object AheadLogSanitizer {

    private const val MALFORMED_PLACEHOLDER = "gen=<unknown> <malformed-uri>"

    fun describe(generation: SourceGeneration, uri: java.net.URI): String {
        val scheme = uri.scheme ?: ""
        val host = uri.host ?: ""
        val port = uri.port.takeIf { it >= 0 }?.let { ":$it" }.orEmpty()
        val path = uri.path ?: ""
        return "gen=${generation.value} $scheme://$host$port$path"
    }

    /**
     * Parses [rawUri] and sanitizes the result. If [rawUri] is not a valid URI, returns a fixed
     * safe placeholder without echoing the malformed input.
     */
    fun describe(generation: SourceGeneration, rawUri: String): String {
        val parsed = try {
            java.net.URI(rawUri)
        } catch (_: java.net.URISyntaxException) {
            return MALFORMED_PLACEHOLDER
        }
        return describe(generation, parsed)
    }
}
