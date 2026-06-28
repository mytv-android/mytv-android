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
    seekTo: (Long) -> Unit = {},
    onDown: (() -> Unit)? = null,
) {
    val duration = durationProvider()
    var realDuration by remember { mutableStateOf(duration) }
    if (duration != realDuration && duration.second != -1L) realDuration = duration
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

    val (startMs, endMs) = frozenDuration ?: duration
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
        modifier = modifier.handleKeyEvents(
            onLeft = {
                val hi = max(startMs, displayEnd)
                val base = pendingSeek ?: displayPos
                pendingSeek = (base - 1000L).coerceIn(startMs, hi)
            },
            onLongLeft = {
                val hi = max(startMs, displayEnd)
                val base = pendingSeek ?: displayPos
                pendingSeek = (base - 10_000L).coerceIn(startMs, hi)
            },
            onContinuousLongLeft = {
                val hi = max(startMs, displayEnd)
                val base = pendingSeek ?: displayPos
                pendingSeek = (base - 10_000L).coerceIn(startMs, hi)
            },
            onRight = {
                val hi = max(startMs, displayEnd)
                val base = pendingSeek ?: displayPos
                pendingSeek = (base + 1000L).coerceIn(startMs, hi)
            },
            onLongRight = {
                val hi = max(startMs, displayEnd)
                val base = pendingSeek ?: displayPos
                pendingSeek = (base + 10_000L).coerceIn(startMs, hi)
            },
            onContinuousLongRight = {
                val hi = max(startMs, displayEnd)
                val base = pendingSeek ?: displayPos
                pendingSeek = (base + 10_000L).coerceIn(startMs, hi)
            },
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
