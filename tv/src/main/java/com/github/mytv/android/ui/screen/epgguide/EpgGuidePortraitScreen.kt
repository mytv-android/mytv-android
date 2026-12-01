@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.epgguide

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.OutlineText
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.material.VideoOverlayScrimDefaults
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.AppThemeBackdrop
import com.github.mytv.android.ui.screen.components.ProgrammeImage
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.epgguide.components.EPG_DATE_LABEL_FMT
import com.github.mytv.android.ui.screen.epgguide.components.EPG_NO_BLOCK
import com.github.mytv.android.ui.screen.epgguide.components.EPG_TIME_FMT
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideCatalog
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideGrid
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideGridMetrics
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideGridState
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideProgramDetail
import com.github.mytv.android.ui.screen.epgguide.components.EpgGuideSection
import com.github.mytv.android.ui.screen.epgguide.components.rememberEpgGuideGridStyle
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.AdaptivePanes
import com.github.mytv.android.ui.utils.LocalWindowLayout
import com.github.mytv.android.ui.utils.PaneSplit
import com.github.mytv.android.ui.utils.WindowLayout
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.rememberProgrammeClock
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.designsystem.Icon.Filled
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher

/**
 * 竖屏（手机界面）节目指南。大屏左右两栏时节目详情放右栏，否则弹窗。
 * 预览画面、顶栏、信息行、分组 chips、网格由 [EpgGuidePortraitTimeline] 按测量结果直接摆放（不走子组合）。
 */
@Composable
internal fun EpgGuidePortraitScreen(
    catalog: EpgGuideCatalog,
    grid: EpgGuideGridState,
    nav: EpgGuideNavigator,
    preview: EpgGuidePreview,
    dayStart: Long,
    availableDates: List<Long>,
    videoBackground: Boolean,
    actions: EpgGuideActions,
    detail: Pair<Channel, EpgProgramme>?,
    onDetailChange: (Pair<Channel, EpgProgramme>?) -> Unit,
    onBackPressed: () -> Unit,
    workerDispatcher: CoroutineDispatcher,
) {
    // 大屏左右两栏：节目详情不弹窗，放在右侧 400dp 栏；上下分（桌上姿态）沿用单栏 + 弹窗，对本页按单栏提供窗口布局
    val windowLayout = LocalWindowLayout.current
    val isSideBySide = windowLayout.split == PaneSplit.SIDE_BY_SIDE
    var datePopup by remember { mutableStateOf(false) }

    // 时间轴（画面、分组、网格）：各形态下都是 AdaptivePanes 的第一栏，同一个调用点，切换形态时播放器不重建
    val timeline: @Composable () -> Unit = {
        EpgGuidePortraitTimeline(
            catalog = catalog,
            grid = grid,
            nav = nav,
            preview = preview,
            dayStart = dayStart,
            availableDates = availableDates,
            videoBackground = videoBackground,
            actions = actions,
            datePopup = datePopup,
            onDatePopupChange = { datePopup = it },
            onBackPressed = onBackPressed,
            workerDispatcher = workerDispatcher,
        )
    }

    AppScreen(
        header = null,
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        CompositionLocalProvider(LocalWindowLayout provides if (isSideBySide) windowLayout else WindowLayout.SINGLE) {
            // 没有详情且没有折痕时时间轴铺满；有折痕时仍按折痕分栏，右栏留空
            AdaptivePanes(
                modifier = Modifier.fillMaxSize(),
                showSecond = detail != null,
                first = timeline,
                second = {
                    // 与弹窗同一个详情组件，在右栏顶部居中
                    Box(modifier = Modifier.fillMaxSize()) {
                        detail?.let { (detailChannel, detailProgramme) ->
                            EpgGuideProgramDetail(
                                modifier = Modifier.align(Alignment.TopCenter),
                                channel = detailChannel,
                                program = detailProgramme,
                                isReserved = actions.isReserved(detailChannel, detailProgramme),
                                onPlayback = actions.onPlayback,
                                onReserve = actions.onReserve,
                                onWatchLive = actions.onWatch,
                                onDismissRequest = { onDetailChange(null) },
                            )
                        }
                    }
                },
            )
        }
    }

    if (!isSideBySide) {
        detail?.let { (detailChannel, detailProgramme) ->
            SimplePopup(
                visibleProvider = { detail != null },
                onDismissRequest = { onDetailChange(null) },
                backgroundAlpha = 0.5f,
            ) {
                EpgGuideProgramDetail(
                    modifier = Modifier.align(Alignment.Center),
                    channel = detailChannel,
                    program = detailProgramme,
                    isReserved = actions.isReserved(detailChannel, detailProgramme),
                    onPlayback = actions.onPlayback,
                    onReserve = actions.onReserve,
                    onWatchLive = actions.onWatch,
                    onDismissRequest = { onDetailChange(null) },
                )
            }
        }
    }

    // 右栏显示详情时，返回先关掉详情；日期弹层打开时先关弹层（注册在页面之后，优先于页面返回）
    BackHandler(enabled = isSideBySide && detail != null) {
        onDetailChange(null)
    }
    BackHandler(enabled = datePopup) {
        datePopup = false
    }
}

private object PortraitId {
    const val Video = "video"
    const val Fallback = "fallback"
    const val Scrim = "scrim"
    const val VideoTap = "videoTap"
    const val TopBar = "topBar"
    const val Info = "info"
    const val Chips = "chips"
    const val Grid = "grid"
    const val Dismiss = "dismiss"
    const val Popup = "popup"
}

/** 竖屏各块的位置（px，相对时间轴栏左上角；栏本身在状态栏之下） */
private class PortraitGeometry(
    val video: IntRect,
    /** 画面在栏内可见部分的下沿 */
    val videoBottom: Int,
    val infoTop: Int,
    val chipsTop: Int,
    val gridTop: Int,
)

/**
 * 大预览窗（A）：顶栏下 16:9 圆角卡片（宽 ≤ 栏宽 − 32、高 ≤ 栏高 36%），信息行在卡片下方。
 * 视频做背景（B）：画面从状态栏下面铺起（cover 裁切），可见下沿 = min(栏宽 × 224/360, 栏高 42%)，
 * 信息行贴画面底部、压在底部渐变上。
 */
private fun Density.portraitGeometry(width: Int, height: Int, statusTop: Int, videoBackground: Boolean): PortraitGeometry {
    val infoHeight = 60.dp.roundToPx()
    val gap = 8.dp.roundToPx()
    val chipsBlock = 48.dp.roundToPx()
    return if (videoBackground) {
        val bottom = min(width * 224f / 360f, height * 0.42f).roundToInt()
        val videoHeight = statusTop + bottom
        val videoWidth = max(width, (videoHeight * 16f / 9f).roundToInt())
        val left = (width - videoWidth) / 2
        val chipsTop = bottom + gap
        PortraitGeometry(
            video = IntRect(left, -statusTop, left + videoWidth, bottom),
            videoBottom = bottom,
            infoTop = bottom - 12.dp.roundToPx() - infoHeight,
            chipsTop = chipsTop,
            gridTop = chipsTop + chipsBlock,
        )
    } else {
        val top = 68.dp.roundToPx()
        val cardWidth = min(width - 32.dp.roundToPx(), (height * 0.36f * 16f / 9f).roundToInt()).coerceAtLeast(0)
        val cardHeight = cardWidth * 9 / 16
        val left = (width - cardWidth) / 2
        val infoTop = top + cardHeight + gap
        val chipsTop = infoTop + infoHeight + gap
        PortraitGeometry(
            video = IntRect(left, top, left + cardWidth, top + cardHeight),
            videoBottom = top + cardHeight,
            infoTop = infoTop,
            chipsTop = chipsTop,
            gridTop = chipsTop + chipsBlock,
        )
    }
}

@Composable
private fun EpgGuidePortraitTimeline(
    catalog: EpgGuideCatalog,
    grid: EpgGuideGridState,
    nav: EpgGuideNavigator,
    preview: EpgGuidePreview,
    dayStart: Long,
    availableDates: List<Long>,
    videoBackground: Boolean,
    actions: EpgGuideActions,
    datePopup: Boolean,
    onDatePopupChange: (Boolean) -> Unit,
    onBackPressed: () -> Unit,
    workerDispatcher: CoroutineDispatcher,
) {
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    // 网格在页面底色上：视频做背景时也不去掉节目块底色
    val gridStyle = rememberEpgGuideGridStyle(bare = false)
    val tokens = LocalDynamicCinemaTokens.current
    val hasPicture by remember(preview) { derivedStateOf { preview.hasPicture() } }
    val onPicture = videoBackground && hasPicture
    // 主题背景兜底按整窗尺寸铺（与窗口级主题背景对齐），绘制时只留画面区域
    val fallbackClip = remember { IntArray(1) }
    val popupRequester = remember { FocusRequester() }
    val selectedChannel: () -> Channel? = { catalog.rows.getOrNull(grid.focusRow)?.channel }

    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            Box(Modifier.layoutId(PortraitId.Video)) {
                EpgGuideVideo(
                    preview = preview,
                    shape = if (videoBackground) RectangleShape else RoundedCornerShape(16.dp),
                    background = if (videoBackground) Color.Transparent else Color.Black,
                    placement = { constraints -> IntRect(0, 0, constraints.maxWidth, constraints.maxHeight) },
                    showDisabledHint = !videoBackground,
                )
            }
            if (videoBackground && !hasPicture) {
                Box(
                    Modifier
                        .layoutId(PortraitId.Fallback)
                        .drawWithContent {
                            clipRect(bottom = fallbackClip[0].toFloat()) { this@drawWithContent.drawContent() }
                        },
                ) {
                    AppThemeBackdrop(cacheImage = true)
                }
            }
            if (onPicture) {
                VideoOverlayScrim(edge = VideoOverlayEdge.Bottom, modifier = Modifier.layoutId(PortraitId.Scrim))
            }
            // 点画面：全屏播放选中的频道
            Box(
                Modifier
                    .layoutId(PortraitId.VideoTap)
                    .handleKeyEvents(onSelect = { selectedChannel()?.let(actions.onWatch) }),
            )
            PortraitTopBar(
                modifier = Modifier.layoutId(PortraitId.TopBar),
                onPicture = onPicture,
                onBackPressed = onBackPressed,
            )
            PortraitInfoRow(
                modifier = Modifier.layoutId(PortraitId.Info),
                catalog = catalog,
                grid = grid,
                nav = nav,
                dayStart = dayStart,
                content = if (videoBackground) tokens.videoOverlay.content else MaterialTheme.colorScheme.onSurface,
                contentVariant = if (videoBackground) tokens.videoOverlay.contentVariant else MaterialTheme.colorScheme.onSurfaceVariant,
                trackColor = if (videoBackground) tokens.videoOverlay.track else MaterialTheme.colorScheme.outlineVariant,
                actions = actions,
            )
            PortraitSectionChips(
                modifier = Modifier.layoutId(PortraitId.Chips),
                catalog = catalog,
                grid = grid,
                onSelect = nav::scrollToSection,
            )
            Box(Modifier.layoutId(PortraitId.Grid)) {
                EpgGuideGrid(
                    state = grid,
                    catalog = catalog,
                    dayStart = dayStart,
                    metrics = EpgGuideGridMetrics.Portrait,
                    style = gridStyle,
                    showFocus = { true },
                    dateLabel = {
                        PortraitDateLabel(dayStart = dayStart, onClick = { onDatePopupChange(true) })
                    },
                    // 第一次点选中（预览 600ms 后切台），再点同一块打开详情；长按直接打开详情
                    onCellTap = { row, start ->
                        if (row == grid.focusRow && start == grid.focusStart) {
                            if (start == EPG_NO_BLOCK) {
                                catalog.rows.getOrNull(row)?.channel?.let(actions.onWatch)
                            } else {
                                actions.onDetail(row, start)
                            }
                        } else {
                            nav.select(row, start)
                        }
                    },
                    onCellLongPress = { row, start ->
                        nav.select(row, start)
                        actions.onDetail(row, start)
                    },
                    modifier = Modifier.fillMaxSize(),
                    workerDispatcher = workerDispatcher,
                )
            }
            if (datePopup) {
                Box(
                    Modifier
                        .layoutId(PortraitId.Dismiss)
                        .clickableNoIndication { onDatePopupChange(false) },
                )
                EpgGuideDatePopup(
                    modifier = Modifier.layoutId(PortraitId.Popup).width(170.dp),
                    dates = availableDates,
                    selectedDay = dayStart,
                    focusRequester = popupRequester,
                    onSelect = { day ->
                        onDatePopupChange(false)
                        actions.onDateSelected(day)
                    },
                    onClose = { onDatePopupChange(false) },
                    highlightSelected = true,
                )
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val geometry = portraitGeometry(width, height, statusTop, videoBackground)
        val side = 16.dp.roundToPx()
        fun find(id: String) = measurables.firstOrNull { it.layoutId == id }
        fun fixed(w: Int, h: Int) = Constraints.fixed(w.coerceAtLeast(0), h.coerceAtLeast(0))

        val video = find(PortraitId.Video)?.measure(fixed(geometry.video.width, geometry.video.height))
        fallbackClip[0] = statusTop + geometry.videoBottom
        val fallback = find(PortraitId.Fallback)?.measure(fixed(width, statusTop + height + navBottom))
        val scrimHeight = 60.dp.roundToPx() + 12.dp.roundToPx() + VideoOverlayScrimDefaults.VerticalExtent.roundToPx()
        val scrim = find(PortraitId.Scrim)?.measure(fixed(width, scrimHeight))
        val tapRect = if (videoBackground) IntRect(0, 0, width, geometry.videoBottom) else geometry.video
        val tap = find(PortraitId.VideoTap)?.measure(fixed(tapRect.width, tapRect.height))
        val topBar = find(PortraitId.TopBar)?.measure(fixed(width, 64.dp.roundToPx()))
        val info = find(PortraitId.Info)?.measure(fixed(width - side * 2, 60.dp.roundToPx()))
        val chips = find(PortraitId.Chips)?.measure(fixed(width, 40.dp.roundToPx()))
        val gridPlaceable = find(PortraitId.Grid)?.measure(fixed(width - side, height - geometry.gridTop))
        val dismiss = find(PortraitId.Dismiss)?.measure(fixed(width, height))
        val popup = find(PortraitId.Popup)?.measure(Constraints(maxWidth = width, maxHeight = height))

        layout(width, height) {
            video?.placeRelative(geometry.video.left, geometry.video.top)
            fallback?.placeRelative(0, -statusTop)
            scrim?.placeRelative(0, geometry.videoBottom - scrimHeight)
            tap?.placeRelative(tapRect.left, tapRect.top)
            topBar?.placeRelative(0, 0)
            info?.placeRelative(side, geometry.infoTop)
            chips?.placeRelative(0, geometry.chipsTop)
            gridPlaceable?.placeRelative(side, geometry.gridTop)
            dismiss?.placeRelative(0, 0)
            popup?.placeRelative(side, geometry.gridTop + 30.dp.roundToPx())
        }
    }
}

/** 顶栏：返回、标题、时钟。压在画面上时白字 + 半透明黑描边，否则跟随主题 */
@Composable
private fun PortraitTopBar(
    modifier: Modifier,
    onPicture: Boolean,
    onBackPressed: () -> Unit,
) {
    val color = if (onPicture) Color.White else MaterialTheme.colorScheme.onSurface
    val outline = if (onPicture) Color.Black.copy(alpha = 0.45f) else Color.Transparent
    val clock = rememberProgrammeClock()
    val timeText by remember(clock) { derivedStateOf { EPG_TIME_FMT.format(clock.value) } }
    Row(
        modifier = modifier.padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PortraitPressable(
            modifier = Modifier.size(48.dp),
            corners = Corners.all(24.dp),
            color = Color.Transparent,
            contentColor = color,
            onClick = onBackPressed,
            contentAlignment = Alignment.Center,
        ) {
            OutlinedIcon(res = Filled.ArrowBackRes, tint = color, outline = outline, size = 24.dp)
        }
        OutlineText(
            text = stringResource(R.string.ui_dashboard_module_epg_guide),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            modifier = Modifier.weight(1f),
            color = color,
            outlineColor = outline,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        OutlineText(
            text = timeText,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = color,
            outlineColor = outline,
            maxLines = 1,
        )
    }
}

/** 图标 + 四向 1dp 描边（描边色透明时等于普通图标） */
@Composable
private fun OutlinedIcon(@DrawableRes res: Int, tint: Color, outline: Color, size: Dp) {
    val painter = painterResource(res)
    Box(
        Modifier
            .size(size)
            .drawWithCache {
                val iconSize = Size(this.size.width, this.size.height)
                val step = 1.dp.toPx()
                val outlineFilter = ColorFilter.tint(outline)
                val tintFilter = ColorFilter.tint(tint)
                onDrawBehind {
                    if (outline.alpha > 0f) {
                        for ((dx, dy) in OUTLINE_OFFSETS) {
                            translate(dx * step, dy * step) {
                                with(painter) { draw(iconSize, colorFilter = outlineFilter) }
                            }
                        }
                    }
                    with(painter) { draw(iconSize, colorFilter = tintFilter) }
                }
            },
    )
}

private val OUTLINE_OFFSETS = listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)

/** 信息行：节目图 80×45（没有就收起）+ 频道名 / 标题 / 时间行 + 右侧 40dp 圆形主按钮 */
@Composable
private fun PortraitInfoRow(
    modifier: Modifier,
    catalog: EpgGuideCatalog,
    grid: EpgGuideGridState,
    nav: EpgGuideNavigator,
    dayStart: Long,
    content: Color,
    contentVariant: Color,
    trackColor: Color,
    actions: EpgGuideActions,
) {
    val row = catalog.rows.getOrNull(grid.focusRow)
    val program = row?.let { nav.programAt(it.index, grid.focusStart) }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val icon = program?.icon
        var iconFailed by remember(icon) { mutableStateOf(false) }
        if (icon != null && !iconFailed) {
            ProgrammeImage(
                url = icon,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.size(width = 80.dp, height = 45.dp),
                onError = { iconFailed = true },
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = row?.channel?.name.orEmpty(),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = contentVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = program?.title ?: stringResource(R.string.ui_no_program),
                modifier = Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (program == null) contentVariant else content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.padding(top = 4.dp)) {
                if (program != null) {
                    EpgGuideMetaRow(
                        program = program,
                        dayStart = dayStart,
                        compact = true,
                        color = contentVariant,
                        trackColor = trackColor,
                        progressColor = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (row != null) {
            PortraitPrimaryButton(channel = row.channel, program = program, actions = actions)
        }
    }
}

/** 正在播 / 没有节目 = 播放，已播且能回看 = 回看，未播 = 预约（已预约显示 ✓）；已播不能回看不显示 */
@Composable
private fun PortraitPrimaryButton(
    channel: Channel,
    program: EpgProgramme?,
    actions: EpgGuideActions,
) {
    val now by rememberProgrammeClock(program?.startAt, program?.endAt)
    val isPast = program != null && program.endAt <= now
    val isFuture = program != null && program.startAt > now
    val canPlayback = isPast && channel.lineList.any { it.supportPlayback }
    val reserved = program != null && isFuture && actions.isReserved(channel, program)
    val icon = when {
        isFuture -> if (reserved) Filled.CheckRes else Filled.AddRes
        isPast -> if (canPlayback) Filled.RestartAltRes else null
        else -> Filled.PlayArrowRes
    } ?: return
    val description = stringResource(
        when {
            isFuture -> if (reserved) R.string.ui_epg_guide_reserve_cancel else R.string.ui_epg_guide_reserve
            isPast -> R.string.ui_epg_guide_playback
            else -> R.string.ui_epg_guide_play_now
        }
    )
    PortraitPressable(
        modifier = Modifier
            .size(40.dp)
            .semantics { contentDescription = description },
        corners = Corners.all(20.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        onClick = {
            when {
                program == null || (!isPast && !isFuture) -> actions.onWatch(channel)
                isPast -> actions.onPlayback(channel, program)
                else -> actions.onReserve(channel, program)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** 分组 chips：列表的目录。已选跟随列表滚动位置，点按滚到该分组 */
@Composable
private fun PortraitSectionChips(
    modifier: Modifier,
    catalog: EpgGuideCatalog,
    grid: EpgGuideGridState,
    onSelect: (EpgGuideSection) -> Unit,
) {
    val selected by remember(catalog) {
        derivedStateOf { catalog.sectionAtItem(grid.listState.firstVisibleItemIndex) }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(selected, catalog) {
        val index = selected?.index ?: return@LaunchedEffect
        listState.animateScrollToItem((index - 1).coerceAtLeast(0))
    }
    LazyRow(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(
            items = catalog.sections,
            key = { it.key },
            contentType = { "section" },
        ) { section ->
            PortraitSectionChip(
                section = section,
                selected = section == selected,
                onClick = { onSelect(section) },
            )
        }
    }
}

@Composable
private fun PortraitSectionChip(
    section: EpgGuideSection,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    PortraitPressable(
        modifier = Modifier.height(40.dp),
        corners = Corners.all(12.dp),
        pressedCorners = Corners.all(12.dp),
        color = if (selected) dynamicCinema.state.selected else Color.Transparent,
        contentColor = if (selected) dynamicCinema.state.onSelected else MaterialTheme.colorScheme.onSurface,
        onClick = onClick,
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (selected) {
                Icon(
                    painter = painterResource(Filled.CheckRes),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            } else if (section.isFavorites) {
                Icon(
                    painter = painterResource(Filled.FavoriteRes),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = LocalContentColor.current.copy(alpha = 0.74f),
                )
            }
            Text(
                text = section.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 网格左上角的日期下拉：「今天 ▾」/「11/07 ▾」，点开日期弹层 */
@Composable
private fun PortraitDateLabel(dayStart: Long, onClick: () -> Unit) {
    val todayText = stringResource(R.string.ui_epg_item_today)
    val label = remember(dayStart, todayText) {
        if (startOfLocalDay(System.currentTimeMillis()) == dayStart) todayText else EPG_DATE_LABEL_FMT.format(dayStart)
    }
    val color = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .handleKeyEvents(onSelect = onClick)
            .padding(start = 4.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = color,
            maxLines = 1,
        )
        Icon(
            painter = painterResource(Filled.KeyboardArrowDownRes),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = color,
        )
    }
}
