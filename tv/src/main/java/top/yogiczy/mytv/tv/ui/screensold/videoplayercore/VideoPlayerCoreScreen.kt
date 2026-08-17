package top.yogiczy.mytv.tv.ui.screensold.videoplayercore

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import kotlinx.collections.immutable.toPersistentList
import top.yogiczy.mytv.tv.ui.material.Drawer
import top.yogiczy.mytv.tv.ui.material.DrawerPosition
import top.yogiczy.mytv.tv.ui.screensold.components.rememberScreenAutoCloseState
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager
import top.yogiczy.mytv.tv.ui.screensold.videoplayercore.components.VideoPlayerCoreItemList
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.backHandler
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.res.stringResource

@Composable
fun VideoPlayerCoreScreen(
    modifier: Modifier = Modifier,
    currentCoreProvider: () -> Configs.VideoPlayerCore = { Configs.VideoPlayerCore.IJK },
    onCoreChanged: (Configs.VideoPlayerCore) -> Unit = {},
    onClose: () -> Unit = {},
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)

    // 组件下载在 SettingsActivity（主进程）完成，本面板运行在 :player 进程，
    // NativeLibraryManager 的内存状态不跨进程同步 —— 每次打开时重新读盘校正。
    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
    }

    Drawer(
        modifier = modifier.backHandler { onClose() },
        onDismissRequest = onClose,
        position = DrawerPosition.End,
        header = { Text(stringResource(R.string.ui_channel_view_player1)) },
    ) {
        VideoPlayerCoreItemList(
            modifier = Modifier.width(268.dp),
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
