package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.concurrent.atomic.AtomicLong

/**
 * 旁路接收方（渐进式直播领先字幕）。两个回调都在可见播放器的加载线程上调用，必须立即返回、不能等待。
 */
interface ProgressiveTeeSink {
    /**
     * 可见播放器打开成功（尚未读取任何字节）。[instanceId] 区分数据源实例：同一实例对应可见播放器同一个
     * 媒体周期与解复用器。返回本次打开的旁路代次；不旁路时返回 [TeeDataSource.NO_TEE]。
     */
    fun onOpen(
        instanceId: Long,
        dataSpec: DataSpec,
        length: Long,
        responseHeaders: Map<String, List<String>>,
    ): Long

    /** 本代次读到的一段字节；返回 false 表示本次打开不再旁路 */
    fun onData(generation: Long, buffer: ByteArray, offset: Int, length: Int): Boolean
}

/**
 * 可见播放器数据源链里的流式旁路：每次打开都从第一个字节起，把读到的字节原样交给 [ProgressiveTeeSink]，
 * 对可见播放器自身的读取完全透明。旁路这一侧的任何异常都只关掉本次旁路，不影响播放。
 */
@UnstableApi
class TeeDataSource(
    private val upstream: DataSource,
    private val sink: ProgressiveTeeSink,
    private val instanceId: Long,
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val sink: ProgressiveTeeSink,
    ) : DataSource.Factory {
        private val nextInstanceId = AtomicLong()

        override fun createDataSource(): DataSource =
            TeeDataSource(upstreamFactory.createDataSource(), sink, nextInstanceId.incrementAndGet())
    }

    private var teeGeneration = NO_TEE

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        teeGeneration = NO_TEE
        val length = upstream.open(dataSpec)
        teeGeneration = try {
            sink.onOpen(instanceId, dataSpec, length, upstream.responseHeaders)
        } catch (_: Exception) {
            NO_TEE
        }
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = upstream.read(buffer, offset, length)
        val generation = teeGeneration
        if (read > 0 && generation != NO_TEE) {
            val keep = try {
                sink.onData(generation, buffer, offset, read)
            } catch (_: Exception) {
                false
            }
            if (!keep) teeGeneration = NO_TEE
        }
        return read
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        teeGeneration = NO_TEE
        upstream.close()
    }

    companion object {
        const val NO_TEE = -1L
    }
}
