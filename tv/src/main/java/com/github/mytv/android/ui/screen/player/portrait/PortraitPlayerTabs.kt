package com.github.mytv.android.ui.screen.player.portrait

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ProgressIndicator
import com.github.mytv.android.ui.screen.components.PasswordDialog
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitChannelBrowser
import com.github.mytv.android.ui.screen.components.portrait.PortraitChipRow
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.components.portrait.PortraitProgrammeList
import com.github.mytv.android.ui.screen.components.portrait.ProgrammeState
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.components.portrait.portraitInsetColor
import com.github.mytv.android.ui.screen.settings.SettingsSubCategories
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.main.components.MainContentState
import com.github.mytv.android.ui.screensold.quickop.components.ForceDecodeLabel
import com.github.mytv.android.ui.screensold.quickop.components.FrameInterpolationLabel
import com.github.mytv.android.ui.screensold.quickop.components.SuperResolutionLabel
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FavoritePlaybackResolver

// ════════════════════════════ 频道 Tab ════════════════════════════

private data class PortraitGroup(
    val key: String,
    val title: String,
    val channels: ChannelList,
    /** 加密分组的密码；null 表示不加密 */
    val password: String?,
)

private const val FAVORITES_KEY = "__portrait_favorites__"
private const val HISTORY_KEY = "__portrait_history__"
private val ENCRYPTED_GROUP_REGEX = Regex(".*_\\d+$")

private fun buildPortraitGroups(
    channelGroupList: ChannelGroupList,
    favoriteList: ChannelList,
    historyList: ChannelList,
    favoriteEnable: Boolean,
    historyEnable: Boolean,
    encryptEnable: Boolean,
    favoritesTitle: String,
    historyTitle: String,
): List<PortraitGroup> = buildList {
    if (favoriteEnable && favoriteList.isNotEmpty()) {
        add(PortraitGroup(FAVORITES_KEY, favoritesTitle, favoriteList, null))
    }
    if (historyEnable && historyList.isNotEmpty()) {
        add(PortraitGroup(HISTORY_KEY, historyTitle, historyList, null))
    }
    channelGroupList.forEach { group ->
        val encrypted = encryptEnable && group.name.matches(ENCRYPTED_GROUP_REGEX)
        add(
            PortraitGroup(
                key = group.name,
                title = if (encrypted) group.name.substringBeforeLast("_") else group.name,
                channels = group.channelList,
                password = if (encrypted) group.name.substringAfterLast("_") else null,
            )
        )
    }
}

@Composable
fun PortraitChannelTab(
    modifier: Modifier = Modifier,
    mainContentState: MainContentState,
    isLoadingProvider: () -> Boolean,
    filteredChannelGroupListProvider: () -> ChannelGroupList,
    favoriteChannelListProvider: () -> ChannelList,
    historyChannelListProvider: () -> ChannelList,
    epgListProvider: () -> EpgList,
    onChannelFavoriteToggle: (Channel) -> Unit,
    settingsViewModel: SettingsViewModel = settingsVM,
) {
    val favoritesTitle = stringResource(R.string.ui_dashboard_module_favorites)
    val historyTitle = stringResource(R.string.ui_portrait_history_group)
    val channelGroupList = filteredChannelGroupListProvider()
    val favoriteList = favoriteChannelListProvider()
    val historyList = historyChannelListProvider()
    val favoriteEnable = Configs.iptvChannelFavoriteEnable
    val historyEnable = Configs.iptvChannelHistoryEnable
    val encryptEnable = Configs.iptvChannelGroupEncrypted

    val groups = remember(
        channelGroupList, favoriteList, historyList,
        favoriteEnable, historyEnable, encryptEnable, favoritesTitle, historyTitle,
    ) {
        buildPortraitGroups(
            channelGroupList, favoriteList, historyList,
            favoriteEnable, historyEnable, encryptEnable, favoritesTitle, historyTitle,
        )
    }

    val currentChannel = mainContentState.currentChannel
    val currentGroupKey = remember(
        channelGroupList, currentChannel, groups,
        favoriteEnable, historyEnable, favoriteList, historyList,
    ) {
        // 分组跟着起播来源走：从收藏 / 最近 / 某个分组点进来就停在对应分段，
        // 不能因为台名也在收藏里就总是回到收藏。
        val source = Configs.iptvChannelChangeSource
        when {
            source == ChannelChangeSource.Favorite && favoriteEnable &&
                groups.any { it.key == FAVORITES_KEY } &&
                favoriteList.any { it.name == currentChannel.name } -> FAVORITES_KEY
            source == ChannelChangeSource.History && historyEnable &&
                groups.any { it.key == HISTORY_KEY } &&
                historyList.any { it.name == currentChannel.name } -> HISTORY_KEY
            source == ChannelChangeSource.Group &&
                groups.any { group ->
                    group.key == Configs.iptvChannelChangeGroupName &&
                        group.channels.any { it.name == currentChannel.name }
                } -> Configs.iptvChannelChangeGroupName
            else -> channelGroupList.channelGroup(currentChannel).name
        }
    }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var unlockedKeys by remember { mutableStateOf(emptySet<String>()) }
    var pendingGroup by remember { mutableStateOf<PortraitGroup?>(null) }

    val selectedIndex = groups
        .indexOfFirst { it.key == (selectedKey ?: currentGroupKey) }
        .coerceAtLeast(0)
    val selectedGroup = groups.getOrNull(selectedIndex)

    if (groups.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            if (isLoadingProvider()) {
                ProgressIndicator()
            } else {
                Text(
                    text = stringResource(R.string.ui_portrait_no_channel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        PortraitChannelBrowser(
            modifier = modifier,
            groupLabels = groups.map { it.title },
            selectedGroupIndex = selectedIndex,
            onGroupSelected = { index ->
                val group = groups[index]
                if (group.password != null && group.key !in unlockedKeys) {
                    pendingGroup = group
                } else {
                    selectedKey = group.key
                }
            },
            channels = selectedGroup?.channels.orEmpty(),
            epgListProvider = epgListProvider,
            scrollTargetName = currentChannel.name,
            isSelected = { it.name == mainContentState.currentChannel.name },
            isFavorite = { channel ->
                settingsViewModel.iptvChannelFavoriteList.any { it.channel.name == channel.name }
            },
            onChannelClick = { channel ->
                if (channel.name != mainContentState.currentChannel.name) {
                    // 记录起播来源：从收藏/最近/某个分组点进去，就在同一个列表里换台
                    val groupKey = selectedGroup?.key.orEmpty()
                    val source = when (groupKey) {
                        FAVORITES_KEY -> ChannelChangeSource.Favorite
                        HISTORY_KEY -> ChannelChangeSource.History
                        else -> ChannelChangeSource.Group
                    }
                    Configs.setChannelChangeScope(
                        source,
                        if (source == ChannelChangeSource.Group) groupKey else "",
                    )
                    // 跨订阅收藏：优先当前源目录里的同名频道，没有才按收藏记录的线路播（不换源）
                    mainContentState.changeCurrentChannel(
                        FavoritePlaybackResolver.resolve(
                            channel = channel,
                            channelGroupList = filteredChannelGroupListProvider(),
                            favoriteChannels = favoriteChannelListProvider(),
                        ) ?: channel
                    )
                }
            },
            onChannelLongClick = onChannelFavoriteToggle,
        )
    }

    pendingGroup?.let { group ->
        PasswordDialog(
            password = group.password.orEmpty(),
            onConfirm = {
                unlockedKeys = unlockedKeys + group.key
                selectedKey = group.key
                pendingGroup = null
            },
            onDismiss = { pendingGroup = null },
        )
    }
}

// ════════════════════════════ 节目单 Tab ════════════════════════════

@Composable
fun PortraitEpgTab(
    modifier: Modifier = Modifier,
    mainContentState: MainContentState,
    epgListProvider: () -> EpgList,
    settingsViewModel: SettingsViewModel = settingsVM,
) {
    val channel = mainContentState.currentChannel
    val dateFormat = remember { SimpleDateFormat("E MM-dd", Locale.getDefault()) }
    val epg = epgListProvider().match(channel, Configs.epgSourceFollowIptv) ?: Epg.empty(channel)
    val dayGroup = remember(epg) { epg.programmeList.groupBy { dateFormat.format(it.startAt) } }
    val days = dayGroup.keys.toList()
    // 与横屏节目单浮层一致：回看中落在回看节目的日期，否则今天；虚拟节目（直播时移壳）不算回看
    var currentDay by remember(channel) {
        val playback = mainContentState.currentPlaybackEpgProgramme
        val anchor = if (playback != null && !playback.isVirtual) playback.startAt else System.currentTimeMillis()
        mutableStateOf(dateFormat.format(anchor))
    }
    val effectiveDay = if (currentDay in dayGroup) currentDay else days.firstOrNull()
    val playback = mainContentState.currentPlaybackEpgProgramme?.takeIf { !it.isVirtual }

    Column(modifier) {
        if (days.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.ui_portrait_epg_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            PortraitChipRow(
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                labels = days,
                selectedIndex = days.indexOf(effectiveDay),
                onSelect = { currentDay = days[it] },
            )
            PortraitProgrammeList(
                modifier = Modifier.weight(1f),
                programmes = effectiveDay?.let { dayGroup[it] }.orEmpty(),
                supportPlayback = mainContentState.supportPlayback,
                isReserved = { programme ->
                    settingsViewModel.epgChannelReserveList.any { it.test(channel, programme) }
                },
                isWatching = { programme ->
                    if (playback != null) {
                        programme.startAt == playback.startAt
                    } else {
                        val now = System.currentTimeMillis()
                        now >= programme.startAt && now < programme.endAt
                    }
                },
                onClick = { programme, state ->
                    when (state) {
                        ProgrammeState.LIVE -> if (playback != null) {
                            // null 表示回到直播；本来就在看直播时不重复重载
                            mainContentState.changeCurrentChannel(channel, mainContentState.currentChannelLineIdx, null)
                        }
                        ProgrammeState.PAST_PLAYABLE -> mainContentState.changeCurrentChannel(
                            channel, mainContentState.currentChannelLineIdx, programme,
                        )
                        ProgrammeState.FUTURE, ProgrammeState.FUTURE_RESERVED ->
                            mainContentState.reverseEpgProgrammeOrNot(channel, programme)
                        ProgrammeState.PAST -> Unit
                    }
                },
            )
        }
    }
}

// ════════════════════════════ 更多 Tab ════════════════════════════

private data class PortraitTile(
    val icon: ImageVector,
    val title: String,
    val subtitle: String? = null,
    /** 开关类磁贴的开启态：已选色 + 全圆 + 尾部 ✓ */
    val active: Boolean = false,
    val onClick: () -> Unit,
)

/** 两列快捷设置磁贴。清单与显示条件逐项对应 QuickOpBtnList.kt，另加「节目指南」「全屏」。 */
@Composable
fun PortraitMoreTab(
    modifier: Modifier = Modifier,
    mainContentState: MainContentState,
    onRequestFullscreen: () -> Unit,
    toSettingsScreen: (SettingsSubCategories?) -> Unit,
    toDashboardScreen: () -> Unit,
    toEpgGuideScreen: (channelHash: Int?, playbackStartAt: Long?) -> Unit,
    onClearCache: () -> Unit,
    onForceSoftDecodeModified: () -> Unit,
    settingsViewModel: SettingsViewModel = settingsVM,
) {
    val metadata = mainContentState.videoPlayerState.metadata
    val isNativePlayer = mainContentState.currentChannelLine.hybridType != ChannelLine.HybridType.WebView
    val channel = mainContentState.currentChannel
    val lineIdx = mainContentState.currentChannelLineIdx

    // 先在 Composable 上下文里取好全部文案，再拼列表（buildList 是 inline，也可直接写，但这样更清楚）
    val sourceTitle = stringResource(R.string.ui_channel_view_source)
    val lineTitle = stringResource(R.string.ui_channel_view_route)
    val lineValue = channel.lineList.getOrNull(lineIdx)?.name ?: "${lineTitle}${lineIdx + 1}"
    val controlTitle = stringResource(R.string.ui_channel_view_playback_control)
    val displayModeTitle = stringResource(R.string.ui_portrait_tile_display_mode)
    val playerTitle = stringResource(R.string.ui_portrait_tile_player)
    val decodeTitle = stringResource(R.string.ui_portrait_tile_decode)
    val decodeValue = ForceDecodeLabel(Configs.videoPlayerForceSoftDecode)
    val superResolutionTitle = stringResource(R.string.ui_portrait_tile_super_resolution)
    val superResolutionValue = SuperResolutionLabel(Configs.videoPlayerSuperResolutionMode)
    val interpolationTitle = stringResource(R.string.ui_portrait_tile_interpolation)
    val interpolationValue = FrameInterpolationLabel(
        Configs.videoPlayerFrameInterpolationMode,
        Configs.videoPlayerInterpolationTargetFps,
    )
    val videoTrackTitle = stringResource(R.string.ui_channel_view_video_track)
    val audioTrackTitle = stringResource(R.string.ui_channel_view_audio_track)
    val subtitleTitle = stringResource(R.string.ui_channel_view_subtitle)
    val fusionAudioTitle = stringResource(R.string.ui_portrait_tile_fusion_audio)
    val fusionAudioValue = mainContentState.fusionSession?.fusion?.audio?.channel?.name
        ?: stringResource(R.string.ui_fusion_audio_this_channel)
    val guideTitle = stringResource(R.string.ui_dashboard_module_epg_guide)
    val fullscreenTitle = stringResource(R.string.ui_portrait_fullscreen)
    val castTitle = stringResource(R.string.ui_channel_view_cast)
    val clearCacheTitle = stringResource(R.string.ui_channel_view_clear_cache)
    val playerInfoTitle = stringResource(R.string.ui_portrait_tile_player_info)
    val homeTitle = stringResource(R.string.ui_channel_view_home)
    val settingsTitle = stringResource(R.string.ui_dashboard_module_settings)

    val tiles = buildList {
        add(PortraitTile(Filled.Subscriptions, sourceTitle, settingsViewModel.iptvSourceCurrent.name) {
            mainContentState.isIptvSourceScreenVisible = true
        })
        add(PortraitTile(Filled.FormatListBulleted, lineTitle, lineValue) {
            mainContentState.isChannelLineScreenVisible = true
        })
        add(PortraitTile(Filled.ControlCamera, controlTitle) {
            mainContentState.isVideoPlayerControllerScreenVisible = true
        })
        add(PortraitTile(Filled.AspectRatio, displayModeTitle, Configs.videoPlayerDisplayMode.label) {
            mainContentState.isVideoPlayerDisplayModeScreenVisible = true
        })
        if (isNativePlayer) {
            add(PortraitTile(Filled.PlayCircle, playerTitle, Configs.videoPlayerCore.label) {
                mainContentState.isVideoPlayerCoreScreenVisible = true
            })
            add(PortraitTile(
                icon = Filled.SettingsInputSvideo,
                title = decodeTitle,
                subtitle = decodeValue,
                active = Configs.videoPlayerForceSoftDecode,
            ) {
                Configs.videoPlayerForceSoftDecode = !Configs.videoPlayerForceSoftDecode
                onForceSoftDecodeModified()
            })
            add(PortraitTile(
                icon = Filled.FullHd,
                title = superResolutionTitle,
                subtitle = superResolutionValue,
                active = Configs.videoPlayerSuperResolutionMode != Configs.VideoPlayerSuperResolutionMode.OFF,
            ) {
                mainContentState.isVideoPlayerSuperResolutionScreenVisible = true
            })
            add(PortraitTile(
                icon = Filled.SyncAlt,
                title = interpolationTitle,
                subtitle = interpolationValue,
                active = Configs.videoPlayerFrameInterpolationMode != Configs.VideoPlayerFrameInterpolationMode.OFF,
            ) {
                mainContentState.isVideoPlayerFrameInterpolationScreenVisible = true
            })
            if (metadata.videoTracks.isNotEmpty()) {
                add(PortraitTile(Filled.VideoLibrary, videoTrackTitle, metadata.video?.shortLabel) {
                    mainContentState.isVideoTracksScreenVisible = true
                })
            }
            if (metadata.audioTracks.isNotEmpty()) {
                add(PortraitTile(Filled.MusicNote, audioTrackTitle, metadata.audio?.shortLabel) {
                    mainContentState.isAudioTracksScreenVisible = true
                })
            }
            // 与横屏快捷面板的「声音」同一入口：融合频道进校准页，普通频道去频道页挑声音
            if (!mainContentState.isExternalPlayback) {
                add(PortraitTile(Filled.VolumeUp, fusionAudioTitle, fusionAudioValue) {
                    mainContentState.openFusionAudioShortcut()
                })
            }
            if (metadata.subtitleTracks.isNotEmpty()) {
                add(PortraitTile(Filled.Subtitles, subtitleTitle, metadata.subtitle?.shortLabel) {
                    mainContentState.isSubtitleTracksScreenVisible = true
                })
            }
        }
        add(PortraitTile(Filled.TvGuide, guideTitle) {
            // 与横屏 LAST_CHANNEL 键（onGlobalEpgToggle）一致：回看中定位到回看节目
            val playback = mainContentState.currentPlaybackEpgProgrammeForGuide
            if (playback?.isVirtual == false) toEpgGuideScreen(channel.hash, playback.startAt)
            else toEpgGuideScreen(null, null)
        })
        add(PortraitTile(Filled.Fullscreen, fullscreenTitle, onClick = onRequestFullscreen))
        add(PortraitTile(Filled.Cast, castTitle) { mainContentState.isCastScreenVisible = true })
        add(PortraitTile(Filled.ClearAll, clearCacheTitle, onClick = onClearCache))
        // 横屏快捷面板的「显示播放器信息」在竖屏的落点：竖屏画面太小不叠浮层，改为打开底部弹层
        add(PortraitTile(Filled.Info, playerInfoTitle, metadata.video?.shortLabel ?: metadata.audio?.shortLabel) {
            mainContentState.isVideoPlayerMetadataScreenVisible = true
        })
        add(PortraitTile(Filled.Home, homeTitle, onClick = toDashboardScreen))
        add(PortraitTile(Filled.Settings, settingsTitle) { toSettingsScreen(null) })
    }

    LazyVerticalGrid(
        modifier = modifier,
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(tiles) { tile -> QuickTile(tile) }
    }
}

/** 快捷设置磁贴：64dp 高、20dp 圆角；开启态 = 已选色（secondaryContainer）+ 全圆（32dp）+ 尾部 ✓；按下收成 12 / 24dp（圆角过渡由 PortraitPressable 处理）。 */
@Composable
private fun QuickTile(tile: PortraitTile) {
    val colors = MaterialTheme.colorScheme
    val state = LocalDynamicCinemaTokens.current.state
    PortraitPressable(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp),
        corners = Corners.all(if (tile.active) 32.dp else 20.dp),
        pressedCorners = Corners.all(if (tile.active) 24.dp else 12.dp),
        color = if (tile.active) state.selected else portraitContainerColor(),
        contentColor = if (tile.active) state.onSelected else colors.onSurface,
        onClick = tile.onClick,
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (tile.active) state.onSelected.copy(alpha = 0.12f) else portraitInsetColor()
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(tile.icon, contentDescription = null, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tile.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                tile.subtitle?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (tile.active) {
                Icon(Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
    }
}
