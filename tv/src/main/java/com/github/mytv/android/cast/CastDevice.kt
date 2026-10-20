package com.github.mytv.android.cast

/** 投屏协议 */
enum class CastProtocol {
    /** DLNA（SSDP 发现 + SOAP 控制） */
    DLNA,

    /** AirPlay（mDNS 发现 + HTTP /play 推送） */
    AIRPLAY,

    /** Google Cast（mDNS 发现 + CASTV2 TLS 会话推送） */
    GOOGLE_CAST,
}

/**
 * 投屏目标设备（DLNA MediaRenderer 来自 SSDP 发现 + 设备描述 XML；AirPlay / Google Cast 来自 mDNS 发现）
 */
data class CastDevice(
    /** 设备唯一标识（DLNA 为 UDN uuid:xxx；AirPlay / Google Cast 为 mDNS 实例名） */
    val id: String,
    /** 设备名称（DLNA friendlyName；AirPlay TXT Name、Google Cast TXT fn 或实例名） */
    val name: String,
    /** 设备 IP */
    val host: String,
    /** 控制地址（DLNA 为 AVTransport 绝对 URL；AirPlay / Google Cast 为 http://host:port） */
    val controlUrl: String,
    /** AVTransport 事件订阅地址（绝对 URL，可能为空） */
    val eventUrl: String? = null,
    /** 投屏协议（默认 DLNA，不影响既有构造调用点） */
    val protocol: CastProtocol = CastProtocol.DLNA,
)

/** 投屏发送端状态 */
enum class CastState {
    /** 空闲 */
    IDLE,

    /** 连接中（SetAVTransportURI / Play 下发中） */
    CONNECTING,

    /** 投屏中 */
    CASTING,

    /** 失败 */
    FAILED,
}

/** 发送端/接收端共用的 XML 文本处理（不引入 XML 库，只处理转义） */
internal object CastXml {

    /** XML 文本转义（属性值/元素文本通用） */
    fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    /** XML 文本反转义 */
    fun unescape(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    /**
     * SOAP 元数据可能被多层转义（DIDL 整体作为 SOAP 字符串再转义一次），
     * 反转义到不再是转义 XML 为止（最多 3 层，防止极端死循环）
     */
    fun unescapeDeep(text: String): String {
        var result = text
        var count = 0
        while (count < 3 && result.startsWith("&lt;")) {
            result = unescape(result)
            count++
        }
        return result
    }
}
