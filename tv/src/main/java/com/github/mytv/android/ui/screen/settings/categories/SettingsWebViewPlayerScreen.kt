package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.util.utils.headersValid
import com.github.mytv.core.util.utils.humanizeMs
import com.github.mytv.core.util.utils.humanizeBufferNum
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs

@Composable
fun SettingsWebViewPlayerScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toWebViewCoreScreen: () -> Unit = {},
    toWebViewLoadTimeoutScreen: () -> Unit = {},
    toWebViewLoadingStyleScreen: () -> Unit = {},
    toWebViewResolutionScreen: () -> Unit = {},
    toWebViewUaPresetScreen: () -> Unit = {},
    toWebViewLayerAccelScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val cacheClearedText = stringResource(R.string.ui_webview_cache_cleared)
    val logger = remember { Logger.create("SettingsWebViewPlayerScreen") }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_webview_player)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_player_view_webview_core),
                trailingContent = Configs.webViewCore.label,
                index = 1,
                onSelect = toWebViewCoreScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_replace_system_webview),
                supportingContent = stringResource(R.string.ui_replace_system_webview_desc),
                trailingContent = {
                    Switch(Configs.replaceSystemWebView, null)
                },
                onSelect = {
                    Configs.replaceSystemWebView = !Configs.replaceSystemWebView
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_webview_load_timeout),
                supportingContent = stringResource(R.string.ui_webview_load_timeout_desc),
                trailingContent = Configs.webViewLoadTimeout.humanizeMs(),
                onSelect = toWebViewLoadTimeoutScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_webview_loading_style),
                supportingContent = stringResource(R.string.ui_webview_loading_style_desc),
                trailingContent = when (Configs.webViewLoadingStyle) {
                    1 -> stringResource(R.string.ui_webview_loading_style_percent)
                    2 -> stringResource(R.string.ui_webview_loading_style_black)
                    else -> stringResource(R.string.ui_webview_loading_style_normal)
                },
                onSelect = toWebViewLoadingStyleScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_webview_resolution),
                supportingContent = stringResource(R.string.ui_webview_resolution_desc),
                trailingContent = when (Configs.webViewResolution) {
                    1 -> stringResource(R.string.ui_webview_resolution_full)
                    2 -> stringResource(R.string.ui_webview_resolution_p75)
                    3 -> stringResource(R.string.ui_webview_resolution_p50)
                    else -> stringResource(R.string.ui_webview_resolution_auto)
                },
                onSelect = toWebViewResolutionScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_webview_ua_preset),
                supportingContent = stringResource(R.string.ui_webview_ua_preset_desc),
                trailingContent = when (Configs.webViewUaPreset) {
                    1 -> stringResource(R.string.ui_webview_ua_windows)
                    2 -> stringResource(R.string.ui_webview_ua_macos)
                    3 -> stringResource(R.string.ui_webview_ua_ipad)
                    else -> stringResource(R.string.ui_webview_ua_system)
                },
                onSelect = toWebViewUaPresetScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_webview_load_image),
                supportingContent = stringResource(R.string.ui_webview_load_image_desc),
                trailingContent = {
                    Switch(Configs.webViewLoadImage, null)
                },
                onSelect = {
                    Configs.webViewLoadImage = !Configs.webViewLoadImage
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_webview_layer_accel),
                supportingContent = stringResource(R.string.ui_webview_layer_accel_desc),
                trailingContent = when (Configs.webViewLayerAccel) {
                    1 -> stringResource(R.string.ui_webview_layer_hardware)
                    2 -> stringResource(R.string.ui_webview_layer_software)
                    else -> stringResource(R.string.ui_webview_layer_off)
                },
                onSelect = toWebViewLayerAccelScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_webview_clear_cache),
                supportingContent = stringResource(R.string.ui_webview_clear_cache_desc),
                index = -1,
                onSelect = {
                    coroutineScope.launch(Dispatchers.Main.immediate) {
                        runCatching {
                            // 仅通过系统 WebView 缓存接口清理；X5 内核缓存在未初始化时无法安全构造，
                            // 且 X5 内核与系统 WebView 共用同一份磁盘缓存目录，此处不做额外处理。
                            WebView(Globals.context).clearCache(true)
                        }.onFailure { e ->
                            logger.e("清除WebView缓存失败", e)
                        }
                        logger.i("已清除WebView缓存")
                        Snackbar.show(cacheClearedText)
                    }
                },
            )
        }
    }
}
