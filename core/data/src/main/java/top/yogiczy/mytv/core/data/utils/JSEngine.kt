package top.yogiczy.mytv.core.data.utils

import android.text.TextUtils
import android.util.Base64
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.JSArray
import com.whl.quickjs.wrapper.JSObject
import com.whl.quickjs.wrapper.QuickJSContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import top.yogiczy.mytv.core.data.R
import top.yogiczy.mytv.core.data.repositories.FileCacheRepository
import okhttp3.MediaType.Companion.toMediaTypeOrNull

class JSEngine : Loggable("JSEngine"){    
    suspend fun executeJSString(jsCode: String, data: String) : String =
        withContext(Dispatchers.IO) {
            val context = try {
                    QuickJSContext.create()
                } catch (e: Exception) {
                    log.e("QuickJSContext.create() 异常: ${e.message}", e)
                    throw e
                }
            val globalObj = context.getGlobalObject()
            val mytv = context.createNewJSObject()
            mytv.setProperty("log", JSCallFunction { args ->
                val msg = args.getOrNull(0)?.toString() ?: ""
                log.i("JSLog: $msg")
                return@JSCallFunction null
            })
            mytv.setProperty("fetch", JSCallFunction { args ->
                val url = args.getOrNull(0)?.toString() ?: throw Exception("URL is required")
                var body = ""
                try {
                    val client = okhttp3.OkHttpClient()
                    val request = okhttp3.Request.Builder().url(url).build()
                    val response = client.newCall(request).execute()
                    body = response.body?.string() ?: ""
                    response.close()
                } catch (e: Exception) {
                    throw Exception("Failed to fetch data from $url: ${e.message}", e)
                }
                return@JSCallFunction body
            })
            mytv.setProperty("request", JSCallFunction { args ->
                val url = args.getOrNull(0)?.toString() ?: throw Exception("URL is required")
                val method = args.getOrNull(1)?.toString()?.uppercase() ?: "GET"
                val headersArray = args.getOrNull(2) as? JSArray
                val headers: Map<String, String> = if (headersArray != null) {
                    val map = mutableMapOf<String, String>()
                    for (i in 0 until headersArray.length()) {
                        val item = headersArray.get(i) as? String
                        if (item != null && item.contains(":")) {
                            val (key, value) = item.split(":", limit = 2).map { it.trim() }
                            map[key] = value
                        }
                    }
                    map
                } else {
                    emptyMap()
                }
                val bodyArg = args.getOrNull(3)?.toString()
                val obj = context.createNewJSObject()
                try {
                    val client = okhttp3.OkHttpClient()
                    val builder = okhttp3.Request.Builder().url(url).apply {
                        headers.forEach { (key, value) ->
                            addHeader(key, value)
                        }
                    }
                    if (method == "POST") {
                        val requestBody = okhttp3.RequestBody.create(
                            "application/json; charset=utf-8".toMediaTypeOrNull(),
                            bodyArg ?: ""
                        )
                        builder.post(requestBody)
                    }
                    val request = builder.build()
                    val response = client.newCall(request).execute()
                    obj.setProperty("body", response.body?.string() ?: "")
                    obj.setProperty("code", response.code)
                    obj.setProperty("headers", response.headers.toString())
                    obj.setProperty("message", response.message)
                    response.close()
                } catch (e: Exception) {
                    throw Exception("Failed to $method data to $url: ${e.message}", e)
                }
                return@JSCallFunction obj
            })
            mytv.setProperty("post", JSCallFunction { args ->
                val url = args.getOrNull(0)?.toString() ?: throw Exception("URL is required")
                val headersArray = args.getOrNull(1) as? JSArray
                val headers: Map<String, String> = if (headersArray != null) {
                    val map = mutableMapOf<String, String>()
                    for (i in 0 until headersArray.length()) {
                        val item = headersArray.get(i) as? String
                        if (item != null && item.contains(":")) {
                            val (key, value) = item.split(":", limit = 2).map { it.trim() }
                            map[key] = value
                        }
                    }
                    map
                } else {
                    emptyMap()
                }
                val body = args.getOrNull(2)?.toString() ?: throw Exception("Body is required")
                var responseBody = ""
                try {
                    val client = okhttp3.OkHttpClient()
                    val requestBody = okhttp3.RequestBody.create(
                        "application/json; charset=utf-8".toMediaTypeOrNull(), body
                    )
                    val request = okhttp3.Request.Builder().url(url).apply {
                        headers.forEach { (key, value) ->
                            addHeader(key, value)
                        }
                    }.post(requestBody).build()
                    val response = client.newCall(request).execute()
                    responseBody = response.body?.string() ?: ""
                    response.close()
                } catch (e: Exception) {
                    throw Exception("Failed to post data to $url: ${e.message}", e)
                }
                return@JSCallFunction responseBody
            })
            mytv.setProperty("get", JSCallFunction { args ->
                val url = args.getOrNull(0)?.toString() ?: throw Exception("URL is required")
                val headersArray = args.getOrNull(1) as? JSArray
                val headers: Map<String, String> = if (headersArray != null) {
                    val map = mutableMapOf<String, String>()
                    for (i in 0 until headersArray.length()) {
                        val item = headersArray.get(i) as? String
                        if (item != null && item.contains(":")) {
                            val (key, value) = item.split(":", limit = 2).map { it.trim() }
                            map[key] = value
                        }
                    }
                    map
                } else {
                    emptyMap()
                }
                var responseBody = ""
                try {
                    val client = okhttp3.OkHttpClient()
                    val request = okhttp3.Request.Builder().url(url).apply {
                        headers.forEach { (key, value) ->
                            addHeader(key, value)
                        }
                    }.build()
                    val response = client.newCall(request).execute()
                    responseBody = response.body?.string() ?: ""
                    response.close()
                } catch (e: Exception) {
                    throw Exception("Failed to get data from $url: ${e.message}", e)
                }
                return@JSCallFunction responseBody
            })
            mytv.setProperty("fileExists", JSCallFunction { args ->
                val filePath = args.getOrNull(0)?.toString() ?: throw Exception("File path is required")
                val timeOut = args.getOrNull(1)?.toString()?.toLongOrNull() ?: -1L
                return@JSCallFunction kotlinx.coroutines.runBlocking {
                    JSEngineCacheRepository(filePath).exists(timeOut)
                }
            })
            mytv.setProperty("readFile", JSCallFunction { args ->
                val filePath = args.getOrNull(0)?.toString() ?: throw Exception("File path is required")
                return@JSCallFunction kotlinx.coroutines.runBlocking {
                    JSEngineCacheRepository(filePath).get()
                }
            })
            mytv.setProperty("writeFile", JSCallFunction { args ->
                val filePath = args.getOrNull(0)?.toString() ?: throw Exception("File path is required")
                val content = args.getOrNull(1)?.toString() ?: throw Exception("Content is required")
                kotlinx.coroutines.runBlocking {
                    JSEngineCacheRepository(filePath).set(content)
                }
                return@JSCallFunction 0
            })
            mytv.setProperty("Uri", JSCallFunction { args ->
                val uriStr = args.getOrNull(0)?.toString() ?: throw Exception("URI string is required")
                val obj = context.createNewJSObject()
                val uri = java.net.URI(uriStr)
                obj.setProperty("Scheme", uri.getScheme())
                obj.setProperty("SchemeSpecificPart", uri.getSchemeSpecificPart())
                obj.setProperty("Authority", uri.getAuthority())
                obj.setProperty("RawUserInfo", uri.getRawUserInfo())
                obj.setProperty("Host", uri.getHost())
                obj.setProperty("Port", uri.getPort())
                obj.setProperty("Path", uri.getPath())
                obj.setProperty("Query", uri.getQuery())
                obj.setProperty("Fragment", uri.getFragment())
                return@JSCallFunction obj
            })
            globalObj.setProperty("mytv", mytv)
            val jsStrCrypto = Globals.resources.openRawResource(R.raw.crypto_js).bufferedReader()
            .use { it.readText() }
            val jScode = """
                ${jsStrCrypto}
                function parseItems(items) {
                    const params = {};
                    items.split('&').forEach(pair => {
                        const [key, value] = pair.split('=');
                        params[key] = value;
                    });
                    return params;
                }
                ${jsCode}

                (function () {
                    const data = "${data}";
                    return main(data);
                })();
            """.trimIndent()
            val result = runCatching {
                context.evaluate(jScode) as String
            }
            context.destroy()
            if (result.isFailure) {
                log.e("执行JS代码失败: ${result.exceptionOrNull()}")
                throw result.exceptionOrNull() ?: throw Exception("执行JS代码失败")
            }
            mytv.release()
            return@withContext result.getOrNull() ?: ""
        }
    suspend fun executeJSString(jsCode: String) : String =
        withContext(Dispatchers.IO) {
            val context = try {
                QuickJSContext.create()
            } catch (e: Exception) {
                log.e("QuickJSContext.create() 异常: ${e.message}", e)
                throw e
            }
            val result = runCatching {
                context.evaluate(jsCode) as String
            }
            context.destroy()
            if (result.isFailure) {
                log.e("执行JS代码失败: ${result.exceptionOrNull()}")
                throw result.exceptionOrNull() ?: throw Exception("执行JS代码失败")
            }
            return@withContext result.getOrNull() ?: ""
        }
}

class JSEngineCacheRepository(
    private val fileName: String,
    private val isFullPath: Boolean = false,
) : FileCacheRepository(fileName, isFullPath) {

    private val log = Logger.create("JSEngineCacheRepository")

    suspend fun exists(timeout: Long = -1): Boolean = withContext(Dispatchers.IO) {
        return@withContext cacheExists(timeout)
    }
    suspend fun get(): String? = withContext(Dispatchers.IO) {
        return@withContext getCacheData()
    }
    suspend fun set(data: String) = withContext(Dispatchers.IO) {
        return@withContext setCacheData(data)
    }
}