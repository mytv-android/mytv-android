package com.github.mytv.android.ui.screensold.videoenhancement

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.flow.distinctUntilChanged
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerDefaults
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.screensold.components.OverlayListItem
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import kotlin.math.max

@Composable
fun VideoPlayerSuperResolutionScreen(
    modifier: Modifier = Modifier,
    currentModeProvider: () -> Configs.VideoPlayerSuperResolutionMode = {
        Configs.VideoPlayerSuperResolutionMode.OFF
    },
    onModeChanged: (Configs.VideoPlayerSuperResolutionMode) -> Unit = {},
    hazeState: HazeState? = null,
    onClose: () -> Unit = {},
) {
    val modes = listOf(
        Configs.VideoPlayerSuperResolutionMode.OFF to Outlined.VisibilityOff,
        Configs.VideoPlayerSuperResolutionMode.ANIME4K to Outlined.VideoEnhancementAnime4k,
        Configs.VideoPlayerSuperResolutionMode.GPU_FSR to Outlined.VideoEnhancementFsr,
        Configs.VideoPlayerSuperResolutionMode.SGSR1 to Outlined.VideoEnhancementFsr,
        Configs.VideoPlayerSuperResolutionMode.SGSR2 to Outlined.VideoEnhancementFsr,
        Configs.VideoPlayerSuperResolutionMode.ARM_ASR to Outlined.VideoEnhancementFsr,
        Configs.VideoPlayerSuperResolutionMode.AI_LITE to Outlined.VideoEnhancementAi,
        Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN to Outlined.VideoEnhancementEsrgan,
    )

    VideoEnhancementModeDrawer(
        modifier = modifier,
        titleResId = R.string.ui_player_view_super_resolution,
        options = modes.map { (mode, icon) ->
            VideoEnhancementModeOption(
                value = mode.value,
                labelResId = mode.labelResId,
                descriptionResId = mode.descriptionResId,
                icon = icon,
            )
        },
        currentValueProvider = { currentModeProvider().value },
        onModeChanged = { value ->
            onModeChanged(Configs.VideoPlayerSuperResolutionMode.fromValue(value))
        },
        hazeState = hazeState,
        onClose = onClose,
    )
}

@Composable
fun VideoPlayerFrameInterpolationScreen(
    modifier: Modifier = Modifier,
    currentModeProvider: () -> Configs.VideoPlayerFrameInterpolationMode = {
        Configs.VideoPlayerFrameInterpolationMode.OFF
    },
    targetFpsProvider: () -> Configs.VideoPlayerInterpolationTargetFps = {
        Configs.VideoPlayerInterpolationTargetFps.AUTO
    },
    onModeChanged: (Configs.VideoPlayerFrameInterpolationMode) -> Unit = {},
    onTargetFpsChanged: (Configs.VideoPlayerInterpolationTargetFps) -> Unit = {},
    hazeState: HazeState? = null,
    onClose: () -> Unit = {},
) {
    val modes = listOf(
        Configs.VideoPlayerFrameInterpolationMode.OFF to Outlined.VisibilityOff,
        Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND to Outlined.VideoFrameBlend,
        Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN to Outlined.VideoEnhancementRife,
    )

    VideoEnhancementModeDrawer(
        modifier = modifier,
        titleResId = R.string.ui_player_view_frame_interpolation,
        options = modes.map { (mode, icon) ->
            VideoEnhancementModeOption(
                value = mode.value,
                labelResId = mode.labelResId,
                descriptionResId = mode.descriptionResId,
                icon = icon,
            )
        },
        currentValueProvider = { currentModeProvider().value },
        onModeChanged = { value ->
            onModeChanged(Configs.VideoPlayerFrameInterpolationMode.fromValue(value))
        },
        footerContent = {
            item(key = "interpolation-target-fps-title") {
                // 小节标题：次要色 labelLarge，与列表行文字同一左缘
                Text(
                    text = stringResource(R.string.ui_player_view_interpolation_target_fps),
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = LocalContentColor.current.copy(alpha = 0.74f),
                )
            }
            items(
                Configs.VideoPlayerInterpolationTargetFps.entries,
                key = { option -> "interpolation-target-fps-${option.value}" },
            ) { option ->
                val isSelected = option == targetFpsProvider()
                OverlayListItem(
                    modifier = Modifier
                        .ifElse(isSelected, Modifier.focusOnLaunchedSaveable())
                        .handleKeyEvents(onSelect = { onTargetFpsChanged(option) }),
                    selected = isSelected,
                    leadingIcon = Outlined.DisplaySettings,
                    headline = stringResource(option.labelResId),
                    supporting = stringResource(option.descriptionResId),
                )
            }
        },
        hazeState = hazeState,
        onClose = onClose,
    )
}

private data class VideoEnhancementModeOption(
    val value: Int,
    val labelResId: Int,
    val descriptionResId: Int,
    val icon: ImageVector,
)

@Composable
private fun VideoEnhancementModeDrawer(
    modifier: Modifier,
    titleResId: Int,
    options: List<VideoEnhancementModeOption>,
    currentValueProvider: () -> Int,
    onModeChanged: (Int) -> Unit,
    footerContent: LazyListScope.() -> Unit = {},
    hazeState: HazeState?,
    onClose: () -> Unit,
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)
    val currentValue = currentValueProvider()
    val listState = rememberLazyListState(
        max(0, options.indexOfFirst { it.value == currentValue } - 2),
    )

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { screenAutoCloseState.active() }
    }

    Drawer(
        modifier = modifier.backHandler { onClose() },
        onDismissRequest = onClose,
        position = DrawerPosition.End,
        contentWidth = DrawerDefaults.WideContentWidth,
        hazeState = hazeState,
        header = { Text(stringResource(titleResId)) },
    ) {
        ProvideScrollFadingEdgesBringIntoViewSpec {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollFadingEdges(listState),
                state = listState,
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(options, key = { it.value }) { option ->
                    val isSelected = option.value == currentValue
                    OverlayListItem(
                        modifier = Modifier
                            .ifElse(isSelected, Modifier.focusOnLaunchedSaveable())
                            .handleKeyEvents(onSelect = { onModeChanged(option.value) }),
                        selected = isSelected,
                        leadingIcon = option.icon,
                        headline = stringResource(option.labelResId),
                        supporting = stringResource(option.descriptionResId),
                    )
                }
                footerContent()
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun VideoEnhancementModeScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            VideoPlayerSuperResolutionScreen()
        }
    }
}
