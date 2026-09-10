package top.yogiczy.mytv.tv.ui.screensold.videoenhancement

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import top.yogiczy.mytv.core.designsystem.Icon.Outlined
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.material.Drawer
import top.yogiczy.mytv.tv.ui.material.DrawerPosition
import top.yogiczy.mytv.tv.ui.material.ListItem
import top.yogiczy.mytv.tv.ui.screensold.components.rememberScreenAutoCloseState
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.backHandler
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunchedSaveable
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse
import kotlin.math.max

@Composable
fun VideoPlayerSuperResolutionScreen(
    modifier: Modifier = Modifier,
    currentModeProvider: () -> Configs.VideoPlayerSuperResolutionMode = {
        Configs.VideoPlayerSuperResolutionMode.OFF
    },
    onModeChanged: (Configs.VideoPlayerSuperResolutionMode) -> Unit = {},
    onClose: () -> Unit = {},
) {
    val modes = listOf(
        Configs.VideoPlayerSuperResolutionMode.OFF to Outlined.VisibilityOff,
        Configs.VideoPlayerSuperResolutionMode.GPU_SPATIAL to Outlined.VideoEnhancementGpu,
        Configs.VideoPlayerSuperResolutionMode.ANIME4K to Outlined.VideoEnhancementAnime4k,
        Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN to Outlined.VideoEnhancementRealEsrgan,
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
        onClose = onClose,
    )
}

@Composable
fun VideoPlayerFrameInterpolationScreen(
    modifier: Modifier = Modifier,
    currentModeProvider: () -> Configs.VideoPlayerFrameInterpolationMode = {
        Configs.VideoPlayerFrameInterpolationMode.OFF
    },
    onModeChanged: (Configs.VideoPlayerFrameInterpolationMode) -> Unit = {},
    onClose: () -> Unit = {},
) {
    val modes = listOf(
        Configs.VideoPlayerFrameInterpolationMode.OFF to Outlined.VisibilityOff,
        Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND to Outlined.VideoFrameBlend,
        Configs.VideoPlayerFrameInterpolationMode.RIFE to Outlined.VideoFrameRife,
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
        header = { Text(stringResource(titleResId)) },
    ) {
        LazyColumn(
            modifier = Modifier.width(360.dp),
            state = listState,
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(options, key = { it.value }) { option ->
                val isSelected = option.value == currentValue
                ListItem(
                    modifier = Modifier
                        .ifElse(isSelected, Modifier.focusOnLaunchedSaveable())
                        .handleKeyEvents(onSelect = { onModeChanged(option.value) }),
                    selected = isSelected,
                    leadingContent = {
                        Icon(option.icon, contentDescription = null)
                    },
                    headlineContent = {
                        Text(stringResource(option.labelResId))
                    },
                    supportingContent = {
                        Text(stringResource(option.descriptionResId))
                    },
                    trailingContent = {
                        RadioButton(selected = isSelected, onClick = {})
                    },
                )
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
