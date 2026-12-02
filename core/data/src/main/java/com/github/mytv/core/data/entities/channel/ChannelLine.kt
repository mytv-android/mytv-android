package com.github.mytv.core.data.entities.channel

import com.github.mytv.core.data.utils.ChannelUtil
import kotlinx.serialization.Serializable

/**
 * 频道线路
 */
@Serializable
data class ChannelLine(
    val url: String = "",
    val httpUserAgent: String? = null,
    val httpReferrer: String? = null,
    val httpOrigin: String? = null,
    val httpCookie: String? = null,

    /**
     * 线路级代理：聚合配置合并线路时继承来源子源的代理，
     * 为空时播放端按当前订阅源代理、全局代理依次回落
     */
    val httpProxy: String? = null,
    val hybridType: HybridType = HybridType.None,
    val name: String? = if (url.contains("$")) url.split("$").lastOrNull() else null,
    val manifestType: String? = null,
    val licenseType: String? = null,
    val licenseKey: String? = null,
    val playbackType: Int? = null,
    val playbackFormat: String? = null,
    val hosts: Map<String, String> = emptyMap(),

    /**
     * Stalker Portal：是否需要 create_link 换取临时播放地址。
     * null 表示门户未给出 use_http_tmp_link/use_load_balancing，按需要处理。
     */
    val stalkerNeedsCreateLink: Boolean? = null,

    /**
     * Stalker Portal：频道/命令 id，create_link 生成 play_token 直链时使用。
     * 与 DRM 的 [licenseKey] 分开，避免门户频道被误判为受 DRM 保护。
     */
    val stalkerStreamId: String? = null,

    /**
     * 分组级参数 IJKAD：IJK analyzeduration（微秒），仅对当前频道生效，不写入全局设置
     */
    val ijkAnalyzeDurationUs: Long? = null,

    /**
     * 分组级参数 EXOBM：Media3 起播缓冲（毫秒），仅对当前频道生效，不写入全局设置
     */
    val exoStartBufferMs: Int? = null,

    /**
     * tvbus 源的 provider 配置（订阅里 `#core#` 指令行的 JSON 原文）：
     * 引擎地址、预制鉴权响应、包名与签名伪装。普通源为 null。
     *
     * 只在内存里跟着线路走、不落库：`channel_lines` 表只写不读（见 LibraryMappers），
     * 播放永远用新解析出来的线路，重启后由下次刷新重新带上。
     */
    val tvbusCore: String? = null,

    /**
     * 融合频道 id：只有融合频道展示用的 Channel 的线路才带，播放端看到它就启动声音一路。
     * 同 [tvbusCore] 只随 JSON 走、不落库。
     */
    val fusionId: String? = null,

    /**
     * 聚合配置合并线路时记下这条线路来自哪个子源（线路面板显示「来自 xxx」）。
     * 同 [tvbusCore] 只随 JSON 走、不落库。
     */
    val subSourceName: String? = null,
    var proceedUrl: String? = null,
) {
    val playableUrl:String
        get() = (proceedUrl ?: url).getPlayableUrl()

    /**
     * 线路是否支持回看：显式 playbackType，或 URL 本身可被识别为回放源。
     * 融合频道一期不做回看 / 时移（两路时移流对齐要另做），按地址推断的也不算。
     */
    val supportPlayback: Boolean
        get() = fusionId == null && (playbackType != null || ChannelUtil.urlSupportPlayback(url))

    override fun equals(other: Any?): Boolean {
        if (other !is ChannelLine) return false
        return url == other.url && httpUserAgent == other.httpUserAgent
            && httpReferrer == other.httpReferrer && hybridType == other.hybridType
            && httpOrigin == other.httpOrigin && httpCookie == other.httpCookie
            && httpProxy == other.httpProxy
            && name == other.name && manifestType == other.manifestType
            && licenseType == other.licenseType && licenseKey == other.licenseKey
            && playbackType == other.playbackType && playbackFormat == other.playbackFormat
            && hosts == other.hosts && stalkerNeedsCreateLink == other.stalkerNeedsCreateLink
            && stalkerStreamId == other.stalkerStreamId && tvbusCore == other.tvbusCore
            && fusionId == other.fusionId && subSourceName == other.subSourceName
    }

    override fun hashCode(): Int {
        var result = url.hashCode()
        result = 31 * result + (httpUserAgent?.hashCode() ?: 0)
        result = 31 * result + (httpReferrer?.hashCode() ?: 0)
        result = 31 * result + (httpOrigin?.hashCode() ?: 0)
        result = 31 * result + (httpCookie?.hashCode() ?: 0)
        result = 31 * result + (httpProxy?.hashCode() ?: 0)
        result = 31 * result + hybridType.hashCode()
        result = 31 * result + (name?.hashCode() ?: 0)
        result = 31 * result + (manifestType?.hashCode() ?: 0)
        result = 31 * result + (licenseType?.hashCode() ?: 0)
        result = 31 * result + (licenseKey?.hashCode() ?: 0)
        result = 31 * result + (playbackType ?: 0)
        result = 31 * result + (playbackFormat?.hashCode() ?: 0)
        result = 31 * result + hosts.hashCode()
        result = 31 * result + (stalkerNeedsCreateLink?.hashCode() ?: 0)
        result = 31 * result + (stalkerStreamId?.hashCode() ?: 0)
        result = 31 * result + (tvbusCore?.hashCode() ?: 0)
        // 为空时不参与：频道 hash 含线路 hash，已存的上次播放 / 历史快照要和升级后新解析的频道对得上
        fusionId?.let { result = 31 * result + it.hashCode() }
        subSourceName?.let { result = 31 * result + it.hashCode() }
        return result
    }

    companion object {
        val EXAMPLE =
            ChannelLine(
                url = "http://1.2.3.4/live/stream.m3u8",
                name = "example",
                httpUserAgent = "okhttp",
            )
    }

    enum class HybridType {
        None,
        WebView,
        WebViewVideo,
        JavaScript,
        StalkerPortal,
    }
    private fun String.getPlayableUrl(): String {
        return this.substringBefore("$").let {
            // 修复部分链接无法播放，实际请求时?将去掉，导致链接无法访问，因此加上一个t
            if (this.endsWith("?")) "${it}t" else it
        }.removePrefix("webview://").removePrefix("video://")
    }
}