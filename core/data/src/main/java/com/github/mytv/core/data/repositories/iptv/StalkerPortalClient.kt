package com.github.mytv.core.data.repositories.iptv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.network.HttpException
import com.github.mytv.core.data.network.request
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * 已建立的 Stalker / Ministra 门户会话
 */
data class StalkerSession(
    /** 实际可用的 API 端点，如 http://host:port/server/load.php */
    val endpoint: String,
    /** 规范化后的 MAC（大写、冒号分隔） */
    val mac: String,
    /** Bearer token；免认证门户为空 */
    val token: String,
    /** 免认证门户（token 为空） */
    val simple: Boolean,
)

data class StalkerPlaybackResult(
    val url: String,
    val token: String,
)

/**
 * Stalker / Ministra (STB) 门户客户端。
 *
 * 协议要点对齐 IPTVnator：
 * - `portal.php` 只是转售面板别名，官方 Ministra 的端点在 `server/load.php`，
 *   因此按 `portal.php` → `server/load.php` → `stalker_portal/server/load.php` 探测；
 * - 认证失败是 HTTP 200 + 纯文本（`Authorization failed.` 等），不是 401/403；
 * - 握手 token 幂等且无 TTL，`get_profile` 才真正建立会话；
 * - `get_profile` status=2 表示需要账号密码，走 `do_auth` 后带 `auth_second_step=1` 重试；
 * - 频道列表优先 `get_all_channels`，不可用时回退分页 `get_ordered_list`；
 * - `create_link` 返回的 `cmd` 形如 `<solution> <url>`，只按第一个空格剥离方案前缀。
 */
class StalkerPortalClient(
    private val portalUrl: String,
    macAddress: String?,
    private val userName: String? = null,
    private val password: String? = null,
    private val proxyUri: String? = null,
    initialSession: StalkerSession? = null,
) {
    private val log = Logger.create("StalkerPortalClient")
    private val mac = normalizeMac(macAddress) ?: macAddress?.trim().orEmpty()

    @Volatile
    private var session: StalkerSession? = initialSession

    /** 当前会话（重新认证后 token 可能已更新） */
    val currentSession: StalkerSession?
        get() = session

    constructor(source: IptvSource, proxyUri: String?) : this(
        portalUrl = source.url,
        macAddress = source.mac,
        userName = source.userName,
        password = source.password,
        proxyUri = proxyUri,
    )

    suspend fun connect(): StalkerSession {
        session?.let { return it }
        val key = "$portalUrl|$mac"
        val lock = sessionLocks.getOrPut(key) { Mutex() }
        return lock.withLock {
            session ?: discover().also { session = it }
        }
    }

    suspend fun getGenres(): String =
        requestWithAuth { mapOf("type" to "itv", "action" to "get_genres") }

    /** 仅取 get_all_channels；EPG 元数据等场景不需要分页回退 */
    suspend fun getAllChannels(): String =
        requestWithAuth { mapOf("type" to "itv", "action" to "get_all_channels") }

    suspend fun getChannels(): String {
        val body = getAllChannels()
        if (channelItems(body).isNotEmpty()) return body
        log.d("get_all_channels 无数据，回退 get_ordered_list 分页抓取")
        crawlOrderedChannels()?.let { return it }
        if (parseJsonObject(body) == null) {
            throw HttpException("Stalker Portal 返回了无法解析的数据", null)
        }
        return body
    }

    /** 门户内置 EPG：一次取 period 小时内的所有频道节目 */
    suspend fun getEpgInfo(periodHours: Int = 168): String =
        requestWithAuth {
            mapOf(
                "type" to "itv",
                "action" to "get_epg_info",
                "period" to periodHours.toString(),
            )
        }

    /**
     * 解析播放地址。失败时抛 [HttpException]，由播放端决定回退策略。
     */
    suspend fun createLink(cmd: String, streamId: String): StalkerPlaybackResult {
        val active = connect()
        val params: () -> Map<String, String> = {
            mapOf(
                "type" to "itv",
                "action" to "create_link",
                "cmd" to cmd,
                "disable_ad" to "0",
                "download" to "0",
            )
        }
        var current = active
        var body = rawRequest(current.endpoint, current.token.takeIf { it.isNotBlank() }, params())
        if (isAuthFailureBody(body)) {
            current = authenticate(current.endpoint)
            session = current
            body = rawRequest(current.endpoint, current.token.takeIf { it.isNotBlank() }, params())
        }
        if (isAuthFailureBody(body)) throw HttpException("Stalker Portal 认证失败", null)

        val js = parseJsonObject(body)?.get("js") as? JsonObject
        (js?.get("error") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
            throw HttpException("Stalker Portal：$it", null)
        }
        val responseCmd = (js?.get("cmd") as? JsonPrimitive)?.contentOrNull.orEmpty()
        val url = resolvePlaybackUrl(current.endpoint, cmd, responseCmd, current.mac, streamId)
        if (url.isBlank()) throw HttpException("Stalker Portal 未返回播放地址", null)
        return StalkerPlaybackResult(url, current.token)
    }

    // ---------------------------------------------------------------- 发现与认证

    private suspend fun discover(): StalkerSession {
        val candidates = buildEndpointCandidates(portalUrl)
        if (candidates.isEmpty()) throw HttpException("Stalker Portal 地址无效", null)

        var lastError: Exception? = null
        for (endpoint in candidates) {
            try {
                val genres = rawRequest(endpoint, null, mapOf("type" to "itv", "action" to "get_genres"))
                if (isAuthFailureBody(genres)) return authenticate(endpoint)
                if (hasStalkerData(genres)) {
                    log.d("Stalker Portal 免认证端点：$endpoint")
                    return StalkerSession(endpoint, mac, "", simple = true)
                }
                // 部分完整门户在未认证时返回空 js 而非明文认证失败，握手确认
                try {
                    return authenticate(endpoint)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    lastError = ex
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                lastError = ex
            }
        }
        throw HttpException(
            "Stalker Portal 连接失败" +
                (lastError?.message?.takeIf { it.isNotBlank() }?.let { "：$it" } ?: ""),
            lastError,
        )
    }

    private suspend fun authenticate(endpoint: String): StalkerSession {
        val handshake = rawRequest(
            endpoint,
            null,
            mapOf(
                "type" to "stb",
                "action" to "handshake",
                "prehash" to sha1Upper(mac),
                "token" to "",
            ),
        )
        if (isAuthFailureBody(handshake)) throw HttpException("Stalker Portal 握手被拒绝", null)

        val handshakeJs = parseJsonObject(handshake)?.get("js") as? JsonObject
        val token = (handshakeJs?.get("token") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (token.isEmpty()) throw HttpException("Stalker Portal 握手失败", null)
        val random = (handshakeJs?.get("random") as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: randomHex()

        var profile = getProfile(endpoint, token, random, authSecondStep = false)
        if (profile.status == 2) {
            val login = userName?.trim().orEmpty()
            val pass = password.orEmpty()
            if (login.isEmpty() || pass.isEmpty()) {
                throw HttpException("Stalker Portal 需要用户名和密码", null)
            }
            val authBody = rawRequest(
                endpoint,
                token,
                mapOf(
                    "type" to "stb",
                    "action" to "do_auth",
                    "login" to login,
                    "password" to pass,
                ),
            )
            if (isAuthFailureBody(authBody)) throw HttpException("Stalker Portal 认证失败", null)
            val authResult = parseJsonObject(authBody)?.get("js") as? JsonPrimitive
            val accepted = authResult?.booleanOrNull == true ||
                authResult?.contentOrNull?.trim() == "1"
            if (!accepted) throw HttpException("Stalker Portal 用户名或密码错误", null)
            profile = getProfile(endpoint, token, random, authSecondStep = true)
        }
        if (profile.status == 2) throw HttpException("Stalker Portal 用户名或密码错误", null)
        if (profile.status == 1 || profile.message != null) {
            throw HttpException("Stalker Portal 拒绝登录：${profile.message ?: "账号被禁用"}", null)
        }
        log.d("Stalker Portal 认证成功：$endpoint")
        return StalkerSession(endpoint, mac, token, simple = false)
    }

    private data class StalkerProfile(val status: Int?, val message: String?)

    private suspend fun getProfile(
        endpoint: String,
        token: String,
        random: String,
        authSecondStep: Boolean,
    ): StalkerProfile {
        val metrics = buildString {
            append("{\"mac\":\"").append(mac)
                .append("\",\"model\":\"MAG250\",\"type\":\"STB\",\"random\":\"")
                .append(random).append("\"}")
        }
        val params = mapOf(
            "type" to "stb",
            "action" to "get_profile",
            "ver" to PROFILE_VER,
            "stb_type" to "MAG250",
            "hw_version" to "1.7-BD-00",
            "image_version" to "218",
            "client_type" to "STB",
            "num_banks" to "2",
            "video_out" to "hdmi",
            "hd" to "1",
            "not_valid_token" to "0",
            "auth_second_step" to if (authSecondStep) "1" else "0",
            "metrics" to metrics,
        )
        val body = rawRequest(endpoint, token, params)
        if (isAuthFailureBody(body)) throw HttpException("Stalker Portal 认证失败", null)

        val js = parseJsonObject(body)?.get("js") as? JsonObject
        val status = (js?.get("status") as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()
        val message = combineMessages(
            (js?.get("msg") as? JsonPrimitive)?.contentOrNull,
            (js?.get("block_msg") as? JsonPrimitive)?.contentOrNull,
        )
        return StalkerProfile(status, message)
    }

    private suspend fun requestWithAuth(params: () -> Map<String, String>): String {
        val current = connect()
        var body = rawRequest(current.endpoint, current.token.takeIf { it.isNotBlank() }, params())
        if (isAuthFailureBody(body)) {
            val refreshed = authenticate(current.endpoint)
            session = refreshed
            body = rawRequest(refreshed.endpoint, refreshed.token.takeIf { it.isNotBlank() }, params())
        }
        if (isAuthFailureBody(body)) throw HttpException("Stalker Portal 认证失败", null)
        return body
    }

    // ---------------------------------------------------------------- 频道抓取

    private suspend fun crawlOrderedChannels(): String? = coroutineScope {
        val first = requestWithAuth { orderedParams(1) }
        val firstItems = channelItems(first)
        if (firstItems.isEmpty()) return@coroutineScope null

        val totalItems = jsonInt(first, "total_items")?.coerceIn(1, MAX_CHANNELS) ?: firstItems.size
        val pageSize = jsonInt(first, "max_page_items")?.takeIf { it > 0 }
            ?: firstItems.size.coerceAtLeast(1)
        val totalPages = ((totalItems + pageSize - 1) / pageSize).coerceAtLeast(1)

        val collected = mutableListOf<JsonElement>()
        val seen = mutableSetOf<String>()
        addUniqueItems(firstItems, collected, seen)

        var page = 2
        while (page <= totalPages && collected.size < totalItems) {
            val batch = (page until minOf(page + CRAWL_CONCURRENCY, totalPages + 1)).toList()
            val results = batch.map { pageNumber ->
                async {
                    try {
                        requestWithAuth { orderedParams(pageNumber) }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        null
                    }
                }
            }.awaitAll()

            var reachedEnd = false
            for (body in results) {
                if (body == null) {
                    reachedEnd = true
                    break
                }
                val items = channelItems(body)
                if (items.isEmpty() || addUniqueItems(items, collected, seen) == 0) {
                    reachedEnd = true
                    break
                }
            }
            if (reachedEnd) break
            page += CRAWL_CONCURRENCY
        }

        buildString {
            append("{\"js\":{\"data\":[")
            collected.forEachIndexed { index, element ->
                if (index > 0) append(',')
                append(element.toString())
            }
            append("]}}")
        }
    }

    private fun orderedParams(page: Int) = mapOf(
        "type" to "itv",
        "action" to "get_ordered_list",
        "category" to "*",
        "genre" to "*",
        "sortby" to "number",
        "p" to page.toString(),
    )

    private fun channelItems(body: String): List<JsonElement> {
        val js = parseJsonObject(body)?.get("js") ?: return emptyList()
        val array = when (js) {
            is JsonArray -> js
            is JsonObject -> js["data"] as? JsonArray
            else -> null
        } ?: return emptyList()
        return array.toList()
    }

    private fun addUniqueItems(
        items: List<JsonElement>,
        target: MutableList<JsonElement>,
        seen: MutableSet<String>,
    ): Int {
        var added = 0
        for (item in items) {
            val obj = item as? JsonObject ?: continue
            val id = firstNonBlank(
                (obj["id"] as? JsonPrimitive)?.contentOrNull,
                (obj["stream_id"] as? JsonPrimitive)?.contentOrNull,
            )
            val key = id ?: item.toString()
            if (seen.add(key)) {
                target += item
                added++
            }
        }
        return added
    }

    private fun jsonInt(body: String, key: String): Int? {
        val js = parseJsonObject(body)?.get("js") as? JsonObject ?: return null
        return (js[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()
    }

    // ---------------------------------------------------------------- HTTP

    private suspend fun rawRequest(
        endpoint: String,
        token: String?,
        params: Map<String, String>,
    ): String {
        val url = buildRequestUrl(endpoint, params)
        return url.request(
            Globals.context,
            { builder ->
                builder.addHeader("Cookie", buildCookie(mac))
                builder.addHeader("User-Agent", MAG_USER_AGENT)
                builder.addHeader("X-User-Agent", MAG_X_USER_AGENT)
                builder.addHeader("Accept", "*/*")
                builder.addHeader("Accept-Language", "en-US,en;q=0.9")
                builder.addHeader("Connection", "keep-alive")
                token?.takeIf { it.isNotBlank() }
                    ?.let { builder.addHeader("Authorization", "Bearer $it") }
                builder
            },
            proxyUri,
        ) { body -> readBodyText(body, url) } ?: ""
    }

    companion object {
        const val MAG_USER_AGENT =
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG250"
        const val MAG_X_USER_AGENT = "Model: MAG250; Link: WiFi"

        private const val MAX_CHANNELS = 30_000
        private const val CRAWL_CONCURRENCY = 4

        private const val PROFILE_VER =
            "ImageDescription: 0.2.18-r14-pub-250; ImageDate: Fri Jan 15 15:20:44 EET 2016; " +
                "PORTAL version: 5.6.0; API Version: JS API version: 328; " +
                "STB API version: 134; Player Engine version: 0x566"

        private val AUTH_FAILURE_PHRASES = listOf(
            "Authorization failed.",
            "Access denied.",
            "Unauthorized request.",
        )
        private val AUTH_FAILURE_ENVELOPE = Regex(
            "\"error\"\\s*:\\s*\"(authorization failed|access denied|unauthorized)",
            RegexOption.IGNORE_CASE,
        )
        private val HEX = "0123456789ABCDEF".toCharArray()

        private val sessionLocks = ConcurrentHashMap<String, Mutex>()

        /** 规范化 MAC：去分隔符、补齐冒号、转大写 */
        fun normalizeMac(raw: String?): String? {
            val compact = raw?.trim()
                ?.replace(":", "")?.replace("-", "")?.replace(" ", "")
                .orEmpty()
            if (compact.length != 12) return null
            if (!compact.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            return compact.chunked(2).joinToString(":").uppercase()
        }

        /**
         * 由用户粘贴的地址推导候选 API 端点。
         * 显式 `.php` 端点优先，其后依次为 portal.php / server/load.php /
         * stalker_portal/server/load.php。
         */
        fun buildEndpointCandidates(rawUrl: String): List<String> {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return emptyList()
            val withScheme = if (
                trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)
            ) trimmed else "http://$trimmed"

            val uri = runCatching { URI(withScheme) }.getOrNull() ?: return emptyList()
            val scheme = uri.scheme ?: return emptyList()
            val authority = uri.rawAuthority ?: return emptyList()
            val origin = "$scheme://$authority"
            val path = uri.rawPath.orEmpty().trimEnd('/')
                // 浏览器里复制的门户首页地址：.../c/index.html
                .replace(Regex("/index\\.html?$", RegexOption.IGNORE_CASE), "")
                .trimEnd('/')

            val candidates = mutableListOf<String>()
            fun add(candidatePath: String) {
                val url = origin + candidatePath
                if (url !in candidates) candidates += url
            }

            if (path.endsWith(".php", true)) add(path)

            val base = if (path.endsWith(".php", true)) {
                path
                    .replace(Regex("/portal\\.php$", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("/server/load\\.php$", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("/[^/]*\\.php$", RegexOption.IGNORE_CASE), "")
            } else {
                path.replace(Regex("/c$", RegexOption.IGNORE_CASE), "")
            }

            add("$base/portal.php")
            add("$base/server/load.php")
            if (!Regex("/stalker_portal(/|$)", RegexOption.IGNORE_CASE).containsMatchIn(base)) {
                add("$base/stalker_portal/server/load.php")
            }
            return candidates
        }

        /** 剥离 `ffmpeg` / `ffrt3` / `auto` 等方案前缀，只按第一个空格切分 */
        fun normalizePlaybackCommand(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            val splitAt = trimmed.indexOf(' ')
            if (splitAt > 0) {
                val candidate = trimmed.substring(splitAt + 1).trim()
                if (candidate.startsWith("http://", true) ||
                    candidate.startsWith("https://", true) ||
                    candidate.startsWith("/") ||
                    candidate.startsWith("?")
                ) {
                    return candidate
                }
            }
            return trimmed
        }

        /** 已解析出的 API 端点（…/portal.php、…/server/load.php） */
        fun isApiEndpoint(value: String): Boolean =
            runCatching { URI(value).rawPath.orEmpty() }.getOrDefault("")
                .endsWith(".php", ignoreCase = true)

        fun isPlayableHttpUrl(value: String): Boolean {
            if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) return false
            val uri = runCatching { URI(value) }.getOrNull() ?: return false
            return !uri.host.isNullOrBlank()
        }

        fun isPortalLocalHost(hostOrUrl: String): Boolean {
            val host = runCatching {
                if (hostOrUrl.contains("://")) URI(hostOrUrl).host else hostOrUrl
            }.getOrNull()?.lowercase()?.trimEnd('.')?.removeSurrounding("[", "]") ?: return false
            return host == "localhost" ||
                host == "localhost.localdomain" ||
                host == "0.0.0.0" ||
                host == "::1" ||
                host == "::" ||
                host.endsWith(".localhost") ||
                Regex("^127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$").matches(host)
        }

        fun isAuthFailureBody(body: String?): Boolean {
            val text = body?.trim().orEmpty()
            if (text.isEmpty()) return false
            if (text.length < 512 && AUTH_FAILURE_PHRASES.any { text.contains(it, ignoreCase = true) }) {
                return true
            }
            return AUTH_FAILURE_ENVELOPE.containsMatchIn(text)
        }

        fun buildCookie(mac: String): String {
            val parts = mutableListOf("mac=$mac", "stb_lang=en_US@rg=dezzzz")
            timezoneId?.let { parts += "timezone=$it" }
            return parts.joinToString("; ")
        }

        /** 相对台标补全为门户 origin 下的绝对地址 */
        fun resolveLogo(endpoint: String, logo: String?): String? {
            val value = logo?.trim().orEmpty()
            if (value.isEmpty()) return logo
            if (value.startsWith("http://", true) || value.startsWith("https://", true)) return value
            val origin = portalOrigin(endpoint) ?: return logo
            return if (value.startsWith("/")) "$origin$value" else "$origin/$value"
        }

        fun portalOrigin(endpoint: String): String? {
            val uri = runCatching { URI(endpoint) }.getOrNull() ?: return null
            val scheme = uri.scheme ?: return null
            val authority = uri.rawAuthority ?: return null
            return "$scheme://$authority"
        }

        /**
         * create_link 返回值解析：
         * - 完整 HTTP 地址直接使用；
         * - `localhost` 是 MAG 本机代理占位，替换为门户主机；
         * - 相对路径按门户安装目录解析；
         * - play_token 形态（部分面板返回 `http://localhost/ch/..._?play_token=`）
         *   回退为 `/play/live.php` 直链。
         */
        fun resolvePlaybackUrl(
            endpoint: String,
            originalCmd: String,
            responseCmd: String,
            mac: String,
            streamId: String,
        ): String {
            val url = normalizePlaybackCommand(responseCmd)
            if (url.isEmpty()) return ""

            val endpointUri = runCatching { URI(endpoint) }.getOrNull()
            val origin = endpointUri?.let { "${it.scheme}://${it.rawAuthority}" }.orEmpty()

            if (url.contains("play_token=")) {
                val playToken = url.substringAfter("play_token=")
                    .substringBefore('&').substringBefore('#')
                val resolved = when {
                    isPlayableHttpUrl(url) && !isPortalLocalHost(url) -> url
                    url.startsWith("/") && origin.isNotEmpty() -> "$origin$url"
                    else -> ""
                }
                if (resolved.isNotEmpty()) return resolved
                if (origin.isNotEmpty() && mac.isNotBlank()) {
                    return "$origin/play/live.php?mac=$mac&stream=$streamId&extension=ts&play_token=$playToken"
                }
            }

            if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                return replacePortalLocalHost(url, endpointUri)
            }
            if (origin.isEmpty()) return url

            val basePath = portalBasePath(endpointUri)
            return when {
                url.startsWith("?") -> {
                    val normalizedOriginal = normalizePlaybackCommand(originalCmd)
                    if (isPlayableHttpUrl(normalizedOriginal)) {
                        normalizedOriginal + url
                    } else {
                        "$origin$basePath$normalizedOriginal$url"
                    }
                }
                url.startsWith("/") -> "$origin$basePath$url"
                // 非 HTTP 伪协议（ffrt4:// 等）原样交给播放端
                url.contains("://") -> url
                else -> "$origin$basePath/$url"
            }
        }

        private fun replacePortalLocalHost(url: String, endpointUri: URI?): String {
            if (endpointUri == null) return url
            val uri = runCatching { URI(url) }.getOrNull() ?: return url
            val host = uri.host ?: return url
            if (!isPortalLocalHost(host)) return url
            val scheme = endpointUri.scheme ?: uri.scheme ?: "http"
            val authority = endpointUri.rawAuthority ?: return url
            val path = uri.rawPath.orEmpty()
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            return "$scheme://$authority$path$query"
        }

        private fun portalBasePath(endpointUri: URI?): String {
            val path = endpointUri?.rawPath.orEmpty().trimEnd('/')
            if (path.isEmpty()) return ""
            val apiSuffix = Regex(
                "/(?:portal\\.php|server/load\\.php|[^/]*\\.php)$",
                RegexOption.IGNORE_CASE,
            )
            if (apiSuffix.containsMatchIn(path)) return path.replace(apiSuffix, "")
            val parts = path.split('/')
            val index = parts.indexOfFirst {
                it.equals("stalker_portal", true) || it == "c" || it.equals("portal", true)
            }
            return if (index >= 0) parts.take(index + 1).joinToString("/") else ""
        }

        private fun buildRequestUrl(endpoint: String, params: Map<String, String>): String {
            val hasJsHttpRequest = params.keys.any { it.equals("JsHttpRequest", true) }
            val query = buildString {
                params.forEach { (key, value) ->
                    if (isNotEmpty()) append('&')
                    append(key).append('=')
                    append(
                        if (key == "cmd") encodeCmdValue(value)
                        else URLEncoder.encode(value, "UTF-8")
                    )
                }
                if (!hasJsHttpRequest) {
                    if (isNotEmpty()) append('&')
                    append("JsHttpRequest=1-xml")
                }
            }
            return if (endpoint.contains('?')) "$endpoint&$query" else "$endpoint?$query"
        }

        /**
         * 真实 MAG 发送未编码的 cmd；PHP 只解码一次。预编码的 `%3A` 必须原样
         * 通过，同时仍要转义 `&`/`#`/`;`，避免门户注入额外查询参数。
         */
        private fun encodeCmdValue(value: String): String = buildString {
            for (char in value) {
                if (char.isSafeCmdChar()) {
                    append(char)
                } else {
                    for (byte in char.toString().toByteArray(Charsets.UTF_8)) {
                        val code = byte.toInt() and 0xFF
                        append('%')
                        append(HEX[code shr 4])
                        append(HEX[code and 0x0F])
                    }
                }
            }
        }

        private fun Char.isSafeCmdChar(): Boolean =
            this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9' ||
                this in "-_.~!*()/:?@$,+=[]%"

        private val timezoneId: String? by lazy {
            val id = TimeZone.getDefault().id
            if (id in TimeZone.getAvailableIDs()) id else null
        }

        private fun hasStalkerData(body: String): Boolean {
            val js = parseJsonObject(body)?.get("js") ?: return false
            return when (js) {
                is JsonArray -> true
                is JsonObject -> js["data"] is JsonArray
                else -> false
            }
        }

        private fun parseJsonObject(body: String): JsonObject? =
            runCatching { Globals.json.parseToJsonElement(body).jsonObject }.getOrNull()

        private fun combineMessages(msg: String?, blockMsg: String?): String? {
            val parts = listOfNotNull(msg, blockMsg)
                .map {
                    it.replace(Regex("<[^>]*>"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                }
                .filter { it.isNotEmpty() }
                .distinct()
            return parts.takeIf { it.isNotEmpty() }?.joinToString(" — ")
        }

        private fun sha1Upper(value: String): String =
            MessageDigest.getInstance("SHA-1")
                .digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02X".format(it.toInt() and 0xFF) }

        private fun randomHex(): String {
            val bytes = ByteArray(20)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }

        private fun firstNonBlank(vararg values: String?): String? =
            values.firstOrNull { !it.isNullOrBlank() }
    }
}

/**
 * 播放端使用的 Stalker 辅助入口：不依赖订阅源对象，只使用线路里持久化的
 * 端点 / MAC / token。
 */
object StalkerPlayback {
    suspend fun resolveLink(
        endpoint: String,
        mac: String,
        token: String,
        cmd: String,
        streamId: String,
        proxyUri: String? = null,
    ): StalkerPlaybackResult {
        val normalizedMac = StalkerPortalClient.normalizeMac(mac) ?: mac.trim()
        // 旧缓存里可能存的是门户首页地址而不是 API 端点：此时交给发现流程重新探测
        val initialSession = if (StalkerPortalClient.isApiEndpoint(endpoint)) {
            StalkerSession(
                endpoint = endpoint,
                mac = normalizedMac,
                token = token,
                simple = token.isBlank(),
            )
        } else {
            null
        }
        val client = StalkerPortalClient(
            portalUrl = endpoint,
            macAddress = normalizedMac,
            proxyUri = proxyUri,
            initialSession = initialSession,
        )
        return client.createLink(cmd, streamId)
    }

    fun streamHeaders(
        endpoint: String,
        mac: String,
        token: String,
        userAgent: String?,
    ): Map<String, String> {
        val normalizedMac = StalkerPortalClient.normalizeMac(mac) ?: mac.trim()
        val headers = linkedMapOf(
            "Cookie" to StalkerPortalClient.buildCookie(normalizedMac),
            "User-Agent" to (
                userAgent?.takeIf { it.isNotBlank() }
                    ?: StalkerPortalClient.MAG_USER_AGENT
                ),
            "X-User-Agent" to StalkerPortalClient.MAG_X_USER_AGENT,
        )
        if (token.isNotBlank()) headers["Authorization"] = "Bearer $token"
        portalOrigin(endpoint)?.let {
            headers["Origin"] = it
            headers["Referer"] = "$it/"
        }
        return headers
    }

    /** 同一主机（端口/scheme 升级）视为门户自有；跨主机或 https→http 降级不携带凭据 */
    fun isSamePortalHost(endpoint: String, streamUrl: String): Boolean {
        val portal = runCatching { URI(endpoint) }.getOrNull() ?: return false
        val stream = runCatching { URI(streamUrl) }.getOrNull() ?: return false
        val streamScheme = stream.scheme?.lowercase()
        if (streamScheme != "http" && streamScheme != "https") return false
        val portalHost = portal.host?.lowercase()?.trimEnd('.') ?: return false
        val streamHost = stream.host?.lowercase()?.trimEnd('.') ?: return false
        if (portalHost != streamHost) return false
        return !(portal.scheme.equals("https", true) && streamScheme == "http")
    }

    fun portalOrigin(endpoint: String): String? = StalkerPortalClient.portalOrigin(endpoint)

    fun playableStaticUrl(cmd: String): String? {
        val url = StalkerPortalClient.normalizePlaybackCommand(cmd)
        if (!StalkerPortalClient.isPlayableHttpUrl(url)) return null
        if (StalkerPortalClient.isPortalLocalHost(url)) return null
        return url
    }
}
