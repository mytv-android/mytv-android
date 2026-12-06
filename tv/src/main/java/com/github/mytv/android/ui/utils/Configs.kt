package com.github.mytv.android.ui.utils

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Contextual
import kotlinx.serialization.encodeToString
import com.github.mytv.core.data.entities.actions.KeyDownAction
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelFusionList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.core.data.entities.iptvsource.resolveCurrentSourceIdx
import com.github.mytv.core.data.entities.subtitle.VideoPlayerSubtitleStyle
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.SP
import com.github.mytv.android.R
import com.github.mytv.android.python.PythonServiceList
import com.github.mytv.android.sync.CloudSyncProvider
import com.github.mytv.android.ui.screen.Screens
import com.github.mytv.android.ui.screen.components.AppThemeDef
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerDisplayMode
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerSeekToMode
import com.github.mytv.android.ui.screensold.videoplayer.player.deviceDefaultsToSurfaceRecreateCompat
import com.github.mytv.core.data.network.GithubMirror

/**
 * 应用配置
 */
object Configs {
    private val log = Logger.create("Configs")

    /** 订阅源当前索引异常（-1/越界）的告警只打一次，避免 getter 高频调用刷日志 */
    private var warnedInvalidSourceIdx = false

    private fun warnInvalidSourceIdx(idx: Int, size: Int) {
        if (warnedInvalidSourceIdx) return
        warnedInvalidSourceIdx = true
        log.w("订阅源当前索引异常(idx=$idx, size=$size)，回退到第0个源")
    }

    enum class KEY {
        /** ==================== 应用 ==================== */
        /** 开机自启 */
        APP_BOOT_LAUNCH,

        /** 开机静默启动后台服务（仅 HTTP 与本地服务，不显示界面） */
        APP_BOOT_SILENT_SERVICE,

        /** 画中画启用 */
        APP_PIP_ENABLE,

        /** 后台播放启用 */
        APP_BACKGROUND_PLAY_ENABLE,

        /** 投屏接收端启用 */
        CAST_RECEIVER_ENABLED,

        /** 投屏设备通告名（空 = 用机型名） */
        CAST_DEVICE_NAME,

        /** AI 助手（MCP）总开关 */
        MCP_ENABLE,

        /** AI 助手访问令牌（首次开启时生成） */
        MCP_TOKEN,

        /** AI 助手权限级别（只读 / 播放控制 / 管理） */
        MCP_PERMISSION_LEVEL,

        /** AI 助手操作时在电视上提示 */
        MCP_SHOW_NOTICE,

        /** 上一次最新版本 */
        APP_LAST_LATEST_VERSION,

        /** 缓存写入外部存储 */
        CACHE_PATH_EXTERNAL,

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

        /** 订阅源分组级参数 */
        IPTV_CHANNEL_GROUP_CONFIG_ENABLE,

        /** 网页源 */
        IPTV_HYBRID_MODE,

        /** 网页源央视频Cookie */
        IPTV_HYBRID_YANGSHIPIN_COOKIE,

        /** 相似频道合并 */
        IPTV_SIMILAR_CHANNEL_MERGE,

        /** 频道图标提供 */
        IPTV_CHANNEL_LOGO_PROVIDER,

        /** 频道名映射表（默认别名，可云同步/网页面板编辑） */
        IPTV_CHANNEL_NAME_ALIAS,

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

        /** 显示订阅源频道最近观看列表 */
        IPTV_CHANNEL_HISTORY_LIST_VISIBLE,

        /** 订阅源频道收藏列表 */
        IPTV_CHANNEL_FAVORITE_LIST,

        /** 融合频道列表 */
        IPTV_CHANNEL_FUSION_LIST,

        /** 频道历史记录 */
        IPTV_CHANNEL_HISTORY_LIST,

        /** 上一次播放频道 */
        IPTV_CHANNEL_LAST_PLAY,

        /** 上一次播放频道线路索引 */
        IPTV_CHANNEL_LAST_PLAY_LINE_IDX,

        /** 起播来源列表（见 ChannelChangeSource） */
        IPTV_CHANNEL_CHANGE_SOURCE,

        /** 起播来源为分组时的分组名 */
        IPTV_CHANNEL_CHANGE_GROUP_NAME,

        /** 待回看的节目（EpgGuide 选定后待 PlayerActivity 消费） */
        IPTV_CHANNEL_PENDING_PLAYBACK_PROGRAMME,

        /** 订阅源线路可播放host列表 */
        IPTV_CHANNEL_LINE_PLAYABLE_HOST_LIST,

        /** 订阅源线路可播放地址列表 */
        IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST,

        /** 全局禁用的订阅源线路 URL */
        IPTV_CHANNEL_LINE_DISABLED_URL_LIST,

        /** 是否启用数字选台 */

        /** 换台列表首尾循环 **/
        IPTV_CHANNEL_CHANGE_LIST_LOOP,

        /** 换台跨分组切换 **/
        IPTV_CHANNEL_CHANGE_CROSS_GROUP,

        /** 换台时显示频道信息面板 **/
        IPTV_CHANNEL_CHANGE_SHOW_INFO_PANEL,

        /** 换台时黑屏 **/
        IPTV_CHANNEL_CHANGE_BLACK_SCREEN,

        /** ==================== Python 服务 ==================== */
        /** Python 服务列表 */
        PYTHON_SERVICE_LIST,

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

        /** ==================== 全屏滑动手势 ==================== */
        /** 全屏滑动 左区域上滑 */
        GESTURE_ZONE_LEFT_UP,

        /** 全屏滑动 左区域下滑 */
        GESTURE_ZONE_LEFT_DOWN,

        /** 全屏滑动 中间区域上滑 */
        GESTURE_ZONE_MIDDLE_UP,

        /** 全屏滑动 中间区域下滑 */
        GESTURE_ZONE_MIDDLE_DOWN,

        /** 全屏滑动 右区域上滑 */
        GESTURE_ZONE_RIGHT_UP,

        /** 全屏滑动 右区域下滑 */
        GESTURE_ZONE_RIGHT_DOWN,

        /** 旧版全屏滑动每区只有一个竖向操作，拆成上滑/下滑后仅用于迁移旧值 */
        GESTURE_ZONE_LEFT,
        GESTURE_ZONE_MIDDLE,
        GESTURE_ZONE_RIGHT,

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

        /** 显示回放标志 */
        UI_SHOW_REPLAY_BADGE,

        /** 显示频道预览 */
        UI_SHOW_CHANNEL_PREVIEW,

        /** 使用经典选台界面 */
        UI_USE_CLASSIC_PANEL_SCREEN,

        /** 节目单实时画面铺满整页（视频做背景） */
        UI_EPG_GUIDE_VIDEO_BACKGROUND,

        /** 界面密度缩放比例 */
        UI_DENSITY_SCALE_RATIO,

        /** 界面字体缩放比例 */
        UI_FONT_SCALE_RATIO,

        /** 屏幕方向 */
        UI_SCREEN_ORIENTATION,

        /** 播放器字幕样式 */
        UI_VIDEO_PLAYER_SUBTITLE,

        /** 时间显示模式 */
        UI_TIME_SHOW_MODE,

        /** 焦点优化 */
        UI_FOCUS_OPTIMIZE,

        /** 自动关闭界面延时 */

        /** 多屏同播方案列表 */
        UI_MULTI_VIEW_SCHEME_LIST,

        /** 频道预览并行抓帧数 */
        CHANNEL_PREVIEW_PARALLEL_COUNT,

        /** 列表懒渲染 */
        UI_LAZY_RENDER,

        /** 列表懒渲染并行数 */
        UI_LAZY_RENDER_PARALLEL_COUNT,

        /** 列表懒渲染间隔(ms) */
        UI_LAZY_RENDER_INTERVAL,

        /** 列表项动画 */
        UI_LIST_ANIMATION,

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

        /** GitHub 加速镜像（设置页与核心下载共用同一个 SP 键） */
        GITHUB_MIRROR,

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

        /** MPV 画面滤镜预设 */
        VIDEO_PLAYER_MPV_FILTER_PRESET,

        /** MPV 画面滤镜强度 */
        VIDEO_PLAYER_MPV_FILTER_STRENGTH,

        /** MPV 画面滤镜自定义表达式 */
        VIDEO_PLAYER_MPV_FILTER_CUSTOM,

        /** 播放器 自定义headers */
        VIDEO_PLAYER_HEADERS,

        /** 播放器 加载超时 */
        VIDEO_PLAYER_LOAD_TIMEOUT,

        /** WebView 加载超时 */
        WEBVIEW_LOAD_TIMEOUT,

        /** WebView 加载风格 */
        WEBVIEW_LOADING_STYLE,

        /** WebView 分辨率 */
        WEBVIEW_RESOLUTION,

        /** WebView UA */
        WEBVIEW_UA_PRESET,

        /** WebView 加载网页图片 */
        WEBVIEW_LOAD_IMAGE,

        /** WebView 图层加速 */
        WEBVIEW_LAYER_ACCEL,

        /** 播放器 缓存加载时间 */
        VIDEO_PLAYER_BUFFER_TIME,

        /** 播放器 停滞重试超时（0=关闭） */
        VIDEO_PLAYER_STALL_RETRY_TIMEOUT,

        /** 播放器 显示模式 */
        VIDEO_PLAYER_DISPLAY_MODE,

        /** 播放器 强制音频软解 */
        VIDEO_PLAYER_FORCE_SOFT_DECODE,

        /** 全局播放器 强制音频软解 */
        GLOBAL_VIDEO_PLAYER_FORCE_SOFT_DECODE,

        /** 全局播放器 Media3软解仅用于音频 */
        GLOBAL_VIDEO_PLAYER_MEDIA3_SOFT_DECODE_AUDIO_ONLY,

        /** 全局播放器实时超分 */
        GLOBAL_VIDEO_PLAYER_SUPER_RESOLUTION,

        /** 全局播放器实时超分模式 */
        GLOBAL_VIDEO_PLAYER_SUPER_RESOLUTION_MODE,

        /** 全局播放器实时插帧 */
        GLOBAL_VIDEO_PLAYER_FRAME_INTERPOLATION,

        /** 全局播放器实时插帧模式 */
        GLOBAL_VIDEO_PLAYER_FRAME_INTERPOLATION_MODE,

        /** 全局播放器实时插帧目标帧率 */
        GLOBAL_VIDEO_PLAYER_INTERPOLATION_TARGET_FPS,

        /** 全局播放器 AI 超分执行后端 */
        GLOBAL_VIDEO_PLAYER_AI_EXECUTION_BACKEND,

        /** 当前播放器实时超分 */
        VIDEO_PLAYER_SUPER_RESOLUTION,

        /** 当前播放器实时超分模式 */
        VIDEO_PLAYER_SUPER_RESOLUTION_MODE,

        /** 当前播放器实时插帧 */
        VIDEO_PLAYER_FRAME_INTERPOLATION,

        /** 当前播放器实时插帧模式 */
        VIDEO_PLAYER_FRAME_INTERPOLATION_MODE,

        /** 当前播放器实时插帧目标帧率 */
        VIDEO_PLAYER_INTERPOLATION_TARGET_FPS,

        /** 当前播放器 AI 超分执行后端 */
        VIDEO_PLAYER_AI_EXECUTION_BACKEND,

        /** 播放器 停止上一媒体项 */
        VIDEO_PLAYER_STOP_PREVIOUS_MEDIA_ITEM,

        /** 播放器 跳转方式 */
        VIDEO_PLAYER_SEEKTO_MODE,

        /** 播放器 播放控制界面以EPG时间轴代替进度条 */
        VIDEO_PLAYER_EPG_TIMELINE,

        /** 播放器 跳过同一VSync渲染多帧 */
        VIDEO_PLAYER_SKIP_MULTIPLE_FRAMES_ON_SAME_VSYNC,

        /** 播放器 匹配内容的帧率 */
        VIDEO_PLAYER_FIT_FRAME_RATE,

        /** 播放器 帧率适配回退刷新率 */
        VIDEO_PLAYER_FRAME_RATE_FALLBACK,

        /** 播放器 更好的加载检测 */
        VIDEO_PLAYER_APPLY_BETTER_DETECTION,

        /** 播放器 支持在链接中提取 Header 信息 */
        VIDEO_PLAYER_EXTRACT_HEADER_FROM_LINK,
        
        /** 播放器音量（百分比，独立于系统音量） */
        VIDEO_PLAYER_VOLUME,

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

        /** 播放器 Media3隧道解码 */
        VIDEO_PLAYER_MEDIA3_TUNNELED,

        /** 播放器 换面重建解码器：部分机型运行期换输出面会黑屏或播放失败 */
        VIDEO_PLAYER_SURFACE_RECREATE_COMPAT,

        /** 播放器 音频屏保：纯音频频道隐藏画面，改显主题背景 */
        VIDEO_PLAYER_AUDIO_SCREENSAVER,

        /** 播放器 AAC 优先：多音轨时优先选择 AAC */
        VIDEO_PLAYER_AAC_PREFER,

        /** 播放器 自定义DNS */
        VIDEO_PLAYER_DNS,

        /** 播放器 代理 */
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

        /** 播放器 ASR翻译MTranServer URL */
        VIDEO_PLAYER_ASR_TRANSLATION_MTRANSERVER_URL,

        /** 播放器 ASR翻译MTranServer Token */
        VIDEO_PLAYER_ASR_TRANSLATION_MTRANSERVER_TOKEN,

        /** 播放器 ASR翻译有道 应用ID */
        VIDEO_PLAYER_ASR_TRANSLATION_YOUDAO_APP_KEY,

        /** 播放器 ASR翻译有道 应用密钥 */
        VIDEO_PLAYER_ASR_TRANSLATION_YOUDAO_APP_SECRET,

        /** 播放器 ASR翻译微软 密钥 */
        VIDEO_PLAYER_ASR_TRANSLATION_MICROSOFT_KEY,

        /** 播放器 ASR翻译微软 区域 */
        VIDEO_PLAYER_ASR_TRANSLATION_MICROSOFT_REGION,

        /** 播放器 字幕翻译译文缩放比例（相对原文） */
        VIDEO_PLAYER_ASR_TRANSLATION_FONT_SCALE,

        /** 播放器 字幕翻译关闭原文（只显示译文） */
        VIDEO_PLAYER_ASR_TRANSLATION_HIDE_ORIGINAL,

        /** 播放器 字幕翻译译文颜色（0 = 跟随字幕颜色） */
        VIDEO_PLAYER_ASR_TRANSLATION_COLOR,

        /** 播放器 字幕翻译译文位置（below = 原文下方，above = 原文上方） */
        VIDEO_PLAYER_ASR_TRANSLATION_POSITION,

        /** 播放器 字幕翻译 LLM 端点 */
        VIDEO_PLAYER_ASR_TRANSLATION_LLM_ENDPOINT,

        /** 播放器 字幕翻译 LLM 协议（anthropic / openai_completion / openai_response） */
        VIDEO_PLAYER_ASR_TRANSLATION_LLM_PROTOCOL,

        /** 播放器 字幕翻译 LLM API Key */
        VIDEO_PLAYER_ASR_TRANSLATION_LLM_API_KEY,

        /** 播放器 字幕翻译 LLM 模型名 */
        VIDEO_PLAYER_ASR_TRANSLATION_LLM_MODEL,

        /** 播放器 字幕翻译 LLM User-Agent */
        VIDEO_PLAYER_ASR_TRANSLATION_LLM_UA,

        /** 播放器 字幕翻译 LLM 思考级别（off / low / medium / high） */
        VIDEO_PLAYER_ASR_TRANSLATION_LLM_THINKING,

        /** 播放器 ASR 模式 (OFF / RENDERER_ONLY / SOURCE_TAP_PREFERRED) */
        VIDEO_PLAYER_ASR_MODE,

        /** 播放器 ASR 领先字幕显示提前量（毫秒） */
        VIDEO_PLAYER_ASR_LEAD_TIME_MS,

        /** 播放器 ASR 非领先路径自动优先流式模型 */
        VIDEO_PLAYER_ASR_AUTO_STREAMING_FALLBACK,

        /** ASR 断句静音阈值（毫秒） */
        VIDEO_PLAYER_ASR_SILENCE_THRESHOLD_MS,
        VIDEO_PLAYER_ASR_VAD_TYPE,

        /** 播放器 ASR Gemini Live Translate API Key */
        VIDEO_PLAYER_ASR_GEMINI_API_KEY,

        /** 播放器 ASR Gemini Live Translate 端点 */
        VIDEO_PLAYER_ASR_GEMINI_ENDPOINT,

        /** 播放器 ASR 阿里云百炼 Qwen-Livetranslate API Key */
        VIDEO_PLAYER_ASR_ALIYUN_API_KEY,

        /** 播放器 ASR 阿里云百炼 Qwen-Livetranslate 端点（含 workspace） */
        VIDEO_PLAYER_ASR_ALIYUN_ENDPOINT,

        /** 播放器 ASR Soniox API Key */
        VIDEO_PLAYER_ASR_SONIOX_API_KEY,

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
    var appBootLaunch by SpState.boolean(KEY.APP_BOOT_LAUNCH.name, false)

    /** 开机静默启动后台服务（仅 HTTP 与本地服务，不显示界面） */
    var appBootSilentService by SpState.boolean(KEY.APP_BOOT_SILENT_SERVICE.name, false)

    /** 画中画启用 */
    var appPipEnable by SpState.boolean(KEY.APP_PIP_ENABLE.name, false)

    /** 后台播放启用（切后台后继续播放音频，与画中画互斥） */
    var appBackgroundPlayEnable by SpState.boolean(KEY.APP_BACKGROUND_PLAY_ENABLE.name, false)

    /** 投屏接收端启用（DLNA DMR，可被手机等投屏发送端发现并推送播放） */
    var castReceiverEnabled by SpState.boolean(KEY.CAST_RECEIVER_ENABLED.name, false)

    /** 投屏设备通告名（各接收协议共用；空 = 用机型名 Build.MODEL） */
    var castDeviceName by SpState.string(KEY.CAST_DEVICE_NAME.name, "")

    /** AI 助手（MCP）总开关 */
    var mcpEnable by SpState.boolean(KEY.MCP_ENABLE.name, false)

    /** AI 助手访问令牌（首次开启时生成，面板与设置页都能查看/重置） */
    var mcpToken by SpState.string(KEY.MCP_TOKEN.name, "")

    /** AI 助手权限级别：只读 / 播放控制 / 管理 */
    var mcpPermissionLevel by SpState.enumInt(
        KEY.MCP_PERMISSION_LEVEL.name,
        McpPermissionLevel.CONTROL,
        { it.value },
        { McpPermissionLevel.fromValue(it) },
    )

    /** AI 助手操作时在电视上提示（换台、切源、回看） */
    var mcpShowNotice by SpState.boolean(KEY.MCP_SHOW_NOTICE.name, true)

    /** 开启 MCP 时若还没有令牌则生成一个；令牌只由本方法维护，避免各处自行生成 */
    fun ensureMcpToken(): String = mcpToken.takeIf { it.isNotBlank() }
        ?: generateMcpToken().also { mcpToken = it }

    /** 重置令牌，返回新令牌 */
    fun resetMcpToken(): String = generateMcpToken().also { mcpToken = it }

    private fun generateMcpToken(): String {
        val bytes = ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }
        // java.util.Base64 要 API 26，minSdk 23 用 android.util
        return android.util.Base64.encodeToString(
            bytes,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
        )
    }

    /** AI 助手权限级别；级联：管理 ⊃ 播放控制 ⊃ 只读 */
    enum class McpPermissionLevel(val value: Int, val label: String) {
        READ_ONLY(0, "只读"),
        CONTROL(1, "播放控制"),
        ADMIN(2, "管理");

        companion object {
            fun fromValue(value: Int): McpPermissionLevel =
                entries.firstOrNull { it.value == value } ?: CONTROL
        }
    }

    /** 上一次最新版本 */
    var appLastLatestVersion by SpState.string(KEY.APP_LAST_LATEST_VERSION.name, "")

    /** 缓存写入外部存储 */
    var cachePathExternal by SpState.boolean(KEY.CACHE_PATH_EXTERNAL.name, false)

    /** 协议已同意 */
    var appAgreementAgreed by SpState.boolean(KEY.APP_AGREEMENT_AGREED.name, false)

    /** 起始界面 */
    var appStartupScreen by SpState.string(KEY.APP_STARTUP_SCREEN.name, Screens.Dashboard.name)

    /** 启用系统备份 */
    var appBackupEnable by SpState.boolean(KEY.APP_BACKUP_ENABLE.name, true)

    /** ==================== 调式 ==================== */
    /** 开发者模式 */
    var debugDeveloperMode by SpState.boolean(KEY.DEBUG_DEVELOPER_MODE.name, false)

    /** 显示fps */
    var debugShowFps by SpState.boolean(KEY.DEBUG_SHOW_FPS.name, false)

    /** 播放器详细信息 */
    var debugShowVideoPlayerMetadata by SpState.boolean(KEY.DEBUG_SHOW_VIDEO_PLAYER_METADATA.name, false)

    /** 显示布局网格 */
    var debugShowLayoutGrids by SpState.boolean(KEY.DEBUG_SHOW_LAYOUT_GRIDS.name, false)

    /** ==================== 订阅源 ==================== */
    /** 当前订阅源 */
    var iptvSourceCurrentIdx by SpState.int(KEY.IPTV_SOURCE_CURRENT_IDX.name, 0)

    /** 当前订阅源 */
    var iptvSourceCurrent: IptvSource
        get() {
            val list = iptvSourceList
            val idx = iptvSourceCurrentIdx
            if (idx !in list.indices) {
                // idx 异常（-1/越界）时回退第 0 个源，避免返回 EMPTY：
                // EMPTY 源没有缓存，播放器会把 SP 小列表当成完整频道目录（语音换台换源/报未找到的来源）
                warnInvalidSourceIdx(idx, list.size)
                return list.firstOrNull() ?: IptvSource.EMPTY
            }
            return list[idx]
        }
        set(value) {
            iptvSourceCurrentIdx = iptvSourceList.indexOf(value)
        }

    // 订阅源列表以 JSON 字符串存在 SP 里。频道卡每次重组都会读「当前源」判断是否关闭预览，
    // 若每次都反序列化整份列表，滚动/焦点动画期间会产生大量无谓的 JSON 解析。
    @Volatile
    private var iptvSourceListCachedRaw: String? = null

    @Volatile
    private var iptvSourceListCached: IptvSourceList? = null

    private val iptvSourceListDefaultJson: String by lazy {
        Globals.json.encodeToString(Constants.IPTV_SOURCE_LIST)
    }

    /** 订阅源列表 */
    var iptvSourceList: IptvSourceList
        get() {
            val raw = SP.getString(KEY.IPTV_SOURCE_LIST.name, iptvSourceListDefaultJson)
            val cached = iptvSourceListCached
            if (cached != null && raw == iptvSourceListCachedRaw) return cached
            val parsed = Globals.json.decodeFromString<IptvSourceList>(raw)
            iptvSourceListCached = parsed
            iptvSourceListCachedRaw = raw
            return parsed
        }
        set(value) {
            // 按身份(name+url)在新列表中找回当前源；找不到保留原索引(收敛到合法范围)，绝不写入 -1
            iptvSourceCurrentIdx = value.resolveCurrentSourceIdx(iptvSourceCurrent, iptvSourceCurrentIdx)
            SP.putString(KEY.IPTV_SOURCE_LIST.name, Globals.json.encodeToString(value))
        }

    /** 订阅源缓存时间（毫秒） */
    var iptvSourceCacheTime by SpState.long(KEY.IPTV_SOURCE_CACHE_TIME.name, Constants.IPTV_SOURCE_CACHE_TIME)

    /** 订阅源分组隐藏列表 */
    var iptvChannelGroupHiddenList by SpState.stringSet(KEY.IPTV_CHANNEL_GROUP_HIDDEN_LIST.name, emptySet())

    var iptvChannelHiddenList by SpState.stringSet(KEY.IPTV_CHANNEL_HIDDEN_LIST.name, emptySet())

    /** 订阅源分组加密 */
    var iptvChannelGroupEncrypted by SpState.boolean(KEY.IPTV_CHANNEL_GROUP_ENCRYPTED.name, false)

    /** 订阅源分组级参数 */
    var iptvChannelGroupConfigEnable by SpState.boolean(KEY.IPTV_CHANNEL_GROUP_CONFIG_ENABLE.name, true)

    /** 网页源 */
    var iptvHybridMode by SpState.enumInt(
        KEY.IPTV_HYBRID_MODE.name,
        IptvHybridMode.IPTV_FIRST,
        { it.value },
        { IptvHybridMode.fromValue(it) }
    )

    /** 网页源央视频Cookie */
    var iptvHybridYangshipinCookie by SpState.string(KEY.IPTV_HYBRID_YANGSHIPIN_COOKIE.name, Constants.HYBRID_YANGSHIPIN_COOKIE)

    /** 相似频道合并 */
    var iptvSimilarChannelMerge by SpState.boolean(KEY.IPTV_SIMILAR_CHANNEL_MERGE.name, true)

    /** 频道图标提供 */
    var iptvChannelLogoProvider by SpState.string(KEY.IPTV_CHANNEL_LOGO_PROVIDER.name, Constants.CHANNEL_LOGO_PROVIDER)

    /**
     * 频道名映射表（JSON 字符串）。
     * 默认值为 R.raw.channel_name_alias 的内容；为空时 ChannelAlias 回退到 R.raw。
     * 可通过网页面板编辑并参与云同步。
     */
    var iptvChannelNameAlias by SpState.string(
        KEY.IPTV_CHANNEL_NAME_ALIAS.name,
        runCatching {
            Globals.resources.openRawResource(com.github.mytv.core.data.R.raw.channel_name_alias).bufferedReader()
                .use { it.readText() }
        }.getOrDefault(""),
    )

    /** 频道图标覆盖 */
    var iptvChannelLogoOverride by SpState.boolean(KEY.IPTV_CHANNEL_LOGO_OVERRIDE.name, true)

    /**
     * 解析频道台标 URL：模板替换 + 追加 10 天周期参数。
     * 周期参数使 Coil 磁盘缓存的 key 每 10 天自动变化，避免服务器图片更新后本地缓存永不过期。
     * 地址非法时返回 null，见 [loadableChannelLogo]。
     */
    fun resolveChannelLogoUrl(standardName: String): String? {
        val url = iptvChannelLogoProvider
            .replace("{name}", standardName)
            .replace("{name|lowercase}", standardName.lowercase())
            .replace("{name|uppercase}", standardName.uppercase())
        val epoch10d = System.currentTimeMillis() / (10L * 24 * 60 * 60 * 1000)
        val sep = if ('?' in url) '&' else '?'
        return loadableChannelLogo("$url${sep}_t=$epoch10d")
    }

    /**
     * 过滤可加载的台标地址。台标来源（用户填写的提供者、订阅源 tvg-logo、EPG icon）都不做校验，
     * 地址填错（缺 scheme、写成包名/资源路径等）时 Coil 会退化成按本地文件或
     * android.resource:// 解析资源，进而抛出 Resources.NotFoundException 让应用直接崩溃。
     * 这里只放行 Coil 真正按网络/文件/内容加载的 scheme，其余返回 null 让界面回落占位图。
     */
    fun loadableChannelLogo(url: String?): String? {
        val logo = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return logo.takeIf {
            it.startsWith("http://", true) || it.startsWith("https://", true) ||
                it.startsWith("file://", true) || it.startsWith("content://", true) ||
                it.startsWith("data:", true)
        }
    }

    /** PLTV转换至TVOD */
    var iptvPLTVToTVOD by SpState.boolean(KEY.IPTV_PLTV_TO_TVOD.name, true)

    /** 是否启用订阅源频道收藏 */
    var iptvChannelFavoriteEnable by SpState.boolean(KEY.IPTV_CHANNEL_FAVORITE_ENABLE.name, true)

    /** 是否启用订阅源频道最近观看 */
    var iptvChannelHistoryEnable by SpState.boolean(KEY.IPTV_CHANNEL_HISTORY_ENABLE.name, true)

    /** 显示订阅源频道收藏列表 */
    var iptvChannelFavoriteListVisible by SpState.boolean(KEY.IPTV_CHANNEL_FAVORITE_LIST_VISIBLE.name, false)

    /** 显示订阅源频道最近观看列表 */
    var iptvChannelHistoryListVisible by SpState.boolean(KEY.IPTV_CHANNEL_HISTORY_LIST_VISIBLE.name, false)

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

    /** 融合频道列表（单独存储，不写进任何订阅源） */
    var iptvChannelFusionList: ChannelFusionList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.IPTV_CHANNEL_FUSION_LIST.name,
                Globals.json.encodeToString(ChannelFusionList())
            )
        )
        set(value) = SP.putString(
            KEY.IPTV_CHANNEL_FUSION_LIST.name,
            Globals.json.encodeToString(value)
        )

    /** 频道历史记录 */
    var iptvChannelHistoryList: ChannelList
        get() {
            val historyList = Globals.json.decodeFromString<ChannelList>(
                SP.getString(
                    KEY.IPTV_CHANNEL_HISTORY_LIST.name,
                    Globals.json.encodeToString(ChannelList())
                )
            )
            return ChannelList(historyList.distinctBy { it.hash })
        }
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

    /** 起播来源列表：换台时按这个列表走，不再按台名猜测（同台可同时在收藏和分组里） */
    var iptvChannelChangeSource: ChannelChangeSource
        get() = ChannelChangeSource.entries.getOrElse(
            SP.getInt(KEY.IPTV_CHANNEL_CHANGE_SOURCE.name, 0)
        ) { ChannelChangeSource.Auto }
        set(value) = SP.putInt(KEY.IPTV_CHANNEL_CHANGE_SOURCE.name, value.ordinal)

    /** 起播来源为分组时的分组名 */
    var iptvChannelChangeGroupName: String
        get() = SP.getString(KEY.IPTV_CHANNEL_CHANGE_GROUP_NAME.name, "")
        set(value) = SP.putString(KEY.IPTV_CHANNEL_CHANGE_GROUP_NAME.name, value)

    fun setChannelChangeScope(source: ChannelChangeSource, groupName: String = "") {
        iptvChannelChangeSource = source
        iptvChannelChangeGroupName = groupName
    }

    /** 待回看节目。EpgGuideActivity 写入，PlayerActivity/MainContent 消费后清空。 */
    var iptvChannelPendingPlaybackProgramme: EpgProgramme?
        get() = SP.getString(KEY.IPTV_CHANNEL_PENDING_PLAYBACK_PROGRAMME.name, "")
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { Globals.json.decodeFromString<EpgProgramme>(it) }.getOrNull() }
        set(value) = SP.putString(
            KEY.IPTV_CHANNEL_PENDING_PLAYBACK_PROGRAMME.name,
            value?.let { Globals.json.encodeToString(it) } ?: "",
        )

    /** 订阅源线路可播放host列表 */
    var iptvChannelLinePlayableHostList by SpState.stringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_HOST_LIST.name, emptySet())

    /** 订阅源线路可播放地址列表 */
    // IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST,
    var iptvChannelLinePlayableUrlList by SpState.stringSet(KEY.IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST.name, emptySet())

    /** 全局禁用的订阅源线路 URL */
    var iptvChannelLineDisabledUrlList by SpState.stringSet(KEY.IPTV_CHANNEL_LINE_DISABLED_URL_LIST.name, emptySet())

    /** 换台列表首尾循环 **/
    var iptvChannelChangeListLoop by SpState.boolean(KEY.IPTV_CHANNEL_CHANGE_LIST_LOOP.name, true)

    /** 换台跨分组切换 **/
    var iptvChannelChangeCrossGroup by SpState.boolean(KEY.IPTV_CHANNEL_CHANGE_CROSS_GROUP.name, true)

    /** 换台时显示频道信息面板 **/
    var iptvChannelChangeShowInfoPanel by SpState.boolean(KEY.IPTV_CHANNEL_CHANGE_SHOW_INFO_PANEL.name, true)

    /** 换台时黑屏：换台后到新画面就绪前用黑屏盖住上一频道的残留画面 **/
    var iptvChannelChangeBlackScreen by SpState.boolean(KEY.IPTV_CHANNEL_CHANGE_BLACK_SCREEN.name, false)

    /** ==================== 节目单 ==================== */
    /** 启用节目单 */
    var epgEnable by SpState.boolean(KEY.EPG_ENABLE.name, true)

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
    var epgRefreshTimeThreshold by SpState.int(KEY.EPG_REFRESH_TIME_THRESHOLD.name, Constants.EPG_REFRESH_TIME_THRESHOLD)

    /** 节目单跟随订阅源 */
    var epgSourceFollowIptv by SpState.boolean(KEY.EPG_SOURCE_FOLLOW_IPTV.name, false)

    /** 节目单加载全部 */
    var epgSourceLoadAll by SpState.boolean(KEY.EPG_SOURCE_LOAD_ALL.name, false)

    var alwaysShowEPGInClassicChannelScreen by SpState.boolean(KEY.ALWAYS_SHOW_EPG_IN_CLASSIC_CHANNEL_SCREEN.name, false)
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
    var uiShowEpgProgrammeProgress by SpState.boolean(KEY.UI_SHOW_EPG_PROGRAMME_PROGRESS.name, true)

    /** 显示常驻节目进度 */
    var uiShowEpgProgrammePermanentProgress by SpState.boolean(KEY.UI_SHOW_EPG_PROGRAMME_PERMANENT_PROGRESS.name, false)

    /** 显示台标 */
    var uiShowChannelLogo by SpState.boolean(KEY.UI_SHOW_CHANNEL_LOGO.name, true)

    /** 显示回放标志 */
    var uiShowReplayBadge by SpState.boolean(KEY.UI_SHOW_REPLAY_BADGE.name, true)

    /** 显示频道预览 */
    var uiShowChannelPreview by SpState.boolean(KEY.UI_SHOW_CHANNEL_PREVIEW.name, true)

    /** 频道预览并行抓帧数 */
    var channelPreviewParallelCount by SpState.int(KEY.CHANNEL_PREVIEW_PARALLEL_COUNT.name, 1)

    /** 列表懒渲染 */
    var uiLazyRender by SpState.boolean(KEY.UI_LAZY_RENDER.name, false)

    /** 列表懒渲染并行数 */
    var uiLazyRenderParallelCount by SpState.int(KEY.UI_LAZY_RENDER_PARALLEL_COUNT.name, 1)

    /** 列表懒渲染间隔(ms) */
    var uiLazyRenderInterval by SpState.long(KEY.UI_LAZY_RENDER_INTERVAL.name, -1L)

    /** 列表项动画 */
    var uiListAnimation by SpState.boolean(KEY.UI_LIST_ANIMATION.name, true)

    /** 使用经典选台界面 */
    var uiUseClassicPanelScreen by SpState.boolean(KEY.UI_USE_CLASSIC_PANEL_SCREEN.name, true)

    /** 节目单实时画面：false = 大预览窗，true = 视频做背景 */
    var uiEpgGuideVideoBackground by SpState.boolean(KEY.UI_EPG_GUIDE_VIDEO_BACKGROUND.name, false)

    /** 经典选台界面显示订阅源列表 */
    var uiClassicShowSourceList by SpState.boolean(KEY.UI_CLASSIC_SHOW_SOURCE_LIST.name, true)

    /** 经典选台界面显示全部频道 */
    var uiClassicShowAllChannels by SpState.boolean(KEY.UI_CLASSIC_SHOW_ALL_CHANNELS.name, false)

    /** 经典选台界面显示频道信息 */
    var uiClassicShowChannelInfo by SpState.boolean(KEY.UI_CLASSIC_SHOW_CHANNEL_INFO.name, false)

    /** 经典选台界面单独显示频道号 */
    var uiClassicShowChannelNo by SpState.boolean(KEY.UI_CLASSIC_SHOW_CHANNEL_NO.name, false)

    /** 界面密度缩放比例 */
    var uiDensityScaleRatio by SpState.float(KEY.UI_DENSITY_SCALE_RATIO.name, 0f)

    /** 界面字体缩放比例 */
    var uiFontScaleRatio by SpState.float(KEY.UI_FONT_SCALE_RATIO.name, 1f)

    /** 屏幕方向 */
    var uiScreenOrientation by SpState.enumInt(
        KEY.UI_SCREEN_ORIENTATION.name,
        UiScreenOrientation.AUTO,
        { it.value },
        { UiScreenOrientation.fromValue(it) },
    )

    /** 播放器字幕样式 */
    var uiVideoPlayerSubtitle: VideoPlayerSubtitleStyle
        get() = Globals.json.decodeFromString(
                SP.getString(
                    KEY.UI_VIDEO_PLAYER_SUBTITLE.name,
                    Globals.json.encodeToString(VideoPlayerSubtitleStyle())
                )
            )
        set(value) {
            SP.putString(
                KEY.UI_VIDEO_PLAYER_SUBTITLE.name,
                Globals.json.encodeToString(value)
            )
            // 字幕样式只在整个对象上比较，没有 SpState 委托；播放器（VLC 的 freetype 选项）
            // 需要知道它变了才能重新起播，这里补一次变更通知
            SpStateRegistry.notifyChanged(KEY.UI_VIDEO_PLAYER_SUBTITLE.name)
        }
        
    /** 时间显示模式 */
    var uiTimeShowMode by SpState.enumInt(
        KEY.UI_TIME_SHOW_MODE.name,
        UiTimeShowMode.EVERY_HOUR,
        { it.value },
        { UiTimeShowMode.fromValue(it) }
    )

    /** 焦点优化 */
    var uiFocusOptimize by SpState.boolean(KEY.UI_FOCUS_OPTIMIZE.name, true)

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
    var keyDownEventUp by SpState.enumInt(
        KEY.KEYDOWN_EVENT_UP.name,
        KeyDownAction.ChangeCurrentChannelToPrev,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 按键行为下键 */
    var keyDownEventDown by SpState.enumInt(
        KEY.KEYDOWN_EVENT_DOWN.name,
        KeyDownAction.ChangeCurrentChannelToNext,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 按键行为左键 */
    var keyDownEventLeft by SpState.enumInt(
        KEY.KEYDOWN_EVENT_LEFT.name,
        KeyDownAction.ChangeCurrentChannelLineIdxToPrev,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 按键行为右键 */
    var keyDownEventRight by SpState.enumInt(
        KEY.KEYDOWN_EVENT_RIGHT.name,
        KeyDownAction.ChangeCurrentChannelLineIdxToNext,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 按键行为选择键 */
    var keyDownEventSelect by SpState.enumInt(
        KEY.KEYDOWN_EVENT_SELECT.name,
        KeyDownAction.ToChannelScreen,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 按键行为长按上键 */
    var keyDownEventLongUp by SpState.enumInt(
        KEY.KEYDOWN_EVENT_LONG_UP.name,
        KeyDownAction.ToIptvSourceScreen,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 按键行为长按下键 */
    var keyDownEventLongDown by SpState.enumInt(
        KEY.KEYDOWN_EVENT_LONG_DOWN.name,
        KeyDownAction.ToVideoPlayerControllerScreen,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 按键行为长按左键 */
    var keyDownEventLongLeft by SpState.enumInt(
        KEY.KEYDOWN_EVENT_LONG_LEFT.name,
        KeyDownAction.ToEpgScreen,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 按键行为长按右键 */
    var keyDownEventLongRight by SpState.enumInt(
        KEY.KEYDOWN_EVENT_LONG_RIGHT.name,
        KeyDownAction.ToChannelLineScreen,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 按键行为长按选择键 */
    var keyDownEventLongSelect by SpState.enumInt(
        KEY.KEYDOWN_EVENT_LONG_SELECT.name,
        KeyDownAction.ToQuickOpScreen,
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** ==================== 全屏滑动手势 ==================== */
    /** 全屏滑动 左区域上滑 */
    var gestureZoneLeftUp by SpState.enumInt(
        KEY.GESTURE_ZONE_LEFT_UP.name,
        legacyGestureZoneAction(KEY.GESTURE_ZONE_LEFT, true, KeyDownAction.BrightnessUp),
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 全屏滑动 左区域下滑 */
    var gestureZoneLeftDown by SpState.enumInt(
        KEY.GESTURE_ZONE_LEFT_DOWN.name,
        legacyGestureZoneAction(KEY.GESTURE_ZONE_LEFT, false, KeyDownAction.BrightnessDown),
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 全屏滑动 中间区域上滑 */
    var gestureZoneMiddleUp by SpState.enumInt(
        KEY.GESTURE_ZONE_MIDDLE_UP.name,
        legacyGestureZoneAction(KEY.GESTURE_ZONE_MIDDLE, true, KeyDownAction.ChangeCurrentChannelToNext),
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 全屏滑动 中间区域下滑 */
    var gestureZoneMiddleDown by SpState.enumInt(
        KEY.GESTURE_ZONE_MIDDLE_DOWN.name,
        legacyGestureZoneAction(KEY.GESTURE_ZONE_MIDDLE, false, KeyDownAction.ChangeCurrentChannelToPrev),
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 全屏滑动 右区域上滑 */
    var gestureZoneRightUp by SpState.enumInt(
        KEY.GESTURE_ZONE_RIGHT_UP.name,
        legacyGestureZoneAction(KEY.GESTURE_ZONE_RIGHT, true, KeyDownAction.VolumeUp),
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** 全屏滑动 右区域下滑 */
    var gestureZoneRightDown by SpState.enumInt(
        KEY.GESTURE_ZONE_RIGHT_DOWN.name,
        legacyGestureZoneAction(KEY.GESTURE_ZONE_RIGHT, false, KeyDownAction.VolumeDown),
        { it.value },
        { KeyDownAction.fromValue(it) }
    )

    /** ==================== 更新 ==================== */
    /** 更新强提醒 */
    var updateForceRemind by SpState.boolean(KEY.UPDATE_FORCE_REMIND.name, false)

    /** 更新通道 */
    var updateChannel by SpState.string(KEY.UPDATE_CHANNEL.name, "stable")

    /**
     * GitHub 加速镜像。存的是 [com.github.mytv.core.data.network.GithubMirror] 的枚举名，
     * 核心模块按同一个 SP 键读取，所以这里只保存字符串。
     */
    var githubMirror by SpState.string(KEY.GITHUB_MIRROR.name, GithubMirror.AUTO.name)

    /** ==================== 播放器 ==================== */
    /** 播放器 内核 */
    var videoPlayerCore by SpState.enumInt(
        KEY.VIDEO_PLAYER_CORE.name,
        VideoPlayerCore.MEDIA3,
        { it.value },
        { VideoPlayerCore.fromValue(it) }
    )

    var globalVideoPlayerCore by SpState.enumInt(
        KEY.GLOBAL_VIDEO_PLAYER_CORE.name,
        VideoPlayerCore.MEDIA3,
        { it.value },
        { VideoPlayerCore.fromValue(it) }
    )

    /** WebView 内核 */
    var webViewCore by SpState.enumInt(
        KEY.WEBVIEW_CORE.name,
        WebViewCore.SYSTEM,
        { it.value },
        { WebViewCore.fromValue(it) }
    )

    /** 替换系统WebView 内核 */
    var replaceSystemWebView by SpState.boolean(KEY.REPLACE_SYSTEM_WEBVIEW.name, false)

    /** 播放器 渲染方式 */
    var videoPlayerRenderMode by SpState.enumInt(
        KEY.VIDEO_PLAYER_RENDER_MODE.name,
        VideoPlayerRenderMode.SURFACE_VIEW,
        { it.value },
        { VideoPlayerRenderMode.fromValue(it) }
    )

    /** 播放器 RTSP 传输方式 */
    var videoPlayerRtspTransport by SpState.enumInt(
        KEY.VIDEO_PLAYER_RTSP_TRANSPORT.name,
        RtspTransport.TCP,
        { it.value },
        { RtspTransport.fromValue(it) }
    )

    /** 播放器 自定义ua */
    var videoPlayerUserAgent by SpState.string(KEY.VIDEO_PLAYER_USER_AGENT.name, Constants.VIDEO_PLAYER_USER_AGENT)

    /** MPV 画面滤镜预设（仅 MPV 内核生效） */
    var videoPlayerMpvFilterPreset by SpState.enumInt(
        KEY.VIDEO_PLAYER_MPV_FILTER_PRESET.name,
        MpvFilterPreset.OFF,
        { it.value },
        { MpvFilterPreset.fromValue(it) }
    )

    /** MPV 画面滤镜强度 */
    var videoPlayerMpvFilterStrength by SpState.enumInt(
        KEY.VIDEO_PLAYER_MPV_FILTER_STRENGTH.name,
        MpvFilterStrength.LOW,
        { it.value },
        { MpvFilterStrength.fromValue(it) }
    )

    /** MPV 画面滤镜自定义表达式（预设为「自定义」时使用） */
    var videoPlayerMpvFilterCustom by SpState.string(KEY.VIDEO_PLAYER_MPV_FILTER_CUSTOM.name, "")

    /** 播放器 自定义headers */
    var videoPlayerHeaders by SpState.string(KEY.VIDEO_PLAYER_HEADERS.name, "")

    /** 播放器 加载超时 */
    var videoPlayerLoadTimeout by SpState.long(KEY.VIDEO_PLAYER_LOAD_TIMEOUT.name, Constants.VIDEO_PLAYER_LOAD_TIMEOUT)

    /** WebView 加载超时 */
    var webViewLoadTimeout by SpState.long(KEY.WEBVIEW_LOAD_TIMEOUT.name, Constants.WEBVIEW_LOAD_TIMEOUT)

    /** WebView 加载风格 */
    var webViewLoadingStyle by SpState.int(KEY.WEBVIEW_LOADING_STYLE.name, 0)

    /** WebView 分辨率 */
    var webViewResolution by SpState.int(KEY.WEBVIEW_RESOLUTION.name, 0)

    /** WebView UA */
    var webViewUaPreset by SpState.int(KEY.WEBVIEW_UA_PRESET.name, 0)

    /** WebView 加载网页图片 */
    var webViewLoadImage by SpState.boolean(KEY.WEBVIEW_LOAD_IMAGE.name, true)

    /** WebView 图层加速 */
    var webViewLayerAccel by SpState.int(KEY.WEBVIEW_LAYER_ACCEL.name, 0)

    /** 播放器 缓存加载时间 */
    var videoPlayerBufferTime by SpState.long(KEY.VIDEO_PLAYER_BUFFER_TIME.name, Constants.VIDEO_PLAYER_BUFFER_TIME)

    /** 播放器 停滞重试超时（0=关闭）：播放位置连续不变达到该时长时触发同线路重试 */
    var videoPlayerStallRetryTimeout by SpState.long(KEY.VIDEO_PLAYER_STALL_RETRY_TIMEOUT.name, Constants.VIDEO_PLAYER_STALL_RETRY_TIMEOUT)

    /** 播放器 显示模式 */
    var videoPlayerDisplayMode by SpState.enumInt(
        KEY.VIDEO_PLAYER_DISPLAY_MODE.name,
        VideoPlayerDisplayMode.SIXTEEN_NINE,
        { it.value },
        { VideoPlayerDisplayMode.fromValue(it) }
    )

    /** 播放器 强制音频软解 */
    var videoPlayerForceSoftDecode by SpState.boolean(KEY.VIDEO_PLAYER_FORCE_SOFT_DECODE.name, false)

    var globalVideoPlayerForceSoftDecode by SpState.boolean(KEY.GLOBAL_VIDEO_PLAYER_FORCE_SOFT_DECODE.name, false)

    /** 全局播放器 Media3软解仅用于音频 */
    var globalVideoPlayerMedia3SoftDecodeAudioOnly by SpState.boolean(KEY.GLOBAL_VIDEO_PLAYER_MEDIA3_SOFT_DECODE_AUDIO_ONLY.name, false)

    /** 播放器 Media3隧道解码（依赖设备解码器支持，部分设备可能花屏或无声） */
    var videoPlayerMedia3Tunneled by SpState.boolean(KEY.VIDEO_PLAYER_MEDIA3_TUNNELED.name, false)

    /**
     * 播放器 换面重建解码器：Surface 变化时释放并重建视频解码器。
     * 出厂默认值按设备解码器判定，见 [com.github.mytv.android.ui.screensold.videoplayer.player.deviceDefaultsToSurfaceRecreateCompat]。
     */
    var videoPlayerSurfaceRecreateCompat by SpState.boolean(
        KEY.VIDEO_PLAYER_SURFACE_RECREATE_COMPAT.name,
        deviceDefaultsToSurfaceRecreateCompat,
    )

    /** 播放器 音频屏保：纯音频频道（无视频轨）隐藏画面，改显当前主题背景 */
    var videoPlayerAudioScreensaver by SpState.boolean(KEY.VIDEO_PLAYER_AUDIO_SCREENSAVER.name, false)

    /** 播放器 AAC 优先：多音轨时优先选择 AAC（用户手动选过音轨的频道仍以记忆为准） */
    var videoPlayerAacPrefer by SpState.boolean(KEY.VIDEO_PLAYER_AAC_PREFER.name, false)

    /** 旧版全局播放器实时超分开关，仅用于迁移和兼容旧面板。 */
    private var legacyGlobalVideoPlayerSuperResolution by SpState.boolean(
        KEY.GLOBAL_VIDEO_PLAYER_SUPER_RESOLUTION.name,
        false,
    )

    /** 旧版全局播放器实时插帧开关，仅用于迁移和兼容旧面板。 */
    private var legacyGlobalVideoPlayerFrameInterpolation by SpState.boolean(
        KEY.GLOBAL_VIDEO_PLAYER_FRAME_INTERPOLATION.name,
        false,
    )

    /** 全局播放器实时超分模式。 */
    private var globalVideoPlayerSuperResolutionModeState by SpState.enumInt(
        KEY.GLOBAL_VIDEO_PLAYER_SUPER_RESOLUTION_MODE.name,
        if (legacyGlobalVideoPlayerSuperResolution) {
            VideoPlayerSuperResolutionMode.GPU_FSR
        } else {
            VideoPlayerSuperResolutionMode.OFF
        },
        { it.value },
        { VideoPlayerSuperResolutionMode.fromValue(it) },
    )

    private fun VideoPlayerSuperResolutionMode.normalizedForPlayback(): VideoPlayerSuperResolutionMode =
        if (isLegacy) VideoPlayerSuperResolutionMode.OFF else this

    private fun VideoPlayerFrameInterpolationMode.normalizedForPlayback(): VideoPlayerFrameInterpolationMode =
        if (isLegacy) VideoPlayerFrameInterpolationMode.OFF else this

    var globalVideoPlayerSuperResolutionMode: VideoPlayerSuperResolutionMode
        get() = globalVideoPlayerSuperResolutionModeState
        set(value) {
            val normalized = value.normalizedForPlayback()
            globalVideoPlayerSuperResolutionModeState = normalized
            legacyGlobalVideoPlayerSuperResolution = normalized.isRuntimeSupported
        }

    /** 全局播放器实时插帧模式。 */
    private var globalVideoPlayerFrameInterpolationModeState by SpState.enumInt(
        KEY.GLOBAL_VIDEO_PLAYER_FRAME_INTERPOLATION_MODE.name,
        if (legacyGlobalVideoPlayerFrameInterpolation) {
            VideoPlayerFrameInterpolationMode.GPU_BLEND
        } else {
            VideoPlayerFrameInterpolationMode.OFF
        },
        { it.value },
        { VideoPlayerFrameInterpolationMode.fromValue(it) },
    )

    var globalVideoPlayerFrameInterpolationMode: VideoPlayerFrameInterpolationMode
        get() = globalVideoPlayerFrameInterpolationModeState
        set(value) {
            val normalized = value.normalizedForPlayback()
            globalVideoPlayerFrameInterpolationModeState = normalized
            legacyGlobalVideoPlayerFrameInterpolation = normalized.isRuntimeSupported
        }

    /** 全局播放器实时插帧目标帧率。AUTO 跟随解码帧间隔。 */
    private var globalVideoPlayerInterpolationTargetFpsState by SpState.enumInt(
        KEY.GLOBAL_VIDEO_PLAYER_INTERPOLATION_TARGET_FPS.name,
        VideoPlayerInterpolationTargetFps.AUTO,
        { it.value },
        { VideoPlayerInterpolationTargetFps.fromValue(it) },
    )

    var globalVideoPlayerInterpolationTargetFps: VideoPlayerInterpolationTargetFps
        get() = globalVideoPlayerInterpolationTargetFpsState
        set(value) {
            globalVideoPlayerInterpolationTargetFpsState = value
        }

    /** 全局播放器 AI 超分执行后端。 */
    private var globalVideoPlayerAiExecutionBackendState by SpState.enumInt(
        KEY.GLOBAL_VIDEO_PLAYER_AI_EXECUTION_BACKEND.name,
        VideoPlayerAiExecutionBackend.AUTO,
        { it.value },
        { VideoPlayerAiExecutionBackend.fromValue(it) },
    )

    var globalVideoPlayerAiExecutionBackend: VideoPlayerAiExecutionBackend
        get() = globalVideoPlayerAiExecutionBackendState
        set(value) {
            globalVideoPlayerAiExecutionBackendState = value
        }

    /** 全局播放器实时超分开关兼容属性。 */
    var globalVideoPlayerSuperResolution: Boolean
        get() = globalVideoPlayerSuperResolutionMode.isRuntimeSupported
        set(value) {
            globalVideoPlayerSuperResolutionMode = if (value) {
                VideoPlayerSuperResolutionMode.GPU_FSR
            } else {
                VideoPlayerSuperResolutionMode.OFF
            }
        }

    /** 全局播放器实时插帧开关兼容属性。 */
    var globalVideoPlayerFrameInterpolation: Boolean
        get() = globalVideoPlayerFrameInterpolationMode.isRuntimeSupported
        set(value) {
            globalVideoPlayerFrameInterpolationMode = if (value) {
                VideoPlayerFrameInterpolationMode.GPU_BLEND
            } else {
                VideoPlayerFrameInterpolationMode.OFF
            }
        }

    /** 当前播放器实时超分模式。换台时由全局设置初始化。 */
    private var videoPlayerSuperResolutionModeState by SpState.enumInt(
        KEY.VIDEO_PLAYER_SUPER_RESOLUTION_MODE.name,
        VideoPlayerSuperResolutionMode.OFF,
        { it.value },
        { VideoPlayerSuperResolutionMode.fromValue(it) },
    )

    var videoPlayerSuperResolutionMode: VideoPlayerSuperResolutionMode
        get() = videoPlayerSuperResolutionModeState
        set(value) {
            videoPlayerSuperResolutionModeState = value.normalizedForPlayback()
        }

    /** 当前播放器实时插帧模式。换台时由全局设置初始化。 */
    private var videoPlayerFrameInterpolationModeState by SpState.enumInt(
        KEY.VIDEO_PLAYER_FRAME_INTERPOLATION_MODE.name,
        VideoPlayerFrameInterpolationMode.OFF,
        { it.value },
        { VideoPlayerFrameInterpolationMode.fromValue(it) },
    )

    var videoPlayerFrameInterpolationMode: VideoPlayerFrameInterpolationMode
        get() = videoPlayerFrameInterpolationModeState
        set(value) {
            videoPlayerFrameInterpolationModeState = value.normalizedForPlayback()
        }

    /** 当前播放器实时插帧目标帧率。换台时由全局设置初始化。 */
    private var videoPlayerInterpolationTargetFpsState by SpState.enumInt(
        KEY.VIDEO_PLAYER_INTERPOLATION_TARGET_FPS.name,
        VideoPlayerInterpolationTargetFps.AUTO,
        { it.value },
        { VideoPlayerInterpolationTargetFps.fromValue(it) },
    )

    var videoPlayerInterpolationTargetFps: VideoPlayerInterpolationTargetFps
        get() = videoPlayerInterpolationTargetFpsState
        set(value) {
            videoPlayerInterpolationTargetFpsState = value
        }

    /** 当前播放器 AI 超分执行后端。换台时由全局设置初始化。 */
    private var videoPlayerAiExecutionBackendState by SpState.enumInt(
        KEY.VIDEO_PLAYER_AI_EXECUTION_BACKEND.name,
        VideoPlayerAiExecutionBackend.AUTO,
        { it.value },
        { VideoPlayerAiExecutionBackend.fromValue(it) },
    )

    var videoPlayerAiExecutionBackend: VideoPlayerAiExecutionBackend
        get() = videoPlayerAiExecutionBackendState
        set(value) {
            videoPlayerAiExecutionBackendState = value
        }

    /** 当前播放器实时超分开关兼容属性。 */
    var videoPlayerSuperResolution: Boolean
        get() = videoPlayerSuperResolutionMode.isRuntimeSupported
        set(value) {
            videoPlayerSuperResolutionMode = if (value) {
                VideoPlayerSuperResolutionMode.GPU_FSR
            } else {
                VideoPlayerSuperResolutionMode.OFF
            }
        }

    /** 当前播放器实时插帧开关兼容属性。 */
    var videoPlayerFrameInterpolation: Boolean
        get() = videoPlayerFrameInterpolationMode.isRuntimeSupported
        set(value) {
            videoPlayerFrameInterpolationMode = if (value) {
                VideoPlayerFrameInterpolationMode.GPU_BLEND
            } else {
                VideoPlayerFrameInterpolationMode.OFF
            }
        }

    /** 播放器 停止上一媒体项 */
    var videoPlayerStopPreviousMediaItem by SpState.boolean(KEY.VIDEO_PLAYER_STOP_PREVIOUS_MEDIA_ITEM.name, false)

    /** 播放器 跳转方式 */
    var videoPlayerSeekToMode by SpState.enumInt(
        KEY.VIDEO_PLAYER_SEEKTO_MODE.name,
        VideoPlayerSeekToMode.RELOAD_URL,
        { it.value },
        { VideoPlayerSeekToMode.fromValue(it) }
    )

    /** 播放器 播放控制界面以EPG时间轴代替进度条 */
    var videoPlayerEpgTimeline by SpState.boolean(KEY.VIDEO_PLAYER_EPG_TIMELINE.name, false)

    /** 播放器 跳过同一VSync渲染多帧 */
    var videoPlayerSkipMultipleFramesOnSameVSync by SpState.boolean(KEY.VIDEO_PLAYER_SKIP_MULTIPLE_FRAMES_ON_SAME_VSYNC.name, true)

    /** 播放器 匹配内容的帧率 */
    var videoPlayerFitFrameRate by SpState.boolean(KEY.VIDEO_PLAYER_FIT_FRAME_RATE.name, false)

    /** 播放器 帧率适配回退刷新率 */
    var videoPlayerFrameRateFallback by SpState.enumInt(
        KEY.VIDEO_PLAYER_FRAME_RATE_FALLBACK.name,
        VideoPlayerFrameRateFallback.SYSTEM_DEFAULT,
        { it.value },
        { VideoPlayerFrameRateFallback.fromValue(it) }
    )

    /** 播放器 应用更好的检测 */
    var videoPlayerApplyBetterDetection by SpState.boolean(KEY.VIDEO_PLAYER_APPLY_BETTER_DETECTION.name, true)

    /** 播放器 支持在链接中提取 Header 信息 */
    var videoPlayerExtractHeaderFromLink by SpState.boolean(KEY.VIDEO_PLAYER_EXTRACT_HEADER_FROM_LINK.name, false)

    /** 播放器音量（0~100，独立于系统音量，叠加在系统音量之上） */
    var videoPlayerVolume by SpState.int(KEY.VIDEO_PLAYER_VOLUME.name, 100)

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
    var videoPlayerDecoderConfig by SpState.int(KEY.VIDEO_PLAYER_DECODER_CONFIG.name, 0)  // 0 不记忆 1 按Host记忆 2 按完整URL记忆
    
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
    var videoPlayerDns by SpState.string(KEY.VIDEO_PLAYER_DNS.name, "")

    /** 播放器 全局代理 */
    var videoPlayerProxy by SpState.string(KEY.VIDEO_PLAYER_PROXY.name, "")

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
    var videoPlayerRealTimeASR by SpState.boolean(KEY.VIDEO_PLAYER_REAL_TIME_ASR.name, false)

    /** 播放器 ASR识别模型 */
    var videoPlayerASRModel by SpState.string(KEY.VIDEO_PLAYER_ASR_MODEL.name, "")

    /** 播放器 ASR翻译引擎 */
    var videoPlayerASRTranslationEngine by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_ENGINE.name, "")

    /** 播放器 ASR翻译目标语言 */
    var videoPlayerASRTranslationTargetLang by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_TARGET_LANG.name, "en")

    /** 播放器 ASR翻译腾讯 SecretId */
    var videoPlayerASRTranslationTencentSecretId by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_TENCENT_SECRET_ID.name, "")

    /** 播放器 ASR翻译腾讯 SecretKey */
    var videoPlayerASRTranslationTencentSecretKey by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_TENCENT_SECRET_KEY.name, "")

    /** 播放器 ASR翻译百度 AppId */
    var videoPlayerASRTranslationBaiduAppId by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_BAIDU_APP_ID.name, "")

    /** 播放器 ASR翻译百度 SecretKey */
    var videoPlayerASRTranslationBaiduSecretKey by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_BAIDU_SECRET_KEY.name, "")

    /** 播放器 ASR翻译MTranServer URL */
    var videoPlayerASRTranslationMTranServerUrl by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_MTRANSERVER_URL.name, "")

    /** 播放器 ASR翻译MTranServer Token */
    var videoPlayerASRTranslationMTranServerToken by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_MTRANSERVER_TOKEN.name, "")

    /** 播放器 ASR翻译有道 应用ID */
    var videoPlayerASRTranslationYoudaoAppKey by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_YOUDAO_APP_KEY.name, "")

    /** 播放器 ASR翻译有道 应用密钥 */
    var videoPlayerASRTranslationYoudaoAppSecret by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_YOUDAO_APP_SECRET.name, "")

    /** 播放器 ASR翻译微软 密钥 */
    var videoPlayerASRTranslationMicrosoftKey by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_MICROSOFT_KEY.name, "")

    /** 播放器 ASR翻译微软 区域 */
    var videoPlayerASRTranslationMicrosoftRegion by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_MICROSOFT_REGION.name, "")

    /** 播放器 字幕翻译译文缩放比例（相对原文） */
    var videoPlayerASRTranslationFontScale by SpState.float(KEY.VIDEO_PLAYER_ASR_TRANSLATION_FONT_SCALE.name, 1f)

    /** 播放器 字幕翻译关闭原文：只显示译文，无译文时回退显示原文 */
    var videoPlayerASRTranslationHideOriginal by SpState.boolean(KEY.VIDEO_PLAYER_ASR_TRANSLATION_HIDE_ORIGINAL.name, false)

    /** 播放器 字幕翻译译文颜色，ARGB；0（透明）表示跟随字幕前景色 */
    var videoPlayerASRTranslationColor by SpState.int(KEY.VIDEO_PLAYER_ASR_TRANSLATION_COLOR.name, 0)

    /** 播放器 字幕翻译译文位置："below" 原文下方（默认）/ "above" 原文上方 */
    var videoPlayerASRTranslationPosition by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_POSITION.name, "below")

    /** 播放器 字幕翻译 LLM 端点，留空按协议用官方默认值 */
    var videoPlayerASRTranslationLlmEndpoint by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_LLM_ENDPOINT.name, "")

    /** 播放器 字幕翻译 LLM 协议："anthropic" / "openai_completion" / "openai_response" */
    var videoPlayerASRTranslationLlmProtocol by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_LLM_PROTOCOL.name, "")

    /** 播放器 字幕翻译 LLM API Key */
    var videoPlayerASRTranslationLlmApiKey by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_LLM_API_KEY.name, "")

    /** 播放器 字幕翻译 LLM 模型名 */
    var videoPlayerASRTranslationLlmModel by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_LLM_MODEL.name, "")

    /** 播放器 字幕翻译 LLM User-Agent，留空用内置默认值 */
    var videoPlayerASRTranslationLlmUa by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_LLM_UA.name, "")

    /** 播放器 字幕翻译 LLM 思考级别："off"（默认）/ "low" / "medium" / "high" */
    var videoPlayerASRTranslationLlmThinking by SpState.string(KEY.VIDEO_PLAYER_ASR_TRANSLATION_LLM_THINKING.name, "off")

    /** 播放器 ASR 模式 */
    var videoPlayerASRMode by SpState.enumInt(
        KEY.VIDEO_PLAYER_ASR_MODE.name,
        ASRMode.RENDERER_ONLY,
        { it.value },
        { ASRMode.fromValue(it) }
    )

    /** 播放器 ASR 领先字幕显示提前量（毫秒） */
    var videoPlayerASRLeadTimeMs by SpState.int(
        KEY.VIDEO_PLAYER_ASR_LEAD_TIME_MS.name,
        3000,
    )

    /** 播放器 ASR 非领先路径自动优先流式模型 */
    var videoPlayerASRAutoStreamingFallback by SpState.boolean(
        KEY.VIDEO_PLAYER_ASR_AUTO_STREAMING_FALLBACK.name,
        true,
    )

    /** ASR 断句静音阈值（毫秒） */
    var videoPlayerASRSilenceThresholdMs by SpState.int(
        KEY.VIDEO_PLAYER_ASR_SILENCE_THRESHOLD_MS.name,
        650
    )

    /** VAD 后端类型："silero"(默认) 或 "ten"(TenVad，中英混杂/低信噪比下更准) */
    var videoPlayerASRVadType by SpState.string(KEY.VIDEO_PLAYER_ASR_VAD_TYPE.name, "silero")

    /** 播放器 ASR Gemini Live Translate API Key */
    var videoPlayerASRGeminiApiKey by SpState.string(KEY.VIDEO_PLAYER_ASR_GEMINI_API_KEY.name, "")

    /** 播放器 ASR Gemini Live Translate 端点 */
    var videoPlayerASRGeminiEndpoint by SpState.string(KEY.VIDEO_PLAYER_ASR_GEMINI_ENDPOINT.name, "")

    /** 播放器 ASR 阿里云百炼 Qwen-Livetranslate API Key */
    var videoPlayerASRAliyunApiKey by SpState.string(KEY.VIDEO_PLAYER_ASR_ALIYUN_API_KEY.name, "")

    /** 播放器 ASR 阿里云百炼 Qwen-Livetranslate 端点（必须含用户自己的 workspace 子域） */
    var videoPlayerASRAliyunEndpoint by SpState.string(KEY.VIDEO_PLAYER_ASR_ALIYUN_ENDPOINT.name, "")

    /** 播放器 ASR Soniox API Key */
    var videoPlayerASRSonioxApiKey by SpState.string(KEY.VIDEO_PLAYER_ASR_SONIOX_API_KEY.name, "")

    /** ==================== 主题 ==================== */
    /** 当前应用主题 */
    var themeAppCurrent: AppThemeDef?
        get() = SP.getString(KEY.THEME_APP_CURRENT.name, "").let {
            if (it.isBlank()) null else Globals.json.decodeFromString(it)
        }
        set(value) = SP.putString(
            KEY.THEME_APP_CURRENT.name,
            value?.let { Globals.json.encodeToString(value) } ?: "")
    
    var themeMode by SpState.int(KEY.THEME_MODE.name, 2)

    var themeColorProvider by SpState.int(KEY.THEME_COLOR_PROVIDER.name, 0)

    var themeColor: Color
        get() = Color(
            SP.getInt(KEY.THEME_COLOR.name, Color.Blue.toArgb())
        )
        set(value) = SP.putInt(KEY.THEME_COLOR.name, value.toArgb())

    /** ==================== 云同步 ==================== */
    /** 云同步 自动拉取 */
    var cloudSyncAutoPull by SpState.boolean(KEY.CLOUD_SYNC_AUTO_PULL.name, false)

    /** 云同步 提供商 */
    var cloudSyncProvider by SpState.enumInt(
        KEY.CLOUD_SYNC_PROVIDER.name,
        CloudSyncProvider.GITHUB_GIST,
        { it.value },
        { CloudSyncProvider.fromValue(it) }
    )

    /** 云同步 github gist id */
    var cloudSyncGithubGistId by SpState.string(KEY.CLOUD_SYNC_GITHUB_GIST_ID.name, "")

    /** 云同步 github gist token */
    var cloudSyncGithubGistToken by SpState.string(KEY.CLOUD_SYNC_GITHUB_GIST_TOKEN.name, "")

    /** 云同步 gitee gist id */
    var cloudSyncGiteeGistId by SpState.string(KEY.CLOUD_SYNC_GITEE_GIST_ID.name, "")

    /** 云同步 gitee gist token */
    var cloudSyncGiteeGistToken by SpState.string(KEY.CLOUD_SYNC_GITEE_GIST_TOKEN.name, "")

    /** 云同步 网络链接 */
    var cloudSyncNetworkUrl by SpState.string(KEY.CLOUD_SYNC_NETWORK_URL.name, "")

    /** 云同步 本地文件 */
    var cloudSyncLocalFilePath by SpState.string(KEY.CLOUD_SYNC_LOCAL_FILE.name, Constants.DEFAULT_LOCAL_SYNC_FILE_PATH)

    /** 云同步 webdav url */
    var cloudSyncWebDavUrl by SpState.string(KEY.CLOUD_SYNC_WEBDAV_URL.name, "")

    /** 云同步 webdav 用户名 */
    // CLOUD_SYNC_WEBDAV_USERNAME,
    var cloudSyncWebDavUsername by SpState.string(KEY.CLOUD_SYNC_WEBDAV_USERNAME.name, "")

    /** 云同步 webdav 密码 */
    var cloudSyncWebDavPassword by SpState.string(KEY.CLOUD_SYNC_WEBDAV_PASSWORD.name, "")

    // /** 肥羊 AllInOne 文件路径 */
    // var feiyangAllInOneFilePath: String
    //     get() = SP.getString(KEY.FEIYANG_ALLINONE_FILE_PATH.name, "")
    //     set(value) = SP.putString(KEY.FEIYANG_ALLINONE_FILE_PATH.name, value)

    // 添加网络重试次数和间隔时间
    var networkRetryCount by SpState.long("network_retry_count", Constants.NETWORK_RETRY_COUNT)

    var networkRetryInterval by SpState.long("network_retry_interval", Constants.NETWORK_RETRY_INTERVAL)

    /** 经典选台界面上次选中分组名 */
    var classicPanelLastSelectedGroupName by SpState.string("classicPanelLastSelectedGroupName", "")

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

    enum class UiScreenOrientation(val value: Int) {
        /** 自动：电视横屏；手机、平板跟随系统自动旋转（平板横持时双栏） */
        AUTO(0),

        /** 始终横屏（旧行为） */
        LANDSCAPE(1),

        /** 竖屏：播放页仍可点「全屏」临时横屏 */
        PORTRAIT(2);

        companion object {
            fun fromValue(value: Int): UiScreenOrientation =
                entries.firstOrNull { it.value == value } ?: LANDSCAPE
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
        VLC(2, "VLC"),

        /** FSPlayer */
        FS(3, "FSPlayer"),

        /** MPV */
        MPV(4, "MPV");

        companion object {
            fun fromValue(value: Int): VideoPlayerCore {
                return entries.firstOrNull { it.value == value } ?: MEDIA3
            }
        }
    }

    /** MPV 画面滤镜预设（仅 MPV 内核生效） */
    enum class MpvFilterPreset(val value: Int) {
        OFF(0),
        SHARPEN(1),
        DENOISE(2),
        COLOR(3),
        DEINTERLACE(4),
        CUSTOM(5);

        companion object {
            fun fromValue(value: Int): MpvFilterPreset {
                return entries.firstOrNull { it.value == value } ?: OFF
            }
        }
    }

    /** MPV 滤镜强度：低 / 中 / 高 */
    enum class MpvFilterStrength(val value: Int) {
        LOW(0),
        MEDIUM(1),
        HIGH(2);

        companion object {
            fun fromValue(value: Int): MpvFilterStrength {
                return entries.firstOrNull { it.value == value } ?: LOW
            }
        }
    }

    enum class VideoPlayerSuperResolutionMode(
        val value: Int,
        val labelResId: Int,
        val descriptionResId: Int,
        val isRuntimeSupported: Boolean,
        val isLegacy: Boolean = false,
    ) {
        OFF(
            value = 0,
            labelResId = R.string.ui_player_view_super_resolution_mode_off,
            descriptionResId = R.string.ui_player_view_super_resolution_mode_off_desc,
            isRuntimeSupported = false,
        ),
        ANIME4K(
            value = 2,
            labelResId = R.string.ui_player_view_super_resolution_mode_anime4k,
            descriptionResId = R.string.ui_player_view_super_resolution_mode_anime4k_desc,
            isRuntimeSupported = true,
        ),
        GPU_FSR(
            value = 4,
            labelResId = R.string.ui_player_view_super_resolution_mode_fsr,
            descriptionResId = R.string.ui_player_view_super_resolution_mode_fsr_desc,
            isRuntimeSupported = true,
        ),
        SGSR1(
            value = 7,
            labelResId = R.string.ui_player_view_super_resolution_mode_sgsr1,
            descriptionResId = R.string.ui_player_view_super_resolution_mode_sgsr1_desc,
            isRuntimeSupported = true,
        ),
        SGSR2(
            value = 8,
            labelResId = R.string.ui_player_view_super_resolution_mode_sgsr2,
            descriptionResId = R.string.ui_player_view_super_resolution_mode_sgsr2_desc,
            isRuntimeSupported = true,
        ),
        ARM_ASR(
            value = 9,
            labelResId = R.string.ui_player_view_super_resolution_mode_arm_asr,
            descriptionResId = R.string.ui_player_view_super_resolution_mode_arm_asr_desc,
            isRuntimeSupported = true,
        ),
        AI_LITE(
            value = 5,
            labelResId = R.string.ui_player_view_super_resolution_mode_ai_lite,
            descriptionResId = R.string.ui_player_view_super_resolution_mode_ai_lite_desc,
            isRuntimeSupported = true,
        ),
        REAL_ESRGAN_VULKAN(
            value = 6,
            labelResId = R.string.ui_player_view_super_resolution_mode_real_esrgan_vulkan,
            descriptionResId = R.string.ui_player_view_super_resolution_mode_real_esrgan_vulkan_desc,
            isRuntimeSupported = true,
        ),
        /** Kept only so older cloud backups can be read and normalized to OFF. */
        @SerialName("REAL_ESRGAN")
        LEGACY_REAL_ESRGAN(
            value = 3,
            labelResId = R.string.ui_player_view_super_resolution_mode_off,
            descriptionResId = R.string.ui_player_view_super_resolution_mode_off_desc,
            isRuntimeSupported = false,
            isLegacy = true,
        );

        companion object {
            fun fromValue(value: Int): VideoPlayerSuperResolutionMode {
                return when (value) {
                    OFF.value -> OFF
                    // Value 1 belonged to the removed spatial GPU mode. Preserve
                    // old settings by upgrading it to the real FSR path.
                    1 -> GPU_FSR
                    ANIME4K.value -> ANIME4K
                    GPU_FSR.value -> GPU_FSR
                    SGSR1.value -> SGSR1
                    SGSR2.value -> SGSR2
                    ARM_ASR.value -> ARM_ASR
                    AI_LITE.value -> AI_LITE
                    REAL_ESRGAN_VULKAN.value -> REAL_ESRGAN_VULKAN
                    else -> OFF
                }
            }
        }
    }

    enum class VideoPlayerFrameInterpolationMode(
        val value: Int,
        val labelResId: Int,
        val descriptionResId: Int,
        val isRuntimeSupported: Boolean,
        val isLegacy: Boolean = false,
    ) {
        OFF(
            value = 0,
            labelResId = R.string.ui_player_view_frame_interpolation_mode_off,
            descriptionResId = R.string.ui_player_view_frame_interpolation_mode_off_desc,
            isRuntimeSupported = false,
        ),
        GPU_BLEND(
            value = 1,
            labelResId = R.string.ui_player_view_frame_interpolation_mode_gpu,
            descriptionResId = R.string.ui_player_view_frame_interpolation_mode_gpu_desc,
            isRuntimeSupported = true,
        ),
        RIFE_VULKAN(
            value = 3,
            labelResId = R.string.ui_player_view_frame_interpolation_mode_rife_vulkan,
            descriptionResId = R.string.ui_player_view_frame_interpolation_mode_rife_vulkan_desc,
            isRuntimeSupported = true,
        ),
        /** Kept only so older cloud backups can be read and normalized to OFF. */
        @SerialName("RIFE")
        LEGACY_RIFE(
            value = 2,
            labelResId = R.string.ui_player_view_frame_interpolation_mode_off,
            descriptionResId = R.string.ui_player_view_frame_interpolation_mode_off_desc,
            isRuntimeSupported = false,
            isLegacy = true,
        );

        companion object {
            fun fromValue(value: Int): VideoPlayerFrameInterpolationMode {
                return when (value) {
                    OFF.value -> OFF
                    GPU_BLEND.value -> GPU_BLEND
                    RIFE_VULKAN.value -> RIFE_VULKAN
                    else -> OFF
                }
            }
        }
    }

    enum class VideoPlayerInterpolationTargetFps(
        val value: Int,
        val labelResId: Int,
        val descriptionResId: Int,
        val fps: Float,
    ) {
        AUTO(
            value = 0,
            labelResId = R.string.ui_player_view_interpolation_target_fps_auto,
            descriptionResId = R.string.ui_player_view_interpolation_target_fps_auto_desc,
            fps = 0f,
        ),
        FPS_30(
            value = 30,
            labelResId = R.string.ui_player_view_interpolation_target_fps_30,
            descriptionResId = R.string.ui_player_view_interpolation_target_fps_fixed_desc,
            fps = 30f,
        ),
        FPS_50(
            value = 50,
            labelResId = R.string.ui_player_view_interpolation_target_fps_50,
            descriptionResId = R.string.ui_player_view_interpolation_target_fps_fixed_desc,
            fps = 50f,
        ),
        FPS_60(
            value = 60,
            labelResId = R.string.ui_player_view_interpolation_target_fps_60,
            descriptionResId = R.string.ui_player_view_interpolation_target_fps_fixed_desc,
            fps = 60f,
        ),
        FPS_120(
            value = 120,
            labelResId = R.string.ui_player_view_interpolation_target_fps_120,
            descriptionResId = R.string.ui_player_view_interpolation_target_fps_fixed_desc,
            fps = 120f,
        ),
        ;

        companion object {
            fun fromValue(value: Int): VideoPlayerInterpolationTargetFps {
                return entries.firstOrNull { it.value == value } ?: AUTO
            }
        }
    }

    enum class VideoPlayerAiExecutionBackend(
        val value: Int,
        val labelResId: Int,
        val descriptionResId: Int,
    ) {
        AUTO(
            value = 0,
            labelResId = R.string.ui_player_view_ai_execution_backend_auto,
            descriptionResId = R.string.ui_player_view_ai_execution_backend_auto_desc,
        ),
        NNAPI(
            value = 1,
            labelResId = R.string.ui_player_view_ai_execution_backend_nnapi,
            descriptionResId = R.string.ui_player_view_ai_execution_backend_nnapi_desc,
        ),
        CPU(
            value = 2,
            labelResId = R.string.ui_player_view_ai_execution_backend_cpu,
            descriptionResId = R.string.ui_player_view_ai_execution_backend_cpu_desc,
        ),
        ;

        companion object {
            fun fromValue(value: Int): VideoPlayerAiExecutionBackend {
                return entries.firstOrNull { it.value == value } ?: AUTO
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
        TEXTURE_VIEW(1, "TextureView"),

        /**
         * 解码帧经 App 的 GL 管线（SurfaceTexture 采样）输出成 RGBA 层，仍挂在 SurfaceView 上。
         * 有些电视盒子的视频层会把有限范围 YUV 合成得偏白，这条路径与 TextureView 同源，
         * 可绕开该问题；代价是每帧多一次 GPU 拷贝。
         */
        GL_SURFACE_VIEW(2, "GLSurfaceView");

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

    enum class VideoPlayerFrameRateFallback(
        val value: Int,
        val refreshRate: Float,
        val labelResId: Int,
    ) {
        /** 使用系统默认刷新率 */
        SYSTEM_DEFAULT(0, 0f, R.string.ui_player_view_frame_rate_fallback_system),

        /** 50Hz */
        HZ_50(1, 50f, R.string.ui_player_view_frame_rate_fallback_50),

        /** 59.94Hz */
        HZ_59_94(2, 59.94f, R.string.ui_player_view_frame_rate_fallback_59_94),

        /** 60Hz */
        HZ_60(3, 60f, R.string.ui_player_view_frame_rate_fallback_60);

        companion object {
            fun fromValue(value: Int): VideoPlayerFrameRateFallback {
                return entries.firstOrNull { it.value == value } ?: SYSTEM_DEFAULT
            }
        }
    }

    /** ASR 字幕模式：决定是否启用领先式字幕 */
    enum class ASRMode(val value: Int, val label: String) {
        /** 仅使用渲染器路径（默认，行为与改动前一致） */
        RENDERER_ONLY(0, "标准（渲染器）"),

        /** 实验性：HLS/HTTP 走 SourceTap 领先路径，其他走渲染器路径 */
        SOURCE_TAP_PREFERRED(1, "实验性领先");

        companion object {
            fun fromValue(value: Int): ASRMode {
                return entries.firstOrNull { it.value == value } ?: RENDERER_ONLY
            }
        }
    }

    /** ==================== Python 服务 ==================== */

    /** Python 服务列表（脚本文件在 filesDir/python_services/<id>/，本项只存元数据） */
    var pythonServiceList: PythonServiceList
        get() = Globals.json.decodeFromString(
            SP.getString(
                KEY.PYTHON_SERVICE_LIST.name,
                Globals.json.encodeToString(PythonServiceList(emptyList()))
            )
        )
        set(value) {
            SP.putString(KEY.PYTHON_SERVICE_LIST.name, Globals.json.encodeToString(value))
        }

    fun toPartial(): Partial {
        return Partial(
            appBootLaunch = appBootLaunch,
            appBootSilentService = appBootSilentService,
            appPipEnable = appPipEnable,
            appBackgroundPlayEnable = appBackgroundPlayEnable,
            castReceiverEnabled = castReceiverEnabled,
            castDeviceName = castDeviceName,
            mcpEnable = mcpEnable,
            mcpToken = mcpToken,
            mcpPermissionLevel = mcpPermissionLevel,
            mcpShowNotice = mcpShowNotice,
            appLastLatestVersion = appLastLatestVersion,
            cachePathExternal = cachePathExternal,
            appAgreementAgreed = appAgreementAgreed,
            appStartupScreen = appStartupScreen,
            debugDeveloperMode = debugDeveloperMode,
            debugShowFps = debugShowFps,
            debugShowVideoPlayerMetadata = debugShowVideoPlayerMetadata,
            debugShowLayoutGrids = debugShowLayoutGrids,
            iptvSourceCacheTime = iptvSourceCacheTime,
            iptvSourceCurrentIdx = iptvSourceCurrentIdx,
            iptvSourceList = iptvSourceList,
            pythonServiceList = pythonServiceList,
            iptvChannelGroupHiddenList = iptvChannelGroupHiddenList,
            iptvChannelHiddenList = iptvChannelHiddenList,
            iptvChannelGroupEncrypted = iptvChannelGroupEncrypted,
            iptvChannelGroupConfigEnable = iptvChannelGroupConfigEnable,
            iptvHybridMode = iptvHybridMode,
            iptvHybridYangshipinCookie = iptvHybridYangshipinCookie,
            iptvSimilarChannelMerge = iptvSimilarChannelMerge,
            iptvChannelLogoProvider = iptvChannelLogoProvider,
            iptvChannelNameAlias = iptvChannelNameAlias,
            iptvChannelLogoOverride = iptvChannelLogoOverride,
            iptvPLTVToTVOD = iptvPLTVToTVOD,
            iptvChannelFavoriteEnable = iptvChannelFavoriteEnable,
            iptvChannelHistoryEnable = iptvChannelHistoryEnable,
            iptvChannelFavoriteListVisible = iptvChannelFavoriteListVisible,
            iptvChannelHistoryListVisible = iptvChannelHistoryListVisible,
            iptvChannelFavoriteList = iptvChannelFavoriteList,
            iptvChannelFusionList = iptvChannelFusionList,
            iptvChannelHistoryList = iptvChannelHistoryList,
            iptvChannelLastPlay = iptvChannelLastPlay,
            iptvChannelLastPlayLineIdx = iptvChannelLastPlayLineIdx,
            iptvChannelLinePlayableHostList = iptvChannelLinePlayableHostList,
            iptvChannelLinePlayableUrlList = iptvChannelLinePlayableUrlList,
            iptvChannelChangeListLoop = iptvChannelChangeListLoop,
            iptvChannelChangeCrossGroup = iptvChannelChangeCrossGroup,
            iptvChannelChangeShowInfoPanel = iptvChannelChangeShowInfoPanel,
            iptvChannelChangeBlackScreen = iptvChannelChangeBlackScreen,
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
            uiShowReplayBadge = uiShowReplayBadge,
            uiShowChannelLogo = uiShowChannelLogo,
            uiShowChannelPreview = uiShowChannelPreview,
            channelPreviewParallelCount = channelPreviewParallelCount,
            uiLazyRender = uiLazyRender,
            uiLazyRenderParallelCount = uiLazyRenderParallelCount,
            uiLazyRenderInterval = uiLazyRenderInterval,
            uiListAnimation = uiListAnimation,
            uiUseClassicPanelScreen = uiUseClassicPanelScreen,
            uiEpgGuideVideoBackground = uiEpgGuideVideoBackground,
            uiClassicShowSourceList = uiClassicShowSourceList,
            uiClassicShowChannelInfo = uiClassicShowChannelInfo,
            uiClassicShowChannelNo = uiClassicShowChannelNo,
            uiClassicShowAllChannels = uiClassicShowAllChannels,
            uiDensityScaleRatio = uiDensityScaleRatio,
            uiFontScaleRatio = uiFontScaleRatio,
            uiScreenOrientation = uiScreenOrientation,
            uiVideoPlayerSubtitle = uiVideoPlayerSubtitle,
            uiTimeShowMode = uiTimeShowMode,
            uiFocusOptimize = uiFocusOptimize,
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
            gestureZoneLeftUp = gestureZoneLeftUp,
            gestureZoneLeftDown = gestureZoneLeftDown,
            gestureZoneMiddleUp = gestureZoneMiddleUp,
            gestureZoneMiddleDown = gestureZoneMiddleDown,
            gestureZoneRightUp = gestureZoneRightUp,
            gestureZoneRightDown = gestureZoneRightDown,
            updateForceRemind = updateForceRemind,
            updateChannel = updateChannel,
            githubMirror = githubMirror,
            globalVideoPlayerCore = globalVideoPlayerCore,
            webViewCore = webViewCore,
            replaceSystemWebView = replaceSystemWebView,
            videoPlayerRenderMode = videoPlayerRenderMode,
            videoPlayerRtspTransport = videoPlayerRtspTransport,
            videoPlayerUserAgent = videoPlayerUserAgent,
            videoPlayerMpvFilterPreset = videoPlayerMpvFilterPreset,
            videoPlayerMpvFilterStrength = videoPlayerMpvFilterStrength,
            videoPlayerMpvFilterCustom = videoPlayerMpvFilterCustom,
            videoPlayerHeaders = videoPlayerHeaders,
            videoPlayerLoadTimeout = videoPlayerLoadTimeout,
            webViewLoadTimeout = webViewLoadTimeout,
            webViewLoadingStyle = webViewLoadingStyle,
            webViewResolution = webViewResolution,
            webViewUaPreset = webViewUaPreset,
            webViewLoadImage = webViewLoadImage,
            webViewLayerAccel = webViewLayerAccel,
            videoPlayerBufferTime = videoPlayerBufferTime,
            videoPlayerStallRetryTimeout = videoPlayerStallRetryTimeout,
            videoPlayerRealTimeASR = videoPlayerRealTimeASR,
            videoPlayerASRModel = videoPlayerASRModel,
            videoPlayerASRTranslationEngine = videoPlayerASRTranslationEngine,
            videoPlayerASRTranslationTargetLang = videoPlayerASRTranslationTargetLang,
            videoPlayerASRTranslationTencentSecretId = videoPlayerASRTranslationTencentSecretId,
            videoPlayerASRTranslationTencentSecretKey = videoPlayerASRTranslationTencentSecretKey,
            videoPlayerASRTranslationBaiduAppId = videoPlayerASRTranslationBaiduAppId,
            videoPlayerASRTranslationBaiduSecretKey = videoPlayerASRTranslationBaiduSecretKey,
            videoPlayerASRTranslationMTranServerUrl = videoPlayerASRTranslationMTranServerUrl,
            videoPlayerASRTranslationMTranServerToken = videoPlayerASRTranslationMTranServerToken,
            videoPlayerASRTranslationYoudaoAppKey = videoPlayerASRTranslationYoudaoAppKey,
            videoPlayerASRTranslationYoudaoAppSecret = videoPlayerASRTranslationYoudaoAppSecret,
            videoPlayerASRTranslationMicrosoftKey = videoPlayerASRTranslationMicrosoftKey,
            videoPlayerASRTranslationMicrosoftRegion = videoPlayerASRTranslationMicrosoftRegion,
            videoPlayerASRTranslationFontScale = videoPlayerASRTranslationFontScale,
            videoPlayerASRTranslationHideOriginal = videoPlayerASRTranslationHideOriginal,
            videoPlayerASRTranslationColor = videoPlayerASRTranslationColor,
            videoPlayerASRTranslationPosition = videoPlayerASRTranslationPosition,
            videoPlayerASRTranslationLlmEndpoint = videoPlayerASRTranslationLlmEndpoint,
            videoPlayerASRTranslationLlmProtocol = videoPlayerASRTranslationLlmProtocol,
            videoPlayerASRTranslationLlmApiKey = videoPlayerASRTranslationLlmApiKey,
            videoPlayerASRTranslationLlmModel = videoPlayerASRTranslationLlmModel,
            videoPlayerASRTranslationLlmUa = videoPlayerASRTranslationLlmUa,
            videoPlayerASRTranslationLlmThinking = videoPlayerASRTranslationLlmThinking,
            videoPlayerASRMode = videoPlayerASRMode,
            videoPlayerASRLeadTimeMs = videoPlayerASRLeadTimeMs,
            videoPlayerASRAutoStreamingFallback = videoPlayerASRAutoStreamingFallback,
            videoPlayerASRSilenceThresholdMs = videoPlayerASRSilenceThresholdMs,
            videoPlayerASRVadType = videoPlayerASRVadType,
            videoPlayerASRGeminiApiKey = videoPlayerASRGeminiApiKey,
            videoPlayerASRGeminiEndpoint = videoPlayerASRGeminiEndpoint,
            videoPlayerASRAliyunApiKey = videoPlayerASRAliyunApiKey,
            videoPlayerASRAliyunEndpoint = videoPlayerASRAliyunEndpoint,
            videoPlayerASRSonioxApiKey = videoPlayerASRSonioxApiKey,
            videoPlayerDisplayMode = videoPlayerDisplayMode,
            globalVideoPlayerForceSoftDecode = globalVideoPlayerForceSoftDecode,
            globalVideoPlayerMedia3SoftDecodeAudioOnly = globalVideoPlayerMedia3SoftDecodeAudioOnly,
            globalVideoPlayerSuperResolution = globalVideoPlayerSuperResolution,
            globalVideoPlayerSuperResolutionMode = globalVideoPlayerSuperResolutionMode,
            globalVideoPlayerFrameInterpolation = globalVideoPlayerFrameInterpolation,
            globalVideoPlayerFrameInterpolationMode = globalVideoPlayerFrameInterpolationMode,
            globalVideoPlayerInterpolationTargetFps = globalVideoPlayerInterpolationTargetFps,
            globalVideoPlayerAiExecutionBackend = globalVideoPlayerAiExecutionBackend,
            videoPlayerStopPreviousMediaItem = videoPlayerStopPreviousMediaItem,
            videoPlayerSeekToMode = videoPlayerSeekToMode,
            videoPlayerEpgTimeline = videoPlayerEpgTimeline,
            videoPlayerSkipMultipleFramesOnSameVSync = videoPlayerSkipMultipleFramesOnSameVSync,
            videoPlayerFitFrameRate = videoPlayerFitFrameRate,
            videoPlayerFrameRateFallback = videoPlayerFrameRateFallback,
            videoPlayerApplyBetterDetection = videoPlayerApplyBetterDetection,
            videoPlayerExtractHeaderFromLink = videoPlayerExtractHeaderFromLink,
            videoPlayerDecoderConfig = videoPlayerDecoderConfig,
            videoPlayerDecoderConfigRegexList = videoPlayerDecoderConfigRegexList,
            videoPlayerMedia3Tunneled = videoPlayerMedia3Tunneled,
            videoPlayerSurfaceRecreateCompat = videoPlayerSurfaceRecreateCompat,
            videoPlayerAudioScreensaver = videoPlayerAudioScreensaver,
            videoPlayerAacPrefer = videoPlayerAacPrefer,
            videoPlayerVolume = videoPlayerVolume,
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
        configs.appBootSilentService?.let { appBootSilentService = it }
        configs.appPipEnable?.let { appPipEnable = it }
        configs.appBackgroundPlayEnable?.let { appBackgroundPlayEnable = it }
        configs.castReceiverEnabled?.let { castReceiverEnabled = it }
        configs.castDeviceName?.let { castDeviceName = it }
        configs.mcpEnable?.let { mcpEnable = it }
        configs.mcpToken?.let { mcpToken = it }
        configs.mcpPermissionLevel?.let { mcpPermissionLevel = it }
        configs.mcpShowNotice?.let { mcpShowNotice = it }
        configs.appLastLatestVersion?.let { appLastLatestVersion = it }
        configs.cachePathExternal?.let { cachePathExternal = it }
        configs.appAgreementAgreed?.let { appAgreementAgreed = it }
        configs.appStartupScreen?.let { appStartupScreen = Screens.resolveStartupScreen(it).name }
        configs.debugDeveloperMode?.let { debugDeveloperMode = it }
        configs.debugShowFps?.let { debugShowFps = it }
        configs.debugShowVideoPlayerMetadata?.let { debugShowVideoPlayerMetadata = it }
        configs.debugShowLayoutGrids?.let { debugShowLayoutGrids = it }
        configs.iptvSourceCacheTime?.let { iptvSourceCacheTime = it }
        // 先应用列表（setter 按 name+url 找回当前源），再应用索引：云端 idx+列表成对生效；
        // 只有列表时用户当前源得以保留。反向顺序会拿"旧列表在新 idx 处的源"去解析，列表不一致时索引错乱。
        configs.iptvSourceList?.let { iptvSourceList = it }
        configs.pythonServiceList?.let { pythonServiceList = it }
        configs.iptvSourceCurrentIdx?.let { iptvSourceCurrentIdx = it }
        configs.iptvChannelGroupHiddenList?.let { iptvChannelGroupHiddenList = it }
        configs.iptvChannelHiddenList?.let { iptvChannelHiddenList = it }
        configs.iptvChannelGroupEncrypted?.let { iptvChannelGroupEncrypted = it }
        configs.iptvChannelGroupConfigEnable?.let { iptvChannelGroupConfigEnable = it }
        configs.iptvHybridMode?.let { iptvHybridMode = it }
        configs.iptvHybridYangshipinCookie?.let { iptvHybridYangshipinCookie = it }
        configs.iptvSimilarChannelMerge?.let { iptvSimilarChannelMerge = it }
        configs.iptvChannelLogoProvider?.let { iptvChannelLogoProvider = it }
        configs.iptvChannelNameAlias?.let { iptvChannelNameAlias = it }
        configs.iptvChannelLogoOverride?.let { iptvChannelLogoOverride = it }
        configs.iptvPLTVToTVOD?.let { iptvPLTVToTVOD = it }
        configs.iptvChannelFavoriteEnable?.let { iptvChannelFavoriteEnable = it }
        configs.iptvChannelHistoryEnable?.let { iptvChannelHistoryEnable = it }
        configs.iptvChannelFavoriteListVisible?.let { iptvChannelFavoriteListVisible = it }
        configs.iptvChannelHistoryListVisible?.let { iptvChannelHistoryListVisible = it }
        configs.iptvChannelFavoriteList?.let { iptvChannelFavoriteList = it }
        configs.iptvChannelFusionList?.let { iptvChannelFusionList = it }
        configs.iptvChannelHistoryList?.let { iptvChannelHistoryList = it }
        configs.iptvChannelLastPlay?.let { iptvChannelLastPlay = it }
        configs.iptvChannelLastPlayLineIdx?.let { iptvChannelLastPlayLineIdx = it }
        configs.iptvChannelLinePlayableHostList?.let { iptvChannelLinePlayableHostList = it }
        configs.iptvChannelLinePlayableUrlList?.let { iptvChannelLinePlayableUrlList = it }
        configs.iptvChannelChangeListLoop?.let { iptvChannelChangeListLoop = it }
        configs.iptvChannelChangeCrossGroup?.let { iptvChannelChangeCrossGroup = it }
        configs.iptvChannelChangeShowInfoPanel?.let { iptvChannelChangeShowInfoPanel = it }
        configs.iptvChannelChangeBlackScreen?.let { iptvChannelChangeBlackScreen = it }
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
        configs.uiShowReplayBadge?.let { uiShowReplayBadge = it }
        configs.uiShowChannelLogo?.let { uiShowChannelLogo = it }
        configs.uiShowChannelPreview?.let { uiShowChannelPreview = it }
        configs.channelPreviewParallelCount?.let { channelPreviewParallelCount = it }
        configs.uiLazyRender?.let { uiLazyRender = it }
        configs.uiLazyRenderParallelCount?.let { uiLazyRenderParallelCount = it }
        configs.uiLazyRenderInterval?.let { uiLazyRenderInterval = it }
        configs.uiListAnimation?.let { uiListAnimation = it }
        configs.uiUseClassicPanelScreen?.let { uiUseClassicPanelScreen = it }
        configs.uiEpgGuideVideoBackground?.let { uiEpgGuideVideoBackground = it }
        configs.uiClassicShowSourceList?.let { uiClassicShowSourceList = it }
        configs.uiClassicShowChannelInfo?.let { uiClassicShowChannelInfo = it }
        configs.uiClassicShowChannelNo?.let { uiClassicShowChannelNo = it }
        configs.uiClassicShowAllChannels?.let { uiClassicShowAllChannels = it }
        configs.uiDensityScaleRatio?.let { uiDensityScaleRatio = it }
        configs.uiFontScaleRatio?.let { uiFontScaleRatio = it }
        configs.uiScreenOrientation?.let { uiScreenOrientation = it }
        configs.uiVideoPlayerSubtitle?.let { uiVideoPlayerSubtitle = it }
        configs.uiTimeShowMode?.let { uiTimeShowMode = it }
        configs.uiFocusOptimize?.let { uiFocusOptimize = it }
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
        configs.gestureZoneLeftUp?.let { gestureZoneLeftUp = it }
        configs.gestureZoneLeftDown?.let { gestureZoneLeftDown = it }
        configs.gestureZoneMiddleUp?.let { gestureZoneMiddleUp = it }
        configs.gestureZoneMiddleDown?.let { gestureZoneMiddleDown = it }
        configs.gestureZoneRightUp?.let { gestureZoneRightUp = it }
        configs.gestureZoneRightDown?.let { gestureZoneRightDown = it }
        configs.updateForceRemind?.let { updateForceRemind = it }
        configs.updateChannel?.let { updateChannel = it }
        configs.githubMirror?.let { githubMirror = it }
        configs.globalVideoPlayerCore?.let { globalVideoPlayerCore = it }
        configs.webViewCore?.let { webViewCore = it }
        configs.replaceSystemWebView?.let { replaceSystemWebView = it }
        configs.videoPlayerRenderMode?.let { videoPlayerRenderMode = it }
        configs.videoPlayerRtspTransport?.let { videoPlayerRtspTransport = it }
        configs.videoPlayerUserAgent?.let { videoPlayerUserAgent = it }
        configs.videoPlayerMpvFilterPreset?.let { videoPlayerMpvFilterPreset = it }
        configs.videoPlayerMpvFilterStrength?.let { videoPlayerMpvFilterStrength = it }
        configs.videoPlayerMpvFilterCustom?.let { videoPlayerMpvFilterCustom = it }
        configs.videoPlayerHeaders?.let { videoPlayerHeaders = it }
        configs.videoPlayerLoadTimeout?.let { videoPlayerLoadTimeout = it }
        configs.webViewLoadTimeout?.let { webViewLoadTimeout = it }
        configs.webViewLoadingStyle?.let { webViewLoadingStyle = it }
        configs.webViewResolution?.let { webViewResolution = it }
        configs.webViewUaPreset?.let { webViewUaPreset = it }
        configs.webViewLoadImage?.let { webViewLoadImage = it }
        configs.webViewLayerAccel?.let { webViewLayerAccel = it }
        configs.videoPlayerBufferTime?.let { videoPlayerBufferTime = it }
        configs.videoPlayerStallRetryTimeout?.let { videoPlayerStallRetryTimeout = it }
        configs.videoPlayerRealTimeASR?.let { videoPlayerRealTimeASR = it }
        configs.videoPlayerASRModel?.let { videoPlayerASRModel = it }
        configs.videoPlayerASRTranslationEngine?.let { videoPlayerASRTranslationEngine = it }
        configs.videoPlayerASRTranslationTargetLang?.let { videoPlayerASRTranslationTargetLang = it }
        configs.videoPlayerASRTranslationTencentSecretId?.let { videoPlayerASRTranslationTencentSecretId = it }
        configs.videoPlayerASRTranslationTencentSecretKey?.let { videoPlayerASRTranslationTencentSecretKey = it }
        configs.videoPlayerASRTranslationBaiduAppId?.let { videoPlayerASRTranslationBaiduAppId = it }
        configs.videoPlayerASRTranslationBaiduSecretKey?.let { videoPlayerASRTranslationBaiduSecretKey = it }
        configs.videoPlayerASRTranslationMTranServerUrl?.let { videoPlayerASRTranslationMTranServerUrl = it }
        configs.videoPlayerASRTranslationMTranServerToken?.let { videoPlayerASRTranslationMTranServerToken = it }
        configs.videoPlayerASRTranslationYoudaoAppKey?.let { videoPlayerASRTranslationYoudaoAppKey = it }
        configs.videoPlayerASRTranslationYoudaoAppSecret?.let { videoPlayerASRTranslationYoudaoAppSecret = it }
        configs.videoPlayerASRTranslationMicrosoftKey?.let { videoPlayerASRTranslationMicrosoftKey = it }
        configs.videoPlayerASRTranslationMicrosoftRegion?.let { videoPlayerASRTranslationMicrosoftRegion = it }
        configs.videoPlayerASRTranslationFontScale?.let {
            videoPlayerASRTranslationFontScale = it.coerceIn(0.5f, 2f)
        }
        configs.videoPlayerASRTranslationHideOriginal?.let { videoPlayerASRTranslationHideOriginal = it }
        configs.videoPlayerASRTranslationColor?.let { videoPlayerASRTranslationColor = it }
        configs.videoPlayerASRTranslationPosition?.let {
            if (it == "above" || it == "below") videoPlayerASRTranslationPosition = it
        }
        configs.videoPlayerASRTranslationLlmEndpoint?.let { videoPlayerASRTranslationLlmEndpoint = it }
        configs.videoPlayerASRTranslationLlmProtocol?.let {
            if (it == "anthropic" || it == "openai_completion" || it == "openai_response") {
                videoPlayerASRTranslationLlmProtocol = it
            }
        }
        configs.videoPlayerASRTranslationLlmApiKey?.let { videoPlayerASRTranslationLlmApiKey = it }
        configs.videoPlayerASRTranslationLlmModel?.let { videoPlayerASRTranslationLlmModel = it }
        configs.videoPlayerASRTranslationLlmUa?.let { videoPlayerASRTranslationLlmUa = it }
        configs.videoPlayerASRTranslationLlmThinking?.let {
            if (it == "off" || it == "low" || it == "medium" || it == "high") {
                videoPlayerASRTranslationLlmThinking = it
            }
        }
        configs.videoPlayerASRMode?.let { videoPlayerASRMode = it }
        configs.videoPlayerASRLeadTimeMs?.let { videoPlayerASRLeadTimeMs = it.coerceIn(0, 10_000) }
        configs.videoPlayerASRAutoStreamingFallback?.let { videoPlayerASRAutoStreamingFallback = it }
        configs.videoPlayerASRSilenceThresholdMs?.let { videoPlayerASRSilenceThresholdMs = it.coerceIn(100, 2_000) }
        configs.videoPlayerASRVadType?.let { videoPlayerASRVadType = it }
        configs.videoPlayerASRGeminiApiKey?.let { videoPlayerASRGeminiApiKey = it }
        configs.videoPlayerASRGeminiEndpoint?.let { videoPlayerASRGeminiEndpoint = it }
        configs.videoPlayerASRAliyunApiKey?.let { videoPlayerASRAliyunApiKey = it }
        configs.videoPlayerASRAliyunEndpoint?.let { videoPlayerASRAliyunEndpoint = it }
        configs.videoPlayerASRSonioxApiKey?.let { videoPlayerASRSonioxApiKey = it }
        configs.videoPlayerDisplayMode?.let { videoPlayerDisplayMode = it }
        configs.globalVideoPlayerForceSoftDecode?.let { globalVideoPlayerForceSoftDecode = it }
        configs.globalVideoPlayerMedia3SoftDecodeAudioOnly?.let { globalVideoPlayerMedia3SoftDecodeAudioOnly = it }
        configs.globalVideoPlayerSuperResolution?.let { globalVideoPlayerSuperResolution = it }
        configs.globalVideoPlayerFrameInterpolation?.let { globalVideoPlayerFrameInterpolation = it }
        configs.globalVideoPlayerSuperResolutionMode?.let { globalVideoPlayerSuperResolutionMode = it }
        configs.globalVideoPlayerFrameInterpolationMode?.let { globalVideoPlayerFrameInterpolationMode = it }
        configs.globalVideoPlayerInterpolationTargetFps?.let {
            globalVideoPlayerInterpolationTargetFps = it
        }
        configs.globalVideoPlayerAiExecutionBackend?.let {
            globalVideoPlayerAiExecutionBackend = it
        }
        configs.videoPlayerStopPreviousMediaItem?.let { videoPlayerStopPreviousMediaItem = it }
        configs.videoPlayerSeekToMode?.let { videoPlayerSeekToMode = it }
        configs.videoPlayerEpgTimeline?.let { videoPlayerEpgTimeline = it }
        configs.videoPlayerSkipMultipleFramesOnSameVSync?.let { videoPlayerSkipMultipleFramesOnSameVSync = it }
        configs.videoPlayerFitFrameRate?.let { videoPlayerFitFrameRate = it }
        configs.videoPlayerFrameRateFallback?.let { videoPlayerFrameRateFallback = it }
        configs.videoPlayerApplyBetterDetection?.let { videoPlayerApplyBetterDetection = it }
        configs.videoPlayerExtractHeaderFromLink?.let { videoPlayerExtractHeaderFromLink = it }
        configs.videoPlayerDecoderConfig?.let { videoPlayerDecoderConfig = it }
        configs.videoPlayerDecoderConfigRegexList?.let { videoPlayerDecoderConfigRegexList = it }
        configs.videoPlayerMedia3Tunneled?.let { videoPlayerMedia3Tunneled = it }
        configs.videoPlayerSurfaceRecreateCompat?.let { videoPlayerSurfaceRecreateCompat = it }
        configs.videoPlayerAudioScreensaver?.let { videoPlayerAudioScreensaver = it }
        configs.videoPlayerAacPrefer?.let { videoPlayerAacPrefer = it }
        configs.videoPlayerVolume?.let { videoPlayerVolume = it }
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
        val appBootSilentService: Boolean? = null,
        val appPipEnable: Boolean? = null,
        val appBackgroundPlayEnable: Boolean? = null,
        val castReceiverEnabled: Boolean? = null,
        val castDeviceName: String? = null,
        val mcpEnable: Boolean? = null,
        val mcpToken: String? = null,
        val mcpPermissionLevel: McpPermissionLevel? = null,
        val mcpShowNotice: Boolean? = null,
        val appLastLatestVersion: String? = null,
        val cachePathExternal: Boolean? = null,
        val appAgreementAgreed: Boolean? = null,
        val appStartupScreen: String? = null,
        val debugDeveloperMode: Boolean? = null,
        val debugShowFps: Boolean? = null,
        val debugShowVideoPlayerMetadata: Boolean? = null,
        val debugShowLayoutGrids: Boolean? = null,
        val iptvSourceCacheTime: Long? = null,
        val iptvSourceCurrentIdx: Int? = null,
        val iptvSourceList: IptvSourceList? = null,
        val pythonServiceList: PythonServiceList? = null,
        val iptvChannelGroupHiddenList: Set<String>? = null,
        val iptvChannelHiddenList: Set<String>? = null,
        val iptvChannelGroupEncrypted: Boolean? = null,
        val iptvChannelGroupConfigEnable: Boolean? = null,
        val iptvHybridMode: IptvHybridMode? = null,
        val iptvHybridYangshipinCookie: String? = null,
        val iptvSimilarChannelMerge: Boolean? = null,
        val iptvChannelLogoProvider: String? = null,
        val iptvChannelNameAlias: String? = null,
        val iptvChannelLogoOverride: Boolean? = null,
        val iptvPLTVToTVOD: Boolean? = null,
        val iptvChannelFavoriteEnable: Boolean? = null,
        val iptvChannelHistoryEnable: Boolean? = null,
        val iptvChannelFavoriteListVisible: Boolean? = null,
        val iptvChannelHistoryListVisible: Boolean? = null,
        val iptvChannelFavoriteList: ChannelFavoriteList? = null,
        val iptvChannelFusionList: ChannelFusionList? = null,
        val iptvChannelHistoryList: ChannelList? = null,
        val iptvChannelLastPlay: Channel? = null,
        val iptvChannelLastPlayLineIdx: Int? = null,
        val iptvChannelLinePlayableHostList: Set<String>? = null,
        val iptvChannelLinePlayableUrlList: Set<String>? = null,
        val iptvChannelChangeListLoop: Boolean? = null,
        val iptvChannelChangeCrossGroup: Boolean? = null,
        val iptvChannelChangeShowInfoPanel: Boolean? = null,
        val iptvChannelChangeBlackScreen: Boolean? = null,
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
        val uiShowReplayBadge: Boolean? = null,
        val uiShowChannelLogo: Boolean? = null,
        val uiShowChannelPreview: Boolean? = null,
        val channelPreviewParallelCount: Int? = null,
        val uiLazyRender: Boolean? = null,
        val uiLazyRenderParallelCount: Int? = null,
        val uiLazyRenderInterval: Long? = null,
        val uiListAnimation: Boolean? = null,
        val uiUseClassicPanelScreen: Boolean? = null,
        val uiEpgGuideVideoBackground: Boolean? = null,
        val uiClassicShowSourceList: Boolean? = null,
        val uiClassicShowChannelInfo: Boolean? = null,
        val uiClassicShowChannelNo: Boolean? = null,
        val uiClassicShowAllChannels: Boolean? = null,
        val uiDensityScaleRatio: Float? = null,
        val uiFontScaleRatio: Float? = null,
        val uiScreenOrientation: UiScreenOrientation? = null,
        val uiVideoPlayerSubtitle: @Contextual VideoPlayerSubtitleStyle? = null,
        val uiTimeShowMode: UiTimeShowMode? = null,
        val uiFocusOptimize: Boolean? = null,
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
        val gestureZoneLeftUp: KeyDownAction? = null,
        val gestureZoneLeftDown: KeyDownAction? = null,
        val gestureZoneMiddleUp: KeyDownAction? = null,
        val gestureZoneMiddleDown: KeyDownAction? = null,
        val gestureZoneRightUp: KeyDownAction? = null,
        val gestureZoneRightDown: KeyDownAction? = null,
        val updateForceRemind: Boolean? = null,
        val updateChannel: String? = null,
        val githubMirror: String? = null,
        val globalVideoPlayerCore: VideoPlayerCore? = null,
        val globalVideoPlayerForceSoftDecode: Boolean? = null,
        val globalVideoPlayerMedia3SoftDecodeAudioOnly: Boolean? = null,
        val globalVideoPlayerSuperResolution: Boolean? = null,
        val globalVideoPlayerSuperResolutionMode: VideoPlayerSuperResolutionMode? = null,
        val globalVideoPlayerFrameInterpolation: Boolean? = null,
        val globalVideoPlayerFrameInterpolationMode: VideoPlayerFrameInterpolationMode? = null,
        val globalVideoPlayerInterpolationTargetFps: VideoPlayerInterpolationTargetFps? = null,
        val globalVideoPlayerAiExecutionBackend: VideoPlayerAiExecutionBackend? = null,
        val webViewCore: WebViewCore? = null,
        val replaceSystemWebView: Boolean? = null,
        val videoPlayerRenderMode: VideoPlayerRenderMode? = null,
        val videoPlayerRtspTransport: RtspTransport? = null,
        val videoPlayerUserAgent: String? = null,
        val videoPlayerMpvFilterPreset: MpvFilterPreset? = null,
        val videoPlayerMpvFilterStrength: MpvFilterStrength? = null,
        val videoPlayerMpvFilterCustom: String? = null,
        val videoPlayerHeaders: String? = null,
        val videoPlayerLoadTimeout: Long? = null,
        val webViewLoadTimeout: Long? = null,
        val webViewLoadingStyle: Int? = null,
        val webViewResolution: Int? = null,
        val webViewUaPreset: Int? = null,
        val webViewLoadImage: Boolean? = null,
        val webViewLayerAccel: Int? = null,
        val videoPlayerBufferTime: Long? = null,
        val videoPlayerStallRetryTimeout: Long? = null,
        val videoPlayerRealTimeASR: Boolean? = null,
        val videoPlayerASRModel: String? = null,
        val videoPlayerASRTranslationEngine: String? = null,
        val videoPlayerASRTranslationTargetLang: String? = null,
        val videoPlayerASRTranslationTencentSecretId: String? = null,
        val videoPlayerASRTranslationTencentSecretKey: String? = null,
        val videoPlayerASRTranslationBaiduAppId: String? = null,
        val videoPlayerASRTranslationBaiduSecretKey: String? = null,
        val videoPlayerASRTranslationMTranServerUrl: String? = null,
        val videoPlayerASRTranslationMTranServerToken: String? = null,
        val videoPlayerASRTranslationYoudaoAppKey: String? = null,
        val videoPlayerASRTranslationYoudaoAppSecret: String? = null,
        val videoPlayerASRTranslationMicrosoftKey: String? = null,
        val videoPlayerASRTranslationMicrosoftRegion: String? = null,
        val videoPlayerASRTranslationFontScale: Float? = null,
        val videoPlayerASRTranslationHideOriginal: Boolean? = null,
        val videoPlayerASRTranslationColor: Int? = null,
        val videoPlayerASRTranslationPosition: String? = null,
        val videoPlayerASRTranslationLlmEndpoint: String? = null,
        val videoPlayerASRTranslationLlmProtocol: String? = null,
        val videoPlayerASRTranslationLlmApiKey: String? = null,
        val videoPlayerASRTranslationLlmModel: String? = null,
        val videoPlayerASRTranslationLlmUa: String? = null,
        val videoPlayerASRTranslationLlmThinking: String? = null,
        val videoPlayerASRMode: ASRMode? = null,
        val videoPlayerASRLeadTimeMs: Int? = null,
        val videoPlayerASRAutoStreamingFallback: Boolean? = null,
        val videoPlayerASRSilenceThresholdMs: Int? = null,
        val videoPlayerASRVadType: String? = null,
        val videoPlayerASRGeminiApiKey: String? = null,
        val videoPlayerASRGeminiEndpoint: String? = null,
        val videoPlayerASRAliyunApiKey: String? = null,
        val videoPlayerASRAliyunEndpoint: String? = null,
        val videoPlayerASRSonioxApiKey: String? = null,
        val videoPlayerDisplayMode: VideoPlayerDisplayMode? = null,
        val videoPlayerForceSoftDecode: Boolean? = null,
        val videoPlayerStopPreviousMediaItem: Boolean? = null,
        val videoPlayerSeekToMode: VideoPlayerSeekToMode? = null,
        val videoPlayerEpgTimeline: Boolean? = null,
        val videoPlayerSkipMultipleFramesOnSameVSync: Boolean? = null,
        val videoPlayerFitFrameRate: Boolean? = null,
        val videoPlayerFrameRateFallback: VideoPlayerFrameRateFallback? = null,
        val videoPlayerApplyBetterDetection: Boolean? = null,
        val videoPlayerExtractHeaderFromLink: Boolean? = null,
        val videoPlayerDecoderConfig: Int? = null,
        val videoPlayerDecoderConfigRegexList: VideoPlayerDecoderConfigList? = null,
        val videoPlayerMedia3Tunneled: Boolean? = null,
        val videoPlayerSurfaceRecreateCompat: Boolean? = null,
        val videoPlayerAudioScreensaver: Boolean? = null,
        val videoPlayerAacPrefer: Boolean? = null,
        val videoPlayerVolume: Int? = null,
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
            // 方向是设备相关设置，云同步不能把手机的「竖屏」带到电视上
            uiScreenOrientation = null,
            globalVideoPlayerCore = null,
            webViewCore = null,
            replaceSystemWebView = null,
            iptvChannelHistoryList = null,
            // themeColor = null,
            // iptvChannelFavoriteList = null,
            globalVideoPlayerForceSoftDecode = null,
            globalVideoPlayerMedia3SoftDecodeAudioOnly = null,
            // Media3 隧道解码依赖设备解码器，属于设备本地配置
            videoPlayerMedia3Tunneled = null,
            // 换面重建解码器的默认值由本机解码器名单决定，属于设备本地配置
            videoPlayerSurfaceRecreateCompat = null,
            globalVideoPlayerSuperResolution = null,
            globalVideoPlayerSuperResolutionMode = null,
            globalVideoPlayerFrameInterpolation = null,
            globalVideoPlayerFrameInterpolationMode = null,
            globalVideoPlayerInterpolationTargetFps = null,
            globalVideoPlayerAiExecutionBackend = null,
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
            // ASR 语音识别设置为设备本地配置，不参与云同步
            videoPlayerRealTimeASR = null,
            videoPlayerASRModel = null,
            videoPlayerASRTranslationEngine = null,
            videoPlayerASRTranslationTargetLang = null,
            videoPlayerASRTranslationTencentSecretId = null,
            videoPlayerASRTranslationTencentSecretKey = null,
            videoPlayerASRTranslationBaiduAppId = null,
            videoPlayerASRTranslationBaiduSecretKey = null,
            videoPlayerASRTranslationMTranServerUrl = null,
            videoPlayerASRTranslationMTranServerToken = null,
            videoPlayerASRTranslationYoudaoAppKey = null,
            videoPlayerASRTranslationYoudaoAppSecret = null,
            videoPlayerASRTranslationMicrosoftKey = null,
            videoPlayerASRTranslationMicrosoftRegion = null,
            videoPlayerASRTranslationLlmEndpoint = null,
            videoPlayerASRTranslationLlmProtocol = null,
            videoPlayerASRTranslationLlmApiKey = null,
            videoPlayerASRTranslationLlmModel = null,
            videoPlayerASRTranslationLlmUa = null,
            videoPlayerASRTranslationLlmThinking = null,
            videoPlayerASRMode = null,
            videoPlayerASRLeadTimeMs = null,
            videoPlayerASRAutoStreamingFallback = null,
            videoPlayerASRSilenceThresholdMs = null,
            videoPlayerASRVadType = null,
            videoPlayerASRGeminiApiKey = null,
            videoPlayerASRGeminiEndpoint = null,
            videoPlayerASRAliyunApiKey = null,
            videoPlayerASRAliyunEndpoint = null,
            videoPlayerASRSonioxApiKey = null,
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

/**
 * 旧版全屏滑动一个区域只有一个竖向操作，拆成上滑/下滑两个绑定后按旧值迁移：
 * 亮度、音量跟手连续调节，换台上滑下一频道、下滑上一频道。
 */
private fun legacyGestureZoneAction(legacyKey: Configs.KEY, isUp: Boolean, default: KeyDownAction): KeyDownAction {
    if (!SP.contains(legacyKey.name)) return default
    // 旧值：0 亮度、1 音量、2 换台、3 无操作
    return when (SP.getInt(legacyKey.name, -1)) {
        0 -> if (isUp) KeyDownAction.BrightnessUp else KeyDownAction.BrightnessDown
        1 -> if (isUp) KeyDownAction.VolumeUp else KeyDownAction.VolumeDown
        2 -> if (isUp) KeyDownAction.ChangeCurrentChannelToNext else KeyDownAction.ChangeCurrentChannelToPrev
        else -> KeyDownAction.NoAction
    }
}
