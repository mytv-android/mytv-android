package com.github.mytv.android.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.draw.scale
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Slider
import com.github.mytv.android.ui.material.Snackbar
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
    val currentPosition = currentPositionProvider()
    val seekToPosition = seekToPositionProvider()
    val duration = durationProvider()
    val epgProgrammes = epgTimelineProgrammesProvider()
    val notAiredText = stringResource(R.string.ui_player_epg_timeline_not_aired)
    val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val focusManager = LocalFocusManager.current

    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    var isTimelineFocused by remember { mutableStateOf(false) }
    val displayPos = pendingSeek ?: seekToPosition ?: currentPosition
    val isInteracting = pendingSeek != null || seekToPosition != null

    var frozenDuration by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    if (isInteracting && frozenDuration == null) frozenDuration = duration
    if (!isInteracting) frozenDuration = null

    val (startMs, frozenEndMs) = frozenDuration ?: duration
    // 交互期间固定时长内容冻结原边界；直播内容的文本仍显示最新时间，
    // Slider 则使用播放中更新、暂停时冻结的独立边界。
    val latestEndMs = if (isDynamicDuration) duration.second else frozenEndMs
    val sliderBounds = resolveControllerSliderBounds(
        displayPosition = displayPos,
        latestEnd = latestEndMs,
        sliderEnd = sliderEndProvider(),
        isDynamicDuration = isDynamicDuration,
    )

    LaunchedEffect(pendingSeek) {
        val pos = pendingSeek ?: return@LaunchedEffect
        delay(500)
        onProcessUpdate(pos)
        delay(5000)
        if (pendingSeek == pos) pendingSeek = null
    }

    val target = pendingSeek
    if (target != null && seekToPosition == null &&
        kotlin.math.abs(currentPosition - target) < 3000L
    ) {
        pendingSeek = null
    }

    val isPortrait = isPortraitLayout()
    val controlModifier = modifier
        // 在 Slider 之前拦截左右方向键并自行步进 pendingSeek，
        // 屏蔽 Material3 Slider 自带的遥控步进（它会与 pendingSeek/seekToPosition
        // 去抖动逻辑冲突，导致第二次 seek 弹回到第一次的目标位置）。
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val isLeft = it.key == Key.DirectionLeft
            val isRight = it.key == Key.DirectionRight
            if (!isLeft && !isRight) return@onPreviewKeyEvent false
            val hi = max(startMs, sliderBounds.latestEnd)
            val base = pendingSeek ?: displayPos
            // 长按/连按时按 1 分钟步进，单次按 5s 步进
            val step = if (it.nativeKeyEvent.repeatCount >= 1) 60_000L else 5000L
            pendingSeek = (if (isLeft) base - step else base + step).coerceIn(startMs, hi)
            true
        }
        .handleKeyEvents(
            onUp = { focusManager.moveFocus(FocusDirection.Up) },
            onDown = { onDown?.invoke() ?: focusManager.moveFocus(FocusDirection.Down) },
            onSelect = if (epgProgrammes != null) {
                {
                    // OK 键：历史节目从节目开头回看，直播节目回到直播
                    when (
                        val action = resolveEpgTimelineSelectAction(
                            programmes = epgProgrammes,
                            positionMs = displayPos,
                            nowMs = System.currentTimeMillis(),
                        )
                    ) {
                        is EpgTimelineSelectAction.PlayProgramme ->
                            onPlayProgramme?.invoke(action.programme)
                        EpgTimelineSelectAction.BackToLive -> onBackToLive?.invoke()
                        EpgTimelineSelectAction.NotAired -> Snackbar.show(notAiredText)
                        EpgTimelineSelectAction.None -> Unit
                    }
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
                displayPositionProvider = { displayPos },
                isFocused = isTimelineFocused,
                isSeeking = isInteracting,
            )
        } else {
            Slider(
                first = 0f,
                current = max(1f, (displayPos - startMs).toFloat()),
                last = max(1f, (sliderBounds.sliderEnd - startMs).toFloat()),
                // 横屏把电视滑块压扁一半；竖屏是手指拖动，保持原高度
                modifier = Modifier
                    .focusOnLaunchedSaveable()
                    .then(sizeModifier)
                    .then(if (isPortrait) Modifier else Modifier.scale(1f, 0.5f)),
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
                    text = timeFormat.format(displayPos),
                    style = timeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = timeFormat.format(sliderBounds.latestEnd),
                    style = timeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        Row(
            modifier = controlModifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Track(Modifier.weight(1f))

            Text(
                text = "${timeFormat.format(displayPos)} / ${timeFormat.format(sliderBounds.latestEnd)}",
            )
        }
    }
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
