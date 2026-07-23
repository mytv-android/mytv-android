package top.yogiczy.mytv.tv.ui.screensold.videoplayercore.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.material.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunchedSaveable
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.ifElse
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ComponentState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager

@Composable
fun VideoPlayerCoreItem(
    modifier: Modifier = Modifier,
    coreProvider: () -> Configs.VideoPlayerCore = { Configs.VideoPlayerCore.IJK },
    isSelectedProvider: () -> Boolean = { false },
    onSelected: () -> Unit = {},
) {
    val core = coreProvider()
    val isSelected = isSelectedProvider()

    val ijkState by NativeLibraryManager.state(NativeComponent.IJK).collectAsState()
    val vlcState by NativeLibraryManager.state(NativeComponent.VLC).collectAsState()

    val componentState = when (core) {
        Configs.VideoPlayerCore.IJK -> ijkState
        Configs.VideoPlayerCore.VLC -> vlcState
        else -> null
    }
    val notReady = componentState != null && componentState !is ComponentState.Ready

    ListItem(
        modifier = modifier
            .ifElse(isSelected, Modifier.focusOnLaunchedSaveable())
            .handleKeyEvents(onSelect = onSelected),
        selected = isSelected,
        headlineContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(core.label)
                if (notReady) {
                    Text(
                        text = "未下载",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        trailingContent = {
            RadioButton(selected = isSelected, onClick = {})
        },
    )
}

@Preview
@Composable
private fun VideoPlayerCoreItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            VideoPlayerCoreItem(
                coreProvider = { Configs.VideoPlayerCore.IJK },
                isSelectedProvider = { true },
            )

            VideoPlayerCoreItem(
                coreProvider = { Configs.VideoPlayerCore.IJK },
            )
        }
    }
}
