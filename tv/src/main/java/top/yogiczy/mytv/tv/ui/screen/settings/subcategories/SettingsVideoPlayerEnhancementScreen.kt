package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.material.ListItem
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NeuralVideoEnhancementBackend
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NeuralVideoEnhancementEngine
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NeuralVideoEnhancementState
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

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
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val coroutineScope = rememberCoroutineScope()
    val currentSuperResolution = superResolutionProvider()
    val currentFrameInterpolation = frameInterpolationProvider()
    val rifeState by NeuralVideoEnhancementEngine
        .state(NeuralVideoEnhancementBackend.RIFE)
        .collectAsState()
    val realEsrganState by NeuralVideoEnhancementEngine
        .state(NeuralVideoEnhancementBackend.REAL_ESRGAN)
        .collectAsState()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = {
            Text(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    stringResource(R.string.ui_channel_view_player) + " / " +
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
                    text = stringResource(R.string.ui_player_view_super_resolution),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = childPadding.start),
                )
            }
            items(Configs.VideoPlayerSuperResolutionMode.entries) { mode ->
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
            items(Configs.VideoPlayerFrameInterpolationMode.entries) { mode ->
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
                    text = stringResource(R.string.ui_player_view_neural_backend_models),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(
                        horizontal = childPadding.start,
                        vertical = 6.dp,
                    ),
                )
            }
            item {
                Text(
                    text = stringResource(R.string.ui_player_view_neural_backend_models_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = childPadding.start),
                )
            }
            items(NeuralVideoEnhancementBackend.entries) { backend ->
                val state = when (backend) {
                    NeuralVideoEnhancementBackend.RIFE -> rifeState
                    NeuralVideoEnhancementBackend.REAL_ESRGAN -> realEsrganState
                }
                val isBusy = state is NeuralVideoEnhancementState.Downloading ||
                    state is NeuralVideoEnhancementState.Extracting ||
                    state is NeuralVideoEnhancementState.Loading
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = {
                            if (!isBusy && state !is NeuralVideoEnhancementState.Ready) {
                                coroutineScope.launch {
                                    NeuralVideoEnhancementEngine.ensureReady(backend)
                                }
                            }
                        },
                    ),
                    enabled = !isBusy,
                    selected = state is NeuralVideoEnhancementState.Ready,
                    headlineContent = {
                        Text(
                            stringResource(
                                when (backend) {
                                    NeuralVideoEnhancementBackend.RIFE ->
                                        R.string.ui_player_view_neural_backend_rife
                                    NeuralVideoEnhancementBackend.REAL_ESRGAN ->
                                        R.string.ui_player_view_neural_backend_realesrgan
                                },
                            ),
                        )
                    },
                    supportingContent = {
                        Text(
                            stringResource(
                                when (backend) {
                                    NeuralVideoEnhancementBackend.RIFE ->
                                        R.string.ui_player_view_neural_backend_rife_desc
                                    NeuralVideoEnhancementBackend.REAL_ESRGAN ->
                                        R.string.ui_player_view_neural_backend_realesrgan_desc
                                },
                            ),
                        )
                    },
                    trailingContent = {
                        Text(neuralBackendStateLabel(state))
                    },
                )
            }
        }
    }
}

@Composable
private fun neuralBackendStateLabel(state: NeuralVideoEnhancementState): String = when (state) {
    NeuralVideoEnhancementState.Idle -> stringResource(R.string.ui_player_view_neural_backend_prepare)
    is NeuralVideoEnhancementState.Downloading -> stringResource(
        R.string.ui_player_view_neural_backend_downloading,
        (state.progress * 100).toInt(),
    )
    NeuralVideoEnhancementState.Extracting ->
        stringResource(R.string.ui_player_view_neural_backend_extracting)
    NeuralVideoEnhancementState.Loading ->
        stringResource(R.string.ui_player_view_neural_backend_loading)
    NeuralVideoEnhancementState.Ready ->
        stringResource(R.string.ui_player_view_neural_backend_ready)
    is NeuralVideoEnhancementState.Error -> stringResource(
        R.string.ui_player_view_neural_backend_error,
        state.message.take(80),
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerEnhancementScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerEnhancementScreen()
    }
}
