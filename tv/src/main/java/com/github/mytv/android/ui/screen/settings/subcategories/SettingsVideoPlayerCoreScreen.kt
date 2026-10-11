package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeLibraryManager
import com.github.mytv.android.ui.utils.adaptiveColumns

@Composable
fun SettingsVideoPlayerCoreScreen(
    modifier: Modifier = Modifier,
    coreProvider: () -> Configs.VideoPlayerCore = { Configs.VideoPlayerCore.MEDIA3 },
    onCoreChanged: (Configs.VideoPlayerCore) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val ijkState by NativeLibraryManager.state(NativeComponent.IJK).collectAsState()
    val vlcState by NativeLibraryManager.state(NativeComponent.VLC).collectAsState()

    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
    }

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)} / ${stringResource(R.string.ui_player_view_player_core)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 2, portrait = 1)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Configs.VideoPlayerCore.entries) { core ->
                val componentState = when (core) {
                    Configs.VideoPlayerCore.IJK -> ijkState
                    Configs.VideoPlayerCore.VLC -> vlcState
                    else -> null
                }
                val notReady = componentState != null && componentState !is ComponentState.Ready

                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { onCoreChanged(core) }),
                    headlineContent = { Text(core.label) },
                    supportingContent = {
                        Text(
                            when (core) {
                                Configs.VideoPlayerCore.MEDIA3 -> stringResource(R.string.ui_video_player_core_media3_desc)
                                Configs.VideoPlayerCore.IJK -> {
                                    if (notReady) "未下载，请先到「组件下载」中下载"
                                    else stringResource(R.string.ui_video_player_core_ijk_desc)
                                }
                                Configs.VideoPlayerCore.VLC -> {
                                    if (notReady) "未下载，请先到「组件下载」中下载"
                                    else stringResource(R.string.ui_video_player_core_vlc_desc)
                                }
                            }
                        )
                    },
                    trailingContent = {
                        if (coreProvider() == core) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                    selected = coreProvider() == core,
                )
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
