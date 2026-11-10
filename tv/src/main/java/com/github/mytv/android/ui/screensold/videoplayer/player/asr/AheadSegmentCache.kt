package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.util.TreeMap
import kotlin.math.min

/**
 * 领先识别与可见播放器共用的内存分片缓存（仅 Media3 内核）：领先方（HLS 自解析器、HLS/DASH 旁路）
 * 下完一个完整的媒体分片就放进来，可见播放器随后请求同一分片时直接读内存，同一分片不再下两遍。
 *
 * 只存完整的响应体，键为请求地址（带字节范围时再加起点）；清单、播放列表、密钥一律不存。
 * 可见播放器读到某条的末尾即删除（单一消费者），否则 [ttlMs] 后过期。
 * 内存上限：总量 [maxBytes]（默认 min(16 MB, 堆上限 / 16)）、最多 [maxEntries] 条、单条不超过 [maxEntryBytes]，
 * 超出按最近最少使用淘汰。[clear] 之后旧代次的写入一律丢弃（换源、停止时调用）。线程安全。
 */
@OptIn(UnstableApi::class)
class AheadSegmentCache(
    val maxBytes: Long = defaultMaxBytes(),
    private val maxEntries: Int = MAX_ENTRIES,
    private val maxEntryBytes: Long = MAX_ENTRY_BYTES,
    private val ttlMs: Long = TTL_MS,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    class Entry internal constructor(
        val url: String,
        val offset: Long,
        val body: ByteArray,
        /** true = 整个资源（从 0 到末尾）；false = 资源中的一段字节范围，资源总长未知 */
        val completeResource: Boolean,
        val contentType: String?,
        internal val storedAtMs: Long,
    )

    /** 命中：可见请求对应 [Entry.body] 中的 [start, end) */
    class Hit internal constructor(val entry: Entry, val start: Int, val end: Int)

    private data class Key(val url: String, val offset: Long)

    private val lock = Any()

    /** 访问顺序的 LinkedHashMap：迭代首项即最近最少使用 */
    private val entries = LinkedHashMap<Key, Entry>(16, 0.75f, true)
    private var totalBytes = 0L

    /** 当前代次；[clear] 后递增，旧代次的写入一律丢弃 */
    @Volatile var generation = 0L
        private set

    val sizeBytes: Long get() = synchronized(lock) { totalBytes }
    val entryCount: Int get() = synchronized(lock) { entries.size }

    /** 单条最多能存的字节数 */
    val entryLimitBytes: Long get() = min(maxEntryBytes, maxBytes)

    fun isCurrent(generation: Long): Boolean = generation == this.generation

    fun clear() {
        synchronized(lock) {
            generation++
            entries.clear()
            totalBytes = 0L
        }
    }

    /** 存入一个完整的响应体；超限、空体、代次过期时不存，返回是否存入 */
    fun put(
        generation: Long,
        url: String,
        offset: Long,
        body: ByteArray,
        completeResource: Boolean,
        contentType: String? = null,
    ): Boolean {
        val size = body.size.toLong()
        if (size == 0L || size > entryLimitBytes || offset < 0L || (completeResource && offset != 0L)) return false
        synchronized(lock) {
            if (generation != this.generation) return false
            val now = nowMs()
            purgeExpiredLocked(now)
            val key = Key(url, offset)
            entries.remove(key)?.let { totalBytes -= it.body.size }
            val iterator = entries.values.iterator()
            while (iterator.hasNext() && (entries.size >= maxEntries || totalBytes + size > maxBytes)) {
                totalBytes -= iterator.next().body.size
                iterator.remove()
            }
            entries[key] = Entry(url, offset, body, completeResource, contentType, now)
            totalBytes += size
            return true
        }
    }

    /**
     * 查找能完整覆盖请求 [position, position + length) 的条目；[length] 为 [C.LENGTH_UNSET] 表示读到资源末尾，
     * 只有整资源条目能满足。覆盖不全一律算未命中（交回网络）。
     */
    fun lookup(url: String, position: Long, length: Long): Hit? = synchronized(lock) {
        purgeExpiredLocked(nowMs())
        var found: Hit? = null
        var foundKey: Key? = null
        for ((key, entry) in entries) {
            if (entry.url != url) continue
            found = slice(entry, position, length) ?: continue
            foundKey = key
            break
        }
        // 刷新最近使用顺序（迭代中不能 get，否则访问顺序的 LinkedHashMap 会抛并发修改）
        foundKey?.let { entries[it] }
        found
    }

    /** 可见播放器已读到该条末尾：删除（被替换过的条目不动） */
    fun consume(entry: Entry) {
        synchronized(lock) {
            val key = Key(entry.url, entry.offset)
            if (entries[key] === entry) {
                entries.remove(key)
                totalBytes -= entry.body.size
            }
        }
    }

    private fun slice(entry: Entry, position: Long, length: Long): Hit? {
        val size = entry.body.size.toLong()
        val start = position - entry.offset
        if (start < 0L || start >= size || length == 0L) return null
        val end = when {
            length == C.LENGTH_UNSET.toLong() -> if (entry.completeResource) size else return null
            length < 0L || length > size - start -> return null
            else -> start + length
        }
        return Hit(entry, start.toInt(), end.toInt())
    }

    private fun purgeExpiredLocked(now: Long) {
        val iterator = entries.values.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.storedAtMs >= ttlMs) {
                totalBytes -= entry.body.size
                iterator.remove()
            }
        }
    }

    companion object {
        const val MAX_ENTRIES = 6
        const val MAX_ENTRY_BYTES = 8L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 16L * 1024 * 1024
        const val TTL_MS = 120_000L

        /** 总量上限：min(16 MB, 堆上限 / 16)，小堆电视盒子上自动收紧 */
        fun defaultMaxBytes(heapMaxBytes: Long = Runtime.getRuntime().maxMemory()): Long =
            min(MAX_TOTAL_BYTES, heapMaxBytes / 16)

        /**
         * 能进缓存的请求：http(s) GET、没有请求体，且不带 [DataSpec.FLAG_ALLOW_GZIP]——
         * Media3 只给清单、播放列表和 EXT-X-KEY 密钥加这个标志，媒体分片不加。
         */
        fun isCacheableSegmentRequest(
            scheme: String?,
            httpMethod: Int,
            hasHttpBody: Boolean,
            flags: Int,
        ): Boolean = (scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)) &&
            httpMethod == DataSpec.HTTP_METHOD_GET &&
            !hasHttpBody &&
            (flags and DataSpec.FLAG_ALLOW_GZIP) == 0
    }
}

/**
 * 可见播放器数据源链中的缓存读取层（装在 OkHttp 网络源之上）：命中时直接从内存读出请求的那一段，
 * 未命中原样交给网络源。命中的读取以非网络传输上报（不影响 ExoPlayer 带宽估计），码率计量照样计数。
 */
@UnstableApi
class AheadSegmentCacheDataSource(
    private val upstream: DataSource,
    private val cache: AheadSegmentCache,
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val cache: AheadSegmentCache,
        /** 只接收命中缓存的读取事件（码率计量已挂在网络源上，不能再经 addTransferListener 重复挂） */
        private val hitTransferListener: TransferListener? = null,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            AheadSegmentCacheDataSource(upstreamFactory.createDataSource(), cache).also { source ->
                hitTransferListener?.let(source::addHitTransferListener)
            }
    }

    private val hitListeners = ArrayList<TransferListener>(2)
    private var hit: AheadSegmentCache.Hit? = null
    private var hitSpec: DataSpec? = null
    private var readOffset = 0

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
        addHitTransferListener(transferListener)
    }

    private fun addHitTransferListener(listener: TransferListener) {
        if (listener !in hitListeners) hitListeners += listener
    }

    override fun open(dataSpec: DataSpec): Long {
        val found = if (
            AheadSegmentCache.isCacheableSegmentRequest(
                scheme = dataSpec.uri.scheme,
                httpMethod = dataSpec.httpMethod,
                hasHttpBody = dataSpec.httpBody != null,
                flags = dataSpec.flags,
            )
        ) {
            cache.lookup(dataSpec.uri.toString(), dataSpec.position, dataSpec.length)
        } else {
            null
        }
        if (found == null) return upstream.open(dataSpec)
        hitListeners.forEach { it.onTransferInitializing(this, dataSpec, false) }
        hit = found
        hitSpec = dataSpec
        readOffset = found.start
        hitListeners.forEach { it.onTransferStart(this, dataSpec, false) }
        return (found.end - found.start).toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val current = hit ?: return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        val remaining = current.end - readOffset
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val count = min(length, remaining)
        System.arraycopy(current.entry.body, readOffset, buffer, offset, count)
        readOffset += count
        hitSpec?.let { spec -> hitListeners.forEach { it.onBytesTransferred(this, spec, false, count) } }
        // 读到这条的末尾就删：单一消费者，内存尽早还回去
        if (readOffset == current.end && current.end == current.entry.body.size) cache.consume(current.entry)
        return count
    }

    override fun getUri(): Uri? = if (hit != null) hitSpec?.uri else upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> {
        val current = hit ?: return upstream.responseHeaders
        val contentType = current.entry.contentType ?: return emptyMap()
        // 与 OkHttp 一样大小写不敏感；HLS 提取器工厂按 Content-Type 决定先试哪种容器
        return TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER).apply {
            put("Content-Type", listOf(contentType))
        }
    }

    override fun close() {
        if (hit == null) {
            upstream.close()
            return
        }
        val spec = hitSpec
        hit = null
        hitSpec = null
        readOffset = 0
        spec?.let { hitListeners.forEach { listener -> listener.onTransferEnd(this, it, false) } }
    }
}

/**
 * 旁路数据源链中的缓存写入层：媒体分片的响应体完整读完（读满声明长度或读到末尾）才写入缓存，
 * 中途关闭、长度不符或超过单条上限就放弃；对旁路自身的读取完全透明。
 */
@UnstableApi
class AheadSegmentCacheWriter(
    private val upstream: DataSource,
    private val cache: AheadSegmentCache,
    private val generation: Long,
) : DataSource {

    /** 代次在创建工厂时取定：换源后旧旁路写不进新源的缓存 */
    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val cache: AheadSegmentCache,
    ) : DataSource.Factory {
        private val generation = cache.generation

        override fun createDataSource(): DataSource =
            AheadSegmentCacheWriter(upstreamFactory.createDataSource(), cache, generation)
    }

    private var captureSpec: DataSpec? = null
    private var fixedBuffer: ByteArray? = null
    private var growingBuffer: ByteArrayOutputStream? = null
    private var captured = 0L
    private var contentType: String? = null

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        resetCapture()
        val length = upstream.open(dataSpec)
        if (shouldCapture(dataSpec, length)) {
            captureSpec = dataSpec
            if (length == C.LENGTH_UNSET.toLong()) {
                growingBuffer = ByteArrayOutputStream(CAPTURE_INITIAL_BYTES)
            } else {
                fixedBuffer = ByteArray(length.toInt())
            }
            contentType = upstream.responseHeaders.entries
                .firstOrNull { "Content-Type".equals(it.key, ignoreCase = true) }
                ?.value
                ?.firstOrNull()
        }
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = upstream.read(buffer, offset, length)
        if (captureSpec != null) {
            if (read == C.RESULT_END_OF_INPUT) {
                completeCapture(reachedEnd = true)
            } else if (read > 0) {
                appendCapture(buffer, offset, read)
            }
        }
        return read
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        resetCapture()
        upstream.close()
    }

    private fun shouldCapture(dataSpec: DataSpec, length: Long): Boolean =
        cache.isCurrent(generation) &&
            AheadSegmentCache.isCacheableSegmentRequest(
                scheme = dataSpec.uri.scheme,
                httpMethod = dataSpec.httpMethod,
                hasHttpBody = dataSpec.httpBody != null,
                flags = dataSpec.flags,
            ) &&
            (length == C.LENGTH_UNSET.toLong() || length in 1..cache.entryLimitBytes)

    private fun appendCapture(buffer: ByteArray, offset: Int, count: Int) {
        val fixed = fixedBuffer
        if (fixed != null) {
            // 比声明长度还多：响应不一致，放弃
            if (captured + count > fixed.size) {
                resetCapture()
                return
            }
            System.arraycopy(buffer, offset, fixed, captured.toInt(), count)
            captured += count
            // 读满声明长度即完整，读取方未必还会再读一次拿到末尾标记
            if (captured == fixed.size.toLong()) completeCapture(reachedEnd = false)
            return
        }
        val growing = growingBuffer ?: return
        if (captured + count > cache.entryLimitBytes) {
            resetCapture()
            return
        }
        growing.write(buffer, offset, count)
        captured += count
    }

    private fun completeCapture(reachedEnd: Boolean) {
        val spec = captureSpec ?: return
        val body = fixedBuffer?.takeIf { captured == it.size.toLong() }
            ?: growingBuffer?.takeIf { reachedEnd && captured > 0L }?.toByteArray()
        val type = contentType
        resetCapture()
        body ?: return
        cache.put(
            generation = generation,
            url = spec.uri.toString(),
            offset = spec.position,
            body = body,
            completeResource = spec.position == 0L && spec.length == C.LENGTH_UNSET.toLong(),
            contentType = type,
        )
    }

    private fun resetCapture() {
        captureSpec = null
        fixedBuffer = null
        growingBuffer = null
        captured = 0L
        contentType = null
    }

    private companion object {
        const val CAPTURE_INITIAL_BYTES = 256 * 1024
    }
}
