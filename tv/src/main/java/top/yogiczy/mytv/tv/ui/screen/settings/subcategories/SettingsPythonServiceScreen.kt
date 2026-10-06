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
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.php.PhpRuntimeManager
import top.yogiczy.mytv.tv.php.PhpServiceManager
import top.yogiczy.mytv.tv.python.PythonRuntimeManager
import top.yogiczy.mytv.tv.python.PythonService
import top.yogiczy.mytv.tv.python.PythonServiceList
import top.yogiczy.mytv.tv.python.PythonServiceManager
import top.yogiczy.mytv.tv.services.ServiceRegistry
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
    toComponentsScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val runtimeState by PythonRuntimeManager.state.collectAsState()
    val phpRuntimeState by PhpRuntimeManager.state.collectAsState()
    val serviceStates by PythonServiceManager.states.collectAsState()
    val phpServiceStates by PhpServiceManager.states.collectAsState()
    val services = settingsViewModel.pythonServiceList
    var pendingDelete by remember { mutableStateOf<PythonService?>(null) }
    val stringNeedRuntime = stringResource(R.string.ui_python_service_need_runtime)
    val stringNeedPhpRuntime = stringResource(R.string.ui_php_service_need_runtime)
    val stringRuntimeManaged = stringResource(R.string.ui_python_service_runtime_managed)

    LaunchedEffect(Unit) {
        PythonRuntimeManager.checkStatus()
        PhpRuntimeManager.checkStatus()
    }
    // 就绪状态由脚本写入的 state.json 决定，页面停留期间轮询刷新
    LaunchedEffect(Unit) {
        while (true) {
            val all = settingsViewModel.pythonServiceList
            PythonServiceManager.refreshStatuses(all.filter { it.language != PythonService.LANGUAGE_PHP })
            PhpServiceManager.refreshStatuses(all.filter { it.language == PythonService.LANGUAGE_PHP })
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
                        ServiceRegistry.remove(target.id)
                        settingsViewModel.pythonServiceList =
                            PythonServiceList(services.filter { it.id != target.id })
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

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            Text(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    stringResource(R.string.ui_python_service)
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            val state = runtimeState
            val stateText = when (state) {
                is PythonRuntimeManager.State.Ready -> "已安装"
                is PythonRuntimeManager.State.NotDownloaded -> "未下载"
                is PythonRuntimeManager.State.Downloading ->
                    "下载中 ${((state as PythonRuntimeManager.State.Downloading).progress * 100).toInt()}%"

                is PythonRuntimeManager.State.Verifying -> "校验中…"
                is PythonRuntimeManager.State.Extracting -> "解压中…"
                is PythonRuntimeManager.State.Error -> "下载失败"
                is PythonRuntimeManager.State.Unsupported ->
                    stringResource(R.string.ui_python_service_runtime_unsupported)
            }

            SettingsListItem(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_python_service_runtime),
                supportingContent = "$stringRuntimeManaged（${stringResource(R.string.ui_python_service_runtime_desc)}）",
                trailingContent = { Text(stateText) },
                onSelect = toComponentsScreen,
                link = true,
            )
        }

        item {
            val state = phpRuntimeState
            val stateText = when (state) {
                is PhpRuntimeManager.State.Ready -> "已安装"
                is PhpRuntimeManager.State.NotDownloaded -> "未下载"
                is PhpRuntimeManager.State.Downloading ->
                    "下载中 ${((state as PhpRuntimeManager.State.Downloading).progress * 100).toInt()}%"

                is PhpRuntimeManager.State.Verifying -> "校验中…"
                is PhpRuntimeManager.State.Extracting -> "解压中…"
                is PhpRuntimeManager.State.Error -> "下载失败"
                is PhpRuntimeManager.State.Unsupported ->
                    stringResource(R.string.ui_python_service_runtime_unsupported)
            }

            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = stringResource(R.string.ui_php_service_runtime),
                supportingContent = "$stringRuntimeManaged（${stringResource(R.string.ui_php_service_runtime_desc)}）",
                trailingContent = { Text(stateText) },
                onSelect = toComponentsScreen,
                link = true,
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
                val isPhp = service.language == PythonService.LANGUAGE_PHP
                val label: String
                val error: String?
                val address: String?
                if (isPhp) {
                    val state = phpServiceStates[service.id]
                    error = (state as? PhpServiceManager.ServiceState.Error)?.message
                    address = (state as? PhpServiceManager.ServiceState.Running)?.address
                    label = phpServiceStateLabel(state)
                } else {
                    val state = serviceStates[service.id]
                    error = (state as? PythonServiceManager.ServiceState.Error)?.message
                    address = (state as? PythonServiceManager.ServiceState.Running)?.address
                    label = serviceStateLabel(state)
                }

                SettingsListItem(
                    modifier = Modifier.fillMaxWidth(),
                    headlineContent = if (isPhp) "${service.name}（PHP）" else service.name,
                    supportingContent = buildString {
                        val url = if (isPhp) {
                            if (service.lanShare) PhpServiceManager.lanUrl(service)
                            else PhpServiceManager.localUrl(service)
                        } else {
                            if (service.lanShare) PythonServiceManager.lanUrl(service)
                            else PythonServiceManager.localUrl(service)
                        }
                        append(if (service.lanShare) "局域网 $url" else "本机 $url")
                        when {
                            !error.isNullOrBlank() -> append("\n$error")
                            address != null -> append("\n监听 $address")
                        }
                    },
                    trailingContent = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(label)
                            Switch(service.enabled, null)
                        }
                    },
                    onSelect = {
                        val updated = service.copy(enabled = !service.enabled)
                        settingsViewModel.pythonServiceList = PythonServiceList(
                            services.map { if (it.id == service.id) updated else it }
                        )
                        if (updated.enabled) {
                            ServiceRegistry.start(updated)
                            val runtimeReady =
                                if (isPhp) PhpRuntimeManager.isReady() else PythonRuntimeManager.isReady()
                            if (!runtimeReady) {
                                Snackbar.show(if (isPhp) stringNeedPhpRuntime else stringNeedRuntime)
                            }
                        } else {
                            ServiceRegistry.stop(updated.id)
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

private fun phpServiceStateLabel(state: PhpServiceManager.ServiceState?): String = when (state) {
    null, PhpServiceManager.ServiceState.Stopped -> "已停止"
    PhpServiceManager.ServiceState.Starting -> "启动中…"
    PhpServiceManager.ServiceState.Stopping -> "停止中…"
    is PhpServiceManager.ServiceState.Running -> if (state.ready) "运行中" else "启动中…"
    is PhpServiceManager.ServiceState.Error -> "异常"
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsPythonServiceScreenPreview() {
    MyTvTheme {
        SettingsPythonServiceScreen()
    }
}
