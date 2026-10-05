package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.python.PythonRuntimeManager
import top.yogiczy.mytv.tv.python.PythonService
import top.yogiczy.mytv.tv.python.PythonServiceList
import top.yogiczy.mytv.tv.python.PythonServiceManager
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.tv.ui.material.Switch
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsCategoryScreen
import top.yogiczy.mytv.tv.ui.screen.settings.components.SettingsListItem
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme

/**
 * Python 服务（应用内查看/开关；添加与编辑在网页面板完成）。
 */
@Composable
fun SettingsPythonServiceScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onBackPressed: () -> Unit = {},
) {
    val runtimeState by PythonRuntimeManager.state.collectAsState()
    val serviceStates by PythonServiceManager.states.collectAsState()
    val services = settingsViewModel.pythonServiceList
    var pendingDelete by remember { mutableStateOf<PythonService?>(null) }
    var pendingRuntimeDelete by remember { mutableStateOf(false) }
    val stringNeedRuntime = stringResource(R.string.ui_python_service_need_runtime)
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        PythonRuntimeManager.checkStatus()
    }
    // 就绪状态由脚本写入的 state.json 决定，页面停留期间轮询刷新
    LaunchedEffect(Unit) {
        while (true) {
            PythonServiceManager.refreshStatuses(settingsViewModel.pythonServiceList)
            delay(3000)
        }
    }

    pendingDelete?.let { target ->
        val dismissFocusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { dismissFocusRequester.requestFocus() }

        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = {
                Text(
                    text = "删除服务",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Text(
                    text = "确定删除「${target.name}」？脚本与日志将一并删除。",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            confirmButton = {
                Surface(
                    onSelect = {
                        settingsViewModel.pythonServiceList =
                            PythonServiceList(services.filter { it.id != target.id })
                        PythonServiceManager.removeService(target.id)
                        pendingDelete = null
                    },
                ) {
                    Text("删除", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
            dismissButton = {
                Surface(
                    modifier = Modifier.focusRequester(dismissFocusRequester),
                    onSelect = { pendingDelete = null },
                ) {
                    Text("取消", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
        )
    }

    if (pendingRuntimeDelete) {
        val dismissFocusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { dismissFocusRequester.requestFocus() }

        AlertDialog(
            onDismissRequest = { pendingRuntimeDelete = false },
            title = {
                Text(
                    text = "删除运行环境",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Text(
                    text = "确定删除 Python 运行环境？已添加的服务脚本会保留，重新下载后可继续使用。",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            confirmButton = {
                Surface(
                    onSelect = {
                        coroutineScope.launch { PythonRuntimeManager.delete() }
                        pendingRuntimeDelete = false
                    },
                ) {
                    Text("删除", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
            dismissButton = {
                Surface(
                    modifier = Modifier.focusRequester(dismissFocusRequester),
                    onSelect = { pendingRuntimeDelete = false },
                ) {
                    Text("取消", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
        )
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            Text(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.ui_channel_view_source)} / ${stringResource(R.string.ui_python_service)}"
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            val state = runtimeState
            val isReady = state is PythonRuntimeManager.State.Ready
            val canDownload = state is PythonRuntimeManager.State.NotDownloaded ||
                state is PythonRuntimeManager.State.Error

            SettingsListItem(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_python_service_runtime),
                supportingContent = if (state is PythonRuntimeManager.State.Error) {
                    "下载失败：${state.message.take(200)}"
                } else {
                    stringResource(R.string.ui_python_service_runtime_desc)
                },
                trailingContent = {
                    Text(
                        when (state) {
                            is PythonRuntimeManager.State.Ready -> "已安装"
                            is PythonRuntimeManager.State.NotDownloaded -> "未下载"
                            is PythonRuntimeManager.State.Downloading ->
                                "下载中 ${(state.progress * 100).toInt()}%"
                            is PythonRuntimeManager.State.Verifying -> "校验中…"
                            is PythonRuntimeManager.State.Extracting -> "解压中…"
                            is PythonRuntimeManager.State.Error -> "下载失败"
                            is PythonRuntimeManager.State.Unsupported ->
                                stringResource(R.string.ui_python_service_runtime_unsupported)
                        }
                    )
                },
                onSelect = {
                    if (canDownload) PythonRuntimeManager.download()
                },
                onLongSelect = {
                    if (isReady) pendingRuntimeDelete = true
                },
            )
        }

        if (services.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.ui_python_service_empty),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
            }
        }

        services.forEach { service ->
            item(key = service.id) {
                val state = serviceStates[service.id]
                val error = (state as? PythonServiceManager.ServiceState.Error)?.message

                SettingsListItem(
                    modifier = Modifier.fillMaxWidth(),
                    headlineContent = service.name,
                    supportingContent = buildString {
                        if (service.lanShare) {
                            append("局域网 ${PythonServiceManager.lanUrl(service)}")
                        } else {
                            append("本机 ${PythonServiceManager.localUrl(service)}")
                        }
                        when {
                            !error.isNullOrBlank() -> append("\n$error")
                            state is PythonServiceManager.ServiceState.Running && state.ready ->
                                state.address?.let { append("\n监听 $it") }
                        }
                    },
                    trailingContent = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(serviceStateLabel(state))
                            Switch(service.enabled, null)
                        }
                    },
                    onSelect = {
                        val updated = service.copy(enabled = !service.enabled)
                        settingsViewModel.pythonServiceList = PythonServiceList(
                            services.map { if (it.id == service.id) updated else it }
                        )
                        if (updated.enabled) {
                            PythonServiceManager.startService(updated)
                            if (!PythonRuntimeManager.isReady()) Snackbar.show(stringNeedRuntime)
                        } else {
                            PythonServiceManager.stopService(updated.id)
                        }
                    },
                    onLongSelect = { pendingDelete = service },
                )
            }
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_python_service_configure_panel),
                supportingContent = stringResource(R.string.ui_python_service_configure_panel_desc),
                remoteConfig = true,
            )
        }
    }
}

private fun serviceStateLabel(state: PythonServiceManager.ServiceState?): String = when (state) {
    null, PythonServiceManager.ServiceState.Stopped -> "已停止"
    PythonServiceManager.ServiceState.Starting -> "启动中…"
    PythonServiceManager.ServiceState.Stopping -> "停止中…"
    is PythonServiceManager.ServiceState.Running -> if (state.ready) "运行中" else "启动中…"
    is PythonServiceManager.ServiceState.Error -> "异常"
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsPythonServiceScreenPreview() {
    MyTvTheme {
        SettingsPythonServiceScreen()
    }
}
