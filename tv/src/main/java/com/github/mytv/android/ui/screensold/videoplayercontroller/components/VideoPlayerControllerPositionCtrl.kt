package com.github.mytv.android.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider as M3Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Slider
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerControllerPositionCtrl(
    modifier: Modifier = Modifier,
    currentPositionProvider: () -> Long = { 0L },
    durationProvider: () -> Pair<Long, Long> = { 0L to 0L },
    seekToPositionProvider: () -> Long? = { null },
    isPlayingProvider: () -> Boolean = { true },
    epgTimelineProgrammesProvider: () -> List<EpgProgramme>? = { null },
    onPlayProgramme: ((EpgProgramme) -> Unit)? = null,
    onBackToLive: (() -> Unit)? = null,
    seekTo: (Long) -> Unit = {},
    onDown: (() -> Unit)? = null,
) {
    val duration = durationProvider()
    var realDuration by remember { mutableStateOf(duration) }
    var sliderDuration by remember { mutableStateOf(duration) }
    if (duration != realDuration && duration.second != -1L) {
        realDuration = duration
        sliderDuration = duration
    }
    LaunchedEffect(duration.second) {
        // 直播/虚拟内容的最新时间始终推进；暂停时单独冻结 Slider 右端点，
        // 避免播放位置不动而值域持续增大导致滑块向左漂移。
        while (duration.second == -1L) {
            val latestDuration = durationProvider().copy(second = System.currentTimeMillis())
            realDuration = latestDuration
            if (isPlayingProvider() || sliderDuration.second == -1L) {
                sliderDuration = latestDuration
            }
            delay(500)
        }
    }
    VideoPlayerControllerPositionProgress(
        modifier = Modifier.padding(start = 10.dp),
        currentPositionProvider = currentPositionProvider,
        durationProvider = { realDuration },
        sliderEndProvider = { sliderDuration.second },
        isDynamicDuration = duration.second == -1L,
        seekToPositionProvider = seekToPositionProvider,
        epgTimelineProgrammesProvider = epgTimelineProgrammesProvider,
        onPlayProgramme = onPlayProgramme,
        onBackToLive = onBackToLive,
        onProcessUpdate = { progress -> seekTo(progress) },
        onDown = onDown,
    )
}

@Composable
private fun VideoPlayerControllerPositionProgress(
    modifier: Modifier = Modifier,
    currentPositionProvider: () -> Long = { 0L },
    durationProvider: () -> Pair<Long, Long> = { 0L to 0L },
    sliderEndProvider: () -> Long = { 0L },
    isDynamicDuration: Boolean = false,
    seekToPositionProvider: () -> Long? = { null },
    epgTimelineProgrammesProvider: () -> List<EpgProgramme>? = { null },
    onPlayProgramme: ((EpgProgramme) -> Unit)? = null,
    onBackToLive: (() -> Unit)? = null,
    onProcessUpdate: (Long) -> Unit = {},
    onDown: (() -> Unit)? = null,
) {
    val currentPositionProviderState by rememberUpdatedState(currentPositionProvider)
    val currentSeekToProvider by rememberUpdatedState(seekToPositionProvider)
    val duration = durationProvider()
    val seekToPosition = seekToPositionProvider()
    val epgProgrammes = epgTimelineProgrammesProvider()
    val notAiredText = stringResource(R.string.ui_player_epg_timeline_not_aired)
    val focusManager = LocalFocusManager.current

    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    // 触屏拖动 EPG 时间轴时的预览位置：松手才交给 pendingSeek，走与按键相同的 seek 流程
    var scrubPosition by remember { mutableStateOf<Long?>(null) }
    var isTimelineFocused by remember { mutableStateOf(false) }
    // 播放位置每 50ms 更新一次；这里收敛为单个派生状态，组合期不再直接读原始位置，
    // 文本/滑杆只在数值真正变化的部分重组，时间轴在布局/绘制阶段读取。
    val displayState = remember {
        derivedStateOf {
            scrubPosition ?: pendingSeek ?: currentSeekToProvider() ?: currentPositionProviderState()
        }
    }
    val isInteracting = scrubPosition != null || pendingSeek != null || seekToPosition != null

    var frozenDuration by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    if (isInteracting && frozenDuration == null) frozenDuration = duration
    if (!isInteracting) frozenDuration = null

    val (startMs, frozenEndMs) = frozenDuration ?: duration
    // 交互期间固定时长内容冻结原边界；直播内容的文本仍显示最新时间，
    // Slider 则使用播放中更新、暂停时冻结的独立边界。
    val latestEndMs = if (isDynamicDuration) duration.second else frozenEndMs

    fun sliderBounds(): ControllerSliderBounds = resolveControllerSliderBounds(
        displayPosition = displayState.value,
        latestEnd = latestEndMs,
        sliderEnd = sliderEndProvider(),
        isDynamicDuration = isDynamicDuration,
    )

    LaunchedEffect(pendingSeek) {
        val pos = pendingSeek ?: return@LaunchedEffect
        delay(500)
        onProcessUpdate(pos)
        // 播放位置到达目标附近就提前结束 pendingSeek（原为逐帧重组时检查），否则 5s 后超时清除
        var waited = 0L
        while (waited < 5_000L) {
            delay(200)
            waited += 200
            if (currentSeekToProvider() == null &&
                kotlin.math.abs(currentPositionProviderState() - pos) < 3000L
            ) {
                break
            }
        }
        if (pendingSeek == pos) pendingSeek = null
    }

    fun runSelectAction(action: EpgTimelineSelectAction) {
        when (action) {
            is EpgTimelineSelectAction.PlayProgramme -> onPlayProgramme?.invoke(action.programme)
            EpgTimelineSelectAction.BackToLive -> onBackToLive?.invoke()
            EpgTimelineSelectAction.NotAired -> Snackbar.show(notAiredText)
            EpgTimelineSelectAction.None -> Unit
        }
    }

    val isPortrait = isPortraitLayout()
    // 时间文本按秒粒度变化：用派生状态去重，播放位置 50ms 一次的更新不再触发文本重组
    val positionText by remember {
        derivedStateOf { PLAYER_POSITION_TIME_FMT.format(displayState.value) }
    }
    // 结束时间 = max(播放位置, 最新时刻)，与 resolveControllerSliderBounds 的 latestEnd 一致
    val endText by remember(latestEndMs) {
        derivedStateOf { PLAYER_POSITION_TIME_FMT.format(max(displayState.value, latestEndMs)) }
    }
    val controlModifier = modifier
        // 在 Slider 之前拦截左右方向键并自行步进 pendingSeek，
        // 屏蔽 Material3 Slider 自带的遥控步进（它会与 pendingSeek/seekToPosition
        // 去抖动逻辑冲突，导致第二次 seek 弹回到第一次的目标位置）。
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val isLeft = it.key == Key.DirectionLeft
            val isRight = it.key == Key.DirectionRight
            if (!isLeft && !isRight) return@onPreviewKeyEvent false
            val hi = max(startMs, sliderBounds().latestEnd)
            val base = pendingSeek ?: displayState.value
            // 长按/连按时按 1 分钟步进，单次按 10s 步进（与下方 ±10 秒按钮一致）
            val step = if (it.nativeKeyEvent.repeatCount >= 1) 60_000L else 10_000L
            pendingSeek = (if (isLeft) base - step else base + step).coerceIn(startMs, hi)
            true
        }
        .handleKeyEvents(
            onUp = { focusManager.moveFocus(FocusDirection.Up) },
            onDown = { onDown?.invoke() ?: focusManager.moveFocus(FocusDirection.Down) },
            onSelect = if (epgProgrammes != null) {
                {
                    // OK 键：历史节目从节目开头回看，直播节目回到直播
                    runSelectAction(
                        resolveEpgTimelineSelectAction(
                            programmes = epgProgrammes,
                            positionMs = displayState.value,
                            nowMs = System.currentTimeMillis(),
                        )
                    )
                }
            } else null,
        )

    @Composable
    fun Track(sizeModifier: Modifier) {
        if (epgProgrammes != null) {
            VideoPlayerControllerEpgTimeline(
                modifier = sizeModifier
                    .focusOnLaunchedSaveable()
                    .onFocusChanged { isTimelineFocused = it.hasFocus }
                    .focusable(),
                programmesProvider = { epgProgrammes },
                displayPositionProvider = { displayState.value },
                isFocused = isTimelineFocused,
                isSeeking = isInteracting,
                // 拖动范围与左右键相同：不早于起点、不晚于最新时刻
                onScrub = { scrubPosition = it.coerceIn(startMs, max(startMs, sliderBounds().latestEnd)) },
                onScrubEnd = { commit ->
                    if (commit) scrubPosition?.let { pendingSeek = it }
                    scrubPosition = null
                },
                // 点节目块：按点中的节目处理（已播完的回看、正在播的回直播、未播出的提示）
                onTap = { timeMs ->
                    runSelectAction(
                        resolveEpgTimelineSelectAction(
                            programmes = epgProgrammes,
                            positionMs = displayState.value,
                            nowMs = System.currentTimeMillis(),
                            targetMs = timeMs,
                        )
                    )
                },
            )
        } else if (isPortrait) {
            // 竖屏是手指拖动，保持 M3 滑块原高度（M3Slider 需要即时值，重组开销仅在拖动路径）
            val displayPos = displayState.value
            Slider(
                first = 0f,
                current = max(1f, (displayPos - startMs).toFloat()),
                last = max(1f, (sliderBounds().sliderEnd - startMs).toFloat()),
                modifier = Modifier
                    .focusOnLaunchedSaveable()
                    .then(sizeModifier),
                onProcessUpdate = { pendingSeek = startMs + it.toLong() },
            )
        } else {
            // 横屏：4dp 细轨 + 圆形手柄（无 EPG 频道）
            val displayPos = displayState.value
            VideoPlayerControllerSeekBar(
                first = 0f,
                current = max(1f, (displayPos - startMs).toFloat()),
                last = max(1f, (sliderBounds().sliderEnd - startMs).toFloat()),
                modifier = Modifier
                    .focusOnLaunchedSaveable()
                    .then(sizeModifier),
                onProcessUpdate = { pendingSeek = startMs + it.toLong() },
            )
        }
    }

    if (isPortrait) {
        // 竖屏：进度条铺满整宽，当前时间与结束时间放在下面一行两端，不再挤在进度条右侧
        Column(
            modifier = controlModifier,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Track(Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth()) {
                val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                Text(
                    text = positionText,
                    style = timeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = endText,
                    style = timeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        // 横屏：两端时间等宽数字，左边当前位置、右边结束时间（次要色）
        val dynamicCinema = LocalDynamicCinemaTokens.current
        val timeStyle = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
        Row(
            modifier = controlModifier.padding(end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = positionText,
                style = timeStyle,
                color = dynamicCinema.videoOverlay.content,
            )

            Track(Modifier.weight(1f))

            Text(
                text = endText,
                style = timeStyle,
                color = dynamicCinema.videoOverlay.contentVariant,
            )
        }
    }
}

/**
 * 横屏播放控制的进度条：4dp 细轨（已播主题色、未播浮层轨道色）+ 圆形手柄，聚焦时手柄放大。
 * 取值方式同 [Slider]：对外 first..last 的绝对值，对内固定 0f..1f，避免值域变化重建状态打断拖动。
 * 左右键由父组件在 onPreviewKeyEvent 里拦截步进，这里只负责画和触屏拖动。
 */
@Composable
private fun VideoPlayerControllerSeekBar(
    first: Float,
    current: Float,
    last: Float,
    modifier: Modifier = Modifier,
    onProcessUpdate: (Float) -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val span = last - first

    M3Slider(
        value = if (span > 0f) ((current - first) / span).coerceIn(0f, 1f) else 0f,
        onValueChange = { onProcessUpdate(first + it * span) },
        modifier = modifier,
        valueRange = 0f..1f,
        interactionSource = interactionSource,
        thumb = {
            Box(
                modifier = Modifier
                    .size(if (isFocused) 20.dp else 14.dp)
                    .background(dynamicCinema.videoOverlay.content, CircleShape),
            )
        },
        track = { sliderState ->
            val range = sliderState.valueRange.endInclusive - sliderState.valueRange.start
            val fraction = if (range > 0f) {
                ((sliderState.value - sliderState.valueRange.start) / range).coerceIn(0f, 1f)
            } else {
                0f
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(dynamicCinema.videoOverlay.track, RoundedCornerShape(2.dp)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(dynamicCinema.videoOverlay.accent, RoundedCornerShape(2.dp)),
                )
            }
        },
    )
}

internal data class ControllerSliderBounds(
    val latestEnd: Long,
    val sliderEnd: Long,
)

internal fun resolveControllerSliderBounds(
    displayPosition: Long,
    latestEnd: Long,
    sliderEnd: Long,
    isDynamicDuration: Boolean,
): ControllerSliderBounds {
    val resolvedLatestEnd = max(displayPosition, latestEnd)
    val resolvedSliderEnd = if (isDynamicDuration) sliderEnd else resolvedLatestEnd
    return ControllerSliderBounds(
        latestEnd = resolvedLatestEnd,
        sliderEnd = max(displayPosition, resolvedSliderEnd),
    )
}

// 播放控制条刷新频繁；格式化器提到文件级，避免每次重组重新解析 Pattern。
private val PLAYER_POSITION_TIME_FMT = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
