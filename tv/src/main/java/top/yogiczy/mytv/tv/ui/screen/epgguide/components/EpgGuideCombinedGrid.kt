package top.yogiczy.mytv.tv.ui.screen.epgguide.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import coil3.compose.AsyncImage
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.isLive
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme.Companion.progress
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.ProgressBar
import top.yogiczy.mytv.tv.ui.material.ProgressBarColors
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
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
    initialFocusedChannelHash: Int? = null,
    initialPlaybackStartAt: Long? = null,
    onInitialChannelFocused: () -> Unit = {},
    onInitialProgrammeFocused: () -> Unit = {},
    onChannelSelected: (Channel) -> Unit = {},
    onProgramFocused: (Channel, EpgProgramme?) -> Unit = { _, _ -> },
    onProgramSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    updateTopBarVisibility: (() -> Unit)? = null,
) {
    val childPadding = rememberChildPadding()
    val listState = rememberLazyListState()
    val scrollState = rememberScrollState()

    val channelGroupList = channelGroupListProvider()
    val channelList = channelGroupList.channelList
    val epgList = epgListProvider()
    val availableDates = availableDatesProvider()
    val selectedDate = selectedDateProvider()
    val favoriteChannelNames = favoriteChannelNamesProvider()
    val initialFocusedChannelIndex = remember(channelList, initialFocusedChannelHash) {
        channelList.indexOfFirst { it.hash == initialFocusedChannelHash }
    }
    val hasInitialPlaybackTarget = initialPlaybackStartAt != null && initialPlaybackStartAt > 0L

    LaunchedEffect(initialFocusedChannelHash, initialFocusedChannelIndex, availableDates.isNotEmpty()) {
        if (initialFocusedChannelHash != null && initialFocusedChannelIndex >= 0) {
            val dateFilterOffset = if (availableDates.isNotEmpty()) 1 else 0
            listState.scrollToItem(initialFocusedChannelIndex + dateFilterOffset)
        }
    }

    // Pre-compute EPG match map to avoid per-item matching during recomposition
    val epgMatchMap = remember(epgList, channelList) {
        channelList.associateWith { channel -> epgList.match(channel) }
    }

    val hourWidth = 280.dp
    val startPadding = 256.dp
    val rowHeight = 62.dp
    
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
                initialFocusedChannelHash,
                initialPlaybackStartAt,
                dayStart,
                dayEnd,
            ) {
                if (!hasInitialPlaybackTarget || initialFocusedChannelHash == null) null
                else {
                    epgMatchMap.entries
                        .firstOrNull { (channel, _) -> channel.hash == initialFocusedChannelHash }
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

            // When an initial playback target is active, scroll vertically + horizontally to bring
            // the clipped target programme into the viewport so virtualization composes its block.
            // EPG arrives asynchronously, so this waits for the exact programme to exist.
            LaunchedEffect(
                initialFocusedChannelHash,
                initialFocusedChannelIndex,
                initialPlaybackProgramme,
                screenWidth,
                dayStart,
                dayEnd,
                availableDates.isNotEmpty(),
            ) {
                if (!hasInitialPlaybackTarget) return@LaunchedEffect
                if (initialFocusedChannelHash == null || initialFocusedChannelIndex < 0) return@LaunchedEffect
                val targetProgram = initialPlaybackProgramme ?: return@LaunchedEffect
                if (screenWidth <= 0.dp) return@LaunchedEffect

                val dateFilterOffset = if (availableDates.isNotEmpty()) 1 else 0
                listState.scrollToItem(initialFocusedChannelIndex + dateFilterOffset)

                val totalWidthPx = with(density) { 24 * hourWidth.toPx() }
                val viewportPx = with(density) { (screenWidth - startPadding - 24.dp).toPx() }
                val clippedStart = max(targetProgram.startAt, dayStart)
                val clippedEnd = kotlin.math.min(targetProgram.endAt, dayEnd)
                val centerProgress = ((clippedStart - dayStart).toFloat() +
                    (clippedEnd - dayStart).toFloat()) / 2f / (dayEnd - dayStart).toFloat()
                val centerX = totalWidthPx * centerProgress
                val targetScroll = (centerX - viewportPx / 2f).coerceAtLeast(0f)
                scrollState.scrollTo(targetScroll.toInt())
            }

            // The replay target is consumed only after the exact programme receives focus. Since
            // this effect is keyed only by date and width, clearing that target does not restart it.
            LaunchedEffect(dayStart, screenWidth) {
                if (hasInitialPlaybackTarget) return@LaunchedEffect
                val now = System.currentTimeMillis()
                if (now in dayStart..dayEnd) {
                    val totalWidthPx = with(density) { (24 * hourWidth.toPx()) }
                    val progress = (now - dayStart).toFloat() / (dayEnd - dayStart)
                    val currentX = totalWidthPx * progress
                    val halfScreen = with(density) { (screenWidth - startPadding - 24.dp).toPx() / 2 }

                    val targetScroll = (currentX - halfScreen).coerceAtLeast(0f)
                    scrollState.scrollTo(targetScroll.toInt())
                }
            }

            Column {
                // Time Header
                TimeHeader(
                    scrollState = scrollState,
                    dayStart = dayStart,
                    hourWidth = hourWidth,
                    startPadding = startPadding + 24.dp, // Channel name width + screen padding
                )

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 24.dp,
                        end = 24.dp,
                        bottom = childPadding.bottom,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Date filter bar as first item in the LazyColumn
                    if (availableDates.isNotEmpty()) {
                        item(key = "date_filter") {
                            EpgDateFilterRow(
                                dates = availableDates,
                                selectedDate = selectedDate,
                                onDateSelected = onDateSelected,
                            )
                        }
                    }

                    itemsIndexed(
                        items = channelList,
                        key = { _, channel -> channel.hash },
                        contentType = { _, _ -> "channel" },
                    ) { _, channel ->
                        val channelEpg = epgMatchMap[channel]
                        val groupName = remember(channelGroupList, channel) {
                            channelGroupList.channelGroup(channel).name
                        }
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
                            programs = channelEpg?.programmeList ?: emptyList(),
                            groupName = groupName,
                            isFavorite = isFavorite,
                            requestInitialFocus = channel.hash == initialFocusedChannelHash,
                            initialPlaybackStartAt = initialPlaybackStartAt,
                            isInitialPlaybackChannel = channel.hash == initialFocusedChannelHash &&
                                hasInitialPlaybackTarget,
                            onInitialChannelFocused = onInitialChannelFocused,
                            onInitialProgrammeFocused = onInitialProgrammeFocused,
                            dayStart = dayStart,
                            dayEnd = dayEnd,
                            hourWidth = hourWidth,
                            rowHeight = rowHeight,
                            scrollState = scrollState,
                            onChannelSelected = onChannelSelected,
                            onProgramFocused = onProgramFocused,
                            onProgramSelected = onProgramSelected,
                            startPadding = startPadding,
                            screenWidth = screenWidth,
                        )
                    }
                }
            }

            // Red Line Indicator
            val now = System.currentTimeMillis()
            if (now in dayStart..dayEnd) {
                val progress = (now - dayStart).toFloat() / (dayEnd - dayStart)
                
                val indicatorColor = MaterialTheme.colorScheme.error
                Canvas(modifier = Modifier.fillMaxHeight().fillMaxWidth()) {
                    val totalWidth = 24 * hourWidth.toPx()
                    val startOffset = (startPadding + 24.dp).toPx()
                    val x = startOffset + (totalWidth * progress) - scrollState.value
                    
                    if (x >= startOffset && x <= size.width) {
                        drawLine(
                            color = indicatorColor.copy(alpha = 0.3f),
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 3.dp.toPx()
                        )
                        drawLine(
                            color = indicatorColor,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeHeader(
    scrollState: androidx.compose.foundation.ScrollState,
    dayStart: Long,
    hourWidth: Dp,
    startPadding: Dp,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val now = System.currentTimeMillis()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        Box(modifier = Modifier.width(startPadding))

        Row(
            modifier = Modifier.horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            (0..23).forEach { hour ->
                val time = dayStart + hour * 3600000L
                val isCurrentHour = now >= time && now < time + 3600000L
                Column(
                    modifier = Modifier.width(hourWidth),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isCurrentHour) {
                        // Current hour uses focus container role + border + dot + Bold type = multi-channel affordance
                        Surface(
                            isFocusable = false,
                            color = dynamicCinema.focus.container,
                            contentColor = dynamicCinema.focus.content,
                            border = BorderStroke(
                                width = 1.dp,
                                color = dynamicCinema.focus.border.copy(alpha = 0.28f),
                            ),
                            shape = RoundedCornerShape(18.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(
                                            color = dynamicCinema.focus.border,
                                            shape = RoundedCornerShape(50),
                                        ),
                                )
                                Text(
                                    text = timeFormat.format(time),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = timeFormat.format(time),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isCurrentHour) 2.dp else 1.dp)
                            .background(
                                color = if (isCurrentHour) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                },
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
    programs: List<EpgProgramme>,
    groupName: String = "",
    isFavorite: Boolean = false,
    requestInitialFocus: Boolean = false,
    initialPlaybackStartAt: Long? = null,
    isInitialPlaybackChannel: Boolean = false,
    onInitialChannelFocused: () -> Unit = {},
    onInitialProgrammeFocused: () -> Unit = {},
    dayStart: Long,
    dayEnd: Long,
    hourWidth: Dp,
    rowHeight: Dp,
    scrollState: androidx.compose.foundation.ScrollState,
    onChannelSelected: (Channel) -> Unit = {},
    onProgramFocused: (Channel, EpgProgramme?) -> Unit = { _, _ -> },
    onProgramSelected: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    startPadding: Dp,
    screenWidth: Dp,
) {
    // Initial channel-name focus applies only when there is no exact programme target.
    val requestChannelNameInitialFocus = requestInitialFocus &&
        (initialPlaybackStartAt == null || initialPlaybackStartAt <= 0L)
    val targetProgrammeForThisRow = if (isInitialPlaybackChannel) {
        findExactProgrammeForDay(programs, initialPlaybackStartAt, dayStart, dayEnd)
    } else null

    // 焦点跟随滚动：行用 horizontalScroll(enabled=false)，焦点移动不会自动带动滚动。
    // 需要把聚焦块完整滚进视口——否则跨过右边界的下一个块不可聚焦，右移会卡死。
    // 块的 x 位置由它在当天的起止时间线性决定。
    val rowScrollScope = rememberCoroutineScope()
    val rowDensity = androidx.compose.ui.platform.LocalDensity.current
    val onProgramBlockFocused: (Long, Long) -> Unit = { blockStart, blockEnd ->
        rowScrollScope.launch {
            val dayDuration = (dayEnd - dayStart).toFloat()
            if (dayDuration > 0f) {
                val totalWidthPx = with(rowDensity) { 24 * hourWidth.toPx() }
                val viewportPx = with(rowDensity) { (screenWidth - startPadding - 24.dp).toPx() }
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

    // Generate UI blocks
    val uiBlocks = remember(programs, dayStart, dayEnd) {
        val blocks = mutableListOf<EpgGridItem>()
        var currentTime = dayStart
        
        val sortedPrograms = programs.filter { it.endAt > dayStart && it.startAt < dayEnd }
            .sortedBy { it.startAt }

        sortedPrograms.forEach { program ->
            // Gap before program
            if (program.startAt > currentTime) {
                blocks.add(EpgGridItem.Gap(currentTime, program.startAt))
            }
            
            // Program
            val start = max(program.startAt, dayStart)
            val end = kotlin.math.min(program.endAt, dayEnd)
            if (end > start) {
                blocks.add(EpgGridItem.Program(program, start, end))
            }
            currentTime = end
        }
        
        // Gap after last program
        if (currentTime < dayEnd) {
            blocks.add(EpgGridItem.Gap(currentTime, dayEnd))
        }
        blocks
    }

    Row(
        modifier = modifier.height(rowHeight),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val now = System.currentTimeMillis()
        ChannelNameBlock(
            modifier = Modifier
                .width(startPadding)
                .height(rowHeight)
                .then(
                    if (requestChannelNameInitialFocus) Modifier.focusOnLaunched(channel.hash) else Modifier
                )
                .onFocusChanged { focusState ->
                    if (focusState.isFocused || focusState.hasFocus) {
                        if (requestChannelNameInitialFocus) onInitialChannelFocused()
                        val currentProgram = programs.firstOrNull { it.startAt <= now && it.endAt >= now }
                            ?: programs.firstOrNull { it.startAt > now }
                        onProgramFocused(channel, currentProgram)
                    }
                }
                .handleKeyEvents(onSelect = {
                    val currentProgram = programs.firstOrNull { it.startAt <= now && it.endAt >= now }
                        ?: programs.firstOrNull { it.startAt > now }
                    onProgramFocused(channel, currentProgram)
                }),
            channel = channel,
            groupName = groupName,
            isFavorite = isFavorite,
        )

        val hasPrograms = programs.any { it.endAt > dayStart && it.startAt < dayEnd }
        
        if (!hasPrograms) {
            // Show "No EPG" when no programs available
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(rowHeight)
                    .padding(start = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = stringResource(R.string.ui_no_program),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
            }
        } else {
            Row(
                modifier = Modifier.horizontalScroll(scrollState, enabled = false)
            ) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val densityValue = density.density
            val screenWidthPx = with(density) { screenWidth.toPx() }
            // 行内可视宽度（扣掉频道名列）。超出这个范围的节目块虽然仍被组合（±2500px 预热区），
            // 但已被 horizontalScroll 裁剪掉，不能参与焦点搜索。
            val rowViewportPx = with(density) { (screenWidth - startPadding - 24.dp).toPx() }

            val virtualizedRowData by androidx.compose.runtime.remember(uiBlocks, screenWidthPx, rowViewportPx, hourWidth, densityValue) {
                androidx.compose.runtime.derivedStateOf {
                    val viewStart = scrollState.value - 2500f
                    val viewEnd = scrollState.value + screenWidthPx + 2500f
                    // 严格可视区间：决定节目块是否可获得焦点。
                    val focusStart = scrollState.value.toFloat()
                    val focusEnd = focusStart + rowViewportPx

                    var currentXPx = 0f
                    var skippedPrefixDuration = 0L
                    var skippedSuffixDuration = 0L
                    val visibleList = mutableListOf<Pair<EpgGridItem, Boolean>>()

                    for (block in uiBlocks) {
                        val durationMillis = block.end - block.start
                        val widthDp = (durationMillis.toFloat() / 3600000f) * hourWidth.value
                        val widthPx = widthDp * densityValue

                        val itemStartPx = currentXPx
                        val itemEndPx = currentXPx + widthPx

                        if (itemEndPx < viewStart) {
                            skippedPrefixDuration += durationMillis
                        } else if (itemStartPx > viewEnd) {
                            skippedSuffixDuration += durationMillis
                        } else {
                            visibleList.add(
                                block to (itemEndPx > focusStart && itemStartPx < focusEnd)
                            )
                        }

                        currentXPx += widthPx
                    }
                    
                    val prefixDp = (skippedPrefixDuration.toFloat() / 3600000f) * hourWidth.value
                    val suffixDp = (skippedSuffixDuration.toFloat() / 3600000f) * hourWidth.value
                    
                    Triple(prefixDp, visibleList, suffixDp)
                }
            }

            val (prefixDp, visibleBlocks, suffixDp) = virtualizedRowData

            if (prefixDp > 0f) {
                Spacer(modifier = Modifier.width(prefixDp.dp).height(rowHeight))
            }

            visibleBlocks.forEach { (block, isWithinViewport) ->
                val durationMillis = block.end - block.start
                val widthDp = (durationMillis.toFloat() / 3600000f) * hourWidth.value

                androidx.compose.runtime.key(block.start) {
                    when (block) {
                        is EpgGridItem.Program -> {
                            val isExactPlaybackTarget = isInitialPlaybackChannel &&
                                targetProgrammeForThisRow != null &&
                                block.program.startAt == targetProgrammeForThisRow.startAt
                            ProgramBlock(
                                modifier = Modifier
                                    .width(widthDp.dp)
                                    .height(rowHeight)
                                    .padding(end = 2.dp)
                                    .then(
                                        if (isExactPlaybackTarget) {
                                            Modifier.focusOnLaunched(channel.hash to block.program.startAt)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .onFocusChanged { focusState ->
                                        if (focusState.isFocused || focusState.hasFocus) {
                                            onProgramFocused(channel, block.program)
                                            if (isExactPlaybackTarget) onInitialProgrammeFocused()
                                            // 行是 horizontalScroll(enabled=false)，焦点移动不会自动带动滚动。
                                            // 手动把聚焦块滚进视口，否则再往右会走到被裁剪的位置。
                                            onProgramBlockFocused(block.start, block.end)
                                        }
                                    },
                                program = block.program,
                                // 裁剪区外的块不可聚焦，否则焦点会走进看不见的位置。
                                // 初始回看目标除外：它需要先拿到焦点，滚动逻辑随后把它带进视口。
                                isFocusable = isWithinViewport || isExactPlaybackTarget,
                                onSelect = { onProgramSelected(channel, block.program) },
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

sealed class EpgGridItem(val start: Long, val end: Long) {
    class Program(val program: EpgProgramme, start: Long, end: Long) : EpgGridItem(start, end)
    class Gap(start: Long, end: Long) : EpgGridItem(start, end)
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
) {
    val now = remember { System.currentTimeMillis() }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        dates.forEach { date ->
            EpgDateChip(
                date = date,
                selectedDate = selectedDate,
                nowMillis = now,
                onDateSelected = onDateSelected,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EpgDateChip(
    date: Long,
    selectedDate: Long,
    nowMillis: Long,
    onDateSelected: (Long) -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    // 之前每个日期 item 都创建 3 个 Calendar + 2 个 SimpleDateFormat（5 对象/item），
    // 日期较多时是 LazyRow 测量阶段的内存抖动来源。
    // 复用单个 Calendar trim 到日起始后直接比较 Long；格式化器用 file-level 单例。
    val (isSelected, isToday) = remember(date, selectedDate, nowMillis) {
        val cal = Calendar.getInstance()
        cal.timeInMillis = selectedDate
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val selStart = cal.timeInMillis

        cal.timeInMillis = nowMillis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val todayStart = cal.timeInMillis
        (date == selStart) to (date == todayStart)
    }
    val dayLabel = remember(date) { EPG_DAY_LABEL_FMT.format(date) }
    val dateLabel = remember(date) { EPG_DATE_LABEL_FMT.format(date) }

    // Use token roles: selected uses focus container, today uses contentHigh, routine uses content
    val containerColor = when {
        isSelected -> dynamicCinema.focus.container
        isToday -> dynamicCinema.surfaces.contentHigh
        else -> dynamicCinema.surfaces.content
    }
    val contentColor = when {
        isSelected -> dynamicCinema.focus.content
        isToday -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurface
    }

    // Non-color-only cues: border + typography weight + shape for selected/today
    val chipBorder = when {
        isSelected -> BorderStroke(1.dp, dynamicCinema.focus.border.copy(alpha = 0.28f))
        isToday -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        else -> null
    }
    val chipShape = when {
        isSelected -> RoundedCornerShape(20.dp)
        else -> RoundedCornerShape(16.dp)
    }

    Surface(
        onSelect = { onDateSelected(date) },
        isFocusable = true,
        color = containerColor,
        contentColor = contentColor,
        border = chipBorder,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        shape = chipShape,
        focusedShape = RoundedCornerShape(20.dp),
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = 0.dp,
        focusedShadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier
                .width(80.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = dayLabel,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.titleSmallEmphasized,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChannelNameBlock(
    modifier: Modifier = Modifier,
    channel: Channel,
    groupName: String = "",
    isFavorite: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isShowLogo = Configs.uiShowChannelLogo
    val streamCountLabel = if (channel.lineList.size > 1) {
        stringResource(R.string.ui_epg_guide_stream_count, channel.lineList.size)
    } else {
        null
    }
    var shouldLoadImage by remember(channel) { mutableStateOf(false) }

    LaunchedEffect(channel) {
        delay(1000)
        shouldLoadImage = isShowLogo
    }

    val logo = if (Configs.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
        Configs.resolveChannelLogoUrl(channel.standardName)
    } else channel.logo
    Surface(
        modifier = modifier,
        isFocusable = true,
        color = dynamicCinema.surfaces.content,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.surfaces.contentHigh,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f),
        ),
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = RoundedCornerShape(18.dp),
        focusedShape = RoundedCornerShape(22.dp),
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = 0.dp,
        focusedShadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (shouldLoadImage){
                AsyncImage(
                    model = logo,
                    contentDescription = channel.name,
                    modifier = Modifier
                        .height(42.dp)
                        .width(68.dp),
                    contentScale = ContentScale.Fit
                )
            }
            
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isFavorite) {
                        androidx.compose.material3.Icon(
                            imageVector = Filled.Favorite,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // if (groupName.isNotBlank() || streamCountLabel != null) {
                //     Text(
                //         text = buildString {
                //             if (groupName.isNotBlank()) append(groupName)
                //             if (streamCountLabel != null) {
                //                 if (isNotEmpty()) append(" · ")
                //                 append(streamCountLabel)
                //             }
                //         },
                //         style = MaterialTheme.typography.labelSmall,
                //         color = MaterialTheme.colorScheme.onSurfaceVariant,
                //         maxLines = 1,
                //         overflow = TextOverflow.Ellipsis,
                //     )
                // }
            }
        }
    }
}

@Composable
private fun ProgramBlock(
    modifier: Modifier = Modifier,
    program: EpgProgramme?,
    isFocusable: Boolean = true,
    onSelect: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isLive = remember(program) { program?.isLive() == true }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    // Use Dynamic Cinema hierarchy roles:
    // Live programme: contentHigh surface (emphasis layer)
    // Routine programme: content surface (content layer)
    // Focused: focus container (focus layer)
    Surface(
        modifier = modifier,
        onSelect = onSelect,
        isFocusable = isFocusable,
        color = if (isLive) {
            dynamicCinema.surfaces.contentHigh
        } else {
            dynamicCinema.surfaces.content
        },
        contentColor = if (isLive) dynamicCinema.focus.content else MaterialTheme.colorScheme.onSurface,
        focusedColor = dynamicCinema.surfaces.contentHigh,
        focusedContentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f),
        ),
        focusedBorder = dynamicCinema.focus.borderStroke,
        shape = if (isLive) RoundedCornerShape(22.dp) else RoundedCornerShape(18.dp),
        focusedShape = RoundedCornerShape(22.dp),
        focusedScale = dynamicCinema.focus.scale,
        shadowElevation = 0.dp,
        focusedShadowElevation = 8.dp,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val showMeta = maxWidth >= 180.dp

            Column(
                modifier = Modifier.padding(
                    horizontal = if (showMeta) 12.dp else 8.dp,
                    vertical = 8.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showMeta && program != null) {
                    Text(
                        text = "${timeFormat.format(program.startAt)} - ${timeFormat.format(program.endAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isLive) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = program?.title ?: stringResource(R.string.ui_no_program),
                    style = if (showMeta) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isLive) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = if (showMeta) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (isLive && program != null) {
                    ProgressBar(
                        progress = program.progress(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        colors = ProgressBarColors(
                            barColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.22f),
                            progressColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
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
