package com.github.mytv.android.ui.screensold.videoplayer.player.translation

import android.util.Log
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 谷歌翻译免费接口（client=gtx），无需 API Key。
 */
class GoogleTranslationEngine : TranslationEngine {

    companion object {
        private const val TAG = "GoogleTranslation"
        private const val API_URL = "https://translate.googleapis.com/translate_a/single"
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }

    private val rateLimiter = RateLimiter()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        rateLimiter.wait()
        return try {
            val url = "$API_URL?client=gtx&sl=auto&dt=t&tl=${encode(mapLanguageCode(targetLang))}"
            val form = "q=${encode(text)}"

            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000

                conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode != 200) {
                    Log.e(TAG, "HTTP ${conn.responseCode}")
                    return null
                }

                val body = conn.inputStream.bufferedReader().readText()
                val segments = JSONArray(body).optJSONArray(0) ?: return null
                val sb = StringBuilder()
                for (i in 0 until segments.length()) {
                    val segment = segments.optJSONArray(i) ?: continue
                    if (segment.isNull(0)) continue
                    sb.append(segment.optString(0))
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

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun mapLanguageCode(appCode: String): String {
        return when (appCode) {
            "zh" -> "zh-CN"
            else -> appCode
        }
    }
}
