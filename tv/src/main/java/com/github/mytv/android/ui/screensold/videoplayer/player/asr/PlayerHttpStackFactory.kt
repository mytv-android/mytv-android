package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import com.github.mytv.core.data.network.DownloadProxy
import com.github.mytv.core.data.network.applyProxy
import com.github.mytv.core.data.utils.LruMutableCache
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.DnsUtils
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/**
 * Configuration for building an HTTP stack that mirrors Media3 player network settings.
 * Extracted from [com.github.mytv.android.ui.screensold.videoplayer.player.Media3VideoPlayer.getDataSourceFactory].
 */
data class PlayerHttpRequestConfig(
    val sourceUri: String,
    val inheritedHeaders: Map<String, String>,
    val sensitiveHeaderNames: Set<String>,
    val hosts: Map<String, String>,
    val proxyUri: String?,
    val connectTimeoutMs: Long,
    val readTimeoutMs: Long,
)

/**
 * A shared HTTP stack: an [OkHttpClient] configured with the same DNS/proxy/cookie/timeout
 * rules as the player, plus the inherited request headers and user agent to apply to all
 * requests made through this stack.
 */
data class PlayerHttpStack(
    val client: OkHttpClient,
    val inheritedHeaders: Map<String, String>,
    val sensitiveHeaderNames: Set<String>,
    val userAgent: String?,
)

object PlayerHeaderPolicy {
    data class PreparedHeaders(
        val inheritedHeaders: Map<String, String>,
        val userAgent: String?,
    )

    private val alwaysSensitive = setOf(
        "authorization",
        "cookie",
        "proxy-authorization",
    )
    private val safeHeaders = setOf(
        "user-agent",
        "referer",
        "accept",
        "accept-language",
        "accept-encoding",
        "cache-control",
        "pragma",
        "origin",
        "range",
    )
    private val credentialMarkers = listOf("token", "key", "secret", "auth", "cookie")

    fun prepare(headers: Map<String, String>): PreparedHeaders {
        val userAgent = headers["User-Agent"]
            ?: headers["user-agent"]
            ?: headers.entries
                .firstOrNull { (name, _) -> name.equals("User-Agent", ignoreCase = true) }
                ?.value
        val inheritedHeaders = headers.filterKeys { name ->
            !name.equals("User-Agent", ignoreCase = true)
        }
        return PreparedHeaders(inheritedHeaders, userAgent)
    }

    fun sensitiveHeaderNames(headers: Map<String, String>): Set<String> {
        return headers.keys.mapNotNull { name ->
            val normalized = name.lowercase()
            when {
                normalized in alwaysSensitive -> normalized
                normalized in safeHeaders -> null
                credentialMarkers.any(normalized::contains) -> normalized
                else -> null
            }
        }.toSet()
    }
}

/**
 * Factory that builds [PlayerHttpStack] instances from [PlayerHttpRequestConfig],
 * preserving every network setting previously configured inline in Media3VideoPlayer.
 *
 * Settings mirrored:
 * - Shared connection pool (15 connections, 5 min keep-alive)
 * - Hosts rules via regex-matched DNS override
 * - Custom DNS server fallback
 * - System DNS final fallback
 * - JavaNetCookieJar with CookieManager
 * - Connect/read timeouts from [PlayerHttpRequestConfig]
 * - Proxy (HTTP/SOCKS) via shared [DownloadProxy] parsing, incl. user:pass@ credentials
 */
object PlayerHttpStackFactory {

    private val logger = Logger.create("PlayerHttpStackFactory")

    // Shared connection pool across player and ahead consumers to reuse TCP/TLS connections.
    private val sharedConnectionPool = ConnectionPool(15, 5, TimeUnit.MINUTES)

    // Regex cache to avoid recompilation on every DNS lookup.
    private val regexCache = LruMutableCache<String, Regex>(64)

    fun create(config: PlayerHttpRequestConfig): PlayerHttpStack {
        val dns = Dns { hostname ->
            // 1. Check hosts rules (regex-matched IP override)
            var matchedIps: String? = null
            for ((pattern, ips) in config.hosts) {
                val regex = regexCache.getOrPut(pattern) { Regex(pattern) }
                if (regex.matches(hostname)) {
                    matchedIps = ips
                    logger.i("应用Hosts规则: $hostname -> $pattern -> $ips")
                    break
                }
            }
            if (matchedIps != null) {
                try {
                    val addresses = matchedIps.split(",").map { ip ->
                        InetAddress.getAllByName(ip.trim()).toList()
                    }.flatten()
                    if (addresses.isNotEmpty()) {
                        return@Dns addresses
                    }
                } catch (e: Exception) {
                    logger.e("Hosts规则解析异常: $hostname,", e)
                }
            }
            // 2. Custom DNS server
            val customDns = Configs.videoPlayerDns
            if (!customDns.isNullOrBlank()) {
                try {
                    val cached = DnsUtils.lookupCached(hostname, customDns)
                    if (cached != null && cached.isNotEmpty()) {
                        return@Dns cached
                    }
                    val customAddresses = kotlinx.coroutines.runBlocking {
                        DnsUtils.resolve(hostname, customDns)
                    }
                    if (customAddresses.isNotEmpty()) {
                        logger.i("应用自定义DNS($customDns): $hostname -> $customAddresses")
                        return@Dns customAddresses
                    }
                } catch (e: Exception) {
                    logger.e("自定义DNS解析异常: $hostname", e)
                }
            }
            // 3. System DNS fallback
            return@Dns Dns.SYSTEM.lookup(hostname)
        }

        val builder = OkHttpClient.Builder()
            .connectionPool(sharedConnectionPool)
            .dns(dns)
            .cookieJar(okhttp3.JavaNetCookieJar(java.net.CookieManager()))
            .connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)

        // Proxy configuration: shared parsing with DownloadProxy (scheme/port/auth)
        if (!config.proxyUri.isNullOrBlank()) {
            try {
                val parsed = DownloadProxy.parseProxyDetailed(config.proxyUri)
                if (parsed != null) {
                    builder.applyProxy(parsed)
                    val address = parsed.proxy.address() as java.net.InetSocketAddress
                    val proxyTypeName = if (parsed.proxy.type() == java.net.Proxy.Type.SOCKS) "SOCKS5" else "HTTP"
                    logger.i("应用${proxyTypeName}代理: ${address.hostName}:${address.port}")
                } else {
                    logger.e("代理地址解析失败: ${config.proxyUri}")
                }
            } catch (e: Exception) {
                logger.e("代理地址设置失败: ${config.proxyUri}", e)
            }
        }

        val client = builder.build()

        val preparedHeaders = PlayerHeaderPolicy.prepare(config.inheritedHeaders)

        return PlayerHttpStack(
            client = client,
            inheritedHeaders = preparedHeaders.inheritedHeaders,
            sensitiveHeaderNames = config.sensitiveHeaderNames,
            userAgent = preparedHeaders.userAgent,
        )
    }
}

/**
 * Builds a [DefaultDataSource.Factory] from a [PlayerHttpStack] so that the
 * [Media3AudioSidecar] shares the same OkHttpClient (DNS / proxy / cookie / timeout),
 * inherited headers, and user agent as the visible player.
 */
@UnstableApi
fun createSidecarDataSourceFactory(
    context: Context,
    stack: PlayerHttpStack,
): DefaultDataSource.Factory {
    val okHttpFactory = OkHttpDataSource.Factory(stack.client).apply {
        setUserAgent(stack.userAgent ?: "")
        setDefaultRequestProperties(stack.inheritedHeaders)
    }
    return DefaultDataSource.Factory(context, okHttpFactory)
}

/**
 * 领先识别用的 HTTP 客户端，与可见播放器共用 [PlayerHttpStack]（DNS / 代理 / Cookie / 超时 / 继承请求头）。
 * 重定向交给 [AheadHttpClient] 手动处理（跨源时剥离凭据），这里关掉 OkHttp 的自动跟随。
 */
fun createPlayerAheadHttpClient(stack: PlayerHttpStack): AheadHttpClient = AheadHttpClient(
    AheadHttpTransport { request ->
        val builder = Request.Builder().url(request.uri.toString())
        stack.userAgent?.let { builder.header("User-Agent", it) }
        request.inheritedHeaders.forEach { (name, value) -> builder.header(name, value) }
        request.range?.let { range ->
            builder.header("Range", "bytes=${range.offset}-${range.offset + range.length - 1L}")
        }
        stack.client.newBuilder().followRedirects(false).build().newCall(builder.build()).awaitAheadResponse()
    },
)

@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun Call.awaitAheadResponse(): AheadHttpResponse = suspendCancellableCoroutine { continuation ->
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) {
            // 只能调 cancel()：close() 会对未读完的响应体做阻塞 socket 读来回收连接，
            // 而 onCancellation 在取消方的线程上同步执行，主线程取消即抛
            // NetworkOnMainThreadException 导致崩溃。
            continuation.resume(PlayerAheadResponse(call, response), onCancellation = { _, value, _ -> value.cancel() })
        }
    })
    continuation.invokeOnCancellation { cancel() }
}

private class PlayerAheadResponse(private val call: Call, private val response: Response) : AheadHttpResponse {
    override val status get() = response.code
    override val finalUri get() = URI(response.request.url.toString())
    override val responseHeaders get() = response.headers.toMultimap()
    override val byteStream get() = checkNotNull(response.body).byteStream()
    override fun cancel() = call.cancel()
    override fun close() = response.close()
}
