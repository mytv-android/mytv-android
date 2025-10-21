package top.yogiczy.mytv.tv.ui.screensold.main.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import android.widget.Toast
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.remember
import androidx.compose.material3.LocalContentColor
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.entities.actions.KeyDownAction
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelFirstOrNull
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.Epg
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.tv.ui.material.PopupContent
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.material.popupable
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsSubCategories
import top.yogiczy.mytv.tv.ui.screen.main.MainViewModel
import top.yogiczy.mytv.tv.ui.screen.main.mainVM
import top.yogiczy.mytv.tv.ui.screen.main.MainUiState
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.audiotracks.AudioTracksScreen
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelNumberSelectScreen
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelScreen
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelTempScreen
import top.yogiczy.mytv.tv.ui.screensold.channel.rememberChannelNumberSelectState
import top.yogiczy.mytv.tv.ui.screensold.channelline.ChannelLineScreen
import top.yogiczy.mytv.tv.ui.screensold.classicchannel.ClassicChannelScreen
import top.yogiczy.mytv.tv.ui.screensold.datetime.DatetimeScreen
import top.yogiczy.mytv.tv.ui.screensold.epg.EpgProgrammeProgressScreen
import top.yogiczy.mytv.tv.ui.screensold.epg.EpgScreen
import top.yogiczy.mytv.tv.ui.screensold.epgreverse.EpgReverseScreen
import top.yogiczy.mytv.tv.ui.screensold.quickop.QuickOpScreen
import top.yogiczy.mytv.tv.ui.screensold.subtitletracks.SubtitleTracksScreen
import top.yogiczy.mytv.tv.ui.screensold.iptvsource.IptvSourceScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.VideoPlayerControllerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayerdiaplaymode.VideoPlayerDisplayModeScreen
import top.yogiczy.mytv.tv.ui.screensold.videotracks.VideoTracksScreen
import top.yogiczy.mytv.tv.ui.screensold.webview.WebViewScreen
import top.yogiczy.mytv.tv.ui.screensold.webview.WebViewScreen_X5
import top.yogiczy.mytv.tv.ui.utils.backHandler
import top.yogiczy.mytv.tv.ui.utils.handleDragGestures
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.X5CorePreLoadService
import top.yogiczy.mytv.tv.R
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
@Composable
fun MainContent(
    uiState: MainUiState,
    modifier: Modifier = Modifier,
    isLoadingProvider: () -> Boolean = { false },
    filteredChannelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    epgListProvider: () -> EpgList = { EpgList() },
    settingsViewModel: SettingsViewModel = settingsVM,
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    toSettingsScreen: (SettingsSubCategories?) -> Unit = {},
    toDashboardScreen: () -> Unit = {},
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val isLoading = isLoadingProvider()
    val coroutineScope = rememberCoroutineScope()
    val log = remember { Logger.create("MainContent")}
    val videoPlayerState =
        rememberVideoPlayerState(defaultDisplayModeProvider = { settingsViewModel.videoPlayerDisplayMode })
    val mainContentState = rememberMainContentState(
        videoPlayerState = videoPlayerState,
        channelGroupListProvider = filteredChannelGroupListProvider,
        favoriteChannelListProvider = favoriteChannelListProvider,
        epgListProvider = epgListProvider
    )

    LaunchedEffect(uiState){
        if (uiState is MainUiState.Ready){
            val channelGroupList = filteredChannelGroupListProvider()

            val lastChannel = settingsViewModel.iptvChannelLastPlay
            val fallbackChannel = channelGroupList.channelFirstOrNull() ?: Channel.EMPTY
            val initCurrentChannel = if (lastChannel == Channel.EMPTY || lastChannel.name.isBlank()) {
                fallbackChannel
            } else {
                channelGroupList.channelList.firstOrNull { channel ->
                    channel == lastChannel || channel.name == lastChannel.name
                } ?: fallbackChannel
            }

            mainContentState.changeCurrentChannel( initCurrentChannel )
        }
    }

    val channelNumberSelectState = rememberChannelNumberSelectState {
        val idx = it.toInt() - 1
        filteredChannelGroupListProvider().channelList.getOrNull(idx)?.let { channel ->
            mainContentState.changeCurrentChannel(channel)
        }
    }
    val epgSourceFollowIptv = settingsViewModel.epgSourceFollowIptv
    val hazeState = rememberHazeState()

    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onSurface,
    ) {
        Box(
            modifier = modifier
                .popupable()
                .backHandler { onBackPressed() }
                .hazeSource(state = hazeState)
                .handleKeyEvents(
                    onUp = {
                        getKeyDownEvent(settingsViewModel.keyDownEventUp, settingsViewModel, mainContentState, isLoading)
                    },
                    onDown = {
                        getKeyDownEvent(settingsViewModel.keyDownEventDown, settingsViewModel, mainContentState, isLoading)
                    },
                    onLeft = {
                        getKeyDownEvent(settingsViewModel.keyDownEventLeft, settingsViewModel, mainContentState, isLoading)
                    },
                    onRight = {
                        getKeyDownEvent(settingsViewModel.keyDownEventRight, settingsViewModel, mainContentState, isLoading)
                    },
                    onLongUp = { 
                        getKeyDownEvent(settingsViewModel.keyDownEventLongUp, settingsViewModel, mainContentState, isLoading)
                    },
                    onSelect = { 
                        getKeyDownEvent(settingsViewModel.keyDownEventSelect, settingsViewModel, mainContentState, isLoading)
                    },
                    onLongSelect = {  
                        getKeyDownEvent(settingsViewModel.keyDownEventLongSelect, settingsViewModel, mainContentState, isLoading)
                    },
                    onSettings = { mainContentState.isQuickOpScreenVisible = true },
                    onLongLeft = {  
                        getKeyDownEvent(settingsViewModel.keyDownEventLongLeft, settingsViewModel, mainContentState, isLoading)
                    },
                    onLongRight = {  
                        getKeyDownEvent(settingsViewModel.keyDownEventLongRight, settingsViewModel, mainContentState, isLoading)
                    },
                    onLongDown = {  
                        getKeyDownEvent(settingsViewModel.keyDownEventLongDown, settingsViewModel, mainContentState, isLoading)
                    },
                    onNumber = { channelNumberSelectState.input(it) },
                )
                .handleDragGestures(
                    onSwipeDown = {
                        getKeyDownEvent(settingsViewModel.keyDownEventDown, settingsViewModel, mainContentState, isLoading)
                    },
                    onSwipeUp = {
                        getKeyDownEvent(settingsViewModel.keyDownEventUp, settingsViewModel, mainContentState, isLoading)
                    },
                    onSwipeRight = {
                        getKeyDownEvent(settingsViewModel.keyDownEventRight, settingsViewModel, mainContentState, isLoading)
                    },
                    onSwipeLeft = {
                        getKeyDownEvent(settingsViewModel.keyDownEventLeft, settingsViewModel, mainContentState, isLoading)
                    },
                ),
        ) {
            Visibility({ mainContentState.currentChannelLine?.hybridType != ChannelLine.HybridType.WebView }) {
                VideoPlayerScreen(
                    state = videoPlayerState,
                    showMetadataProvider = { settingsViewModel.debugShowVideoPlayerMetadata },
                    forceTextureView = false,
                )
            }
            key(mainContentState.triggerPlayerReinit) {
                Visibility({ mainContentState.currentChannelLine?.hybridType == ChannelLine.HybridType.WebView }) {
                    mainContentState.currentChannelLine.let {
                        log.i("当前频道$it, 播放链接: ${it.playableUrl}")
                        val isX5Available = com.tencent.smtt.sdk.QbSdk.canLoadX5(LocalContext.current)
                        if (settingsViewModel.webViewCore == Configs.WebViewCore.X5 && !isX5Available){
                            settingsViewModel.webViewCore = Configs.WebViewCore.SYSTEM
                            Toast.makeText(
                                LocalContext.current,
                                LocalContext.current.getString(R.string.ui_x5_core_preload_not_supported),
                                Toast.LENGTH_LONG
                            ).show()
                            preInitX5Core(LocalContext.current)
                        }
                        when (settingsViewModel.webViewCore) {
                            Configs.WebViewCore.SYSTEM -> {
                                WebViewScreen(
                                    urlProvider = {
                                        Pair(
                                            it.playbackUrl ?: it.url,
                                            it.httpUserAgent ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36 Edg/126.0.0.0"
                                        )
                                    },
                                    onVideoResolutionChanged = { width, height ->
                                        videoPlayerState.metadata = videoPlayerState.metadata.copy(
                                            video = (videoPlayerState.metadata.video
                                                ?: VideoPlayer.Metadata.Video()).copy(
                                                width = width,
                                                height = height,
                                            ),
                                        )
                                        mainContentState.isTempChannelScreenVisible = false
                                    },
                                )
                            }
                            Configs.WebViewCore.X5 -> {
                                WebViewScreen_X5(
                                    urlProvider = {
                                        Pair(
                                            it.playbackUrl ?: it.url,
                                            it.httpUserAgent ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36 Edg/126.0.0.0"
                                        )
                                    },
                                    onVideoResolutionChanged = { width, height ->
                                        videoPlayerState.metadata = videoPlayerState.metadata.copy(
                                            video = (videoPlayerState.metadata.video
                                                ?: VideoPlayer.Metadata.Video()).copy(
                                                width = width,
                                                height = height,
                                            ),
                                        )
                                        mainContentState.isTempChannelScreenVisible = false
                                    },
                                    onSelect = { mainContentState.isChannelScreenVisible = true },
                                    onLongSelect = { mainContentState.isQuickOpScreenVisible = true },
                                )
                            } 
                        }
                    }
                }
            }
        }

        Visibility({ settingsViewModel.uiShowEpgProgrammePermanentProgress }) {
            EpgProgrammeProgressScreen(
                currentEpgProgrammeProvider = {
                    // 使用用户点击的原始节目信息来显示进度条范围
                    mainContentState.originalPlaybackEpgProgramme
                        ?: mainContentState.currentEpgProgramme
                },
                videoPlayerCurrentPositionProvider = {
                    val playback = mainContentState.currentPlaybackEpgProgramme
                    val original = mainContentState.originalPlaybackEpgProgramme
                    if (playback != null && original != null) {
                        // 回放模式：根据实际播放进度计算时间位置
                        if (original.isVirtual) {
                            // 虚拟节目单回看：使用播放进度计算实际时间位置
                            val jumpOffset = playback.startAt - original.startAt
                            original.startAt + jumpOffset + videoPlayerState.currentPosition
                        } else {
                            // 真实节目单回看：使用播放进度计算时间位置
                            val jumpOffset = playback.startAt - original.startAt
                            original.startAt + jumpOffset + videoPlayerState.currentPosition
                        }
                    } else if (original != null) {
                        // 非回放模式（直播模式）
                        if (original.isVirtual) {
                            // 虚拟节目单但未回放：进度条满格在最右边（以当前时间为准）
                            System.currentTimeMillis()
                        } else {
                            // 真实节目单：使用开始时间计算
                            original.startAt + videoPlayerState.currentPosition
                        }
                    } else {
                        // 最后备用：使用当前节目信息或当前时间
                        val programme = epgListProvider().recentProgramme(mainContentState.currentChannel)?.now
                        (programme?.startAt ?: System.currentTimeMillis()) + videoPlayerState.currentPosition
                    }
                },
            )
        }

        Visibility({
            !mainContentState.isTempChannelScreenVisible
                    && !mainContentState.isChannelScreenVisible
                    && !mainContentState.isIptvSourceScreenVisible
                    && !mainContentState.isQuickOpScreenVisible
                    && !mainContentState.isEpgScreenVisible
                    && !mainContentState.isChannelLineScreenVisible
                    && channelNumberSelectState.channelNumber.isEmpty()
        }) {
            DatetimeScreen(hazeStateProvider = { hazeState }, showModeProvider = { settingsViewModel.uiTimeShowMode })
        }

        ChannelNumberSelectScreen(hazeStateProvider = { hazeState },channelNumberProvider = { channelNumberSelectState.channelNumber })

        Visibility({
            mainContentState.isTempChannelScreenVisible
                    && !mainContentState.isChannelScreenVisible
                    && !mainContentState.isIptvSourceScreenVisible
                    && !mainContentState.isQuickOpScreenVisible
                    && !mainContentState.isEpgScreenVisible
                    && !mainContentState.isChannelLineScreenVisible
                    && !mainContentState.isVideoPlayerControllerScreenVisible
                    && channelNumberSelectState.channelNumber.isEmpty()
        }) {
            ChannelTempScreen(
                hazeStateProvider = { hazeState },
                channelProvider = { mainContentState.currentChannel },
                channelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                recentEpgProgrammeProvider = {
                    epgListProvider().recentProgramme(mainContentState.currentChannel, epgSourceFollowIptv)
                },
                currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
                playerMetadataProvider = { videoPlayerState.metadata },
            )
        }

    PopupContent(
        visibleProvider = { mainContentState.isEpgScreenVisible },
        onDismissRequest = { mainContentState.isEpgScreenVisible = false },
    ) {
        EpgScreen(
            epgProvider = {
                epgListProvider().match(mainContentState.currentChannel, settingsViewModel.epgSourceFollowIptv) ?: Epg.empty(
                    mainContentState.currentChannel
                )
            },
            epgProgrammeReserveListProvider = {
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList.filter {
                    it.channel == mainContentState.currentChannel.name
                })
            },
            supportPlaybackProvider = { mainContentState.supportPlayback() },
            currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
            onEpgProgrammePlayback = {
                mainContentState.isEpgScreenVisible = false
                mainContentState.changeCurrentChannel(
                    mainContentState.currentChannel,
                    mainContentState.currentChannelLineIdx,
                    it,
                )
            },
            onEpgProgrammeReserve = { programme ->
                mainContentState.reverseEpgProgrammeOrNot(
                    mainContentState.currentChannel, programme
                )
            },
            onEpgProgrammeLive = {
                mainContentState.isEpgScreenVisible = false
                mainContentState.changeCurrentChannel(
                    mainContentState.currentChannel,
                    mainContentState.currentChannelLineIdx,
                    null, // null 表示回到直播
                )
            },
            onClose = { mainContentState.isEpgScreenVisible = false },
        )
    }

        PopupContent(
            visibleProvider = { mainContentState.isIptvSourceScreenVisible },
            onDismissRequest = { mainContentState.isIptvSourceScreenVisible = false },
        ) {
            IptvSourceScreen(
                currentIptvSourceProvider = { settingsViewModel.iptvSourceCurrent },
                iptvSourceListProvider = {settingsViewModel.iptvSourceList},
                onIptvSourceChanged = {
                    mainContentState.isIptvSourceScreenVisible = false
                    settingsViewModel.iptvSourceCurrent = it
                    settingsViewModel.iptvChannelGroupHiddenList = emptySet()
                    settingsViewModel.iptvChannelLastPlay = Channel.EMPTY
                    onReload()
                },
                refresh = {
                    settingsViewModel.iptvSourceList = Configs.iptvSourceList
                },
                onClose = { mainContentState.isIptvSourceScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isChannelLineScreenVisible },
            onDismissRequest = { mainContentState.isChannelLineScreenVisible = false },
        ) {
            ChannelLineScreen(
                channelProvider = { mainContentState.currentChannel },
                currentLineProvider = { mainContentState.currentChannelLine },
                onLineSelected = {
                    mainContentState.isChannelLineScreenVisible = false
                    mainContentState.changeCurrentChannel(
                        mainContentState.currentChannel,
                        mainContentState.currentChannel.lineList.indexOf(it),
                    )
                },
                onClose = { mainContentState.isChannelLineScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isVideoPlayerControllerScreenVisible },
            onDismissRequest = { mainContentState.isVideoPlayerControllerScreenVisible = false },
        ) {
            val epgSourceFollowIptv = settingsViewModel.epgSourceFollowIptv

            VideoPlayerControllerScreen(
                isVideoPlayerPlayingProvider = { videoPlayerState.isPlaying },
                isVideoPlayerBufferingProvider = { videoPlayerState.isBuffering },
                videoPlayerCurrentPositionProvider = {
                    val playback = mainContentState.currentPlaybackEpgProgramme
                    val original = mainContentState.originalPlaybackEpgProgramme
                    if (playback != null && original != null) {
                        // 回放模式：根据实际播放进度计算时间位置
                        if (original.isVirtual) {
                            // 虚拟节目单回看：使用播放进度计算实际时间位置
                            val jumpOffset = playback.startAt - original.startAt
                            original.startAt + jumpOffset + videoPlayerState.currentPosition
                        } else {
                            // 真实节目单回看：使用播放进度计算时间位置
                            val jumpOffset = playback.startAt - original.startAt
                            original.startAt + jumpOffset + videoPlayerState.currentPosition
                        }
                    } else if (original != null) {
                        // 非回放模式（直播模式）
                        if (original.isVirtual) {
                            // 虚拟节目单但未回放：进度条满格在最右边（以当前时间为准）
                            System.currentTimeMillis()
                        } else {
                            // 真实节目单：使用开始时间计算
                            original.startAt + videoPlayerState.currentPosition
                        }
                    } else {
                        // 最后备用：使用当前节目信息或当前时间
                        val programme = epgListProvider().recentProgramme(mainContentState.currentChannel, epgSourceFollowIptv)?.now
                        (programme?.startAt ?: System.currentTimeMillis()) + videoPlayerState.currentPosition
                    }
                },
                videoPlayerDurationProvider = {
                    val nowAbs = System.currentTimeMillis()
                    val original = mainContentState.originalPlaybackEpgProgramme
                    if (original != null) {
                        // 使用用户点击的原始节目信息作为进度条范围
                        if (original.isVirtual) {
                            // 虚拟节目单：使用以“当前时间”为结束点的动态48小时时间范围
                            val dynamicStart = nowAbs - Constants.LIVE_SEEKTO_MAX_REWIND_TIME
                            dynamicStart to nowAbs
                        } else {
                            // 真实节目单：使用固定的时间范围
                            original.startAt to original.endAt
                        }
                    } else {
                        val programme = epgListProvider().recentProgramme(mainContentState.currentChannel, epgSourceFollowIptv)?.now
                        val start = programme?.startAt ?: (nowAbs - videoPlayerState.duration)
                        val end = programme?.endAt ?: nowAbs
                        start to end
                    }
                },
                onVideoPlayerPlay = { videoPlayerState.play() },
                onVideoPlayerPause = { videoPlayerState.pause() },
                onVideoPlayerSeekTo = { deltaMs ->
                    val mode = settingsViewModel.videoPlayerSeekToMode
                    if (mode == top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerSeekToMode.RELOAD_URL) {
                        val playback = mainContentState.currentPlaybackEpgProgramme
                        val original = mainContentState.originalPlaybackEpgProgramme
                        if (playback != null && original != null) {
                            // 使用用户点击的原始节目信息作为时间范围
                            val targetStart = if (original.isVirtual) {
                                // 虚拟直播回看：以当前时间为结束点的动态48小时窗口
                                val nowDynamic = System.currentTimeMillis()
                                val dynamicStart = nowDynamic - Constants.LIVE_SEEKTO_MAX_REWIND_TIME
                                (dynamicStart + deltaMs).coerceIn(dynamicStart, nowDynamic)
                            } else {
                                (original.startAt + deltaMs).coerceIn(original.startAt, original.endAt)
                            }
                            val updatedEnd = if (original.isVirtual) System.currentTimeMillis() else original.endAt
                            val updatedPlayback = playback.copy(startAt = targetStart, endAt = updatedEnd)
                            mainContentState.changeCurrentChannel(
                                mainContentState.currentChannel,
                                mainContentState.currentChannelLineIdx,
                                updatedPlayback,
                            )
                        } else {
                            val nowAbs = System.currentTimeMillis()
                            val programme = epgListProvider().recentProgramme(mainContentState.currentChannel)?.now
                            val isVirtual = mainContentState.originalPlaybackEpgProgramme?.isVirtual == true
                            val startAt = if (isVirtual) nowAbs - Constants.LIVE_SEEKTO_MAX_REWIND_TIME else (programme?.startAt
                                ?: (nowAbs - videoPlayerState.duration))
                            val endAt = if (isVirtual) nowAbs else (programme?.endAt ?: nowAbs)
                            val newStart = (startAt + deltaMs).coerceIn(startAt, endAt)
                            val pseudoPlayback = EpgProgramme(
                                startAt = newStart,
                                endAt = endAt,
                                title = "",
                            )
                            mainContentState.changeCurrentChannel(
                                mainContentState.currentChannel,
                                mainContentState.currentChannelLineIdx,
                                pseudoPlayback,
                            )
                        }
                    } else {
                        videoPlayerState.seekTo(deltaMs)
                    }
                },
                onClose = { mainContentState.isVideoPlayerControllerScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isVideoPlayerDisplayModeScreenVisible },
            onDismissRequest = { mainContentState.isVideoPlayerDisplayModeScreenVisible = false },
        ) {
            VideoPlayerDisplayModeScreen(
                currentDisplayModeProvider = { videoPlayerState.displayMode },
                onDisplayModeChanged = { videoPlayerState.displayMode = it },
                onApplyToGlobal = {
                    mainContentState.isVideoPlayerDisplayModeScreenVisible = false
                    settingsViewModel.videoPlayerDisplayMode = videoPlayerState.displayMode
                    Snackbar.show("已应用到全局")
                },
                onClose = { mainContentState.isVideoPlayerDisplayModeScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isVideoTracksScreenVisible },
            onDismissRequest = { mainContentState.isVideoTracksScreenVisible = false },
        ) {
            VideoTracksScreen(
                trackListProvider = { videoPlayerState.metadata.videoTracks },
                onTrackChanged = {
                    videoPlayerState.selectVideoTrack(it)
                    mainContentState.isVideoTracksScreenVisible = false
                },
                onClose = { mainContentState.isVideoTracksScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isAudioTracksScreenVisible },
            onDismissRequest = { mainContentState.isAudioTracksScreenVisible = false },
        ) {
            AudioTracksScreen(
                trackListProvider = { videoPlayerState.metadata.audioTracks },
                onTrackChanged = {
                    videoPlayerState.selectAudioTrack(it)
                    mainContentState.isAudioTracksScreenVisible = false
                },
                onClose = { mainContentState.isAudioTracksScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isSubtitleTracksScreenVisible },
            onDismissRequest = { mainContentState.isSubtitleTracksScreenVisible = false },
        ) {
            SubtitleTracksScreen(
                trackListProvider = { videoPlayerState.metadata.subtitleTracks },
                onTrackChanged = {
                    videoPlayerState.selectSubtitleTrack(it)
                    mainContentState.isSubtitleTracksScreenVisible = false
                },
                onClose = { mainContentState.isSubtitleTracksScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isQuickOpScreenVisible },
            onDismissRequest = { mainContentState.isQuickOpScreenVisible = false },
        ) {
            QuickOpScreen(
                hazeStateProvider = { hazeState },
                currentChannelProvider = { mainContentState.currentChannel },
                currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                currentChannelNumberProvider = {
                    (filteredChannelGroupListProvider().channelList.indexOf(mainContentState.currentChannel) + 1).toString()
                },
                epgListProvider = epgListProvider,
                currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
                videoPlayerMetadataProvider = { videoPlayerState.metadata },
                videoPlayerIndicatorProvider = { mainContentState.currentChannelLine?.hybridType != ChannelLine.HybridType.WebView },
                onShowIptvSource ={
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isIptvSourceScreenVisible = true
                },
                onShowEpg = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isEpgScreenVisible = true
                },
                onShowChannelLine = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isChannelLineScreenVisible = true
                },
                onShowVideoPlayerController = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isVideoPlayerControllerScreenVisible = true
                },
                onShowVideoPlayerDisplayMode = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isVideoPlayerDisplayModeScreenVisible = true
                },
                onShowVideoTracks = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isVideoTracksScreenVisible = true
                },
                onShowAudioTracks = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isAudioTracksScreenVisible = true
                },
                onShowSubtitleTracks = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isSubtitleTracksScreenVisible = true
                },
                toSettingsScreen = {
                    mainContentState.isQuickOpScreenVisible = false
                    toSettingsScreen(it)
                },
                toDashboardScreen = {
                    mainContentState.isQuickOpScreenVisible = false
                    toDashboardScreen()
                },
                onClearCache = {
                    settingsViewModel.iptvChannelLinePlayableHostList = emptySet()
                    settingsViewModel.iptvChannelLinePlayableUrlList = emptySet()
                    coroutineScope.launch {
                        IptvRepository(settingsViewModel.iptvSourceCurrent).clearCache()
                        EpgRepository(settingsViewModel.epgSourceCurrent).clearCache()
                        Snackbar.show("缓存已清除，请重启应用")
                    }
                },
                onClose = { mainContentState.isQuickOpScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isChannelScreenVisible && !settingsViewModel.uiUseClassicPanelScreen },
            onDismissRequest = { mainContentState.isChannelScreenVisible = false },
        ) {
            ChannelScreen(
                hazeStateProvider = { hazeState },
                channelGroupListProvider = filteredChannelGroupListProvider,
                favoriteChannelListProvider = favoriteChannelListProvider,
                currentChannelProvider = { mainContentState.currentChannel },
                currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                showChannelLogoProvider = { settingsViewModel.uiShowChannelLogo },
                onChannelSelected = {
                    mainContentState.isChannelScreenVisible = false
                    mainContentState.changeCurrentChannel(it)
                },
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                epgListProvider = epgListProvider,
                showEpgProgrammeProgressProvider = { settingsViewModel.uiShowEpgProgrammeProgress },
                currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
                videoPlayerMetadataProvider = { videoPlayerState.metadata },
                channelFavoriteEnabledProvider = { settingsViewModel.iptvChannelFavoriteEnable },
                channelFavoriteListVisibleProvider = { settingsViewModel.iptvChannelFavoriteListVisible },
                onChannelFavoriteListVisibleChange = {
                    settingsViewModel.iptvChannelFavoriteListVisible = it
                },
                onClose = { mainContentState.isChannelScreenVisible = false },
            )
        }

    PopupContent(
        visibleProvider = { mainContentState.isChannelScreenVisible && settingsViewModel.uiUseClassicPanelScreen },
        onDismissRequest = { mainContentState.isChannelScreenVisible = false },
    ) {
        ClassicChannelScreen(
            hazeStateProvider = { hazeState },
            channelGroupListProvider = filteredChannelGroupListProvider,
            favoriteChannelListProvider = favoriteChannelListProvider,
            currentChannelProvider = { mainContentState.currentChannel },
            currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
            showChannelLogoProvider = { settingsViewModel.uiShowChannelLogo },
            onChannelSelected = {
                mainContentState.isChannelScreenVisible = false
                mainContentState.changeCurrentChannel(it)
            },
            onChannelFavoriteToggle = onChannelFavoriteToggle,
            epgListProvider = epgListProvider,
            epgProgrammeReserveListProvider = {
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList)
            },
            showEpgProgrammeProgressProvider = { settingsViewModel.uiShowEpgProgrammeProgress },
            supportPlaybackProvider = { mainContentState.supportPlayback(it, null) },
            currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
            onEpgProgrammePlayback = { channel, programme ->
                mainContentState.isChannelScreenVisible = false
                mainContentState.changeCurrentChannel(channel, null, programme)
            },
            onEpgProgrammeReserve = { channel, programme ->
                mainContentState.reverseEpgProgrammeOrNot(channel, programme)
            },
            onEpgProgrammeLive = { channel ->
                mainContentState.isChannelScreenVisible = false
                mainContentState.changeCurrentChannel(channel, null, null) // null 表示回到直播
            },
            videoPlayerMetadataProvider = { videoPlayerState.metadata },
            channelFavoriteEnabledProvider = { settingsViewModel.iptvChannelFavoriteEnable },
            channelFavoriteListVisibleProvider = { settingsViewModel.iptvChannelFavoriteListVisible },
            onChannelFavoriteListVisibleChange = {
                settingsViewModel.iptvChannelFavoriteListVisible = it
            },
            iptvSourceListProvider = { settingsViewModel.iptvSourceList },
            currentIptvSourceProvider = { settingsViewModel.iptvSourceCurrent },
            onIptvSourceChanged = { source ->
                mainContentState.isChannelScreenVisible = false
                settingsViewModel.iptvSourceCurrent = source
                settingsViewModel.iptvChannelGroupHiddenList = emptySet()
                settingsViewModel.iptvChannelLastPlay = Channel.EMPTY
                onReload()
            },
            onClose = { mainContentState.isChannelScreenVisible = false },
        )
    }

        EpgReverseScreen(
            epgProgrammeReserveListProvider = { settingsViewModel.epgChannelReserveList },
            onConfirmReserve = { reserve ->
                filteredChannelGroupListProvider().channelList.firstOrNull { it.name == reserve.channel }
                    ?.let {
                        mainContentState.changeCurrentChannel(it)
                    }
            },
            onDeleteReserve = { reserve ->
                settingsViewModel.epgChannelReserveList =
                    EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList - reserve)
            },
        )
    }
}
/**
     * 初始化X5内核
     */
private fun preInitX5Core(context: Context) { // Accept context as a parameter
    // 预加载x5内核
    val intent = Intent(context, X5CorePreLoadService::class.java)
    X5CorePreLoadService.enqueueWork(context, intent)
}

private fun getKeyDownEvent(actionEvent: KeyDownAction, 
                            settingsViewModel: SettingsViewModel, 
                            mainContentState: MainContentState, 
                            isLoading: Boolean) {
    when (actionEvent) {
        KeyDownAction.ChangeCurrentChannelToNext -> {
            mainContentState.changeCurrentChannelToNext()
        }
        KeyDownAction.ChangeCurrentChannelToPrev -> {
            mainContentState.changeCurrentChannelToPrev()
        }
        KeyDownAction.ChangeCurrentChannelLineIdxToPrev -> {
            if (mainContentState.currentChannel.lineList.size > 1) {
                mainContentState.changeCurrentChannel(
                    mainContentState.currentChannel,
                    mainContentState.currentChannelLineIdx - 1,
                )
            }
        }
        KeyDownAction.ChangeCurrentChannelLineIdxToNext -> {
            if (mainContentState.currentChannel.lineList.size > 1) {
                mainContentState.changeCurrentChannel(
                    mainContentState.currentChannel,
                    mainContentState.currentChannelLineIdx + 1,
                )
            }
        }
        KeyDownAction.ToIptvSourceScreen -> { mainContentState.isIptvSourceScreenVisible = true }
        KeyDownAction.ToChannelScreen -> { if (!isLoading) mainContentState.isChannelScreenVisible = true }
        KeyDownAction.ToQuickOpScreen -> { mainContentState.isQuickOpScreenVisible = true }
        KeyDownAction.ToEpgScreen -> { mainContentState.isEpgScreenVisible = true }
        KeyDownAction.ToChannelLineScreen -> { mainContentState.isChannelLineScreenVisible = true }
        KeyDownAction.ToVideoPlayerControllerScreen -> { mainContentState.isVideoPlayerControllerScreenVisible = true }
    }
}