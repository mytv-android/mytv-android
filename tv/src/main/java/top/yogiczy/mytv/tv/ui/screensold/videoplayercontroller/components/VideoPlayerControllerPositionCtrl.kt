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
    val isSeeking = seekToPosition != null

    val actualPosition = seekToPosition ?: currentPosition

    // 使用锚点来固定时间范围显示，避免拖动时时间跳跃
    var timeRangeAnchor by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    
    // 当开始seek时，固定时间范围
    if (isSeeking && timeRangeAnchor == null) {
        timeRangeAnchor = duration.first to duration.second
    }
    
    // 当停止seek时，清除锚点
    if (!isSeeking && timeRangeAnchor != null) {
        timeRangeAnchor = null
    }
    
    val startTimeMs = timeRangeAnchor?.first ?: duration.first
    val endTimeMs = timeRangeAnchor?.second ?: duration.second
    
    val displayEndTimeMs = max(actualPosition, endTimeMs)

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
                        else -> false
                    }
                } else {
                    false
                }
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {        
        val sliderLast = max(1L, displayEndTimeMs - startTimeMs)
        val sliderCurrent = max(1L, actualPosition - startTimeMs)
        
        Slider(
            first = 0f,
            current = sliderCurrent * 1f,
            last = sliderLast * 1f,
            modifier = Modifier
                .focusOnLaunchedSaveable()
                .weight(1f)
                .scale(1f,0.5f),
            onProcessUpdate = { rel -> onProcessUpdate(startTimeMs + rel.toLong()) },
        )

        Text(
            text = "${timeFormat.format(actualPosition)} / ${timeFormat.format(displayEndTimeMs)}",
        )
    }
}