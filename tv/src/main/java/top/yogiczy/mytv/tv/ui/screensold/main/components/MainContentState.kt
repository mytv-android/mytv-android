package top.yogiczy.mytv.tv.ui.screensold.main.components

import androidx.compose.runtime.Composable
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
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelFirstOrNull
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroupIdx
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelIdx
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelLastOrNull
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserve
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.managers.VirtualEpgProgrammeManager
import top.yogiczy.mytv.core.data.utils.ChannelUtil
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Loggable
import top.yogiczy.mytv.core.util.utils.urlHost
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerSeekToMode
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.Media3VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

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
                registerPlayerListeners()
            }
        }
    companion object {
        const val PLAYBACK_END_AUTO_NEXT_SECONDS = 5
    }

    private var _currentChannel by mutableStateOf(Channel())
    val currentChannel get() = _currentChannel

    private var _currentChannelLineIdx by mutableIntStateOf(0)
    val currentChannelLineIdx get() = _currentChannelLineIdx

    private var _webViewVideoFallbackActive: Boolean by mutableStateOf(false)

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

    val currentEpgProgramme get() = epgListProvider().recentProgramme(_currentChannel, Configs.epgSourceFollowIptv)?.now

    private var _currentPlaybackEpgProgramme by mutableStateOf<EpgProgramme?>(null)
    val currentPlaybackEpgProgramme get() = _currentPlaybackEpgProgramme

    private var lastProcessedLine: ChannelLine? = null

    // 在VideoPlayerSeekToMode.RELOAD_URL模式下，播放器SeekTo会覆盖playbackEPG的startAt时间，在这种情况下，播放器中获取的seekto偏差需要加上这里的值
    private var _videoPlayerStartPosOnReloadMode by mutableStateOf(-1L)
    val videoPlayerStartPosOnReloadMode get() = _videoPlayerStartPosOnReloadMode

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

    private fun registerPlayerListeners() {
        videoPlayerState.onInited{ state->
            lastProcessedLine?.let {
                state.prepare(it, isReplay = _currentPlaybackEpgProgramme != null, replayWindowMs = _replayWindowMs)
            }
        }
        videoPlayerState.onReady {
            settingsViewModel.iptvChannelLinePlayableUrlList += currentChannelLine.url
            settingsViewModel.iptvChannelLinePlayableHostList += currentChannelLine.url.urlHost()
        }

        videoPlayerState.onError {
            if (_currentPlaybackEpgProgramme != null) return@onError

            settingsViewModel.iptvChannelLinePlayableUrlList -= currentChannelLine.url
            settingsViewModel.iptvChannelLinePlayableHostList -= currentChannelLine.url.urlHost()

            if (_currentChannelLineIdx < _currentChannel.lineList.size - 1) {
                changeCurrentChannel(_currentChannel, _currentChannelLineIdx + 1)
            }
        }

        videoPlayerState.onInterrupt {
            if (_isPlaybackEndedOptionScreenVisible) return@onInterrupt
            changeCurrentChannel(
                _currentChannel,
                _currentChannelLineIdx,
                _currentPlaybackEpgProgramme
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
        }
    }

    init {
        val initialChannel = settingsViewModel.iptvChannelLastPlay.let{
            if(it != Channel.EMPTY && it != Channel.EXAMPLE)
                it
            else
                channelGroupListProvider().channelFirstOrNull() ?: Channel.EXAMPLE
        }
        val initialLineIdx = settingsViewModel.iptvChannelLastPlayLineIdx

        if (initialChannel != Channel.EMPTY && initialChannel != Channel.EXAMPLE && initialChannel.lineList.isNotEmpty()) {
            changeCurrentChannel(initialChannel, initialLineIdx)
        }

        registerPlayerListeners()
    }

    private fun getPrevFavoriteChannel(): Channel? {
        if (!Configs.iptvChannelFavoriteListVisible) return null

        val channelGroupList = channelGroupListProvider()
        val favoriteChannelList = favoriteChannelListProvider()

        if (_currentChannel !in favoriteChannelList) return null

        val currentIdx = favoriteChannelList.indexOf(_currentChannel)

        return favoriteChannelList.getOrElse(currentIdx - 1) {
            if (Configs.iptvChannelChangeListLoop) favoriteChannelList.lastOrNull()
            else channelGroupList.channelLastOrNull()
        }
    }

    private fun getNextFavoriteChannel(): Channel? {
        if (!Configs.iptvChannelFavoriteListVisible) return null

        val channelGroupList = channelGroupListProvider()
        val favoriteChannelList = favoriteChannelListProvider()

        if (_currentChannel !in favoriteChannelList) return null

        val currentIdx = favoriteChannelList.indexOf(_currentChannel)

        return favoriteChannelList.getOrElse(currentIdx + 1) {
            if (Configs.iptvChannelChangeListLoop) favoriteChannelList.firstOrNull()
            else channelGroupList.channelFirstOrNull()
        }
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

    private fun getPrevChannel(): Channel {
        return getPrevHistoryChannel() ?: getPrevFavoriteChannel() ?: run {
            val channelGroupList = channelGroupListProvider()
            
            if (Configs.iptvChannelChangeCrossGroup) {
                // 跨分组切换逻辑
                val currentIdx = channelGroupList.channelIdx(_currentChannel)
                val prevIdx = if (currentIdx <= 0) {
                    if (Configs.iptvChannelChangeListLoop) 
                        channelGroupList.channelList.size - 1 
                    else 
                        0
                } else {
                    currentIdx - 1
                }
                channelGroupList.channelList.getOrElse(prevIdx) {
                    channelGroupList.channelLastOrNull() ?: Channel()
                }
            } else {
                // 分组内切换逻辑
                val group = channelGroupList.getOrElse(channelGroupList.channelGroupIdx(_currentChannel)) {
                    channelGroupList.firstOrNull() ?: return _currentChannel
                }
                if (group.channelList.isEmpty()) return _currentChannel
                val currentIdx = group.channelList.indexOf(_currentChannel)
                if (currentIdx <= 0) {
                    // 当前是分组内第一个
                    if (Configs.iptvChannelChangeListLoop) {
                        // 循环开启时，返回分组内最后一个
                        group.channelList.last()
                    } else {
                        // 循环关闭时，保持当前频道不变
                        _currentChannel
                    }
                } else {
                    // 返回分组内前一个
                    group.channelList[currentIdx - 1]
                }
            }
        }
    }

    private fun getNextChannel(): Channel {
        return getNextHistoryChannel() ?: getNextFavoriteChannel() ?: run {
            val channelGroupList = channelGroupListProvider()
            
            if (Configs.iptvChannelChangeCrossGroup) {
                // 跨分组切换逻辑
                val currentIdx = channelGroupList.channelIdx(_currentChannel)
                val nextIdx = if (currentIdx >= channelGroupList.channelList.size - 1 || currentIdx < 0) {
                    if (Configs.iptvChannelChangeListLoop) 
                        0 
                    else 
                        channelGroupList.channelList.size - 1
                } else {
                    currentIdx + 1
                }
                channelGroupList.channelList.getOrElse(nextIdx) {
                    channelGroupList.channelFirstOrNull() ?: Channel()
                }
            } else {
                // 分组内切换逻辑
                val group = channelGroupList.getOrElse(channelGroupList.channelGroupIdx(_currentChannel)) {
                    channelGroupList.firstOrNull() ?: return _currentChannel
                }
                if (group.channelList.isEmpty()) return _currentChannel
                val currentIdx = group.channelList.indexOf(_currentChannel)
                if (currentIdx >= group.channelList.size - 1) {
                    // 当前是分组内最后一个
                    if (Configs.iptvChannelChangeListLoop) {
                        // 循环开启时，返回分组内第一个
                        group.channelList.first()
                    } else {
                        // 循环关闭时，保持当前频道不变
                        _currentChannel
                    }
                } else {
                    // 返回分组内下一个
                    group.channelList[currentIdx + 1]
                }
            }
        }
    }

    private fun getLineIdx(lineList: ChannelLineList, lineIdx: Int? = null): Int {
        val idx = if (lineIdx == null) {
            val idx = lineList.indexOfFirst { line ->
                settingsViewModel.iptvChannelLinePlayableUrlList.contains(line.url)
            }

            if (idx < 0) {
                lineList.indexOfFirst { line ->
                    settingsViewModel.iptvChannelLinePlayableHostList.contains(line.url.urlHost())
                }
            } else idx
        } else (lineIdx + lineList.size) % lineList.size

        return max(0, min(idx, lineList.size - 1))
    }

    fun changeCurrentChannel(
        channel: Channel,
        lineIdx: Int? = null,
        playbackEpgProgramme: EpgProgramme? = null,
        isReplacePlaybackEpgProgramme: Boolean = true,
    ) {
        _isPlaybackEndedOptionScreenVisible = false
        _webViewVideoFallbackActive = false
        settingsViewModel.iptvChannelLastPlay = channel
        val realLineIdx = getLineIdx(channel.lineList, lineIdx)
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

        settingsViewModel.iptvChannelLastPlayLineIdx = realLineIdx
        if (channel == _currentChannel && realLineIdx != _currentChannelLineIdx) {
            settingsViewModel.iptvChannelLinePlayableUrlList -= currentChannelLine.url
            settingsViewModel.iptvChannelLinePlayableHostList -= currentChannelLine.url.urlHost()
        }

        _isTempChannelScreenVisible = true

        _currentChannel = channel
        _currentChannelLineIdx = realLineIdx
        _supportPlayback = isSupportPlayback()
        if(isReplacePlaybackEpgProgramme){
            _currentPlaybackEpgProgramme = playbackEpgProgramme
            _videoPlayerStartPosOnReloadMode = -1
        }else{
            _videoPlayerStartPosOnReloadMode = playbackEpgProgramme?.startAt ?: -1
        }
        _replayWindowMs = playbackEpgProgramme
            ?.takeIf { !it.isVirtual && it.endAt > it.startAt }
            ?.let { it.endAt - it.startAt }
            ?: 0L
        
        val line = currentChannelLine
        var url = line.url

        // 根据回放方式设置处理回放
        if (playbackEpgProgramme != null) {
            val playbackType = line.playbackType
            if (playbackType != null) {
                var playbackFormat = line.playbackFormat ?: ""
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
                playbackFormat = ChannelUtil.replacePlaybackFormat(playbackFormat, playbackEpgProgramme!!.startAt, nowTime, playbackEpgProgramme!!.endAt)?:""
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
                    timeFormat.format(playbackEpgProgramme.startAt),
                    "-",
                    timeFormat.format(playbackEpgProgramme.endAt),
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

    fun isSupportPlayback(
        channel: Channel = _currentChannel,
        lineIdx: Int? = _currentChannelLineIdx,
    ): Boolean {
        val currentLineIdx = getLineIdx(channel.lineList, lineIdx)
        return channel.lineList[currentLineIdx].playbackType != null || 
        ChannelUtil.urlSupportPlayback(channel.lineList[currentLineIdx].url)
    }

    fun applyVideoPlayConfig(
        settingsViewModel: SettingsViewModel,
        url: String,
    ) {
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
        if(matchedConfig != null){
            log.i("应用视频播放器解码配置: ${matchedConfig.pattern} -> 核心: ${matchedConfig.core}, 软解: ${matchedConfig.forceSoftDecode}")
            Configs.videoPlayerCore = matchedConfig.core
            Configs.videoPlayerForceSoftDecode = matchedConfig.forceSoftDecode
        }else{
            log.i("未匹配到视频播放器解码配置，使用全局设置: 核心: ${Configs.globalVideoPlayerCore}, 软解: ${Configs.globalVideoPlayerForceSoftDecode}")
            Configs.videoPlayerCore = Configs.globalVideoPlayerCore
            Configs.videoPlayerForceSoftDecode = Configs.globalVideoPlayerForceSoftDecode
        }
        Configs.videoPlayerSuperResolutionMode = Configs.globalVideoPlayerSuperResolutionMode
        Configs.videoPlayerFrameInterpolationMode = Configs.globalVideoPlayerFrameInterpolationMode
        Configs.videoPlayerInterpolationTargetFps = Configs.globalVideoPlayerInterpolationTargetFps
        Configs.videoPlayerAiExecutionBackend = Configs.globalVideoPlayerAiExecutionBackend
    }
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

    return remember {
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
}
