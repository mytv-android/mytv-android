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
 *
 * 线路清单见 [GithubMirror]：内置一份，运行时再与 gitee `my-mirror` 的最新清单合并，
 * 排序铁律是「镜像 / 国内直连优先，raw 最后兜底」。下载还有一道速度门槛：
 * 前 [GithubMirror.SPEED_GATE_MS] 毫秒拉不到 [GithubMirror.SPEED_GATE_MIN_BYTES] 就换下一站。
 */
object GithubReleaseDownloader {
    private val logger = Logger.create("GithubReleaseDownloader")

    const val REPO = "mytv-android/mytv-lib"

    /**
     * 候选线路：用户在设置里钉住某条线路时它排最前，其余线路仍留作兜底。
     */
    private fun mirrors(assetUrl: String): List<MirrorRoute> =
        GithubMirror.candidates(assetUrl, GithubMirror.selected())

    private const val SP_KEY = "GITHUB_RELEASE_MIRROR"
    private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
    private const val PROBE_BYTES = 256 * 1024
    private const val MIN_PROBE_BYTES = 32 * 1024
    private const val PROBE_CALL_TIMEOUT_MS = 3_500L

    data class Mirror(val route: MirrorRoute, val bytesPerSecond: Long = 0)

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
            downloadFrom(DIRECT_ROUTE, assetUrl, dest, expectedSha256, onProgress)
            return@withContext ""
        }
        // 远程清单可能已经过期，顺手补一次；拉不到也不影响内置清单。
        GithubMirror.refreshListIfStale()

        val attempted = mutableSetOf<String>()
        val errors = mutableListOf<String>()

        suspend fun attempt(route: MirrorRoute): Boolean {
            if (!attempted.add(route.id)) return false
            return try {
                onProgress(0f)
                downloadFrom(route, assetUrl, dest, expectedSha256, onProgress)
                saveCachedMirror(route)
                logger.i("Downloaded $assetUrl via ${route.label}")
                true
            } catch (e: Exception) {
                dest.delete()
                errors += "${route.label}: ${e.message}"
                logger.w("Download failed via ${route.label}: ${e.message}")
                false
            }
        }

        val cached = cachedMirror(assetUrl)
        if (cached != null && attempt(cached)) return@withContext cached.id

        for (mirror in rankMirrors(assetUrl)) {
            if (attempt(mirror.route)) return@withContext mirror.route.id
        }
        // 测速全部失败（部分代理不支持 Range）时仍按默认顺序尝试一遍。
        for (route in mirrors(assetUrl)) {
            if (attempt(route)) return@withContext route.id
        }
        throw IOException("All download mirrors failed: ${errors.joinToString("; ")}")
    }

    /** 非 GitHub 资产与直连兜底共用的一条「线路」。 */
    private val DIRECT_ROUTE = MirrorRoute(
        id = "direct",
        label = "direct",
        prefix = "",
        kind = MirrorKind.PREFIX,
        proxiesApi = true,
        tier = TIER_DIRECT,
    )

    private fun join(route: MirrorRoute, assetUrl: String): String = route.urlFor(assetUrl) ?: assetUrl

    private suspend fun rankMirrors(assetUrl: String): List<Mirror> = coroutineScope {
        val candidates = mirrors(assetUrl)
        val semaphore = Semaphore(candidates.size)
        candidates.map { route ->
            async(Dispatchers.IO) {
                semaphore.withPermit { measure(route, assetUrl) }
            }
        }.awaitAll().filterNotNull().sortedByDescending { it.bytesPerSecond }
    }

    private fun measure(route: MirrorRoute, assetUrl: String): Mirror? {
        val request = Request.Builder()
            .url(join(route, assetUrl))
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
        logger.d("Mirror ${route.label}: ${bytesRead / 1024} KB in ${elapsedNanos / 1_000_000} ms")
        return Mirror(route, speed)
    }

    private fun downloadFrom(
        route: MirrorRoute,
        assetUrl: String,
        dest: File,
        expectedSha256: String?,
        onProgress: (Float) -> Unit,
    ) {
        val request = Request.Builder().url(join(route, assetUrl)).build()
        clientFor(request.url.toString(), probe = false).newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty response body")
            val totalSize = body.contentLength()
            // 速度门槛：小于门槛的小文件要求 5 秒内下完，大文件要求 5 秒内过门槛。
            val gateBytes = minOf(
                GithubMirror.SPEED_GATE_MIN_BYTES,
                if (totalSize > 0) totalSize else GithubMirror.SPEED_GATE_MIN_BYTES,
            )
            val gateDeadline = System.nanoTime() + GithubMirror.SPEED_GATE_MS * 1_000_000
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
                        if (totalRead < gateBytes && System.nanoTime() > gateDeadline) {
                            throw IOException(
                                "前 ${GithubMirror.SPEED_GATE_MS / 1000} 秒只下载了 " +
                                    "${totalRead / 1024} KB，低于速度门槛",
                            )
                        }
                    }
                    if (totalRead == 0L) throw IOException("Empty response body")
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
            // 下载的读超时与速度门槛取同一个值：超过 5 秒一个字节都读不到，
            // 这条线路对这次下载就已经没用了，赶紧失败换下一站，而不是干等 60 秒。
            .readTimeout(if (probe) 3_000L else GithubMirror.SPEED_GATE_MS, TimeUnit.MILLISECONDS)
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

    private fun cachedMirror(assetUrl: String): MirrorRoute? = runCatching {
        val parts = SP.getString(SP_KEY, "").split('|')
        if (parts.size != 2) return@runCatching null
        val timestamp = parts[1].toLongOrNull() ?: return@runCatching null
        if (System.currentTimeMillis() - timestamp > CACHE_TTL_MS) return@runCatching null
        mirrors(assetUrl).firstOrNull { it.id == parts[0] }
    }.getOrNull()

    private fun saveCachedMirror(route: MirrorRoute) {
        runCatching { SP.putString(SP_KEY, "${route.id}|${System.currentTimeMillis()}") }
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
