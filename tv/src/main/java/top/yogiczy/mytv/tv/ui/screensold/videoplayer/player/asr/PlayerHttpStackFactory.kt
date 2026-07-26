package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import top.yogiczy.mytv.core.data.utils.LruMutableCache
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.DnsUtils
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Configuration for building an HTTP stack that mirrors Media3 player network settings.
 * Extracted from [top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.Media3VideoPlayer.getDataSourceFactory].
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
 * - Proxy (HTTP/SOCKS) with scheme-based type detection and default port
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

        // Proxy configuration: same scheme-based type and port detection as VideoPlayer
        if (!config.proxyUri.isNullOrBlank()) {
            try {
                val originalScheme = Uri.parse(config.proxyUri).scheme?.lowercase()
                val (proxyType, defaultPort) = parseProxyTypeAndPort(originalScheme)
                // Uri.parse cannot extract host/port from non-standard schemes like socks5.
                // Temporarily replace the scheme with http so the URI is parsed as hierarchical.
                val normalizedUri = config.proxyUri.replaceFirst(
                    Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://", RegexOption.IGNORE_CASE), "http://"
                )
                val proxyUri = Uri.parse(normalizedUri)
                val proxyHost = proxyUri.host
                val proxyPort = proxyUri.port.takeIf { it > 0 } ?: defaultPort
                if (proxyHost != null) {
                    builder.proxy(java.net.Proxy(proxyType, java.net.InetSocketAddress.createUnresolved(proxyHost, proxyPort)))
                    val proxyTypeName = if (proxyType == java.net.Proxy.Type.SOCKS) "SOCKS5" else "HTTP"
                    logger.i("应用${proxyTypeName}代理: $proxyHost:$proxyPort")
                } else {
                    // Fallback: try java.net.URI which handles more formats
                    val juri = try { java.net.URI(normalizedUri) } catch (_: Exception) { null }
                    val fallbackHost = juri?.host
                    val fallbackPort = juri?.port?.takeIf { it > 0 } ?: proxyPort
                    if (fallbackHost != null) {
                        builder.proxy(java.net.Proxy(proxyType, java.net.InetSocketAddress.createUnresolved(fallbackHost, fallbackPort)))
                        val proxyTypeName = if (proxyType == java.net.Proxy.Type.SOCKS) "SOCKS5" else "HTTP"
                        logger.i("应用${proxyTypeName}代理: $fallbackHost:$fallbackPort")
                    } else {
                        logger.e("代理地址解析失败: ${config.proxyUri} (normalized=$normalizedUri)")
                    }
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

    private fun parseProxyTypeAndPort(scheme: String?): Pair<java.net.Proxy.Type, Int> {
        return when (scheme?.lowercase()) {
            "socks", "socks5" -> Pair(java.net.Proxy.Type.SOCKS, 1080)
            "socks4" -> Pair(java.net.Proxy.Type.SOCKS, 1080)
            "https" -> Pair(java.net.Proxy.Type.HTTP, 443)
            "http", null -> Pair(java.net.Proxy.Type.HTTP, 80)
            else -> Pair(java.net.Proxy.Type.HTTP, 80)
        }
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
