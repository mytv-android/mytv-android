package top.yogiczy.mytv.core.data.entities.iptvsource

import kotlinx.serialization.Serializable
import top.yogiczy.mytv.core.data.utils.Globals
import java.io.File

/**
 *  订阅源
 */
@Serializable
data class IptvSource(
    /**
     * 名称
     */
    val name: String = "",

    /**
     * 链接
     */
    val url: String = "",

    /**
     * 源类型
     * 0:网络m3u/txt 1:本地 2:xtream 3:stalker portal
     */
    val sourceType: Int = if (url.startsWith("/")) 1 else 0,
    
    /**
    * MAC地址（仅STALKER PORTAL使用）
    */
    val mac: String? = null,
    /**
     * 用户名
     */
    val userName: String? = null,

    /**
     * 密码
     */
    val password: String? = null,

    /**
     * 输出格式
     * m3u
     */
    val format: String? = null,
    /**
     * 转换js
     */
    val transformJs: String? = null,
    
    /**
     * 自定义UA
     */
    val httpUserAgent: String? = null,

    /**
     * 代理
     */
    val httpProxy: String? = null,

    /**
     * 自定义节目单地址（节目单"跟随订阅源"时优先于源内容内嵌的 x-tvg-url）
     */
    val epg: String? = null,

    /**
     * 关闭频道预览图
     */
    val disableChannelPreview: Boolean = false,

    /**
     * 关闭线路延迟检测
     */
    val disableDelayDetection: Boolean = false,

    /**
     * 自动刷新间隔（小时），0=关闭；应用运行期间按此间隔静默刷新当前源
     */
    val autoRefresh: Int = 0,
) {
    fun cacheFileName(ext: String) =
        "${cacheDir.name}/iptv_source_${hashCode().toUInt().toString(16)}.$ext"

    companion object {
        val cacheDir by lazy { File(Globals.cacheDir, "iptv_source_cache") }

        val EXAMPLE = IptvSource(
            name = "测试订阅源1",
            url = "http://1.2.3.4/tv.txt",
            transformJs = "",
        )
        
        val EMPTY = IptvSource()

        fun IptvSource.needExternalStoragePermission(): Boolean {
            return this.sourceType == 1 && !this.url.startsWith(Globals.fileDir.path)
        }
    }
}