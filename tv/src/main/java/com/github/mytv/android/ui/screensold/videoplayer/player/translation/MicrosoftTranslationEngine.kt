package com.github.mytv.android.ui.screensold.videoplayer.player.translation

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MicrosoftTranslationEngine(
    private val subscriptionKey: String,
    private val region: String,
) : TranslationEngine {

    companion object {
        private const val TAG = "MicrosoftTranslation"
        private const val API_URL = "https://api.cognitive.microsofttranslator.com/translate"
        private const val API_VERSION = "3.0"
    }

    private val rateLimiter = RateLimiter()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        rateLimiter.wait()
        return try {
            val url = buildString {
                append("$API_URL?api-version=$API_VERSION&to=${mapLanguageCode(targetLang)}")
                // 传 auto 时省略 from 参数，由服务端自动识别
                sourceLang.takeIf { it.isNotBlank() && it != "auto" }?.let { append("&from=$it") }
            }

            val payload = JSONArray().put(JSONObject().put("Text", text)).toString()

            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Ocp-Apim-Subscription-Key", subscriptionKey)
                if (region.isNotBlank()) {
                    conn.setRequestProperty("Ocp-Apim-Subscription-Region", region)
                }
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000

                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode != 200) {
                    val detail = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                    Log.e(TAG, "HTTP ${conn.responseCode}: $detail")
                    return null
                }

                val body = conn.inputStream.bufferedReader().readText()
                val translations = JSONArray(body)
                    .optJSONObject(0)
                    ?.optJSONArray("translations") ?: return null
                val sb = StringBuilder()
                for (i in 0 until translations.length()) {
                    sb.append(translations.optJSONObject(i)?.optString("text", "").orEmpty())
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

    private fun mapLanguageCode(appCode: String): String {
        return when (appCode) {
            "zh" -> "zh-Hans"
            else -> appCode
        }
    }
}
