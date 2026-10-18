package com.github.mytv.android.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.R
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.isPortraitLayout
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

private val EPG_TIMELINE_LABEL_HEIGHT = 20.dp
private val EPG_TIMELINE_BAND_HEIGHT = 48.dp
private val EPG_TIMELINE_MIN_TITLE_WIDTH = 56.dp
private val EPG_TIMELINE_DATE_LABEL_RESERVE = 88.dp
private val EPG_TIMELINE_LABEL_TAIL_RESERVE = 44.dp

/** 正在播出节目的顶部强调条（带一层柔光），高度即这里的两倍左右 */
private val EPG_TIMELINE_LIVE_BAR_HEIGHT = 3.dp

/** 正在播出节目的已播进度线，贴在带底 */
private val EPG_TIMELINE_PROGRESS_HEIGHT = 3.dp

/** 播放位置上的圆点与微调 seek 时的时间牌 */
private val EPG_TIMELINE_KNOB_SIZE = 10.dp
private val EPG_TIMELINE_PLAYHEAD_CHIP_WIDTH = 46.dp
private val EPG_TIMELINE_PLAYHEAD_CHIP_HEIGHT = 18.dp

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

/** 触屏位置换算成时刻：[fraction] 是横向位置占时间轴宽度的比例 */
internal fun epgTimelineTimeAt(windowStartMs: Long, fraction: Float): Long =
    windowStartMs + (fraction.coerceIn(0f, 1f).toDouble() * EPG_TIMELINE_WINDOW_SPAN_MS).toLong()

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

/**
 * OK 键 / 触屏点选的动作决策：历史节目从节目开头回看，直播节目且已时移则回直播，其余不动。
 * [targetMs] 定位要操作的节目：OK 键就是播放位置，点选是点中的位置；是否已时移始终按播放位置 [positionMs] 判断。
 */
internal fun resolveEpgTimelineSelectAction(
    programmes: List<EpgProgramme>,
    positionMs: Long,
    nowMs: Long,
    targetMs: Long = positionMs,
): EpgTimelineSelectAction {
    val programme = findEpgProgrammeAt(programmes, targetMs) ?: return EpgTimelineSelectAction.None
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
 * 视觉走"极简刻度"方向：不铺底色，只保留文字、细分割线与一条基线；
 * 正在播出的节目用顶部强调条 + 底部已播进度线表示，播放位置是贯穿整带的竖线与圆点。
 * 左右键仍是 5 秒/长按 60 秒微调 seek（由父组件处理），OK 键的按节目跳转同样在父组件里
 * 通过 [resolveEpgTimelineSelectAction] 决策。
 * 触屏 / 空鼠：横向拖动按手指位置预览（[onScrub]），松手由父组件决定是否 seek（[onScrubEnd]）；
 * 点一下把点中的时刻交给 [onTap]，由父组件按点中的节目处理。拖动期间窗口不跟随，手指下的时刻才稳定。
 */
@Composable
internal fun VideoPlayerControllerEpgTimeline(
    modifier: Modifier = Modifier,
    programmesProvider: () -> List<EpgProgramme> = { emptyList() },
    displayPositionProvider: () -> Long = { 0L },
    isFocused: Boolean = false,
    /** 正在左右微调 seek（有未生效的 seek 目标）时，播放位置上显示时间牌 */
    isSeeking: Boolean = false,
    onScrub: (Long) -> Unit = {},
    /** 拖动结束：正常松手为 true，被取消为 false */
    onScrubEnd: (Boolean) -> Unit = {},
    onTap: (Long) -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val programmes = programmesProvider()
    // 播放位置每 50ms 更新一次；组合期不直接读原始值（会让整条时间轴逐帧重组），
    // 只读派生量（窗口起点、是否时移、seek 时间牌文本），连续量在布局/绘制阶段读取。
    val currentPositionProvider by rememberUpdatedState(displayPositionProvider)
    val currentOnScrub by rememberUpdatedState(onScrub)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val currentOnTap by rememberUpdatedState(onTap)

    // 暂停/时移停住时播放位置不再变化，当前时刻线仍需每秒推进
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    // 拖动期间窗口钉在开始拖动时的位置，否则窗口跟着预览位置平移，手指下的时刻一直在变
    var dragWindowStartMs by remember { mutableStateOf<Long?>(null) }
    // 窗口起点按 15 分钟网格吸附，派生后只在跨格时重组
    val snappedWindowStartMs by remember {
        derivedStateOf { epgTimelineWindowStart(currentPositionProvider()) }
    }
    val windowStartMs = dragWindowStartMs ?: snappedWindowStartMs
    val currentWindowStartMs by rememberUpdatedState(windowStartMs)
    val windowSpanMs = EPG_TIMELINE_WINDOW_SPAN_MS
    val showNowLine by remember {
        derivedStateOf { nowMs - currentPositionProvider() > EPG_TIMELINE_LIVE_GAP_MS }
    }
    val nowFraction = (nowMs - windowStartMs).toFloat() / windowSpanMs

    val todayLabel = stringResource(R.string.ui_epg_item_today)
    val tomorrowLabel = stringResource(R.string.ui_epg_item_tomorrow)
    val dayFormatter = remember { SimpleDateFormat("M/d", Locale.getDefault()) }
    val hourFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    // seek 时间牌文本按分钟粒度变化
    val chipText by remember {
        derivedStateOf { hourFormatter.format(Date(currentPositionProvider())) }
    }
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

    // 横屏在视频浮层上：文字、强调色取 videoOverlay（与浮层渐变同一套主题色）；
    // 竖屏在底部弹层里，跟随弹层配色。“现在”线保持 error。
    val inOverlay = !isPortraitLayout()
    val overlay = dynamicCinema.videoOverlay
    val colorScheme = MaterialTheme.colorScheme
    val baseContent = if (inOverlay) overlay.content else colorScheme.onSurface
    val accentColor = if (inOverlay) overlay.accent else colorScheme.primary
    val trackColor = if (inOverlay) overlay.track else colorScheme.outlineVariant
    val pastContent = baseContent.copy(alpha = 0.55f)
    val liveContent = accentColor
    val futureContent = baseContent.copy(alpha = 0.74f)
    val accentHalo = accentColor.copy(alpha = 0.22f)
    val progressColor = baseContent.copy(alpha = 0.55f)
    val nowLineColor = colorScheme.error.copy(alpha = 0.75f)
    val dividerColor = trackColor
    val dottedColor = trackColor
    val focusUnderlineColor = if (inOverlay) overlay.focus.container else dynamicCinema.focus.container
    val playheadHaloColor = baseContent.copy(alpha = 0.18f)
    val playheadColor = baseContent
    // 柔光渐变只依赖颜色，提前构建；原实现每次绘制都新建 Brush + Shader
    val playheadHaloBrush = remember(playheadHaloColor) {
        Brush.verticalGradient(
            colors = listOf(Color.Transparent, playheadHaloColor, Color.Transparent),
        )
    }
    val knobRingColor = if (inOverlay) overlay.scrim else colorScheme.surface
    val labelColor = baseContent.copy(alpha = 0.74f)
    val dateColor = baseContent.copy(alpha = 0.74f)
    val playheadChipContentColor = colorScheme.onPrimary

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    currentOnTap(epgTimelineTimeAt(currentWindowStartMs, offset.x / size.width))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragWindowStartMs = currentWindowStartMs },
                    onDragEnd = {
                        dragWindowStartMs = null
                        currentOnScrubEnd(true)
                    },
                    onDragCancel = {
                        dragWindowStartMs = null
                        currentOnScrubEnd(false)
                    },
                ) { change, _ ->
                    change.consume()
                    currentOnScrub(epgTimelineTimeAt(currentWindowStartMs, change.position.x / size.width))
                }
            },
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val dateLabelReservePx = with(density) { EPG_TIMELINE_DATE_LABEL_RESERVE.toPx() }
        val labelTailReservePx = with(density) { EPG_TIMELINE_LABEL_TAIL_RESERVE.toPx() }
        val minTitleWidthPx = with(density) { EPG_TIMELINE_MIN_TITLE_WIDTH.toPx() }

        Column {
            // 刻度标签行：常驻日期标签 + 整点刻度标签
            Box(modifier = Modifier.fillMaxWidth().height(EPG_TIMELINE_LABEL_HEIGHT)) {
                Text(
                    text = dateLabel,
                    modifier = Modifier.align(Alignment.CenterStart),
                    style = MaterialTheme.typography.labelLarge,
                    color = dateColor,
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
                        style = MaterialTheme.typography.labelMedium,
                        color = labelColor,
                        maxLines = 1,
                    )
                }
            }

            // 节目带：极简刻度——只有基线、细分割线与文字；正在播出用强调条和进度线区分
            Box(modifier = Modifier.fillMaxWidth().height(EPG_TIMELINE_BAND_HEIGHT)) {
                // 顶部基线
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(trackColor),
                )

                blocks.forEachIndexed { index, block ->
                    val xPx = widthPx * block.leftFraction
                    val widthPxOfBlock = widthPx * block.widthFraction
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(xPx.roundToInt(), 0) }
                            .width(with(density) { widthPxOfBlock.toDp() })
                            .fillMaxHeight(),
                    ) {
                        // 块之间的细分割线（最后一个块不画）
                        if (index < blocks.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(dividerColor),
                            )
                        }
                        when (block.state) {
                            EpgTimelineProgrammeState.LIVE -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(EPG_TIMELINE_LIVE_BAR_HEIGHT * 2)
                                        .background(accentHalo),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(EPG_TIMELINE_LIVE_BAR_HEIGHT)
                                        .background(accentColor),
                                )
                                // 已播进度线：宽度随播放位置连续变化，在绘制阶段读取原始位置，
                                // 避免每 50ms 触发一次布局
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(bottom = 3.dp)
                                        .fillMaxWidth()
                                        .height(EPG_TIMELINE_PROGRESS_HEIGHT)
                                        .drawBehind {
                                            val span = (block.programme.endAt - block.programme.startAt)
                                                .toFloat()
                                            val progress = if (span > 0f) {
                                                ((currentPositionProvider() - block.programme.startAt)
                                                    .toFloat() / span).coerceIn(0f, 1f)
                                            } else {
                                                0f
                                            }
                                            drawRect(
                                                color = progressColor,
                                                size = Size(size.width * progress, size.height),
                                            )
                                        },
                                )
                            }
                            EpgTimelineProgrammeState.FUTURE -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .drawBehind {
                                            drawLine(
                                                color = dottedColor,
                                                start = Offset(0f, size.height / 2),
                                                end = Offset(size.width, size.height / 2),
                                                strokeWidth = size.height,
                                                pathEffect = PathEffect.dashPathEffect(
                                                    floatArrayOf(2f, 5f),
                                                ),
                                            )
                                        },
                                )
                            }
                            EpgTimelineProgrammeState.PAST -> Unit
                        }
                        if (widthPxOfBlock >= minTitleWidthPx) {
                            Text(
                                text = block.programme.title,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 14.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (block.state == EpgTimelineProgrammeState.LIVE)
                                    FontWeight.SemiBold else null,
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
                    val nowX = widthPx * nowFraction
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((nowX - 0.75.dp.toPx()).roundToInt(), 0) }
                            .width(1.5.dp)
                            .fillMaxHeight()
                            .background(nowLineColor),
                    )
                }

                // 播放位置：柔光 + 主竖线贯穿整带，顶端圆点；微调 seek 时圆点换成时间牌
                // 位置连续变化，x 坐标在摆放阶段读取原始值，不触发重组
                fun playheadFraction(): Float =
                    ((currentPositionProvider() - windowStartMs).toFloat() / windowSpanMs)
                        .coerceIn(0f, 1f)

                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(((widthPx * playheadFraction()) - 3.dp.toPx()).roundToInt(), 0)
                        }
                        .width(6.dp)
                        .fillMaxHeight()
                        .drawBehind { drawRect(brush = playheadHaloBrush) },
                )
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(((widthPx * playheadFraction()) - 1.25.dp.toPx()).roundToInt(), 0)
                        }
                        .width(2.5.dp)
                        .fillMaxHeight()
                        .background(playheadColor, RoundedCornerShape(2.dp)),
                )
                if (isSeeking) {
                    val chipWidthPx = with(density) { EPG_TIMELINE_PLAYHEAD_CHIP_WIDTH.toPx() }
                    Box(
                        modifier = Modifier
                            .offset {
                                val playheadX = widthPx * playheadFraction()
                                val chipLeftPx = (playheadX - chipWidthPx / 2)
                                    .coerceIn(0f, (widthPx - chipWidthPx).coerceAtLeast(0f))
                                IntOffset(chipLeftPx.roundToInt(), 3.dp.toPx().roundToInt())
                            }
                            .width(EPG_TIMELINE_PLAYHEAD_CHIP_WIDTH)
                            .height(EPG_TIMELINE_PLAYHEAD_CHIP_HEIGHT)
                            .background(
                                accentColor,
                                RoundedCornerShape(EPG_TIMELINE_PLAYHEAD_CHIP_HEIGHT / 2),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = chipText,
                            style = MaterialTheme.typography.labelMedium,
                            color = playheadChipContentColor,
                            maxLines = 1,
                        )
                    }
                } else {
                    val knobBox = EPG_TIMELINE_KNOB_SIZE + 6.dp
                    Box(
                        modifier = Modifier
                            .offset {
                                val playheadX = widthPx * playheadFraction()
                                IntOffset(
                                    (playheadX - knobBox.toPx() / 2).roundToInt(),
                                    (-knobBox.toPx() / 2).roundToInt(),
                                )
                            }
                            .size(knobBox)
                            .background(knobRingColor, CircleShape)
                            .padding(3.dp)
                            .background(accentColor, CircleShape),
                    )
                }

                // 聚焦提示：带底一条主题色下划线（极简设计不套外框）
                if (isFocused) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(focusUnderlineColor),
                    )
                }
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
