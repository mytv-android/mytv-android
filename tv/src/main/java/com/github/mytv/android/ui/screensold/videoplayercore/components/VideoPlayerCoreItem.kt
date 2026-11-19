package com.github.mytv.android.ui.screensold.videoplayercore.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.ui.screensold.components.OverlayListItem
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeLibraryManager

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
    val fsState by NativeLibraryManager.state(NativeComponent.FSPLAYER).collectAsState()
    val mpvState by NativeLibraryManager.state(NativeComponent.MPV).collectAsState()

    val componentState = when (core) {
        Configs.VideoPlayerCore.IJK -> ijkState
        Configs.VideoPlayerCore.VLC -> vlcState
        Configs.VideoPlayerCore.MPV -> mpvState
        Configs.VideoPlayerCore.FS -> fsState
        else -> null
    }
    val notReady = componentState != null && componentState !is ComponentState.Ready

    OverlayListItem(
        modifier = modifier
            .ifElse(isSelected, Modifier.focusOnLaunchedSaveable())
            .handleKeyEvents(onSelect = onSelected),
        selected = isSelected,
        headline = core.label,
        // 说明 14sp（原 11sp）
        supporting = if (notReady) "未下载" else null,
        supportingColor = MaterialTheme.colorScheme.error,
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
