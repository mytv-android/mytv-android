package com.github.mytv.android.ui.screen.epgguide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface as MaterialSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.Surface as TvSurface
import com.github.mytv.android.R
import kotlinx.coroutines.delay
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.screen.dashboard.components.DashboardTime
import com.github.mytv.android.ui.screensold.update.UpdateRemindScreen
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideCombinedGrid
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideProgramDetail
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerScreen
import com.github.mytv.android.ui.screensold.videoplayer.rememberVideoPlayerState
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.TrackScreen
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.util.utils.urlHost
import com.github.mytv.core.designsystem.Icon.Filled
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import android.util.Log

internal data class InitialChannelLocation(
    val groupIndex: Int,
    val channelIndex: Int,
)

internal fun startOfLocalDay(
    timestamp: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
): Long = Calendar.getInstance(timeZone).run {
    timeInMillis = timestamp
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    timeInMillis
}

internal fun findInitialChannelLocation(
    channelGroupList: ChannelGroupList,
    channelHash: Int?,
): InitialChannelLocation? {
    if (channelHash == null) return null

    channelGroupList.forEachIndexed { groupIndex, group ->
        val channelIndex = group.channelList.indexOfFirst { it.hash == channelHash }
        if (channelIndex >= 0) return InitialChannelLocation(groupIndex, channelIndex)
    }
    return null
}

/*
 * 节目指南三态（EpgGuideScreen / EpgGuideCombinedGrid / EpgGuideProgramDetail 共用）：
 * 静止 card 72%（行、侧栏项透明）；已选 / 直播 secondaryContainer（侧栏、日期再加 ✓）；
 * 聚焦反色 focus.container / focus.content。形状和尺寸不随状态变：行与侧栏项 12dp、节目块与日期 8dp、按钮全圆。
 * 不可聚焦的元素和「已选未聚焦」状态一律不得占用 focus 配色。
 */

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EpgGuideScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    initialChannelHash: Int? = null,
    initialPlaybackStartAt: Long? = null,
    onChannelSelected: (Channel) -> Unit = {},
    onPlaybackSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    onReserveSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    isReservedProvider: (Channel, EpgProgramme) -> Boolean = { _, _ -> false },
    onBackPressed: () -> Unit = {},
) {
    if (isPortraitLayout()) {
        EpgGuidePortraitScreen(
            channelGroupListProvider = channelGroupListProvider,
            epgListProvider = epgListProvider,
            initialChannelHash = initialChannelHash,
            initialPlaybackStartAt = initialPlaybackStartAt,
            onChannelSelected = onChannelSelected,
            onPlaybackSelected = onPlaybackSelected,
            onReserveSelected = onReserveSelected,
            isReservedProvider = isReservedProvider,
            onBackPressed = onBackPressed,
        )
        return
    }
    TrackScreen("epgguide")
    val settingsViewModel = settingsVM
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val channelGroupList = channelGroupListProvider()
    val epgList = epgListProvider()
    val initialSelectedDate = remember(initialPlaybackStartAt) {
        startOfLocalDay(initialPlaybackStartAt ?: System.currentTimeMillis())
    }
    var selectedDate by rememberSaveable { mutableLongStateOf(initialSelectedDate) }
    var pendingInitialChannelHash by rememberSaveable { mutableStateOf(initialChannelHash) }
    var pendingInitialPlaybackStartAt by rememberSaveable { mutableStateOf(initialPlaybackStartAt) }
    var requestSidebarInitialFocus by rememberSaveable { mutableStateOf(initialChannelHash == null) }
    var focusedProgram by remember { mutableStateOf<EpgProgramme?>(null) }
    var focusedChannel by remember { mutableStateOf<Channel?>(null) }
    var previewChannel by remember { mutableStateOf<Channel?>(null) }
    var showProgramDetail by remember { mutableStateOf(false) }
    var selectedProgram by remember { mutableStateOf<EpgProgramme?>(null) }
    var selectedChannel by remember { mutableStateOf<Channel?>(null) }

    // 跨面板焦点连线用的 requester（详见 EpgGuideCombinedGrid 里的说明）：
    // 焦点搜索只比较同级节点，日期条与频道行同属网格的 LazyColumn，
    // 导致从网格按左/上时永远先命中日期 chip，出不了网格。
    val sidebarFocusRequester = remember { FocusRequester() }
    val playButtonFocusRequester = remember { FocusRequester() }
    // 「立即播放」只有 focusedChannel != null 时才组合。指向未挂载的 requester 时
    // findFocusTarget 会直接返回 false 且不回落默认搜索，那样向上就彻底走不动了，
    // 所以未挂载时传 null，让该方向保持默认行为。
    val isPlayButtonAttached = focusedChannel != null

    val availableDates = remember(epgList, initialPlaybackStartAt, initialSelectedDate) {
        // 之前为每个 programme 都调用 Calendar.getInstance() + 5 次 set()，N=100k programme 时主要开销。
        // 改为复用同一个 Calendar 实例：仅 1 次 getInstance()，循环内只 set 字段。
        val dates = mutableSetOf<Long>()
        val cal = Calendar.getInstance()
        epgList.forEach { epg ->
            epg.programmeList.forEach { program ->
                cal.timeInMillis = program.startAt
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                dates.add(cal.timeInMillis)
            }
        }
        if (initialPlaybackStartAt != null) dates.add(initialSelectedDate)
        if (dates.isEmpty()) {
            listOf(startOfLocalDay(System.currentTimeMillis()))
        } else {
            dates.sorted()
        }
    }

    val favoriteChannelList = settingsViewModel.iptvChannelFavoriteList
    val favoriteChannelNames = remember(favoriteChannelList) {
        favoriteChannelList.map { it.channel.name }.toSet()
    }
    val favoriteChannels = remember(channelGroupList, favoriteChannelNames) {
        channelGroupList.channelList.filter { favoriteChannelNames.contains(it.name) }
    }
    val hasFavorites = favoriteChannels.isNotEmpty()
    val favoritesLabel = stringResource(R.string.ui_dashboard_module_favorites)

    // Sidebar selection: -1 = Favorites virtual group, 0..N-1 = actual channel groups.
    // Reset on channel group list change (per repo memory: rememberSaveable must key on data source).
    var selectedGroupIdx by rememberSaveable {
        mutableIntStateOf(if (hasFavorites) -1 else 0)
    }
    val initialChannelLocation = remember(channelGroupList, pendingInitialChannelHash) {
        findInitialChannelLocation(channelGroupList, pendingInitialChannelHash)
    }
    LaunchedEffect(channelGroupList, pendingInitialChannelHash, initialChannelLocation) {
        if (pendingInitialChannelHash == null || channelGroupList.isEmpty()) return@LaunchedEffect
        if (initialChannelLocation == null) {
            // Requested channel is definitely absent after non-empty channel data — clear both
            // pending targets and fall back to sidebar initial focus.
            pendingInitialChannelHash = null
            pendingInitialPlaybackStartAt = null
            requestSidebarInitialFocus = true
        } else if (selectedGroupIdx != initialChannelLocation.groupIndex) {
            selectedGroupIdx = initialChannelLocation.groupIndex
        }
    }
    // Defensive: if favorites disappear, fall back to the first group.
    LaunchedEffect(hasFavorites, channelGroupList) {
        if (selectedGroupIdx == -1 && !hasFavorites) selectedGroupIdx = 0
        if (selectedGroupIdx >= channelGroupList.size) selectedGroupIdx = 0
    }

    // Channel groups passed down to the grid are already filtered by the sidebar selection,
    // so the grid component itself stays unchanged and just renders whatever it's given.
    val filteredChannelGroupList = remember(
        selectedGroupIdx, channelGroupList, favoriteChannels, favoritesLabel,
    ) {
        when {
            selectedGroupIdx == -1 && favoriteChannels.isNotEmpty() -> ChannelGroupList(
                listOf(
                    ChannelGroup(
                        name = favoritesLabel,
                        channelList = ChannelList(favoriteChannels),
                    )
                )
            )
            selectedGroupIdx in channelGroupList.indices -> ChannelGroupList(
                listOf(channelGroupList[selectedGroupIdx])
            )
            else -> channelGroupList
        }
    }

    val previewLine = remember(previewChannel) {
        previewChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableUrlList.contains(line.url)
        } ?: previewChannel?.lineList?.firstOrNull { line ->
            Configs.iptvChannelLinePlayableHostList.contains(line.url.urlHost())
        } ?: previewChannel?.lineList?.firstOrNull()
    }
    val isWebViewLine = remember(previewLine) {
        previewLine?.hybridType == ChannelLine.HybridType.WebView
    }

    val player = rememberVideoPlayerState(
        hybridTypeProvider = { if (isWebViewLine) ChannelLine.HybridType.WebView else ChannelLine.HybridType.None },
    )

    LaunchedEffect(focusedChannel) {
        delay(600L)
        previewChannel = focusedChannel
    }

    LaunchedEffect(previewLine) {
        if (previewLine != null) {
            player.prepare(previewLine)
        }
    }

    // 顶栏（标题 + 时钟）画在内容里：AppScreen 的顶栏会带一个抢初始焦点的返回键
    AppScreen(
        modifier = modifier,
        header = null,
        canBack = true,
        enableTopBarHidden = false,
        onBackPressed = onBackPressed,
    ) { _ ->
        // Sidebar-first layout (see Google TV Freeplay EPG reference):
        //   ┌─ Sidebar (groups) ─┬─ Main column (hero + date bar + grid) ─┐
        //   │ Favorites          │ Hero (info + preview)                  │
        //   │ Group 1*           │ Date chips (compact)                   │
        //   │ Group 2            │ EPG grid (filtered by selected group)  │
        //   │ ...                │                                         │
        //   └────────────────────┴─────────────────────────────────────────┘
        // 页面不铺整页底色，直接透出主题背景
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶栏：标题 + 时钟（左右 24dp，节目指南是唯一的宽内容例外）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ui_dashboard_module_epg_guide),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                DashboardTime(modifier = Modifier.height(40.dp))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // ── Left sidebar: channel groups + favorites virtual group ──
                EpgGroupSidebar(
                    modifier = Modifier
                        .width(160.dp)
                        .fillMaxHeight(),
                    channelGroupList = channelGroupList,
                    hasFavorites = hasFavorites,
                    favoritesLabel = favoritesLabel,
                    selectedGroupIdx = selectedGroupIdx,
                    requestInitialFocus = requestSidebarInitialFocus,
                    focusRequester = sidebarFocusRequester,
                    onGroupFocused = {
                        // 用户在 sidebar 里换组 → 取消迟到的初始定位。
                        // 初次 focusOnLaunched 也会 fire 当前已选中项（值相等），那种情况跳过。
                        if (it != selectedGroupIdx) {
                            pendingInitialChannelHash = null
                            pendingInitialPlaybackStartAt = null
                        }
                        selectedGroupIdx = it
                    },
                )

                // ── Main column: hero, date filter bar, EPG grid ──
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HeroSection(
                        channel = focusedChannel,
                        program = focusedProgram,
                        onPrimaryAction = { focusedChannel?.let(onChannelSelected) },
                        playButtonFocusRequester = playButtonFocusRequester,
                        previewContent = {
                            if (focusedChannel == null || previewLine == null) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(R.string.ui_epg_guide_select_program),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                val line = previewLine
                                VideoPlayerScreen(
                                    state = player,
                                    forceTextureView = false,
                                    lineProvider = { line },
                                )
                            }
                        },
                    )

                    MaterialSurface(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        shape = dynamicCinema.shapes.hero,
                        color = dynamicCinema.pageCard,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        tonalElevation = 0.dp,
                    ) {
                        EpgGuideCombinedGrid(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 14.dp),
                            channelGroupListProvider = { filteredChannelGroupList },
                            epgListProvider = { epgList },
                            selectedDateProvider = { selectedDate },
                            availableDatesProvider = { availableDates },
                            onDateSelected = { selectedDate = it },
                            favoriteChannelNamesProvider = { favoriteChannelNames },
                            sidebarFocusRequesterProvider = { sidebarFocusRequester },
                            playButtonFocusRequesterProvider = {
                                playButtonFocusRequester.takeIf { isPlayButtonAttached }
                            },
                            initialChannelHash = pendingInitialChannelHash,
                            initialPlaybackStartAt = pendingInitialPlaybackStartAt,
                            onInitialChannelPositioned = { pendingInitialChannelHash = null },
                            onInitialProgrammePositioned = {
                                pendingInitialChannelHash = null
                                pendingInitialPlaybackStartAt = null
                            },
                            onChannelSelected = onChannelSelected,
                            onProgramFocused = { channel, program ->
                                // 用户主动把焦点挪进 grid 内容区 → 取消迟到的初始定位，
                                // 避免 EPG 数据晚到时把列表又拉回初始频道。
                                pendingInitialChannelHash = null
                                pendingInitialPlaybackStartAt = null
                                focusedChannel = channel
                                focusedProgram = program
                            },
                            onProgramSelected = { channel, program ->
                                selectedChannel = channel
                                selectedProgram = program
                                showProgramDetail = true
                            },
                            updateTopBarVisibility = { },
                        )
                    }
                }
            }
        }

        // 更新强提醒：EpgGuideActivity 没有承载更新页的导航，启动时发现新版本无处可去。
        // 节目详情弹窗显示时让位，避免全屏层盖住详情。
        UpdateRemindScreen(suppressedProvider = { showProgramDetail })
    }

    if (showProgramDetail && selectedProgram != null) {
        SimplePopup(
            visibleProvider = { showProgramDetail && selectedProgram != null },
            onDismissRequest = { showProgramDetail = false },
            backgroundAlpha = 0.5f,
        ) {
            val detailChannel = selectedChannel
            val detailProgram = selectedProgram
            EpgGuideProgramDetail(
                modifier = Modifier.align(Alignment.Center),
                channel = detailChannel,
                program = detailProgram,
                isReserved = if (detailChannel != null && detailProgram != null) {
                    isReservedProvider(detailChannel, detailProgram)
                } else {
                    false
                },
                onPlayback = onPlaybackSelected,
                onReserve = onReserveSelected,
                onWatchLive = { ch -> onChannelSelected(ch) },
                onDismissRequest = { showProgramDetail = false }
            )
        }
    }
}

/**
 * Hero：左侧节目信息 + 立即播放，右侧 16:9 预览（左上角压台标底板）。
 * 中性容器 card 72%、圆角 20；主题色只落在主按钮与直播进度上。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroSection(
    channel: Channel?,
    program: EpgProgramme?,
    onPrimaryAction: () -> Unit,
    playButtonFocusRequester: FocusRequester? = null,
    previewContent: @Composable () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current

    MaterialSurface(
        modifier = Modifier
            .fillMaxWidth()
            .height(172.dp),
        shape = dynamicCinema.shapes.hero,
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 22.dp, top = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EpgHeroInfo(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                channel = channel,
                program = program,
                onPrimaryAction = onPrimaryAction,
                playButtonFocusRequester = playButtonFocusRequester,
            )

            // Preview anchors to hero height → 16:9 keeps width predictable.
            EpgPreviewCard(
                modifier = Modifier.fillMaxHeight(),
                channel = channel,
                content = previewContent,
            )
        }
    }
}

@Composable
private fun EpgPreviewCard(
    modifier: Modifier = Modifier,
    channel: Channel?,
    content: @Composable () -> Unit,
) {
    MaterialSurface(
        modifier = modifier
            .aspectRatio(16f / 9f)
            .onFocusChanged { if (it.isFocused) Log.e("EPG_FOCUS", "EpgPreviewCard") },
        shape = LocalDynamicCinemaTokens.current.shapes.item,
        color = Color.Black,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()

            if (channel != null) {
                ChannelLogo(
                    channelProvider = { channel },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .width(56.dp),
                )
            }
        }
    }
}

/**
 * Hero 左侧信息列：频道 · 直播中 / 节目标题 / 时间（等宽数字）+ 直播进度 / 简介 / 立即播放。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EpgHeroInfo(
    modifier: Modifier = Modifier,
    channel: Channel?,
    program: EpgProgramme?,
    onPrimaryAction: () -> Unit,
    playButtonFocusRequester: FocusRequester? = null,
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant
    val isLive = program != null && program.isLive()

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = buildString {
                append(channel?.name ?: stringResource(R.string.ui_dashboard_module_epg_guide))
                if (isLive) {
                    append(" · ")
                    append(stringResource(R.string.ui_epg_guide_live))
                }
            },
            style = MaterialTheme.typography.labelLarge,
            color = secondaryColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Text(
            text = program?.title ?: stringResource(R.string.ui_epg_guide_select_program),
            style = MaterialTheme.typography.headlineSmallEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (program != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = buildString {
                        append("${timeFormat.format(program.startAt)}–${timeFormat.format(program.endAt)}")
                        if (channel != null && channel.lineList.size > 1) {
                            append(" · ")
                            append(stringResource(R.string.ui_epg_guide_stream_count, channel.lineList.size))
                        }
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = secondaryColor,
                    maxLines = 1,
                )
                // 正在播出：平直进度，primary 配 outlineVariant 轨道
                if (isLive) {
                    ProgressBar(
                        progress = program.progress(),
                        modifier = Modifier
                            .width(120.dp)
                            .height(3.dp),
                    )
                }
            }
        }

        // 简介只留一行，不把操作按钮挤出去
        if (!program?.description.isNullOrBlank()) {
            Text(
                text = program!!.description!!,
                modifier = Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        if (channel != null) {
            PlayPrimaryButton(
                onClick = onPrimaryAction,
                focusRequester = playButtonFocusRequester,
            )
        }
    }
}

/**
 * 全页唯一的实心主按钮：静止 primary，聚焦反色；不缩放、不描边、不变形。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayPrimaryButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    TvSurface(
        modifier = Modifier
            .height(40.dp)
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged { if (it.isFocused) Log.e("EPG_FOCUS", "PlayPrimaryButton") },
        onSelect = onClick,
        isFocusable = true,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = dynamicCinema.shapes.pill,
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.ui_epg_guide_play_now),
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        }
    }
}

/**
 * Vertical group sidebar — primary navigation for filtering the EPG grid.
 *
 * Mirrors the Google TV Freeplay EPG reference: a full-height rail where
 * the active group renders as a tonal pill and other items stay transparent.
 * Focus automatically updates the selection so the grid content tracks the
 * user's traversal.
 */
@Composable
private fun EpgGroupSidebar(
    modifier: Modifier = Modifier,
    channelGroupList: ChannelGroupList,
    hasFavorites: Boolean,
    favoritesLabel: String,
    selectedGroupIdx: Int,
    requestInitialFocus: Boolean,
    focusRequester: FocusRequester? = null,
    onGroupFocused: (Int) -> Unit,
) {
    // Precompute the displayable item list so the LazyColumn stays stable.
    data class SidebarItem(val index: Int, val label: String, val icon: ImageVector?)

    val favoriteIcon = Filled.Favorite
    val items = remember(channelGroupList, hasFavorites, favoritesLabel) {
        buildList {
            if (hasFavorites) add(SidebarItem(-1, favoritesLabel, favoriteIcon))
            channelGroupList.forEachIndexed { idx, group ->
                add(SidebarItem(idx, group.name, null))
            }
        }
    }

    val initialIndex = remember(items, selectedGroupIdx) {
        items.indexOfFirst { it.index == selectedGroupIdx }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)

    // selectedGroupIdx 改变时（来自 grid 的 group 切换），把对应 item 滚进 sidebar 视口。
    LaunchedEffect(selectedGroupIdx, items) {
        val targetIndex = items.indexOfFirst { it.index == selectedGroupIdx }
        if (targetIndex >= 0) {
            val layoutInfo = listState.layoutInfo
            val visible = layoutInfo.visibleItemsInfo.any { it.index == targetIndex }
            if (!visible) {
                listState.animateScrollToItem(targetIndex)
            }
        }
    }

    val dynamicCinema = LocalDynamicCinemaTokens.current
    MaterialSurface(
        modifier = modifier,
        shape = dynamicCinema.shapes.hero,
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
    ) {
        // focusRestorer()：从右侧 grid 按左跨列回到 sidebar 时，让焦点恢复到
        // 当前选中的 group item（即 selectedGroupIdx），而不是默认的第一个 item。
        // 否则用户会感觉"回到分组后位置不对"。
        // focusRequester 挂在 LazyColumn 上而不是选中项上：选中项可能被 LazyColumn
        // 回收而未挂载，那样 findFocusTarget 会返回 false 导致按左彻底失效。
        // 挂在容器上则始终有效，落点由 focusRestorer 的 onEnter 负责恢复。
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                .focusRestorer(),
            state = listState,
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(
                items = items,
                key = { _, item -> item.index },
            ) { listIndex, item ->
                val isItemSelected = item.index == selectedGroupIdx
                EpgGroupSidebarItem(
                    // Screen-level initial focus lives on the sidebar's first item to match
                    // the reference design. Keyed by channel group hash so it fires once per
                    // data-source load, not on every group selection change.
                    modifier = if (requestInitialFocus && listIndex == 0) {
                        Modifier.focusOnLaunched()
                    } else {
                        Modifier
                    },
                    text = item.label,
                    leadingIcon = item.icon,
                    isSelected = isItemSelected,
                    onFocused = { onGroupFocused(item.index) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EpgGroupSidebarItem(
    modifier: Modifier = Modifier,
    text: String,
    leadingIcon: ImageVector?,
    isSelected: Boolean,
    onFocused: () -> Unit,
) {
    // 三态：静止透明 < 已选 secondaryContainer + ✓ < 聚焦反色；行不缩放、圆角固定 12
    val dynamicCinema = LocalDynamicCinemaTokens.current

    TvSurface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .onFocusChanged { if (it.isFocused) Log.e("EPG_FOCUS", "SidebarItem: $text") },
        onSelect = onFocused,
        isFocusable = true,
        color = if (isSelected) dynamicCinema.state.selected else Color.Transparent,
        contentColor = if (isSelected) dynamicCinema.state.onSelected else MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = dynamicCinema.shapes.item,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = LocalContentColor.current.copy(alpha = 0.74f),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun EpgGuideScreenPreview() {
    MyTvTheme {
        EpgGuideScreen(
            channelGroupListProvider = { ChannelGroupList.EXAMPLE },
            epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
        )
    }
}