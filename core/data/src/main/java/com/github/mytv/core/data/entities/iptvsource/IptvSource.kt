package com.github.mytv.core.data.entities.iptvsource

import kotlinx.serialization.Serializable
import com.github.mytv.core.data.utils.Globals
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
     * 0:网络m3u/txt 1:本地 2:xtream 3:stalker portal 4:聚合配置
     */
    val sourceType: Int = if (url.startsWith("/")) 1 else 0,

    /**
     * 聚合配置包含的订阅源（按选择顺序，即同名频道线路的优先级顺序）
     * 仅 sourceType=4 使用：聚合本身不抓取内容，取数时按引用解析各子源并合并同名频道
     */
    val aggregateSources: List<IptvSourceRef> = emptyList(),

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
     * 网络协议（仅网络源 sourceType=0 有效）
     * 不填或 auto/http：按 url scheme 自动识别（http/https 走普通请求，
     * ftp/ftps/smb/smb2/webdav/webdavs/dav/davs 走对应协议客户端）
     * ftp、ftps、smb、webdav、webdavs：强制使用对应协议获取
     */
    val protocol: String? = null,

    /**
     * 端口（仅 FTP/SMB/WebDAV 等网络协议有效；不填则取 url 中的端口，再取协议默认端口）
     */
    val port: Int? = null,
    
    /**
     * 自定义UA
     */
    val httpUserAgent: String? = null,

    /**
     * 自定义请求头（JSON），如 {"Referer":"https://a.com","Cookie":"k=v"}
     * 拉取该源与源下频道播放时使用；频道/线路自己声明过的项优先，这里只补缺
     */
    val httpHeaders: String? = null,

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
    /** 是否为聚合配置（自身不抓取内容，合并引用子源的频道） */
    val isAggregate: Boolean
        get() = sourceType == SOURCE_TYPE_AGGREGATE

    fun cacheFileName(ext: String) =
        "${cacheDir.name}/iptv_source_${cacheKey().toUInt().toString(16)}.$ext"

    /**
     * 缓存文件名的稳定标识：手工展开 data class 的 hashCode 算法（按字段添加顺序，31 倍增），
     * 只覆盖订阅源身份字段，新增字段（如 protocol/port）不会改变既有源的缓存文件名
     */
    private fun cacheKey(): Int {
        var result = name.hashCode()
        result = 31 * result + url.hashCode()
        result = 31 * result + sourceType
        result = 31 * result + (mac?.hashCode() ?: 0)
        result = 31 * result + (userName?.hashCode() ?: 0)
        result = 31 * result + (password?.hashCode() ?: 0)
        result = 31 * result + (format?.hashCode() ?: 0)
        result = 31 * result + (transformJs?.hashCode() ?: 0)
        result = 31 * result + (httpUserAgent?.hashCode() ?: 0)
        result = 31 * result + (httpHeaders?.hashCode() ?: 0)
        result = 31 * result + (httpProxy?.hashCode() ?: 0)
        result = 31 * result + (epg?.hashCode() ?: 0)
        result = 31 * result + disableChannelPreview.hashCode()
        result = 31 * result + disableDelayDetection.hashCode()
        result = 31 * result + autoRefresh
        return result
    }

    companion object {
        /** 聚合配置的源类型取值 */
        const val SOURCE_TYPE_AGGREGATE = 4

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