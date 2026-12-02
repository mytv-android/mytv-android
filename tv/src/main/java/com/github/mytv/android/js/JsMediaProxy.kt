package com.github.mytv.android.js

import android.util.Base64
import com.github.mytv.core.data.utils.Globals
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 一次 openHLS 建立的本地播放会话 */
class MediaSession(
    val id: String,
    val channelID: String,
    @Volatile var manifestURL: String,
    /** BK 候选地址：当前地址反复失败时按序切换 */
    @Volatile var manifestURLs: List<String>,
    /** 分片请求的基准地址；非空时清单里的相对分片按它解析（BK 的清单票据与分片票据必须分开） */
    @Volatile var segmentBaseURL: String = "",
    @Volatile var headers: Map<String, String>,
    /** epoch 秒，过后请求清单时先走 refresh */
    @Volatile var expiresAtSec: Long,
    /** refresh 回调的注册 id（host 回调表）；空表示无 refresh */
    val refreshCallbackId: String,
) {
    @Volatile
    var lastAccessMs: Long = System.currentTimeMillis()

    @Volatile
    var lastActivityEmitMs: Long = 0

    /** 上游会话 Cookie（清单响应 Set-Cookie → 分片请求回传），形如 "k=v; k2=v2" */
    @Volatile
    var cookie: String = ""

    /** 脚本要求先验证首个分片可用（BK 候选存在"清单可取但分片被拒"的情况） */
    @Volatile
    var validateFirstSegment: Boolean = false

    /** 已通过首分片验证的候选（换候选后需重新验证） */
    @Volatile
    var validatedURL: String = ""

    /** 直播清单 PDT 注入锚点（见 [injectProgramDateTimeIfLive]） */
    internal val pdtAnchor = PdtAnchor()
}

/**
 * nanoService 媒体会话代理：把脚本的 media.openHLS 会话变成播放器可用的本地地址。
 *
 * 播放器拿到的是本地 /live/<id> 清单（内容为改写后的上游 m3u8），清单里的分片/密钥
 * URI 被改写回 /media?u=<base64url(上游地址)>&s=<会话>；代理带上脚本给的请求头拉取上游。
 * 上游地址过期（expiresAt）或 403 时调用脚本的 refresh() 换新地址；BK 的 manifestURLs
 * 逐个候选切换。会话 2 分钟无访问后回收并通知脚本 mediaActivity(kind=closed)。
 */
class JsMediaProxy(
    private val host: NanoScriptHost,
    private val log: (String) -> Unit,
) {
    private val sessions = ConcurrentHashMap<String, MediaSession>()
    private val sessionSeq = AtomicLong()

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** 本地代理地址前缀（m3u 改写用），由服务管理器启动时设置 */
    @Volatile
    var proxyBase: String = ""
        private set

    fun setProxyBase(base: String) {
        proxyBase = base
    }

    // ==================== 脚本侧（JS 线程调用，禁止阻塞） ====================

    /** 处理 openHLS options，返回 {"sessionID":"..."} 或 {"__error":"..."} 文本 */
    fun open(optionsJSON: String, refreshCallbackId: String): String {
        try {
            val options = Globals.json.parseToJsonElement(optionsJSON).jsonObject
            fun str(key: String): String? = (options[key] as? JsonPrimitive)?.contentOrNull
            val manifestURL = str("manifestURL")
                ?: (options["manifestURLs"] as? kotlinx.serialization.json.JsonArray)
                    ?.firstOrNull()?.jsonPrimitive?.contentOrNull
            if (manifestURL.isNullOrBlank()) {
                return "{\"__error\":${JsonPrimitive("openHLS 缺少 manifestURL").toString()}}"
            }
            val id = "sess-${sessionSeq.incrementAndGet()}"
            val headers = mutableMapOf<String, String>()
            (options["headers"] as? JsonObject)?.forEach { (key, value) ->
                (value as? JsonPrimitive)?.contentOrNull?.let { headers[key] = it }
            }
            val manifestURLs = (options["manifestURLs"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?: (options["candidates"] as? kotlinx.serialization.json.JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?: listOf(manifestURL)
            val session = MediaSession(
                id = id,
                channelID = str("channelID").orEmpty(),
                manifestURL = manifestURL,
                manifestURLs = manifestURLs,
                segmentBaseURL = str("segmentBase") ?: str("segmentBaseURL") ?: str("mediaBase") ?: "",
                headers = headers,
                expiresAtSec = (options["expiresAt"] as? JsonPrimitive)?.doubleOrNull?.toLong()
                    ?: (System.currentTimeMillis() / 1000 + 300),
                refreshCallbackId = refreshCallbackId,
            )
            session.validateFirstSegment =
                (options["validateFirstSegment"] as? JsonPrimitive)?.booleanOrNull == true
            sessions[id] = session
            return "{\"sessionID\":${JsonPrimitive(id).toString()}}"
        } catch (e: Exception) {
            return "{\"__error\":${JsonPrimitive(e.message ?: "openHLS 失败").toString()}}"
        }
    }

    fun session(id: String): MediaSession? = sessions[id]

    fun close(id: String) {
        sessions.remove(id)?.let {
            host.emitMediaActivity(
                "{\"kind\":\"closed\",\"sessionID\":${JsonPrimitive(it.id).toString()}}",
            )
        }
    }

    /** 回收闲置会话（媒体线程/回收协程调用） */
    fun reapIdleSessions() {
        val now = System.currentTimeMillis()
        for ((id, session) in sessions) {
            if (now - session.lastAccessMs > SESSION_IDLE_MS) {
                sessions.remove(id)
                host.emitMediaActivity(
                    "{\"kind\":\"closed\",\"sessionID\":${JsonPrimitive(id).toString()}}",
                )
                log("媒体会话回收: $id (${session.channelID})")
            }
        }
    }

    // ==================== 播放器侧（HTTP 线程调用） ====================

    /** 访问心跳：更新活跃时间并按节流通知脚本 activity */
    fun touch(session: MediaSession) {
        session.lastAccessMs = System.currentTimeMillis()
        val now = System.currentTimeMillis()
        if (now - session.lastActivityEmitMs > ACTIVITY_EMIT_INTERVAL_MS) {
            session.lastActivityEmitMs = now
            host.emitMediaActivity(
                "{\"kind\":\"activity\",\"sessionID\":${JsonPrimitive(session.id).toString()}," +
                    "\"channelID\":${JsonPrimitive(session.channelID).toString()}}",
            )
        }
    }

    /**
     * 取上游清单并改写为本地代理地址。地址过期/上游 403 时先 refresh，
     * 失败再按候选切换；全部失败抛 [IOException]（消息直接回给播放器）。
     */
    fun fetchManifest(session: MediaSession): Pair<String, String> {
        var refreshed = false
        var attempts = 0
        while (true) {
            touch(session)
            if (System.currentTimeMillis() / 1000 >= session.expiresAtSec) {
                if (!tryRefresh(session)) {
                    throw IOException("清单已过期且 refresh 失败")
                }
            }
            attempts++
            if (attempts > MAX_MANIFEST_ATTEMPTS) {
                throw IOException("清单请求重试次数用尽")
            }
            val response = try {
                fetch(session, session.manifestURL, session.headers)
            } catch (e: IOException) {
                // 网络类失败：先 refresh 一次，再按候选切换
                if (!refreshed) {
                    refreshed = true
                    if (tryRefresh(session)) continue
                }
                if (advanceCandidate(session)) continue
                throw IOException("清单请求失败: ${e.message}")
            }
            response.use {
                when {
                    it.isSuccessful -> {
                        val body = it.body?.string() ?: throw IOException("清单响应为空")
                        log("清单上游: ${session.manifestURL}")
                        storeCookies(session, it)
                        val contentType = it.header("Content-Type") ?: "application/vnd.apple.mpegurl"
                        // validateFirstSegment（BK）：分片可能被拒而清单可用，先验证首个分片，失败换候选
                        if (session.validateFirstSegment && session.validatedURL != session.manifestURL) {
                            if (!validateFirstSegment(session, body)) {
                                log("首分片校验失败(${session.channelID}): ${session.manifestURL.take(120)}")
                                if (advanceCandidate(session)) return@use
                                throw IOException("所有候选的首分片校验失败")
                            }
                            session.validatedURL = session.manifestURL
                            log("首分片校验通过(${session.channelID})")
                        }
                        return Pair(rewriteManifest(body, session.manifestURL, session), contentType)
                    }

                    it.code == 401 || it.code == 403 || it.code == 410 -> {
                        log("清单上游 HTTP ${it.code}: ${session.manifestURL}")
                        if (!refreshed) {
                            refreshed = true
                            if (tryRefresh(session)) return@use
                        }
                        if (!advanceCandidate(session)) {
                            throw IOException("上游清单请求失败 HTTP ${it.code}")
                        }
                    }

                    else -> throw IOException("上游清单请求失败 HTTP ${it.code}")
                }
            }
        }
    }

    /** 透传分片/密钥等媒体请求，返回 (上游 Content-Type, 字节流) */
    fun fetchMedia(session: MediaSession, url: String): Triple<String, Long?, java.io.InputStream> {
        touch(session)
        val response = fetch(session, url, session.headers)
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            log("媒体上游 HTTP $code: $url")
            throw UpstreamStatusException(code)
        }
        storeCookies(session, response)
        val body = response.body ?: throw IOException("媒体响应为空")
        return Triple(
            response.header("Content-Type") ?: "application/octet-stream",
            body.contentLength().takeIf { it >= 0 },
            body.byteStream(),
        )
    }

    /** 记录上游 Set-Cookie（按 name 合并覆盖），分片请求经 [fetch] 回传 */
    private fun storeCookies(session: MediaSession, response: okhttp3.Response) {
        val setCookies = response.headers("Set-Cookie")
        if (setCookies.isEmpty()) return
        val current = session.cookie.split("; ").filter { it.contains('=') }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
            .toMutableMap()
        setCookies.forEach { raw ->
            val pair = raw.substringBefore(';').trim()
            if (pair.contains('=')) {
                current[pair.substringBefore('=').trim()] = pair.substringAfter('=').trim()
            }
        }
        session.cookie = current.entries.joinToString("; ") { "${it.key}=${it.value}" }
        log("会话 Cookie 更新(${session.id}): ${session.cookie.take(120)}")
    }

    /** 上游返回的 HTTP 状态错误（调用方可按 401/403/410 决定是否 refresh） */
    class UpstreamStatusException(val code: Int) : IOException("媒体请求失败 HTTP $code")

    /** 供媒体路径手动触发脚本 refresh（清单地址过期兜底）；返回是否成功 */
    fun refreshSession(session: MediaSession): Boolean = tryRefresh(session)

    /** 校验当前候选的首个分片可加载（BK 候选存在清单可用但分片 403 的情况） */
    private fun validateFirstSegment(session: MediaSession, playlistBody: String): Boolean {
        val firstURI = playlistBody.lineSequence()
            .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
            ?: return true // 无分片的清单（纯音频/占位）视为通过
        val mediaBase = session.segmentBaseURL.ifBlank { session.manifestURL }
        val url = resolveURL(mediaBase, firstURI.trim()) ?: return true
        return try {
            val response = fetch(session, url, session.headers)
            response.use {
                val ok = it.isSuccessful
                if (!ok) log("分片校验 HTTP ${it.code}: ${url.take(160)}")
                ok
            }
        } catch (e: IOException) {
            log("分片校验网络失败: ${e.message}")
            false
        }
    }

    /** 当前清单地址切换到下一个候选；没有更多候选时返回 false */
    private fun advanceCandidate(session: MediaSession): Boolean {
        val index = session.manifestURLs.indexOf(session.manifestURL)
        val next = session.manifestURLs.getOrNull(index + 1) ?: return false
        log("清单候选切换(${session.channelID}): $next")
        session.manifestURL = next
        return true
    }

    /** 调脚本 refresh 回调，成功时更新会话；返回是否成功 */
    private fun tryRefresh(session: MediaSession): Boolean {
        if (session.refreshCallbackId.isBlank()) return false
        val result = host.invokeCallback(session.refreshCallbackId) ?: run {
            log("refresh 超时: ${session.id}")
            return false
        }
        return try {
            val value = Globals.json.parseToJsonElement(result).jsonObject
            val error = (value["__error"] as? JsonPrimitive)?.contentOrNull
            if (error != null) {
                log("refresh 失败(${session.channelID}): $error")
                return false
            }
            fun str(key: String): String? = (value[key] as? JsonPrimitive)?.contentOrNull
            val newURL = str("manifestURL") ?: str("url")
            if (!newURL.isNullOrBlank()) session.manifestURL = newURL
            val newSegmentBase = str("segmentBase") ?: str("segmentBaseURL") ?: str("mediaBase")
            if (!newSegmentBase.isNullOrBlank()) session.segmentBaseURL = newSegmentBase
            (value["manifestURLs"] as? kotlinx.serialization.json.JsonArray)?.let { array ->
                session.manifestURLs = array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            }
            (value["candidates"] as? kotlinx.serialization.json.JsonArray)?.let { array ->
                if (array.isNotEmpty()) {
                    session.manifestURLs = array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                }
            }
            (value["headers"] as? JsonObject)?.let { obj ->
                session.headers = obj.entries.associate { (k, v) -> k to ((v as? JsonPrimitive)?.contentOrNull ?: "") }
            }
            (value["expiresAt"] as? JsonPrimitive)?.doubleOrNull?.toLong()?.let {
                session.expiresAtSec = it
            }
            true
        } catch (e: Exception) {
            log("refresh 结果解析失败: ${e.message}")
            false
        }
    }

    private fun fetch(session: MediaSession?, url: String, headers: Map<String, String>): okhttp3.Response {
        val builder = Request.Builder().url(url)
        headers.forEach { (key, value) -> builder.header(key, value) }
        if (session != null && session.cookie.isNotBlank()) {
            builder.header("Cookie", session.cookie)
        }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.header("User-Agent", "Mozilla/5.0 (Linux; Android) mytv-android")
        }
        return httpClient.newCall(builder.build()).execute()
    }

    // ==================== m3u8 改写 ====================

    /** 把清单里的 URI 改写为 /media 代理地址（密钥/映射/备选流属性一并处理） */
    private fun rewriteManifest(text: String, baseURL: String, session: MediaSession): String {
        // 直播清单补 PROGRAM-DATE-TIME，见 injectProgramDateTimeIfLive 的说明。
        // 必须在行处理前注入：PDT 是纯标签行，改写流程会原样保留。
        val source = injectProgramDateTimeIfLive(text, session.pdtAnchor)
        val base = proxyBase.ifBlank { "http://127.0.0.1" }
        // 分片/密钥按 segmentBaseURL 解析（BK：清单票据与分片票据不是同一个）
        val mediaBase = session.segmentBaseURL.ifBlank { baseURL }
        return source.lineSequence().joinToString("\n") { line ->
            val trimmed = line.trimEnd()
            when {
                trimmed.isEmpty() -> trimmed

                trimmed.startsWith("#") -> {
                    val directive = trimmed.substringBefore(':').uppercase()
                    if (directive in URI_ATTRIBUTE_DIRECTIVES) {
                        trimmed.replace(URI_ATTRIBUTE_REGEX) { match ->
                            val uri = match.groupValues[1]
                            val absolute = resolveURL(mediaBase, uri)
                                ?: return@replace match.value
                            "URI=\"${wrapMediaURL(base, absolute, session)}\""
                        }
                    } else {
                        trimmed
                    }
                }

                else -> {
                    val absolute = resolveURL(mediaBase, trimmed) ?: trimmed
                    wrapMediaURL(base, absolute, session)
                }
            }
        }
    }

    private fun wrapMediaURL(base: String, url: String, session: MediaSession): String {
        val encoded = Base64.encodeToString(url.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP)
        return "$base/media${segmentExtension(url)}?u=$encoded&s=${session.id}"
    }

    /**
     * 代理地址要带上游扩展名。FFmpeg 的 HLS 解复用器在打开分片前按 URL 扩展名白名单判断
     * 地址是否像分片（GET /media?u=… 没有扩展名会被拒：`not in allowed_segment_extensions`，
     * 表现为 -1094995529 "Invalid data found when processing input"），FS 内核因此全线播不了。
     * 只取路径里的扩展名，查询串里的 wsTime 之类不会被误当成扩展名。
     */
    private fun segmentExtension(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('/', "").substringAfterLast('.', "")
        return ext.takeIf { it.isNotEmpty() && ext.length <= 8 && ext.all { ch -> ch.isLetterOrDigit() } }
            ?.let { ".$it" }
    }

    private fun resolveURL(baseURL: String, uri: String): String? = runCatching {
        if (uri.startsWith("http://") || uri.startsWith("https://")) {
            uri
        } else {
            java.net.URL(java.net.URL(baseURL), uri).toString()
        }
    }.getOrNull()

    companion object {
        private const val SESSION_IDLE_MS = 120_000L
        private const val ACTIVITY_EMIT_INTERVAL_MS = 5_000L
        private const val MAX_MANIFEST_ATTEMPTS = 4

        /** 带 URI 属性、需要改写的 HLS 标签 */
        private val URI_ATTRIBUTE_DIRECTIVES = setOf(
            "#EXT-X-KEY",
            "#EXT-X-SESSION-KEY",
            "#EXT-X-MAP",
            "#EXT-X-MEDIA",
            "#EXT-X-I-FRAME-STREAM-INF",
            "#EXT-X-PART",
            "#EXT-X-PRELOAD-HINT",
        )

        private val URI_ATTRIBUTE_REGEX = Regex("""URI="((?:[^"\\]|\\.)*)"""")
    }
}
