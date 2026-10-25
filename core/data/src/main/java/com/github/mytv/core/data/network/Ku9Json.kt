package com.github.mytv.core.data.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger

/**
 * ku9-json:// 频道地址解析
 *
 * 频道地址写成 ku9-json://https://example.com/ch.json 时，播放前去取该 JSON 并直接取出
 * 可播放地址与请求头，全过程不执行任何脚本。
 *
 * 支持的 JSON 形态：
 * 1. { "url": "https://host/live.m3u8", "headers": { "Referer": "https://host" } }
 * 2. { "url": "...", "headers": "User-Agent: x\nReferer: y" }
 * 3. { "/ku9-json/": "https://host/real.json" }        // 远程度标记：取该地址再取其 url
 * 4. { "url": "https://host/ku9-json/real.json" }      // url 值即远程度标记，同样继续取
 * 5. [ { "url": "...", "headers": { ... } }, ... ]     // 数组取第一个可用条目
 * 6. { "list": [ { "url": "..." } ], "headers": { ... } } // 列表包裹在 list/data/result 等字段下
 * 7. 顶层还有 ua/userAgent、referer、origin、cookie 等便捷字段，等同于 headers 对应项
 *
 * 任一步失败（网络异常、非 JSON、无可播放字段）都返回 null，调用方回退原始地址。
 */
object Ku9Json {

    private const val SCHEME = "ku9-json://"

    /** 远程度标记：JSON 中出现该路径时继续取其指向的远端 JSON */
    private const val KU9_JSON_MARKER = "/ku9-json/"

    /** 最大跳转次数（含第一次获取），防止互相指向形成环 */
    private const val MAX_HOP = 3

    private val URL_KEYS = listOf("url", "playUrl", "play_url", "link", "stream", "src", "video")
    private val LIST_KEYS = listOf("list", "data", "result", "items", "lines", "channels", "array")
    private val MEDIA_EXTENSIONS = listOf(".m3u8", ".mpd", ".ism", ".ts", ".mp4", ".flv", ".mkv", ".m4a")
    private val JSON_DOC_EXTENSIONS = listOf(".json", ".jsonp", ".txt")

    private val log = Logger.create("Ku9Json")

    fun isKu9Json(url: String): Boolean = url.startsWith(SCHEME, ignoreCase = true)

    /** 解析 ku9-json:// 地址，失败返回 null */
    suspend fun resolve(url: String): Ku9JsonPlayData? {
        val target = stripScheme(url)
        if (target.isBlank()) {
            log.w("ku9-json 地址为空")
            return null
        }

        val visited = mutableSetOf<String>()
        var current = target
        repeat(MAX_HOP) {
            if (!visited.add(current)) {
                log.w("ku9-json 地址循环指向: $current")
                return null
            }
            val body = fetchText(current) ?: return null
            val json = runCatching { Globals.json.parseToJsonElement(body) }.getOrNull()
            if (json == null) {
                log.w("ku9-json 响应不是 JSON: $current")
                return null
            }
            when (val step = resolveStep(json)) {
                null -> {
                    log.w("ku9-json 未找到可播放地址: $current")
                    return null
                }

                is Ku9JsonStep.Playable -> return Ku9JsonPlayData(step.url, step.headers)
                is Ku9JsonStep.Redirect -> {
                    log.i("ku9-json 命中远程度标记，继续获取: ${step.target}")
                    current = step.target
                }
            }
        }
        log.w("ku9-json 跳转次数超出限制: $url")
        return null
    }

    private fun stripScheme(url: String): String {
        var target = url.trim()
        // 忽略大小写剥离前缀，同时兼容 ku9-json://ku9-json:// 这类重复前缀
        while (target.startsWith(SCHEME, ignoreCase = true)) {
            target = target.substring(SCHEME.length)
        }
        return target.trim()
    }

    private suspend fun fetchText(url: String): String? = withContext(Dispatchers.IO) {
        try {
            url.request(Globals.context) { body -> body.string() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w("ku9-json 获取失败: $url (${e.message})")
            null
        }
    }

    private sealed interface Ku9JsonStep {
        data class Playable(val url: String, val headers: Map<String, String>) : Ku9JsonStep
        data class Redirect(val target: String) : Ku9JsonStep
    }

    private fun resolveStep(json: JsonElement): Ku9JsonStep? = when (json) {
        is JsonObject -> markerOf(json) ?: playableOf(json)
        is JsonArray -> json.firstNotNullOfOrNull { resolveStep(it) }
        is JsonPrimitive -> json.contentOrNull
            ?.takeIf { it.contains("://") }
            ?.let { Ku9JsonStep.Playable(it.trim(), emptyMap()) }

        else -> null
    }

    /** 远程度标记：键名含 /ku9-json/，或 url 取值指向 .json 远端文档 */
    private fun markerOf(obj: JsonObject): Ku9JsonStep.Redirect? {
        obj.forEach { (key, value) ->
            val text = (value as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (text.isBlank()) return@forEach

            val isMarkerKey = key.contains(KU9_JSON_MARKER)
            val isMarkerValue = key.lowercase() in URL_KEYS &&
                text.contains(KU9_JSON_MARKER) && isJsonDoc(text) && !isMedia(text)
            if (!isMarkerKey && !isMarkerValue) return@forEach

            val target = text.removePrefix(SCHEME).trim()
            if (target.isNotBlank()) return Ku9JsonStep.Redirect(target)
        }
        return null
    }

    /** 取出可播放地址：优先 url 字段，其次 list/data/result 等列表中的第一个可用条目 */
    private fun playableOf(obj: JsonObject): Ku9JsonStep? {
        val headers = collectHeaders(obj)
        val url = stringOf(obj, *URL_KEYS.toTypedArray())?.trim()
        if (!url.isNullOrBlank()) return Ku9JsonStep.Playable(url, headers)

        for (listKey in LIST_KEYS) {
            val list = obj[listKey] as? JsonArray ?: continue
            for (element in list) {
                when (val step = resolveStep(element)) {
                    is Ku9JsonStep.Playable -> return step.copy(headers = headers + step.headers)
                    is Ku9JsonStep.Redirect -> return step
                    null -> Unit
                }
            }
        }
        return null
    }

    /** headers 对象/文本 + ua、referer、origin、cookie 便捷字段 */
    private fun collectHeaders(obj: JsonObject): Map<String, String> {
        val map = mutableMapOf<String, String>()
        when (val headers = obj["headers"] ?: obj["header"]) {
            is JsonObject -> headers.forEach { (key, value) ->
                (value as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { map[key] = it }
            }

            is JsonPrimitive -> headers.contentOrNull?.takeIf { it.isNotBlank() }
                ?.let { map.putAll(parseHeadersText(it)) }

            else -> Unit
        }
        putAlias(map, "User-Agent", stringOf(obj, "ua", "userAgent", "user-agent"))
        putAlias(map, "Referer", stringOf(obj, "referer", "referrer", "http-referrer"))
        putAlias(map, "Origin", stringOf(obj, "origin", "http-origin"))
        putAlias(map, "Cookie", stringOf(obj, "cookie", "http-cookie"))
        return map.filterValues { it.isNotBlank() }
    }

    /** 便捷字段不覆盖 headers 中已给出的同名（忽略大小写）请求头 */
    private fun putAlias(map: MutableMap<String, String>, key: String, value: String?) {
        if (value.isNullOrBlank()) return
        if (map.keys.any { it.equals(key, ignoreCase = true) }) return
        map[key] = value
    }

    /** "User-Agent: x\nReferer: y" 或 JSON 文本形式 */
    private fun parseHeadersText(text: String): Map<String, String> {
        val trimmed = text.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            runCatching { Globals.json.parseToJsonElement(trimmed) }.getOrNull()?.let { json ->
                if (json is JsonObject) {
                    return json.entries.mapNotNull { (key, value) ->
                        (value as? JsonPrimitive)?.contentOrNull?.let { key to it }
                    }.toMap()
                }
            }
        }
        return trimmed.lineSequence()
            .mapNotNull { line ->
                val index = line.indexOf(':')
                if (index <= 0) null else line.substring(0, index).trim() to line.substring(index + 1).trim()
            }
            .toMap()
    }

    private fun stringOf(obj: JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        }

    private fun isMedia(url: String) =
        MEDIA_EXTENSIONS.any { url.substringBefore('?').endsWith(it, ignoreCase = true) }

    private fun isJsonDoc(url: String) =
        JSON_DOC_EXTENSIONS.any { url.substringBefore('?').endsWith(it, ignoreCase = true) }
}

/** ku9-json:// 解析出的可播放地址与请求头 */
data class Ku9JsonPlayData(val url: String, val headers: Map<String, String>)
