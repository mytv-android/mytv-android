@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalComposeUiApi::class)

package com.github.mytv.android.ui.screen.epgguide

import android.view.KeyEvent as AndroidKeyEvent
import android.view.SoundEffectConstants
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.ProgressBarColors
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.material.VideoOverlayScrimDefaults
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.AppThemeBackdrop
import com.github.mytv.android.ui.screen.components.ProgrammeImage
import com.github.mytv.android.ui.screen.epgguide.components.EPG_DATE_LABEL_FMT
import com.github.mytv.android.ui.screen.epgguide.components.EPG_DAY_LABEL_FMT
import com.github.mytv.android.ui.screen.epgguide.components.EPG_DAY_MS
import com.github.mytv.android.ui.screen.epgguide.components.EPG_HALF_HOUR_MS
import com.github.mytv.android.ui.screen.epgguide.components.EPG_NO_BLOCK
import com.github.mytv.android.ui.screen.epgguide.components.EPG_TIME_FMT
import com.github.mytv.android.ui.screen.epgguide.components.EpgGridItem
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideCatalog
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideGrid
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideGridMetrics
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideGridState
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideGridStyle
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideMatch
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideProgramDetail
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideSection
import com.github.mytv.android.ui.screen.epgguide.components.blockIndexAt
import com.github.mytv.android.ui.screen.epgguide.components.buildEpgGuideCatalog
import com.github.mytv.android.ui.screen.epgguide.components.rememberEpgGuideGridState
import com.github.mytv.android.ui.screen.epgguide.components.rememberEpgGuideGridStyle
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.main.components.resolveAvailableLineIdx
import com.github.mytv.android.ui.screensold.update.UpdateRemindScreen
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerScreen
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerState
import com.github.mytv.android.ui.screensold.videoplayer.rememberVideoPlayerState
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.TrackScreen
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.rememberProgrammeClock
import com.github.mytv.android.ui.utils.tryRequestFocus
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.designsystem.Icon.Filled
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

/*
 * 节目指南（第三版）：收藏 + 各分组拍平成一条频道列表，侧栏 / chips 只是目录。
 * 网格焦点是一个模型（行 + 块起点，见 EpgGuideGridState），焦点行钉在信息区下方第一行；
 * 预览画面两种摆法由设置「节目单界面」决定：大预览窗（A）/ 视频做背景（B）。
 */
@Composable
fun EpgGuideScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    initialChannelHash: Int? = null,
    initialPlaybackStartAt: Long? = null,
    // 第二、三个参数是起播来源与分组名：从收藏分区点就在收藏里换台，从央视分区点就在央视分组里换台
    onChannelSelected: (Channel, ChannelChangeSource, String) -> Unit = { _, _, _ -> },
    onPlaybackSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    onReserveSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    isReservedProvider: (Channel, EpgProgramme) -> Boolean = { _, _ -> false },
    onBackPressed: () -> Unit = {},
    workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val settingsViewModel = settingsVM
    val videoBackground = Configs.uiEpgGuideVideoBackground
    val followIptv = Configs.epgSourceFollowIptv
    val channelGroupList = channelGroupListProvider()
    val epgList = epgListProvider()

    val initialDay = remember(initialPlaybackStartAt) {
        startOfLocalDay(initialPlaybackStartAt ?: System.currentTimeMillis())
    }
    var selectedDate by rememberSaveable { mutableLongStateOf(initialDay) }
    val dayStart = remember(selectedDate) { startOfLocalDay(selectedDate) }
    val timeZone = TimeZone.getDefault()
    val availableDates by produceState(
        initialValue = listOf(initialDay),
        epgList, initialPlaybackStartAt, initialDay, timeZone, workerDispatcher,
    ) {
        value = withContext(workerDispatcher) {
            buildEpgGuideDates(
                epgList = epgList,
                initialPlaybackStartAt = initialPlaybackStartAt,
                initialSelectedDate = initialDay,
                now = System.currentTimeMillis(),
                timeZone = timeZone,
                includeSelectedDate = true,
            )
        }
    }

    val favoriteList = settingsViewModel.iptvChannelFavoriteList
    val favoriteNames = remember(favoriteList) { favoriteList.map { it.channel.name }.toSet() }
    val favoritesTitle = stringResource(R.string.ui_dashboard_module_favorites)
    val catalog = remember(channelGroupList, favoriteNames, favoritesTitle) {
        buildEpgGuideCatalog(channelGroupList, favoriteNames, favoritesTitle)
    }

    // 网格状态与导航挂在入口：横竖屏切换（大屏折叠 / 展开）时焦点、滚动位置都不丢
    val grid = rememberEpgGuideGridState()
    val scope = rememberCoroutineScope()
    val nav = remember(grid, scope) { EpgGuideNavigator(grid, scope) }
    nav.lowPerformance = DevicePerformance.isLowPerformance
    nav.focusSpec = if (DevicePerformance.isLowPerformance) null else MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    // 初始定位：指定频道（回看入口）或最后播放的频道，落在它正在播（或指定）的节目上
    val initialHash = remember { initialChannelHash ?: settingsViewModel.iptvChannelLastPlay.hash }
    LaunchedEffect(nav, catalog) {
        nav.onCatalog(catalog, dayStart, initialHash, initialPlaybackStartAt)
    }
    // EPG 匹配与日期无关：只在频道目录或 EPG 变化时重算，换日期不重算
    LaunchedEffect(catalog, epgList, followIptv, workerDispatcher) {
        val map = withContext(workerDispatcher) {
            catalog.channels.associateWith { channel -> epgList.match(channel, followIptv) }
        }
        grid.match = EpgGuideMatch(catalog, map)
    }
    LaunchedEffect(nav) {
        snapshotFlow { grid.match }.collect { if (it != null) nav.onMatchReady() }
    }

    val preview = rememberEpgGuidePreview(
        catalog = catalog,
        channelProvider = { catalog.rows.getOrNull(grid.focusRow)?.channel },
    )

    var detail by remember { mutableStateOf<Pair<Channel, EpgProgramme>?>(null) }
    // 同一个频道可以同时出现在收藏分区和所属分组：换台来源取用户实际点选的那一行。
    fun sectionOfChannel(channel: Channel): EpgGuideSection? {
        catalog.rows.getOrNull(grid.focusRow)
            ?.takeIf { it.channel.hash == channel.hash }
            ?.let { return it.section }
        return catalog.rows.firstOrNull { it.channel.hash == channel.hash && !it.section.isFavorites }?.section
            ?: catalog.rows.firstOrNull { it.channel.hash == channel.hash }?.section
    }
    fun watchChannel(channel: Channel, section: EpgGuideSection?) {
        when {
            section == null -> onChannelSelected(channel, ChannelChangeSource.Auto, "")
            section.isFavorites -> onChannelSelected(channel, ChannelChangeSource.Favorite, "")
            else -> onChannelSelected(channel, ChannelChangeSource.Group, section.title)
        }
    }
    // 记住同一个实例：预览切台时入口重组，网格不跟着重组
    val actions = remember(catalog, nav, onChannelSelected, onPlaybackSelected, onReserveSelected, isReservedProvider) {
        EpgGuideActions(
            onDateSelected = { day ->
                selectedDate = day
                nav.changeDay(day)
            },
            // 确认：正在播（或没有节目）就换台，其余打开详情
            onActivate = { row, start ->
                val item = catalog.rows.getOrNull(row)
                if (item != null) {
                    val program = nav.programAt(row, start)
                    val now = System.currentTimeMillis()
                    if (program == null || (now >= program.startAt && now < program.endAt)) {
                        watchChannel(item.channel, item.section)
                    } else {
                        detail = item.channel to program
                    }
                }
            },
            onDetail = { row, start ->
                val channel = catalog.rows.getOrNull(row)?.channel
                val program = nav.programAt(row, start)
                if (channel != null && program != null) detail = channel to program
            },
            onWatch = { channel -> watchChannel(channel, sectionOfChannel(channel)) },
            onPlayback = onPlaybackSelected,
            onReserve = onReserveSelected,
            isReserved = isReservedProvider,
        )
    }

    if (isPortraitLayout()) {
        EpgGuidePortraitScreen(
            catalog = catalog,
            grid = grid,
            nav = nav,
            preview = preview,
            dayStart = dayStart,
            availableDates = availableDates,
            videoBackground = videoBackground,
            actions = actions,
            detail = detail,
            onDetailChange = { detail = it },
            onBackPressed = onBackPressed,
            workerDispatcher = workerDispatcher,
        )
        return
    }

    TrackScreen("epgguide")
    // AppScreen 不传 header：它的顶栏会带一个抢初始焦点的返回键
    AppScreen(
        modifier = modifier,
        header = null,
        canBack = true,
        enableTopBarHidden = false,
        onBackPressed = onBackPressed,
    ) { _ ->
        EpgGuideLandscape(
            catalog = catalog,
            grid = grid,
            nav = nav,
            preview = preview,
            dayStart = dayStart,
            availableDates = availableDates,
            videoBackground = videoBackground,
            actions = actions,
            detailOpen = detail != null,
            workerDispatcher = workerDispatcher,
        )
        // 更新强提醒：EpgGuideActivity 没有承载更新页的导航，启动时发现新版本无处可去。
        // 节目详情弹窗显示时让位，避免全屏层盖住详情。
        UpdateRemindScreen(suppressedProvider = { detail != null })
    }

    detail?.let { (detailChannel, detailProgram) ->
        SimplePopup(
            visibleProvider = { detail != null },
            onDismissRequest = { detail = null },
            backgroundAlpha = 0.5f,
        ) {
            EpgGuideProgramDetail(
                modifier = Modifier.align(Alignment.Center),
                channel = detailChannel,
                program = detailProgram,
                isReserved = isReservedProvider(detailChannel, detailProgram),
                onPlayback = onPlaybackSelected,
                onReserve = onReserveSelected,
                onWatchLive = actions.onWatch,
                onDismissRequest = { detail = null },
            )
        }
    }
}

/** 横竖屏共用的操作入口；行号 + 块起点由网格给出 */
@Immutable
internal class EpgGuideActions(
    val onDateSelected: (Long) -> Unit,
    val onActivate: (row: Int, start: Long) -> Unit,
    val onDetail: (row: Int, start: Long) -> Unit,
    val onWatch: (Channel) -> Unit,
    val onPlayback: (Channel, EpgProgramme) -> Unit,
    val onReserve: (Channel, EpgProgramme) -> Unit,
    val isReserved: (Channel, EpgProgramme) -> Boolean,
)

// ───────────────────────── 预览画面 ─────────────────────────

@Stable
internal class EpgGuidePreview(
    val player: VideoPlayerState,
    val channel: Channel?,
    val line: ChannelLine?,
    val allLinesDisabled: Boolean,
) {
    /** 有画面：在播且不是纯音频。加载中、出错、纯音频、线路全禁用都算没画面（视频做背景时退回主题背景） */
    fun hasPicture(): Boolean {
        if (line == null || player.error != null) return false
        val metadata = player.metadata
        if (metadata.videoTracks.isEmpty() && metadata.audioTracks.isNotEmpty()) return false
        return player.isPlaying || metadata.videoTracks.isNotEmpty()
    }
}

/** 焦点 / 选中在同一频道停留 600ms 才切预览，快速翻动时不反复起播；首次直接起播 */
@Composable
private fun rememberEpgGuidePreview(
    catalog: EpgGuideCatalog,
    channelProvider: () -> Channel?,
): EpgGuidePreview {
    var channel by remember { mutableStateOf<Channel?>(null) }
    val provider by rememberUpdatedState(channelProvider)
    LaunchedEffect(catalog) {
        snapshotFlow { provider() }.collectLatest { next ->
            if (next == channel) return@collectLatest
            if (channel != null) delay(600L)
            channel = next
        }
    }
    val disabledUrls = Configs.iptvChannelLineDisabledUrlList
    val line = remember(channel, disabledUrls) {
        val lines = channel?.lineList.orEmpty()
        lines.getOrNull(
            resolveAvailableLineIdx(
                lineList = lines,
                playableUrlList = Configs.iptvChannelLinePlayableUrlList,
                playableHostList = Configs.iptvChannelLinePlayableHostList,
                disabledUrlList = disabledUrls,
            )
        )
    }
    val allLinesDisabled = remember(channel, disabledUrls) {
        val lines = channel?.lineList.orEmpty()
        lines.isNotEmpty() && lines.all { it.url in disabledUrls }
    }
    val isWebView = line?.hybridType == ChannelLine.HybridType.WebView
    val player = rememberVideoPlayerState(
        hybridTypeProvider = { if (isWebView) ChannelLine.HybridType.WebView else ChannelLine.HybridType.None },
        allowBackgroundPlayback = false,
    )
    LaunchedEffect(player, line) {
        if (line != null) player.prepare(line) else player.stop()
    }
    return remember(player, channel, line, allLinesDisabled) {
        EpgGuidePreview(player, channel, line, allLinesDisabled)
    }
}

/**
 * 预览画面唯一的调用点：位置与尺寸由 [placement] 在布局阶段给出（大预览窗 / 整屏），
 * 修饰符链不随摆法增删，只换参数。
 */
@Composable
internal fun EpgGuideVideo(
    preview: EpgGuidePreview,
    shape: Shape,
    background: Color,
    placement: MeasureScope.(Constraints) -> IntRect,
    showDisabledHint: Boolean,
) {
    Box(
        modifier = Modifier
            .layout { measurable, constraints ->
                val rect = placement(this, constraints)
                val placeable = measurable.measure(Constraints.fixed(rect.width, rect.height))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeRelative(rect.left, rect.top)
                }
            }
            .clip(shape)
            .background(background),
    ) {
        val line = preview.line
        if (line != null) {
            VideoPlayerScreen(
                state = preview.player,
                forceTextureView = false,
                lineProvider = { line },
            )
        }
        if (showDisabledHint && preview.allLinesDisabled) {
            Text(
                text = stringResource(R.string.ui_channel_all_lines_disabled),
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ───────────────────────── 导航模型 ─────────────────────────

/**
 * 网格焦点 / 选中的移动规则（横屏按键、竖屏点按共用）：
 * - 上下：保持时间锚点，换行后焦点行钉在列表顶（分组第一个频道对齐分组标题），列表到底时由列表自己夹住；
 * - 左右：上一个 / 下一个节目，时间轴按 48dp 预留量带出视口，锚点 = max(块起点, 视口左缘) + 1 分钟；
 * - 换日期：同一时刻（今天则回到现在）。
 */
@Stable
internal class EpgGuideNavigator(
    val grid: EpgGuideGridState,
    private val scope: CoroutineScope,
) {
    var focusSpec: FiniteAnimationSpec<Float>? = null
    var lowPerformance = false

    /** 上下移动保持的时间点 */
    var anchor = System.currentTimeMillis()
        private set
    private var placed = false
    private var focusJob: Job? = null
    private var timelineJob: Job? = null
    private var timelineTarget = 0f
    private var listJob: Job? = null

    val catalog: EpgGuideCatalog get() = grid.catalog

    fun programAt(row: Int, start: Long): EpgProgramme? =
        grid.programBlocks(row)?.firstOrNull { it.start == start }?.program

    fun isToday(): Boolean = System.currentTimeMillis().let { it >= grid.dayStart && it < grid.dayStart + EPG_DAY_MS }

    private fun halfHourFloor(time: Long): Long =
        grid.dayStart + (time - grid.dayStart).coerceAtLeast(0L) / EPG_HALF_HOUR_MS * EPG_HALF_HOUR_MS

    private fun setFocus(row: Int, start: Long, animate: Boolean) {
        if (!grid.setFocus(row, start)) return
        focusJob?.cancel()
        val spec = focusSpec
        focusJob = scope.launch {
            if (!animate || spec == null) {
                grid.focusProgress.snapTo(1f)
            } else {
                grid.focusProgress.snapTo(0f)
                grid.focusProgress.animateTo(1f, spec)
            }
        }
    }

    /** 某行在 [time] 的节目块起点；匹配未就绪或没有节目时为 [EPG_NO_BLOCK] */
    private fun startAt(row: Int, time: Long): Long {
        val blocks = grid.programBlocks(row) ?: return EPG_NO_BLOCK
        val index = blockIndexAt(blocks, time)
        return if (index < 0) EPG_NO_BLOCK else blocks[index].start
    }

    fun focusAt(row: Int, time: Long, pin: Boolean, animate: Boolean = true) {
        if (row !in catalog.rows.indices) return
        setFocus(row, startAt(row, time), animate)
        if (pin) pinRow(row, animate)
    }

    /** 上下换行；越界返回 false */
    fun moveVertical(delta: Int): Boolean {
        val target = grid.focusRow + delta
        if (target !in catalog.rows.indices) return false
        focusAt(target, anchor, pin = true)
        return true
    }

    /** 上一个 / 下一个节目；已在最左（或这一行没有节目）时返回 false */
    fun moveHorizontal(delta: Int): Boolean {
        val row = grid.focusRow
        val blocks = grid.programBlocks(row) ?: return false
        val index = blocks.indexOfFirst { it.start == grid.focusStart }
        val targetIndex = when {
            index >= 0 -> index + delta
            delta < 0 -> -1
            // 焦点还停在「无节目」占位上（匹配刚到）：按右先落到锚点处的节目
            else -> blockIndexAt(blocks, anchor)
        }
        val target = blocks.getOrNull(targetIndex) ?: return false
        setFocus(row, target.start, animate = true)
        val scroll = ensureVisible(target)
        anchor = max(target.start, grid.timeAt(scroll)) + 60_000L
        return true
    }

    /** 点按（竖屏选中 / 横屏触屏）：只换焦点，不钉行、不带动时间轴 */
    fun select(row: Int, start: Long) {
        if (row !in catalog.rows.indices) return
        setFocus(row, start, animate = true)
        if (start != EPG_NO_BLOCK) anchor = max(start, grid.timeAt(currentScroll())) + 60_000L
    }

    /** 侧栏停在某个分组：列表滚到分组标题，信息区换成分组第一个频道（焦点胶囊不显示） */
    fun previewSection(section: EpgGuideSection) {
        scrollListTo(section.itemIndex, animate = true)
        val time = if (isToday()) System.currentTimeMillis() else anchor
        setFocus(section.firstRow, startAt(section.firstRow, time), animate = false)
    }

    /** 从侧栏进入网格：分组第一个频道、锚点时刻 */
    fun enterSection(section: EpgGuideSection) {
        focusAt(section.firstRow, anchor, pin = true, animate = false)
    }

    /** 网格里按返回：今天的话时间轴回到现在，焦点回到本行正在播的节目 */
    fun resetToNow() {
        if (!isToday()) return
        val now = System.currentTimeMillis()
        anchor = now
        scrollTimelineTo(grid.xOf(halfHourFloor(now)), animate = true)
        if (grid.focusRow in catalog.rows.indices) setFocus(grid.focusRow, startAt(grid.focusRow, now), animate = false)
    }

    fun changeDay(newDay: Long) {
        val oldDay = grid.dayStart
        if (newDay == oldDay) return
        grid.dayStart = newDay
        if (isToday()) {
            anchor = System.currentTimeMillis()
            scrollTimelineTo(grid.xOf(halfHourFloor(anchor)), animate = false)
        } else {
            // 横向位置按当天时刻算，换日期后同一像素就是同一时刻，不用动
            anchor = (newDay + (anchor - oldDay)).coerceIn(newDay, newDay + EPG_DAY_MS - 1)
        }
        if (grid.focusRow in catalog.rows.indices) {
            setFocus(grid.focusRow, startAt(grid.focusRow, anchor), animate = false)
        }
    }

    /** 目录变化：首次定位到初始频道；之后尽量留在原来那一行（同分组同频道，其次同频道） */
    fun onCatalog(newCatalog: EpgGuideCatalog, dayStart: Long, channelHash: Int, playbackStartAt: Long?) {
        val oldRow = grid.catalog.rows.getOrNull(grid.focusRow)
        grid.catalog = newCatalog
        grid.dayStart = dayStart
        if (!placed) {
            place(channelHash, playbackStartAt)
            return
        }
        if (oldRow == null) return
        val row = newCatalog.rows.indexOfFirst { it.key == oldRow.key }.takeIf { it >= 0 }
            ?: newCatalog.rowOfChannel(oldRow.channel.hash).takeIf { it >= 0 }
            ?: grid.focusRow.coerceAtMost(newCatalog.rows.lastIndex)
        if (row < 0) grid.clearFocus() else setFocus(row, grid.focusStart, animate = false)
    }

    private fun place(channelHash: Int, playbackStartAt: Long?) {
        if (catalog.rows.isEmpty()) return
        placed = true
        val dayEnd = grid.dayStart + EPG_DAY_MS
        val time = (playbackStartAt?.takeIf { it > 0L } ?: System.currentTimeMillis())
            .coerceIn(grid.dayStart, dayEnd - 1)
        val row = catalog.rowOfChannel(channelHash).takeIf { it >= 0 } ?: 0
        anchor = time
        scrollTimelineTo(grid.xOf(halfHourFloor(time)), animate = false)
        focusAt(row, time, pin = true, animate = false)
    }

    /** 匹配发布后：焦点块不存在了（初始为空、EPG 刷新）就按锚点重新落位 */
    fun onMatchReady() {
        val row = grid.focusRow
        val blocks = grid.programBlocks(row) ?: return
        if (blocks.none { it.start == grid.focusStart }) setFocus(row, startAt(row, anchor), animate = false)
    }

    fun scrollToSection(section: EpgGuideSection) = scrollListTo(section.itemIndex, animate = true)

    private fun pinRow(row: Int, animate: Boolean) = scrollListTo(catalog.pinItemIndex(row), animate)

    private fun scrollListTo(index: Int, animate: Boolean) {
        listJob?.cancel()
        listJob = scope.launch {
            if (animate && !lowPerformance) grid.listState.animateScrollToItem(index)
            else grid.listState.scrollToItem(index)
        }
    }

    private fun currentScroll(): Float =
        if (timelineJob?.isActive == true) timelineTarget else grid.scrollState.value.toFloat()

    private fun ensureVisible(block: EpgGridItem): Float {
        val start = grid.xOf(block.start)
        val end = grid.xOf(block.end)
        val lookAhead = grid.lookAheadPx
        val viewport = grid.viewportPx
        var scroll = currentScroll()
        if (start < scroll + lookAhead) {
            scroll = start - lookAhead
        } else if (end > scroll + viewport - lookAhead) {
            scroll = min(end - viewport + lookAhead, start - lookAhead)
        }
        return scrollTimelineTo(scroll, animate = true)
    }

    private fun scrollTimelineTo(px: Float, animate: Boolean): Float {
        val target = px.coerceIn(0f, grid.maxScrollPx)
        if (abs(target - currentScroll()) < 0.5f) return target
        timelineTarget = target
        timelineJob?.cancel()
        timelineJob = scope.launch {
            if (animate && !lowPerformance) grid.scrollState.animateScrollTo(target.roundToInt())
            else grid.scrollState.scrollTo(target.roundToInt())
        }
        return target
    }
}

// ───────────────────────── 信息区文字 ─────────────────────────

/** 时长：向上取整到分钟 */
@Composable
internal fun epgDurationText(durationMs: Long): String {
    val minutes = ((durationMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> stringResource(R.string.ui_epg_guide_duration_minutes, rest)
        rest == 0 -> stringResource(R.string.ui_epg_guide_duration_hours, hours)
        else -> stringResource(R.string.ui_epg_guide_duration_hours_minutes, hours, rest)
    }
}

/**
 * 时间行：起止时间；正在播 = 还剩 X + 进度条，今天未开始 = X 后开始，其余 = 时长。
 * [compact] 是竖屏尺寸（12sp、进度条 56×3）。
 */
@Composable
internal fun EpgGuideMetaRow(
    program: EpgProgramme,
    dayStart: Long,
    compact: Boolean,
    color: Color,
    trackColor: Color,
    progressColor: Color,
    modifier: Modifier = Modifier,
) {
    val now by rememberProgrammeClock(program.startAt, program.endAt)
    val isLive = now >= program.startAt && now < program.endAt
    val isFutureToday = program.startAt > now && now >= dayStart && now < dayStart + EPG_DAY_MS
    val style = MaterialTheme.typography.labelLarge.copy(
        fontSize = if (compact) 12.sp else 14.sp,
        lineHeight = if (compact) 16.sp else 20.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
    )
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
    ) {
        Text(
            text = "${EPG_TIME_FMT.format(program.startAt)} – ${EPG_TIME_FMT.format(program.endAt)}",
            style = style,
            color = color,
            maxLines = 1,
        )
        Text(
            text = when {
                isLive -> stringResource(R.string.ui_epg_guide_remaining, epgDurationText(program.endAt - now))
                isFutureToday -> stringResource(R.string.ui_epg_guide_starts_in, epgDurationText(program.startAt - now))
                else -> epgDurationText(program.endAt - program.startAt)
            },
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (isLive) {
            ProgressBar(
                progress = program.progress(now),
                modifier = Modifier
                    .width(if (compact) 56.dp else 96.dp)
                    .height(if (compact) 3.dp else 4.dp),
                colors = ProgressBarColors(barColor = trackColor, progressColor = progressColor),
            )
        }
    }
}

/** 「今天 11/06」/「周五 11/06」 */
@Composable
internal fun epgDayLabel(day: Long): String {
    val todayText = stringResource(R.string.ui_epg_item_today)
    return remember(day, todayText) {
        val isToday = startOfLocalDay(System.currentTimeMillis()) == day
        "${if (isToday) todayText else EPG_DAY_LABEL_FMT.format(day)} ${EPG_DATE_LABEL_FMT.format(day)}"
    }
}

// ───────────────────────── 横屏（电视界面） ─────────────────────────

private enum class LandscapeArea { Grid, Rail, Popup }

private val LandscapeMainStart = 184.dp
private val LandscapeTop = 24.dp
private val LandscapeTextEnd = 336.dp

/**
 * 横屏：左侧 136dp 侧栏（标题、日期、收藏 + 分组目录），右侧上方信息区，下方网格。
 * 大预览窗（A）：信息区 162dp，右上角 288×162 预览窗；视频做背景（B）：画面铺满整屏，信息区 136dp，
 * 起点一侧与底部各一片视频浮层渐变，交叠处取较浓者；没有画面时退回主题背景。
 */
@Composable
private fun EpgGuideLandscape(
    catalog: EpgGuideCatalog,
    grid: EpgGuideGridState,
    nav: EpgGuideNavigator,
    preview: EpgGuidePreview,
    dayStart: Long,
    availableDates: List<Long>,
    videoBackground: Boolean,
    actions: EpgGuideActions,
    detailOpen: Boolean,
    workerDispatcher: CoroutineDispatcher,
) {
    val style = rememberEpgGuideGridStyle(bare = videoBackground)
    val infoHeight = if (videoBackground) 136.dp else 162.dp
    val gridTop = LandscapeTop + infoHeight + 12.dp
    val view = LocalView.current

    var area by remember { mutableStateOf(LandscapeArea.Grid) }
    val gridRequester = remember { FocusRequester() }
    val dateRequester = remember { FocusRequester() }
    val popupRequester = remember { FocusRequester() }
    val sectionRequesters = remember(catalog) { List(catalog.sections.size) { FocusRequester() } }
    // 进入侧栏时要落焦的项（分组项或日期项），在 area 切换后的效果里请求
    val railTarget = remember { arrayOf<FocusRequester?>(null) }
    val currentSection by remember(catalog) {
        derivedStateOf { catalog.rows.getOrNull(grid.focusRow)?.section }
    }

    fun toRail(target: FocusRequester?) {
        railTarget[0] = target
        area = LandscapeArea.Rail
    }

    fun sectionRequester(): FocusRequester =
        currentSection?.let { sectionRequesters.getOrNull(it.index) } ?: dateRequester

    // 每个区域的落焦都在切换后的这一处请求：弹层先离开组合，再把焦点交给目标
    LaunchedEffect(area, detailOpen) {
        when (area) {
            LandscapeArea.Grid -> if (!detailOpen) gridRequester.tryRequestFocus()
            LandscapeArea.Rail -> railTarget[0]?.let {
                railTarget[0] = null
                it.tryRequestFocus()
            }
            LandscapeArea.Popup -> popupRequester.tryRequestFocus()
        }
    }

    BackHandler(enabled = !detailOpen && area != LandscapeArea.Rail) {
        if (area == LandscapeArea.Popup) {
            toRail(dateRequester)
        } else {
            // 网格里按返回：回到侧栏当前分组，时间轴回到现在；侧栏再按返回才退出
            nav.resetToNow()
            toRail(sectionRequester())
        }
    }

    val onGridKey: (KeyEvent) -> Boolean = { event ->
        val direction = gridKeyDirection(event.nativeKeyEvent.keyCode)
        if (direction == null) {
            false
        } else {
            if (event.type == KeyEventType.KeyDown) {
                val moved = when (direction) {
                    GridKey.Up -> nav.moveVertical(-1)
                    GridKey.Down -> nav.moveVertical(1)
                    GridKey.Right -> nav.moveHorizontal(1)
                    GridKey.Left -> nav.moveHorizontal(-1).also { moved ->
                        // 最左一个节目再按左：回到侧栏
                        if (!moved) toRail(sectionRequester())
                    }
                }
                if (moved) view.playSoundEffect(SoundEffectConstants.CLICK)
            }
            true
        }
    }

    Box(Modifier.fillMaxSize()) {
        EpgGuideVideo(
            preview = preview,
            shape = if (videoBackground) RectangleShape else RoundedCornerShape(12.dp),
            background = if (videoBackground) Color.Transparent else Color.Black,
            placement = { constraints ->
                if (videoBackground) {
                    IntRect(0, 0, constraints.maxWidth, constraints.maxHeight)
                } else {
                    val width = 288.dp.roundToPx()
                    val height = 162.dp.roundToPx()
                    val left = constraints.maxWidth - 32.dp.roundToPx() - width
                    val top = LandscapeTop.roundToPx()
                    IntRect(left, top, left + width, top + height)
                }
            },
            showDisabledHint = !videoBackground,
        )

        if (videoBackground) {
            EpgGuideVideoBackdrop(
                preview = preview,
                startScrimEnd = LandscapeTextEnd - VideoOverlayScrimDefaults.SideExtent,
                bottomScrimTop = gridTop - VideoOverlayScrimDefaults.VerticalExtent,
            )
        }

        EpgGuideRail(
            modifier = Modifier
                .padding(start = 32.dp, top = LandscapeTop, bottom = LandscapeTop)
                .width(136.dp)
                .fillMaxHeight(),
            catalog = catalog,
            dayStart = dayStart,
            style = style,
            currentSection = { currentSection },
            dateRequester = dateRequester,
            sectionRequesters = sectionRequesters,
            gridRequester = gridRequester,
            onFocused = { if (area == LandscapeArea.Grid) area = LandscapeArea.Rail },
            onSectionFocused = { section ->
                // 从网格退回时落在当前分组上，不重复预览；上下换分组才预览
                if (section != currentSection) nav.previewSection(section)
            },
            onSectionSelected = { section ->
                if (section != currentSection) nav.previewSection(section)
                gridRequester.tryRequestFocus()
            },
            onDateSelected = { area = LandscapeArea.Popup },
        )

        EpgGuideLandscapeInfo(
            modifier = Modifier
                .padding(start = LandscapeMainStart, top = LandscapeTop, end = LandscapeTextEnd)
                .fillMaxWidth()
                .height(infoHeight),
            catalog = catalog,
            grid = grid,
            nav = nav,
            dayStart = dayStart,
            style = style,
        )

        val dayLabel = epgDayLabel(dayStart)
        Box(
            modifier = Modifier
                .padding(start = LandscapeMainStart, top = gridTop)
                .fillMaxSize()
                .focusRequester(gridRequester)
                .onFocusChanged { state ->
                    // 从侧栏按右 / 确认进来：落到当前分组第一个频道、锚点时刻
                    if (state.isFocused && area != LandscapeArea.Grid) {
                        area = LandscapeArea.Grid
                        currentSection?.let(nav::enterSection)
                    }
                }
                .onKeyEvent(onGridKey)
                .handleKeyEvents(
                    onSelect = { actions.onActivate(grid.focusRow, grid.focusStart) },
                    onLongSelect = { actions.onDetail(grid.focusRow, grid.focusStart) },
                    enableTouch = false,
                )
                .focusable(),
        ) {
            EpgGuideGrid(
                state = grid,
                catalog = catalog,
                dayStart = dayStart,
                metrics = EpgGuideGridMetrics.Landscape,
                style = style,
                showFocus = { area == LandscapeArea.Grid },
                dateLabel = {
                    Text(
                        text = dayLabel,
                        modifier = Modifier.padding(start = 4.dp),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = style.contentVariant,
                        maxLines = 1,
                    )
                },
                // 触屏：点已聚焦的块等于确认，点别的块先聚焦；长按打开详情
                onCellTap = { row, start ->
                    if (area == LandscapeArea.Grid && row == grid.focusRow && start == grid.focusStart) {
                        actions.onActivate(row, start)
                    } else {
                        area = LandscapeArea.Grid
                        nav.select(row, start)
                    }
                },
                onCellLongPress = { row, start ->
                    area = LandscapeArea.Grid
                    nav.select(row, start)
                    actions.onDetail(row, start)
                },
                modifier = Modifier.fillMaxSize(),
                workerDispatcher = workerDispatcher,
            )
        }

        if (area == LandscapeArea.Popup) {
            // 点空白处关闭
            Box(Modifier.fillMaxSize().clickableNoIndication { toRail(dateRequester) })
            EpgGuideDatePopup(
                modifier = Modifier
                    .offset(x = 176.dp, y = 58.dp)
                    .width(196.dp),
                dates = availableDates,
                selectedDay = dayStart,
                focusRequester = popupRequester,
                onSelect = { day ->
                    actions.onDateSelected(day)
                    area = LandscapeArea.Grid
                    currentSection?.let(nav::enterSection)
                },
                onClose = { toRail(dateRequester) },
            )
        }
    }
}

private enum class GridKey { Up, Down, Left, Right }

private fun gridKeyDirection(keyCode: Int): GridKey? = when (keyCode) {
    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_CHANNEL_UP -> GridKey.Up
    AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_CHANNEL_DOWN -> GridKey.Down
    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> GridKey.Left
    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> GridKey.Right
    else -> null
}

/**
 * 视频做背景时压在画面上的两片渐变：起点一侧（宽到信息区文字右缘 + SideExtent）与底部（从时间标尺上方
 * VerticalExtent 起到屏幕底），交叠处只补到较浓者。没有画面（加载中、纯音频、线路全禁用）时铺主题背景。
 */
@Composable
private fun EpgGuideVideoBackdrop(
    preview: EpgGuidePreview,
    startScrimEnd: Dp,
    bottomScrimTop: Dp,
) {
    val hasPicture by remember(preview) { derivedStateOf { preview.hasPicture() } }
    if (hasPicture) {
        var startWidthPx by remember { mutableIntStateOf(0) }
        VideoOverlayScrim(
            edge = VideoOverlayEdge.Start,
            modifier = Modifier
                .fillMaxSize()
                .padding(end = startScrimEnd)
                .onSizeChanged { startWidthPx = it.width },
        )
        VideoOverlayScrim(
            edge = VideoOverlayEdge.BottomBesideStart,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = bottomScrimTop),
            startScrimWidthPxProvider = { startWidthPx },
        )
    } else {
        Box(Modifier.fillMaxSize()) {
            AppThemeBackdrop(cacheImage = true)
        }
    }
}

@Composable
private fun EpgGuideRail(
    modifier: Modifier,
    catalog: EpgGuideCatalog,
    dayStart: Long,
    style: EpgGuideGridStyle,
    currentSection: () -> EpgGuideSection?,
    dateRequester: FocusRequester,
    sectionRequesters: List<FocusRequester>,
    gridRequester: FocusRequester,
    onFocused: () -> Unit,
    onSectionFocused: (EpgGuideSection) -> Unit,
    onSectionSelected: (EpgGuideSection) -> Unit,
    onDateSelected: () -> Unit,
) {
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val selected = currentSection()
    // 网格里换分组时把侧栏的已选项带进视口（按键在侧栏里移动时由滚动容器自己带）
    LaunchedEffect(selected, scroll) {
        val index = selected?.index ?: return@LaunchedEffect
        val itemPx = with(density) { 44.dp.toPx() }
        val heightPx = with(density) { 40.dp.toPx() }
        val top = index * itemPx
        val viewport = scroll.viewportSize.toFloat()
        if (viewport <= 0f) return@LaunchedEffect
        when {
            top < scroll.value -> scroll.animateScrollTo(top.roundToInt())
            top + heightPx > scroll.value + viewport -> scroll.animateScrollTo((top + heightPx - viewport).roundToInt())
        }
    }

    Column(modifier) {
        Text(
            text = stringResource(R.string.ui_dashboard_module_epg_guide),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = style.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        EpgGuideRailItem(
            text = epgDayLabel(dayStart),
            selected = false,
            bare = style.bare,
            leadingIcon = null,
            trailingIcon = Filled.ChevronRightRes,
            focusRequester = dateRequester,
            gridRequester = gridRequester,
            onFocused = onFocused,
            onSelect = onDateSelected,
        )
        Box(
            Modifier
                .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 7.dp)
                .fillMaxWidth()
                .height(1.dp)
                .background(
                    if (style.bare) LocalDynamicCinemaTokens.current.videoOverlay.track
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                ),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            catalog.sections.forEach { section ->
                key(section.key) {
                    EpgGuideRailItem(
                        text = section.title,
                        selected = section == selected,
                        bare = style.bare,
                        leadingIcon = if (section.isFavorites) Filled.FavoriteRes else null,
                        trailingIcon = null,
                        focusRequester = sectionRequesters.getOrElse(section.index) { dateRequester },
                        gridRequester = gridRequester,
                        onFocused = {
                            onFocused()
                            onSectionFocused(section)
                        },
                        onSelect = { onSectionSelected(section) },
                    )
                }
            }
        }
    }
}

/**
 * 侧栏项：40dp 胶囊。已选：大预览窗用 secondaryContainer 底；视频做背景不铺底，主色文字 + 尾部 ✓。
 * 聚焦反色（视频做背景时取视频浮层焦点）。按右直接进网格。
 */
@Composable
private fun EpgGuideRailItem(
    text: String,
    selected: Boolean,
    bare: Boolean,
    @DrawableRes leadingIcon: Int?,
    @DrawableRes trailingIcon: Int?,
    focusRequester: FocusRequester,
    gridRequester: FocusRequester,
    onFocused: () -> Unit,
    onSelect: () -> Unit,
) {
    val tokens = LocalDynamicCinemaTokens.current
    val focusColors = if (bare) tokens.videoOverlay.focus else tokens.focus
    var focused by remember { mutableStateOf(false) }
    val container = when {
        focused -> focusColors.container
        selected && !bare -> tokens.state.selected
        else -> Color.Transparent
    }
    val content = when {
        focused -> focusColors.content
        selected -> if (bare) tokens.videoOverlay.accent else tokens.state.onSelected
        else -> if (bare) tokens.videoOverlay.content else MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .focusRequester(focusRequester)
            .focusProperties { right = gridRequester }
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused()
            }
            .handleKeyEvents(onSelect = onSelect)
            .focusable()
            .background(container, tokens.shapes.pill)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (leadingIcon != null) {
            Icon(
                painter = painterResource(leadingIcon),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = content.copy(alpha = content.alpha * 0.8f),
            )
        }
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val trailing = trailingIcon ?: if (bare && selected) Filled.CheckRes else null
        if (trailing != null) {
            Icon(
                painter = painterResource(trailing),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = content,
            )
        }
    }
}

/** 横屏信息区：节目图（没有就收起）+ 频道名 / 标题 / 时间行 / 简介（放得下几行放几行） */
@Composable
private fun EpgGuideLandscapeInfo(
    modifier: Modifier,
    catalog: EpgGuideCatalog,
    grid: EpgGuideGridState,
    nav: EpgGuideNavigator,
    dayStart: Long,
    style: EpgGuideGridStyle,
) {
    val row = catalog.rows.getOrNull(grid.focusRow)
    val program = row?.let { nav.programAt(it.index, grid.focusStart) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val icon = program?.icon
        var iconFailed by remember(icon) { mutableStateOf(false) }
        if (icon != null && !iconFailed) {
            ProgrammeImage(
                url = icon,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(width = 144.dp, height = 81.dp),
                onError = { iconFailed = true },
            )
        }
        if (row != null) {
            EpgGuideInfoText(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                channel = row.channel,
                program = program,
                dayStart = dayStart,
                style = style,
            )
        }
    }
}

@Composable
private fun EpgGuideInfoText(
    modifier: Modifier,
    channel: Channel,
    program: EpgProgramme?,
    dayStart: Long,
    style: EpgGuideGridStyle,
) {
    val typography = MaterialTheme.typography
    val description = program?.description.orEmpty().trim()
    val descriptionStyle = typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp)
    Layout(
        modifier = modifier,
        content = {
            // 第一行只有频道名
            Text(
                text = channel.name,
                style = typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
                color = style.contentVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = program?.title ?: stringResource(R.string.ui_no_program),
                style = typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp,
                ),
                color = if (program == null) style.contentVariant else style.content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Box {
                if (program != null) {
                    EpgGuideMetaRow(
                        program = program,
                        dayStart = dayStart,
                        compact = false,
                        color = style.contentVariant,
                        trackColor = style.tick,
                        progressColor = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(description, style = descriptionStyle, color = style.contentVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(description, style = descriptionStyle, color = style.contentVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val (channelText, title, meta, descTwo, descOne) = placeables
        val gapSmall = 4.dp.roundToPx()
        val gap = 6.dp.roundToPx()
        val used = channelText.height + gapSmall + title.height + gap + meta.height
        val available = constraints.maxHeight
        val desc = when {
            description.isEmpty() -> null
            used + gap + descTwo.height <= available -> descTwo
            used + gap + descOne.height <= available -> descOne
            else -> null
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            var y = 0
            channelText.placeRelative(0, y)
            y += channelText.height + gapSmall
            title.placeRelative(0, y)
            y += title.height + gap
            meta.placeRelative(0, y)
            y += meta.height + gap
            desc?.placeRelative(0, y)
        }
    }
}

/** 日期弹层：✓ 已选，今天的项尾部标「今天」；左键 / 返回关闭；焦点不出弹层 */
@Composable
internal fun EpgGuideDatePopup(
    modifier: Modifier,
    dates: List<Long>,
    selectedDay: Long,
    focusRequester: FocusRequester,
    onSelect: (Long) -> Unit,
    onClose: () -> Unit,
    // 竖屏没有焦点：已选项用 secondaryContainer 底标出
    highlightSelected: Boolean = false,
) {
    val tokens = LocalDynamicCinemaTokens.current
    val shape = RoundedCornerShape(16.dp)
    val todayText = stringResource(R.string.ui_epg_item_today)
    val today = remember { startOfLocalDay(System.currentTimeMillis()) }
    Column(
        modifier = modifier
            .shadow(12.dp, shape)
            .background(tokens.state.card, shape)
            .padding(6.dp)
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup(),
    ) {
        dates.forEach { day ->
            key(day) {
                var focused by remember { mutableStateOf(false) }
                val selected = day == selectedDay
                // 打开时落焦在已选日期上：只有它挂外部 requester，其余各用自己的
                val ownRequester = remember { FocusRequester() }
                val container = when {
                    focused -> tokens.focus.container
                    highlightSelected && selected -> tokens.state.selected
                    else -> Color.Transparent
                }
                val content = when {
                    focused -> tokens.focus.content
                    highlightSelected && selected -> tokens.state.onSelected
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .focusRequester(if (selected) focusRequester else ownRequester)
                        .onFocusChanged { focused = it.isFocused }
                        .handleKeyEvents(onSelect = { onSelect(day) }, onLeft = onClose)
                        .focusable()
                        .background(container, RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(16.dp)) {
                        if (selected) {
                            Icon(
                                painter = painterResource(Filled.CheckRes),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = content,
                            )
                        }
                    }
                    Text(
                        text = "${EPG_DAY_LABEL_FMT.format(day)} ${EPG_DATE_LABEL_FMT.format(day)}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        color = content,
                        maxLines = 1,
                    )
                    if (day == today) {
                        Text(
                            text = todayText,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                            color = content.copy(alpha = content.alpha * 0.7f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
