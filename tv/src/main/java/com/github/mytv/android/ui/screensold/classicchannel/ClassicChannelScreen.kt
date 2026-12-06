package com.github.mytv.android.ui.screensold.classicchannel

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.core.view.HapticFeedbackConstantsCompat
import android.view.SoundEffectConstants
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelListUnique
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.material.VideoOverlayScrimDefaults
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.screen.live.channels.components.LiveChannelsChannelInfo
import com.github.mytv.android.ui.screensold.channel.ChannelScreenTopRight
import com.github.mytv.android.ui.screensold.classicchannel.components.ClassicChannelGroupItemList
import com.github.mytv.android.ui.screensold.classicchannel.components.ClassicChannelItemList
import com.github.mytv.android.ui.screensold.classicchannel.components.ClassicEpgItemList
import com.github.mytv.android.ui.screensold.classicchannel.components.ClassicIptvSourceItemList
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.theme.SAFE_AREA_VERTICAL_PADDING
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.gridColumns
import kotlin.math.max
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.IptvSourceLoader
import com.github.mytv.android.ui.utils.IptvSourcePreview
import com.github.mytv.android.ui.utils.IptvSourcePreviewRequest
import com.github.mytv.android.ui.utils.IptvSourcePreviewRequests
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState
import com.github.mytv.android.ui.screen.components.PasswordDialog
import com.github.mytv.core.designsystem.Icon.Filled

private val ENCRYPTED_GROUP_REGEX = Regex(".*_\\d+$")

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ClassicChannelScreen(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    historyChannelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    currentChannelLineIdxProvider: () -> Int = { 0 },
    // 第二个参数是起播来源，第三个是用户点选时所在的分组名（来源为分组时用于换台）
    onChannelSelected: (Channel, ChannelChangeSource, String) -> Unit = { _, _, _ -> },
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    epgProgrammeReserveListProvider: () -> EpgProgrammeReserveList = { EpgProgrammeReserveList() },
    showEpgProgrammeProgressProvider: () -> Boolean = { false },
    onEpgProgrammePlayback: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    onEpgProgrammeReserve: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    onEpgProgrammeLive: (Channel) -> Unit = { _ -> },
    isInTimeShiftProvider: () -> Boolean = { false },
    supportPlaybackProvider: (Channel) -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    videoPlayerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    videoPlayerRealtimeBitrateProvider: () -> Int? = { null },
    channelFavoriteEnabledProvider: () -> Boolean = { false },
    channelFavoriteListVisibleProvider: () -> Boolean = { false },
    onChannelFavoriteListVisibleChange: (Boolean) -> Unit = {},
    channelHistoryEnabledProvider: () -> Boolean = { false },
    channelHistoryListVisibleProvider: () -> Boolean = { false },
    onChannelHistoryListVisibleChange: (Boolean) -> Unit = {},
    iptvSourceListProvider: () -> IptvSourceList = { IptvSourceList() },
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    onIptvSourceChanged: (IptvSource, IptvSourcePreview?) -> Unit = { _, _ -> },
    onClose: () -> Unit = {},
) {
    val hazeState = hazeStateProvider()
    val performanceMode = DevicePerformance.isLowPerformance

    var showPasswordDialog by remember { mutableStateOf(false) }
    var pendingGroup by remember { mutableStateOf<ChannelGroup?>(null) }

    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = {
        if (!showPasswordDialog) onClose()
    })
    val channelGroupList = channelGroupListProvider()
    val currentChannel = currentChannelProvider()
    val channelFavoriteListVisible = channelFavoriteListVisibleProvider()
    val channelHistoryListVisible = channelHistoryListVisibleProvider()
    val coroutineScope = rememberCoroutineScope()
    val channel_empty_string = stringResource(R.string.ui_channel_empty)
    val all_channels_string = stringResource(R.string.ui_dashboard_module_all_channels)
    val channel_favorite_string = stringResource(R.string.ui_dashboard_module_favorites)
    val channel_history_string = stringResource(R.string.ui_dashboard_module_recently_watched)
    var previewIptvSource by remember { mutableStateOf(currentIptvSourceProvider()) }
    var previewChannelGroupList by remember { mutableStateOf(channelGroupList) }
    // 初始目录已做展示处理，不能把它当成可复用的 RAW 快照。
    var loadedPreview by remember { mutableStateOf<IptvSourcePreview?>(null) }
    val previewRequests = remember(coroutineScope) {
        IptvSourcePreviewRequests(coroutineScope) { IptvSourceLoader.loadPreview(it) }
    }
    DisposableEffect(previewRequests) {
        onDispose { previewRequests.cancel() }
    }
    val emptyChannelGroup = remember {
        ChannelGroup(name = channel_empty_string)
    }
    val emptyChannelGroupList = remember {
        ChannelGroupList(listOf(emptyChannelGroup))
    }
    val epgAlways = Configs.alwaysShowEPGInClassicChannelScreen

    val ClassicPanelScreenFavoriteChannelGroup = remember(channel_favorite_string) { ChannelGroup(name = channel_favorite_string) }
    val ClassicPanelScreenHistoryChannelGroup = remember(channel_history_string) { ChannelGroup(name = channel_history_string) }

    val showAllChannels = Configs.uiClassicShowAllChannels
    val encryptedGroups = Configs.iptvChannelGroupEncrypted
    val allChannelsGroup = remember(channelGroupList, showAllChannels, encryptedGroups, all_channels_string, emptyChannelGroup) {
        if (showAllChannels) {
            ChannelGroup(
                name = all_channels_string,
                channelList = ChannelGroupList(channelGroupList.filter {
                    !encryptedGroups || !it.name.matches(ENCRYPTED_GROUP_REGEX)
                }).channelListUnique,
            )
        } else {
            emptyChannelGroup
        }
    }
    val favoriteEnabled = channelFavoriteEnabledProvider()
    val historyEnabled = channelHistoryEnabledProvider()
    val favoriteList = favoriteChannelListProvider()
    val historyList = historyChannelListProvider()
    val currentSourceGroups = remember(channelGroupList, allChannelsGroup, showAllChannels, favoriteEnabled, historyEnabled, ClassicPanelScreenFavoriteChannelGroup, ClassicPanelScreenHistoryChannelGroup) {
        ChannelGroupList(buildList {
            if (showAllChannels) add(allChannelsGroup)
            if (favoriteEnabled) add(ClassicPanelScreenFavoriteChannelGroup)
            if (historyEnabled) add(ClassicPanelScreenHistoryChannelGroup)
            addAll(if (favoriteEnabled && historyEnabled) {
                channelGroupList.filter { it != ClassicPanelScreenFavoriteChannelGroup }
            } else channelGroupList)
        })
    }
    val initCurrentGroupIdx by remember {
        mutableStateOf(
            channelGroupList.indexOfFirst { group ->
                group.channelList.any { it.name == currentChannel.name }
            }
        )
    }
    // 同一个频道可能同时出现在多个分组，只按频道名找分组永远落到第一个含它的分组：
    // 在 B 组选台、再开面板光标却回到 A 组。先用上次选台记下的分组名还原，
    // 该分组已不含当前频道（换台/换源/列表变更）时才退回第一个含它的分组。
    // 收藏 / 最近观看是现拼的合成分组，channelList 为空，成员要按实时列表判断。
    val initChannelGroup = remember {
        initialChannelGroup(
            groups = currentSourceGroups,
            lastSelectedGroupName = Configs.classicPanelLastSelectedGroupName,
            currentChannelName = currentChannel.name,
            fallbackGroup = channelGroupList.getOrNull(max(0, initCurrentGroupIdx)),
            channelNamesOf = { group ->
                when {
                    favoriteEnabled && group === ClassicPanelScreenFavoriteChannelGroup ->
                        favoriteList.map { it.name }
                    historyEnabled && group === ClassicPanelScreenHistoryChannelGroup ->
                        historyList.map { it.name }
                    else -> group.channelList.map { it.name }
                }
            },
        )
    }
    // 起播来源决定初始焦点：从主频道页的央视分组点进来，面板就停在那组；
    // 只有来源未知（外部入口）才沿用面板上次停留的收藏 / 最近页。
    val scopeInitialGroup = remember {
        when (Configs.iptvChannelChangeSource) {
            ChannelChangeSource.Favorite ->
                if (favoriteEnabled && favoriteList.any { it.name == currentChannel.name })
                    ClassicPanelScreenFavoriteChannelGroup else null
            ChannelChangeSource.History ->
                if (historyEnabled && historyList.any { it.name == currentChannel.name })
                    ClassicPanelScreenHistoryChannelGroup else null
            ChannelChangeSource.All ->
                if (showAllChannels && allChannelsGroup.channelList.any { it.name == currentChannel.name })
                    allChannelsGroup else null
            ChannelChangeSource.Group -> currentSourceGroups.firstOrNull { group ->
                group.name == Configs.iptvChannelChangeGroupName &&
                    group.channelList.any { it.name == currentChannel.name }
            }
            ChannelChangeSource.Auto -> null
        }
    }
    // 焦点跟着「上次从哪个分组选的台」走：从收藏选就落收藏，从 4K 等分组选就回原分组，
    // 不能因为正在播的频道恰好也被收藏就一律跳回收藏。
    var focusedChannelGroup by remember {
        mutableStateOf(
            scopeInitialGroup ?: if (historyEnabled && channelHistoryListVisible &&
                historyList.any { it.name == currentChannel.name }
            ) {
                ClassicPanelScreenHistoryChannelGroup
            } else if (favoriteEnabled && channelFavoriteListVisible &&
                favoriteList.any { it.name == currentChannel.name }
            ) {
                ClassicPanelScreenFavoriteChannelGroup
            } else {
                initChannelGroup ?: emptyChannelGroup
            }
        )
    }
    var focusedChannel by remember {
        val focusedGroupChannels = when (focusedChannelGroup) {
            ClassicPanelScreenFavoriteChannelGroup -> favoriteList
            ClassicPanelScreenHistoryChannelGroup -> historyList
            else -> focusedChannelGroup.channelList
        }
        mutableStateOf(
            if (initCurrentGroupIdx >= 0) {
                currentChannel
            } else {
                focusedGroupChannels.firstOrNull { it.name == currentChannel.name }
                    ?: focusedGroupChannels.firstOrNull()
                    ?: Channel()
            }
        )
    }
    var channelGroupListInitialFocusPending by remember { mutableStateOf(false) }
    var channelListInitialFocusPending by remember { mutableStateOf(true) }
    var epgListVisible by remember { mutableStateOf(false) }
    // 打开面板时先出外壳（遮罩/分组栏/占位），频道列表延后一帧再组合：
    // 行内的逐频道 EPG 匹配、台标与焦点申请是大头，拆出首帧后 OK→面板可见明显提前。
    // 频道列表宽度固定 280dp，用等宽占位保证首帧布局不跳。
    var channelListReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        channelListReady = true
    }
    // 节目单面板过渡状态：右键展开后需等展开动画真正结束（布局稳定）再请求节目焦点，
    // 否则焦点会在动画中被裁剪的布局里交接失败，导致整个面板丢焦点。
    val epgListTransitionState = remember { MutableTransitionState(epgListVisible) }
    val epgListTransition = rememberTransition(epgListTransitionState, label = "epgListVisibility")
    var epgListInitialFocusPending by remember { mutableStateOf(false) }
    LaunchedEffect(epgListVisible) {
        epgListTransitionState.targetState = epgListVisible
        // 面板收起时丢弃未消费的焦点请求，避免它滞留在频道浏览之后才被意外接管。
        if (!epgListVisible) epgListInitialFocusPending = false
    }
    var sourceListVisible by remember { mutableStateOf(false) }
    // 源面板过渡状态：持有后可在退出动画真正结束（布局稳定）再请求分组焦点，避免与收起动画竞争丢焦点。
    val sourceListTransitionState = remember { MutableTransitionState(sourceListVisible) }
    val sourceListTransition = rememberTransition(sourceListTransitionState, label = "sourceListVisibility")
    LaunchedEffect(sourceListVisible) {
        sourceListTransitionState.targetState = sourceListVisible
    }
    var groupWidth by remember { mutableIntStateOf(0) }
    // 左边缘渐变的实际宽度：右下角频道信息的底部渐变据此避开交叠，交界处不叠加变浓
    var startScrimWidthPx by remember { mutableIntStateOf(0) }
    var channelListWidth by remember { mutableIntStateOf(0) }
    var epgListIsFocused by remember { mutableStateOf(false) }
    val showSourceListFeature = Configs.uiClassicShowSourceList
    // 与 Visibility 判定一致：低端机/API<29 无面板动画，无需等待过渡结束。
    // 源面板与节目单面板（animateLevel 5）共用此判定，展开/收起交接焦点时都要等动画结束。
    val panelAnimated =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q && !performanceMode

    // 目标偏移依赖分组栏/频道栏宽度与节目单焦点：只在动画协程或布局阶段读取。onSizeChanged 写宽度、
    // 焦点在频道列与节目单之间进出时不再重组整个选台面板。
    val targetOffsetProvider = {
        if (epgListVisible) {
            if (epgListIsFocused) -groupWidth - channelListWidth else -groupWidth
        } else 0
    }
    val offsetXPx by if (performanceMode) {
        remember { derivedStateOf(targetOffsetProvider) }
    } else {
        val animatable = remember { Animatable(0, Int.VectorConverter) }
        LaunchedEffect(animatable) {
            snapshotFlow(targetOffsetProvider).collectLatest { animatable.animateTo(it, tween()) }
        }
        animatable.asState()
    }

    fun saveLastSelectedGroupName(name: String) {
        Configs.classicPanelLastSelectedGroupName = name
    }
    fun getLastSelectedGroupName(): String? = Configs.classicPanelLastSelectedGroupName
    fun channelListForGroup(group: ChannelGroup): ChannelList =
        if (previewIptvSource == currentIptvSourceProvider() && group == ClassicPanelScreenFavoriteChannelGroup) {
            favoriteChannelListProvider()
        } else if (previewIptvSource == currentIptvSourceProvider() && group == ClassicPanelScreenHistoryChannelGroup) {
            historyChannelListProvider()
        } else {
            group.channelList
        }
    fun focusFirstAvailableChannel(group: ChannelGroup) {
        val channels = channelListForGroup(group)
        val currentChannelName = currentChannelProvider().name
        focusedChannel = channels.firstOrNull { it.name == currentChannelName }
            ?: channels.firstOrNull()
            ?: Channel()
    }

    val showChannelInfoFeature = Configs.uiClassicShowChannelInfo

    // 右上角时间先画，选台面板叠在它上面；节目单展开时面板伸到时间底下，时间直接收起，免得被面板渐变盖掉一半。
    // 右下角显示当前频道信息时已有频道号，时间这里不再重复
    Visibility(
        { !epgAlways && !epgListVisible },
        animateLevel = 5,
    ) {
        ChannelScreenTopRight(
            channelNumberProvider = { if (showChannelInfoFeature) "" else currentChannelProvider().no },
        )
    }

    ClassicChannelScreenWrapper(
        modifier = modifier.offset { IntOffset(x = offsetXPx, y = 0) },
        hazeState = hazeState,
        offsetXProvider = { offsetXPx },
        onScrimWidthChanged = { startScrimWidthPx = it },
        onClose = onClose,
    ) {
        Row {
            // 订阅源列表与“←”提示互斥，共用一个槽位（Box 取两者较宽者）。并排放时，打开订阅源后提示在退场动画
            // 期间仍占着布局，两栏之间多出提示那 28dp 的空隙，动画结束后分组栏和频道栏再整体左跳。
            Box {
                Visibility(
                    { sourceListVisible && showSourceListFeature },
                    animateLevel = 5,
                    transitionState = sourceListTransitionState,
                ) {
                    ClassicIptvSourceItemList(
                        modifier = Modifier
                            .focusProperties {
                                onExit = { 
                                    val direction = requestedFocusDirection
                                    if (direction != FocusDirection.Right || previewChannelGroupList == emptyChannelGroupList) {
                                        cancelFocusChange()
                                    }
                                }
                            },
                        iptvSourceListProvider = iptvSourceListProvider,
                        currentIptvSourceProvider = currentIptvSourceProvider,
                        onIptvSourceFocused = { source ->
                            if (previewIptvSource != source) {
                                previewIptvSource = source
                                val request = IptvSourcePreviewRequest(source, Configs.iptvSourceCacheTime)
                                previewRequests.select(
                                    request,
                                    onLoading = {
                                        loadedPreview = null
                                        previewChannelGroupList = emptyChannelGroupList
                                    },
                                    onLoaded = { result ->
                                        if (iptvSourceListProvider().any { it == source }) {
                                            loadedPreview = result
                                            previewChannelGroupList = result.channels
                                            sourceSelectionTargetGroupIndex(result.channels) { it.name != channel_empty_string }
                                                ?.let { focusedChannelGroup = result.channels[it] }
                                        }
                                    },
                                    onFailure = { previewChannelGroupList = emptyChannelGroupList },
                                )
                            }
                        },
                        onIptvSourceSelected = {
                            // 该源尚未加载完成时，分组列表只有占位项，此时收起源面板会让焦点无处可去。
                            // 直接忽略确认键，等加载完成后再按。
                            if (previewChannelGroupList == emptyChannelGroupList) return@ClassicIptvSourceItemList
                            sourceListVisible = false
                            coroutineScope.launch {
                                if (panelAnimated) {
                                    // 等源面板退出动画结束、布局稳定后再请求分组焦点，避免与收起动画竞争丢焦点。
                                    snapshotFlow {
                                        // 动画结束判定：当前状态已收敛到目标态且没有正在运行的动画。
                                        sourceListTransition.currentState == false &&
                                            sourceListTransition.currentState == sourceListTransition.targetState &&
                                            !sourceListTransition.isRunning
                                    }.filter { it }.first()
                                } else {
                                    // 无动画路径：等一帧让源面板退出组合后再请求焦点。
                                    withFrameNanos { }
                                }
                                channelGroupListInitialFocusPending = true
                            }
                        },
                        onUserAction = { screenAutoCloseState.active() },
                    )
                }

                Visibility(
                    { !sourceListVisible && showSourceListFeature },
                    animateLevel = 5,
                ) {
                    ClassicPanelScreenShowSourceTip(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .focusable(),
                        onTap = { sourceListVisible = true },
                    )
                }
            }

            ClassicChannelGroupItemList(
                modifier = Modifier
                    .onSizeChanged { groupWidth = it.width }
                    .focusProperties {
                        onExit = {
                            val direction = requestedFocusDirection
                            when {
                                !sourceListVisible && direction == FocusDirection.Left && showSourceListFeature -> {
                                    sourceListVisible = true
                                    cancelFocusChange()
                                }
                                direction == FocusDirection.Left && !showSourceListFeature -> {
                                    cancelFocusChange()
                                }
                                sourceListVisible && direction == FocusDirection.Right -> {
                                    sourceListVisible = false
                                    cancelFocusChange()
                                }
                                else -> {
                                    // 默认行为，允许焦点移动
                                }
                            }
                        }
                    },
                channelSourceProvider = { previewIptvSource },
                channelGroupListProvider = {
                    if (previewIptvSource == currentIptvSourceProvider()) {
                        currentSourceGroups
                    } else {
                        previewChannelGroupList
                    }
                },
                initialChannelGroupProvider = { focusedChannelGroup },
                onChannelGroupFocused = { group ->
                    channelListInitialFocusPending = false
                    if (Configs.iptvChannelGroupEncrypted && group.name.matches(ENCRYPTED_GROUP_REGEX)) {
                        pendingGroup = group
                        showPasswordDialog = true
                    } else {
                        focusedChannelGroup = group
                        focusFirstAvailableChannel(group)
                        if (previewIptvSource == currentIptvSourceProvider()) {
                            onChannelFavoriteListVisibleChange(group == ClassicPanelScreenFavoriteChannelGroup)
                            onChannelHistoryListVisibleChange(group == ClassicPanelScreenHistoryChannelGroup)
                        }
                    }
                },
                onChannelGroupSelected = { group ->
                    if (!Configs.iptvChannelGroupEncrypted || !group.name.matches(ENCRYPTED_GROUP_REGEX)) {
                        channelListInitialFocusPending = true
                    }
                },
                shouldRequestInitialFocusProvider = { channelGroupListInitialFocusPending },
                onInitialFocusRequested = { channelGroupListInitialFocusPending = false },
                onUserAction = { screenAutoCloseState.active() },
            )

            if (channelListReady) {
            ClassicChannelItemList(
                modifier = Modifier
                    .onSizeChanged { channelListWidth = it.width }
                    .focusProperties {
                        onExit = {
                            val direction = requestedFocusDirection
                            if (epgListVisible && direction == FocusDirection.Left) {
                                // 此时焦点在频道列表上，收起后按正常方向键走向分组列表，无需补焦点。
                                epgListVisible = false
                            } else if (!epgListVisible && direction == FocusDirection.Right) {
                                // 节目单为空（无匹配或无节目）时不展开节目单面板，焦点留在频道列表
                                val epg = epgListProvider().match(focusedChannel, Configs.epgSourceFollowIptv)
                                if (epg != null && epg.programmeList.isNotEmpty()) {
                                    epgListVisible = true
                                }
                                cancelFocusChange()
                            } else if (epgListVisible && direction == FocusDirection.Right && !epgAlways) {
                                // 节目单已展开，再次右键把焦点显式交接到节目单；内容为空时保持默认行为
                                // （无可聚焦项，焦点留在频道列表）。展开动画期间被裁剪的列表几何焦点搜
                                // 不到节目项（呼出后立刻连按右键即触发），因此先取消本次移动，等展开过渡
                                // 结束、布局稳定后再请求节目焦点，避免整个面板丢焦点。
                                val epg = epgListProvider().match(focusedChannel, Configs.epgSourceFollowIptv)
                                if (epg != null && epg.programmeList.isNotEmpty()) {
                                    coroutineScope.launch {
                                        if (panelAnimated) {
                                            snapshotFlow {
                                                epgListTransition.currentState == epgListTransition.targetState &&
                                                    epgListTransition.currentState == true &&
                                                    !epgListTransition.isRunning
                                            }.filter { it }.first()
                                        } else {
                                            withFrameNanos { }
                                        }
                                        epgListInitialFocusPending = true
                                    }
                                    cancelFocusChange()
                                }
                            }
                        }
                    },
                channelGroupProvider = { focusedChannelGroup },
                channelSourceProvider = { previewIptvSource },
                channelListProvider = {
                    if (previewIptvSource == currentIptvSourceProvider()) {
                        if (focusedChannelGroup == ClassicPanelScreenFavoriteChannelGroup)
                            favoriteChannelListProvider()
                        else if (focusedChannelGroup == ClassicPanelScreenHistoryChannelGroup)
                            historyChannelListProvider()
                        else
                            focusedChannelGroup.channelList
                    } else {
                        focusedChannelGroup.channelList
                    }
                },
                epgListProvider = epgListProvider,
                initialChannelProvider = {focusedChannel},
                currentChannelProvider = currentChannelProvider,
                onChannelSelected = { channel ->
                    if (previewIptvSource != currentIptvSourceProvider()) {
                        val preview = loadedPreview
                        // 切源加载期间频道列仍保留旧内容，不能把旧频道提交给新源。
                        if (preview == null || preview.request.source != previewIptvSource ||
                            iptvSourceListProvider().none { it == previewIptvSource }
                        ) return@ClassicChannelItemList
                        loadedPreview = null
                        onIptvSourceChanged(previewIptvSource, preview)
                    }
                    saveLastSelectedGroupName(focusedChannelGroup.name)
                    val changeSource = when {
                        focusedChannelGroup == ClassicPanelScreenFavoriteChannelGroup ->
                            ChannelChangeSource.Favorite
                        focusedChannelGroup == ClassicPanelScreenHistoryChannelGroup ->
                            ChannelChangeSource.History
                        showAllChannels && focusedChannelGroup == allChannelsGroup ->
                            ChannelChangeSource.All
                        else -> ChannelChangeSource.Group
                    }
                    onChannelSelected(channel, changeSource, focusedChannelGroup.name)
                },
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                onChannelFocused = { channel -> focusedChannel = channel },
                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                onUserAction = { screenAutoCloseState.active() },
                inFavoriteModeProvider = {
                    previewIptvSource == currentIptvSourceProvider() && (
                        focusedChannelGroup == ClassicPanelScreenFavoriteChannelGroup ||
                        focusedChannelGroup == ClassicPanelScreenHistoryChannelGroup
                    )
                },
                shouldRequestInitialChannelFocusProvider = { channelListInitialFocusPending },
                onInitialChannelFocusRequestConsumed = { channelListInitialFocusPending = false },
            )
            } else {
                // 首帧占位：与频道列表同宽，保证外壳布局不跳动
                Box(Modifier.width(280.dp).fillMaxHeight())
            }

            Visibility(
                { !sourceListVisible },
                animateLevel = 5,
            ) {
                Visibility(
                    { epgListVisible || epgAlways },
                    animateLevel = 5,
                    transitionState = if (epgAlways) null else epgListTransitionState,
                ) {
                    val reservations = epgProgrammeReserveListProvider()
                    val channelReservations = remember(reservations, focusedChannel.name) {
                        EpgProgrammeReserveList(reservations.filter { it.channel == focusedChannel.name })
                    }
                    ClassicEpgItemList(
                        modifier = Modifier
                            .onFocusChanged { epgListIsFocused = it.hasFocus },
                        programmeListModifier = Modifier
                            .width(if (epgListIsFocused) 5.gridColumns() else 4.gridColumns()),
                        epgProvider = { epgListProvider().match(focusedChannel, Configs.epgSourceFollowIptv) },
                        epgProgrammeReserveListProvider = { channelReservations },
                        supportPlaybackProvider = { supportPlaybackProvider(focusedChannel) },
                        currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                        onEpgProgrammePlayback = {
                            // 节目单面板同样属于当前聚焦的分组，从这里换台也要记住分组
                            saveLastSelectedGroupName(focusedChannelGroup.name)
                            onEpgProgrammePlayback(focusedChannel, it)
                        },
                        onEpgProgrammeReserve = { onEpgProgrammeReserve(focusedChannel, it) },
                        onEpgProgrammeLive = {
                            saveLastSelectedGroupName(focusedChannelGroup.name)
                            onEpgProgrammeLive(focusedChannel)
                        },
                        onUserAction = { screenAutoCloseState.active() },
                        shouldRequestInitialFocusProvider = { epgListInitialFocusPending && !epgAlways },
                        onInitialFocusRequested = { epgListInitialFocusPending = false },
                    )
                }
                Visibility(
                    { !epgAlways && !epgListVisible },
                    animateLevel = 5,
                ) {
                    ClassicPanelScreenShowEpgTip(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .focusable(),
                        onTap = { epgListVisible = true },
                    )
                }
            }
        }
    }
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    
    Visibility(
        { !epgAlways && !sourceListVisible && !epgListVisible && showChannelInfoFeature },
        animateLevel = 5,
    ) {
        Box(Modifier.fillMaxSize()) {
            // 底部渐变托住右下角的当前频道信息（高度 = 内容 + VerticalExtent），不画底板；
            // 只铺右半屏（BottomEnd，不叠 haze），不压到左侧选台列表、不和左侧渐变叠成一片
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .fillMaxWidth(),
            ) {
                VideoOverlayScrim(
                    edge = VideoOverlayEdge.BottomEnd,
                    startScrimWidthPxProvider = { startScrimWidthPx },
                    modifier = Modifier.matchParentSize(),
                )

                LiveChannelsChannelInfo(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .fillMaxWidth(0.5f)
                        .padding(
                            top = VideoOverlayScrimDefaults.VerticalExtent,
                            start = SAFE_AREA_VERTICAL_PADDING.dp,
                            end = SAFE_AREA_VERTICAL_PADDING.dp,
                            bottom = SAFE_AREA_VERTICAL_PADDING.dp,
                        ),
                    channelProvider = currentChannelProvider,
                    channelLineIdxProvider = currentChannelLineIdxProvider,
                    recentEpgProgrammeProvider = {
                        epgListProvider().recentProgramme(currentChannelProvider(), epgSourceFollowIptv)
                    },
                    isInTimeShiftProvider = isInTimeShiftProvider,
                    currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                    playerMetadataProvider = videoPlayerMetadataProvider,
                    realtimeBitrateProvider = videoPlayerRealtimeBitrateProvider,
                    dense = true,
                    showChannelLogo = false,
                )
            }
        }
    }
    Visibility({showPasswordDialog}, animateLevel = 5) {
        PasswordDialog(
            onConfirm = {
                pendingGroup?.let {
                    focusedChannelGroup = it
                    focusFirstAvailableChannel(it)
                    if (previewIptvSource == currentIptvSourceProvider()) {
                        onChannelFavoriteListVisibleChange(it == ClassicPanelScreenFavoriteChannelGroup)
                        onChannelHistoryListVisibleChange(it == ClassicPanelScreenHistoryChannelGroup)
                    }
                }
                showPasswordDialog = false
            },
            onDismiss = {
                showPasswordDialog = false
                pendingGroup = null
            },
            password = pendingGroup?.name?.substringAfterLast("_") ?: "",
        )
    }
}

/**
 * 各栏不画底色与外框，整块放在一片左边缘渐变上：渐变宽度 = 当前露出的内容右缘 + SideExtent
 * （展开节目单时内容整体左移，渐变跟着收放）。渐变在布局阶段量完内容后再定宽，偏移动画只触发重新布局。
 */
@Composable
private fun ClassicChannelScreenWrapper(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    offsetXProvider: () -> Int = { 0 },
    onClose: () -> Unit = {},
    onScrimWidthChanged: (Int) -> Unit = {},
    content: @Composable () -> Unit = {},
) {
    Layout(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
        content = {
            VideoOverlayScrim(
                edge = VideoOverlayEdge.Start,
                hazeState = hazeState,
                modifier = Modifier.onSizeChanged { onScrimWidthChanged(it.width) },
            )

            Box(
                modifier = modifier
                    .pointerInput(Unit) { detectTapGestures(onTap = { }) }
                    .padding(ClassicPanelOuterPadding),
            ) {
                content()
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val panel = measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val contentRight = panel.width - ClassicPanelOuterPadding.roundToPx() + offsetXProvider()
        val scrimWidth = (contentRight + VideoOverlayScrimDefaults.SideExtent.roundToPx()).coerceIn(0, width)
        val scrim = measurables[0].measure(Constraints.fixed(scrimWidth, height))

        layout(width, height) {
            scrim.placeRelative(0, 0)
            panel.placeRelative(0, 0)
        }
    }
}

private val ClassicPanelOuterPadding = 24.dp

@Composable
private fun ClassicPanelScreenShowEpgTip(
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxHeight()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { 
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                    onTap() 
                })
            },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 竖排单字提示改成一个箭头，没有底条
        Icon(
            painter = painterResource(Filled.ChevronRightRes),
            contentDescription = stringResource(R.string.ui_channel_view_schedule),
            modifier = Modifier.size(20.dp),
            tint = LocalDynamicCinemaTokens.current.videoOverlay.contentVariant,
        )
    }
}

@Composable
private fun ClassicPanelScreenShowSourceTip(
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxHeight()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { 
                    scope.launch {
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                        view.playSoundEffect(SoundEffectConstants.CLICK)
                    }
                    onTap() 
                })
            },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            painter = painterResource(Filled.ChevronLeftRes),
            contentDescription = stringResource(R.string.ui_channel_view_subscription_left),
            modifier = Modifier.size(20.dp),
            tint = LocalDynamicCinemaTokens.current.videoOverlay.contentVariant,
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ClassicChannelScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ClassicChannelScreen(
                channelGroupListProvider = { ChannelGroupList.EXAMPLE },
                currentChannelProvider = { ChannelGroupList.EXAMPLE.first().channelList.first() },
                currentChannelLineIdxProvider = { 0 },
                epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
                showEpgProgrammeProgressProvider = { true },
                iptvSourceListProvider = { IptvSourceList.EXAMPLE },
                currentIptvSourceProvider = { IptvSourceList.EXAMPLE.first() },
            )
        }
    }
}
