package com.github.mytv.core.data.entities.epgsource

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.utils.Globals
import java.io.File

/**
 * 节目单来源
 */
@Immutable
@Serializable
data class EpgSource(
    /**
     * 名称
     */
    val name: String = "",

    /**
     * 链接
     */
    val url: String = "",

    /**
     * 解析格式：XML / DIYP / SPTV / LOVETV / STALKER。
     * 为空（null）时按链接自动探测，见 [EpgSourceType.fromUrl]；显式指定时优先于链接探测。
     */
    val format: String? = null,

    /**
     * 缓存时段（小时）：-1 跟随全局刷新时间阈值，0 不缓存
     */
    val cacheHour: Int = -1,

    /**
     * 节目时间偏移（小时），-12 ~ 12，0 表示使用默认时区。
     * 用于源端节目时间与本地时区不一致的场景，解析时按此偏移平移节目起止时间。
     */
    val timeZoneOffset: Int = 0,

    /**
     * 缓存写入外部存储：开启且外部目录可用时，该源缓存放在外部存储目录下
     */
    val externalStorage: Boolean = false,

    /**
     * Stalker Portal 内置节目单连接信息：仅在「节目单跟随订阅源」时由 App
     * 从当前订阅源填充，属于运行期数据，不参与序列化/持久化。
     */
    @Transient
    val stalkerPortalUrl: String? = null,
    @Transient
    val stalkerMac: String? = null,
    @Transient
    val stalkerUserName: String? = null,
    @Transient
    val stalkerPassword: String? = null,

    /**
     * 订阅源代理：节目单跟随订阅源且该源配置了代理时由 App 填充，
     * 抓取时并入 [com.github.mytv.core.data.network.DownloadProxy] 的解析优先级。属于运行期数据，不参与序列化/持久化。
     */
    @Transient
    val httpProxy: String? = null,
) {

    /**
     * 该节目单源的类型：优先按 [format] 显式指定的解析格式，未指定（或无法识别）时再按 URL 自动探测。
     * DIYP/LOVETV/SPTV 是"每频道若干次请求"的 JSON 源
     * （diyp://{name}{date} / lovetv://{name}{date} / sptv://{name}）。
     */
    val type: EpgSourceType
        get() = EpgSourceType.fromName(format) ?: EpgSourceType.fromUrl(url)

    /**
     * 缓存文件名（相对内部缓存目录），仅用于展示等场景；实际读写见 [cacheFile]。
     */
    fun cacheFileName(ext: String) =
        "${cacheDir.name}/epg_source_${hashCode().toUInt().toString(16)}.$ext"

    /**
     * 该源缓存文件：[externalStorage] 开启且外部目录可用时位于外部存储，否则位于内部缓存目录。
     */
    fun cacheFile(ext: String) =
        File(if (useExternalStorage) externalCacheDir ?: cacheDir else cacheDir,
            "epg_source_${hashCode().toUInt().toString(16)}.$ext")

    /**
     * 是否使用外部存储缓存目录
     */
    private val useExternalStorage: Boolean
        get() = externalStorage && externalCacheDir != null

    companion object {
        /** 内部缓存目录 */
        val cacheDir by lazy { File(Globals.cacheDir, "epg_source_cache") }

        /** 外部存储缓存目录，外部存储不可用时为 null */
        val externalCacheDir: File?
            get() = runCatching {
                Globals.context.getExternalFilesDir(null)?.let { File(it, "epg_source_cache") }
            }.getOrNull()

        /**
         * 清除全部节目单缓存（含外部存储目录）
         */
        fun clearAllCacheDir() {
            cacheDir.deleteRecursively()
            externalCacheDir?.deleteRecursively()
        }

        val EXAMPLE = EpgSource(
            name = "测试节目单1",
            url = "http://1.2.3.4/all.xml",
        )

        /** 「节目单跟随订阅源」时构造节目单源；Stalker 门户附带内置 EPG 连接信息 */
        fun fromIptvSource(source: IptvSource, url: String): EpgSource {
            val stalker = url.startsWith("stalker://")
            // 缓存键是 name+url；把门户身份写进 url，编辑地址/MAC 后不会复用旧节目单缓存
            val effectiveUrl = if (stalker) {
                val identity = "${source.url}|${source.mac.orEmpty()}|${source.userName.orEmpty()}"
                "stalker://epg/${identity.hashCode().toUInt().toString(16)}"
            } else {
                url
            }
            return EpgSource(
                name = source.name,
                url = effectiveUrl,
                format = if (stalker) "STALKER" else null,
                stalkerPortalUrl = source.url.takeIf { stalker },
                stalkerMac = source.mac.takeIf { stalker },
                stalkerUserName = source.userName.takeIf { stalker },
                stalkerPassword = source.password.takeIf { stalker },
                httpProxy = source.httpProxy,
            )
        }
    }

    override fun hashCode(): Int {
        return 31 * name.hashCode() + url.hashCode()
    }
}

/**
 * 节目单源类型。
 * - XML/XML_GZ：源级一次请求的标准 XMLTV（含 gzip）。
 * - DIYP/LOVETV/SPTV：每频道若干次请求的 JSON 源（diyp://、lovetv://、sptv://，即"超级直播"格式）。
 * - CHUNKED_XML：分块流式 XMLTV。
 * - STALKER：Stalker / Ministra 门户内置 EPG（批量 get_epg_info）。
 */
enum class EpgSourceType {
    XML,
    XML_GZ,
    DIYP,
    SPTV,
    LOVETV,
    CHUNKED_XML,

    /** Stalker / Ministra 门户内置 EPG（批量 get_epg_info） */
    STALKER;

    companion object {
        fun fromUrl(url: String): EpgSourceType {
            val u = url.lowercase()
            return when {
                u.startsWith("stalker://") -> STALKER
                u.startsWith("lovetv://") || url.contains("channel={name}") -> LOVETV
                u.startsWith("diyp://") || url.contains("ch={name}") -> DIYP
                u.startsWith("sptv://") -> SPTV
                u.contains(".gz") || u.contains("gzip") -> XML_GZ
                else -> XML
            }
        }

        /**
         * 解析面板下发的解析格式（XML / DIYP / SPTV / LOVETV，忽略大小写）。
         * 为空或无法识别时返回 null，由调用方回退到按 URL 探测。
         */
        fun fromName(name: String?): EpgSourceType? {
            if (name.isNullOrBlank()) return null
            return when (name.trim().uppercase()) {
                "XML" -> XML
                "XML_GZ", "XMLGZ" -> XML_GZ
                "DIYP" -> DIYP
                "SPTV" -> SPTV
                "LOVETV" -> LOVETV
                "CHUNKED_XML", "CHUNKEDXML" -> CHUNKED_XML
                "STALKER", "STALKER_PORTAL", "MINISTRA" -> STALKER
                else -> null
            }
        }
    }
}
