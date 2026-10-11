package com.github.mytv.android.ui.screensold.videoplayer.player.translation

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

class YoudaoTranslationEngine(
    private val appKey: String,
    private val appSecret: String,
) : TranslationEngine {

    companion object {
        private const val TAG = "YoudaoTranslation"
        private const val API_URL = "https://openapi.youdao.com/api"
    }

    private val rateLimiter = RateLimiter()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        rateLimiter.wait()
        return try {
            val salt = UUID.randomUUID().toString()
            val curtime = (System.currentTimeMillis() / 1000).toString()
            val sign = sha256Hex(appKey + truncate(text) + salt + curtime + appSecret)

            val form = listOf(
                "q" to text,
                "from" to sourceLang,
                "to" to mapLanguageCode(targetLang),
                "appKey" to appKey,
                "salt" to salt,
                "sign" to sign,
                "signType" to "v3",
                "curtime" to curtime,
                // 不显式关闭会按中英互译改写 from/to
                "strict" to "true",
            ).joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }

            val conn = URL(API_URL).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000

                conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode != 200) {
                    Log.e(TAG, "HTTP ${conn.responseCode}")
                    return null
                }

                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)
                val errorCode = json.optString("errorCode", "")
                if (errorCode != "0") {
                    Log.e(TAG, "API error $errorCode")
                    return null
                }

                val translations = json.optJSONArray("translation") ?: return null
                val sb = StringBuilder()
                for (i in 0 until translations.length()) {
                    sb.append(translations.optString(i, ""))
                    if (i < translations.length() - 1) sb.append("\n")
                }
                return sb.toString().takeIf { it.isNotBlank() }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Translation failed: ${e.message}", e)
            null
        }
    }

    /** 有道签名规则：q 超过 20 字符时取前 10 + 长度 + 后 10。 */
    private fun truncate(q: String): String {
        val length = q.length
        return if (length <= 20) q else q.substring(0, 10) + length + q.substring(length - 10)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun sha256Hex(data: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun mapLanguageCode(appCode: String): String {
        return when (appCode) {
            "zh" -> "zh-CHS"
            else -> appCode
        }
    }
}
