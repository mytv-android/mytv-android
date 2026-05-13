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
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.internal.closeQuietly
import java.io.IOException
import java.net.URLConnection
import kotlin.coroutines.resumeWithException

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
    val url = this
    val assetPrefix = "file:///android_asset/"
    val filePrefix = "file://"
    val contentPrefix = "content://"
    return when {
        url.startsWith(assetPrefix, ignoreCase = true) -> requestAsset(url.substringAfter(assetPrefix), context, action)
        url.startsWith(filePrefix, ignoreCase = true) -> requestFile(Uri.parse(url).path ?: url.substringAfter(filePrefix), action)
        url.startsWith(contentPrefix, ignoreCase = true) -> requestContent(Uri.parse(url), context, action)
        else -> url.request(builder, action)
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
        val builder = OkHttpClient.Builder()
            .cookieJar(okhttp3.JavaNetCookieJar(java.net.CookieManager()))
            .sslSocketFactory(
                TrustAllSSLSocketFactory.sslSocketFactory,
                TrustAllSSLSocketFactory.trustManager
            )
            .hostnameVerifier { _, _ -> true }
            .followRedirects(true)

        val customDns = top.yogiczy.mytv.core.data.utils.SP.getString("VIDEO_PLAYER_DNS", "")
        if (!customDns.isNullOrBlank()) {
            builder.dns(okhttp3.Dns { hostname ->
                try {
                    val resolver = org.xbill.DNS.SimpleResolver(customDns)
                    resolver.setTimeout(3)
                    val lookup = org.xbill.DNS.Lookup(hostname, org.xbill.DNS.Type.A)
                    lookup.setResolver(resolver)
                    val records = lookup.run()
                    if (lookup.result == org.xbill.DNS.Lookup.SUCCESSFUL && records != null) {
                        val addresses = records.filterIsInstance<org.xbill.DNS.ARecord>().map { it.address }
                        if (addresses.isNotEmpty()) return@Dns addresses
                    }
                } catch (e: Exception) {
                    top.yogiczy.mytv.core.data.utils.Logger.create("OkHttpExtensions").e("DNS resolve exception", e)
                }
                okhttp3.Dns.SYSTEM.lookup(hostname)
            })
        }
        val client = builder.build()
        val request = Request.Builder()
            .url(url)
            .let(effectiveBuilder)
            .build()

        val response = client.newCall(request).await()

        if (!response.isSuccessful) throw Exception("${response.code}: ${response.message}")

        action(response, response.request)
    }
}

private suspend fun <T> requestAsset(
    url: String,
    context: Context,
    action: suspend CoroutineScope.(ResponseBody) -> T,
): T {
    return withContext(Dispatchers.IO) {
        val body = context.assets.open(url).use { input ->
            val bytes = input.readBytes()
            val mediaType = URLConnection
                .guessContentTypeFromName(url)
                ?.toMediaTypeOrNull()
            bytes.toResponseBody(mediaType)
        } ?: ResponseBody.create(null, ByteArray(0))
        action(body)
    }
}

private suspend fun <T> requestFile(
    path: String,
    action: suspend CoroutineScope.(ResponseBody) -> T,
): T {
    return withContext(Dispatchers.IO) {
        val body = java.io.File(path).inputStream().use { input ->
            val bytes = input.readBytes()
            val mediaType = URLConnection
                .guessContentTypeFromName(path)
                ?.toMediaTypeOrNull()
            bytes.toResponseBody(mediaType)
        }
        action(body)
    }
}

private suspend fun <T> requestContent(
    uri: Uri,
    context: Context,
    action: suspend CoroutineScope.(ResponseBody) -> T,
): T {
    return withContext(Dispatchers.IO) {
        val body = context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readBytes()
            val mediaType = context.contentResolver.getType(uri)
                ?.toMediaTypeOrNull()
                ?: URLConnection.guessContentTypeFromName(uri.lastPathSegment)
                    ?.toMediaTypeOrNull()
            bytes.toResponseBody(mediaType)
        } ?: throw IOException("Unable to open content uri: $uri")
        action(body)
    }
}