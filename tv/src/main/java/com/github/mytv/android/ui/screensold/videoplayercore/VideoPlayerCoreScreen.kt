package com.github.mytv.android.ui.screensold.videoplayercore

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.Text
import kotlinx.collections.immutable.toPersistentList
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerDefaults
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeLibraryManager
import com.github.mytv.android.ui.screensold.videoplayercore.components.VideoPlayerCoreItemList
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState

@Composable
fun VideoPlayerCoreScreen(
    modifier: Modifier = Modifier,
    currentCoreProvider: () -> Configs.VideoPlayerCore = { Configs.VideoPlayerCore.IJK },
    onCoreChanged: (Configs.VideoPlayerCore) -> Unit = {},
    hazeState: HazeState? = null,
    onClose: () -> Unit = {},
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)

    // 组件下载在 SettingsActivity（主进程）完成，本面板运行在 :player 进程，
    // NativeLibraryManager 的内存状态不跨进程同步 —— 每次打开时重新读盘校正。
    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
        NativeLibraryManager.checkStatus(NativeComponent.FSPLAYER)
        NativeLibraryManager.checkStatus(NativeComponent.MPV)
    }

    Drawer(
        modifier = modifier,
        onDismissRequest = onClose,
        position = DrawerPosition.End,
        contentWidth = DrawerDefaults.NarrowContentWidth,
        hazeState = hazeState,
        header = { Text(stringResource(R.string.ui_channel_view_player1)) },
    ) {
        VideoPlayerCoreItemList(
            modifier = Modifier.fillMaxWidth(),
            coreListProvider = { Configs.VideoPlayerCore.entries.toPersistentList() },
            currentCoreProvider = currentCoreProvider,
            onSelected = onCoreChanged,
            onUserAction = { screenAutoCloseState.active() },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun VideoPlayerCoreScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            VideoPlayerCoreScreen()
        }
    }
}
