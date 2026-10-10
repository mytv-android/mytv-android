package com.github.mytv.android.ui.screensold.videoplayer.player.translation

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MTranServerTranslationEngine(
    private val serverUrl: String,
    private val apiToken: String,
) : TranslationEngine {

    companion object {
        private const val TAG = "MTranServerTranslation"
        private const val ENDPOINT = "/translate"
    }

    private val rateLimiter = RateLimiter()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        rateLimiter.wait()
        return try {
            val normalizedServerUrl = normalizeServerUrl(serverUrl)
            val mappedSourceLang = mapLanguageCode(sourceLang)
            val mappedTargetLang = mapLanguageCode(targetLang)

            val payload = JSONObject().apply {
                put("from", mappedSourceLang)
                put("to", mappedTargetLang)
                put("text", text)
                put("html", false)
            }.toString()

            val conn = URL("$normalizedServerUrl$ENDPOINT").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000

                if (apiToken.isNotBlank()) {
                    conn.setRequestProperty("Authorization", "Bearer $apiToken")
                }

                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode != 200) {
                    Log.e(TAG, "HTTP ${conn.responseCode}")
                    return null
                }

                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)
                val result = json.optString("result", "")
                return result.takeIf { it.isNotBlank() }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Translation failed: ${e.message}", e)
            null
        }
    }

    private fun normalizeServerUrl(url: String): String {
        var normalized = url.trim()
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) {
            normalized = "http://$normalized"
        }
        if (normalized.endsWith("/")) {
            normalized = normalized.dropLast(1)
        }
        return normalized
    }

    private fun mapLanguageCode(appCode: String): String {
        return when (appCode) {
            "zh" -> "zh-Hans"
            "yue" -> "zh-Hant"
            else -> appCode
        }
    }
}
