package com.github.mytv.android.ui.screensold.videoplayer.player.tvbus

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * tvbus provider 配置，来自订阅里的 `#core#` 指令行（DIYP/TVBox live config 的 `core` 段）。
 *
 * 公开 SDK 的引擎（15 个 JNI 方法）播不了 provider 源——`setAuthUrl`/`setUsername`/
 * `setPassword`/`setMKBroker`/`setDomainSuffix` 都被砍了。所以带 core 的源必须按 [so]
 * 下载 provider 自己的引擎，并把 [authResp] 起成本机鉴权、用 [pkg]+[sign] 伪装身份。
 */
data class TvbusCore(
    /** provider 引擎 `.so` 的下载地址；为空表示用内置的公开 SDK 引擎 */
    val so: String? = null,
    /** 预制鉴权响应 JSON；非空时起本机服务把它吐给引擎，不再走 [authUrl] */
    val authResp: String? = null,
    /** [authResp] 为空时使用的鉴权地址 */
    val authUrl: String? = null,
    val name: String? = null,
    val pass: String? = null,
    /** 引擎要校验的包名 */
    val pkg: String? = null,
    /** 引擎要校验的签名：X.509 证书 DER 的 hex */
    val sign: String? = null,
    /** 覆盖 broker；为空用地址里解出来的那个 */
    val broker: String? = null,
    val domain: String? = null,
    /** setOption 的 key/value 列表，原样透传不解释 */
    val options: List<Pair<String, String>> = emptyList(),
) {
    /** 是否需要伪装包名与签名 */
    val needsIdentity: Boolean get() = !pkg.isNullOrEmpty() && !sign.isNullOrEmpty()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * 解析 `#core#` 行里的 JSON。字段缺失就留空，不猜、不补默认值——
         * provider 少给一项是他家引擎的事，我们编一个出来只会更难查。
         *
         * 解析不出来返回 null，由调用方决定是报错还是按公开引擎兜底。
         */
        fun parse(text: String?): TvbusCore? {
            if (text.isNullOrBlank()) return null
            return try {
                val obj = json.parseToJsonElement(text).jsonObject
                TvbusCore(
                    so = obj.string("so"),
                    authResp = obj.string("resp"),
                    authUrl = obj.string("auth"),
                    name = obj.string("name"),
                    pass = obj.string("pass"),
                    pkg = obj.string("pkg"),
                    sign = obj.string("sign"),
                    broker = obj.string("broker"),
                    domain = obj.string("domain"),
                    options = obj.options(),
                )
            } catch (e: Exception) {
                null
            }
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.ifEmpty { null }

        /** option 是 [{key, values[]}]，一个 key 可以带多个 value，全部展开成平铺列表 */
        private fun JsonObject.options(): List<Pair<String, String>> = buildList {
            val array = this@options["option"] as? JsonArray ?: return@buildList
            for (element in array) {
                val option = element as? JsonObject ?: continue
                val key = option.string("key") ?: continue
                val values = option["values"] as? JsonArray ?: continue
                for (value in values) {
                    val text = (value as? JsonPrimitive)?.contentOrNull ?: continue
                    if (text.isNotEmpty()) add(key to text)
                }
            }
        }
    }
}
