package com.github.mytv.android.ui.screensold.update

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.util.utils.ApkInstaller
import com.github.mytv.android.BuildConfig
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Button
import com.github.mytv.android.ui.screen.update.updateVM
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.SAFE_AREA_HORIZONTAL_PADDING
import com.github.mytv.android.ui.utils.AdaptiveRowOrColumn
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.adaptiveWidth
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import java.io.File

/**
 * 更新强提醒的全屏覆盖层。
 *
 * 开机直进直播时应用停在播放器进程，[com.github.mytv.android.ui.screen.main.MainScreen] 里的
 * 启动检查根本不会执行，所以强提醒必须挂在播放器内容上。强提醒不记「已忽略」：
 * 只要还有新版本，每次进入都重新提醒。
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

    // 安装权限不做事前判断：部分电视盒子 canRequestPackageInstalls() 恒返回 false，
    // 但系统安装器完全可用，能否安装由 startActivity 的结果说话，降级逻辑全在 ApkInstaller 里。
    // 只有三级安装入口全都起不来时才需要回前台重试——用户可能刚去设置里补了授权。
    var installRetryPending by remember { mutableStateOf(false) }
    val retryPending by rememberUpdatedState(installRetryPending)

    LaunchedEffect(updateViewModel.updateDownloaded) {
        if (!updateViewModel.updateDownloaded) return@LaunchedEffect

        ApkInstaller.installApk(context, latestFile.path) { installRetryPending = true }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && retryPending) {
                installRetryPending = false
                ApkInstaller.installApk(context, latestFile.path) { installRetryPending = true }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        updateViewModel.checkUpdate(BuildConfig.VERSION_NAME, Configs.updateChannel)
        if (!updateViewModel.isUpdateAvailable) return@LaunchedEffect
        visible = true
    }

    // 回看结束、预约到点这类同样需要用户操作的提示出现时先让位，等它们关掉再显示。
    if (!visible) return
    if (suppressedProvider()) return

    val latestRelease = updateViewModel.latestRelease

    fun dismiss() {
        visible = false
    }

    // Android 16 起 target 36 的应用收不到 KEYCODE_BACK，返回需走 OnBackPressedDispatcher。
    BackHandler { dismiss() }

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
            .padding(if (isPortraitLayout()) 16.dp else SAFE_AREA_HORIZONTAL_PADDING.dp),
    ) {
        AdaptiveRowOrColumn(
            modifier = Modifier.align(Alignment.Center),
            landscapeSpacing = 2.gridColumns(),
            portraitSpacing = 24.dp,
        ) {
            Column(
                modifier = Modifier.adaptiveWidth(5.gridColumns()),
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
                        isPrimary = true,
                    )
                } else {
                    UpdateRemindAction(
                        modifier = Modifier.focusOnLaunched(),
                        title = stringResource(R.string.ui_update_now),
                        isPrimary = true,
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

/** 操作按钮：主操作 filled（primary），其余 tonal（secondaryContainer）；聚焦统一走焦点令牌 */
@Composable
private fun UpdateRemindAction(
    modifier: Modifier = Modifier,
    title: String,
    isPrimary: Boolean = false,
    onSelected: () -> Unit = {},
) {
    val colorScheme = MaterialTheme.colorScheme
    Button(
        modifier = modifier
            .adaptiveWidth(4.gridColumns())
            .handleKeyEvents(
                onKeyTap = mapOf(
                    NativeKeyEvent.KEYCODE_DPAD_CENTER to onSelected,
                    NativeKeyEvent.KEYCODE_ENTER to onSelected,
                    NativeKeyEvent.KEYCODE_NUMPAD_ENTER to onSelected,
                ),
            ),
        onClick = onSelected,
        containerColor = if (isPrimary) colorScheme.primary else colorScheme.secondaryContainer,
        contentColor = if (isPrimary) colorScheme.onPrimary else colorScheme.onSecondaryContainer,
    ) {
        Text(title)
    }
}
