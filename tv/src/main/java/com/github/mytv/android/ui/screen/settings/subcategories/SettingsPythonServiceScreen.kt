package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.github.mytv.android.R
import com.github.mytv.android.js.JsServiceManager
import com.github.mytv.android.php.PhpRuntimeManager
import com.github.mytv.android.php.PhpServiceManager
import com.github.mytv.android.python.PythonRuntimeManager
import com.github.mytv.android.python.PythonService
import com.github.mytv.android.python.PythonServiceList
import com.github.mytv.android.python.PythonServiceManager
import com.github.mytv.android.services.ServiceRegistry
import com.github.mytv.android.services.ServiceEditor
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.ui.utils.Configs

/**
 * Python / PHP 服务：选中切换启用，长按打开操作（编辑、日志、更新脚本、添加为订阅源、删除）。
 * 添加与编辑在应用内或网页面板均可完成；从电脑上传脚本文件仍只在网页面板提供。
 */
@Composable
fun SettingsPythonServiceScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toComponentsScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val runtimeState by PythonRuntimeManager.state.collectAsState()
    val phpRuntimeState by PhpRuntimeManager.state.collectAsState()
    val serviceStates by PythonServiceManager.states.collectAsState()
    val phpServiceStates by PhpServiceManager.states.collectAsState()
    val jsServiceStates by JsServiceManager.states.collectAsState()
    val services = settingsViewModel.pythonServiceList
    var pendingDelete by remember { mutableStateOf<PythonService?>(null) }
    var isCreateVisible by remember { mutableStateOf(false) }
    var editingService by remember { mutableStateOf<PythonService?>(null) }
    var actionsService by remember { mutableStateOf<PythonService?>(null) }
    var logService by remember { mutableStateOf<PythonService?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val stringRefreshDone = stringResource(R.string.ui_python_service_refresh_done)
    val stringRefreshFailed = stringResource(R.string.ui_python_service_refresh_failed)
    val stringSubscriptionAdded = stringResource(R.string.ui_python_service_subscription_added)
    val stringSubscriptionExists = stringResource(R.string.ui_python_service_subscription_exists)
    val stringNeedRuntime = stringResource(R.string.ui_python_service_need_runtime)
    val stringNeedPhpRuntime = stringResource(R.string.ui_php_service_need_runtime)
    val stringRuntimeManaged = stringResource(R.string.ui_python_service_runtime_managed)

    LaunchedEffect(Unit) {
        PythonRuntimeManager.checkStatus()
        PhpRuntimeManager.checkStatus()
    }
    // state.json is external state: read it off main, only while this screen is visible.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, settingsViewModel, ioDispatcher) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val all = settingsViewModel.pythonServiceList
                withContext(ioDispatcher) {
                    PythonServiceManager.refreshStatuses(
                        all.filter {
                            it.language != PythonService.LANGUAGE_PHP && it.language != PythonService.LANGUAGE_JS
                        }
                    )
                    PhpServiceManager.refreshStatuses(all.filter { it.language == PythonService.LANGUAGE_PHP })
                    JsServiceManager.refreshStatuses(all.filter { it.language == PythonService.LANGUAGE_JS })
                }
                delay(3000)
            }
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

    if (isCreateVisible || editingService != null) {
        PythonServiceEditDialog(
            editService = editingService,
            onSaved = { id ->
                isCreateVisible = false
                editingService = null
                settingsViewModel.pythonServiceList = Configs.pythonServiceList
                val saved = Configs.pythonServiceList.firstOrNull { it.id == id }
                if (saved != null && saved.enabled) {
                    val isPhp = saved.language == PythonService.LANGUAGE_PHP
                    val runtimeReady = when (saved.language) {
                        PythonService.LANGUAGE_PHP -> PhpRuntimeManager.isReady()
                        PythonService.LANGUAGE_JS -> true
                        else -> PythonRuntimeManager.isReady()
                    }
                    if (!runtimeReady) Snackbar.show(if (isPhp) stringNeedPhpRuntime else stringNeedRuntime)
                }
            },
            onDismissRequest = {
                isCreateVisible = false
                editingService = null
            },
        )
    }

    actionsService?.let { service ->
        PythonServiceActionsDialog(
            service = service,
            onDismissRequest = { actionsService = null },
            onEdit = {
                actionsService = null
                editingService = service
            },
            onViewLog = {
                actionsService = null
                logService = service
            },
            onRefreshScript = if (!service.isUploadCode && service.codeUrl.isNotBlank()) {
                {
                    actionsService = null
                    coroutineScope.launch {
                        withContext(Dispatchers.IO) { ServiceEditor.refresh(service) }
                            .onSuccess {
                                settingsViewModel.pythonServiceList = Configs.pythonServiceList
                                Snackbar.show(stringRefreshDone)
                            }
                            .onFailure { Snackbar.show(stringRefreshFailed.format(it.message ?: "")) }
                    }
                }
            } else {
                null
            },
            onAddSubscription = {
                actionsService = null
                // 与网页面板「一键添加订阅」一致：本机地址 + /all.m3u，已存在同地址时不重复添加
                val localUrl = when (service.language) {
                    PythonService.LANGUAGE_PHP -> PhpServiceManager.localUrl(service)
                    PythonService.LANGUAGE_JS -> JsServiceManager.localUrl(service)
                    else -> PythonServiceManager.localUrl(service)
                }
                val url = "$localUrl/all.m3u"
                if (settingsViewModel.iptvSourceList.any { it.url == url }) {
                    Snackbar.show(stringSubscriptionExists)
                } else {
                    settingsViewModel.iptvSourceList = IptvSourceList(
                        settingsViewModel.iptvSourceList + IptvSource(name = service.name, url = url, sourceType = 0)
                    )
                    Snackbar.show(stringSubscriptionAdded)
                }
            },
            onDelete = {
                actionsService = null
                pendingDelete = service
            },
        )
    }

    logService?.let { service ->
        PythonServiceLogDialog(
            service = service,
            onDismissRequest = { logService = null },
        )
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.settings_category_cast)} / " +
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
                val isJs = service.language == PythonService.LANGUAGE_JS
                val label: String
                val error: String?
                val address: String?
                if (isPhp) {
                    val state = phpServiceStates[service.id]
                    error = (state as? PhpServiceManager.ServiceState.Error)?.message
                    address = (state as? PhpServiceManager.ServiceState.Running)?.address
                    label = phpServiceStateLabel(state)
                } else if (isJs) {
                    val state = jsServiceStates[service.id]
                    error = (state as? JsServiceManager.ServiceState.Error)?.message
                    address = (state as? JsServiceManager.ServiceState.Running)?.address
                    label = jsServiceStateLabel(state)
                } else {
                    val state = serviceStates[service.id]
                    error = (state as? PythonServiceManager.ServiceState.Error)?.message
                    address = (state as? PythonServiceManager.ServiceState.Running)?.address
                    label = serviceStateLabel(state)
                }

                SettingsListItem(
                    modifier = Modifier.fillMaxWidth(),
                    headlineContent = when {
                        isPhp -> "${service.name}（PHP）"
                        isJs -> "${service.name}（JS）"
                        else -> service.name
                    },
                    supportingContent = buildString {
                        val url = when {
                            isPhp ->
                                if (service.lanShare) PhpServiceManager.lanUrl(service)
                                else PhpServiceManager.localUrl(service)

                            isJs ->
                                if (service.lanShare) JsServiceManager.lanUrl(service)
                                else JsServiceManager.localUrl(service)

                            else ->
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
                            val runtimeReady = when (updated.language) {
                                PythonService.LANGUAGE_PHP -> PhpRuntimeManager.isReady()
                                PythonService.LANGUAGE_JS -> true
                                else -> PythonRuntimeManager.isReady()
                            }
                            if (!runtimeReady) {
                                Snackbar.show(
                                    if (updated.language == PythonService.LANGUAGE_PHP) {
                                        stringNeedPhpRuntime
                                    } else {
                                        stringNeedRuntime
                                    }
                                )
                            }
                        } else {
                            ServiceRegistry.stop(updated.id)
                        }
                    },
                    onLongSelect = { actionsService = service },
                )
            }
        }

        item {
            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = stringResource(R.string.ui_python_service_add),
                supportingContent = stringResource(R.string.ui_python_service_add_desc),
                trailingIcon = Filled.Add,
                onSelect = { isCreateVisible = true },
            )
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

private fun jsServiceStateLabel(state: JsServiceManager.ServiceState?): String = when (state) {
    null, JsServiceManager.ServiceState.Stopped -> "已停止"
    JsServiceManager.ServiceState.Starting -> "启动中…"
    JsServiceManager.ServiceState.Stopping -> "停止中…"
    is JsServiceManager.ServiceState.Running -> if (state.ready) "运行中" else "启动中…"
    is JsServiceManager.ServiceState.Error -> "异常"
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsPythonServiceScreenPreview() {
    MyTvTheme {
        SettingsPythonServiceScreen()
    }
}
