package com.github.mytv.android.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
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
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout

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
    val speedText = "${String.format("%.2f", videoPlayerSpeedProvider())}x"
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

    VideoPlayerControllerStateCtrlLayout(
        modifier = modifier
            .fillMaxWidth()
            .handleKeyEvents(
                onUp = { focusManager.moveFocus(FocusDirection.Up) },
                onDown = { focusManager.moveFocus(FocusDirection.Down) },
            ),
        content = {
            Row(
                modifier = Modifier.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VideoPlayerControllerBtn(
                    modifier = Modifier.size(40.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardDoubleArrowDown,
                    onSelect = { onSetSpeed(-1f) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(40.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardDoubleArrowLeft,
                    onSelect = { seekForward(1000L * 60) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(35.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardArrowDown,
                    onSelect = { onSetSpeed(-0.1f) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(35.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.ChevronLeft,
                    onSelect = { seekForward(1000L * 10) },
                )
                VideoPlayerControllerBtn(
                    modifier = Modifier
                        .size(45.dp)
                        .focusRequester(playPauseFocusRequester),
                    shape = MaterialShapes.Circle.toShape(),
                    focusedShape = dynamicCinema.shapes.utilityFocused,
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
                        )
                    }
                }
                VideoPlayerControllerBtn(
                    modifier = Modifier.size(35.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.ChevronRight,
                    onSelect = { seekNext(1000L * 10) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(35.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardArrowUp,
                    onSelect = { onSetSpeed(0.1f) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(40.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardDoubleArrowRight,
                    onSelect = { seekNext(1000L * 60) },
                )

                VideoPlayerControllerBtn(
                    modifier = Modifier.size(40.dp),
                    shape = dynamicCinema.shapes.utility,
                    focusedShape = dynamicCinema.shapes.utilityFocused,
                    imageVector = Filled.KeyboardDoubleArrowUp,
                    onSelect = { onSetSpeed(1f) },
                )
            }
        },
        sideContent = {
            Text(
                text = speedText,
            )
        }
    )
}

/**
 * 竖屏播放控制：横屏是一行 8 个小按钮 + 右侧倍速，竖屏宽度不够会被挤压、倍速被截断。
 * 改成两行：上面是快退 1 分 / 10 秒、大号播放暂停、快进 10 秒 / 1 分；下面是倍速 −1 / −0.1、当前倍速、+0.1 / +1。
 * 按钮语义与图标和横屏一一对应。播放暂停按钮：播放中是方圆，暂停时是圆（M3E 切换按钮的形变）。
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
                corners = Corners.all(if (isPlaying) 24.dp else 36.dp),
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

@Composable
private fun VideoPlayerControllerStateCtrlLayout(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
    sideContent: @Composable () -> Unit,
) {
    Layout(
        content = {
            Box(Modifier.layoutId("content")) { content() }
            Box(Modifier.layoutId("side")) { sideContent() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val sideMeasurable = measurables.find { it.layoutId == "side" }!!
        val contentMeasurable = measurables.find { it.layoutId == "content" }!!

        val sidePlaceable = sideMeasurable.measure(constraints.copy(minWidth = 0))
        val contentPlaceable = contentMeasurable.measure(constraints.copy(minWidth = 0))

        val width = constraints.maxWidth
        val height = maxOf(sidePlaceable.height, contentPlaceable.height)

        layout(width, height) {
            val sideX = width - sidePlaceable.width
            val sideY = (height - sidePlaceable.height) / 2
            sidePlaceable.placeRelative(sideX, sideY)

            var contentX = (width - contentPlaceable.width) / 2
            val contentY = (height - contentPlaceable.height) / 2

            if (contentX + contentPlaceable.width > sideX) {
                contentX = sideX - contentPlaceable.width
            }

            if (contentX < 0) contentX = 0

            contentPlaceable.placeRelative(contentX, contentY)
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
