// https://github.com/aaa1115910/bv/blob/develop/app/shared/src/main/kotlin/dev/aaa1115910/bv/util/CodecUtil.kt
package com.github.mytv.core.data.utils

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.util.Range
import androidx.annotation.RequiresApi
import androidx.core.util.toRange
import androidx.compose.runtime.snapshots.SnapshotStateList

fun <T> SnapshotStateList<T>.swapList(newList: List<T>) {
    clear()
    addAll(newList)
}

object CodecUtil {
    fun parseCodecs(type: CodecType? = null): List<CodecInfoData> {
        return MediaCodecList(MediaCodecList.ALL_CODECS)
            .codecInfos.asSequence()
            .filter { type == null || CodecType.fromMediaCodecInfo(it) == type }
            .map { CodecInfoData.fromCodecInfo(it) }
            .toList()
    }
}

data class CodecInfoData(
    val name: String,
    val mimeType: String,
    val type: CodecType,
    val mode: CodecMode,
    val media: CodecMedia,
    //val codecProvider: CodecProvider,
    val maxSupportedInstances: Int?,
    val colorFormats: List<Int>,
    val audioBitrateRange: IntRange?,
    val videoBitrateRange: IntRange?,
    val videoFrame: IntRange?,
    val supportedFrameRates: List<SupportedFrameRate>,
    val achievableFrameRates: List<SupportedFrameRate>,
    val hash: Int = name.hashCode() * 31 + mimeType.hashCode()
) {
    companion object {
        fun fromCodecInfo(codecInfo: MediaCodecInfo): CodecInfoData {
            val supportedTypes = codecInfo.supportedTypes
            val capabilities = if (supportedTypes.isNotEmpty()) codecInfo.getCapabilitiesForType(supportedTypes.first()) else null
            return CodecInfoData(
                name = codecInfo.name,
                mimeType = capabilities?.mimeType ?: "",
                type = CodecType.fromMediaCodecInfo(codecInfo),
                mode = CodecMode.fromMediaCodecInfo(codecInfo),
                media = CodecMedia.fromMediaCodecInfo(codecInfo),
                maxSupportedInstances = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                    capabilities?.maxSupportedInstances ?: null else null,
                colorFormats = capabilities?.colorFormats?.toList() ?: emptyList(),
                audioBitrateRange = runCatching { capabilities?.audioCapabilities?.bitrateRange?.let { it.lower..it.upper } }.getOrNull(),
                videoBitrateRange = runCatching { capabilities?.videoCapabilities?.bitrateRange?.let { it.lower..it.upper } }.getOrNull(),
                videoFrame = runCatching { capabilities?.videoCapabilities?.supportedFrameRates?.let { it.lower..it.upper } }.getOrNull(),
                supportedFrameRates = runCatching { codecInfo.getSupportedFrameRates() }
                    .getOrDefault(emptyList()),
                achievableFrameRates = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) codecInfo.getAchievableFrameRates() else emptyList()
                }.getOrDefault(emptyList())
            )
        }
    }
}

enum class CodecType {
    Encoder,
    Decoder;

    companion object {
        fun fromMediaCodecInfo(mediaCodecInfo: MediaCodecInfo): CodecType {
            return if (mediaCodecInfo.isEncoder) Encoder else Decoder
        }

    }
}

enum class CodecMedia {
    Audio,
    Video;

    companion object {
        fun fromMediaCodecInfo(mediaCodecInfo: MediaCodecInfo): CodecMedia {
            return if (mediaCodecInfo.isAudioCodec()) Audio else Video
        }
    }
}

enum class CodecMode {
    Hardware,
    Software;

    companion object {
        fun fromMediaCodecInfo(mediaCodecInfo: MediaCodecInfo): CodecMode {
            // 系统标记优先；OMX.google.* 在 Android 10–12 两个标记都不带（会被误判成硬解），落到下面按名称判断
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (mediaCodecInfo.isHardwareAccelerated) return Hardware
                if (mediaCodecInfo.isSoftwareOnly) return Software
            }

            if (mediaCodecInfo.isAudioCodec()) return Software

            val name = mediaCodecInfo.name
            if (name.contains("omx.brcm.video", true)
                && name.contains("hw", true)
            ) return Hardware
            if (name.startsWith("omx.marvell.video.hw", true)) return Hardware
            if (name.startsWith("omx.intel.hw_vd", true)) return Hardware
            if (name.startsWith("omx.qcom", true) && name.endsWith("hw")) return Hardware
            if (name.startsWith("c2.vda.arc", true)
                || name.startsWith("arc.")
            ) return Hardware

            return if (
                name.startsWith("omx.google.", true)
                || name.contains("ffmpeg", true)
                || (name.startsWith("omx.sec.", true) && name.contains(".sw.", true))
                || name.equals("omx.qcom.video.decoder.hevcswvdec", true)
                || name.startsWith("c2.android.", true)
                || name.startsWith("c2.google.", true)
                || name.startsWith("omx.sprd.soft.", true)
                || name.startsWith("omx.avcodec.", true)
                || name.startsWith("omx.pv", true)
                || name.endsWith("sw", true)
                || name.endsWith("sw.dec", true)
                || name.endsWith("sw_vd", true)
                || (!name.startsWith("omx.", true) && !name.startsWith("c2.", true))
            ) Software else Hardware
        }
    }
}

private fun MediaCodecInfo.isAudioCodec(): Boolean {
    return supportedTypes.joinToString().contains("audio")
}

private val resolutions = mapOf(
    480 to 360,
    720 to 480,
    1280 to 720,
    1920 to 1080,
    2560 to 1440,
    3840 to 2160,
    7680 to 4320
)

data class SupportedFrameRate(
    val resolution: Pair<Int, Int>,
    val frameRate: Range<Double>,
    val unsupported: Boolean
)

private fun MediaCodecInfo.getSupportedFrameRates(): List<SupportedFrameRate> {
    return resolutions.map { (width, height) ->
        val frameRates = runCatching {
            val videoCapabilities = getCapabilitiesForType(supportedTypes.first()).videoCapabilities
            videoCapabilities?.getSupportedFrameRatesFor(width, height)
        }.getOrNull()
        SupportedFrameRate(
            resolution = width to height,
            frameRate = frameRates ?: ((0.0..0.0).toRange()),
            unsupported = frameRates == null
        )
    }
}

@RequiresApi(Build.VERSION_CODES.M)
private fun MediaCodecInfo.getAchievableFrameRates(): List<SupportedFrameRate> {
    return resolutions.map { (width, height) ->
        val frameRates = runCatching {
            val videoCapabilities = getCapabilitiesForType(supportedTypes.first()).videoCapabilities
            videoCapabilities?.getAchievableFrameRatesFor(width, height)
        }.getOrNull()
        SupportedFrameRate(
            resolution = width to height,
            frameRate = frameRates ?: ((0.0..0.0).toRange()),
            unsupported = frameRates == null
        )
    }
}