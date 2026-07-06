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
) {

    /**
     * 该节目单源的类型：默认按 URL 自动探测。
     * DIYP/LOVETV 是"每频道每日期一次请求"的 JSON 源（diyp://{name}{date} / lovetv://{name}{date}）。
     */
    val type: EpgSourceType
        get() = EpgSourceType.fromUrl(url)

    fun cacheFileName(ext: String) =
        "${cacheDir.name}/epg_source_${hashCode().toUInt().toString(16)}.$ext"

    companion object {
        val cacheDir by lazy { File(Globals.cacheDir, "epg_source_cache") }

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
 * - DIYP/LOVETV：每频道每日期一次请求的 JSON 源（diyp://、lovetv://，即"超级直播"格式）。
 * - CHUNKED_XML：分块流式 XMLTV。
 */
enum class EpgSourceType {
    XML,
    XML_GZ,
    DIYP,
    LOVETV,
    CHUNKED_XML;

    companion object {
        fun fromUrl(url: String): EpgSourceType {
            val u = url.lowercase()
            return when {
                u.startsWith("lovetv://") || url.contains("channel={name}") -> LOVETV
                u.startsWith("diyp://") || url.contains("ch={name}") -> DIYP
                u.contains(".gz") || u.contains("gzip") -> XML_GZ
                else -> XML
            }
        }
    }
}