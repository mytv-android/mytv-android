package com.github.mytv.android.ui.screensold.videoplayer.player

import android.media.MediaCodecList
import android.os.Build

/**
 * 运行期更换视频输出 Surface 的兼容性判定。
 *
 * 部分 SoC 的视频解码器不支持运行期更换输出 Surface：共享播放器在不同页面/PlayerView 之间交接时，
 * media3 默认对在役解码器调 `MediaCodec.setOutputSurface`，在这些解码器上会抛
 * IllegalArgumentException（NVT）或切换后不出画（Amlogic/TPV），随后重试还会撞上
 * BufferQueue 已连接（-22）。解决办法是 Surface 变化时释放并重建解码器，
 * 即让 [androidx.media3.exoplayer.video.MediaCodecVideoRenderer.codecNeedsSetOutputSurfaceWorkaround] 返回 true。
 *
 * 这里只负责「出厂默认值该不该开」，不参与播放路径判定：用户手动覆盖后以持久化值为准。
 */

/** 已知运行期换面有问题的解码器名前缀（OMX 与 Codec2 两种命名都要覆盖） */
internal fun decoderHasKnownSurfaceSwitchIssue(name: String): Boolean =
    name.startsWith("OMX.amlogic.", true) || name.startsWith("c2.amlogic.", true) ||
        name.startsWith("OMX.NVT.", true) || name.startsWith("c2.nvt.", true)

/** 已知换面有问题的整机缺陷机型 */
private fun isKnownAffectedManufacturer(): Boolean =
    Build.MANUFACTURER?.equals("TPV", ignoreCase = true) == true

private fun deviceHasAffectedDecoder(): Boolean =
    MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any {
        !it.isEncoder && decoderHasKnownSurfaceSwitchIssue(it.name)
    }

/**
 * 「换面重建解码器」的出厂默认值：进程内只算一次。
 *
 * 整体包 runCatching：查询失败（如 JVM 单测环境下 MediaCodecList 是 stub、Build.MANUFACTURER 为 null）按关闭处理。
 */
val deviceDefaultsToSurfaceRecreateCompat: Boolean by lazy {
    runCatching {
        isKnownAffectedManufacturer() || deviceHasAffectedDecoder()
    }.getOrDefault(false)
}
