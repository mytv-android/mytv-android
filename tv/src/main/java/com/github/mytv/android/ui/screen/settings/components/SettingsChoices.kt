package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import com.github.mytv.android.R
import com.github.mytv.android.sync.CloudSyncProvider
import com.github.mytv.android.ui.screen.Screens
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerDisplayMode
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerSeekToMode
import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeLibraryManager
import com.github.mytv.android.ui.screensold.videoplayer.player.translation.LLMTranslationEngine
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.OrientationPolicy
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.util.utils.M3u8AnalysisUtil
import com.github.mytv.core.util.utils.humanizeMs
import com.github.mytv.core.util.utils.setLanguage
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import com.github.mytv.core.data.network.GithubMirror

/**
 * 单选设置的一个选项。[description] 是一行说明（选择面板、电视聚焦展开时显示）；
 * [illustration] 是选择面板里放在文字前的示意图（如画面比例），参数是这一行当前的强调色（聚焦与否不同）。
 */
@Immutable
data class SettingsChoiceOption(
    val label: String,
    val description: String? = null,
    val illustration: (@Composable (accent: Color) -> Unit)? = null,
)

/**
 * 一个单选设置：选项、当前选中下标（-1 = 当前值不在选项里，如面板 / 旧版本写入的自定义值）、
 * 当前值文字（行内取值胶囊 / 竖屏第三行用）、选中回调（已包含原子页路由里除返回以外的全部副作用）。
 * 2~4 个短选项交给 [SettingsChoiceItem]（行内按钮组），更多的交给 [SettingsPickerItem]（选择面板）。
 */
@Stable
class SettingsChoice(
    val options: List<SettingsChoiceOption>,
    val selectedIndex: Int,
    val valueLabel: String,
    val onSelect: (index: Int) -> Unit,
)

/** [values] 与 [options] 一一对应；当前值不在 [values] 里时下标为 -1，取值文字用 [fallbackLabel] */
private fun <T> settingsChoice(
    values: List<T>,
    options: List<SettingsChoiceOption>,
    current: T,
    fallbackLabel: String = current.toString(),
    onSelect: (T) -> Unit,
): SettingsChoice {
    val selectedIndex = values.indexOf(current)
    return SettingsChoice(
        options = options,
        selectedIndex = selectedIndex,
        valueLabel = options.getOrNull(selectedIndex)?.label ?: fallbackLabel,
        onSelect = { index -> values.getOrNull(index)?.let(onSelect) },
    )
}

private fun labelOptions(labels: List<String>) = labels.map { SettingsChoiceOption(it) }

// ---------------------------------------------------------------- 通用

/** 界面语言（原「语言」子页）：切换后重建界面 */
@Composable
fun appLanguageChoice(): SettingsChoice {
    val context = LocalContext.current
    // 当前生效的界面语言（跟随系统时取系统语言）
    val currentLocale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0]
    val tags = listOf("zh-Hans", "en", "ar")
    val labels = listOf("简体中文", "English", "العربية")
    val selectedIndex = tags.indexOfFirst { Locale.forLanguageTag(it).language == currentLocale?.language }
    return SettingsChoice(
        options = labelOptions(labels),
        selectedIndex = selectedIndex,
        valueLabel = labels.getOrNull(selectedIndex) ?: currentLocale?.displayLanguage.orEmpty(),
        onSelect = { index -> setLanguage(context, tags[index]) },
    )
}

/** 打开应用时进入（原「启动页面」子页） */
@Composable
fun appStartupScreenChoice(): SettingsChoice {
    val values = listOf(
        Screens.Dashboard, Screens.Live, Screens.EpgGuide, Screens.Channels,
        Screens.Favorites, Screens.Search, Screens.MultiView,
    ).map { it.name }
    val labels = listOf(
        stringResource(R.string.ui_dashboard_module_dashboard),
        stringResource(R.string.ui_dashboard_module_live),
        stringResource(R.string.ui_dashboard_module_epg_guide),
        stringResource(R.string.ui_dashboard_module_all_channels),
        stringResource(R.string.ui_dashboard_module_favorites),
        stringResource(R.string.ui_dashboard_module_search),
        stringResource(R.string.ui_dashboard_module_multi_view),
    )
    return settingsChoice(values, labelOptions(labels), Configs.appStartupScreen) { Configs.appStartupScreen = it }
}

// ---------------------------------------------------------------- 订阅源 / 节目单

/** 订阅源缓存时间：0~23 小时、1~15 天、永久 */
@Composable
fun iptvSourceCacheTimeChoice(): SettingsChoice {
    val values = (0..<24).map { it * 1000L * 60 * 60 }
        .plus((1..15).map { it * 1000L * 60 * 60 * 24 })
        .plus(Long.MAX_VALUE)
    val none = stringResource(R.string.ui_subscription_source_cache_time_none)
    val forever = stringResource(R.string.ui_subscription_source_cache_time_forever)
    val label = { time: Long ->
        when (time) {
            0L -> none
            Long.MAX_VALUE -> forever
            else -> time.humanizeMs()
        }
    }
    val current = Configs.iptvSourceCacheTime
    return settingsChoice(values, labelOptions(values.map(label)), current, label(current)) {
        Configs.iptvSourceCacheTime = it
    }
}

/** 网页源线路（原「自动添加网页源」）：不添加 / 排在后面 / 排在前面 */
@Composable
fun iptvHybridModeChoice(): SettingsChoice {
    val values = Configs.IptvHybridMode.entries
    val options = values.map { mode ->
        when (mode) {
            Configs.IptvHybridMode.DISABLE -> SettingsChoiceOption(
                stringResource(R.string.settings_choice_hybrid_none),
                stringResource(R.string.ui_hybrid_mode_disable_auto_add_web_source),
            )

            Configs.IptvHybridMode.IPTV_FIRST -> SettingsChoiceOption(
                stringResource(R.string.settings_choice_hybrid_after),
                stringResource(R.string.ui_hybrid_mode_auto_add_web_source_to_back),
            )

            Configs.IptvHybridMode.HYBRID_FIRST -> SettingsChoiceOption(
                stringResource(R.string.settings_choice_hybrid_before),
                stringResource(R.string.ui_hybrid_mode_auto_add_web_source_to_front),
            )
        }
    }
    return settingsChoice(values, options, Configs.iptvHybridMode) { Configs.iptvHybridMode = it }
}

/** 节目单刷新时间阈值：启动时刷新 / 0:00~23:00 */
@Composable
fun epgRefreshTimeThresholdChoice(): SettingsChoice {
    val values = (-1..<24).toList()
    val onStartup = stringResource(R.string.epg_loaded_on_Startup)
    val label = { hour: Int -> if (hour < 0) onStartup else "${hour}:00" }
    val current = Configs.epgRefreshTimeThreshold
    return settingsChoice(values, labelOptions(values.map(label)), current, label(current)) {
        Configs.epgRefreshTimeThreshold = it
    }
}

// ---------------------------------------------------------------- 界面

/** 播放时显示时间：不显示 / 一直显示 / 整点 / 半点 */
@Composable
fun uiTimeShowModeChoice(): SettingsChoice {
    val seconds = Constants.UI_TIME_SCREEN_SHOW_DURATION / 1000
    val values = Configs.UiTimeShowMode.entries
    val options = values.map { mode ->
        when (mode) {
            Configs.UiTimeShowMode.HIDDEN -> SettingsChoiceOption(
                stringResource(R.string.settings_choice_time_hidden),
                stringResource(R.string.ui_time_show_hidden),
            )

            Configs.UiTimeShowMode.ALWAYS -> SettingsChoiceOption(
                stringResource(R.string.settings_choice_time_always),
                stringResource(R.string.ui_time_show_always),
            )

            Configs.UiTimeShowMode.EVERY_HOUR -> SettingsChoiceOption(
                stringResource(R.string.ui_time_shows_every_hour),
                stringResource(R.string.ui_time_show_every_hour, seconds),
            )

            Configs.UiTimeShowMode.HALF_HOUR -> SettingsChoiceOption(
                stringResource(R.string.ui_time_shows_half_hour),
                stringResource(R.string.ui_time_show_half_hour, seconds),
            )
        }
    }
    return settingsChoice(values, options, Configs.uiTimeShowMode) { Configs.uiTimeShowMode = it }
}

/** 屏幕方向：自动 / 横屏 / 竖屏；选中后立即应用到当前 Activity */
@Composable
fun uiScreenOrientationChoice(): SettingsChoice {
    val context = LocalContext.current
    val values = Configs.UiScreenOrientation.entries
    val options = values.map { orientation ->
        when (orientation) {
            Configs.UiScreenOrientation.AUTO -> SettingsChoiceOption(
                stringResource(R.string.ui_screen_orientation_auto),
                stringResource(R.string.ui_screen_orientation_auto_desc),
            )

            Configs.UiScreenOrientation.LANDSCAPE -> SettingsChoiceOption(
                stringResource(R.string.ui_screen_orientation_landscape),
                stringResource(R.string.ui_screen_orientation_landscape_desc),
            )

            Configs.UiScreenOrientation.PORTRAIT -> SettingsChoiceOption(
                stringResource(R.string.ui_screen_orientation_portrait),
                stringResource(R.string.ui_screen_orientation_portrait_desc),
            )
        }
    }
    return settingsChoice(values, options, Configs.uiScreenOrientation) {
        Configs.uiScreenOrientation = it
        OrientationPolicy.applyTo(context)
    }
}

/** 频道预览并行数：1~10；改完同步给 M3U8 分析 */
@Composable
fun channelPreviewParallelCountChoice(): SettingsChoice {
    val values = (1..10).toList()
    return settingsChoice(values, labelOptions(values.map { "$it" }), Configs.channelPreviewParallelCount) {
        Configs.channelPreviewParallelCount = it
        M3u8AnalysisUtil.updateParallelCount()
    }
}

/** 懒渲染每批并行数：1~10 */
@Composable
fun uiLazyRenderParallelCountChoice(): SettingsChoice {
    val values = (1..10).toList()
    return settingsChoice(values, labelOptions(values.map { "$it" }), Configs.uiLazyRenderParallelCount) {
        Configs.uiLazyRenderParallelCount = it
    }
}

/** 懒渲染间隔：关闭 / 50~2000 毫秒 */
@Composable
fun uiLazyRenderIntervalChoice(): SettingsChoice {
    val values = listOf(-1L, 50L, 100L, 200L, 300L, 500L, 1000L, 2000L)
    val off = stringResource(R.string.settings_value_off)
    val label = { ms: Long -> if (ms < 0) off else "${ms}ms" }
    val current = Configs.uiLazyRenderInterval
    return settingsChoice(values, labelOptions(values.map(label)), current, label(current)) {
        Configs.uiLazyRenderInterval = it
    }
}

/** 界面整体缩放：自动 / ×0.5~×2 */
@Composable
fun uiDensityScaleRatioChoice(): SettingsChoice {
    val formatter = rememberScaleFormatter()
    val values = remember { listOf(0f) + (5..20).map { it * 0.1f } }
    val auto = stringResource(R.string.ui_Density_Ratio_adaptive)
    val label = { ratio: Float -> if (ratio == 0f) auto else "×${formatter.format(ratio)}" }
    val current = Configs.uiDensityScaleRatio
    return settingsChoice(values, labelOptions(values.map(label)), current, label(current)) {
        Configs.uiDensityScaleRatio = it
    }
}

/** 界面字体缩放：×0.5~×2 */
@Composable
fun uiFontScaleRatioChoice(): SettingsChoice {
    val formatter = rememberScaleFormatter()
    val values = remember { (5..20).map { it * 0.1f } }
    val label = { ratio: Float -> "×${formatter.format(ratio)}" }
    val current = Configs.uiFontScaleRatio
    return settingsChoice(values, labelOptions(values.map(label)), current, label(current)) {
        Configs.uiFontScaleRatio = it
    }
}

@Composable
private fun rememberScaleFormatter(): DecimalFormat {
    val locale = Locale.getDefault()
    return remember(locale) { DecimalFormat("#.#", DecimalFormatSymbols.getInstance(locale)) }
}

// ---------------------------------------------------------------- 播放

/** 记住每个频道的播放方式（原「记忆播放器和解码配置」）：不记忆 / 按网站 / 按完整地址；改动时清空已有记忆 */
@Composable
fun videoPlayerDecoderConfigChoice(): SettingsChoice {
    val values = listOf(0, 1, 2)
    val options = listOf(
        SettingsChoiceOption(
            stringResource(R.string.settings_choice_decoder_config_none),
            stringResource(R.string.ui_player_view_player_config_none_desc),
        ),
        SettingsChoiceOption(
            stringResource(R.string.settings_choice_decoder_config_host),
            stringResource(R.string.ui_player_view_player_config_host_desc),
        ),
        SettingsChoiceOption(
            stringResource(R.string.settings_choice_decoder_config_url),
            stringResource(R.string.ui_player_view_player_config_url_desc),
        ),
    )
    return settingsChoice(values, options, Configs.videoPlayerDecoderConfig) {
        Configs.videoPlayerDecoderConfig = it
        Configs.videoPlayerDecoderConfigDeviceList = Configs.VideoPlayerDecoderConfigList()
    }
}

/** 播放内核：Media3 / IJK / VLC / FSPlayer / MPV；外置组件未下载时提示下载 */
@Composable
fun videoPlayerCoreChoice(): SettingsChoice {
    val ijkState by NativeLibraryManager.state(NativeComponent.IJK).collectAsState()
    val vlcState by NativeLibraryManager.state(NativeComponent.VLC).collectAsState()
    val fsState by NativeLibraryManager.state(NativeComponent.FSPLAYER).collectAsState()
    val mpvState by NativeLibraryManager.state(NativeComponent.MPV).collectAsState()
    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
        NativeLibraryManager.checkStatus(NativeComponent.FSPLAYER)
        NativeLibraryManager.checkStatus(NativeComponent.MPV)
    }

    val notDownloaded = stringResource(R.string.settings_choice_core_not_downloaded)
    val values = Configs.VideoPlayerCore.entries
    val options = values.map { core ->
        when (core) {
            Configs.VideoPlayerCore.MEDIA3 -> SettingsChoiceOption(
                "Media3",
                stringResource(R.string.ui_video_player_core_media3_desc),
            )

            Configs.VideoPlayerCore.IJK -> SettingsChoiceOption(
                "IJK",
                if (ijkState !is ComponentState.Ready) notDownloaded
                else stringResource(R.string.ui_video_player_core_ijk_desc),
            )

            Configs.VideoPlayerCore.VLC -> SettingsChoiceOption(
                "VLC",
                if (vlcState !is ComponentState.Ready) notDownloaded
                else stringResource(R.string.ui_video_player_core_vlc_desc),
            )

            Configs.VideoPlayerCore.FS -> SettingsChoiceOption(
                "FSPlayer",
                if (fsState !is ComponentState.Ready) notDownloaded
                else stringResource(R.string.ui_video_player_core_fs_desc),
            )

            Configs.VideoPlayerCore.MPV -> SettingsChoiceOption(
                "MPV",
                if (mpvState !is ComponentState.Ready) notDownloaded
                else stringResource(R.string.ui_video_player_core_mpv_desc),
            )
        }
    }
    return settingsChoice(values, options, Configs.globalVideoPlayerCore) { Configs.globalVideoPlayerCore = it }
}

/** 音量均衡：关闭 / 低 / 中 / 高（经 ViewModel 写入） */
@Composable
fun videoPlayerVolumeBalanceChoice(settingsViewModel: SettingsViewModel = settingsVM): SettingsChoice {
    val values = Configs.AudioBalanceLevel.entries
    val options = values.map { level ->
        when (level) {
            Configs.AudioBalanceLevel.Off -> SettingsChoiceOption(
                stringResource(R.string.ui_player_view_volume_balance_level_off),
                stringResource(R.string.ui_player_view_volume_balance_level_off_desc),
            )

            Configs.AudioBalanceLevel.Low -> SettingsChoiceOption(
                stringResource(R.string.ui_player_view_volume_balance_level_low),
                stringResource(R.string.ui_player_view_volume_balance_level_low_desc),
            )

            Configs.AudioBalanceLevel.Medium -> SettingsChoiceOption(
                stringResource(R.string.ui_player_view_volume_balance_level_medium),
                stringResource(R.string.ui_player_view_volume_balance_level_medium_desc),
            )

            Configs.AudioBalanceLevel.High -> SettingsChoiceOption(
                stringResource(R.string.ui_player_view_volume_balance_level_high),
                stringResource(R.string.ui_player_view_volume_balance_level_high_desc),
            )
        }
    }
    return settingsChoice(values, options, settingsViewModel.videoPlayerVolumeBalanceLevel) {
        settingsViewModel.videoPlayerVolumeBalanceLevel = it
    }
}

/** 画面渲染方式：SurfaceView / TextureView / …（枚举自带名称） */
@Composable
fun videoPlayerRenderModeChoice(): SettingsChoice {
    val values = Configs.VideoPlayerRenderMode.entries
    return settingsChoice(values, labelOptions(values.map { it.label }), Configs.videoPlayerRenderMode) {
        Configs.videoPlayerRenderMode = it
    }
}

/** RTSP 传输协议：TCP / UDP */
@Composable
fun videoPlayerRtspTransportChoice(): SettingsChoice {
    val values = Configs.RtspTransport.entries
    return settingsChoice(values, labelOptions(values.map { it.label }), Configs.videoPlayerRtspTransport) {
        Configs.videoPlayerRtspTransport = it
    }
}

/** MPV 画面滤镜：预设，或自定义表达式（仅 MPV 内核生效） */
@Composable
fun mpvFilterPresetChoice(): SettingsChoice {
    val values = Configs.MpvFilterPreset.entries
    val options = values.map { preset ->
        val (label, description) = when (preset) {
            Configs.MpvFilterPreset.OFF -> stringResource(R.string.settings_mpv_filter_preset_off) to
                stringResource(R.string.settings_mpv_filter_preset_off_desc)

            Configs.MpvFilterPreset.SHARPEN -> stringResource(R.string.settings_mpv_filter_preset_sharpen) to
                stringResource(R.string.settings_mpv_filter_preset_sharpen_desc)

            Configs.MpvFilterPreset.DENOISE -> stringResource(R.string.settings_mpv_filter_preset_denoise) to
                stringResource(R.string.settings_mpv_filter_preset_denoise_desc)

            Configs.MpvFilterPreset.COLOR -> stringResource(R.string.settings_mpv_filter_preset_color) to
                stringResource(R.string.settings_mpv_filter_preset_color_desc)

            Configs.MpvFilterPreset.DEINTERLACE -> stringResource(R.string.settings_mpv_filter_preset_deinterlace) to
                stringResource(R.string.settings_mpv_filter_preset_deinterlace_desc)

            Configs.MpvFilterPreset.CUSTOM -> stringResource(R.string.settings_mpv_filter_preset_custom) to
                stringResource(R.string.settings_mpv_filter_preset_custom_desc)
        }
        SettingsChoiceOption(label, description)
    }
    return settingsChoice(values, options, Configs.videoPlayerMpvFilterPreset) {
        Configs.videoPlayerMpvFilterPreset = it
    }
}

/** MPV 滤镜强度：低 / 中 / 高 */
@Composable
fun mpvFilterStrengthChoice(): SettingsChoice {
    val values = Configs.MpvFilterStrength.entries
    val labels = values.map {
        when (it) {
            Configs.MpvFilterStrength.LOW -> stringResource(R.string.settings_mpv_filter_strength_low)
            Configs.MpvFilterStrength.MEDIUM -> stringResource(R.string.settings_mpv_filter_strength_medium)
            Configs.MpvFilterStrength.HIGH -> stringResource(R.string.settings_mpv_filter_strength_high)
        }
    }
    return settingsChoice(values, labelOptions(labels), Configs.videoPlayerMpvFilterStrength) {
        Configs.videoPlayerMpvFilterStrength = it
    }
}

/** 画面比例（原「全局显示模式」）：每项带一行说明和比例示意图 */
@Composable
fun videoPlayerDisplayModeChoice(): SettingsChoice {
    val values = VideoPlayerDisplayMode.entries
    val options = values.map { mode ->
        SettingsChoiceOption(
            label = when (mode) {
                VideoPlayerDisplayMode.ORIGINAL -> stringResource(R.string.settings_choice_display_original)
                VideoPlayerDisplayMode.FILL -> stringResource(R.string.settings_choice_display_fill)
                VideoPlayerDisplayMode.CROP -> stringResource(R.string.settings_choice_display_crop)
                else -> mode.label
            },
            description = when (mode) {
                VideoPlayerDisplayMode.ORIGINAL -> stringResource(R.string.settings_choice_display_original_desc)
                VideoPlayerDisplayMode.FILL -> stringResource(R.string.settings_choice_display_fill_desc)
                VideoPlayerDisplayMode.CROP -> stringResource(R.string.settings_choice_display_crop_desc)
                VideoPlayerDisplayMode.FOUR_THREE -> stringResource(R.string.settings_choice_display_4_3_desc)
                VideoPlayerDisplayMode.SIXTEEN_NINE -> stringResource(R.string.settings_choice_display_16_9_desc)
                VideoPlayerDisplayMode.WIDE -> stringResource(R.string.settings_choice_display_wide_desc)
            },
            illustration = DisplayModeIllustrations[mode],
        )
    }
    return settingsChoice(values, options, Configs.videoPlayerDisplayMode) { Configs.videoPlayerDisplayMode = it }
}

/** 回看拖动方式（原「SeekTo 方式」）：重新请求地址 / 播放器内跳转。原子页里的「EPG 时间轴」开关不在此列 */
@Composable
fun videoPlayerSeekToModeChoice(): SettingsChoice {
    val values = VideoPlayerSeekToMode.entries
    val options = values.map { mode ->
        when (mode) {
            VideoPlayerSeekToMode.RELOAD_URL -> SettingsChoiceOption(stringResource(R.string.settings_choice_seek_reload))
            VideoPlayerSeekToMode.SEEK_TO -> SettingsChoiceOption(stringResource(R.string.settings_choice_seek_player))
        }
    }
    return settingsChoice(values, options, Configs.videoPlayerSeekToMode) { Configs.videoPlayerSeekToMode = it }
}

/** 识别不到帧率时使用（原「兜底刷新率」）：系统默认 / 50 / 59.94 / 60 Hz */
@Composable
fun videoPlayerFrameRateFallbackChoice(): SettingsChoice {
    val values = Configs.VideoPlayerFrameRateFallback.entries
    val options = values.map { fallback ->
        SettingsChoiceOption(
            label = stringResource(fallback.labelResId),
            description = when (fallback) {
                Configs.VideoPlayerFrameRateFallback.SYSTEM_DEFAULT ->
                    stringResource(R.string.ui_player_view_frame_rate_fallback_system_desc)

                Configs.VideoPlayerFrameRateFallback.HZ_50 ->
                    stringResource(R.string.ui_player_view_frame_rate_fallback_50_desc)

                Configs.VideoPlayerFrameRateFallback.HZ_59_94 ->
                    stringResource(R.string.ui_player_view_frame_rate_fallback_59_94_desc)

                Configs.VideoPlayerFrameRateFallback.HZ_60 ->
                    stringResource(R.string.ui_player_view_frame_rate_fallback_60_desc)
            },
        )
    }
    return settingsChoice(values, options, Configs.videoPlayerFrameRateFallback) {
        Configs.videoPlayerFrameRateFallback = it
    }
}

private val LoadTimeoutValues = listOf(1, 2, 3, 4, 5, 10, 15, 20, 25, 30, 45, 60).map { it.toLong() * 1000 }

/** 多久打不开就换线路（原「加载超时」）：1~60 秒 */
@Composable
fun videoPlayerLoadTimeoutChoice(): SettingsChoice {
    val current = Configs.videoPlayerLoadTimeout
    return settingsChoice(
        LoadTimeoutValues,
        labelOptions(LoadTimeoutValues.map { it.humanizeMs() }),
        current,
        current.humanizeMs(),
    ) { Configs.videoPlayerLoadTimeout = it }
}

/** 画面卡住时自动重连（原「停滞重试」）：关闭 / 3~60 秒 */
@Composable
fun videoPlayerStallRetryChoice(): SettingsChoice {
    val values = listOf(0, 3, 5, 8, 10, 15, 20, 30, 45, 60).map { it.toLong() * 1000 }
    val off = stringResource(R.string.ui_player_view_stall_retry_off)
    val label = { timeout: Long -> if (timeout <= 0) off else timeout.humanizeMs() }
    val current = Configs.videoPlayerStallRetryTimeout
    return settingsChoice(values, labelOptions(values.map(label)), current, label(current)) {
        Configs.videoPlayerStallRetryTimeout = it
    }
}

// ---------------------------------------------------------------- 网页源播放

/** 网页内核：系统 WebView / X5 */
@Composable
fun webViewCoreChoice(): SettingsChoice {
    val values = Configs.WebViewCore.entries
    val options = values.map { core ->
        SettingsChoiceOption(
            label = core.label,
            description = when (core) {
                Configs.WebViewCore.SYSTEM -> stringResource(R.string.ui_video_player_webview_core_system_desc)
                Configs.WebViewCore.X5 -> stringResource(R.string.ui_video_player_webview_core_x5_desc)
            },
        )
    }
    return settingsChoice(values, options, Configs.webViewCore) { Configs.webViewCore = it }
}

/** 网页源加载超时：1~60 秒 */
@Composable
fun webViewLoadTimeoutChoice(): SettingsChoice {
    val current = Configs.webViewLoadTimeout
    return settingsChoice(
        LoadTimeoutValues,
        labelOptions(LoadTimeoutValues.map { it.humanizeMs() }),
        current,
        current.humanizeMs(),
    ) { Configs.webViewLoadTimeout = it }
}

/** 网页加载样式：默认网页 / 只显示百分比 / 只显示黑屏 */
@Composable
fun webViewLoadingStyleChoice(): SettingsChoice {
    val labels = listOf(
        stringResource(R.string.ui_webview_loading_style_normal),
        stringResource(R.string.ui_webview_loading_style_percent),
        stringResource(R.string.ui_webview_loading_style_black),
    )
    return settingsChoice(listOf(0, 1, 2), labelOptions(labels), Configs.webViewLoadingStyle) {
        Configs.webViewLoadingStyle = it
    }
}

/** 网页分辨率：自动 / 全分辨率 / 75% / 50% */
@Composable
fun webViewResolutionChoice(): SettingsChoice {
    val labels = listOf(
        stringResource(R.string.ui_webview_resolution_auto),
        stringResource(R.string.ui_webview_resolution_full),
        stringResource(R.string.ui_webview_resolution_p75),
        stringResource(R.string.ui_webview_resolution_p50),
    )
    return settingsChoice(listOf(0, 1, 2, 3), labelOptions(labels), Configs.webViewResolution) {
        Configs.webViewResolution = it
    }
}

/** 网页 UA 预设：系统 / Windows / macOS / iPad */
@Composable
fun webViewUaPresetChoice(): SettingsChoice {
    val labels = listOf(
        stringResource(R.string.ui_webview_ua_system),
        stringResource(R.string.ui_webview_ua_windows),
        stringResource(R.string.ui_webview_ua_macos),
        stringResource(R.string.ui_webview_ua_ipad),
    )
    return settingsChoice(listOf(0, 1, 2, 3), labelOptions(labels), Configs.webViewUaPreset) {
        Configs.webViewUaPreset = it
    }
}

/** 网页图层加速：关 / 硬件 / 软件 */
@Composable
fun webViewLayerAccelChoice(): SettingsChoice {
    val labels = listOf(
        stringResource(R.string.ui_webview_layer_off),
        stringResource(R.string.ui_webview_layer_hardware),
        stringResource(R.string.ui_webview_layer_software),
    )
    return settingsChoice(listOf(0, 1, 2), labelOptions(labels), Configs.webViewLayerAccel) {
        Configs.webViewLayerAccel = it
    }
}

// ---------------------------------------------------------------- 字幕翻译

/** 字幕翻译引擎：未设置 / 腾讯 / 百度 / MTranServer / 有道 / Google / 微软 / LLM */
@Composable
fun translationEngineChoice(): SettingsChoice {
    val values = listOf("", "tencent", "baidu", "mtranserver", "youdao", "google", "microsoft", "llm")
    val labels = listOf(
        stringResource(R.string.ui_player_view_asr_translation_not_configured),
        stringResource(R.string.ui_player_view_asr_translation_engine_tencent),
        stringResource(R.string.ui_player_view_asr_translation_engine_baidu),
        stringResource(R.string.ui_player_view_asr_translation_engine_mtranserver),
        stringResource(R.string.ui_player_view_asr_translation_engine_youdao),
        stringResource(R.string.ui_player_view_asr_translation_engine_google),
        stringResource(R.string.ui_player_view_asr_translation_engine_microsoft),
        stringResource(R.string.ui_player_view_asr_translation_engine_llm),
    )
    return settingsChoice(values, labelOptions(labels), Configs.videoPlayerASRTranslationEngine) {
        Configs.videoPlayerASRTranslationEngine = it
    }
}

/** LLM 协议：Anthropic Messages / OpenAI Chat Completions / OpenAI Responses */
@Composable
fun translationLlmProtocolChoice(): SettingsChoice {
    val values = listOf(
        LLMTranslationEngine.PROTOCOL_ANTHROPIC,
        LLMTranslationEngine.PROTOCOL_OPENAI_COMPLETION,
        LLMTranslationEngine.PROTOCOL_OPENAI_RESPONSE,
    )
    val labels = listOf(
        stringResource(R.string.ui_player_view_asr_translation_llm_protocol_anthropic),
        stringResource(R.string.ui_player_view_asr_translation_llm_protocol_openai_completion),
        stringResource(R.string.ui_player_view_asr_translation_llm_protocol_openai_response),
    )
    return settingsChoice(
        values,
        labelOptions(labels),
        Configs.videoPlayerASRTranslationLlmProtocol.ifBlank {
            LLMTranslationEngine.PROTOCOL_OPENAI_COMPLETION
        },
    ) { Configs.videoPlayerASRTranslationLlmProtocol = it }
}

/** LLM 思考级别：关闭 / 低 / 中 / 高 */
@Composable
fun translationLlmThinkingChoice(): SettingsChoice {
    val values = listOf(
        LLMTranslationEngine.THINKING_OFF,
        LLMTranslationEngine.THINKING_LOW,
        LLMTranslationEngine.THINKING_MEDIUM,
        LLMTranslationEngine.THINKING_HIGH,
    )
    val labels = listOf(
        stringResource(R.string.ui_player_view_asr_translation_llm_thinking_off),
        stringResource(R.string.ui_player_view_asr_translation_llm_thinking_low),
        stringResource(R.string.ui_player_view_asr_translation_llm_thinking_medium),
        stringResource(R.string.ui_player_view_asr_translation_llm_thinking_high),
    )
    return settingsChoice(
        values,
        labelOptions(labels),
        Configs.videoPlayerASRTranslationLlmThinking.ifBlank { LLMTranslationEngine.THINKING_OFF },
    ) { Configs.videoPlayerASRTranslationLlmThinking = it }
}

/** 字幕翻译目标语言（各语言用自己的写法）；未设置按英语 */
@Composable
fun translationTargetLangChoice(): SettingsChoice {
    val values = listOf("en", "zh", "ja", "ko", "fr", "de", "es", "ru", "pt", "it", "th", "vi", "id", "ms", "ar", "yue")
    val labels = listOf(
        "English", "中文", "日本語", "한국어", "Français", "Deutsch", "Español", "Русский",
        "Português", "Italiano", "ไทย", "Tiếng Việt", "Bahasa Indonesia", "Bahasa Melayu", "العربية", "粤语",
    )
    return settingsChoice(
        values,
        labelOptions(labels),
        Configs.videoPlayerASRTranslationTargetLang.ifBlank { "en" },
    ) { Configs.videoPlayerASRTranslationTargetLang = it }
}

/** 译文位置：原文下方（默认）/ 原文上方 */
@Composable
fun translationPositionChoice(): SettingsChoice {
    val values = listOf("below", "above")
    val labels = listOf(
        stringResource(R.string.ui_player_view_asr_translation_position_below),
        stringResource(R.string.ui_player_view_asr_translation_position_above),
    )
    return settingsChoice(values, labelOptions(labels), Configs.videoPlayerASRTranslationPosition) {
        Configs.videoPlayerASRTranslationPosition = it
    }
}

// ---------------------------------------------------------------- 网络 / 更新 / 云同步

/** HTTP 请求重试次数：1~10、15、20、30、40、50 */
@Composable
fun networkRetryCountChoice(): SettingsChoice {
    val values = listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 15L, 20L, 30L, 40L, 50L)
    return settingsChoice(values, labelOptions(values.map { "$it" }), Configs.networkRetryCount) {
        Configs.networkRetryCount = it
    }
}

/** HTTP 请求重试间隔：0~30 秒 */
@Composable
fun networkRetryIntervalChoice(): SettingsChoice {
    val values = listOf(0, 1000, 2000, 3000, 5000, 10000, 15000, 20000, 30000).map { it.toLong() }
    val current = Configs.networkRetryInterval
    return settingsChoice(values, labelOptions(values.map { it.humanizeMs() }), current, current.humanizeMs()) {
        Configs.networkRetryInterval = it
    }
}

/**
 * GitHub 镜像源：自动测速 / 直连 / 单条线路。
 *
 * 只列 2026-11-17 实测可用的线路；选中具体线路时它排在最前，其余线路仍按顺序回退，
 * 一条线路失效不应该让更新与原生组件下载彻底不可用。
 */
@Composable
fun githubMirrorChoice(): SettingsChoice {
    val values = GithubMirror.entries
    val labels = values.map { mirror ->
        when (mirror) {
            GithubMirror.AUTO -> stringResource(R.string.settings_network_github_mirror_auto)
            GithubMirror.DIRECT -> stringResource(R.string.settings_network_github_mirror_direct)
            else -> mirror.label
        }
    }
    val current = GithubMirror.fromName(Configs.githubMirror)
    return settingsChoice(values, labelOptions(labels), current) { Configs.githubMirror = it.name }
}

/** 更新渠道：稳定版本 / 预览版本 / 开发版本；选完立即按新渠道检查更新（[onCheckUpdate] 即 SettingsScreen 的同名参数） */
@Composable
fun updateChannelChoice(onCheckUpdate: () -> Unit): SettingsChoice {
    val values = listOf("stable", "beta", "dev")
    val labels = listOf(
        stringResource(R.string.settings_choice_update_stable),
        stringResource(R.string.settings_choice_update_beta),
        stringResource(R.string.settings_choice_update_dev),
    )
    return settingsChoice(values, labelOptions(labels), Configs.updateChannel) {
        Configs.updateChannel = it
        onCheckUpdate()
    }
}

/** 云同步存到哪里：GitHub Gist / Gitee / 网络链接 / 本地文件 / WebDAV；不能上传的方式带说明 */
@Composable
fun cloudSyncProviderChoice(): SettingsChoice {
    val noPush = stringResource(R.string.settings_choice_cloud_sync_no_push)
    val values = CloudSyncProvider.entries
    val options = values.map { provider ->
        SettingsChoiceOption(provider.label, if (provider.supportPush) null else noPush)
    }
    return settingsChoice(values, options, Configs.cloudSyncProvider) { Configs.cloudSyncProvider = it }
}

// ---------------------------------------------------------------- 画面比例示意图

/** 固定 52×32 的底框里放一个按比例缩放的圆角矩形（底框 44×26 为满） */
@Composable
private fun AspectIllustration(widthFraction: Float, heightFraction: Float, accent: Color) {
    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 32.dp)
            .background(LocalContentColor.current.copy(alpha = 0.1f), RoundedCornerShape(4.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 44.dp * widthFraction, height = 26.dp * heightFraction)
                .background(accent.copy(alpha = 0.85f), RoundedCornerShape(2.dp)),
        )
    }
}

private fun aspectIllustration(widthFraction: Float, heightFraction: Float): @Composable (Color) -> Unit =
    { accent -> AspectIllustration(widthFraction, heightFraction, accent) }

// 顶层常量：每个选项的示意图 lambda 只建一次
private val DisplayModeIllustrations: Map<VideoPlayerDisplayMode, @Composable (Color) -> Unit> = mapOf(
    VideoPlayerDisplayMode.ORIGINAL to aspectIllustration(0.75f, 0.56f),
    VideoPlayerDisplayMode.FILL to aspectIllustration(1f, 1f),
    VideoPlayerDisplayMode.CROP to aspectIllustration(1f, 1f),
    VideoPlayerDisplayMode.FOUR_THREE to aspectIllustration(0.6f, 0.8f),
    VideoPlayerDisplayMode.SIXTEEN_NINE to aspectIllustration(1f, 0.84f),
    VideoPlayerDisplayMode.WIDE to aspectIllustration(1f, 0.6f),
)
