package com.github.mytv.android.ui.screen.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelFusionList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.core.data.entities.subtitle.VideoPlayerSubtitleStyle
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.android.widget.HomeWidgetUpdater
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.SP
import com.github.mytv.core.util.utils.humanizeBytes
import com.github.mytv.android.python.PythonServiceList
import com.github.mytv.android.ui.screen.components.AppThemeDef
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.SpStateRegistry
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsViewModel : ViewModel() {
    private val log = Logger.create("SettingsViewModel")

    /** 订阅源当前索引异常（-1/越界）的告警只打一次，避免 getter 高频调用刷日志 */
    private var warnedInvalidSourceIdx = false

    private var _iptvSourceList by mutableStateOf(Constants.IPTV_SOURCE_LIST)
    var iptvSourceList: IptvSourceList
        get() = if (_iptvSourceList.isEmpty()) {
            Constants.IPTV_SOURCE_LIST
        } else {
            _iptvSourceList
        }
        set(value) {
            _iptvSourceList = value
            // 索引解析统一由 Configs setter 完成：按 name+url 找回当前源，找不到保留原索引，不写入 -1
            Configs.iptvSourceList = value
        }

    var iptvSourceCurrent: IptvSource
        get() {
            val idx = Configs.iptvSourceCurrentIdx
            if (idx in _iptvSourceList.indices) return _iptvSourceList[idx]
            // idx 异常（-1/越界）时回退第 0 个源，避免 EMPTY 源让播放器拿 SP 小列表充当频道目录
            if (!warnedInvalidSourceIdx) {
                warnedInvalidSourceIdx = true
                log.w("订阅源当前索引异常(idx=$idx, size=${_iptvSourceList.size})，回退到第0个源")
            }
            return _iptvSourceList.firstOrNull() ?: IptvSource.EMPTY
        }
        set(value) {
            Configs.iptvSourceCurrentIdx = _iptvSourceList.indexOf(value)
        }

    private var _pythonServiceList by mutableStateOf(PythonServiceList(emptyList()))
    var pythonServiceList: PythonServiceList
        get() = _pythonServiceList
        set(value) {
            _pythonServiceList = value
            Configs.pythonServiceList = value
        }

    private var _iptvChannelFavoriteList by mutableStateOf(ChannelFavoriteList())
    var iptvChannelFavoriteList: ChannelFavoriteList
        get() = _iptvChannelFavoriteList
        set(value) {
            _iptvChannelFavoriteList = value
            Configs.iptvChannelFavoriteList = value
        }

    private var _iptvChannelFusionList by mutableStateOf(ChannelFusionList())
    var iptvChannelFusionList: ChannelFusionList
        get() = _iptvChannelFusionList
        set(value) {
            _iptvChannelFusionList = value
            Configs.iptvChannelFusionList = value
        }

    private var _iptvChannelHistoryEnable by mutableStateOf(true)
    var iptvChannelHistoryEnable: Boolean
        get() = _iptvChannelHistoryEnable
        set(value) {
            _iptvChannelHistoryEnable = value
            Configs.iptvChannelHistoryEnable = value
            if (!value) {
                iptvChannelHistoryList = ChannelList()
            }
        }

    private var _iptvChannelHistoryList by mutableStateOf(ChannelList())
    var iptvChannelHistoryList: ChannelList
        get() = _iptvChannelHistoryList
        set(value) {
            _iptvChannelHistoryList = value
            Configs.iptvChannelHistoryList = value
        }

    private var _iptvChannelLastPlay by mutableStateOf(Channel.EMPTY)
    var iptvChannelLastPlay: Channel
        get() = _iptvChannelLastPlay
        set(value) {
            _iptvChannelLastPlay = value
            if (_iptvChannelHistoryEnable && value != Channel.EMPTY && value != Channel.EXAMPLE) {
                // 按「台名 + 线路」去重：hash 还含 index，收藏 / 历史分组里的频道是 index = -1 的副本，
                // 从那里点播放会被当成另一个频道再记一条，最近观看里出现同一频道多次。顺带清掉已有的重复。
                val newList = _iptvChannelHistoryList
                    .filter { it.name != value.name || it.lineList != value.lineList }
                    .distinctBy { it.name to it.lineList }
                    .toMutableList()
                    .apply {
                        if (size >= Constants.MAX_CHANNEL_HISTORY_SIZE) {
                            removeAt(size - 1)
                        }
                    }
                _iptvChannelHistoryList = ChannelList(listOf(value) + newList)
                Configs.iptvChannelHistoryList = _iptvChannelHistoryList
            }
            Configs.iptvChannelLastPlay = value
        }

    private var _iptvChannelLastPlayLineIdx by mutableIntStateOf(0)
    var iptvChannelLastPlayLineIdx: Int
        get() = _iptvChannelLastPlayLineIdx
        set(value) {
            _iptvChannelLastPlayLineIdx = value
            Configs.iptvChannelLastPlayLineIdx = value
        }

    private var _iptvChannelLinePlayableHostList by mutableStateOf(emptySet<String>())
    var iptvChannelLinePlayableHostList: Set<String>
        get() = _iptvChannelLinePlayableHostList
        set(value) {
            _iptvChannelLinePlayableHostList = value
            Configs.iptvChannelLinePlayableHostList = value
        }

    private var _iptvChannelLinePlayableUrlList by mutableStateOf(emptySet<String>())
    var iptvChannelLinePlayableUrlList: Set<String>
        get() = _iptvChannelLinePlayableUrlList
        set(value) {
            _iptvChannelLinePlayableUrlList = value
            Configs.iptvChannelLinePlayableUrlList = value
        }

    private var _iptvChannelLineDisabledUrlList by mutableStateOf(emptySet<String>())
    var iptvChannelLineDisabledUrlList: Set<String>
        get() = _iptvChannelLineDisabledUrlList
        set(value) {
            _iptvChannelLineDisabledUrlList = value
            Configs.iptvChannelLineDisabledUrlList = value
        }

    private var _epgSourceCurrent by mutableStateOf(EpgSource())
    var epgSourceCurrent: EpgSource
        get() = _epgSourceCurrent
        set(value) {
            _epgSourceCurrent = value
            Configs.epgSourceCurrent = value
        }

    private var _epgSourceList by mutableStateOf(EpgSourceList())
    var epgSourceList: EpgSourceList
        get() = _epgSourceList
        set(value) {
            _epgSourceList = value
            Configs.epgSourceList = value
        }

    private var _epgChannelReserveList by mutableStateOf(EpgProgrammeReserveList())
    var epgChannelReserveList: EpgProgrammeReserveList
        get() = _epgChannelReserveList
        set(value) {
            _epgChannelReserveList = value
            Configs.epgChannelReserveList = value
        }

    private var _uiVideoPlayerSubtitle by mutableStateOf(VideoPlayerSubtitleStyle())
    var uiVideoPlayerSubtitle: VideoPlayerSubtitleStyle
        get() = _uiVideoPlayerSubtitle
        set(value) {
            _uiVideoPlayerSubtitle = value
            Configs.uiVideoPlayerSubtitle = value
        }

    private var _videoPlayerVolumeBalanceLevel by mutableStateOf(Configs.AudioBalanceLevel.Off)
    var videoPlayerVolumeBalanceLevel: Configs.AudioBalanceLevel
        get() = _videoPlayerVolumeBalanceLevel
        set(value) {
            _videoPlayerVolumeBalanceLevel = value
            Configs.videoPlayerVolumeBalanceLevel = value
        }

    private var _videoPlayerDecoderConfigRegexList by mutableStateOf(Configs.videoPlayerDecoderConfigRegexList)
    var videoPlayerDecoderConfigRegexList: Configs.VideoPlayerDecoderConfigList
        get() = _videoPlayerDecoderConfigRegexList
        set(value) {
            _videoPlayerDecoderConfigRegexList = value
            Configs.videoPlayerDecoderConfigRegexList = value
        }

    private var _videoPlayerDecoderConfigDeviceList by mutableStateOf(Configs.videoPlayerDecoderConfigDeviceList)
    var videoPlayerDecoderConfigDeviceList: Configs.VideoPlayerDecoderConfigList
        get() = _videoPlayerDecoderConfigDeviceList
        set(value) {
            _videoPlayerDecoderConfigDeviceList = value
            Configs.videoPlayerDecoderConfigDeviceList = value
        }

    private var _videoPlayerProxyRuleList by mutableStateOf(Configs.VideoPlayerProxyRuleList())
    var videoPlayerProxyRuleList: Configs.VideoPlayerProxyRuleList
        get() = _videoPlayerProxyRuleList
        set(value) {
            _videoPlayerProxyRuleList = value
            Configs.videoPlayerProxyRuleList = value
        }

    private var _themeAppCurrent: AppThemeDef? = null
    private var resolvedThemeAppCurrent by mutableStateOf<AppThemeDef?>(null)
    private val themePaletteController = ThemePaletteController(
        scope = viewModelScope,
        currentBackground = { resolvedThemeAppCurrent?.background },
        applyColor = { themeColor = it },
    )

    var themeAppCurrent: AppThemeDef?
        get() = resolvedThemeAppCurrent
        set(value) {
            themePaletteController.cancel(clearCompleted = true)
            updateThemeAppCurrent(value, refresh = true)
            Configs.themeAppCurrent = value
        }

    private fun updateThemeAppCurrent(value: AppThemeDef?, refresh: Boolean = false) {
        if (!refresh && _themeAppCurrent == value) return
        _themeAppCurrent = value
        val resolved = value?.resolveTimestamp(System.currentTimeMillis())
        if (resolvedThemeAppCurrent?.background != resolved?.background) {
            themePaletteController.cancel(clearCompleted = true)
        }
        resolvedThemeAppCurrent = resolved
    }

    internal fun requestThemeColor(background: String?, generate: suspend () -> Color?) {
        themePaletteController.request(background, generate)
    }

    private var _themeColor by mutableStateOf(Color.Blue)
    var themeColor: Color
        get() = _themeColor
        set(value) {
            _themeColor = value
            Configs.themeColor = value
        }

    init {
        runCatching { refresh() }

        // 删除过期的预约
        _epgChannelReserveList = EpgProgrammeReserveList(
            _epgChannelReserveList.filter {
                System.currentTimeMillis() < it.startAt + 60 * 1000
            }
        )

        // 本进程 / 跨进程 SP 变更时刷新 Compose 状态。单 key 只刷新对应项，避免每次 notify
        // 都在主线程 decode 收藏/历史/源列表 JSON（夏杰语音换台卡死的另一来源）。
        SP.setOnRemoteChangeListener { changedKey ->
            HomeWidgetUpdater.onConfigChanged(Globals.context, changedKey)
            if (changedKey != null) {
                refreshKey(changedKey)
            } else {
                refresh()
            }
        }
    }

    private inline fun <T> updateIfChanged(current: T, next: T, update: (T) -> Unit) {
        if (current != next) update(next)
    }

    fun refresh() {
        SpStateRegistry.refreshAll()
        updateIfChanged(_iptvSourceList, Configs.iptvSourceList) { _iptvSourceList = it }
        updateIfChanged(_pythonServiceList, Configs.pythonServiceList) { _pythonServiceList = it }
        updateIfChanged(_iptvChannelFavoriteList, Configs.iptvChannelFavoriteList) { _iptvChannelFavoriteList = it }
        updateIfChanged(_iptvChannelFusionList, Configs.iptvChannelFusionList) { _iptvChannelFusionList = it }
        updateIfChanged(_iptvChannelHistoryList, Configs.iptvChannelHistoryList) { _iptvChannelHistoryList = it }
        updateIfChanged(_iptvChannelLastPlay, Configs.iptvChannelLastPlay) { _iptvChannelLastPlay = it }
        updateIfChanged(_iptvChannelLastPlayLineIdx, Configs.iptvChannelLastPlayLineIdx) { _iptvChannelLastPlayLineIdx = it }
        updateIfChanged(_iptvChannelLinePlayableHostList, Configs.iptvChannelLinePlayableHostList) { _iptvChannelLinePlayableHostList = it }
        updateIfChanged(_iptvChannelLinePlayableUrlList, Configs.iptvChannelLinePlayableUrlList) { _iptvChannelLinePlayableUrlList = it }
        updateIfChanged(_iptvChannelLineDisabledUrlList, Configs.iptvChannelLineDisabledUrlList) { _iptvChannelLineDisabledUrlList = it }
        updateIfChanged(_epgSourceCurrent, Configs.epgSourceCurrent) { _epgSourceCurrent = it }
        updateIfChanged(_epgSourceList, Configs.epgSourceList) { _epgSourceList = it }
        updateIfChanged(_epgChannelReserveList, Configs.epgChannelReserveList) { _epgChannelReserveList = it }
        updateIfChanged(_uiVideoPlayerSubtitle, Configs.uiVideoPlayerSubtitle) { _uiVideoPlayerSubtitle = it }
        updateIfChanged(_videoPlayerVolumeBalanceLevel, Configs.videoPlayerVolumeBalanceLevel) { _videoPlayerVolumeBalanceLevel = it }
        updateIfChanged(_videoPlayerDecoderConfigRegexList, Configs.videoPlayerDecoderConfigRegexList) { _videoPlayerDecoderConfigRegexList = it }
        updateIfChanged(_videoPlayerDecoderConfigDeviceList, Configs.videoPlayerDecoderConfigDeviceList) { _videoPlayerDecoderConfigDeviceList = it }
        updateIfChanged(_videoPlayerProxyRuleList, Configs.videoPlayerProxyRuleList) { _videoPlayerProxyRuleList = it }
        // A real refresh resolves URL placeholders once; ordinary getter reads stay stable.
        updateThemeAppCurrent(Configs.themeAppCurrent, refresh = true)
        updateIfChanged(_themeColor, Configs.themeColor) { _themeColor = it }
        updateIfChanged(_iptvChannelHistoryEnable, Configs.iptvChannelHistoryEnable) { _iptvChannelHistoryEnable = it }
    }

    private fun refreshKey(changedKey: String) {
        SpStateRegistry.refreshKeys(setOf(changedKey))
        when (changedKey) {
            Configs.KEY.IPTV_SOURCE_LIST.name ->
                updateIfChanged(_iptvSourceList, Configs.iptvSourceList) { _iptvSourceList = it }
            Configs.KEY.PYTHON_SERVICE_LIST.name ->
                updateIfChanged(_pythonServiceList, Configs.pythonServiceList) { _pythonServiceList = it }
            Configs.KEY.IPTV_CHANNEL_FAVORITE_LIST.name ->
                updateIfChanged(_iptvChannelFavoriteList, Configs.iptvChannelFavoriteList) { _iptvChannelFavoriteList = it }
            Configs.KEY.IPTV_CHANNEL_FUSION_LIST.name ->
                updateIfChanged(_iptvChannelFusionList, Configs.iptvChannelFusionList) { _iptvChannelFusionList = it }
            Configs.KEY.IPTV_CHANNEL_HISTORY_LIST.name ->
                updateIfChanged(_iptvChannelHistoryList, Configs.iptvChannelHistoryList) { _iptvChannelHistoryList = it }
            Configs.KEY.IPTV_CHANNEL_LAST_PLAY.name ->
                updateIfChanged(_iptvChannelLastPlay, Configs.iptvChannelLastPlay) { _iptvChannelLastPlay = it }
            Configs.KEY.IPTV_CHANNEL_LAST_PLAY_LINE_IDX.name ->
                updateIfChanged(_iptvChannelLastPlayLineIdx, Configs.iptvChannelLastPlayLineIdx) { _iptvChannelLastPlayLineIdx = it }
            Configs.KEY.IPTV_CHANNEL_LINE_PLAYABLE_HOST_LIST.name ->
                updateIfChanged(_iptvChannelLinePlayableHostList, Configs.iptvChannelLinePlayableHostList) { _iptvChannelLinePlayableHostList = it }
            Configs.KEY.IPTV_CHANNEL_LINE_PLAYABLE_URL_LIST.name ->
                updateIfChanged(_iptvChannelLinePlayableUrlList, Configs.iptvChannelLinePlayableUrlList) { _iptvChannelLinePlayableUrlList = it }
            Configs.KEY.IPTV_CHANNEL_LINE_DISABLED_URL_LIST.name ->
                updateIfChanged(_iptvChannelLineDisabledUrlList, Configs.iptvChannelLineDisabledUrlList) { _iptvChannelLineDisabledUrlList = it }
            Configs.KEY.EPG_SOURCE_CURRENT.name ->
                updateIfChanged(_epgSourceCurrent, Configs.epgSourceCurrent) { _epgSourceCurrent = it }
            Configs.KEY.EPG_SOURCE_LIST.name ->
                updateIfChanged(_epgSourceList, Configs.epgSourceList) { _epgSourceList = it }
            Configs.KEY.EPG_CHANNEL_RESERVE_LIST.name ->
                updateIfChanged(_epgChannelReserveList, Configs.epgChannelReserveList) { _epgChannelReserveList = it }
            Configs.KEY.UI_VIDEO_PLAYER_SUBTITLE.name ->
                updateIfChanged(_uiVideoPlayerSubtitle, Configs.uiVideoPlayerSubtitle) { _uiVideoPlayerSubtitle = it }
            Configs.KEY.VIDEO_PLAYER_VOLUME_BALANCE_LEVEL.name,
            Configs.KEY.VIDEO_PLAYER_VOLUME_NORMALIZATION.name ->
                updateIfChanged(_videoPlayerVolumeBalanceLevel, Configs.videoPlayerVolumeBalanceLevel) { _videoPlayerVolumeBalanceLevel = it }
            Configs.KEY.VIDEO_PLAYER_DECODER_CONFIG_REGEX_LIST.name ->
                updateIfChanged(_videoPlayerDecoderConfigRegexList, Configs.videoPlayerDecoderConfigRegexList) { _videoPlayerDecoderConfigRegexList = it }
            Configs.KEY.VIDEO_PLAYER_DECODER_CONFIG_DEVICE_LIST.name ->
                updateIfChanged(_videoPlayerDecoderConfigDeviceList, Configs.videoPlayerDecoderConfigDeviceList) { _videoPlayerDecoderConfigDeviceList = it }
            Configs.KEY.VIDEO_PLAYER_PROXY_RULE_LIST.name ->
                updateIfChanged(_videoPlayerProxyRuleList, Configs.videoPlayerProxyRuleList) { _videoPlayerProxyRuleList = it }
            Configs.KEY.THEME_APP_CURRENT.name ->
                updateThemeAppCurrent(Configs.themeAppCurrent)
            Configs.KEY.THEME_COLOR.name ->
                updateIfChanged(_themeColor, Configs.themeColor) { _themeColor = it }
            Configs.KEY.IPTV_CHANNEL_HISTORY_ENABLE.name ->
                updateIfChanged(_iptvChannelHistoryEnable, Configs.iptvChannelHistoryEnable) { _iptvChannelHistoryEnable = it }
        }
    }

    fun getIptvFileCacheInfo(source: IptvSource): Pair<Long, Long> {
        val jsonFile = File(Globals.cacheDir, source.cacheFileName("json"))
        val txtFile = File(Globals.cacheDir, source.cacheFileName("txt"))

        val size = (if (jsonFile.exists()) jsonFile.length() else 0L) +
                (if (txtFile.exists()) txtFile.length() else 0L)
        val lastModified = maxOf(
            if (jsonFile.exists()) jsonFile.lastModified() else 0L,
            if (txtFile.exists()) txtFile.lastModified() else 0L
        )
        return size to lastModified
    }

    fun getEpgFileCacheInfo(source: EpgSource): Pair<Long, Long> {
        // 外存开关开启时缓存位于外部存储目录，缓存信息必须按实际路径统计
        val jsonFile = source.cacheFile("json")
        val xmlFile = source.cacheFile("xml")
        val binaryFile = source.cacheFile("epgb")

        val size = (if (jsonFile.exists()) jsonFile.length() else 0L) +
                (if (xmlFile.exists()) xmlFile.length() else 0L) +
                (if (binaryFile.exists()) binaryFile.length() else 0L)
        val lastModified = maxOf(
            if (jsonFile.exists()) jsonFile.lastModified() else 0L,
            if (xmlFile.exists()) xmlFile.lastModified() else 0L,
            if (binaryFile.exists()) binaryFile.lastModified() else 0L
        )
        return size to lastModified
    }

    override fun onCleared() {
        themePaletteController.cancel()
        SP.setOnRemoteChangeListener(null)
        if (instance === this) instance = null
        super.onCleared()
    }

    companion object {
        var instance: SettingsViewModel? = null
    }
}

val settingsVM: SettingsViewModel
    @Composable get() = SettingsViewModel.instance ?: viewModel<SettingsViewModel>().also {
        SettingsViewModel.instance = it
    }

/** Resolve once per selection/config identity, not once per Compose getter read. */
internal fun AppThemeDef.resolveTimestamp(timestamp: Long): AppThemeDef {
    if (!background.contains("{timestamp}") && texture?.contains("{timestamp}") != true) return this
    val replacement = timestamp.toString()
    return copy(
        background = background.replace("{timestamp}", replacement),
        texture = texture?.replace("{timestamp}", replacement),
    )
}
