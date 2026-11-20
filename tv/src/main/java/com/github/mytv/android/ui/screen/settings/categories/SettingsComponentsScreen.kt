package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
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
import com.github.mytv.android.cast.CastAirPlayRuntimeManager
import com.github.mytv.android.R
import com.github.mytv.android.php.PhpRuntimeManager
import com.github.mytv.android.python.PythonRuntimeManager
import com.github.mytv.android.services.ServiceRegistry
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.rememberInstalledAsrModels
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRModel
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRModelManager
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRModels
import com.github.mytv.android.ui.screensold.videoplayer.player.ComponentState
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeLibraryManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeAiComponentManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeSuperResolutionModelManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import com.github.mytv.android.ui.screensold.videoplayer.player.SherpaNativeLoader
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.util.utils.humanizeBytes

private data class ComponentDeleteTarget(
    val displayName: String,
    val delete: suspend () -> Unit,
)

/**
 * 组件下载：统一管理所有需要外部下载的组件（运行库 / 播放内核 / 识别模型）。
 */
@Composable
fun SettingsComponentsScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val vlcState by NativeLibraryManager.state(NativeComponent.VLC).collectAsState()
    val ijkState by NativeLibraryManager.state(NativeComponent.IJK).collectAsState()
    val fsPlayerState by NativeLibraryManager.state(NativeComponent.FSPLAYER).collectAsState()
    val mpvState by NativeLibraryManager.state(NativeComponent.MPV).collectAsState()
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
    val sherpaState by SherpaNativeLoader.state.collectAsState()
    val pythonRuntimeState by PythonRuntimeManager.state.collectAsState()
    val phpRuntimeState by PhpRuntimeManager.state.collectAsState()
    val castAirPlayState by CastAirPlayRuntimeManager.state.collectAsState()
    val asrDownloadState by ASRModelManager.downloadState.collectAsState()

    var asrModelRevision by remember { mutableStateOf(0L) }
    val installedAsrModels by rememberInstalledAsrModels(asrModelRevision)
    var pendingDeleteComponent by remember { mutableStateOf<ComponentDeleteTarget?>(null) }
    var pendingDeleteAsrModel by remember { mutableStateOf<ASRModel?>(null) }

    LaunchedEffect(Unit) {
        NativeLibraryManager.checkStatus(NativeComponent.VLC)
        NativeLibraryManager.checkStatus(NativeComponent.IJK)
        NativeLibraryManager.checkStatus(NativeComponent.FSPLAYER)
        NativeLibraryManager.checkStatus(NativeComponent.MPV)
        NativeLibraryManager.checkStatus(NativeComponent.ONNX_RUNTIME_AI)
        RealtimeSuperResolutionModelManager.checkStatus()
        RealtimeVulkanEnhancementRuntimeManager.checkStatus(RealtimeVulkanRuntimeKind.RIFE)
        RealtimeVulkanEnhancementRuntimeManager.checkStatus(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
        PythonRuntimeManager.checkStatus()
        PhpRuntimeManager.checkStatus()
        CastAirPlayRuntimeManager.checkStatus()
    }
    LaunchedEffect(asrDownloadState) {
        if (asrDownloadState is ASRModelManager.DownloadState.Done ||
            asrDownloadState is ASRModelManager.DownloadState.Error
        ) {
            asrModelRevision = System.currentTimeMillis()
        }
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
                        coroutineScope.launch { target.delete() }
                        pendingDeleteComponent = null
                    },
                ) {
                    Text("删除", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
            dismissButton = {
                Surface(
                    modifier = Modifier.focusRequester(dismissFocusRequester),
                    onSelect = { pendingDeleteComponent = null },
                ) {
                    Text("取消", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
        )
    }

    pendingDeleteAsrModel?.let { model ->
        val dismissFocusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { dismissFocusRequester.requestFocus() }

        AlertDialog(
            onDismissRequest = { pendingDeleteAsrModel = null },
            title = {
                Text(
                    text = "删除模型",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Text(
                    text = "确定删除「${model.name}」模型文件？删除后需重新下载才能使用。",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            confirmButton = {
                Surface(
                    onSelect = {
                        pendingDeleteAsrModel = null
                        coroutineScope.launch {
                            ASRModelManager.deleteModel(model)
                            asrModelRevision++
                        }
                    },
                ) {
                    Text("删除", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
            dismissButton = {
                Surface(
                    modifier = Modifier.focusRequester(dismissFocusRequester),
                    onSelect = { pendingDeleteAsrModel = null },
                ) {
                    Text("取消", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
        )
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.settings_category_cast)} / " +
                    "${stringResource(R.string.ui_settings_components)}"
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            val state = pythonRuntimeState
            val runtimeTitle = stringResource(R.string.ui_python_service_runtime)
            ComponentDownloadRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(firstItemFocusRequester),
                title = runtimeTitle,
                description = stringResource(R.string.settings_component_python_desc),
                stateText = when (state) {
                    is PythonRuntimeManager.State.Ready -> "已安装"
                    is PythonRuntimeManager.State.NotDownloaded -> "未下载"
                    is PythonRuntimeManager.State.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
                    is PythonRuntimeManager.State.Verifying -> "校验中…"
                    is PythonRuntimeManager.State.Extracting -> "解压中…"
                    is PythonRuntimeManager.State.Error -> "下载失败"
                    is PythonRuntimeManager.State.Unsupported ->
                        stringResource(R.string.ui_python_service_runtime_unsupported)
                },
                error = (state as? PythonRuntimeManager.State.Error)?.message,
                canDownload = state is PythonRuntimeManager.State.NotDownloaded ||
                    state is PythonRuntimeManager.State.Error,
                isReady = state is PythonRuntimeManager.State.Ready,
                onDownload = {
                    PythonRuntimeManager.download {
                        ServiceRegistry.startEnabled(Configs.pythonServiceList)
                    }
                },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget(runtimeTitle) {
                        PythonRuntimeManager.delete()
                    }
                },
            )
        }

        item {
            val state = phpRuntimeState
            val runtimeTitle = stringResource(R.string.ui_php_service_runtime)
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = runtimeTitle,
                description = stringResource(R.string.settings_component_php_desc),
                stateText = when (state) {
                    is PhpRuntimeManager.State.Ready -> "已安装"
                    is PhpRuntimeManager.State.NotDownloaded -> "未下载"
                    is PhpRuntimeManager.State.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
                    is PhpRuntimeManager.State.Verifying -> "校验中…"
                    is PhpRuntimeManager.State.Extracting -> "解压中…"
                    is PhpRuntimeManager.State.Error -> "下载失败"
                    is PhpRuntimeManager.State.Unsupported ->
                        stringResource(R.string.ui_python_service_runtime_unsupported)
                },
                error = (state as? PhpRuntimeManager.State.Error)?.message,
                canDownload = state is PhpRuntimeManager.State.NotDownloaded ||
                    state is PhpRuntimeManager.State.Error,
                isReady = state is PhpRuntimeManager.State.Ready,
                onDownload = {
                    PhpRuntimeManager.download {
                        ServiceRegistry.startEnabled(Configs.pythonServiceList)
                    }
                },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget(runtimeTitle) {
                        PhpRuntimeManager.delete()
                    }
                },
            )
        }

        item {
            val state = castAirPlayState
            val runtimeTitle = stringResource(R.string.ui_cast_airplay_runtime)
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = runtimeTitle,
                description = stringResource(R.string.ui_cast_airplay_runtime_desc),
                stateText = when (state) {
                    is CastAirPlayRuntimeManager.State.Ready ->
                        "已安装 ${CastAirPlayRuntimeManager.VERSION}"

                    is CastAirPlayRuntimeManager.State.NotDownloaded -> "未下载"
                    is CastAirPlayRuntimeManager.State.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
                    is CastAirPlayRuntimeManager.State.Verifying -> "校验中…"
                    is CastAirPlayRuntimeManager.State.Error -> "下载失败"
                    is CastAirPlayRuntimeManager.State.Unsupported ->
                        stringResource(R.string.ui_python_service_runtime_unsupported)
                },
                error = (state as? CastAirPlayRuntimeManager.State.Error)?.message,
                canDownload = state is CastAirPlayRuntimeManager.State.NotDownloaded ||
                    state is CastAirPlayRuntimeManager.State.Error,
                isReady = state is CastAirPlayRuntimeManager.State.Ready,
                onDownload = { CastAirPlayRuntimeManager.ensureInstalled() },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget(runtimeTitle) {
                        CastAirPlayRuntimeManager.uninstall()
                    }
                },
            )
        }

        item {
            val state = sherpaState
            val installed = remember(state) { SherpaNativeLoader.isRuntimeInstalled() }
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(R.string.ui_components_sherpa),
                description = stringResource(R.string.ui_components_sherpa_desc),
                stateText = when (state) {
                    is SherpaNativeLoader.State.Ready -> "已加载"
                    is SherpaNativeLoader.State.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
                    is SherpaNativeLoader.State.Extracting -> "解压中…"
                    is SherpaNativeLoader.State.Loading -> "加载中…"
                    is SherpaNativeLoader.State.Error -> "下载失败"
                    is SherpaNativeLoader.State.Idle -> if (installed) "已下载" else "未下载"
                },
                error = (state as? SherpaNativeLoader.State.Error)?.message,
                canDownload = state is SherpaNativeLoader.State.Idle ||
                    state is SherpaNativeLoader.State.Error,
                isReady = installed || state is SherpaNativeLoader.State.Ready,
                onDownload = { coroutineScope.launch { SherpaNativeLoader.ensureLoaded() } },
            )
        }

        item {
            val runtimeState = onnxRuntimeState
            val modelState = onnxModelState
            val state: ComponentState = when {
                runtimeState is ComponentState.Error -> runtimeState
                modelState is RealtimeSuperResolutionModelManager.State.Error ->
                    ComponentState.Error(modelState.message)

                runtimeState is ComponentState.Downloading ->
                    ComponentState.Downloading((runtimeState.progress * 0.7f).coerceIn(0f, 0.7f))

                runtimeState is ComponentState.Verifying -> ComponentState.Verifying
                runtimeState is ComponentState.Extracting -> ComponentState.Extracting
                runtimeState is ComponentState.Loading -> ComponentState.Loading
                runtimeState !is ComponentState.Ready -> ComponentState.NotDownloaded
                modelState is RealtimeSuperResolutionModelManager.State.Downloading ->
                    ComponentState.Downloading((0.7f + modelState.progress * 0.3f).coerceIn(0.7f, 1f))

                modelState is RealtimeSuperResolutionModelManager.State.Ready -> ComponentState.Ready
                else -> ComponentState.NotDownloaded
            }
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = "${NativeComponent.ONNX_RUNTIME_AI.displayName} + AI 模型",
                description = "用于实时超分辨率，需下载后使用",
                stateText = componentStateText(state),
                error = (state as? ComponentState.Error)?.message,
                canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error,
                isReady = state is ComponentState.Ready,
                onDownload = { RealtimeAiComponentManager.download() },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget(
                        "${NativeComponent.ONNX_RUNTIME_AI.displayName} + AI 模型",
                    ) {
                        RealtimeAiComponentManager.delete()
                    }
                },
            )
        }

        item {
            val state = rifeState
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = "RIFE 补帧运行库",
                description = "实时补帧（Vulkan），需下载后使用",
                stateText = componentStateText(state),
                error = (state as? ComponentState.Error)?.message,
                canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error,
                isReady = state is ComponentState.Ready,
                onDownload = {
                    RealtimeVulkanEnhancementRuntimeManager.download(RealtimeVulkanRuntimeKind.RIFE)
                },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget("RIFE 补帧运行库") {
                        RealtimeVulkanEnhancementRuntimeManager.delete(RealtimeVulkanRuntimeKind.RIFE)
                    }
                },
            )
        }

        item {
            val state = esrganState
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = "Real-ESRGAN 超分运行库",
                description = "实时超分辨率（Vulkan），需下载后使用",
                stateText = componentStateText(state),
                error = (state as? ComponentState.Error)?.message,
                canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error,
                isReady = state is ComponentState.Ready,
                onDownload = {
                    RealtimeVulkanEnhancementRuntimeManager.download(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
                },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget("Real-ESRGAN 超分运行库") {
                        RealtimeVulkanEnhancementRuntimeManager.delete(RealtimeVulkanRuntimeKind.REAL_ESRGAN)
                    }
                },
            )
        }

        item {
            val state = vlcState
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = NativeComponent.VLC.displayName,
                description = "用于VLC播放内核，需下载后使用",
                stateText = componentStateText(state),
                error = (state as? ComponentState.Error)?.message,
                canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error,
                isReady = state is ComponentState.Ready,
                onDownload = { NativeLibraryManager.download(NativeComponent.VLC) },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget("VLC 播放内核") {
                        NativeLibraryManager.delete(NativeComponent.VLC)
                    }
                },
            )
        }

        item {
            val state = ijkState
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = NativeComponent.IJK.displayName,
                description = "用于IJK播放内核，需下载后使用",
                stateText = componentStateText(state),
                error = (state as? ComponentState.Error)?.message,
                canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error,
                isReady = state is ComponentState.Ready,
                onDownload = { NativeLibraryManager.download(NativeComponent.IJK) },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget("IJK 播放内核") {
                        NativeLibraryManager.delete(NativeComponent.IJK)
                    }
                },
            )
        }

        item {
            val state = fsPlayerState
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = NativeComponent.FSPLAYER.displayName,
                description = "用于 FSPlayer 播放内核，需下载后使用",
                stateText = componentStateText(state),
                error = (state as? ComponentState.Error)?.message,
                canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error,
                isReady = state is ComponentState.Ready,
                onDownload = { NativeLibraryManager.download(NativeComponent.FSPLAYER) },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget("FSPlayer 播放内核") {
                        NativeLibraryManager.delete(NativeComponent.FSPLAYER)
                    }
                },
            )
        }

        item {
            val state = mpvState
            ComponentDownloadRow(
                modifier = Modifier.fillMaxWidth(),
                title = NativeComponent.MPV.displayName,
                description = "用于 MPV 播放内核，需下载后使用",
                stateText = componentStateText(state),
                error = (state as? ComponentState.Error)?.message,
                canDownload = state is ComponentState.NotDownloaded || state is ComponentState.Error,
                isReady = state is ComponentState.Ready,
                onDownload = { NativeLibraryManager.download(NativeComponent.MPV) },
                onDelete = {
                    pendingDeleteComponent = ComponentDeleteTarget("MPV 播放内核") {
                        NativeLibraryManager.delete(NativeComponent.MPV)
                    }
                },
            )
        }

        for ((category, models) in ASRModels.grouped) {
            item(key = "asr-category-${category.name}") {
                Text(
                    text = "${stringResource(R.string.ui_components_asr_models)} · ${category.displayName}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            for (model in models) {
                item(key = model.id, contentType = "asr-model") {
                    val isDownloaded = model.isCloud || installedAsrModels?.contains(model.id) == true
                    val isBusy = asrDownloadState.let {
                        ((it is ASRModelManager.DownloadState.Downloading && it.modelId == model.id) ||
                            (it is ASRModelManager.DownloadState.Extracting && it.modelId == model.id))
                    }
                    val error = (asrDownloadState as? ASRModelManager.DownloadState.Error)
                        ?.let { if (it.modelId == model.id) it.message else null }

                    ComponentDownloadRow(
                        modifier = Modifier.fillMaxWidth(),
                        title = model.name,
                        description = model.language + " · " + model.size,
                        stateText = when {
                            isBusy && asrDownloadState is ASRModelManager.DownloadState.Downloading -> {
                                val downloading = asrDownloadState as ASRModelManager.DownloadState.Downloading
                                // 镜像不发 Content-Length 时百分比恒 0，改显示已下载体积
                                if (downloading.totalBytes > 0) "下载中 ${(downloading.progress * 100).toInt()}%"
                                else "下载中 ${downloading.downloadedBytes.humanizeBytes()}"
                            }

                            isBusy -> "解压中…"
                            model.isCloud -> "云端"
                            isDownloaded -> "已下载"
                            else -> "未下载"
                        },
                        error = error,
                        canDownload = installedAsrModels != null && !model.isCloud && !isDownloaded && !isBusy,
                        isReady = isDownloaded,
                        onDownload = { coroutineScope.launch { ASRModelManager.downloadModel(model) } },
                        onDelete = if (isDownloaded && !model.isCloud) {
                            { pendingDeleteAsrModel = model }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ComponentDownloadRow(
    modifier: Modifier = Modifier,
    title: String,
    description: String,
    stateText: String,
    error: String?,
    canDownload: Boolean,
    isReady: Boolean,
    onDownload: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    SettingsListItem(
        modifier = modifier,
        headlineContent = title,
        supportingContent = if (!error.isNullOrBlank()) "下载失败：${error.take(200)}" else description,
        trailingContent = { Text(stateText) },
        onSelect = { if (canDownload) onDownload() },
        onLongSelect = { if (isReady && onDelete != null) onDelete() },
    )
}

private fun componentStateText(state: ComponentState): String = when (state) {
    is ComponentState.Ready -> "已安装"
    is ComponentState.NotDownloaded -> "未下载"
    is ComponentState.Downloading -> "下载中 ${(state.progress * 100).toInt()}%"
    is ComponentState.Verifying -> "校验中…"
    is ComponentState.Extracting -> "解压中…"
    is ComponentState.Loading -> "加载中…"
    is ComponentState.Error -> "下载失败"
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsComponentsScreenPreview() {
    MyTvTheme {
        SettingsComponentsScreen()
    }
}
