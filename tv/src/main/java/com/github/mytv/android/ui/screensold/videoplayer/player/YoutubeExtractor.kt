package com.github.mytv.android.ui.screensold.videoplayer.player

import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import com.github.mytv.core.data.utils.Logger
import java.util.Locale

/**
 * YouTube 视频提取器
 * 使用 NewPipe Extractor 从 YouTube URL 中提取可播放的流地址
 * - 直播流：返回 HLS 或 DASH URL
 * - 点播视频：生成 DASH MPD 并以 data URI 返回
 */
object YoutubeExtractor {

    private val logger = Logger.create("YoutubeExtractor")
    private var initialized = false

    private const val MPD_TEMPLATE =
        "<MPD xmlns:xsi='http://www.w3.org/2001/XMLSchema-instance' " +
                "xmlns='urn:mpeg:dash:schema:mpd:2011' " +
                "xsi:schemaLocation='urn:mpeg:dash:schema:mpd:2011 DASH-MPD.xsd' " +
                "type='static' " +
                "mediaPresentationDuration='PT%sS' " +
                "minBufferTime='PT1.500S' " +
                "profiles='urn:mpeg:dash:profile:isoff-on-demand:2011'>\n" +
                "<Period duration='PT%sS' start='PT0S'>\n" +
                "%s\n" +
                "%s\n" +
                "</Period>\n" +
                "</MPD>"

    private const val ADAPTATION_SET_TEMPLATE =
        "<AdaptationSet lang='chi'>\n" +
                "<ContentComponent contentType='%s'/>\n" +
                "<Representation id='%d' bandwidth='%d' codecs='%s' mimeType='%s' %s>\n" +
                "<BaseURL>%s</BaseURL>\n" +
                "<SegmentBase indexRange='%s'>\n" +
                "<Initialization range='%s'/>\n" +
                "</SegmentBase>\n" +
                "</Representation>\n" +
                "</AdaptationSet>"

    /**
     * 判断是否为 YouTube URL
     */
    fun isYoutubeUrl(url: String): Boolean {
        return try {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            host.contains("youtube.com") || host.contains("youtu.be")
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    private fun ensureInitialized() {
        if (!initialized) {
            NewPipe.init(NewPipeDownloader.get(), Localization.fromLocale(Locale.getDefault()))
            initialized = true
            logger.i("NewPipe Extractor 初始化完成")
        }
    }

    /**
     * 从 YouTube URL 提取可播放的流地址
     * @return 可播放的 URL（HLS/DASH URL 或 data: MPD URI）
     */
    suspend fun extract(url: String): String = withContext(Dispatchers.IO) {
        ensureInitialized()
        logger.i("开始提取 YouTube 视频: $url")

        val info = StreamInfo.getInfo(url)
        logger.i("视频标题: ${info.name}, 类型: ${info.streamType}")

        if (isLive(info)) {
            getLiveUrl(info)
        } else {
            getMpdDataUri(info)
        }
    }

    private fun isLive(info: StreamInfo): Boolean {
        return StreamType.LIVE_STREAM == info.streamType
    }

    private fun getLiveUrl(info: StreamInfo): String {
        return when {
            info.hlsUrl.isNotEmpty() -> {
                logger.i("使用 HLS 直播流: ${info.hlsUrl}")
                info.hlsUrl
            }
            info.dashMpdUrl.isNotEmpty() -> {
                logger.i("使用 DASH 直播流: ${info.dashMpdUrl}")
                info.dashMpdUrl
            }
            else -> {
                logger.e("未找到可用的直播流地址")
                ""
            }
        }
    }

    private fun getMpdDataUri(info: StreamInfo): String {
        val videoAdaptations = StringBuilder()
        val audioAdaptations = StringBuilder()

        for (format in info.videoOnlyStreams) {
            videoAdaptations.append(buildVideoAdaptationSet(format))
        }

        for (format in info.audioStreams) {
            audioAdaptations.append(buildAudioAdaptationSet(format))
        }

        val mpd = String.format(
            Locale.ROOT,
            MPD_TEMPLATE,
            info.duration,
            info.duration,
            videoAdaptations,
            audioAdaptations
        )

        logger.i("生成 DASH MPD，视频流: ${info.videoOnlyStreams.size}，音频流: ${info.audioStreams.size}")
        return "data:application/dash+xml;base64," +
                Base64.encodeToString(mpd.toByteArray(), Base64.DEFAULT)
    }

    private fun buildVideoAdaptationSet(format: VideoStream): String {
        val iTag = format.itag
        val bitrate = format.bitrate
        val codecs = format.codec
        val mimeType = format.format?.mimeType ?: "video/mp4"
        val url = format.content.replace("&", "&amp;")
        val initRange = "${format.initStart}-${format.initEnd}"
        val indexRange = "${format.indexStart}-${format.indexEnd}"
        val param = String.format(
            Locale.ROOT,
            "height='%d' width='%d' frameRate='%d' maxPlayoutRate='1' startWithSAP='1'",
            format.height, format.width, format.fps
        )
        return String.format(
            Locale.ROOT,
            ADAPTATION_SET_TEMPLATE,
            "video", iTag, bitrate, codecs, mimeType, param, url, indexRange, initRange
        )
    }

    private fun buildAudioAdaptationSet(format: AudioStream): String {
        val iTag = format.itag
        val bitrate = format.bitrate
        val codecs = format.codec
        val mimeType = format.format?.mimeType ?: "audio/mp4"
        val url = format.content.replace("&", "&amp;")
        val initRange = "${format.initStart}-${format.initEnd}"
        val indexRange = "${format.indexStart}-${format.indexEnd}"
        val sampleRate = try {
            format.itagItem?.sampleRate ?: 44100
        } catch (_: Exception) {
            44100
        }
        val param = String.format(
            Locale.ROOT,
            "subsegmentAlignment='true' audioSamplingRate='%d'",
            sampleRate
        )
        return String.format(
            Locale.ROOT,
            ADAPTATION_SET_TEMPLATE,
            "audio", iTag, bitrate, codecs, mimeType, param, url, indexRange, initRange
        )
    }
}
