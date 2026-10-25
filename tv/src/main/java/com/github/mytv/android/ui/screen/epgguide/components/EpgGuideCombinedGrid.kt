package com.github.mytv.android.ui.screen.epgguide.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.android.ui.utils.ProvideListScrolling
import com.github.mytv.android.ui.utils.rememberProgrammeClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ProgressBar
import com.github.mytv.android.ui.material.ProgressBarColors
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun EpgGuideCombinedGrid(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    selectedDateProvider: () -> Long = { System.currentTimeMillis() },
    availableDatesProvider: () -> List<Long> = { emptyList() },
    onDateSelected: (Long) -> Unit = {},
    favoriteChannelNamesProvider: () -> Set<String> = { emptySet() },
    // 焦点搜索只在同级里比较（searchChildren），日期条与频道行同为 LazyColumn 的
    // item，所以从频道行按左会先命中左上方的日期 chip，永远走不到分组侧栏。
    // 这两个 requester 把跨面板的去向显式连线，绕开几何比较。
    // 为 null 时保持 Default，落回默认搜索——避免指向未挂载的 requester 时
    // findFocusTarget 返回 false 造成该方向彻底走不动。
    sidebarFocusRequesterProvider: () -> FocusRequester? = { null },
    playButtonFocusRequesterProvider: () -> FocusRequester? = { null },
    initialChannelHash: Int? = null,
    initialPlaybackStartAt: Long? = null,
    onInitialChannelPositioned: () -> Unit = {},
    onInitialProgrammePositioned: () -> Unit = {},
    onChannelSelected: (Channel) -> Unit = {},
    onProgramFocused: (Channel, EpgProgramme?) -> Unit = { _, _ -> },
    onProgramSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    updateTopBarVisibility: (() -> Unit)? = null,
    workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    portraitLayout: Boolean = false,
    onChannelNameSelected: ((Channel) -> Unit)? = null,
    epgSourceFollowIptv: Boolean = false,
) {
    val childPadding = rememberChildPadding()
    val listState = rememberLazyListState()
    val scrollState = rememberScrollState()

    val channelGroupList = channelGroupListProvider()
    val channelList = remember(channelGroupList) { channelGroupList.channelList }
    val epgList = epgListProvider()
    val availableDates = availableDatesProvider()
    val selectedDate = selectedDateProvider()
    val favoriteChannelNames = favoriteChannelNamesProvider()
    val initialChannelIndex = remember(channelList, initialChannelHash) {
        channelList.indexOfFirst { it.hash == initialChannelHash }
    }
    val hasInitialPlaybackTarget = initialPlaybackStartAt != null && initialPlaybackStartAt > 0L

    LaunchedEffect(initialChannelHash, initialChannelIndex, availableDates.isNotEmpty()) {
        if (initialChannelHash != null && initialChannelIndex >= 0) {
            listState.scrollToItem(
                epgGridChannelItemIndex(initialChannelIndex, availableDates.isNotEmpty())
            )
            if (!hasInitialPlaybackTarget) onInitialChannelPositioned()
        }
    }

    val hourWidth = if (portraitLayout) 144.dp else 280.dp
    val startPadding = if (portraitLayout) 132.dp else 256.dp
    val rowHeight = if (portraitLayout) 70.dp else 62.dp
    val horizontalPadding = if (portraitLayout) 0.dp else 24.dp
    // 横屏保留原有几何；竖屏时间轴紧跟 132dp 频道格和 4dp 行间距。
    val timelineStartPadding = if (portraitLayout) startPadding + 4.dp else startPadding + 24.dp
    val showMetaThreshold = if (portraitLayout) 104.dp else 180.dp
    
    // Calculate day start and end
    val (dayStart, dayEnd) = remember(selectedDate) {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = selectedDate
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = calendar.timeInMillis
        val end = start + 24 * 60 * 60 * 1000L
        start to end
    }

    // Refreshes keep the published map until its replacement is ready. A different channel
    // directory or day starts pending, so its rows cannot consume a previous identity's EPG.
    var epgMatchMap by remember(channelList, dayStart, dayEnd) {
        mutableStateOf<Map<Channel, Epg?>?>(null)
    }
    LaunchedEffect(epgList, channelList, dayStart, dayEnd, epgSourceFollowIptv, workerDispatcher) {
        epgMatchMap = withContext(workerDispatcher) {
            channelList.associateWith { channel -> epgList.match(channel, epgSourceFollowIptv) }
        }
    }

    Column(
        modifier = modifier,
    ) {
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            val screenWidth = maxWidth

            // We need LocalDensity to calculate scroll offset in pixels
            val density = androidx.compose.ui.platform.LocalDensity.current

            // Pre-compute the target programme (exact startAt match) for the initial playback
            // target on the currently selected day. Null until channel + EPG + day-overlap line up.
            val initialPlaybackProgramme = remember(
                epgMatchMap,
                initialChannelHash,
                initialPlaybackStartAt,
                dayStart,
                dayEnd,
            ) {
                if (!hasInitialPlaybackTarget || initialChannelHash == null) null
                else {
                    epgMatchMap?.entries
                        ?.firstOrNull { (channel, _) -> channel.hash == initialChannelHash }
                        ?.value
                        ?.programmeList
                        ?.let { programs ->
                            findExactProgrammeForDay(
                                programs,
                                initialPlaybackStartAt,
                                dayStart,
                                dayEnd,
                            )
                        }
                }
            }

            // When an initial playback target is active, position its channel and timeline before
            // delayed EPG data can affect interaction. Positioning never requests or changes focus.
            LaunchedEffect(
                initialChannelHash,
                initialChannelIndex,
                initialPlaybackProgramme,
                screenWidth,
                dayStart,
                dayEnd,
                availableDates.isNotEmpty(),
            ) {
                if (!hasInitialPlaybackTarget) return@LaunchedEffect
                if (initialChannelHash == null || initialChannelIndex < 0) return@LaunchedEffect
                val targetProgram = initialPlaybackProgramme ?: return@LaunchedEffect
                if (screenWidth <= 0.dp) return@LaunchedEffect

                listState.scrollToItem(
                    epgGridChannelItemIndex(initialChannelIndex, availableDates.isNotEmpty())
                )

                val totalWidthPx = with(density) { 24 * hourWidth.toPx() }
                val viewportPx = with(density) { (screenWidth - timelineStartPadding).toPx() }
                val clippedStart = max(targetProgram.startAt, dayStart)
                val clippedEnd = kotlin.math.min(targetProgram.endAt, dayEnd)
                val centerProgress = ((clippedStart - dayStart).toFloat() +
                    (clippedEnd - dayStart).toFloat()) / 2f / (dayEnd - dayStart).toFloat()
                val centerX = totalWidthPx * centerProgress
                val targetScroll = (centerX - viewportPx / 2f).coerceAtLeast(0f)
                scrollState.scrollTo(targetScroll.toInt())
                onInitialProgrammePositioned()
            }

            // Clearing the initial positioning request does not restart this effect because it is
            // keyed only by date and width.
            LaunchedEffect(dayStart, screenWidth) {
                if (hasInitialPlaybackTarget) return@LaunchedEffect
                val now = System.currentTimeMillis()
                if (now in dayStart..dayEnd) {
                    val totalWidthPx = with(density) { (24 * hourWidth.toPx()) }
                    val progress = (now - dayStart).toFloat() / (dayEnd - dayStart)
                    val currentX = totalWidthPx * progress
                    val halfScreen = with(density) { (screenWidth - timelineStartPadding).toPx() / 2 }

                    val targetScroll = (currentX - halfScreen).coerceAtLeast(0f)
                    scrollState.scrollTo(targetScroll.toInt())
                }
            }

            ProvideListScrolling({ listState.isScrollInProgress || scrollState.isScrollInProgress }) {
            Column {
                // Time Header
                TimeHeader(
                    scrollState = scrollState,
                    dayStart = dayStart,
                    hourWidth = hourWidth,
                    startPadding = timelineStartPadding,
                    portraitLayout = portraitLayout,
                )

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        bottom = childPadding.bottom,
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (portraitLayout) 8.dp else 10.dp),
                ) {
                    // Date filter bar as first item in the LazyColumn
                    if (availableDates.isNotEmpty()) {
                        item(key = "date_filter") {
                            EpgDateFilterRow(
                                dates = availableDates,
                                selectedDate = selectedDate,
                                onDateSelected = onDateSelected,
                                sidebarFocusRequester = sidebarFocusRequesterProvider(),
                                playButtonFocusRequester = playButtonFocusRequesterProvider(),
                            )
                        }
                    }

                    itemsIndexed(
                        items = channelList,
                        key = { _, channel -> channel.hash },
                        contentType = { _, _ -> "channel" },
                    ) { channelIndex, channel ->
                        val matchedEpgs = epgMatchMap
                        // null means matching is pending; an empty list is a published no-match.
                        val programs = matchedEpgs?.let { it[channel]?.programmeList ?: emptyList() }
                        val isFavorite = remember(favoriteChannelNames, channel) {
                            favoriteChannelNames.contains(channel.name)
                        }

                        CombinedChannelRow(
                            modifier = Modifier
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused || focusState.hasFocus) {
                                        updateTopBarVisibility?.invoke()
                                    }
                                },
                            channel = channel,
                            programs = programs,
                            isFavorite = isFavorite,
                            dayStart = dayStart,
                            dayEnd = dayEnd,
                            hourWidth = hourWidth,
                            rowHeight = rowHeight,
                            scrollState = scrollState,
                            onChannelSelected = onChannelSelected,
                            onChannelNameSelected = onChannelNameSelected,
                            onProgramFocused = onProgramFocused,
                            onProgramSelected = onProgramSelected,
                            sidebarFocusRequester = sidebarFocusRequesterProvider(),
                            startPadding = startPadding,
                            timelineStartPadding = timelineStartPadding,
                            screenWidth = screenWidth,
                            workerDispatcher = workerDispatcher,
                            portraitLayout = portraitLayout,
                            showMetaThreshold = showMetaThreshold,
                        )
                    }
                }
            }

            }
            EpgNowIndicator(
                dayStart = dayStart,
                dayEnd = dayEnd,
                hourWidth = hourWidth,
                startPadding = timelineStartPadding,
                scrollState = scrollState,
                portraitLayout = portraitLayout,
            )
        }
    }
}

@Composable
private fun EpgNowIndicator(
    dayStart: Long,
    dayEnd: Long,
    hourWidth: Dp,
    startPadding: Dp,
    scrollState: androidx.compose.foundation.ScrollState,
    portraitLayout: Boolean = false,
) {
    val now by rememberProgrammeClock(dayStart, dayEnd)
    if (now !in dayStart..dayEnd) return
    val progress = (now - dayStart).toFloat() / (dayEnd - dayStart)
    val indicatorColor = MaterialTheme.colorScheme.error
    Canvas(Modifier.fillMaxHeight().fillMaxWidth()) {
        val startOffset = startPadding.toPx()
        val x = startOffset + 24 * hourWidth.toPx() * progress - scrollState.value
        val top = if (portraitLayout) 42.dp.toPx() else 0f
        if (x >= startOffset && x <= size.width) {
            drawLine(indicatorColor.copy(alpha = 0.3f), Offset(x, top), Offset(x, size.height), 3.dp.toPx())
            drawLine(indicatorColor, Offset(x, top), Offset(x, size.height), 1.dp.toPx())
        }
    }
    Text(
        text = EPG_TIME_FMT.format(now),
        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.onError,
        maxLines = 1,
        modifier = Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(placeable.width, placeable.height) {
                val startOffset = startPadding.toPx()
                val x = startOffset + 24 * hourWidth.toPx() * progress - scrollState.value
                if (x >= startOffset && x <= constraints.maxWidth) {
                    val y = if (portraitLayout) 22.dp.toPx().roundToInt() else 0
                    placeable.place((x - placeable.width / 2f).roundToInt(), y)
                }
            }
        }.background(indicatorColor, LocalDynamicCinemaTokens.current.shapes.tag)
            .padding(horizontal = 8.dp, vertical = if (portraitLayout) 2.dp else 3.dp),
    )
}

@Composable
private fun TimeHeader(
    scrollState: androidx.compose.foundation.ScrollState,
    dayStart: Long,
    hourWidth: Dp,
    startPadding: Dp,
    portraitLayout: Boolean = false,
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Row(
        modifier = if (portraitLayout) {
            Modifier.fillMaxWidth().height(42.dp)
        } else {
            Modifier.fillMaxWidth().padding(bottom = 12.dp)
        },
    ) {
        Box(modifier = Modifier.width(startPadding))

        Row(
            modifier = Modifier.horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(if (portraitLayout) 0.dp else 8.dp),
        ) {
            (0..23).forEach { hour ->
                val time = dayStart + hour * 3600000L
                Column(
                    modifier = Modifier.width(hourWidth),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = timeFormat.format(time),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(50),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun CombinedChannelRow(
    modifier: Modifier = Modifier,
    channel: Channel,
    programs: List<EpgProgramme>?,
    isFavorite: Boolean = false,
    dayStart: Long,
    dayEnd: Long,
    hourWidth: Dp,
    rowHeight: Dp,
    scrollState: androidx.compose.foundation.ScrollState,
    onChannelSelected: (Channel) -> Unit = {},
    onChannelNameSelected: ((Channel) -> Unit)? = null,
    onProgramFocused: (Channel, EpgProgramme?) -> Unit = { _, _ -> },
    onProgramSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    sidebarFocusRequester: FocusRequester? = null,
    startPadding: Dp,
    timelineStartPadding: Dp,
    screenWidth: Dp,
    workerDispatcher: CoroutineDispatcher,
    portraitLayout: Boolean = false,
    showMetaThreshold: Dp = 180.dp,
) {
    // 横屏焦点跟随滚动：横屏行禁用手势横滚，焦点移动不会自动带动滚动。
    // 需要把聚焦块完整滚进视口——否则跨过右边界的下一个块不可聚焦，右移会卡死。
    // 块的 x 位置由它在当天的起止时间线性决定。
    val rowScrollScope = rememberCoroutineScope()
    val rowDensity = androidx.compose.ui.platform.LocalDensity.current
    val onProgramBlockFocused: (Long, Long) -> Unit = { blockStart, blockEnd ->
        rowScrollScope.launch {
            val dayDuration = (dayEnd - dayStart).toFloat()
            if (dayDuration > 0f) {
                val totalWidthPx = with(rowDensity) { 24 * hourWidth.toPx() }
                val viewportPx = with(rowDensity) { (screenWidth - timelineStartPadding).toPx() }
                val margin = with(rowDensity) { 24.dp.toPx() }
                val startPx = totalWidthPx * ((blockStart - dayStart).toFloat() / dayDuration)
                val endPx = totalWidthPx * ((blockEnd - dayStart).toFloat() / dayDuration)
                val current = scrollState.value.toFloat()
                // 只在块超出视口时滚动，避免同一屏内左右移动画面反复抖动。
                val target = when {
                    startPx < current + margin -> startPx - margin
                    endPx > current + viewportPx - margin -> endPx - viewportPx + margin
                    else -> null
                }
                target?.let {
                    scrollState.animateScrollTo(
                        it.coerceIn(0f, scrollState.maxValue.toFloat()).toInt()
                    )
                }
            }
        }
    }

    // Keep the same keyed ProgramBlock nodes while refreshed programs are prepared.
    // Only an identity/geometry change invalidates the last published layout immediately.
    var rowLayout by remember(channel, dayStart, dayEnd, hourWidth, rowDensity.density) {
        mutableStateOf<EpgGridLayout?>(null)
    }
    LaunchedEffect(channel, programs, dayStart, dayEnd, hourWidth, rowDensity.density, workerDispatcher) {
        if (programs == null) return@LaunchedEffect
        rowLayout = withContext(workerDispatcher) {
            EpgGridLayout(buildEpgGridItems(programs, dayStart, dayEnd), hourWidth.value, rowDensity.density)
        }
    }

    val nameFocus = remember(channel) { ChannelNameFocusState() }
    val publishNameProgram = {
        nameFocus.programs = programs
        val now = System.currentTimeMillis()
        val currentProgram = programs?.firstOrNull { it.startAt <= now && it.endAt >= now }
            ?: programs?.firstOrNull { it.startAt > now }
        onProgramFocused(channel, currentProgram)
    }
    SideEffect {
        if (nameFocus.programs !== programs) {
            if (nameFocus.isFocused) publishNameProgram()
            else nameFocus.programs = programs
        }
    }

    Row(
        modifier = modifier.height(rowHeight),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ChannelNameBlock(
            modifier = Modifier
                .width(startPadding)
                .height(rowHeight)
                // 频道名是每行最左的可聚焦元素，按左应当离开网格进入分组侧栏。
                // 默认几何搜索会先在 LazyColumn 同级里找到左上方的日期 chip，
                // 导致焦点永远出不去，这里显式指定去向。
                .focusProperties { sidebarFocusRequester?.let { left = it } }
                .onFocusChanged { focusState ->
                    if (focusState.isFocused) android.util.Log.e("EPG_FOCUS", "ChannelNameBlock: ${channel.name}")
                    nameFocus.isFocused = focusState.isFocused || focusState.hasFocus
                    if (nameFocus.isFocused) publishNameProgram()
                }
                .handleKeyEvents(onSelect = {
                    if (onChannelNameSelected == null) publishNameProgram()
                    else onChannelNameSelected(channel)
                }),
            channel = channel,
            isFavorite = isFavorite,
            logoWidth = if (portraitLayout) 40.dp else 56.dp,
            compact = portraitLayout,
        )

        val preparedLayout = rowLayout
        if (preparedLayout == null) {
            Spacer(modifier = Modifier.weight(1f).height(rowHeight))
        } else if (!preparedLayout.hasPrograms) {
            // Show "No EPG" only after preparation confirms that the selected day is empty.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(rowHeight)
                    .padding(start = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = stringResource(R.string.ui_no_program),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Row(
                modifier = Modifier.horizontalScroll(scrollState, enabled = portraitLayout)
            ) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val screenWidthPx = with(density) { screenWidth.toPx() }
            // 行内可视宽度（扣掉频道名列与左右 padding）。落在严格可视区之外的节目块
            // 虽然仍在 ±2500px 预热区里被组合，但已被 horizontalScroll 裁剪，必须标记
            // 为不可聚焦——否则焦点搜索会跳到这些看不见的块上，出现"焦点消失"。
            val rowViewportPx = with(density) { (screenWidth - timelineStartPadding).toPx() }

            val visibleRange by remember(preparedLayout, scrollState, screenWidthPx, rowViewportPx) {
                androidx.compose.runtime.derivedStateOf {
                    preparedLayout.range(scrollState.value.toFloat(), screenWidthPx, rowViewportPx)
                }
            }
            val prefixDp = preparedLayout.prefixDp(visibleRange.first)
            val suffixDp = preparedLayout.suffixDp(visibleRange.endExclusive)

            if (prefixDp > 0f) {
                Spacer(modifier = Modifier.width(prefixDp.dp).height(rowHeight))
            }

            for (blockIndex in visibleRange.first until visibleRange.endExclusive) {
                val block = preparedLayout.blocks[blockIndex]
                val isWithinViewport = blockIndex >= visibleRange.focusFirst && blockIndex < visibleRange.focusEndExclusive
                val widthDp = preparedLayout.widthDp(blockIndex)

                androidx.compose.runtime.key(block.start) {
                    when (block) {
                        is EpgGridItem.Program -> {
                            ProgramBlock(
                                modifier = Modifier
                                    .width(widthDp.dp)
                                    .height(rowHeight)
                                    .padding(end = 2.dp)
                                    .onFocusChanged { focusState ->
                                        if (focusState.isFocused) android.util.Log.e("EPG_FOCUS", "ProgramBlock: ${block.program.title}")
                                        if (focusState.isFocused || focusState.hasFocus) {
                                            onProgramFocused(channel, block.program)
                                            // 横屏行禁用手势横滚，焦点移动不会自动带动滚动。
                                            // 手动把聚焦块滚进视口，否则再往右会走到被裁剪的位置。
                                            onProgramBlockFocused(block.start, block.end)
                                        }
                                    },
                                program = block.program,
                                // Surface 的 modifier 里 padding(end = 2.dp) 在块内部生效，
                                // 内容宽度 = 块宽 - 2dp。
                                contentWidth = widthDp.dp - 2.dp,
                                // 裁剪区外的块不可聚焦，否则焦点会走进看不见的位置。
                                isFocusable = isWithinViewport,
                                onSelect = { onProgramSelected(channel, block.program) },
                                showMetaThreshold = showMetaThreshold,
                                portraitLayout = portraitLayout,
                            )
                        }
                        is EpgGridItem.Gap -> {
                            Box(modifier = Modifier.width(widthDp.dp).height(rowHeight))
                        }
                    }
                }
            }

            if (suffixDp > 0f) {
                Spacer(modifier = Modifier.width(suffixDp.dp).height(rowHeight))
            }
            }
        }
    }
}

// Focus events update this holder immediately; only published program changes need an effect.
private class ChannelNameFocusState {
    var isFocused = false
    var programs: List<EpgProgramme>? = null
}

/**
 * Finds the exact programme whose [EpgProgramme.startAt] equals [targetStartAt] and whose
 * range overlaps the selected day window `[dayStart, dayEnd)`. Returns null when no exact
 * match exists — callers must NOT fall back to current/next programme.
 */
internal fun findExactProgrammeForDay(
    programs: List<EpgProgramme>,
    targetStartAt: Long?,
    dayStart: Long,
    dayEnd: Long,
): EpgProgramme? {
    if (targetStartAt == null || targetStartAt <= 0L) return null
    return programs.firstOrNull { program ->
        program.startAt == targetStartAt && program.endAt > dayStart && program.startAt < dayEnd
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EpgDateFilterRow(
    dates: List<Long>,
    selectedDate: Long,
    onDateSelected: (Long) -> Unit,
    sidebarFocusRequester: FocusRequester? = null,
    playButtonFocusRequester: FocusRequester? = null,
) {
    Row(
        // 日期条在 LazyColumn 顶部：向上默认会撞到 hero 里几何最近的元素而不是
        // 「立即播放」；向左会留在本行内。两个方向都显式连线到目标面板。
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties {
                playButtonFocusRequester?.let { up = it }
                sidebarFocusRequester?.let { left = it }
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        dates.forEach { date ->
            EpgDateChip(
                date = date,
                selectedDate = selectedDate,
                onDateSelected = onDateSelected,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun EpgDateChip(
    date: Long,
    selectedDate: Long,
    onDateSelected: (Long) -> Unit,
    compact: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    // 之前每个日期 item 都创建 3 个 Calendar + 2 个 SimpleDateFormat（5 对象/item），
    // 日期较多时是 LazyRow 测量阶段的内存抖动来源。
    // 复用单个 Calendar trim 到日起始后直接比较 Long；格式化器用 file-level 单例。
    val isSelected = remember(date, selectedDate) {
        val cal = Calendar.getInstance()
        cal.timeInMillis = selectedDate
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val selStart = cal.timeInMillis
        date == selStart
    }
    val dayLabel = remember(date) { EPG_DAY_LABEL_FMT.format(date) }
    val dateLabel = remember(date) { EPG_DATE_LABEL_FMT.format(date) }

    // 筛选 Chip 规格：静止 card 72% < 已选 secondaryContainer + ✓ < 聚焦反色；形状固定 8dp，不缩放、不描边
    Surface(
        modifier = Modifier.onFocusChanged { if (it.isFocused) android.util.Log.e("EPG_FOCUS", "DateChip") },
        onSelect = { onDateSelected(date) },
        isFocusable = true,
        color = if (isSelected) dynamicCinema.state.selected else dynamicCinema.pageCard,
        contentColor = if (isSelected) dynamicCinema.state.onSelected else MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = dynamicCinema.shapes.chip,
    ) {
        Column(
            modifier = Modifier
                .width(if (compact) 64.dp else 80.dp)
                .padding(
                    horizontal = if (compact) 4.dp else 8.dp,
                    vertical = if (compact) 6.dp else 8.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = dayLabel,
                style = MaterialTheme.typography.labelSmall,
                color = LocalContentColor.current.copy(alpha = 0.74f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (isSelected) {
                    androidx.compose.material3.Icon(
                        imageVector = Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(if (compact) 12.dp else 14.dp),
                    )
                }
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ChannelNameBlock(
    modifier: Modifier = Modifier,
    channel: Channel,
    isFavorite: Boolean = false,
    logoWidth: Dp = 56.dp,
    compact: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current

    // 台标加载时机照旧：行出现 1s 后才开始请求（快速翻动时划过的行不发请求），之前底板上只显示频道号。
    // ChannelLogo 在 LocalListScrolling 返回 true 期间不加载，这里借它按行给出这 1s 延迟。
    var logoDelayPassed by remember(channel) { mutableStateOf(false) }
    LaunchedEffect(channel) {
        delay(1000)
        logoDelayPassed = true
    }
    val logoPendingProvider = remember(channel) { { !logoDelayPassed } }

    Surface(
        modifier = modifier,
        isFocusable = true,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = dynamicCinema.shapes.item,
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = if (compact) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
        ) {
            ProvideListScrolling(logoPendingProvider) {
                ChannelLogo(
                    channelProvider = { channel },
                    modifier = Modifier.width(logoWidth),
                    cornerRadius = if (compact) 5.dp else 8.dp,
                    numberStyle = if (compact) MaterialTheme.typography.labelMedium
                    else MaterialTheme.typography.labelLarge,
                )
            }

            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isFavorite) {
                    androidx.compose.material3.Icon(
                        imageVector = Filled.Favorite,
                        contentDescription = null,
                        modifier = Modifier.size(if (compact) 10.dp else 12.dp),
                        tint = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Text(
                    text = channel.name,
                    style = if (compact) MaterialTheme.typography.labelSmall
                    else MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProgramBlock(
    modifier: Modifier = Modifier,
    program: EpgProgramme?,
    contentWidth: Dp,
    isFocusable: Boolean = true,
    onSelect: () -> Unit = {},
    showMetaThreshold: Dp = 180.dp,
    portraitLayout: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val now by rememberProgrammeClock(program?.startAt, program?.endAt)
    val isLive = program != null && now >= program.startAt && now < program.endAt
    val isPast = program != null && program.endAt <= now
    val card = dynamicCinema.state.card
    // 直接由已知块宽判断，替代每个节目块一个 BoxWithConstraints 子组合。
    val showMeta = contentWidth >= showMetaThreshold

    Surface(
        // Surface(onSelect=…) 内部走 combinedClickable，它无条件 delegate 一个
        // FocusableNode（Focusability.SystemDefined）。此时 isFocusable=false 只是
        // 不再额外叠加 focusable()，并不能真正禁用聚焦——被 horizontalScroll 裁剪掉的
        // 节目块仍会被焦点搜索命中，表现为"焦点消失"。必须用 focusProperties 显式关闭。
        modifier = modifier.focusProperties { canFocus = isFocusable },
        onSelect = onSelect,
        isFocusable = isFocusable,
        color = when {
            isLive -> dynamicCinema.state.selected
            isPast -> card.copy(alpha = 0.4f)
            else -> card.copy(alpha = 0.8f)
        },
        contentColor = when {
            isLive -> dynamicCinema.state.onSelected
            isPast -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurface
        },
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = dynamicCinema.shapes.chip,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .padding(
                        horizontal = when {
                            portraitLayout -> 9.dp
                            showMeta -> 12.dp
                            else -> 8.dp
                        },
                    )
                    .padding(
                        top = if (portraitLayout) 7.dp else 8.dp,
                        bottom = when {
                            !portraitLayout -> 8.dp
                            isLive -> 12.dp
                            else -> 9.dp
                        },
                    ),
                verticalArrangement = Arrangement.spacedBy(if (portraitLayout) 3.dp else 4.dp),
            ) {
                if (showMeta && program != null) {
                    Text(
                        text = "${EPG_TIME_FMT.format(program.startAt)}–${EPG_TIME_FMT.format(program.endAt)}",
                        style = (if (portraitLayout) MaterialTheme.typography.labelSmall
                        else MaterialTheme.typography.labelMedium).copy(fontFeatureSettings = "tnum"),
                        // 跟随 Surface 当前内容色（静息/聚焦自动切换）
                        color = LocalContentColor.current.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = program?.title ?: stringResource(R.string.ui_no_program),
                    style = if (portraitLayout) MaterialTheme.typography.labelMediumEmphasized
                    else MaterialTheme.typography.titleSmall,
                    maxLines = if (showMeta) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (!portraitLayout && isLive && program != null) {
                    ProgressBar(
                        progress = program.progress(now),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        colors = ProgressBarColors(
                            barColor = LocalContentColor.current.copy(alpha = 0.24f),
                            progressColor = LocalContentColor.current,
                        ),
                    )
                }
            }

            if (portraitLayout && isLive && program != null) {
                ProgressBar(
                    progress = program.progress(now),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 9.dp)
                        .padding(bottom = 5.dp)
                        .fillMaxWidth()
                        .height(3.dp),
                    colors = ProgressBarColors(
                        barColor = LocalContentColor.current.copy(alpha = 0.24f),
                        progressColor = LocalContentColor.current,
                    ),
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun EpgGuideCombinedGridPreview() {
    MyTvTheme {
        AppScreen {
            EpgGuideCombinedGrid(
                channelGroupListProvider = { ChannelGroupList.EXAMPLE },
                epgListProvider = { EpgList.example(ChannelGroupList.EXAMPLE.channelList) },
            )
        }
    }
}

// SimpleDateFormat 提到文件级单例：每个 EpgDateChip 重复 new 实例代价高（含 Locale 查询、Pattern 解析）。
// Compose 在主线程运行，主线程上的 SimpleDateFormat 是安全的；Locale 取应用启动时的设置。
private val EPG_DAY_LABEL_FMT = SimpleDateFormat("EEE", Locale.getDefault())
private val EPG_DATE_LABEL_FMT = SimpleDateFormat("MM/dd", Locale.getDefault())
private val EPG_TIME_FMT = SimpleDateFormat("HH:mm", Locale.getDefault())
