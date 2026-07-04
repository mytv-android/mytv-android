package top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material3.Text
import androidx.compose.ui.draw.scale
import top.yogiczy.mytv.tv.ui.material.Slider
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunchedSaveable
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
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
    seekTo: (Long) -> Unit = {},
    onDown: (() -> Unit)? = null,
) {
    val duration = durationProvider()
    var realDuration by remember { mutableStateOf(duration) }
    if (duration != realDuration && duration.second != -1L) realDuration = duration
    LaunchedEffect(duration.second) {
        // 直播/虚拟内容 end 为 -1，由本循环持续推进为当前时间。暂停时不推进，
        // 避免滑块右端点持续前移、配合漂移的 currentPosition 导致暂停后滑块自动跳到直播边缘。
        while (duration.second == -1L) {
            delay(500)
            if (isPlayingProvider()) {
                realDuration = durationProvider().copy(second = System.currentTimeMillis())
            }
        }
    }
    VideoPlayerControllerPositionProgress(
        modifier = Modifier.padding(start = 10.dp),
        currentPositionProvider = currentPositionProvider,
        durationProvider = { realDuration },
        seekToPositionProvider = seekToPositionProvider,
        onProcessUpdate = { progress -> seekTo(progress) },
        onDown = onDown,
    )
}

@Composable
private fun VideoPlayerControllerPositionProgress(
    modifier: Modifier = Modifier,
    currentPositionProvider: () -> Long = { 0L },
    durationProvider: () -> Pair<Long, Long> = { 0L to 0L },
    seekToPositionProvider: () -> Long? = { null },
    onProcessUpdate: (Long) -> Unit = {},
    onDown: (() -> Unit)? = null,
) {
    val currentPosition = currentPositionProvider()
    val seekToPosition = seekToPositionProvider()
    val duration = durationProvider()
    val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val focusManager = LocalFocusManager.current

    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    val displayPos = pendingSeek ?: seekToPosition ?: currentPosition
    val isInteracting = pendingSeek != null || seekToPosition != null

    var frozenDuration by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    if (isInteracting && frozenDuration == null) frozenDuration = duration
    if (!isInteracting) frozenDuration = null

    val (startMs, frozenEndMs) = frozenDuration ?: duration
    // 虚拟/直播内容 endMs 为 -1，由 LaunchedEffect 持续推进为当前时间。
    // 交互期间仅冻结开始时间，结束时间继续跟随实时推进，避免 displayEnd 始终等于
    // displayPos 导致 current==last、滑块卡在末端（左右移动时不动）。
    val endMs = if (frozenEndMs == -1L) duration.second else frozenEndMs
    val displayEnd = max(displayPos, endMs)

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

    Row(
        modifier = modifier
            // 在 Slider 之前拦截左右方向键并自行步进 pendingSeek，
            // 屏蔽 Material3 Slider 自带的遥控步进（它会与 pendingSeek/seekToPosition
            // 去抖动逻辑冲突，导致第二次 seek 弹回到第一次的目标位置）。
            .onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val isLeft = it.key == Key.DirectionLeft
                val isRight = it.key == Key.DirectionRight
                if (!isLeft && !isRight) return@onPreviewKeyEvent false
                val hi = max(startMs, displayEnd)
                val base = pendingSeek ?: displayPos
                // 长按/连按时按 10s 步进，单次按 5s 步进
                val step = if (it.nativeKeyEvent.repeatCount >= 1) 10_000L else 5000L
                pendingSeek = (if (isLeft) base - step else base + step).coerceIn(startMs, hi)
                true
            }
            .handleKeyEvents(
                onUp = { focusManager.moveFocus(FocusDirection.Up) },
                onDown = { onDown?.invoke() ?: focusManager.moveFocus(FocusDirection.Down) },
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Slider(
            first = 0f,
            current = max(1f, (displayPos - startMs).toFloat()),
            last = max(1f, (displayEnd - startMs).toFloat()),
            modifier = Modifier
                .focusOnLaunchedSaveable()
                .weight(1f)
                .scale(1f, 0.5f),
            onProcessUpdate = { pendingSeek = startMs + it.toLong() },
        )

        Text(
            text = "${timeFormat.format(displayPos)} / ${timeFormat.format(displayEnd)}",
        )
    }
}
