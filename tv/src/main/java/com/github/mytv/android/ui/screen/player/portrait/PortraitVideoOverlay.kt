package com.github.mytv.android.ui.screen.player.portrait

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.components.portrait.PortraitIconButton
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.handleDragGestures

enum class PortraitSwipe { UP, DOWN, LEFT, RIGHT }

private const val CONTROLS_AUTO_HIDE_MS = 4_000L

/**
 * 竖屏视频区的手势层与控制层，叠在 VideoPlayerScreen 之上。
 * 单击显隐、双击播放/暂停、四向滑动交给 [onSwipe]。
 * 控制层 = 顶部渐隐条（返回 + 台名 + 直播/回放标签）+ 底部渐隐条（渐变上直接放图标，不画工具栏容器；
 * 播放 / 暂停只换图标，不做形变）。渐变与文字、图标取 videoOverlay，跟随主题，与横屏浮层同色。
 */
@Composable
fun PortraitVideoOverlay(
    modifier: Modifier = Modifier,
    titleProvider: () -> String,
    isPlayingProvider: () -> Boolean,
    isPlaybackProvider: () -> Boolean,
    isTimeShiftProvider: () -> Boolean = { false },
    onTogglePlay: () -> Unit,
    onPrevChannel: () -> Unit,
    onNextChannel: () -> Unit,
    onSwipe: (PortraitSwipe) -> Unit,
    onBack: () -> Unit,
    onShowController: () -> Unit,
    onFullscreen: () -> Unit,
) {
    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteractionAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controlsVisible, lastInteractionAt) {
        if (controlsVisible) {
            delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }
    val keepVisible = {
        controlsVisible = true
        lastInteractionAt = System.currentTimeMillis()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .handleDragGestures(
                onSwipeUp = { onSwipe(PortraitSwipe.UP) },
                onSwipeDown = { onSwipe(PortraitSwipe.DOWN) },
                onSwipeLeft = { onSwipe(PortraitSwipe.LEFT) },
                onSwipeRight = { onSwipe(PortraitSwipe.RIGHT) },
            )
            .clickableNoIndication(
                onDoubleClick = {
                    onTogglePlay()
                    keepVisible()
                },
                onClick = {
                    if (controlsVisible) controlsVisible = false else keepVisible()
                },
            ),
    ) {
        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.TopStart),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(videoOverlay.scrim.copy(alpha = 0.72f), videoOverlay.scrim.copy(alpha = 0f))))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PortraitIconButton(
                    imageVector = Filled.ArrowBack,
                    contentDescription = stringResource(R.string.ui_return),
                    onClick = onBack,
                    contentColor = videoOverlay.content,
                )
                Text(
                    text = titleProvider(),
                    modifier = Modifier.weight(1f),
                    color = videoOverlay.content,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LiveBadge(isPlayback = isPlaybackProvider(), isTimeShift = isTimeShiftProvider())
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.BottomStart),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            // 左：上一台 / 播放暂停 / 下一台；右：播放控制、全屏。渐变上沿多留 32dp，图标不压在渐变的淡端
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(videoOverlay.scrim.copy(alpha = 0f), videoOverlay.scrim.copy(alpha = 0.78f))))
                    .padding(start = 4.dp, end = 4.dp, top = 32.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PortraitIconButton(
                    imageVector = Filled.ChevronLeft,
                    contentDescription = stringResource(R.string.ui_portrait_prev_channel),
                    onClick = {
                        onPrevChannel()
                        keepVisible()
                    },
                    iconSize = 28.dp,
                    contentColor = videoOverlay.content,
                )
                PortraitIconButton(
                    imageVector = if (isPlayingProvider()) Filled.Pause else Filled.PlayArrow,
                    contentDescription = stringResource(R.string.ui_portrait_play_pause),
                    onClick = {
                        onTogglePlay()
                        keepVisible()
                    },
                    iconSize = 32.dp,
                    contentColor = videoOverlay.content,
                )
                PortraitIconButton(
                    imageVector = Filled.ChevronRight,
                    contentDescription = stringResource(R.string.ui_portrait_next_channel),
                    onClick = {
                        onNextChannel()
                        keepVisible()
                    },
                    iconSize = 28.dp,
                    contentColor = videoOverlay.content,
                )
                Spacer(modifier = Modifier.weight(1f))
                PortraitIconButton(
                    imageVector = Filled.ControlCamera,
                    contentDescription = stringResource(R.string.ui_channel_view_playback_control),
                    onClick = {
                        onShowController()
                        keepVisible()
                    },
                    contentColor = videoOverlay.content,
                )
                PortraitIconButton(
                    imageVector = Filled.Fullscreen,
                    contentDescription = stringResource(R.string.ui_portrait_fullscreen),
                    onClick = onFullscreen,
                    contentColor = videoOverlay.content,
                )
            }
        }
    }
}

@Composable
private fun LiveBadge(isPlayback: Boolean, isTimeShift: Boolean) {
    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay
    // 直播红点用 error；回放、时移都不是直播，用 tertiary
    val isLive = !isPlayback && !isTimeShift
    Row(
        modifier = Modifier
            .padding(end = 8.dp)
            .clip(CircleShape)
            .background(videoOverlay.scrim.copy(alpha = 0.6f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (isLive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary),
        )
        Text(
            text = stringResource(
                when {
                    isTimeShift -> R.string.ui_channel_info_time_shift
                    isPlayback -> R.string.ui_channel_info_replay
                    else -> R.string.ui_portrait_live_badge
                },
            ),
            color = videoOverlay.content,
            style = MaterialTheme.typography.labelMediumEmphasized,
        )
    }
}
