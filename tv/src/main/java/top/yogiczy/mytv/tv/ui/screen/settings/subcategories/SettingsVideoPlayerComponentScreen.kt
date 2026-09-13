package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ComponentState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeLibraryManager
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.RealtimeAiComponentManager
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.RealtimeSuperResolutionModelManager
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme

private data class ComponentDeleteTarget(
    val displayName: String,
    val delete: suspend () -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsVideoPlayerComponentScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val vlcState by NativeLibraryManager.state(NativeComponent.VLC).collectAsState()
    val ijkState by NativeLibraryManager.state(NativeComponent.IJK).collectAsState()
    val onnxRuntimeState by NativeLibraryManager
        .state(NativeComponent.ONNX_RUNTIME_AI)
        .collectAsState()
    val onnxModelState by RealtimeSuperResolutionModelManager.state.collectAsState()
    val rifeState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.RIFE)
        .collectAsState()
    val esrganState by RealtimeVulkanEnhancementRuntimeManager
        .state(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
        .collectAsState()
    var pendingDeleteComponent by remember { mutableStateOf<ComponentDeleteTarget?>(null) }

    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
        NativeLibraryManager.checkStatus(NativeComponent.ONNX_RUNTIME_AI)
        RealtimeSuperResolutionModelManager.checkStatus()
        RealtimeVulkanEnhancementRuntimeManager.checkStatus(RealtimeVulkanRuntimeKind.RIFE)
        RealtimeVulkanEnhancementRuntimeManager.checkStatus(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
    }

    val currentOnnxRuntimeState = onnxRuntimeState
    val currentOnnxModelState = onnxModelState
    val aiComponentState: ComponentState = when {
        currentOnnxRuntimeState is ComponentState.Error -> currentOnnxRuntimeState
        currentOnnxModelState is RealtimeSuperResolutionModelManager.State.Error -> {
            ComponentState.Error(currentOnnxModelState.message)
        }
        currentOnnxRuntimeState is ComponentState.Downloading -> {
            ComponentState.Downloading(
                (currentOnnxRuntimeState.progress * 0.7f).coerceIn(0f, 0.7f),
            )
        }
        currentOnnxRuntimeState is ComponentState.Verifying -> ComponentState.Verifying
        currentOnnxRuntimeState is ComponentState.Extracting -> ComponentState.Extracting
        currentOnnxRuntimeState is ComponentState.Loading -> ComponentState.Loading
        currentOnnxRuntimeState !is ComponentState.Ready -> ComponentState.NotDownloaded
        currentOnnxModelState is RealtimeSuperResolutionModelManager.State.Downloading -> {
            ComponentState.Downloading(
                (0.7f + currentOnnxModelState.progress * 0.3f).coerceIn(0.7f, 1f),
            )
        }
        currentOnnxModelState is RealtimeSuperResolutionModelManager.State.Ready -> ComponentState.Ready
        else -> ComponentState.NotDownloaded
    }

    pendingDeleteComponent?.let { target ->
        val dismissFocusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { dismissFocusRequester.requestFocus() }

        AlertDialog(
            onDismissRequest = { pendingDeleteComponent = null },
            title = {
                Text(
                    text = "删除组件",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Text(
                    text = "确定删除「${target.displayName}」组件？删除后需重新下载才能使用。",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            confirmButton = {
                Surface(
                    onSelect = {
                        coroutineScope.launch {
                            target.delete()
                        }
                        pendingDeleteComponent = null
                    },
                ) {
                    Text("删除", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
            dismissButton = {
                Surface(
                    modifier = Modifier.focusRequester(dismissFocusRequester),
                    onSelect = {
                        pendingDeleteComponent = null
                    },
                ) {
                    Text("取消", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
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
            Text(
                text = stringResource(R.string.ui_player_view_enhancement_compatibility_warning),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            )
        }

        item {
            val state = vlcState
            val isReady = state is ComponentState.Ready
            val canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error

            SettingsListItem(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(firstItemFocusRequester),
                headlineContent = "${NativeComponent.VLC.displayName}组件",
                supportingContent = if (state is ComponentState.Error) {
                    "下载失败：${state.message.take(200)}"
                } else {
                    "用于VLC播放内核，需下载后使用"
                },
                trailingContent = {
                    Text(
                        when (state) {
                            is ComponentState.Ready -> "已安装"
                            is ComponentState.NotDownloaded -> "未下载"
                            is ComponentState.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
                            is ComponentState.Verifying -> "校验中…"
                            is ComponentState.Extracting -> "解压中…"
                            is ComponentState.Loading -> "加载中…"
                            is ComponentState.Error -> "下载失败"
                        }
                    )
                },
                onSelect = {
                    if (canDownload) {
                        NativeLibraryManager.download(NativeComponent.VLC)
                    }
                },
                onLongSelect = {
                    if (isReady) {
                        pendingDeleteComponent = ComponentDeleteTarget(NativeComponent.VLC.displayName) {
                            NativeLibraryManager.delete(NativeComponent.VLC)
                        }
                    }
                },
            )
        }

        item {
            val state = ijkState
            val isReady = state is ComponentState.Ready
            val canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error

            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = "${NativeComponent.IJK.displayName}组件",
                supportingContent = if (state is ComponentState.Error) {
                    "下载失败：${state.message.take(200)}"
                } else {
                    "用于IjkPlayer播放内核，需下载后使用"
                },
                trailingContent = {
                    Text(
                        when (state) {
                            is ComponentState.Ready -> "已安装"
                            is ComponentState.NotDownloaded -> "未下载"
                            is ComponentState.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
                            is ComponentState.Verifying -> "校验中…"
                            is ComponentState.Extracting -> "解压中…"
                            is ComponentState.Loading -> "加载中…"
                            is ComponentState.Error -> "下载失败"
                        }
                    )
                },
                onSelect = {
                    if (canDownload) {
                        NativeLibraryManager.download(NativeComponent.IJK)
                    }
                },
                onLongSelect = {
                    if (isReady) {
                        pendingDeleteComponent = ComponentDeleteTarget(NativeComponent.IJK.displayName) {
                            NativeLibraryManager.delete(NativeComponent.IJK)
                        }
                    }
                },
            )
        }

        item {
            val state = aiComponentState
            val isReady = state is ComponentState.Ready
            val isBusy = state is ComponentState.Downloading ||
                state is ComponentState.Verifying ||
                state is ComponentState.Extracting ||
                state is ComponentState.Loading
            val canDelete = !isBusy && (isReady || state is ComponentState.Error ||
                currentOnnxRuntimeState is ComponentState.Ready ||
                currentOnnxModelState is RealtimeSuperResolutionModelManager.State.Ready)
            val canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error

            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = "${NativeComponent.ONNX_RUNTIME_AI.displayName}组件",
                supportingContent = if (state is ComponentState.Error) {
                    "下载失败：${state.message.take(200)}"
                } else {
                    "按设备 ABI 下载 ONNX Runtime 原生库和 AI Lite 超分模型，供实时播放使用"
                },
                trailingContent = {
                    Text(
                        when (state) {
                            is ComponentState.Ready -> "已安装"
                            is ComponentState.NotDownloaded -> "未下载"
                            is ComponentState.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
                            is ComponentState.Verifying -> "校验中…"
                            is ComponentState.Extracting -> "解压中…"
                            is ComponentState.Loading -> "加载中…"
                            is ComponentState.Error -> "下载失败"
                        },
                    )
                },
                onSelect = {
                    if (canDownload) {
                        RealtimeAiComponentManager.download()
                    }
                },
                onLongSelect = {
                    if (canDelete) {
                        pendingDeleteComponent = ComponentDeleteTarget(
                            NativeComponent.ONNX_RUNTIME_AI.displayName,
                        ) {
                            RealtimeAiComponentManager.delete()
                        }
                    }
                },
            )
        }

        item {
            val state = rifeState
            val isReady = state is ComponentState.Ready
            val canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error

            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = "${NativeComponent.RIFE_VULKAN.displayName}组件",
                supportingContent = if (state is ComponentState.Error) {
                    "下载失败：${state.message.take(200)}"
                } else {
                    "按设备 ABI 下载 RIFE 光流插帧运行库和模型，供实时播放使用"
                },
                trailingContent = {
                    Text(
                        when (state) {
                            is ComponentState.Ready -> "已安装"
                            is ComponentState.NotDownloaded -> "未下载"
                            is ComponentState.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
                            is ComponentState.Verifying -> "校验中…"
                            is ComponentState.Extracting -> "解压中…"
                            is ComponentState.Loading -> "加载中…"
                            is ComponentState.Error -> "下载失败"
                        }
                    )
                },
                onSelect = {
                    if (canDownload) {
                        RealtimeVulkanEnhancementRuntimeManager.download(RealtimeVulkanRuntimeKind.RIFE)
                    }
                },
                onLongSelect = {
                    if (isReady) {
                        pendingDeleteComponent = ComponentDeleteTarget(
                            NativeComponent.RIFE_VULKAN.displayName,
                        ) {
                            RealtimeVulkanEnhancementRuntimeManager.delete(RealtimeVulkanRuntimeKind.RIFE)
                        }
                    }
                },
            )
        }

        item {
            val state = esrganState
            val isReady = state is ComponentState.Ready
            val canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error

            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = "${NativeComponent.REAL_ESRGAN_VULKAN.displayName}组件",
                supportingContent = if (state is ComponentState.Error) {
                    "下载失败：${state.message.take(200)}"
                } else {
                    "按设备 ABI 下载 Real-ESRGAN 超分运行库和 4 倍模型，供实时播放使用"
                },
                trailingContent = {
                    Text(
                        when (state) {
                            is ComponentState.Ready -> "已安装"
                            is ComponentState.NotDownloaded -> "未下载"
                            is ComponentState.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
                            is ComponentState.Verifying -> "校验中…"
                            is ComponentState.Extracting -> "解压中…"
                            is ComponentState.Loading -> "加载中…"
                            is ComponentState.Error -> "下载失败"
                        }
                    )
                },
                onSelect = {
                    if (canDownload) {
                        RealtimeVulkanEnhancementRuntimeManager.download(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
                    }
                },
                onLongSelect = {
                    if (isReady) {
                        pendingDeleteComponent = ComponentDeleteTarget(
                            NativeComponent.REAL_ESRGAN_VULKAN.displayName,
                        ) {
                            RealtimeVulkanEnhancementRuntimeManager.delete(
                                RealtimeVulkanRuntimeKind.REAL_ESRGAN,
                            )
                        }
                    }
                },
            )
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
