package com.github.mytv.android.js

import android.util.Base64
import com.github.mytv.core.data.utils.Globals
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSArray
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.QuickJSContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * nanoService 协议（apiVersion 2）宿主：在独立 JS 线程上用 QuickJS 运行用户脚本，
 * 提供 ysp-service 等 nanoService 脚本约定的 host 接口：
 * http / crypto / storage / scheduler / bytes / media.openHLS / log / now / randomHex，
 * 以及 v1 兼容的 native.http / native.randomHex / native.log。
 *
 * 线程模型：所有 QuickJS 访问都发生在 [jsExecutor] 单线程上；网络、定时器等异步操作
 * 由 OkHttp / 协程完成后回投 JS 线程触发回调（wrapper 在 evaluate/call 后自动泵微任务，
 * async/await 链可以自然续跑）。播放器线程通过 [callJsAwait] 提交请求并阻塞等待结果。
 */
class NanoScriptHost(
    private val serviceId: String,
    private val log: (String) -> Unit,
) {
    private val jsExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "js-service-$serviceId") }
    private val schedulerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var context: QuickJSContext? = null

    @Volatile
    private var stopped = false

    private val timerJobs = ConcurrentHashMap<String, Job>()
    private val awaitResults = ConcurrentHashMap<String, AwaitSlot>()
    private val callSeq = AtomicLong()
    private val storage = ConcurrentHashMap<String, JsonElement>()
    private val storageFile = JsRuntimeManager.serviceStorageFile(serviceId)

    val mediaProxy = JsMediaProxy(this, log)

    /** manifest.externalXMLTV 的第一项，生成 m3u 时作为 x-tvg-url 提示 */
    @Volatile
    var externalEpgURL: String? = null
        private set
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .apply {
            dispatcher(Dispatcher().apply {
                maxRequests = 128
                maxRequestsPerHost = 32
            })
        }
        .build()

    private class AwaitSlot {
        val latch = CountDownLatch(1)

        @Volatile
        var value: String? = null
    }

    // ==================== 生命周期 ====================

    /** 加载脚本并调用 nanoService.start(host)；失败抛异常（消息直接展示给用户） */
    fun loadAndStart(script: String) {
        val latch = CountDownLatch(1)
        val failure = arrayOfNulls<String>(1)
        jsExecutor.execute {
            try {
                quickJSInit()
                val ctx = QuickJSContext.create()
                context = ctx
                runCatching { ctx.setConsole(logConsole) }
                registerBridges(ctx)
                ctx.evaluate(GLUE, "nano-host-glue.js")
                loadStorage()
                // 用户脚本放在 glue 之后评估，错误行号对应用户代码
                ctx.evaluate(script, "service.js")
                loadExternalEpgURL(ctx)
                // start 是同步调用（契约），__done 在 evaluate 内同步完成；
                // 不能走 callJsAwait：jsExecutor 单线程里再排队会死锁
                val slot = AwaitSlot()
                awaitResults["start"] = slot
                ctx.evaluate("__nanoStart('start')")
                if (!slot.latch.await(15, TimeUnit.SECONDS)) {
                    failure[0] = "nanoService.start 超时"
                } else {
                    parseError(slot.value)?.let { failure[0] = it }
                }
            } catch (e: Exception) {
                failure[0] = e.message ?: e.javaClass.simpleName
                log("启动失败: ${failure[0]}")
            } finally {
                awaitResults.remove("start")
                latch.countDown()
            }
        }
        if (!latch.await(45, TimeUnit.SECONDS)) {
            failure[0] = "脚本加载超时"
        }
        failure[0]?.let { throw IllegalStateException(it) }
        startReaper()
    }

    private fun loadExternalEpgURL(ctx: QuickJSContext) {
        runCatching {
            val manifestJSON = ctx.evaluate(
                "JSON.stringify((typeof nanoService !== 'undefined' && nanoService && nanoService.manifest) ? nanoService.manifest : {})",
            ) as? String ?: return
            val manifest = Globals.json.parseToJsonElement(manifestJSON).jsonObject
            val epgList = manifest["externalXMLTV"] as? kotlinx.serialization.json.JsonArray
            externalEpgURL = epgList?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
        }.onFailure { log("读取 manifest 失败: ${it.message}") }
    }

    /** 停止：通知脚本保存状态，取消定时器并销毁上下文 */
    fun stop() {
        if (stopped) return
        // 先通知脚本（storage.set 持久化身份），再置停止标记并销毁
        runCatching { callJsAwait({ "__nanoStop('$it')" }, timeoutMs = 5_000) }
        stopped = true
        schedulerScope.cancel()
        jsExecutor.execute {
            runCatching {
                context?.destroy()
            }.onFailure { log("销毁 JS 上下文异常: ${it.message}") }
            context = null
        }
        jsExecutor.shutdown()
    }

    // ==================== 播放器线程调用 ====================

    /** 频道列表（JSON 数组文本）；失败返回 null */
    fun channels(timeoutMs: Long = 15_000): String? {
        val result = callJsAwait({ "__nanoChannels('$it')" }, timeoutMs) ?: return null
        return parseError(result)?.let { log("channels 失败: $it"); null } ?: result
    }

    /** 解析播放（JSON 文本），requestJSON 形如 {"channelID":"cctv1","query":{...}} */
    fun resolve(requestJSON: String, timeoutMs: Long = 30_000): String? {
        if (stopped) return null
        val callId = "c${callSeq.incrementAndGet()}"
        val slot = AwaitSlot()
        awaitResults[callId] = slot
        jsExecutor.execute {
            val ctx = context
            if (ctx == null) {
                completeAwait(callId, "{\"__error\":\"JS 上下文已销毁\"}")
                return@execute
            }
            try {
                // 请求 JSON 经全局变量传入，避免拼进表达式产生转义问题
                ctx.getGlobalObject().setProperty("__req", requestJSON)
                ctx.evaluate("__nanoResolve('$callId', __req)")
            } catch (e: Exception) {
                completeAwait(callId, "{\"__error\":${jsonString(e.message ?: "JS 执行异常")}}")
            }
        }
        val ok = slot.latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        awaitResults.remove(callId)
        return if (ok) slot.value else "{\"__error\":\"JS 调用超时(${timeoutMs}ms)\"}"
    }

    /** 媒体会话 refresh 回调（媒体线程调用，阻塞等待脚本返回） */
    fun invokeCallback(cbId: String, timeoutMs: Long = 20_000): String? =
        callJsAwait({ "__nanoInvoke('$it', '$cbId')" }, timeoutMs)

    fun emitMediaActivity(eventJSON: String) {
        if (stopped) return
        jsExecutor.execute {
            val ctx = context ?: return@execute
            try {
                ctx.getGlobalObject().setProperty("__evt", eventJSON)
                ctx.evaluate("__nanoMediaActivity(__evt)")
            } catch (e: Exception) {
                log("mediaActivity 异常: ${e.message}")
            }
        }
    }

    private fun fireCallbackAsync(cbId: String) {
        if (stopped) return
        jsExecutor.execute {
            val ctx = context ?: return@execute
            try {
                ctx.getGlobalObject().setProperty("__cbId", cbId)
                ctx.evaluate("__nanoFireOnce(__cbId)")
            } catch (e: Exception) {
                log("回调触发异常: ${e.message}")
            }
        }
    }

    private fun fireRecurringCallbackAsync(cbId: String) {
        if (stopped) return
        jsExecutor.execute {
            val ctx = context ?: return@execute
            try {
                ctx.getGlobalObject().setProperty("__cbId", cbId)
                ctx.evaluate("__nanoFireEvery(__cbId)")
            } catch (e: Exception) {
                log("定时器触发异常: ${e.message}")
            }
        }
    }

    // ==================== JS 调用基础设施 ====================

    private fun callJsAwait(
        buildExpr: (callId: String) -> String,
        timeoutMs: Long = 30_000,
    ): String? {
        if (stopped) return null
        val callId = "c${callSeq.incrementAndGet()}"
        val slot = AwaitSlot()
        awaitResults[callId] = slot
        jsExecutor.execute {
            val ctx = context
            if (ctx == null) {
                completeAwait(callId, "{\"__error\":\"JS 上下文已销毁\"}")
                return@execute
            }
            try {
                ctx.evaluate(buildExpr(callId))
            } catch (e: Exception) {
                completeAwait(callId, "{\"__error\":${jsonString(e.message ?: "JS 执行异常")}}")
            }
        }
        val ok = slot.latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        awaitResults.remove(callId)
        return if (ok) slot.value else "{\"__error\":\"JS 调用超时(${timeoutMs}ms)\"}"
    }

    private fun jsonString(value: String): String = JsonPrimitive(value).toString()

    private fun completeAwait(callId: String, value: String) {
        awaitResults[callId]?.let {
            it.value = value
            it.latch.countDown()
        }
    }

    /** {"__error":"...","__status":502} → 错误文本；成功返回 null */
    private fun parseError(result: String?): String? {
        if (result == null) return "JS 调用失败"
        return try {
            val obj = Globals.json.parseToJsonElement(result).jsonObject
            obj["__error"]?.jsonPrimitive?.contentOrNull
        } catch (_: Exception) {
            null
        }
    }

    // ==================== Kotlin 桥函数注册 ====================

    private fun appendLog(line: String) = log(line)

    private val logConsole = object : QuickJSContext.Console {
        override fun log(info: String?) = appendLog("console: ${info.orEmpty()}")
        override fun info(info: String?) = appendLog("console: ${info.orEmpty()}")
        override fun warn(info: String?) = appendLog("console.warn: ${info.orEmpty()}")
        override fun error(info: String?) = appendLog("console.error: ${info.orEmpty()}")
    }

    private fun registerBridges(ctx: QuickJSContext) {
        val global = ctx.getGlobalObject()
        // 一次性调用完成回调：__done(awaitId, resultJSON)
        global.setProperty("__done", JSCallFunction { args ->
            completeAwait(args.getOrNull(0) as? String ?: "", args.getOrNull(1) as? String ?: "{}")
            null
        })
        global.setProperty("__nativeNow", JSCallFunction { System.currentTimeMillis() })
        global.setProperty("__nativeLog", JSCallFunction { args ->
            log("JS: ${args.getOrNull(0)?.toString().orEmpty()}")
            null
        })
        global.setProperty("__nativeRandomHex", JSCallFunction { args ->
            val count = (args.getOrNull(0) as? Number)?.toInt()?.coerceIn(0, 1024) ?: 0
            val bytes = ByteArray(count)
            SecureRandom().nextBytes(bytes)
            bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        })
        global.setProperty("__nativeHttp", JSCallFunction { args ->
            val requestJSON = args.getOrNull(0) as? String ?: "{}"
            val cbId = args.getOrNull(1) as? String
            if (cbId != null) dispatchHttp(requestJSON, cbId)
            null
        })
        global.setProperty("__nativeEvery", JSCallFunction { args ->
            val name = args.getOrNull(0) as? String ?: ""
            val ms = (args.getOrNull(1) as? Number)?.toLong() ?: 0L
            scheduleRecurring(name, ms)
            null
        })
        global.setProperty("__nativeCancelEvery", JSCallFunction { args ->
            val name = args.getOrNull(0) as? String ?: ""
            timerJobs.remove(name)?.cancel()
            null
        })
        global.setProperty("__nativeSetTimeout", JSCallFunction { args ->
            val cbId = args.getOrNull(0) as? String ?: ""
            val ms = (args.getOrNull(1) as? Number)?.toLong() ?: 0L
            schedulerScope.launch {
                delay(ms.coerceAtLeast(0))
                fireCallbackAsync(cbId)
            }
            null
        })
        global.setProperty("__nativeStorageGet", JSCallFunction { args ->
            val key = args.getOrNull(0) as? String ?: return@JSCallFunction null
            storage[key]?.toString()
        })
        global.setProperty("__nativeStorageSet", JSCallFunction { args ->
            val key = args.getOrNull(0) as? String ?: return@JSCallFunction null
            val valueJSON = args.getOrNull(1) as? String ?: "null"
            try {
                storage[key] = Globals.json.parseToJsonElement(valueJSON)
                persistStorage()
            } catch (e: Exception) {
                log("storage.set 异常: ${e.message}")
            }
            null
        })
        global.setProperty("__nativeDigest", JSCallFunction { args ->
            val alg = args.getOrNull(0) as? String ?: "sha256"
            digest(alg, args.getOrNull(1))
        })
        global.setProperty("__nativeSeal", JSCallFunction { args ->
            cryptoSeal((args.getOrNull(0) as? String).orEmpty())
        })
        global.setProperty("__nativeOpen", JSCallFunction { args ->
            cryptoOpen((args.getOrNull(0) as? String).orEmpty())
        })
        global.setProperty("__nativeRsaEncrypt", JSCallFunction { args ->
            cryptoRsaEncrypt((args.getOrNull(0) as? String).orEmpty())
        })
        global.setProperty("__nativeGzip", JSCallFunction { args ->
            val data = args.getOrNull(0) as? String ?: return@JSCallFunction ""
            Base64.encodeToString(gzip(Base64.decode(data, Base64.DEFAULT)), Base64.NO_WRAP)
        })
        global.setProperty("__nativeGunzip", JSCallFunction { args ->
            val data = args.getOrNull(0) as? String ?: return@JSCallFunction ""
            Base64.encodeToString(gunzip(Base64.decode(data, Base64.DEFAULT)), Base64.NO_WRAP)
        })
        global.setProperty("__nativeBytesConvert", JSCallFunction { args ->
            bytesConvert(args.getOrNull(0), args.getOrNull(1) as? String ?: "", args.getOrNull(2) as? String ?: "")
        })
        global.setProperty("__nativeMediaOpen", JSCallFunction { args ->
            val optionsJSON = args.getOrNull(0) as? String ?: "{}"
            val refreshId = args.getOrNull(1) as? String ?: ""
            mediaProxy.open(optionsJSON, refreshId)
        })
        global.setProperty("__nativeMediaIsOpen", JSCallFunction { args ->
            val sessionID = args.getOrNull(0) as? String ?: ""
            mediaProxy.session(sessionID) != null
        })
        global.setProperty("__nativeMediaClose", JSCallFunction { args ->
            val sessionID = args.getOrNull(0) as? String ?: ""
            mediaProxy.close(sessionID)
            null
        })
    }

    // ==================== 网络 ====================

    private fun dispatchHttp(requestJSON: String, cbId: String) {
        val reply: (String) -> Unit = { responseJSON -> fireCallbackAsync(cbId, responseJSON) }
        try {
            val req = Globals.json.parseToJsonElement(requestJSON).jsonObject
            fun str(key: String): String? = (req[key] as? JsonPrimitive)?.contentOrNull
            val url = str("url") ?: throw IOException("缺少 url")
            val method = (str("method") ?: "GET").uppercase()
            val headersBuilder = okhttp3.Headers.Builder()
            (req["headers"] as? JsonObject)?.forEach { (key, value) ->
                (value as? JsonPrimitive)?.contentOrNull?.let { headersBuilder.add(key, it) }
            }
            val bodyEncoding = str("bodyEncoding")
            val rawBody = str("body")
            val bodyBytes = when {
                rawBody == null -> null
                bodyEncoding.equals("base64", ignoreCase = true) ->
                    Base64.decode(rawBody, Base64.DEFAULT)

                else -> rawBody.toByteArray(Charsets.UTF_8)
            }
            val timeoutSeconds = (req["timeoutSeconds"] as? JsonPrimitive)?.doubleOrNull
            val requestBuilder = Request.Builder()
                .url(url)
                .headers(headersBuilder.build())
                .apply {
                    when (method) {
                        "GET" -> get()
                        "HEAD" -> head()
                        else -> {
                            val mediaType = headersBuilder["Content-Type"]?.toMediaTypeOrNull()
                            val body = (bodyBytes ?: ByteArray(0)).toRequestBody(mediaType)
                            when (method) {
                                "POST" -> post(body)
                                "PUT" -> put(body)
                                "PATCH" -> patch(body)
                                "DELETE" -> delete(body)
                                else -> method(method, body)
                            }
                        }
                    }
                }
            val call = if (timeoutSeconds != null && timeoutSeconds > 0) {
                httpClient.newBuilder()
                    .callTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
                    .build()
                    .newCall(requestBuilder.build())
            } else {
                httpClient.newCall(requestBuilder.build())
            }
            call.enqueue(object : Callback {
                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        val responseEncoding = str("responseEncoding") ?: ""
                        val bodyText = if (responseEncoding.equals("base64", ignoreCase = true)) {
                            Base64.encodeToString(it.body?.bytes() ?: ByteArray(0), Base64.NO_WRAP)
                        } else {
                            it.body?.string().orEmpty()
                        }
                        val headersJSON = it.headers.names().joinToString(",") { name ->
                            "${JsonPrimitive(name)}:${JsonPrimitive(it.headers[name] ?: "")}"
                        }
                        val responseJSON =
                            "{\"ok\":true,\"status\":${it.code}," +
                                "\"headers\":{$headersJSON}," +
                                "\"body\":${JsonPrimitive(bodyText).toString()}}"
                        reply(responseJSON)
                    }
                }

                override fun onFailure(call: Call, e: IOException) {
                    reply(
                        "{\"ok\":false,\"status\":0," +
                            "\"error\":${JsonPrimitive(e.message ?: "网络请求失败").toString()}}",
                    )
                }
            })
        } catch (e: Exception) {
            reply(
                "{\"ok\":false,\"status\":0," +
                    "\"error\":${JsonPrimitive(e.message ?: "请求构造失败").toString()}}",
            )
        }
    }

    private fun fireCallbackAsync(cbId: String, argJSON: String) {
        if (stopped) return
        jsExecutor.execute {
            val ctx = context ?: return@execute
            try {
                ctx.getGlobalObject().setProperty("__cbId", cbId)
                ctx.getGlobalObject().setProperty("__cbArg", argJSON)
                ctx.evaluate("__nanoFireOnce(__cbId, __cbArg)")
            } catch (e: Exception) {
                log("回调触发异常: ${e.message}")
            }
        }
    }

    // ==================== 定时器 ====================

    private fun scheduleRecurring(name: String, intervalMs: Long) {
        timerJobs.remove(name)?.cancel()
        if (intervalMs <= 0) return
        timerJobs[name] = schedulerScope.launch {
            while (isActive && !stopped) {
                delay(intervalMs)
                if (stopped) break
                fireRecurringCallbackAsync("timer:$name")
            }
        }
    }

    private fun startReaper() {
        schedulerScope.launch {
            while (isActive && !stopped) {
                delay(30_000)
                mediaProxy.reapIdleSessions()
            }
        }
    }

    // ==================== 存储 ====================

    private fun loadStorage() {
        runCatching {
            if (storageFile.isFile) {
                val obj = Globals.json.parseToJsonElement(storageFile.readText()).jsonObject
                obj.forEach { (key, value) -> storage[key] = value }
            }
        }.onFailure { log("载入 storage 失败: ${it.message}") }
    }

    private fun persistStorage() {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val tmp = java.io.File(storageFile.parentFile, storageFile.name + ".tmp")
            tmp.writeText(JsonObject(storage.toMap()).toString())
            if (storageFile.exists()) storageFile.delete()
            tmp.renameTo(storageFile)
        }.onFailure { log("写 storage 失败: ${it.message}") }
    }

    // ==================== crypto / bytes ====================

    private fun digest(alg: String, data: Any?): String {
        val algorithm = when (alg.lowercase().replace("-", "")) {
            "md5" -> "MD5"
            "sha1" -> "SHA-1"
            "sha256" -> "SHA-256"
            "sha384" -> "SHA-384"
            "sha512" -> "SHA-512"
            else -> throw Exception("不支持的摘要算法: $alg")
        }
        val bytes = when (data) {
            is String -> data.toByteArray(Charsets.UTF_8)
            is JSArray -> jsArrayToBytes(data)
            null -> ByteArray(0)
            else -> data.toString().toByteArray(Charsets.UTF_8)
        }
        return MessageDigest.getInstance(algorithm).digest(bytes)
            .joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }

    /** AES-256-GCM：密文格式 = 12 字节随机 IV + 密文 + 16 字节 tag，整体 base64 */
    private fun cryptoSeal(optionsJSON: String): String {
        val options = Globals.json.parseToJsonElement(optionsJSON).jsonObject
        val key = Base64.decode(options.str("key"), Base64.DEFAULT)
        val data = Base64.decode(options.str("data"), Base64.DEFAULT)
        val iv = ByteArray(12)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(data)
        return Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }

    private fun cryptoOpen(optionsJSON: String): String {
        val options = Globals.json.parseToJsonElement(optionsJSON).jsonObject
        val key = Base64.decode(options.str("key"), Base64.DEFAULT)
        val data = Base64.decode(options.str("data"), Base64.DEFAULT)
        if (data.size < 12 + 16) throw Exception("AES-GCM 数据长度不正确")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        val plain = cipher.doFinal(data.copyOfRange(12, data.size))
        return Base64.encodeToString(plain, Base64.NO_WRAP)
    }

    private fun cryptoRsaEncrypt(optionsJSON: String): String {
        val options = Globals.json.parseToJsonElement(optionsJSON).jsonObject
        val publicKeyPEM = options.str("publicKey")?.replace("-----BEGIN PUBLIC KEY-----", "")
            ?.replace("-----END PUBLIC KEY-----", "")?.replace(Regex("\\s"), "")
            ?: throw Exception("rsaEncrypt 缺少 publicKey")
        val data = Base64.decode(options.str("data"), Base64.DEFAULT)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(Base64.decode(publicKeyPEM, Base64.DEFAULT)))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        return Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP)
    }

    private fun gzip(bytes: ByteArray): ByteArray = java.io.ByteArrayOutputStream().use { out ->
        java.util.zip.GZIPOutputStream(out).use { it.write(bytes) }
        out.toByteArray()
    }

    private fun gunzip(bytes: ByteArray): ByteArray =
        java.util.zip.GZIPInputStream(bytes.inputStream()).use { it.readBytes() }

    /** 字符串/字节数组在 utf8 / hex / base64 编码间转换 */
    private fun bytesConvert(data: Any?, from: String, to: String): String {
        val raw = when (data) {
            is String -> when (from.lowercase()) {
                "utf8" -> data.toByteArray(Charsets.UTF_8)
                "hex" -> hexToBytes(data)
                "base64" -> Base64.decode(data, Base64.DEFAULT or Base64.URL_SAFE)
                else -> throw Exception("不支持的编码: $from")
            }

            is JSArray -> jsArrayToBytes(data)
            null -> ByteArray(0)
            else -> data.toString().toByteArray(Charsets.UTF_8)
        }
        return when (to.lowercase()) {
            "utf8" -> String(raw, Charsets.UTF_8)
            "hex" -> raw.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
            "base64" -> Base64.encodeToString(raw, Base64.NO_WRAP)
            else -> throw Exception("不支持的编码: $to")
        }
    }

    private fun jsArrayToBytes(array: JSArray): ByteArray {
        val bytes = ByteArray(array.length())
        for (i in 0 until array.length()) {
            bytes[i] = (((array.get(i) as? Number)?.toInt() ?: 0) and 0xFF).toByte()
        }
        return bytes
    }

    private fun hexToBytes(hex: String): ByteArray {
        val text = hex.trim()
        require(text.length % 2 == 0) { "hex 长度不正确" }
        return ByteArray(text.length / 2) { i ->
            ((Character.digit(text[i * 2], 16) shl 4) + Character.digit(text[i * 2 + 1], 16)).toByte()
        }
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private companion object {
        private val quickJSInitLock = Any()

        @Volatile
        private var quickJSLoaded = false

        fun quickJSInit() {
            if (quickJSLoaded) return
            synchronized(quickJSInitLock) {
                if (!quickJSLoaded) {
                    QuickJSLoader.init()
                    quickJSLoaded = true
                }
            }
        }

        /**
         * 宿主 JS 胶水层：组装 host / native 对象、一次性调用入口与回调注册表。
         * Kotlin 只通过 __done(awaitId, json) 完成阻塞调用、通过 __nanoFire* 触发回调。
         */
        val GLUE = """
(function (g) {
    "use strict";

    // ---- 回调注册表：JS 函数 → id，Kotlin 经 __nanoFire* 触发 ----
    var cbSeq = 0;
    var cbMap = new Map();
    g.__cbAdd = function (fn) { cbMap.set(++cbSeq, fn); return String(cbSeq); };
    g.__cbGet = function (id) { return cbMap.get(Number(id)); };

    function errJson(e) {
        var message = e && e.message ? String(e.message) : String(e);
        var status = e && typeof e.status === "number" ? e.status : 502;
        return JSON.stringify({ __error: message, __status: status });
    }

    // ---- host 对象（传给脚本的 start/resolve 等）----
    var host = {
        now: function () { return __nativeNow(); },
        log: function () {
            var parts = [];
            for (var i = 0; i < arguments.length; i++) parts.push(String(arguments[i]));
            __nativeLog(parts.join(" "));
        },
        randomHex: function (n) { return __nativeRandomHex(n | 0); },
        http: {
            request: function (request) {
                return new Promise(function (resolve, reject) {
                    var cbId = __cbAdd(function (responseJSON) {
                        var response;
                        try { response = JSON.parse(responseJSON); } catch (_) { response = null; }
                        if (!response || typeof response !== "object") {
                            reject(new Error("宿主返回了无效网络响应"));
                            return;
                        }
                        if (response.__httpError) {
                            reject(new Error(String(response.__httpError)));
                            return;
                        }
                        resolve(response);
                    });
                    try {
                        __nativeHttp(JSON.stringify(request), cbId);
                    } catch (e) {
                        reject(e instanceof Error ? e : new Error(String(e)));
                    }
                });
            },
        },
        scheduler: {
            every: function (name, ms, fn) {
                cbMap.set("timer:" + name, fn);
                __nativeEvery(String(name), Number(ms) | 0);
            },
            cancel: function (name) {
                cbMap.delete("timer:" + name);
                __nativeCancelEvery(String(name));
            },
            sleep: function (ms) {
                return new Promise(function (resolve) {
                    var cbId = __cbAdd(resolve);
                    __nativeSetTimeout(cbId, Math.max(0, Number(ms) | 0));
                });
            },
        },
        storage: {
            get: function (key) { return __nativeStorageGet(String(key)); },
            set: function (key, value) {
                __nativeStorageSet(String(key), JSON.stringify(value === undefined ? null : value));
            },
        },
        crypto: {
            digest: function (alg, data) { return __nativeDigest(String(alg), data); },
            seal: function (options) { return __nativeSeal(JSON.stringify(options || {})); },
            open: function (options) { return __nativeOpen(JSON.stringify(options || {})); },
            rsaEncrypt: function (options) { return __nativeRsaEncrypt(JSON.stringify(options || {})); },
            gzip: function (data) { return __nativeGzip(data); },
            gunzip: function (data) { return __nativeGunzip(data); },
        },
        bytes: {
            convert: function (data, from, to) {
                return __nativeBytesConvert(data, String(from), String(to));
            },
        },
        media: {
            openHLS: function (options) {
                var refresh = options && typeof options.refresh === "function" ? options.refresh : null;
                var rest = {};
                if (options && typeof options === "object") {
                    for (var k in options) {
                        if (Object.prototype.hasOwnProperty.call(options, k) && k !== "refresh") {
                            rest[k] = options[k];
                        }
                    }
                }
                var refreshId = refresh ? __cbAdd(refresh) : "";
                var opened = JSON.parse(__nativeMediaOpen(JSON.stringify(rest), refreshId));
                if (opened && opened.__error) throw new Error(String(opened.__error));
                return opened;
            },
            isOpen: function (sessionID) { return __nativeMediaIsOpen(String(sessionID)); },
            close: function (sessionID) { __nativeMediaClose(String(sessionID)); },
        },
    };
    g.__nanoHost = host;

    // v1 兼容：脚本直接调用 native.http(JSON, cb) / native.randomHex / native.log
    g.__nanoNative = {
        http: function (requestJSON, callback) {
            var cbId = __cbAdd(callback);
            __nativeHttp(String(requestJSON), cbId);
        },
        randomHex: function (n) { return __nativeRandomHex(n | 0); },
        log: function (message) { __nativeLog(String(message)); },
    };
    // BK 等模块以裸标识符访问 native
    try { g.native = g.__nanoNative; } catch (_) { }

    // ---- Kotlin → JS 一次性调用 ----
    function requireService() {
        if (typeof g.nanoService === "undefined" || !g.nanoService) throw new Error("脚本未注册 nanoService");
        return g.nanoService;
    }
    g.__nanoStart = function (awaitId) {
        try {
            var service = requireService();
            if (typeof service.start === "function") service.start(host);
            __done(awaitId, "{}");
        } catch (e) { __done(awaitId, errJson(e)); }
    };
    g.__nanoStop = function (awaitId) {
        try {
            if (typeof g.nanoService !== "undefined" && g.nanoService && typeof g.nanoService.stop === "function") {
                g.nanoService.stop(host);
            }
            __done(awaitId, "{}");
        } catch (e) { __done(awaitId, errJson(e)); }
    };
    g.__nanoChannels = function (awaitId) {
        Promise.resolve().then(function () { return requireService().channels(); }).then(
            function (list) { __done(awaitId, JSON.stringify(list == null ? [] : list)); },
            function (e) { __done(awaitId, errJson(e)); }
        );
    };
    g.__nanoResolve = function (awaitId, requestJSON) {
        Promise.resolve().then(function () {
            return requireService().resolve(JSON.parse(requestJSON), host);
        }).then(
            function (result) { __done(awaitId, JSON.stringify(result == null ? {} : result)); },
            function (e) { __done(awaitId, errJson(e)); }
        );
    };
    // 触发一次性回调并等待 JSON 结果（媒体会话 refresh）
    g.__nanoInvoke = function (awaitId, cbId) {
        var fn = __cbGet(cbId);
        if (!fn) { __done(awaitId, JSON.stringify({ __error: "callback missing" })); return; }
        Promise.resolve().then(fn).then(
            function (result) { __done(awaitId, JSON.stringify(result == null ? {} : result)); },
            function (e) { __done(awaitId, errJson(e)); }
        );
    };
    // 触发一次性回调（网络完成/超时定时器），参数为 JSON 文本
    g.__nanoFireOnce = function (cbId, arg) {
        var fn = cbMap.get(Number(cbId));
        cbMap.delete(Number(cbId));
        if (!fn) return;
        Promise.resolve().then(function () { return fn(arg); }).catch(function (e) {
            __nativeLog("callback error: " + (e && e.message ? e.message : e));
        });
    };
    // 触发周期回调（scheduler.every）
    g.__nanoFireEvery = function (cbId) {
        var fn = cbMap.get(String(cbId));
        if (!fn) return;
        Promise.resolve().then(function () { return fn(); }).catch(function (e) {
            __nativeLog("scheduler error: " + (e && e.message ? e.message : e));
        });
    };
    g.__nanoMediaActivity = function (eventJSON) {
        try {
            var service = typeof g.nanoService !== "undefined" ? g.nanoService : null;
            if (service && typeof service.mediaActivity === "function") {
                service.mediaActivity(JSON.parse(eventJSON));
            }
        } catch (e) {
            __nativeLog("mediaActivity error: " + (e && e.message ? e.message : e));
        }
    };
})(globalThis);
""".trimIndent()
    }
}
