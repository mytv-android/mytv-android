package com.github.mytv.android.ui.screensold.videoplayer.player.translation

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class TencentTranslationEngine(
    private val secretId: String,
    private val secretKey: String,
    private val region: String = "ap-beijing",
) : TranslationEngine {

    companion object {
        private const val TAG = "TencentTranslation"
        private const val HOST = "tmt.tencentcloudapi.com"
        private const val SERVICE = "tmt"
        private const val ACTION = "TextTranslate"
        private const val VERSION = "2018-03-21"
    }

    private val rateLimiter = RateLimiter()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        rateLimiter.wait()
        return try {
            val timestamp = System.currentTimeMillis() / 1000
            val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                .format(timestamp * 1000)

            val payload = JSONObject().apply {
                put("SourceText", text)
                put("Source", sourceLang)
                put("Target", targetLang)
                put("ProjectId", 0)
            }.toString()

            val contentType = "application/json; charset=utf-8"
            val canonicalHeaders = "content-type:$contentType\nhost:$HOST\n"
            val signedHeaders = "content-type;host"

            val canonicalRequest = listOf(
                "POST", "/", "",
                canonicalHeaders, signedHeaders, sha256Hex(payload),
            ).joinToString("\n")

            val algorithm = "TC3-HMAC-SHA256"
            val credentialScope = "$date/$SERVICE/tc3_request"
            val stringToSign = "$algorithm\n$timestamp\n$credentialScope\n${sha256Hex(canonicalRequest)}"

            val secretDate = hmacSha256("TC3$secretKey".toByteArray(), date)
            val secretService = hmacSha256(secretDate, SERVICE)
            val secretSigning = hmacSha256(secretService, "tc3_request")
            val signature = hmacSha256Hex(secretSigning, stringToSign)

            val authorization = "$algorithm Credential=$secretId/$credentialScope, SignedHeaders=$signedHeaders, Signature=$signature"

            val conn = URL("https://$HOST").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Host", HOST)
                conn.setRequestProperty("Content-Type", contentType)
                conn.setRequestProperty("Authorization", authorization)
                conn.setRequestProperty("X-TC-Action", ACTION)
                conn.setRequestProperty("X-TC-Version", VERSION)
                conn.setRequestProperty("X-TC-Region", region)
                conn.setRequestProperty("X-TC-Timestamp", timestamp.toString())

                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode != 200) {
                    Log.e(TAG, "HTTP ${conn.responseCode}")
                    return null
                }

                val body = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(body)
                val response = json.optJSONObject("Response") ?: return null
                val errorObj = response.optJSONObject("Error")
                if (errorObj != null) {
                    Log.e(TAG, "API error: ${errorObj.optString("Code")} - ${errorObj.optString("Message")}")
                    return null
                }
                return response.optString("TargetText", "").takeIf { it.isNotBlank() }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Translation failed: ${e.message}", e)
            null
        }
    }

    private fun sha256Hex(data: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun hmacSha256Hex(key: ByteArray, data: String): String {
        return hmacSha256(key, data).joinToString("") { "%02x".format(it) }
    }
}
