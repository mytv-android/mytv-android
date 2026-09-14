package top.yogiczy.mytv.core.data.network

import android.net.Uri
import okhttp3.OkHttpClient
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.utils.SP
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

    /**
     * 按代理地址构建客户端；代理格式 http://host:port / socks5://host:port（含带认证的 user:pass@host:port）。
     * 返回 null 表示代理地址无效，调用方回退直连。
     */
    fun proxyClient(proxyUri: String, timeoutMs: Long, base: OkHttpClient.Builder.() -> OkHttpClient.Builder = { this }): OkHttpClient? {
        return try {
            val proxy = parseProxy(proxyUri) ?: return null
            base(OkHttpClient.Builder())
                .proxy(proxy)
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
            java.net.Proxy(proxyType, java.net.InetSocketAddress.createUnresolved(host, port))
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
