package com.github.mytv.core.data.network

import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.SP
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * GitHub Release 资产下载：多镜像并行测速，选最快的源下载；失败时按速度顺序回退。
 *
 * 镜像性能随网络环境变化，测速结果缓存 6 小时；命中缓存时直接下载，失败后再重新测速。
 * 传入 [expectedSha256] 时逐次校验，坏包会删除并自动换下一个源。
 */
object GithubReleaseDownloader {
    private val logger = Logger.create("GithubReleaseDownloader")

    const val REPO = "mytv-android/mytv-lib"

    /**
     * 候选线路：空字符串是 GitHub 直连。清单与设置页共用 [GithubMirror]，
     * 用户在设置里钉住某条线路时它排最前，其余线路仍留作兜底。
     */
    private fun mirrors(): List<String> {
        val selected = GithubMirror.selected()
        val proxies = GithubMirror.proxies.map { it.prefix }
        return when (selected) {
            GithubMirror.AUTO -> listOf("") + proxies
            GithubMirror.DIRECT -> listOf("") + proxies
            else -> listOf(selected.prefix, "") + proxies.filterNot { it == selected.prefix }
        }
    }

    private const val SP_KEY = "GITHUB_RELEASE_MIRROR"
    private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
    private const val PROBE_BYTES = 256 * 1024
    private const val MIN_PROBE_BYTES = 32 * 1024
    private const val PROBE_CALL_TIMEOUT_MS = 3_500L

    data class Mirror(val prefix: String, val bytesPerSecond: Long = 0)

    fun assetUrl(tag: String, fileName: String): String =
        "https://github.com/$REPO/releases/download/$tag/$fileName"

    /** 供非协程调用方（如 JobIntentService 的工作线程）使用的阻塞版本。 */
    fun downloadBlocking(
        assetUrl: String,
        dest: File,
        expectedSha256: String? = null,
        onProgress: (Float) -> Unit = {},
    ): String = runBlocking { download(assetUrl, dest, expectedSha256, onProgress) }

    suspend fun download(
        assetUrl: String,
        dest: File,
        expectedSha256: String? = null,
        onProgress: (Float) -> Unit = {},
    ): String = withContext(Dispatchers.IO) {
        // 非 GitHub 资产（如 Maven 上的 AAR）没有镜像，直连下载。
        if (!assetUrl.startsWith("https://github.com/")) {
            downloadFrom("", assetUrl, dest, expectedSha256, onProgress)
            return@withContext ""
        }

        val attempted = mutableSetOf<String>()
        val errors = mutableListOf<String>()

        suspend fun attempt(prefix: String): Boolean {
            if (!attempted.add(prefix)) return false
            return try {
                onProgress(0f)
                downloadFrom(prefix, assetUrl, dest, expectedSha256, onProgress)
                saveCachedMirror(prefix)
                logger.i("Downloaded $assetUrl via ${label(prefix)}")
                true
            } catch (e: Exception) {
                dest.delete()
                errors += "${label(prefix)}: ${e.message}"
                logger.w("Download failed via ${label(prefix)}: ${e.message}")
                false
            }
        }

        val cached = cachedMirror()
        if (cached != null && attempt(cached.prefix)) return@withContext cached.prefix

        for (mirror in rankMirrors(assetUrl)) {
            if (attempt(mirror.prefix)) return@withContext mirror.prefix
        }
        // 测速全部失败（部分代理不支持 Range）时仍按默认顺序尝试一遍。
        for (prefix in mirrors()) {
            if (attempt(prefix)) return@withContext prefix
        }
        throw IOException("All download mirrors failed: ${errors.joinToString("; ")}")
    }

    private fun label(prefix: String): String = prefix.ifBlank { "direct" }

    private fun join(prefix: String, assetUrl: String): String =
        if (prefix.isEmpty()) assetUrl else prefix.trimEnd('/') + "/" + assetUrl

    private suspend fun rankMirrors(assetUrl: String): List<Mirror> = coroutineScope {
        val candidates = mirrors()
        val semaphore = Semaphore(candidates.size)
        candidates.map { prefix ->
            async(Dispatchers.IO) {
                semaphore.withPermit { measure(prefix, assetUrl) }
            }
        }.awaitAll().filterNotNull().sortedByDescending { it.bytesPerSecond }
    }

    private fun measure(prefix: String, assetUrl: String): Mirror? {
        val request = Request.Builder()
            .url(join(prefix, assetUrl))
            .header("Range", "bytes=0-${PROBE_BYTES - 1}")
            .build()
        val startedAt = System.nanoTime()
        var bytesRead = 0L
        try {
            clientFor(request.url.toString(), probe = true).newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body ?: return null
                val contentType = body.contentType()?.toString().orEmpty()
                if (contentType.startsWith("text/html")) return null
                val totalSize = body.contentLength()
                val partial = response.code == 206
                if (!partial && totalSize >= 0 && totalSize < PROBE_BYTES) return null
                body.byteStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (bytesRead < PROBE_BYTES) {
                        val want = minOf(buffer.size.toLong(), PROBE_BYTES - bytesRead).toInt()
                        val read = input.read(buffer, 0, want)
                        if (read < 0) break
                        bytesRead += read
                    }
                }
            }
        } catch (_: Exception) {
            // 超时/连接失败也保留已读字节，避免把慢但可用的源直接丢掉。
        }
        if (bytesRead < MIN_PROBE_BYTES) return null
        val elapsedNanos = (System.nanoTime() - startedAt).coerceAtLeast(1L)
        val speed = bytesRead * 1_000_000_000L / elapsedNanos
        logger.d("Mirror ${label(prefix)}: ${bytesRead / 1024} KB in ${elapsedNanos / 1_000_000} ms")
        return Mirror(prefix, speed)
    }

    private fun downloadFrom(
        prefix: String,
        assetUrl: String,
        dest: File,
        expectedSha256: String?,
        onProgress: (Float) -> Unit,
    ) {
        val request = Request.Builder().url(join(prefix, assetUrl)).build()
        clientFor(request.url.toString(), probe = false).newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty response body")
            val totalSize = body.contentLength()
            body.byteStream().use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var totalRead = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        totalRead += read
                        if (totalSize > 0) {
                            onProgress((totalRead.toFloat() / totalSize).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }
        if (!expectedSha256.isNullOrBlank()) {
            val actual = sha256(dest)
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                throw IOException("SHA256 mismatch: expected=$expectedSha256 actual=$actual")
            }
        }
        onProgress(1f)
    }

    private fun clientFor(url: String, probe: Boolean): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(if (probe) 2_500L else 15_000L, TimeUnit.MILLISECONDS)
            .readTimeout(if (probe) 3_000L else 60_000L, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
        if (probe) {
            builder.callTimeout(PROBE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
        DownloadProxy.resolve(url).proxyUri?.let { proxyUri ->
            DownloadProxy.parseProxyDetailed(proxyUri)?.let { builder.applyProxy(it) }
        }
        return builder.build()
    }

    private fun cachedMirror(): Mirror? = runCatching {
        val parts = SP.getString(SP_KEY, "").split('|')
        if (parts.size != 2) return@runCatching null
        val timestamp = parts[1].toLongOrNull() ?: return@runCatching null
        if (System.currentTimeMillis() - timestamp > CACHE_TTL_MS) return@runCatching null
        if (parts[0] !in mirrors()) return@runCatching null
        Mirror(parts[0])
    }.getOrNull()

    private fun saveCachedMirror(prefix: String) {
        runCatching { SP.putString(SP_KEY, "$prefix|${System.currentTimeMillis()}") }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                md.update(buffer, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
