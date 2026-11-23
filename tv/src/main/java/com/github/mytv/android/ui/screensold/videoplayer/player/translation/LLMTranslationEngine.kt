package com.github.mytv.android.ui.screensold.videoplayer.player.translation

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * LLM 字幕翻译：一套配置打通三种协议。
 *
 * - [PROTOCOL_ANTHROPIC] Anthropic Messages（/v1/messages），思考用 thinking.budget_tokens
 * - [PROTOCOL_OPENAI_COMPLETION] OpenAI Chat Completions（/chat/completions），思考用 reasoning_effort
 * - [PROTOCOL_OPENAI_RESPONSE] OpenAI Responses（/responses），思考用 reasoning.effort
 *
 * 端点留空时按协议走各家官方默认值；填了就当 base（或直接给到完整路径），
 * 因此同一套配置也能指向任何兼容这三套契约的第三方网关。
 */
class LLMTranslationEngine(
    private val endpoint: String,
    private val protocol: String,
    private val apiKey: String,
    private val model: String,
    private val userAgent: String,
    private val thinking: String,
) : TranslationEngine {

    companion object {
        private const val TAG = "LLMTranslation"

        const val PROTOCOL_ANTHROPIC = "anthropic"
        const val PROTOCOL_OPENAI_COMPLETION = "openai_completion"
        const val PROTOCOL_OPENAI_RESPONSE = "openai_response"

        const val THINKING_OFF = "off"
        const val THINKING_LOW = "low"
        const val THINKING_MEDIUM = "medium"
        const val THINKING_HIGH = "high"

        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"
        private const val ANTHROPIC_VERSION = "2023-06-01"

        /** 三家 API 的版本段，端点没写就补上 */
        private const val VERSION_SEGMENT = "/v1"
        private val VERSION_SEGMENT_PATTERN = Regex("/v\\d+$", RegexOption.IGNORE_CASE)

        /** 思考档位 → Anthropic budget_tokens（<1024 会被 API 拒绝） */
        private val ANTHROPIC_BUDGET = mapOf(
            THINKING_LOW to 1024,
            THINKING_MEDIUM to 4096,
            THINKING_HIGH to 12288,
        )
    }

    private val rateLimiter = RateLimiter()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): String? {
        val effectiveModel = model.trim()
        val effectiveProtocol = normalizeProtocol()
        if (effectiveModel.isEmpty()) {
            Log.e(TAG, "model not configured")
            return null
        }
        rateLimiter.wait()
        return try {
            when (effectiveProtocol) {
                PROTOCOL_ANTHROPIC -> requestAnthropic(effectiveModel, text, targetLang)
                PROTOCOL_OPENAI_COMPLETION -> requestOpenAiCompletion(effectiveModel, text, targetLang)
                else -> requestOpenAiResponse(effectiveModel, text, targetLang)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Translation failed: ${e.message}", e)
            null
        }
    }

    // ------------------------------------------------------------ 三种协议

    private fun requestAnthropic(model: String, text: String, targetLang: String): String? {
        val budget = ANTHROPIC_BUDGET[thinking]
        val payload = JSONObject().apply {
            put("model", model)
            // Anthropic 要求 max_tokens > budget_tokens，思考档位越高预算越大
            put("max_tokens", if (budget == null) 1024 else budget + 1024)
            put("system", systemPrompt(targetLang))
            put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", text)),
            )
            if (budget != null) {
                put("thinking", JSONObject().put("type", "enabled").put("budget_tokens", budget))
            }
        }

        val result = postJson(
            url = resolveUrl("https://api.anthropic.com", "/messages"),
            payload = payload,
            headers = mapOf(
                "x-api-key" to apiKey.trim(),
                "anthropic-version" to ANTHROPIC_VERSION,
            ),
        )
        if (result !is HttpResult.Success) return null

        val content = JSONObject(result.body).optJSONArray("content") ?: return null
        val sb = StringBuilder()
        for (i in 0 until content.length()) {
            val block = content.optJSONObject(i) ?: continue
            if (block.optString("type") != "text") continue
            sb.append(block.optString("text"))
        }
        return cleanup(sb.toString())
    }

    private fun requestOpenAiCompletion(model: String, text: String, targetLang: String): String? {
        val url = resolveUrl("https://api.openai.com", "/chat/completions")
        val payload = JSONObject().apply {
            put("model", model)
            put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt(targetLang)))
                    .put(JSONObject().put("role", "user").put("content", text)),
            )
            put("temperature", 0.2)
        }
        putReasoningEffort(payload)

        val result = postJson(url, payload, authHeaders())
        // 不支持的模型（gpt-4o 一类）会因 reasoning_effort 直接 400，去掉再试一次
        if (result is HttpResult.Failure && result.code == 400 &&
            result.body.contains("reasoning", ignoreCase = true)
        ) {
            Log.w(TAG, "endpoint rejected reasoning params, retrying without them")
            payload.remove("reasoning_effort")
            val retried = postJson(url, payload, authHeaders())
            if (retried !is HttpResult.Success) return null
            return cleanup(extractCompletion(retried.body))
        }
        if (result !is HttpResult.Success) return null
        return cleanup(extractCompletion(result.body))
    }

    private fun extractCompletion(body: String): String {
        val choices = JSONObject(body).optJSONArray("choices") ?: return ""
        val message = choices.optJSONObject(0)?.optJSONObject("message") ?: return ""
        return message.optString("content")
    }

    private fun requestOpenAiResponse(model: String, text: String, targetLang: String): String? {
        val payload = JSONObject().apply {
            put("model", model)
            put("instructions", systemPrompt(targetLang))
            put("input", text)
            if (thinking != THINKING_OFF) {
                put("reasoning", JSONObject().put("effort", thinking))
            }
        }

        val result = postJson(
            url = resolveUrl("https://api.openai.com", "/responses"),
            payload = payload,
            headers = authHeaders(),
        )
        if (result !is HttpResult.Success) return null

        val json = JSONObject(result.body)
        // 新版有 output_text 快捷字段，老形态得自己遍历 output[]
        val direct = json.optString("output_text")
        if (direct.isNotBlank()) return cleanup(direct)

        val output = json.optJSONArray("output") ?: return null
        val sb = StringBuilder()
        for (i in 0 until output.length()) {
            val item = output.optJSONObject(i) ?: continue
            val content = item.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val part = content.optJSONObject(j) ?: continue
                val type = part.optString("type")
                if (type == "output_text" || type == "text") {
                    sb.append(part.optString("text"))
                }
            }
        }
        return cleanup(sb.toString())
    }

    // ------------------------------------------------------------ HTTP

    private sealed interface HttpResult {
        data class Success(val body: String) : HttpResult
        data class Failure(val code: Int, val body: String) : HttpResult
    }

    private fun authHeaders(): Map<String, String> {
        val key = apiKey.trim()
        return if (key.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $key")
    }

    private fun postJson(
        url: String,
        payload: JSONObject,
        headers: Map<String, String>,
    ): HttpResult {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("User-Agent", userAgent.trim().ifEmpty { DEFAULT_UA })
            headers.forEach { (k, v) -> if (v.isNotEmpty()) conn.setRequestProperty(k, v) }
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000

            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val body = if (code in 200..299) {
                conn.inputStream.bufferedReader().readText()
            } else {
                conn.errorStream?.bufferedReader()?.readText().orEmpty()
            }
            if (code in 200..299) return HttpResult.Success(body)
            Log.e(TAG, "HTTP $code ${body.take(300)}")
            return HttpResult.Failure(code, body)
        } finally {
            conn.disconnect()
        }
    }

    private fun putReasoningEffort(payload: JSONObject) {
        if (thinking == THINKING_OFF) return
        payload.put("reasoning_effort", thinking)
    }

    /**
     * 端点归一化：留空用官方默认；给了完整路径就直接用；给了 base 就补上路径。
     *
     * base 末段已经是版本号（/v1、/v4 这类，智谱 /api/paas/v4 就是这样）时只补路径，
     * 否则连版本段一起补，省得用户自己记着写 /v1。
     */
    private fun resolveUrl(defaultBase: String, path: String): String {
        var base = endpoint.trim().trimEnd('/')
        if (base.isEmpty()) base = "$defaultBase$VERSION_SEGMENT"
        if (base.endsWith(path, ignoreCase = true)) return base
        if (VERSION_SEGMENT_PATTERN.containsMatchIn(base)) return base + path
        return base + VERSION_SEGMENT + path
    }

    private fun normalizeProtocol(): String = when (protocol) {
        PROTOCOL_ANTHROPIC, PROTOCOL_OPENAI_COMPLETION, PROTOCOL_OPENAI_RESPONSE -> protocol
        else -> {
            // 电视上打字贵，端点留空协议时按端点特征猜，猜不出退回最常见的 OpenAI 兼容网关
            val base = endpoint.trim().lowercase()
            when {
                base.contains("anthropic") -> PROTOCOL_ANTHROPIC
                base.contains("/responses") -> PROTOCOL_OPENAI_RESPONSE
                else -> PROTOCOL_OPENAI_COMPLETION
            }
        }
    }

    // ------------------------------------------------------------ 提示词

    private fun systemPrompt(targetLang: String): String =
        "你是字幕翻译引擎。把用户给出的字幕原文翻译成${languageName(targetLang)}" +
            "（语言代码 $targetLang）。只输出译文本身：不要解释、不要注音、不要加引号或代码块，" +
            "不要输出原文。保留数字、时间码、专有名词与原有的换行；原文已经是目标语言时原样返回。"

    private fun languageName(code: String): String = when (code) {
        "en" -> "英语"
        "zh" -> "简体中文"
        "yue" -> "粤语"
        "ja" -> "日语"
        "ko" -> "韩语"
        "fr" -> "法语"
        "de" -> "德语"
        "es" -> "西班牙语"
        "ru" -> "俄语"
        "pt" -> "葡萄牙语"
        "it" -> "意大利语"
        "th" -> "泰语"
        "vi" -> "越南语"
        "id" -> "印尼语"
        "ms" -> "马来语"
        "ar" -> "阿拉伯语"
        else -> code
    }

    /** 模型爱给译文包一层引号/代码块，字幕上直接显示会很难看 */
    private fun cleanup(raw: String): String? {
        var text = raw.trim()
        for (fence in listOf("```", "\"\"\"", "'''")) {
            if (text.startsWith(fence)) text = text.removePrefix(fence)
            if (text.endsWith(fence)) text = text.removeSuffix(fence)
        }
        text = text.trim()
        if (text.length >= 2) {
            val first = text.first()
            val last = text.last()
            if ((first == '"' || first == '\'' || first == '“' || first == '「') &&
                (last == '"' || last == '\'' || last == '”' || last == '」')
            ) {
                text = text.substring(1, text.length - 1).trim()
            }
        }
        return text.takeIf { it.isNotBlank() }
    }
}
