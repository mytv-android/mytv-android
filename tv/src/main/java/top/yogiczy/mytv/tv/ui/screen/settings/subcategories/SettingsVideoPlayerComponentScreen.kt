package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.tv.ui.material.ListItem
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ComponentState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.focus.focusRequester

@Composable
fun SettingsVideoPlayerComponentScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val vlcState by NativeLibraryManager.state(NativeComponent.VLC).collectAsState()
    val ijkState by NativeLibraryManager.state(NativeComponent.IJK).collectAsState()
    var pendingDeleteComponent by remember { mutableStateOf<NativeComponent?>(null) }

    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
    }

    // Delete confirmation dialog
    pendingDeleteComponent?.let { component ->
        val currentCore = Configs.videoPlayerCore
        val isCurrentCore = when (component) {
            NativeComponent.VLC -> currentCore == Configs.VideoPlayerCore.VLC
            NativeComponent.IJK -> currentCore == Configs.VideoPlayerCore.IJK
        }

        AlertDialog(
            onDismissRequest = { pendingDeleteComponent = null },
            title = {
                Text(
                    text = "删除${component.displayName}",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Text(
                    text = if (isCurrentCore)
                        "当前正在使用${component.displayName}，删除后播放器将无法正常工作。确定删除？"
                    else
                        "确定删除${component.displayName}？",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            confirmButton = {
                Surface(
                    modifier = Modifier.handleKeyEvents(onSelect = {
                        coroutineScope.launch {
                            NativeLibraryManager.delete(component)
                        }
                        pendingDeleteComponent = null
                    }),
                ) {
                    Text(
                        "删除",
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                    )
                }
            },
            dismissButton = {
                Surface(
                    modifier = Modifier.handleKeyEvents(onSelect = {
                        pendingDeleteComponent = null
                    }),
                ) {
                    Text(
                        "取消",
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                    )
                }
            },
        )
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            Text("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_player)} / 播放组件管理")
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            ComponentItem(
                component = NativeComponent.VLC,
                componentState = vlcState,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(firstItemFocusRequester),
                onDownload = {
                    coroutineScope.launch {
                        if (NativeLibraryManager.download(NativeComponent.VLC)) {
                            NativeLibraryManager.checkStatus(NativeComponent.VLC)
                        }
                    }
                },
                onDelete = { pendingDeleteComponent = NativeComponent.VLC },
            )
        }

        item {
            ComponentItem(
                component = NativeComponent.IJK,
                componentState = ijkState,
                modifier = Modifier.fillMaxWidth(),
                onDownload = {
                    coroutineScope.launch {
                        if (NativeLibraryManager.download(NativeComponent.IJK)) {
                            NativeLibraryManager.checkStatus(NativeComponent.IJK)
                        }
                    }
                },
                onDelete = { pendingDeleteComponent = NativeComponent.IJK },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ComponentItem(
    component: NativeComponent,
    componentState: ComponentState,
    modifier: Modifier = Modifier,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    ListItem(
        modifier = modifier,
        headlineContent = { Text("${component.displayName}组件") },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "用于${component.displayName}播放内核，需要手动下载后使用。",
                    style = MaterialTheme.typography.bodySmall,
                )
                ComponentStateContent(
                    componentState = componentState,
                    onDownload = onDownload,
                    onDelete = onDelete,
                )
            }
        },
        selected = false,
    )
}

@Composable
private fun ComponentStateContent(
    componentState: ComponentState,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    when (componentState) {
        is ComponentState.NotDownloaded -> {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("未下载", style = MaterialTheme.typography.bodySmall)
                Button(
                    onClick = onDownload,
                    modifier = Modifier.handleKeyEvents(onSelect = onDownload),
                ) { Text("下载") }
            }
        }

        is ComponentState.Downloading -> {
            Text(
                "下载中 ${(componentState.progress * 100).toInt()}%",
                style = MaterialTheme.typography.bodySmall,
            )
            LinearProgressIndicator(
                progress = { componentState.progress },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is ComponentState.Verifying -> {
            Text("校验中…", style = MaterialTheme.typography.bodySmall)
        }

        is ComponentState.Extracting -> {
            Text("解压中…", style = MaterialTheme.typography.bodySmall)
        }

        is ComponentState.Ready -> {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row {
                    Text("已安装", style = MaterialTheme.typography.bodySmall)
                    Icon(
                        Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                OutlinedButton(
                    onClick = onDownload,
                    modifier = Modifier.handleKeyEvents(onSelect = onDownload),
                ) { Text("重新下载") }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.handleKeyEvents(onSelect = onDelete),
                ) { Text("删除") }
            }
        }

        is ComponentState.Error -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "下载失败：${componentState.message}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.error,
                    ),
                )
                Button(
                    onClick = onDownload,
                    modifier = Modifier.handleKeyEvents(onSelect = onDownload),
                ) { Text("重新下载") }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerComponentScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerComponentScreen()
    }
}
