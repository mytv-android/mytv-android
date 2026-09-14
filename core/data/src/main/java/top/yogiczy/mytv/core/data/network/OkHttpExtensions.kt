package top.yogiczy.mytv.core.data.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import android.content.Context
import android.net.Uri
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.internal.closeQuietly
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.IOException
import java.net.CookieManager
import java.net.InetAddress
import java.net.URLConnection
import kotlin.coroutines.resumeWithException

private val sharedOkHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .cookieJar(okhttp3.JavaNetCookieJar(CookieManager()))
        .sslSocketFactory(
            TrustAllSSLSocketFactory.sslSocketFactory,
            TrustAllSSLSocketFactory.trustManager,
        )
        .hostnameVerifier { _, _ -> true }
        .followRedirects(true)
        .dns(DynamicDns)
        .build()
}

private object DynamicDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val customDns = top.yogiczy.mytv.core.data.utils.SP.getString("VIDEO_PLAYER_DNS", "")
        if (!customDns.isNullOrBlank()) {
            try {
                val resolver = org.xbill.DNS.SimpleResolver(customDns)
                resolver.setTimeout(3)
                val lookup = org.xbill.DNS.Lookup(hostname, org.xbill.DNS.Type.A)
                lookup.setResolver(resolver)
                val records = lookup.run()
                if (lookup.result == org.xbill.DNS.Lookup.SUCCESSFUL && records != null) {
                    val addresses = records.filterIsInstance<org.xbill.DNS.ARecord>().map { it.address }
                    if (addresses.isNotEmpty()) return addresses
                }
            } catch (ex: Exception) {
                top.yogiczy.mytv.core.data.utils.Logger.create("OkHttpExtensions")
                    .e("DNS resolve exception", ex)
            }
        }
        return Dns.SYSTEM.lookup(hostname)
    }
}

private fun streamingResponseBody(
    contentType: okhttp3.MediaType?,
    contentLength: Long = -1L,
    openStream: () -> java.io.InputStream,
): ResponseBody = object : ResponseBody() {
    private var cachedSource: BufferedSource? = null

    override fun contentType() = contentType
    override fun contentLength() = contentLength

    override fun source(): BufferedSource {
        cachedSource?.let { return it }
        val source = openStream().source().buffer()
        cachedSource = source
        return source
    }

    override fun close() {
        cachedSource?.closeQuietly()
        cachedSource = null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    enqueue(
        object : Callback {
            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response) {
                    response.closeQuietly()
                }
            }

            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }
        }
    )

    continuation.invokeOnCancellation {
        try {
            cancel()
        } catch (t: Throwable) {
            // Ignore cancel exception
        }
    }
}

suspend fun <T> String.request(
    context: Context,
    builder: (Request.Builder) -> Request.Builder = { it -> it },
    action: suspend CoroutineScope.(ResponseBody) -> T,
) : T? {
    return request(context, builder, proxyUri = null, action = action)
}

suspend fun <T> String.request(
    context: Context,
    builder: (Request.Builder) -> Request.Builder = { it -> it },
    proxyUri: String?,
    action: suspend CoroutineScope.(ResponseBody) -> T,
) : T? {
    val url = this
    val assetPrefix = "file:///android_asset/"
    val filePrefix = "file://"
    val contentPrefix = "content://"
    return when {
        url.startsWith(assetPrefix, ignoreCase = true) -> requestAsset(url.substringAfter(assetPrefix), context, action)
        url.startsWith(filePrefix, ignoreCase = true) -> requestFile(Uri.parse(url).path ?: url.substringAfter(filePrefix), action)
        url.startsWith(contentPrefix, ignoreCase = true) -> requestContent(Uri.parse(url), context, action)
        url.startsWith("/") -> requestFile(url, action)
        else -> url.request(builder, proxyUri) { response, _ -> response.body?.let { action(it) } }
    }
}

suspend fun <T> String.request(
    builder: (Request.Builder) -> Request.Builder = { it -> it },
    action: suspend CoroutineScope.(ResponseBody) -> T,
) = request(builder) { response, _ -> response.body?.let { action(it) } }

suspend fun <T> String.request(
    builder: (Request.Builder) -> Request.Builder = { it -> it },
    action: suspend CoroutineScope.(Response, Request) -> T,
): T {
    return request(builder, proxyUri = null, action = action)
}

/**
 * 通过指定代理发起请求（proxyUri 为 null 时走共享直连客户端）。
 */
suspend fun <T> String.request(
    builder: (Request.Builder) -> Request.Builder = { it -> it },
    proxyUri: String?,
    action: suspend CoroutineScope.(Response, Request) -> T,
): T {
    var url = this
    var effectiveBuilder = builder
    val authority = url.substringAfter("://").substringBefore("/")
    if (authority.contains("@")) {
        val userInfo = authority.substringBefore("@")
        if (userInfo.contains(":")) {
            val (user, pass) = userInfo.split(":", limit = 2)
            val auth = android.util.Base64.encodeToString(
                "$user:$pass".toByteArray(),
                android.util.Base64.NO_WRAP
            )
            effectiveBuilder = { it: Request.Builder -> builder(it).addHeader("Authorization", "Basic $auth") }
            url = url.replace("$userInfo@", "")
        }
    }
    return withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .let(effectiveBuilder)
            .build()

        val client = if (proxyUri.isNullOrBlank()) sharedOkHttpClient
        else proxyClientCache.getOrPut(proxyUri) {
            DownloadProxy.proxyClient(
                proxyUri,
                timeoutMs = 20_000L,
                base = { builder ->
                    builder.cookieJar(okhttp3.JavaNetCookieJar(java.net.CookieManager()))
                        .sslSocketFactory(
                            TrustAllSSLSocketFactory.sslSocketFactory,
                            TrustAllSSLSocketFactory.trustManager,
                        )
                        .hostnameVerifier { _, _ -> true }
                        .followRedirects(true)
                        .dns(DynamicDns)
                },
            ) ?: sharedOkHttpClient
        }

        val response = client.newCall(request).await()

        if (!response.isSuccessful) throw Exception("${response.code}: ${response.message}")

        action(response, response.request)
    }
}

private val proxyClientCache = java.util.concurrent.ConcurrentHashMap<String, OkHttpClient>()

private suspend fun <T> requestAsset(
    url: String,
    context: Context,
    action: suspend CoroutineScope.(ResponseBody) -> T,
): T {
    return withContext(Dispatchers.IO) {
        val body = streamingResponseBody(
            contentType = URLConnection.guessContentTypeFromName(url)?.toMediaTypeOrNull(),
            contentLength = -1L,
        ) { context.assets.open(url) }
        body.use { action(it) }
    }
}

private suspend fun <T> requestFile(
    path: String,
    action: suspend CoroutineScope.(ResponseBody) -> T,
): T {
    return withContext(Dispatchers.IO) {
        val file = java.io.File(path)
        val body = streamingResponseBody(
            contentType = URLConnection.guessContentTypeFromName(path)?.toMediaTypeOrNull(),
            contentLength = file.length(),
        ) { file.inputStream() }
        body.use { action(it) }
    }
}

private suspend fun <T> requestContent(
    uri: Uri,
    context: Context,
    action: suspend CoroutineScope.(ResponseBody) -> T,
): T {
    return withContext(Dispatchers.IO) {
        val mediaType = context.contentResolver.getType(uri)
            ?.toMediaTypeOrNull()
            ?: URLConnection.guessContentTypeFromName(uri.lastPathSegment)
                ?.toMediaTypeOrNull()
        val length = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        val body = streamingResponseBody(mediaType, length) {
            context.contentResolver.openInputStream(uri) ?: throw IOException("Unable to open content uri: $uri")
        }
        body.use { action(it) }
    }
}
