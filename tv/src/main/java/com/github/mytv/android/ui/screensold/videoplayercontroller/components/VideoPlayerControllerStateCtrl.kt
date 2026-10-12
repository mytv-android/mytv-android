package com.github.mytv.android.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ProgressIndicator
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitIconButton
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout

/**
 * 横屏播放控制：左边快进快退写字（−60 秒 / −10 秒 / 播放暂停 / +10 秒 / +60 秒），右边倍速单独成组、当前倍速常显。
 * 按钮没有底色，聚焦是焦点胶囊；文字按钮是 M3E TextButton，播放暂停是 M3E 圆形 IconButton（MaterialShapes.Circle，
 * 低性能 4dp），缓冲时换成加载指示器。按键步长、防抖都在调用方，这里不变。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerControllerStateCtrl(
    playPauseFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    isPlayingProvider: () -> Boolean = { false },
    isBufferingProvider: () -> Boolean = { false },
    videoPlayerSpeedProvider: () -> Float = { 1f },
    onPlay: () -> Unit = {},
    onPause: () -> Unit = {},
    seekForward: (Long) -> Unit = {},
    seekNext: (Long) -> Unit = {},
    onSetSpeed: (Float) -> Unit = {},
) {
    val isPlaying = isPlayingProvider()
    val isBuffering = isBufferingProvider()
    val speedText = "${String.format("%.2f", videoPlayerSpeedProvider())}×"
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val focusManager = LocalFocusManager.current

    if (isPortraitLayout()) {
        PortraitStateCtrl(
            modifier = modifier,
            playPauseFocusRequester = playPauseFocusRequester,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            speedText = speedText,
            onPlay = onPlay,
            onPause = onPause,
            seekForward = seekForward,
            seekNext = seekNext,
            onSetSpeed = onSetSpeed,
        )
        return
    }

    val speedPadding = PaddingValues(horizontal = 10.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .handleKeyEvents(
                onUp = { focusManager.moveFocus(FocusDirection.Up) },
                onDown = { focusManager.moveFocus(FocusDirection.Down) },
            )
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoPlayerControllerBtn(
            text = stringResource(R.string.ui_player_controller_seek_backward_seconds, 60),
            onSelect = { seekForward(1000L * 60) },
        )
        VideoPlayerControllerBtn(
            text = stringResource(R.string.ui_player_controller_seek_backward_seconds, 10),
            onSelect = { seekForward(1000L * 10) },
        )
        VideoPlayerControllerBtn(
            modifier = Modifier
                .size(52.dp)
                .focusRequester(playPauseFocusRequester),
            shape = if (DevicePerformance.isLowPerformance) dynamicCinema.shapes.pill else MaterialShapes.Circle.toShape(),
            focusedShape = dynamicCinema.shapes.pill,
            onSelect = {
                if (!isBuffering) {
                    if (isPlaying) onPause()
                    else onPlay()
                }
            },
        ) {
            if (isBuffering) {
                ProgressIndicator(
                    modifier = Modifier.size(30.dp),
                    color = LocalContentColor.current,
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) Filled.Pause else Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        VideoPlayerControllerBtn(
            text = stringResource(R.string.ui_player_controller_seek_forward_seconds, 10),
            onSelect = { seekNext(1000L * 10) },
        )
        VideoPlayerControllerBtn(
            text = stringResource(R.string.ui_player_controller_seek_forward_seconds, 60),
            onSelect = { seekNext(1000L * 60) },
        )

        Spacer(modifier = Modifier.weight(1f))

        Text(
            text = stringResource(R.string.ui_player_controller_speed),
            modifier = Modifier.padding(end = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = dynamicCinema.videoOverlay.contentVariant,
        )
        VideoPlayerControllerBtn(
            text = "−1×",
            contentPadding = speedPadding,
            onSelect = { onSetSpeed(-1f) },
        )
        VideoPlayerControllerBtn(
            text = "−0.1×",
            contentPadding = speedPadding,
            onSelect = { onSetSpeed(-0.1f) },
        )
        Text(
            text = speedText,
            modifier = Modifier.widthIn(min = 56.dp),
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = dynamicCinema.videoOverlay.content,
            textAlign = TextAlign.Center,
        )
        VideoPlayerControllerBtn(
            text = "+0.1×",
            contentPadding = speedPadding,
            onSelect = { onSetSpeed(0.1f) },
        )
        VideoPlayerControllerBtn(
            text = "+1×",
            contentPadding = speedPadding,
            onSelect = { onSetSpeed(1f) },
        )
    }
}

/**
 * 竖屏播放控制：横屏是一行 8 个小按钮 + 右侧倍速，竖屏宽度不够会被挤压、倍速被截断。
 * 改成两行：上面是快退 1 分 / 10 秒、大号播放暂停、快进 10 秒 / 1 分；下面是倍速 −1 / −0.1、当前倍速、+0.1 / +1。
 * 按钮语义与图标和横屏一一对应。播放暂停按钮：播放中是方圆，暂停时是圆（M3E 切换按钮的形变）；低性能固定是圆。
 */
@Composable
private fun PortraitStateCtrl(
    modifier: Modifier,
    playPauseFocusRequester: FocusRequester,
    isPlaying: Boolean,
    isBuffering: Boolean,
    speedText: String,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    seekForward: (Long) -> Unit,
    seekNext: (Long) -> Unit,
    onSetSpeed: (Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val buttonColor = portraitContainerColor()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PortraitIconButton(
                imageVector = Filled.KeyboardDoubleArrowLeft,
                contentDescription = null,
                onClick = { seekForward(1000L * 60) },
                color = buttonColor,
            )
            PortraitIconButton(
                imageVector = Filled.ChevronLeft,
                contentDescription = null,
                onClick = { seekForward(1000L * 10) },
                color = buttonColor,
            )
            PortraitPressable(
                modifier = Modifier
                    .size(72.dp)
                    .focusRequester(playPauseFocusRequester),
                corners = Corners.all(if (isPlaying && !DevicePerformance.isLowPerformance) 24.dp else 36.dp),
                pressedCorners = Corners.all(16.dp),
                color = colors.primary,
                contentColor = colors.onPrimary,
                onClick = {
                    if (!isBuffering) {
                        if (isPlaying) onPause() else onPlay()
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                if (isBuffering) {
                    ProgressIndicator(
                        modifier = Modifier.size(32.dp),
                        color = LocalContentColor.current,
                    )
                } else {
                    Icon(
                        imageVector = if (isPlaying) Filled.Pause else Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
            PortraitIconButton(
                imageVector = Filled.ChevronRight,
                contentDescription = null,
                onClick = { seekNext(1000L * 10) },
                color = buttonColor,
            )
            PortraitIconButton(
                imageVector = Filled.KeyboardDoubleArrowRight,
                contentDescription = null,
                onClick = { seekNext(1000L * 60) },
                color = buttonColor,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PortraitIconButton(
                imageVector = Filled.KeyboardDoubleArrowDown,
                contentDescription = null,
                onClick = { onSetSpeed(-1f) },
                size = 40.dp,
                iconSize = 20.dp,
                color = buttonColor,
            )
            PortraitIconButton(
                imageVector = Filled.KeyboardArrowDown,
                contentDescription = null,
                onClick = { onSetSpeed(-0.1f) },
                size = 40.dp,
                iconSize = 20.dp,
                color = buttonColor,
            )
            Text(
                text = speedText,
                modifier = Modifier.widthIn(min = 72.dp),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.Center,
            )
            PortraitIconButton(
                imageVector = Filled.KeyboardArrowUp,
                contentDescription = null,
                onClick = { onSetSpeed(0.1f) },
                size = 40.dp,
                iconSize = 20.dp,
                color = buttonColor,
            )
            PortraitIconButton(
                imageVector = Filled.KeyboardDoubleArrowUp,
                contentDescription = null,
                onClick = { onSetSpeed(1f) },
                size = 40.dp,
                iconSize = 20.dp,
                color = buttonColor,
            )
        }
    }
}

@Preview
@Composable
private fun VideoPlayerControllerStateCtrlPreview() {
    MyTvTheme {

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VideoPlayerControllerStateCtrl(
                playPauseFocusRequester = remember { FocusRequester() },
                isPlayingProvider = { false },
            )

            VideoPlayerControllerStateCtrl(
                playPauseFocusRequester = remember { FocusRequester() },
                isPlayingProvider = { true },
            )

            VideoPlayerControllerStateCtrl(
                playPauseFocusRequester = remember { FocusRequester() },
                isBufferingProvider = { true },
            )
        }
    }
}
