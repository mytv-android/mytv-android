package top.yogiczy.mytv.tv.ui.utils

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.Serializable
import kotlinx.serialization.Contextual
import kotlinx.serialization.encodeToString
import top.yogiczy.mytv.core.data.entities.actions.KeyDownAction
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.entities.subtitle.VideoPlayerSubtitleStyle
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.SP
import top.yogiczy.mytv.tv.sync.CloudSyncProvider
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.screen.components.AppThemeDef
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerDisplayMode
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerSeekToMode

/**
 * 应用配置
 */
object Configs {
    enum class KEY {
        /** ==================== 应用 ==================== */
        /** 开机自启 */
        APP_BOOT_LAUNCH,

        /** 画中画启用 */
        APP_PIP_ENABLE,

        /** 上一次最新版本 */
        APP_LAST_LATEST_VERSION,

        /** 协议已同意 */
        APP_AGREEMENT_AGREED,

        /** 打开直接进入直播 */
        APP_STARTUP_SCREEN,

        /** 启用系统备份 */
        APP_BACKUP_ENABLE,

        /** ==================== 调试 ==================== */
        /** 开发者模式 */
        DEBUG_DEVELOPER_MODE,

        /** 显示fps */
        DEBUG_SHOW_FPS,

        /** 播放器详细信息 */
        DEBUG_SHOW_VIDEO_PLAYER_METADATA,

        /** 显示布局网格 */
        DEBUG_SHOW_LAYOUT_GRIDS,

        /** ==================== 订阅源 ==================== */
        /** 当前订阅源 */
        IPTV_SOURCE_CURRENT_IDX,

        /** 订阅源列表 */
        IPTV_SOURCE_LIST,

        /** 订阅源缓存时间（毫秒） */
        IPTV_SOURCE_CACHE_TIME,

        /** 订阅源分组隐藏列表 */
        IPTV_CHANNEL_GROUP_HIDDEN_LIST,
        IPTV_CHANNEL_HIDDEN_LIST,

        /** 订阅源分组加密 */
        IPTV_CHANNEL_GROUP_ENCRYPTED,

        /** 网页源 */
        IPTV_HYBRID_MODE,

        /** 网页源央视频Cookie */
        IPTV_HYBRID_YANGSHIPIN_COOKIE,

        /** 相似频道合并 */
        IPTV_SIMILAR_CHANNEL_MERGE,

        /** 频道图标提供 */
        IPTV_CHANNEL_LOGO_PROVIDER,

        /** 频道图标覆盖 */
        IPTV_CHANNEL_LOGO_OVERRIDE,

        /** PLTV转换至TVOD */
        IPTV_PLTV_TO_TVOD,

        /** 是否启用订阅源频道收藏 */
        IPTV_CHANNEL_FAVORITE_ENABLE,

        /** 是否启用订阅源频道最近观看 */
        IPTV_CHANNEL_HISTORY_ENABLE,

        /** 显示订阅源频道收藏列表 */
        IPTV_CHANNEL_FAVORITE_LIST_VISIBLE,

        /** 订阅源频道收藏列表 */
        IPTV_CHANNEL_FAVORITE_LIST,

        /** 频道历史记录 */
        IPTV_CHANNEL_HISTORY_LIST,

        /** 上一次播放频道 */
        IPTV_CHANNEL_LAST_PLAY,

        /** 上一次播放频道线路索引 */
        IPTV_CHANNEL_LAST_PLAY_LINE_IDX,

        /** 订阅源线路可播放host列表 */
        IPTV_CHANNEL_LINE_PLAYABLE_HOST_LIST,

        /** 订阅源线路可播放地址列表 */
        IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST,

        /** 是否启用数字选台 */
        IPTV_CHANNEL_NO_SELECT_ENABLE,

        /** 换台列表首尾循环 **/
        IPTV_CHANNEL_CHANGE_LIST_LOOP,

        /** 换台跨分组切换 **/
        IPTV_CHANNEL_CHANGE_CROSS_GROUP,

        /** 换台时显示频道信息面板 **/
        IPTV_CHANNEL_CHANGE_SHOW_INFO_PANEL,

        /** ==================== 按键行为控制 ==================== */

        /** 按键行为上键 */
        KEYDOWN_EVENT_UP,

        /** 按键行为下键 */
        KEYDOWN_EVENT_DOWN,

        /** 按键行为左键 */
        KEYDOWN_EVENT_LEFT,

        /** 按键行为右键 */
        KEYDOWN_EVENT_RIGHT,

        /** 按键行为选择键 */
        KEYDOWN_EVENT_SELECT,

        /** 按键行为长按上键 */
        KEYDOWN_EVENT_LONG_UP,

        /** 按键行为长按下键 */
        KEYDOWN_EVENT_LONG_DOWN,

        /** 按键行为长按左键 */
        KEYDOWN_EVENT_LONG_LEFT,

        /** 按键行为长按右键 */
        KEYDOWN_EVENT_LONG_RIGHT,

        /** 按键行为长按选择键 */
        KEYDOWN_EVENT_LONG_SELECT,

        /** ==================== 节目单 ==================== */
        /** 启用节目单 */
        EPG_ENABLE,

        /** 当前节目单来源 */
        EPG_SOURCE_CURRENT,

        /** 节目单来源列表 */
        EPG_SOURCE_LIST,

        /** 节目单刷新时间阈值（小时） */
        EPG_REFRESH_TIME_THRESHOLD,

        /** 节目单跟随订阅源 */
        EPG_SOURCE_FOLLOW_IPTV,

        /** 节目单加载全部 */
        EPG_SOURCE_LOAD_ALL,

        /** 是否在经典选台界面始终显示节目单 */
        ALWAYS_SHOW_EPG_IN_CLASSIC_CHANNEL_SCREEN,

        /** 节目预约列表 */
        EPG_CHANNEL_RESERVE_LIST,

        /** ==================== 界面 ==================== */
        /** 显示节目进度 */
        UI_SHOW_EPG_PROGRAMME_PROGRESS,

        /** 显示常驻节目进度 */
        UI_SHOW_EPG_PROGRAMME_PERMANENT_PROGRESS,

        /** 显示台标 */
        UI_SHOW_CHANNEL_LOGO,

        /** 显示频道预览 */
        UI_SHOW_CHANNEL_PREVIEW,

        /** 使用经典选台界面 */
        UI_USE_CLASSIC_PANEL_SCREEN,

        /** 界面密度缩放比例 */
        UI_DENSITY_SCALE_RATIO,

        /** 界面字体缩放比例 */
        UI_FONT_SCALE_RATIO,

        /** 播放器字幕样式 */
        UI_VIDEO_PLAYER_SUBTITLE,

        /** 时间显示模式 */
        UI_TIME_SHOW_MODE,

        /** 焦点优化 */
        UI_FOCUS_OPTIMIZE,

        /** 自动关闭界面延时 */
        UI_SCREEN_AUTO_CLOSE_DELAY,

        /** 多屏同播方案列表 */
        UI_MULTI_VIEW_SCHEME_LIST,
        
        /** 经典选台界面显示订阅源列表 */
        UI_CLASSIC_SHOW_SOURCE_LIST,
        
        /** 经典选台界面显示全部频道 */
        UI_CLASSIC_SHOW_ALL_CHANNELS,
        
        /** 经典选台界面显示频道信息 */
        UI_CLASSIC_SHOW_CHANNEL_INFO,

        /** 经典选台界面单独显示频道号 */
        UI_CLASSIC_SHOW_CHANNEL_NO,

        /** ==================== 更新 ==================== */
        /** 更新强提醒 */
        UPDATE_FORCE_REMIND,

        /** 更新通道 */
        UPDATE_CHANNEL,

        /** ==================== 播放器 ==================== */
        /** 播放器 内核 */
        VIDEO_PLAYER_CORE,

        /** 全局播放器 内核 */
        GLOBAL_VIDEO_PLAYER_CORE,
        
        /** WebView 内核 */
        WEBVIEW_CORE,

        /** 替换系统WebView 内核 */
        REPLACE_SYSTEM_WEBVIEW,
        
        /** 播放器 渲染方式 */
        VIDEO_PLAYER_RENDER_MODE,

        /** 播放器 RTSP 传输方式 */
        VIDEO_PLAYER_RTSP_TRANSPORT,

        /** 播放器 自定义ua */
        VIDEO_PLAYER_USER_AGENT,

        /** 播放器 自定义headers */
        VIDEO_PLAYER_HEADERS,

        /** 播放器 加载超时 */
        VIDEO_PLAYER_LOAD_TIMEOUT,

        /** WebView 加载超时 */
        WEBVIEW_LOAD_TIMEOUT,

        /** 播放器 缓存加载时间 */
        VIDEO_PLAYER_BUFFER_TIME,

        /** 播放器 显示模式 */
        VIDEO_PLAYER_DISPLAY_MODE,

        /** 播放器 强制音频软解 */
        VIDEO_PLAYER_FORCE_SOFT_DECODE,

        /** 全局播放器 强制音频软解 */
        GLOBAL_VIDEO_PLAYER_FORCE_SOFT_DECODE,

        /** 播放器 停止上一媒体项 */
        VIDEO_PLAYER_STOP_PREVIOUS_MEDIA_ITEM,

        /** 播放器 跳转方式 */
        VIDEO_PLAYER_SEEKTO_MODE,

        /** 播放器 跳过同一VSync渲染多帧 */
        VIDEO_PLAYER_SKIP_MULTIPLE_FRAMES_ON_SAME_VSYNC,

        /** 播放器 匹配内容的帧率 */
        VIDEO_PLAYER_FIT_FRAME_RATE,

        /** 播放器 更好的加载检测 */
        VIDEO_PLAYER_APPLY_BETTER_DETECTION,

        /** 播放器 支持在链接中提取 Header 信息 */
        VIDEO_PLAYER_EXTRACT_HEADER_FROM_LINK,
        
        /** 播放器音量均衡 */
        VIDEO_PLAYER_VOLUME_NORMALIZATION,

        /** 播放器音量均衡等级 */
        VIDEO_PLAYER_VOLUME_BALANCE_LEVEL,

        /** 播放器 解码配置 */
        VIDEO_PLAYER_DECODER_CONFIG,

        /** 播放器 正则解码配置 */
        VIDEO_PLAYER_DECODER_CONFIG_REGEX_LIST,

        /** 播放器 设备解码配置 */
        VIDEO_PLAYER_DECODER_CONFIG_DEVICE_LIST,

        /** 播放器 自定义DNS */
        VIDEO_PLAYER_DNS,

        /** 播放器 HTTP代理 */
        VIDEO_PLAYER_PROXY,

        /** 播放器 代理规则列表 */
        VIDEO_PLAYER_PROXY_RULE_LIST,

        /** 播放器 实时ASR语音识别 */
        VIDEO_PLAYER_REAL_TIME_ASR,

        /** 播放器 ASR识别模型 */
        VIDEO_PLAYER_ASR_MODEL,

        /** 播放器 ASR翻译引擎 */
        VIDEO_PLAYER_ASR_TRANSLATION_ENGINE,

        /** 播放器 ASR翻译目标语言 */
        VIDEO_PLAYER_ASR_TRANSLATION_TARGET_LANG,

        /** 播放器 ASR翻译腾讯 SecretId */
        VIDEO_PLAYER_ASR_TRANSLATION_TENCENT_SECRET_ID,

        /** 播放器 ASR翻译腾讯 SecretKey */
        VIDEO_PLAYER_ASR_TRANSLATION_TENCENT_SECRET_KEY,

        /** 播放器 ASR翻译百度 AppId */
        VIDEO_PLAYER_ASR_TRANSLATION_BAIDU_APP_ID,

        /** 播放器 ASR翻译百度 SecretKey */
        VIDEO_PLAYER_ASR_TRANSLATION_BAIDU_SECRET_KEY,

        /** 播放器 ASR 模式 (OFF / RENDERER_ONLY / SOURCE_TAP_PREFERRED) */
        VIDEO_PLAYER_ASR_MODE,

        /** ==================== 主题 ==================== */
        /** 当前应用主题 */
        THEME_APP_CURRENT,

        /** 当前主题模式 */
        THEME_MODE,

        /** 主题色提供者 */
        THEME_COLOR_PROVIDER,

        /** 主题色 */
        THEME_COLOR,

        /** ==================== 云同步 ==================== */
        /** 云同步 自动拉取 */
        CLOUD_SYNC_AUTO_PULL,

        /** 云同步 提供商 */
        CLOUD_SYNC_PROVIDER,

        /** 云同步 github gist id */
        CLOUD_SYNC_GITHUB_GIST_ID,

        /** 云同步 github gist token */
        CLOUD_SYNC_GITHUB_GIST_TOKEN,

        /** 云同步 gitee gist id */
        CLOUD_SYNC_GITEE_GIST_ID,

        /** 云同步 gitee gist token */
        CLOUD_SYNC_GITEE_GIST_TOKEN,

        /** 云同步 网络链接 */
        CLOUD_SYNC_NETWORK_URL,

        /** 云同步 本地文件 */
        CLOUD_SYNC_LOCAL_FILE,

        /** 云同步 webdav url */
        CLOUD_SYNC_WEBDAV_URL,

        /** 云同步 webdav 用户名 */
        CLOUD_SYNC_WEBDAV_USERNAME,

        /** 云同步 webdav 密码 */
        CLOUD_SYNC_WEBDAV_PASSWORD,
    }

    /** ==================== 应用 ==================== */
    /** 开机自启 */
    var appBootLaunch: Boolean
        get() = SP.getBoolean(KEY.APP_BOOT_LAUNCH.name, false)
        set(value) = SP.putBoolean(KEY.APP_BOOT_LAUNCH.name, value)

    /** 画中画启用 */
    var appPipEnable: Boolean
        get() = SP.getBoolean(KEY.APP_PIP_ENABLE.name, false)
        set(value) = SP.putBoolean(KEY.APP_PIP_ENABLE.name, value)

    /** 上一次最新版本 */
    var appLastLatestVersion: String
        get() = SP.getString(KEY.APP_LAST_LATEST_VERSION.name, "")
        set(value) = SP.putString(KEY.APP_LAST_LATEST_VERSION.name, value)

    /** 协议已同意 */
    var appAgreementAgreed: Boolean
        get() = SP.getBoolean(KEY.APP_AGREEMENT_AGREED.name, false)
        set(value) = SP.putBoolean(KEY.APP_AGREEMENT_AGREED.name, value)

    /** 起始界面 */
    var appStartupScreen: String
        get() = SP.getString(KEY.APP_STARTUP_SCREEN.name, Screens.Dashboard.name)
        set(value) = SP.putString(KEY.APP_STARTUP_SCREEN.name, value)

    /** 启用系统备份 */
    var appBackupEnable: Boolean
        get() = SP.getBoolean(KEY.APP_BACKUP_ENABLE.name, true)
        set(value) = SP.putBoolean(KEY.APP_BACKUP_ENABLE.name, value)

    /** ==================== 调式 ==================== */
    /** 开发者模式 */
    var debugDeveloperMode: Boolean
        get() = SP.getBoolean(KEY.DEBUG_DEVELOPER_MODE.name, false)
        set(value) = SP.putBoolean(KEY.DEBUG_DEVELOPER_MODE.name, value)

    /** 显示fps */
    var debugShowFps: Boolean
        get() = SP.getBoolean(KEY.DEBUG_SHOW_FPS.name, false)
        set(value) = SP.putBoolean(KEY.DEBUG_SHOW_FPS.name, value)

    /** 播放器详细信息 */
    var debugShowVideoPlayerMetadata: Boolean
        get() = SP.getBoolean(KEY.DEBUG_SHOW_VIDEO_PLAYER_METADATA.name, false)
        set(value) = SP.putBoolean(KEY.DEBUG_SHOW_VIDEO_PLAYER_METADATA.name, value)

    /** 显示布局网格 */
    var debugShowLayoutGrids: Boolean
        get() = SP.getBoolean(KEY.DEBUG_SHOW_LAYOUT_GRIDS.name, false)
        set(value) = SP.putBoolean(KEY.DEBUG_SHOW_LAYOUT_GRIDS.name, value)

    /** ==================== 订阅源 ==================== */
    /** 当前订阅源 */
    var iptvSourceCurrentIdx: Int
        get() = SP.getInt(KEY.IPTV_SOURCE_CURRENT_IDX.name, 0)
        set(value) = SP.putInt(KEY.IPTV_SOURCE_CURRENT_IDX.name, value)

    /** 当前订阅源 */
    var iptvSourceCurrent: IptvSource
        get() = iptvSourceList.getOrNull(iptvSourceCurrentIdx) ?: IptvSource.EMPTY
        set(value) {
            iptvSourceCurrentIdx = iptvSourceList.indexOf(value)
        }

    /** 订阅源列表 */
    var iptvSourceList: IptvSourceList
        get() = Globals.json.decodeFromString(
            SP.getString(KEY.IPTV_SOURCE_LIST.name, Globals.json.encodeToString(Constants.IPTV_SOURCE_LIST))
        )
        set(value) {
            val iptvCurrent = iptvSourceCurrent
            iptvSourceCurrentIdx = value.indexOf(iptvCurrent)
            SP.putString(KEY.IPTV_SOURCE_LIST.name, Globals.json.encodeToString(value))
        }

    /** 订阅源缓存时间（毫秒） */
    var iptvSourceCacheTime: Long
        get() = SP.getLong(KEY.IPTV_SOURCE_CACHE_TIME.name, Constants.IPTV_SOURCE_CACHE_TIME)
        set(value) = SP.putLong(KEY.IPTV_SOURCE_CACHE_TIME.name, value)

    /** 订阅源分组隐藏列表 */
    var iptvChannelGroupHiddenList: Set<String>
        get() = SP.getStringSet(KEY.IPTV_CHANNEL_GROUP_HIDDEN_LIST.name, emptySet())
        set(value) = SP.putStringSet(KEY.IPTV_CHANNEL_GROUP_HIDDEN_LIST.name, value)

    var iptvChannelHiddenList: Set<String>
        get() = SP.getStringSet(KEY.IPTV_CHANNEL_HIDDEN_LIST.name, emptySet())
        set(value) = SP.putStringSet(KEY.IPTV_CHANNEL_HIDDEN_LIST.name, value)

    /** 订阅源分组加密 */
    var iptvChannelGroupEncrypted: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_GROUP_ENCRYPTED.name, false)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_GROUP_ENCRYPTED.name, value)

    /** 网页源 */
    var iptvHybridMode: IptvHybridMode
        get() = IptvHybridMode.fromValue(
            SP.getInt(KEY.IPTV_HYBRID_MODE.name, IptvHybridMode.IPTV_FIRST.value)
        )
        set(value) = SP.putInt(KEY.IPTV_HYBRID_MODE.name, value.value)
    
    /** 网页源央视频Cookie */
    var iptvHybridYangshipinCookie: String
        get() = SP.getString(KEY.IPTV_HYBRID_YANGSHIPIN_COOKIE.name, Constants.HYBRID_YANGSHIPIN_COOKIE)
        set(value) = SP.putString(KEY.IPTV_HYBRID_YANGSHIPIN_COOKIE.name, value)

    /** 相似频道合并 */
    var iptvSimilarChannelMerge: Boolean
        get() = SP.getBoolean(KEY.IPTV_SIMILAR_CHANNEL_MERGE.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_SIMILAR_CHANNEL_MERGE.name, value)

    /** 频道图标提供 */
    var iptvChannelLogoProvider: String
        get() = SP.getString(KEY.IPTV_CHANNEL_LOGO_PROVIDER.name, Constants.CHANNEL_LOGO_PROVIDER)
        set(value) = SP.putString(KEY.IPTV_CHANNEL_LOGO_PROVIDER.name, value)

    /** 频道图标覆盖 */
    var iptvChannelLogoOverride: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_LOGO_OVERRIDE.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_LOGO_OVERRIDE.name, value)

    /** PLTV转换至TVOD */
    var iptvPLTVToTVOD: Boolean
        get() = SP.getBoolean(KEY.IPTV_PLTV_TO_TVOD.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_PLTV_TO_TVOD.name, value)

    /** 是否启用订阅源频道收藏 */
    var iptvChannelFavoriteEnable: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_FAVORITE_ENABLE.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_FAVORITE_ENABLE.name, value)

    /** 是否启用订阅源频道最近观看 */
    var iptvChannelHistoryEnable: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_HISTORY_ENABLE.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_HISTORY_ENABLE.name, value)

    /** 显示订阅源频道收藏列表 */
    var iptvChannelFavoriteListVisible: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_FAVORITE_LIST_VISIBLE.name, false)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_FAVORITE_LIST_VISIBLE.name, value)

    /** 订阅源频道收藏列表 */
    var iptvChannelFavoriteList: ChannelFavoriteList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.IPTV_CHANNEL_FAVORITE_LIST.name,
                Globals.json.encodeToString(ChannelFavoriteList())
            )
        )
        set(value) = SP.putString(
            KEY.IPTV_CHANNEL_FAVORITE_LIST.name,
            Globals.json.encodeToString(value)
        )

    /** 频道历史记录 */
    var iptvChannelHistoryList: ChannelList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.IPTV_CHANNEL_HISTORY_LIST.name,
                Globals.json.encodeToString(ChannelList())
            )
        )
        set(value) = SP.putString(
            KEY.IPTV_CHANNEL_HISTORY_LIST.name,
            Globals.json.encodeToString(value)
        )

    /** 上一次播放频道 */
    var iptvChannelLastPlay: Channel
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.IPTV_CHANNEL_LAST_PLAY.name,
                Globals.json.encodeToString(Channel.EMPTY)
            )
        )
        set(value) = SP.putString(
            KEY.IPTV_CHANNEL_LAST_PLAY.name,
            Globals.json.encodeToString(value)
        )
    
    var iptvChannelLastPlayLineIdx: Int
        get() = SP.getInt(KEY.IPTV_CHANNEL_LAST_PLAY_LINE_IDX.name, 0)
        set(value) = SP.putInt(KEY.IPTV_CHANNEL_LAST_PLAY_LINE_IDX.name, value)

    /** 订阅源线路可播放host列表 */
    var iptvChannelLinePlayableHostList: Set<String>
        get() = SP.getStringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_HOST_LIST.name, emptySet())
        set(value) = SP.putStringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_HOST_LIST.name, value)

    /** 订阅源线路可播放地址列表 */
    // IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST,
    var iptvChannelLinePlayableUrlList: Set<String>
        get() = SP.getStringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST.name, emptySet())
        set(value) = SP.putStringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST.name, value)

    /** 是否启用数字选台 */
    var iptvChannelNoSelectEnable: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_NO_SELECT_ENABLE.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_NO_SELECT_ENABLE.name, value)

    /** 换台列表首尾循环 **/
    var iptvChannelChangeListLoop: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_CHANGE_LIST_LOOP.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_CHANGE_LIST_LOOP.name, value)

    /** 换台跨分组切换 **/
    var iptvChannelChangeCrossGroup: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_CHANGE_CROSS_GROUP.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_CHANGE_CROSS_GROUP.name, value)

    /** 换台时显示频道信息面板 **/
    var iptvChannelChangeShowInfoPanel: Boolean
        get() = SP.getBoolean(KEY.IPTV_CHANNEL_CHANGE_SHOW_INFO_PANEL.name, true)
        set(value) = SP.putBoolean(KEY.IPTV_CHANNEL_CHANGE_SHOW_INFO_PANEL.name, value)

    /** ==================== 节目单 ==================== */
    /** 启用节目单 */
    var epgEnable: Boolean
        get() = SP.getBoolean(KEY.EPG_ENABLE.name, true)
        set(value) = SP.putBoolean(KEY.EPG_ENABLE.name, value)

    /** 当前节目单来源 */
    var epgSourceCurrent: EpgSource
        get() = Globals.json.decodeFromString(SP.getString(KEY.EPG_SOURCE_CURRENT.name, "")
            .ifBlank {
                if (Constants.EPG_SOURCE_LIST.isEmpty()) {
                    Globals.json.encodeToString(EpgSource)
                } else {
                    Globals.json.encodeToString(Constants.EPG_SOURCE_LIST.first())
                }
            })
        set(value) = SP.putString(KEY.EPG_SOURCE_CURRENT.name, Globals.json.encodeToString(value))

    /** 节目单来源列表 */
    var epgSourceList: EpgSourceList
        get() = Globals.json.decodeFromString(
            SP.getString(KEY.EPG_SOURCE_LIST.name, Globals.json.encodeToString(EpgSourceList()))
        )
        set(value) = SP.putString(KEY.EPG_SOURCE_LIST.name, Globals.json.encodeToString(value))

    /** 节目单刷新时间阈值（小时） */
    var epgRefreshTimeThreshold: Int
        get() = SP.getInt(KEY.EPG_REFRESH_TIME_THRESHOLD.name, Constants.EPG_REFRESH_TIME_THRESHOLD)
        set(value) = SP.putInt(KEY.EPG_REFRESH_TIME_THRESHOLD.name, value)

    /** 节目单跟随订阅源 */
    var epgSourceFollowIptv: Boolean
        get() = SP.getBoolean(KEY.EPG_SOURCE_FOLLOW_IPTV.name, false)
        set(value) = SP.putBoolean(KEY.EPG_SOURCE_FOLLOW_IPTV.name, value)

    /** 节目单加载全部 */
    var epgSourceLoadAll: Boolean
        get() = SP.getBoolean(KEY.EPG_SOURCE_LOAD_ALL.name, false)
        set(value) = SP.putBoolean(KEY.EPG_SOURCE_LOAD_ALL.name, value)

    var alwaysShowEPGInClassicChannelScreen:Boolean
        get() = SP.getBoolean(KEY.ALWAYS_SHOW_EPG_IN_CLASSIC_CHANNEL_SCREEN.name, false)
        set(value) = SP.putBoolean(KEY.ALWAYS_SHOW_EPG_IN_CLASSIC_CHANNEL_SCREEN.name, value)
    /** 节目预约列表 */
    var epgChannelReserveList: EpgProgrammeReserveList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.EPG_CHANNEL_RESERVE_LIST.name,
                Globals.json.encodeToString(EpgProgrammeReserveList())
            )
        )
        set(value) = SP.putString(
            KEY.EPG_CHANNEL_RESERVE_LIST.name,
            Globals.json.encodeToString(value)
        )

    /** ==================== 界面 ==================== */
    /** 显示节目进度 */
    var uiShowEpgProgrammeProgress: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_EPG_PROGRAMME_PROGRESS.name, true)
        set(value) = SP.putBoolean(KEY.UI_SHOW_EPG_PROGRAMME_PROGRESS.name, value)

    /** 显示常驻节目进度 */
    var uiShowEpgProgrammePermanentProgress: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_EPG_PROGRAMME_PERMANENT_PROGRESS.name, false)
        set(value) = SP.putBoolean(KEY.UI_SHOW_EPG_PROGRAMME_PERMANENT_PROGRESS.name, value)

    /** 显示台标 */
    var uiShowChannelLogo: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_CHANNEL_LOGO.name, true)
        set(value) = SP.putBoolean(KEY.UI_SHOW_CHANNEL_LOGO.name, value)

    /** 显示频道预览 */
    var uiShowChannelPreview: Boolean
        get() = SP.getBoolean(KEY.UI_SHOW_CHANNEL_PREVIEW.name, true)
        set(value) = SP.putBoolean(KEY.UI_SHOW_CHANNEL_PREVIEW.name, value)

    /** 使用经典选台界面 */
    var uiUseClassicPanelScreen: Boolean
        get() = SP.getBoolean(KEY.UI_USE_CLASSIC_PANEL_SCREEN.name, true)
        set(value) = SP.putBoolean(KEY.UI_USE_CLASSIC_PANEL_SCREEN.name, value)

    /** 经典选台界面显示订阅源列表 */
    var uiClassicShowSourceList: Boolean
        get() = SP.getBoolean(KEY.UI_CLASSIC_SHOW_SOURCE_LIST.name, true)
        set(value) = SP.putBoolean(KEY.UI_CLASSIC_SHOW_SOURCE_LIST.name, value)

    /** 经典选台界面显示全部频道 */
    var uiClassicShowAllChannels: Boolean
        get() = SP.getBoolean(KEY.UI_CLASSIC_SHOW_ALL_CHANNELS.name, false)
        set(value) = SP.putBoolean(KEY.UI_CLASSIC_SHOW_ALL_CHANNELS.name, value)

    /** 经典选台界面显示频道信息 */
    var uiClassicShowChannelInfo: Boolean
        get() = SP.getBoolean(KEY.UI_CLASSIC_SHOW_CHANNEL_INFO.name, false)
        set(value) = SP.putBoolean(KEY.UI_CLASSIC_SHOW_CHANNEL_INFO.name, value)

    /** 经典选台界面单独显示频道号 */
    var uiClassicShowChannelNo: Boolean
        get() = SP.getBoolean(KEY.UI_CLASSIC_SHOW_CHANNEL_NO.name, false)
        set(value) = SP.putBoolean(KEY.UI_CLASSIC_SHOW_CHANNEL_NO.name, value)

    /** 界面密度缩放比例 */
    var uiDensityScaleRatio: Float
        get() = SP.getFloat(KEY.UI_DENSITY_SCALE_RATIO.name, 0f)
        set(value) = SP.putFloat(KEY.UI_DENSITY_SCALE_RATIO.name, value)

    /** 界面字体缩放比例 */
    var uiFontScaleRatio: Float
        get() = SP.getFloat(KEY.UI_FONT_SCALE_RATIO.name, 1f)
        set(value) = SP.putFloat(KEY.UI_FONT_SCALE_RATIO.name, value)

    /** 播放器字幕样式 */
    var uiVideoPlayerSubtitle: VideoPlayerSubtitleStyle
        get() = Globals.json.decodeFromString(
                SP.getString(
                    KEY.UI_VIDEO_PLAYER_SUBTITLE.name,
                    Globals.json.encodeToString(VideoPlayerSubtitleStyle())
                )
            )
        set(value) = SP.putString(
            KEY.UI_VIDEO_PLAYER_SUBTITLE.name,
            Globals.json.encodeToString(value)
        )
        
    /** 时间显示模式 */
    var uiTimeShowMode: UiTimeShowMode
        get() = UiTimeShowMode.fromValue(
            SP.getInt(KEY.UI_TIME_SHOW_MODE.name, UiTimeShowMode.EVERY_HOUR.value)
        )
        set(value) = SP.putInt(KEY.UI_TIME_SHOW_MODE.name, value.value)

    /** 焦点优化 */
    var uiFocusOptimize: Boolean
        get() = SP.getBoolean(KEY.UI_FOCUS_OPTIMIZE.name, true)
        set(value) = SP.putBoolean(KEY.UI_FOCUS_OPTIMIZE.name, value)

    /** 自动关闭界面延时 */
    var uiScreenAutoCloseDelay: Long
        get() = SP.getLong(KEY.UI_SCREEN_AUTO_CLOSE_DELAY.name, Constants.UI_SCREEN_AUTO_CLOSE_DELAY)
        set(value) = SP.putLong(KEY.UI_SCREEN_AUTO_CLOSE_DELAY.name, value)

    /** 多屏同播方案列表 */
    var uiMultiViewSchemeList: MultiViewSchemeList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.UI_MULTI_VIEW_SCHEME_LIST.name,
                Globals.json.encodeToString(MultiViewSchemeList()),
            )
        )
        set(value) = SP.putString(
            KEY.UI_MULTI_VIEW_SCHEME_LIST.name,
            Globals.json.encodeToString(value),
        )

    /** ==================== 按键行为控制 ==================== */
    /** 按键行为上键 */
    var keyDownEventUp: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_UP.name, KeyDownAction.ChangeCurrentChannelToPrev.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_UP.name, value.value)

    /** 按键行为下键 */
    var keyDownEventDown: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_DOWN.name, KeyDownAction.ChangeCurrentChannelToNext.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_DOWN.name, value.value)

    /** 按键行为左键 */
    var keyDownEventLeft: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_LEFT.name, KeyDownAction.ChangeCurrentChannelLineIdxToPrev.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_LEFT.name, value.value)

    /** 按键行为右键 */
    var keyDownEventRight: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_RIGHT.name, KeyDownAction.ChangeCurrentChannelLineIdxToNext.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_RIGHT.name, value.value)

    /** 按键行为选择键 */
    var keyDownEventSelect: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_SELECT.name, KeyDownAction.ToChannelScreen.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_SELECT.name, value.value)

    /** 按键行为长按上键 */
    var keyDownEventLongUp: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_LONG_UP.name, KeyDownAction.ToIptvSourceScreen.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_LONG_UP.name, value.value)

    /** 按键行为长按下键 */
    var keyDownEventLongDown: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_LONG_DOWN.name, KeyDownAction.ToVideoPlayerControllerScreen.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_LONG_DOWN.name, value.value)

    /** 按键行为长按左键 */
    var keyDownEventLongLeft: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_LONG_LEFT.name, KeyDownAction.ToEpgScreen.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_LONG_LEFT.name, value.value)

    /** 按键行为长按右键 */
    var keyDownEventLongRight: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_LONG_RIGHT.name, KeyDownAction.ToChannelLineScreen.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_LONG_RIGHT.name, value.value)

    /** 按键行为长按选择键 */
    var keyDownEventLongSelect: KeyDownAction
        get() = KeyDownAction.fromValue(SP.getInt(KEY.KEYDOWN_EVENT_LONG_SELECT.name, KeyDownAction.ToQuickOpScreen.value))
        set(value) = SP.putInt(KEY.KEYDOWN_EVENT_LONG_SELECT.name, value.value)

    /** ==================== 更新 ==================== */
    /** 更新强提醒 */
    var updateForceRemind: Boolean
        get() = SP.getBoolean(KEY.UPDATE_FORCE_REMIND.name, false)
        set(value) = SP.putBoolean(KEY.UPDATE_FORCE_REMIND.name, value)

    /** 更新通道 */
    var updateChannel: String
        get() = SP.getString(KEY.UPDATE_CHANNEL.name, "stable")
        set(value) = SP.putString(KEY.UPDATE_CHANNEL.name, value)

    /** ==================== 播放器 ==================== */
    /** 播放器 内核 */
    var videoPlayerCore: VideoPlayerCore
        get() = VideoPlayerCore.fromValue(
            SP.getInt(KEY.VIDEO_PLAYER_CORE.name, VideoPlayerCore.MEDIA3.value)
        )
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_CORE.name, value.value)

    var globalVideoPlayerCore: VideoPlayerCore
        get() = VideoPlayerCore.fromValue(
            SP.getInt(KEY.GLOBAL_VIDEO_PLAYER_CORE.name, VideoPlayerCore.MEDIA3.value)
        )
        set(value) = SP.putInt(KEY.GLOBAL_VIDEO_PLAYER_CORE.name, value.value)

    /** WebView 内核 */
    var webViewCore: WebViewCore
        get() = WebViewCore.fromValue(
            SP.getInt(KEY.WEBVIEW_CORE.name, WebViewCore.SYSTEM.value)
        )
        set(value) = SP.putInt(KEY.WEBVIEW_CORE.name, value.value)

    /** 替换系统WebView 内核 */
    var replaceSystemWebView: Boolean
        get() = SP.getBoolean(KEY.REPLACE_SYSTEM_WEBVIEW.name, false)
        set(value) = SP.putBoolean(KEY.REPLACE_SYSTEM_WEBVIEW.name, value)

    /** 播放器 渲染方式 */
    var videoPlayerRenderMode: VideoPlayerRenderMode
        get() = VideoPlayerRenderMode.fromValue(
            SP.getInt(KEY.VIDEO_PLAYER_RENDER_MODE.name, VideoPlayerRenderMode.SURFACE_VIEW.value)
        )
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_RENDER_MODE.name, value.value)

    /** 播放器 RTSP 传输方式 */
    var videoPlayerRtspTransport: RtspTransport
        get() = RtspTransport.fromValue(
            SP.getInt(KEY.VIDEO_PLAYER_RTSP_TRANSPORT.name, RtspTransport.TCP.value)
        )
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_RTSP_TRANSPORT.name, value.value)

    /** 播放器 自定义ua */
    var videoPlayerUserAgent: String
        get() = SP.getString(KEY.VIDEO_PLAYER_USER_AGENT.name, "").ifBlank {
            Constants.VIDEO_PLAYER_USER_AGENT
        }
        set(value) = SP.putString(KEY.VIDEO_PLAYER_USER_AGENT.name, value)

    /** 播放器 自定义headers */
    var videoPlayerHeaders: String
        get() = SP.getString(KEY.VIDEO_PLAYER_HEADERS.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_HEADERS.name, value)

    /** 播放器 加载超时 */
    var videoPlayerLoadTimeout: Long
        get() = SP.getLong(KEY.VIDEO_PLAYER_LOAD_TIMEOUT.name, Constants.VIDEO_PLAYER_LOAD_TIMEOUT)
        set(value) = SP.putLong(KEY.VIDEO_PLAYER_LOAD_TIMEOUT.name, value)

    /** WebView 加载超时 */
    var webViewLoadTimeout: Long
        get() = SP.getLong(KEY.WEBVIEW_LOAD_TIMEOUT.name, Constants.WEBVIEW_LOAD_TIMEOUT)
        set(value) = SP.putLong(KEY.WEBVIEW_LOAD_TIMEOUT.name, value)

    /** 播放器 缓存加载时间 */
    var videoPlayerBufferTime: Long
        get() = SP.getLong(KEY.VIDEO_PLAYER_BUFFER_TIME.name, Constants.VIDEO_PLAYER_BUFFER_TIME)
        set(value) = SP.putLong(KEY.VIDEO_PLAYER_BUFFER_TIME.name, value)

    /** 播放器 显示模式 */
    var videoPlayerDisplayMode: VideoPlayerDisplayMode
        get() = VideoPlayerDisplayMode.fromValue(
            SP.getInt(KEY.VIDEO_PLAYER_DISPLAY_MODE.name, VideoPlayerDisplayMode.SIXTEEN_NINE.value)
        )
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_DISPLAY_MODE.name, value.value)

    /** 播放器 强制音频软解 */
    var videoPlayerForceSoftDecode: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_FORCE_SOFT_DECODE.name, false)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_FORCE_SOFT_DECODE.name, value)

    var globalVideoPlayerForceSoftDecode: Boolean
        get() = SP.getBoolean(KEY.GLOBAL_VIDEO_PLAYER_FORCE_SOFT_DECODE.name, false)
        set(value) = SP.putBoolean(KEY.GLOBAL_VIDEO_PLAYER_FORCE_SOFT_DECODE.name, value)
    /** 播放器 停止上一媒体项 */
    var videoPlayerStopPreviousMediaItem: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_STOP_PREVIOUS_MEDIA_ITEM.name, false)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_STOP_PREVIOUS_MEDIA_ITEM.name, value)

    /** 播放器 跳转方式 */
    var videoPlayerSeekToMode: VideoPlayerSeekToMode
        get() = VideoPlayerSeekToMode.fromValue(
            SP.getInt(KEY.VIDEO_PLAYER_SEEKTO_MODE.name, VideoPlayerSeekToMode.RELOAD_URL.value)
        )
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_SEEKTO_MODE.name, value.value)

    /** 播放器 跳过同一VSync渲染多帧 */
    var videoPlayerSkipMultipleFramesOnSameVSync: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_SKIP_MULTIPLE_FRAMES_ON_SAME_VSYNC.name, true)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_SKIP_MULTIPLE_FRAMES_ON_SAME_VSYNC.name, value)

    /** 播放器 匹配内容的帧率 */
    var videoPlayerFitFrameRate: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_FIT_FRAME_RATE.name, false)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_FIT_FRAME_RATE.name, value)

    /** 播放器 应用更好的检测 */
    var videoPlayerApplyBetterDetection: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_APPLY_BETTER_DETECTION.name, true)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_APPLY_BETTER_DETECTION.name, value)

    /** 播放器 支持在链接中提取 Header 信息 */
    var videoPlayerExtractHeaderFromLink: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_EXTRACT_HEADER_FROM_LINK.name, false)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_EXTRACT_HEADER_FROM_LINK.name, value)

    /** 播放器音量均衡，保留旧布尔开关用于兼容 */
    var videoPlayerVolumeNormalization: Boolean
        get() = videoPlayerVolumeBalanceLevel != AudioBalanceLevel.Off
        set(value) {
            videoPlayerVolumeBalanceLevel =
                if (value) AudioBalanceLevel.Medium else AudioBalanceLevel.Off
        }

    /** 播放器音量均衡等级 */
    var videoPlayerVolumeBalanceLevel: AudioBalanceLevel
        get() {
            if (SP.contains(KEY.VIDEO_PLAYER_VOLUME_BALANCE_LEVEL.name)) {
                return AudioBalanceLevel.fromValue(
                    SP.getInt(
                        KEY.VIDEO_PLAYER_VOLUME_BALANCE_LEVEL.name,
                        AudioBalanceLevel.Off.value,
                    ),
                )
            }

            return if (SP.getBoolean(KEY.VIDEO_PLAYER_VOLUME_NORMALIZATION.name, false)) {
                AudioBalanceLevel.Medium
            } else {
                AudioBalanceLevel.Off
            }
        }
        set(value) {
            SP.putInt(KEY.VIDEO_PLAYER_VOLUME_BALANCE_LEVEL.name, value.value)
            SP.putBoolean(KEY.VIDEO_PLAYER_VOLUME_NORMALIZATION.name, value != AudioBalanceLevel.Off)
        }
    
    /** 播放器 解码配置 */
    var videoPlayerDecoderConfig: Int  // 0 不记忆 1 按Host记忆 2 按完整URL记忆
        get() = SP.getInt(KEY.VIDEO_PLAYER_DECODER_CONFIG.name, 0)
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_DECODER_CONFIG.name, value)
    
    /** 播放器 正则解码配置列表 */
    var videoPlayerDecoderConfigRegexList: VideoPlayerDecoderConfigList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.VIDEO_PLAYER_DECODER_CONFIG_REGEX_LIST.name,
                Globals.json.encodeToString(VideoPlayerDecoderConfigList())
            )
        )
        set(value) = SP.putString(
            KEY.VIDEO_PLAYER_DECODER_CONFIG_REGEX_LIST.name,
            Globals.json.encodeToString(value)
        )
    
    /** 播放器 设备解码配置列表 */
    var videoPlayerDecoderConfigDeviceList: VideoPlayerDecoderConfigList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.VIDEO_PLAYER_DECODER_CONFIG_DEVICE_LIST.name,
                Globals.json.encodeToString(VideoPlayerDecoderConfigList())
            )
        )
        set(value) = SP.putString(
            KEY.VIDEO_PLAYER_DECODER_CONFIG_DEVICE_LIST.name,
            Globals.json.encodeToString(value)
        )
    /** ==================== DNS与代理 ==================== */
    /** 播放器 自定义DNS（仅Media3生效） */
    var videoPlayerDns: String
        get() = SP.getString(KEY.VIDEO_PLAYER_DNS.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_DNS.name, value)

    /** 播放器 全局HTTP代理 */
    var videoPlayerProxy: String
        get() = SP.getString(KEY.VIDEO_PLAYER_PROXY.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_PROXY.name, value)

    /** 播放器 代理规则列表 */
    var videoPlayerProxyRuleList: VideoPlayerProxyRuleList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.VIDEO_PLAYER_PROXY_RULE_LIST.name,
                Globals.json.encodeToString(VideoPlayerProxyRuleList())
            )
        )
        set(value) = SP.putString(
            KEY.VIDEO_PLAYER_PROXY_RULE_LIST.name,
            Globals.json.encodeToString(value)
        )

    /** 播放器 实时ASR语音识别 */
    var videoPlayerRealTimeASR: Boolean
        get() = SP.getBoolean(KEY.VIDEO_PLAYER_REAL_TIME_ASR.name, false)
        set(value) = SP.putBoolean(KEY.VIDEO_PLAYER_REAL_TIME_ASR.name, value)

    /** 播放器 ASR识别模型 */
    var videoPlayerASRModel: String
        get() = SP.getString(KEY.VIDEO_PLAYER_ASR_MODEL.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_ASR_MODEL.name, value)

    /** 播放器 ASR翻译引擎 */
    var videoPlayerASRTranslationEngine: String
        get() = SP.getString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_ENGINE.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_ENGINE.name, value)

    /** 播放器 ASR翻译目标语言 */
    var videoPlayerASRTranslationTargetLang: String
        get() = SP.getString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_TARGET_LANG.name, "en")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_TARGET_LANG.name, value)

    /** 播放器 ASR翻译腾讯 SecretId */
    var videoPlayerASRTranslationTencentSecretId: String
        get() = SP.getString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_TENCENT_SECRET_ID.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_TENCENT_SECRET_ID.name, value)

    /** 播放器 ASR翻译腾讯 SecretKey */
    var videoPlayerASRTranslationTencentSecretKey: String
        get() = SP.getString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_TENCENT_SECRET_KEY.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_TENCENT_SECRET_KEY.name, value)

    /** 播放器 ASR翻译百度 AppId */
    var videoPlayerASRTranslationBaiduAppId: String
        get() = SP.getString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_BAIDU_APP_ID.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_BAIDU_APP_ID.name, value)

    /** 播放器 ASR翻译百度 SecretKey */
    var videoPlayerASRTranslationBaiduSecretKey: String
        get() = SP.getString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_BAIDU_SECRET_KEY.name, "")
        set(value) = SP.putString(KEY.VIDEO_PLAYER_ASR_TRANSLATION_BAIDU_SECRET_KEY.name, value)

    /** 播放器 ASR 模式 */
    var videoPlayerASRMode: ASRMode
        get() = ASRMode.fromValue(SP.getInt(KEY.VIDEO_PLAYER_ASR_MODE.name, ASRMode.RENDERER_ONLY.value))
        set(value) = SP.putInt(KEY.VIDEO_PLAYER_ASR_MODE.name, value.value)

    /** ==================== 主题 ==================== */
    /** 当前应用主题 */
    var themeAppCurrent: AppThemeDef?
        get() = SP.getString(KEY.THEME_APP_CURRENT.name, "").let {
            if (it.isBlank()) null else Globals.json.decodeFromString(it)
        }
        set(value) = SP.putString(
            KEY.THEME_APP_CURRENT.name,
            value?.let { Globals.json.encodeToString(value) } ?: "")
    
    var themeMode: Int
        get() = SP.getInt(KEY.THEME_MODE.name, 2)
        set(value) = SP.putInt(KEY.THEME_MODE.name, value)

    var themeColorProvider: Int
        get() = SP.getInt(KEY.THEME_COLOR_PROVIDER.name, 0)
        set(value) = SP.putInt(KEY.THEME_COLOR_PROVIDER.name, value)

    var themeColor: Color
        get() = Color(
            SP.getInt(KEY.THEME_COLOR.name, Color.Blue.toArgb())
        )
        set(value) = SP.putInt(KEY.THEME_COLOR.name, value.toArgb())

    /** ==================== 云同步 ==================== */
    /** 云同步 自动拉取 */
    var cloudSyncAutoPull: Boolean
        get() = SP.getBoolean(KEY.CLOUD_SYNC_AUTO_PULL.name, false)
        set(value) = SP.putBoolean(KEY.CLOUD_SYNC_AUTO_PULL.name, value)

    /** 云同步 提供商 */
    var cloudSyncProvider: CloudSyncProvider
        get() = CloudSyncProvider.fromValue(
            SP.getInt(KEY.CLOUD_SYNC_PROVIDER.name, CloudSyncProvider.GITHUB_GIST.value)
        )
        set(value) = SP.putInt(KEY.CLOUD_SYNC_PROVIDER.name, value.value)

    /** 云同步 github gist id */
    var cloudSyncGithubGistId: String
        get() = SP.getString(KEY.CLOUD_SYNC_GITHUB_GIST_ID.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_GITHUB_GIST_ID.name, value)

    /** 云同步 github gist token */
    var cloudSyncGithubGistToken: String
        get() = SP.getString(KEY.CLOUD_SYNC_GITHUB_GIST_TOKEN.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_GITHUB_GIST_TOKEN.name, value)

    /** 云同步 gitee gist id */
    var cloudSyncGiteeGistId: String
        get() = SP.getString(KEY.CLOUD_SYNC_GITEE_GIST_ID.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_GITEE_GIST_ID.name, value)

    /** 云同步 gitee gist token */
    var cloudSyncGiteeGistToken: String
        get() = SP.getString(KEY.CLOUD_SYNC_GITEE_GIST_TOKEN.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_GITEE_GIST_TOKEN.name, value)

    /** 云同步 网络链接 */
    var cloudSyncNetworkUrl: String
        get() = SP.getString(KEY.CLOUD_SYNC_NETWORK_URL.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_NETWORK_URL.name, value)

    /** 云同步 本地文件 */
    var cloudSyncLocalFilePath: String
        get() = SP.getString(KEY.CLOUD_SYNC_LOCAL_FILE.name, Constants.DEFAULT_LOCAL_SYNC_FILE_PATH)
        set(value) = SP.putString(KEY.CLOUD_SYNC_LOCAL_FILE.name, value)

    /** 云同步 webdav url */
    var cloudSyncWebDavUrl: String
        get() = SP.getString(KEY.CLOUD_SYNC_WEBDAV_URL.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_WEBDAV_URL.name, value)

    /** 云同步 webdav 用户名 */
    // CLOUD_SYNC_WEBDAV_USERNAME,
    var cloudSyncWebDavUsername: String
        get() = SP.getString(KEY.CLOUD_SYNC_WEBDAV_USERNAME.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_WEBDAV_USERNAME.name, value)

    /** 云同步 webdav 密码 */
    var cloudSyncWebDavPassword: String
        get() = SP.getString(KEY.CLOUD_SYNC_WEBDAV_PASSWORD.name, "")
        set(value) = SP.putString(KEY.CLOUD_SYNC_WEBDAV_PASSWORD.name, value)

    // /** 肥羊 AllInOne 文件路径 */
    // var feiyangAllInOneFilePath: String
    //     get() = SP.getString(KEY.FEIYANG_ALLINONE_FILE_PATH.name, "")
    //     set(value) = SP.putString(KEY.FEIYANG_ALLINONE_FILE_PATH.name, value)

    // 添加网络重试次数和间隔时间
    var networkRetryCount: Long
        get() = SP.getLong("network_retry_count", Constants.NETWORK_RETRY_COUNT)
        set(value) = SP.putLong("network_retry_count", value)

    var networkRetryInterval: Long
        get() = SP.getLong("network_retry_interval", Constants.NETWORK_RETRY_INTERVAL)
        set(value) = SP.putLong("network_retry_interval", value)

    /** 经典选台界面上次选中分组名 */
    var classicPanelLastSelectedGroupName: String?
        get() = SP.getString("classicPanelLastSelectedGroupName", "").ifBlank { null }
        set(value) = SP.putString("classicPanelLastSelectedGroupName", value ?: "")

    enum class UiTimeShowMode(val value: Int) {
        /** 隐藏 */
        HIDDEN(0),

        /** 常显 */
        ALWAYS(1),

        /** 整点 */
        EVERY_HOUR(2),

        /** 半点 */
        HALF_HOUR(3);

        companion object {
            fun fromValue(value: Int): UiTimeShowMode {
                return entries.firstOrNull { it.value == value } ?: ALWAYS
            }
        }
    }

    enum class IptvHybridMode(val value: Int) {
        /** 禁用 */
        DISABLE(0),

        /** 订阅源优先 */
        IPTV_FIRST(1),

        /** 网页源优先 */
        HYBRID_FIRST(2);

        companion object {
            fun fromValue(value: Int): IptvHybridMode {
                return entries.firstOrNull { it.value == value } ?: DISABLE
            }
        }
    }
    
    @Serializable
    @Immutable
    data class VideoPlayerDecoderConfigList(
        val list: List<VideoPlayerDecoderConfig> = emptyList()
    )

    @Serializable
    data class VideoPlayerDecoderConfig(
        val pattern: String,
        val core: VideoPlayerCore,
        val forceSoftDecode: Boolean
    )

    @Serializable
    data class VideoPlayerProxyRule(
        val pattern: String,
        val proxy: String,
    )

    @Serializable
    @Immutable
    data class VideoPlayerProxyRuleList(
        val list: List<VideoPlayerProxyRule> = emptyList()
    )

    enum class VideoPlayerCore(val value: Int, val label: String) {
        /** Media3 */
        MEDIA3(0, "Media3"),

        /** IJK */
        IJK(1, "IjkPlayer"),

        /** VLC */
        VLC(2, "VLC");

        companion object {
            fun fromValue(value: Int): VideoPlayerCore {
                return entries.firstOrNull { it.value == value } ?: MEDIA3
            }
        }
    }

    enum class AudioBalanceLevel(val value: Int) {
        Off(0),
        Low(1),
        Medium(2),
        High(3);

        companion object {
            fun fromValue(value: Int): AudioBalanceLevel {
                return entries.firstOrNull { it.value == value } ?: Off
            }
        }
    }

    enum class WebViewCore(val value: Int, val label: String) {
        /** 系统内核 */
        SYSTEM(0, "Android"),

        /** X5内核 */
        X5(1, "TBS X5");

        companion object {
            fun fromValue(value: Int): WebViewCore {
                return entries.firstOrNull { it.value == value } ?: SYSTEM
            }
        }
    }

    enum class VideoPlayerRenderMode(val value: Int, val label: String) {
        /** SurfaceView */
        SURFACE_VIEW(0, "SurfaceView"),

        /** TextureView */
        TEXTURE_VIEW(1, "TextureView");

        companion object {
            fun fromValue(value: Int): VideoPlayerRenderMode {
                return entries.firstOrNull { it.value == value } ?: SURFACE_VIEW
            }
        }
    }

    enum class RtspTransport(val value: Int, val label: String) {
        /** TCP */
        TCP(0, "TCP"),

        /** UDP */
        UDP(1, "UDP");

        companion object {
            fun fromValue(value: Int): RtspTransport {
                return entries.firstOrNull { it.value == value } ?: TCP
            }
        }
    }

    /** ASR 字幕模式：决定是否启用领先式字幕 */
    enum class ASRMode(val value: Int, val label: String) {
        /** 仅使用渲染器路径（默认，行为与改动前一致） */
        RENDERER_ONLY(0, "标准（渲染器）"),

        /** 实验性：HLS/HTTP 走 SourceTap 领先路径，其他走渲染器路径 */
        SOURCE_TAP_PREFERRED(1, "实验性领先（HLS）");

        companion object {
            fun fromValue(value: Int): ASRMode {
                return entries.firstOrNull { it.value == value } ?: RENDERER_ONLY
            }
        }
    }

    fun toPartial(): Partial {
        return Partial(
            appBootLaunch = appBootLaunch,
            appPipEnable = appPipEnable,
            appLastLatestVersion = appLastLatestVersion,
            appAgreementAgreed = appAgreementAgreed,
            appStartupScreen = appStartupScreen,
            debugDeveloperMode = debugDeveloperMode,
            debugShowFps = debugShowFps,
            debugShowVideoPlayerMetadata = debugShowVideoPlayerMetadata,
            debugShowLayoutGrids = debugShowLayoutGrids,
            iptvSourceCacheTime = iptvSourceCacheTime,
            iptvSourceCurrentIdx = iptvSourceCurrentIdx,
            iptvSourceList = iptvSourceList,
            iptvChannelGroupHiddenList = iptvChannelGroupHiddenList,
            iptvChannelHiddenList = iptvChannelHiddenList,
            iptvChannelGroupEncrypted = iptvChannelGroupEncrypted,
            iptvHybridMode = iptvHybridMode,
            iptvHybridYangshipinCookie = iptvHybridYangshipinCookie,
            iptvSimilarChannelMerge = iptvSimilarChannelMerge,
            iptvChannelLogoProvider = iptvChannelLogoProvider,
            iptvChannelLogoOverride = iptvChannelLogoOverride,
            iptvPLTVToTVOD = iptvPLTVToTVOD,
            iptvChannelFavoriteEnable = iptvChannelFavoriteEnable,
            iptvChannelHistoryEnable = iptvChannelHistoryEnable,
            iptvChannelFavoriteListVisible = iptvChannelFavoriteListVisible,
            iptvChannelFavoriteList = iptvChannelFavoriteList,
            iptvChannelHistoryList = iptvChannelHistoryList,
            iptvChannelLastPlay = iptvChannelLastPlay,
            iptvChannelLastPlayLineIdx = iptvChannelLastPlayLineIdx,
            iptvChannelLinePlayableHostList = iptvChannelLinePlayableHostList,
            iptvChannelLinePlayableUrlList = iptvChannelLinePlayableUrlList,
            iptvChannelNoSelectEnable = iptvChannelNoSelectEnable,
            iptvChannelChangeListLoop = iptvChannelChangeListLoop,
            iptvChannelChangeCrossGroup = iptvChannelChangeCrossGroup,
            iptvChannelChangeShowInfoPanel = iptvChannelChangeShowInfoPanel,
            epgEnable = epgEnable,
            epgSourceCurrent = epgSourceCurrent,
            epgSourceList = epgSourceList,
            epgRefreshTimeThreshold = epgRefreshTimeThreshold,
            epgSourceFollowIptv = epgSourceFollowIptv,
            epgSourceLoadAll = epgSourceLoadAll,
            alwaysShowEPGInClassicChannelScreen = alwaysShowEPGInClassicChannelScreen,
            epgChannelReserveList = epgChannelReserveList,
            uiShowEpgProgrammeProgress = uiShowEpgProgrammeProgress,
            uiShowEpgProgrammePermanentProgress = uiShowEpgProgrammePermanentProgress,
            uiShowChannelLogo = uiShowChannelLogo,
            uiShowChannelPreview = uiShowChannelPreview,
            uiUseClassicPanelScreen = uiUseClassicPanelScreen,
            uiClassicShowSourceList = uiClassicShowSourceList,
            uiClassicShowChannelInfo = uiClassicShowChannelInfo,
            uiClassicShowChannelNo = uiClassicShowChannelNo,
            uiClassicShowAllChannels = uiClassicShowAllChannels,
            uiDensityScaleRatio = uiDensityScaleRatio,
            uiFontScaleRatio = uiFontScaleRatio,
            uiVideoPlayerSubtitle = uiVideoPlayerSubtitle,
            uiTimeShowMode = uiTimeShowMode,
            uiFocusOptimize = uiFocusOptimize,
            uiScreenAutoCloseDelay = uiScreenAutoCloseDelay,
            uiMultiViewSchemeList = uiMultiViewSchemeList,
            keyDownEventUp = keyDownEventUp,
            keyDownEventDown = keyDownEventDown,
            keyDownEventLeft = keyDownEventLeft,
            keyDownEventRight = keyDownEventRight,
            keyDownEventSelect = keyDownEventSelect,
            keyDownEventLongUp = keyDownEventLongUp,
            keyDownEventLongDown = keyDownEventLongDown,
            keyDownEventLongLeft = keyDownEventLongLeft,
            keyDownEventLongRight = keyDownEventLongRight,
            keyDownEventLongSelect = keyDownEventLongSelect,
            updateForceRemind = updateForceRemind,
            updateChannel = updateChannel,
            globalVideoPlayerCore = globalVideoPlayerCore,
            webViewCore = webViewCore,
            replaceSystemWebView = replaceSystemWebView,
            videoPlayerRenderMode = videoPlayerRenderMode,
            videoPlayerRtspTransport = videoPlayerRtspTransport,
            videoPlayerUserAgent = videoPlayerUserAgent,
            videoPlayerHeaders = videoPlayerHeaders,
            videoPlayerLoadTimeout = videoPlayerLoadTimeout,
            webViewLoadTimeout = webViewLoadTimeout,
            videoPlayerBufferTime = videoPlayerBufferTime,
            videoPlayerDisplayMode = videoPlayerDisplayMode,
            globalVideoPlayerForceSoftDecode = globalVideoPlayerForceSoftDecode,
            videoPlayerStopPreviousMediaItem = videoPlayerStopPreviousMediaItem,
            videoPlayerSeekToMode = videoPlayerSeekToMode,
            videoPlayerSkipMultipleFramesOnSameVSync = videoPlayerSkipMultipleFramesOnSameVSync,
            videoPlayerFitFrameRate = videoPlayerFitFrameRate,
            videoPlayerApplyBetterDetection = videoPlayerApplyBetterDetection,
            videoPlayerExtractHeaderFromLink = videoPlayerExtractHeaderFromLink,
            videoPlayerDecoderConfig = videoPlayerDecoderConfig,
            videoPlayerDecoderConfigRegexList = videoPlayerDecoderConfigRegexList,
            videoPlayerVolumeNormalization = videoPlayerVolumeNormalization,
            videoPlayerVolumeBalanceLevel = videoPlayerVolumeBalanceLevel,
            videoPlayerDns = videoPlayerDns,
            videoPlayerProxy = videoPlayerProxy,
            videoPlayerProxyRuleList = videoPlayerProxyRuleList,
            themeAppCurrent = themeAppCurrent,
            themeMode = themeMode,
            themeColorProvider = themeColorProvider,
            // themeColor = themeColor,
            cloudSyncAutoPull = cloudSyncAutoPull,
            cloudSyncProvider = cloudSyncProvider,
            cloudSyncGithubGistId = cloudSyncGithubGistId,
            cloudSyncGithubGistToken = cloudSyncGithubGistToken,
            cloudSyncGiteeGistId = cloudSyncGiteeGistId,
            cloudSyncGiteeGistToken = cloudSyncGiteeGistToken,
            cloudSyncNetworkUrl = cloudSyncNetworkUrl,
            cloudSyncLocalFilePath = cloudSyncLocalFilePath,
            cloudSyncWebDavUrl = cloudSyncWebDavUrl,
            cloudSyncWebDavUsername = cloudSyncWebDavUsername,
            cloudSyncWebDavPassword = cloudSyncWebDavPassword,
            // feiyangAllInOneFilePath = feiyangAllInOneFilePath,
            networkRetryCount = networkRetryCount,
            networkRetryInterval = networkRetryInterval,
            classicPanelLastSelectedGroupName = classicPanelLastSelectedGroupName,
        )
    }

    fun fromPartial(configs: Partial) {
        configs.appBootLaunch?.let { appBootLaunch = it }
        configs.appPipEnable?.let { appPipEnable = it }
        configs.appLastLatestVersion?.let { appLastLatestVersion = it }
        configs.appAgreementAgreed?.let { appAgreementAgreed = it }
        configs.appStartupScreen?.let { appStartupScreen = it }
        configs.debugDeveloperMode?.let { debugDeveloperMode = it }
        configs.debugShowFps?.let { debugShowFps = it }
        configs.debugShowVideoPlayerMetadata?.let { debugShowVideoPlayerMetadata = it }
        configs.debugShowLayoutGrids?.let { debugShowLayoutGrids = it }
        configs.iptvSourceCacheTime?.let { iptvSourceCacheTime = it }
        configs.iptvSourceCurrentIdx?.let { iptvSourceCurrentIdx = it }
        configs.iptvSourceList?.let { iptvSourceList = it }
        configs.iptvChannelGroupHiddenList?.let { iptvChannelGroupHiddenList = it }
        configs.iptvChannelHiddenList?.let { iptvChannelHiddenList = it }
        configs.iptvChannelGroupEncrypted?.let { iptvChannelGroupEncrypted = it }
        configs.iptvHybridMode?.let { iptvHybridMode = it }
        configs.iptvHybridYangshipinCookie?.let { iptvHybridYangshipinCookie = it }
        configs.iptvSimilarChannelMerge?.let { iptvSimilarChannelMerge = it }
        configs.iptvChannelLogoProvider?.let { iptvChannelLogoProvider = it }
        configs.iptvChannelLogoOverride?.let { iptvChannelLogoOverride = it }
        configs.iptvPLTVToTVOD?.let { iptvPLTVToTVOD = it }
        configs.iptvChannelFavoriteEnable?.let { iptvChannelFavoriteEnable = it }
        configs.iptvChannelHistoryEnable?.let { iptvChannelHistoryEnable = it }
        configs.iptvChannelFavoriteListVisible?.let { iptvChannelFavoriteListVisible = it }
        configs.iptvChannelFavoriteList?.let { iptvChannelFavoriteList = it }
        configs.iptvChannelHistoryList?.let { iptvChannelHistoryList = it }
        configs.iptvChannelLastPlay?.let { iptvChannelLastPlay = it }
        configs.iptvChannelLastPlayLineIdx?.let { iptvChannelLastPlayLineIdx = it }
        configs.iptvChannelLinePlayableHostList?.let { iptvChannelLinePlayableHostList = it }
        configs.iptvChannelLinePlayableUrlList?.let { iptvChannelLinePlayableUrlList = it }
        configs.iptvChannelNoSelectEnable?.let { iptvChannelNoSelectEnable = it }
        configs.iptvChannelChangeListLoop?.let { iptvChannelChangeListLoop = it }
        configs.iptvChannelChangeCrossGroup?.let { iptvChannelChangeCrossGroup = it }
        configs.iptvChannelChangeShowInfoPanel?.let { iptvChannelChangeShowInfoPanel = it }
        configs.epgEnable?.let { epgEnable = it }
        configs.epgSourceCurrent?.let { epgSourceCurrent = it }
        configs.epgSourceList?.let { epgSourceList = it }
        configs.epgRefreshTimeThreshold?.let { epgRefreshTimeThreshold = it }
        configs.epgSourceFollowIptv?.let { epgSourceFollowIptv = it }
        configs.epgSourceLoadAll?.let { epgSourceLoadAll = it }
        configs.alwaysShowEPGInClassicChannelScreen?.let{alwaysShowEPGInClassicChannelScreen = it}
        configs.epgChannelReserveList?.let { epgChannelReserveList = it }
        configs.uiShowEpgProgrammeProgress?.let { uiShowEpgProgrammeProgress = it }
        configs.uiShowEpgProgrammePermanentProgress?.let {
            uiShowEpgProgrammePermanentProgress = it
        }
        configs.uiShowChannelLogo?.let { uiShowChannelLogo = it }
        configs.uiShowChannelPreview?.let { uiShowChannelPreview = it }
        configs.uiUseClassicPanelScreen?.let { uiUseClassicPanelScreen = it }
        configs.uiClassicShowSourceList?.let { uiClassicShowSourceList = it }
        configs.uiClassicShowChannelInfo?.let { uiClassicShowChannelInfo = it }
        configs.uiClassicShowChannelNo?.let { uiClassicShowChannelNo = it }
        configs.uiClassicShowAllChannels?.let { uiClassicShowAllChannels = it }
        configs.uiDensityScaleRatio?.let { uiDensityScaleRatio = it }
        configs.uiFontScaleRatio?.let { uiFontScaleRatio = it }
        configs.uiVideoPlayerSubtitle?.let { uiVideoPlayerSubtitle = it }
        configs.uiTimeShowMode?.let { uiTimeShowMode = it }
        configs.uiFocusOptimize?.let { uiFocusOptimize = it }
        configs.uiScreenAutoCloseDelay?.let { uiScreenAutoCloseDelay = it }
        configs.uiMultiViewSchemeList?.let { uiMultiViewSchemeList = it }
        configs.keyDownEventUp?.let { keyDownEventUp = it }
        configs.keyDownEventDown?.let { keyDownEventDown = it }
        configs.keyDownEventLeft?.let { keyDownEventLeft = it }
        configs.keyDownEventRight?.let { keyDownEventRight = it }
        configs.keyDownEventSelect?.let { keyDownEventSelect = it }
        configs.keyDownEventLongUp?.let { keyDownEventLongUp = it }
        configs.keyDownEventLongDown?.let { keyDownEventLongDown = it }
        configs.keyDownEventLongLeft?.let { keyDownEventLongLeft = it }
        configs.keyDownEventLongRight?.let { keyDownEventLongRight = it }
        configs.keyDownEventLongSelect?.let { keyDownEventLongSelect = it }
        configs.updateForceRemind?.let { updateForceRemind = it }
        configs.updateChannel?.let { updateChannel = it }
        configs.globalVideoPlayerCore?.let { globalVideoPlayerCore = it }
        configs.webViewCore?.let { webViewCore = it }
        configs.replaceSystemWebView?.let { replaceSystemWebView = it }
        configs.videoPlayerRenderMode?.let { videoPlayerRenderMode = it }
        configs.videoPlayerRtspTransport?.let { videoPlayerRtspTransport = it }
        configs.videoPlayerUserAgent?.let { videoPlayerUserAgent = it }
        configs.videoPlayerHeaders?.let { videoPlayerHeaders = it }
        configs.videoPlayerLoadTimeout?.let { videoPlayerLoadTimeout = it }
        configs.webViewLoadTimeout?.let { webViewLoadTimeout = it }
        configs.videoPlayerBufferTime?.let { videoPlayerBufferTime = it }
        configs.videoPlayerDisplayMode?.let { videoPlayerDisplayMode = it }
        configs.globalVideoPlayerForceSoftDecode?.let { globalVideoPlayerForceSoftDecode = it }
        configs.videoPlayerStopPreviousMediaItem?.let { videoPlayerStopPreviousMediaItem = it }
        configs.videoPlayerSeekToMode?.let { videoPlayerSeekToMode = it }
        configs.videoPlayerSkipMultipleFramesOnSameVSync?.let { videoPlayerSkipMultipleFramesOnSameVSync = it }
        configs.videoPlayerFitFrameRate?.let { videoPlayerFitFrameRate = it }
        configs.videoPlayerApplyBetterDetection?.let { videoPlayerApplyBetterDetection = it }
        configs.videoPlayerExtractHeaderFromLink?.let { videoPlayerExtractHeaderFromLink = it }
        configs.videoPlayerDecoderConfig?.let { videoPlayerDecoderConfig = it }
        configs.videoPlayerDecoderConfigRegexList?.let { videoPlayerDecoderConfigRegexList = it }
        configs.videoPlayerVolumeBalanceLevel?.let { videoPlayerVolumeBalanceLevel = it }
        if (configs.videoPlayerVolumeBalanceLevel == null) {
            configs.videoPlayerVolumeNormalization?.let { videoPlayerVolumeNormalization = it }
        }
        configs.videoPlayerDns?.let { videoPlayerDns = it }
        configs.videoPlayerProxy?.let { videoPlayerProxy = it }
        configs.videoPlayerProxyRuleList?.let { videoPlayerProxyRuleList = it }
        configs.themeAppCurrent?.let { themeAppCurrent = it }
        configs.themeMode?.let { themeMode = it }
        // configs.themeColor?.let { themeColor = it }
        configs.themeColorProvider?.let { themeColorProvider = it }
        configs.cloudSyncAutoPull?.let { cloudSyncAutoPull = it }
        configs.cloudSyncProvider?.let { cloudSyncProvider = it }
        configs.cloudSyncGithubGistId?.let { cloudSyncGithubGistId = it }
        configs.cloudSyncGithubGistToken?.let { cloudSyncGithubGistToken = it }
        configs.cloudSyncGiteeGistId?.let { cloudSyncGiteeGistId = it }
        configs.cloudSyncGiteeGistToken?.let { cloudSyncGiteeGistToken = it }
        configs.cloudSyncNetworkUrl?.let { cloudSyncNetworkUrl = it }
        configs.cloudSyncLocalFilePath?.let { cloudSyncLocalFilePath = it }
        configs.cloudSyncWebDavUrl?.let { cloudSyncWebDavUrl = it }
        configs.cloudSyncWebDavUsername?.let { cloudSyncWebDavUsername = it }
        configs.cloudSyncWebDavPassword?.let { cloudSyncWebDavPassword = it }
        // configs.feiyangAllInOneFilePath?.let { feiyangAllInOneFilePath = it }
        configs.networkRetryCount?.let { networkRetryCount = it }
        configs.networkRetryInterval?.let { networkRetryInterval = it }
        configs.classicPanelLastSelectedGroupName?.let { classicPanelLastSelectedGroupName = it }
    }

    @Serializable
    data class Partial(
        val appBootLaunch: Boolean? = null,
        val appPipEnable: Boolean? = null,
        val appLastLatestVersion: String? = null,
        val appAgreementAgreed: Boolean? = null,
        val appStartupScreen: String? = null,
        val debugDeveloperMode: Boolean? = null,
        val debugShowFps: Boolean? = null,
        val debugShowVideoPlayerMetadata: Boolean? = null,
        val debugShowLayoutGrids: Boolean? = null,
        val iptvSourceCacheTime: Long? = null,
        val iptvSourceCurrentIdx: Int? = null,
        val iptvSourceList: IptvSourceList? = null,
        val iptvChannelGroupHiddenList: Set<String>? = null,
        val iptvChannelHiddenList: Set<String>? = null,
        val iptvChannelGroupEncrypted: Boolean? = null,
        val iptvHybridMode: IptvHybridMode? = null,
        val iptvHybridYangshipinCookie: String? = null,
        val iptvSimilarChannelMerge: Boolean? = null,
        val iptvChannelLogoProvider: String? = null,
        val iptvChannelLogoOverride: Boolean? = null,
        val iptvPLTVToTVOD: Boolean? = null,
        val iptvChannelFavoriteEnable: Boolean? = null,
        val iptvChannelHistoryEnable: Boolean? = null,
        val iptvChannelFavoriteListVisible: Boolean? = null,
        val iptvChannelFavoriteList: ChannelFavoriteList? = null,
        val iptvChannelHistoryList: ChannelList? = null,
        val iptvChannelLastPlay: Channel? = null,
        val iptvChannelLastPlayLineIdx: Int? = null,
        val iptvChannelLinePlayableHostList: Set<String>? = null,
        val iptvChannelLinePlayableUrlList: Set<String>? = null,
        val iptvChannelNoSelectEnable: Boolean? = null,
        val iptvChannelChangeListLoop: Boolean? = null,
        val iptvChannelChangeCrossGroup: Boolean? = null,
        val iptvChannelChangeShowInfoPanel: Boolean? = null,
        val epgEnable: Boolean? = null,
        val epgSourceCurrent: EpgSource? = null,
        val epgSourceList: EpgSourceList? = null,
        val epgRefreshTimeThreshold: Int? = null,
        val epgSourceFollowIptv: Boolean? = null,
        val epgSourceLoadAll: Boolean? = null,
        val alwaysShowEPGInClassicChannelScreen: Boolean? = null,
        val epgChannelReserveList: EpgProgrammeReserveList? = null,
        val uiShowEpgProgrammeProgress: Boolean? = null,
        val uiShowEpgProgrammePermanentProgress: Boolean? = null,
        val uiShowChannelLogo: Boolean? = null,
        val uiShowChannelPreview: Boolean? = null,
        val uiUseClassicPanelScreen: Boolean? = null,
        val uiClassicShowSourceList: Boolean? = null,
        val uiClassicShowChannelInfo: Boolean? = null,
        val uiClassicShowChannelNo: Boolean? = null,
        val uiClassicShowAllChannels: Boolean? = null,
        val uiDensityScaleRatio: Float? = null,
        val uiFontScaleRatio: Float? = null,
        val uiVideoPlayerSubtitle: @Contextual VideoPlayerSubtitleStyle? = null,
        val uiTimeShowMode: UiTimeShowMode? = null,
        val uiFocusOptimize: Boolean? = null,
        val uiScreenAutoCloseDelay: Long? = null,
        val uiMultiViewSchemeList: MultiViewSchemeList? = null,
        val keyDownEventUp: KeyDownAction? = null,
        val keyDownEventDown: KeyDownAction? = null,
        val keyDownEventLeft: KeyDownAction? = null,
        val keyDownEventRight: KeyDownAction? = null,
        val keyDownEventSelect: KeyDownAction? = null,
        val keyDownEventLongUp: KeyDownAction? = null,
        val keyDownEventLongDown: KeyDownAction? = null,
        val keyDownEventLongLeft: KeyDownAction? = null,
        val keyDownEventLongRight: KeyDownAction? = null,
        val keyDownEventLongSelect: KeyDownAction? = null,
        val updateForceRemind: Boolean? = null,
        val updateChannel: String? = null,
        val globalVideoPlayerCore: VideoPlayerCore? = null,
        val globalVideoPlayerForceSoftDecode: Boolean? = null,
        val webViewCore: WebViewCore? = null,
        val replaceSystemWebView: Boolean? = null,
        val videoPlayerRenderMode: VideoPlayerRenderMode? = null,
        val videoPlayerRtspTransport: RtspTransport? = null,
        val videoPlayerUserAgent: String? = null,
        val videoPlayerHeaders: String? = null,
        val videoPlayerLoadTimeout: Long? = null,
        val webViewLoadTimeout: Long? = null,
        val videoPlayerBufferTime: Long? = null,
        val videoPlayerDisplayMode: VideoPlayerDisplayMode? = null,
        val videoPlayerForceSoftDecode: Boolean? = null,
        val videoPlayerStopPreviousMediaItem: Boolean? = null,
        val videoPlayerSeekToMode: VideoPlayerSeekToMode? = null,
        val videoPlayerSkipMultipleFramesOnSameVSync: Boolean? = null,
        val videoPlayerFitFrameRate: Boolean? = null,
        val videoPlayerApplyBetterDetection: Boolean? = null,
        val videoPlayerExtractHeaderFromLink: Boolean? = null,
        val videoPlayerDecoderConfig: Int? = null,
        val videoPlayerDecoderConfigRegexList: VideoPlayerDecoderConfigList? = null,
        val videoPlayerVolumeNormalization : Boolean? = null,
        val videoPlayerVolumeBalanceLevel: AudioBalanceLevel? = null,
        val videoPlayerDns: String? = null,
        val videoPlayerProxy: String? = null,
        val videoPlayerProxyRuleList: VideoPlayerProxyRuleList? = null,
        val themeAppCurrent: AppThemeDef? = null,
        val themeMode: Int? = null,
        // val themeColor: @Contextual Color? = null,
        val themeColorProvider: Int? = null,
        val cloudSyncAutoPull: Boolean? = null,
        val cloudSyncProvider: CloudSyncProvider? = null,
        val cloudSyncGithubGistId: String? = null,
        val cloudSyncGithubGistToken: String? = null,
        val cloudSyncGiteeGistId: String? = null,
        val cloudSyncGiteeGistToken: String? = null,
        val cloudSyncNetworkUrl: String? = null,
        val cloudSyncLocalFilePath: String? = null,
        val cloudSyncWebDavUrl: String? = null,
        val cloudSyncWebDavUsername: String? = null,
        val cloudSyncWebDavPassword: String? = null,
        // val feiyangAllInOneFilePath: String? = null,
        val networkRetryCount: Long? = null,
        val networkRetryInterval: Long? = null,
        val classicPanelLastSelectedGroupName: String? = null,
    ) {
        fun desensitized() = copy(
            cloudSyncAutoPull = null,
            cloudSyncProvider = null,
            uiFocusOptimize = null,
            globalVideoPlayerCore = null,
            webViewCore = null,
            replaceSystemWebView = null,
            iptvChannelHistoryList = null,
            // themeColor = null,
            // iptvChannelFavoriteList = null,
            globalVideoPlayerForceSoftDecode = null,
            // cloudSyncGithubGistId = null,
            // cloudSyncGithubGistToken = null,
            // cloudSyncGiteeGistId = null,
            // cloudSyncGiteeGistToken = null,
            // cloudSyncNetworkUrl = null,
            // cloudSyncLocalFilePath = null,
            // cloudSyncWebDavUrl = null,
            // cloudSyncWebDavUsername = null,
            // cloudSyncWebDavPassword = null,
            iptvSourceCurrentIdx = null,
            iptvChannelLastPlay = null,
            iptvChannelLastPlayLineIdx = null,
            iptvChannelLinePlayableHostList = null,
            iptvChannelLinePlayableUrlList = null,
        )
    }

    @Serializable
    data class MultiViewScheme(
        val id: String = "",
        val name: String = "",
        val channelList: List<Channel> = emptyList(),
        val updatedAt: Long = 0,
    )

    @Serializable
    @Immutable
    data class MultiViewSchemeList(
        val value: List<MultiViewScheme> = emptyList(),
    ) : List<MultiViewScheme> by value
}