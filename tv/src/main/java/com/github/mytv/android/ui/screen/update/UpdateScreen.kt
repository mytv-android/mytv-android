package com.github.mytv.android.ui.screen.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.git.GitRelease
import com.github.mytv.core.util.utils.ApkInstallState
import com.github.mytv.core.util.utils.ApkInstallStatus
import com.github.mytv.core.util.utils.ApkInstaller
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.theme.SAFE_AREA_HORIZONTAL_PADDING
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.AdaptiveRowOrColumn
import com.github.mytv.android.ui.utils.adaptiveWidth
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import android.view.KeyEvent as NativeKeyEvent

@Composable
fun UpdateScreen(
    modifier: Modifier = Modifier,
    updateViewModel: UpdateViewModel = updateVM,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val latestRelease = updateViewModel.latestRelease
    val descriptionScrollState = rememberScrollState()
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

    // 补顶栏（返回 + 标题）；「立即更新」仍在内容里 focusOnLaunched，后组合者拿到初始焦点
    AppScreen(modifier = modifier,
        header = { Text(stringResource(R.string.ui_channel_view_update)) },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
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
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically) 
                ) {
                    if (updateViewModel.isUpdateAvailable) {
                        if (
                            updateViewModel.isUpdating ||
                            installState == ApkInstallState.Installing ||
                            installState == ApkInstallState.AwaitingUserAction
                        ) {
                            UpdateActionBtn(
                                modifier = Modifier.focusOnLaunched(),
                                title = stringResource(R.string.ui_update_updating),
                                primary = true,
                            )
                        } else {
                            UpdateActionBtn(
                                modifier = Modifier.focusOnLaunched(),
                                title = stringResource(R.string.ui_update_now),
                                primary = true,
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
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 4,
                            )
                        }
                        Text(
                            text = installHint,
                            modifier = Modifier.adaptiveWidth(4.gridColumns()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                        )

                        UpdateActionBtn(
                            title = stringResource(R.string.ui_update_ignore_and_back),
                            onSelected = onBackPressed,
                        )
                    }
                    else {
                        UpdateActionBtn(
                            title = stringResource(R.string.ui_update_is_latest),
                            onSelected = onBackPressed,
                        )
                    }
                }
            }
        }
    }
}

/** 操作按钮：主操作 filled primary，其余 tonal；聚焦反色，不缩放 */
@Composable
private fun UpdateActionBtn(
    modifier: Modifier = Modifier,
    title: String,
    primary: Boolean = false,
    onSelected: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .adaptiveWidth(4.gridColumns())
            .height(48.dp),
        onSelect = onSelected,
        shape = dynamicCinema.shapes.pill,
        color = if (primary) colors.primary else colors.secondaryContainer,
        contentColor = if (primary) colors.onPrimary else colors.onSecondaryContainer,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        focusedBorder = dynamicCinema.focus.borderStroke,
    ) {
        Text(
            text = title,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 20.dp),
            style = MaterialTheme.typography.labelLargeEmphasized,
            maxLines = 1,
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun UpdateScreenPreview() {
    MyTvTheme {
        UpdateScreen(
            updateViewModel = UpdateViewModel(
                debugLatestRelease = GitRelease(
                    version = "9.0.0",
                    description = " 移除自定义订阅源界面获取订阅源信息，可能导致部分低内存设备OOM\r\n\r\n"
                        .repeat(20),
                )
            )
        )

        PreviewWithLayoutGrids { }
    }
}