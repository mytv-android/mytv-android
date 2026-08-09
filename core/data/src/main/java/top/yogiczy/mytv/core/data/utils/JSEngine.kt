package top.yogiczy.mytv.core.data.utils

import android.util.Base64
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSArray
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.JSObject
import com.whl.quickjs.wrapper.QuickJSContext
import java.io.ByteArrayInputStream
import java.net.URI
import java.nio.charset.Charset
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.LinkedHashMap
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.security.cert.CertificateFactory
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.decodeHex
import top.yogiczy.mytv.core.data.R
import top.yogiczy.mytv.core.data.network.TrustAllSSLSocketFactory
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.repositories.FileCacheRepository

class JSEngine(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Loggable("JSEngine") {

    private val scriptAssembler = JsScriptAssembler()
    private val bridgeRegistrar = JsMytvBridgeRegistrar()

    suspend fun executeJSString(jsCode: String, data: String): String =
        executeScript(
            script = scriptAssembler.build(jsCode, data),
            registerBridge = true,
        )

    suspend fun executeJSString(jsCode: String): String =
        executeScript(
            script = jsCode,
            registerBridge = false,
        )

    private suspend fun executeScript(
        script: String,
        registerBridge: Boolean,
    ): String = withContext(ioDispatcher) {
        withJsContext(registerBridge) { context ->
            context.evaluate(script)?.toString().orEmpty()
        }
    }

    private fun withJsContext(
        registerBridge: Boolean,
        block: (QuickJSContext) -> String,
    ): String {
        val context = createContext()

        try {
            if (registerBridge) {
                val globalObject = context.getGlobalObject()
                val mytvBridge = bridgeRegistrar.create(context, log)
                val ku9Bridge = bridgeRegistrar.create(context, log)
                globalObject.setProperty(MYTV_BRIDGE_NAME, mytvBridge)
                globalObject.setProperty(KU9_BRIDGE_NAME, ku9Bridge)
            }
            return block(context)
        } catch (exception: Exception) {
            if (exception is CancellationException) {
                throw exception
            }
            log.e("执行JS代码失败: ${exception.message}", exception)
            throw exception
        } finally {
            // 不手动释放 JSObject，让 context.destroy() 自动释放所有关联对象
            // 手动释放可能导致引用计数问题
            destroyContext(context)
        }
    }

    private fun createContext(): QuickJSContext = try {
        // 触发 lazy 首次访问 → 同步加载 quickjs-android .so（仅一次）。
        // 之前在 Application.onCreate 里同步 init，会让没有 JS 解析需求的用户也付出 native 加载开销。
        quickJSReady
        QuickJSContext.create()
    } catch (exception: Exception) {
        log.e("QuickJSContext.create() 异常: ${exception.message}", exception)
        throw exception
    }

    private fun destroyContext(context: QuickJSContext) {
        runCatching {
            context.destroy()
        }.onFailure {
            log.w("QuickJSContext.destroy() 异常: ${it.message}", it as? Exception ?: Exception(it))
        }
    }

    private companion object {
        const val MYTV_BRIDGE_NAME = "mytv"
        const val KU9_BRIDGE_NAME = "ku9"

        // by lazy 默认 SYNCHRONIZED；多线程并发 createContext 时只会 init 一次。
        private val quickJSReady: Unit by lazy { QuickJSLoader.init() }
    }
}

private class JsScriptAssembler {

    private val cryptoScript: String by lazy {
        Globals.resources.openRawResource(R.raw.crypto_js).bufferedReader().use { it.readText() }
    }

    private val compatibilityScript: String by lazy {
        Ku9CompatibilityScript.create()
    }

    fun build(jsCode: String, data: String): String {
        val serializedData = Globals.json.encodeToString(data)
        val invocationArg = when (detectScriptMode(jsCode)) {
            JsScriptMode.KU9 -> "item"
            JsScriptMode.MYTV -> "rawData"
        }
        // 用户代码放在最上面，这样错误行号直接对应用户代码
        return """
            $jsCode

            $cryptoScript
            $compatibilityScript

            (function () {
                if (typeof main !== 'function') {
                    throw new Error('main is not defined');
                }
                const rawData = $serializedData;
                const item = __ku9CreateItem(rawData);
                globalThis.item = item;
                globalThis.data = rawData;
                const result = main($invocationArg);
                if (typeof globalThis.__ku9NormalizeMainResult === 'function') {
                    return globalThis.__ku9NormalizeMainResult(result);
                }
                return typeof result === 'string' ? result : JSON.stringify(result);
            })();
        """.trimIndent()
    }

    private fun detectScriptMode(jsCode: String): JsScriptMode {
        val normalizedCode = jsCode.lowercase(Locale.ROOT)
        if (normalizedCode.contains("ku9.")) {
            return JsScriptMode.KU9
        }
        if (Regex("""require\s*\(\s*['\"]jsencrypt['\"]\s*\)""").containsMatchIn(normalizedCode)) {
            return JsScriptMode.KU9
        }
        if (Regex("""console\s*\.\s*log\s*\(""").containsMatchIn(normalizedCode)) {
            return JsScriptMode.KU9
        }
        if (normalizedCode.contains("mytv.")) {
            return JsScriptMode.MYTV
        }
        if (Regex("""function\s+parseitem\s*\(""").containsMatchIn(normalizedCode)) {
            return JsScriptMode.MYTV
        }

        val mainParameter = Regex("""function\s+main\s*\(\s*([A-Za-z_$][A-Za-z0-9_$]*)""")
            .find(jsCode)
            ?.groupValues
            ?.getOrNull(1)
            ?.lowercase(Locale.ROOT)

        if (
            mainParameter == "item" &&
            Regex("""\bitem\s*\.\s*(id|url|params|raw)\b""").containsMatchIn(normalizedCode)
        ) {
            return JsScriptMode.KU9
        }
        if (mainParameter in setOf("data", "input", "sdata", "query")) {
            return JsScriptMode.MYTV
        }
        return JsScriptMode.MYTV
    }

    private enum class JsScriptMode {
        MYTV,
        KU9,
    }
}

private class JsMytvBridgeRegistrar {

    private val httpBridge = JsHttpBridge()
    private val fileBridge = JsFileBridge()
    private val uriBridge = JsUriBridge()
    private val cacheBridge = JsCacheBridge()
    private val cryptoBridge = JsCryptoBridge()
    private val timeBridge = JsTimeBridge()
    private val webSocketBridge = JsWebSocketBridge()

    fun create(
        context: QuickJSContext,
        log: Logger,
    ): JSObject = context.createNewJSObject().apply {
        setProperty("log", JSCallFunction { args ->
            val message = args.getOrNull(0)?.toString().orEmpty()
            log.i("JSLog: $message")
            null
        })
        setProperty("fetch", JSCallFunction { args ->
            val url = args.getOrNull(0)?.toString() ?: throw Exception("URL is required")
            httpBridge.fetch(url)
        })
        setProperty("request", JSCallFunction { args ->
            val url = args.getOrNull(0)?.toString() ?: throw Exception("URL is required")
            val method = args.getOrNull(1)?.toString()?.uppercase().orEmpty().ifBlank { "GET" }
            val headers = (args.getOrNull(2) as? JSArray).toHeaders()
            val body = args.getOrNull(3)?.toString()
            val redirect = args.getOrNull(4).toBooleanArg(true)
            httpBridge.request(context, url, method, headers, body, redirect)
        })
        setProperty("post", JSCallFunction { args ->
            val url = args.getOrNull(0)?.toString() ?: throw Exception("URL is required")
            val headers = (args.getOrNull(1) as? JSArray).toHeaders()
            val body = args.getOrNull(2)?.toString() ?: throw Exception("Body is required")
            httpBridge.post(url, headers, body)
        })
        setProperty("get", JSCallFunction { args ->
            val url = args.getOrNull(0)?.toString() ?: throw Exception("URL is required")
            val headers = (args.getOrNull(1) as? JSArray).toHeaders()
            httpBridge.get(url, headers)
        })
        setProperty("fileExists", JSCallFunction { args ->
            val filePath = args.getOrNull(0)?.toString() ?: throw Exception("File path is required")
            val timeout = args.getOrNull(1)?.toString()?.toLongOrNull() ?: -1L
            fileBridge.exists(filePath, timeout)
        })
        setProperty("readFile", JSCallFunction { args ->
            val filePath = args.getOrNull(0)?.toString() ?: throw Exception("File path is required")
            fileBridge.read(filePath)
        })
        setProperty("writeFile", JSCallFunction { args ->
            val filePath = args.getOrNull(0)?.toString() ?: throw Exception("File path is required")
            val content = args.getOrNull(1)?.toString() ?: throw Exception("Content is required")
            fileBridge.write(filePath, content)
            0
        })
        setProperty("Uri", JSCallFunction { args ->
            val uriString = args.getOrNull(0)?.toString() ?: throw Exception("URI string is required")
            uriBridge.create(context, uriString)
        })
        setProperty("setCache", JSCallFunction { args ->
            val key = args.getOrNull(0)?.toString() ?: throw Exception("Key is required")
            val data = args.getOrNull(1)?.toString() ?: throw Exception("Data is required")
            val ttlMillis = args.getOrNull(2).toLongArg(0L)
            cacheBridge.set(key, data, ttlMillis)
            0
        })
        setProperty("getCache", JSCallFunction { args ->
            val key = args.getOrNull(0)?.toString() ?: throw Exception("Key is required")
            cacheBridge.get(key)
        })
        setProperty("encodeBase64", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            cryptoBridge.encodeBase64(data)
        })
        setProperty("decodeBase64", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            cryptoBridge.decodeBase64(data)
        })
        setProperty("md5", JSCallFunction { args ->
            cryptoBridge.hash(args.getOrNull(0)?.toString().orEmpty(), "MD5")
        })
        setProperty("sha1", JSCallFunction { args ->
            cryptoBridge.hash(args.getOrNull(0)?.toString().orEmpty(), "SHA-1")
        })
        setProperty("sha256", JSCallFunction { args ->
            cryptoBridge.hash(args.getOrNull(0)?.toString().orEmpty(), "SHA-256")
        })
        setProperty("sha512", JSCallFunction { args ->
            cryptoBridge.hash(args.getOrNull(0)?.toString().orEmpty(), "SHA-512")
        })
        setProperty("rsaEncrypt", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            val publicKeyPem = args.getOrNull(1)?.toString() ?: throw Exception("Public key is required")
            cryptoBridge.rsaEncrypt(data, publicKeyPem)
        })
        setProperty("rsaDecrypt", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            val privateKeyPem = args.getOrNull(1)?.toString() ?: throw Exception("Private key is required")
            cryptoBridge.rsaDecrypt(data, privateKeyPem)
        })
        setProperty("rsaSign", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            val privateKeyPem = args.getOrNull(1)?.toString() ?: throw Exception("Private key is required")
            val digestName = args.getOrNull(2)?.toString()
            cryptoBridge.rsaSign(data, privateKeyPem, digestName)
        })
        setProperty("rsaVerify", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            val signature = args.getOrNull(1)?.toString().orEmpty()
            val publicKeyPem = args.getOrNull(2)?.toString() ?: throw Exception("Public key is required")
            val digestName = args.getOrNull(3)?.toString()
            cryptoBridge.rsaVerify(data, signature, publicKeyPem, digestName)
        })
        setProperty("opensslEncrypt", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            val encryptType = args.getOrNull(1)?.toString() ?: throw Exception("Encrypt type is required")
            val key = args.getOrNull(2)?.toString() ?: throw Exception("Key is required")
            val outputType = args.getOrNull(3).toIntArg(0)
            val iv = args.getOrNull(4)?.toString()
            cryptoBridge.opensslEncrypt(data, encryptType, key, outputType, iv)
        })
        setProperty("opensslDecrypt", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            val decryptType = args.getOrNull(1)?.toString() ?: throw Exception("Decrypt type is required")
            val key = args.getOrNull(2)?.toString() ?: throw Exception("Key is required")
            val inputType = args.getOrNull(3).toIntArg(0)
            val iv = args.getOrNull(4)?.toString()
            cryptoBridge.opensslDecrypt(data, decryptType, key, inputType, iv)
        })
        setProperty("rc4Encrypt", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            val key = args.getOrNull(1)?.toString() ?: throw Exception("Key is required")
            val inputFormat = args.getOrNull(2).toIntArg(0)
            val outputFormat = args.getOrNull(3).toIntArg(0)
            val charset = args.getOrNull(4)?.toString() ?: "UTF-8"
            cryptoBridge.rc4Encrypt(data, key, inputFormat, outputFormat, charset)
        })
        setProperty("rc4Decrypt", JSCallFunction { args ->
            val data = args.getOrNull(0)?.toString().orEmpty()
            val key = args.getOrNull(1)?.toString() ?: throw Exception("Key is required")
            val inputFormat = args.getOrNull(2).toIntArg(0)
            val outputFormat = args.getOrNull(3).toIntArg(0)
            val charset = args.getOrNull(4)?.toString() ?: "UTF-8"
            cryptoBridge.rc4Decrypt(data, key, inputFormat, outputFormat, charset)
        })
        setProperty("toTimestamp", JSCallFunction { args ->
            val dateStr = args.getOrNull(0)?.toString() ?: throw Exception("Date string is required")
            val inputFormat = args.getOrNull(1)?.toString() ?: throw Exception("Input format is required")
            val timezone = args.getOrNull(2)?.toString()
            timeBridge.toTimestamp(dateStr, inputFormat, timezone)
        })
        setProperty("toDate", JSCallFunction { args ->
            val timestamp = args.getOrNull(0).toLongArg(0L)
            val outputFormat = args.getOrNull(1)?.toString() ?: throw Exception("Output format is required")
            val timezone = args.getOrNull(2)?.toString()
            timeBridge.toDate(timestamp, outputFormat, timezone)
        })
        setProperty("formatDateTime", JSCallFunction { args ->
            val dateStr = args.getOrNull(0)?.toString() ?: throw Exception("Date string is required")
            val inputFormat = args.getOrNull(1)?.toString() ?: throw Exception("Input format is required")
            val outputFormat = args.getOrNull(2)?.toString() ?: throw Exception("Output format is required")
            val daysOffset = args.getOrNull(3).toIntArg(0)
            val inputTimezone = args.getOrNull(4)?.toString()
            val outputTimezone = args.getOrNull(5)?.toString()
            timeBridge.formatDateTime(dateStr, inputFormat, outputFormat, daysOffset, inputTimezone, outputTimezone)
        })
        setProperty("websocket", JSCallFunction {
            webSocketBridge.create(context)
        })
    }

    private fun JSArray?.toHeaders(): Map<String, String> {
        if (this == null) return emptyMap()

        val headers = LinkedHashMap<String, String>()
        for (index in 0 until length()) {
            val rawHeader = get(index)?.toString() ?: continue
            val separatorIndex = rawHeader.indexOf(':')
            if (separatorIndex <= 0) continue

            val key = rawHeader.substring(0, separatorIndex).trim()
            val value = rawHeader.substring(separatorIndex + 1).trim()
            if (key.isNotEmpty()) {
                headers[key] = value
            }
        }
        return headers
    }

    private fun Any?.toBooleanArg(default: Boolean): Boolean {
        return when (this) {
            is Boolean -> this
            is Number -> this.toInt() != 0
            is String -> this.toBooleanStrictOrNull() ?: default
            else -> default
        }
    }

    private fun Any?.toLongArg(default: Long): Long {
        return when (this) {
            is Number -> this.toLong()
            is String -> this.toLongOrNull() ?: default
            else -> default
        }
    }

    private fun Any?.toIntArg(default: Int): Int {
        return when (this) {
            is Number -> this.toInt()
            is String -> this.toIntOrNull() ?: default
            else -> default
        }
    }
}

private class JsHttpBridge {

    fun fetch(url: String): String {
        return try {
            execute(url).body
        } catch (exception: Exception) {
            throw Exception("Failed to fetch data from $url: ${exception.message}", exception)
        }
    }

    fun get(
        url: String,
        headers: Map<String, String>,
    ): String {
        return try {
            execute(url, method = "GET", headers = headers).body
        } catch (exception: Exception) {
            throw Exception("Failed to get data from $url: ${exception.message}", exception)
        }
    }

    fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): String {
        return try {
            execute(url, method = "POST", headers = headers, body = body).body
        } catch (exception: Exception) {
            throw Exception("Failed to post data to $url: ${exception.message}", exception)
        }
    }

    fun request(
        context: QuickJSContext,
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        followRedirects: Boolean,
    ): JSObject {
        return try {
            val response = execute(
                url = url,
                method = method,
                headers = headers,
                body = body,
                followRedirects = followRedirects,
            )
            context.createNewJSObject().apply {
                setProperty("body", response.body)
                setProperty("code", response.code)
                setProperty("headers", response.headersText)
                setProperty("headersText", response.headersText)
                setProperty("message", response.message)
                setProperty("furl", response.furl)
            }
        } catch (exception: Exception) {
            throw Exception("Failed to $method data to $url: ${exception.message}", exception)
        }
    }

    private fun execute(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        followRedirects: Boolean = true,
    ): JsHttpResponse {
        return if (url.isLocalUri()) {
            executeLocal(url)
        } else {
            executeRemote(url, method, headers, body, followRedirects)
        }
    }

    private fun executeLocal(url: String): JsHttpResponse = runBlocking {
        url.request(Globals.context) { responseBody ->
            JsHttpResponse(
                body = responseBody.string(),
                code = 200,
                headersText = "",
                message = "OK",
                furl = url,
            )
        } ?: JsHttpResponse.EMPTY
    }

    private fun executeRemote(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        followRedirects: Boolean,
    ): JsHttpResponse {
        val client = createRemoteClient(followRedirects)
        val request = Request.Builder()
            .url(url)
            .applyHeaders(headers)
            .applyMethod(method, body, headers)
            .build()

        client.newCall(request).execute().use { response ->
            return JsHttpResponse(
                body = response.body?.string().orEmpty(),
                code = response.code,
                headersText = response.headers.joinToString("\n") { header ->
                    header.first + ": " + header.second
                },
                message = response.message,
                furl = response.request.url.toString(),
            )
        }
    }

    private fun String.isLocalUri(): Boolean {
        return startsWith(ASSET_PREFIX, ignoreCase = true) ||
            startsWith(FILE_PREFIX, ignoreCase = true) ||
            startsWith(CONTENT_PREFIX, ignoreCase = true)
    }

    private fun Request.Builder.applyHeaders(headers: Map<String, String>): Request.Builder = apply {
        headers.forEach { (key, value) ->
            if (key.equals("Content-Type", ignoreCase = true)) return@forEach
            addHeader(key, value)
        }
    }

    private fun Request.Builder.applyMethod(
        method: String,
        body: String?,
        headers: Map<String, String> = emptyMap(),
    ): Request.Builder {
        val normalizedMethod = method.uppercase()
        val bodyMediaType = headers.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value
            ?.toMediaTypeOrNull()
            ?: JSON_MEDIA_TYPE
        return when (normalizedMethod) {
            "GET" -> get()
            "HEAD" -> head()
            "POST" -> post(body.orEmpty().toRequestBody(bodyMediaType))
            else -> method(normalizedMethod, body?.toRequestBody(bodyMediaType))
        }
    }

    private fun createRemoteClient(followRedirects: Boolean): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .cookieJar(okhttp3.JavaNetCookieJar(java.net.CookieManager()))
            .sslSocketFactory(
                TrustAllSSLSocketFactory.sslSocketFactory,
                TrustAllSSLSocketFactory.trustManager,
            )
            .hostnameVerifier { _, _ -> true }
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)

        val customDns = SP.getString("VIDEO_PLAYER_DNS", "")
        if (customDns.isNotBlank()) {
            builder.dns(okhttp3.Dns { hostname ->
                try {
                    val resolver = org.xbill.DNS.SimpleResolver(customDns)
                    resolver.setTimeout(3)
                    val lookup = org.xbill.DNS.Lookup(hostname, org.xbill.DNS.Type.A)
                    lookup.setResolver(resolver)
                    val records = lookup.run()
                    if (lookup.result == org.xbill.DNS.Lookup.SUCCESSFUL && records != null) {
                        val addresses = records
                            .filterIsInstance<org.xbill.DNS.ARecord>()
                            .map { it.address }
                        if (addresses.isNotEmpty()) {
                            return@Dns addresses
                        }
                    }
                } catch (exception: Exception) {
                    Logger.create("JSEngine").e("DNS resolve exception", exception)
                }
                okhttp3.Dns.SYSTEM.lookup(hostname)
            })
        }

        return builder.build()
    }

    private data class JsHttpResponse(
        val body: String,
        val code: Int,
        val headersText: String,
        val message: String,
        val furl: String,
    ) {
        companion object {
            val EMPTY = JsHttpResponse(
                body = "",
                code = 0,
                headersText = "",
                message = "",
                furl = "",
            )
        }
    }

    private companion object {
        const val ASSET_PREFIX = "file:///android_asset/"
        const val FILE_PREFIX = "file://"
        const val CONTENT_PREFIX = "content://"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaTypeOrNull()
    }
}

private class JsFileBridge {

    fun exists(
        filePath: String,
        timeout: Long,
    ): Boolean = runBlocking {
        JSEngineCacheRepository(filePath).exists(timeout)
    }

    fun read(filePath: String): String? = runBlocking {
        JSEngineCacheRepository(filePath).get()
    }

    fun write(
        filePath: String,
        content: String,
    ) = runBlocking {
        JSEngineCacheRepository(filePath).set(content)
    }
}

private class JsUriBridge {

    fun create(
        context: QuickJSContext,
        uriString: String,
    ): JSObject {
        val uri = URI(uriString)
        return context.createNewJSObject().apply {
            setProperty("Scheme", uri.scheme)
            setProperty("SchemeSpecificPart", uri.schemeSpecificPart)
            setProperty("Authority", uri.authority)
            setProperty("RawUserInfo", uri.rawUserInfo)
            setProperty("Host", uri.host)
            setProperty("Port", uri.port)
            setProperty("Path", uri.path)
            setProperty("Query", uri.query)
            setProperty("Fragment", uri.fragment)
            setProperty("UserInfo", uri.rawUserInfo.orEmpty())
            setProperty(
                "FullPath",
                buildString {
                    append(uri.path.orEmpty())
                    if (!uri.query.isNullOrEmpty()) append('?').append(uri.query)
                    if (!uri.fragment.isNullOrEmpty()) append('#').append(uri.fragment)
                },
            )
        }
    }
}

private class JsCacheBridge {

    fun set(
        key: String,
        data: String,
        ttlMillis: Long,
    ) {
        val expiresAt = if (ttlMillis <= 0) 0L else System.currentTimeMillis() + ttlMillis
        SP.putString(
            cacheKey(key),
            Globals.json.encodeToString(Ku9CacheEntry(data = data, expiresAt = expiresAt)),
        )
    }

    fun get(key: String): String? {
        val rawValue = SP.getString(cacheKey(key), "")
        if (rawValue.isBlank()) {
            return null
        }

        val cacheEntry = runCatching {
            Globals.json.decodeFromString<Ku9CacheEntry>(rawValue)
        }.getOrElse {
            SP.remove(cacheKey(key))
            return null
        }

        if (cacheEntry.expiresAt > 0 && System.currentTimeMillis() > cacheEntry.expiresAt) {
            SP.remove(cacheKey(key))
            return null
        }

        return cacheEntry.data
    }

    private fun cacheKey(key: String): String {
        return CACHE_PREFIX + MessageDigest.getInstance("MD5")
            .digest(key.toByteArray(Charsets.UTF_8))
            .toHexString()
    }

    @Serializable
    private data class Ku9CacheEntry(
        val data: String,
        val expiresAt: Long,
    )

    private companion object {
        const val CACHE_PREFIX = "KU9_CACHE_"
    }
}

private class JsCryptoBridge {

    private val rsaKeyFactory: KeyFactory by lazy {
        KeyFactory.getInstance("RSA")
    }

    fun encodeBase64(data: String): String {
        return Base64.encodeToString(data.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    fun decodeBase64(data: String): String {
        return String(Base64.decode(data, Base64.DEFAULT), Charsets.UTF_8)
    }

    fun hash(
        data: String,
        algorithm: String,
    ): String {
        return MessageDigest.getInstance(algorithm)
            .digest(data.toByteArray(Charsets.UTF_8))
            .toHexString()
    }

    fun rsaEncrypt(
        data: String,
        publicKeyPem: String,
    ): String {
        val cipher = Cipher.getInstance(RSA_CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, parsePublicKey(publicKeyPem))
        val encrypted = cipher.doFinal(data.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    fun rsaDecrypt(
        data: String,
        privateKeyPem: String,
    ): String {
        val cipher = Cipher.getInstance(RSA_CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, parsePrivateKey(privateKeyPem))
        val decrypted = cipher.doFinal(Base64.decode(data, Base64.DEFAULT))
        return String(decrypted, Charsets.UTF_8)
    }

    fun rsaSign(
        data: String,
        privateKeyPem: String,
        digestName: String?,
    ): String {
        val signature = Signature.getInstance(resolveRsaSignatureAlgorithm(digestName)).apply {
            initSign(parsePrivateKey(privateKeyPem))
            update(data.toByteArray(Charsets.UTF_8))
        }
        return Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
    }

    fun rsaVerify(
        data: String,
        signature: String,
        publicKeyPem: String,
        digestName: String?,
    ): Boolean {
        val verifier = Signature.getInstance(resolveRsaSignatureAlgorithm(digestName)).apply {
            initVerify(parsePublicKey(publicKeyPem))
            update(data.toByteArray(Charsets.UTF_8))
        }
        return verifier.verify(Base64.decode(signature, Base64.DEFAULT))
    }

    fun opensslEncrypt(
        data: String,
        encryptType: String,
        key: String,
        outputType: Int,
        iv: String?,
    ): String {
        val cipherConfig = parseCipherConfig(encryptType)
        val cipher = buildCipher(Cipher.ENCRYPT_MODE, cipherConfig, key, iv)
        val encrypted = cipher.doFinal(data.toByteArray(Charsets.UTF_8))
        return encodeBytes(encrypted, outputType)
    }

    fun opensslDecrypt(
        data: String,
        decryptType: String,
        key: String,
        inputType: Int,
        iv: String?,
    ): String {
        val cipherConfig = parseCipherConfig(decryptType)
        val cipher = buildCipher(Cipher.DECRYPT_MODE, cipherConfig, key, iv)
        val decrypted = cipher.doFinal(decodeBytes(data, inputType))
        return String(decrypted, Charsets.UTF_8)
    }

    fun rc4Encrypt(
        data: String,
        key: String,
        inputFormat: Int,
        outputFormat: Int,
        charsetName: String,
    ): String {
        return rc4Process(
            data = data,
            key = key,
            inputFormat = inputFormat,
            outputFormat = outputFormat,
            charsetName = charsetName,
            mode = Cipher.ENCRYPT_MODE,
        )
    }

    fun rc4Decrypt(
        data: String,
        key: String,
        inputFormat: Int,
        outputFormat: Int,
        charsetName: String,
    ): String {
        return rc4Process(
            data = data,
            key = key,
            inputFormat = inputFormat,
            outputFormat = outputFormat,
            charsetName = charsetName,
            mode = Cipher.DECRYPT_MODE,
        )
    }

    private fun rc4Process(
        data: String,
        key: String,
        inputFormat: Int,
        outputFormat: Int,
        charsetName: String,
        mode: Int,
    ): String {
        val charset = runCatching {
            Charset.forName(charsetName.ifBlank { "UTF-8" })
        }.getOrDefault(Charsets.UTF_8)
        val cipher = runCatching {
            Cipher.getInstance("RC4")
        }.getOrElse {
            Cipher.getInstance("ARCFOUR")
        }
        val secretKey = SecretKeySpec(key.toByteArray(charset), cipher.algorithm)
        cipher.init(mode, secretKey)

        val sourceBytes = if (inputFormat == 1) {
            data.hexToBytes()
        } else {
            data.toByteArray(charset)
        }
        val resultBytes = cipher.doFinal(sourceBytes)
        return if (outputFormat == 1) {
            resultBytes.toHexString()
        } else {
            String(resultBytes, charset)
        }
    }

    private fun buildCipher(
        mode: Int,
        config: CipherConfig,
        key: String,
        iv: String?,
    ): Cipher {
        val cipher = Cipher.getInstance(config.transformation)
        val secretKey = SecretKeySpec(key.toByteArray(Charsets.UTF_8).copyOf(config.keySizeBytes), config.algorithm)
        if (config.requiresIv) {
            val ivSpec = IvParameterSpec((iv ?: "").toByteArray(Charsets.UTF_8).copyOf(config.ivSizeBytes))
            cipher.init(mode, secretKey, ivSpec)
        } else {
            cipher.init(mode, secretKey)
        }
        return cipher
    }

    private fun parseCipherConfig(type: String): CipherConfig {
        val parts = type.uppercase(Locale.ROOT).split("-")
        if (parts.isEmpty() || parts[0] != "AES") {
            throw IllegalArgumentException("Unsupported cipher type: $type")
        }

        val keySizeBits = parts.getOrNull(1)?.toIntOrNull() ?: 128
        val mode = parts.getOrNull(2) ?: "CBC"
        val padding = when (mode) {
            "CFB", "CTR", "OFB" -> "NoPadding"
            else -> "PKCS5Padding"
        }

        return CipherConfig(
            algorithm = "AES",
            transformation = "AES/$mode/$padding",
            keySizeBytes = keySizeBits / 8,
            requiresIv = mode != "ECB",
            ivSizeBytes = 16,
        )
    }

    private fun encodeBytes(
        data: ByteArray,
        format: Int,
    ): String {
        return if (format == 1) {
            data.toHexString()
        } else {
            Base64.encodeToString(data, Base64.NO_WRAP)
        }
    }

    private fun decodeBytes(
        data: String,
        format: Int,
    ): ByteArray {
        return if (format == 1) {
            data.hexToBytes()
        } else {
            Base64.decode(data, Base64.DEFAULT)
        }
    }

    private fun parsePublicKey(pem: String): PublicKey {
        val pemContent = parsePem(pem)
        return when (pemContent.type) {
            "PUBLIC KEY" -> rsaKeyFactory.generatePublic(X509EncodedKeySpec(pemContent.derBytes))
            "RSA PUBLIC KEY" -> rsaKeyFactory.generatePublic(X509EncodedKeySpec(wrapPkcs1PublicKey(pemContent.derBytes)))
            "CERTIFICATE" -> CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(pemContent.derBytes))
                .publicKey
            "PRIVATE KEY", "RSA PRIVATE KEY" -> derivePublicKey(parsePrivateKey(pem))
            else -> throw IllegalArgumentException("Unsupported RSA public key type: ${pemContent.type}")
        }
    }

    private fun parsePrivateKey(pem: String): PrivateKey {
        val pemContent = parsePem(pem)
        val keyBytes = when (pemContent.type) {
            "PRIVATE KEY" -> pemContent.derBytes
            "RSA PRIVATE KEY" -> wrapPkcs1PrivateKey(pemContent.derBytes)
            else -> throw IllegalArgumentException("Unsupported RSA private key type: ${pemContent.type}")
        }
        return rsaKeyFactory.generatePrivate(PKCS8EncodedKeySpec(keyBytes))
    }

    private fun derivePublicKey(privateKey: PrivateKey): PublicKey {
        val rsaPrivateKey = privateKey as? RSAPrivateCrtKey
            ?: throw IllegalArgumentException("Unable to derive public key from private key type")
        return rsaKeyFactory.generatePublic(
            RSAPublicKeySpec(rsaPrivateKey.modulus, rsaPrivateKey.publicExponent),
        )
    }

    private fun parsePem(pem: String): PemContent {
        val normalizedPem = pem
            .replace("\\n", "\n")
            .trim()
        val type = Regex("-----BEGIN ([A-Z ]+)-----")
            .find(normalizedPem)
            ?.groupValues
            ?.getOrNull(1)
            ?: throw IllegalArgumentException("Invalid PEM content")
        val payload = normalizedPem
            .lineSequence()
            .filterNot { it.startsWith("-----") }
            .joinToString(separator = "")
            .trim()
        if (payload.isBlank()) {
            throw IllegalArgumentException("PEM payload is empty")
        }
        return PemContent(
            type = type,
            derBytes = Base64.decode(payload, Base64.DEFAULT),
        )
    }

    private fun wrapPkcs1PrivateKey(pkcs1Bytes: ByteArray): ByteArray {
        val version = byteArrayOf(0x02, 0x01, 0x00)
        return derSequence(version, RSA_ALGORITHM_IDENTIFIER, derOctetString(pkcs1Bytes))
    }

    private fun wrapPkcs1PublicKey(pkcs1Bytes: ByteArray): ByteArray {
        return derSequence(RSA_ALGORITHM_IDENTIFIER, derBitString(pkcs1Bytes))
    }

    private fun derSequence(vararg elements: ByteArray): ByteArray {
        return derEncode(SEQUENCE_TAG, elements.fold(ByteArray(0)) { acc, bytes -> acc + bytes })
    }

    private fun derOctetString(content: ByteArray): ByteArray {
        return derEncode(OCTET_STRING_TAG, content)
    }

    private fun derBitString(content: ByteArray): ByteArray {
        return derEncode(BIT_STRING_TAG, byteArrayOf(0x00) + content)
    }

    private fun derEncode(
        tag: Int,
        content: ByteArray,
    ): ByteArray {
        return byteArrayOf(tag.toByte()) + derLength(content.size) + content
    }

    private fun derLength(length: Int): ByteArray {
        if (length < 0x80) {
            return byteArrayOf(length.toByte())
        }
        var value = length
        val bytes = mutableListOf<Byte>()
        while (value > 0) {
            bytes.add(0, (value and 0xff).toByte())
            value = value ushr 8
        }
        return byteArrayOf((0x80 or bytes.size).toByte()) + bytes.toByteArray()
    }

    private fun resolveRsaSignatureAlgorithm(digestName: String?): String {
        return when (digestName.orEmpty().trim().lowercase(Locale.ROOT)) {
            "md5", "md5withrsa" -> "MD5withRSA"
            "sha1", "sha-1", "sha1withrsa" -> "SHA1withRSA"
            "sha224", "sha-224", "sha224withrsa" -> "SHA224withRSA"
            "sha256", "sha-256", "sha256withrsa", "" -> "SHA256withRSA"
            "sha384", "sha-384", "sha384withrsa" -> "SHA384withRSA"
            "sha512", "sha-512", "sha512withrsa" -> "SHA512withRSA"
            else -> "SHA256withRSA"
        }
    }

    private data class CipherConfig(
        val algorithm: String,
        val transformation: String,
        val keySizeBytes: Int,
        val requiresIv: Boolean,
        val ivSizeBytes: Int,
    )

    private data class PemContent(
        val type: String,
        val derBytes: ByteArray,
    )

    private companion object {
        const val RSA_CIPHER_TRANSFORMATION = "RSA/ECB/PKCS1Padding"
        const val SEQUENCE_TAG = 0x30
        const val OCTET_STRING_TAG = 0x04
        const val BIT_STRING_TAG = 0x03
        val RSA_ALGORITHM_IDENTIFIER = byteArrayOf(
            0x30,
            0x0d,
            0x06,
            0x09,
            0x2a,
            0x86.toByte(),
            0x48,
            0x86.toByte(),
            0xf7.toByte(),
            0x0d,
            0x01,
            0x01,
            0x01,
            0x05,
            0x00,
        )
    }
}

private class JsTimeBridge {

    fun toTimestamp(
        dateStr: String,
        inputFormat: String,
        timezone: String?,
    ): Long {
        val formatter = SimpleDateFormat(inputFormat, Locale.getDefault()).apply {
            isLenient = false
            if (!timezone.isNullOrBlank()) {
                timeZone = TimeZone.getTimeZone(timezone)
            }
        }
        return formatter.parse(dateStr)?.time
            ?: throw IllegalArgumentException("Failed to parse date: $dateStr")
    }

    fun toDate(
        timestamp: Long,
        outputFormat: String,
        timezone: String?,
    ): String {
        return SimpleDateFormat(outputFormat, Locale.getDefault()).apply {
            if (!timezone.isNullOrBlank()) {
                timeZone = TimeZone.getTimeZone(timezone)
            }
        }.format(Date(timestamp))
    }

    fun formatDateTime(
        dateStr: String,
        inputFormat: String,
        outputFormat: String,
        daysOffset: Int,
        inputTimezone: String?,
        outputTimezone: String?,
    ): String {
        val parser = SimpleDateFormat(inputFormat, Locale.getDefault()).apply {
            isLenient = false
            if (!inputTimezone.isNullOrBlank()) {
                timeZone = TimeZone.getTimeZone(inputTimezone)
            }
        }
        val date = parser.parse(dateStr)
            ?: throw IllegalArgumentException("Failed to parse date: $dateStr")
        val calendar = Calendar.getInstance(
            if (!inputTimezone.isNullOrBlank()) TimeZone.getTimeZone(inputTimezone) else TimeZone.getDefault(),
        ).apply {
            time = date
            add(Calendar.DAY_OF_MONTH, daysOffset)
        }
        return SimpleDateFormat(outputFormat, Locale.getDefault()).apply {
            if (!outputTimezone.isNullOrBlank()) {
                timeZone = TimeZone.getTimeZone(outputTimezone)
            }
        }.format(calendar.time)
    }
}

private class JsWebSocketBridge {

    fun create(context: QuickJSContext): JSObject {
        return context.createNewJSObject().apply {
            setProperty("connect", JSCallFunction { args ->
                val url = args.getOrNull(0)?.toString() ?: throw Exception("URL is required")
                val headers = (args.getOrNull(1) as? JSArray).toHeaders()
                val name = args.getOrNull(2)?.toString() ?: throw Exception("Name is required")
                manager.connect(name, url, headers)
                createConnectionObject(context, name)
            })
            setProperty("get", JSCallFunction { args ->
                val name = args.getOrNull(0)?.toString() ?: throw Exception("Name is required")
                if (manager.has(name)) createConnectionObject(context, name) else null
            })
            setProperty("has", JSCallFunction { args ->
                val name = args.getOrNull(0)?.toString() ?: throw Exception("Name is required")
                manager.has(name)
            })
        }
    }

    private fun createConnectionObject(
        context: QuickJSContext,
        name: String,
    ): JSObject {
        return context.createNewJSObject().apply {
            setProperty("send", JSCallFunction { args ->
                val message = args.getOrNull(0)?.toString().orEmpty()
                val hex = args.getOrNull(1).toBooleanArg(false)
                manager.send(name, message, hex)
                0
            })
            setProperty("close", JSCallFunction { args ->
                val code = args.getOrNull(0).toIntArg(1000)
                val reason = args.getOrNull(1)?.toString().orEmpty()
                manager.close(name, code, reason)
                0
            })
            setProperty("task", JSCallFunction { args ->
                val taskName = args.getOrNull(0)?.toString() ?: throw Exception("Task name is required")
                val message = args.getOrNull(1)?.toString().orEmpty()
                val periodMillis = args.getOrNull(2).toLongArg(0L)
                val hex = args.getOrNull(3).toBooleanArg(false)
                manager.schedule(name, taskName, message, periodMillis, hex)
                0
            })
            setProperty("removetask", JSCallFunction { args ->
                val taskName = args.getOrNull(0)?.toString() ?: throw Exception("Task name is required")
                manager.removeTask(name, taskName)
                0
            })
            setProperty("message", JSCallFunction {
                manager.lastMessage(name)
            })
            setProperty("status", JSCallFunction {
                manager.status(name)
            })
            setProperty("log", JSCallFunction {
                manager.log(name)
            })
        }
    }

    private fun JSArray?.toHeaders(): Map<String, String> {
        if (this == null) return emptyMap()

        val headers = LinkedHashMap<String, String>()
        for (index in 0 until length()) {
            val rawHeader = get(index)?.toString() ?: continue
            val separatorIndex = rawHeader.indexOf(':')
            if (separatorIndex <= 0) continue
            val key = rawHeader.substring(0, separatorIndex).trim()
            val value = rawHeader.substring(separatorIndex + 1).trim()
            if (key.isNotEmpty()) {
                headers[key] = value
            }
        }
        return headers
    }

    private fun Any?.toBooleanArg(default: Boolean): Boolean {
        return when (this) {
            is Boolean -> this
            is Number -> this.toInt() != 0
            is String -> this.toBooleanStrictOrNull() ?: default
            else -> default
        }
    }

    private fun Any?.toLongArg(default: Long): Long {
        return when (this) {
            is Number -> this.toLong()
            is String -> this.toLongOrNull() ?: default
            else -> default
        }
    }

    private fun Any?.toIntArg(default: Int): Int {
        return when (this) {
            is Number -> this.toInt()
            is String -> this.toIntOrNull() ?: default
            else -> default
        }
    }

    private companion object {
        val manager = Ku9WebSocketManager()
    }
}

private class Ku9WebSocketManager {

    private val log = Logger.create("Ku9WebSocket")
    private val scheduler = Executors.newScheduledThreadPool(1)
    private val connections = ConcurrentHashMap<String, ManagedWebSocket>()
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .sslSocketFactory(
                TrustAllSSLSocketFactory.sslSocketFactory,
                TrustAllSSLSocketFactory.trustManager,
            )
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    fun connect(
        name: String,
        url: String,
        headers: Map<String, String>,
    ) {
        close(name, 1000, "replaced")
        val listener = ManagedWebSocketListener(name)
        val request = Request.Builder()
            .url(url)
            .apply {
                headers.forEach { (key, value) -> addHeader(key, value) }
            }
            .build()
        val webSocket = client.newWebSocket(request, listener)
        val managedWebSocket = ManagedWebSocket(
            name = name,
            url = url,
            webSocket = webSocket,
            headers = headers,
        )
        listener.attach(managedWebSocket)
        connections[name] = managedWebSocket
        managedWebSocket.appendLog("connecting: $url")
    }

    fun has(name: String): Boolean = connections.containsKey(name)

    fun send(
        name: String,
        message: String,
        hex: Boolean,
    ) {
        val connection = connections[name] ?: throw IllegalStateException("WebSocket not found: $name")
        connection.lastMessage = message
        if (hex) {
            connection.webSocket.send(message.decodeHex())
            connection.appendLog("send(binary): $message")
        } else {
            connection.webSocket.send(message)
            connection.appendLog("send: $message")
        }
    }

    fun close(
        name: String,
        code: Int,
        reason: String,
    ) {
        val connection = connections.remove(name) ?: return
        connection.cancelAllTasks()
        connection.status = STATUS_CLOSING
        connection.webSocket.close(code, reason)
        connection.appendLog("close($code): $reason")
    }

    fun schedule(
        name: String,
        taskName: String,
        message: String,
        periodMillis: Long,
        hex: Boolean,
    ) {
        require(periodMillis > 0) { "Task interval must be greater than 0" }
        val connection = connections[name] ?: throw IllegalStateException("WebSocket not found: $name")
        connection.tasks.remove(taskName)?.cancel(false)
        val future = scheduler.scheduleAtFixedRate(
            {
                runCatching {
                    send(name, message, hex)
                }.onFailure {
                    connection.appendLog("task($taskName) failed: ${it.message}")
                }
            },
            periodMillis,
            periodMillis,
            TimeUnit.MILLISECONDS,
        )
        connection.tasks[taskName] = future
        connection.appendLog("task($taskName) scheduled every ${periodMillis}ms")
    }

    fun removeTask(
        name: String,
        taskName: String,
    ) {
        val connection = connections[name] ?: return
        connection.tasks.remove(taskName)?.cancel(false)
        connection.appendLog("task($taskName) removed")
    }

    fun lastMessage(name: String): String? = connections[name]?.lastMessage

    fun status(name: String): Int = connections[name]?.status ?: STATUS_NOT_FOUND

    fun log(name: String): String = connections[name]?.logs?.joinToString("\n") ?: ""

    private inner class ManagedWebSocketListener(
        private val name: String,
    ) : WebSocketListener() {

        private var connection: ManagedWebSocket? = null

        fun attach(connection: ManagedWebSocket) {
            this.connection = connection
        }

        override fun onOpen(
            webSocket: WebSocket,
            response: Response,
        ) {
            connection?.apply {
                status = STATUS_OPEN
                appendLog("open: ${response.code}")
            }
        }

        override fun onMessage(
            webSocket: WebSocket,
            text: String,
        ) {
            connection?.apply {
                lastMessage = text
                appendLog("message: $text")
            }
        }

        override fun onMessage(
            webSocket: WebSocket,
            bytes: ByteString,
        ) {
            connection?.apply {
                lastMessage = bytes.hex()
                appendLog("message(binary): ${bytes.hex()}")
            }
        }

        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            connection?.apply {
                status = STATUS_CLOSING
                appendLog("closing($code): $reason")
            }
        }

        override fun onClosed(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            connection?.apply {
                status = STATUS_CLOSED
                cancelAllTasks()
                appendLog("closed($code): $reason")
            }
            connections.remove(name)
        }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: Response?,
        ) {
            log.e("WebSocket failure: ${t.message}", t as? Exception ?: Exception(t))
            connection?.apply {
                status = STATUS_FAILED
                cancelAllTasks()
                appendLog("failure: ${t.message ?: "unknown"}")
            }
            connections.remove(name)
        }
    }

    private data class ManagedWebSocket(
        val name: String,
        val url: String,
        val webSocket: WebSocket,
        val headers: Map<String, String>,
        val tasks: ConcurrentHashMap<String, ScheduledFuture<*>> = ConcurrentHashMap(),
        val logs: MutableList<String> = mutableListOf(),
        var status: Int = STATUS_CONNECTING,
        var lastMessage: String = "",
    ) {
        fun appendLog(message: String) {
            logs += "${System.currentTimeMillis()}: $message"
            if (logs.size > MAX_LOG_SIZE) {
                logs.removeAt(0)
            }
        }

        fun cancelAllTasks() {
            tasks.values.forEach { it.cancel(false) }
            tasks.clear()
        }

        private companion object {
            const val MAX_LOG_SIZE = 200
        }
    }

    private companion object {
        const val STATUS_FAILED = -1
        const val STATUS_NOT_FOUND = -2
        const val STATUS_CONNECTING = 0
        const val STATUS_OPEN = 1
        const val STATUS_CLOSING = 2
        const val STATUS_CLOSED = 3
    }
}

private object Ku9CompatibilityScript {

    fun create(): String = """
        (function(global) {
            const bridge = global.ku9 || global.mytv;
            if (!bridge) {
                return;
            }

            const nativeGet = bridge.get ? bridge.get.bind(bridge) : null;
            const nativePost = bridge.post ? bridge.post.bind(bridge) : null;
            const nativeRequest = bridge.request ? bridge.request.bind(bridge) : null;
            const nativeWebsocket = bridge.websocket ? bridge.websocket.bind(bridge) : null;

            function safeDecode(value) {
                const text = value == null ? '' : String(value);
                try {
                    return decodeURIComponent(text.replace(/\+/g, '%20'));
                } catch (error) {
                    return text;
                }
            }

            function parseItems(items) {
                const text = items == null ? '' : String(items);
                if (!text) {
                    return {};
                }

                return text.split('&').reduce(function(params, pair) {
                    if (!pair) {
                        return params;
                    }
                    const separatorIndex = pair.indexOf('=');
                    const rawKey = separatorIndex >= 0 ? pair.slice(0, separatorIndex) : pair;
                    const rawValue = separatorIndex >= 0 ? pair.slice(separatorIndex + 1) : '';
                    const key = safeDecode(rawKey);
                    if (!key) {
                        return params;
                    }
                    params[key] = safeDecode(rawValue);
                    return params;
                }, {});
            }

            function headersToArray(headers) {
                if (!headers) {
                    return [];
                }
                if (Array.isArray(headers)) {
                    return headers.filter(Boolean).map(String);
                }
                if (typeof headers === 'string') {
                    const text = headers.trim();
                    if (!text) {
                        return [];
                    }
                    try {
                        const parsed = JSON.parse(text);
                        if (parsed && typeof parsed === 'object') {
                            return headersToArray(parsed);
                        }
                    } catch (error) {
                    }
                    return text
                        .split(/\r?\n/)
                        .map(function(line) { return line.trim(); })
                        .filter(function(line) { return line && line.includes(':'); });
                }
                return Object.keys(headers).map(function(key) {
                    return key + ': ' + headers[key];
                });
            }

            function headersToObject(headersText) {
                return String(headersText || '').split(/\r?\n/).reduce(function(headers, line) {
                    const separatorIndex = line.indexOf(':');
                    if (separatorIndex <= 0) {
                        return headers;
                    }
                    const key = line.slice(0, separatorIndex).trim();
                    const value = line.slice(separatorIndex + 1).trim();
                    if (key) {
                        headers[key] = value;
                    }
                    return headers;
                }, {});
            }

            function safeStringify(value) {
                if (typeof value === 'string') {
                    return value;
                }
                try {
                    return JSON.stringify(value);
                } catch (error) {
                    return String(value);
                }
            }

            function normalizeMainResult(result) {
                if (result == null) {
                    return JSON.stringify({});
                }

                if (typeof result === 'string' || result instanceof String) {
                    const text = String(result).trim();
                    if (!text) {
                        return JSON.stringify({});
                    }

                    try {
                        const parsed = JSON.parse(text);
                        if (parsed && typeof parsed === 'object') {
                            return text;
                        }
                        if (typeof parsed === 'string' || typeof parsed === 'number' || typeof parsed === 'boolean') {
                            return JSON.stringify({ url: String(parsed) });
                        }
                    } catch (error) {
                    }

                    if (text.startsWith('#EXTM3U') || text.includes('\n#EXTINF')) {
                        return JSON.stringify({ m3u8: text });
                    }

                    return JSON.stringify({ url: text });
                }

                if (typeof result === 'number' || typeof result === 'boolean' || typeof result === 'bigint') {
                    return JSON.stringify({ url: String(result) });
                }

                try {
                    return JSON.stringify(result);
                } catch (error) {
                    const message = error && error.message ? error.message : String(error);
                    return JSON.stringify({ error: message });
                }
            }

            function createItem(raw) {
                const rawText = raw == null ? '' : String(raw);
                const params = parseItems(rawText);
                const item = new String(rawText);
                Object.keys(params).forEach(function(key) {
                    item[key] = params[key];
                });
                item.raw = rawText;
                item.url = item.url || rawText;
                item.id = item.id || '';
                item.Params = params;
                item.params = params;
                return new Proxy(item, {
                    get(target, property, receiver) {
                        if (property === Symbol.toPrimitive) {
                            return function() {
                                return rawText;
                            };
                        }
                        const value = Reflect.get(target, property, receiver);
                        if (typeof value !== 'undefined') {
                            return value;
                        }
                        const stringValue = rawText[property];
                        return typeof stringValue === 'function' ? stringValue.bind(rawText) : stringValue;
                    },
                });
            }

            global.parseItems = parseItems;
            global.__ku9CreateItem = createItem;
            global.__ku9NormalizeMainResult = normalizeMainResult;

            global.console = global.console || {};
            global.console.log = function() {
                const args = Array.prototype.slice.call(arguments);
                bridge.log(args.map(safeStringify).join(' '));
            };

            function resolveDigestName(digestMethod, digestName) {
                if (typeof digestName === 'string' && digestName) {
                    return digestName;
                }
                if (typeof digestMethod === 'string' && digestMethod) {
                    return digestMethod;
                }
                if (typeof digestMethod === 'function') {
                    const name = String(digestMethod.name || '').toLowerCase();
                    if (name.includes('sha512')) return 'sha512';
                    if (name.includes('sha384')) return 'sha384';
                    if (name.includes('sha256')) return 'sha256';
                    if (name.includes('sha224')) return 'sha224';
                    if (name.includes('sha1')) return 'sha1';
                    if (name.includes('md5')) return 'md5';
                    const source = String(digestMethod).toLowerCase();
                    if (source.includes('sha512')) return 'sha512';
                    if (source.includes('sha384')) return 'sha384';
                    if (source.includes('sha256')) return 'sha256';
                    if (source.includes('sha224')) return 'sha224';
                    if (source.includes('sha1')) return 'sha1';
                    if (source.includes('md5')) return 'md5';
                }
                return 'sha256';
            }

            function createJSEncryptModule() {
                function JSEncrypt(options) {
                    this.options = options || {};
                    this.publicKey = '';
                    this.privateKey = '';
                }

                JSEncrypt.prototype.setKey = function(key) {
                    const normalized = String(key || '');
                    if (normalized.includes('PRIVATE KEY')) {
                        this.privateKey = normalized;
                    }
                    if (normalized.includes('PUBLIC KEY') || normalized.includes('CERTIFICATE')) {
                        this.publicKey = normalized;
                    }
                    return this;
                };

                JSEncrypt.prototype.setPublicKey = function(key) {
                    this.publicKey = String(key || '');
                    return this;
                };

                JSEncrypt.prototype.setPrivateKey = function(key) {
                    this.privateKey = String(key || '');
                    return this;
                };

                JSEncrypt.prototype.getPublicKey = function() {
                    return this.publicKey;
                };

                JSEncrypt.prototype.getPrivateKey = function() {
                    return this.privateKey;
                };

                JSEncrypt.prototype.getKey = function(callback) {
                    if (typeof callback === 'function') {
                        callback();
                    }
                    return this;
                };

                JSEncrypt.prototype.encrypt = function(text) {
                    return bridge.rsaEncrypt(String(text == null ? '' : text), this.publicKey);
                };

                JSEncrypt.prototype.decrypt = function(text) {
                    return bridge.rsaDecrypt(String(text == null ? '' : text), this.privateKey);
                };

                JSEncrypt.prototype.sign = function(text, digestMethod, digestName) {
                    return bridge.rsaSign(
                        String(text == null ? '' : text),
                        this.privateKey,
                        resolveDigestName(digestMethod, digestName)
                    );
                };

                JSEncrypt.prototype.verify = function(text, signature, digestMethod, digestName) {
                    return bridge.rsaVerify(
                        String(text == null ? '' : text),
                        String(signature == null ? '' : signature),
                        this.publicKey,
                        resolveDigestName(digestMethod, digestName)
                    );
                };

                JSEncrypt.JSEncrypt = JSEncrypt;
                JSEncrypt.default = JSEncrypt;
                return JSEncrypt;
            }

            const modules = {
                crypto: global.CryptoJS,
                jsencrypt: createJSEncryptModule(),
            };

            global.require = function(name) {
                if (Object.prototype.hasOwnProperty.call(modules, name)) {
                    return modules[name];
                }
                throw new Error('Unsupported module: ' + name);
            };

            bridge.getQuery = function(url, key) {
                const text = String(url || '');
                const query = (text.includes('?') ? text.split('?').slice(1).join('?') : text.replace(/^\?/, ''))
                    .split('#')[0];
                const params = parseItems(query);
                return Object.prototype.hasOwnProperty.call(params, key) ? params[key] : null;
            };

            bridge.uri = function(url) {
                const uri = bridge.Uri(url);
                const query = String(uri.Query || '').replace(/^\?/, '');
                uri.FullPath = String(uri.FullPath || '');
                uri.UserInfo = String(uri.UserInfo || '');
                uri.Params = parseItems(query);
                uri.params = uri.Params;
                return uri;
            };

            bridge.get = function(url, headers) {
                return nativeGet ? nativeGet(url, headersToArray(headers)) : '';
            };

            bridge.post = function(url, headers, body) {
                return nativePost ? nativePost(url, headersToArray(headers), body || '') : '';
            };

            bridge.request = function(url, method, headers, body, redirect) {
                if (!nativeRequest) {
                    throw new Error('request is not supported');
                }
                const response = nativeRequest(url, method || 'GET', headersToArray(headers), body, redirect !== false);
                response.headersText = response.headers || '';
                response.headers = headersToObject(response.headersText);
                return response;
            };

            bridge.getHeaders = function(url, headers, redirect, method, body) {
                const response = bridge.request(url, method || 'GET', headers, body, redirect);
                return response.headersText || '';
            };

            bridge.websocket = function() {
                const nativeManager = nativeWebsocket ? nativeWebsocket() : null;
                if (!nativeManager) {
                    throw new Error('websocket is not supported');
                }
                return {
                    connect: function(url, headers, name) {
                        return nativeManager.connect(url, headersToArray(headers), name);
                    },
                    get: function(name) {
                        return nativeManager.get(name);
                    },
                    has: function(name) {
                        return nativeManager.has(name);
                    },
                };
            };

            bridge.isBase64 = function(data) {
                try {
                    const normalized = String(data || '').replace(/\r?\n/g, '');
                    return bridge.encodeBase64(bridge.decodeBase64(normalized)) === normalized;
                } catch (error) {
                    return false;
                }
            };

            bridge.isJsonObject = function(data) {
                try {
                    const value = JSON.parse(data);
                    return !!value && !Array.isArray(value) && typeof value === 'object';
                } catch (error) {
                    return false;
                }
            };

            bridge.isJsonArray = function(data) {
                try {
                    return Array.isArray(JSON.parse(data));
                } catch (error) {
                    return false;
                }
            };

            global.ku9 = bridge;
        })(globalThis);
    """.trimIndent()
}

private fun ByteArray.toHexString(): String {
    return joinToString(separator = "") { byte ->
        "%02x".format(byte.toInt() and 0xff)
    }
}

private fun String.hexToBytes(): ByteArray {
    val normalized = trim().removePrefix("0x")
    require(normalized.length % 2 == 0) { "Hex string length must be even" }
    return ByteArray(normalized.length / 2) { index ->
        normalized.substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }
}

class JSEngineCacheRepository(
    private val fileName: String,
    private val isFullPath: Boolean = false,
) : FileCacheRepository(fileName, isFullPath) {

    suspend fun exists(timeout: Long = -1): Boolean = withContext(Dispatchers.IO) {
        cacheExists(timeout)
    }

    suspend fun get(): String? = withContext(Dispatchers.IO) {
        getCacheData()
    }

    suspend fun set(data: String) = withContext(Dispatchers.IO) {
        setCacheData(data)
    }
}
