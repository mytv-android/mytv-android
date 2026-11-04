package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.handleKeyEvents

@Composable
fun SettingsVideoPlayerEnhancementScreen(
    modifier: Modifier = Modifier,
    superResolutionProvider: () -> Configs.VideoPlayerSuperResolutionMode = {
        Configs.VideoPlayerSuperResolutionMode.OFF
    },
    onSuperResolutionChanged: (Configs.VideoPlayerSuperResolutionMode) -> Unit = {},
    frameInterpolationProvider: () -> Configs.VideoPlayerFrameInterpolationMode = {
        Configs.VideoPlayerFrameInterpolationMode.OFF
    },
    onFrameInterpolationChanged: (Configs.VideoPlayerFrameInterpolationMode) -> Unit = {},
    interpolationTargetFpsProvider: () -> Configs.VideoPlayerInterpolationTargetFps = {
        Configs.VideoPlayerInterpolationTargetFps.AUTO
    },
    onInterpolationTargetFpsChanged: (Configs.VideoPlayerInterpolationTargetFps) -> Unit = {},
    aiExecutionBackendProvider: () -> Configs.VideoPlayerAiExecutionBackend = {
        Configs.VideoPlayerAiExecutionBackend.AUTO
    },
    onAiExecutionBackendChanged: (Configs.VideoPlayerAiExecutionBackend) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val currentSuperResolution = superResolutionProvider()
    val currentFrameInterpolation = frameInterpolationProvider()
    val currentTargetFps = interpolationTargetFpsProvider()
    val currentAiExecutionBackend = aiExecutionBackendProvider()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    stringResource(R.string.settings_category_enhance) + " / " +
                    stringResource(R.string.ui_player_view_video_enhancement),
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.ui_player_view_enhancement_compatibility_warning),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = childPadding.start),
                )
            }

            item {
                Text(
                    text = stringResource(R.string.ui_player_view_super_resolution),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = childPadding.start),
                )
            }
            items(Configs.VideoPlayerSuperResolutionMode.entries.filter { !it.isLegacy }) { mode ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onSuperResolutionChanged(mode) },
                    ),
                    enabled = true,
                    selected = mode == currentSuperResolution,
                    headlineContent = { Text(stringResource(mode.labelResId)) },
                    supportingContent = {
                        Text(stringResource(mode.descriptionResId))
                    },
                    trailingContent = {
                        if (mode == currentSuperResolution) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                )
            }

            item {
                Text(
                    text = stringResource(R.string.ui_player_view_frame_interpolation),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(
                        horizontal = childPadding.start,
                        vertical = 6.dp,
                    ),
                )
            }
            items(Configs.VideoPlayerFrameInterpolationMode.entries.filter { !it.isLegacy }) { mode ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onFrameInterpolationChanged(mode) },
                    ),
                    enabled = true,
                    selected = mode == currentFrameInterpolation,
                    headlineContent = { Text(stringResource(mode.labelResId)) },
                    supportingContent = {
                        Text(stringResource(mode.descriptionResId))
                    },
                    trailingContent = {
                        if (mode == currentFrameInterpolation) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                )
            }

            item {
                Text(
                    text = stringResource(R.string.ui_player_view_interpolation_target_fps),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(
                        horizontal = childPadding.start,
                        vertical = 6.dp,
                    ),
                )
            }
            items(Configs.VideoPlayerInterpolationTargetFps.entries) { targetFps ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onInterpolationTargetFpsChanged(targetFps) },
                    ),
                    enabled = true,
                    selected = targetFps == currentTargetFps,
                    headlineContent = { Text(stringResource(targetFps.labelResId)) },
                    supportingContent = {
                        Text(stringResource(targetFps.descriptionResId))
                    },
                    trailingContent = {
                        if (targetFps == currentTargetFps) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                )
            }

            item {
                Text(
                    text = stringResource(R.string.ui_player_view_ai_execution_backend),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(
                        horizontal = childPadding.start,
                        vertical = 6.dp,
                    ),
                )
            }
            items(Configs.VideoPlayerAiExecutionBackend.entries) { backend ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onAiExecutionBackendChanged(backend) },
                    ),
                    enabled = true,
                    selected = backend == currentAiExecutionBackend,
                    headlineContent = { Text(stringResource(backend.labelResId)) },
                    supportingContent = {
                        Text(stringResource(backend.descriptionResId))
                    },
                    trailingContent = {
                        if (backend == currentAiExecutionBackend) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                )
            }

        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerEnhancementScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerEnhancementScreen()
    }
}
