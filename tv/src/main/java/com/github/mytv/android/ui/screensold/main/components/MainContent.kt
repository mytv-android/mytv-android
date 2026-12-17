package com.github.mytv.android.ui.screensold.main.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import android.widget.Toast
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.compose.runtime.remember
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.entities.actions.KeyDownAction
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelFirstOrNull
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.android.cast.CastPlayBridge
import com.github.mytv.android.mcp.RemoteControlBridge
import com.github.mytv.android.mcp.RemoteControlHandler
import com.github.mytv.android.ui.material.OutlineText
import com.github.mytv.android.ui.material.PopupContent
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.SnackbarType
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.material.popupable
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.settings.SettingsSubCategories
import com.github.mytv.android.ui.screen.main.MainViewModel
import com.github.mytv.android.ui.screen.main.mainVM
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.player.portrait.PortraitPlayerPanel
import com.github.mytv.android.ui.screen.player.portrait.PortraitPlayerPanes
import com.github.mytv.android.ui.screen.player.portrait.PortraitPlayerTab
import com.github.mytv.android.ui.screen.player.portrait.portraitPaneVideo
import com.github.mytv.android.ui.screen.player.gestures.PlayerSwipeIndicatorOverlay
import com.github.mytv.android.ui.screen.player.gestures.playerSwipeGestures
import com.github.mytv.android.ui.screen.player.gestures.rememberPlayerSwipeState
import com.github.mytv.android.ui.screen.player.portrait.PortraitVideoOverlay
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.audiotracks.AudioTracksScreen
import com.github.mytv.android.ui.screensold.cast.CastScreen
import com.github.mytv.android.ui.screensold.videoplayer.background.BackgroundPlayBridge
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionCalibrationBridge
import com.github.mytv.android.ui.screensold.fusioncalibration.FusionCalibrationGeometry
import com.github.mytv.android.ui.screensold.fusioncalibration.FusionCalibrationScreen
import com.github.mytv.android.ui.screensold.fusioncalibration.fusionCalibrationPreview
import com.github.mytv.android.ui.screensold.channel.ChannelNumberSelectScreen
import com.github.mytv.android.ui.screensold.channel.ChannelScreen
import com.github.mytv.android.ui.screensold.channel.ChannelTempScreen
import com.github.mytv.android.ui.screensold.channel.rememberChannelNumberSelectState
import com.github.mytv.android.ui.screensold.channelline.ChannelLineScreen
import com.github.mytv.android.ui.screensold.classicchannel.ClassicChannelScreen
import com.github.mytv.android.ui.screensold.datetime.DatetimeScreen
import com.github.mytv.android.ui.screensold.epg.EpgProgrammeProgressScreen
import com.github.mytv.android.ui.screensold.epg.EpgScreen
import com.github.mytv.android.ui.screensold.epgreverse.EpgReverseScreen
import com.github.mytv.android.ui.screensold.quickop.QuickOpScreen
import com.github.mytv.android.ui.screensold.subtitletracks.SubtitleTracksScreen
import com.github.mytv.android.ui.screensold.iptvsource.IptvSourceScreen
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerScreen
import com.github.mytv.android.ui.screensold.videoplayer.components.VideoPlayerMetadataSheet
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerSeekToMode
import com.github.mytv.android.ui.screensold.videoplayer.rememberVideoPlayerState
import com.github.mytv.android.ui.screensold.videoplayer.player.WebViewVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import com.github.mytv.android.ui.screensold.videoplayercontroller.VideoPlayerControllerScreen
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerDisplayMode
import com.github.mytv.android.ui.screensold.videoplayerdiaplaymode.VideoPlayerDisplayModeScreen
import com.github.mytv.android.ui.screensold.videoplayercore.VideoPlayerCoreScreen
import com.github.mytv.android.ui.screensold.videoenhancement.VideoPlayerFrameInterpolationScreen
import com.github.mytv.android.ui.screensold.videoenhancement.VideoPlayerSuperResolutionScreen
import com.github.mytv.android.ui.screensold.videotracks.VideoTracksScreen
import com.github.mytv.android.ui.screensold.update.UpdateRemindScreen
import com.github.mytv.android.ui.screensold.webview.WebViewScreen
import com.github.mytv.android.ui.screensold.webview.WebViewScreen_X5
import com.github.mytv.android.ui.utils.AppCacheCleaner
import com.github.mytv.android.ui.utils.backKeyHandler
import com.github.mytv.android.ui.utils.handleAppRemoteKeys
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FavoritePlaybackResolver
import com.github.mytv.android.ui.utils.FusionNavigation
import com.github.mytv.android.ui.utils.IptvSourcePreview
import com.github.mytv.android.ui.utils.PaneSplit
import com.github.mytv.android.ui.utils.PlayerCommand
import com.github.mytv.android.ui.utils.PlayerCommandBridge
import com.github.mytv.android.ui.utils.PlayerMediaKeyBridge
import com.github.mytv.android.ui.utils.VoiceChannelMatcher
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.paneContainer
import com.github.mytv.android.ui.utils.rememberPaneLayoutState
import com.github.mytv.android.X5CorePreLoadService
import com.github.mytv.android.R
import java.util.TimeZone
import kotlin.math.abs
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MainContent(
    uiState: MainUiState,
    modifier: Modifier = Modifier,
    isLoadingProvider: () -> Boolean = { false },
    filteredChannelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    historyChannelListProvider: () -> ChannelList = { ChannelList() },
    epgListProvider: () -> EpgList = { EpgList() },
    settingsViewModel: SettingsViewModel = settingsVM,
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    toSettingsScreen: (SettingsSubCategories?) -> Unit = {},
    toDashboardScreen: () -> Unit = {},
    toEpgGuideScreen: (channelHash: Int?, playbackStartAt: Long?) -> Unit = { _, _ -> },
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
    voiceKeyword: String? = null,
    onVoiceKeywordConsumed: () -> Unit = {},
    channelCatalogReady: Boolean = true,
    onIptvSourceChangedInPlace: (IptvSource, IptvSourcePreview?) -> Unit = { _, _ -> },
    onRequestFullscreen: () -> Unit = {},
    /** 融合频道校准页、「声音」捷径要回主进程频道页（PlayerActivity 发 Intent 并关掉播放器） */
    onFusionNavigate: (FusionNavigation) -> Unit = {},
) {
    val isLoading = isLoadingProvider()
    val coroutineScope = rememberCoroutineScope()
    val log = remember { Logger.create("MainContent")}
    val lastChannel = settingsViewModel.iptvChannelLastPlay
    val hasLastChannel = lastChannel != Channel.EMPTY && lastChannel != Channel.EXAMPLE
    val initialChannel = if (hasLastChannel) {
        lastChannel
    } else {
        filteredChannelGroupListProvider().channelFirstOrNull() ?: Channel.EXAMPLE
    }
    val initialLineIdx = resolveInitialLineIdx(
        lineList = initialChannel.lineList,
        preferredIdx = settingsViewModel.iptvChannelLastPlayLineIdx.takeIf { hasLastChannel },
        playableUrlList = settingsViewModel.iptvChannelLinePlayableUrlList,
        playableHostList = settingsViewModel.iptvChannelLinePlayableHostList,
        disabledUrlList = settingsViewModel.iptvChannelLineDisabledUrlList,
    )
    val initialHybridType = remember(initialChannel, initialLineIdx) {
        initialChannel.lineList.getOrNull(initialLineIdx)?.hybridType ?: ChannelLine.HybridType.None
    }
    var playerHybridType by remember { mutableStateOf(initialHybridType) }
    val currentVideoPlayerCore = Configs.videoPlayerCore
    val videoPlayerState =
        rememberVideoPlayerState(
            hybridTypeProvider = { playerHybridType },
        )
    val mainContentState = rememberMainContentState(
        videoPlayerState = videoPlayerState,
        channelGroupListProvider = filteredChannelGroupListProvider,
        favoriteChannelListProvider = favoriteChannelListProvider,
        historyChannelListProvider = historyChannelListProvider,
        epgListProvider = epgListProvider
    )

    LaunchedEffect(mainContentState) {
        snapshotFlow { mainContentState.currentChannelLine.hybridType }.collect { hybridType ->
            if (playerHybridType != hybridType) {
                log.i("同步播放器实例类型: $playerHybridType -> $hybridType")
                playerHybridType = hybridType
            }
        }
    }

    // hybridType 变化时 videoPlayerState 会重建，同步到 mainContentState 避免过期引用
    SideEffect {
        mainContentState.videoPlayerState = videoPlayerState
    }

    // 校准页、「声音」捷径回频道页的出口
    SideEffect {
        mainContentState.fusionNavigator = onFusionNavigate
    }

    // 设置页在另一个 Activity（另一个进程）里改全局播放器设置，回到播放页时 PlayerActivity.onResume 会刷新 SpState，
    // 但当前线路实际生效的会话值（内核、强制软解、超分、插帧、显示模式…）只在换台时按全局重算，回来后看不到变化。
    // 离开时记下全局值，回来发现变了就按当前线路重新套一次；会话值一变，播放器状态随之重建并重新起播。
    // 只比较「离开前后」，不干扰播放页里直接改会话值的快捷操作。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, mainContentState) {
        var pausedPlayerSettings: List<Any>? = null
        var pausedDisplayMode: VideoPlayerDisplayMode? = null
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    pausedPlayerSettings = globalVideoPlayerSettingsSnapshot()
                    pausedDisplayMode = Configs.videoPlayerDisplayMode
                }

                Lifecycle.Event.ON_RESUME -> {
                    val beforeSettings = pausedPlayerSettings ?: return@LifecycleEventObserver
                    pausedPlayerSettings = null
                    if (beforeSettings != globalVideoPlayerSettingsSnapshot()) {
                        mainContentState.currentChannelLine?.playableUrl?.let { url ->
                            mainContentState.applyVideoPlayConfig(settingsViewModel, url)
                        }
                    }
                    if (pausedDisplayMode != Configs.videoPlayerDisplayMode) {
                        mainContentState.videoPlayerState.displayMode = Configs.videoPlayerDisplayMode
                    }
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 后台播放：把 mainContentState 暴露给同进程的 BackgroundPlayService。
    // 只登记 mainContentState 本身（它整个 composition 期间稳定），videoPlayerState 由它读穿。
    DisposableEffect(mainContentState) {
        BackgroundPlayBridge.attach(mainContentState)
        onDispose { BackgroundPlayBridge.detach(mainContentState) }
    }

    // 原生 SurfaceView/WebView 可能截断 Compose 的媒体键事件，补充播放器 Activity 级入口。
    DisposableEffect(mainContentState) {
        val mediaKeyHandler: (Int) -> Boolean = { keyCode ->
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    getKeyDownEvent(
                        KeyDownAction.SeekForward,
                        settingsViewModel,
                        mainContentState,
                        isLoading,
                    )
                    true
                }

                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    getKeyDownEvent(
                        KeyDownAction.SeekBackward,
                        settingsViewModel,
                        mainContentState,
                        isLoading,
                    )
                    true
                }

                else -> false
            }
        }
        PlayerMediaKeyBridge.attach(mainContentState, mediaKeyHandler)
        onDispose { PlayerMediaKeyBridge.detach(mainContentState) }
    }

    // AI 助手（MCP）远程读取状态与播放控制：主进程经 ContentProvider.call 进到
    // RemoteControlBridge，再在这里落到已有的换台/seek/切源入口上。
    DisposableEffect(mainContentState) {
        val handler = RemoteControlHandler(
            state = mainContentState,
            channelGroupListProvider = filteredChannelGroupListProvider,
            favoriteChannelListProvider = favoriteChannelListProvider,
            historyChannelListProvider = historyChannelListProvider,
            epgListProvider = epgListProvider,
            onSeekByDelta = { deltaMs -> seekByKey(mainContentState, deltaMs) },
            onSwitchSource = { name ->
                val source = settingsViewModel.iptvSourceList.firstOrNull { it.name == name }
                if (source == null) {
                    false
                } else {
                    settingsViewModel.iptvSourceCurrent = source
                    Configs.iptvChannelGroupHiddenList = emptySet()
                    Configs.iptvChannelHiddenList = emptySet()
                    settingsViewModel.iptvChannelLastPlay = Channel.EMPTY
                    settingsViewModel.iptvChannelLastPlayLineIdx = 0
                    onIptvSourceChangedInPlace(source, null)
                    true
                }
            },
        )
        RemoteControlBridge.attach(mainContentState) { request -> handler.handle(request) }
        onDispose { RemoteControlBridge.detach(mainContentState) }
    }

    // 冷启动命令（MCP 换台等）要等频道表就绪后再执行，与夏杰语音换台同一等待条件
    LaunchedEffect(uiState, channelCatalogReady) {
        if (uiState is MainUiState.Ready && channelCatalogReady) {
            RemoteControlBridge.consumePendingCommand()
        }
    }

    // AirPlay 视频推送控制（scrub/rate）等跨进程命令入口：PlayerActivity.onNewIntent
    // 收到后派发到这里，直接操作页面内的 VideoPlayerState（不经按键映射）。
    DisposableEffect(mainContentState) {
        PlayerCommandBridge.attach(mainContentState) { command ->
            when (command) {
                PlayerCommand.Pause -> {
                    videoPlayerState.pause()
                    true
                }

                PlayerCommand.Play -> {
                    videoPlayerState.play()
                    true
                }

                is PlayerCommand.SeekTo -> {
                    videoPlayerState.seekTo(command.positionMs)
                    true
                }
            }
        }
        onDispose { PlayerCommandBridge.detach(mainContentState) }
    }

    LaunchedEffect(mainContentState, videoPlayerState) {
        snapshotFlow {
            listOf(
                videoPlayerState.isPlaying,
                videoPlayerState.isBuffering,
                mainContentState.currentChannel.name,
                mainContentState.currentEpgProgramme?.title,
            )
        }.distinctUntilChanged().collect { BackgroundPlayBridge.invalidate() }
    }

    // 投屏推送（DLNA / Google Cast / AirPlay 视频）：CastReceiverService 随 PlayerActivity Intent
    // 送进 [CastPlayBridge]，这里切到推流地址。推流地址不在订阅源目录里，切换后由
    // MainContentState.isExternalPlayback 挡住下面「目录就绪回到内置频道」的回退。
    val castPlayRequest = CastPlayBridge.request
    LaunchedEffect(castPlayRequest) {
        val request = castPlayRequest ?: return@LaunchedEffect
        CastPlayBridge.consume()
        mainContentState.playExternalChannel(request.url, request.title)
    }

    // 频道页要求打开融合频道校准页：PlayerActivity 把 Intent 里的请求放进 [FusionCalibrationBridge]。
    // 冷启动时 MainContentState 初始化已经取走，这里接播放器已在运行时的 onNewIntent
    val fusionCalibrationRequest = FusionCalibrationBridge.request
    LaunchedEffect(fusionCalibrationRequest) {
        val request = fusionCalibrationRequest ?: return@LaunchedEffect
        FusionCalibrationBridge.consume()
        mainContentState.openFusionCalibration(request)
    }

    val isReady = uiState is MainUiState.Ready
    val readyChannelCount = (uiState as? MainUiState.Ready)?.filteredChannelGroupList?.sumOf { it.channelList.size } ?: 0
    LaunchedEffect(isReady, readyChannelCount) {
        if (!isReady || readyChannelCount == 0) return@LaunchedEffect

        val channelGroupList = filteredChannelGroupListProvider()

        val lastChannel = settingsViewModel.iptvChannelLastPlay
        val lastLineIdx = settingsViewModel.iptvChannelLastPlayLineIdx
        val initCurrentChannel = if (lastChannel == Channel.EMPTY || lastChannel.name.isBlank()) {
            null
        } else {
            // 跨订阅收藏：当前源目录里没有这个台时按收藏记录的线路播，
            // 不再回落到当前源的第一个频道（那会放成一个不相干的台）
            FavoritePlaybackResolver.resolve(
                channel = lastChannel,
                channelGroupList = channelGroupList,
                favoriteChannels = favoriteChannelListProvider(),
            )
        }
        // EpgGuide 通过 SP 写入的待回看节目。消费后清空，避免下次启动误入回看。
        val pendingPlayback = Configs.iptvChannelPendingPlaybackProgramme
        if (pendingPlayback != null) Configs.iptvChannelPendingPlaybackProgramme = null
        // 正在投屏推流（地址不在频道目录里）：保持推流，不要回到内置频道
        if (mainContentState.isExternalPlayback) return@LaunchedEffect
        // 校准页开着（播的可能是还没保存的融合频道，上次播放也没写）：不要换回上次的台
        if (mainContentState.fusionCalibration != null) return@LaunchedEffect
        if (initCurrentChannel != null) {
            val lineList = initCurrentChannel.lineList
            val targetLineIdx = resolveInitialLineIdx(
                lineList = lineList,
                preferredIdx = lastLineIdx,
                playableUrlList = settingsViewModel.iptvChannelLinePlayableUrlList,
                playableHostList = settingsViewModel.iptvChannelLinePlayableHostList,
                disabledUrlList = settingsViewModel.iptvChannelLineDisabledUrlList,
            )
            val targetLine = lineList.getOrNull(targetLineIdx)
            val currentLine = mainContentState.currentChannelLine
            val isSamePlaybackTarget =
                initCurrentChannel.name == mainContentState.currentChannel.name &&
                    initCurrentChannel.standardName == mainContentState.currentChannel.standardName &&
                    targetLineIdx == mainContentState.currentChannelLineIdx &&
                    targetLine?.url == currentLine.url

            if (!isSamePlaybackTarget || pendingPlayback != null) {
                log.i("加载就绪，切换至对应频道: ${initCurrentChannel.name}${if (pendingPlayback != null) "（回看 ${pendingPlayback.title}）" else ""}")
                mainContentState.changeCurrentChannel(
                    initCurrentChannel,
                    targetLineIdx.takeIf { it >= 0 },
                    pendingPlayback,
                )
            }
        } else {
            val firstChannel = channelGroupList.channelFirstOrNull()
            if (firstChannel != null) {
                log.i("首次启动，选择第一个频道: ${firstChannel.name}")
                mainContentState.changeCurrentChannel(firstChannel)
            }
        }
    }

    LaunchedEffect(voiceKeyword, isReady, channelCatalogReady) {
        if (voiceKeyword == null || !isReady || !channelCatalogReady) return@LaunchedEffect
        val channelList = filteredChannelGroupListProvider().channelList
        val matchChannel = VoiceChannelMatcher.match(voiceKeyword, channelList)
        if (matchChannel != null) {
            mainContentState.changeCurrentChannel(matchChannel)
            Snackbar.show("已为您切换至：${matchChannel.name}")
        } else {
            Snackbar.show("未找到频道：$voiceKeyword", type = SnackbarType.ERROR)
        }
        onVoiceKeywordConsumed()
    }

    val channelNumberSelectState = rememberChannelNumberSelectState(
        channelGroupListProvider = filteredChannelGroupListProvider,
        mainContentState = mainContentState,
    )
    val handleBack: () -> Unit = {
        if (channelNumberSelectState.channelNumber.isNotEmpty()) {
            channelNumberSelectState.cancel()
        } else {
            onBackPressed()
        }
    }
    // 组合期注册，晚于根节点、早于子面板；Android 16 上面板回调仍能优先关闭面板。
    BackHandler(onBack = handleBack)
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    // 全屏三区滑动：落点所在区域 + 上滑/下滑各自绑定一个操作；横向滑动派发左右键动作（默认换源）。
    // 亮度、音量由 PlayerSwipeState 跟手连续调节，其余操作回到这里与遥控按键同一套派发。
    val playerSwipeState = rememberPlayerSwipeState { action ->
        getKeyDownEvent(action, settingsViewModel, mainContentState, isLoading)
    }
    // 遥控按键派发入口：亮度/音量借滑动状态的步进（同一份窗口音量与提示），其余交给 getKeyDownEvent
    val dispatchControlAction: (KeyDownAction) -> Unit = { action ->
        when (action) {
            KeyDownAction.BrightnessUp, KeyDownAction.BrightnessDown,
            KeyDownAction.VolumeUp, KeyDownAction.VolumeDown,
            -> playerSwipeState.step(action)

            else -> getKeyDownEvent(action, settingsViewModel, mainContentState, isLoading)
        }
    }
    val hazeState = rememberHazeState()
    val childPadding = rememberChildPadding()
    val isPortrait = isPortraitLayout()
    var portraitVideoHeightPx by remember { mutableIntStateOf(0) }
    // 大屏分栏（平板横持、书本 / 双屏左右分，桌面姿态上下分）：视频与面板按栏摆放，见 PortraitPlayerPanes
    val paneLayoutState = rememberPaneLayoutState()
    val isPortraitPanes = isPortrait && paneLayoutState.split != PaneSplit.NONE
    // 融合频道校准页开着：视频挪进预览窗，播放页自己的浮层、竖屏面板让开（只在开关页时重组）
    val isFusionCalibrating = mainContentState.fusionCalibration != null
    // 校准页按安全区排版，预览窗的位置要和它一致
    val calibrationInsets = WindowInsets.safeDrawing
    // 竖屏面板的当前 Tab 放在这里：全屏（横屏）时面板不在界面上，退回竖屏后仍回到原来的 Tab
    var portraitTab by rememberSaveable { mutableStateOf(PortraitPlayerTab.CHANNELS) }
    // 竖屏没有这些横屏浮层（由下方面板代替）。只要竖屏期间它们被按键打开，立刻关掉，
    // 防止转回横屏时突然弹出。
    LaunchedEffect(isPortrait) {
        if (!isPortrait) return@LaunchedEffect
        snapshotFlow {
            mainContentState.isChannelScreenVisible ||
                mainContentState.isEpgScreenVisible ||
                mainContentState.isQuickOpScreenVisible ||
                mainContentState.isTempChannelScreenVisible
        }.collect { anyVisible ->
            if (anyVisible) {
                mainContentState.isChannelScreenVisible = false
                mainContentState.isEpgScreenVisible = false
                mainContentState.isQuickOpScreenVisible = false
                mainContentState.isTempChannelScreenVisible = false
            }
        }
    }
    // 从 QuickOpScreen 的两个回调里原样搬出来，竖屏「更多」Tab 也要用
    val onClearCacheCb: () -> Unit = {
        settingsViewModel.iptvChannelLinePlayableHostList = emptySet()
        settingsViewModel.iptvChannelLinePlayableUrlList = emptySet()
        coroutineScope.launch {
            AppCacheCleaner.clearCurrentSourceCaches(
                settingsViewModel.iptvSourceCurrent,
                settingsViewModel.epgSourceCurrent,
            )
            Snackbar.show("缓存已清除，请重启应用")
        }
    }
    val onForceSoftDecodeModifiedCb: () -> Unit = {
        if (Configs.videoPlayerDecoderConfig == 0) {
            Configs.globalVideoPlayerForceSoftDecode = Configs.videoPlayerForceSoftDecode
        } else {
            saveVideoPlayerConfigSync(mainContentState.currentChannelLine?.playableUrl, Configs.videoPlayerCore)
        }
    }

    val parentSelectHandler: (() -> Unit)? =
        {
            if (channelNumberSelectState.channelNumber.isNotEmpty()) {
                channelNumberSelectState.confirm()
            } else {
                dispatchControlAction(Configs.keyDownEventSelect)
            }
        }
    val parentLongSelectHandler: (() -> Unit)? =
        {
            dispatchControlAction(Configs.keyDownEventLongSelect)
        }
    val parentContinuousLongSelectHandler: (() -> Unit)? =
        {
            val action = Configs.keyDownEventLongSelect
            if (action == KeyDownAction.SeekForward || action == KeyDownAction.SeekBackward) {
                getKeyDownEvent(action, settingsViewModel, mainContentState, isLoading, showSeekFeedback = false)
            }
        }

    val longPressSeekTracker = remember { LongPressSeekTracker() }
    // 长按/连按方向键快进快退：固定 1 分钟步进，提示显示本次长按累计的位移
    fun handleLongPressSeek(actionEvent: KeyDownAction, isPressStart: Boolean) {
        if (!actionEvent.isSeekAction()) return
        val stepMs = if (actionEvent == KeyDownAction.SeekForward) {
            KEY_LONG_PRESS_SEEK_STEP_MS
        } else {
            -KEY_LONG_PRESS_SEEK_STEP_MS
        }
        showLongPressSeekFeedback(longPressSeekTracker.step(stepMs, isPressStart))
        seekByKey(mainContentState, stepMs)
    }

    // 播放页的按键处理都挂在根节点 popupable 焦点之后，进入时必须让它拿到焦点。
    // 冷启动首帧很重，组合里那次请求可能还没生效：等一帧再补，仍没拿到再补一帧；
    // 已有焦点（包括刚弹出的提示框）时不抢。
    val rootFocusRequester = remember { FocusRequester() }
    var rootHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repeat(2) {
            withFrameNanos { }
            if (rootHasFocus) return@LaunchedEffect
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onSurface,
    ) {
        Box(
            modifier = modifier
                // Compose 把返回键「按下」当成 FocusDirection.Exit：焦点会从下面 popupable 的焦点节点退出去，
                // 按键「抬起」时就到不了更下面的 backHandler，于是第一次返回只挪了焦点，要按两次才生效
                // （竖屏退出播放页、全屏退回竖屏都是这样）。返回逻辑本来就在抬起时处理，按下在这里吃掉即可。
                // 电视同样如此：开机直进直播时第一次返回没反应，第二次才被 Activity 层兜底直接退出。
                .onPreviewKeyEvent { it.key == Key.Back && it.type == KeyEventType.KeyDown }
                // popupable 外面不要再套 focusable：外层焦点节点后面没有任何按键处理，焦点一旦落到它上面
                // （焦点退出、从 View 系统重新进入 Compose 时会优先选最外层可聚焦节点），遥控器所有按键都失效。
                .onFocusChanged { rootHasFocus = it.hasFocus }
                .focusRequester(rootFocusRequester)
                .popupable()
                .backKeyHandler(onBackPressed = handleBack)
                .hazeSource(state = hazeState)
                .handleKeyEvents(
                    onUp = {
                        dispatchControlAction(Configs.keyDownEventUp)
                    },
                    onDown = {
                        dispatchControlAction(Configs.keyDownEventDown)
                    },
                    onLeft = {
                        dispatchControlAction(Configs.keyDownEventLeft)
                    },
                    onRight = {
                        dispatchControlAction(Configs.keyDownEventRight)
                    },
                    onLongUp = {
                        dispatchControlAction(Configs.keyDownEventLongUp)
                    },
                    onLongPressStartUp = {
                        handleLongPressSeek(Configs.keyDownEventLongUp, isPressStart = true)
                    },
                    onLongPressEndUp = {
                        val action = Configs.keyDownEventLongUp
                        if (!action.isSeekAction()) {
                            dispatchControlAction(action)
                        }
                    },
                    onContinuousLongUp = {
                        handleLongPressSeek(Configs.keyDownEventLongUp, isPressStart = false)
                    },
                    onSelect = parentSelectHandler,
                    onLongSelect = parentLongSelectHandler,
                    onContinuousLongSelect = parentContinuousLongSelectHandler,
                    onSettings = { mainContentState.isQuickOpScreenVisible = true },
                    onLongLeft = {
                        dispatchControlAction(Configs.keyDownEventLongLeft)
                    },
                    onLongPressStartLeft = {
                        handleLongPressSeek(Configs.keyDownEventLongLeft, isPressStart = true)
                    },
                    onLongPressEndLeft = {
                        val action = Configs.keyDownEventLongLeft
                        if (!action.isSeekAction()) {
                            dispatchControlAction(action)
                        }
                    },
                    onContinuousLongLeft = {
                        handleLongPressSeek(Configs.keyDownEventLongLeft, isPressStart = false)
                    },
                    onLongRight = {
                        dispatchControlAction(Configs.keyDownEventLongRight)
                    },
                    onLongPressStartRight = {
                        handleLongPressSeek(Configs.keyDownEventLongRight, isPressStart = true)
                    },
                    onLongPressEndRight = {
                        val action = Configs.keyDownEventLongRight
                        if (!action.isSeekAction()) {
                            dispatchControlAction(action)
                        }
                    },
                    onContinuousLongRight = {
                        handleLongPressSeek(Configs.keyDownEventLongRight, isPressStart = false)
                    },
                    onLongDown = {
                        dispatchControlAction(Configs.keyDownEventLongDown)
                    },
                    onLongPressStartDown = {
                        handleLongPressSeek(Configs.keyDownEventLongDown, isPressStart = true)
                    },
                    onLongPressEndDown = {
                        val action = Configs.keyDownEventLongDown
                        if (!action.isSeekAction()) {
                            dispatchControlAction(action)
                        }
                    },
                    onContinuousLongDown = {
                        handleLongPressSeek(Configs.keyDownEventLongDown, isPressStart = false)
                    },
                    onNumber = { channelNumberSelectState.input(it) },
                    enableTouch = !isPortrait,
                )
                .ifElse(
                    !isPortrait,
                    Modifier.playerSwipeGestures(playerSwipeState),
                )
                .handleAppRemoteKeys(
                    onFastForward = {
                        getKeyDownEvent(
                            KeyDownAction.SeekForward,
                            settingsViewModel,
                            mainContentState,
                            isLoading,
                        )
                    },
                    onRewind = {
                        getKeyDownEvent(
                            KeyDownAction.SeekBackward,
                            settingsViewModel,
                            mainContentState,
                            isLoading,
                        )
                    },
                    onChannelLine = {
                        mainContentState.isChannelLineScreenVisible =
                            !mainContentState.isChannelLineScreenVisible
                    },
                    onAudioTracks = {
                        mainContentState.isAudioTracksScreenVisible =
                            !mainContentState.isAudioTracksScreenVisible
                    },
                    onSubtitleTracks = {
                        mainContentState.isSubtitleTracksScreenVisible =
                            !mainContentState.isSubtitleTracksScreenVisible
                    },
                    onInfo = {
                        Configs.debugShowVideoPlayerMetadata =
                            !Configs.debugShowVideoPlayerMetadata
                    },
                    onDashboardToggle = { toDashboardScreen() },
                    onProgrammeGuide = {
                        mainContentState.isEpgScreenVisible =
                            !mainContentState.isEpgScreenVisible
                    },
                    onGlobalEpgToggle = {
                        val playback = mainContentState.currentPlaybackEpgProgrammeForGuide
                        if (playback?.isVirtual == false) {
                            toEpgGuideScreen(mainContentState.currentChannel.hash, playback.startAt)
                        } else {
                            toEpgGuideScreen(null, null)
                        }
                    },
                )
                // 分栏几何以这个 Box 为坐标原点：视频 Box 与面板都从这里摆放
                .ifElse(isPortrait, Modifier.paneContainer(paneLayoutState)),
        ) {
            // 更新强提醒：播放器进程（开机直进直播）没有 MainScreen 的启动检查，
            // 全屏提醒必须挂在这里，否则开关打开也只会漏掉提醒。
            // 回看结束、预约到点这类提示出现时让位，避免全屏层把它们盖住。
            UpdateRemindScreen(
                suppressedProvider = {
                    mainContentState.isPlaybackEndedOptionScreenVisible
                        || settingsViewModel.epgChannelReserveList.any { System.currentTimeMillis() > it.startAt }
                },
            )

            // 视频容器：横竖屏、分栏都是同一个调用点，只换 modifier —— 旋转、折叠 / 展开、进出全屏时播放器不会被销毁重建
            Box(
                modifier = Modifier
                    // 融合频道校准页的预览窗：常驻最外层，校准时把视频摆进预览窗，平时原样透传（只读状态、只重新布局）
                    .fusionCalibrationPreview { width, height ->
                        if (mainContentState.fusionCalibration == null) {
                            null
                        } else {
                            FusionCalibrationGeometry.previewRectPx(
                                isPortrait = isPortrait,
                                isPanes = isPortraitPanes,
                                widthPx = width,
                                heightPx = height,
                                density = density,
                                topInsetPx = calibrationInsets.getTop(this),
                                bottomInsetPx = calibrationInsets.getBottom(this),
                            )
                        }
                    }
                    .then(
                        if (isPortraitPanes) {
                            Modifier.portraitPaneVideo(paneLayoutState)
                        } else if (isPortrait) {
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .onSizeChanged { portraitVideoHeightPx = it.height }
                        } else {
                            Modifier.fillMaxSize()
                        },
                    ),
            ) {
                VideoPlayerScreen(
                    state = videoPlayerState,
                    // 竖屏画面太小不叠播放器信息，改由「更多 → 播放器信息」弹层显示
                    showMetadataProvider = { !isPortrait && Configs.debugShowVideoPlayerMetadata },
                    // 融合频道的实时字幕在声音一路跑，领先量读它
                    asrAheadLeadMsProvider = { mainContentState.asrPlayerState.asrAheadLeadMs },
                    forceTextureView = false,
                    lineProvider = {
                        // 读取令牌以建立重组依赖：RELOAD_URL 模式 seek 后令牌自增，
                        // 即使 ChannelLine 引用未变也能让 WebViewScreen 重算 playableUrl 并 loadUrl。
                        mainContentState.webViewReloadToken
                        mainContentState.currentChannelLine
                    },
                    closeTempChannelScreen = { mainContentState.isTempChannelScreenVisible = false },
                    onSelect = { mainContentState.isChannelScreenVisible = true },
                    onLongSelect = { mainContentState.isQuickOpScreenVisible = true },
                )

                // 换台时黑屏：从发起换台到新画面就绪前盖住上一频道的残留画面
                if (mainContentState.isChannelChangeBlackScreenVisible) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(Color.Black),
                    )
                }

                // 左下角状态标志：时移与回放共用同一套样式，按时移/回放/直播三态取文字
                val playbackBadgeResId = when {
                    mainContentState.isInTimeShift -> R.string.ui_channel_info_time_shift
                    mainContentState.currentPlaybackEpgProgramme?.isVirtual == false -> R.string.ui_channel_info_replay
                    else -> null
                }
                if (Configs.uiShowReplayBadge && playbackBadgeResId != null) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = childPadding.start, bottom = childPadding.bottom)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlineText(
                            text = stringResource(playbackBadgeResId),
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 24.sp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                            outlineColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                        )
                    }
                }

                if (isPortrait && !isFusionCalibrating) {
                    PortraitVideoOverlay(
                        titleProvider = { mainContentState.currentChannel.name },
                        isPlayingProvider = { videoPlayerState.isPlaying },
                        isPlaybackProvider = { mainContentState.currentPlaybackEpgProgramme?.isVirtual == false },
                        isTimeShiftProvider = { mainContentState.isInTimeShift },
                        onTogglePlay = {
                            if (videoPlayerState.isPlaying) videoPlayerState.pause() else videoPlayerState.play()
                        },
                        onPrevChannel = { mainContentState.changeCurrentChannelToPrev() },
                        onNextChannel = { mainContentState.changeCurrentChannelToNext() },
                        // 与横屏同一套全屏三区滑动：落点分左/中/右，各自执行配置的操作
                        gestureModifier = Modifier.playerSwipeGestures(playerSwipeState),
                        onBack = onBackPressed,
                        onShowController = { mainContentState.isVideoPlayerControllerScreenVisible = true },
                        onFullscreen = onRequestFullscreen,
                    )
                }

                // 滑动调亮度/音量的屏上提示：横竖屏都画在视频区中央
                PlayerSwipeIndicatorOverlay(
                    state = playerSwipeState,
                    modifier = Modifier.matchParentSize(),
                )
            }

            // 校准页没有底色，竖屏面板要让开，否则会从页面底下透出来
            if (isPortraitPanes && !isFusionCalibrating) {
                PortraitPlayerPanes(
                    paneLayoutState = paneLayoutState,
                    modifier = Modifier.fillMaxSize(),
                    tab = portraitTab,
                    onTabChange = { portraitTab = it },
                    mainContentState = mainContentState,
                    isLoadingProvider = { uiState is MainUiState.Loading },
                    filteredChannelGroupListProvider = filteredChannelGroupListProvider,
                    favoriteChannelListProvider = favoriteChannelListProvider,
                    historyChannelListProvider = historyChannelListProvider,
                    epgListProvider = epgListProvider,
                    onChannelFavoriteToggle = onChannelFavoriteToggle,
                    onRequestFullscreen = onRequestFullscreen,
                    toSettingsScreen = toSettingsScreen,
                    toDashboardScreen = toDashboardScreen,
                    toEpgGuideScreen = toEpgGuideScreen,
                    onClearCache = onClearCacheCb,
                    onForceSoftDecodeModified = onForceSoftDecodeModifiedCb,
                )
            } else if (isPortrait && !isPortraitPanes && portraitVideoHeightPx > 0 && !isFusionCalibrating) {
                PortraitPlayerPanel(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = with(LocalDensity.current) { portraitVideoHeightPx.toDp() }),
                    tab = portraitTab,
                    onTabChange = { portraitTab = it },
                    mainContentState = mainContentState,
                    isLoadingProvider = { uiState is MainUiState.Loading },
                    filteredChannelGroupListProvider = filteredChannelGroupListProvider,
                    favoriteChannelListProvider = favoriteChannelListProvider,
                    historyChannelListProvider = historyChannelListProvider,
                    epgListProvider = epgListProvider,
                    onChannelFavoriteToggle = onChannelFavoriteToggle,
                    onRequestFullscreen = onRequestFullscreen,
                    toSettingsScreen = toSettingsScreen,
                    toDashboardScreen = toDashboardScreen,
                    toEpgGuideScreen = toEpgGuideScreen,
                    onClearCache = onClearCacheCb,
                    onForceSoftDecodeModified = onForceSoftDecodeModifiedCb,
                )
            }
        }

        Visibility({
            !isPortrait && Configs.uiShowEpgProgrammePermanentProgress && mainContentState.fusionCalibration == null
        }) {
            EpgProgrammeProgressScreen(
                currentEpgProgrammeProvider = {
                    mainContentState.currentPlaybackEpgProgramme ?: mainContentState.currentEpgProgramme
                },
                refreshKeyProvider = {
                    mainContentState.currentChannel.hash to mainContentState.currentPlaybackEpgProgramme?.startAt
                },
                videoPlayerCurrentPositionProvider = {
                    val playback = mainContentState.currentPlaybackEpgProgramme
                    val normalizedPosition = normalizeEpochPlayerPosition(
                        videoPlayerState.currentPosition,
                        mainContentState.videoPlayerEpochAnchorMs,
                    )
                    if(playback != null){
                        var startAt = mainContentState.videoPlayerStartPosOnReloadMode
                        if(startAt < 0L) startAt = playback.startAt
                        startAt + normalizedPosition
                    }else{
                        // val programme = mainContentState.currentEpgProgramme
                        // if(programme?.startAt != null) programme.startAt + videoPlayerState.currentPosition
                        // else System.currentTimeMillis()
                        var startAt = mainContentState.videoPlayerStartPosOnReloadMode
                        if(startAt > 0L) startAt + normalizedPosition
                        else -1L
                    }
                },
            )

        }

        Visibility({
            !isPortrait
                && !mainContentState.isTempChannelScreenVisible
                    && !mainContentState.isChannelScreenVisible
                    && !mainContentState.isIptvSourceScreenVisible
                    && !mainContentState.isQuickOpScreenVisible
                    && !mainContentState.isEpgScreenVisible
                    && !mainContentState.isChannelLineScreenVisible
                    // 右侧选择面板与播放控制打开时也让开：时钟的角落渐变会叠在面板渐变上、文字压到面板标题
                    && !mainContentState.isVideoPlayerDisplayModeScreenVisible
                    && !mainContentState.isVideoPlayerCoreScreenVisible
                    && !mainContentState.isVideoPlayerSuperResolutionScreenVisible
                    && !mainContentState.isVideoPlayerFrameInterpolationScreenVisible
                    && !mainContentState.isVideoTracksScreenVisible
                    && !mainContentState.isAudioTracksScreenVisible
                    && !mainContentState.isSubtitleTracksScreenVisible
                    && !mainContentState.isVideoPlayerControllerScreenVisible
                    && channelNumberSelectState.channelNumber.isEmpty()
                    // 校准页是整页，有自己的顶栏
                    && mainContentState.fusionCalibration == null
        }) {
            DatetimeScreen(showModeProvider = { Configs.uiTimeShowMode })
        }

        ChannelNumberSelectScreen(hazeStateProvider = { hazeState },channelNumberProvider = { channelNumberSelectState.channelNumber })

        Visibility({
            !isPortrait
                && mainContentState.isTempChannelScreenVisible
                    && Configs.iptvChannelChangeShowInfoPanel
                    && !mainContentState.isChannelScreenVisible
                    && !mainContentState.isIptvSourceScreenVisible
                    && !mainContentState.isQuickOpScreenVisible
                    && !mainContentState.isEpgScreenVisible
                    && !mainContentState.isChannelLineScreenVisible
                    && !mainContentState.isVideoPlayerControllerScreenVisible
                    && channelNumberSelectState.channelNumber.isEmpty()
                    && mainContentState.fusionCalibration == null
        }) {
            ChannelTempScreen(
                hazeStateProvider = { hazeState },
                channelProvider = { mainContentState.currentChannel },
                channelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                recentEpgProgrammeProvider = {
                    epgListProvider().recentProgramme(mainContentState.currentChannel, epgSourceFollowIptv)
                },
                isInTimeShiftProvider = { mainContentState.isInTimeShift },
                currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
                playerMetadataProvider = { videoPlayerState.metadata },
                realtimeBitrateProvider = { videoPlayerState.realtimeBitrate },
                isFavoriteProvider = {
                    Configs.iptvChannelFavoriteEnable &&
                        favoriteChannelListProvider().any { it.name == mainContentState.currentChannel.name }
                },
                // 节目图只在换台信息条显示
                showProgrammeImage = true,
            )
        }

        PopupContent(
            visibleProvider = { !isPortrait && mainContentState.isEpgScreenVisible },
            onDismissRequest = { mainContentState.isEpgScreenVisible = false },
        ) {
            EpgScreen(
                epgProvider = {
                    epgListProvider().match(mainContentState.currentChannel, Configs.epgSourceFollowIptv) ?: Epg.empty(
                        mainContentState.currentChannel
                    )
                },
                epgProgrammeReserveListProvider = {
                    EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList.filter {
                        it.channel == mainContentState.currentChannel.name
                    })
                },
                supportPlaybackProvider = { mainContentState.supportPlayback },
                currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgrammeForGuide },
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
                hazeState = hazeState,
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
                    Configs.iptvChannelGroupHiddenList = emptySet()
                    settingsViewModel.iptvChannelLastPlay = Channel.EMPTY
                    settingsViewModel.iptvChannelLastPlayLineIdx = 0
                    Configs.setChannelChangeScope(ChannelChangeSource.Auto)
                    onIptvSourceChangedInPlace(it, null)
                },
                refresh = {
                    settingsViewModel.iptvSourceList = Configs.iptvSourceList
                },
                hazeState = hazeState,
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
                onLineLongPressed = { line ->
                    val disabledUrls = settingsViewModel.iptvChannelLineDisabledUrlList
                    settingsViewModel.iptvChannelLineDisabledUrlList = if (line.url in disabledUrls) {
                        disabledUrls - line.url
                    } else {
                        disabledUrls + line.url
                    }
                },
                hazeState = hazeState,
                onClose = { mainContentState.isChannelLineScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isVideoPlayerControllerScreenVisible },
            onDismissRequest = { mainContentState.isVideoPlayerControllerScreenVisible = false },
        ) {
            val epgSourceFollowIptv = Configs.epgSourceFollowIptv
            val hour0 = 0L - TimeZone.getDefault().getRawOffset().toLong() // 用于调整时区偏移，避免进度条显示异常
            val playback = mainContentState.currentPlaybackEpgProgramme
            // EPG 时间轴：seek 方式为重载URL且线路支持回看、频道有真实节目单时，
            // 播放控制界面以 EPG 时间轴代替进度条；节目单按频道缓存，浮层打开期间不随 EPG 刷新变化。
            val epgTimelineEnabled = Configs.videoPlayerEpgTimeline &&
                Configs.videoPlayerSeekToMode == VideoPlayerSeekToMode.RELOAD_URL &&
                mainContentState.supportPlayback
            val epgTimelineProgrammes = remember(
                mainContentState.currentChannel,
                epgTimelineEnabled,
            ) {
                if (!epgTimelineEnabled) emptyList()
                else epgListProvider()
                    .match(mainContentState.currentChannel, Configs.epgSourceFollowIptv)
                    ?.programmeList.orEmpty()
            }
            var pausedVirtualPosition by remember(playback) { mutableLongStateOf(-1L) }
            var pausedVirtualPlayerPosition by remember(playback) { mutableLongStateOf(-1L) }
            val currentPositionProvider = {
                reloadPlaybackControllerPosition(
                    playbackStartAt = playback?.startAt ?: 0L,
                    isVirtualPlayback = playback?.isVirtual == true,
                    reloadStartAt = mainContentState.videoPlayerStartPosOnReloadMode,
                    playerPosition = videoPlayerState.currentPosition,
                    isPlaying = videoPlayerState.isPlaying,
                    pausedVirtualPosition = pausedVirtualPosition,
                    pausedVirtualPlayerPosition = pausedVirtualPlayerPosition,
                    now = System.currentTimeMillis(),
                    epochAnchorMs = mainContentState.videoPlayerEpochAnchorMs,
                )
            }
            VideoPlayerControllerScreen(
                isVideoPlayerPlayingProvider = { videoPlayerState.isPlaying },
                isVideoPlayerBufferingProvider = { videoPlayerState.isBuffering },
                videoPlayerCurrentPositionProvider = {
                    val mode = Configs.videoPlayerSeekToMode
                    if (mode == VideoPlayerSeekToMode.RELOAD_URL &&
                        mainContentState.supportPlayback && playback != null
                    ) {
                        currentPositionProvider()
                    } else {
                        videoPlayerState.currentPosition + hour0
                    }
                },
                videoPlayerDurationProvider = {
                    val mode = Configs.videoPlayerSeekToMode
                    if (mode == VideoPlayerSeekToMode.RELOAD_URL &&
                        mainContentState.supportPlayback
                    ) {
                        val playback = mainContentState.currentPlaybackEpgProgramme
                        if (playback != null) {
                            if(playback.isVirtual)
                                playback.startAt to -1
                            else
                                playback.startAt to playback.endAt
                        } else {
                            log.i("此处（1）不应该被触发")
                            val nowAbs = System.currentTimeMillis()
                            val programme = mainContentState.currentEpgProgramme
                            val start = programme?.startAt ?: (nowAbs - videoPlayerState.duration)
                            val end = programme?.endAt ?: -1
                            start to end
                        }
                    } else {
                        hour0 to videoPlayerState.duration + hour0
                    }
                },
                videoPlayerSpeedProvider = { videoPlayerState.currentSpeed },
                epgTimelineProgrammesProvider = {
                    if (epgTimelineEnabled) epgTimelineProgrammes.takeIf { it.isNotEmpty() } else null
                },
                onVideoPlayerSetSpeed = { speed -> videoPlayerState.setSpeed(speed) },
                onVideoPlayerPlay = {
                    videoPlayerState.play()
                },
                onVideoPlayerPause = {
                    if (playback?.isVirtual == true &&
                        Configs.videoPlayerSeekToMode == VideoPlayerSeekToMode.RELOAD_URL &&
                        mainContentState.supportPlayback
                    ) {
                        val playerPosition = videoPlayerState.currentPosition
                        val currentPosition = currentPositionProvider()
                        pausedVirtualPosition = currentPosition
                        pausedVirtualPlayerPosition = playerPosition
                    }
                    videoPlayerState.pause()
                },
                onVideoPlayerSeekTo = { deltaMs ->
                    val mode = Configs.videoPlayerSeekToMode
                    if (mode == VideoPlayerSeekToMode.RELOAD_URL && mainContentState.supportPlayback) {
                        val playback = mainContentState.currentPlaybackEpgProgramme
                        if (playback != null) {
                            // 使用用户点击的原始节目信息作为时间范围
                            val updatedEnd = if (playback.isVirtual) System.currentTimeMillis() else playback.endAt
                            // 目标贴近回放结束会生成 start == end 的退化 playseek 区间（服务端 400），
                            // 按场景留出最小可播窗口后再重载。
                            val seekHi = resolveReloadSeekUpperBound(
                                playback.startAt,
                                updatedEnd,
                                playback.isVirtual,
                            )
                            val currentPos = (playback.startAt + deltaMs).coerceIn(playback.startAt, seekHi)
                            val updatedPlayback = playback.copy(startAt = currentPos, endAt = updatedEnd)
                            mainContentState.changeCurrentChannel(
                                mainContentState.currentChannel,
                                mainContentState.currentChannelLineIdx,
                                updatedPlayback,
                                isReplacePlaybackEpgProgramme = false,
                            )
                        } else {
                            log.i("此处（2）不应该被触发")
                            videoPlayerState.seekTo(deltaMs)
                        }
                    } else {
                        videoPlayerState.seekTo(deltaMs)
                    }
                },
                onVideoPlayerBackToLive = {
                    // 与播放结束/EPG 界面的回直播一致：清除回放节目单并按直播重载，
                    // 同时收起控制器，避免浮层里残留旧的时移节目状态。
                    mainContentState.isVideoPlayerControllerScreenVisible = false
                    mainContentState.changeCurrentChannel(
                        mainContentState.currentChannel,
                        mainContentState.currentChannelLineIdx,
                        null,
                    )
                },
                onVideoPlayerPlayProgramme = { programme ->
                    // 与 EPG 界面点选回看节目一致：按该节目时间窗重载，收起控制器
                    mainContentState.isVideoPlayerControllerScreenVisible = false
                    mainContentState.changeCurrentChannel(
                        mainContentState.currentChannel,
                        mainContentState.currentChannelLineIdx,
                        programme,
                    )
                },
                hazeState = hazeState,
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
                    Configs.videoPlayerDisplayMode = videoPlayerState.displayMode
                    Snackbar.show("已应用到全局")
                },
                hazeState = hazeState,
                onClose = { mainContentState.isVideoPlayerDisplayModeScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isVideoPlayerCoreScreenVisible },
            onDismissRequest = { mainContentState.isVideoPlayerCoreScreenVisible = false },
        ) {
            VideoPlayerCoreScreen(
                currentCoreProvider = { Configs.videoPlayerCore },
                onCoreChanged = {
                    if (Configs.videoPlayerDecoderConfig == 0) {
                        Configs.globalVideoPlayerCore = it
                        Configs.globalVideoPlayerForceSoftDecode = Configs.videoPlayerForceSoftDecode
                    } else {
                        // 用 playableUrl（已剥离 $别名）作为记忆键，与 applyVideoPlayConfig 的匹配 URL 一致
                        saveVideoPlayerConfigSync(mainContentState.currentChannelLine?.playableUrl, it)
                    }
                    Configs.videoPlayerCore = it
                    mainContentState.isVideoPlayerCoreScreenVisible = false
                },
                hazeState = hazeState,
                onClose = { mainContentState.isVideoPlayerCoreScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isVideoPlayerSuperResolutionScreenVisible },
            onDismissRequest = { mainContentState.isVideoPlayerSuperResolutionScreenVisible = false },
        ) {
            VideoPlayerSuperResolutionScreen(
                currentModeProvider = { Configs.videoPlayerSuperResolutionMode },
                onModeChanged = {
                    Configs.videoPlayerSuperResolutionMode = it
                    Configs.globalVideoPlayerSuperResolutionMode = it
                    when (it) {
                        Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN -> {
                            RealtimeVulkanEnhancementRuntimeManager.requestDownload(
                                RealtimeVulkanRuntimeKind.REAL_ESRGAN,
                            )
                            Snackbar.show(
                                Globals.context.getString(
                                    R.string.ui_player_view_enhancement_runtime_download_started,
                                ),
                            )
                        }
                        else -> Unit
                    }
                    mainContentState.isVideoPlayerSuperResolutionScreenVisible = false
                },
                hazeState = hazeState,
                onClose = { mainContentState.isVideoPlayerSuperResolutionScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isVideoPlayerFrameInterpolationScreenVisible },
            onDismissRequest = { mainContentState.isVideoPlayerFrameInterpolationScreenVisible = false },
        ) {
            VideoPlayerFrameInterpolationScreen(
                currentModeProvider = { Configs.videoPlayerFrameInterpolationMode },
                targetFpsProvider = { Configs.videoPlayerInterpolationTargetFps },
                onModeChanged = {
                    Configs.videoPlayerFrameInterpolationMode = it
                    Configs.globalVideoPlayerFrameInterpolationMode = it
                    if (it == Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN) {
                        RealtimeVulkanEnhancementRuntimeManager.requestDownload(
                            RealtimeVulkanRuntimeKind.RIFE,
                        )
                        Snackbar.show(
                            Globals.context.getString(
                                R.string.ui_player_view_enhancement_runtime_download_started,
                            ),
                        )
                    }
                    mainContentState.isVideoPlayerFrameInterpolationScreenVisible = false
                },
                onTargetFpsChanged = {
                    Configs.videoPlayerInterpolationTargetFps = it
                    Configs.globalVideoPlayerInterpolationTargetFps = it
                    mainContentState.isVideoPlayerFrameInterpolationScreenVisible = false
                },
                hazeState = hazeState,
                onClose = { mainContentState.isVideoPlayerFrameInterpolationScreenVisible = false },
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
                hazeState = hazeState,
                onClose = { mainContentState.isVideoTracksScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isAudioTracksScreenVisible },
            onDismissRequest = { mainContentState.isAudioTracksScreenVisible = false },
        ) {
            AudioTracksScreen(
                // 融合频道放的是声音一路的声音，音轨也在那一路选
                trackListProvider = { mainContentState.audioTrackPlayerState.metadata.audioTracks },
                onTrackChanged = {
                    mainContentState.audioTrackPlayerState.selectAudioTrack(it)
                    mainContentState.isAudioTracksScreenVisible = false
                },
                hazeState = hazeState,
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
                hazeState = hazeState,
                onClose = { mainContentState.isSubtitleTracksScreenVisible = false },
            )
        }

        // 竖屏「更多 → 播放器信息」；横屏的播放器信息是画面浮层（见 VideoPlayerScreen 的 showMetadataProvider）
        PopupContent(
            visibleProvider = { isPortrait && mainContentState.isVideoPlayerMetadataScreenVisible },
            onDismissRequest = { mainContentState.isVideoPlayerMetadataScreenVisible = false },
        ) {
            VideoPlayerMetadataSheet(
                metadataProvider = { videoPlayerState.metadata },
                realtimeBitrateProvider = { videoPlayerState.realtimeBitrate },
                realtimeFrameRateProvider = { videoPlayerState.realtimeFrameRate },
                asrAheadLeadMsProvider = { mainContentState.asrPlayerState.asrAheadLeadMs },
                hazeState = hazeState,
                onClose = { mainContentState.isVideoPlayerMetadataScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { mainContentState.isCastScreenVisible },
            onDismissRequest = { mainContentState.isCastScreenVisible = false },
        ) {
            CastScreen(
                currentChannelProvider = { mainContentState.currentChannel },
                currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                hazeState = hazeState,
                onClose = { mainContentState.isCastScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { !isPortrait && mainContentState.isQuickOpScreenVisible },
            onDismissRequest = { mainContentState.isQuickOpScreenVisible = false },
        ) {
            val fusionAudioLabel = stringResource(R.string.ui_fusion_quickop_audio)
            val fusionAudioSelf = stringResource(R.string.ui_fusion_audio_this_channel)
            QuickOpScreen(
                hazeStateProvider = { hazeState },
                currentChannelProvider = { mainContentState.currentChannel },
                currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                epgListProvider = epgListProvider,
                isInTimeShiftProvider = { mainContentState.isInTimeShift },
                currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
                videoPlayerMetadataProvider = { videoPlayerState.metadata },
                videoPlayerRealtimeBitrateProvider = { videoPlayerState.realtimeBitrate },
                videoPlayerIndicatorProvider = { mainContentState.currentChannelLine?.hybridType != ChannelLine.HybridType.WebView },
                isFavoriteProvider = {
                    Configs.iptvChannelFavoriteEnable &&
                        favoriteChannelListProvider().any { it.name == mainContentState.currentChannel.name }
                },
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
                onShowVideoPlayerCore = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isVideoPlayerCoreScreenVisible = true
                },
                onShowVideoPlayerSuperResolution = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isVideoPlayerSuperResolutionScreenVisible = true
                },
                onShowVideoPlayerFrameInterpolation = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isVideoPlayerFrameInterpolationScreenVisible = true
                },
                onVideoPlayerForceSoftDecodeModified = onForceSoftDecodeModifiedCb,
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
                onShowCast = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.isCastScreenVisible = true
                },
                // 「声音」：融合频道写声音源台名，普通频道写「本频道」；投屏推流没有订阅源，不显示
                fusionAudioLabelProvider = {
                    if (mainContentState.isExternalPlayback) {
                        null
                    } else {
                        fusionAudioLabel.format(
                            mainContentState.fusionSession?.fusion?.audio?.channel?.name ?: fusionAudioSelf,
                        )
                    }
                },
                onShowFusionAudio = {
                    mainContentState.isQuickOpScreenVisible = false
                    mainContentState.openFusionAudioShortcut()
                },
                toSettingsScreen = {
                    mainContentState.isQuickOpScreenVisible = false
                    toSettingsScreen(it)
                },
                toDashboardScreen = {
                    mainContentState.isQuickOpScreenVisible = false
                    toDashboardScreen()
                },
                onClearCache = onClearCacheCb,
                onClose = { mainContentState.isQuickOpScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { !isPortrait && mainContentState.isChannelScreenVisible && !Configs.uiUseClassicPanelScreen },
            onDismissRequest = { mainContentState.isChannelScreenVisible = false },
        ) {
            ChannelScreen(
                hazeStateProvider = { hazeState },
                channelGroupListProvider = filteredChannelGroupListProvider,
                favoriteChannelListProvider = favoriteChannelListProvider,
                historyChannelListProvider = historyChannelListProvider,
                currentChannelProvider = { mainContentState.currentChannel },
                currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                onChannelSelected = { channel, source ->
                    mainContentState.isChannelScreenVisible = false
                    Configs.setChannelChangeScope(source)
                    mainContentState.changeCurrentChannel(
                        FavoritePlaybackResolver.resolve(
                            channel = channel,
                            channelGroupList = filteredChannelGroupListProvider(),
                            favoriteChannels = favoriteChannelListProvider(),
                        ) ?: channel
                    )
                },
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                epgListProvider = epgListProvider,
                showEpgProgrammeProgressProvider = { Configs.uiShowEpgProgrammeProgress },
                isInTimeShiftProvider = { mainContentState.isInTimeShift },
                currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgramme },
                videoPlayerMetadataProvider = { videoPlayerState.metadata },
                videoPlayerRealtimeBitrateProvider = { videoPlayerState.realtimeBitrate },
                channelFavoriteEnabledProvider = { Configs.iptvChannelFavoriteEnable },
                channelFavoriteListVisibleProvider = { Configs.iptvChannelFavoriteListVisible },
                onChannelFavoriteListVisibleChange = {
                    Configs.iptvChannelFavoriteListVisible = it
                },
                channelHistoryEnabledProvider = { Configs.iptvChannelHistoryEnable },
                channelHistoryListVisibleProvider = { Configs.iptvChannelHistoryListVisible },
                onChannelHistoryListVisibleChange = {
                    Configs.iptvChannelHistoryListVisible = it
                },
                onClose = { mainContentState.isChannelScreenVisible = false },
            )
        }

        PopupContent(
            visibleProvider = { !isPortrait && mainContentState.isChannelScreenVisible && Configs.uiUseClassicPanelScreen },
            onDismissRequest = { mainContentState.isChannelScreenVisible = false },
        ) {
            ClassicChannelScreen(
                hazeStateProvider = { hazeState },
                channelGroupListProvider = filteredChannelGroupListProvider,
                favoriteChannelListProvider = favoriteChannelListProvider,
                historyChannelListProvider = historyChannelListProvider,
                currentChannelProvider = { mainContentState.currentChannel },
                currentChannelLineIdxProvider = { mainContentState.currentChannelLineIdx },
                onChannelSelected = { channel, source, groupName ->
                    mainContentState.isChannelScreenVisible = false
                    Configs.setChannelChangeScope(source, groupName)
                    mainContentState.changeCurrentChannel(
                        FavoritePlaybackResolver.resolve(
                            channel = channel,
                            channelGroupList = filteredChannelGroupListProvider(),
                            favoriteChannels = favoriteChannelListProvider(),
                        ) ?: channel
                    )
                },
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                epgListProvider = epgListProvider,
                epgProgrammeReserveListProvider = {
                    EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList)
                },
                showEpgProgrammeProgressProvider = { Configs.uiShowEpgProgrammeProgress },
                isInTimeShiftProvider = { mainContentState.isInTimeShift },
                supportPlaybackProvider = { mainContentState.isSupportPlayback(it, null) },
                currentPlaybackEpgProgrammeProvider = { mainContentState.currentPlaybackEpgProgrammeForGuide },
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
                videoPlayerRealtimeBitrateProvider = { videoPlayerState.realtimeBitrate },
                channelFavoriteEnabledProvider = { Configs.iptvChannelFavoriteEnable },
                channelFavoriteListVisibleProvider = { Configs.iptvChannelFavoriteListVisible },
                onChannelFavoriteListVisibleChange = {
                    Configs.iptvChannelFavoriteListVisible = it
                },
                channelHistoryEnabledProvider = { Configs.iptvChannelHistoryEnable },
                channelHistoryListVisibleProvider = { Configs.iptvChannelHistoryListVisible },
                onChannelHistoryListVisibleChange = {
                    Configs.iptvChannelHistoryListVisible = it
                },
                iptvSourceListProvider = { settingsViewModel.iptvSourceList },
                currentIptvSourceProvider = { settingsViewModel.iptvSourceCurrent },
                onIptvSourceChanged = { source, preview ->
                    mainContentState.isChannelScreenVisible = false
                    settingsViewModel.iptvSourceCurrent = source
                    Configs.iptvChannelGroupHiddenList = emptySet()
                    Configs.iptvChannelHiddenList = emptySet()
                    settingsViewModel.iptvChannelLastPlay = Channel.EMPTY
                    settingsViewModel.iptvChannelLastPlayLineIdx = 0
                    Configs.setChannelChangeScope(ChannelChangeSource.Auto)
                    onIptvSourceChangedInPlace(source, preview)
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
            hazeState = hazeState,
        )

        PlaybackEndedOptionScreen(
            visibleProvider = { mainContentState.isPlaybackEndedOptionScreenVisible },
            autoNextSecondsProvider = { MainContentState.PLAYBACK_END_AUTO_NEXT_SECONDS },
            onPlayNextProgramme = { mainContentState.playbackEndPlayNextProgramme() },
            onBackToLive = { mainContentState.playbackEndBackToLive() },
            hazeState = hazeState,
        )

        // 融合频道校准页：整页压在最上面，预览窗是上面的视频容器挪进来的
        if (isFusionCalibrating) {
            FusionCalibrationScreen(
                mainContentState = mainContentState,
                isPortrait = isPortrait,
                isPortraitPanes = isPortraitPanes,
                paneLayoutState = paneLayoutState,
            )
        }
    }
}

internal fun reloadPlaybackControllerPosition(
    playbackStartAt: Long,
    isVirtualPlayback: Boolean,
    reloadStartAt: Long,
    playerPosition: Long,
    isPlaying: Boolean,
    pausedVirtualPosition: Long,
    pausedVirtualPlayerPosition: Long,
    now: Long,
    epochAnchorMs: Long = -1L,
): Long {
    if (reloadStartAt >= 0L) {
        return reloadStartAt + normalizeEpochPlayerPosition(playerPosition, epochAnchorMs)
    }
    if (!isVirtualPlayback) {
        return playbackStartAt + normalizeEpochPlayerPosition(playerPosition, epochAnchorMs)
    }
    if (pausedVirtualPosition >= 0L) {
        if (!isPlaying) return pausedVirtualPosition
        if (pausedVirtualPlayerPosition >= 0L) {
            return pausedVirtualPosition +
                (playerPosition - pausedVirtualPlayerPosition).coerceAtLeast(0L)
        }
    }
    if (isPlaying) return now
    return if (playerPosition >= playbackStartAt) {
        playerPosition
    } else {
        // 直播流暂停时播放器给出的 position 仍是相对毫秒数，不能再与
        // 48 小时窗口的 epoch 起点相加，否则第一次按键会被误判在窗口最前端。
        now
    }
}

/** epoch 与相对偏移的量级分界：2001 年后的时间戳都大于它，相对偏移（最多数天）远小于它 */
private const val EPOCH_SCALE_MIN_MS = 1_000_000_000_000L

/**
 * 直播型动态流播放中，播放器位置是“墙钟时间 - 直播偏移”的 epoch 毫秒（见 Media3AsrPlaybackPosition），
 * 直接与回放窗口起点（同为 epoch）相加会得到约两倍 epoch 的巨值：进度条钉在最右、位置与总长同值重复。
 * 这里减去重载 URL 时的位置锚点，换算成“距起播的相对秒差”再参与叠加；相对偏移原样返回。
 */
internal fun normalizeEpochPlayerPosition(playerPosition: Long, epochAnchorMs: Long): Long =
    if (playerPosition >= EPOCH_SCALE_MIN_MS && epochAnchorMs >= EPOCH_SCALE_MIN_MS) {
        (playerPosition - epochAnchorMs).coerceAtLeast(0L)
    } else {
        playerPosition
    }

/**
 * 重载 URL 时的位置锚点：播放中的 epoch 位置与墙钟同源（同一台钟），可直接作锚点；
 * 暂停/未就绪时位置是相对值或已过期，退化到当前墙钟。
 */
internal fun resolveReloadEpochAnchor(
    playerPosition: Long,
    isPlaying: Boolean,
    wallClockMs: Long,
): Long =
    if (isPlaying && playerPosition >= EPOCH_SCALE_MIN_MS) playerPosition else wallClockMs

/** RELOAD_URL 回放 seek 的尾部保护：目标距回放结束至少留出该窗口，避免 start == end 的退化区间 */
private const val RELOAD_SEEK_MIN_WINDOW_MS = 60_000L

/** 直播时移（虚拟节目单）的窗口边缘保护：等于一次常规步进，后退一步（10 秒）不受影响 */
private const val LIVE_TIMESHIFT_EDGE_GAP_MS = 10_000L

/**
 * RELOAD_URL 模式的 seek 目标上限。拖到最右 / 连按快进会把目标夹到回放结束时刻，
 * start == end 的 playseek 区间会被服务端拒绝（HTTP 400），回放随即陷入重试循环；
 * 这里按场景留出最小可播窗口：有限回放留 [RELOAD_SEEK_MIN_WINDOW_MS]（保证时移源有若干分片可起播），
 * 直播时移只留 [LIVE_TIMESHIFT_EDGE_GAP_MS]（保留 10 秒步进在直播边缘的精确后退）。
 * 窗口本身小于保护值时按整个窗口处理，不把上限压到起点之前。
 */
internal fun resolveReloadSeekUpperBound(
    startBound: Long,
    endBound: Long,
    isVirtualPlayback: Boolean,
): Long {
    val window = (endBound - startBound).coerceAtLeast(0L)
    val gap = if (isVirtualPlayback) {
        minOf(LIVE_TIMESHIFT_EDGE_GAP_MS, window)
    } else {
        minOf(RELOAD_SEEK_MIN_WINDOW_MS, window)
    }
    return (endBound - gap).coerceAtLeast(startBound)
}

/** 决定当前线路会话值的全局播放器设置（见 MainContentState.applyVideoPlayConfig） */
private fun globalVideoPlayerSettingsSnapshot(): List<Any> = listOf(
    Configs.globalVideoPlayerCore,
    Configs.globalVideoPlayerForceSoftDecode,
    Configs.globalVideoPlayerSuperResolutionMode,
    Configs.globalVideoPlayerFrameInterpolationMode,
    Configs.globalVideoPlayerInterpolationTargetFps,
    Configs.globalVideoPlayerAiExecutionBackend,
    Configs.videoPlayerDecoderConfig,
    Configs.videoPlayerDecoderConfigRegexList,
    Configs.videoPlayerDecoderConfigDeviceList,
)

private fun saveVideoPlayerConfigSync(url: String?, core: Configs.VideoPlayerCore) {
    if (url.isNullOrBlank()) return
    val configList = Configs.videoPlayerDecoderConfigDeviceList.list.toMutableList()
    val pattern = if (Configs.videoPlayerDecoderConfig == 1) {
        try { java.net.URI(url).host } catch (_: Exception) { null }
    } else {
        url
    }
    if (!pattern.isNullOrBlank()) {
        configList.removeAll { it.pattern == pattern }
        configList.add(
            Configs.VideoPlayerDecoderConfig(
                pattern = pattern,
                core = core,
                forceSoftDecode = Configs.videoPlayerForceSoftDecode
            )
        )
        Configs.videoPlayerDecoderConfigDeviceList =
            Configs.VideoPlayerDecoderConfigList(configList)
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

private const val KEY_SEEK_STEP_MS = 10_000L

/** 长按/连按快进快退的步长 */
private const val KEY_LONG_PRESS_SEEK_STEP_MS = 60_000L

private fun KeyDownAction.isSeekAction(): Boolean =
    this == KeyDownAction.SeekForward || this == KeyDownAction.SeekBackward

/** 累计同一次长按产生的快进/快退位移，下一次长按（[isPressStart]）重新计数。 */
private class LongPressSeekTracker {
    private var accumulatedMs = 0L

    fun step(stepMs: Long, isPressStart: Boolean): Long {
        accumulatedMs = if (isPressStart) stepMs else accumulatedMs + stepMs
        return accumulatedMs
    }
}

/** 长按快进/快退的提示显示本次长按累计的位移（步长固定为整分钟）。 */
private fun showLongPressSeekFeedback(accumulatedMs: Long) {
    val isForward = accumulatedMs >= 0
    Snackbar.show(
        text = Globals.context.getString(
            if (isForward) R.string.ui_keydown_seek_forward_feedback_minutes
            else R.string.ui_keydown_seek_backward_feedback_minutes,
            abs(accumulatedMs) / 60_000L,
        ),
        leadingIcon = if (isForward) Filled.KeyboardDoubleArrowRightRes else Filled.KeyboardDoubleArrowLeftRes,
        isCompact = true,
        id = "seek_feedback",
    )
}

private fun seekByKey(mainContentState: MainContentState, deltaMs: Long): Boolean {
    if (mainContentState.videoPlayerState.componentNotReady != null) return false

    val playerState = mainContentState.videoPlayerState
    if (
        Configs.videoPlayerSeekToMode == VideoPlayerSeekToMode.RELOAD_URL &&
        mainContentState.supportPlayback
    ) {
        mainContentState.ensurePlaybackProgrammeForSeek()
        val playback = mainContentState.currentPlaybackEpgProgramme
        if (playback != null) {
            // 与播放控制面板保持同一套坐标：回放 seek 使用节目时间轴上的当前绝对位置，
            // 不能把每次按键都从 playback.startAt 重新加 10 秒。
            val now = System.currentTimeMillis()
            val currentPosition = reloadPlaybackControllerPosition(
                playbackStartAt = playback.startAt,
                isVirtualPlayback = playback.isVirtual,
                reloadStartAt = mainContentState.videoPlayerStartPosOnReloadMode,
                playerPosition = playerState.currentPosition,
                isPlaying = playerState.isPlaying,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = now,
                epochAnchorMs = mainContentState.videoPlayerEpochAnchorMs,
            )
            val startBound = playback.startAt
            val updatedEnd = (
                if (playback.isVirtual || playback.endAt <= startBound) now else playback.endAt
            ).coerceAtLeast(startBound)
            val newStart = (currentPosition + deltaMs).coerceIn(startBound, updatedEnd)
            if (newStart == currentPosition) return false
            // 目标贴着回放结束会生成 start == end 的退化 playseek 区间（服务端 400），
            // 夹回「距结束留出最小可播窗口」的位置；该夹取只允许后退，向前操作不做倒退跳变。
            val reloadStart = newStart.coerceAtMost(
                resolveReloadSeekUpperBound(startBound, updatedEnd, playback.isVirtual)
            )
            if (reloadStart == currentPosition || (reloadStart < currentPosition && deltaMs > 0)) return false
            val updatedPlayback = playback.copy(startAt = reloadStart, endAt = updatedEnd)
            mainContentState.changeCurrentChannel(
                mainContentState.currentChannel,
                mainContentState.currentChannelLineIdx,
                updatedPlayback,
                isReplacePlaybackEpgProgramme = false,
            )
            return true
        }
    }

    playerState.seekTo((playerState.currentPosition + deltaMs).coerceAtLeast(0L))
    return true
}

private fun getKeyDownEvent(
    actionEvent: KeyDownAction,
    settingsViewModel: SettingsViewModel,
    mainContentState: MainContentState,
    isLoading: Boolean,
    showSeekFeedback: Boolean = true,
) {
    when (actionEvent) {
        KeyDownAction.ChangeCurrentChannelToNext -> {
            mainContentState.changeCurrentChannelToNext()
        }
        KeyDownAction.ChangeCurrentChannelToPrev -> {
            mainContentState.changeCurrentChannelToPrev()
        }
        KeyDownAction.ChangeCurrentChannelLineIdxToPrev -> {
            mainContentState.changeCurrentChannelLineToPrev()
        }
        KeyDownAction.ChangeCurrentChannelLineIdxToNext -> {
            mainContentState.changeCurrentChannelLineToNext()
        }
        KeyDownAction.ToIptvSourceScreen -> { mainContentState.isIptvSourceScreenVisible = true }
        KeyDownAction.ToChannelScreen -> { if (!isLoading) mainContentState.isChannelScreenVisible = true }
        KeyDownAction.ToQuickOpScreen -> { mainContentState.isQuickOpScreenVisible = true }
        KeyDownAction.ToEpgScreen -> { mainContentState.isEpgScreenVisible = true }
        KeyDownAction.ToChannelLineScreen -> { mainContentState.isChannelLineScreenVisible = true }
        KeyDownAction.ToVideoPlayerControllerScreen -> { mainContentState.isVideoPlayerControllerScreenVisible = true }
        KeyDownAction.BackToLive -> {
            if (mainContentState.isInTimeShift ||
                mainContentState.currentPlaybackEpgProgramme?.isVirtual == false
            ) {
                mainContentState.playbackEndBackToLive()
            }
        }
        KeyDownAction.SeekForward -> {
            if (showSeekFeedback) {
                Snackbar.show(
                    text = Globals.context.getString(R.string.ui_keydown_seek_forward_feedback),
                    leadingIcon = Filled.KeyboardDoubleArrowRightRes,
                    isCompact = true,
                    id = "seek_feedback",
                )
            }
            seekByKey(mainContentState, KEY_SEEK_STEP_MS)
        }
        KeyDownAction.SeekBackward -> {
            if (showSeekFeedback) {
                Snackbar.show(
                    text = Globals.context.getString(R.string.ui_keydown_seek_backward_feedback),
                    leadingIcon = Filled.KeyboardDoubleArrowLeftRes,
                    isCompact = true,
                    id = "seek_feedback",
                )
            }
            seekByKey(mainContentState, -KEY_SEEK_STEP_MS)
        }
        // 亮度/音量由 dispatchControlAction 转交滑动状态步进（屏上提示同一款），走不到这里
        KeyDownAction.BrightnessUp, KeyDownAction.BrightnessDown,
        KeyDownAction.VolumeUp, KeyDownAction.VolumeDown,
        -> Unit

        KeyDownAction.NoAction -> {}
    }
}
