package com.github.mytv.core.data.utils

import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList

/**
 * 常量
 */
object Constants {
    /**
     * 应用 标题
     */
    const val APP_TITLE = "电视直播"

    /**
     * 应用 代码仓库
     */
    const val APP_REPO = "https://github.com/mytv-android/mytv-android"

    /**
     * 交流群 telegram
     */
    const val GROUP_TELEGRAM = "https://t.me/mytv_android_channel"

    /**
     * 订阅源
     */
    val IPTV_SOURCE_LIST = IptvSourceList(
        listOf(
            IptvSource(
                name = "WebView测试源",
                url = "https://gitee.com/mytv-android/iptv-api/raw/master/output/webview_demo.m3u",
            )
        )
    )
    /*  历史列表大小 */
    const val MAX_CHANNEL_HISTORY_SIZE = 15

    /**
     * 订阅源缓存时间（毫秒）
     */
    const val IPTV_SOURCE_CACHE_TIME = 1000 * 60 * 60L // 24小时

    /**
     * 节目单来源
     */
    val EPG_SOURCE_LIST = EpgSourceList(
        listOf(
            EpgSource(
                name = "默认节目单 综合",
                url = "https://gitee.com/mytv-android/myepg/raw/master/output/epg.gz",
            ),
        )
    )

    /**
     * 节目单刷新时间阈值（小时）
     */
    const val EPG_REFRESH_TIME_THRESHOLD = 2 // 不到2点不刷新

    /**
     * 网页源央视频Cookie
     */
    const val HYBRID_YANGSHIPIN_COOKIE = ""
    
    /**
     * 频道图标提供
     *
     * {name} 频道名称
     *
     * {name|lowercase} 转成小写
     *
     * {name|uppercase} 转成大写
     *
     */
    const val CHANNEL_LOGO_PROVIDER = "https://gitee.com/mytv-android/myTVlogo/raw/main/img/{name|uppercase}.png"

    /**
     * GitHub加速代理地址（默认线路）。清单与设置页共见 GithubMirror：
     * ghp.ci 已不再解析，换用 2026-11-17 实测可用的 gh-proxy.org。
     */
    const val GITHUB_PROXY = "https://gh-proxy.org/"

    /**
     * Git最新版本信息
     */
    val GIT_RELEASE_LATEST_URL = mapOf(
        "stable" to "https://gitee.com/api/v5/repos/mytv-android/mytvstable/releases/latest",
        "beta" to "https://gitee.com/api/v5/repos/mytv-android/mytvbeta/releases/latest",
        "dev" to "https://gitee.com/api/v5/repos/mytv-android/mytvdev/releases/latest",
    )

    /**
     * 网络请求重试次数
     */
    const val NETWORK_RETRY_COUNT = 10L

    /**
     * 网络请求重试间隔时间（毫秒）
     */
    const val NETWORK_RETRY_INTERVAL = 1000L

    /**
     * 播放器 userAgent
     */
    const val VIDEO_PLAYER_USER_AGENT = "Mytv.Android"

    /**
     * 播放器加载超时
     */
    const val VIDEO_PLAYER_LOAD_TIMEOUT = 1000L * 10 // 10秒

    /**
     * 播放器加载超时（WebView）
     */
    const val WEBVIEW_LOAD_TIMEOUT = 1000L * 10 // 10秒

    /**
     * 播放器加载缓存时间
     */
    const val VIDEO_PLAYER_BUFFER_TIME = 0L

    /**
     * 播放器 停滞重试超时（0=关闭）
     */
    const val VIDEO_PLAYER_STALL_RETRY_TIMEOUT = 0L

    /**
     * 日志历史最大保留条数
     */
    const val LOG_HISTORY_MAX_SIZE = 100

    /**
     * 界面 临时频道界面显示时间
     */
    const val UI_TEMP_CHANNEL_SCREEN_SHOW_DURATION = 2000L // 2秒

    /**
     * 界面 超时未操作自动关闭界面
     */
    const val UI_SCREEN_AUTO_CLOSE_DELAY = 1000L * 15 // 15秒

    /**
     * 界面 时间显示前后范围
     */
    const val UI_TIME_SCREEN_SHOW_DURATION = 1000L * 30 // 前后30秒

    /**
     * 界面 缓冲指示起显延迟：短于该时长的缓冲不上屏
     */
    const val UI_BUFFERING_INDICATOR_DELAY = 200L // 200毫秒

    /**
     * 直播进度 最大回退时间
     */
    const val LIVE_SEEKTO_MAX_REWIND_HOURS = 48L // 48小时
    const val LIVE_SEEKTO_MAX_REWIND_TIME = LIVE_SEEKTO_MAX_REWIND_HOURS * 60 * 60 * 1000 // 48小时转毫秒

    const val DEFAULT_LOCAL_SYNC_FILE_PATH =  "file:///storage/emulated/0/Download/"

    const val APP_AUTHORITY = "android"
    const val APP_SCHEME = "mytv"
}