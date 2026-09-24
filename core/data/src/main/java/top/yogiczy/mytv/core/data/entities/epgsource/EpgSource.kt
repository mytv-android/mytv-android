package top.yogiczy.mytv.core.data.entities.epgsource

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import top.yogiczy.mytv.core.data.utils.Globals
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
     * 解析格式：XML / DIYP / SPTV / LOVETV。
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
 */
enum class EpgSourceType {
    XML,
    XML_GZ,
    DIYP,
    SPTV,
    LOVETV,
    CHUNKED_XML;

    companion object {
        fun fromUrl(url: String): EpgSourceType {
            val u = url.lowercase()
            return when {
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
                else -> null
            }
        }
    }
}
