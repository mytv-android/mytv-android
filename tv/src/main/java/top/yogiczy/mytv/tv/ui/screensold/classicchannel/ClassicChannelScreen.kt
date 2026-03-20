package top.yogiczy.mytv.tv.ui.screensold.classicchannel

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.core.view.HapticFeedbackConstantsCompat
import android.view.SoundEffectConstants
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroupIdx
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelListUnique
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.screen.live.channels.components.LiveChannelsChannelInfo
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelScreenTopRight
import top.yogiczy.mytv.tv.ui.screensold.classicchannel.components.ClassicChannelGroupItemList
import top.yogiczy.mytv.tv.ui.screensold.classicchannel.components.ClassicChannelItemList
import top.yogiczy.mytv.tv.ui.screensold.classicchannel.components.ClassicEpgItemList
import top.yogiczy.mytv.tv.ui.screensold.classicchannel.components.ClassicIptvSourceItemList
import top.yogiczy.mytv.tv.ui.screensold.components.rememberScreenAutoCloseState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.theme.SAFE_AREA_VERTICAL_PADDING
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import kotlin.math.max
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.materials.HazeMaterials
import top.yogiczy.mytv.tv.ui.screen.components.PasswordDialog

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ClassicChannelScreen(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    favoriteChannelListProvider: () -> ChannelList = { ChannelList() },
    currentChannelProvider: () -> Channel = { Channel() },
    currentChannelLineIdxProvider: () -> Int = { 0 },
    onChannelSelected: (Channel) -> Unit = {},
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
    channelFavoriteEnabledProvider: () -> Boolean = { false },
    channelFavoriteListVisibleProvider: () -> Boolean = { false },
    onChannelFavoriteListVisibleChange: (Boolean) -> Unit = {},
    iptvSourceListProvider: () -> IptvSourceList = { IptvSourceList() },
    currentIptvSourceProvider: () -> IptvSource = { IptvSource() },
    onIptvSourceChanged: (IptvSource) -> Unit = {},
    onClose: () -> Unit = {},
) {
    val hazeState = hazeStateProvider()
    val hazeStyle = HazeMaterials.thin(MaterialTheme.colorScheme.surfaceContainerHighest)

    var showPasswordDialog by remember { mutableStateOf(false) }
    var pendingGroup by remember { mutableStateOf<ChannelGroup?>(null) }

    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = {
        if (!showPasswordDialog) onClose()
    })
    val channelGroupList = channelGroupListProvider()
    val channelFavoriteListVisible = remember { channelFavoriteListVisibleProvider() }
    val coroutineScope = rememberCoroutineScope()
    val settings = settingsVM
    val channel_empty_string = stringResource(R.string.ui_channel_empty)
    val all_channels_string = stringResource(R.string.ui_dashboard_module_all_channels)
    val channel_favorite_string = stringResource(R.string.ui_dashboard_module_favorites)
    var previewIptvSource by remember { mutableStateOf(currentIptvSourceProvider()) }
    var previewChannelGroupList by remember { mutableStateOf(channelGroupList) }
    val emptyChannelGroup = remember {
        ChannelGroup(name = channel_empty_string)
    }
    val emptyChannelGroupList = remember {
        ChannelGroupList(listOf(emptyChannelGroup))
    }
    val epgAlways = settings.alwaysShowEPGInClassicChannelScreen

    val ClassicPanelScreenFavoriteChannelGroup = ChannelGroup(name = channel_favorite_string)

    var allChannelsGroup by remember(settings.uiClassicShowAllChannels, previewIptvSource) {
        mutableStateOf(
            if (settings.uiClassicShowAllChannels) {
                ChannelGroup(
                    name = all_channels_string,
                    channelList = ChannelList(
                        ChannelGroupList(channelGroupList.filter {
                            !Configs.iptvChannelGroupEncrypted || !it.name.matches(Regex(".*_\\d+$"))
                        }).channelListUnique
                    )
                )
            } else {
                emptyChannelGroup
            }
        )
    }
    val initCurrentGroupIdx by remember {
        mutableStateOf(channelGroupList.channelGroupIdx(currentChannelProvider()))
    }
    var focusedChannelGroup by remember {
        mutableStateOf(
            if (channelFavoriteListVisible)
                ClassicPanelScreenFavoriteChannelGroup
            else if (channelGroupList.isNotEmpty())
                channelGroupList[max(0, initCurrentGroupIdx)]
            else
                emptyChannelGroup
        )
    }
    var focusedChannel by remember { mutableStateOf(currentChannelProvider()) }
    var epgListVisible by remember { mutableStateOf(false) }
    var sourceListVisible by remember { mutableStateOf(false) }
    var groupWidth by remember { mutableIntStateOf(0) }
    var channelListWidth by remember { mutableIntStateOf(0) }
    var epgListIsFocused by remember { mutableStateOf(false) }
    var initFocus by rememberSaveable { 
        when {
            focusedChannelGroup.channelList.contains(focusedChannel) -> mutableStateOf(2) // for channel
            initCurrentGroupIdx >= 0 -> mutableStateOf(1) // for group
            else -> mutableStateOf(0) // no need to focus
        }
    }
    val showSourceListFeature = settings.uiClassicShowSourceList

    val offsetXPx = remember { Animatable(0, Int.VectorConverter) }
    LaunchedEffect(epgListVisible, epgListIsFocused, groupWidth, channelListWidth) {
        val target = if (epgListVisible) {
            if (epgListIsFocused) -groupWidth - channelListWidth else -groupWidth
        } else 0
        offsetXPx.animateTo(target, tween())
    }

    suspend fun loadPreviewIptvSourceData(iptvSource: IptvSource) {
        try {
            if (previewIptvSource != iptvSource) {
                previewIptvSource = iptvSource
                previewChannelGroupList = emptyChannelGroupList
                previewChannelGroupList = IptvRepository(iptvSource).getChannelGroupList(Configs.iptvSourceCacheTime)
            }
        } catch (e: Exception) {
            previewChannelGroupList = emptyChannelGroupList
        }
    }

    fun saveLastSelectedGroupName(name: String) {
        Configs.classicPanelLastSelectedGroupName = name
    }
    fun getLastSelectedGroupName(): String? = Configs.classicPanelLastSelectedGroupName

    ClassicChannelScreenWrapper(
        modifier = modifier.offset { IntOffset(x = offsetXPx.value, y = 0) },
        onClose = onClose,
    ) {
        Row {
            Visibility(
                { sourceListVisible && showSourceListFeature },
                animateLevel = 5,
            ) {
                ClassicIptvSourceItemList(
                    modifier = Modifier
                        .hazeEffect(state = hazeState, style = hazeStyle){
                            inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
                        }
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
                        coroutineScope.launch {
                            loadPreviewIptvSourceData(source)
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
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(0.75f))
                        .padding(horizontal = 4.dp)
                        .focusable(),
                    onTap = { sourceListVisible = true },
                )
            }

            ClassicChannelGroupItemList(
                modifier = Modifier
                    .hazeEffect(state = hazeState, style = hazeStyle){
                        inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
                    }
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
                        val baseList = if (channelFavoriteEnabledProvider())
                            listOf(ClassicPanelScreenFavoriteChannelGroup) + channelGroupList
                        else
                            channelGroupList
                        if (settings.uiClassicShowAllChannels) {
                            ChannelGroupList(listOf(allChannelsGroup) + baseList)
                        } else {
                            ChannelGroupList(baseList)
                        }
                    } else {
                        previewChannelGroupList
                    }
                },
                initialChannelGroupProvider = { focusedChannelGroup },
                onChannelGroupFocused = { group ->
                    if (Configs.iptvChannelGroupEncrypted && group.name.matches(Regex(".*_\\d+$"))) {
                        pendingGroup = group
                        showPasswordDialog = true
                    } else {
                        focusedChannelGroup = group
                        if (previewIptvSource == currentIptvSourceProvider()) {
                            onChannelFavoriteListVisibleChange(group == ClassicPanelScreenFavoriteChannelGroup)
                        }
                    }
                },
                focusInCurrentPanelProvider = { initFocus == 1 },
                onInitFocusAssigned = { initFocus = 0 },
                onUserAction = { screenAutoCloseState.active() },
            )

            ClassicChannelItemList(
                modifier = Modifier
                    .hazeEffect(state = hazeState, style = hazeStyle){
                        inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
                    }
                    .onSizeChanged { channelListWidth = it.width }
                    .focusProperties {
                        onExit = {
                            val direction = requestedFocusDirection
                            if (epgListVisible && direction == FocusDirection.Left) {
                                epgListVisible = false
                            } else if (!epgListVisible && direction == FocusDirection.Right) {
                                epgListVisible = true
                                cancelFocusChange()
                            }
                        }
                    },
                channelGroupProvider = { focusedChannelGroup },
                channelListProvider = {
                    if (previewIptvSource == currentIptvSourceProvider()) {
                        if (focusedChannelGroup == ClassicPanelScreenFavoriteChannelGroup)
                            favoriteChannelListProvider()
                        else
                            focusedChannelGroup.channelList
                    } else {
                        focusedChannelGroup.channelList
                    }
                },
                epgListProvider = epgListProvider,
                initialChannelProvider = currentChannelProvider,
                onChannelSelected = { channel ->
                    if (previewIptvSource != currentIptvSourceProvider()) {
                        onIptvSourceChanged(previewIptvSource)
                    }
                    saveLastSelectedGroupName(focusedChannelGroup.name)
                    onChannelSelected(channel)
                },
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                onChannelFocused = { channel -> focusedChannel = channel },
                showEpgProgrammeProgressProvider = showEpgProgrammeProgressProvider,
                onUserAction = { screenAutoCloseState.active() },
                inFavoriteModeProvider = { 
                    previewIptvSource == currentIptvSourceProvider() && 
                    focusedChannelGroup == ClassicPanelScreenFavoriteChannelGroup 
                },
                focusInCurrentPanelProvider = { initFocus == 2 },
                onInitFocusAssigned = { initFocus = 0 },
            )

            Visibility(
                { !sourceListVisible },
                animateLevel = 5,
            ) {
                Visibility(
                    { epgListVisible || epgAlways },
                    animateLevel = 5,
                ) {
                    ClassicEpgItemList(
                        modifier = Modifier
                            .hazeEffect(state = hazeState, style = hazeStyle){
                                inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
                            }
                            .onFocusChanged { epgListIsFocused = it.hasFocus || it.hasFocus },
                        programmeListModifier = Modifier
                            .width(if (epgListIsFocused) 5.gridColumns() else 4.gridColumns()),
                        epgProvider = { epgListProvider().match(focusedChannel, settings.epgSourceFollowIptv) },
                        epgProgrammeReserveListProvider = {
                            EpgProgrammeReserveList(
                                epgProgrammeReserveListProvider().filter { it.channel == focusedChannel.name }
                            )
                        },
                        supportPlaybackProvider = { supportPlaybackProvider(focusedChannel) },
                        currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                        onEpgProgrammePlayback = { onEpgProgrammePlayback(focusedChannel, it) },
                        onEpgProgrammeReserve = { onEpgProgrammeReserve(focusedChannel, it) },
                        onEpgProgrammeLive = { onEpgProgrammeLive(focusedChannel) },
                        onUserAction = { screenAutoCloseState.active() },
                    )
                }
                Visibility(
                    { !epgAlways && !epgListVisible },
                    animateLevel = 5,
                ) {
                    ClassicPanelScreenShowEpgTip(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(0.75f))
                            .padding(horizontal = 4.dp)
                            .focusable(),
                        onTap = { epgListVisible = true },
                    )
                }
            }
        }
    }
    Visibility(
        { !epgAlways},
        animateLevel = 5,
    ) {
        ChannelScreenTopRight(hazeStateProvider = hazeStateProvider,channelNumberProvider = { currentChannelProvider().no })
    }

    val showChannelInfoFeature = settings.uiClassicShowChannelInfo
    val epgSourceFollowIptv = settings.epgSourceFollowIptv
    
    Visibility(
        { !epgAlways && !sourceListVisible && !epgListVisible && showChannelInfoFeature },
        animateLevel = 5,
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .fillMaxWidth(0.5f)
                    .padding(SAFE_AREA_VERTICAL_PADDING.dp)
                    .clip(MaterialTheme.shapes.medium)
            ) {
                LiveChannelsChannelInfo(
                    modifier = Modifier
                        .hazeEffect(state = hazeState, style = hazeStyle){
                            inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
                        },
                    channelProvider = currentChannelProvider,
                    channelLineIdxProvider = currentChannelLineIdxProvider,
                    recentEpgProgrammeProvider = {
                        epgListProvider().recentProgramme(currentChannelProvider(), epgSourceFollowIptv)
                    },
                    isInTimeShiftProvider = isInTimeShiftProvider,
                    currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                    playerMetadataProvider = videoPlayerMetadataProvider,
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
                    if (previewIptvSource == currentIptvSourceProvider()) {
                        onChannelFavoriteListVisibleChange(it == ClassicPanelScreenFavoriteChannelGroup)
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

@Composable
private fun ClassicChannelScreenWrapper(
    modifier: Modifier = Modifier,
    onClose: () -> Unit = {},
    content: @Composable () -> Unit = {},
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) }
    ) {
        Box(
            modifier = modifier
                .pointerInput(Unit) { detectTapGestures(onTap = { }) }
                .padding(24.dp)
                .clip(MaterialTheme.shapes.medium),
        ) {
            content()
        }
    }
}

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
        stringResource(R.string.ui_channel_view_schedule).map {
            Text(text = it.toString(), style = MaterialTheme.typography.labelSmall)
        }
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
        stringResource(R.string.ui_channel_view_subscription_left).map {
            Text(text = it.toString(), style = MaterialTheme.typography.labelSmall)
        }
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