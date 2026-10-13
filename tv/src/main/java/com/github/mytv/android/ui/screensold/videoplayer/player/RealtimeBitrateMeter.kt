package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 实测拉流码率：统计数据源真实读出的网络字节，按秒采样后取最近 [WINDOW_SAMPLES] 秒的
 * 滑动窗口平均。直播装载会暂停或追赶缓冲，秒级瞬时值抖动大，窗口平均才接近真实流码率。
 */
@OptIn(UnstableApi::class)
internal class RealtimeBitrateMeter(
    scope: CoroutineScope,
    private val onUpdate: (bps: Int) -> Unit,
) : TransferListener {

    private val totalBytes = AtomicLong(0L)

    private val tickJob: Job = scope.launch {
        val window = ArrayDeque<Long>()
        var lastTotal = 0L
        var hasBytes = false
        while (isActive) {
            delay(SAMPLE_INTERVAL_MS)
            val total = totalBytes.get()
            window.addLast(total - lastTotal)
            lastTotal = total
            if (window.size > WINDOW_SAMPLES) {
                window.removeFirst()
            }
            if (!hasBytes) {
                // 本地文件或尚未起播：始终没有网络字节，不发布，避免显示误导性的 0
                if (total == 0L) continue
                hasBytes = true
            }
            val bps = window.sum() * 8 / window.size
            onUpdate(bps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
    }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    override fun onBytesTransferred(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean,
        bytesTransferred: Int,
    ) {
        totalBytes.addAndGet(bytesTransferred.toLong())
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    fun stop() {
        tickJob.cancel()
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 1_000L
        private const val WINDOW_SAMPLES = 5
    }
}
