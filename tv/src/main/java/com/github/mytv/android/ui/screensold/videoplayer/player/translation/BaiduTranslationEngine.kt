package com.github.mytv.android.ui.screensold.videoplayer.player.translation

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class BaiduTranslationEngine(
    private val apiKey: String,
    private val secretKey: String,
) : TranslationEngine {

    companion object {
        private const val TAG = "BaiduTranslation"
        private const val API_URL = "https://aip.baidubce.com/rpc/2.0/mt/texttrans/v1"
        private const val TOKEN_URL = "https://aip.baidubce.com/oauth/2.0/token"
    }

    private val rateLimiter = RateLimiter()
    @Volatile
    private var cachedToken: String? = null
    private var tokenExpireTime = 0L

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        rateLimiter.wait()
        return try {
            val token = getAccessToken() ?: return null
            val payload = JSONObject().apply {
                put("q", text)
                put("from", sourceLang)
                put("to", targetLang)
            }.toString()

            val conn = URL("$API_URL?access_token=$token").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000

                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode != 200) {
                    Log.e(TAG, "HTTP ${conn.responseCode}")
                    return null
                }

                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)
                val errorCode = json.optInt("error_code", 0)
                if (errorCode != 0) {
                    Log.e(TAG, "API error $errorCode: ${json.optString("error_msg", "")}")
                    if (errorCode == 110 || errorCode == 111) {
                        cachedToken = null
                    }
                    return null
                }

                val resultArray = json.optJSONObject("result")
                    ?.optJSONArray("trans_result") ?: return null
                val sb = StringBuilder()
                for (i in 0 until resultArray.length()) {
                    sb.append(resultArray.getJSONObject(i).optString("dst", ""))
                    if (i < resultArray.length() - 1) sb.append("\n")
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

    @Synchronized
    private fun getAccessToken(): String? {
        cachedToken?.let {
            if (System.currentTimeMillis() < tokenExpireTime) return it
        }
        return try {
            val conn = URL("$TOKEN_URL?grant_type=client_credentials&client_id=$apiKey&client_secret=$secretKey")
                .openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000

                if (conn.responseCode != 200) return null

                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)
                val token = json.optString("access_token", "")
                if (token.isBlank()) {
                    Log.e(TAG, "Failed to get access_token: ${json.optString("error", "")}")
                    return null
                }
                val expiresIn = json.optLong("expires_in", 2592000L)
                cachedToken = token
                tokenExpireTime = System.currentTimeMillis() + (expiresIn - 86400) * 1000
                token
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get access_token: ${e.message}", e)
            null
        }
    }
}
