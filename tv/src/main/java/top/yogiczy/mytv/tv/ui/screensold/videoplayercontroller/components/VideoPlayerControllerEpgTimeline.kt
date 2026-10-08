package top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** 时间轴窗口半径：播放/拖动位置两侧各 90 分钟，参考 rtp2httpd#770 的 Web 播放器实现 */
internal const val EPG_TIMELINE_WINDOW_HALF_SPAN_MS = 90 * 60_000L

/** 窗口起点吸附粒度：窗口跟随播放平移时按 15 分钟网格吸附，刻度不会随位置每秒抖动 */
internal const val EPG_TIMELINE_WINDOW_SNAP_MS = 15 * 60_000L

internal const val EPG_TIMELINE_WINDOW_SPAN_MS = EPG_TIMELINE_WINDOW_HALF_SPAN_MS * 2

/** 播放位置落后当前时刻超过该值才算时移，才单独绘制当前时刻线 */
internal const val EPG_TIMELINE_LIVE_GAP_MS = 60_000L

private const val EPG_TIMELINE_GRID_MS = 30 * 60_000L
private const val EPG_TIMELINE_DAY_MS = 24 * 60 * 60_000L

private val EPG_TIMELINE_LABEL_HEIGHT = 18.dp
private val EPG_TIMELINE_BAND_HEIGHT = 44.dp
private val EPG_TIMELINE_BLOCK_SHAPE = RoundedCornerShape(6.dp)
private val EPG_TIMELINE_BLOCK_VERTICAL_PADDING = 5.dp
private val EPG_TIMELINE_MIN_TITLE_WIDTH = 56.dp
private val EPG_TIMELINE_MIN_BLOCK_WIDTH = 4.dp
private val EPG_TIMELINE_BLOCK_GAP = 2.dp
private val EPG_TIMELINE_DATE_LABEL_RESERVE = 88.dp
private val EPG_TIMELINE_LABEL_TAIL_RESERVE = 44.dp

internal enum class EpgTimelineProgrammeState { PAST, LIVE, FUTURE }

internal data class EpgTimelineBlock(
    val programme: EpgProgramme,
    val leftFraction: Float,
    val widthFraction: Float,
    val state: EpgTimelineProgrammeState,
)

internal data class EpgTimelineGridMark(
    val timeMs: Long,
    val fraction: Float,
    /** 整点为 true，半小时为 false，整点刻度线与标签更突出 */
    val isHour: Boolean,
)

/** 窗口起点：播放位置左侧一个窗口半径，并对齐到吸附网格 */
internal fun epgTimelineWindowStart(anchorMs: Long): Long =
    (anchorMs - EPG_TIMELINE_WINDOW_HALF_SPAN_MS).floorDiv(EPG_TIMELINE_WINDOW_SNAP_MS) * EPG_TIMELINE_WINDOW_SNAP_MS

internal fun epgTimelineProgrammeState(programme: EpgProgramme, nowMs: Long): EpgTimelineProgrammeState =
    when {
        programme.endAt <= nowMs -> EpgTimelineProgrammeState.PAST
        programme.startAt > nowMs -> EpgTimelineProgrammeState.FUTURE
        else -> EpgTimelineProgrammeState.LIVE
    }

/** 与窗口相交的节目块，按时间比例定位；异常区间（结束不大于开始）直接丢弃 */
internal fun buildEpgTimelineBlocks(
    programmes: List<EpgProgramme>,
    windowStartMs: Long,
    windowSpanMs: Long,
    nowMs: Long,
): List<EpgTimelineBlock> {
    if (windowSpanMs <= 0L) return emptyList()

    val windowEndMs = windowStartMs + windowSpanMs
    return programmes.mapNotNull { programme ->
        if (programme.endAt <= programme.startAt) return@mapNotNull null
        if (programme.endAt <= windowStartMs || programme.startAt >= windowEndMs) return@mapNotNull null

        // 左右两端都裁到窗口内再取宽度，跨窗口边界的块（如窗口左溢出）宽度才是可见部分
        val left = ((programme.startAt - windowStartMs).toFloat() / windowSpanMs).coerceIn(0f, 1f)
        val right = ((programme.endAt - windowStartMs).toFloat() / windowSpanMs).coerceIn(0f, 1f)
        EpgTimelineBlock(
            programme = programme,
            leftFraction = left,
            widthFraction = (right - left).coerceAtLeast(0f),
            state = epgTimelineProgrammeState(programme, nowMs),
        )
    }
}

/** 窗口内的刻度线：本地整点与半点，位置为窗口内占比 */
internal fun epgTimelineGridMarks(windowStartMs: Long, windowSpanMs: Long): List<EpgTimelineGridMark> {
    if (windowSpanMs <= 0L) return emptyList()

    val windowEndMs = windowStartMs + windowSpanMs
    val marks = mutableListOf<EpgTimelineGridMark>()
    var timeMs = localHalfHourStartMs(windowStartMs)
    while (timeMs <= windowEndMs) {
        if (timeMs >= windowStartMs) {
            marks += EpgTimelineGridMark(
                timeMs = timeMs,
                fraction = (timeMs - windowStartMs).toFloat() / windowSpanMs,
                isHour = isLocalHourStart(timeMs),
            )
        }
        timeMs += EPG_TIMELINE_GRID_MS
    }
    return marks
}

/** 位置所在节目：最后一个已开始且未结束的节目，容忍 XMLTV 中的重叠行 */
internal fun findEpgProgrammeAt(programmes: List<EpgProgramme>, timeMs: Long): EpgProgramme? =
    programmes.lastOrNull { it.startAt <= timeMs && it.endAt > timeMs }

internal sealed interface EpgTimelineSelectAction {
    /** 已播完的节目：从该节目开头开始回看 */
    data class PlayProgramme(val programme: EpgProgramme) : EpgTimelineSelectAction

    /** 正在播出的节目且处于时移：回到直播 */
    data object BackToLive : EpgTimelineSelectAction

    /** 尚未播出的节目 */
    data object NotAired : EpgTimelineSelectAction

    /** 无节目或无需动作 */
    data object None : EpgTimelineSelectAction
}

/** OK 键动作决策：历史节目从节目开头回看，直播节目且已时移则回直播，其余不动 */
internal fun resolveEpgTimelineSelectAction(
    programmes: List<EpgProgramme>,
    positionMs: Long,
    nowMs: Long,
): EpgTimelineSelectAction {
    val programme = findEpgProgrammeAt(programmes, positionMs) ?: return EpgTimelineSelectAction.None
    return when (epgTimelineProgrammeState(programme, nowMs)) {
        EpgTimelineProgrammeState.FUTURE -> EpgTimelineSelectAction.NotAired
        EpgTimelineProgrammeState.LIVE ->
            if (nowMs - positionMs > EPG_TIMELINE_LIVE_GAP_MS) EpgTimelineSelectAction.BackToLive
            else EpgTimelineSelectAction.None
        EpgTimelineProgrammeState.PAST -> EpgTimelineSelectAction.PlayProgramme(programme)
    }
}

/**
 * 播放控制界面的 EPG 时间轴：横轴为频道时间（epoch 毫秒）的节目带，替代普通进度条。
 *
 * 播放位置线与当前时刻线分离，两线之间即为可回看区间；左右键仍是 5 秒/长按 60 秒微调
 * seek（由父组件处理），OK 键的按节目跳转同样在父组件里通过 [resolveEpgTimelineSelectAction] 决策。
 */
@Composable
internal fun VideoPlayerControllerEpgTimeline(
    modifier: Modifier = Modifier,
    programmesProvider: () -> List<EpgProgramme> = { emptyList() },
    displayPositionProvider: () -> Long = { 0L },
    isFocused: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val programmes = programmesProvider()
    val displayPosition = displayPositionProvider()

    // 暂停/时移停住时播放位置不再变化，当前时刻线仍需每秒推进
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val windowStartMs = epgTimelineWindowStart(displayPosition)
    val windowSpanMs = EPG_TIMELINE_WINDOW_SPAN_MS
    val playheadFraction = ((displayPosition - windowStartMs).toFloat() / windowSpanMs).coerceIn(0f, 1f)
    val showNowLine = nowMs - displayPosition > EPG_TIMELINE_LIVE_GAP_MS
    val nowFraction = (nowMs - windowStartMs).toFloat() / windowSpanMs

    val todayLabel = stringResource(R.string.ui_epg_item_today)
    val tomorrowLabel = stringResource(R.string.ui_epg_item_tomorrow)
    val dayFormatter = remember { SimpleDateFormat("M/d", Locale.getDefault()) }
    val hourFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    // 播放位置每 50ms 更新一次，节目块/刻度/标签只在窗口变化或整秒推进时重算
    val blocks = remember(programmes, windowStartMs, nowMs / 1_000L) {
        buildEpgTimelineBlocks(programmes, windowStartMs, windowSpanMs, nowMs)
    }
    val gridMarks = remember(windowStartMs) { epgTimelineGridMarks(windowStartMs, windowSpanMs) }
    val hourLabels = remember(gridMarks) {
        gridMarks.filter { it.isHour }.map { it.fraction to hourFormatter.format(Date(it.timeMs)) }
    }
    val dateLabel = remember(windowStartMs, nowMs / 60_000L, todayLabel, tomorrowLabel) {
        epgTimelineDateLabel(
            windowStartMs = windowStartMs,
            windowEndMs = windowStartMs + windowSpanMs,
            nowMs = nowMs,
            todayLabel = todayLabel,
            tomorrowLabel = tomorrowLabel,
            dayFormatter = dayFormatter,
        )
    }

    val pastFill = dynamicCinema.surfaces.content.copy(alpha = 0.55f)
    val liveFill = dynamicCinema.surfaces.contentHigh
    val futureFill = dynamicCinema.surfaces.content.copy(alpha = 0.30f)
    val pastContent = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.62f)
    val liveContent = dynamicCinema.surfaces.overlayContent
    val futureContent = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.72f)
    val accentColor = MaterialTheme.colorScheme.primary
    val nowLineColor = MaterialTheme.colorScheme.error
    val gridHourColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val gridHalfColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
    val liveBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)
    val futureBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val bandBorderColor = if (isFocused) dynamicCinema.focus.border
    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val bandBorderWidth = if (isFocused) 2.dp else 1.dp
    val labelColor = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.62f)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val dateLabelReservePx = with(density) { EPG_TIMELINE_DATE_LABEL_RESERVE.toPx() }
        val labelTailReservePx = with(density) { EPG_TIMELINE_LABEL_TAIL_RESERVE.toPx() }
        val blockGapPx = with(density) { EPG_TIMELINE_BLOCK_GAP.toPx() }
        val minBlockWidthPx = with(density) { EPG_TIMELINE_MIN_BLOCK_WIDTH.toPx() }
        val minTitleWidthPx = with(density) { EPG_TIMELINE_MIN_TITLE_WIDTH.toPx() }

        Column {
            // 刻度标签行：常驻日期标签 + 整点刻度标签
            Box(modifier = Modifier.fillMaxWidth().height(EPG_TIMELINE_LABEL_HEIGHT)) {
                Text(
                    text = dateLabel,
                    modifier = Modifier.align(Alignment.CenterStart),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    maxLines = 1,
                )
                hourLabels.forEach { (fraction, label) ->
                    val xPx = widthPx * fraction
                    if (xPx < dateLabelReservePx || xPx > widthPx - labelTailReservePx) return@forEach
                    Text(
                        text = label,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset { IntOffset(xPx.roundToInt(), 0) },
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor,
                        maxLines = 1,
                    )
                }
            }

            // 节目带：刻度线在底层，节目块居中，播放位置线与当前时刻线在最上层
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EPG_TIMELINE_BAND_HEIGHT)
                    .clip(EPG_TIMELINE_BLOCK_SHAPE)
                    .border(bandBorderWidth, bandBorderColor, EPG_TIMELINE_BLOCK_SHAPE),
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    gridMarks.forEach { mark ->
                        val x = size.width * mark.fraction
                        drawLine(
                            color = if (mark.isHour) gridHourColor else gridHalfColor,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                }

                blocks.forEach { block ->
                    val xPx = widthPx * block.leftFraction + blockGapPx / 2
                    val widthPxOfBlock =
                        (widthPx * block.widthFraction - blockGapPx).coerceAtLeast(minBlockWidthPx)
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(xPx.roundToInt(), 0) }
                            .width(with(density) { widthPxOfBlock.toDp() })
                            .fillMaxHeight()
                            .padding(vertical = EPG_TIMELINE_BLOCK_VERTICAL_PADDING)
                            .background(
                                color = when (block.state) {
                                    EpgTimelineProgrammeState.PAST -> pastFill
                                    EpgTimelineProgrammeState.LIVE -> liveFill
                                    EpgTimelineProgrammeState.FUTURE -> futureFill
                                },
                                shape = EPG_TIMELINE_BLOCK_SHAPE,
                            )
                            .border(
                                width = 1.dp,
                                color = when (block.state) {
                                    EpgTimelineProgrammeState.PAST -> Color.Transparent
                                    EpgTimelineProgrammeState.LIVE -> liveBorderColor
                                    EpgTimelineProgrammeState.FUTURE -> futureBorderColor
                                },
                                shape = EPG_TIMELINE_BLOCK_SHAPE,
                            ),
                    ) {
                        if (block.state == EpgTimelineProgrammeState.LIVE) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(accentColor),
                            )
                        }
                        if (widthPxOfBlock >= minTitleWidthPx) {
                            Text(
                                text = block.programme.title,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = when (block.state) {
                                    EpgTimelineProgrammeState.PAST -> pastContent
                                    EpgTimelineProgrammeState.LIVE -> liveContent
                                    EpgTimelineProgrammeState.FUTURE -> futureContent
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                if (showNowLine && nowFraction in 0f..1f) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((widthPx * nowFraction - 1.dp.toPx()).roundToInt(), 0) }
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(nowLineColor.copy(alpha = 0.85f)),
                    )
                }

                Box(
                    modifier = Modifier
                        .offset { IntOffset((widthPx * playheadFraction - 1.dp.toPx()).roundToInt(), 0) }
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(accentColor),
                )
                Box(
                    modifier = Modifier
                        .offset { IntOffset((widthPx * playheadFraction - 4.dp.toPx()).roundToInt(), 0) }
                        .size(8.dp)
                        .background(accentColor, CircleShape),
                )
            }
        }
    }
}

/** 常驻日期标签：今天/明天带前缀，跨天窗口显示“起日 – 止日”，如“10/7 – 今天 10/8” */
private fun epgTimelineDateLabel(
    windowStartMs: Long,
    windowEndMs: Long,
    nowMs: Long,
    todayLabel: String,
    tomorrowLabel: String,
    dayFormatter: SimpleDateFormat,
): String {
    val startDayMs = localDayStartMs(windowStartMs)
    val endDayMs = localDayStartMs(windowEndMs - 1)
    val startLabel = relativeDayLabel(startDayMs, nowMs, todayLabel, tomorrowLabel, dayFormatter)
    if (startDayMs == endDayMs) return startLabel
    val endLabel = relativeDayLabel(endDayMs, nowMs, todayLabel, tomorrowLabel, dayFormatter)
    return "$startLabel – $endLabel"
}

private fun relativeDayLabel(
    dayStartMs: Long,
    nowMs: Long,
    todayLabel: String,
    tomorrowLabel: String,
    dayFormatter: SimpleDateFormat,
): String {
    val dayOffset = Math.round((dayStartMs - localDayStartMs(nowMs)).toDouble() / EPG_TIMELINE_DAY_MS).toInt()
    val dateText = dayFormatter.format(Date(dayStartMs))
    return when (dayOffset) {
        0 -> "$todayLabel $dateText"
        1 -> "$tomorrowLabel $dateText"
        else -> dateText
    }
}

private fun localDayStartMs(timeMs: Long): Long = Calendar.getInstance().apply {
    timeInMillis = timeMs
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** 本地时间下不晚于 [timeMs] 的最近一个半点时刻 */
private fun localHalfHourStartMs(timeMs: Long): Long = Calendar.getInstance().apply {
    timeInMillis = timeMs
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    set(Calendar.MINUTE, get(Calendar.MINUTE) / 30 * 30)
}.timeInMillis

private fun isLocalHourStart(timeMs: Long): Boolean =
    Calendar.getInstance().apply { timeInMillis = timeMs }.get(Calendar.MINUTE) == 0
