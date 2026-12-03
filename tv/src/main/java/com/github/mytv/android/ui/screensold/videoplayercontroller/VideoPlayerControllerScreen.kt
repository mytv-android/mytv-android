package com.github.mytv.android.ui.screensold.videoplayercontroller

import androidx.annotation.IntRange
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.ui.screensold.videoplayercontroller.components.VideoPlayerControllerPositionCtrl
import com.github.mytv.android.ui.screensold.videoplayercontroller.components.VideoPlayerControllerStateCtrl
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.R
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.debounce
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState

@Composable
fun VideoPlayerControllerScreen(
    modifier: Modifier = Modifier,
    isVideoPlayerPlayingProvider: () -> Boolean = { false },
    isVideoPlayerBufferingProvider: () -> Boolean = { false },
    videoPlayerCurrentPositionProvider: () -> Long = { 0L },
    videoPlayerDurationProvider: () -> Pair<Long, Long> = { 0L to 0L },
    videoPlayerSpeedProvider: () -> Float = { 1f },
    epgTimelineProgrammesProvider: () -> List<EpgProgramme>? = { null },
    onVideoPlayerPlay: () -> Unit = {},
    onVideoPlayerPause: () -> Unit = {},
    onVideoPlayerSeekTo: (Long) -> Unit = {},
    onVideoPlayerSetSpeed: (Float) -> Unit = {},
    onVideoPlayerPlayProgramme: ((EpgProgramme) -> Unit)? = null,
    onVideoPlayerBackToLive: (() -> Unit)? = null,
    hazeState: HazeState? = null,
    onClose: () -> Unit = {},
) {
    var seekToPosition by remember { mutableStateOf<Long?>(null) }
    var setToSpeed by remember { mutableStateOf<Float?>(null) }
    val playPauseFocusRequester = remember { FocusRequester() }
    // 超时兜底：遥控器一个键都发不出来（或焦点被别的层接走）时，浮层不会永久占屏。
    // 每次按键交互都会重组 / 主动 active() 重置计时。
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)

    val debounce = rememberDebounce(
        wait = 1000L,
        func = {
            seekToPosition?.let { nnSeekToPosition ->
                val startPosition = videoPlayerDurationProvider().first
                onVideoPlayerSeekTo(nnSeekToPosition - startPosition)
                seekToPosition = null
            }
        },
    )

    val speedDebounce = rememberDebounce(
        wait = 500L,
        func = {
            setToSpeed?.let { nnSetToSpeed ->
                onVideoPlayerSetSpeed(nnSetToSpeed)
                setToSpeed = null
            }
        },
    )

    LaunchedEffect(seekToPosition) {
        if (seekToPosition != null) debounce.active()
    }

    LaunchedEffect(setToSpeed) {
        if (setToSpeed != null) speedDebounce.active()
    }

    fun setSpeed(speed: Float) {
        screenAutoCloseState.active()
        val currentSpeed = videoPlayerSpeedProvider()
        var newSpeed = speed + currentSpeed
        if (newSpeed <= 0.1f) newSpeed = 0.1f
        setToSpeed = newSpeed
    }

    fun seekForward(ms: Long) {
        screenAutoCloseState.active()
        val currentPosition = videoPlayerCurrentPositionProvider()
        val startPosition = videoPlayerDurationProvider().first
        seekToPosition = max(startPosition, (seekToPosition ?: currentPosition) - ms)
    }

    fun seekNext(ms: Long) {
        screenAutoCloseState.active()
        val currentPosition = videoPlayerCurrentPositionProvider()
        val endPosition = videoPlayerDurationProvider().second
        seekToPosition = min(
            if (endPosition <= 0L) Long.MAX_VALUE else max(endPosition, currentPosition),
            (seekToPosition ?: currentPosition) + ms
        )
    }

    fun seekTo(ms: Long) {
        screenAutoCloseState.active()
        val currentPosition = videoPlayerCurrentPositionProvider()
        val endPosition = videoPlayerDurationProvider().second
        val startPosition = videoPlayerDurationProvider().first
        // 直播/虚拟内容 endPosition 为 -1，上界应放开为实时边缘（由 Slider 的 hi 再夹一次），
        // 否则 max(endPosition, currentPosition) == currentPosition，前向 seek 被夹回当前播放位置，
        // 表现为滑块前进后又弹回（与按钮 seekNext 行为不一致）。
        val endBound = if (endPosition <= 0L) Long.MAX_VALUE else max(endPosition, currentPosition)
        seekToPosition = min(max(startPosition, ms), endBound)
    }

    Drawer(
        modifier = modifier,
        onDismissRequest = onClose,
        position = DrawerPosition.Bottom,
        // 横屏：底部渐变托底（高度 = 内容 + VerticalExtent）+ 渐进 haze，代替原来的半透明底条
        contentPadding = 16.dp,
        hazeState = hazeState,
        // 竖屏是底部弹层，按弹层规格给个标题；横屏保持无标题的贴底条
        header = if (isPortraitLayout()) {
            { Text(stringResource(R.string.ui_channel_view_playback_control)) }
        } else {
            null
        },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(0.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            VideoPlayerControllerPositionCtrl(
                currentPositionProvider = videoPlayerCurrentPositionProvider,
                durationProvider = videoPlayerDurationProvider,
                seekToPositionProvider = { seekToPosition},
                isPlayingProvider = isVideoPlayerPlayingProvider,
                epgTimelineProgrammesProvider = epgTimelineProgrammesProvider,
                onPlayProgramme = { programme ->
                    screenAutoCloseState.active()
                    onVideoPlayerPlayProgramme?.invoke(programme)
                },
                onBackToLive = {
                    screenAutoCloseState.active()
                    onVideoPlayerBackToLive?.invoke()
                },
                seekTo = ::seekTo,
                onDown = { playPauseFocusRequester.requestFocus() },
            )
            VideoPlayerControllerStateCtrl(
                playPauseFocusRequester = playPauseFocusRequester,
                isPlayingProvider = isVideoPlayerPlayingProvider,
                isBufferingProvider = isVideoPlayerBufferingProvider,
                videoPlayerSpeedProvider = videoPlayerSpeedProvider,
                onSetSpeed = ::setSpeed,
                onPlay = {
                    screenAutoCloseState.active()
                    onVideoPlayerPlay()
                },
                onPause = {
                    screenAutoCloseState.active()
                    onVideoPlayerPause()
                },
                seekForward = ::seekForward,
                seekNext = ::seekNext,
            )
        }
    }
}

@Stable
class Debounce internal constructor(
    @param:IntRange(from = 0) private val wait: Long,
    private val func: () -> Unit = {},
) {
    fun active() {
        channel.trySend(wait)
    }

    private val channel = Channel<Long>(Channel.CONFLATED)

    @OptIn(FlowPreview::class)
    suspend fun observe() {
        channel.consumeAsFlow().debounce { it }.collect {
            func()
        }
    }
}

@Composable
fun rememberDebounce(
    @IntRange(from = 0) wait: Long,
    func: () -> Unit = {},
) = remember { Debounce(wait = wait, func = func) }.also {
    LaunchedEffect(it) { it.observe() }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun VideoPlayerControllerScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            VideoPlayerControllerScreen(
                videoPlayerCurrentPositionProvider = { System.currentTimeMillis() },
                videoPlayerDurationProvider = {
                    System.currentTimeMillis() - 1000L * 60 * 60 to System.currentTimeMillis() + 1000L * 60 * 60
                },
            )
        }
    }
}
