package top.yogiczy.mytv.tv.ui.screensold.update

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.view.KeyEvent as NativeKeyEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.util.utils.ApkInstaller
import top.yogiczy.mytv.tv.BuildConfig
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.material.ListItem
import top.yogiczy.mytv.tv.ui.screen.update.updateVM
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.SAFE_AREA_HORIZONTAL_PADDING
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.rememberCanRequestPackageInstallsPermission
import java.io.File

/**
 * 更新强提醒的全屏覆盖层。
 *
 * 开机直进直播时应用停在播放器进程，[top.yogiczy.mytv.tv.ui.screen.main.MainScreen] 里的
 * 启动检查根本不会执行，所以强提醒必须挂在播放器内容上。检查与「忽略」语义与 MainScreen 保持一致：
 * 同一版本只提醒一次，忽略后写入 [Configs.appLastLatestVersion]。
 */
@Composable
fun BoxScope.UpdateRemindScreen(
    modifier: Modifier = Modifier,
    suppressedProvider: () -> Boolean = { false },
) {
    if (!Configs.updateForceRemind) return

    val updateViewModel = updateVM
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val latestFile = remember { File(Globals.cacheDir, "latest.apk") }
    val descriptionScrollState = rememberScrollState()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    var visible by remember { mutableStateOf(false) }

    val (hasPermission, requestPermission) = rememberCanRequestPackageInstallsPermission()

    LaunchedEffect(hasPermission) {
        if (hasPermission && updateViewModel.updateDownloaded) {
            ApkInstaller.installApk(context, latestFile.path)
        }
    }

    LaunchedEffect(updateViewModel.updateDownloaded) {
        if (!updateViewModel.updateDownloaded) return@LaunchedEffect
        if (hasPermission) ApkInstaller.installApk(context, latestFile.path)
        else requestPermission()
    }

    LaunchedEffect(Unit) {
        updateViewModel.checkUpdate(BuildConfig.VERSION_NAME, Configs.updateChannel)
        if (!updateViewModel.isUpdateAvailable) return@LaunchedEffect
        if (Configs.appLastLatestVersion == updateViewModel.latestRelease.version) return@LaunchedEffect
        visible = true
    }

    // 回看结束、预约到点这类同样需要用户操作的提示出现时先让位，等它们关掉再显示。
    if (!visible) return
    if (suppressedProvider()) return

    val latestRelease = updateViewModel.latestRelease

    fun dismiss() {
        Configs.appLastLatestVersion = latestRelease.version
        visible = false
    }

    Box(
        modifier = modifier
            .matchParentSize()
            .background(dynamicCinema.surfaces.overlay.copy(alpha = 0.92f))
            // 播放器根节点在更外层监听按键，这里必须在预览阶段消费掉换台、返回等键，
            // 只放行方向键和确认键给提醒页自己的焦点导航。
            .onPreviewKeyEvent { event ->
                when (event.nativeKeyEvent.keyCode) {
                    NativeKeyEvent.KEYCODE_DPAD_UP,
                    NativeKeyEvent.KEYCODE_DPAD_DOWN,
                    NativeKeyEvent.KEYCODE_DPAD_LEFT,
                    NativeKeyEvent.KEYCODE_DPAD_RIGHT,
                    NativeKeyEvent.KEYCODE_DPAD_CENTER,
                    NativeKeyEvent.KEYCODE_ENTER,
                    NativeKeyEvent.KEYCODE_NUMPAD_ENTER,
                    -> false

                    // 返回键等同「忽略并返回」，避免开机直进直播时被 Activity 层的退出兜底接走。
                    NativeKeyEvent.KEYCODE_BACK -> {
                        if (event.type == KeyEventType.KeyUp) dismiss()
                        true
                    }

                    else -> true
                }
            }
            .padding(SAFE_AREA_HORIZONTAL_PADDING.dp),
    ) {
        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(2.gridColumns()),
        ) {
            Column(
                modifier = Modifier.width(5.gridColumns()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(R.string.ui_update_latest_version, latestRelease.version),
                    style = MaterialTheme.typography.headlineMedium,
                    color = dynamicCinema.surfaces.overlayContent,
                )
                Box(
                    modifier = Modifier
                        .heightIn(max = 240.dp)
                        .verticalScroll(descriptionScrollState)
                        .focusable()
                        .onKeyEvent {
                            if (it.type == KeyEventType.KeyDown) {
                                when (it.nativeKeyEvent.keyCode) {
                                    NativeKeyEvent.KEYCODE_DPAD_UP -> {
                                        if (descriptionScrollState.value > 0) {
                                            coroutineScope.launch {
                                                descriptionScrollState.animateScrollTo(
                                                    (descriptionScrollState.value - 100).coerceAtLeast(0)
                                                )
                                            }
                                            true
                                        } else false
                                    }

                                    NativeKeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (descriptionScrollState.value < descriptionScrollState.maxValue) {
                                            coroutineScope.launch {
                                                descriptionScrollState.animateScrollTo(
                                                    (descriptionScrollState.value + 100).coerceAtMost(
                                                        descriptionScrollState.maxValue
                                                    )
                                                )
                                            }
                                            true
                                        } else false
                                    }

                                    else -> false
                                }
                            } else false
                        },
                ) {
                    Text(
                        latestRelease.description,
                        style = MaterialTheme.typography.bodyLarge,
                        color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.8f),
                    )
                }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                if (updateViewModel.isUpdating) {
                    UpdateRemindAction(
                        modifier = Modifier.focusOnLaunched(),
                        title = stringResource(R.string.ui_update_updating),
                    )
                } else {
                    UpdateRemindAction(
                        modifier = Modifier.focusOnLaunched(),
                        title = stringResource(R.string.ui_update_now),
                        onSelected = {
                            coroutineScope.launch(Dispatchers.IO) {
                                updateViewModel.downloadAndUpdate(latestFile)
                            }
                        },
                    )
                }
                UpdateRemindAction(
                    title = stringResource(R.string.ui_update_ignore_and_back),
                    onSelected = ::dismiss,
                )
            }
        }
    }
}

@Composable
private fun UpdateRemindAction(
    modifier: Modifier = Modifier,
    title: String,
    onSelected: () -> Unit = {},
) {
    ListItem(
        modifier = modifier
            .width(4.gridColumns())
            .handleKeyEvents(onSelect = onSelected),
        selected = false,
        headlineContent = { Text(title) },
    )
}
