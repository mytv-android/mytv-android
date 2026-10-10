package com.github.mytv.android.ui.screen.epgguide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.github.mytv.android.ui.material.ProgressBarDefaults
import com.github.mytv.android.ui.screen.components.AppScreen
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

/**
 * 节目单屏焦点配色契约（EpgGuideScreen / EpgGuideCombinedGrid / EpgGuideProgramDetail 共用）
 *
 * 只有一种「聚焦」长相，任何可聚焦元素都必须完全照此实现；
 * 反过来，不可聚焦元素和「已选中但未聚焦」状态一律不得占用 focus 配色，
 * 否则静止画面上会同时出现好几个看起来像焦点的元素。
 *
 * | 状态           | 容器                    | 内容              | 边框                        | 其它             |
 * | -------------- | ----------------------- | ----------------- | --------------------------- | ---------------- |
 * | 静息           | surfaces.content        | onSurface         | [restBorder] 1dp @38%       | shadow 0         |
 * | 选中（未聚焦） | surfaces.contentHigh    | onSurface         | [selectedBorder] 1dp outline| 字重加粗         |
 * | **聚焦**       | **focus.container**     | **focus.content** | **focus.borderStroke 2dp**  | scale + shadow 8 |
 * | 静态强调       | surfaces.contentHigh    | onSurface         | [selectedBorder]            | 不得用 focus.*   |
 *
 * 「静态强调」指不可聚焦但需要突出的元素（时间轴当前小时、LIVE 徽标）。
 *
 * 形状统一「聚焦时 +4dp」：方块 18→22dp，胶囊 20→24dp。
 *
 * 注意 [com.github.mytv.android.ui.material.Surface] 的 focusedBorder 只在 border 为 null 时
 * 才回落到焦点环，所以凡是传了 border 的调用点都必须显式再传一个 focusedBorder。
 */
internal object EpgGuideFocus {
    val restShape = RoundedCornerShape(18.dp)
    val focusedShape = RoundedCornerShape(22.dp)
    val pillShape = RoundedCornerShape(20.dp)
    val pillFocusedShape = RoundedCornerShape(24.dp)
    val restShadow = 0.dp
    val focusedShadow = 8.dp

    val restBorder: BorderStroke
        @Composable get() = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f),
        )

    val selectedBorder: BorderStroke
        @Composable get() = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
}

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

    // No toolbar — time is shown inside the hero section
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
        // Gradient overlay sits on top of the existing AppThemeWrapper background
        // to give the screen the same "vignette" feel shown in the reference.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.scrim.copy(alpha = 0.24f),
                            Color.Transparent,
                            MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f),
                        )
                    )
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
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
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                        tonalElevation = 0.dp,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f),
                        ),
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
 * Hero section — the expressive focal point of the screen.
 *
 * Layout (landscape TV, one hero moment per screen per M3 Expressive):
 * ┌──────────────────────────────────────┬──────────────────┐
 * │ 节目单 · HH:mm:ss                     │                  │
 * │ 频道名                                │   16:9 预览      │
 * │ 节目标题 (hero, emphasized, Bold)     │                  │
 * │ 描述…                                 │                  │
 * │ [时段 chip] [源 chip]     [▶ 立即观看] │                  │
 * └──────────────────────────────────────┴──────────────────┘
 *
 * The preview card uses fillMaxHeight + aspectRatio(16/9) so it anchors off the
 * hero's height (keeping the row tidy); the info column takes the remaining width
 * via weight(1f).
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
    // Height kept at 200dp so the EPG grid below gets adequate room on ~540dp TV.
    // Previous 280dp starved EpgGuideCombinedGrid (TimeHeader + rows need ≥200dp).
    // EPG hero uses content role (below Dashboard hero intensity).
    val dynamicCinema = LocalDynamicCinemaTokens.current

    MaterialSurface(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = dynamicCinema.surfaces.content.copy(alpha = 0.7f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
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
                content = previewContent,
            )
        }
    }
}

/** Live clock shown in the hero meta strip. Updates once per second. */
@Composable
private fun LiveClock(
    modifier: Modifier = Modifier,
) {
    val timeFormatter = remember {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    }
    var currentTime by remember {
        mutableStateOf(timeFormatter.format(System.currentTimeMillis()))
    }

    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000L)
            currentTime = timeFormatter.format(System.currentTimeMillis())
        }
    }

    Text(
        text = currentTime,
        modifier = modifier,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun EpgPreviewCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    MaterialSurface(
        modifier = modifier
            .aspectRatio(16f / 9f)
            .onFocusChanged { if (it.isFocused) Log.e("EPG_FOCUS", "EpgPreviewCard") },
        // 20dp (large increased) nests cleanly inside the 28dp hero container.
        shape = RoundedCornerShape(20.dp),
        color = Color.Black,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()
        }
    }
}

/**
 * Left-side editorial column inside the hero section.
 * Uses emphasized type for the programme title (single hero moment per screen).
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

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Top meta strip — section label · live clock
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.ui_dashboard_module_epg_guide),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "·",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            LiveClock()
        }

        // Channel name
        Text(
            text = channel?.name ?: stringResource(R.string.ui_dashboard_module_epg_guide),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        // Programme title — the single hero moment on this screen.
        // titleLargeEmphasized (was headlineMediumEmphasized) keeps the hero feel
        // while fitting the tighter 200dp hero without clipping.
        Text(
            text = program?.title ?: stringResource(R.string.ui_epg_guide_select_program),
            style = MaterialTheme.typography.titleLargeEmphasized,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        // Description — single line in the compact hero so it never pushes the
        // action row out of view.
        if (!program?.description.isNullOrBlank()) {
            Text(
                text = program!!.description!!,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Live progress bar — subtle hint that this programme is airing now.
        if (program != null && program.isLive()) {
            ProgressBar(
                progress = program.progress(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                colors = ProgressBarDefaults.colors(
                    barColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
                    progressColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        // Meta + primary action
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            program?.let {
                HeroMetaChip(
                    text = "${timeFormat.format(it.startAt)} – ${timeFormat.format(it.endAt)}",
                )
            }
            if (channel != null && channel.lineList.size > 1) {
                HeroMetaChip(
                    text = stringResource(R.string.ui_epg_guide_stream_count, channel.lineList.size),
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
}

/**
 * The only visible primary button on the screen.
 *
 * 静息用 secondaryContainer 而非 primaryContainer：后者就是 [EpgGuideFocus] 的焦点容器色，
 * 占用它会让本按钮在没有焦点时也长得像焦点。聚焦态与全屏其它 item 完全一致。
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
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged { if (it.isFocused) Log.e("EPG_FOCUS", "PlayPrimaryButton") },
        onSelect = onClick,
        isFocusable = true,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        border = EpgGuideFocus.selectedBorder,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = EpgGuideFocus.pillShape,
        focusedShape = EpgGuideFocus.pillFocusedShape,
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = EpgGuideFocus.restShadow,
        focusedShadowElevation = EpgGuideFocus.focusedShadow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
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
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun HeroMetaChip(
    text: String,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    MaterialSurface(
        shape = MaterialTheme.shapes.medium,
        color = dynamicCinema.surfaces.contentHigh.copy(alpha = 0.7f),
        tonalElevation = 0.dp,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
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

    MaterialSurface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.55f),
        tonalElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f),
        ),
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
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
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
    // 选中态用 contentHigh + outline 边框 + 加粗字重，而不是此前的 inverseSurface：
    // inverseSurface 在暗色主题下接近纯白，比真正的焦点态还抢眼，
    // 会让人误以为选中的分组才是当前焦点。三种状态的强弱现在是
    // 静息 < 选中 < 聚焦，与 [EpgGuideFocus] 契约一致。
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val restColor = if (isSelected) dynamicCinema.surfaces.contentHigh else Color.Transparent
    val selectedBorder = if (isSelected) EpgGuideFocus.selectedBorder else null

    TvSurface(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) Log.e("EPG_FOCUS", "SidebarItem: $text") },
        onSelect = onFocused,
        isFocusable = true,
        color = restColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        border = selectedBorder,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = EpgGuideFocus.pillFocusedShape,
        focusedShape = EpgGuideFocus.pillFocusedShape,
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = EpgGuideFocus.restShadow,
        focusedShadowElevation = EpgGuideFocus.focusedShadow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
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