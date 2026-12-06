package com.github.mytv.android.ui.screensold.update

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.view.KeyEvent as NativeKeyEvent
import kotlinx.coroutines.launch
import com.github.mytv.core.util.utils.ApkInstallState
import com.github.mytv.core.util.utils.ApkInstallStatus
import com.github.mytv.core.util.utils.ApkInstaller
import com.github.mytv.android.BuildConfig
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Button
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.screen.update.UpdateInstallEffect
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

/**
 * 更新强提醒的全屏覆盖层。
 *
 * 开机直进直播时应用停在播放器进程，[com.github.mytv.android.ui.screen.main.MainScreen] 里的
 * 启动检查根本不会执行，所以强提醒必须挂在播放器内容上。强提醒不记「已忽略」：
 * 只要还有新版本，每次进入都重新提醒。
 *
 * 提醒本身走 [SimplePopup]：宿主在页面最末尾渲染，自带初始焦点、焦点不出圈与返回处理，
 * 页面的按键 / 返回拦不到它。
 */
@Composable
fun UpdateRemindScreen(
    modifier: Modifier = Modifier,
    suppressedProvider: () -> Boolean = { false },
) {
    if (!Configs.updateForceRemind) return

    val updateViewModel = updateVM
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val descriptionScrollState = rememberScrollState()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    var visible by remember { mutableStateOf(false) }
    val installState by ApkInstallStatus.state.collectAsState()
    val installHint = if (ApkInstaller.silentInstallExpected(context)) {
        stringResource(R.string.ui_update_install_direct)
    } else {
        stringResource(R.string.ui_update_install_confirm)
    }
    val installStatusText = when (val state = installState) {
        ApkInstallState.Idle -> null
        ApkInstallState.Installing -> stringResource(R.string.ui_update_install_in_progress)
        ApkInstallState.AwaitingUserAction -> stringResource(R.string.ui_update_install_awaiting_confirmation)
        ApkInstallState.Success -> stringResource(R.string.ui_update_install_success)
        is ApkInstallState.Failed -> state.message
    }

    UpdateInstallEffect(updateViewModel)

    LaunchedEffect(Unit) {
        updateViewModel.checkUpdate(BuildConfig.VERSION_NAME, Configs.updateChannel)
        if (!updateViewModel.isUpdateAvailable) return@LaunchedEffect
        visible = true
    }

    fun dismiss() {
        visible = false
    }

    val latestRelease = updateViewModel.latestRelease

    // 回看结束、预约到点这类同样需要用户操作的提示出现时先让位，等它们关掉再显示。
    // 用 SimplePopup 而不是叠在页面里的普通 Box：页面自己（设置页导航、播放器根节点）也监听按键和返回，
    // 平铺的层抢不到焦点、返回回调又比页面先注册（Android 后注册者优先），遥控器会被页面接走。
    // SimplePopup 在应用末尾的宿主里渲染，自带初始焦点、焦点不出圈与返回处理。
    SimplePopup(
        visibleProvider = { visible && !suppressedProvider() },
        onDismissRequest = ::dismiss,
        // 遮罩由下面这层 Box 自己画，弹窗宿主不再叠一层 scrim
        backgroundAlpha = 0f,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(dynamicCinema.surfaces.overlay.copy(alpha = 0.92f))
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
                    if (
                        updateViewModel.isUpdating ||
                        installState == ApkInstallState.Installing ||
                        installState == ApkInstallState.AwaitingUserAction
                    ) {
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
                                coroutineScope.launch {
                                    updateViewModel.downloadAndUpdate()
                                }
                            },
                        )
                    }
                    installStatusText?.let { text ->
                        Text(
                            text = text,
                            modifier = Modifier.adaptiveWidth(4.gridColumns()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (installState is ApkInstallState.Failed) {
                                MaterialTheme.colorScheme.error
                            } else {
                                dynamicCinema.surfaces.overlayContent.copy(alpha = 0.8f)
                            },
                            maxLines = 4,
                        )
                    }
                    Text(
                        text = installHint,
                        modifier = Modifier.adaptiveWidth(4.gridColumns()),
                        style = MaterialTheme.typography.bodySmall,
                        color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.8f),
                        maxLines = 3,
                    )
                    UpdateRemindAction(
                        title = stringResource(R.string.ui_update_ignore_and_back),
                        onSelected = ::dismiss,
                    )
                }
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
