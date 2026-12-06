package com.github.mytv.android.ui.screensold.main.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFusion
import com.github.mytv.core.data.entities.channel.ChannelFusionSource
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelFirstOrNull
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroupIdx
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelIdx
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelLastOrNull
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserve
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.managers.VirtualEpgProgrammeManager
import com.github.mytv.core.data.utils.ChannelUtil
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Loggable
import com.github.mytv.core.util.utils.urlHost
import com.github.mytv.android.R
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FusionCalibrationRequest
import com.github.mytv.android.ui.utils.FusionListOps
import com.github.mytv.android.ui.utils.FusionNavigation
import com.github.mytv.android.ui.utils.IptvSourceLoader
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerState
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerDisplayMode
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerSeekToMode
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionAudioPlayerPool
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionAudioSession
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionCalibrationBridge
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionCalibrationState
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionPlaybackStatus
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.Media3VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.rememberVideoPlayerState
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 自动选线：禁用线路永不参与，按可播放 URL、可播放 Host、首个可用线路顺序选择。 */
internal fun resolveAvailableLineIdx(
    lineList: List<ChannelLine>,
    playableUrlList: Set<String>,
    playableHostList: Set<String>,
    disabledUrlList: Set<String>,
): Int {
    val urlIdx = lineList.indexOfFirst { line ->
        line.url !in disabledUrlList && line.url in playableUrlList
    }
    if (urlIdx >= 0) return urlIdx

    val hostIdx = lineList.indexOfFirst { line ->
        line.url !in disabledUrlList && line.url.urlHost() in playableHostList
    }
    if (hostIdx >= 0) return hostIdx

    return lineList.indexOfFirst { it.url !in disabledUrlList }
}

/** 启动/恢复播放时优先保留上次线路；该线路禁用或越界时才自动选可用线路。 */
internal fun resolveInitialLineIdx(
    lineList: List<ChannelLine>,
    preferredIdx: Int?,
    playableUrlList: Set<String>,
    playableHostList: Set<String>,
    disabledUrlList: Set<String>,
): Int {
    if (lineList.isEmpty()) return -1
    val preferred = preferredIdx?.let { ((it % lineList.size) + lineList.size) % lineList.size }
    if (preferred != null && lineList[preferred].url !in disabledUrlList) return preferred
    return resolveAvailableLineIdx(lineList, playableUrlList, playableHostList, disabledUrlList)
}

@Stable
class MainContentState(
    private val coroutineScope: CoroutineScope,
    videoPlayerState: VideoPlayerState,
    private val channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    private val favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    private val historyChannelListProvider: () -> ChannelList = { ChannelList() },
    private val epgListProvider: () -> EpgList = { EpgList() },
    private val settingsViewModel: SettingsViewModel,
) : Loggable("MainContentState") {

    var videoPlayerState: VideoPlayerState = videoPlayerState
        internal set(value) {
            if (field !== value) {
                field = value
                fusionSession?.rebindVideo(value)
                registerPlayerListeners()
            }
        }
    companion object {
        const val PLAYBACK_END_AUTO_NEXT_SECONDS = 5

        /** 停滞自动重载的计数窗口：距上次重载超过该窗口视为已有进展，重新计数 */
        private const val INTERRUPT_RELOAD_WINDOW_MS = 120_000L

        /** 窗口内连续自动重载上限：仍无进展时停止重载，避免形成“重载→再停滞”死循环 */
        private const val MAX_INTERRUPT_RELOADS = 3

        /** 无节目命中（EPG 空档）时的重查间隔，避免高频读取反复做匹配查询 */
        private const val EPG_QUERY_MIN_INTERVAL_MS = 5_000L

        /** 换台黑屏的最长保持时间：新画面迟迟不就绪时也要揭开，避免一直黑着 */
        private const val CHANNEL_CHANGE_BLACK_SCREEN_TIMEOUT_MS = 10_000L
    }

    private var _currentChannel by mutableStateOf(Channel())
    val currentChannel get() = _currentChannel

    private var _currentChannelLineIdx by mutableIntStateOf(0)
    val currentChannelLineIdx get() = _currentChannelLineIdx

    private var _webViewVideoFallbackActive: Boolean by mutableStateOf(false)

    /** 当前播放目标若是投屏推送的地址（不在订阅源频道目录里），记下来；换到别的频道即清空 */
    private var _externalChannel by mutableStateOf<Channel?>(null)

    /**
     * 当前融合频道的声音一路与两路协调；不是融合频道（或融合频道已删除）时为 null。
     * 校准页等要拿两路播放器、改偏移都从这里拿（见 [FusionAudioSession]）。
     */
    var fusionSession by mutableStateOf<FusionAudioSession?>(null)
        private set

    /** 声音一路的 Media3 播放器：跨融合会话复用，播放页销毁时才释放（见 [FusionAudioPlayerPool]） */
    private val fusionAudioPlayerPool = FusionAudioPlayerPool(Globals.context, coroutineScope)

    /** 校准页开着时的状态（偏移、自动对齐）；没开为 null。预览窗、页面都按它显示 */
    var fusionCalibration by mutableStateOf<FusionCalibrationState?>(null)
        private set

    /**
     * 正在播、还没写进存储的融合频道（新建的草稿、换了来源待保存的）：起声音一路时先认它，
     * 免得被当成「已删除」只放画面源。保存或离开校准页时清掉。
     */
    private var fusionDraft: ChannelFusion? = null

    /** 校准页、「声音」捷径要回主进程频道页：由 MainContent 接到 PlayerActivity（发 Intent 并关掉播放器） */
    var fusionNavigator: (FusionNavigation) -> Unit = {}

    /** 音轨面板作用的那一路：融合频道放的是声音一路的声音，退回原声后回到画面一路 */
    val audioTrackPlayerState: VideoPlayerState
        get() = fusionSession?.audioState ?: videoPlayerState

    /**
     * 跑实时字幕的那一路：融合频道是声音一路（字幕跟着听到的声音走），退回原声后回到画面一路。
     * 领先字幕的领先量等识别状态读它；字幕本身由画面一路统一显示（见 FusionAudioSession）
     */
    val asrPlayerState: VideoPlayerState
        get() = audioTrackPlayerState

    /** 当前是否在播放投屏推流：频道目录就绪后不要用内置频道覆盖它 */
    val isExternalPlayback: Boolean get() = _externalChannel != null

    val currentChannelLine: ChannelLine
        get() {
            val line = _currentChannel.lineList.getOrNull(_currentChannelLineIdx)
                ?: _currentChannel.lineList.firstOrNull()
                ?: ChannelLine()
            return if (_webViewVideoFallbackActive && line.hybridType == ChannelLine.HybridType.WebViewVideo) {
                line.copy(hybridType = ChannelLine.HybridType.WebView)
            } else {
                line
            }
        }

    private var epgProgrammeCacheChannel: Channel? = null
    private var epgProgrammeCacheAtMs: Long = 0L
    private var epgProgrammeCacheProgramme: EpgProgramme? = null

    /**
     * 当前频道正在播出的节目。带缓存：播放状态（isPlaying/isBuffering/位置）高频变化时
     * 每次重组都会读该属性，若每次都做 EPG 匹配 + 二分查询，会在主线程形成每秒几十次的
     * 重复查询与日志。同一频道同一档期内直接命中缓存；无节目空档期按
     * [EPG_QUERY_MIN_INTERVAL_MS] 限频。
     */
    val currentEpgProgramme: EpgProgramme?
        get() {
            val channel = _currentChannel
            val now = System.currentTimeMillis()
            if (epgProgrammeCacheChannel === channel) {
                val cached = epgProgrammeCacheProgramme
                if (cached != null && now <= cached.endAt) return cached
                if (cached == null && now - epgProgrammeCacheAtMs < EPG_QUERY_MIN_INTERVAL_MS) return null
            }
            val fresh = epgListProvider().recentProgramme(channel, Configs.epgSourceFollowIptv)?.now
            epgProgrammeCacheChannel = channel
            epgProgrammeCacheAtMs = now
            epgProgrammeCacheProgramme = fresh
            return fresh
        }

    private var _currentPlaybackEpgProgramme by mutableStateOf<EpgProgramme?>(null)
    val currentPlaybackEpgProgramme get() = _currentPlaybackEpgProgramme

    /**
     * 直播时移中：虚拟时移会话已按回放 URL 重载过（RELOAD_URL 模式下的后退/暂停时移）。
     * 与回放互斥——回放是真实节目窗，回到直播会清掉虚拟会话并把起点重置为 -1。
     */
    val isInTimeShift: Boolean
        get() = _currentPlaybackEpgProgramme?.isVirtual == true && _videoPlayerStartPosOnReloadMode >= 0L

    /**
     * 节目单使用的回放节目。直播时移的会话节目是虚拟 48 小时窗口，且关闭控制器后会被清理；
     * 此时按最近一次 RELOAD_URL 的起点在真实节目单中定位，避免回退到系统时间的直播档。
     */
    val currentPlaybackEpgProgrammeForGuide: EpgProgramme?
        get() {
            val playback = _currentPlaybackEpgProgramme
            val reloadStartAt = _videoPlayerStartPosOnReloadMode
            if ((playback != null && !playback.isVirtual) || reloadStartAt < 0L) return playback

            val programmes = epgListProvider()
                .match(_currentChannel, Configs.epgSourceFollowIptv)
                ?.programmeList
                .orEmpty()
            return resolveGuidePlaybackProgramme(playback, reloadStartAt, programmes)
        }

    private var lastProcessedLine: ChannelLine? = null

    /** 停滞自动重载计数与时间戳（见 [INTERRUPT_RELOAD_WINDOW_MS] / [MAX_INTERRUPT_RELOADS]） */
    private var interruptReloadAttempts = 0
    private var lastInterruptReloadAtMs = 0L

    // 在VideoPlayerSeekToMode.RELOAD_URL模式下，播放器SeekTo会覆盖playbackEPG的startAt时间，在这种情况下，播放器中获取的seekto偏差需要加上这里的值
    private var _videoPlayerStartPosOnReloadMode by mutableStateOf(-1L)
    val videoPlayerStartPosOnReloadMode get() = _videoPlayerStartPosOnReloadMode

    // 直播型动态流播放中，播放器位置是“墙钟 - 直播偏移”的 epoch 毫秒（非相对流内偏移）。
    // RELOAD_URL 模式把它与回放起点（同为 epoch）相加会双重叠加成巨值（进度条钉在最右、
    // 位置与总长显示同一个值）。这里记录每次重载 URL 时的位置锚点，展示时用“当前位置 - 锚点”换算相对秒差。
    private var _videoPlayerEpochAnchorMs by mutableStateOf(-1L)
    val videoPlayerEpochAnchorMs get() = _videoPlayerEpochAnchorMs

    /** 当前回放窗口长度，用于源提前结束时兜底判定回放结束；0 表示非回放或直播时移 */
    private var _replayWindowMs = 0L

    // WebView 类型频道的重载令牌。changeCurrentChannel 对 WebView 分支只会 stop()，
    // 不会重建 line，且 ChannelLine.equals 忽略 proceedUrl，因此 Compose 不会感知到
    // proceedUrl 变化、WebViewScreen 也不会重新调用 loadUrl。RELOAD_URL 模式 seek 时
    // 递增该值，lineProvider 读取它即可触发 WebViewScreen 重算 url 并 loadUrl 新地址。
    private var _webViewReloadToken by mutableIntStateOf(0)
    val webViewReloadToken get() = _webViewReloadToken

    private var _tempChannelScreenHideJob: Job? = null

    private var _supportPlayback by mutableStateOf(false)
    val supportPlayback get() = _supportPlayback

    private var _isTempChannelScreenVisible by mutableStateOf(false)
    var isTempChannelScreenVisible
        get() = _isTempChannelScreenVisible
        set(value) {
            _isTempChannelScreenVisible = value
        }

    private var _isChannelChangeBlackScreenVisible by mutableStateOf(false)
    /** 换台黑屏正在遮挡视频（换台后到新画面就绪前） */
    val isChannelChangeBlackScreenVisible get() = _isChannelChangeBlackScreenVisible

    private var _channelChangeBlackScreenTimeoutJob: Job? = null

    private var _isChannelScreenVisible by mutableStateOf(false)
    var isChannelScreenVisible
        get() = _isChannelScreenVisible
        set(value) {
            _isChannelScreenVisible = value
        }

    private var _isVideoPlayerControllerScreenVisible by mutableStateOf(false)
    var isVideoPlayerControllerScreenVisible
        get() = _isVideoPlayerControllerScreenVisible
        set(value) {
            _isVideoPlayerControllerScreenVisible = value
            handleVideoPlayerControllerVisibility(value)
        }
    
    /**
     * 在直播状态下为按键/手势回放创建虚拟节目单。
     */
    fun ensurePlaybackProgrammeForSeek() {
        if (
            Configs.videoPlayerSeekToMode == VideoPlayerSeekToMode.RELOAD_URL &&
            _supportPlayback &&
            _currentPlaybackEpgProgramme == null
        ) {
            // 直播状态没有真实回放节目时，先创建虚拟节目单，再按回放 URL 重载。
            _currentPlaybackEpgProgramme = VirtualEpgProgrammeManager.createVirtualProgramme(
                _currentChannel,
            )
            log.d("直播模式：使用VirtualEpgProgrammeManager创建虚拟节目单 (频道: ${_currentChannel.name})")
        }
    }

    /**
     * 处理视频播放控制器显示状态变化。
     */
    private fun handleVideoPlayerControllerVisibility(visible: Boolean) {
        if (visible) {
            ensurePlaybackProgrammeForSeek()
        } else {
            // 关闭控制器时，检查是否需要清理虚拟节目单
            if (VirtualEpgProgrammeManager.shouldClearVirtualProgramme(
                    _currentPlaybackEpgProgramme,
                    true
                )) {
                _currentPlaybackEpgProgramme = null
                log.d("直播模式：清除虚拟48小时节目单")
            }
        }
    }

    private var _isIptvSourceScreenVisible by mutableStateOf(false)
    var isIptvSourceScreenVisible
        get() = _isIptvSourceScreenVisible
        set(value) {
            _isIptvSourceScreenVisible = value
        }

    private var _isQuickOpScreenVisible by mutableStateOf(false)
    var isQuickOpScreenVisible
        get() = _isQuickOpScreenVisible
        set(value) {
            _isQuickOpScreenVisible = value
        }
    
    private var _isEpgScreenVisible by mutableStateOf(false)
    var isEpgScreenVisible
        get() = _isEpgScreenVisible
        set(value) {
            _isEpgScreenVisible = value
        }

    private var _isChannelLineScreenVisible by mutableStateOf(false)
    var isChannelLineScreenVisible
        get() = _isChannelLineScreenVisible
        set(value) {
            _isChannelLineScreenVisible = value
        }

    private var _isPlaybackEndedOptionScreenVisible by mutableStateOf(false)
    var isPlaybackEndedOptionScreenVisible
        get() = _isPlaybackEndedOptionScreenVisible
        set(value) {
            _isPlaybackEndedOptionScreenVisible = value
        }

    private var _isVideoPlayerDisplayModeScreenVisible by mutableStateOf(false)
    var isVideoPlayerDisplayModeScreenVisible
        get() = _isVideoPlayerDisplayModeScreenVisible
        set(value) {
            _isVideoPlayerDisplayModeScreenVisible = value
        }

    private var _isVideoPlayerCoreScreenVisible by mutableStateOf(false)
    var isVideoPlayerCoreScreenVisible
        get() = _isVideoPlayerCoreScreenVisible
        set(value) {
            _isVideoPlayerCoreScreenVisible = value
        }

    private var _isVideoPlayerSuperResolutionScreenVisible by mutableStateOf(false)
    var isVideoPlayerSuperResolutionScreenVisible
        get() = _isVideoPlayerSuperResolutionScreenVisible
        set(value) {
            _isVideoPlayerSuperResolutionScreenVisible = value
        }

    private var _isVideoPlayerFrameInterpolationScreenVisible by mutableStateOf(false)
    var isVideoPlayerFrameInterpolationScreenVisible
        get() = _isVideoPlayerFrameInterpolationScreenVisible
        set(value) {
            _isVideoPlayerFrameInterpolationScreenVisible = value
        }

    private var _isVideoTracksScreenVisible by mutableStateOf(false)
    var isVideoTracksScreenVisible
        get() = _isVideoTracksScreenVisible
        set(value) {
            _isVideoTracksScreenVisible = value
        }

    private var _isAudioTracksScreenVisible by mutableStateOf(false)
    var isAudioTracksScreenVisible
        get() = _isAudioTracksScreenVisible
        set(value) {
            _isAudioTracksScreenVisible = value
        }

    private var _isSubtitleTracksScreenVisible by mutableStateOf(false)
    var isSubtitleTracksScreenVisible
        get() = _isSubtitleTracksScreenVisible
        set(value) {
            _isSubtitleTracksScreenVisible = value
        }

    private var _isCastScreenVisible by mutableStateOf(false)
    var isCastScreenVisible
        get() = _isCastScreenVisible
        set(value) {
            // 融合频道是两路地址，投屏只能发一个
            if (value && currentChannelLine.fusionId != null) {
                Snackbar.show(Globals.context.getString(R.string.ui_fusion_cast_unsupported))
                return
            }
            _isCastScreenVisible = value
        }

    /** 竖屏「更多」里的播放器信息弹层；横屏的播放器信息是画面浮层，由 Configs.debugShowVideoPlayerMetadata 控制 */
    private var _isVideoPlayerMetadataScreenVisible by mutableStateOf(false)
    var isVideoPlayerMetadataScreenVisible
        get() = _isVideoPlayerMetadataScreenVisible
        set(value) {
            _isVideoPlayerMetadataScreenVisible = value
        }

    private fun registerPlayerListeners() {
        videoPlayerState.onInited{ state->
            lastProcessedLine?.let {
                state.prepare(it, isReplay = _currentPlaybackEpgProgramme != null, replayWindowMs = _replayWindowMs)
            }
        }
        videoPlayerState.onReady {
            // 离开融合频道（或融合频道已删除）：新线路就绪才取消画面一路的静音，免得旧台原声先冒出来
            if (fusionSession == null) videoPlayerState.fusionMuted = false
            settingsViewModel.iptvChannelLinePlayableUrlList += currentChannelLine.url
            settingsViewModel.iptvChannelLinePlayableHostList += currentChannelLine.url.urlHost()
            // IJK 关掉了 packet-buffering、不上报缓冲起止（RTSP 直播/回看走 IJK），
            // 只靠 onIsBuffering(false) 收不起换台信息条，就绪后也安排收起
            scheduleTempChannelScreenHide()
        }

        videoPlayerState.onError {
            if (_currentPlaybackEpgProgramme != null) return@onError

            settingsViewModel.iptvChannelLinePlayableUrlList -= currentChannelLine.url
            settingsViewModel.iptvChannelLinePlayableHostList -= currentChannelLine.url.urlHost()

            val lineList = _currentChannel.lineList
            // 融合频道：跳过声音一路在用的地址；自动换的线路不写回融合频道
            val audioLineUrl = fusionSession?.audioLine?.url
            val nextLineIdx = (_currentChannelLineIdx + 1 until lineList.size).firstOrNull { idx ->
                lineList[idx].url !in settingsViewModel.iptvChannelLineDisabledUrlList &&
                    lineList[idx].url != audioLineUrl
            }
            if (nextLineIdx != null) {
                changeCurrentChannel(_currentChannel, nextLineIdx, persistFusionLine = false)
            } else if (lineList.isNotEmpty() &&
                lineList.all { it.url in settingsViewModel.iptvChannelLineDisabledUrlList }
            ) {
                Snackbar.show(Globals.context.getString(R.string.ui_channel_all_lines_disabled))
            }
        }

        videoPlayerState.onInterrupt {
            if (_isPlaybackEndedOptionScreenVisible) return@onInterrupt
            val now = System.currentTimeMillis()
            if (now - lastInterruptReloadAtMs > INTERRUPT_RELOAD_WINDOW_MS) {
                interruptReloadAttempts = 0
            }
            if (interruptReloadAttempts >= MAX_INTERRUPT_RELOADS) {
                // 停滞重载只解决瞬时断流；反复重载仍无进展时继续重载只会变成
                // “重载→重新缓冲→再停滞”的循环（时移涓流源尤其明显），此处封顶。
                log.w("播放停滞自动重载已连续 $interruptReloadAttempts 次仍无进展，暂停自动重载（${_currentChannel.name}）")
                return@onInterrupt
            }
            interruptReloadAttempts++
            lastInterruptReloadAtMs = now
            changeCurrentChannel(
                _currentChannel,
                _currentChannelLineIdx,
                _currentPlaybackEpgProgramme,
                persistFusionLine = false,
            )
        }

        videoPlayerState.onPlaybackEnded {
            if (_currentPlaybackEpgProgramme == null) return@onPlaybackEnded
            _isPlaybackEndedOptionScreenVisible = true
        }

        videoPlayerState.onFallbackToWebView { url ->
            log.i("WebViewVideo回退到WebView模式: $url")
            _webViewVideoFallbackActive = true
        }

        videoPlayerState.onIsBuffering { isBuffering ->
            if (isBuffering) {
                _isTempChannelScreenVisible = true
            } else {
                scheduleTempChannelScreenHide()
            }
        }

        videoPlayerState.onReady {
            hideChannelChangeBlackScreen()
        }
    }

    /** 换台黑屏：发起换台时立即盖上，新画面就绪（onReady）或超时后揭开 */
    private fun showChannelChangeBlackScreen() {
        _isChannelChangeBlackScreenVisible = true
        _channelChangeBlackScreenTimeoutJob?.cancel()
        _channelChangeBlackScreenTimeoutJob = coroutineScope.launch {
            delay(CHANNEL_CHANGE_BLACK_SCREEN_TIMEOUT_MS)
            _isChannelChangeBlackScreenVisible = false
        }
    }

    private fun hideChannelChangeBlackScreen() {
        _channelChangeBlackScreenTimeoutJob?.cancel()
        _channelChangeBlackScreenTimeoutJob = null
        _isChannelChangeBlackScreenVisible = false
    }

    private fun scheduleTempChannelScreenHide() {
        _tempChannelScreenHideJob?.cancel()
        _tempChannelScreenHideJob = coroutineScope.launch {
            val name = _currentChannel.name
            val lineIdx = _currentChannelLineIdx
            delay(Constants.UI_TEMP_CHANNEL_SCREEN_SHOW_DURATION)
            if (name == _currentChannel.name && lineIdx == _currentChannelLineIdx) {
                _isTempChannelScreenVisible = false
            }
        }
    }

    init {
        // 频道页为校准拉起的播放器：直接播要校准的融合频道，不先起播上次的台
        val calibrationRequest = FusionCalibrationBridge.consume()
        if (calibrationRequest != null) {
            openFusionCalibration(calibrationRequest)
        } else {
            val lastChannel = settingsViewModel.iptvChannelLastPlay
            val hasLastChannel = lastChannel != Channel.EMPTY && lastChannel != Channel.EXAMPLE
            val initialChannel = if (hasLastChannel) {
                lastChannel
            } else {
                channelGroupListProvider().channelFirstOrNull() ?: Channel.EXAMPLE
            }
            val initialLineIdx = resolveInitialLineIdx(
                lineList = initialChannel.lineList,
                preferredIdx = settingsViewModel.iptvChannelLastPlayLineIdx.takeIf { hasLastChannel },
                playableUrlList = settingsViewModel.iptvChannelLinePlayableUrlList,
                playableHostList = settingsViewModel.iptvChannelLinePlayableHostList,
                disabledUrlList = settingsViewModel.iptvChannelLineDisabledUrlList,
            )

            if (initialChannel != Channel.EMPTY && initialChannel != Channel.EXAMPLE && initialChannel.lineList.isNotEmpty()) {
                changeCurrentChannel(initialChannel, initialLineIdx.takeIf { it >= 0 }, persistFusionLine = false)
            }
        }

        registerPlayerListeners()
    }

    // 收藏列表里是 index = -1 的频道副本，当前频道按台名判断是否收藏（收藏按台名唯一）。
    // 只在起播来源未知时用这套旧优先级；显式来源见 getAdjacentByChangeSource。
    private fun getPrevFavoriteChannel(): Channel? {
        if (!Configs.iptvChannelFavoriteEnable) return null

        val channelGroupList = channelGroupListProvider()
        val favoriteChannelList = favoriteChannelListProvider()

        val currentIdx = favoriteChannelList.indexOfFirst { it.name == _currentChannel.name }
        if (currentIdx < 0) return null

        val target = favoriteChannelList.getOrElse(currentIdx - 1) {
            if (Configs.iptvChannelChangeListLoop) favoriteChannelList.lastOrNull()
            else channelGroupList.channelLastOrNull()
        } ?: return null
        return resolveCatalogChannel(target)
    }

    private fun getNextFavoriteChannel(): Channel? {
        if (!Configs.iptvChannelFavoriteEnable) return null

        val channelGroupList = channelGroupListProvider()
        val favoriteChannelList = favoriteChannelListProvider()

        val currentIdx = favoriteChannelList.indexOfFirst { it.name == _currentChannel.name }
        if (currentIdx < 0) return null

        val target = favoriteChannelList.getOrElse(currentIdx + 1) {
            if (Configs.iptvChannelChangeListLoop) favoriteChannelList.firstOrNull()
            else channelGroupList.channelFirstOrNull()
        } ?: return null
        return resolveCatalogChannel(target)
    }

    /** 收藏里的频道是 index = -1 的副本，换台目标优先换成当前目录里的同名频道（频道号/节目单以目录为准） */
    private fun resolveCatalogChannel(channel: Channel): Channel =
        channelGroupListProvider().channelList.firstOrNull { it.name == channel.name } ?: channel

    private fun getPrevFusionChannel(): Channel? = getAdjacentFusionChannel(-1)

    private fun getNextFusionChannel(): Channel? = getAdjacentFusionChannel(1)

    /** 融合频道之间换台：写法同收藏列表换台（含循环设置），顺序同存储顺序 */
    private fun getAdjacentFusionChannel(step: Int): Channel? {
        val fusionId = FusionListOps.fusionIdOf(_currentChannel) ?: return null
        val fusionList = Configs.iptvChannelFusionList
        val currentIdx = fusionList.indexOfFirst { it.id == fusionId }
        if (currentIdx < 0) return null

        val target = fusionList.getOrNull(currentIdx + step) ?: run {
            if (!Configs.iptvChannelChangeListLoop) {
                val channelGroupList = channelGroupListProvider()
                return if (step < 0) channelGroupList.channelLastOrNull() else channelGroupList.channelFirstOrNull()
            }
            if (step < 0) fusionList.last() else fusionList.first()
        }
        return FusionListOps.toDisplayChannel(target)
    }

    private fun getPrevHistoryChannel(): Channel? {
        if (!Configs.iptvChannelHistoryListVisible) return null

        val channelGroupList = channelGroupListProvider()
        val historyChannelList = historyChannelListProvider()

        if (_currentChannel !in historyChannelList) return null

        val currentIdx = historyChannelList.indexOf(_currentChannel)

        return historyChannelList.getOrElse(currentIdx - 1) {
            if (Configs.iptvChannelChangeListLoop) historyChannelList.lastOrNull()
            else channelGroupList.channelLastOrNull()
        }
    }

    private fun getNextHistoryChannel(): Channel? {
        if (!Configs.iptvChannelHistoryListVisible) return null

        val channelGroupList = channelGroupListProvider()
        val historyChannelList = historyChannelListProvider()

        if (_currentChannel !in historyChannelList) return null

        val currentIdx = historyChannelList.indexOf(_currentChannel)

        return historyChannelList.getOrElse(currentIdx + 1) {
            if (Configs.iptvChannelChangeListLoop) historyChannelList.firstOrNull()
            else channelGroupList.channelFirstOrNull()
        }
    }

    /**
     * 显式来源为「最近观看」：收藏同款，按台名从实时列表里定位。
     * 列表里是 index = -1 的副本，不能和播放中的目录频道做等值比较。
     */
    private fun getAdjacentHistoryChannel(step: Int): Channel? {
        if (!Configs.iptvChannelHistoryEnable) return null
        val channelGroupList = channelGroupListProvider()
        val historyChannelList = historyChannelListProvider()
        val currentIdx = historyChannelList.indexOfFirst { it.name == _currentChannel.name }
        if (currentIdx < 0) return null

        val target = if (step < 0) {
            historyChannelList.getOrElse(currentIdx - 1) {
                if (Configs.iptvChannelChangeListLoop) historyChannelList.lastOrNull()
                else channelGroupList.channelLastOrNull()
            }
        } else {
            historyChannelList.getOrElse(currentIdx + 1) {
                if (Configs.iptvChannelChangeListLoop) historyChannelList.firstOrNull()
                else channelGroupList.channelFirstOrNull()
            }
        } ?: return null
        return resolveCatalogChannel(target)
    }

    /** 全部频道里换台；[preferredGroupName] 用于同台出现在多个分组时，以用户点选那一组的位置为起点 */
    private fun getAdjacentInFlatCatalog(step: Int, preferredGroupName: String? = null): Channel? {
        val channelGroupList = channelGroupListProvider()
        val allChannels = channelGroupList.channelList
        if (allChannels.isEmpty()) return null
        val currentIdx = flatCatalogIndex(channelGroupList, preferredGroupName)
        if (currentIdx < 0) return null
        val targetIdx = currentIdx + step
        val resolvedIdx = when {
            targetIdx in allChannels.indices -> targetIdx
            Configs.iptvChannelChangeListLoop -> (targetIdx + allChannels.size) % allChannels.size
            else -> currentIdx
        }
        return allChannels[resolvedIdx]
    }

    private fun flatCatalogIndex(channelGroupList: ChannelGroupList, preferredGroupName: String?): Int {
        if (!preferredGroupName.isNullOrBlank()) {
            val groupIdx = channelGroupList.indexOfFirst { it.name == preferredGroupName }
            if (groupIdx >= 0) {
                val idxInGroup = channelGroupList[groupIdx].channelList
                    .indexOfFirst { it.name == _currentChannel.name }
                if (idxInGroup >= 0) {
                    return channelGroupList.take(groupIdx).sumOf { it.channelList.size } + idxInGroup
                }
            }
        }
        return channelGroupList.channelList.indexOfFirst { it.name == _currentChannel.name }
    }

    /** 指定分组内换台（跨分组换台关闭时） */
    private fun getAdjacentInGroup(step: Int, groupName: String): Channel? {
        if (groupName.isBlank()) return null
        val group = channelGroupListProvider().firstOrNull { it.name == groupName } ?: return null
        val channels = group.channelList
        if (channels.isEmpty()) return null
        val currentIdx = channels.indexOfFirst { it.name == _currentChannel.name }
        if (currentIdx < 0) return null
        val targetIdx = currentIdx + step
        val resolvedIdx = when {
            targetIdx in channels.indices -> targetIdx
            Configs.iptvChannelChangeListLoop -> if (targetIdx < 0) channels.lastIndex else 0
            else -> currentIdx
        }
        return channels[resolvedIdx]
    }

    /** 按用户起播时所在的列表换台；来源未知或当前台已不在列表里时返回 null，由调用方回退到分组逻辑 */
    private fun getAdjacentByChangeSource(step: Int): Channel? =
        when (Configs.iptvChannelChangeSource) {
            ChannelChangeSource.Auto -> null
            ChannelChangeSource.Favorite ->
                if (step < 0) getPrevFavoriteChannel() else getNextFavoriteChannel()
            ChannelChangeSource.History -> getAdjacentHistoryChannel(step)
            ChannelChangeSource.All -> getAdjacentInFlatCatalog(step)
            ChannelChangeSource.Group -> {
                val groupName = Configs.iptvChannelChangeGroupName
                if (Configs.iptvChannelChangeCrossGroup) {
                    getAdjacentInFlatCatalog(step, groupName)
                } else {
                    getAdjacentInGroup(step, groupName)
                }
            }
        }

    /** 目录内换台：跨分组设置开启时在全部频道里走，关闭时只在当前分组里走 */
    private fun getAdjacentInCatalog(step: Int): Channel {
        val channelGroupList = channelGroupListProvider()
        if (Configs.iptvChannelChangeCrossGroup) {
            val allChannels = channelGroupList.channelList
            if (allChannels.isEmpty()) return _currentChannel
            val currentIdx = channelGroupList.channelIdx(_currentChannel)
            if (currentIdx < 0) {
                return if (Configs.iptvChannelChangeListLoop) {
                    if (step < 0) allChannels.last() else allChannels.first()
                } else {
                    if (step < 0) allChannels.first() else allChannels.last()
                }
            }
            val targetIdx = currentIdx + step
            return when {
                targetIdx in allChannels.indices -> allChannels[targetIdx]
                Configs.iptvChannelChangeListLoop ->
                    allChannels[(targetIdx + allChannels.size) % allChannels.size]
                else -> allChannels[currentIdx]
            }
        } else {
            val group = channelGroupList.getOrElse(channelGroupList.channelGroupIdx(_currentChannel)) {
                channelGroupList.firstOrNull() ?: return _currentChannel
            }
            val channels = group.channelList
            if (channels.isEmpty()) return _currentChannel
            val currentIdx = channels.indexOf(_currentChannel)
            val targetIdx = currentIdx + step
            return when {
                targetIdx in channels.indices -> channels[targetIdx]
                Configs.iptvChannelChangeListLoop ->
                    if (targetIdx < 0) channels.last() else channels.first()
                else -> _currentChannel
            }
        }
    }

    private fun getPrevChannel(): Channel {
        // 正在播融合频道就在融合频道里换台（展示名默认同画面源台名，收藏按台名匹配会误认）；
        // 其它情况按起播时所在的列表走（收藏 / 最近 / 分组 / 全部频道），来源未知才用旧优先级。
        getPrevFusionChannel()?.let { return it }
        if (Configs.iptvChannelChangeSource != ChannelChangeSource.Auto) {
            return getAdjacentByChangeSource(-1) ?: getAdjacentInCatalog(-1)
        }
        return getPrevFavoriteChannel() ?: getPrevHistoryChannel() ?: getAdjacentInCatalog(-1)
    }

    private fun getNextChannel(): Channel {
        getNextFusionChannel()?.let { return it }
        if (Configs.iptvChannelChangeSource != ChannelChangeSource.Auto) {
            return getAdjacentByChangeSource(1) ?: getAdjacentInCatalog(1)
        }
        return getNextFavoriteChannel() ?: getNextHistoryChannel() ?: getAdjacentInCatalog(1)
    }

    private fun getLineIdx(lineList: ChannelLineList, lineIdx: Int? = null): Int {
        if (lineList.isEmpty()) return -1
        if (lineIdx != null) return ((lineIdx % lineList.size) + lineList.size) % lineList.size

        return resolveAvailableLineIdx(
            lineList = lineList,
            playableUrlList = settingsViewModel.iptvChannelLinePlayableUrlList,
            playableHostList = settingsViewModel.iptvChannelLinePlayableHostList,
            disabledUrlList = settingsViewModel.iptvChannelLineDisabledUrlList,
        )
    }

    /**
     * 播放投屏推送的外部地址（DLNA / Google Cast / AirPlay 视频）：构造单线路频道切过去，
     * 并标记为外部播放，供频道目录就绪后的初始化逻辑跳过覆盖。
     */
    fun playExternalChannel(url: String, title: String) {
        val name = title.takeIf { it.isNotBlank() }
            ?: runCatching { URI(url).host }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: url
        val channel = Channel(
            name = name,
            standardName = name,
            lineList = ChannelLineList(listOf(ChannelLine(url = url))),
            index = -1,
        )
        changeCurrentChannel(channel, 0)
        _externalChannel = channel
        log.i("投屏推流接管播放: $name -> $url")
    }

    fun changeCurrentChannel(
        channel: Channel,
        lineIdx: Int? = null,
        playbackEpgProgramme: EpgProgramme? = null,
        isReplacePlaybackEpgProgramme: Boolean = true,
        /** 融合频道：把这次指定的线路写回融合频道的画面一路（自动换线、重载、恢复上次播放时不写） */
        persistFusionLine: Boolean = true,
    ) {
        val isFusion = FusionListOps.fusionIdOf(channel) != null
        if (isFusion && playbackEpgProgramme != null) {
            // 融合频道一期不做回看 / 时移，一律按直播放
            changeCurrentChannel(channel, lineIdx, persistFusionLine = persistFusionLine)
            return
        }
        // 融合频道没指定线路时从钉住的那条（排第一）开始，不按可播放记录挑
        val defaultLineIdx = lineIdx ?: channel.lineList
            .indexOfFirst { it.url !in settingsViewModel.iptvChannelLineDisabledUrlList }
            .takeIf { isFusion && it >= 0 }
        val realLineIdx = getLineIdx(channel.lineList, defaultLineIdx)
        if (realLineIdx !in channel.lineList.indices) {
            if (channel.lineList.isNotEmpty() &&
                channel.lineList.all { it.url in settingsViewModel.iptvChannelLineDisabledUrlList }
            ) {
                Snackbar.show(Globals.context.getString(R.string.ui_channel_all_lines_disabled))
            }
            return
        }
        // 校准页开着时换到了别的台（预约到点、语音换台等）：这次校准作废
        fusionCalibration?.let { calibration ->
            if (FusionListOps.fusionIdOf(channel) != calibration.fusion.id) closeFusionCalibration()
        }
        // 从频道页进来校准：播的是还没定下来的融合频道，不算看过，不写上次播放与历史
        val transientPlayback = fusionCalibration?.fromPage == true
        if (channel != _externalChannel) _externalChannel = null
        _isPlaybackEndedOptionScreenVisible = false
        _webViewVideoFallbackActive = false
        if (!transientPlayback) settingsViewModel.iptvChannelLastPlay = channel
        // 换台/换线/更换回看节目视为新的播放目标，重置停滞自动重载计数
        if (channel != _currentChannel ||
            realLineIdx != _currentChannelLineIdx ||
            playbackEpgProgramme !== _currentPlaybackEpgProgramme
        ) {
            interruptReloadAttempts = 0
            lastInterruptReloadAtMs = 0L
        }
        val shouldResetSpeedForLivePlayback =
            playbackEpgProgramme == null &&
                videoPlayerState.currentSpeed != 1f &&
                (
                    _currentPlaybackEpgProgramme != null ||
                        channel != _currentChannel ||
                        realLineIdx != _currentChannelLineIdx
                    )

        if (shouldResetSpeedForLivePlayback) {
            videoPlayerState.setSpeed(1f)
        }

        if (!transientPlayback) settingsViewModel.iptvChannelLastPlayLineIdx = realLineIdx
        if (channel == _currentChannel && realLineIdx != _currentChannelLineIdx) {
            settingsViewModel.iptvChannelLinePlayableUrlList -= currentChannelLine.url
            settingsViewModel.iptvChannelLinePlayableHostList -= currentChannelLine.url.urlHost()
        }

        _isTempChannelScreenVisible = true
        if (Configs.iptvChannelChangeBlackScreen) {
            showChannelChangeBlackScreen()
        }

        _currentChannel = channel
        _currentChannelLineIdx = realLineIdx
        _supportPlayback = isSupportPlayback()
        if(isReplacePlaybackEpgProgramme){
            _currentPlaybackEpgProgramme = playbackEpgProgramme
            _videoPlayerStartPosOnReloadMode = -1
        }else{
            _videoPlayerStartPosOnReloadMode = playbackEpgProgramme?.startAt ?: -1
        }
        // 重载前记录位置锚点：优先取仍在播放中的 epoch 位置（与墙钟同源），
        // 暂停/未就绪时位置是相对值或已过期，退化到当前墙钟。
        _videoPlayerEpochAnchorMs = resolveReloadEpochAnchor(
            playerPosition = videoPlayerState.currentPosition,
            isPlaying = videoPlayerState.isPlaying,
            wallClockMs = System.currentTimeMillis(),
        )
        // 分组级参数：开关关闭时不生效
        val groupConfig = currentChannelGroupConfig()
        // 分组级参数 PBO/TSO 偏移后的回放时间窗
        val playbackWindow = playbackEpgProgramme?.let { resolvePlaybackWindow(it, groupConfig) }
        _replayWindowMs = playbackEpgProgramme
            ?.takeIf { !it.isVirtual && it.endAt > it.startAt }
            ?.let { (playbackWindow?.second ?: it.endAt) - (playbackWindow?.first ?: it.startAt) }
            ?: 0L

        val line = if (groupConfig.isEmpty()) currentChannelLine
            else applyChannelGroupLineConfig(currentChannelLine, groupConfig)
        var url = line.url

        // 根据回放方式设置处理回放
        if (playbackEpgProgramme != null) {
            val playbackType = line.playbackType
            if (playbackType != null) {
                // PB：分组级回看格式，仅在线路自身未指定时生效
                var playbackFormat = line.playbackFormat
                    ?: groupConfig["PB"]?.takeIf { it.isNotBlank() }
                    ?: ""
                if (playbackType <= 2) {
                    if (playbackType == 2) {
                        playbackFormat =  "?utc={utc}&lutc={lutc}"
                    }
                    if(playbackType > 0){
                        if(URI(url).query.isNullOrBlank()){
                            if(playbackFormat.startsWith("&")){
                                playbackFormat = playbackFormat.replaceFirst("&","?")
                            }
                        }else{
                            if(playbackFormat.startsWith("?")){
                                playbackFormat = playbackFormat.replaceFirst("?","&")
                            }
                        }
                    }
                }else if (playbackType == 3) {
                    try{
                        val flussonicRegex = Regex("^(http[s]?://[^/]+)/([^/]+)/([^/]*)(mpegts|\\.m3u8)(\\?.+=.+)?$", RegexOption.IGNORE_CASE)
                        val matchResult = flussonicRegex.matchEntire(url) ?: throw IllegalArgumentException("Invalid Flussonic URL format: $url")
                        val (host, channelId, listType, streamType, urlAppend) = matchResult.destructured
                        val append = urlAppend
                        val isCatchupTsStream = streamType.equals("mpegts", ignoreCase = true)
                        playbackFormat = if (isCatchupTsStream) {
                            "$host/$channelId/timeshift_abs-${'$'}{start}.ts$append"
                        } else {
                            val suffix = if (listType == "index") {
                                "timeshift_rel-{offset:1}.m3u8"
                            } else {
                                "$listType-timeshift_rel-{offset:1}.m3u8"
                            }
                            "$host/$channelId/$suffix$append"
                        }
                    }catch (e: Exception){
                        log.e("解析Flussonic回放格式失败，使用原始URL回放", e)
                        playbackFormat = url
                    }
                }else if (playbackType == 4) {
                    try{
                        val xcRegex = Regex("^(http[s]?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/([^/\\.]+)(\\.m3u[8]?)?$", RegexOption.IGNORE_CASE)
                        val match = xcRegex.matchEntire(url) ?: throw IllegalArgumentException("Invalid Xtream Codes URL format: $url")
                        val host = match.groupValues[1]
                        val username = match.groupValues[2]
                        val password = match.groupValues[3]
                        val channelId = match.groupValues[4]
                        var extension = match.groupValues[5]
                        if (extension.isBlank()) {
                            extension = ".ts"
                        }
                        playbackFormat = host + "/timeshift/" + username + "/" + password + "/{duration:60}/{Y}-{m}-{d}:{H}-{M}/" + channelId + extension
                    }catch (e: Exception){
                        log.e("解析Xtream Codes回放格式失败，使用原始URL回放", e)
                        playbackFormat = url
                    }
                }
                val nowTime = System.currentTimeMillis()
                playbackFormat = ChannelUtil.replacePlaybackFormat(
                    playbackFormat,
                    playbackWindow?.first ?: playbackEpgProgramme.startAt,
                    nowTime,
                    playbackWindow?.second ?: playbackEpgProgramme.endAt,
                )?:""
                url = when (playbackType) {
                    0 -> playbackFormat
                    1 -> "$url$playbackFormat"
                    2 -> "$url$playbackFormat"
                    3 -> playbackFormat
                    4 -> playbackFormat
                    else -> url
                }
            }else{
                val timeFormat = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault())
                val query = listOf(
                    "playseek=",
                    timeFormat.format(playbackWindow?.first ?: playbackEpgProgramme.startAt),
                    "-",
                    timeFormat.format(playbackWindow?.second ?: playbackEpgProgramme.endAt),
                ).joinToString("")
                url = if (URI(url).query.isNullOrBlank()) "$url?$query" else "$url&$query"
                if (Configs.iptvPLTVToTVOD){
                    url = ChannelUtil.urlToCanPlayback(url)
                }
            }
            log.d("重载URL回放模式: $url")
        }
        line.proceedUrl = url
        lastProcessedLine = line
        log.d("播放${_currentChannel.name}（${_currentChannelLineIdx + 1}/${_currentChannel.lineList.size}）: $line")
        // 声音一路要在画面一路 prepare 之前挂上，两路同时开始加载
        updateFusionPlayback(persistLine = persistFusionLine && lineIdx != null)

        if (line.hybridType == ChannelLine.HybridType.WebView) {
            log.i("检测到WebView类型URL: ${line.playableUrl}")
            log.i("正在使用WebView打开而不是视频播放器")
            videoPlayerState.metadata = VideoPlayer.Metadata()
            videoPlayerState.stop()
            videoPlayerState.prepare(line, isReplay = playbackEpgProgramme != null, replayWindowMs = _replayWindowMs)
            // RELOAD_URL 模式 seek 时 proceedUrl 已更新为新地址，但 ChannelLine.equals
            // 忽略 proceedUrl，Compose 不会重组 WebViewScreen。递增令牌触发 lineProvider
            // 重读，使 WebViewScreen 以新 url 调用 loadUrl。
            _webViewReloadToken++
        } else if (line.hybridType == ChannelLine.HybridType.WebViewVideo) {
            log.i("检测到WebViewVideo类型URL: ${line.playableUrl}")
            log.i("正在尝试从网页提取视频链接并播放")
            applyVideoPlayConfig(settingsViewModel, line.playableUrl)
            videoPlayerState.prepare(line, isReplay = playbackEpgProgramme != null, replayWindowMs = _replayWindowMs)
        } else {
            log.i("检测到普通视频URL: ${line.playableUrl}")
            log.i("hybridType: ${line.hybridType}, 使用视频播放器播放")
            applyVideoPlayConfig(settingsViewModel, line.playableUrl)
            videoPlayerState.prepare(line, isReplay = playbackEpgProgramme != null, replayWindowMs = _replayWindowMs)
        }
    }

    fun changeCurrentChannelToPrev() {
        changeCurrentChannel(getPrevChannel())
    }

    fun changeCurrentChannelToNext() {
        changeCurrentChannel(getNextChannel())
    }

    fun changeCurrentChannelLineToPrev() {
        changeCurrentChannelLine(-1)
    }

    fun changeCurrentChannelLineToNext() {
        changeCurrentChannelLine(1)
    }

    private fun changeCurrentChannelLine(step: Int) {
        val lineList = _currentChannel.lineList
        if (lineList.isEmpty()) return
        if (lineList.size == 1) {
            if (lineList[0].url in settingsViewModel.iptvChannelLineDisabledUrlList) {
                Snackbar.show(Globals.context.getString(R.string.ui_channel_all_lines_disabled))
            }
            return
        }
        var idx = _currentChannelLineIdx
        repeat(lineList.size) {
            idx = (idx + step + lineList.size) % lineList.size
            if (idx != _currentChannelLineIdx &&
                lineList[idx].url !in settingsViewModel.iptvChannelLineDisabledUrlList
            ) {
                changeCurrentChannel(_currentChannel, idx)
                return
            }
        }
        if (lineList.all { it.url in settingsViewModel.iptvChannelLineDisabledUrlList }) {
            Snackbar.show(Globals.context.getString(R.string.ui_channel_all_lines_disabled))
        }
    }

    private fun getNextPlaybackEpgProgramme(): EpgProgramme? {
        val currentPlayback = _currentPlaybackEpgProgramme ?: return null
        val epg = epgListProvider().match(_currentChannel, Configs.epgSourceFollowIptv) ?: return null
        return epg.programmeList
            .asSequence()
            .filter { !it.isVirtual }
            .firstOrNull { it.startAt >= currentPlayback.endAt }
    }

    fun playbackEndBackToLive() {
        _isPlaybackEndedOptionScreenVisible = false
        changeCurrentChannel(_currentChannel, _currentChannelLineIdx, null)
    }

    fun playbackEndPlayNextProgramme() {
        _isPlaybackEndedOptionScreenVisible = false
        val nextPlayback = getNextPlaybackEpgProgramme()
        if (nextPlayback != null && !nextPlayback.isLive()) {
            changeCurrentChannel(_currentChannel, _currentChannelLineIdx, nextPlayback)
        } else {
            changeCurrentChannel(_currentChannel, _currentChannelLineIdx, null)
            Snackbar.show(Globals.context.getString(R.string.ui_playback_ended_back_live_tip))
        }
    }

    fun reverseEpgProgrammeOrNot(channel: Channel, programme: EpgProgramme) {
        val reverse = settingsViewModel.epgChannelReserveList.firstOrNull {
            it.test(channel, programme)
        }

        if (reverse != null) {
            settingsViewModel.epgChannelReserveList =
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList - reverse)
            Snackbar.show("取消预约：${reverse.channel} - ${reverse.programme}")
        } else {
            val newReserve = EpgProgrammeReserve(
                channel = channel.name,
                programme = programme.title,
                startAt = programme.startAt,
                endAt = programme.endAt,
            )

            settingsViewModel.epgChannelReserveList =
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList + newReserve)
            Snackbar.show("已预约：${channel.name} - ${programme.title}")
        }
    }

    /**
     * 当前线路带 fusionId 时起声音一路（画面一路静音、关直通），否则释放。
     * 融合频道已被删除时只放画面源，画面一路的静音等它就绪再取消（见 [registerPlayerListeners]）。
     */
    private fun updateFusionPlayback(persistLine: Boolean) {
        releaseFusion()
        val videoLine = currentChannelLine
        val fusionId = videoLine.fusionId ?: return
        // 校准页播的草稿（新建、换了来源）不在存储里，先认它
        val draft = fusionDraft?.takeIf { it.id == fusionId }
        var fusion = draft ?: FusionListOps.find(Configs.iptvChannelFusionList, fusionId)
        if (fusion == null) {
            log.w("融合频道已删除，只放画面源：${_currentChannel.name}")
            // 放的是画面源自己的声音，信息条标「原声」
            FusionPlaybackStatus.originalAudioFusionId = fusionId
            return
        }
        // 线路面板里换的线路写回融合频道（偏移是针对这一对线路校准的）；草稿保存时才写
        if (persistLine && draft == null && fusion.video.lineUrl != videoLine.url) {
            fusion = fusion.copy(video = fusion.video.copy(lineUrl = videoLine.url))
            val fusionList = Configs.iptvChannelFusionList
            val updated = FusionListOps.update(fusionList, fusion)
            if (updated !== fusionList) Configs.iptvChannelFusionList = updated
        }
        val audioSide = fusion.audio
        fusionSession = FusionAudioSession(
            context = Globals.context,
            coroutineScope = coroutineScope,
            fusion = fusion,
            videoState = videoPlayerState,
            videoLineUrl = videoLine.url,
            resolveAudioSide = { avoidUrl ->
                val resolved = FusionListOps.resolveSideWithGroup(
                    side = audioSide,
                    avoidUrl = avoidUrl,
                    currentSource = Configs.iptvSourceCurrent,
                    currentCatalog = channelGroupListProvider(),
                    sources = Configs.iptvSourceList,
                    loadCached = IptvSourceLoader::loadCachedChannelGroupList,
                )
                // 声音一路用它自己那一组的分组参数，同样受总开关控制
                if (Configs.iptvChannelGroupConfigEnable) resolved else resolved.copy(groupConfig = emptyMap())
            },
            configureLine = { line, groupConfig ->
                if (groupConfig.isEmpty()) line else applyChannelGroupLineConfig(line, groupConfig)
            },
            configuredCoreOf = ::fusionAudioFallbackCore,
            disabledUrlsProvider = { settingsViewModel.iptvChannelLineDisabledUrlList },
            audioPlayerPool = fusionAudioPlayerPool,
        ).also { it.start() }
    }

    /**
     * 声音一路的线路不走融合时本该用的内核：按地址匹配的解码配置 → 它那一组的分组参数 DE → 全局。
     * 和 [applyVideoPlayConfig] 给画面一路定内核的优先级一致：DE 只压全局，不压按 Host/URL/设备记的解码配置。
     */
    private fun fusionAudioFallbackCore(url: String, groupConfig: Map<String, String>): Configs.VideoPlayerCore =
        matchDecoderConfig(url)?.core
            ?: groupConfig["DE"]?.trim()?.toIntOrNull()?.let { Configs.VideoPlayerCore.fromValue(it) }
            ?: Configs.globalVideoPlayerCore

    /** 换台、换线：释放声音一路（它的 Media3 交还复用池，不销毁） */
    fun releaseFusion() {
        fusionSession?.release()
        fusionSession = null
        FusionPlaybackStatus.originalAudioFusionId = null
    }

    /** 播放页销毁（MainContentState 被丢弃）：释放声音一路，连同复用的 Media3 播放器 */
    fun releaseFusionPlayers() {
        releaseFusion()
        fusionAudioPlayerPool.release()
    }

    /**
     * 频道页拉起播放器校准：播要校准的融合频道并打开校准页。新建的、换了来源的不在存储里，
     * 记成草稿（起声音一路时先认它）；保存前不写上次播放。
     */
    fun openFusionCalibration(request: FusionCalibrationRequest) {
        val fusion = request.fusion ?: FusionListOps.find(Configs.iptvChannelFusionList, request.fusionId)
        if (fusion == null) {
            log.w("要校准的融合频道已不存在：${request.fusionId}")
            Snackbar.show(Globals.context.getString(R.string.ui_fusion_calib_missing))
            return
        }
        fusionCalibration?.close()
        fusionDraft = fusion.takeIf { request.fusion != null }
        fusionCalibration = FusionCalibrationState(
            fusion = fusion,
            isNew = request.isNew,
            isDraft = request.fusion != null,
            fromPage = true,
            entryOffsetMs = fusion.audioOffsetMs,
        )
        log.i("打开校准页（${if (request.isNew) "新建" else "已保存"}）：${fusion.video.channel.name} + ${fusion.audio.channel.name}")
        changeCurrentChannel(FusionListOps.toDisplayChannel(fusion), persistFusionLine = false)
    }

    /**
     * 快捷操作「声音」、竖屏「更多」的「声音来源」：正在播融合频道就打开校准页（已保存模式，关页后接着全屏播）；
     * 普通频道以当前台 + 线路为画面，回频道页选声音（省掉选画面那一步）。
     */
    fun openFusionAudioShortcut() {
        if (_externalChannel != null) return
        val session = fusionSession
        val fusionId = FusionListOps.fusionIdOf(_currentChannel)
        val stored = fusionId?.let { FusionListOps.find(Configs.iptvChannelFusionList, it) }
        if (session != null && stored != null) {
            fusionCalibration?.close()
            fusionCalibration = FusionCalibrationState(
                fusion = stored,
                isNew = false,
                isDraft = false,
                fromPage = false,
                entryOffsetMs = session.audioOffsetMs,
            )
            return
        }
        // 融合频道已删除时画面就是画面源：去掉线路上的 fusionId 当普通频道用
        val channel = if (fusionId == null) _currentChannel else _currentChannel.copy(
            lineList = ChannelLineList(_currentChannel.lineList.map { it.copy(fusionId = null) }),
        )
        val source = Configs.iptvSourceCurrent
        val video = ChannelFusionSource(
            iptvSourceName = source.name,
            iptvSourceUrl = source.url,
            groupName = runCatching { channelGroupListProvider().channelGroup(channel).name }.getOrDefault(""),
            channel = channel,
            lineUrl = currentChannelLine.url,
        )
        fusionNavigator(FusionNavigation.PickAudio(video))
    }

    /**
     * 校准页「保存为融合频道」/「保存偏移」：写回存储（偏移、这一轮自动对齐过则 autoAligned）。
     * 新建的保存后预览窗放大回全屏接着播（不重新起播）；从频道页进来的已保存模式回频道页；播放中进来的只关页。
     */
    fun saveFusionCalibration() {
        val calibration = fusionCalibration ?: return
        val list = Configs.iptvChannelFusionList
        val stored = FusionListOps.find(list, calibration.fusion.id)
        val base = if (calibration.isDraft) calibration.fusion else stored ?: calibration.fusion
        val saved = base.copy(
            audioOffsetMs = calibration.offsetMs,
            autoAligned = base.autoAligned || calibration.alignedThisRound,
        )
        Configs.iptvChannelFusionList =
            if (stored == null) FusionListOps.add(list, saved) else FusionListOps.update(list, saved)
        fusionSession?.setRecheckEnabled(saved.autoAligned)
        log.i("融合频道已保存：${saved.video.channel.name} + ${saved.audio.channel.name}，偏移 ${saved.audioOffsetMs}ms")
        when {
            calibration.isNew -> {
                closeFusionCalibration()
                // 从这里起算看过：之前为校准播放时没写
                settingsViewModel.iptvChannelLastPlay = _currentChannel
                settingsViewModel.iptvChannelLastPlayLineIdx = _currentChannelLineIdx
                Snackbar.show(Globals.context.getString(R.string.ui_fusion_calib_saved_new))
            }

            calibration.fromPage -> {
                // 页面留到播放器关掉，免得预览窗先闪一下全屏
                calibration.close()
                fusionNavigator(FusionNavigation.FusionGroup(saved.id, saved = true))
            }

            else -> {
                closeFusionCalibration()
                Snackbar.show(Globals.context.getString(R.string.ui_fusion_calib_saved_offset))
            }
        }
    }

    /**
     * 校准页「返回」，不保存：新建的回频道页选声音；从频道页进来的已保存模式回「融合频道」分组；
     * 播放中进来的恢复进页时的偏移、关页接着全屏播。
     */
    fun backFromFusionCalibration() {
        val calibration = fusionCalibration ?: return
        when {
            calibration.isNew -> {
                calibration.close()
                fusionNavigator(FusionNavigation.PickAudio(calibration.fusion.video))
            }

            calibration.fromPage -> {
                calibration.close()
                fusionNavigator(FusionNavigation.FusionGroup(calibration.fusion.id))
            }

            else -> {
                calibration.restoreEntryOffset()
                closeFusionCalibration()
            }
        }
    }

    /** 校准页「换一个声音」/「换声音来源」：回频道页选声音，画面不变；已保存的选完替换它的声音 */
    fun swapFusionCalibrationAudio() {
        val calibration = fusionCalibration ?: return
        calibration.close()
        fusionNavigator(
            FusionNavigation.PickAudio(
                video = calibration.fusion.video,
                replaceId = calibration.fusion.id.takeIf { !calibration.isNew },
            ),
        )
    }

    /** 关掉校准页：预览窗回到全屏；没保存的草稿丢掉 */
    private fun closeFusionCalibration() {
        fusionCalibration?.close()
        fusionCalibration = null
        fusionDraft = null
    }

    fun isSupportPlayback(
        channel: Channel = _currentChannel,
        lineIdx: Int? = _currentChannelLineIdx,
    ): Boolean {
        val currentLineIdx = getLineIdx(channel.lineList, lineIdx)
        if (currentLineIdx !in channel.lineList.indices) return false
        return channel.lineList[currentLineIdx].supportPlayback
    }

    /**
     * 当前频道所属分组的分组级参数（#EXTKU9OPT / txt #genre# 行尾声明）。
     * 关闭 [Configs.iptvChannelGroupConfigEnable] 时全部不生效。
     */
    private fun currentChannelGroupConfig(): Map<String, String> {
        if (!Configs.iptvChannelGroupConfigEnable) return emptyMap()

        return runCatching {
            val channelGroupList = channelGroupListProvider()
            // 同一个台可能在多个分组里：优先用起播时点选的那一组，分组参数（HEADERS/SCRIPT 等）才不会串。
            val sourceGroup = if (Configs.iptvChannelChangeSource == ChannelChangeSource.Group) {
                channelGroupList.firstOrNull { group ->
                    group.name == Configs.iptvChannelChangeGroupName &&
                        group.channelList.any { it.name == currentChannel.name }
                }
            } else {
                null
            }
            (sourceGroup ?: channelGroupList.channelGroup(currentChannel)).config
        }.getOrDefault(emptyMap())
    }

    /**
     * 应用分组级参数到线路：SCRIPT / HEADERS / HOST / IJKAD / EXOBM。
     * 线路自身已声明的值优先，分组只补齐缺项。
     */
    private fun applyChannelGroupLineConfig(
        line: ChannelLine,
        config: Map<String, String>,
    ): ChannelLine {
        var result = line

        // SCRIPT：把线路改为 QuickJS 脚本线路（与 javascript:// 同一套机制），脚本地址拼在线路 URL 之前
        val script = config["SCRIPT"]?.trim()
        if (!script.isNullOrEmpty() && line.hybridType != ChannelLine.HybridType.JavaScript) {
            result = result.copy(
                url = script + line.url,
                hybridType = ChannelLine.HybridType.JavaScript,
            )
        }

        // HEADERS：补齐缺项的请求头
        val headers = parseGroupHeaders(config["HEADERS"])
        if (headers.isNotEmpty()) {
            result = result.copy(
                httpUserAgent = result.httpUserAgent?.takeIf { it.isNotBlank() }
                    ?: headers["User-Agent"]?.takeIf { it.isNotBlank() },
                httpReferrer = result.httpReferrer?.takeIf { it.isNotBlank() }
                    ?: headers["Referer"]?.takeIf { it.isNotBlank() },
                httpOrigin = result.httpOrigin?.takeIf { it.isNotBlank() }
                    ?: headers["Origin"]?.takeIf { it.isNotBlank() },
                httpCookie = result.httpCookie?.takeIf { it.isNotBlank() }
                    ?: headers["Cookie"]?.takeIf { it.isNotBlank() },
            )
        }

        // HOST：合并 host 覆写，线路自身已指定的优先
        val hosts = parseGroupHosts(config["HOST"])
        if (hosts.isNotEmpty()) {
            result = result.copy(hosts = result.hosts + hosts)
        }

        // IJKAD / EXOBM：仅对当前频道生效，不写入全局设置
        result = result.copy(
            ijkAnalyzeDurationUs = config["IJKAD"]?.trim()?.toLongOrNull()
                ?: result.ijkAnalyzeDurationUs,
            exoStartBufferMs = config["EXOBM"]?.trim()?.toIntOrNull()
                ?: result.exoStartBufferMs,
        )

        return result
    }

    /** 解析分组级参数 HEADERS，如 {"User-Agent":"xxx","Referer":"yyy"} */
    private fun parseGroupHeaders(text: String?): Map<String, String> {
        val content = text?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyMap()

        return runCatching {
            Globals.json.decodeFromString<Map<String, String>>(content)
                .filterKeys { it.isNotBlank() }
                .filterValues { it.isNotBlank() }
        }.getOrElse { emptyMap() }
    }

    /** 解析分组级参数 HOST，支持 {"a.com":"1.2.3.4"} 与 a.com=1.2.3.4;b.com=2.2.2.2 两种写法 */
    private fun parseGroupHosts(text: String?): Map<String, String> {
        val content = text?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyMap()

        runCatching {
            Globals.json.decodeFromString<Map<String, String>>(content)
                .filterKeys { it.isNotBlank() }
                .filterValues { it.isNotBlank() }
                .mapKeys { it.key.lowercase(Locale.ROOT) }
        }.getOrNull()?.let { return it }

        return content.split(";").mapNotNull { rule ->
            val parts = rule.split("=")
            if (parts.size != 2) return@mapNotNull null
            val host = parts[0].trim().lowercase(Locale.ROOT)
            val address = parts[1].trim()
            if (host.isEmpty() || address.isEmpty()) null else host to address
        }.toMap()
    }

    /**
     * 分组级参数 PBO/TSO 偏移后的回放时间窗：
     * PBO 同时加到开始与结束时间；TSO 只加到结束时间，-1 表示钳到开始时间所在日的 23:59:59
     */
    private fun resolvePlaybackWindow(
        programme: EpgProgramme,
        groupConfig: Map<String, String>,
    ): Pair<Long, Long> {
        val offsetMs = (groupConfig["PBO"]?.trim()?.toIntOrNull() ?: 0).toLong() * 1000L
        val startAt = programme.startAt + offsetMs
        val tsoSeconds = groupConfig["TSO"]?.trim()?.toIntOrNull()
        val endAt = when {
            tsoSeconds == null -> programme.endAt + offsetMs
            tsoSeconds < 0 -> clampToEndOfDay(startAt)
            else -> programme.endAt + offsetMs + tsoSeconds.toLong() * 1000L
        }
        return startAt to endAt
    }

    private fun clampToEndOfDay(timeMs: Long): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = timeMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return calendar.timeInMillis
    }

    /** 按地址匹配播放器解码配置：设备列表优先，再按正则；没匹配到为 null */
    private fun matchDecoderConfig(url: String): Configs.VideoPlayerDecoderConfig? {
        val regexList = Configs.videoPlayerDecoderConfigRegexList
        val deviceList = Configs.videoPlayerDecoderConfigDeviceList
        val decoderConfig = Configs.videoPlayerDecoderConfig
        var matchedConfig: Configs.VideoPlayerDecoderConfig? = null
        if (decoderConfig != 0){
            matchedConfig = deviceList.list.firstOrNull { config ->
                url.contains(config.pattern)
            }
        }
        if(matchedConfig == null){
            matchedConfig = regexList.list.firstOrNull { config ->
                try {
                    val regex = Regex(config.pattern)
                    regex.containsMatchIn(url)
                } catch (e: Exception) {
                    log.e("播放器解码配置 正则表达式错误: ${config.pattern}", e)
                    false
                }
            }
        }
        return matchedConfig
    }

    fun applyVideoPlayConfig(
        settingsViewModel: SettingsViewModel,
        url: String,
    ) {
        val groupConfig = currentChannelGroupConfig()
        val matchedConfig = matchDecoderConfig(url)
        if(matchedConfig != null){
            log.i("应用视频播放器解码配置: ${matchedConfig.pattern} -> 核心: ${matchedConfig.core}, 软解: ${matchedConfig.forceSoftDecode}")
            Configs.videoPlayerCore = matchedConfig.core
            Configs.videoPlayerForceSoftDecode = matchedConfig.forceSoftDecode
        }else{
            log.i("未匹配到视频播放器解码配置，使用全局设置: 核心: ${Configs.globalVideoPlayerCore}, 软解: ${Configs.globalVideoPlayerForceSoftDecode}")
            Configs.videoPlayerCore = Configs.globalVideoPlayerCore
            Configs.videoPlayerForceSoftDecode = Configs.globalVideoPlayerForceSoftDecode
            // 分组级参数 DE：仅覆盖全局内核，优先级低于按 Host/URL/设备 记忆的解码配置
            groupConfig["DE"]?.trim()?.toIntOrNull()?.let { de ->
                val core = Configs.VideoPlayerCore.fromValue(de)
                // 上面的日志打的是覆盖前的全局值，而这次覆盖是静默的；不改内核就不打，免得每个换台都刷
                if (core != Configs.videoPlayerCore) {
                    log.i("分组级参数 DE=$de 覆盖全局设置，内核: ${Configs.videoPlayerCore} -> $core")
                }
                Configs.videoPlayerCore = core
            }
        }
        // 分组级参数 SC：显示模式，仅覆盖全局设置
        groupConfig["SC"]?.trim()?.toIntOrNull()?.let {
            Configs.videoPlayerDisplayMode = VideoPlayerDisplayMode.fromValue(it)
        }
        Configs.videoPlayerSuperResolutionMode = Configs.globalVideoPlayerSuperResolutionMode
        Configs.videoPlayerFrameInterpolationMode = Configs.globalVideoPlayerFrameInterpolationMode
        Configs.videoPlayerInterpolationTargetFps = Configs.globalVideoPlayerInterpolationTargetFps
        Configs.videoPlayerAiExecutionBackend = Configs.globalVideoPlayerAiExecutionBackend
    }
}

internal fun resolveGuidePlaybackProgramme(
    playback: EpgProgramme?,
    reloadStartAt: Long,
    programmes: List<EpgProgramme>,
): EpgProgramme? {
    if (playback != null && !playback.isVirtual) return playback
    if (reloadStartAt < 0L) return playback

    return programmes.lastOrNull {
        it.startAt <= reloadStartAt && it.endAt > reloadStartAt
    } ?: playback
}

@Composable
fun rememberMainContentState(
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
    videoPlayerState: VideoPlayerState = rememberVideoPlayerState(),
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    historyChannelListProvider: () -> ChannelList = { ChannelList() },
    epgListProvider: () -> EpgList = { EpgList() },
    settingsViewModel: SettingsViewModel = settingsVM,
): MainContentState {
    val favoriteChannelListProviderUpdated by rememberUpdatedState(favoriteChannelListProvider)
    val historyChannelListProviderUpdated by rememberUpdatedState(historyChannelListProvider)
    val epgListProviderUpdated by rememberUpdatedState(epgListProvider)

    val state = remember {
        MainContentState(
            coroutineScope = coroutineScope,
            videoPlayerState = videoPlayerState,
            channelGroupListProvider = channelGroupListProvider,
            favoriteChannelListProvider = favoriteChannelListProviderUpdated,
            historyChannelListProvider = historyChannelListProviderUpdated,
            epgListProvider = epgListProviderUpdated,
            settingsViewModel = settingsViewModel,
        )
    }

    // 融合频道的声音一路不归 rememberVideoPlayerState 管：设置里改了音量另外下发，离开播放页时释放
    // （连同跨会话复用的 Media3 播放器）
    val playerVolume = Configs.videoPlayerVolume
    LaunchedEffect(state, playerVolume) { state.fusionSession?.applyConfiguredVolume() }
    DisposableEffect(state) {
        onDispose { state.releaseFusionPlayers() }
    }

    return state
}
