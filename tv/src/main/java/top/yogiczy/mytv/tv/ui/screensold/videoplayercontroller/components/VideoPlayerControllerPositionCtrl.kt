package top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material3.Text
import androidx.compose.ui.draw.scale
import top.yogiczy.mytv.tv.ui.material.Slider
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunchedSaveable
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerControllerPositionCtrl(
    modifier: Modifier = Modifier,
    currentPositionProvider: () -> Long = { 0L },
    durationProvider: () -> Pair<Long, Long> = { 0L to 0L },
    seekToPositionProvider: () -> Long? = { null },
    seekTo: (Long) -> Unit = {},
) {
    val duration = durationProvider()
    var realDuration by remember { mutableStateOf(duration) }
    LaunchedEffect(duration.second) {
        while (duration.second == -1L) {
            delay(500)
            realDuration = durationProvider().copy(second = System.currentTimeMillis())
        }
    }
    VideoPlayerControllerPositionProgress(
        modifier = Modifier.padding(start = 10.dp),
        currentPositionProvider = currentPositionProvider,
        durationProvider = { realDuration },
        seekToPositionProvider = seekToPositionProvider,
        onProcessUpdate = { progress -> seekTo(progress) },
    )
}

@Composable
private fun VideoPlayerControllerPositionProgress(
    modifier: Modifier = Modifier,
    currentPositionProvider: () -> Long = { 0L },
    durationProvider: () -> Pair<Long, Long> = { 0L to 0L },
    seekToPositionProvider: () -> Long? = { null },
    onProcessUpdate: (Long) -> Unit = {},
) {
    val currentPosition = currentPositionProvider()
    val seekToPosition = seekToPositionProvider()
    val duration = durationProvider()
    val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val focusManager = LocalFocusManager.current

    // 拖拽防抖：拖动时立即更新UI，停止后延迟执行seekTo
    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    val displayPos = pendingSeek ?: seekToPosition ?: currentPosition
    val isInteracting = pendingSeek != null || seekToPosition != null

    // 交互期间冻结时间范围，防止直播时滑块跳跃
    var frozenDuration by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    if (isInteracting && frozenDuration == null) frozenDuration = duration
    if (!isInteracting) frozenDuration = null

    val (startMs, endMs) = frozenDuration ?: duration
    val displayEnd = max(displayPos, endMs)

    // 防抖提交：用户停止拖拽后才执行seekTo，5秒超时保底清除
    LaunchedEffect(pendingSeek) {
        val pos = pendingSeek ?: return@LaunchedEffect
        delay(500)
        onProcessUpdate(pos)
        delay(5000)
        if (pendingSeek == pos) pendingSeek = null
    }

    // 播放器位置接近目标后才清除pendingSeek，避免RELOAD_URL模式下滑块弹回
    val target = pendingSeek
    if (target != null && seekToPosition == null &&
        kotlin.math.abs(currentPosition - target) < 3000L
    ) {
        pendingSeek = null
    }

    Row(
        modifier = modifier
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) {
                    when (it.key) {
                        Key.DirectionUp -> {
                            focusManager.moveFocus(FocusDirection.Up)
                            true
                        }
                        Key.DirectionDown -> {
                            focusManager.moveFocus(FocusDirection.Down)
                            true
                        }
                        // 接管左右键步进并消费事件，屏蔽 Material3 Slider 自带的遥控处理，
                        // 避免“第二次调整进度条后 seek 失效并弹回”的问题
                        Key.DirectionLeft, Key.DirectionRight -> {
                            val hi = max(startMs, displayEnd)
                            val step = max(1000L, (hi - startMs) / 10L)
                            val base = pendingSeek ?: displayPos
                            pendingSeek = if (it.key == Key.DirectionLeft) {
                                (base - step).coerceIn(startMs, hi)
                            } else {
                                (base + step).coerceIn(startMs, hi)
                            }
                            true
                        }
                        else -> false
                    }
                } else false
            },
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