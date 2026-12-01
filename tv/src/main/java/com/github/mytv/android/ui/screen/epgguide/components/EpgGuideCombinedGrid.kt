package com.github.mytv.android.ui.screen.epgguide.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelItemLogo
import com.github.mytv.android.ui.screen.components.ChannelLogo
import com.github.mytv.android.ui.screen.components.ProgrammeImage
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.ProvideListScrolling
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.rememberProgrammeClock
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.designsystem.Icon.Filled
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一天的毫秒数；节目指南按本地日 0 点起排 24 小时（与旧网格一致） */
internal const val EPG_DAY_MS = 24 * 60 * 60 * 1000L
internal const val EPG_HALF_HOUR_MS = 30 * 60 * 1000L

/** 「暂无节目」行的伪块：焦点 / 选中落在没有节目的行上时用它占位 */
internal const val EPG_NO_BLOCK = Long.MIN_VALUE

// ───────────────────────── 目录：收藏 + 各分组拍平成一条列表 ─────────────────────────

internal sealed interface EpgGuideItem {
    val key: String
}

/** 分组标题（列表里的一个 item）；侧栏 / chips 是它们的目录 */
internal class EpgGuideSection(
    val index: Int,
    override val key: String,
    val title: String,
    val isFavorites: Boolean,
    /** 标题在列表里的 item 序号 */
    val itemIndex: Int,
    val firstRow: Int,
    val rowCount: Int,
) : EpgGuideItem

/** 频道行。同一个频道可以出现两次（收藏一次、所在分组一次），[index] 是行号，不是频道号 */
internal class EpgGuideRow(
    val channel: Channel,
    val index: Int,
    val section: EpgGuideSection,
    val itemIndex: Int,
    val isFirstInSection: Boolean,
    val isLastInSection: Boolean,
    val isFavorite: Boolean,
) : EpgGuideItem {
    override val key = "${section.key}/${channel.hash}"
}

internal class EpgGuideCatalog(
    val sections: List<EpgGuideSection>,
    val rows: List<EpgGuideRow>,
) {
    val items: List<EpgGuideItem> = buildList(sections.size + rows.size) {
        sections.forEach { section ->
            add(section)
            for (row in section.firstRow until section.firstRow + section.rowCount) add(rows[row])
        }
    }

    /** 参与 EPG 匹配的频道（收藏与分组里重复的只算一次） */
    val channels: List<Channel> = rows.map { it.channel }.distinctBy { it.hash }

    /** item 序号所在的分组（标题或其下的行） */
    fun sectionAtItem(itemIndex: Int): EpgGuideSection? {
        var low = 0
        var high = sections.lastIndex
        var found: EpgGuideSection? = null
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (sections[middle].itemIndex <= itemIndex) {
                found = sections[middle]
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return found
    }

    /** 焦点行钉在列表顶部时对齐的 item：分组第一个频道对齐它的分组标题 */
    fun pinItemIndex(row: Int): Int = rows[row].let { if (it.isFirstInSection) it.section.itemIndex else it.itemIndex }

    /** 频道所在的行：优先分组里的那一行，只在收藏里才取收藏行；没有返回 -1 */
    fun rowOfChannel(hash: Int): Int {
        var fallback = -1
        rows.forEach { row ->
            if (row.channel.hash == hash) {
                if (!row.section.isFavorites) return row.index
                if (fallback < 0) fallback = row.index
            }
        }
        return fallback
    }

    companion object {
        val EMPTY = EpgGuideCatalog(emptyList(), emptyList())
    }
}

internal fun buildEpgGuideCatalog(
    groups: ChannelGroupList,
    favoriteNames: Set<String>,
    favoritesTitle: String,
): EpgGuideCatalog {
    val sections = mutableListOf<EpgGuideSection>()
    val rows = mutableListOf<EpgGuideRow>()
    var itemIndex = 0

    fun addSection(key: String, title: String, isFavorites: Boolean, channels: List<Channel>) {
        val unique = channels.distinctBy { it.hash }
        if (unique.isEmpty()) return
        val section = EpgGuideSection(sections.size, key, title, isFavorites, itemIndex, rows.size, unique.size)
        sections += section
        itemIndex++
        unique.forEachIndexed { index, channel ->
            rows += EpgGuideRow(
                channel = channel,
                index = rows.size,
                section = section,
                itemIndex = itemIndex,
                isFirstInSection = index == 0,
                isLastInSection = index == unique.lastIndex,
                isFavorite = channel.name in favoriteNames,
            )
            itemIndex++
        }
    }

    if (favoriteNames.isNotEmpty()) {
        addSection("fav", favoritesTitle, true, groups.channelList.filter { it.name in favoriteNames })
    }
    groups.forEachIndexed { index, group ->
        addSection("g$index:${group.name}", group.name, false, group.channelList)
    }
    return EpgGuideCatalog(sections, rows)
}

/** 一次 EPG 匹配的结果，只对生成它的目录有效（与日期无关，换日期不用重新匹配） */
internal class EpgGuideMatch(val catalog: EpgGuideCatalog, private val map: Map<Channel, Epg?>) {
    fun programs(channel: Channel): List<EpgProgramme> = map[channel]?.programmeList ?: emptyList()
}

/** 块序号：含 [time] 的块，否则其后第一块，再否则最后一块；没有块返回 -1 */
internal fun blockIndexAt(blocks: List<EpgGridItem>, time: Long): Int {
    if (blocks.isEmpty()) return -1
    val index = blocks.indexOfFirst { it.end > time }
    return if (index < 0) blocks.lastIndex else index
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

// ───────────────────────── 网格状态：焦点是模型，不是每块一个 Compose 焦点 ─────────────────────────

/**
 * 网格只有一个焦点目标（横屏）/ 一个选中位置（竖屏）：行号 + 块起点。节目块本身不可聚焦，
 * 只在绘制阶段读这里的焦点进度，所以移动焦点只重绘、不重组，也不存在「视口外块被焦点搜索命中」的问题。
 */
@Stable
internal class EpgGuideGridState(
    val listState: LazyListState,
    val scrollState: ScrollState,
) {
    var match by mutableStateOf<EpgGuideMatch?>(null)

    /** 以下三项由网格在每次组合后写入，供按键导航在事件里读取 */
    var catalog: EpgGuideCatalog = EpgGuideCatalog.EMPTY
        internal set
    var dayStart: Long = 0L
        internal set
    var hourWidthPx: Float = 1f
        internal set

    /** 左右移动时节目块离视口边缘至少留出的宽度（48dp） */
    var lookAheadPx: Float = 0f
        internal set

    /** 时间轴可视宽度（px）：网格宽减去频道列 */
    var viewportPx by mutableFloatStateOf(0f)
        internal set

    var focusRow by mutableIntStateOf(-1)
        private set
    var focusStart by mutableLongStateOf(EPG_NO_BLOCK)
        private set

    /** 0→1：新焦点渐入、旧焦点渐出（低性能档直接跳到 1） */
    val focusProgress = Animatable(1f)
    private var previousRow = -1
    private var previousStart = EPG_NO_BLOCK

    /** 返回焦点是否真的变了 */
    fun setFocus(row: Int, start: Long): Boolean {
        if (row == focusRow && start == focusStart) return false
        previousRow = focusRow
        previousStart = focusStart
        focusRow = row
        focusStart = start
        return true
    }

    fun clearFocus() {
        previousRow = -1
        previousStart = EPG_NO_BLOCK
        focusRow = -1
        focusStart = EPG_NO_BLOCK
    }

    /** 只在绘制阶段调用 */
    fun focusFraction(row: Int, start: Long): Float = when {
        row == focusRow && start == focusStart -> focusProgress.value
        row == previousRow && start == previousStart -> 1f - focusProgress.value
        else -> 0f
    }

    /** 与当前目录一致的匹配；目录刚变、新匹配未就绪时为 null */
    fun currentMatch(): EpgGuideMatch? = match?.takeIf { it.catalog === catalog }

    private var cachedMatch: EpgGuideMatch? = null
    private var cachedDayStart = 0L
    private val cachedBlocks = HashMap<Int, List<EpgGridItem.Program>>()

    /** 某行当天的节目块（按键导航用，主线程按需计算并缓存）；匹配未就绪时为 null */
    fun programBlocks(row: Int): List<EpgGridItem.Program>? {
        val match = currentMatch() ?: return null
        if (row !in catalog.rows.indices) return null
        if (cachedMatch !== match || cachedDayStart != dayStart) {
            cachedBlocks.clear()
            cachedMatch = match
            cachedDayStart = dayStart
        }
        return cachedBlocks.getOrPut(row) {
            buildEpgGridItems(match.programs(catalog.rows[row].channel), dayStart, dayStart + EPG_DAY_MS)
                .filterIsInstance<EpgGridItem.Program>()
        }
    }

    fun xOf(time: Long): Float = (time - dayStart) / 3_600_000f * hourWidthPx
    fun timeAt(px: Float): Long = dayStart + (px / hourWidthPx * 3_600_000f).toLong()
    val maxScrollPx: Float get() = (24 * hourWidthPx - viewportPx).coerceAtLeast(0f)
}

@Composable
internal fun rememberEpgGuideGridState(): EpgGuideGridState = remember {
    EpgGuideGridState(LazyListState(), ScrollState(0))
}

// ───────────────────────── 尺寸与配色 ─────────────────────────

@Immutable
internal class EpgGuideGridMetrics(
    val portrait: Boolean,
    val channelWidth: Dp,
    val channelGap: Dp,
    val rowHeight: Dp,
    val rowGap: Dp,
    val sectionHeight: Dp,
    val sectionGap: Dp,
    val hourWidth: Dp,
    val headerHeight: Dp,
    val headerGap: Dp,
    val cellPadding: Dp,
    val nowLineTop: Dp,
) {
    val cellGap = 4.dp
    val timelineStart: Dp get() = channelWidth + channelGap

    companion object {
        val Landscape = EpgGuideGridMetrics(
            portrait = false, channelWidth = 152.dp, channelGap = 6.dp, rowHeight = 44.dp, rowGap = 6.dp,
            sectionHeight = 28.dp, sectionGap = 8.dp, hourWidth = 200.dp, headerHeight = 24.dp,
            headerGap = 4.dp, cellPadding = 12.dp, nowLineTop = 12.dp,
        )
        val Portrait = EpgGuideGridMetrics(
            portrait = true, channelWidth = 80.dp, channelGap = 4.dp, rowHeight = 56.dp, rowGap = 6.dp,
            sectionHeight = 24.dp, sectionGap = 6.dp, hourWidth = 144.dp, headerHeight = 28.dp,
            headerGap = 4.dp, cellPadding = 8.dp, nowLineTop = 14.dp,
        )
    }
}

/**
 * [bare] = 视频做背景：节目块不铺底，只在块起点画 1dp 分隔线；台标不垫底板；文字取视频浮层令牌。
 * 唯一实心的形状是焦点胶囊。
 */
@Immutable
internal class EpgGuideGridStyle(
    val bare: Boolean,
    val content: Color,
    val contentVariant: Color,
    val pastContent: Color,
    val fill: Color,
    val pastFill: Color,
    val divider: Color,
    val tick: Color,
    val focusContainer: Color,
    val focusContent: Color,
    val now: Color,
    val badge: Color,
    val badgeContent: Color,
)

@Composable
internal fun rememberEpgGuideGridStyle(bare: Boolean): EpgGuideGridStyle {
    val tokens = LocalDynamicCinemaTokens.current
    val colors = MaterialTheme.colorScheme
    return remember(bare, tokens, colors) {
        val card = tokens.state.card
        if (bare) {
            val overlay = tokens.videoOverlay
            EpgGuideGridStyle(
                bare = true,
                content = overlay.content,
                contentVariant = overlay.contentVariant,
                pastContent = overlay.content.copy(alpha = overlay.content.alpha * 0.58f),
                fill = Color.Transparent,
                pastFill = Color.Transparent,
                divider = overlay.content.copy(alpha = overlay.content.alpha * 0.26f),
                tick = overlay.track,
                focusContainer = overlay.focus.container,
                focusContent = overlay.focus.content,
                now = colors.error,
                badge = card,
                badgeContent = colors.primary,
            )
        } else {
            EpgGuideGridStyle(
                bare = false,
                content = colors.onSurface,
                contentVariant = colors.onSurfaceVariant,
                pastContent = colors.onSurface.copy(alpha = colors.onSurface.alpha * 0.58f),
                fill = tokens.pageCard,
                pastFill = card.copy(alpha = card.alpha * 0.34f),
                divider = Color.Transparent,
                tick = colors.outlineVariant,
                focusContainer = tokens.focus.container,
                focusContent = tokens.focus.content,
                now = colors.error,
                badge = card,
                badgeContent = colors.primary,
            )
        }
    }
}

// ───────────────────────── 网格 ─────────────────────────

/**
 * 横竖屏共用的节目网格：时间标尺 + 一条拍平的频道列表（分组标题也是列表 item）+ 现在线。
 * 焦点 / 选中由 [state] 建模；[showFocus] 为 false 时不画焦点胶囊（横屏焦点在侧栏时）。
 * 点按、长按节目块（触屏）交给调用方决定是聚焦、选中还是打开详情。
 */
@Composable
internal fun EpgGuideGrid(
    state: EpgGuideGridState,
    catalog: EpgGuideCatalog,
    dayStart: Long,
    metrics: EpgGuideGridMetrics,
    style: EpgGuideGridStyle,
    showFocus: () -> Boolean,
    dateLabel: @Composable () -> Unit,
    onCellTap: (row: Int, start: Long) -> Unit,
    onCellLongPress: (row: Int, start: Long) -> Unit,
    modifier: Modifier = Modifier,
    workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val density = LocalDensity.current
    val hourWidthPx = with(density) { metrics.hourWidth.toPx() }
    val timelineStartPx = with(density) { metrics.timelineStart.toPx() }
    val lookAheadPx = with(density) { 48.dp.toPx() }
    val scope = rememberCoroutineScope()
    SideEffect {
        // 横竖屏切换（大屏折叠 / 展开）时每小时宽度变了：按比例换算横向位置，保持同一时刻
        val oldHourWidthPx = state.hourWidthPx
        if (oldHourWidthPx > 1f && oldHourWidthPx != hourWidthPx) {
            val scrollPx = state.scrollState.value * hourWidthPx / oldHourWidthPx
            scope.launch { state.scrollState.scrollTo(scrollPx.roundToInt()) }
        }
        state.catalog = catalog
        state.dayStart = dayStart
        state.hourWidthPx = hourWidthPx
        state.lookAheadPx = lookAheadPx
    }
    // 全网格共用一个整分钟时钟：节目块只在绘制阶段读它，分钟跳变只重绘、不重组
    val clock = rememberProgrammeClock()
    val nowProvider = remember(clock) { { clock.value } }
    // 目录刚变时旧匹配不能用：行先空着，等新匹配发布
    val match = state.match?.takeIf { it.catalog === catalog }
    val typography = MaterialTheme.typography
    val titleStyle = remember(typography, metrics.portrait) {
        typography.titleSmall.copy(
            fontSize = if (metrics.portrait) 13.sp else 15.sp,
            lineHeight = if (metrics.portrait) 17.sp else 20.sp,
            fontWeight = FontWeight.Medium,
        )
    }
    // 列表底部 44dp 渐隐；低性能档不开离屏层
    val fadeBottom = !DevicePerformance.isLowPerformance

    ProvideListScrolling({ state.listState.isScrollInProgress || state.scrollState.isScrollInProgress }) {
        Box(modifier.onSizeChanged { state.viewportPx = (it.width - timelineStartPx).coerceAtLeast(0f) }) {
            Column(Modifier.fillMaxSize()) {
                EpgGuideTimeHeader(
                    state = state,
                    dayStart = dayStart,
                    metrics = metrics,
                    style = style,
                    nowProvider = nowProvider,
                    dateLabel = dateLabel,
                )
                Spacer(Modifier.height(metrics.headerGap))
                LazyColumn(
                    state = state.listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .graphicsLayer {
                            compositingStrategy =
                                if (fadeBottom) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                        }
                        .drawWithCache {
                            val fade = 44.dp.toPx()
                            val brush = Brush.verticalGradient(
                                colors = listOf(Color.Black, Color.Transparent),
                                startY = size.height - fade,
                                endY = size.height,
                            )
                            onDrawWithContent {
                                drawContent()
                                if (fadeBottom && size.height > fade) drawRect(brush, blendMode = BlendMode.DstIn)
                            }
                        },
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(
                        items = catalog.items,
                        key = { it.key },
                        contentType = { if (it is EpgGuideSection) 0 else 1 },
                    ) { item ->
                        when (item) {
                            is EpgGuideSection -> EpgGuideSectionHeader(item, metrics, style)
                            is EpgGuideRow -> EpgGuideGridRow(
                                row = item,
                                // null = 匹配未就绪；空表 = 已确认没有节目
                                programs = match?.programs(item.channel),
                                dayStart = dayStart,
                                state = state,
                                metrics = metrics,
                                style = style,
                                titleStyle = titleStyle,
                                showFocus = showFocus,
                                nowProvider = nowProvider,
                                workerDispatcher = workerDispatcher,
                                onCellTap = onCellTap,
                                onCellLongPress = onCellLongPress,
                            )
                        }
                    }
                }
            }
            EpgGuideNowLine(
                state = state,
                dayStart = dayStart,
                metrics = metrics,
                style = style,
                nowProvider = nowProvider,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
private fun EpgGuideSectionHeader(
    section: EpgGuideSection,
    metrics: EpgGuideGridMetrics,
    style: EpgGuideGridStyle,
) {
    Text(
        text = section.title,
        modifier = Modifier
            .fillMaxWidth()
            .height(metrics.sectionHeight)
            .padding(start = 4.dp, top = if (metrics.portrait) 6.dp else 8.dp),
        style = MaterialTheme.typography.labelMedium.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
        ),
        color = style.contentVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 时间标尺：48 个半小时刻度画在一个 Canvas 里（标签预先测量），滚动只重绘、不重组。
 * 现在线附近（-44 ~ +52dp）和滚出左缘的标签不画，避免和红色时间叠在一起。左上角是日期槽。
 */
@Composable
private fun EpgGuideTimeHeader(
    state: EpgGuideGridState,
    dayStart: Long,
    metrics: EpgGuideGridMetrics,
    style: EpgGuideGridStyle,
    nowProvider: () -> Long,
    dateLabel: @Composable () -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
    )
    val labels = remember(dayStart, measurer, labelStyle) {
        List(48) { slot -> measurer.measure(EPG_TIME_FMT.format(dayStart + slot * EPG_HALF_HOUR_MS), labelStyle) }
    }
    val scroll = state.scrollState
    val layoutDirection = LocalLayoutDirection.current
    val rtl = layoutDirection == LayoutDirection.Rtl

    Box(Modifier.fillMaxWidth().height(metrics.headerHeight)) {
        Canvas(
            Modifier
                .matchParentSize()
                // 竖屏可以直接拖标尺横滚，与节目行同一个 ScrollState
                .scrollable(
                    state = scroll,
                    orientation = Orientation.Horizontal,
                    // 横屏（电视界面）跟旧网格一样不接手势横滚，时间轴只随焦点移动
                    enabled = metrics.portrait,
                    reverseDirection = ScrollableDefaults.reverseDirection(
                        layoutDirection, Orientation.Horizontal, false,
                    ),
                ),
        ) {
            val start = metrics.timelineStart.toPx()
            val slotWidth = metrics.hourWidth.toPx() / 2f
            val top = (size.height - 24.dp.toPx()) / 2f
            val tickWidth = 1.dp.toPx()
            val tickHeight = 8.dp.toPx()
            val tickBottom = top + 21.dp.toPx()
            val labelY = top + 2.dp.toPx()
            val scrollPx = scroll.value.toFloat()
            val now = nowProvider()
            val nowX = start + (now - dayStart) / 3_600_000f * metrics.hourWidth.toPx() - scrollPx
            val showNow = now >= dayStart && now < dayStart + EPG_DAY_MS && nowX >= start && nowX <= size.width
            val hideFrom = nowX - 44.dp.toPx()
            val hideTo = nowX + 52.dp.toPx()
            val first = (scrollPx / slotWidth).toInt().coerceIn(0, 47)
            val last = ((scrollPx + size.width - start) / slotWidth).toInt().coerceIn(0, 47)
            clipRect(
                left = if (rtl) 0f else start,
                right = if (rtl) size.width - start else size.width,
            ) {
                for (slot in first..last) {
                    val x = start + slot * slotWidth - scrollPx
                    drawRect(
                        color = style.tick,
                        topLeft = Offset(if (rtl) size.width - x - tickWidth else x, tickBottom - tickHeight),
                        size = Size(tickWidth, tickHeight),
                    )
                    val hidden = (showNow && x > hideFrom && x < hideTo) || x < start - 2.dp.toPx()
                    if (!hidden) {
                        val label = labels[slot]
                        val labelX = x + 6.dp.toPx()
                        drawText(
                            textLayoutResult = label,
                            color = style.contentVariant,
                            topLeft = Offset(
                                if (rtl) size.width - labelX - label.size.width else labelX,
                                labelY,
                            ),
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier.width(metrics.timelineStart).fillMaxHeight(),
            contentAlignment = Alignment.CenterStart,
        ) {
            dateLabel()
        }
    }
}

/** 现在线：标尺下方 2dp 红线贯穿列表，标尺上红点 + 红色时间。只在今天且落在可视区时出现 */
@Composable
private fun EpgGuideNowLine(
    state: EpgGuideGridState,
    dayStart: Long,
    metrics: EpgGuideGridMetrics,
    style: EpgGuideGridStyle,
    nowProvider: () -> Long,
    modifier: Modifier = Modifier,
) {
    val scroll = state.scrollState
    val density = LocalDensity.current
    val startPx = with(density) { metrics.timelineStart.toPx() }
    val hourPx = with(density) { metrics.hourWidth.toPx() }
    // 只在绘制 / 摆放阶段调用：读分钟时钟与横向滚动位置
    val nowX: (Float) -> Float? = { width ->
        val now = nowProvider()
        if (now < dayStart || now >= dayStart + EPG_DAY_MS) {
            null
        } else {
            val x = startPx + (now - dayStart) / 3_600_000f * hourPx - scroll.value
            if (x < startPx || x > width) null else x
        }
    }
    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            val x = nowX(size.width) ?: return@Canvas
            val lineWidth = 2.dp.toPx()
            val top = metrics.nowLineTop.toPx()
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - x - lineWidth / 2f else x - lineWidth / 2f
            if (size.height > top) drawRect(style.now, Offset(left, top), Size(lineWidth, size.height - top))
        }
        Row(
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(constraints.maxWidth, placeable.height) {
                        // 摆放阶段才读滚动位置：横滚只重新摆放、不重新测量。
                        // 红点圆心对准现在线（点直径 8dp）；不在可视区时不摆放
                        val x = nowX(constraints.maxWidth.toFloat())
                        if (x != null) {
                            placeable.placeRelative(
                                (x - 4.dp.toPx()).roundToInt(),
                                ((metrics.headerHeight - 24.dp) / 2).roundToPx(),
                            )
                        }
                    }
                }
                .height(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(8.dp).background(style.now, CircleShape))
            Text(
                text = EPG_TIME_FMT.format(nowProvider()),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = style.now,
                maxLines = 1,
            )
        }
    }
}

// ───────────────────────── 频道行与节目块 ─────────────────────────

@Composable
private fun EpgGuideGridRow(
    row: EpgGuideRow,
    programs: List<EpgProgramme>?,
    dayStart: Long,
    state: EpgGuideGridState,
    metrics: EpgGuideGridMetrics,
    style: EpgGuideGridStyle,
    titleStyle: TextStyle,
    showFocus: () -> Boolean,
    nowProvider: () -> Long,
    workerDispatcher: CoroutineDispatcher,
    onCellTap: (Int, Long) -> Unit,
    onCellLongPress: (Int, Long) -> Unit,
) {
    val density = LocalDensity.current
    // 刷新时保留已发布的布局直到替换就绪；换频道 / 日期 / 尺寸立即作废，旧日期的块不会闪现
    var layout by remember(row.channel, dayStart, metrics.hourWidth, density.density) {
        mutableStateOf<EpgGridLayout?>(null)
    }
    LaunchedEffect(row.channel, programs, dayStart, metrics.hourWidth, density.density, workerDispatcher) {
        if (programs == null) return@LaunchedEffect
        layout = withContext(workerDispatcher) {
            EpgGridLayout(
                buildEpgGridItems(programs, dayStart, dayStart + EPG_DAY_MS),
                metrics.hourWidth.value,
                density.density,
            )
        }
    }
    val rowIndex = row.index
    val bottomGap = if (row.isLastInSection) metrics.rowGap + metrics.sectionGap else metrics.rowGap

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = bottomGap)
            .height(metrics.rowHeight),
    ) {
        EpgGuideChannelCell(row = row, metrics = metrics, style = style)
        Spacer(Modifier.width(metrics.channelGap))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val prepared = layout
            when {
                // 匹配或布局还没就绪：先空着，不提前显示「暂无节目」
                prepared == null -> Unit
                !prepared.hasPrograms -> EpgGuideEmptyCell(
                    rowIndex = rowIndex,
                    state = state,
                    metrics = metrics,
                    style = style,
                    titleStyle = titleStyle,
                    showFocus = showFocus,
                    onTap = { onCellTap(rowIndex, EPG_NO_BLOCK) },
                    onLongPress = { onCellLongPress(rowIndex, EPG_NO_BLOCK) },
                )

                else -> EpgGuideCells(
                    rowIndex = rowIndex,
                    layout = prepared,
                    state = state,
                    metrics = metrics,
                    style = style,
                    titleStyle = titleStyle,
                    showFocus = showFocus,
                    nowProvider = nowProvider,
                    onCellTap = onCellTap,
                    onCellLongPress = onCellLongPress,
                )
            }
        }
    }
}

@Composable
private fun EpgGuideCells(
    rowIndex: Int,
    layout: EpgGridLayout,
    state: EpgGuideGridState,
    metrics: EpgGuideGridMetrics,
    style: EpgGuideGridStyle,
    titleStyle: TextStyle,
    showFocus: () -> Boolean,
    nowProvider: () -> Long,
    onCellTap: (Int, Long) -> Unit,
    onCellLongPress: (Int, Long) -> Unit,
) {
    val scroll = state.scrollState
    val viewportPx = state.viewportPx
    // 预热：竖屏触摸横滑要连续，两侧各 2500px；横屏按键逐块移动，两侧各半个视口
    val prewarmPx = if (metrics.portrait) 2500f else viewportPx * 0.5f
    val range by remember(layout, viewportPx, prewarmPx) {
        derivedStateOf { layout.range(scroll.value.toFloat(), viewportPx, viewportPx, prewarmPx) }
    }
    // 跨过可视区左缘的块（每行最多一块）：标题贴住左缘、前面加 ‹
    val crossing by remember(layout) {
        derivedStateOf { layout.crossingIndex(scroll.value.toFloat()) }
    }

    Row(Modifier.fillMaxHeight().horizontalScroll(scroll, enabled = metrics.portrait)) {
        val visible = range
        val prefixDp = layout.prefixDp(visible.first)
        val suffixDp = layout.suffixDp(visible.endExclusive)
        if (prefixDp > 0f) Spacer(Modifier.width(prefixDp.dp))
        for (index in visible.first until visible.endExclusive) {
            val block = layout.blocks[index]
            val widthDp = layout.widthDp(index)
            key(block.start) {
                when (block) {
                    is EpgGridItem.Program -> EpgGuideCell(
                        rowIndex = rowIndex,
                        block = block,
                        widthDp = widthDp,
                        startPx = layout.startPx(index),
                        clipped = index == crossing,
                        state = state,
                        metrics = metrics,
                        style = style,
                        titleStyle = titleStyle,
                        showFocus = showFocus,
                        nowProvider = nowProvider,
                        onTap = { onCellTap(rowIndex, block.start) },
                        onLongPress = { onCellLongPress(rowIndex, block.start) },
                    )

                    is EpgGridItem.Gap -> Spacer(Modifier.width(widthDp.dp))
                }
            }
        }
        if (suffixDp > 0f) Spacer(Modifier.width(suffixDp.dp))
    }
}

/**
 * 节目块：不可聚焦，配色（已播 / 其余 / 焦点插值）全在绘制阶段计算，分钟时钟与焦点移动只重绘本块。
 * 只有跨左缘的那一块（[clipped]）在布局 / 绘制阶段读滚动位置，把内容右移贴住左缘。
 */
@Composable
private fun EpgGuideCell(
    rowIndex: Int,
    block: EpgGridItem.Program,
    widthDp: Float,
    startPx: Float,
    clipped: Boolean,
    state: EpgGuideGridState,
    metrics: EpgGuideGridMetrics,
    style: EpgGuideGridStyle,
    titleStyle: TextStyle,
    showFocus: () -> Boolean,
    nowProvider: () -> Long,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val program = block.program
    val density = LocalDensity.current
    val scroll = state.scrollState
    val cellWidthPx = with(density) { (widthDp.dp - metrics.cellGap).toPx() }
    val shiftRoomPx = with(density) { 64.dp.toPx() }
    val hideBelowPx = with(density) { 56.dp.toPx() }
    // 内容最多右移到块宽 − 64dp，保证块末尾还剩一截标题
    val shiftPx: () -> Float = {
        if (clipped) (scroll.value - startPx).coerceIn(0f, max(0f, cellWidthPx - shiftRoomPx)) else 0f
    }
    // 可见部分不到 56dp 时只留色块，不挤半个字
    val textHidden: () -> Boolean = { clipped && startPx + cellWidthPx - scroll.value < hideBelowPx }
    val fraction: () -> Float = { if (showFocus()) state.focusFraction(rowIndex, block.start) else 0f }
    val contentColor = ColorProducer {
        if (textHidden()) {
            Color.Transparent
        } else {
            val rest = if (program.endAt <= nowProvider()) style.pastContent else style.content
            lerp(rest, style.focusContent, fraction())
        }
    }

    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .fillMaxHeight()
            .padding(end = metrics.cellGap)
            // 只接触屏点按 / 长按；块本身不可聚焦，遥控器按键由网格统一处理
            .handleKeyEvents(onSelect = onTap, onLongSelect = onLongPress)
            .drawWithCache {
                val radius = CornerRadius(10.dp.toPx())
                val inset = 12.dp.toPx()
                val line = 1.dp.toPx()
                val lineX = if (layoutDirection == LayoutDirection.Rtl) size.width - line else 0f
                onDrawWithContent {
                    val focus = fraction()
                    val rest = if (program.endAt <= nowProvider()) style.pastFill else style.fill
                    val fill = lerp(rest, style.focusContainer, focus)
                    if (fill.alpha > 0f) drawRoundRect(fill, cornerRadius = radius)
                    // 视频做背景：块不铺底，只在起点画分隔线，聚焦的块不画
                    if (style.bare && focus < 1f && size.height > inset * 2) {
                        drawRect(
                            color = style.divider,
                            topLeft = Offset(lineX, inset),
                            size = Size(line, size.height - inset * 2),
                            alpha = 1f - focus,
                        )
                    }
                    // 右移后的内容会伸出块外，裁在块内
                    if (clipped) {
                        clipRect { this@onDrawWithContent.drawContent() }
                    } else {
                        drawContent()
                    }
                }
            },
    ) {
        // 太窄的块（不到 48dp）只留色块
        if (widthDp >= 48f) {
            val icon = program.icon
            var thumbFailed by remember(icon) { mutableStateOf(false) }
            // 缩略图只给正在播、有节目图、可见内容宽 ≥ 160dp 的块；没图的块不建这个 derivedStateOf
            val showThumb = if (icon != null && !thumbFailed) {
                val minPx = with(density) { (160.dp + metrics.cellPadding * 2).toPx() }
                val visible by remember(program, clipped, startPx, cellWidthPx, minPx) {
                    derivedStateOf {
                        val now = nowProvider()
                        now >= program.startAt && now < program.endAt && cellWidthPx - shiftPx() >= minPx
                    }
                }
                visible
            } else {
                false
            }

            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .offset { IntOffset(shiftPx().roundToInt(), 0) }
                    .padding(horizontal = metrics.cellPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (clipped) EpgGuideChevron(contentColor)
                if (showThumb && icon != null) {
                    ProgrammeImage(
                        url = icon,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(width = 64.dp, height = 36.dp),
                        onError = { thumbFailed = true },
                    )
                }
                BasicText(
                    text = program.title,
                    modifier = Modifier.weight(1f, fill = false),
                    style = titleStyle,
                    color = contentColor,
                    maxLines = if (metrics.portrait) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 没有节目的行：一块铺满可视区的伪块，焦点 / 选中用 [EPG_NO_BLOCK] */
@Composable
private fun EpgGuideEmptyCell(
    rowIndex: Int,
    state: EpgGuideGridState,
    metrics: EpgGuideGridMetrics,
    style: EpgGuideGridStyle,
    titleStyle: TextStyle,
    showFocus: () -> Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val fraction: () -> Float = { if (showFocus()) state.focusFraction(rowIndex, EPG_NO_BLOCK) else 0f }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(end = metrics.cellGap)
            .handleKeyEvents(onSelect = onTap, onLongSelect = onLongPress)
            .drawWithCache {
                val radius = CornerRadius(10.dp.toPx())
                onDrawBehind {
                    val fill = lerp(style.pastFill, style.focusContainer, fraction())
                    if (fill.alpha > 0f) drawRoundRect(fill, cornerRadius = radius)
                }
            }
            .padding(horizontal = metrics.cellPadding),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicText(
            text = stringResource(R.string.ui_no_program),
            style = titleStyle,
            color = ColorProducer { lerp(style.contentVariant, style.focusContent, fraction()) },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** ‹：16dp 图标向前探 6dp（占位 10dp），颜色跟标题一起在绘制阶段取 */
@Composable
private fun EpgGuideChevron(color: ColorProducer) {
    val painter = painterResource(Filled.ChevronLeftRes)
    Box(
        Modifier
            .width(10.dp)
            .height(16.dp)
            .drawWithCache {
                val iconSize = Size(16.dp.toPx(), 16.dp.toPx())
                val shift = if (layoutDirection == LayoutDirection.Rtl) 0f else -6.dp.toPx()
                onDrawBehind {
                    translate(left = shift) {
                        with(painter) { draw(iconSize, alpha = 0.8f, colorFilter = ColorFilter.tint(color())) }
                    }
                }
            },
    )
}

@Composable
private fun EpgGuideChannelCell(
    row: EpgGuideRow,
    metrics: EpgGuideGridMetrics,
    style: EpgGuideGridStyle,
) {
    // 台标照旧在行出现 1s 后才请求（快速翻动时划过的行不发请求）；
    // ChannelLogo 在 LocalListScrolling 返回 true 期间不加载，这里借它给出这 1s 延迟
    var logoDelayPassed by remember(row.channel) { mutableStateOf(false) }
    LaunchedEffect(row.channel) {
        delay(1000)
        logoDelayPassed = true
    }
    val logoPending = remember(row.channel) { { !logoDelayPassed } }
    val nameStyle = MaterialTheme.typography.labelLarge.copy(
        fontSize = if (metrics.portrait) 11.sp else 13.sp,
        lineHeight = if (metrics.portrait) 14.sp else 16.sp,
        fontWeight = FontWeight.Medium,
    )

    if (metrics.portrait) {
        Column(
            modifier = Modifier.width(metrics.channelWidth).fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        ) {
            EpgGuideChannelLogo(row = row, style = style, pending = logoPending)
            Text(
                text = row.channel.name,
                modifier = Modifier.width(76.dp),
                style = nameStyle,
                color = style.contentVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Row(
            modifier = Modifier
                .width(metrics.channelWidth)
                .fillMaxHeight()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EpgGuideChannelLogo(row = row, style = style, pending = logoPending)
            Text(
                text = row.channel.name,
                style = nameStyle,
                color = style.content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 64dp 宽 16:9 台标；收藏频道右下角压一个 16dp 圆形 ♥ 角标。视频做背景时不垫底板 */
@Composable
private fun EpgGuideChannelLogo(
    row: EpgGuideRow,
    style: EpgGuideGridStyle,
    pending: () -> Boolean,
) {
    Box(Modifier.width(64.dp)) {
        ProvideListScrolling(pending) {
            if (style.bare) {
                ChannelsChannelItemLogo(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    channelProvider = { row.channel },
                ) {
                    Text(
                        text = row.channel.no,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = style.content,
                        maxLines = 1,
                    )
                }
            } else {
                ChannelLogo(
                    channelProvider = { row.channel },
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 6.dp,
                )
            }
        }
        if (row.isFavorite) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 4.dp, y = 4.dp)
                    .size(16.dp)
                    .background(style.badge, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Filled.FavoriteRes),
                    contentDescription = null,
                    modifier = Modifier.size(10.dp),
                    tint = style.badgeContent,
                )
            }
        }
    }
}

// SimpleDateFormat 文件级单例：Compose 在主线程运行，主线程上复用是安全的；Locale 取应用启动时的设置。
internal val EPG_DAY_LABEL_FMT = SimpleDateFormat("EEE", Locale.getDefault())
internal val EPG_DATE_LABEL_FMT = SimpleDateFormat("MM/dd", Locale.getDefault())
internal val EPG_TIME_FMT = SimpleDateFormat("HH:mm", Locale.getDefault())
