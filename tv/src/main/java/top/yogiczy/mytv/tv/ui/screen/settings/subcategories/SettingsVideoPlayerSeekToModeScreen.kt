package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.material.ListItem
import top.yogiczy.mytv.tv.ui.material.Switch
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerSeekToMode
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.tv.ui.utils.adaptiveColumns

@Composable
fun SettingsVideoPlayerSeekToModeScreen(
    modifier: Modifier = Modifier,
    seekToModeProvider: () -> VideoPlayerSeekToMode = { VideoPlayerSeekToMode.RELOAD_URL },
    onSeekToModeChanged: (VideoPlayerSeekToMode) -> Unit = {},
    epgTimelineProvider: () -> Boolean = { false },
    onEpgTimelineChanged: (Boolean) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentSeekToMode = seekToModeProvider()
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { Text("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)} / ${stringResource(R.string.ui_player_view_seekto_mode)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            modifier = Modifier,
            columns = GridCells.Fixed(adaptiveColumns(landscape = 2, portrait = 1)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(VideoPlayerSeekToMode.entries) { mode ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(
                        onSelect = { onSeekToModeChanged(mode) },
                    ),
                    selected = mode == currentSeekToMode,
                    headlineContent = { Text(mode.label) },
                    trailingContent = {
                        if (currentSeekToMode == mode) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                )
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_epg_timeline),
                    supportingContent = stringResource(R.string.ui_player_view_epg_timeline_desc),
                    trailingContent = {
                        Switch(epgTimelineProvider(), null)
                    },
                    onSelect = {
                        onEpgTimelineChanged(!epgTimelineProvider())
                    },
                )
            }
        }
    }
}

@Preview
@Composable
private fun SettingsVideoPlayerSeekToModeScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerSeekToModeScreen()
    }
}
