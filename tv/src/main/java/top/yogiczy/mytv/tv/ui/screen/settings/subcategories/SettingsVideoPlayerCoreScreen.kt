package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import top.yogiczy.mytv.tv.ui.material.ListItem
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ComponentState
import kotlinx.coroutines.launch

@Composable
fun SettingsVideoPlayerCoreScreen(
    modifier: Modifier = Modifier,
    coreProvider: () -> Configs.VideoPlayerCore = { Configs.VideoPlayerCore.MEDIA3 },
    onCoreChanged: (Configs.VideoPlayerCore) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val coroutineScope = rememberCoroutineScope()

    val vlcState by NativeLibraryManager.state(NativeComponent.VLC).collectAsState()
    val ijkState by NativeLibraryManager.state(NativeComponent.IJK).collectAsState()

    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
    }

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { Text("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)} / ${stringResource(R.string.ui_player_view_player_core)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Configs.VideoPlayerCore.entries) { core ->
                val componentState = when (core) {
                    Configs.VideoPlayerCore.VLC -> vlcState
                    Configs.VideoPlayerCore.IJK -> ijkState
                    Configs.VideoPlayerCore.MEDIA3 -> ComponentState.Ready
                }
                val component = when (core) {
                    Configs.VideoPlayerCore.VLC -> NativeComponent.VLC
                    Configs.VideoPlayerCore.IJK -> NativeComponent.IJK
                    Configs.VideoPlayerCore.MEDIA3 -> null
                }

                val itemModifier = if (component == null || componentState is ComponentState.Ready) {
                    Modifier.handleKeyEvents(onSelect = { onCoreChanged(core) })
                } else {
                    Modifier
                }

                ListItem(
                    modifier = itemModifier,
                    headlineContent = { Text(core.label) },
                    supportingContent = {
                        Column {
                            Text(
                                when (core) {
                                    Configs.VideoPlayerCore.MEDIA3 -> stringResource(R.string.ui_video_player_core_media3_desc)
                                    Configs.VideoPlayerCore.IJK -> stringResource(R.string.ui_video_player_core_ijk_desc)
                                    Configs.VideoPlayerCore.VLC -> stringResource(R.string.ui_video_player_core_vlc_desc)
                                }
                            )
                            if (component != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                ComponentDownloadStatus(
                                    componentState = componentState,
                                    onDownload = {
                                        coroutineScope.launch {
                                            if (NativeLibraryManager.download(component)) {
                                                NativeLibraryManager.checkStatus(component)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    },
                    trailingContent = {
                        if (coreProvider() == core) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                    selected = false,
                )
            }
        }
    }
}

@Composable
private fun ComponentDownloadStatus(
    modifier: Modifier = Modifier,
    componentState: ComponentState,
    onDownload: () -> Unit,
) {
    Column(modifier = modifier) {
        when (componentState) {
            is ComponentState.NotDownloaded -> {
                Row {
                    Text("未下载", style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        modifier = Modifier.handleKeyEvents(onSelect = { onDownload() }),
                        onClick = {},
                    ) { Text("下载") }
                }
            }
            is ComponentState.Downloading -> {
                Text("下载中 ${(componentState.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(
                    progress = { componentState.progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
            is ComponentState.Verifying -> {
                Text("校验中…", style = MaterialTheme.typography.bodySmall)
            }
            is ComponentState.Extracting -> {
                Text("解压中…", style = MaterialTheme.typography.bodySmall)
            }
            is ComponentState.Ready -> {
                Row {
                    Text("已就绪", style = MaterialTheme.typography.bodySmall)
                    Icon(Filled.CheckCircle, contentDescription = null, modifier = Modifier.padding(start = 4.dp))
                }
            }
            is ComponentState.Error -> {
                Row {
                    Text("下载失败", style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.error))
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        modifier = Modifier.handleKeyEvents(onSelect = { onDownload() }),
                        onClick = {},
                    ) { Text("重新下载") }
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerCoreScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerCoreScreen()
    }
}
