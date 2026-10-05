package top.yogiczy.mytv.core.data.network

import android.net.Uri
import okhttp3.Credentials
import okhttp3.OkHttpClient
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.utils.SP
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 订阅源/数据下载的代理解析，与播放器 resolveEffectiveProxy 优先级一致：
 * 代理规则列表（VIDEO_PLAYER_PROXY_RULE_LIST）> 订阅源代理（IptvSource.httpProxy）> 全局代理（VIDEO_PLAYER_PROXY）。
 */
object DownloadProxy {

    private val logger = Logger.create("DownloadProxy")

    @kotlinx.serialization.Serializable
    data class ProxyRule(val pattern: String, val proxy: String)

    data class Resolved(val proxyUri: String?, val matchedBy: String)

    fun resolve(url: String, sourceProxy: String? = null): Resolved {
        // 1. 代理规则列表正则匹配
        val ruleListJson = SP.getString("VIDEO_PLAYER_PROXY_RULE_LIST", "")
        if (ruleListJson.isNotBlank()) {
            runCatching {
                val list = GlobalsJsonProxyRuleList.decode(ruleListJson)
                for (rule in list) {
                    runCatching {
                        if (Regex(rule.pattern).containsMatchIn(url)) {
                            if (rule.proxy.isNotBlank()) {
                                return Resolved(rule.proxy, "proxy rule")
                            }
                        }
                    }
                }
            }.onFailure { logger.e("代理规则列表解析失败", it) }
        }

        // 2. 订阅源代理
        if (!sourceProxy.isNullOrBlank()) {
            return Resolved(sourceProxy, "iptv source")
        }

        // 3. 全局代理
        val globalProxy = SP.getString("VIDEO_PLAYER_PROXY", "")
        if (globalProxy.isNotBlank()) {
            return Resolved(globalProxy, "global")
        }

        return Resolved(null, "none")
    }

    /** 解析结果：代理对象及可选的认证信息（user:pass@host:port）。 */
    data class ParsedProxy(
        val proxy: java.net.Proxy,
        val username: String? = null,
        val password: String? = null,
    )

    /**
     * 按代理地址构建客户端；代理格式 http://host:port / socks5://host:port（含带认证的 user:pass@host:port）。
     * 返回 null 表示代理地址无效，调用方回退直连。
     */
    fun proxyClient(proxyUri: String, timeoutMs: Long, base: OkHttpClient.Builder.() -> OkHttpClient.Builder = { this }): OkHttpClient? {
        return try {
            val parsed = parseProxyDetailed(proxyUri) ?: return null
            base(OkHttpClient.Builder())
                .applyProxy(parsed)
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } catch (e: Exception) {
            logger.e("代理客户端构建失败: $proxyUri", e)
            null
        }
    }

    /** 解析代理地址为 java.net.Proxy，失败返回 null。 */
    fun parseProxy(proxyUri: String): java.net.Proxy? {
        return parseProxyDetailed(proxyUri)?.proxy
    }

    /**
     * 注册代理凭据供全局 Authenticator 应答，供 HttpURLConnection 等其它网络栈复用
     * （HTTP 代理的 407 与 SOCKS5 的 RFC 1929 认证查同一注册表，无凭据时为空操作）。
     */
    fun registerProxyAuth(parsed: ParsedProxy) {
        ProxyAuthRegistry.register(parsed)
    }

    /**
     * 解析代理地址（含 user:pass@ 认证信息），失败返回 null。
     * 认证信息由 [applyProxy] 应用：HTTP 代理走 Proxy-Authorization，
     * SOCKS5 依赖 libcore SocksSocketImpl 通过全局 Authenticator 做 RFC 1929 用户名密码认证。
     */
    fun parseProxyDetailed(proxyUri: String): ParsedProxy? {
        return try {
            val originalScheme = Uri.parse(proxyUri).scheme?.lowercase()
            val (proxyType, defaultPort) = when (originalScheme) {
                "socks", "socks5", "socks4" -> java.net.Proxy.Type.SOCKS to 1080
                "https" -> java.net.Proxy.Type.HTTP to 443
                else -> java.net.Proxy.Type.HTTP to 80
            }
            // Uri.parse 无法从 socks5 等非标准 scheme 提取 host，统一替换为 http 再解析
            val normalizedUri = proxyUri.replaceFirst(
                Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://", RegexOption.IGNORE_CASE), "http://"
            )
            val parsed = Uri.parse(normalizedUri)
            val host = parsed.host
                ?: runCatching { java.net.URI(normalizedUri).host }.getOrNull()
            host ?: return null
            val port = parsed.port.takeIf { it > 0 }
                ?: runCatching { java.net.URI(normalizedUri).port }.getOrNull()?.takeIf { it > 0 }
                ?: defaultPort
            val userInfo = parsed.userInfo
                ?: runCatching { java.net.URI(normalizedUri).userInfo }.getOrNull()
            val (username, password) = userInfo?.split(":", limit = 2)
                ?.let { it.getOrNull(0) to it.getOrNull(1) } ?: (null to null)
            ParsedProxy(
                proxy = java.net.Proxy(proxyType, java.net.InetSocketAddress.createUnresolved(host, port)),
                username = username,
                password = password,
            )
        } catch (e: Exception) {
            logger.e("代理地址解析失败: $proxyUri", e)
            null
        }
    }

    private object GlobalsJsonProxyRuleList {
        private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        @kotlinx.serialization.Serializable
        data class RuleList(val list: List<ProxyRule> = emptyList())

        fun decode(text: String): List<ProxyRule> =
            json.decodeFromString<RuleList>(text).list
    }
}

/** 为客户端应用代理及认证信息（无认证时等价于仅设置代理）。 */
fun OkHttpClient.Builder.applyProxy(parsed: DownloadProxy.ParsedProxy): OkHttpClient.Builder {
    proxy(parsed.proxy)
    val username = parsed.username ?: return this
    val password = parsed.password ?: ""
    if (parsed.proxy.type() == java.net.Proxy.Type.HTTP) {
        val headerValue = Credentials.basic(username, password)
        proxyAuthenticator { _, response ->
            response.request.newBuilder()
                .header("Proxy-Authorization", headerValue)
                .build()
        }
    } else {
        ProxyAuthRegistry.register(parsed)
    }
    return this
}

/**
 * 代理用户名密码认证注册表。OkHttp 的 SOCKS 代理走 libcore SocksSocketImpl，
 * HttpURLConnection 的代理认证同样只认全局 java.net.Authenticator，
 * 因此按 host:port 注册凭据后安装一次性转发器。
 */
private object ProxyAuthRegistry {
    private val credentials = ConcurrentHashMap<String, PasswordAuthentication>()
    @Volatile
    private var installed = false

    fun register(parsed: DownloadProxy.ParsedProxy) {
        val username = parsed.username ?: return
        val address = parsed.proxy.address() as? InetSocketAddress ?: return
        credentials["${address.hostName}:${address.port}"] =
            PasswordAuthentication(username, parsed.password?.toCharArray() ?: CharArray(0))
        if (!installed) {
            installed = true
            Authenticator.setDefault(object : Authenticator() {
                override fun getPasswordAuthentication(): PasswordAuthentication? {
                    return credentials["${requestingHost}:${requestingPort}"]
                }
            })
        }
    }
}
