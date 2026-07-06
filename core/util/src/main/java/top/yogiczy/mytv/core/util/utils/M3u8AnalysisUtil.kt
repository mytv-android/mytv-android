package top.yogiczy.mytv.core.util.utils

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine

object M3u8AnalysisUtil {

    fun ChannelLine.copyUrl(url: String): ChannelLine {
        val originHost = URL(this.url).host
        val newHost = URL(url).host
        return if (originHost == newHost) this.copy(url = url)
        else this.copy(
            httpReferrer = null,
            httpOrigin = null,
            httpCookie = null,
            url = url
        )
    }

    private suspend fun getUrlBitmap(line: ChannelLine, lookupdepth: Int = 0): Bitmap? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        if (lookupdepth > 4) return@withContext null
        if (line.hybridType == ChannelLine.HybridType.WebView){
            return@withContext null
        }
        try {
            conn = (URL(line.url).openConnection() as HttpURLConnection).apply {
                line.httpUserAgent.nullIfBlank()?.let { setRequestProperty("User-Agent", it) }
                line.httpReferrer.nullIfBlank()?.let { setRequestProperty("Referer", it) }
                line.httpOrigin.nullIfBlank()?.let { setRequestProperty("Origin", it) }
                line.httpCookie.nullIfBlank()?.let { setRequestProperty("Cookie", it) }
                setRequestProperty("X-Request-Snapshot", "1")
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 15_000
                connect()
            }

            val responseCode = conn.responseCode
            if (responseCode in 300..399) {
                val location = conn.getHeaderField("Location")
                val redirectedUrl = location?.let { URL(URL(line.url), it).toString() }
                if (!redirectedUrl.isNullOrEmpty()) {
                    return@withContext getUrlBitmap(line.copyUrl(redirectedUrl), lookupdepth + 1)
                }
            }

            if (responseCode != HttpURLConnection.HTTP_OK) {
                return@withContext null
            }

            val contentType = (conn.contentType ?: "").lowercase()
            when {
                contentType.startsWith("image/") -> {
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                }

                contentType.startsWith("text/")
                        || contentType.contains("mpegurl")
                        || contentType.contains("x-mpegurl")
                        || line.url.endsWith(".m3u8", ignoreCase = true) -> {
                    // 认为是 m3u8
                    val m3u8Content = conn.inputStream.bufferedReader().use { it.readText() }
                    val baseUrl = URL(line.url)
                    val candidates = m3u8Content
                        .lineSequence()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && !it.startsWith("#") }
                        .map { if (it.startsWith("http")) it else URL(baseUrl, it).toString() }

                    for (m3u8Url in candidates) {
                        val bmp = getUrlBitmap(line.copyUrl(m3u8Url), lookupdepth + 1)
                        if (bmp != null) {
                            return@withContext bmp
                        }
                    }
                    null
                }
                
                else -> {
                    withContext(NonCancellable) {
                        val retriever = MediaMetadataRetriever()
                        try {
                            Log.d("M3u8AnalysisUtil", "getFirstFrame: ${line.url}")
                            val headers = mutableMapOf<String, String>().apply {
                                line.httpUserAgent.nullIfBlank()?.let { put("User-Agent", it) }
                                line.httpReferrer.nullIfBlank()?.let { put("Referer", it) }
                                line.httpOrigin.nullIfBlank()?.let { put("Origin", it) }
                                line.httpCookie.nullIfBlank()?.let { put("Cookie", it) }
                            }.filterBlankValues()
                            retriever.setDataSource(line.url, headers)
                            retriever.getFrameAtTime(
                                0,
                                MediaMetadataRetriever.OPTION_CLOSEST
                            )
                        } finally {
                            retriever.release()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("M3u8AnalysisUtil", "getUrlBitmap error: ${line.url}", e)
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    @Volatile
    private var parallelCount: Int = 5

    @Volatile
    private var semaphore: Semaphore = Semaphore(parallelCount)

    /**
     * 频道预览并行抓帧数注入点。由 tv 模块在启动时注入，
     * 读取 Configs.channelPreviewParallelCount；core/util 不能反向依赖 tv 模块。
     */
    var parallelCountProvider: () -> Int = { 5 }

    /**
     * 列表懒渲染（预览抓帧速率节流）注入点。
     * - enabled：是否启用速率闸门（Configs.uiLazyRender）。
     * - batchSize：每 interval 放行的请求数（Configs.uiLazyRenderParallelCount）。
     * - intervalMs：放行间隔毫秒（Configs.uiLazyRenderInterval，-1 表示不等待）。
     */
    var lazyRenderProvider: () -> LazyRenderConfig = { LazyRenderConfig() }

    data class LazyRenderConfig(
        val enabled: Boolean = false,
        val batchSize: Int = 1,
        val intervalMs: Long = -1L,
    )

    // 速率闸门状态：记录当前间隔窗口内已放行数与窗口起点。
    @Volatile
    private var rateWindowStart: Long = 0L

    @Volatile
    private var rateReleasedInWindow: Int = 0

    /**
     * 由调用方在配置变更时调用，按当前 parallelCountProvider 重建限流器。
     * Semaphore 是热资源，不能每次 getFirstFrame 都新建，仅在配置变更时重建。
     */
    fun updateParallelCount() {
        val n = parallelCountProvider().coerceAtLeast(1)
        if (n != parallelCount) {
            parallelCount = n
            semaphore = Semaphore(n)
        }
    }

    suspend fun getFirstFrame(line: ChannelLine): Bitmap? = semaphore.withPermit {
        awaitRateSlot()
        try {
            getUrlBitmap(line)
        } catch (e: Exception) {
            Log.e("M3u8AnalysisUtil", "getFirstFrame: Failed to retrieve frame", e)
            null
        }
    }

    /**
     * 列表懒渲染启用时，按 [lazyRenderProvider] 的 batchSize/intervalMs 做速率闸门，
     * 避免滚动列表时大量 item 同时抢首帧造成网络/解码尖峰。
     */
    private suspend fun awaitRateSlot() {
        val cfg = lazyRenderProvider()
        if (!cfg.enabled || cfg.intervalMs <= 0 || cfg.batchSize <= 0) return
        synchronized(this) {
            val now = System.currentTimeMillis()
            if (now - rateWindowStart >= cfg.intervalMs) {
                rateWindowStart = now
                rateReleasedInWindow = 0
            }
            rateReleasedInWindow++
        }
        // 当前窗口已超出 batchSize 时，等到下个窗口。
        if (rateReleasedInWindow > cfg.batchSize) {
            kotlinx.coroutines.delay(cfg.intervalMs)
        }
    }
}