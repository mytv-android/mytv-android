package com.github.mytv.core.data.rust

import com.github.mytv.core.data.utils.Loggable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.util.TimeZone

/**
 * Rust 核心库（XMLTV → .epgb）。库缺失、ABI 版本不一致或调用失败时，
 * 调用方回退 Kotlin 解析，不影响功能。
 */
object RustCore : Loggable("RustCore") {
    /** 与 rust-core 侧一致；改 JNI 签名必须同时提升并重编 .so。 */
    private const val ABI_VERSION = 1

    val isAvailable: Boolean by lazy {
        runCatching {
            System.loadLibrary("mytv_core")
            nativeAbiVersion() == ABI_VERSION
        }.onFailure { log.w("Rust 核心库不可用，回退 Kotlin 解析", it) }.getOrDefault(false)
    }

    @JvmStatic
    private external fun nativeAbiVersion(): Int

    /**
     * @return [频道数, 节目数]
     * @throws IllegalStateException 解析失败或已取消
     */
    @JvmStatic
    private external fun xmltvToEpgb(
        xmlPath: String,
        outPath: String,
        tzTable: LongArray,
        preferredLanguage: String,
        timeZoneOffsetHours: Int,
        cancelFlag: ByteBuffer,
    ): LongArray

    /**
     * 解析 [xml] 并写入 [out]。协程取消时通过 DirectByteBuffer 通知 native 尽快返回。
     *
     * @return [频道数, 节目数]
     */
    suspend fun convert(
        xml: File,
        out: File,
        preferredLanguage: String,
        timeZoneOffsetHours: Int,
    ): LongArray = coroutineScope {
        val cancelFlag = ByteBuffer.allocateDirect(1)
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                cancelFlag.put(0, 1.toByte())
            }
        }
        try {
            xmltvToEpgb(
                xml.absolutePath,
                out.absolutePath,
                timeZoneTable(),
                preferredLanguage,
                timeZoneOffsetHours,
                cancelFlag,
            )
        } finally {
            watcher.cancel()
        }
    }

    /**
     * 设备时区表：[分段起点毫秒, UTC 偏移毫秒, ...]，覆盖前后 30 天。
     * Rust 不带时区数据库，按此表把本地时间换算成时间戳；切换点二分到分钟精度。
     */
    private fun timeZoneTable(): LongArray {
        val timeZone = TimeZone.getDefault()
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val start = now - 30 * day
        val end = now + 30 * day

        val table = ArrayList<Long>(8)
        var offset = timeZone.getOffset(start)
        table.add(start)
        table.add(offset.toLong())

        var sample = start + day
        while (sample <= end) {
            val sampleOffset = timeZone.getOffset(sample)
            if (sampleOffset != offset) {
                var low = sample - day
                var high = sample
                while (high - low > 60_000L) {
                    val mid = (low + high) / 2
                    if (timeZone.getOffset(mid) == offset) low = mid else high = mid
                }
                table.add(high)
                table.add(sampleOffset.toLong())
                offset = sampleOffset
            }
            sample += day
        }
        return table.toLongArray()
    }
}
